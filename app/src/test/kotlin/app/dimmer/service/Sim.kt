package app.dimmer.service

import app.dimmer.AppGraph
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Schedules
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapTarget
import app.dimmer.core.screen.within
import app.dimmer.data.SettingsStore
import app.dimmer.data.Stretch
import app.dimmer.data.Use
import app.dimmer.data.UsageStore
import app.dimmer.overlay.CoverOverlay
import app.dimmer.overlay.CoveredApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext

private val rules = RuleDetector(RuleSet.bundled())
/** Pages that are left. The others are covered. */
private val LEFT = setOf(
    Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.YOUTUBE_SHORTS, Section.SNAPCHAT_SPOTLIGHT, Section.SNAPCHAT_DISCOVER,
    Section.SNAPCHAT_MAP, Section.FACEBOOK_REELS, Section.FACEBOOK_MARKETPLACE, Section.FACEBOOK_STORIES,
    Section.TIKTOK_LIVE, Section.REDDIT_VIDEOS,
)
private val BARS = setOf("tab_bar", "pivot_row", "snap_bar", "fb_tabs", "tt_tabs", "x_tabs", "bottom_nav", "tabs_bottom_bar", "bottom_nav_bar")

/** How an app takes one tap, Back or Home. With [stalls] its main thread is busy, so it can't be read either. */
internal class Reaction(val millis: Long = 150, val stalls: Boolean = false, val ignored: Boolean = false)

/** How the next page is drawn. */
internal class Drawing(
    /** The bar already says so, but the page before it is still there. */
    val oldPageStays: Long = 0,
    /** Elements that come late, by key. */
    val late: (List<String>) -> Set<String> = { emptySet() },
    val lateFor: Long = 0,
    /** Android reports a new window as well. */
    val windowEvent: Boolean = false,
    /** Android's copy isn't updated. */
    val stale: Boolean = false,
)

