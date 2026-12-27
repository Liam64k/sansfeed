package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.TapTarget

/** How the user got into a section, which decides how often Back can be a way out of it. */
internal enum class Arrival(val mostBackTries: Int) {
    /** From another screen of the app. */
    INSIDE(2),
    /** The app opened on it, or a link in another app led there. Back closes the app or returns to the other one. */
    OUTSIDE(1),
}

/** The ways out of a blocked page, in the order in which they are tried. */
internal enum class Exit {
    /** The app's own. */
    HOME_BUTTON,
    BACK,
    /** Leaves the app. */
    PHONE_HOME,
}

/** One read of the screen, as far as sections care. */
internal class Sighting(
    val detections: List<Detection>,
    val readAt: Long,
    val windowId: Int,
    /** It got to the end of the page. */
    val complete: Boolean = true,
    /** Sections it lacks may be there all the same. */
    val hasGaps: Boolean = false,
    /** The window is one of the app's own screens, not a dialog over it. */
    val isScreen: Boolean = false,
    /** With a slow app this can be seconds after [readAt]. */
    val endedAt: Long = readAt,
    /** Android's copy wasn't used. */
    val fresh: Boolean = false,
    /** Whether a tab is shown as the one that is open. */
    val isOpen: (TapTarget) -> Boolean = { false },
    /** What makes this page another one than the next. */
    val landmarks: Set<String> = emptySet(),
) {
    val provesAbsence: Boolean get() = complete && !hasGaps
    val pages: Set<Section> get() = detections.map { it.section }.filterTo(mutableSetOf()) { it.kind == SectionKind.PAGE }
}

/**
 * Counts what is pressed to leave pages. A detector that loses and finds a page by turns makes it look as if every
 * press worked, which would go on for ever.
 */
internal class Presses {
    /** Every one that Android or the app took. */
    private val all = ArrayDeque<Long>()
    /** Those that aren't known to have led to another page. */
    private val doubtful = ArrayDeque<Long>()
    private var pageSeenAt = 0L
    /** There were too many. Until it ends there is only one now and then, and never the phone's Home. */
    var resting = false
        private set
    val restsUntil: Long get() = if (resting) all.last() + REST_MILLIS else 0L

    /** A blocked page is there, and was found by every read since [foundSince]. */
    fun onPage(now: Long, foundSince: Long) {
        if (now - pageSeenAt >= AWAY_MILLIS || now - foundSince >= REST_MILLIS) {
            all.clear()
            doubtful.clear()
            resting = false
        }
        pageSeenAt = now
    }

    fun add(at: Long) {
        all += at
        doubtful += at
        if (all.size > MOST_IN_A_MINUTE) all.removeFirst()
        if (doubtful.size > MOST_DOUBTFUL) doubtful.removeFirst()
        if (doubtful.count { at - it < WITHIN_MILLIS } == MOST_DOUBTFUL || areTooMany(at)) resting = true
    }

    /** The last one led to another page of the app that is known. People come back from there quickly, but not that quickly. */
    fun lastWorked() {
        doubtful.removeLastOrNull()
    }

    private fun areTooMany(at: Long) =
        all.count { at - it < WITHIN_MILLIS } >= MOST || all.size == MOST_IN_A_MINUTE && at - all.first() < 60_000L

    companion object {
        private const val MOST_DOUBTFUL = 6
        /** Coming back on purpose takes a second or more each time. */
        private const val MOST = 12
        private const val MOST_IN_A_MINUTE = 30
        private const val WITHIN_MILLIS = 10_000L
        const val REST_MILLIS = 10_000L
        private const val AWAY_MILLIS = 5_000L
    }
}

