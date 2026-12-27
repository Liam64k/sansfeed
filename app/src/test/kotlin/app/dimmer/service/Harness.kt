package app.dimmer.service

import app.dimmer.AppGraph
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.engine.DecisionEngine
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.SectionDetector
import app.dimmer.core.screen.TapStep
import app.dimmer.core.screen.TapTarget
import app.dimmer.data.SettingsStore
import app.dimmer.data.Stretch
import app.dimmer.data.Use
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.overlay.CoverOverlay
import app.dimmer.overlay.CoveredApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.Semaphore
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext

internal const val INSTAGRAM = "com.instagram.android"
internal const val YOUTUBE = "com.google.android.youtube"
internal const val LAUNCHER = "com.example.launcher"
internal const val CHROME = "com.android.chrome"
internal const val DIALER = "com.google.android.dialer"
internal const val MINUTE = 60_000L

internal val SCREEN = Bounds(0, 0, 1080, 2400)
internal val TOP_HALF = Bounds(0, 0, 1080, 1190)
internal val BOTTOM_HALF = Bounds(0, 1210, 1080, 2400)
internal val VIDEO = Bounds(0, 100, 1080, 2200)

internal val REELS = Detection(Section.INSTAGRAM_REELS, Escape.GO_BACK, VIDEO)
internal val REELS_NO_REGION = Detection(Section.INSTAGRAM_REELS, Escape.GO_BACK)
internal val EXPLORE = Detection(Section.INSTAGRAM_EXPLORE, Escape.COVER, Bounds(0, 300, 1080, 2200))
internal val FEED = Detection(Section.INSTAGRAM_FEED, Escape.COVER, Bounds(0, 200, 1080, 2200))
/** The app's own Home button, in sight while Reels is open. */
internal val HOME_TAB = TapTarget("feed_tab", "android.widget.FrameLayout", Bounds(0, 2211, 216, 2337))
internal val REELS_WITH_HOME = REELS.copy(tap = HOME_TAB)
internal val STORY = Detection(Section.INSTAGRAM_STORIES, Escape.GO_BACK, VIDEO)
internal val REELS_BUTTON = Detection(Section.INSTAGRAM_REELS_BUTTON, Escape.COVER, Bounds(216, 2211, 432, 2337))

/** The app's own ways to the feed of people you follow. */
internal val FOLLOWING_TAB = TapTarget("following_tab", "android.widget.TextView", Bounds(540, 100, 1080, 200))
internal val MENU = TapTarget("title_logo", "android.widget.ImageView", Bounds(300, 100, 780, 200), TapStep.OPENS_MENU)
internal val FOLLOWING_ROW = TapTarget("menu_row", "android.widget.Button", Bounds(300, 200, 780, 300), TapStep.IN_MENU)
internal val SUGGESTED = Detection(Section.INSTAGRAM_SUGGESTED, Escape.TAP, Bounds(0, 200, 1080, 2200), FOLLOWING_TAB)

/** A page whose large elements have these names. */
internal fun pageWith(vararg landmarks: String) =
    ScreenNode(bounds = SCREEN, children = landmarks.map { ScreenNode(viewId = it, bounds = VIDEO) } + List(40) { ScreenNode() })

internal fun app(packageName: String, bounds: Bounds = SCREEN, layer: Int = 1, focused: Boolean = true, pip: Boolean = false, id: Int = packageName.hashCode()) =
    WindowFacts(id, WindowKind.APP, packageName, bounds, layer, focused, pip)

internal fun shade(focused: Boolean = true) = WindowFacts(900, WindowKind.SYSTEM, null, SCREEN, 90, focused)
internal fun ownOverlay(focused: Boolean = true) = WindowFacts(901, WindowKind.OVERLAY, null, SCREEN, 100, focused)
internal fun keyboard() = WindowFacts(902, WindowKind.KEYBOARD, null, Bounds(0, 1500, 1080, 2400), 50)

