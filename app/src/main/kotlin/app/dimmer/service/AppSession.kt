package app.dimmer.service

import app.dimmer.AppGraph
import app.dimmer.core.engine.Action
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.within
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
import kotlin.coroutines.CoroutineContext

/**
 * Watches which controlled app is in front and carries out what the engine decides.
 *
 * Everything that is done belongs to one [Visit]. Leaving the app ends the visit, which cancels its timers and
 * reads, takes its overlays down and makes its callbacks do nothing. Where the user is gets checked on every window
 * event and again right before each Back press. Only reading the screen is slowed down.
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
    ) {
        /** It got to the end of the page. */
        val complete: Boolean get() = snapshot?.complete == true
        /** What it lacks isn't on the page. */
        val provesAbsence: Boolean get() = complete && !hasGaps
    }

    private inner class Visit(val app: SocialApp, val packageName: String, var scene: Scene, val fromAnotherApp: Boolean) {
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
        /** Counts the windows, pages and keyboards that opened. */
        var page = 0
        /** Counts how often the phone was turned or resized. */
        var turn = 0
        var reading = false
        var nextRead: Job? = null
        var nextReadAt: Long? = null
        var readAgainAt: Long? = null
        var failedReads = 0
        var sameReads = 0
        /** Reads in a row that found the same while Android reported no change. */
        var stillReads = 0
        val still: Boolean get() = stillReads >= STILL_AFTER_READS
        /** When a still screen last started to change. */
        var stillUntil = 0L

        /** Screens read before this may still show what Back is leaving. */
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
        /** Reading takes long and finds nothing new. */
        var restUntil = 0L
        /** Reads in a row that got nothing from Android or didn't get to the end of the page. */
        var partialReads = 0
        /** Seen by the reader's thread: what it is reading is no longer in front. */
        @Volatile var outdated = false
        /** Going to the home screen takes a moment, and the pause mustn't come back meanwhile. */
        var goingHomeUntil = 0L
        var pauseUp = false
        /** Android wouldn't show the pause. No use in trying again until something in front changes. */
        var pauseRefused = false
        var homeTry: Job? = null
        var frontWatch: Job? = null
        var greyTriedAgain = false
        /** The capture hook has something of this visit. */
        var captured = false
        var call = CallState.NONE
        /** Since when Android can't say what is in front, or null. */
        var unclearSince: Long? = if (scene == Scene.Unclear) clock.elapsed() else null
        /** What the cover hides now. */
        var covered = emptySet<Section>()
        /** The first read of a real screen without this section, so there is something to go back to. */
        val seenWithout = mutableMapOf<Section, Read>()
        var wake: Job? = null
    }

    /** What to do about the engine's decision after the limits on Back are applied. */
    private sealed interface Wanted {
        data object Nothing : Wanted
        data class Pause(val request: Action.ShowPause) : Wanted
        data class Cover(val areas: List<CoverArea>) : Wanted
        /** @param waiting the section isn't blocked, but its pause was turned down. */
        data class Back(val section: Section, val fallback: Bounds?, val waiting: Boolean) : Wanted
    }

    private val saveQueue = SaveQueue(saves)
    private val unlocks = OpenUnlocks(graph.unlocks, saveQueue, clock, ::isStillControlled)
    private val usage = UsageMeter(graph.usage, saveQueue, scope, clock, ::isStillControlled) { visit?.let(::apply) }

    private var settings: DimmerSettings? = null
    private var visit: Visit? = null
    /** The app in front before this one. */
    private var lastFront: String? = null
    private var listening: Listening? = null
    private var grey = false
    private var lastReadAt = Long.MIN_VALUE / 2
    private var nextLooks: Job? = null
    /** Android couldn't say what is in front, and no controlled app was known to be there. */
    private var lost = false
    private var stopped = false

    fun start() {
        listen(Listening.NOTHING)
        graph.greyscale.recover()
        scope.launch { keepCollecting({ graph.settings.settings }, ::onSettings) }
        scope.launch { keepCollecting({ graph.unlocks.unlocks }, ::onUnlocks) }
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

    /** Something inside [packageName] changed. Android doesn't always say in which app. */
    fun onContent(packageName: String?) {
        if (stopped) return
        val visit = visit ?: return
        if (packageName != null && packageName != visit.packageName) return
        moved(visit)
        val now = clock.elapsed()
        if (now - visit.changedAt >= QUIET_MILLIS) visit.stirredAt = now
        visit.changedAt = now
        visit.change++
        requestRead(visit)
    }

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
            it.pauseRefused = false
            it.read = null
            hideCover(it)
            requestRead(it)
        }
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
        if (controlled.isEmpty() || !phone.usable()) return Scene.Away(null)
        return SceneReader.read(phone.windows(look), controlled, visit?.packageName)
    }

    private fun look(look: Look = Look.QUICK) {
        val scene = scene(look)
        val current = visit
        when {
            scene is Scene.Away -> {
                endVisit()
                lastFront = scene.front
            }
            scene is Scene.Here && scene.window.packageName != current?.packageName -> {
                endVisit()
                startVisit(scene)
            }
            current != null -> update(current, scene)
        }
        lost = scene == Scene.Unclear && visit == null
        updateListening()
    }

    private fun startVisit(scene: Scene.Here) {
        val packageName = scene.window.packageName
        val app = AppPackages.appOf(packageName) ?: return
        val visit = Visit(app, packageName, scene, fromAnotherApp = lastFront?.let { !phone.isHome(it) } ?: false)
        this.visit = visit
        lastFront = packageName
        usage.open(app)
        count(visit)
        readAfresh(visit)
        // The app may finish drawing before Android starts reporting changes inside it.
        for (wait in FIRST_READS_MILLIS) visit.scope.launch {
            delay(wait)
            requestRead(visit)
        }
    }

    private fun endVisit() {
        val ended = visit ?: return
        visit = null
        ended.scope.cancel()
        attempt("Hiding the pause") { overlays.pause.hide() }
        attempt("Hiding the cover") { overlays.cover.hide() }
        attempt("Hiding the notice") { overlays.hideNotice() }
        attempt("Ending greyscale") { setGrey(false) }
        usage.close()
        phone.forgetScreen(ended.packageName)
        attempt("Clearing the capture hook") { captures.onLeft() }
    }

    private fun update(visit: Visit, scene: Scene) {
        val before = visit.scene
        val pauseGone = visit.pauseUp && overlays.pause.showing == null
        if (before == scene && !pauseGone && visit.call == phone.call()) return
        if (before != scene) visit.pauseRefused = false
        visit.scene = scene
        visit.unclearSince = if (scene == Scene.Unclear) visit.unclearSince ?: clock.elapsed() else null
        if ((before as? Scene.Here)?.window != (scene as? Scene.Here)?.window) {
            moved(visit)
            visit.read = null
            visit.outdated = true
            hideCover(visit)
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

    private fun Scene.hasKeyboard() = (this as? Scene.Here)?.keyboard != null

    /** Something new is opening. Android can go on remembering it as it was halfway. */
    private fun readAfresh(visit: Visit) {
        visit.openedAt = clock.elapsed()
        visit.page++
        visit.restUntil = 0L
        visit.failedReads = 0
        visit.partialReads = 0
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
        if (visit.freshAt < visit.openedAt || now < visit.openedAt + FRESH_AFTER_OPENING_MILLIS) return true
        if (now < visit.settledAt + FRESH_AFTER_BACK_MILLIS) return true
        return now >= nextFreshAt(visit) && (visit.read?.change == visit.change || now >= visit.freshAt + FRESH_EVERY_MILLIS)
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

    // Settings and unlocks

    private fun onSettings(new: DimmerSettings) {
        val removed = settings?.apps?.keys.orEmpty() - new.apps.keys
        settings = new
        // Even while Android can't say what is in front.
        if (visit?.app in removed) endVisit()
        // The interface revokes the unlocks and may clear saved time. Nothing may be written after that.
        for (app in removed) {
            unlocks.discard(app)
            usage.discard(app)
        }
        // The app may have been open already, and then no event will name it.
        look(Look.SETTLED)
        if (lost) lookAgain()
        val visit = visit ?: return
        if (!needsScreen(visit)) stopReading(visit)
        apply(visit)
        requestRead(visit)
    }

    /** Asks the store, because the service can be stopped, or not know yet, when queued work finally runs. */
    private suspend fun isStillControlled(app: SocialApp): Boolean = app in graph.settings.settings.first().apps

    private fun onUnlocks(new: Map<Target, Long>) {
        unlocks.onSaved(new)
        visit?.let(::apply)
    }

    // Reading the screen

    private fun needsScreen(visit: Visit): Boolean =
        captures.wantsScreen || settings?.apps?.get(visit.app)?.dependOnScreen() == true

    private fun AppSettings.dependOnScreen() =
        greyscale == GreyscaleMode.SHORT_VIDEOS || sections.values.any { it != SectionMode.ALLOW }

    /** Reads soon, or not before [at]. An earlier read that is already planned stands: it asks again if it has to. */
    private fun requestRead(visit: Visit, at: Long = clock.elapsed()) {
        if (visit !== this.visit || !needsScreen(visit)) return
        val now = clock.elapsed()
        val every = when {
            visit.failedReads == 0 && visit.sameReads < STEADY_AFTER_READS -> READ_EVERY_MILLIS
            else -> READ_STEADY_EVERY_MILLIS
        }
        val due = maxOf(at, now, maxOf(lastReadAt + every, visit.restUntil))
        if (visit.reading) {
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

    private fun stopReading(visit: Visit) {
        visit.nextRead?.cancel()
        visit.nextReadAt = null
        visit.readAgainAt = null
        visit.read = null
    }

    private suspend fun read(visit: Visit) {
        // Also when it stops before reading, or two lists of windows that disagree would keep it going without a rest.
        lastReadAt = clock.elapsed()
        look()
        val here = visit.scene as? Scene.Here ?: return
        // Coming back into view asks for a new read.
        if (visit !== this.visit || here.standing == Standing.UNDER_SYSTEM || !needsScreen(visit)) return
        val startedAt = clock.elapsed()
        val change = visit.change
        val turn = visit.turn
        val page = visit.page
        val fresh = mustBeFresh(visit)
        if (fresh) visit.freshAt = startedAt
        // Android copied the first part a moment ago, when the last read ran out of time.
        val goesOn = visit.read.let { it != null && it.fresh && !it.complete && it.change == change }
        visit.reading = true
        visit.readingSince = startedAt
        visit.outdated = false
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
                    nothing.copy(snapshot = snapshot, detections = found, fresh = fresh || goesOn, hasGaps = reading.hasGaps)
                }
            }
        } finally {
            visit.reading = false
        }
        if (fresh) visit.freshTook = if (read.snapshot == null) 0L else read.cost
        look()
        if (visit !== this.visit) return
        val again = visit.readAgainAt
        visit.readAgainAt = null
        // If the window moved or the phone was turned meanwhile, another read has already been asked for.
        if ((visit.scene as? Scene.Here)?.window == here.window && visit.turn == turn && needsScreen(visit)) {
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
        if (last != null && last.page == read.page && read.page == visit.page && last.detections == read.detections &&
            minOf(last.cost, read.cost) > NORMAL_READ_MILLIS
        ) {
            visit.restUntil = read.endedAt + read.cost
        }
        if (!seen) {
            visit.failedReads++
            // Android doesn't always report that a window can be read again.
            readAgainLater(visit, atMost = if (snapshot == null) Long.MAX_VALUE else UNSEEN_CHECK_MILLIS)
            // One failed read says nothing. After more, what was seen before is too old to act on.
            if (visit.failedReads == 1) return
            // It may really be invisible under our own pause.
            if (snapshot != null && overlays.pause.showing != null) return
        } else {
            visit.failedReads = 0
        }
        val same = visit.read?.detections == read.detections
        visit.sameReads = if (same) visit.sameReads + 1 else 0
        visit.stillReads = if (same && seen && read.change == visit.change) visit.stillReads + 1 else 0
        when {
            !seen -> Unit
            !read.provesAbsence -> readAgainLater(visit)
            else -> {
                visit.partialReads = 0
                // Once the changes stop, a fresh read makes sure.
                if (!read.fresh) requestRead(visit, maxOf(read.startedAt + PAGE_SETTLES_MILLIS, nextFreshAt(visit)))
            }
        }
        visit.readBefore = visit.read
        visit.read = read
        if (snapshot != null) {
            visit.sections.update(
                Sighting(
                    read.detections, read.startedAt, windowId, read.complete, read.hasGaps,
                    isScreen = snapshot.windowClass != null, endedAt = read.endedAt,
                ),
            ) { section -> arrival(visit, section, read.startedAt) }
            if (isRealScreen(visit, read)) {
                val missing = visit.app.sections - read.detections.mapTo(mutableSetOf()) { it.section }
                missing.forEach { visit.seenWithout.putIfAbsent(it, read) }
            }
        }
        if (snapshot != null && seen) {
            visit.captured = true
            captures.onCapture(snapshot, read.detections)
        }
        apply(visit, justRead = true)
    }

    /** Something to go back to, not a start screen, an app that is still loading, or the section on its way. */
    private fun isRealScreen(visit: Visit, read: Read): Boolean =
        read.provesAbsence && isUnchanged(visit, read) && (
            read.detections.isNotEmpty() ||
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
            visit.fromAnotherApp -> Arrival.LINK
            else -> Arrival.OPENED
        }
    }

    private fun ScreenNode.hasAtLeast(count: Int): Boolean {
        var left = count
        fun ScreenNode.visit(): Boolean = --left <= 0 || children.any { it.visit() }
        return visit()
    }

    /** What is on screen, including a paused or covered section that the detector loses for a moment. */
    private fun detections(visit: Visit): List<Detection> {
        val now = clock.elapsed()
        val found = visit.read?.detections.orEmpty().associateByTo(linkedMapOf()) { it.section }
        for (section in visit.covered) {
            val stay = visit.sections[section] ?: continue
            if (found[section]?.region?.isEmpty == false || now >= coverEnds(visit, stay)) continue
            found[section] = stay.detection.copy(region = stay.region)
        }
        val paused = (overlays.pause.showing?.target as? Target.Part)?.section
        if (paused != null && paused !in found) {
            visit.sections[paused]?.takeUnless { it.isOver(now) }?.let {
                found[paused] = it.detection
                if (visit.failedReads == 0) requestRead(visit, now + SectionVisit.GONE_MILLIS)
            }
        }
        return found.values.toList()
    }

    // Carrying out decisions

    /** Makes the phone match the engine's decision. Back is only pressed when the screen was [justRead]. */
    private fun apply(visit: Visit, justRead: Boolean = false) {
        if (visit !== this.visit) return
        if (visit.pauseUp && overlays.pause.showing == null) {
            visit.pauseUp = false
            visit.pauseRefused = true
        }
        val call = phone.call()
        // Before the time used and the unlocks, which may still have to be read from storage.
        if (call == CallState.RINGING) return makeWay(visit, call)
        usage.sync()
        val appSettings = settings?.apps?.get(visit.app) ?: return
        count(visit)
        val used = usage.usedToday()
        val open = unlocks.current() ?: return
        val found = detections(visit)
        val decision = graph.engine.decide(
            EngineInput(visit.app, appSettings, found, open, used ?: 0L, usage.epochDay, clock.elapsed()),
        )
        // Blocking a section doesn't depend on it, everything else may.
        if (used == null && (overlays.pause.showing != null || !decision.action.blocks())) {
            // Nor does the end of it.
            if (visit.covered.any { section -> found.none { it.section == section && it.region?.isEmpty == false } }) hideCover(visit)
            return
        }
        val scene = sceneNow(visit)
        val wanted = wanted(visit, decision.action, call)

        // Until the changed window has been read, short videos are neither there nor gone.
        val unread = visit.read == null && appSettings.greyscale == GreyscaleMode.SHORT_VIDEOS
        // Neither does a read that was cut short prove that they are gone.
        val unsure = visit.read.let { it?.snapshot != null && !it.complete } && inShortVideos(visit)
        setGrey(mayBeGrey(scene) && (decision.greyscale || (unread || unsure) && grey))
        if (grey) tryGreyAgain(visit)
        if (scene is Scene.Here) {
            when (scene.standing) {
                Standing.IN_FRONT -> carryOut(visit, wanted, scene, justRead)
                Standing.BESIDE -> besideAnotherApp(visit, wanted, scene)
                Standing.UNDER_SYSTEM -> underSystem(visit, wanted)
            }
        } else if (scene == Scene.Unclear) {
            underSystem(visit, wanted)
        } else {
            hideOverlays(visit)
        }
        if (visit !== this.visit) return

        finish(visit, call, decision.recheckAtMillis)
    }

    private fun finish(visit: Visit, call: CallState, recheckAt: Long?) {
        visit.call = call
        visit.pauseUp = overlays.pause.showing != null
        count(visit)
        wakeAt(visit, recheckAt)
        watchFront(visit)
    }

    private fun Action.blocks() = this is Action.GoBack || this is Action.Cover && areas.none { it.waiting }

    /** An unknown list of windows usually lasts a moment. After that, another app may well be in front. */
    private fun sceneNow(visit: Visit): Scene =
        if (unclearFor(visit) >= UNCLEAR_LASTS_MILLIS) Scene.Behind else visit.scene

    /** Grey affects the whole display, so not while another app is in front or being used beside this one. */
    private fun mayBeGrey(scene: Scene): Boolean =
        scene != Scene.Behind && (scene as? Scene.Here)?.standing != Standing.BESIDE

    /** The phone is ringing: nothing may be in the way, and Home would hide the call. */
    private fun makeWay(visit: Visit, call: CallState) {
        hideOverlays(visit)
        visit.homeTry?.cancel()
        visit.goingHomeUntil = 0L
        // A call that is only a banner over the app changes nothing.
        if (!mayBeGrey(sceneNow(visit))) setGrey(false)
        // The app can still be in use under a banner. This only queues the save, so it holds nothing up.
        usage.sync()
        finish(visit, call, recheckAt = null)
    }

    /**
     * The one question before a new pause, Back and Home: is the app surely in front right now, with no call ringing?
     * Null if not.
     */
    private fun inFront(visit: Visit, look: Look): Scene.Here? = (scene(look) as? Scene.Here)?.takeIf {
        it.standing == Standing.IN_FRONT && it.window.packageName == visit.packageName && phone.call() != CallState.RINGING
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
        usage.setCounting(here != null && here.standing != Standing.UNDER_SYSTEM && overlays.pause.showing == null)
    }

    private fun carryOut(visit: Visit, wanted: Wanted, scene: Scene.Here, justRead: Boolean) {
        when (wanted) {
            Wanted.Nothing -> hideOverlays(visit)
            is Wanted.Pause -> {
                val isNew = overlays.pause.showing == null
                // Found before a page opened, so it may be gone. The page is being read again.
                if (isNew && wanted.request.target is Target.Part && visit.read?.page != visit.page) return hideCover(visit)
                // This can run long after the last window event, such as when storage has answered.
                if (isNew && inFront(visit, Look.FRESH) != scene) return look(Look.FRESH)
                hideCover(visit)
                if (!visit.pauseRefused) showPause(visit, wanted.request)
            }
            is Wanted.Cover -> {
                hidePause(visit)
                showCover(visit, wanted.areas, scene)
            }
            is Wanted.Back -> goBack(visit, wanted, scene, justRead)
        }
    }

    /** The other half of a split screen is in use. Only the area inside this app may be touched. */
    private fun besideAnotherApp(visit: Visit, wanted: Wanted, scene: Scene.Here) {
        hidePause(visit)
        when (wanted) {
            is Wanted.Cover -> showCover(visit, wanted.areas, scene)
            is Wanted.Back -> {
                // After "Not now". Pressing Back when they return to this half would come out of nowhere.
                if (wanted.waiting) visit.sections[wanted.section]?.noMoreBack = true
                showCover(visit, listOfNotNull(wanted.fallback?.let { CoverArea(wanted.section, it, wanted.waiting) }), scene)
            }
            else -> hideCover(visit)
        }
    }

    /** Nothing new appears over the notification shade, but a pause that is already up stays. */
    private fun underSystem(visit: Visit, wanted: Wanted) {
        hideCover(visit)
        if (overlays.pause.showing == null) return
        if (wanted is Wanted.Pause) showPause(visit, wanted.request) else hidePause(visit)
    }

    /** Back is lost while the pause still has the focus, so leave a moment for the app to get it. */
    private fun hidePause(visit: Visit) {
        val showing = overlays.pause.showing != null
        if (visit.pauseUp || showing) {
            visit.pauseUp = false
            visit.settledAt = maxOf(visit.settledAt, clock.elapsed() + FOCUS_RETURNS_MILLIS)
        }
        // After a tap it takes itself down, and gives the sound back only once the app has been left.
        if (showing) overlays.pause.hide()
    }

    private fun hideOverlays(visit: Visit) {
        hidePause(visit)
        hideCover(visit)
    }

    private fun hideCover(visit: Visit) {
        visit.covered = emptySet()
        overlays.cover.hide()
    }

    /**
     * Showing the newest request each time means its buttons grant what is on screen now. The overlay carries the
     * countdown over from the last one, so it must not be hidden in between.
     */
    private fun showPause(visit: Visit, request: Action.ShowPause) {
        if (overlays.pause.showing == request) return
        overlays.pause.show(request, onUnlock = { onUnlock(visit, request) }, onLeave = { onLeave(visit, request) })
        if (overlays.pause.showing == null) visit.pauseRefused = true
    }

    /**
     * A cover stays through a moment without its area, so it doesn't flicker, but goes when the area hasn't been
     * found again for about a second. Until then the screen is read again even if Android reports no change.
     */
    private fun showCover(visit: Visit, areas: List<CoverArea>, scene: Scene.Here) {
        val now = clock.elapsed()
        val visible = areas.mapNotNull { area ->
            val stay = visit.sections[area.section] ?: return@mapNotNull null
            requestRead(visit, stay.regionAt + if (visit.still) STILL_CHECK_MILLIS else COVER_CHECK_MILLIS)
            if (now >= coverEnds(visit, stay)) return@mapNotNull null
            if (area.section !in visit.covered && !mayLand(visit, stay)) return@mapNotNull null
            var region = area.region.within(scene.window.bounds)
            // Covers sit above the keyboard, so keep them off its keys.
            scene.keyboard?.let { region = region.copy(bottom = minOf(region.bottom, it.top)) }
            // Never over a pop-up window that is being used. Split screen windows may share an edge.
            val inTheWay = scene.inUse?.let { region.within(it) }
                ?.let { it.width > SHARED_EDGE_PIXELS && it.height > SHARED_EDGE_PIXELS } ?: false
            area.copy(region = region).takeUnless { region.isEmpty || inTheWay }
        }
        if (visible.isEmpty()) return hideCover(visit)
        visit.covered = visible.mapTo(mutableSetOf()) { it.section }
        overlays.cover.show(visible) { section -> onOpen(visit, section) }
    }

    /**
     * A new cover needs an area that was seen just now. After a slow read the page may be another one if something
     * changed meanwhile. It is believed when the read before it found the same on this page, or a slow page that keeps
     * changing would stay open.
     */
    private fun mayLand(visit: Visit, stay: SectionVisit): Boolean {
        val read = visit.read ?: return false
        val now = clock.elapsed()
        if (now >= stay.regionAt + COVER_LASTS_MILLIS) return false
        val quick = read.page == visit.page && now - read.startedAt <= NORMAL_READ_MILLIS
        if (quick || isUnchanged(visit, read)) return true
        val before = visit.readBefore ?: return false
        return before.page == visit.page && before.detections.any { it.section == stay.detection.section }
    }

    private fun Read?.lacks(section: Section): Boolean =
        this != null && provesAbsence && detections.none { it.section == section }

    /** When a cover goes unless its area is found again. Over a still screen it is looked for less often. */
    private fun coverEnds(visit: Visit, stay: SectionVisit): Long {
        val section = stay.detection.section
        val there = visit.read?.detections.orEmpty().any { it.section == section && it.region?.isEmpty == false }
        val ends = if (visit.still && there) stay.regionAt + STILL_CHECK_MILLIS + COVER_LASTS_MILLIS - COVER_CHECK_MILLIS
        else maxOf(stay.regionAt, visit.stillUntil) + COVER_LASTS_MILLIS
        return when {
            // Whatever is being read or waited for now, two reads have said that it is gone.
            visit.read.lacks(section) && visit.readBefore.lacks(section) -> stay.regionAt + COVER_LASTS_MILLIS
            // A slow app is still being asked whether the area is there.
            visit.reading -> maxOf(ends, visit.readingSince + READ_LASTS_MILLIS)
            there -> maxOf(ends, visit.restUntil + COVER_LASTS_MILLIS)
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

    private fun wanted(visit: Visit, action: Action, call: CallState): Wanted = when (action) {
        Action.None -> Wanted.Nothing
        is Action.Cover -> Wanted.Cover(action.areas)
        is Action.GoBack -> waysOut(visit, action.section, action.fallback, waiting = false) ?: Wanted.Nothing
        is Action.ShowPause -> leaving(visit, action) ?: when {
            call == CallState.INTERNET_CALL || clock.elapsed() < visit.goingHomeUntil -> Wanted.Nothing
            else -> Wanted.Pause(action)
        }
    }

    /** Back as often as [Arrival] allows for one stay in a section, then its cover. Null when there is nothing left to try. */
    private fun waysOut(visit: Visit, section: Section, region: Bounds?, waiting: Boolean): Wanted? {
        val stay = visit.sections[section] ?: return null
        val cover = region?.takeUnless { it.isEmpty }?.let { Wanted.Cover(listOf(CoverArea(section, it, waiting))) }
        return when {
            stay.detection.escape == Escape.COVER -> cover
            stay.canGoBack -> Wanted.Back(section, region, waiting)
            else -> cover
        }
    }

    /** After "Not now" on a section: how to get out of it, instead of showing the same pause again. */
    private fun leaving(visit: Visit, pause: Action.ShowPause): Wanted? {
        val stay = (pause.target as? Target.Part)?.let { visit.sections[it.section] } ?: return null
        val since = stay.leavingSince ?: return null
        val out = waysOut(visit, stay.detection.section, stay.detection.region, waiting = true)
        val stuck = out is Wanted.Back && clock.elapsed() - maxOf(since, visit.settledAt) >= STUCK_MILLIS
        if (out != null && !stuck) return out
        stay.leavingSince = null
        return null
    }

    private fun goBack(visit: Visit, back: Wanted.Back, scene: Scene.Here, justRead: Boolean) {
        val now = clock.elapsed()
        val read = visit.read
            ?.takeIf { justRead && it.startedAt >= visit.settledAt }
        if (read == null || !stillThere(visit, read, back.section)) {
            // On a slow page that keeps changing it can take long to be sure, or for ever.
            val slow = read != null && now - read.startedAt > NORMAL_READ_MILLIS
            if (back.fallback != null && (slow || back.section in visit.covered)) {
                hidePause(visit)
                showCover(visit, listOf(CoverArea(back.section, back.fallback, back.waiting)), scene)
            } else {
                hideOverlays(visit)
            }
            return requestRead(visit, visit.settledAt)
        }
        hideOverlays(visit)
        // Back would only close the keyboard. Closing it changes the scene, which leads here again.
        if (scene.keyboard != null) return
        // The pause that was just taken down can still have the focus.
        if (!scene.focused) return requestRead(visit)
        if (inFront(visit, Look.BEFORE_ACTING) != scene) {
            requestRead(visit)
            return look(Look.BEFORE_ACTING)
        }
        val stay = visit.sections[back.section] ?: return
        stay.backTries++
        visit.settledAt = now + SETTLE_MILLIS
        attempt("Pressing Back") { phone.back() }
        if (!back.waiting && stay.backTries == 1) overlays.notice.show(back.section)
        visit.scope.launch {
            delay(SETTLE_MILLIS)
            requestRead(visit)
        }
    }

    /**
     * The app may have changed while it was being read, so then the next read has to find the section as well. Waiting
     * for a read without any change would take forever, because a playing video reports one all the time.
     */
    private fun stillThere(visit: Visit, read: Read, section: Section): Boolean {
        // It may only be remembered, because it is covered.
        if (read.detections.none { it.section == section }) return false
        // On another page, or a while ago, it says nothing about what Back would leave.
        if (read.page != visit.page || clock.elapsed() - read.endedAt >= COVER_LASTS_MILLIS) return false
        // A gap can hide what makes it something else, such as a video from a message.
        if (read.change == visit.change && !read.hasGaps) return true
        // A slow read may have found it before they went to another page.
        if (clock.elapsed() - read.startedAt > NORMAL_READ_MILLIS) return false
        val before = visit.readBefore ?: return false
        return before.page == visit.page && before.startedAt >= visit.settledAt && read.startedAt - before.startedAt <= CONFIRM_WITHIN_MILLIS &&
            before.detections.any { it.section == section }
    }

    // The pause screen's buttons

    private fun onUnlock(visit: Visit, request: Action.ShowPause) {
        if (visit !== this.visit) return
        hidePause(visit)
        unlocks.unlock(visit.app, request.grants + request.target, request.unlockMinutes * MINUTE_MILLIS)
        apply(visit)
    }

    /** Tapped on the cover of a section whose pause was turned down. */
    private fun onOpen(visit: Visit, section: Section) {
        if (visit !== this.visit) return
        visit.sections[section]?.leavingSince = null
        apply(visit)
    }

    private fun onLeave(visit: Visit, request: Action.ShowPause) {
        if (visit !== this.visit) return
        hidePause(visit)
        val stay = (request.target as? Target.Part)?.let { visit.sections[it.section] }
        val out = stay?.let { waysOut(visit, it.detection.section, it.detection.region, waiting = true) }
        val goHome = stay == null || out == null
        // Before looking, or the same pause would come straight back.
        if (goHome) {
            visit.goingHomeUntil = clock.elapsed() + GOING_HOME_MILLIS
            goHome(visit, clock.elapsed() + FOCUS_WAIT_MILLIS)
        } else {
            stay.leavingSince = clock.elapsed()
            look(Look.BEFORE_ACTING)
            apply(visit)
        }
    }

    /** Only when the app is surely in front, or another app would be closed. Android can report its focus a bit late. */
    private fun goHome(visit: Visit, lastTry: Long) {
        look(Look.BEFORE_ACTING)
        if (visit !== this.visit) return
        val scene = visit.scene
        val elsewhere = scene == Scene.Behind || (scene as? Scene.Here)?.standing == Standing.BESIDE
        if (inFront(visit, Look.BEFORE_ACTING)?.focused == true) {
            attempt("Pressing Home") { phone.home() }
        } else if (elsewhere || clock.elapsed() >= lastTry) {
            visit.goingHomeUntil = 0L
        } else {
            visit.homeTry = visit.scope.launch {
                delay(FOCUS_CHECK_MILLIS)
                goHome(visit, lastTry)
            }
        }
        apply(visit)
    }

    // Timers

    /** Decides again at [recheckAt], at midnight, and at least once a minute so that use is saved. */
    private fun wakeAt(visit: Visit, recheckAt: Long?) {
        val now = clock.elapsed()
        val wait = listOfNotNull(
            usage.millisUntilSave(),
            clock.millisUntilTomorrow(),
            recheckAt?.let { it - now },
            (visit.goingHomeUntil - now).takeIf { it > 0 },
            visit.unclearSince?.let { it + UNCLEAR_LASTS_MILLIS - now }?.takeIf { it > 0 },
            visit.covered.mapNotNull { visit.sections[it] }.minOfOrNull { coverEnds(visit, it) - now },
            UNSURE_CHECK_MILLIS.takeIf { grey && visit.read?.complete == false },
            STUCK_MILLIS.takeIf { isLeaving(visit, now) },
        ).min().coerceAtLeast(if (usage.counting) SHORTEST_WAKE_MILLIS else SHORTEST_IDLE_WAKE_MILLIS)
        visit.wake?.cancel()
        visit.wake = visit.scope.launch {
            delay(wait)
            // An app can come to the front without any event.
            look(Look.SETTLED)
            apply(visit)
        }
    }

    /**
     * While a pause is up or a call goes on. Another app can come to the front without any event, and Android 11 and
     * older don't say when a call starts or ends. Reads and changes keep putting off [wakeAt], so this runs by itself.
     */
    private fun watchFront(visit: Visit) {
        fun needed() = visit.pauseUp || visit.call != CallState.NONE
        if (!needed() || visit.frontWatch?.isActive == true) return
        visit.frontWatch = visit.scope.launch {
            while (needed()) {
                delay(FRONT_CHECK_MILLIS)
                look(Look.SETTLED)
            }
        }
    }

    private fun isLeaving(visit: Visit, now: Long): Boolean = visit.app.sections.any { section ->
        visit.sections[section].let { it?.leavingSince != null && !it.isOver(now) }
    }

    private companion object {
        const val MINUTE_MILLIS = 60_000L
        const val READ_EVERY_MILLIS = 150L
        /** Once nothing new has shown up for a while, a video that is playing doesn't need six reads a second. */
        const val READ_STEADY_EVERY_MILLIS = 400L
        const val STEADY_AFTER_READS = 10
        /** Only for trying again without a reported change. */
        val AFTER_PARTIAL_READS_MILLIS = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L, 30_000L)
        /** For an invisible window, which is quick to find out. */
        const val UNSEEN_CHECK_MILLIS = 2_000L
        /** Longer means a slow phone or a very big page. */
        const val NORMAL_READ_MILLIS = 400L
        /** As long as a [SnapshotReader] may take. */
        const val READ_LASTS_MILLIS = 5_000L
        val FIRST_READS_MILLIS = listOf(300L, 1_000L, 3_000L, 5_000L)
        /** Whatever an app shows after this long, it has finished opening. */
        const val LOADED_MILLIS = 5_000L
        /** Without a change for this long, the next one is news. */
        const val QUIET_MILLIS = 2_000L
        const val CONFIRM_WITHIN_MILLIS = 1_500L
        const val UNCLEAR_LASTS_MILLIS = 2_000L
        const val FOCUS_WAIT_MILLIS = 1_000L
        const val FOCUS_CHECK_MILLIS = 100L
        const val FOCUS_RETURNS_MILLIS = 100L
        const val SECOND_LOOK_MILLIS = 250L
        val LOST_LOOKS_MILLIS = listOf(500L, 1_000L, 2_000L, 4_000L)
        /** How long a screen change after Back may take before the result is judged. */
        const val SETTLE_MILLIS = 600L
        const val FRESH_AFTER_BACK_MILLIS = 2_000L
        const val PAGE_SETTLES_MILLIS = 600L
        const val FRESH_AFTER_OPENING_MILLIS = 1_000L
        const val FRESH_EVERY_MILLIS = 5_000L
        /** Reading afresh may take up about a tenth of the time. */
        const val FRESH_REST = 10
        const val LONGEST_FRESH_REST_MILLIS = 30_000L
        /** After this long on another screen, the app didn't open on the section. */
        const val SETTLED_IN_MILLIS = 1_500L
        const val REAL_SCREEN_NODES = 30
        const val GOING_HOME_MILLIS = 2_000L
        const val STUCK_MILLIS = 3_000L
        const val FRONT_CHECK_MILLIS = 1_000L
        const val SHORTEST_WAKE_MILLIS = 50L
        /** The limit doesn't come closer while no time is counted. */
        const val SHORTEST_IDLE_WAKE_MILLIS = 1_000L
        const val COVER_LASTS_MILLIS = 1_200L
        /** About 9 dp on most phones, enough for a shared edge with rounded corners. */
        const val SHARED_EDGE_PIXELS = 24
        const val COVER_CHECK_MILLIS = 500L
        const val STILL_AFTER_READS = 4
        const val STILL_CHECK_MILLIS = 5_000L
        const val UNSURE_CHECK_MILLIS = 1_000L
        const val GREY_AGAIN_MILLIS = 5_000L
    }
}
