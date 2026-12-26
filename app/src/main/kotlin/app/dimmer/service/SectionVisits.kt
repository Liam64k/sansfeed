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
    /** It proves that sections it lacks aren't there. */
    val complete: Boolean = true,
    /** The window is one of the app's own screens, not a dialog over it. */
    val isScreen: Boolean = false,
    /** When each area was surely still there. With a slow app that can be seconds after [readAt]. */
    val foundAt: Map<Section, Long> = emptyMap(),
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
    var backTries = 0
    val canGoBack: Boolean get() = !noMoreBack && backTries < arrival.mostBackTries
    /** The moment for it has passed, for example because they went on in another app first. */
    var noMoreBack = false
    /** When the user chose "Not now" here, or null. */
    var leavingSince: Long? = null
    private var windowId = sighting.windowId
    private var missingSince: Long? = null
    private var missingForSure = false

    init { seen(first, sighting) }

    fun seen(detection: Detection, sighting: Sighting) {
        this.detection = detection
        windowId = sighting.windowId
        detection.region?.takeUnless { it.isEmpty }?.let {
            region = it
            regionAt = sighting.foundAt[detection.section] ?: sighting.readAt
        }
        // They got out and came straight back, so ask again instead of sending them away.
        if (missingForSure && sighting.readAt - (missingSince ?: sighting.readAt) >= LEFT_MILLIS) leavingSince = null
        missingSince = null
        missingForSure = false
    }

    fun missed(sighting: Sighting) {
        // A dialog in its own window says nothing about the screen behind it.
        if (sighting.windowId != windowId && !sighting.isScreen) return
        if (missingSince == null) missingSince = sighting.readAt
        if (sighting.complete) missingForSure = true
    }

    fun isOver(at: Long): Boolean {
        val since = missingSince ?: return false
        return at - since >= if (missingForSure) GONE_MILLIS else GONE_WHEN_UNSURE_MILLIS
    }

    companion object {
        /** Longer than a screen change takes, shorter than coming back on purpose usually does. */
        const val GONE_MILLIS = 1_500L
        const val LEFT_MILLIS = 500L
        /** For reads that stopped early, where a missing section proves little. */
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