/** One stay in a section, however often the detector loses sight of it for a moment. */
internal class SectionVisit(first: Detection, private val arrival: Arrival, sighting: Sighting) {
    var detection = first
        private set
    /** The last area that was really found, and when. */
    var region: Bounds? = null
        private set
    var regionAt = 0L
        private set
    var seenAt = 0L
        private set
    /** When the first of the reads began that have all found it. Null when the last one didn't. */
    var foundSince: Long? = null
        private set
    /** When the last reads began that have all found it. */
    private val finds = ArrayDeque<Long>()
    /** The fresh ones that got to the end of the page, with no other result in between. */
    private val freshFinds = ArrayDeque<Long>()
    /** The first of those from [after] on. */
    fun firstFind(after: Long): Long? = finds.firstOrNull { it >= after }
    fun firstFreshFind(after: Long): Long? = freshFinds.firstOrNull { it >= after }
    fun interrupted() = freshFinds.clear()
    /** The pages and landmarks that were there when it was last found. */
    var pages = emptySet<Section>()
        private set
    var landmarks = emptySet<String>()
        private set
    /** All that were ever there with it. */
    val everyLandmark = mutableSetOf<String>()
    /** How often its landmarks were gone when something should be pressed. */
    var pageGone = 0
    /** The last thing that was pressed to leave, and when. Null again once that has worked. */
    private var pressed: Exit? = null
    private var pressedAt = 0L
    /** Since the page was last away, as everything below. */
    private var homePresses = 0
    private var homeFails = 0
    /** The app has shown that its Home button worked, but the page hasn't been seen gone since. */
    private var leaving = false
    private var homeIsOpen = false
    var backTries = 0
        private set
    /** The page was there without a break since Back was last pressed. */
    private var hasStayed = false
    /** The app may still be drawing its Home button. */
    val backFrom: Long = if (arrival == Arrival.OUTSIDE) sighting.readAt + BUTTON_COMES_MILLIS else 0L
    /** How often Android wouldn't press Back, and the phone's Home since that last worked. */
    var backRefusals = 0
    var homeRefusals = 0
    /** Not before this. */
    var phoneHomeAgainAt = 0L
    /**
     * Null when nothing more may be pressed. For a video from a chat, Home would leave the chat, and so could a second
     * Back, because an app can be slow to take the first. The phone's Home leaves the app, so only when Back surely did nothing.
     */
    fun nextExit(hasHomeButton: Boolean): Exit? = when {
        detection.fromChat -> Exit.BACK.takeIf { backTries == 0 && backRefusals < MOST_REFUSALS }
        // An app that is slow to show its Home would be closed by Back, so the button is pressed twice.
        hasHomeButton && homePresses < MOST_HOME_PRESSES && homeFails < MOST_HOME_FAILS -> Exit.HOME_BUTTON
        backTries < arrival.mostBackTries && backRefusals < MOST_REFUSALS -> Exit.BACK
        backTries == 0 || hasStayed -> Exit.PHONE_HOME
        else -> null
    }
    fun pressed(exit: Exit, at: Long) {
        pressed = exit
        pressedAt = at
        leaving = false
        if (exit == Exit.HOME_BUTTON) homePresses++
        if (exit == Exit.BACK) {
            backTries++
            hasStayed = false
        }
    }
    /** Something was pressed to leave, and it isn't known yet whether that worked. */
    val wasPressed: Boolean get() = pressed != null
    /** It wasn't there, or the app wouldn't take the press. It may have moved while the page was drawn. */
    fun homeFailed() { homeFails++ }
    /** The Home button had time to work, and the page was still there. */
    val resists: Boolean get() = homePresses == MOST_HOME_PRESSES
    /** When the Home button may be pressed, if [slow] is when even a slow app has left the page and [again] when most have. */
    fun homeFrom(again: Long, slow: Long): Long = when {
        leaving && homeIsOpen -> slow
        pressed == Exit.HOME_BUTTON -> again
        else -> 0L
    }
    private var windowId = sighting.windowId
    var missingSince: Long? = null
        private set
    private var missingForSure = false
    /** When its element was gone after Back, until a read has shown what is there now. */
    private var goneAt: Long? = null

    init { seen(first, sighting) }

    fun seen(detection: Detection, sighting: Sighting) {
        foundAfterGoing(sighting.readAt)
        this.detection = detection
        windowId = sighting.windowId
        seenAt = sighting.endedAt
        if (foundSince == null) foundSince = sighting.readAt
        if (!sighting.complete) interrupted()
        else if (sighting.fresh) freshFinds.keep(sighting.readAt)
        finds.keep(sighting.readAt)
        homeIsOpen = detection.tap?.let(sighting.isOpen) == true
        detection.region?.takeUnless { it.isEmpty }?.let {
            region = it
            regionAt = sighting.endedAt
            pages = sighting.pages
            landmarks = sighting.landmarks
            everyLandmark += landmarks
        }
        missingSince = null
        missingForSure = false
    }

