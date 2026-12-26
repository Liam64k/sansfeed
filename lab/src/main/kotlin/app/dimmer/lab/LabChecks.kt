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
import android.view.InputDevice
import android.view.MotionEvent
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
    @Volatile private var ownWindow = false
    private var live = false
    /** The other live pass: following only is on and buttons are hidden, and no page is blocked. */
    private var extras = false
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
        extras = arguments?.getString("live") == "extras"
        live = extras || arguments?.getString("live") == "1"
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
                    event.packageName?.toString() == targetContext.packageName && event.className?.toString() in ownActivity.values) {
                    ownWindow = true
                }
            }
            // A first start takes over 5 seconds on a busy virtual phone and says nothing about the checks.
            launch("menu")
            test("starts") { await(limit = 20_000) { snapshot("menu") != null } }
            when { extras -> checkExtras(); live -> checkService(); else -> walk() }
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
        if ("$app $page" in ownActivity) ownWindow = false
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
        if (activity.javaClass.name in ownActivity.values && !ownWindow) return no("no window of its own")
        var seen = false
        var complete = true
        val rawIds = mutableSetOf<String>()
        fun read(node: AccessibilityNodeInfo): ScreenNode {
            node.viewIdResourceName?.let(rawIds::add)
            // Dimmer reads this one title as well, because it has no description.
            val label = (node.contentDescription ?: node.text.takeIf { node.viewIdResourceName?.endsWith(":id/title_text") == true })?.toString()
            if (label == "Lab $page" && node.isVisibleToUser) seen = true
            return ScreenNode(
                viewId = node.viewIdResourceName?.substringAfter(":id/"),
                className = node.className?.toString(),
                label = label,
                bounds = Rect().apply { node.getBoundsInScreen(this) }.bounds(),
                visible = node.isVisibleToUser,
                selected = node.isSelected,
                scrollable = node.isScrollable,
                clickable = node.isClickable,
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
                "home", "following" -> listOf("home_screen_surface", "feed_lazy_column")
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

    /** The pages and feeds Dimmer should recognise, without the buttons in the bar. */
    private fun expected(page: String): Set<Section> = when {
        page !in sections.getValue(app) -> emptySet()
        page == following[app]?.first -> setOf(home, Section.entries.single { it.app == social && it.kind == SectionKind.SUGGESTED })
        page == following[app]?.second -> if (app == "youtube") emptySet() else setOf(home)
        page == "viewer" || page == "next" -> setOf(Section.INSTAGRAM_REELS)
        else -> setOf(Section.valueOf("${social.name}_${page.uppercase()}"))
    }
    private val home get() = social.sections.first()

    private fun escape(section: Section) = when {
        section.kind == SectionKind.SUGGESTED -> Escape.TAP
        section in setOf(
            Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.FACEBOOK_REELS, Section.FACEBOOK_STORIES,
            Section.FACEBOOK_MARKETPLACE, Section.YOUTUBE_SHORTS, Section.TIKTOK_LIVE, Section.SNAPCHAT_SPOTLIGHT,
            Section.SNAPCHAT_DISCOVER, Section.SNAPCHAT_MAP, Section.REDDIT_VIDEOS,
        ) -> Escape.GO_BACK
        else -> Escape.COVER
    }

    /** The buttons that can be hidden and where they are now. */
    private fun buttons(): Map<Section, Bounds> {
        val opens = mapOf(Section.INSTAGRAM_REELS_BUTTON to "reels", Section.YOUTUBE_SHORTS_BUTTON to "shorts",
            Section.SNAPCHAT_SPOTLIGHT_BUTTON to "spotlight", Section.SNAPCHAT_MAP_BUTTON to "map",
            Section.X_EXPLORE_BUTTON to "search", Section.FACEBOOK_REELS_BUTTON to "reels")
        return social.sections.mapNotNull { section ->
            current?.barButtons?.get(opens[section])?.let { button ->
                val at = IntArray(2).also(button::getLocationOnScreen)
                section to Bounds(at[0], at[1], at[0] + button.width, at[1] + button.height)
            }
        }.toMap()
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
        val all = detector.detect(screen)
        val (found, hits) = all.partition { it.section.kind == SectionKind.BUTTON }
        val wanted = expected(page)
        if (hits.map { it.section }.toSet() != wanted) return false
        if (hits.any { it.escape != escape(it.section) || (it.escape == Escape.TAP) != (it.tap != null) ||
                (it.section !in setOf(Section.FACEBOOK_STORIES, Section.TIKTOK_LIVE) && it.region?.isEmpty != false) }) return false
        // While something is typed or a panel is open, a button may be left alone. A wrong place never is right.
        val shown = buttons()
        if (found.any { shown[it.section] != it.region }) return false
        if (page in sections.getValue(app) && found.size != shown.size) return false
        fun decide(vararg kinds: SectionKind) = engine.decide(EngineInput(social,
            AppSettings(social.sections.filter { it.kind in kinds }.associateWith { SectionMode.BLOCK }), all))
        val pages = decide(SectionKind.PAGE).action
        val blocked = wanted.filter { it.kind == SectionKind.PAGE }
        val pagesRight = when (pages) {
            Action.None -> blocked.isEmpty()
            is Action.GoBack -> blocked == listOf(pages.section)
            is Action.Cover -> pages.areas.map { it.section } == blocked
            is Action.Tap -> false
        }
        val extra = decide(SectionKind.SUGGESTED, SectionKind.BUTTON)
        return pagesRight && (extra.action is Action.Tap) == (wanted.size > blocked.size) &&
            extra.buttons.map { it.section }.toSet() == found.map { it.section }.toSet()
    }

    private fun policy(page: String) {
        val hits = snapshot(page)?.let(detector::detect).orEmpty()
        test("engine allows what isn't blocked") {
            hits.isNotEmpty() && engine.decide(EngineInput(social, AppSettings(), hits)) == Decision.NOTHING
        }
        test("engine greyscale") {
            GreyscaleMode.entries.all { mode ->
                val grey = mode == GreyscaleMode.WHOLE_APP || mode == GreyscaleMode.SHORT_VIDEOS && hits.any { it.section.isShortVideo }
                engine.decide(EngineInput(social, AppSettings(greyscale = mode), hits)).greyscale == grey
            }
        }
    }

    private fun walk() {
        val pages = sections.getValue(app)
        val direct = pages.firstOrNull { expected(it).any { s -> escape(s) == Escape.GO_BACK } } ?: pages.first()
        launch(direct)
        test("direct $direct") { await { verify(direct) } }
        policy(direct)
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

    /** Where Dimmer has something on screen. */
    private fun overlays() = ui.windows.filter {
        it.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && it.root?.packageName?.toString() == "app.dimmer.debug"
    }.map { window -> Rect().also(window::getBoundsInScreen).bounds() }
    private fun overlay() = overlays().isNotEmpty()

    private fun press(at: Bounds) {
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.left + at.width / 2f, at.top + at.height / 2f, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            ui.injectInputEvent(event, true)
            event.recycle()
        }
    }

    /** Third pass, with following only on and every button hidden that can be. */
    private fun checkExtras() {
        fun onlyButtonsCovered() = overlays().toSet() == buttons().values.toSet()
        following[app]?.let { (suggested, followed) ->
            for (direct in listOf(true, false)) {
                // Each from outside the app. Within one visit Dimmer opens Instagram's menu only once.
                ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                await { current == null }
                SystemClock.sleep(3_000)
                if (direct) {
                    launch(suggested)
                } else {
                    launch("menu")
                    await { snapshot("menu") != null }
                    navigate(suggested)
                }
                test("following only, ${if (direct) "app opens on" else "later"} $suggested") {
                    await(stable = true) { current?.page == followed && snapshot(followed) != null && onlyButtonsCovered() }
                }
            }
        }
        val page = sections.getValue(app).first { it != following[app]?.first }
        launch(page)
        test("hidden buttons on $page") { await(stable = true) { current?.page == page && onlyButtonsCovered() } }
        for ((section, place) in buttons()) test("$section can't be pressed") {
            press(place)
            SystemClock.sleep(1_000)
            current?.page == page
        }
        launch("menu")
        test("nothing covered without the bar") { await(stable = true) { snapshot("menu") != null && !overlay() } }
    }

    /** Optional second pass with the actual debug service enabled and every page blocked. */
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
                val escape = expected(page).firstOrNull { it.kind == SectionKind.PAGE }?.let(::escape)
                // Dimmer doesn't know the menu. It goes back to such a page only when the app has been open for 5 seconds.
                if (escape == Escape.GO_BACK) SystemClock.sleep(6_000)
                navigate(page)
                when (escape) {
                    Escape.GO_BACK -> await { lastOpened == page && snapshot(previous) != null && !overlay() }
                    Escape.COVER -> await { current?.page == page && overlay() }
                    Escape.TAP -> false // Not a page.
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
