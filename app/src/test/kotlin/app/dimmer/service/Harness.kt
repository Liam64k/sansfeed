package app.dimmer.service

import app.dimmer.AppGraph
import app.dimmer.core.engine.Action
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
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
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.overlay.CoverOverlay
import app.dimmer.overlay.PauseOverlay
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
     * main thread of a phone. Only one of the two ever runs.
     */
    private inner class Reader : CoroutineDispatcher() {
        private inner class Turn { val mine = Semaphore(0); val over = Semaphore(0) }
        private val turn = ThreadLocal<Turn>()
        private val alarms = newScope()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (phone.page == null) return dispatcher.dispatch(context, block)
            val new = Turn()
            thread(isDaemon = true) {
                new.mine.acquire()
                turn.set(new)
                try { block.run() } finally { new.over.release() }
            }
            alarms.launch { run(new) }
        }

        private fun run(turn: Turn) { turn.mine.release(); turn.over.acquire() }

        fun sleep(millis: Long) {
            val mine = turn.get()!!
            alarms.launch { delay(millis); run(mine) }
            mine.over.release()
            mine.mine.acquire()
        }
    }
    private val reader = Reader()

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
        var call = CallState.NONE
        var sections = listOf<Detection>()
        /** What Android remembers, when that is out of date. Only a fresh read finds [sections]. */
        var sectionsRemembered: List<Detection>? = null
        /** Used instead of [screen] and [sections]: the real reader reads it, and the shipped rules judge it. */
        var page: SlowPage? = null
            set(value) { field = value; value?.sleep = reader::sleep }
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
        var duringRead: () -> Unit = {}
        var onBack: () -> Unit = {}
        var onHome: () -> Unit = {}
        val backs get() = log.count { it == "back" }
        val homes get() = log.count { it == "home" }

        override fun usable() = usable
        override fun windows(look: Look): List<WindowFacts> {
            windowLooks++
            // Windows and elements are remembered together, so asking for a fresh list forgets both.
            if (look != Look.QUICK) page?.forget()
            val real = (if (look != Look.QUICK) windowsWhenFresh else null) ?: windows
            if (pause.showing == null) return real
            if (pause.leaving) return listOf(ownOverlay(focused = false)) + real
            return listOf(ownOverlay()) + real.map { it.copy(focused = false) }
        }
        override fun call() = call
        override fun isHome(packageName: String) = packageName == LAUNCHER
        override fun capture(
            window: AppWindow,
            fresh: Boolean,
            keepGoing: () -> Boolean,
        ): Reading? {
            reads += scheduler.currentTime
            if (fresh) freshReads += scheduler.currentTime
            if (readable) page?.let { page ->
                return SnapshotReader({ clock.elapsed() }).readWindow(
                    fresh, { page.top(it, clock.elapsed()) }, window.packageName, null, window.bounds, windowClass, keepGoing,
                )
            }
            // Like SnapshotReader: an invisible top element proves nothing.
            val snapshot = ScreenSnapshot(window.packageName, null, window.bounds, complete && screen.visible, screen, windowClass)
            detected = sectionsRemembered.takeUnless { fresh } ?: sections
            duringRead()
            return Reading(snapshot, hasGaps).takeIf { readable }
        }
        override fun forgetScreen(packageName: String) { log += "forget $packageName" }
        override fun back() {
            // As measured on a phone: the pause can keep the focus for a moment after it is gone, and swallows Back.
            if (pause.goneAt.let { it != null && now() - it < 100 }) { log += "lost back"; return }
            log += "back"
            onBack()
        }
        override fun home() { log += "home"; onHome() }
        var refusesToListen = false
        override fun listen(level: Listening): Boolean {
            if (!refusesToListen) this.level = level
            return !refusesToListen
        }
    }

    inner class FakePause : PauseOverlay {
        override var showing: Action.ShowPause? = null
        private var callbacks: Pair<() -> Unit, () -> Unit>? = null
        var countdownStart = 0L
        var shown = 0
        /** The pause that was interrupted by [hide], and how much of its wait had passed. */
        private var interrupted: Action.ShowPause? = null
        private var waited = 0L
        private fun Action.ShowPause.sameWait(other: Action.ShowPause) =
            target.app == other.target.app && waitSeconds == other.waitSeconds
        override fun show(request: Action.ShowPause, onUnlock: () -> Unit, onLeave: () -> Unit) {
            val before = showing
            if (before == null && interrupted?.sameWait(request) == true && now() - goneAt!! <= 60_000) {
                countdownStart = now() - waited
            } else if (before == null || !before.sameWait(request)) {
                countdownStart = now()
                shown++
            }
            interrupted = null
            showing = request
            callbacks = onUnlock to onLeave
        }
        var goneAt: Long? = null
        /** "Not now" was tapped. The real one gives up the focus and calls back a moment later. */
        var leaving = false
        var failsToHide = false
        var hides = 0
        override fun hide() {
            hides++
            if (failsToHide) throw IllegalStateException("window gone")
            if (showing != null) {
                goneAt = now()
                interrupted = showing
                waited = now() - countdownStart
            }
            showing = null
            leaving = false
        }
        fun startNotNow() { check(showing != null); leaving = true }
        fun finishNotNow() { if (leaving) tapNotNow() }
        fun tapOpen() = tap { it.first }
        fun tapNotNow() = tap { it.second }
        /** Like the real one, it goes away before the callback runs. */
        private fun tap(which: (Pair<() -> Unit, () -> Unit>) -> () -> Unit) {
            check(showing != null) { "No pause to tap" }
            hide()
            interrupted = null
            which(callbacks!!)()
        }
        /** A tap that was already on its way when the overlay was hidden. */
        fun lateTapOpen() = callbacks!!.first()
        fun lateTapNotNow() = callbacks!!.second()
    }

    inner class FakeCover : CoverOverlay {
        var firstShownAt: Long? = null
        var areas = emptyList<CoverArea>()
        var onOpen: (Section) -> Unit = {}
        override fun show(areas: List<CoverArea>, onOpen: (Section) -> Unit) {
            if (firstShownAt == null) firstShownAt = clock.elapsed()
            this.areas = areas
            this.onOpen = onOpen
        }
        override fun hide() { areas = emptyList() }
    }

    inner class FakeUsage : UsageStore {
        val saved = MutableStateFlow(mapOf<Pair<SocialApp, Long>, Long>())
        val adds = mutableListOf<Long>()
        var slow = 0L
        var failing = false
        var unreadable = false
        override fun used(app: SocialApp, epochDay: Long) = saved.map { it[app to epochDay] ?: 0L }
        override suspend fun usedMillis(app: SocialApp, epochDay: Long): Long {
            delay(slow)
            if (unreadable) throw java.io.IOException("damaged")
            return saved.value[app to epochDay] ?: 0L
        }
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId) {
            delay(slow)
            if (failing) throw java.io.IOException("disk full")
            adds += durationMillis
            var at = endMillis - durationMillis
            while (at < endMillis) {
                val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
                val next = minOf(endMillis, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                val key = app to day.toEpochDay()
                val piece = next - at
                saved.update { it + (key to (it[key] ?: 0L) + piece) }
                at = next
            }
        }
        override suspend fun clear() { saved.value = emptyMap() }
        fun on(date: String, app: SocialApp = SocialApp.INSTAGRAM) =
            saved.value[app to java.time.LocalDate.parse(date).toEpochDay()] ?: 0L
    }

    inner class FakeUnlocks : UnlockStore {
        override val unlocks = MutableStateFlow(mapOf<Target, Long>())
        var slow = 0L
        var failing = false
        val log = mutableListOf<String>()
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) {
            delay(slow)
            if (failing) throw java.io.IOException("disk full")
            log += "unlock"
            unlocks.update { it + targets.associateWith { clock.elapsed() + durationMillis } }
        }
        override suspend fun revoke(app: SocialApp) {
            log += "revoke"
            unlocks.update { all -> all.filterKeys { it.app != app } }
        }
        override suspend fun clear() { unlocks.value = emptyMap() }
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
    val pause = FakePause()
    val cover = FakeCover()
    val phone = FakePhone()
    val usage = FakeUsage()
    val unlocks = FakeUnlocks()
    val grey = FakeGreyscale()
    val captures = FakeCaptures()
    val notices = mutableListOf<Section>()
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
        override val unlocks get() = this@Harness.unlocks
        override val greyscale get() = grey
        override val detector = SectionDetector {
            detectedIn += it.packageName
            when {
                detectorFails -> error("bad rule")
                phone.page != null -> shipped.detect(it)
                else -> detected
            }
        }
        private val real = DefaultDecisionEngine()
        override val engine = app.dimmer.core.engine.DecisionEngine { decisions++; real.decide(it) }
    }

    var session = newSession()

    private fun newSession() = AppSession(
        graph, Overlays(pause, cover, { notices += it }), phone, clock, captures, newScope() + main, saves, reader,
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

    private companion object {
        /** The phone has been on for a while. */
        const val BOOTED = 10_000_000L
    }
}

internal fun blocked(vararg sections: Section) = AppSettings(sections.associateWith { SectionMode.BLOCK })
internal fun waiting(vararg sections: Section) = AppSettings(sections.associateWith { SectionMode.WAIT })

private val shipped = RuleDetector(RuleSet.bundled())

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
