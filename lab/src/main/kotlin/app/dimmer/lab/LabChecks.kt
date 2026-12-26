package app.dimmer.lab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import app.dimmer.core.engine.*
import app.dimmer.core.model.*
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.screen.*
import java.util.Locale

/** Self-instrumentation in the debug-only Lab APK. Never read text or inspect another app's children. */
class LabChecks : Instrumentation() {
    private lateinit var ui: UiAutomation
    private lateinit var social: SocialApp
    private val app get() = social.name.lowercase()
    private val detector by lazy { RuleDetector(RuleSet.bundled()) }
    private val engine = DefaultDecisionEngine()
    private var failures = 0
    @Volatile private var lastOpened: String? = null
    @Volatile private var storyWindow = false
    private var live = false
    private var slow = false
    /** Checks one page of the live pass instead of all. */
    private var only: String? = null
    @Volatile private var current: LabActivity? = null
    /** Why the last [snapshot] couldn't be taken, or null. */
    private var unreadable: String? = null
    /** How often a page could only be read after Android forgot its old copy. */
    private var outdated = 0

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        live = arguments?.getString("live") == "1"
        slow = arguments?.getString("slow") == "1"
        only = arguments?.getString("only")
        start()
    }

    override fun callActivityOnResume(activity: Activity) {
        super.callActivityOnResume(activity)
        current = activity as LabActivity
        if (activity.page != "menu" && activity.page != "messages") lastOpened = activity.page
    }

    override fun callActivityOnPause(activity: Activity) {
        current = null
        super.callActivityOnPause(activity)
    }

    override fun onStart() {
        try {
            social = SocialApp.valueOf(targetContext.packageName.substringAfterLast('.').uppercase())
            // Unless Dimmer itself is being checked, Android suspends it here. Otherwise it blocks what this pass opens.
            ui = getUiAutomation(if (live) UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES else 0)
            ui.serviceInfo = ui.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            ui.setOnAccessibilityEventListener { event ->
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    event.packageName?.toString() == targetContext.packageName && event.className?.toString() == STORY) {
                    storyWindow = true
                }
            }
            // A first start takes over 5 seconds on a busy virtual phone and says nothing about the checks.
            launch("menu")
            test("starts") { await(limit = 20_000) { snapshot("menu") != null } }
            if (live) checkService() else walk()
        } catch (_: Throwable) {
            report("runner", false)
        }
        finish(if (failures == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("lab", if (failures == 0) "complete" else "failed") })
    }

    private fun report(name: String, pass: Boolean) {
        if (!pass) failures++
        sendStatus(0, Bundle().apply { putString("check", (if (pass) "PASS " else "FAIL ") + name) })
    }

    private fun test(name: String, condition: () -> Boolean) {
        val pass = try { condition() } catch (_: Exception) { false }
        val note = if (outdated > 0) " (old copy $outdated times)" else ""
        outdated = 0
        report(if (pass) name + note else "$name (${state()})$note", pass)
    }

    /** What is on screen when a check fails. Only names of this app's own pages. */
    private fun state() = try {
        val page = current?.page ?: "other app"
        val keyboard = if (ime()) ", keyboard" else ""
        val cover = if (overlay()) ", Dimmer over it" else ""
        val started = SystemClock.elapsedRealtime()
        current?.page?.let { snapshot(it) }
        val read = "${unreadable ?: "page readable"} in ${SystemClock.elapsedRealtime() - started} ms"
        "$page$keyboard$cover, last opened $lastOpened, $read"
    } catch (_: Exception) { "screen unknown" }

    // Ends as soon as the screen is right. The limit is long because a busy virtual phone can take seconds to show one.
    // Wake on window/content changes, with a bounded polling fallback for layout and IME changes.
    private fun await(stable: Boolean = false, limit: Long = 10_000, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + limit
        var since = 0L
        do {
            val now = SystemClock.elapsedRealtime()
            if (condition()) {
                if (since == 0L) since = now
                if (!stable || now - since >= 550) return true
            } else since = 0L
            try {
                ui.waitForIdle(40, 120)
            } catch (_: java.util.concurrent.TimeoutException) { }
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }

    private fun launch(page: String) {
        targetContext.startActivity(route(targetContext, page).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun navigate(page: String) {
        if (page == "stories") storyWindow = false
        runOnMainSync { current?.open(page) }
    }
    private fun back(): Boolean {
        val activity = current ?: return false
        // Don't send Back to an unrelated window or while a transition still owns focus.
        if (!await { current === activity && activity.hasWindowFocus() &&
                ui.rootInActiveWindow?.packageName?.toString() == targetContext.packageName }) return false
        return ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }
    private fun ime() = ui.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    private fun Rect.bounds() = Bounds(left, top, right, bottom)

    /** Android can keep handing out an old copy of a page, for example after the keyboard opens. So ask once more. */
    private fun snapshot(page: String): ScreenSnapshot? = read(page) ?: when {
        unreadable?.startsWith("page name missing") != true || Build.VERSION.SDK_INT < 34 -> null
        else -> {
            ui.clearCache()
            read(page)?.also { outdated++ }
        }
    }

    private fun read(page: String): ScreenSnapshot? {
        fun no(reason: String): ScreenSnapshot? { unreadable = reason; return null }
        unreadable = null
        val activity = current ?: return no("app not in front")
        if (activity.page != page) return no("other page")
        val root = ui.rootInActiveWindow ?: return no("no active window")
        if (root.packageName?.toString() != targetContext.packageName) return no("another window is active")
        if (activity.javaClass.name == STORY && !storyWindow) return no("no story window")
        var seen = false
        var complete = true
        val rawIds = mutableSetOf<String>()
        fun read(node: AccessibilityNodeInfo): ScreenNode {
            node.viewIdResourceName?.let(rawIds::add)
            val label = node.contentDescription?.toString()
            if (label == "Lab $page" && node.isVisibleToUser) seen = true
            return ScreenNode(
                viewId = node.viewIdResourceName?.substringAfter(":id/"),
                className = node.className?.toString(),
                label = label,
                bounds = Rect().apply { node.getBoundsInScreen(this) }.bounds(),
                visible = node.isVisibleToUser,
                selected = node.isSelected,
                scrollable = node.isScrollable,
                children = (0 until node.childCount).mapNotNull { index ->
                    val child = node.getChild(index)
                    if (child == null) complete = false
                    child?.let { read(it) }
                },
            )
        }
        val tree = read(root)
        if (!seen) {
            var count = 0
            var hidden = 0
            fun ScreenNode.tally() { count++; if (!visible) hidden++; children.forEach { it.tally() } }
            tree.tally()
            val name = tree.className?.substringAfterLast('.')
            return no("page name missing, root $name ${tree.bounds.width}x${tree.bounds.height}, $hidden of $count hidden, " +
                "windows ${ui.windows.map { "${it.type}${if (it.isActive) "a" else ""}${if (it.isFocused) "f" else ""}" }}")
        }
        if (!complete) return no("elements missing")
        if (tree.bounds.isEmpty) return no("empty window")
        // Normalisation alone would let a mistakenly package-prefixed Compose tag pass.
        val required = when (app) {
            "x" -> when (page) {
                "home", "for_you" -> listOf("MainLanding", "scaffold_home_tabbed")
                "shared" -> listOf("VideoTab")
                "search" -> listOf("Search")
                "profile" -> listOf("UserProfileScreen")
                "comments" -> listOf("PostDetail")
                else -> emptyList()
            }
            "reddit" -> when (page) {
                "home" -> listOf("home_screen_surface", "feed_lazy_column")
                "videos" -> listOf("fbp_vertical_pager", "fbp_video")
                "shared" -> listOf("fbp_horizontal_pager", "fbp_video")
                "comments" -> listOf("comment_lazy_column")
                else -> emptyList()
            }
            "snapchat" -> if (page == "search") listOf("search-textfield") else emptyList()
            else -> emptyList()
        }
        if (!rawIds.containsAll(required)) return no("ids missing")
        return ScreenSnapshot(social.packages.first(), window = tree.bounds, root = tree,
            windowClass = activity.javaClass.name)
    }

    private fun expected(page: String): List<Section> = when {
        page !in sections.getValue(app) || app == "threads" -> emptyList()
        page == "for_you" -> listOf(Section.X_HOME, Section.X_FOR_YOU)
        page == "viewer" || page == "next" -> listOf(Section.INSTAGRAM_REELS)
        else -> listOf(Section.valueOf("${social.name}_${page.uppercase()}"))
    }

    private fun escape(section: Section) = when (section) {
        Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.FACEBOOK_REELS,
        Section.FACEBOOK_STORIES, Section.YOUTUBE_SHORTS, Section.SNAPCHAT_SPOTLIGHT,
        Section.REDDIT_VIDEOS -> Escape.GO_BACK
        else -> Escape.COVER
    }

    /** Single elements can be out of date as well, so a wrong page is looked at once more without old copies. */
    private fun verify(page: String): Boolean {
        if (snapshot(page)?.let { matches(page, it) } == true) return true
        if (Build.VERSION.SDK_INT < 34) return false
        ui.clearCache()
        return (read(page)?.let { matches(page, it) } == true).also { if (it) outdated++ }
    }

    private fun matches(page: String, screen: ScreenSnapshot): Boolean {
        if (app == "instagram" && page in listOf("keyboard", "shared")) {
            fun ScreenNode.hasId(id: String): Boolean = viewId == id || children.any { it.hasId(id) }
            if (!screen.root.hasId("clips_viewer_view_pager") || !screen.root.hasId("comment_composer_text_view") ||
                screen.root.hasId("sender_username_or_fullname") != (page == "shared")) return false
        }
        val hits = detector.detect(screen)
        val wanted = expected(page)
        if (hits.map { it.section } != wanted) return false
        if (hits.any { it.escape != escape(it.section) ||
                (it.section != Section.FACEBOOK_STORIES && it.region?.isEmpty != false) }) return false
        val settings = AppSettings(sections = social.sections.associateWith { SectionMode.BLOCK })
        val input = EngineInput(social, settings, hits, emptyMap(), 0, 0, SystemClock.elapsedRealtime())
        return when (val action = engine.decide(input).action) {
            Action.None -> wanted.isEmpty()
            is Action.GoBack -> wanted == listOf(action.section)
            // For You is part of X's home feed, so one cover does for both when both are blocked.
            is Action.Cover -> action.areas.map { it.section } == wanted.filterNot { it == Section.X_FOR_YOU }
            else -> false
        }
    }

    private fun policy(page: String) {
        val settings = AppSettings(sections = social.sections.associateWith { SectionMode.WAIT },
            greyscale = GreyscaleMode.WHOLE_APP, waitSeconds = 5)
        val hits = snapshot(page)?.let(detector::detect).orEmpty()
        val input = EngineInput(social, settings, hits, emptyMap(), 0, 0, 1000)
        test("engine wait and unlock") {
            val pause = engine.decide(input).action as? Action.ShowPause ?: return@test false
            pause.reason == PauseReason.SECTION && pause.waitSeconds == 5 &&
                engine.decide(input.copy(unlocks = pause.grants.associateWith { 600000L })).action == Action.None
        }
        test("engine greyscale") {
            engine.decide(input).greyscale &&
                !engine.decide(input.copy(settings = settings.copy(greyscale = GreyscaleMode.OFF))).greyscale
        }
        test("engine daily limit") {
            val limited = input.copy(settings = AppSettings(dailyLimitMinutes = 15), usedTodayMillis = 899999)
            engine.decide(limited).action == Action.None &&
                (engine.decide(limited.copy(usedTodayMillis = 900000)).action as? Action.ShowPause)?.reason == PauseReason.DAILY_LIMIT
        }
    }

    private fun walk() {
        val pages = sections.getValue(app)
        val direct = pages.firstOrNull { expected(it).any { s -> escape(s) == Escape.GO_BACK } } ?: pages.first()
        launch(direct)
        test("direct $direct") { await { verify(direct) } }
        if (app != "threads") policy(direct)
        test("direct Back leaves app") {
            back() && await { current == null && ui.rootInActiveWindow?.packageName?.let { it != targetContext.packageName } == true }
        }
        launch("menu")
        for (page in pages.filterNot { it == "next" } + safePages.filterNot { it == "shared" }) {
            if (!await { snapshot("menu") != null }) {
                launch("menu")
                await { snapshot("menu") != null }
            }
            navigate(page)
            test(page) {
                if (page != "conversation") await { verify(page) }
                // Android can call the page hidden for as long as the keyboard is open. It is checked once that is closed.
                else await { ime() && (verify(page) || current?.page == page && unreadable?.startsWith("page name missing") == true) }
            }
            if (page == "conversation") {
                test("conversation dismiss keyboard") { back() && await { !ime() && verify(page) } }
            }
            if (page == "messages") {
                navigate("shared")
                test("shared") { await { verify("shared") } }
                if (app == "instagram") {
                    navigate("keyboard")
                    test("shared comment keyboard") { await { ime() && verify("keyboard") } }
                    test("dismiss comment keyboard") { back() && await { !ime() && verify("keyboard") } }
                    test("return to shared") { back() && await { verify("shared") } }
                    navigate("next")
                    test("next Reel") { await { verify("next") } }
                }
                test("video Back to messages") { back() && await { verify("messages") } }
            }
            test("$page Back") { back() && await { snapshot("menu") != null } }
        }
    }

    private fun overlay() = ui.windows.any {
        it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY &&
            it.root?.packageName?.toString() == "app.dimmer.debug"
    }

    /** Optional second pass with the actual debug service enabled and all supported sections blocked. */
    private fun checkService() {
        val direct = sections.getValue(app).firstOrNull { page ->
            expected(page).any { escape(it) == Escape.GO_BACK }
        }
        if (direct != null && only == null) {
            // Not straight from another controlled app, where Dimmer takes it for a link and goes back there.
            ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            await { current == null }
            SystemClock.sleep(3_000)
            lastOpened = null
            val opened = SystemClock.elapsedRealtime()
            launch(direct)
            // The app opened on it, so Back would close the app every time.
            // This is the first thing a freshly started Dimmer draws. On a phone kept busy on purpose that alone can
            // take 9 seconds in a debug build, so the limit is longer there and the time is reported.
            val covered = await(stable = true, limit = if (slow) 20_000 else 10_000) { current?.page == direct && overlay() }
            val seconds = "%.1f".format(Locale.ROOT, (SystemClock.elapsedRealtime() - opened) / 1_000f)
            test("service direct $direct is covered within $seconds s") { covered }
        }
        for (page in sections.getValue(app) + safePages + if (app == "instagram") listOf("keyboard") else emptyList()) {
            if (only != null && page != only) continue
            if (current?.page != "menu") launch("menu")
            test("service $page") {
                if (!await { snapshot("menu") != null && !overlay() }) return@test false
                lastOpened = null
                if (page == "shared" || page == "keyboard" || page == "next") {
                    navigate("messages")
                    if (!await { snapshot("messages") != null && !overlay() }) return@test false
                    if (page != "shared") {
                        navigate("shared")
                        if (!await(stable = true) { snapshot("shared") != null && !overlay() }) return@test false
                    }
                }
                val previous = if (page == "next") "messages" else "menu"
                val escape = expected(page).firstOrNull()?.let(::escape)
                // Dimmer doesn't know the menu. It goes back to such a page only when the app has been open for 5 seconds.
                if (escape == Escape.GO_BACK) SystemClock.sleep(6_000)
                navigate(page)
                when (escape) {
                    Escape.GO_BACK -> await { lastOpened == page && snapshot(previous) != null && !overlay() }
                    Escape.COVER -> await { current?.page == page && overlay() }
                    // Android can call a page hidden for as long as the keyboard is open, so there it needn't be readable.
                    null -> await(stable = true) {
                        !overlay() && if (page in listOf("conversation", "keyboard")) {
                            current?.page == page && ime()
                        } else {
                            snapshot(page) != null
                        }
                    }
                }
            }
        }
    }
}
