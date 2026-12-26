package app.dimmer.overlay

import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section

/** Every word the overlays show or read out. */
internal object OverlayText {
    const val NOT_NOW = "Not now"

    fun name(target: Target): String = when (target) {
        is Target.WholeApp -> target.app.displayName
        is Target.Part -> target.section.displayName
    }

    fun open(minutes: Int): String = "Open for $minutes min"

    fun blocked(section: Section): String = "${section.displayName} is blocked"

    /** Read by TalkBack in place of the bare number. */
    fun countdown(secondsLeft: Int, name: String): String = when (secondsLeft) {
        0 -> "You can open $name"
        1 -> "1 second left"
        else -> "$secondsLeft seconds left"
    }
}
