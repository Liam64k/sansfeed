package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.PauseReason
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section

/** Every word the overlays show or read out. */
internal object OverlayText {
    const val NOT_NOW = "Not now"
    const val OPEN = "Open"
    const val LIMIT_REACHED = "Daily limit reached"

    fun name(target: Target): String = when (target) {
        is Target.Part -> target.section.displayName
        is Target.WholeApp, is Target.PastLimit -> target.app.displayName
    }

    /** The small line under the name: why the whole app is paused, or which app a section is in. */
    fun detail(request: Action.ShowPause): String? {
        val target = request.target
        return when {
            request.reason == PauseReason.DAILY_LIMIT -> LIMIT_REACHED
            target is Target.Part -> target.app.displayName
            else -> null
        }
    }

    /** Worded like the settings: "30 min", "1 hour". */
    fun open(minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        val hourText = if (hours == 1) "1 hour" else "$hours hours"
        val length = when {
            hours == 0 -> "$rest min"
            rest == 0 -> hourText
            else -> "$hourText $rest min"
        }
        return "Open for $length"
    }

    fun blocked(section: Section): String = "${section.displayName} blocked"

    /** For a section set to Wait whose pause was turned down. It isn't blocked. */
    fun paused(section: Section): String = "${section.displayName} paused"

    const val HEAR_TIME_LEFT = "hear the time left"

    /** Names the countdown to TalkBack. It stays the same while counting, or TalkBack reads every second. */
    fun wait(waitSeconds: Int): String = "Wait ${seconds(waitSeconds)}"

    fun timeLeft(secondsLeft: Int): String = "${seconds(secondsLeft)} left"

    fun waitOver(name: String): String = "You can open $name"

    private fun seconds(count: Int) = if (count == 1) "1 second" else "$count seconds"
}
