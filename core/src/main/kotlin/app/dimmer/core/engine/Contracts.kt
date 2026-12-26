package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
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

data class CoverArea(val section: Section, val region: Bounds)

/** What to do about the page on screen. Whatever it doesn't mention must be hidden. */
sealed interface Action {
    data object None : Action
    /** [fallback] is what to cover if going back doesn't leave the section. */
    data class GoBack(val section: Section, val fallback: Bounds? = null) : Action
    /** [fallback] is what to cover if pressing [target] doesn't leave the section. */
    data class Tap(val section: Section, val target: TapTarget, val fallback: Bounds? = null) : Action
    data class Cover(val areas: List<CoverArea>) : Action
}

data class Decision(
    val action: Action,
    /** Buttons of the app to hide, whatever the action is. */
    val buttons: List<CoverArea> = emptyList(),
    val greyscale: Boolean = false,
) {
    companion object { val NOTHING = Decision(Action.None) }
}

/** Turns settings plus what's on screen into one decision. Must stay free of side effects. */
fun interface DecisionEngine {
    fun decide(input: EngineInput): Decision
}