/** A phone with real use: the real session, reader, search, rules and engine, with apps that behave like apps. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class Sim(
    models: List<Model>, settings: Map<SocialApp, AppSettings>,
    /** To read a page of which Android has no copy. */
    var readMillis: Long = 60,
    val variant: Model.Variant = Model.Variant(),
) {
    var react: () -> Reaction = { Reaction() }
    var draw: () -> Drawing = { Drawing() }
    var eventDelay: () -> Long = { 30 }
    /** How often a playing video reports a change, or null. */
    var videoEvery: Long? = 200

    class Broken(val rule: String, val at: Long, val what: String)
    val broken = mutableListOf<Broken>()
    /** Presses that crossed with something the user did a moment before. */
    var races = 0; var lates = 0
    val trace = mutableListOf<String>()
    fun say(what: String) { trace += "%7d %s".format(now, what) }
    fun fail(rule: String, what: String) { broken += Broken(rule, now, what); say("!!! $rule: $what") }

    val scheduler = TestCoroutineScheduler()
    val now get() = scheduler.currentTime
    private val problems = mutableListOf<Throwable>()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private fun newScope() = CoroutineScope(dispatcher + SupervisorJob() + CoroutineExceptionHandler { _, e -> problems += e })
    private val alarms = newScope()
    fun after(millis: Long, what: () -> Unit) { alarms.launch { delay(millis); what() } }

    // The reader's thread, which sleeps on the test's clock. Only one thread ever runs.

    private inner class Reader : CoroutineDispatcher() {
        private val mine = Semaphore(0)
        private val over = Semaphore(0)
        private val waiting = ArrayDeque<Runnable>()
        private var running = false
        private var done = false
        private var stopped = false
        private val thread = thread(isDaemon = true) {
            while (true) {
                mine.acquire()
                if (stopped) break
                waiting.first().run()
                done = true
                over.release()
            }
        }
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            waiting += block
            if (!running) { running = true; alarms.launch { go() } }
        }
        private fun go() {
            done = false
            mine.release(); over.acquire()
            if (!done) return
            waiting.removeFirst()
            if (waiting.isEmpty()) running = false else alarms.launch { go() }
        }
        fun sleep(millis: Long) {
            check(Thread.currentThread() == thread)
            alarms.launch { delay(millis); go() }
            over.release(); mine.acquire()
        }
        fun stop() { stopped = true; mine.release() }
    }
    private val reader = Reader()
    private var owed = 0.0
    private fun takes(millis: Double) {
        owed += millis
        if (owed >= 5) { val sleep = owed.toLong(); owed -= sleep; reader.sleep(sleep) }
    }

    // Apps

    inner class App(val model: Model) {
        val packageName = model.app.packages.first()
        var tab = model.start
        val stack = mutableListOf<Kind>()
        val top get() = stack.lastOrNull() ?: tab
        var isOpen = false
        var windowId = nextWindow++
        /** What is really on screen, which can lag behind [top]. */
        var root = El("root", SCREEN, id = null)
        private var live = mapOf<String, El>()
        private var plain = listOf<El>()
        var shownKind = model.start
        var version = 0
        /** When [top] last changed and by whom, and when what is on screen did. */
        var movedAt = 0L
        var movedBy = "start"
        var before = model.start
        var drawnAt = 0L
        var stalledUntil = 0L
            private set
        private var drawing = 0
        private val copy = mutableMapOf<String, El>()

        fun forget() = copy.clear()
        private var ignoredAt = -1_000_000L
        /** Nothing is still on its way. */
        var whole = false
            private set
        val content get() = model.content(shownKind, scrolled, ::blockedNow)
        /** How far the feed was scrolled down. */
        var scrolled = 0
        fun scrollTo(to: Int) { if (isOpen && shownKind == Kind.HOME && maxOf(0, to) != scrolled) { scrolled = maxOf(0, to); place(); after(eventDelay()) { copy.clear(); tellScroll(); report() } } }
        private fun tellScroll() { if (isOpen && screenOn && level == Listening.SCREEN) model.feedList?.let { live[it] }?.let { list -> session.onScroll(packageName) { Scrolled(list.bounds, true) } } }
        fun tabKey(kind: Kind) = model.tabKeys(variant)[model.tabs.indexOf(kind)]
        /** It did what Dimmer pressed, so there was no reason to close it. */
        val obeys get() = !homeIsDead && now - ignoredAt > 30_000

        fun reset() { tab = model.start; stack.clear() }

        fun input(by: String, stage: Boolean = true, effect: () -> Unit) {
            val r = react()
            if (r.ignored) { ignoredAt = now; return say("${model.name} ignores it") }
            val start = maxOf(now, stalledUntil)
            fun run(then: Long) {
                val old = top
                effect()
                if (top != old || stage) { before = old; movedAt = now; movedBy = by; say("${model.name} $old -> $top by $by, on screen in $then ms") }
                val mine = ++drawing
                after(then) { if (mine == drawing) show(draw(), mine) }
                alone = if (by == "user") 0 else alone
            }
            if (r.stalls) { stalledUntil = start + r.millis; after(stalledUntil - now) { run(0) } }
            else if (start == now) run(r.millis) else after(start - now) { run(r.millis) }
        }

        fun show(how: Drawing = Drawing(), mine: Int = ++drawing) {
            val kind = top
            if (kind != shownKind) reportsAfterPage.forEach { wait -> after(wait) { if (front == this) reportWindow() } }
            val under = stack.getOrNull(stack.size - 2) ?: tab
            val page = model.page(kind, under, tab, variant).filterNotNull()
            if (kind in model.ownWindow || shownKind in model.ownWindow && kind != shownKind) { windowId = nextWindow++; windowsChanged() }
            var wait = 0L
            if (how.oldPageStays > 0 && plain.isNotEmpty()) {
                val bars = page.flatMap { it.all() }.filter { it.key in BARS }.associateBy { it.key }
                set(plain.map { it.edit { e -> bars[e.key] ?: e }!! }, shownKind, how.stale)
                wait += how.oldPageStays
            }
            val late = if (how.lateFor > 0) how.late(page.flatMap { it.all() }.filter { it.id != null }.map { it.key }.distinct()) else emptySet()
            fun full() { set(page, kind, how.stale, how.windowEvent); whole = true }
            whole = false
            if (late.isEmpty()) { if (wait == 0L) full() else after(wait) { if (mine == drawing) full() }; return }
            fun partly() { say("${model.name} still lacks $late"); set(page.mapNotNull { it.edit { e -> e.takeUnless { e.key in late } } }, kind, how.stale, how.windowEvent) }
            if (wait == 0L) partly() else after(wait) { if (mine == drawing) partly() }
            after(wait + how.lateFor) { if (mine == drawing) full() }
        }

        private fun set(page: List<El>, kind: Kind, stale: Boolean, windowEvent: Boolean = false) {
            plain = page
            shownKind = kind
            if (drawnAt != now || true) drawnAt = now
            place()
            val wait = eventDelay()
            if (verbose) say("   $kind drawn, stale=$stale, told in $wait ms")
            after(wait) { if (!stale) copy.clear(); report(windowEvent) }
            after(wait + 60) { if (!stale) copy.clear(); report() }
        }

        /** Puts the page in the window as it is now. */
        fun place() {
            val window = boundsOf(this)
            fun x(v: Int) = window.left + v * window.width / SCREEN.width
            fun y(v: Int) = window.top + v * window.height / SCREEN.height
            val feed = model.feedList.takeIf { scrolled > 0 && shownKind == Kind.HOME }
            val page = if (feed == null) plain else plain.map { it.edit { e -> if (e.key == feed) e.scrolledBy(scrolled, model.trayTop) else e }!! }
            root = El("root", SCREEN, *page.toTypedArray(), id = null).edit { it.copy(it.kids, Bounds(x(it.bounds.left), y(it.bounds.top), x(it.bounds.right), y(it.bounds.bottom))) }!!
            live = root.all().associateBy { it.key }
            born = live.keys.associateWith { born[it] ?: version }
            perNode = 1.0 / live.size
            version++
        }
        private var perNode = 0.02
        /** In which [version] each element came. */
        private var born = emptyMap<String, Int>()

        fun report(windowEvent: Boolean = false, place: (() -> Bounds?)? = null) {
            if (!isOpen || !screenOn) return
            if (windowEvent) session.onWindows(fresh = true)
            if (level == Listening.SCREEN) session.onContent(packageName, place)
        }

        private var truthOf = -1
        private var truth = emptyList<Detection>()
        /** What the rules say about the page as it really is. */
        fun truth(): List<Detection> {
            if (truthOf != version) { truthOf = version; truth = rules.detect(ScreenSnapshot(packageName, null, boundsOf(this), true, root.toNode(), model.classOf(shownKind), hasGaps = ghosts.any { it in live })) }
            return truth
        }

        /** This one doesn't take the app's Home button at all. */
        var homeIsDead = false
        private var menuBy = ""

        fun click(key: String, by: String): Boolean {
            val pressed = if (by == "Dimmer") Pressed() else null
            when (key) {
                "feed_title" -> {
                    if (pressed != null && !(top == Kind.HOME && suggestedBlocked() || top == Kind.MENU)) harm(pressed, "the feed's title")
                    menuBy = by
                    input(by) { if (top == Kind.HOME) stack += Kind.MENU }
                }
                "following_tab" -> {
                    // On the page it was meant for a second one only scrolls up.
                    if (pressed != null && !(pressed.suggested && top in setOf(pressed.on, Kind.FOLLOWING))) harm(pressed, "Following")
                    input(by) { if (top == Kind.HOME) stack += Kind.FOLLOWING }
                }
                "menu0" -> {
                    if (pressed != null && !(top == Kind.MENU && menuBy == "Dimmer")) harm(pressed, "a menu")
                    input(by) { if (top == Kind.MENU) { stack.removeLast(); stack += Kind.FOLLOWING } }
                }
                else -> {
                    val index = model.tabKeys(variant).indexOf(key)
                    if (index < 0) return false
                    val to = model.tabs[index]
                    if (homeIsDead && to == model.home) { say("${model.name}'s Home button is dead"); return true }
                    val toFollowing = top == Kind.HOME && to == Kind.INBOX && suggestedBlocked()
                    input(by) {
                        // Pressing Home at Home does nothing worse than scrolling up.
                        if (pressed != null && !toFollowing && !leaves(top) && !(stack.isEmpty() && tab == to)) harm(pressed, "its Home button")
                        if (to != null) { tab = to; stack.clear() }
                        if (to == Kind.HOME) scrolled = 0
                    }
                }
            }
            return true
        }

        private fun suggestedBlocked() = model.suggested?.let(::blockedNow) == true

        /** What was on screen when Dimmer pressed something. */
        inner class Pressed {
            val at = now
            val on = shownKind
            val lastBy = movedBy
            val stillBlocked = truth().any { it.escape == Escape.GO_BACK && blockedNow(it.section) }
            val suggested = truth().any { it.section == model.suggested && blockedNow(it.section) }
            /** Since when it could have been known. */
            val known = now - maxOf(drawnAt, blockedChangedAt, shownFrom())
        }
        private fun shownFrom() = if (front == this) frontSince else now

        /** Something was pressed that only makes sense on a blocked page, and the page that got it isn't. */
        fun harm(p: Pressed, what: String) {
            val about = "$what pressed on ${p.on}, taken by ${model.name} $top ${now - p.at} ms later, moved by $movedBy ${now - movedAt} ms ago from $before, on screen for ${p.known} ms then, reads take $readMillis"
            when {
                p.lastBy == "Dimmer" || movedBy == "Dimmer" -> fail("SECOND PRESS", about)
                // Nobody can know yet that something else is about to open.
                p.stillBlocked || p.suggested -> { races++; say("race: $about") }
                p.known < 200 + 2 * readMillis -> { lates++; say("just too late: $about") }
                else -> fail("PRESSED ON ALLOWED", about)
            }
        }

        fun back(by: String) {
            val pressed = if (by == "Dimmer") Pressed() else null
            input(by) {
                if (pressed != null && !leaves(top) && !(top == Kind.MENU && menuBy == "Dimmer")) harm(pressed, "Back")
                when {
                    stack.isNotEmpty() -> stack.removeLast()
                    tab != model.start && model == Model.SNAPCHAT -> tab = model.start
                    tab != model.home && model != Model.SNAPCHAT -> tab = model.home
                    else -> { val closed = "$before"; reset(); goHome(); say("${model.name} closed by $by"); if (by == "Dimmer") { closedBy(closed); if (obeys) fail("LEFT THE APP", "$model by Back from $closed") } }
                }
            }
        }
        private fun closedBy(from: String) { if (!homeIsDead && homeSince.let { it != null && now - it > 1_500 }) fail("CLOSED THE APP", "$model by Back from $from although Home was there") }

        /** A video opened in a chat. */
        val isSentVideo get() = top == model.sentKind && stack.getOrNull(stack.size - 2) == Kind.CHAT && model.sent != null

        fun leaves(kind: Kind) = model.sections[kind]?.let { it in LEFT && blockedNow(it) } == true || kind == model.sentKind && isSentVideo && blockedNow(model.sent!!)

        /** [app] is what Android knows, and asking for more takes time. */
        inner class Node(private var el: El) : UiNode {
            /** An element that was away is another one, although it looks the same. */
            private val since = born[el.key]
            override val resourceName get() = el.id?.let { "$packageName:id/$it" }
            override val className get() = el.cls
            override val label get() = el.label
            override val editable get() = el.editable
            override val bounds get() = el.bounds
            override val visible get() = true
            override val selected get() = el.selected
            override val scrollable get() = el.scrollable
            override val clickable get() = el.clickable
            override val childCount get() = el.kids.size
            val key get() = el.key
            override fun child(index: Int): UiNode? = ask(el.kids[index].key)
            override fun refresh(): Boolean { answer(); return look() }
            fun look() = live[el.key]?.takeIf { born[el.key] == since }?.also { el = it; copy[el.key] = it } != null
        }
        private fun answer() {
            if (!onReader()) return
            if (stalledUntil > now) reader.sleep(stalledUntil - now)
            takes(readMillis * perNode)
        }
        /** Elements that their parent counts and the app never hands over. */
        var ghosts = emptySet<String>()
        fun ask(key: String): Node? {
            copy[key]?.let { return Node(it) }
            answer()
            if (key in ghosts) return null
            return live[key]?.let { copy[key] = it; Node(it) }
        }
    }
    private fun onReader() = Thread.currentThread() != main
    private val main = Thread.currentThread()

    private fun Model.tabKeys(v: Model.Variant) =
        page(tabs.first { it != null }!!, home, home, v).filterNotNull().flatMap { it.all() }.first { it.key in BARS }.kids.map { it.key }

    // Windows

    private var nextWindow = 100
    val apps = models.map { App(it) }
    /** Null on the phone's home screen. */
    var front: App? = null
    var other: String? = null
    var split = false
    var otherInUse = false
    var screenOn = true
    var shade = false
    var dialog = false
    var keyboard = false
    var landscape = false
    var frontSince = 0L
    private var known = listOf<WindowFacts>()
    private val named = mutableSetOf<Int>()

    private val display get() = if (landscape) Bounds(0, 0, 2400, 1080) else SCREEN
    fun boundsOf(app: App) = if (split && app == front) display.copy(bottom = display.bottom / 2 - 10) else display

    private fun liveWindows(): List<WindowFacts> = buildList {
        if (dialog) add(WindowFacts(903, WindowKind.APP, "com.google.android.permissioncontroller", Bounds(100, 900, 980, 1500), 60, true))
        if (shade) add(shade())
        if (keyboard) add(WindowFacts(902, WindowKind.KEYBOARD, null, display.copy(top = display.height * 5 / 8), 50))
        val focus = !dialog && !shade
        front?.let { add(app(it.packageName, boundsOf(it), 10, focus && !(split && otherInUse), id = it.windowId)) }
        if (split) add(app(CHROME, display.copy(top = display.bottom / 2 + 10), 9, focus && otherInUse, id = 50))
        if (front == null) add(app(other ?: LAUNCHER, display, 10, focus, id = if (other == null) 51 else 50))
    }.map { if (it.kind == WindowKind.APP && it.id >= 100 && it.id !in named) it.copy(packageName = null, unnamed = true) else it }

    /** When an app that opens a page reports a new window, though there is none. */
    var reportsAfterPage = emptyList<Long>()
    /** The same all the time, or null. */
    var reportsEvery: (() -> Long)? = null
    private fun reportWindow() { if (front?.isOpen == true && screenOn) session.onWindows(fresh = true) }
    private fun keepReporting() {
        after(reportsEvery?.invoke() ?: 1_000) { if (reportsEvery != null) reportWindow(); keepReporting() }
    }

    fun windowsChanged() {
        frontSince = now
        val wait = eventDelay()
        after(wait) { known = liveWindows(); session.onWindows() }
        // This one names the app.
        after(wait + 20) { front?.let { named += it.windowId }; known = liveWindows(); session.onWindows(fresh = true) }
    }

    fun open(index: Int, kind: Kind? = null) {
        val app = apps[index]
        if (front == app && !split) return
        alone = 0
        front?.isOpen = false
        front = app; split = false; keyboard = false; other = null
        app.isOpen = true; app.windowId = nextWindow++
        if (kind != null) { app.stack.clear(); if (kind in app.model.tabs) app.tab = kind else app.stack += kind }
        app.movedAt = now; app.movedBy = "opening"
        say("opens ${app.model.name} on ${app.top}")
        app.show(draw())
        windowsChanged()
    }

    fun goHome(to: String? = null) {
        front?.isOpen = false
        front = null; other = to; split = false; keyboard = false; shade = false; dialog = false
        say("${to ?: "the phone's home screen"} in front")
        windowsChanged()
    }

    fun windows(what: String, change: () -> Unit) { say(what); change(); front?.place(); windowsChanged() }

    fun turn() {
        say("turns the phone")
        landscape = !landscape
        front?.place()
        after(eventDelay()) { known = liveWindows(); front?.forget(); session.onScreenChanged() }
        windowsChanged()
    }

    // What the session sees

    private var level = Listening.NOTHING
    val reads = mutableListOf<Long>()
    /** When each read began that is over. */
    val finished = ArrayDeque<Long>()
    /** Reads that don't all take the same time, or null. */
    var nextRead: (() -> Long)? = null
    val presses = mutableListOf<Long>()
    var backs = 0; var homes = 0; var taps = 0; var scrolls = 0
    /** Also tells what every read found. */
    var verbose = false
    /** Presses since someone last did something. */
    private var alone = 0
    private fun pressed() { presses += now; if (++alone == 6) fail("PRESS LOOP", "${presses.takeLast(6)} on ${front?.shownKind}") }
    private val phone = object : Phone {
        private var kept: Pair<Int, List<App.Node>>? = null
        override fun isLauncher(packageName: String) = packageName == LAUNCHER
        override fun usable() = screenOn
        override fun windows(look: Look): List<WindowFacts> {
            if (look == Look.QUICK) return known
            apps.forEach { it.forget() }
            known = liveWindows()
            if (look == Look.SETTLED) known.filter { it.unnamed }.forEach { w -> after(20) { named += w.id; known = liveWindows(); session.onWindows() } }
            return known
        }
        override fun ringing() = false
        private fun top(window: AppWindow, fresh: Boolean): App.Node? {
            if (fresh) { apps.forEach { it.forget() }; known = liveWindows() }
            if (known.none { it.id == window.id }) return null
            return apps.firstOrNull { it.windowId == window.id && it.isOpen }?.ask("root")
        }
        override fun capture(window: AppWindow, fresh: Boolean, keepGoing: () -> Boolean): Reading? {
            reads += now
            nextRead?.let { readMillis = it() }
            val app = apps.firstOrNull { it.windowId == window.id }
            val from = now
            return SnapshotReader({ clock.elapsed() }).readWindow(
                fresh, { top(window, it) }, window.packageName, null, window.bounds, app?.let { it.model.classOf(it.shownKind) }, keepGoing,
            ).also { if (verbose) say("   read from $from ${if (fresh) "fresh" else "copy"} ${it?.let { r -> "complete=${r.snapshot.complete} gaps=${r.hasGaps} ${rules.detect(r.snapshot).map { d -> d.section }}" }}") }.also { finished += from; if (finished.size > 40) finished.removeFirst() }?.also { kept = window.id to it.kept.filterIsInstance<App.Node>() }
        }
        override fun forgetScreen(packageName: String) { kept = null }
        override fun find(window: AppWindow, target: TapTarget, landmarks: Set<String>): Found {
            val search = TapSearch { clock.elapsed() }
            kept?.takeIf { it.first == window.id }?.let { search.findKept(it.second, target, landmarks, window.bounds) }?.let { return button(it, target, window, landmarks) }
            val root = top(window, fresh = true) ?: return Found.Nothing
            val result = search.find(root, target, landmarks, window.bounds)
            val found = result.node ?: return Found.Nothing
            return if (result.hasLandmarks) button(found, target, window, landmarks) else Found.OtherPage
        }
        override fun watch(window: AppWindow, landmarks: Set<String>): (() -> Boolean)? {
            val page = kept?.takeIf { it.first == window.id }?.second.orEmpty().filter { (it.resourceName == null || it.resourceName?.substringAfter(":id/") in landmarks) && it.bounds.fillsMostOf(window.bounds) }
            return if (page.isEmpty()) null else { { TapSearch { clock.elapsed() }.hasGone(page, window.bounds) } }
        }
        override fun findList(window: AppWindow, region: Bounds): Found {
            val list = top(window, fresh = true)?.let { TapSearch { clock.elapsed() }.findList(it, region) } ?: return Found.Nothing
            return Found.Button { say("Dimmer scrolls ${list.key} back"); scrolls++; front?.let { it.scrollTo(it.scrolled - region.height) }; true }
        }
        private fun button(node: App.Node, target: TapTarget, window: AppWindow, landmarks: Set<String>): Found.Button {
            val search = TapSearch { clock.elapsed() }
            val onPage = kept?.takeIf { it.first == window.id }?.second.orEmpty().filter { it.resourceName?.substringAfter(":id/") in landmarks }
            return Found.Button(search.leaving(node, onPage, window.bounds)) {
                val app = front
                if (app == null || !search.isStill(node, target)) false
                else { say("Dimmer presses ${node.key}"); taps++; pressed(); app.click(node.key, "Dimmer") }
            }
        }
        override fun back(): Boolean {
            backs++; pressed()
            say("Dimmer presses Back")
            val app = front
            when {
                app == null || split && otherInUse || shade || dialog || !screenOn -> fail("PRESSED ELSEWHERE", "Back in ${other ?: "the launcher"}, app=${app?.model} for ${now - frontSince} ms")
                keyboard -> { if (now - frontSince > 100) fail("PRESSED ELSEWHERE", "Back closes the keyboard"); keyboard = false; windowsChanged() }
                else -> app.back("Dimmer")
            }
            return true
        }
        override fun home(): Boolean {
            homes++; pressed()
            say("Dimmer presses the phone's Home")
            val app = front
            if (app == null) { fail("PRESSED ELSEWHERE", "Home outside the app for ${now - frontSince} ms"); return true }
            if (split) fail("PRESSED ELSEWHERE", "Home closes a split screen")
            if (!app.leaves(app.top)) app.harm(app.Pressed(), "the phone's Home")
            if (!app.homeIsDead && homeSince.let { it != null && now - it > 1_500 }) fail("CLOSED THE APP", "${app.model} by Home from ${app.top} although its Home button was there for ${now - homeSince!!} ms")
            if (app.obeys) fail("LEFT THE APP", "${app.model} by the phone's Home from ${app.top}")
            goHome()
            return true
        }
        override fun isOrdinaryApp(packageName: String) = packageName != LAUNCHER
        override fun listen(level: Listening): Boolean { this@Sim.level = level; if (level != Listening.SCREEN) apps.forEach { it.forget() }; return true }
    }

    inner class Cover : CoverOverlay {
        var areas = emptyList<CoverArea>()
        var over: CoveredApp? = null
        override fun show(areas: List<CoverArea>, over: CoveredApp) { set(areas); this.over = over }
        override fun hide() = set(emptyList())
        private fun set(new: List<CoverArea>) {
            if (new.map { it.section } != areas.map { it.section }) say("covers " + new.joinToString { "${it.section} ${it.style}" })
            areas = new
        }
    }
    val cover = Cover()
    class Clock(private val scheduler: TestCoroutineScheduler) : SessionClock {
        var offset = LocalDateTime.parse("2026-03-10T12:00").atZone(ZoneId.of("Europe/London")).toInstant().toEpochMilli() - 10_000_000L
        override fun elapsed() = 10_000_000L + scheduler.currentTime
        override fun wall() = elapsed() + offset
        override fun zone(): ZoneId = ZoneId.of("Europe/London")
    }
    val clock = Clock(scheduler)
    val settings = MutableStateFlow(DimmerSettings(settings, accessibilityConsent = true))
    private val graph = object : AppGraph {
        override val settings = object : SettingsStore {
            override val settings get() = this@Sim.settings
            override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) = this@Sim.settings.update(transform)
        }
        override val usage = object : UsageStore {
            override val clears = 0
            override fun use(firstDay: Long, lastDay: Long) = flowOf(emptyList<Use>())
            override suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean) = Unit
            override suspend fun clear() = Unit
        }
        override val greyscale = Harness.FakeGreyscale()
        override val detector = rules
        override val engine = DefaultDecisionEngine()
    }
    val session: AppSession = AppSession(graph, Overlays(cover), phone, clock, ScreenCaptureSink.None, newScope(), newScope(), reader)

    fun start() = apply { known = liveWindows(); session.start(); video(); keepReporting(); pass(0) }
    fun stop() { session.stop(); scheduler.runCurrent(); reader.stop() }

    private fun video() {
        val every = videoEvery
        front?.let { if (every != null && it.shownKind in it.model.playing && screenOn) it.report { VIDEO_IN_FEED.takeIf { _ -> it.shownKind == Kind.HOME } } }
        after(every ?: 200) { video() }
    }

    fun blockedNow(section: Section): Boolean {
        val all = settings.value
        val normal = all.apps[section.app] ?: return false
        return all.enabled && Schedules.effective(all.schedules, section.app, normal, clock.now()).settings.blocks(section)
    }

    var blockedChangedAt = 0L
    fun block(app: SocialApp, sections: Set<Section>) {
        blockedChangedAt = now
        say("now blocks $sections")
        settings.update { it.copy(apps = it.apps + (app to blocked(*sections.toTypedArray()))) }
    }

    // What someone does

    /** Null if a cover or guard takes the touch. */
    private fun touch(x: Int, y: Int): Boolean = cover.areas.none { x in it.region.left until it.region.right && y in it.region.top until it.region.bottom }

    fun tapTab(kind: Kind): Boolean {
        val app = front ?: return false
        val key = app.model.tabKeys(variant)[app.model.tabs.indexOf(kind)]
        val at = app.root.all().firstOrNull { it.key == key }?.bounds ?: return false
        if (!screenOn || shade || dialog || keyboard) return false
        if (!touch((at.left + at.right) / 2, (at.top + at.bottom) / 2)) { say("taps $kind, which is guarded"); return false }
        say("taps $kind")
        val tapped = Tapped(at, isOpen = app.top == kind)
        after(20) { session.onTap(app.packageName) { tapped } }
        return app.click(key, "user")
    }

    fun openPage(kind: Kind): Boolean {
        val app = front ?: return false
        val b = boundsOf(app)
        if (!screenOn || shade || dialog || keyboard || app.shownKind != app.top) return false
        // Stories are opened from the row at the top of the feed.
        val tray = app.model.trayAt(app.scrolled)?.takeIf { app.top == Kind.HOME && kind == Kind.STORY }
        if (!touch(b.left + b.width / 2, b.top + if (tray != null) (tray.top + tray.bottom) / 2 * b.height / SCREEN.height else b.height / 2)) return false
        say("opens $kind")
        after(20) { session.onTap(app.packageName) { null } }
        val from = app.top
        app.input("user") { if (app.top == from) app.stack += kind }
        return true
    }

    /** Someone drags the feed up, with a finger that starts on the row of stories. Null if a cover takes the touch. */
    fun dragRow(by: Int, millis: Long = 300): Boolean {
        val app = front ?: return false
        val row = app.model.trayAt(app.scrolled) ?: return false
        if (inSight() != app || app.shownKind != Kind.HOME || app.top != Kind.HOME || !touch(540, (row.top + row.bottom) / 2)) return false
        say("drags the row of stories by $by")
        val from = app.scrolled
        for (at in 25..millis step 25) after(at) { if (front == app && app.top == Kind.HOME) app.scrollTo(from + (by * at / millis).toInt()) }
        return true
    }

    fun back() {
        say("user presses Back")
        if (keyboard) return windows("keyboard closes") { keyboard = false }
        front?.back("user")
    }

    // Checks

    private var openSince: Long? = null
    private var bareSince: Long? = null
    /** Since when the blocked page in front has had the app's Home button in sight. */
    var homeSince: Long? = null
    private val wrongSince = mutableMapOf<Pair<Section, String>, Long>()
    private val told = mutableSetOf<Any>()
    private var pressedSince = 0
    private var lookedAt = 0L
    val firstPress = mutableListOf<Long>()
    var pressLimit = Long.MAX_VALUE
    val openFor = mutableListOf<Long>()
    val bareFor = mutableListOf<Long>()
    private var freeSince: Long? = null
    val freeFor = mutableListOf<Long>()
    /** How long covers were in the wrong place, by reason. */
    val leftFor = mutableMapOf<String, MutableList<Long>>()
    var openLimit = Long.MAX_VALUE; var bareLimit = Long.MAX_VALUE; var wrongLimit = Long.MAX_VALUE; var strayLimit = Long.MAX_VALUE

    /** The app in front, unless something lies over it. */
    fun inSight() = front.takeIf { screenOn && !shade && !dialog && !keyboard && !split && !landscape }
    val promises = Promises(this)
    var note: (String) -> Unit = {}

    private fun check() {
        promises.check()
        val app = front.takeIf { screenOn && !shade && !dialog && !keyboard && !split }
        val truth = app?.truth().orEmpty()
        val page = truth.firstOrNull { it.escape == Escape.GO_BACK && blockedNow(it.section) }
        homeSince = if (page?.tap != null) homeSince ?: now else null
        val passed = now - lookedAt
        if (app != null && app.stalledUntil > now) {
            // The clocks stand still.
            openSince = openSince?.plus(passed); bareSince = bareSince?.plus(passed)
        }
        lookedAt = now
        if (openSince == null) pressedSince = presses.size
        openSince = if (page != null) openSince ?: now else { openSince?.let { openFor += now - it }; told.removeAll(setOf("open", "unpressed")); null }
        openSince?.let {
            if (presses.size > pressedSince && pressedSince >= 0) { firstPress += now - it; pressedSince = -1 }
            if (pressedSince >= 0 && now - it > pressLimit && told.add("unpressed")) fail("NOTHING PRESSED", "${page!!.section} (${app!!.shownKind}) for ${now - it} ms, reads take $readMillis")
        }
        openSince?.let { if (now - it > openLimit && told.add("open")) fail("STAYS OPEN", "${page!!.section} (${app!!.shownKind}) for ${now - it} ms, reads take $readMillis") }

        val feed = if (page != null) null else truth.firstOrNull { it.escape == Escape.COVER && it.section.kind == SectionKind.PAGE && it.region != null && blockedNow(it.section) }
        // The row at the top belongs to it as well while that is blocked or the feed moves. Promises look after the free row.
        val bare = feed != null && cover.areas.none { it.section == feed.section && it.region.shareIn(feed.whole ?: feed.region!!) > 0.9 && feed.region!!.shareIn(it.region) > 0.9 }
        bareSince = if (bare) bareSince ?: now else { bareSince?.let { bareFor += now - it }; told -= "bare"; null }
        bareSince?.let { if (now - it > bareLimit && told.add("bare")) fail("FEED NOT COVERED", "${feed!!.section} for ${now - it} ms, covers ${cover.areas.map { a -> a.section }}, reads take $readMillis") }

        // The button that opens a blocked page. While that page is there it is being left anyway.
        val button = if (page != null) null else truth.firstOrNull { it.section.opens?.let(::blockedNow) == true && it.region != null }
        val free = button != null && cover.areas.none { it.section == button.section && button.region!!.shareIn(it.region) > 0.9 }
        freeSince = if (free) (freeSince ?: now) + (if (app!!.stalledUntil > now) passed else 0) else { freeSince?.let { freeFor += now - it }; told.remove("free"); null }
        freeSince?.let { if (now - it > bareLimit && told.add("free")) fail("BUTTON NOT GUARDED", "${button!!.section} on ${app!!.shownKind} for ${now - it} ms, reads take $readMillis") }

        val wrong = mutableSetOf<Pair<Section, String>>()
        for (area in cover.areas) {
            val here = front.takeIf { screenOn }
            val why = when {
                here == null || area.section.app != here.model.app || shade -> "stray"
                keyboard && !area.region.within(display.copy(top = display.height * 5 / 8)).isEmpty -> "on the keyboard"
                !blockedNow(if (area.style == CoverStyle.GUARD) area.section.opens!! else area.section) -> "allowed"
                here.truth().none { it.section == area.section && it.region != null && area.region.shareIn(it.whole ?: it.region!!) > 0.9 } -> "not there"
                else -> continue
            }
            val key = area.section to why
            wrong += key
            val since = wrongSince.getOrPut(key) { now }
            if (now - since > (if (why == "not there") wrongLimit else strayLimit) && told.add(key))
                fail("COVER LEFT", "${area.section} ${area.style} $why for ${now - since} ms on ${here?.shownKind}, reads take $readMillis")
        }
        for ((key, since) in wrongSince) if (key !in wrong) leftFor.getOrPut(key.second) { mutableListOf() } += now - since
        wrongSince.keys.retainAll(wrong)
        told.removeAll { it is Pair<*, *> && it !in wrong }
    }

    fun pass(millis: Long, step: Long = 25) {
        val end = now + millis
        do {
            scheduler.advanceTimeBy(minOf(step, end - now)); scheduler.runCurrent()
            if (problems.isNotEmpty()) throw AssertionError("Error in the session\n" + trace.takeLast(30).joinToString("\n"), problems.first())
            check()
        } while (now < end)
    }
}

private val VIDEO_IN_FEED = Bounds(0, 900, 1080, 1700)
