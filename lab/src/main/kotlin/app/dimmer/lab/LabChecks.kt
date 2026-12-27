package app.dimmer.lab

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.recyclerview.widget.RecyclerView
import app.dimmer.core.engine.*
import app.dimmer.core.model.*
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.screen.*
import kotlin.math.abs

/** The longest a blocked page may stay open, in milliseconds. */
private const val LEAVE_LIMIT = 1_500L
/** The same when the app starts on it, which includes starting the app. */
private const val LEAVE_START_LIMIT = 3_000L
/** The longest a blocked feed may be visible after its page opens, by a tab and when the app starts on it. */
private const val BLANK_LIMIT = 1_000L
private const val BLANK_START_LIMIT = 3_000L
/** The same for the app's own colour, which Dimmer has to see first. */
private const val COLOUR_LIMIT = 3_000L
/** The longest a feed may show through while it moves. */
private const val GAP_LIMIT = 200L
private const val GUARD_LIMIT = 1_500L
private const val FOLLOWING_LIMIT = 5_000L
/** How long to wait for something that is late, to tell late from never. */
private const val PATIENCE = 8_000L

/** Self-instrumentation in the debug-only Lab APK. Never read text or inspect another app's children. */
class LabChecks : Instrumentation() {
    private lateinit var ui: UiAutomation
    private lateinit var social: SocialApp
    private val app get() = social.name.lowercase()
    private val detector by lazy { RuleDetector(RuleSet.bundled()) }
    private val engine = DefaultDecisionEngine()
    private var failures = 0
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
    /** What went wrong in the running check, if it knows. */
    private var fault: String? = null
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

    private fun test(name: String, detail: () -> String = { "" }, condition: () -> Boolean) {
        fault = null
        val pass = try { condition() } catch (e: Exception) { fault = e.javaClass.simpleName; false }
        val note = if (outdated > 0) " (old copy $outdated times)" else ""
        outdated = 0
        report(name + detail() + (if (pass) "" else " (${fault?.let { "$it, " }.orEmpty()}${state()})") + note, pass)
    }

    /** Checks and reports how many milliseconds something took. [measure] gives null when it didn't happen at all. */
    private fun timed(name: String, limit: Long, measure: () -> Long?) {
        val most = patient(limit)
        var took: Long? = null
        test(name, { ": ${took?.let { "$it ms" } ?: "never"}, limit $most ms" }) {
            took = measure()
            took.let { it != null && it <= most }
        }
    }

    /** A phone that is kept busy on purpose gets more time. */
    private fun patient(millis: Long) = if (slow) millis * 5 else millis

    /** What is on screen when a check fails. Only names of this app's own pages. */
    private fun state() = try {
        val page = current?.page ?: "other app"
        val keyboard = if (ime()) ", keyboard" else ""
        val cover = overlays().takeIf { it.isNotEmpty() }?.let { ", Dimmer at ${it.map(::describe)}" }.orEmpty()
        val started = SystemClock.elapsedRealtime()
        current?.page?.let { snapshot(it) }
        val read = "${unreadable ?: "page readable"} in ${SystemClock.elapsedRealtime() - started} ms"
        "$page$keyboard$cover, $read"
    } catch (_: Exception) { "screen unknown" }
    private fun describe(at: Bounds) = "${at.left},${at.top} ${at.width}x${at.height}"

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
    /** To the phone's home screen, so that what opens next isn't part of the same visit. */
    private fun leaveApp() {
        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        await(stable = true) { outside() && overlays().isEmpty() }
    }
    private fun outside() = current == null &&
        ui.rootInActiveWindow?.packageName?.let { it != targetContext.packageName } == true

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
        page in listOf("viewer", "next", "shared") -> setOf(Section.INSTAGRAM_REELS)
        else -> Section.valueOf("${social.name}_${page.uppercase()}").let { if (it == Section.SNAPCHAT_STORIES) setOf(it, Section.SNAPCHAT_DISCOVER_TILES) else setOf(it) }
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