/** A session with a fake phone, run on a clock the test moves. The decision engine is the real one. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class Harness(
    settings: AppSettings = AppSettings(),
    others: Map<SocialApp, AppSettings> = emptyMap(),
    private val startAt: String = "2026-03-10T12:00",
    val zone: ZoneId = ZoneId.of("Europe/London"),
) {
    val scheduler = TestCoroutineScheduler()
    private val problems = mutableListOf<Throwable>()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private fun newScope() = CoroutineScope(dispatcher + SupervisorJob() + CoroutineExceptionHandler { _, e -> problems += e })

    /**
     * Reads a [SlowPage] on a thread of its own that sleeps on the test's clock. Meanwhile the test goes on, like the
     * main thread of a phone. Only one of the two ever runs. As on a phone, one piece of work waits for the one before.
     */
    private inner class Reader : CoroutineDispatcher() {
        private inner class Turn { val mine = Semaphore(0); val over = Semaphore(0); var done = false }
        private val turn = ThreadLocal<Turn>()
        private val alarms = newScope()
        private val waiting = ArrayDeque<Turn>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (held != null) { held!! += { dispatch(context, block) }; return }
            if (phone.page == null && phone.tapTakes == 0L && phone.readTakes == 0L && waiting.isEmpty()) return dispatcher.dispatch(context, block)
            val new = Turn()
            thread(isDaemon = true) {
                new.mine.acquire()
                turn.set(new)
                try { block.run() } finally { new.done = true; new.over.release() }
            }
            waiting += new
            if (waiting.size == 1) alarms.launch { run(new) }
        }

        private fun run(turn: Turn) {
            turn.mine.release()
            turn.over.acquire()
            if (!turn.done) return
            waiting.removeFirst()
            waiting.firstOrNull()?.let { alarms.launch { run(it) } }
        }

        /** A read that was asked for before the page got slow has no thread of its own. */
        val isOwnThread get() = turn.get() != null

        fun sleep(millis: Long) {
            val mine = turn.get()!!
            alarms.launch { delay(millis); run(mine) }
            mine.over.release()
            mine.mine.acquire()
        }
    }
    private val reader = Reader()

    /** The reader's thread is busy with something else, and what it is asked to do has to wait. */
    private var held: MutableList<() -> Unit>? = null
    fun holdReader() { if (held == null) held = mutableListOf() }
    fun letReaderGo() { held.also { held = null }?.forEach { it() } }

    /** Until then the main thread is held up by something else, and what other threads send it has to wait. */
    var mainBusyUntil = 0L

    @OptIn(InternalCoroutinesApi::class)
    private inner class Main : CoroutineDispatcher(), Delay by dispatcher as Delay {
        private val alarms = newScope()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val wait = mainBusyUntil - scheduler.currentTime
            if (wait <= 0) dispatcher.dispatch(context, block) else alarms.launch { kotlinx.coroutines.delay(wait); block.run() }
        }
    }
    private val main = Main()

    inner class Clock : SessionClock {
        var zoneNow = zone
        var wallOffset = LocalDateTime.parse(this@Harness.startAt).atZone(zone).toInstant().toEpochMilli() - BOOTED
        override fun elapsed() = BOOTED + scheduler.currentTime
        override fun wall() = elapsed() + wallOffset
        override fun zone() = zoneNow
    }

    inner class FakePhone : Phone {
        val log = mutableListOf<String>()
        var usable = true
        var windows = listOf(app(LAUNCHER))
        /** What a fresh look finds, when Android's remembered list is out of date. */
        var windowsWhenFresh: List<WindowFacts>? = null
        var ringing = false
        var sections = listOf<Detection>()
        /** What Android remembers, when that is out of date. Only a fresh read finds [sections]. */
        var sectionsRemembered: List<Detection>? = null
        /** Used instead of [screen] and [sections]: the real reader reads it, and the shipped rules judge it. */
        var page: SlowPage? = null
            set(value) { field = value; value?.sleep = reader::sleep }
        /** A whole page of an app: the real reader reads it, the shipped rules judge it, and buttons are really looked for. */
        var shape: ScreenNode? = null
        var complete = true
        var hasGaps = false
        var screen = ScreenNode(children = List(40) { ScreenNode() })
        var windowClass: String? = "MainActivity"
        var readable = true
        var level = Listening.NOTHING
        var windowLooks = 0
        val reads = mutableListOf<Long>()
        /** The reads that didn't use what Android remembers. */
        val freshReads = mutableListOf<Long>()
        /** How long a fresh read of [screen] takes. */
        var readTakes = 0L
        /** Android has no way to throw away what it remembers. */
        var neverFresh = false
        var duringRead: () -> Unit = {}
        var onBack: () -> Unit = {}
        val backs get() = log.count { it == "back" }
        /** What was asked to be pressed, also when it wasn't there any more. */
        val tapsTried = mutableListOf<TapTarget>()
        /** When something was really pressed. */
        val tapTimes = mutableListOf<Long>()
        val taps get() = tapTimes.size
        val homeTaps get() = tapsTried.count { it == HOME_TAB }
        /** What the app does when it is pressed. Nothing, unless a test says so. */
        var onTap: (TapTarget) -> Unit = {}
        /** Asked right after a press, the app shows that its page is gone. */
        var showsLeaving = true
        /** A slow app holds up the thread that reads. */
        var tapTakes = 0L

        /** The suggested feed makes way for the one of people you follow. */
        fun switchesWhenTapped(to: List<Detection> = emptyList()) { onTap = { sections = to; session.onContent(INSTAGRAM) } }

        /** Its title opens a menu, and only a row in that switches the feed. */
        fun needsTwoSteps(to: List<Detection> = emptyList()) {
            onTap = {
                sections = if (it == MENU) listOf(SUGGESTED.copy(tap = FOLLOWING_ROW)) else to
                session.onContent(INSTAGRAM)
            }
        }

        override fun usable() = usable
        override fun windows(look: Look): List<WindowFacts> {
            windowLooks++
            // Windows and elements are remembered together, so asking for a fresh list forgets both.
            if (look != Look.QUICK) page?.forget()
            return (if (look != Look.QUICK) windowsWhenFresh else null) ?: windows
        }
        override fun ringing() = ringing
        override fun capture(
            window: AppWindow,
            fresh: Boolean,
            keepGoing: () -> Boolean,
        ): Reading? {
            reads += scheduler.currentTime
            if (fresh) freshReads += scheduler.currentTime
            if (readable) shape?.let { shape ->
                return SnapshotReader({ clock.elapsed() }).readWindow(
                    fresh, { ShapeNode(shape) }, window.packageName, null, window.bounds, windowClass, keepGoing,
                )
            }
            if (readable) page?.let { page ->
                return SnapshotReader({ clock.elapsed() }).readWindow(
                    fresh, { page.top(it, clock.elapsed()) }, window.packageName, null, window.bounds, windowClass, keepGoing,
                )
            }
            if (fresh && readTakes > 0 && this@Harness.reader.isOwnThread) reader.sleep(readTakes)
            // Like SnapshotReader: an invisible top element proves nothing.
            val snapshot = ScreenSnapshot(window.packageName, null, window.bounds, complete && screen.visible, screen, windowClass)
            detected = sectionsRemembered.takeUnless { fresh } ?: sections
            duringRead()
            return Reading(snapshot, hasGaps, fresh && !neverFresh).takeIf { readable }
        }
        override fun forgetScreen(packageName: String) { log += "forget $packageName" }
        /** Android won't press them. */
        var refusesBack = false
        var refusesHome = false
        val refused = mutableListOf<Long>()
        override fun back(): Boolean {
            if (refusesBack) { refused += now(); return false }
            log += "back"
            onBack()
            return true
        }
        var onHome: () -> Unit = {}
        val homes get() = log.count { it == "home" }
        override fun home(): Boolean {
            if (refusesHome) { refused += now(); return false }
            log += "home"
            onHome()
            return true
        }
        /** What happens while the button is looked for. */
        var duringFind: () -> Unit = {}
        override fun find(window: AppWindow, target: TapTarget, landmarks: Set<String>): Found {
            tapsTried += target
            if (tapTakes > 0) reader.sleep(tapTakes)
            duringFind()
            shape?.let { shape ->
                if (windows.none { it.id == window.id }) return Found.Nothing
                val result = TapSearch { clock.elapsed() }.find(ShapeNode(shape), target, landmarks, window.bounds)
                if (result.node == null) return Found.Nothing
                if (!result.hasLandmarks) return Found.OtherPage
                return Found.Button { log += "tap"; tapTimes += now(); onTap(target); true }
            }
            // Like TapSearch, it presses only what is still there.
            if (windows.none { it.id == window.id } || (if (page != null) homeOnPage != target else sections.none { it.tap == target })) return Found.Nothing
            if (page == null && !ScreenSnapshot(window.packageName, null, window.bounds, true, screen).landmarks().containsAll(landmarks)) return Found.OtherPage
            return Found.Button({ showsLeaving && page == null && sections.none { it.tap == target } }) {
                log += "tap"
                tapTimes += now()
                onTap(target)
                true
            }
        }
        /** Whether the page has gone since Back was pressed, and null when the phone can't tell. */
        var hasGone: (() -> Boolean)? = { false }
        override fun watch(window: AppWindow, landmarks: Set<String>) = hasGone
        /** When a list was scrolled back. */
        val scrolls = mutableListOf<Long>()
        var hasList = true
        var onScroll: () -> Unit = {}
        override fun findList(window: AppWindow, region: Bounds): Found =
            if (!hasList) Found.Nothing else Found.Button { scrolls += now(); onScroll(); true }
        var refusesToListen = false
        override fun listen(level: Listening): Boolean {
            if (!refusesToListen) this.level = level
            return !refusesToListen
        }
    }

    inner class FakeCover : CoverOverlay {
        /** Guards don't count, because the user doesn't see them. */
        var firstShownAt: Long? = null
        var areas = emptyList<CoverArea>()
        var failsToHide = false
        /** The numbers of the pages it was shown over. */
        val pages = mutableListOf<Int>()
        /** A tap on a cover goes to the app. */
        var letsThrough = false
        /** Every change of what is covered. */
        val log = mutableListOf<Set<Section>>()
        /** Everything that was ever asked for, also when nothing changed. */
        val asked = mutableListOf<List<CoverArea>>()
        val sections get() = areas.mapTo(mutableSetOf()) { it.section }
        /** What the user can't see. */
        val blank get() = areas.filter { it.style == CoverStyle.BLANK }.mapTo(mutableSetOf()) { it.section }
        override fun show(areas: List<CoverArea>, over: CoveredApp) {
            if (firstShownAt == null && areas.any { it.style == CoverStyle.BLANK }) firstShownAt = clock.elapsed()
            set(areas)
            letsThrough = over.menuTakesTouches
            if (pages.lastOrNull() != over.page) pages += over.page
        }
        /** Windows that wait to be used are open. */
        var ready = false
        /** How many were asked for, and whether that was before anything was shown. */
        val prepared = mutableListOf<Boolean>()
        override fun prepare() { ready = true; prepared += asked.none { it.isNotEmpty() } }
        override fun leave() { ready = false; hide() }
        override fun hide() {
            if (failsToHide) throw IllegalStateException("window gone")
            set(emptyList())
            letsThrough = false
        }
        private fun set(new: List<CoverArea>) {
            val before = sections
            areas = new
            asked += new
            if (sections != before) log += sections
        }
    }

    inner class FakeUsage : UsageStore {
        val saved = MutableStateFlow(emptyList<Use>())
        val adds = mutableListOf<List<Stretch>>()
        override var clears = 0
        /** How often saving was tried, also in vain. */
        var tries = 0
        var slow = 0L
        var failing = false
        override fun use(firstDay: Long, lastDay: Long) = saved.map { all -> all.filter { it.epochDay in firstDay..lastDay } }
        override suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean) {
            tries++
            val allowed = stretches.filter { mayWrite(it.app) }
            delay(slow)
            if (failing) throw java.io.IOException("disk full")
            if (allowed.isEmpty()) return
            adds += allowed
            allowed.forEach(::add)
        }
        private fun add(stretch: Stretch) {
            check(stretch.durationMillis > 0)
            var at = stretch.endMillis - stretch.durationMillis
            while (at < stretch.endMillis) {
                val day = Instant.ofEpochMilli(at).atZone(stretch.zone).toLocalDate()
                val next = minOf(stretch.endMillis, day.plusDays(1).atStartOfDay(stretch.zone).toInstant().toEpochMilli())
                val piece = next - at
                saved.update { it + Use(day.toEpochDay(), stretch.app, stretch.section, piece) }
                at = next
            }
        }
        override suspend fun clear() { saved.value = emptyList() }
        /** The whole app. */
        fun on(date: String, app: SocialApp = SocialApp.INSTAGRAM) =
            saved.value.filter { it.app == app && it.epochDay == LocalDate.parse(date).toEpochDay() }.sumOf { it.millis }
        fun total(app: SocialApp = SocialApp.INSTAGRAM) = saved.value.filter { it.app == app }.sumOf { it.millis }
        /** One section, or null for the rest of the app. */
        fun of(section: Section?) = saved.value.filter { it.app == SocialApp.INSTAGRAM && it.section == section }.sumOf { it.millis }
    }

    class FakeGreyscale : Greyscale {
        override val availability = MutableStateFlow(GreyscaleAvailability.READY)
        val log = mutableListOf<String>()
        val on get() = log.lastOrNull { it != "recover" } == "on"
        override fun refresh() = Unit
        /** How many times turning it on fails. */
        var failures = 0
        override fun set(enabled: Boolean) {
            // Like the real one, asking again for what is there already does nothing.
            if (enabled && on) return
            if (enabled && failures > 0) { failures--; return }
            log += if (enabled) "on" else "off"
        }
        override fun recover() { log += "recover" }
    }

    class FakeCaptures : ScreenCaptureSink {
        val log = mutableListOf<String>()
        override var wantsScreen = false
        override fun onCapture(snapshot: ScreenSnapshot, detections: List<Detection>) { log += "capture" }
        override fun onLeft() { log += "left" }
        override fun close() { log += "close" }
    }

    val clock = Clock()
    val cover = FakeCover()
    val phone = FakePhone()
    val usage = FakeUsage()
    val grey = FakeGreyscale()
    val captures = FakeCaptures()
    /** With [Escape.COVER] Reels stands for a page that is covered, to see when it is found and lost on a [SlowPage]. */
    var reelsEscape = Escape.GO_BACK
    /** The Home button on a [SlowPage]. */
    var homeOnPage: TapTarget? = null
    var detected = listOf<Detection>()
    /** The package names the detector was given. */
    val detectedIn = mutableListOf<String>()
    var detectorFails = false
    var decisions = 0
    val settings = MutableStateFlow(
        DimmerSettings(mapOf(SocialApp.INSTAGRAM to settings) + others, accessibilityConsent = true),
    )
    private val saves = newScope()

    private val graph = object : AppGraph {
        override val settings = object : SettingsStore {
            override val settings get() = this@Harness.settings
            override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) = this@Harness.settings.update(transform)
        }
        override val usage get() = this@Harness.usage
        override val greyscale get() = grey
        override val detector = SectionDetector {
            detectedIn += it.packageName
            when {
                detectorFails -> error("bad rule")
                phone.shape != null -> shipped.detect(it)
                phone.page != null -> shipped.detect(it).map { found -> if (found.escape == Escape.GO_BACK) found.copy(tap = homeOnPage) else found }
                else -> detected
            }.map { found ->
                if (found.section == Section.INSTAGRAM_REELS && reelsEscape == Escape.COVER) found.copy(escape = Escape.COVER, region = found.region ?: VIDEO, tap = null)
                else found
            }
        }
        private val real = DefaultDecisionEngine()
        override val engine = DecisionEngine { input ->
            decisions++
            val decision = real.decide(input)
            // The button of a blocked page is guarded, unless it is hidden or the engine has done so already.
            val button = input.detections.firstOrNull { it.section == Section.INSTAGRAM_REELS_BUTTON }?.region
            if (button == null || input.settings?.blocks(Section.INSTAGRAM_REELS) != true ||
                decision.buttons.any { it.section == Section.INSTAGRAM_REELS_BUTTON }
            ) decision
            else decision.copy(buttons = decision.buttons + CoverArea(Section.INSTAGRAM_REELS_BUTTON, button, CoverStyle.GUARD))
        }
    }

    var session = newSession()

    private fun newSession() = AppSession(
        graph, Overlays(cover), phone, clock, captures, newScope() + main, saves, reader,
    )

    fun now() = scheduler.currentTime

    fun start() = apply { session.start(); pass(0) }

    /** As when Android kills the service and starts it again: nothing gets to clean up in memory. */
    fun restart() {
        session = newSession()
        start()
    }

    fun pass(millis: Long) {
        scheduler.advanceTimeBy(millis)
        scheduler.runCurrent()
        assertEquals("Errors in the session", emptyList<Throwable>(), problems)
    }

    /** Passes time in steps while the app keeps reporting changes, as a playing video does. */
    fun play(millis: Long, step: Long = 50, packageName: String = INSTAGRAM) {
        var left = millis
        while (left > 0) {
            session.onContent(packageName)
            pass(minOf(step, left))
            left -= step
        }
    }

    /** What is on screen changes and Android reports it. */
    fun windows(vararg windows: WindowFacts) {
        phone.windows = windows.toList()
        session.onWindows()
        pass(0)
    }

    fun open(packageName: String = INSTAGRAM) = windows(app(packageName))

    fun show(vararg sections: Detection) {
        phone.sections = sections.toList()
        session.onContent(INSTAGRAM)
    }

    fun change(transform: (AppSettings) -> AppSettings) {
        settings.update { it.copy(apps = it.apps + (SocialApp.INSTAGRAM to transform(it.apps.getValue(SocialApp.INSTAGRAM)))) }
        pass(0)
    }

    fun schedule(vararg schedules: Schedule) {
        settings.update { it.copy(schedules = schedules.toList()) }
        pass(0)
    }

    private companion object {
        /** The phone has been on for a while. */
        const val BOOTED = 10_000_000L
    }
}

