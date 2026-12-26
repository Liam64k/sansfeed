package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import kotlinx.serialization.Serializable

/** Something the user can unlock for a while: a whole app, or one section of it. */
@Serializable
sealed interface Target {
    val app: SocialApp

    @Serializable data class WholeApp(override val app: SocialApp) : Target

    @Serializable data class Part(val section: Section) : Target {
        override val app: SocialApp get() = section.app
    }
}

/** Why the pause screen is showing. */
enum class PauseReason { OPENING, SECTION, DAILY_LIMIT }

/** Everything the decision depends on. Times are wall-clock milliseconds. */
data class EngineInput(
    val app: SocialApp,
    /** Null when the user doesn't control this app, or has paused Dimmer. */
    val settings: AppSettings?,
    val detections: List<Detection>,
    /** When each unlock ends. */
    val unlocks: Map<Target, Long>,
    val usedTodayMillis: Long,
    val nowMillis: Long,
)

sealed interface Action {
    data object None : Action
    data class GoBack(val section: Section) : Action
    data class Cover(val section: Section, val region: Bounds) : Action
    data class ShowPause(
        val target: Target,
        val reason: PauseReason,
        val waitSeconds: Int,
        val unlockMinutes: Int,
    ) : Action
}

data class Decision(
    val action: Action,
    val greyscale: Boolean,
    /** When to decide again even if the screen doesn't change, such as when an unlock ends. */
    val recheckAtMillis: Long? = null,
) {
    companion object { val NOTHING = Decision(Action.None, greyscale = false) }
}

/** Turns settings plus what's on screen into one action. Must stay free of side effects. */
fun interface DecisionEngine {
    fun decide(input: EngineInput): Decision
}
