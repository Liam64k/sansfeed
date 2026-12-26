package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection

/** How the user got into a section, which decides whether Back is a way out of it. */
internal enum class Arrival(val mostBackTries: Int) {
    /** From another screen of the app. */
    INSIDE(2),
    /** By a link in another app. Back returns there, and once is enough. */
    LINK(1),
    /** The app opened on it, so Back would close the app every time. */
    OPENED(0),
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
)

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
    var backTries = 0
    val canGoBack: Boolean get() = backTries < arrival.mostBackTries
    /** How often the app's own way out was pressed. */
    var taps = 0
    fun mayTap(times: Int): Boolean = taps + times <= MOST_TAPS
    /** A menu led to the other feed, and this one hasn't been away since. So it is that one, in the same place. */
    var ledAway = false
    private var windowId = sighting.windowId
    private var missingSince: Long? = null
    private var missingForSure = false

    init { seen(first, sighting) }

    fun seen(detection: Detection, sighting: Sighting) {
        this.detection = detection
        if (missingForSure) ledAway = false
        windowId = sighting.windowId
        seenAt = sighting.endedAt
        detection.region?.takeUnless { it.isEmpty }?.let {
            region = it
            regionAt = sighting.endedAt
        }
        missingSince = null
        missingForSure = false
    }

    fun missed(sighting: Sighting) {
        // A dialog in its own window says nothing about the screen behind it.
        if (sighting.windowId != windowId && !sighting.isScreen) return
        if (!sighting.complete) return
        if (missingSince == null) missingSince = sighting.readAt
        if (!sighting.hasGaps) missingForSure = true
    }

    /** When the stay ends unless the section is found again. Null while it isn't missing. */
    val overAt: Long? get() = missingSince?.let { it + if (missingForSure) GONE_MILLIS else GONE_WHEN_UNSURE_MILLIS }

    fun isOver(at: Long): Boolean = overAt.let { it != null && at >= it }

    companion object {
        /** Longer than a screen change takes, shorter than coming back on purpose usually does. */
        const val GONE_MILLIS = 1_500L
        const val MOST_TAPS = 3
        /** For pages with gaps, where a missing section proves little. */
        const val GONE_WHEN_UNSURE_MILLIS = 5_000L
    }
}

internal class SectionVisits {
    private val visits = mutableMapOf<Section, SectionVisit>()

    operator fun get(section: Section): SectionVisit? = visits[section]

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