internal fun blocked(vararg sections: Section) = AppSettings(sections.associateWith { SectionMode.BLOCK })

private val shipped = RuleDetector(RuleSet.bundled())

/** An element of [Harness.FakePhone.shape], as Android would give it. */
private class ShapeNode(private val node: ScreenNode) : UiNode {
    override val resourceName = node.viewId
    override val className = node.className
    override val label = node.label
    override val editable = node.className == "android.widget.EditText"
    override val bounds = node.bounds
    override val visible = node.visible
    override val selected = node.selected
    override val scrollable = node.scrollable
    override val clickable = node.clickable
    override val childCount = node.children.size
    override fun child(index: Int) = ShapeNode(node.children[index])
}

/**
 * A page of Instagram with [size] elements below the top one, that takes [millisEach] to answer for every element
 * that Android has no copy of. It is the Reels tab, the feed, or a page the rules don't know.
 */
internal class SlowPage(
    private val size: Int,
    var millisEach: Long,
    private val visibleFrom: Long = 0L,
    /** Where the video is. The tabs come first. */
    private val sectionAt: Int = size - 1,
    /** Whether it is Reels now. Android's copy can still say otherwise. */
    var hasSection: Boolean = true,
    private val isFeed: Boolean = false,
    /** Elements that don't exist for now, although their parent counts them. */
    var missing: Set<Int> = emptySet(),
    /** Window checks forget Android's copy this often, also in the middle of a read. */
    private val forgottenEvery: Long = Long.MAX_VALUE,
) {
    /** How long it has been read in all. */
    var spent = 0L
    var asked = 0
    var sleep: (Long) -> Unit = {}
    private val copied = mutableMapOf<Int, Element>()
    private var rememberedVisible: Boolean? = null
    private var forgottenAt = 0L

    /** The app takes this long, and then gives nothing at all. */
    var refusesAfter: Long? = null

    fun top(fresh: Boolean, now: Long): UiNode? {
        if (fresh) forget()
        refusesAfter?.let { spent += it; sleep(it); return null }
        val visible = rememberedVisible ?: (now >= visibleFrom).also { rememberedVisible = it }
        return Element("root", SCREEN, size, visible)
    }

    fun forget() { copied.clear(); rememberedVisible = null }

    /** The app reports a change, after which Android asks for a few elements again, the tabs among them. */
    fun changed() { copied -= setOf(0, 1, 2, 3) }

    private fun now(index: Int) = when (index) {
        0 -> Element("tab_bar", Bounds(0, 2211, 1080, 2337))
        1 -> Element("clips_tab", Bounds(216, 2211, 432, 2337), selected = hasSection)
        2 -> Element("feed_tab", Bounds(0, 2211, 216, 2337), selected = isFeed)
        sectionAt -> when {
            hasSection -> Element("clips_viewer_view_pager", VIDEO)
            isFeed -> Element("sticky_header_list", VIDEO, inside = Element("list", VIDEO, scrollable = true))
            else -> Element("list", VIDEO)
        }
        else -> Element("item$index", Bounds(0, 300, 1080, 400))
    }

    private inner class Element(
        name: String,
        override val bounds: Bounds,
        private val children: Int = 0,
        override val visible: Boolean = true,
        override val selected: Boolean = false,
        override val scrollable: Boolean = false,
        private val inside: UiNode? = null,
    ) : UiNode {
        override val childCount = if (inside == null) children else 1
        override val resourceName = "$INSTAGRAM:id/$name"
        override val className = "android.view.View"
        override val label: String? = null
        override val editable = false
        override val clickable = false
        override fun child(index: Int): UiNode? {
            if (inside != null) return inside
            if (spent - forgottenAt >= forgottenEvery) { forget(); forgottenAt = spent }
            copied[index]?.let { return it }
            asked++
            spent += millisEach
            if (millisEach > 0) sleep(millisEach)
            if (index in missing) return null
            return now(index).also { copied[index] = it }
        }
    }
}
