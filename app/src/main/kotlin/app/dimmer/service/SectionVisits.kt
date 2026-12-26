package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection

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
    /** It has as much on it as a real page, not only a logo or a spinner. */
    val isFull: Boolean = false,
    /** What makes this page another one than the next. */
    val landmarks: Set<String> = emptySet(),
) {
    val provesAbsence: Boolean get() = complete && !hasGaps
    val pages: Set<Section> get() = detections.map { it.section }.filterTo(mutableSetOf()) { it.kind == SectionKind.PAGE }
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
    /** When the last fresh reads began that found it on a complete page, with no other result in between. */
    private val freshFinds = ArrayDeque<Long>()
    /** The first of those from [after] on. */
    fun firstFreshFind(after: Long): Long? = freshFinds.firstOrNull { it >= after }
    fun interrupted() = freshFinds.clear()
    /** The pages and landmarks that were there when it was last found. */
    var pages = emptySet<Section>()
        private set
    var landmarks = emptySet<String>()
        private set
    /** How often its landmarks were gone when something should be pressed. */
    var pageGone = 0
    /** Since the page was last away. */
    var homeTried = false
    /** How often it seemed to be away without another page that is known. The detector may only have lost it. */
    private var doubtfulReturns = 0
    var backTries = 0
    /** How often Android wouldn't press Back, and the phone's Home since that last worked. */
    var backRefusals = 0
    var homeRefusals = 0
    /** Not before this. */
    var phoneHomeAgainAt = 0L
    fun nextExit(hasHomeButton: Boolean): Exit = when {
        hasHomeButton && !homeTried -> Exit.HOME_BUTTON
        backTries < arrival.mostBackTries && backRefusals < MOST_REFUSALS -> Exit.BACK
        else -> Exit.PHONE_HOME
    }
    /** How often the app's own way out was pressed. */
    var taps = 0
    fun mayTap(times: Int): Boolean = taps + times <= MOST_TAPS
    /** A menu led to the other feed, and this one hasn't been away since. So it is that one, in the same place. */
    var ledAway = false
    private var windowId = sighting.windowId
    var missingSince: Long? = null
        private set
    private var missingForSure = false

    init { seen(first, sighting) }

    fun seen(detection: Detection, sighting: Sighting) {
        this.detection = detection
        if (missingForSure) ledAway = false
        windowId = sighting.windowId
        seenAt = sighting.endedAt
        if (foundSince == null) foundSince = sighting.readAt
        if (!sighting.complete) interrupted()
        else if (sighting.fresh) {
            freshFinds += sighting.readAt
            if (freshFinds.size > MOST_FRESH_FINDS) freshFinds.removeFirst()
        }
        detection.region?.takeUnless { it.isEmpty }?.let {
            region = it
            regionAt = sighting.endedAt
            pages = sighting.pages
            landmarks = sighting.landmarks
        }
        missingSince = null
        missingForSure = false
    }

    fun missed(sighting: Sighting) {
        foundSince = null
        interrupted()
        // A dialog in its own window says nothing about the screen behind it.
        if (sighting.windowId != windowId && !sighting.isScreen) return
        if (!sighting.complete) return
        if (missingSince == null) missingSince = sighting.readAt
        if (!sighting.hasGaps) missingForSure = true
        if (homeTried && sighting.provesAbsence) homeWorked(sighting)
    }

    /** The user can be back within a moment, by swiping. That is answered with the Home button again, not with Back. */
    private fun homeWorked(sighting: Sighting) {
        if (sighting.pages.isNotEmpty()) doubtfulReturns = 0
        else if (!sighting.isFull || ++doubtfulReturns > MOST_DOUBTFUL_RETURNS) return
        homeTried = false
    }

    /** When the stay ends unless the section is found again. Null while it isn't missing. */
    val overAt: Long? get() = missingSince?.let { it + if (missingForSure) GONE_MILLIS else GONE_WHEN_UNSURE_MILLIS }

    fun isOver(at: Long): Boolean = overAt.let { it != null && at >= it }

    companion object {
        /** Longer than a screen change takes, shorter than coming back on purpose usually does. */
        const val GONE_MILLIS = 1_500L
        const val MOST_TAPS = 3
        const val MOST_REFUSALS = 3
        const val MOST_DOUBTFUL_RETURNS = 2
        const val MOST_FRESH_FINDS = 20
        /** For pages with gaps, where a missing section proves little. */
        const val GONE_WHEN_UNSURE_MILLIS = 5_000L
    }
}

internal class SectionVisits {
    private val visits = mutableMapOf<Section, SectionVisit>()

    operator fun get(section: Section): SectionVisit? = visits[section]

    /** A read got nothing. */
    fun interrupted() = visits.values.forEach { it.interrupted() }

    fun update(sighting: Sighting, arrival: (Section) -> Arrival) {
        val seen = sighting.detections.associateBy { it.section }
        for ((section, visit) in visits) if (section !in seen) visit.missed(sighting)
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
