package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Detection

/** One stay in a section, however often the detector loses sight of it for a moment. */
internal class SectionVisit(
    var detection: Detection,
    /** The app opened straight into this section from another app, so Back returns there. Once is enough. */
    fromAnotherApp: Boolean,
) {
    private val mostBackTries = if (fromAnotherApp) 1 else MAX_BACK_TRIES
    var backTries = 0
    val canGoBack: Boolean get() = backTries < mostBackTries
    /** When the user chose "Not now" here, or null. */
    var leavingSince: Long? = null
    private var missingSince: Long? = null
    private var missingForSure = false

    fun seen(detection: Detection, at: Long) {
        this.detection = detection
        // They got out and came straight back, so ask again instead of sending them away.
        if (missingForSure && at - (missingSince ?: at) >= LEFT_MILLIS) leavingSince = null
        missingSince = null
        missingForSure = false
    }

    fun missed(at: Long, complete: Boolean) {
        if (missingSince == null) missingSince = at
        if (complete) missingForSure = true
    }

    fun isOver(at: Long): Boolean {
        val since = missingSince ?: return false
        return at - since >= if (missingForSure) GONE_MILLIS else GONE_WHEN_UNSURE_MILLIS
    }

    companion object {
        const val MAX_BACK_TRIES = 2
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

    fun update(detections: List<Detection>, complete: Boolean, readAt: Long, fromAnotherApp: Boolean) {
        val seen = detections.associateBy { it.section }
        for ((section, visit) in visits) if (section !in seen) visit.missed(readAt, complete)
        for ((section, detection) in seen) {
            val visit = visits[section]
            if (visit == null || visit.isOver(readAt)) visits[section] = SectionVisit(detection, fromAnotherApp)
            else visit.seen(detection, readAt)
        }
    }
}