    /** The buttons that can be hidden, by the page each opens. */
    private val hideable by lazy { mapOf(Section.INSTAGRAM_REELS_BUTTON to "reels", Section.YOUTUBE_SHORTS_BUTTON to "shorts",
        Section.SNAPCHAT_SPOTLIGHT_BUTTON to "spotlight", Section.SNAPCHAT_MAP_BUTTON to "map",
        Section.X_EXPLORE_BUTTON to "search", Section.FACEBOOK_REELS_BUTTON to "reels").filterKeys { it.app == social } }
    /** The buttons that do nothing while their page is blocked. X Explore can only be hidden, its page has no rule. */
    private val guarded by lazy { hideable.values.filter { it in sections.getValue(app) } }

    /** The buttons that can be hidden and where they are now. */
    private fun buttons(): Map<Section, Bounds> = hideable.mapNotNull { (section, page) ->
        current?.barButtons?.get(page)?.let { section to it.onScreen() }
    }.toMap()

    private fun View.onScreen(): Bounds {
        val at = IntArray(2).also(::getLocationOnScreen)
        return Bounds(at[0], at[1], at[0] + width, at[1] + height)
    }

    /** Everything between the app's own bars on a page with a feed, or null. */
    private fun feedArea(): Bounds? = current?.feedParts?.map { it.onScreen() }?.filterNot { it.isEmpty }?.reduceOrNull { a, b ->
        Bounds(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }

    /** What is left of this area without [others]. */
    private fun Bounds.without(others: List<Bounds>): List<Bounds> = others.fold(listOf(this)) { left, other ->
        left.flatMap { part ->
            val hole = part.within(other)
            if (hole.isEmpty) listOf(part) else listOf(
                part.copy(bottom = hole.top), part.copy(top = hole.bottom),
                part.copy(top = hole.top, bottom = hole.bottom, right = hole.left),
                part.copy(top = hole.top, bottom = hole.bottom, left = hole.right),
            ).filterNot { it.isEmpty }
        }
    }

    /** The button in the bar that leads out of a blocked page, by the page it opens. Null where there is none. */
    private fun homeButtonOn(page: String) = homePages[app]?.takeIf { page in tabPages.getValue(app) }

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
        if (hits.any { it.escape != escape(it.section) || it.escape == Escape.TAP && it.tap == null ||
                it.escape == Escape.GO_BACK && it.tap?.bounds != homeButtonOn(page)?.let { home -> current?.barButtons?.get(home)?.onScreen() } ||
                (it.section !in setOf(Section.FACEBOOK_STORIES, Section.TIKTOK_LIVE) && it.region?.isEmpty != false) }) return false
        // While something is typed or a panel is open, a button may be left alone. A wrong place never is right.
        val shown = buttons()
        if (found.any { shown[it.section] != it.region }) return false
        if (page in sections.getValue(app) && found.size != shown.size) return false
        fun decide(vararg kinds: SectionKind) = engine.decide(EngineInput(social,
            AppSettings(social.sections.filter { it.kind in kinds }.associateWith { SectionMode.BLOCK }), all))
        val pageBlocks = decide(SectionKind.PAGE)
        val pages = pageBlocks.action
        val blocked = wanted.filter { it.kind == SectionKind.PAGE }
        val pagesRight = when (pages) {
            Action.None -> blocked.isEmpty()
            is Action.Leave -> blocked == listOf(pages.section)
            is Action.Cover -> {
                val area = feedArea()
                val regions = pages.areas.map { it.region }
                pages.areas.map { it.section }.toSet() == blocked.toSet() && pages.areas.all { it.style == CoverStyle.BLANK } &&
                    area != null && area.without(regions).isEmpty() && regions.all { it.without(listOf(area)).isEmpty() }
            }
            is Action.Tap -> false
        }
        val guards = pageBlocks.buttons
        if (guards.any { it.style != CoverStyle.GUARD || it.region !in shown.values }) return false
        // On a page that is being left it doesn't matter.
        if (pages !is Action.Leave && guarded.isNotEmpty() && guards.size != found.size) return false
        val extra = decide(SectionKind.SUGGESTED, SectionKind.BUTTON)
        return pagesRight && (extra.action is Action.Tap) == (wanted.size > blocked.size) &&
            extra.buttons.map { it.section }.toSet() == found.map { it.section }.toSet() &&
            extra.buttons.all { it.style == CoverStyle.BLANK }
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
        checkImitation()
        launch("menu")
        for (page in (pages + safePages(app)) - "next" - "shared") {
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

    /** The live checks prove nothing if a feed looks blank by itself, or if a tab opens a new activity. */
    private fun checkImitation() {
        val feed = sections.getValue(app).first { expected(it).any { s -> escape(s) == Escape.COVER } }
        launch(feed)
        test("$feed isn't blank by itself") {
            await { verify(feed) } && flatColour(feedArea()!!) == null
        }
        val tabs = tabPages[app] ?: return
        launch(restingPage)
        await { snapshot(restingPage) != null }
        val activity = current
        for (page in tabs - "draft" - restingPage + restingPage) {
            test("tab $page stays in the same activity") {
                pressTab(page) && await { verify(page) } && current === activity
            }
        }
    }

    /** A page with the bar and without anything to block. */
    private val restingPage get() = if (app == "snapchat") "messages" else "profile"

    // Which windows are Dimmer's. Asking for the owner each time would slow the measuring down.
    private val owners = mutableMapOf<Int, Boolean>()

    /** Where Dimmer has something on screen. */
    private fun overlays() = ui.windows.filter { window ->
        window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && (owners[window.id]
            ?: window.root?.packageName?.let { it.toString() == "app.dimmer.debug" }?.also { owners[window.id] = it }
            // A window that has just opened or closes has no content to ask.
            ?: true)
    }.map { window -> Rect().also(window::getBoundsInScreen).bounds() }

    /** What Dimmer has on screen that is more than a button. */
    private fun pageCovers(): List<Bounds> {
        val screen = targetContext.resources.displayMetrics
        return overlays().filter { it.width > screen.widthPixels * 0.35 || it.height > screen.heightPixels * 0.15 }
    }

    /** The whole feed is covered, and neither of the app's bars. */
    private fun isBlank(): Boolean {
        val area = feedArea() ?: return false
        val covers = overlays()
        val buttons = buttons().values.toList()
        return area.without(covers).isEmpty() &&
            covers.all { cover -> cover.without(listOf(area)).isEmpty() || cover.without(buttons).isEmpty() }
    }

    private fun screenshot(): Bitmap? = ui.takeScreenshot()?.let {
        if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it
    }

    /** The colour of an area if every pixel has the same one. */
    private fun flatColour(area: Bounds): Int? {
        val pixels = IntArray(area.width * area.height)
        screenshot()?.getPixels(pixels, 0, area.width, area.left, area.top, area.width, area.height) ?: return null
        return pixels.first().takeIf { first -> pixels.all { it == first } }
    }

    /** Colours can be off by a step or two after Android has converted them. */
    private fun isAppColour(colour: Int?): Boolean {
        val wanted = current?.background ?: return false
        fun near(part: (Int) -> Int) = colour != null && abs(part(colour) - part(wanted)) <= 2
        val same = near(Color::red) && near(Color::green) && near(Color::blue)
        fault = if (same) null else "${colour?.let { "#%06x".format(it and 0xffffff) } ?: "several colours"} instead of #%06x".format(wanted and 0xffffff)
        return same
    }

    /** One finger on the screen, from [down] to [up]. */
    private inner class Finger {
        private val since = SystemClock.uptimeMillis()
        private fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(since, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            ui.injectInputEvent(event, true)
            event.recycle()
        }
        fun down(x: Float, y: Float) = send(MotionEvent.ACTION_DOWN, x, y)
        fun move(x: Float, y: Float) = send(MotionEvent.ACTION_MOVE, x, y)
        fun up(x: Float, y: Float) = send(MotionEvent.ACTION_UP, x, y)
    }

    private fun press(at: Bounds) = Finger().run {
        val x = at.left + at.width / 2f
        val y = at.top + at.height / 2f
        down(x, y)
        up(x, y)
    }

    /** A real touch on a button in the bar, as soon as the page is there. */
    private fun pressTab(page: String): Boolean {
        val ready = await { current?.hasWindowFocus() == true && current?.barButtons?.get(page)?.onScreen()?.isEmpty == false }
        if (ready) press(current!!.barButtons.getValue(page).onScreen()) else fault = "no $page button"
        return ready
    }

    /** What a real touch on [view] gets to, while the app only notes its presses. */
    private fun touch(view: View?): String? {
        val at = view?.onScreen()?.takeUnless { it.isEmpty } ?: return null
        LabLog.holdStill = true
        try {
            LabLog.pressed = null
            press(at)
            waitForIdleSync()
            return LabLog.pressed
        } finally {
            LabLog.holdStill = false
        }
    }

    /** Asks again without a pause until [done], much more often than [await], for measuring. */
    private fun poll(limit: Long = patient(PATIENCE), done: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + limit
        while (!done()) {
            if (SystemClock.elapsedRealtime() > deadline) return false
            SystemClock.sleep(5)
        }
        return true
    }

    /** With every button hidden that can be, following only on where the app has that, and no page blocked. */
    private fun checkExtras() {
        fun onlyButtonsCovered() = overlays().toSet() == buttons().values.toSet()
        following[app]?.let { (suggested, followed) ->
            for (direct in listOf(true, false)) {
                // Each from outside the app. Within one visit Dimmer opens Instagram's menu only once.
                leaveApp()
                if (!direct) {
                    launch("menu")
                    await { snapshot("menu") != null }
                }
                timed("following only, ${if (direct) "app opens on" else "later"} $suggested", FOLLOWING_LIMIT) {
                    val before = LabLog.visits.size
                    if (direct) launch(suggested) else navigate(suggested)
                    val there = await(stable = true) { current?.page == followed && snapshot(followed) != null && onlyButtonsCovered() }
                    val visits = LabLog.visits.drop(before)
                    val from = visits.firstOrNull { it.page == suggested }?.from
                    val to = visits.firstOrNull { it.page == followed }?.from
                    if (there && from != null && to != null) to - from else null
                }
            }
        }
        if (hideable.isEmpty()) return
        val page = sections.getValue(app).first { it != following[app]?.first && it !in guarded }
        launch(page)
        for (section in hideable.keys) timed("$section is only the app's background", COLOUR_LIMIT) {
            val blank = poll { current?.page == page && onlyButtonsCovered() && isAppColour(flatColour(buttons().getValue(section))) }
            if (blank) LabLog.open?.let { SystemClock.elapsedRealtime() - it.from } else null
        }
        test("only hidden buttons are covered on $page") { await(stable = true) { current?.page == page && onlyButtonsCovered() } }
        for ((section, target) in hideable) {
            test("$section can't be pressed") { touch(current!!.barButtons.getValue(target)) == null }
        }
        checkOtherButtons(page, hideable.values)
        launch("menu")
        test("nothing covered without the bar") { await(stable = true) { snapshot("menu") != null && overlays().isEmpty() } }
    }

    private fun checkOtherButtons(page: String, dead: Collection<String>) = test("other tabs and top bar on $page take a touch") {
        val activity = current!!
        val deaf = (activity.barButtons.keys - dead.toSet()).filter { touch(activity.barButtons[it]) != it } +
            listOfNotNull(activity.topButton?.takeIf { touch(it) == null }?.let { "top bar" })
        if (deaf.isNotEmpty()) fault = "no touch on $deaf"
        deaf.isEmpty()
    }

    /** With the actual debug service on and every page blocked. */
    private fun checkService() {
        val pages = (sections.getValue(app) + safePages(app)).filter { only == null || it == only }
        val ways = pages.groupBy { page -> expected(page).firstOrNull { it.kind == SectionKind.PAGE }?.let(::escape) }
        leaveApp()
        for (page in ways[Escape.GO_BACK].orEmpty()) checkLeaving(page)
        val feeds = ways[Escape.COVER].orEmpty()
        // Light last, because the other checks go on with that.
        if (feeds.isNotEmpty()) for (night in listOf(true, false)) {
            shell("cmd uimode night ${if (night) "yes" else "no"}")
            for (page in feeds) {
                checkBlank(page, night)
                if (!night) checkStaysBlank(page)
            }
        }
        if (guarded.isNotEmpty() && (only == null || only in guarded)) checkGuards()
        for (page in ways[null].orEmpty()) checkFree(page)
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun openMenu(): Boolean {
        if (current?.page != "menu") launch("menu")
        return await { snapshot("menu") != null && overlays().isEmpty() }.also { if (!it) fault = "menu didn't open" }
    }

    /** A blocked page, opened in every way there is. */
    private fun checkLeaving(page: String) {
        val home = homeButtonOn(page)
        // Opened in a chat. Back once leads there, a second one or the Home button would lead away from it.
        if (page == "shared" || page == "next") {
            for (chat in listOf("messages", "conversation")) timed("$page is left, back to $chat", LEAVE_LIMIT) {
                if (openMessage(chat)) leave(page, chat) { navigate(page) } else null
            }
            return
        }
        timed("$page is left from another page", LEAVE_LIMIT) {
            if (openMenu()) leave(page, home ?: "menu") { navigate(page) } else null
        }
        leaveApp()
        timed("$page is left as the first page", LEAVE_START_LIMIT) { leave(page, home) { launch(page) } }
        if (home == null) return
        launch(restingPage)
        timed("$page is left after its tab", LEAVE_LIMIT) {
            if (!await(stable = true) { snapshot(restingPage) != null && pageCovers().isEmpty() }) return@timed null
            leave(page, home) {
                // Touches don't get through to a guarded button, but a screen reader or a touch before the guard is up does.
                if (page in guarded) runOnMainSync { current?.barButtons?.get(page)?.performClick() } else pressTab(page)
            }
        }
    }

    /**
     * How long [page] stayed open. Null if that never ended, if anything covered it meanwhile, if it came back, or if the
     * user didn't end up on [end], which is null for outside the app.
     */
    private fun leave(page: String, end: String?, enter: () -> Unit): Long? {
        val before = LabLog.visits.size
        fun stays() = LabLog.visits.drop(before).filter { it.page == page }
        enter()
        var covered = false
        val left = poll {
            // Only counts if the page was open before and after looking for covers.
            val stay = LabLog.open?.takeIf { it.page == page }
            if (pageCovers().isNotEmpty() && stay != null && stay.until == null) covered = true
            covered || stays().firstOrNull()?.until != null
        }
        fault = when {
            covered -> "a cover over the page"
            !left -> if (stays().isEmpty()) "the page never opened" else "the page was never left"
            !await(stable = true) {
                (if (end == null) outside() else current?.page == end) &&
                    pageCovers().all { cover -> feedArea()?.let { cover.without(listOf(it)).isEmpty() } == true }
            } -> "didn't end on ${end ?: "the phone's home screen"} without anything over it"
            stays().size > 1 -> "the page came back"
            else -> return stays().first().run { until!! - from }
        }
        return null
    }

    private fun checkBlank(page: String, night: Boolean) {
        val look = if (night) "dark" else "light"
        launch(page)
        timed("$page is covered in $look", BLANK_START_LIMIT) { untilBlank(page, night) }
        // At first a cover may have a usual colour. Taking and reading a screenshot is part of this time.
        timed("$page is only the app's $look background", COLOUR_LIMIT) {
            untilBlank(page, night) { isAppColour(flatColour(feedArea()!!)) }
        }
        test("$page stays covered in $look") { await(stable = true) { current?.page == page && isBlank() } }
    }

    /** How long after [page] opened its feed was gone. */
    private fun untilBlank(page: String, night: Boolean? = null, also: () -> Boolean = { true }): Long? {
        var opened: LabLog.Visit? = null
        val blank = poll {
            opened = LabLog.open?.takeIf { it.page == page && (night == null || current?.dark == night) }
            opened != null && isBlank() && also()
        }
        return if (blank) SystemClock.elapsedRealtime() - opened!!.from else null
    }

    private fun checkStaysBlank(page: String) {
        checkOtherButtons(page, guarded)
        feedList()?.let { list ->
            timed("$page while it scrolls, longest gap", GAP_LIMIT) { longestGap(20) { runOnMainSync { list.scrollBy(0, 200) } } }
        }
        timed("$page while a finger drags, longest gap", GAP_LIMIT) {
            val area = feedArea() ?: return@timed null
            val x = area.left + area.width / 2f
            fun y(step: Int) = area.top + area.height * (0.8f - step * 0.03f)
            val before = feedList()?.computeVerticalScrollOffset()
            LabLog.pressed = null
            val finger = Finger()
            finger.down(x, y(0))
            val gap = longestGap(20) { finger.move(x, y(it)) }
            finger.up(x, y(20))
            waitForIdleSync()
            if (feedList()?.computeVerticalScrollOffset() == before && LabLog.pressed == null) gap
            else null.also { fault = "the feed took the touch" }
        }
        if (current?.barButtons?.containsKey(page) != true) return
        val back = mutableListOf<Long>()
        val away = mutableListOf<Long>()
        timed("$page after switching tabs, slowest of 3", BLANK_LIMIT) {
            repeat(3) {
                if (!pressTab(restingPage)) return@timed null
                if (!poll { LabLog.open?.page == restingPage && pageCovers().isEmpty() }) {
                    fault = "the cover stayed on $restingPage"
                    return@timed null
                }
                away += SystemClock.elapsedRealtime() - LabLog.open!!.from
                // Elsewhere a tab opens an activity, and Back shows the feed again.
                if (!(if (app in homePages) pressTab(page) else back())) return@timed null
                back += untilBlank(page) ?: return@timed null
            }
            back.max()
        }
        timed("cover of $page is gone from $restingPage, slowest of 3", BLANK_LIMIT) { away.maxOrNull() }
    }

    private fun feedList(): RecyclerView? {
        fun find(view: View): RecyclerView? = view as? RecyclerView
            ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return current?.feedParts?.firstNotNullOfOrNull(::find)
    }

    /** The longest time in a row that the feed wasn't covered during [steps] and just after, while Dimmer catches up. */
    private fun longestGap(steps: Int, step: (Int) -> Unit): Long {
        val end = SystemClock.elapsedRealtime() + 1_000
        var longest = 0L
        var since: Long? = null
        var done = 0
        while (done < steps || SystemClock.elapsedRealtime() < end) {
            if (done < steps) step(++done)
            val now = SystemClock.elapsedRealtime()
            val blank = isBlank()
            if (!blank && since == null) since = now
            since?.let { longest = maxOf(longest, SystemClock.elapsedRealtime() - it) }
            if (blank) since = null
        }
        return longest
    }

    /** The buttons of blocked pages look as always and do nothing. */
    private fun checkGuards() {
        val feed = sections.getValue(app).first { expected(it).any { s -> escape(s) == Escape.COVER } }
        for (page in listOf(restingPage, feed)) {
            launch(page)
            for (target in guarded) {
                // From the page's opening for the first one. The others are asked later, so theirs can only be too long.
                timed("$target button on $page does nothing", GUARD_LIMIT) {
                    var opened: LabLog.Visit? = null
                    val dead = poll {
                        opened = LabLog.open?.takeIf { it.page == page }
                        val button = current?.barButtons?.get(target)
                        opened != null && current?.hasWindowFocus() == true && button != null && !button.onScreen().isEmpty &&
                            touch(button) == null
                    }
                    if (dead) SystemClock.elapsedRealtime() - opened!!.from else null
                }
                test("$target button on $page still does nothing, and looks as always") {
                    val button = current!!.barButtons.getValue(target)
                    await(stable = true, limit = 3_000) { touch(button) == null }.also { if (!it) fault = "it takes touches" } &&
                        (flatColour(button.onScreen()) == null).also { if (!it) fault = "it is blank" }
                }
            }
            checkOtherButtons(page, guarded)
        }
    }

    /** The page that a message is opened from. Android can call it hidden for as long as its keyboard is open. */
    private fun openMessage(chat: String = "messages"): Boolean = openMenu() && run {
        navigate(chat)
        await(stable = true) {
            pageCovers().isEmpty() && if (chat == "conversation") current?.page == chat && ime() else snapshot(chat) != null
        }.also { if (!it) fault = "$chat didn't open" }
    }

    /** Nothing covers or closes a page that isn't blocked. */
    private fun checkFree(page: String) = test("$page is left alone") {
        val ready = when (page) {
            "shared", "photo", "video" -> openMessage()
            else -> openMenu()
        }
        if (!ready) return@test false
        navigate(page)
        await(stable = true) {
            // Android can call a page hidden for as long as the keyboard is open, so there it needn't be readable.
            pageCovers().isEmpty() && if (page == "conversation") current?.page == page && ime()
                else snapshot(page) != null
        }
    }
}