    private fun ArrayDeque<Long>.keep(at: Long) {
        add(at)
        if (size > MOST_FINDS) removeFirst()
    }

    fun missed(sighting: Sighting, presses: Presses) {
        if (!wentAfter(sighting.readAt)) goneAt = null
        foundSince = null
        finds.clear()
        interrupted()
        // A dialog in its own window says nothing about the screen behind it.
        if (sighting.windowId != windowId && !sighting.isScreen) return
        if (!sighting.complete) return
        if (missingSince == null) missingSince = sighting.readAt
        if (!sighting.hasGaps) missingForSure = true
        val leftFor = sighting.pages.isNotEmpty() || detection.tap?.let(sighting.isOpen) == true
        if (pressed != null && sighting.readAt >= pressedAt && (leftFor || !sighting.hasGaps)) {
            if (pressed == Exit.HOME_BUTTON && leftFor) presses.lastWorked()
            pressWorked()
        }
        if (pressed == null) leaving = false
    }

    /** The app itself showed that its Home button led away, though no read has. */
    fun homeWorked(presses: Presses) {
        presses.lastWorked()
        pressWorked()
        leaving = true
    }
    val seemsGone: Boolean get() = goneAt != null
    fun wentAt(now: Long) { goneAt = now }
    /** What a read from [at] found of it says nothing, because it went away since. */
    fun wentAfter(at: Long): Boolean = goneAt.let { it != null && at < it }

    /**
     * Found again right away, it had never left: nobody opens the next video that soon, and a second Back would close the
     * chat of an app that is slow to take the first. Later it was away, though no read has seen that, and is open again.
     */
    private fun foundAfterGoing(readAt: Long) {
        val since = goneAt ?: return
        if (readAt < since) return
        goneAt = null
        if (readAt >= since + SOONEST_AGAIN_MILLIS) pressWorked()
    }
    fun stayed() { hasStayed = true }
    /** Whether it isn't known yet if this press did anything. */
    fun awaits(exit: Exit, at: Long): Boolean = pressed == exit && pressedAt == at

    /** The user can be back within a moment, by swiping or opening the next video. All ways out are open again. */
    private fun pressWorked() {
        pressed = null
        homePresses = 0
        homeFails = 0
        backTries = 0
        backRefusals = 0
        homeRefusals = 0
    }

    /** When the stay ends unless the section is found again. Null while it isn't missing. */
    val overAt: Long? get() = missingSince?.let { it + if (missingForSure) GONE_MILLIS else GONE_WHEN_UNSURE_MILLIS }

    fun isOver(at: Long): Boolean = overAt.let { it != null && at >= it }

    companion object {
        /** Longer than a screen change takes, shorter than coming back on purpose usually does. */
        const val GONE_MILLIS = 1_500L
        const val SOONEST_AGAIN_MILLIS = 300L
        const val MOST_REFUSALS = 3
        const val MOST_HOME_FAILS = 2
        const val MOST_HOME_PRESSES = 2
        const val BUTTON_COMES_MILLIS = 700L
        const val MOST_FINDS = 40
        /** For pages with gaps, where a missing section proves little. */
        const val GONE_WHEN_UNSURE_MILLIS = 5_000L
    }
}

internal class SectionVisits {
    private val visits = mutableMapOf<Section, SectionVisit>()
    val presses = Presses()

    operator fun get(section: Section): SectionVisit? = visits[section]

    /** What was there in an earlier visit, as if it had just been found. */
    fun recall(detections: List<Detection>, windowId: Int, now: Long) {
        val sighting = Sighting(detections, now, windowId)
        detections.forEach { visits[it.section] = SectionVisit(it, Arrival.OUTSIDE, sighting) }
    }

    /** A read got nothing. */
    fun interrupted() = visits.values.forEach { it.interrupted() }

    fun update(sighting: Sighting, arrival: (Section) -> Arrival) {
        val seen = sighting.detections.associateBy { it.section }
        for ((section, visit) in visits) if (section !in seen) visit.missed(sighting, presses)
        for ((section, detection) in seen) {
            val visit = visits[section]
            if (visit == null || visit.isOver(sighting.readAt)) {
                visits[section] = SectionVisit(detection, arrival(section), sighting)
            } else {
                visit.seen(detection, sighting)
            }
        }
    }
}
