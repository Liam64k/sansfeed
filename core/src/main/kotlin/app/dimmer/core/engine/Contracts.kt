package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.TapTarget

/** Everything the decision depends on. */
data class EngineInput(
    val app: SocialApp,
    /** With the schedules that run now. Null when the user doesn't control this app, or has paused Dimmer. */
    val settings: AppSettings?,
    val detections: List<Detection>,
)

enum class CoverStyle {
    /** Empty, in the app's own background colour. */
    BLANK,
    /** Invisible. Only takes the touches, so that the button of a blocked page does nothing. */
    GUARD,
}

/**
 * [tiles] are black on a blank cover, so that a grid of pictures stays a grid. In screen pixels, like [region].
 * [behindBar] is to be blank as well, except for the bar in it, and must let every touch through.
 * [whole] is set while a row at the top of a feed stays free: the feed with that row, which may have to be covered at any moment.
 */
data class CoverArea(
    val section: Section,
    val region: Bounds,
    val style: CoverStyle = CoverStyle.BLANK,
    val tiles: List<Bounds> = emptyList(),
    val behindBar: BehindBar? = null,
    val whole: Bounds? = null,
)

/** What to do about the page on screen. Whatever it doesn't mention must be hidden. */
sealed interface Action {
    data object None : Action
    /** A page is never covered. [home] is the app's own Home button, when it is on screen. [region] is where the page is. */
    data class Leave(val section: Section, val home: TapTarget? = null, val region: Bounds? = null) : Action
    /**
     * [fallback] is what to cover if pressing [target] doesn't leave the section, together with [behindBar]. With something
     * floating over the page it is the largest area beside that, and [others] are the rest.
     */
    data class Tap(
        val section: Section, val target: TapTarget, val fallback: Bounds? = null, val behindBar: BehindBar? = null,
        val others: List<Bounds> = emptyList(),
    ) : Action
    data class Cover(val areas: List<CoverArea>) : Action
}

data class Decision(
    val action: Action,
    /** Buttons of the app to hide or guard, whatever the action is. */
    val buttons: List<CoverArea> = emptyList(),
    val greyscale: Boolean = false,
) {
    companion object { val NOTHING = Decision(Action.None) }
}

/** Turns settings plus what's on screen into one decision. Must stay free of side effects. */
fun interface DecisionEngine {
    fun decide(input: EngineInput): Decision
}
