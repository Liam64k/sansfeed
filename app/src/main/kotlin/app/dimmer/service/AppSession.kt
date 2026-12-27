package app.dimmer.service

import app.dimmer.AppGraph
import app.dimmer.core.engine.Action
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Schedules
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapStep
import app.dimmer.core.screen.TapTarget
import app.dimmer.core.screen.within
import app.dimmer.core.screen.without
import app.dimmer.overlay.CoveredApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.ZonedDateTime
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

/**
 * Watches which controlled app is in front and carries out what the engine decides.
 *
 * Everything that is done belongs to one [Visit]. Leaving the app ends the visit, which cancels its timers and
 * reads, takes its overlays down and makes its callbacks do nothing. Where the user is gets checked on every window
 * event and again right before anything is pressed. Only reading the screen is slowed down.
 *
 * Main thread only.
 *
 * @param scope ends with the service.
 * @param saves outlives the service, so the last stretch of use is still saved.
 * @param readContext one background thread, because reading the screen waits for the other app.
 */
internal class AppSession(
    private val graph: AppGraph,
    private val overlays: Overlays,
    private val phone: Phone,
    private val clock: SessionClock,
    private val captures: ScreenCaptureSink,
    private val scope: CoroutineScope,
    saves: CoroutineScope,
    private val readContext: CoroutineContext,
) {
    /** @param change the number of the last change Android had reported when this read started. */
    private data class Read(
        val snapshot: ScreenSnapshot?,
        val detections: List<Detection>,
        val startedAt: Long,
        val change: Int,
        /** Android's copy wasn't used. */
        val fresh: Boolean,
        val hasGaps: Boolean = false,
        /** Counts the pages that opened, as [change] does. */
        val page: Int = 0,
        /** When the reader was done, which can be long before the main thread gets to it. */
        val endedAt: Long = startedAt,
        /** How long it took. */
        val cost: Long = 0,
        val landmarks: Set<String> = emptySet(),
        /** A video from a chat that was found is still open now that the read is over. */
        val stillOpen: Boolean? = null,
        /** When that was asked. */
        val askedAt: Long = 0L,
    ) {
        /** It got to the end of the page. */
        val complete: Boolean get() = snapshot?.complete == true
        /** What it lacks isn't on the page. */
        val provesAbsence: Boolean get() = complete && !hasGaps
    }

    /** @param fromApp another app was in front before, and this one wasn't left on a Short. */
    private inner class Visit(val app: SocialApp, val packageName: String, var scene: Scene, val fromApp: Boolean) {
        val scope = CoroutineScope(this@AppSession.scope.coroutineContext + SupervisorJob(this@AppSession.scope.coroutineContext.job))
        val sections = SectionVisits()
        val startedAt = clock.elapsed()

        /** The last read of the window as it is now, or null after it changed. */
        var read: Read? = null
        /** The one before [read], of the same window. */
        var readBefore: Read? = null
        /** The last read of all, also when nothing came of it. */
        var lastTry: Read? = null
        /** Counts the changes Android reports inside the app. */
        var change = 0
        /** When the last change was reported, and when the changes began after a quiet time. */
        var changedAt = 0L
        var stirredAt = 0L
        /** When the changes began after a short pause, as they do when a tab is pressed. */
        var movedAt = 0L
        /** When a covered feed with a free row was last scrolled. */
        var scrolledAt = 0L
        /** The most that was seen of that row, and how often the feed was scrolled back to get it back. */
        var rowHeight = 0
        /** The empty space at the bottom of that row. */
        var rowMargin = 0
        var rowTries = 0
        /** While Dimmer scrolls a feed back, its cover waits for the read after that. */
        var scrollsUntil = 0L
        /** When Dimmer last pressed something in the app, and when the user did. */
        var pressedAt = Long.MIN_VALUE / 2
        var pressedArea: Bounds? = null
        var tappedAt = 0L
        /** The same for the same page, for the colour of its bars. */
        var pageNumber = 0
        /** Counts the windows, pages and keyboards that opened. */
        var page = 0
        /** When the last of those opened. */
        val openings = ArrayDeque<Long>()
        /** Counts how often the phone was turned or resized. */
        var turn = 0
        var reading = false
        /** Something is being looked for to press it. A slow read must not get in before that. */
        var pressing = false
        var pressingHome = false
        /** How often a feed was scrolled back to get the app's own bars back. */
        var barTries = 0
        /** Before this Back and the phone's Home would come on top of a press that is still at work. */
        var backFrom = 0L
        /** The same for pressing the Home button again. */
        var homeAgainFrom = 0L
        /** The app's Home button, when finding it took so long that the page has to be read again before it is pressed. */
        var foundHome: FoundHome? = null
        var nextRead: Job? = null
        var nextReadAt: Long? = null
        var readAgainAt: Long? = null
        var failedReads = 0
        var sameReads = 0
        /** Reads in a row that found the same while Android reported no change. */
        var stillReads = 0
        val still: Boolean get() = stillReads >= STILL_AFTER_READS
        /** Reads in a row that found the same page to cover, while nothing happened that could lead to another one. */
        var calmReads = 0
        /** Only what is under the cover changes, such as a video. That is no reason to read all of it again. */
        val calm: Boolean get() = calmReads >= STILL_AFTER_READS
        /** Changes of which the app hasn't said yet where they were. */
        var unplaced = 0
        /** When a still or calm screen last started to change. */
        var stillUntil = 0L

        /** Screens read before this may still show what the last press is leaving. */
        var settledAt = 0L
        /** When a window, page or keyboard last opened or closed. */
        var openedAt = 0L
        /** When the screen was last read without that copy. */
        var freshAt = 0L
        /** How long that took. */
        var freshTook = 0L
        var settledRead: Job? = null
        /** Since when the screen is being read. */
        var readingSince = 0L
        /** Set while a read that starts or has just ended looks where the user is. */
        var lookingSince: Long? = null
        /** Reading takes long and finds nothing new. */
        var restUntil = 0L
        /** Reads in a row that got nothing from Android or didn't get to the end of the page. */
        var partialReads = 0
        /** The page began to change in the middle of a slow read, which is started over. */
        var overtaken = false
        /** Seen by the reader's thread: what it is reading is no longer in front. */
        @Volatile var outdated = false
        var frontWatch: Job? = null
        var greyTriedAgain = false
        /** The capture hook has something of this visit. */
        var captured = false
        /** The phone is ringing. */
        var ringing = false
        /** Nothing has happened yet that makes the last tap wrong. Also seen by the reader's thread. */
        @Volatile var tapStands = false
        /** What [apply] went by last. */
        var settings: AppSettings? = null
        /** Since when Android can't say what is in front, or null. */
        var unclearSince: Long? = if (scene is Scene.Unclear) clock.elapsed() else null
        /** Everything that is covered or guarded now. */
        var shown = emptySet<Section>()
        /** The part of [shown] that the user can't see. A guard is invisible itself. */
        var covered = emptySet<Section>()
        /** Buttons that have to stay hidden or guarded whatever happens on the page. */
        var buttons = emptyList<CoverArea>()
        /** What was [shown] on windows that are out of sight for a moment. It returns with them. */
        val putAway = mutableMapOf<Int, Set<Section>>()
        /** Shown again before the page has been read, and since when. The first read that lacks them takes them away. */
        val unproven = mutableMapOf<Section, Long>()
        /** Those of them that are only expected, because they were there when the user left the app. */
        var guessed = emptySet<Section>()
        /** The page that they are expected on. */
        var expected: LeftBehind? = null
        /** What was covered when the app went out of sight, until it is back in front. */
        var leaving: LeftBehind? = null
        /** The landmarks of pages without the section. */
        val landmarksElsewhere = mutableMapOf<Section, MutableSet<String>>()
        /** The window of a page that Back was pressed on, which isn't read while it is asked whether that page has gone. */
        var closing: Int? = null
        /** What has been covered before, and in which window. */
        val known = mutableSetOf<Pair<Int, Section>>()
        /** Whether the next read has to be fresh or may not be, because it decides if something is pressed. Null when it doesn't. */
        var confirming: Boolean? = null
        /** The first read of a real screen without this section, so there is something to go back to. */
        val seenWithout = mutableMapOf<Section, Read>()
        var wake: Job? = null
        /** The time that [settings] are for. */
        var decidedAt: ZonedDateTime = clock.now()
        /** Until then Back leads to the app with the link that opened a Short, once the app's Home is there. */
        var returnUntil: Long? = null
        /** The menu that Dimmer opened to get to another feed, until it is used or gone. */
        var menu: OwnMenu? = null
        /** What was given to the overlay last, and stays there while a menu is open over the suggested feed. */
        var areas = emptyList<CoverArea>()
        var held: Held? = null
    }

    /** What was covered in an app when it went out of sight at [at], and where its window was. */
    private class LeftBehind(val covered: List<Detection>, val window: Bounds, val at: Long, val pages: Set<Section>, val landmarks: Set<String>, val tabs: List<ScreenNode>) {
        /** With another app or the home screen in front. */
        var systemWindows = emptySet<Pair<Int, Bounds>>()
    }

    /** Only good for the read that follows, on the same page. */
    private class FoundHome(val window: AppWindow, val target: TapTarget, val button: Found.Button, val page: Int, val turn: Int)

    /** A menu that Dimmer opened from the window [from]. */
    private class OwnMenu(val openedAt: Long, val from: Int, val page: Int) {
        /** The first other window that came after the press. A later one is the user's. */
        var next: Int? = null
        /** The window it turned out to be in. */
        var window: Int? = null
        /** Another window than [from] has been read since. */
        var otherSeen = false
        /** Reads in a row that found nothing in it to press. */
        var strangeReads = 0
        /** How often Android wouldn't close it. */
        var refusals = 0
    }

    /**
     * Covers over the window [page] that stay while [menu] is in front of it, a small one of the app itself or a dialog of Android.
     */
    private class Held(
        var areas: List<CoverArea>, val page: AppWindow,
        /** Null while something opens and Android can't say yet what it is. */
        val menu: AppWindow?,
        val section: Section, var settings: AppSettings?,
        /** When the menu was last known to be in front. */
        var seenAt: Long,
        /** Dimmer opened the menu, and it may be partly under the cover. */
        val isOwn: Boolean,
    ) {
        /** So one that stays open must not be held for long. */
        val ends = if (isOwn) seenAt + MENU_OPENS_MILLIS else Long.MAX_VALUE
        var closedAt: Long? = null
    }

    /** What to do about the engine's decision after the limits on presses are applied. */
    private sealed interface Wanted {
        data object Nothing : Wanted
        data class Cover(val areas: List<CoverArea>) : Wanted
        /** A page is only covered while Dimmer rests from too many presses. */
        data class Leave(val section: Section, val home: TapTarget?, val region: Bounds?) : Wanted
        data class Tap(val section: Section, val target: TapTarget, val areas: List<CoverArea>) : Wanted
        /** Dimmer opened it and can't use it. */
        data object CloseMenu : Wanted
    }

    private val saveQueue = SaveQueue(saves)
    private val usage = UsageMeter(graph.usage, saveQueue, clock, ::isStillControlled)

    private var settings: DimmerSettings? = null
    private var visit: Visit? = null
    private val followingFeeds = mutableMapOf<SocialApp, FollowingFeed>()
    private val Visit.following get() = followingFeeds.getOrPut(app) { FollowingFeed() }
    private val pageNumbers = mutableMapOf<SocialApp, PageNumbers>()
    private var listening: Listening? = null
    /** By app. */
    private val leftBehind = mutableMapOf<SocialApp, LeftBehind>()
    /** What is in front while that isn't a controlled app, and during a visit what was before it, if known. */
    private var otherFront: String? = null
    /** The bars, and now and then the notification shade, a banner or the lock screen. */
    private var systemWindows = emptySet<Pair<Int, Bounds>>()
    private var systemChangedAt = Long.MIN_VALUE / 2
    private var grey = false
    private var lastReadAt = Long.MIN_VALUE / 2
    private var nextLooks: Job? = null
    /** Android couldn't say what is in front, and no controlled app was known to be there. */
    private var lost = false
    private var stopped = false
    /** Apps that were left while a Short was open. It is still there when the user comes back. */
    private val leftOnShort = mutableSetOf<SocialApp>()

    fun start() {
        listen(Listening.NOTHING)
        graph.greyscale.recover()
        scope.launch { keepCollecting({ graph.settings.settings }, ::onSettings) }
        scope.launch {
            // Access can be granted while an app that should be grey is in front.
            keepCollecting({ graph.greyscale.availability }) { if (grey) graph.greyscale.set(true) }
        }
    }

    /** Leaves nothing behind. The session can't be started again. */
    fun stop() {
        stopped = true
        endVisit()
        listen(Listening.NOTHING)
        attempt("Ending greyscale") { graph.greyscale.set(false) }
        attempt("Closing the capture hook") { captures.close() }
        scope.cancel()
        saveQueue.close()
    }

    /** A window opened, closed, moved or got the focus, or the screen went on or off. Never delayed. */
    fun onWindows(fresh: Boolean = false) {
        if (stopped) return
        look(if (fresh) Look.FRESH else Look.QUICK)
        // Mostly a new page in the same window.
        if (fresh) visit?.let(::readAfresh)
        lookAgain()
    }

    /**
     * Android sometimes updates its list of windows only after it reports the change. If it still can't say what is in
     * front, a few more looks follow, because it may never report the app that was opened meanwhile.
     */
    private fun lookAgain() {
        nextLooks?.cancel()
        if (controlled().isEmpty()) return
        nextLooks = scope.launch {
            delay(SECOND_LOOK_MILLIS)
            look(Look.SETTLED)
            for (wait in LOST_LOOKS_MILLIS) {
                if (lost) delay(wait)
                if (lost) look(Look.SETTLED)
            }
        }
    }

    /**
     * Something inside [packageName] changed. Android doesn't always say in which app. [place] asks the app where it was,
     * and can take long. It is null when the user may have done it.
     */
    fun onContent(packageName: String?, place: (() -> Bounds?)? = null) {
        if (stopped) return
        val visit = visit ?: return
        if (packageName != null && packageName != visit.packageName) return
        moved(visit)
        val now = clock.elapsed()
        if (now - visit.changedAt >= QUIET_MILLIS) {
            visit.stirredAt = now
            // Probably another page, and a slow read of the one before it would only hold up the next.
            if (visit.reading && now - visit.readingSince >= QUICK_READ_MILLIS) {
                visit.overtaken = true
                visit.outdated = true
            }
        }
        if (now - visit.changedAt >= PAUSE_MILLIS) visit.movedAt = now
        visit.changedAt = now
        visit.change++
        if (visit.calmReads == 0 || place == null) return changed(visit)
        requestRead(visit, if (visit.calm) lastReadAt + CALM_CHECK_MILLIS else now)
        visit.unplaced++
        visit.scope.launch {
            val area = withContext(readContext) { attempt("Looking at a change", null, place) }
            visit.unplaced--
            if (!isUnderCover(visit, area)) changed(visit)
        }
    }

    /** This may be another page. */
    private fun changed(visit: Visit) {
        endCalm(visit)
        requestRead(visit)
    }

    /** Its cover then lasts as long as if the page had been looked for as often as others. */
    private fun endCalm(visit: Visit) {
        if (visit.calm) visit.stillUntil = maxOf(visit.stillUntil, clock.elapsed() - COVER_CHECK_MILLIS)
        visit.calmReads = 0
    }

    /** A part of the covered page. When another page opens, that shows in what is around all of it, or in the app's tabs. */
    private fun isUnderCover(visit: Visit, area: Bounds?): Boolean = area != null && visit.areas.any {
        it.section in visit.covered && it.section.kind != SectionKind.BUTTON &&
            area.shareIn(it.region) > 0.5 && it.region.shareIn(area) < MOST_OF_PAGE
    }

    /**
     * The user pressed something in [packageName], so another page may open, which Android's copy can miss. A cover
     * takes no touches, so it was beside it, mostly a tab. One read is then enough to end the cover. A slow one would
     * keep it over the next page for too long, so then it goes by itself, unless what was [pressed] was open already.
     */
    fun onTap(packageName: String?, pressed: () -> Tapped?) {
        val visit = visit ?: return
        val now = clock.elapsed()
        // Dimmer's own presses are reported as well.
        if (stopped || packageName != visit.packageName || visit.pressing || now < visit.pressedAt + OWN_TAP_MILLIS || !needsScreenSoon(visit)) return
        visit.tappedAt = now
        endCalm(visit)
        // What it has read so far is the page before.
        if (visit.reading && now - visit.readingSince >= QUICK_READ_MILLIS) {
            visit.overtaken = true
            visit.outdated = true
        }
        requestRead(visit, now + TAP_TAKES_MILLIS, atOnce = true)
        val switches = suggested(visit) != null && !visit.following.done
        if (visit.covered.isEmpty() && !switches) return
        val tapped = pressed()
        if (switches) leaveToUser(visit, tapped)
        if (visit.covered.isEmpty()) return
        val wasOpen = tapped?.let { wasOpen(visit, it.area) }
        if (wasOpen == true) return
        // The page that a tab leads to has no free row where this feed has one.
        val rows = visit.covered.mapNotNull { visit.sections[it] }.filter { it.detection.spares != null }
        if (tapped != null && rows.any { tapped.area.top >= (it.region?.bottom ?: Int.MAX_VALUE) }) {
            // The read asked for above ends it.
            visit.scrolledAt = now + TAP_TAKES_MILLIS - SCROLL_ENDS_MILLIS
            apply(visit)
        }
        // It may have been open all the time, and then the feed is still there.
        if (wasOpen == null && tapped?.isOpen == true) return
        if (visit.freshTook > NORMAL_READ_MILLIS) visit.scope.launch {
            // Not before the page has gone, which would show what is covered.
            delay(TAP_TAKES_MILLIS)
            if (visit.tappedAt != now) return@launch
            visit.read = null
            visit.shown -= visit.covered
            visit.covered = emptySet()
            visit.unproven.clear()
            apply(visit)
        }
    }

    /** Whether the last read showed the tab in [area] as the open one, or null when it had nothing there. */
    private fun wasOpen(visit: Visit, area: Bounds): Boolean? {
        var found: Boolean? = null
        fun ScreenNode.hasSelected(): Boolean = visible && (selected || children.any { it.hasSelected() })
        fun ScreenNode.visit() {
            if (!visible) return
            if (bounds == area) found = found == true || hasSelected()
            children.forEach { it.visit() }
        }
        visit.read?.snapshot?.root?.visit()
        return found
    }

    /**
     * Something in [packageName] was scrolled. When it is a covered feed with a free row at its top, posts move into
     * the place of that row, so all of it is covered until the feed has come to rest. The row is a list of its own.
     */
    fun onScroll(packageName: String?, moved: () -> Scrolled?) {
        val visit = visit ?: return
        if (stopped || packageName != visit.packageName) return
        val feeds = visit.covered.mapNotNull { visit.sections[it] }.filter { it.detection.spares != null }
        if (feeds.isEmpty()) return
        val scrolled = moved() ?: return
        if (!scrolled.upOrDown || feeds.none { it.region?.shareIn(scrolled.area).let { share -> share != null && share > 0.5 } }) return
        visit.scrolledAt = clock.elapsed()
        endCalm(visit)
        apply(visit)
        requestRead(visit, visit.scrolledAt + SCROLL_ENDS_MILLIS)
    }

    /** With all of a feed instead of the part below its row, while that row isn't where it belongs. */
    private fun withRow(visit: Visit, found: Detection): Detection {
        val whole = found.whole ?: return found
        val rests = visit.read.let { it != null && it.startedAt >= visit.scrolledAt + SCROLL_ENDS_MILLIS } || visit.scrolledAt == 0L
        if (!rests || visit.rowTries < MOST_ROW_TRIES && lacksRow(visit, found)) return found.copy(region = whole)
        // A little higher than the feed begins, so that the first bit of a scroll shows nothing of it.
        return found.copy(region = found.region?.let { it.copy(top = maxOf(whole.top, it.top - visit.rowMargin)) })
    }

    /** The feed was scrolled, so the row at its top is gone or cut off. */
    private fun lacksRow(visit: Visit, found: Detection): Boolean =
        found.spares.let { it != null && settingsNow(visit)?.blocks(it) == false } && rowHeight(found) < maxOf(1, visit.rowHeight)

    private fun rowHeight(found: Detection): Int = (found.region?.top ?: 0) - (found.whole?.top ?: 0)

    private fun moved(visit: Visit) {
        if (visit.still) visit.stillUntil = clock.elapsed()
        visit.stillReads = 0
    }

    /** The phone was turned, folded or resized. Areas read before this are in the wrong place. */
    fun onScreenChanged() {
        if (stopped) return
        visit?.let {
            moved(it)
            it.turn++
            it.outdated = true
            it.tapStands = false
            it.read = null
            it.held = null
            hideCover(it)
            it.putAway.clear()
            it.leaving = null
            requestRead(it)
        }
        leftBehind.clear()
        onWindows(fresh = true)
    }

    /** The phone turned dark or light. Everything is where it was, but may have to be drawn in another colour. */
    fun onShadeChanged() {
        if (stopped) return
        visit?.let(::apply)
        onWindows(fresh = true)
    }

    /** The clock or time zone changed, or a call started or ended. */
    fun onClockOrCallChanged() {
        visit?.let(::apply)
    }

    // Where the user is

    private fun controlled(): Set<String> {
        val settings = settings ?: return emptySet()
        if (!settings.accessibilityConsent || !settings.enabled) return emptySet()
        return settings.apps.keys.flatMapTo(mutableSetOf(), AppPackages::of)
    }

    private fun scene(look: Look): Scene {
        val controlled = controlled()
        if (controlled.isEmpty()) return Scene.Away(null)
        if (!phone.usable()) {
            systemChangedAt = clock.elapsed()
            otherFront = null
            return Scene.Away(null)
        }
        val windows = phone.windows(look)
        val system = windows.filter { it.kind == WindowKind.SYSTEM }.mapTo(mutableSetOf()) { it.id to it.bounds }
        if (system != systemWindows) systemChangedAt = clock.elapsed()
        systemWindows = system
        return SceneReader.read(windows, controlled, visit?.packageName)
    }

    private fun look(look: Look = Look.QUICK) {
        val scene = scene(look)
        val current = visit
        when {
            scene is Scene.Away -> {
                // Where they went is only known if the line below says so.
                if (current != null) otherFront = null
                endVisit()
            }
            scene is Scene.Here && scene.window.packageName != current?.packageName -> {
                if (current != null) otherFront = current.packageName
                endVisit()
                startVisit(scene)
            }
            current != null -> update(current, scene)
        }
        // A window without a name yet is mostly the app that opens next.
        if (scene is Scene.Away && scene.front != null) otherFront = scene.front
        lost = scene is Scene.Unclear && visit == null
        updateListening()
    }

    private fun startVisit(scene: Scene.Here) {
        val packageName = scene.window.packageName
        val app = AppPackages.appOf(packageName) ?: return
        val visit = Visit(app, packageName, scene, fromApp = app !in leftOnShort && otherFront?.let(phone::isOrdinaryApp) == true)
        this.visit = visit
        visit.following.opened(clock.elapsed())
        count(visit)
        coverAsBefore(visit, scene)
        // An app that is still opening can take a second to answer the first read, and grey needs none.
        apply(visit)
        readAfresh(visit)
        // The app may finish drawing before Android starts reporting changes inside it.
        for (wait in FIRST_READS_MILLIS) visit.scope.launch {
            delay(wait)
            requestRead(visit)
        }
    }

    /**
     * Whoever comes back from the home screen mostly finds the page that they left, and would see it until it has been
     * read. Only while nothing else is known to have opened the app: a link, a message in the shade, in a banner or on
     * the lock screen. Those lead to other pages, and messages must never be covered.
     */
    private fun coverAsBefore(visit: Visit, scene: Scene.Here) {
        val before = leftBehind.remove(visit.app) ?: return
        val now = clock.elapsed()
        if (now - before.at > LEFT_LASTS_MILLIS || otherFront?.let(phone::isLauncher) != true) return
        if (before.systemWindows != systemWindows || now - systemChangedAt < MESSAGE_OPENS_MILLIS) return
        if (!before.window.isAbout(scene.window.bounds)) return
        visit.sections.recall(before.covered, scene.window.id, now)
        visit.guessed = before.covered.mapTo(mutableSetOf()) { it.section }
        visit.expected = before
        visit.putAway[scene.window.id] = visit.guessed
    }

    /** The edges of a window move while it opens. Android gives it another number each time it was out of sight. */
    private fun Bounds.isAbout(other: Bounds): Boolean {
        val most = maxOf(width, height) / 20
        return abs(left - other.left) <= most && abs(top - other.top) <= most && abs(right - other.right) <= most && abs(bottom - other.bottom) <= most
    }

    /** Not if the page has changed since it was read: they may have gone to their messages right before they left. */
    private fun leftBehind(visit: Visit): LeftBehind? {
        val now = clock.elapsed()
        val read = visit.read?.takeIf { it.provesAbsence && it.page == visit.page } ?: return null
        // A video goes on changing under its cover.
        val onlyUnderCover = visit.calm && visit.unplaced == 0
        if (read.change != visit.change && !onlyUnderCover && now - read.startedAt >= JUST_READ_MILLIS) return null
        // What they pressed can take that long to open.
        if (visit.tappedAt > 0 && read.startedAt < visit.tappedAt + AFTER_TAP_MILLIS) return null
        // The free row above a feed isn't where it was.
        if (visit.scrolledAt > 0 && read.startedAt < visit.scrolledAt + SCROLL_ENDS_MILLIS) return null
        val covered = read.detections.filter { it.section in visit.shown && it.region?.isEmpty == false && it.escape != Escape.GO_BACK }
        val snapshot = read.snapshot?.takeIf { covered.isNotEmpty() } ?: return null
        val landmarks = covered.flatMapTo(mutableSetOf()) { visit.sections[it.section]?.everyLandmark.orEmpty() }
        return LeftBehind(covered, snapshot.window, now, pagesIn(read), landmarks, snapshot.root.all { it.selected })
    }

    private fun endVisit() {
        val ended = visit ?: return
        visit = null
        leftBehind -= ended.app
        (ended.leaving ?: leftBehind(ended))?.let {
            it.systemWindows = systemWindows
            leftBehind[ended.app] = it
        }
        val onShort = ended.read?.detections.orEmpty().any { it.section == Section.YOUTUBE_SHORTS }
        if (onShort) leftOnShort += ended.app else leftOnShort -= ended.app
        ended.following.left(clock.elapsed())
        ended.scope.cancel()
        attempt("Hiding the cover") { overlays.cover.hide() }
        attempt("Ending greyscale") { setGrey(false) }
        usage.stop()
        phone.forgetScreen(ended.packageName)
        attempt("Clearing the capture hook") { captures.onLeft() }
    }

    private fun update(visit: Visit, scene: Scene) {
        val before = visit.scene
        if (!isUnsure(visit, scene)) visit.held?.seenAt = clock.elapsed()
        if (before == scene && visit.ringing == phone.ringing()) return
        if (scene.isInFront()) visit.leaving = null else if (before.isInFront()) visit.leaving = leftBehind(visit)
        visit.scene = scene
        visit.tapStands = false
        visit.unclearSince = if (scene is Scene.Unclear) visit.unclearSince ?: clock.elapsed() else null
        if (before.window() != scene.window()) moved(visit)
        holdThroughDoubt(visit, before, scene)
        // The edges of a window move while it opens. Only another window is another page.
        if (before.window()?.id != scene.window()?.id) {
            visit.read = null
            visit.outdated = true
            followMenuWindow(visit, scene)
            holdUnderMenu(visit, before, scene)
            putAwayCover(visit, before)
        }
        if (visit.captured && (scene !is Scene.Here || scene.standing == Standing.UNDER_SYSTEM)) {
            visit.captured = false
            captures.onLeft()
        }
        // The keyboard moves the page.
        if (before.window() != scene.window() || before.hasKeyboard() != scene.hasKeyboard()) readAfresh(visit)
        apply(visit)
        requestRead(visit)
    }

    private fun Scene.window() = (this as? Scene.Here)?.window

    private fun Scene.isInFront() = (this as? Scene.Here)?.standing == Standing.IN_FRONT

    private fun Scene.hasKeyboard() = (this as? Scene.Here)?.keyboard != null

    /** Something new is opening. Android can go on remembering it as it was halfway. */
    private fun readAfresh(visit: Visit) {
        endCalm(visit)
        visit.openedAt = clock.elapsed()
        visit.openings += visit.openedAt
        if (visit.openings.size > CONSTANT_OPENINGS) visit.openings.removeFirst()
        visit.page++
        // Some apps report new windows all the time. The Home button is checked together with its page.
        if (!visit.pressingHome) visit.tapStands = false
        visit.restUntil = 0L
        visit.failedReads = 0
        visit.partialReads = 0
        visit.sameReads = 0
        requestRead(visit)
        visit.settledRead?.cancel()
        visit.settledRead = visit.scope.launch {
            delay(PAGE_SETTLES_MILLIS)
            requestRead(visit)
        }
    }

    /**
     * Reads normally use the copy that Android keeps and updates with every change it reports. Now and then that copy
     * is wrong, so it isn't used when something has just opened, when nothing was reported since the last read (it
     * could only give the same answer) and once every few seconds. The slower the page, the longer that is.
     */
    private fun mustBeFresh(visit: Visit): Boolean {
        val now = clock.elapsed()
        visit.confirming?.let { return it }
        if (visit.freshAt < visit.openedAt || now < visit.openedAt + FRESH_AFTER_OPENING_MILLIS) return true
        if (now < visit.settledAt + FRESH_AFTER_BACK_MILLIS) return true
        if (visit.tappedAt > 0 && now >= visit.tappedAt + TAP_TAKES_MILLIS && visit.freshAt < visit.tappedAt + TAP_TAKES_MILLIS) return true
        // An empty area must not stay because Android still remembers what was under it.
        val hides = visit.covered.isNotEmpty() && visit.freshTook <= QUICK_READ_MILLIS
        if (hides && visit.movedAt >= visit.freshAt) return true
        val every = if (hides) FRESH_EVERY_COVERED_MILLIS else FRESH_EVERY_MILLIS
        return now >= nextFreshAt(visit) && (visit.read?.change == visit.change || now >= visit.freshAt + every)
    }

    private fun nextFreshAt(visit: Visit): Long {
        val rested = visit.freshAt + minOf(FRESH_REST * visit.freshTook, LONGEST_FRESH_REST_MILLIS)
        if (visit.stirredAt <= visit.freshAt) return rested
        // Something happens on a quiet screen, so it may well be another page.
        return minOf(rested, maxOf(visit.stirredAt + FRESH_AFTER_OPENING_MILLIS, visit.freshAt + FRESH_EVERY_MILLIS))
    }

    private fun updateListening() = listen(
        when {
            controlled().isEmpty() -> Listening.NOTHING
            visit?.let(::needsScreen) == true -> Listening.SCREEN
            else -> Listening.WINDOWS
        },
    )

    private fun listen(level: Listening) {
        if (level == listening) return
        listening = level.takeIf { phone.listen(it) }
    }

    // Settings

    private fun onSettings(new: DimmerSettings) {
        val removed = settings?.apps?.keys.orEmpty() - new.apps.keys
        settings = new
        for ((app, following) in followingFeeds) following.blocked(new.enabled && isSuggestedBlocked(app, new))
        // Even while Android can't say what is in front.
        if (visit?.app in removed) endVisit()
        // The interface may clear saved time. Nothing may be written after that.
        removed.forEach(usage::discard)
        // The app may have been open already, and then no event will name it.
        look(Look.SETTLED)
        if (lost) lookAgain()
        val visit = visit ?: return
        apply(visit)
        requestRead(visit)
    }

    /** Asks the store, because the service can be stopped, or not know yet, when queued work finally runs. */
    private suspend fun isStillControlled(app: SocialApp): Boolean = app in graph.settings.settings.first().apps

    // Reading the screen

    /** With the schedules that run now. */
    private fun settingsNow(visit: Visit): AppSettings? {
        val all = settings ?: return null
        val normal = all.apps[visit.app] ?: return null
        return Schedules.effective(all.schedules, visit.app, normal, clock.now().also { visit.decidedAt = it }).settings
    }

    /** Also when nothing is blocked, to know how long each section is used. That can be done slowly. */
    private fun needsScreen(visit: Visit): Boolean = settings?.apps?.containsKey(visit.app) == true

    private fun needsScreenSoon(visit: Visit): Boolean = captures.wantsScreen || settingsNow(visit).let {
        it != null && (it.greyscale == GreyscaleMode.SHORT_VIDEOS || it.sections.values.any { mode -> mode == SectionMode.BLOCK })
    }

    /**
     * Reads soon, or not before [at]. An earlier read that is already planned stands: it asks again if it has to.
     * With [atOnce] it doesn't wait until some time after the last read.
     */
    private fun requestRead(visit: Visit, at: Long = clock.elapsed(), atOnce: Boolean = false) {
        if (visit !== this.visit || !needsScreen(visit)) return
        val now = clock.elapsed()
        val every = when {
            !needsScreenSoon(visit) -> READ_FOR_USAGE_EVERY_MILLIS
            visit.failedReads == 0 && visit.sameReads < STEADY_AFTER_READS -> READ_EVERY_MILLIS
            else -> READ_STEADY_EVERY_MILLIS
        }
        val due = if (atOnce) maxOf(at, now) else maxOf(at, now, maxOf(lastReadAt + every, visit.restUntil))
        if (visit.reading || visit.pressing) {
            visit.readAgainAt = minOf(visit.readAgainAt ?: due, due)
            return
        }
        if (visit.nextReadAt.let { it != null && it <= due }) return
        visit.nextRead?.cancel()
        visit.nextReadAt = due
        visit.nextRead = visit.scope.launch {
            delay(due - now)
            visit.nextReadAt = null
            read(visit)
        }
    }

    private suspend fun read(visit: Visit) {
        val found = visit.foundHome
        readNow(visit)
        if (visit.foundHome === found) visit.foundHome = null
    }

    /** What this finds may be decided on before the read is, and must not take a cover away that the read is about. */
    private fun lookFor(visit: Visit, since: Long) {
        visit.lookingSince = since
        look()
        visit.lookingSince = null
    }

    /** Null when no read is running. One that is due counts as well: it only waits for the main thread, which can be busy for seconds. */
    private fun readSince(visit: Visit): Long? =
        if (visit.reading) visit.readingSince else visit.lookingSince ?: visit.nextReadAt?.takeIf { it <= clock.elapsed() }

    private suspend fun readNow(visit: Visit) {
        if (visit.pressing) return requestRead(visit)
        if (visit.closing.let { it != null && it == visit.scene.window()?.id }) return requestRead(visit, clock.elapsed() + HOME_CHECK_MILLIS)
        // Also when it stops before reading, or two lists of windows that disagree would keep it going without a rest.
        lastReadAt = clock.elapsed()
        lookFor(visit, since = lastReadAt)
        val here = visit.scene as? Scene.Here ?: return
        // Coming back into view asks for a new read.
        if (visit !== this.visit || here.standing == Standing.UNDER_SYSTEM || !needsScreen(visit)) return
        val startedAt = clock.elapsed()
        val change = visit.change
        val turn = visit.turn
        val page = visit.page
        val fresh = mustBeFresh(visit)
        visit.confirming = null
        val freshBefore = visit.freshAt
        if (fresh) visit.freshAt = startedAt
        // Android copied the first part a moment ago, when the last read ran out of time.
        val goesOn = visit.read.let { it != null && it.fresh && !it.complete && it.change == change }
        visit.reading = true
        visit.readingSince = startedAt
        visit.outdated = false
        visit.overtaken = false
        val read = try {
            withContext(readContext) {
                val began = clock.elapsed()
                val reading = attempt("Reading the screen", null) {
                    phone.capture(here.window, fresh) { isActive && !visit.outdated }
                }
                val ended = clock.elapsed()
                val nothing = Read(null, emptyList(), startedAt, change, fresh, page = page, endedAt = ended, cost = ended - began)
                attempt("Finding the sections", nothing) {
                    val snapshot = reading?.snapshot?.let { it.copy(packageName = AppPackages.realName(it.packageName)) }
                        ?: return@withContext nothing
                    val found = graph.detector.detect(snapshot).filter { it.section.app == visit.app }
                    val landmarks = snapshot.landmarks()
                    val video = found.firstOrNull { it.fromChat }
                    val askedAt = clock.elapsed()
                    val stillOpen = video?.let { phone.watch(here.window, it.marks) }?.invoke()?.not()
                    nothing.copy(
                        snapshot = snapshot, detections = found, fresh = reading.fresh || goesOn, hasGaps = reading.hasGaps,
                        landmarks = landmarks, stillOpen = stillOpen, askedAt = askedAt,
                    )
                }
            }
        } finally {
            visit.reading = false
        }
        heldUp(visit, read.cost, usual = maxOf(visit.read?.cost ?: 0L, visit.freshTook))
        if (fresh) visit.freshTook = if (read.snapshot == null) 0L else read.cost
        // Android 12 and older can't always do it.
        if (fresh && read.snapshot != null && !read.fresh) visit.freshAt = freshBefore
        lookFor(visit, since = startedAt)
        if (visit !== this.visit) return
        val again = visit.readAgainAt
        visit.readAgainAt = null
        if (visit.overtaken && read.snapshot?.complete != true) {
            visit.freshAt = freshBefore
            return requestRead(visit, atOnce = true)
        }
        // If another window came or the phone was turned meanwhile, another read has already been asked for.
        if (visit.scene.window()?.id == here.window.id && visit.turn == turn && needsScreen(visit)) {
            accept(visit, read, here.window.id)
        }
        if (again != null) requestRead(visit, again)
    }

    private fun accept(visit: Visit, read: Read, windowId: Int) {
        val snapshot = read.snapshot
        // The window is in front, so an invisible one is a mistake or about to change. Nothing was learned.
        val seen = snapshot?.root?.visible == true
        val last = visit.lastTry
        visit.lastTry = read
        if (last != null && last.page == read.page && read.page == visit.page && isSame(visit, last, read) &&
            minOf(last.cost, read.cost) > NORMAL_READ_MILLIS
        ) {
            visit.restUntil = read.endedAt + read.cost
        }
        if (!seen) {
            visit.failedReads++
            visit.sections.interrupted()
            // Android doesn't always report that a window can be read again.
            readAgainLater(visit, atMost = if (snapshot == null) Long.MAX_VALUE else UNSEEN_CHECK_MILLIS)
            // One failed read says nothing. After more, what was seen before is too old to act on.
            if (visit.failedReads == 1) return
        } else {
            visit.failedReads = 0
        }
        val same = visit.read?.detections == read.detections
        visit.sameReads = if (visit.read.let { it != null && isSame(visit, it, read) }) visit.sameReads + 1 else 0
        if (visit.sameReads > 0 && read.complete && isEmptyPage(visit, read)) visit.calmReads++ else endCalm(visit)
        visit.stillReads = if (same && seen && read.change == visit.change) visit.stillReads + 1 else 0
        when {
            !seen -> Unit
            !read.provesAbsence -> readAgainLater(visit)
            else -> {
                visit.partialReads = 0
                // Once the changes stop, a fresh read makes sure.
                if (!read.fresh) requestRead(visit, maxOf(read.startedAt + if (visit.calm) CALM_CHECK_MILLIS else PAGE_SETTLES_MILLIS, nextFreshAt(visit)))
            }
        }
        visit.readBefore = visit.read
        visit.read = read
        read.detections.firstOrNull { it.whole != null }?.let {
            visit.rowHeight = maxOf(visit.rowHeight, rowHeight(it))
            if (read.provesAbsence && rowHeight(it) > 0) visit.rowMargin = it.rowMargin
            if (rowHeight(it) in 1..visit.rowHeight && !lacksRow(visit, it)) visit.rowTries = 0
        }
        if (snapshot != null && seen) {
            visit.pageNumber = pageNumbers.getOrPut(visit.app) { PageNumbers() }.of(snapshot, read.detections.map { it.section }, read.provesAbsence)
        }
        if (snapshot != null) {
            visit.sections.update(
                Sighting(
                    read.detections, read.startedAt, windowId, read.complete, read.hasGaps,
                    isScreen = snapshot.windowClass != null, endedAt = read.endedAt, fresh = read.fresh,
                    landmarks = read.landmarks, isOpen = { snapshot.root.isOpenTab(it) },
                ),
            ) { section -> arrival(visit, section, read.startedAt) }
            check(visit, read)
            learnLandmarks(visit, read)
            if (isRealScreen(visit, read)) {
                val missing = visit.app.allSections - read.detections.mapTo(mutableSetOf()) { it.section }
                missing.forEach { visit.seenWithout.putIfAbsent(it, read) }
            }
        }
        if (snapshot != null && seen) {
            followMenu(visit, read, windowId)
            followFeeds(visit, read, windowId)
        }
        if (snapshot != null && seen) {
            visit.captured = true
            captures.onCapture(snapshot, read.detections)
        }
        apply(visit, justRead = true)
        returnToLink(visit, read)
    }

    /**
     * YouTube doesn't show that a Short was opened by a link, and after Back alone it can go on in a small window. So its
     * Home is pressed first, and one Back from there leads to the app with the link. When in doubt the user stays on Home.
     */
    private fun returnToLink(visit: Visit, read: Read) {
        val until = visit.returnUntil ?: return
        if (visit !== this.visit || read.startedAt < visit.settledAt) return
        val scene = visit.scene as? Scene.Here
        val mayPress = scene != null && scene.standing == Standing.IN_FRONT && scene.focused && scene.keyboard == null && !scene.hasNeighbour
        val found = read.detections.map { it.section }
        when {
            !mayPress || visit.tappedAt > 0 || clock.elapsed() > until -> visit.returnUntil = null
            // Home hasn't taken the press yet, or a part of the page is missing.
            Section.YOUTUBE_SHORTS in found || !read.provesAbsence -> Unit
            // The user has gone on.
            Section.YOUTUBE_HOME !in found -> visit.returnUntil = null
            // Back could open the video in the small player again.
            read.detections.any { it.around != null } -> visit.returnUntil = null
            !read.fresh || read.page != visit.page -> {
                visit.confirming = true
                requestRead(visit, atOnce = true)
            }
            else -> {
                visit.returnUntil = null
                visit.sections.presses.add(clock.elapsed())
                attempt("Going back to a link", false) { phone.back() }
            }
        }
    }

    /** A page is covered, and there is nothing in it that has to stay usable or that Dimmer still wants to do. */
    private fun isEmptyPage(visit: Visit, read: Read): Boolean =
        visit.unproven.isEmpty() && visit.held == null && visit.menu == null &&
            visit.covered.any { it.kind != SectionKind.BUTTON } &&
            read.detections.none { it.around != null || visit.rowTries < MOST_ROW_TRIES && lacksRow(visit, it) }

    /** The same sections. Where they are only matters for what lies over them. */
    private fun isSame(visit: Visit, one: Read, other: Read): Boolean {
        fun Read.sections() = detections.map { it.section }
        fun Read.places() = detections.filter { it.section in visit.shown }.map { it.region }
        return one.sections() == other.sections() && one.places() == other.places()
    }

    private fun ScreenNode.isOpenTab(tab: TapTarget): Boolean {
        fun ScreenNode.hasSelected(): Boolean = visible && (selected || children.any { it.hasSelected() })
        return visible && (viewId == tab.viewId && bounds == tab.bounds && hasSelected() || children.any { it.isOpenTab(tab) })
    }

    /** Whether what was shown again without a read is really there. */
    private fun check(visit: Visit, read: Read) {
        visit.guessed -= read.detections.filter { it.region?.isEmpty == false }.mapTo(mutableSetOf()) { it.section }
        val checked = visit.unproven.filterValues { read.startedAt >= it }.keys
        val (found, missing) = checked.partition { section -> read.detections.any { it.section == section && it.region?.isEmpty == false } }
        visit.unproven -= found.toSet()
        if (!read.provesAbsence) return
        // An app can show its page in pieces when it comes back.
        val mayLoad = clock.elapsed() < visit.startedAt + GUESS_LASTS_MILLIS && visit.expected?.let { isElsewhere(read, it) } == false
        val loading = if (mayLoad) visit.guessed else emptySet()
        if (loading.isNotEmpty()) requestRead(visit, clock.elapsed() + READ_STEADY_EVERY_MILLIS)
        val lost = visit.shown.filter { section -> section !in loading && read.detections.none { it.section == section } }
        val gone = missing.toSet() - loading + lost.filter { isGone(visit, read, it) }
        visit.unproven -= gone
        visit.shown -= gone
        visit.covered -= gone
        val isQuick = visit.freshTook <= QUICK_READ_MILLIS
        // One of the two has to be fresh, and a slow page needn't be asked twice.
        if ((isQuick || read.fresh) && lost.any { it !in gone && !isSamePage(visit, read, it) }) {
            visit.confirming = isQuick
            requestRead(visit, clock.elapsed() + READ_EVERY_MILLIS, atOnce = true)
        }
    }

    /**
     * [read] shows something that wasn't on the page that was [left], such as a chat. Otherwise it can be that page with
     * a part still missing. A page without any large element of its own counts as another one once there is much on it.
     */
    private fun isElsewhere(read: Read, left: LeftBehind): Boolean {
        val root = read.snapshot?.root ?: return false
        fun ScreenNode.isSameTab(other: ScreenNode) = viewId == other.viewId && abs(bounds.left - other.bounds.left) <= left.window.width / 20
        return !left.pages.containsAll(pagesIn(read)) || !left.landmarks.containsAll(read.landmarks) ||
            root.all { it.selected }.any { tab -> left.tabs.none { tab.isSameTab(it) } } ||
            root.all { it.className == "android.widget.EditText" }.isNotEmpty() ||
            read.landmarks.isEmpty() && root.hasAtLeast(REAL_SCREEN_NODES)
    }

    private fun pagesIn(read: Read): Set<Section> = read.detections.map { it.section }.filterTo(mutableSetOf()) { it.kind == SectionKind.PAGE }

    /** Everything on screen that is [wanted]. */
    private fun ScreenNode.all(wanted: (ScreenNode) -> Boolean): List<ScreenNode> =
        if (!visible) emptyList() else listOf(this).filter(wanted) + children.flatMap { it.all(wanted) }

    /** The area of [section] isn't only lost for a moment: there is another page now, or two reads lack it, one of them fresh. */
    private fun isGone(visit: Visit, read: Read, section: Section): Boolean {
        val pages = visit.sections[section]?.pages.orEmpty()
        if (read.detections.any { it.section.kind == SectionKind.PAGE && it.section !in pages }) return true
        val afterTap = read.startedAt >= visit.tappedAt && read.startedAt - visit.tappedAt < AFTER_TAP_MILLIS
        if (afterTap && read.fresh && !isSamePage(visit, read, section)) return true
        val before = visit.readBefore ?: return false
        if (!before.lacks(section)) return false
        // The page has come to rest without it.
        if (read.fresh && before.fresh && isUnchanged(visit, before) && isUnchanged(visit, read)) return true
        return (read.fresh || before.fresh) && !isSamePage(visit, read, section)
    }

    /** A feed can look like something unknown while it scrolls, although it is still there. */
    private fun isSamePage(visit: Visit, read: Read, section: Section): Boolean {
        val stay = visit.sections[section] ?: return false
        val own = stay.landmarks - visit.landmarksElsewhere[section].orEmpty()
        return section.kind != SectionKind.BUTTON && own.isNotEmpty() && read.landmarks.containsAll(own) &&
            stay.everyLandmark.containsAll(read.landmarks)
    }

    /** What is there without a section, such as the frame around all tabs, says nothing about being on its page. */
    private fun learnLandmarks(visit: Visit, read: Read) {
        if (!read.provesAbsence) return
        for (section in visit.app.allSections) {
            if (read.detections.any { it.section == section }) continue
            val isAway = visit.sections[section]?.isOver(read.startedAt) != false || section !in visit.shown
            if (isAway) visit.landmarksElsewhere.getOrPut(section, ::mutableSetOf) += read.landmarks
        }
    }

    /** Something to go back to, not a start screen, an app that is still loading, or the section on its way. */
    private fun isRealScreen(visit: Visit, read: Read): Boolean =
        read.provesAbsence && isUnchanged(visit, read) && (
            // The bar with its buttons can be there before anything else.
            read.detections.any { it.section.kind != SectionKind.BUTTON } ||
                isLoaded(visit, read) && read.snapshot?.root?.hasAtLeast(REAL_SCREEN_NODES) == true
            )

    private fun isLoaded(visit: Visit, read: Read) = read.startedAt >= visit.startedAt + LOADED_MILLIS

    /** Nothing was reported since it began. */
    private fun isUnchanged(visit: Visit, read: Read) = read.change == visit.change && read.page == visit.page

    /** Even if Android reports nothing, but less and less often. */
    private fun readAgainLater(visit: Visit, atMost: Long = Long.MAX_VALUE) {
        val wait = AFTER_PARTIAL_READS_MILLIS[minOf(visit.partialReads, AFTER_PARTIAL_READS_MILLIS.size - 1)]
        if (wait < atMost) visit.partialReads++
        requestRead(visit, clock.elapsed() + minOf(wait, atMost))
    }

    private fun arrival(visit: Visit, section: Section, now: Long): Arrival {
        // A page that comes without any reported change is the app still opening.
        val elsewhere = visit.seenWithout[section]?.takeUnless { isUnchanged(visit, it) }
        return when {
            elsewhere != null && (isLoaded(visit, elsewhere) || now - elsewhere.endedAt >= SETTLED_IN_MILLIS) -> Arrival.INSIDE
            else -> Arrival.OUTSIDE
        }
    }

    private fun ScreenNode.hasAtLeast(count: Int): Boolean {
        var left = count
        fun ScreenNode.visit(): Boolean = --left <= 0 || children.any { it.visit() }
        return visit()
    }

    /** What is on screen, including a covered section that the detector loses for a moment. */
    private fun detections(visit: Visit): List<Detection> {
        val now = clock.elapsed()
        val found = visit.read?.detections.orEmpty().associateByTo(linkedMapOf()) { it.section }
        for (section in visit.shown + visit.unproven.keys) {
            val stay = visit.sections[section] ?: continue
            if (found[section]?.region?.isEmpty == false || now >= coverEnds(visit, stay)) continue
            found[section] = stay.detection.copy(region = stay.region)
        }
        return found.values.map { withRow(visit, it) }
    }

    private fun followMenuWindow(visit: Visit, scene: Scene) {
        val menu = visit.menu?.takeIf { it.window == null } ?: return
        val window = scene.window()?.id ?: return
        if (menu.next == null && window != menu.from) menu.next = window
        else if (menu.next != null && window != menu.next) visit.menu = null
    }

    /** It can be told no longer that a menu which opens now is the one that Dimmer asked for. */
    private fun isMenuOverdue(visit: Visit, menu: OwnMenu, read: Read, windowId: Int, isMenu: Boolean): Boolean {
        val waited = read.startedAt - menu.openedAt
        if (waited >= MENU_OPENS_MILLIS) return true
        if (windowId != menu.from) return windowId != menu.next
        return menu.otherSeen || visit.page > menu.page + 1 || !isMenu && read.provesAbsence && waited >= MENU_COMES_MILLIS
    }

    /** Only the menu that Dimmer opened may be used, not one that the user opens after it. */
    private fun followMenu(visit: Visit, read: Read, windowId: Int) {
        val menu = visit.menu ?: return
        if (read.startedAt < menu.openedAt) return
        val offers = read.detections.any { it.tap?.step == TapStep.IN_MENU }
        // The rule for the menu names no area, unlike the one for the feed.
        val isMenu = offers || windowId != menu.from && read.detections.any { it.escape == Escape.TAP && it.region == null }
        if (menu.window == null) {
            if (isMenuOverdue(visit, menu, read, windowId, isMenu)) {
                visit.menu = null
                return
            }
            if (isMenu) menu.window = windowId
        }
        val gone = when (menu.window) {
            null -> false
            windowId -> !isMenu && read.provesAbsence
            else -> true
        }
        if (windowId != menu.from) menu.otherSeen = true
        if (gone) visit.menu = null else menu.strangeReads = if (offers || !read.provesAbsence) 0 else menu.strangeReads + 1
    }

    // Carrying out decisions

    /** Makes the phone match the engine's decision. Something is only pressed when the screen was [justRead]. */
    private fun apply(visit: Visit, justRead: Boolean = false) {
        if (visit !== this.visit) return
        visit.ringing = phone.ringing()
        if (visit.ringing) return makeWay(visit)
        val appSettings = settingsNow(visit) ?: return
        if (appSettings != visit.settings) {
            visit.following.blocked(suggested(visit)?.let(appSettings::blocks) == true)
            visit.settings = appSettings
            visit.tapStands = false
            // A schedule began or ended. Acting on it takes a read from now.
            requestRead(visit)
        }
        val scene = sceneNow(visit)
        bringBackCover(visit, scene)
        val decision = graph.engine.decide(EngineInput(visit.app, appSettings, detections(visit)))
        val wanted = wanted(visit, decision.action)
        // Something is about to be pressed, or nothing is covered.
        if (wanted !is Wanted.Cover) endCalm(visit)
        visit.buttons = decision.buttons

        // Until the changed window has been read, short videos are neither there nor gone.
        val unread = visit.read == null && appSettings.greyscale == GreyscaleMode.SHORT_VIDEOS
        // Neither does a read that was cut short prove that they are gone.
        val unsure = visit.read.let { it?.snapshot != null && !it.complete } && inShortVideos(visit) &&
            appSettings.greyscale == GreyscaleMode.SHORT_VIDEOS
        setGrey(mayBeGrey(scene) && (decision.greyscale || (unread || unsure) && grey))
        if (grey) tryGreyAgain(visit)
        if (scene is Scene.Here) {
            when (scene.standing) {
                Standing.IN_FRONT -> carryOut(visit, wanted, scene, justRead)
                Standing.BESIDE -> besideAnotherApp(visit, wanted, scene, justRead)
                Standing.UNDER_SYSTEM -> putAwayCover(visit, scene)
            }
        } else {
            putAwayCover(visit, visit.scene)
        }
        if (visit === this.visit) finish(visit)
    }

    private fun finish(visit: Visit) {
        count(visit)
        wakeAgain(visit)
        watchFront(visit)
    }

    /** An unknown list of windows usually lasts a moment. After that, another app may well be in front. */
    private fun sceneNow(visit: Visit): Scene =
        if (unclearFor(visit) >= UNCLEAR_LASTS_MILLIS) Scene.Behind() else visit.scene

    /** Grey affects the whole display, so not while another app is in front or being used beside this one. */
    private fun mayBeGrey(scene: Scene): Boolean =
        scene !is Scene.Behind && (scene as? Scene.Here)?.standing != Standing.BESIDE

    /** The phone is ringing: nothing may be in the way. */
    private fun makeWay(visit: Visit) {
        visit.tapStands = false
        putAwayCover(visit, visit.scene)
        // A call that is only a banner over the app changes nothing.
        if (!mayBeGrey(sceneNow(visit))) setGrey(false)
        finish(visit)
    }

    /** Before the app's own Home button, which is pressed in its own window: is everything still as in [scene]? */
    private fun isUnchanged(visit: Visit, scene: Scene.Here): Boolean =
        if (scene.standing == Standing.BESIDE) scene(Look.BEFORE_ACTING) == scene && !phone.ringing()
        else inFront(visit, Look.BEFORE_ACTING) == scene

    /** The one question before Back and the phone's Home: is the app surely in front right now, with no call ringing? Null if not. */
    private fun inFront(visit: Visit, look: Look): Scene.Here? = (scene(look) as? Scene.Here)?.takeIf {
        it.standing == Standing.IN_FRONT && it.window.packageName == visit.packageName && !phone.ringing()
    }

    /** Or were a moment ago, as far as can be told. */
    private fun inShortVideos(visit: Visit): Boolean =
        visit.app.sections.filter { it.isShortVideo }.mapNotNull { visit.sections[it] }.any {
            val now = clock.elapsed()
            !it.isOver(now) && now - it.seenAt < SectionVisit.GONE_WHEN_UNSURE_MILLIS
        }

    private fun unclearFor(visit: Visit): Long = visit.unclearSince?.let { clock.elapsed() - it } ?: 0L

    /** Only time when the app can really be seen and used counts. */
    private fun count(visit: Visit) {
        val here = visit.scene as? Scene.Here
        if (here != null && here.standing != Standing.UNDER_SYSTEM) usage.count(visit.app, sectionInUse(visit)) else usage.stop()
    }

    /** What the user is looking at, or null for the rest of the app. A section they can't see doesn't count. */
    private fun sectionInUse(visit: Visit): Section? {
        val read = visit.read
        // Nothing is known while a changed window is being read, so it goes on as it was for a while.
        if (read?.snapshot == null) return usage.section?.takeIf {
            clock.elapsed() - (visit.sections[it]?.seenAt ?: 0L) < SECTION_COUNTS_UNSEEN_MILLIS
        }
        val seen = read.detections.filter { it.section.kind == SectionKind.PAGE }
        // A viewer lies over the page it was opened from.
        val top = seen.firstOrNull { it.escape == Escape.GO_BACK } ?: seen.firstOrNull()
        // The cover of a suggested feed lies over the feed it is part of.
        val underCover = top?.escape != Escape.GO_BACK && visit.covered.any { it.kind == SectionKind.SUGGESTED }
        if (top != null) return top.section.takeUnless { it in visit.covered || underCover }
        // The detector can lose it for a moment.
        return usage.section?.takeUnless { section ->
            val stay = visit.sections[section]
            section in visit.covered || stay == null || stay.isOver(clock.elapsed()) ||
                clock.elapsed() - stay.seenAt >= SECTION_COUNTS_UNSEEN_MILLIS
        }
    }

    private fun carryOut(visit: Visit, wanted: Wanted, scene: Scene.Here, justRead: Boolean) = when (wanted) {
        Wanted.Nothing -> showCover(visit, emptyList(), scene)
        is Wanted.Cover -> cover(visit, wanted.areas, scene, justRead)
        is Wanted.Leave -> leave(visit, wanted, scene, justRead)
        is Wanted.Tap -> tap(visit, wanted, scene, justRead)
        Wanted.CloseMenu -> closeMenu(visit, scene, justRead)
    }

    /**
     * The other half of a split screen is in use, and Back and the phone's Home would go there. Only the app's own Home
     * button can be pressed, and only the area inside this app may be touched.
     */
    private fun besideAnotherApp(visit: Visit, wanted: Wanted, scene: Scene.Here, justRead: Boolean) = when (wanted) {
        Wanted.Nothing, Wanted.CloseMenu -> showCover(visit, emptyList(), scene)
        is Wanted.Cover -> showCover(visit, wanted.areas.map { withWayOut(visit, it) }, scene)
        is Wanted.Leave ->
            if (wanted.home != null && visit.sections[wanted.section]?.nextExit(hasHomeButton = true) == Exit.HOME_BUTTON) leave(visit, wanted, scene, justRead)
            else showCover(visit, visit.sections[wanted.section]?.takeIf { it.detection.fromChat }?.let { coverWhileOpen(visit, it, wanted, scene) }.orEmpty(), scene)
        is Wanted.Tap -> showCover(visit, wanted.areas, scene)
    }

    /**
     * A feed that was scrolled before it was blocked has no bars, and a cover would leave no way out. It is scrolled
     * back first, which mostly brings them. That is tried twice in a visit. The same brings back the row that stays free.
     */
    private fun cover(visit: Visit, areas: List<CoverArea>, scene: Scene.Here, justRead: Boolean) {
        val open = areas.map { withWayOut(visit, it) }
        val scrolled = visit.read?.detections.orEmpty().filter { lacksRow(visit, it) }.map { it.section }
        val withoutRow = open.firstOrNull { it.section in scrolled && visit.rowTries < MOST_ROW_TRIES && clock.elapsed() >= visit.scrolledAt + SCROLL_ENDS_MILLIS }
        val untitled = open.firstOrNull { isEitherFeed(visit, it.section) }
        val area = withoutRow ?: (untitled ?: open.firstOrNull { hidesBars(visit, it) && it.section !in visit.covered })?.takeIf { visit.barTries < MOST_BAR_TRIES }
        if (area == null || !scene.focused || scene.keyboard != null) return showCover(visit, open, scene)
        if (withoutRow != null || untitled != null) surelyIn(visit, area.section, null, scene, justRead, cover = open) ?: return
        else surelyIn(visit, area.section, area.region, scene, justRead) ?: return
        if (withoutRow != null) visit.rowTries++ else visit.barTries++
        visit.scrollsUntil = clock.elapsed() + READ_LASTS_MILLIS
        act(visit, area.section, scene, isHome = false, { phone.findList(scene.window, area.region) }) { result, _ ->
            val settles = if (result == Press.DONE) SETTLE_IN_APP_MILLIS else 0L
            visit.settledAt = clock.elapsed() + settles
            readWhenSettled(visit, settles)
        }
    }

    private fun hidesBars(visit: Visit, area: CoverArea): Boolean =
        area.style == CoverStyle.BLANK && visit.sections[area.section]?.detection?.barsHidden == true

    /** Leaves the place of the lower bar free while the bars are hidden, where the user can scroll until they are back. */
    private fun withWayOut(visit: Visit, area: CoverArea): CoverArea {
        if (!hidesBars(visit, area)) return area
        // Around a small player there are several areas, and only the end of the page is where the bar goes.
        val end = (visit.sections[area.section]?.detection?.region ?: area.region).bottom - BAR_PIXELS
        return area.copy(region = area.region.run { copy(bottom = bottom.coerceAtMost(end).coerceAtLeast(top)) })
    }

    /** What is left of this area beside [window]. A hidden button isn't cut into pieces. */
    private fun CoverArea.around(window: Bounds): List<CoverArea> = when {
        region.within(window).isEmpty -> listOf(this).filterNot { region.isEmpty }
        style != CoverStyle.BLANK -> emptyList()
        else -> region.without(window).map { copy(region = it, behindBar = behindBar.takeIf { _ -> it.bottom == region.bottom }) }
    }

    private fun areaOf(section: Section, region: Bounds?): List<CoverArea> =
        listOfNotNull(region?.takeUnless { it.isEmpty }?.let { CoverArea(section, it) })

    private fun areaOf(tap: Action.Tap): List<CoverArea> =
        (listOf(tap.fallback) + tap.others).flatMap { areaOf(tap.section, it) }.map { it.copy(behindBar = tap.behindBar) }

    private fun hideCover(visit: Visit) {
        visit.shown = emptySet()
        visit.covered = emptySet()
        visit.unproven.clear()
        if (showHeld(visit)) return
        visit.areas = emptyList()
        overlays.cover.hide()
    }

    /** The window of [scene] is out of sight or makes way for something, but the page in it will mostly still be there. */
    private fun putAwayCover(visit: Visit, scene: Scene) {
        val window = scene.window()
        if (window != null && visit.shown.isNotEmpty()) visit.putAway[window.id] = visit.shown
        hideCover(visit)
    }

    /** Reading takes a moment in which the user would see what was hidden. The read that follows [check]s it. */
    private fun bringBackCover(visit: Visit, scene: Scene) {
        if (scene !is Scene.Here || scene.standing == Standing.UNDER_SYSTEM) return
        visit.putAway.remove(scene.window.id)?.forEach { visit.unproven[it] = clock.elapsed() }
    }

    /**
     * Covers [areas] of the page and hides or guards the buttons, and nothing else.
     *
     * A cover stays through a moment without its area, so it doesn't flicker, but goes when the area hasn't been
     * found again for about a second. Until then the screen is read again even if Android reports no change.
     */
    private fun showCover(visit: Visit, areas: List<CoverArea>, scene: Scene.Here) {
        if (isHeld(visit)) return hideCover(visit)
        val now = clock.elapsed()
        val visible = (areas + visit.buttons).flatMap { area ->
            val stay = visit.sections[area.section] ?: return@flatMap emptyList()
            // A slow read is still looking for it, and what it finds asks for the next one.
            if (!visit.calm || !visit.reading) requestRead(visit, stay.regionAt + checkEvery(visit))
            if (now >= coverEnds(visit, stay) || visit.read.let { it != null && hasClosed(visit, it, stay) }) return@flatMap emptyList()
            if (area.section !in visit.shown && area.section !in visit.unproven && !mayLand(visit, stay)) {
                if (!mayReturn(visit, stay, scene)) return@flatMap emptyList()
                visit.unproven[area.section] = now
            }
            var region = area.region.within(scene.window.bounds)
            // Covers sit above the keyboard, so keep them off its keys.
            scene.keyboard?.let { region = region.copy(bottom = minOf(region.bottom, it.top)) }
            // Never over a pop-up window that is being used, only around it. Split screen windows may share an edge.
            val inTheWay = scene.inUse?.takeIf { inUse -> region.within(inUse).let { it.width > SHARED_EDGE_PIXELS && it.height > SHARED_EDGE_PIXELS } }
            // While the keyboard is open the bar isn't there.
            val open = area.copy(region = region, behindBar = area.behindBar.takeIf { scene.keyboard == null })
            if (inTheWay == null) listOf(open).filterNot { region.isEmpty } else open.around(inTheWay)
        }
        if (visible.isEmpty()) return hideCover(visit)
        visit.shown = visible.mapTo(mutableSetOf()) { it.section }
        visit.covered = visible.filter { it.style == CoverStyle.BLANK }.mapTo(mutableSetOf()) { it.section }
        visit.shown.forEach { visit.known += scene.window.id to it }
        visit.areas = visible
        overlays.cover.show(visible, CoveredApp(visit.app, scene.window.id, scene.window.bounds, visit.pageNumber))
    }

    /**
     * A new cover needs an area that was seen just now. After a slow read the page may be another one if something
     * changed meanwhile. It is believed when the read before it found the same on this page, or a slow page that keeps
     * changing would stay open.
     */
    private fun mayLand(visit: Visit, stay: SectionVisit): Boolean {
        val read = visit.read ?: return false
        return clock.elapsed() < stay.regionAt + COVER_LASTS_MILLIS && isRecent(visit, read, stay.detection.section)
    }

    /** What [read] found of [section] is new, or nothing has happened since, or the read before it on this page found the same. */
    private fun isRecent(visit: Visit, read: Read, section: Section): Boolean {
        val quick = read.page == visit.page && clock.elapsed() - read.startedAt <= NORMAL_READ_MILLIS
        if (quick || isUnchanged(visit, read)) return true
        val before = visit.readBefore ?: return false
        return before.page == visit.page && before.detections.any { it.section == section }
    }

    /**
     * One slow read is enough for what was covered in this window before. Otherwise two in a row are, because some
     * windows are reported as new all the time, and a slow read never sees the end of that. The next one [check]s it.
     * A video from a chat was asked for once more right after the read, so that it can't be watched until the next.
     */
    private fun mayReturn(visit: Visit, stay: SectionVisit, scene: Scene.Here): Boolean {
        val read = visit.read ?: return false
        val section = stay.detection.section
        fun Read?.found() = this != null && detections.any { it.section == section }
        val known = scene.window.id to section in visit.known && read.page == visit.page
        val isThere = read.stillOpen == true && stay.detection.fromChat
        return (known || isThere || visit.readBefore.found()) && read.found() && clock.elapsed() < stay.regionAt + COVER_LASTS_MILLIS
    }

    /**
     * What [read] found is gone since: after Back, or a video from a chat at the end of the read already. That answer
     * was wrong if the next read finds the video again.
     */
    private fun hasClosed(visit: Visit, read: Read, stay: SectionVisit): Boolean {
        val wasWrong = visit.readBefore.let { it != null && it.stillOpen == false && it.askedAt <= read.startedAt }
        return stay.wentAfter(read.startedAt) || read.stillOpen == false && !wasWrong && stay.detection.fromChat
    }

    private fun Read?.lacks(section: Section): Boolean =
        this != null && provesAbsence && detections.none { it.section == section }

    private fun checkEvery(visit: Visit): Long = when {
        visit.still -> STILL_CHECK_MILLIS
        visit.calm -> CALM_CHECK_MILLIS
        else -> COVER_CHECK_MILLIS
    }

    /** When a cover goes unless its area is found again. Over a still or calm screen it is looked for less often. */
    private fun coverEnds(visit: Visit, stay: SectionVisit): Long {
        val section = stay.detection.section
        // However slow the app is: it can have opened on messages.
        if (section in visit.guessed) return visit.startedAt + GUESS_LASTS_MILLIS
        val readSince = readSince(visit)
        visit.unproven[section]?.let { since ->
            return maxOf(since + COVER_LASTS_MILLIS, readSince?.let { it + READ_LASTS_MILLIS } ?: 0L)
        }
        val there = visit.read?.detections.orEmpty().any { it.section == section && it.region?.isEmpty == false }
        val foundLast = if (there) stay.regionAt + checkEvery(visit) - COVER_CHECK_MILLIS else stay.regionAt
        // No read looks for it while it is asked whether Back has worked.
        val closes = if (visit.closing != null && stay.wasPressed) visit.backFrom else 0L
        val ends = maxOf(foundLast, visit.stillUntil, closes) + COVER_LASTS_MILLIS
        return when {
            // Whatever is being read or waited for now, two reads have said that it is gone.
            // On a still page it may have been looked for long ago, so it is the first of those that counts.
            visit.read.lacks(section) && visit.readBefore.lacks(section) -> maxOf(stay.regionAt + COVER_LASTS_MILLIS, (stay.missingSince ?: 0L) + MISSING_LASTS_MILLIS)
            // A slow app is still being asked whether the area is there.
            readSince != null -> maxOf(ends, readSince + READ_LASTS_MILLIS)
            there -> maxOf(ends, visit.restUntil + COVER_LASTS_MILLIS, visit.scrollsUntil)
            else -> ends
        }
    }

    private fun setGrey(on: Boolean) {
        if (on == grey) return
        grey = on
        graph.greyscale.set(on)
    }

    /** Turning it on can fail for a moment. This changes nothing if it worked. */
    private fun tryGreyAgain(visit: Visit) {
        if (visit.greyTriedAgain) return
        visit.greyTriedAgain = true
        visit.scope.launch {
            delay(GREY_AGAIN_MILLIS)
            if (grey) graph.greyscale.set(true)
        }
    }

    // Leaving a section

    private fun wanted(visit: Visit, action: Action): Wanted = when (action) {
        Action.None -> if (inUselessMenu(visit)) Wanted.CloseMenu else Wanted.Nothing
        // Without its title in sight, the other feed looks just like the suggested one.
        is Action.Cover -> action.areas.filterNot { it.section.kind == SectionKind.SUGGESTED && visit.following.isFollowed }
            .let { if (it.isEmpty()) Wanted.Nothing else Wanted.Cover(it) }
        is Action.Leave -> Wanted.Leave(action.section, action.home, action.region)
        is Action.Tap -> when {
            // A menu that the user opened.
            action.target.step == TapStep.IN_MENU && !inOwnMenu(visit) -> Wanted.Nothing
            mayTap(visit, action) -> Wanted.Tap(action.section, action.target, switchArea(visit, action) ?: areaOf(action))
            action.target.step == TapStep.IN_MENU -> Wanted.CloseMenu
            // Pressed, and the menu is on its way.
            visit.menu != null && switchArea(visit, action) != null -> Wanted.Cover(switchArea(visit, action)!!)
            else -> Wanted.Cover(areaOf(action))
        }
    }

    /** While a menu is on its way, another press would close it again. */
    private fun mayTap(visit: Visit, tap: Action.Tap): Boolean = visit.sections[tap.section] != null &&
        visit.following.mayPress(tap.target.step, clock.elapsed()) && (tap.target.step != TapStep.OPENS_MENU || visit.menu == null)

    private fun inOwnMenu(visit: Visit): Boolean = visit.menu?.window.let { it != null && it == (visit.scene as? Scene.Here)?.window?.id }

    /** It has nothing that Dimmer knows. Twice in a row, because a menu can fill up late. */
    private fun inUselessMenu(visit: Visit): Boolean = inOwnMenu(visit) &&
        visit.menu.let { it != null && it.strangeReads >= 2 && clock.elapsed() - it.openedAt < MENU_OPENS_MILLIS }

    /** Leaves the app as it was, without an open menu that the user never asked for. */
    private fun closeMenu(visit: Visit, scene: Scene.Here, justRead: Boolean) {
        showCover(visit, emptyList(), scene)
        val read = visit.read
        if (!justRead || read == null || read.page != visit.page || read.startedAt < visit.settledAt) return requestRead(visit, visit.settledAt)
        if (scene.keyboard != null || !scene.focused || inFront(visit, Look.BEFORE_ACTING) != scene) return
        visit.settledAt = clock.elapsed() + SETTLE_MILLIS
        readWhenSettled(visit)
        val menu = visit.menu
        if (!attempt("Closing a menu", false) { phone.back() } && menu != null && ++menu.refusals < SectionVisit.MOST_REFUSALS) return
        visit.menu = null
        visit.following.giveUp()
    }

    /**
     * Presses the app's Home button, or else Back, or else the phone's Home, each only as often as one stay allows.
     * A press that worked starts all of it over. If the user is still there after everything, the phone's Home follows
     * now and then.
     */
    private fun leave(visit: Visit, leave: Wanted.Leave, scene: Scene.Here, justRead: Boolean) {
        val stay = visit.sections[leave.section] ?: return showCover(visit, emptyList(), scene)
        val exit = stay.nextExit(hasHomeButton = leave.home != null)
        val cover = coverWhileOpen(visit, stay, leave, scene)
        if (exit == null) return showCover(visit, cover, scene)
        val from = mayPressFrom(visit, stay, exit)
        // It would close the other app as well. A change of windows leads here again.
        if (exit == Exit.PHONE_HOME && scene.hasNeighbour) return showCover(visit, cover, scene)
        if (visit.read.let { it != null && it.startedAt < from }) {
            showCover(visit, cover, scene)
            val coverFrom = stay.foundSince?.takeIf { cover.isEmpty() && visit.sections.presses.resting }?.let { it + REST_COVER_AFTER_MILLIS }
            return requestRead(visit, minOf(from, coverFrom ?: from))
        }
        // Android's copy can lag behind an app that left the page late, and the next press would then hit another one.
        if (visit.freshAt < (if (exit == Exit.HOME_BUTTON) from else visit.backFrom)) {
            showCover(visit, cover, scene)
            visit.confirming = true
            return requestRead(visit, atOnce = true)
        }
        // At worst the Home button opens the app's Home from the page after it, so one recent read is enough. Back can leave too far.
        if (surelyIn(visit, leave.section, null, scene, justRead, if (exit == Exit.HOME_BUTTON) Proof.ONE_READ else Proof.SURE_DESPITE_GAPS, cover) == null) return
        when (exit) {
            Exit.HOME_BUTTON -> pressHomeButton(visit, stay, leave, scene)
            Exit.BACK -> {
                val hasGone = watch(visit, stay, scene.window)
                val pressed = attempt("Pressing Back", false) { phone.back() }
                if (pressed) pressed(visit, stay, exit) else stay.backRefusals++
                val settles = if (pressed) settles(visit, SETTLE_AFTER_BACK_MILLIS) else SETTLE_MILLIS
                visit.settledAt = clock.elapsed() + settles
                if (pressed) {
                    visit.backFrom = visit.settledAt
                    // Either shows whether the app is frozen, and then the wait gets longer.
                    if (hasGone != null) watchPage(visit, stay, scene.window, hasGone) else requestRead(visit)
                }
                readWhenSettled(visit, settles)
            }
            Exit.PHONE_HOME -> {
                val pressed = attempt("Leaving for the home screen", false) { phone.home() }
                if (pressed) pressed(visit, stay, exit)
                stay.homeRefusals = if (pressed) 0 else stay.homeRefusals + 1
                val wait = if (pressed) PHONE_HOME_AGAIN_MILLIS else AFTER_REFUSALS_MILLIS.getOrElse(stay.homeRefusals - 1) { PHONE_HOME_AGAIN_MILLIS }
                stay.phoneHomeAgainAt = clock.elapsed() + wait
                visit.settledAt = clock.elapsed() + SETTLE_MILLIS
                readWhenSettled(visit)
            }
        }
    }

    /**
     * The page is empty while Dimmer may not press or the Home button does nothing, with the app's bars free, and then
     * until it is gone. Not at once, or it would flash with a detector that finds and loses the page. A video from a
     * chat is, because going back to the chat takes a moment in which it could be watched.
     */
    private fun coverWhileOpen(visit: Visit, stay: SectionVisit, leave: Wanted.Leave, scene: Scene.Here): List<CoverArea> {
        val foundFor = (visit.read?.startedAt ?: 0L) - (stay.foundSince ?: Long.MAX_VALUE)
        // By then it would be known whether Back worked.
        val isStuck = stay.nextExit(hasHomeButton = leave.home != null) == null && clock.elapsed() >= visit.backFrom + NORMAL_READ_MILLIS
        if (leave.section !in visit.covered && !stay.detection.fromChat && !stay.resists && !isStuck && !(visit.sections.presses.resting && foundFor >= REST_COVER_AFTER_MILLIS)) return emptyList()
        val region = leave.region ?: return emptyList()
        val window = scene.window.bounds
        val fills = region.top <= window.top && region.bottom >= window.bottom
        return areaOf(leave.section, if (fills) region.copy(top = region.top + BAR_PIXELS, bottom = region.bottom - BAR_PIXELS) else region)
    }

    /** What [exit] is decided by has to be read after this. */
    private fun mayPressFrom(visit: Visit, stay: SectionVisit, exit: Exit): Long {
        val presses = visit.sections.presses
        val foundSince = stay.foundSince ?: clock.elapsed()
        presses.onPage(clock.elapsed(), foundSince)
        val from = when (exit) {
            Exit.HOME_BUTTON -> stay.homeFrom(again = visit.homeAgainFrom, slow = visit.backFrom)
            Exit.BACK -> if (stay.detection.fromChat) visit.backFrom else maxOf(visit.backFrom, stay.backFrom)
            Exit.PHONE_HOME -> maxOf(visit.backFrom, stay.phoneHomeAgainAt)
        }
        // The page is only lost and found again. Being there without a break ends the rest.
        val rested = if (exit == Exit.PHONE_HOME && presses.resting) foundSince + Presses.REST_MILLIS else presses.restsUntil
        return maxOf(from, rested)
    }

    private fun pressed(visit: Visit, stay: SectionVisit, exit: Exit) {
        stay.pressed(exit, clock.elapsed())
        visit.sections.presses.add(clock.elapsed())
    }

    /** A frozen app hasn't dealt with the last press either, so the waits after that go on when it answers again. */
    private fun heldUp(visit: Visit, took: Long, usual: Long) {
        val held = took - usual - QUICK_READ_MILLIS
        if (held <= 0) return
        val since = clock.elapsed() - took
        if (visit.settledAt > since) visit.settledAt += held
        if (visit.homeAgainFrom > since) visit.homeAgainFrom += held
        if (visit.backFrom > since) visit.backFrom += held
    }

    /** An app that is slow to answer is slow to change its page as well. */
    private fun settles(visit: Visit, usual: Long): Long = maxOf(usual, 3 * (visit.read?.cost ?: 0L))

    private fun pressHomeButton(visit: Visit, stay: SectionVisit, leave: Wanted.Leave, scene: Scene.Here) {
        // The user may have gone on since the page was read. If that seems so again and again, it is the landmarks that change.
        val landmarks = if (stay.pageGone < MOST_PAGE_GONE) visit.read?.landmarks.orEmpty() else emptySet()
        press(visit, leave.section, leave.home!!, scene, landmarks) { result, button ->
            when (result) {
                // What opens is read at once, but the page that is left can take a while to go.
                Press.DONE -> {
                    val isFirst = visit.returnUntil == null && leave.section !in visit.seenWithout && !stay.wasPressed
                    if (leave.section == Section.YOUTUBE_SHORTS && visit.fromApp && visit.tappedAt == 0L && isFirst) visit.returnUntil = clock.elapsed() + RETURN_MILLIS
                    pressed(visit, stay, Exit.HOME_BUTTON)
                    visit.settledAt = clock.elapsed() + SETTLE_IN_APP_MILLIS
                    visit.homeAgainFrom = clock.elapsed() + settles(visit, HOME_AGAIN_MILLIS)
                    visit.backFrom = clock.elapsed() + settles(visit, SETTLE_AFTER_HOME_MILLIS)
                    watchHomeButton(visit, stay, leave.section, button as Found.Button)
                }
                Press.OTHER_PAGE -> { stay.pageGone++; visit.settledAt = 0L }
                Press.FAILED -> {
                    stay.homeFailed()
                    visit.settledAt = 0L
                    visit.backFrom = maxOf(visit.backFrom, clock.elapsed() + SectionVisit.BUTTON_COMES_MILLIS)
                }
                // Whatever came in between says nothing about the button.
                Press.DROPPED, Press.LATER -> visit.settledAt = 0L
            }
            if (result == Press.LATER) {
                visit.confirming = visit.freshTook <= QUICK_READ_MILLIS
                requestRead(visit, atOnce = true)
            }
            // The feed that opens may have to be covered, and if nothing was pressed the next way out is due.
            requestRead(visit)
            if (result == Press.DONE) readWhenSettled(visit, SETTLE_IN_APP_MILLIS)
        }
    }

    /** The user can be back on the page before a read has seen it gone. Back would then leave the app. */
    private fun watchHomeButton(visit: Visit, stay: SectionVisit, section: Section, button: Found.Button) {
        val pressedAt = clock.elapsed()
        visit.scope.launch {
            while (clock.elapsed() < visit.backFrom) {
                val (worked, took) = withContext(readContext) {
                    val began = clock.elapsed()
                    attempt("Checking a tab", false) { button.hasWorked() } to clock.elapsed() - began
                }
                heldUp(visit, took, usual = 0L)
                if (visit.sections[section] !== stay || !stay.awaits(Exit.HOME_BUTTON, pressedAt)) return@launch
                if (worked) {
                    stay.homeWorked(visit.sections.presses)
                    return@launch requestRead(visit)
                }
                delay(HOME_CHECK_MILLIS)
            }
        }
    }

    /** The user can also open the next video before a read has seen that Back worked. The phone's Home would then throw them out. */
    private fun watchPage(visit: Visit, stay: SectionVisit, window: AppWindow, first: () -> Boolean) {
        val pressedAt = clock.elapsed()
        // A slow read would hold up the check, and the chat would stay empty until both are over.
        val slowest = maxOf(visit.freshTook, visit.read?.cost ?: 0L, visit.readBefore?.cost ?: 0L)
        if (stay.detection.fromChat && slowest > QUICK_READ_MILLIS) visit.closing = window.id
        fun isOver() = visit.sections[stay.detection.section] !== stay || !stay.awaits(Exit.BACK, pressedAt)
        visit.scope.launch {
            var hasGone = first
            while (true) {
                delay(HOME_CHECK_MILLIS)
                val startedAt = clock.elapsed()
                val (gone, took) = withContext(readContext) {
                    val began = clock.elapsed()
                    attempt("Checking a page", null) { hasGone() } to clock.elapsed() - began
                }
                heldUp(visit, took, usual = 0L)
                if (isOver()) {
                    visit.closing = null
                    return@launch
                }
                // A frozen app gives no answer, which looks the same as an element that is gone.
                if (gone == null || took >= FROZEN_MILLIS) continue
                if (!gone) {
                    if (startedAt < pressedAt + SETTLED_AFTER_BACK_MILLIS) continue
                    visit.closing = null
                    stay.stayed()
                    return@launch requestRead(visit)
                }
                visit.closing = null
                // What it covered is most likely the chat now.
                stay.wentAt(clock.elapsed())
                if (visit.reading) {
                    visit.overtaken = true
                    visit.outdated = true
                }
                requestRead(visit, atOnce = true)
                apply(visit)
                while (stay.seemsGone) {
                    delay(HOME_CHECK_MILLIS)
                    if (isOver()) return@launch
                }
                // The app only made another element of the same page.
                hasGone = watch(visit, stay, window) ?: return@launch
            }
        }
    }

    /** An element that is there without the page as well shows nothing. A chat may have the player of its video ready, though. */
    private fun watch(visit: Visit, stay: SectionVisit, window: AppWindow): (() -> Boolean)? {
        val page = stay.detection.marks
        if (!stay.detection.fromChat && page.firstOrNull()?.viewId in visit.landmarksElsewhere[stay.detection.section].orEmpty()) return null
        return attempt("Watching a page", null) { phone.watch(window, page) }
    }

    // Following only

    private fun suggested(visit: Visit): Section? = visit.app.sections.firstOrNull { it.kind == SectionKind.SUGGESTED }

    private fun isSuggestedBlocked(app: SocialApp, all: DimmerSettings): Boolean {
        val feed = app.sections.firstOrNull { it.kind == SectionKind.SUGGESTED } ?: return false
        val normal = all.apps[app] ?: return false
        return Schedules.effective(all.schedules, app, normal, clock.now()).settings.blocks(feed)
    }

    /** Presses the app's own way to the feed of people the user follows. The suggested feed is empty from the start. */
    private fun tap(visit: Visit, tap: Wanted.Tap, scene: Scene.Here, justRead: Boolean) {
        val opensMenu = tap.target.step == TapStep.OPENS_MENU
        surelyIn(visit, tap.section, null, scene, justRead, cover = tap.areas) ?: return
        press(visit, tap.section, tap.target, scene, landmarks = emptySet()) { result, _ ->
            if (result == Press.DONE) pressed(visit, tap, scene.window.id) else visit.following.missed(surely = result != Press.DROPPED)
            // A slow app takes the press late, and what was read until then says nothing. A menu shows by itself that it is open.
            val settles = if (opensMenu && result == Press.DONE) 0L else SETTLE_MILLIS
            visit.settledAt = clock.elapsed() + settles
            readWhenSettled(visit, settles)
        }
    }

    /**
     * Before a menu comes, nothing has the focus, and then it can be listed without a name. Leaving the app begins the
     * same way, but no app, another one or a large window follows, and none of those is this.
     */
    private fun isUnsure(visit: Visit, scene: Scene): Boolean = when (scene) {
        is Scene.Here -> scene.noFocus
        is Scene.Unclear -> visit.held.let { it != null && scene.opening != null && isMenuSized(scene.opening, it.page) }
        else -> false
    }

    private fun isMenuSized(menu: Bounds, page: AppWindow): Boolean =
        menu.height <= page.bounds.height / 2 && menu.within(page.bounds) == menu

    /**
     * While Dimmer goes through a menu, the page is empty from the top bar down to the tabs, with the title above it,
     * because that is where the menu opens. The page is about to go, and what is spared of it comes back if it stays.
     */
    private fun switchArea(visit: Visit, tap: Action.Tap): List<CoverArea>? {
        val scene = visit.scene as? Scene.Here ?: return null
        if (tap.target.step != TapStep.OPENS_MENU || !scene.focused || scene.keyboard != null) return null
        val feed = tap.fallback ?: return null
        val page = visit.sections[tap.section]?.detection?.whole ?: feed
        if (!visit.following.isSwitching(clock.elapsed())) return null
        val title = tap.target.bounds
        // The menu is as wide as this in Instagram, and the title can be less than that or reach to the buttons beside it.
        val half = maxOf(title.width / 2, scene.window.bounds.width * MENU_HALF_PERCENT / 100)
        val middle = (title.left + title.right) / 2
        val above = Bounds(middle - half, title.top, middle + half, page.top)
        return areaOf(tap.copy(fallback = page.copy(bottom = feed.bottom))) +
            areaOf(tap.section, above.within(scene.window.bounds))
    }

    /** They do something themselves, so nothing is pressed any more. */
    private fun leaveToUser(visit: Visit, tapped: Tapped?) {
        // A slow app reports Dimmer's own press late.
        val isOwn = clock.elapsed() < visit.pressedAt + OWN_TAP_LATEST_MILLIS && (tapped == null || visit.pressedArea?.within(tapped.area)?.isEmpty == false)
        if (isOwn || visit.following.done || suggested(visit)?.let { visit.settings?.blocks(it) } != true) return
        visit.following.giveUp()
        // The stories are back at once, also while the menu is still closing.
        visit.held?.takeIf { it.isOwn }?.let { it.areas = areaOf(it.section, visit.sections[it.section]?.region) }
        apply(visit)
    }

    private fun isSwitching(visit: Visit): Boolean = visit.menu != null || visit.pressing

    /** An empty page stays empty until Android can say what opens over it, or for a moment. */
    private fun holdThroughDoubt(visit: Visit, before: Scene, scene: Scene) {
        // Also when one menu has just closed and the next one opens.
        val waiting = visit.held?.takeIf { it.menu == null || it.closedAt != null }
        val page = (before as? Scene.Here)?.takeIf { it.standing == Standing.IN_FRONT }?.window
        val opens = scene is Scene.Here && scene.noFocus || scene is Scene.Unclear && scene.opening != null && page != null && isMenuSized(scene.opening, page)
        if (waiting != null && isUnsure(visit, scene)) return
        if (waiting == null && opens) {
            val section = suggested(visit)?.takeIf { it in visit.covered } ?: visit.covered.firstOrNull() ?: return
            if (visit.held == null && page != null) visit.held = Held(visit.areas, page, null, section, settingsNow(visit), clock.elapsed(), isOwn = false)
        } else if (waiting != null && scene.window()?.id != waiting.page.id) {
            visit.held = null
            holdOver(visit, waiting.page, waiting.areas, waiting.section, scene)
        }
    }

    /** A small menu or dialog opens over an empty page, which stays empty around it, or over it when it is Dimmer's own menu. */
    private fun holdUnderMenu(visit: Visit, before: Scene, scene: Scene) {
        val page = before.window() ?: return
        val section = suggested(visit)?.takeIf { it in visit.covered } ?: visit.covered.firstOrNull() ?: return
        if (visit.held == null && !isUnsure(visit, scene)) holdOver(visit, page, visit.areas, section, scene)
    }

    private fun holdOver(visit: Visit, page: AppWindow, whole: List<CoverArea>, section: Section, scene: Scene) {
        val dialog = (scene as? Scene.Behind)?.dialog
        val menu = dialog ?: scene.window() ?: return
        if (dialog == null && menu.packageName != page.packageName) return
        if (!isMenuSized(menu.bounds, page)) return
        val isOwn = section.kind == SectionKind.SUGGESTED && dialog == null && isSwitching(visit)
        val areas = if (isOwn) whole else whole.flatMap { it.around(menu.bounds) }
        if (areas.isNotEmpty()) visit.held = Held(areas, page, menu, section, settingsNow(visit), clock.elapsed(), isOwn)
    }

    /** Only while everything is as it was when the menu opened, and until the page behind it has been read again. Any doubt ends it. */
    private fun isHeld(visit: Visit): Boolean {
        val held = visit.held ?: return false
        val scene = visit.scene as? Scene.Here
        val dialog = (visit.scene as? Scene.Behind)?.dialog
        val now = clock.elapsed()
        val settings = settingsNow(visit)
        if (isUnsure(visit, visit.scene)) {
            if (now < heldUntil(visit, held) && !visit.ringing && settings?.blocks(held.section) == true) return true
            visit.held = null
            return false
        }
        val inFront = dialog != null || scene != null && scene.standing == Standing.IN_FRONT && scene.keyboard == null
        val stands = inFront && !visit.ringing &&
            settings?.blocks(held.section) == true
        if (stands && settings != held.settings) {
            held.settings = settings
            held.areas = held.areas.filter { it.section == held.section }
        }
        val window = dialog ?: scene?.window
        if (stands && held.menu != null && window?.id == held.menu.id && window.bounds == held.menu.bounds && held.closedAt == null) {
            if (now < heldUntil(visit, held)) return true
        } else if (stands && window?.id == held.page.id && window.bounds == held.page.bounds) {
            val closedAt = held.closedAt ?: now.also { held.closedAt = it }
            val read = visit.read
            if (read == null && now < if (visit.reading) visit.readingSince + READ_LASTS_MILLIS else closedAt + COVER_LASTS_MILLIS) return true
            // What is still there goes on without a gap.
            if (read != null) for (area in held.areas) if (!read.lacks(area.section) || !read.provesAbsence) visit.unproven[area.section] = now
        }
        visit.held = null
        return false
    }

    private fun heldUntil(visit: Visit, held: Held): Long = when {
        isUnsure(visit, visit.scene) -> held.seenAt + if (isSwitching(visit)) MENU_COMES_MILLIS else DOUBT_LASTS_MILLIS
        held.closedAt != null -> held.closedAt!! + COVER_LASTS_MILLIS
        else -> minOf(held.seenAt + MENU_HELD_MILLIS, held.ends)
    }

    private fun showHeld(visit: Visit): Boolean {
        val held = visit.held?.takeIf { isHeld(visit) } ?: return false
        visit.areas = held.areas
        val scene = visit.scene as? Scene.Here
        // A tap beside the user's menu closes it. Dimmer's own is under the cover, where nothing may be pressed unseen.
        val menuTakesTouches = scene != null && scene.focused && scene.window.id == held.menu?.id && !held.isOwn
        overlays.cover.show(held.areas, CoveredApp(visit.app, held.page.id, held.page.bounds, visit.pageNumber, menuTakesTouches))
        return true
    }

    /** Which of the two feeds is open. */
    private fun followFeeds(visit: Visit, read: Read, windowId: Int) {
        val section = suggested(visit) ?: return
        val found = read.detections.firstOrNull { it.section == section }
        val onHome = FollowingFeed.HOMES[section].let { home -> read.detections.any { it.section == home } }
        visit.following.read(found, onHome, windowId, read.provesAbsence)
    }

    /** Its title is out of sight, and has been for a while. */
    private fun isEitherFeed(visit: Visit, section: Section): Boolean {
        val stay = visit.sections[section] ?: return false
        return section.kind == SectionKind.SUGGESTED && stay.detection.escape == Escape.COVER && section in visit.covered &&
            clock.elapsed() - (stay.foundSince ?: return false) >= EITHER_FEED_MILLIS
    }

    private enum class Press {
        DONE,
        /** It is no longer there, or the app wouldn't take the press. */
        FAILED,
        /** Something happened that made it wrong, so it wasn't pressed. */
        DROPPED,
        /** The page that was to be left isn't there any more. */
        OTHER_PAGE,
        /** Finding it took long, so the page is read once more. */
        LATER,
    }

    /** Finds [target] again and presses it, unless something has happened by then. */
    private fun press(
        visit: Visit, section: Section, target: TapTarget, scene: Scene.Here, landmarks: Set<String>, then: (Press, Found) -> Unit,
    ) {
        val isHome = target.step == TapStep.ONLY && visit.sections[section]?.detection?.escape == Escape.GO_BACK
        val found = visit.foundHome?.takeIf { isHome && it.window == scene.window && it.target == target && it.turn == visit.turn && (it.page == visit.page || visit.read?.let { read -> hasStayed(visit, read, section, isSlow = true) } == true) }
        visit.foundHome = null
        if (found != null) {
            visit.pressing = true
            val taken = attempt("Pressing a tab", false) { found.button.press() }
            visit.pressing = false
            return pressEnded(visit) { then(if (taken) Press.DONE else Press.FAILED, found.button) }
        }
        act(visit, section, scene, isHome, { phone.find(scene.window, target, landmarks) }) { result, button ->
            if (result == Press.LATER) visit.foundHome = FoundHome(scene.window, target, button as Found.Button, visit.page, visit.turn)
            then(result, button)
        }
    }

    /** Presses what [find] finds, unless something has happened by then. */
    private fun act(
        visit: Visit, section: Section, scene: Scene.Here, isHome: Boolean, find: () -> Found, then: (Press, Found) -> Unit,
    ) {
        val since = clock.elapsed()
        val change = visit.read?.change
        visit.settledAt = clock.elapsed() + SETTLE_MILLIS
        visit.tapStands = true
        visit.pressing = true
        visit.pressingHome = isHome
        visit.scope.launch {
            val found = withContext(readContext) {
                attempt("Finding a tab", Found.Nothing) { if (visit.tapStands) find() else Found.Nothing }
            }
            // Looking for it takes a moment, in which anything can have happened.
            val same = visit === this@AppSession.visit && visit.tapStands &&
                settingsNow(visit)?.blocks(section) == true && isUnchanged(visit, scene)
            val result = when {
                !same -> Press.DROPPED
                found == Found.OtherPage -> Press.OTHER_PAGE
                // Another page can have the same button in the same place.
                isHome && found is Found.Button && visit.change != change && clock.elapsed() - since > QUICK_READ_MILLIS -> Press.LATER
                found is Found.Button && attempt("Pressing a tab", false) { found.press() } -> Press.DONE
                else -> Press.FAILED
            }
            visit.pressing = false
            pressEnded(visit) { then(result, found) }
        }
    }

    /** What the app reported during the press is only read after [then], which may first ask whether the press worked. */
    private fun pressEnded(visit: Visit, then: () -> Unit) {
        visit.pressedAt = clock.elapsed()
        then()
        visit.readAgainAt?.let { visit.readAgainAt = null; requestRead(visit, it) }
    }

    private fun pressed(visit: Visit, tap: Wanted.Tap, windowId: Int) {
        visit.pressedArea = tap.target.bounds
        countPress(visit, tap, windowId)
    }

    private fun countPress(visit: Visit, tap: Wanted.Tap, windowId: Int) = when (tap.target.step) {
        TapStep.ONLY -> visit.following.pressed(TapStep.ONLY, clock.elapsed())
        TapStep.OPENS_MENU -> {
            visit.following.pressed(TapStep.OPENS_MENU, clock.elapsed())
            visit.menu = OwnMenu(clock.elapsed(), windowId, visit.page)
            // It can have opened during the press.
            followMenuWindow(visit, visit.scene)
        }
        TapStep.IN_MENU -> {
            // The menu is Dimmer's until it is gone, or it would stay open if this did nothing.
            visit.following.pressed(TapStep.IN_MENU, clock.elapsed())
        }
    }

    private fun readWhenSettled(visit: Visit, after: Long = SETTLE_MILLIS) {
        visit.scope.launch {
            delay(after)
            requestRead(visit)
        }
    }

    /** What it takes before something is pressed. */
    private enum class Proof {
        /** For the app's Home button. */
        ONE_READ,
        SURE,
        /** For a page that is never covered, and would stay open for good if something is always missing in it. */
        SURE_DESPITE_GAPS,
    }

    /**
     * The stay in [section] if the user is certainly still there and the app is in front, so that something may be
     * pressed. Otherwise null, after asking for whatever would make it certain enough for [proof].
     */
    private fun surelyIn(
        visit: Visit, section: Section, fallback: Bounds?, scene: Scene.Here, justRead: Boolean, proof: Proof = Proof.SURE,
        cover: List<CoverArea> = emptyList(),
    ): SectionVisit? {
        val read = visit.read
            ?.takeIf { justRead && it.startedAt >= visit.settledAt }
        if (read == null || !stillThere(visit, read, section, proof)) {
            // On a slow page that keeps changing it can take long to be sure, or for ever.
            val slow = read != null && (read.hasGaps || clock.elapsed() - read.startedAt > NORMAL_READ_MILLIS)
            showCover(visit, if (slow || section in visit.covered) cover + areaOf(section, fallback) else cover, scene)
            when {
                read == null -> requestRead(visit, visit.settledAt)
                // Another read has already been asked for, and what is missing can stay missing.
                read.hasGaps && (proof == Proof.SURE || !read.complete) -> Unit
                read.hasGaps && read.detections.any { it.section == section } -> {
                    val stayed = proof != Proof.SURE && hasStayed(visit, read, section, isSlow = clock.elapsed() - read.startedAt > NORMAL_READ_MILLIS)
                    val first = visit.sections[section]?.firstFreshFind(after = if (stayed) visit.settledAt else lastPageStart(visit))
                    visit.confirming = true
                    // Not at once, because Android may not be able to read afresh again so soon.
                    requestRead(visit, maxOf((first ?: 0L) + GAPS_CONFIRM_AFTER_MILLIS, clock.elapsed() + READ_EVERY_MILLIS), atOnce = first != null)
                }
                // The page only changed while it was read, so one more read makes it certain. A fresh one can follow at
                // once if it is quick. Otherwise Android's copy has to do, which needs a moment to follow the page.
                (read.page == visit.page || proof == Proof.SURE_DESPITE_GAPS) && read.detections.any { it.section == section } -> {
                    val quick = visit.freshTook <= QUICK_READ_MILLIS && clock.elapsed() - read.startedAt <= NORMAL_READ_MILLIS
                    visit.confirming = quick
                    val second = if (proof == Proof.SURE_DESPITE_GAPS) secondReadFrom(visit, section, hasStayed(visit, read, section, !quick)) else null
                    requestRead(visit, maxOf(second ?: 0L, clock.elapsed() + if (quick) 0L else READ_EVERY_MILLIS), atOnce = true)
                }
                else -> requestRead(visit)
            }
            return null
        }
        showCover(visit, cover, scene)
        // Back would only close the keyboard. Closing it changes the scene, which leads here again.
        if (scene.keyboard != null) return null
        // Something else has the focus, mostly for a moment. Getting it back is reported.
        if (!scene.focused && scene.standing != Standing.BESIDE) {
            requestRead(visit, clock.elapsed() + UNSURE_CHECK_MILLIS)
            return null
        }
        if (!isUnchanged(visit, scene)) {
            requestRead(visit)
            look(Look.BEFORE_ACTING)
            return null
        }
        return visit.sections[section]
    }

    /**
     * The app may have changed while it was being read, so then the next read has to find the section as well. Waiting
     * for a read without any change would take forever, because a playing video reports one all the time.
     */
    private fun stillThere(visit: Visit, read: Read, section: Section, proof: Proof): Boolean {
        // It may only be remembered, because it is covered.
        if (read.detections.none { it.section == section }) return false
        // They went back to the chat themselves while it was read, and Back would close that.
        if (visit.sections[section].let { it != null && hasClosed(visit, read, it) }) return false
        // On another page, or a while ago, it says nothing about what Back would leave.
        if (clock.elapsed() - read.endedAt >= COVER_LASTS_MILLIS) return false
        val isSlow = clock.elapsed() - read.startedAt > NORMAL_READ_MILLIS
        val stayed = proof != Proof.SURE && hasStayed(visit, read, section, isSlow)
        if (read.page != visit.page && !stayed) return false
        // A gap can hide what makes it something else, such as a video from a message. That has no Home button in sight.
        if (read.hasGaps) when (proof) {
            Proof.SURE -> return false
            Proof.ONE_READ -> if (!read.complete) return false
            // Gaps can be there every time, so it is believed when they don't change what is found.
            Proof.SURE_DESPITE_GAPS -> {
                val first = visit.sections[section]?.firstFreshFind(after = if (stayed) visit.settledAt else lastPageStart(visit)) ?: return false
                if (!read.complete || !read.fresh || read.startedAt - first < GAPS_CONFIRM_AFTER_MILLIS) return false
            }
        }
        // For a moment a page can look like a blocked one, and Back would leave it.
        if (proof == Proof.SURE_DESPITE_GAPS && secondReadFrom(visit, section, stayed).let { it == null || read.startedAt < it }) return false
        if (read.change == visit.change) return true
        if (proof == Proof.ONE_READ) return stayed || isRecent(visit, read, section) || isCheckedByPress(visit, read, section)
        // A slow read may have found it before they went to another page. That is unlikely once they have stayed for a while.
        if (isSlow) {
            return stayed || visit.sections[section]?.foundSince.let { it != null && read.startedAt - maxOf(it, lastPageStart(visit)) >= SURELY_STAYED_MILLIS }
        }
        val before = visit.readBefore ?: return false
        return (before.page == visit.page || stayed) && before.startedAt >= visit.settledAt && read.startedAt - before.endedAt <= CONFIRM_WITHIN_MILLIS &&
            before.detections.any { it.section == section }
    }

    /**
     * One slow read is enough for a page that was opened inside the app, such as the tab with Shorts: the Home button is
     * only pressed while everything that makes it this page is still there. Not when a link or a message may have led to
     * it, and only until that has failed once, because the button is pressed without that check after a few times.
     */
    private fun isCheckedByPress(visit: Visit, read: Read, section: Section): Boolean {
        val stay = visit.sections[section] ?: return false
        val noLink = visit.tappedAt > 0 || otherFront?.let(phone::isLauncher) == true
        val openedInside = section in visit.seenWithout && !stay.detection.fromChat && noLink &&
            clock.elapsed() - systemChangedAt >= MESSAGE_OPENS_MILLIS
        return openedInside && stay.pageGone == 0 && read.provesAbsence && read.startedAt >= visit.tappedAt &&
            (read.landmarks - visit.landmarksElsewhere[section].orEmpty()).isNotEmpty()
    }

    /** A read from then on makes it certain that a page is there, after the one that found it first. */
    private fun secondReadFrom(visit: Visit, section: Section, stayed: Boolean): Long? =
        visit.sections[section]?.firstFind(after = if (stayed) visit.settledAt else lastPageStart(visit))?.let { it + SECOND_READ_MILLIS }

    /**
     * An app that reports new windows all the time would keep every page open. That ends when all reads have gone on
     * finding the section for a while. Someone who goes to another page causes one or two of those reports.
     */
    private fun hasStayed(visit: Visit, read: Read, section: Section, isSlow: Boolean): Boolean {
        val stay = visit.sections[section] ?: return false
        // It answered after the read, so what changed during that wasn't the way back to the chat.
        if (read.stillOpen == true && stay.detection.fromChat && read.askedAt >= visit.openedAt && clock.elapsed() - read.askedAt <= QUICK_READ_MILLIS) return true
        val since = maxOf(stay.foundSince ?: return false, visit.settledAt)
        if (visit.openings.size < CONSTANT_OPENINGS) return false
        val lasted = clock.elapsed() - visit.openings.first()
        val often = !isSlow && lasted <= 2 * STAYED_MILLIS
        return lasted <= 2 * SURELY_STAYED_MILLIS && read.startedAt - since >= if (often) STAYED_MILLIS else SURELY_STAYED_MILLIS
    }

    /** What was read before this may have been another page. */
    private fun lastPageStart(visit: Visit) = maxOf(visit.settledAt, visit.openedAt)

    // Timers

    /** Decides again when a schedule begins or ends, and at least once a minute so that use is saved. */
    private fun wakeAgain(visit: Visit) {
        val now = clock.elapsed()
        val wait = listOfNotNull(
            // At most a minute, so nothing is late for long when the phone's clock isn't exact.
            usage.millisUntilSave(),
            // Counted from the time that was decided for, so a change right after it isn't missed.
            Schedules.nextChange(settings?.schedules.orEmpty(), visit.decidedAt)?.let { Duration.between(clock.now(), it).toMillis() + 1 },
            visit.unclearSince?.let { it + UNCLEAR_LASTS_MILLIS - now }?.takeIf { it > 0 },
            visit.shown.mapNotNull { visit.sections[it] }.minOfOrNull { coverEnds(visit, it) - now },
            visit.held?.let { heldUntil(visit, it) - now },
            visit.following.switchEndsIn(now)?.takeIf { it > 0 },
            // On a still page nothing else would end the time counted for a section that is gone.
            usage.section?.let { visit.sections[it]?.overAt }?.let { it - now }?.takeIf { it > 0 },
            UNSURE_CHECK_MILLIS.takeIf { grey && visit.read?.complete == false },
        ).min().coerceAtLeast(if (visit.shown.isEmpty() && visit.held == null) SHORTEST_IDLE_WAKE_MILLIS else SHORTEST_WAKE_MILLIS)
        visit.wake?.cancel()
        visit.wake = visit.scope.launch {
            delay(wait)
            // An app can come to the front without any event.
            look(Look.SETTLED)
            apply(visit)
        }
    }

    /**
     * While the phone rings. Android 11 and older don't say when that ends. Reads and changes keep putting off
     * [wakeAgain], so this runs by itself.
     */
    private fun watchFront(visit: Visit) {
        if (!visit.ringing || visit.frontWatch?.isActive == true) return
        visit.frontWatch = visit.scope.launch {
            while (visit.ringing) {
                delay(FRONT_CHECK_MILLIS)
                look(Look.SETTLED)
            }
        }
    }

    private companion object {
        const val READ_EVERY_MILLIS = 100L
        /** Once nothing new has shown up for a while, a video that is playing doesn't need ten reads a second. */
        const val READ_STEADY_EVERY_MILLIS = 250L
        const val STEADY_AFTER_READS = 10
        /** When nothing is blocked and only the time in each section is counted. */
        const val READ_FOR_USAGE_EVERY_MILLIS = 2_000L
        /** Only for trying again without a reported change. */
        val AFTER_PARTIAL_READS_MILLIS = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
        /** For an invisible window, which is quick to find out. */
        const val UNSEEN_CHECK_MILLIS = 2_000L
        /** Longer means a slow phone or a very big page. */
        const val NORMAL_READ_MILLIS = 400L
        const val QUICK_READ_MILLIS = 200L
        /** As long as a [SnapshotReader] may take. */
        const val READ_LASTS_MILLIS = 5_000L
        val FIRST_READS_MILLIS = listOf(300L, 1_000L, 3_000L, 5_000L)
        /** Whatever an app shows after this long, it has finished opening. */
        const val LOADED_MILLIS = 5_000L
        /** Without a change for this long, the next one is news. */
        const val QUIET_MILLIS = 2_000L
        const val CONFIRM_WITHIN_MILLIS = 1_500L
        /** From pressing what opens a menu until that menu has been read. */
        const val MENU_OPENS_MILLIS = 5_000L
        /** When the page is still there without a menu after this, none is coming. */
        const val MENU_COMES_MILLIS = 1_500L
        /** What is empty stays so this long while Android can't say what opens over it. */
        const val DOUBT_LASTS_MILLIS = 800L
        /** What is empty under a menu stays empty this long after the menu was last known to be there. */
        const val MENU_HELD_MILLIS = 2_000L
        /** Without a title for this long, it isn't just the app still drawing it. */
        const val EITHER_FEED_MILLIS = 1_000L
        /** Longer than the slowest read, and one more. */
        const val SECTION_COUNTS_UNSEEN_MILLIS = 10_000L
        const val UNCLEAR_LASTS_MILLIS = 2_000L
        const val SECOND_LOOK_MILLIS = 250L
        /** Nobody swipes to another page and leaves the app in less. */
        const val JUST_READ_MILLIS = 500L
        /** After a longer time most apps start anew, and may open on another page. */
        const val LEFT_LASTS_MILLIS = 600_000L
        const val GUESS_LASTS_MILLIS = 1_500L
        /** The shade or banner closes at most this long before the app that a message in it opens is in front, also when it starts anew. */
        const val MESSAGE_OPENS_MILLIS = 5_000L
        val LOST_LOOKS_MILLIS = listOf(500L, 1_000L, 2_000L, 4_000L)
        /** How long a screen change after a press may take before the result is judged. */
        const val SETTLE_MILLIS = 600L
        /** Instagram takes 700 to 1000 ms to close a full-screen viewer, or more on a slow phone, and a second Back would leave too far. */
        const val SETTLE_AFTER_BACK_MILLIS = 1_400L
        /** The same after the app's own Home button, which changes the page faster. */
        const val SETTLE_AFTER_HOME_MILLIS = 1_700L
        /** Until something else on the page that it opened may be pressed. */
        const val SETTLE_IN_APP_MILLIS = 400L
        const val SECOND_READ_MILLIS = 150L
        const val STAYED_MILLIS = 1_000L
        const val CONSTANT_OPENINGS = 5
        /** When a slow page that never stops changing has shown the section for this long, they are surely still there. */
        const val SURELY_STAYED_MILLIS = 2_400L
        /** Two reads with gaps this far apart rarely miss the same thing by chance. */
        const val GAPS_CONFIRM_AFTER_MILLIS = 700L
        /** For someone who is still on the page after everything was pressed. */
        const val PHONE_HOME_AGAIN_MILLIS = 30_000L
        /** The same when Android refused it. */
        val AFTER_REFUSALS_MILLIS = listOf(1_000L, 2_000L, 4_000L, 8_000L)
        const val FRESH_AFTER_BACK_MILLIS = 2_000L
        const val PAGE_SETTLES_MILLIS = 600L
        const val FRESH_AFTER_OPENING_MILLIS = 1_000L
        const val FRESH_EVERY_MILLIS = 5_000L
        const val FRESH_EVERY_COVERED_MILLIS = 1_500L
        const val PAUSE_MILLIS = 500L
        /** Most apps show the next page by then. */
        const val TAP_TAKES_MILLIS = 250L
        const val OWN_TAP_MILLIS = 500L
        const val MENU_HALF_PERCENT = 26
        const val OWN_TAP_LATEST_MILLIS = 3_000L
        const val AFTER_TAP_MILLIS = 2_000L
        /** Reading afresh may take up about a tenth of the time. */
        const val FRESH_REST = 10
        const val LONGEST_FRESH_REST_MILLIS = 30_000L
        /** After this long on another screen, the app didn't open on the section. */
        const val SETTLED_IN_MILLIS = 1_500L
        const val REAL_SCREEN_NODES = 30
        const val FRONT_CHECK_MILLIS = 1_000L
        const val SHORTEST_WAKE_MILLIS = 50L
        const val SHORTEST_IDLE_WAKE_MILLIS = 1_000L
        const val COVER_LASTS_MILLIS = 1_200L
        const val MISSING_LASTS_MILLIS = 700L
        const val MOST_PAGE_GONE = 2
        const val HOME_CHECK_MILLIS = 50L
        /** By then a page that takes Back is gone. */
        const val SETTLED_AFTER_BACK_MILLIS = 1_200L
        const val FROZEN_MILLIS = 1_000L
        const val HOME_AGAIN_MILLIS = 500L
        const val REST_COVER_AFTER_MILLIS = 500L
        /** About 9 dp on most phones, enough for a shared edge with rounded corners. */
        const val SHARED_EDGE_PIXELS = 24
        const val MOST_BAR_TRIES = 2
        const val MOST_ROW_TRIES = 3
        /** While a list moves, Android reports it about every 100 ms. */
        const val SCROLL_ENDS_MILLIS = 300L
        /** About 56 to 64 dp on most phones. */
        const val BAR_PIXELS = 168
        /** After this the user may have gone on by themselves. */
        const val RETURN_MILLIS = 3_000L
        const val COVER_CHECK_MILLIS = 500L
        const val STILL_AFTER_READS = 4
        const val STILL_CHECK_MILLIS = 5_000L
        const val CALM_CHECK_MILLIS = 2_000L
        /** What changes in this much of a page may be the page itself. */
        const val MOST_OF_PAGE = 0.8
        const val UNSURE_CHECK_MILLIS = 1_000L
        const val GREY_AGAIN_MILLIS = 5_000L
    }
}
