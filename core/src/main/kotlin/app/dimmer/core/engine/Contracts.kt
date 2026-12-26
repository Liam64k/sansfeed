package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import kotlinx.serialization.Serializable

/** Something the user can unlock for a while. */
@Serializable
sealed interface Target {
    val app: SocialApp

    @Serializable data class WholeApp(override val app: SocialApp) : Target

    /** Carrying on after the daily limit. Only valid on [epochDay]. */
    @Serializable data class PastLimit(override val app: SocialApp, val epochDay: Long) : Target

    @Serializable data class Part(val section: Section) : Target {
        override val app: SocialApp get() = section.app
    }
}

/** Why the pause screen is showing. */
enum class PauseReason { OPENING, SECTION, DAILY_LIMIT }

/** Everything the decision depends on. Times come from a clock that never jumps (elapsed time since boot). */
data class EngineInput(
    val app: SocialApp,
    /** Null when the user doesn't control this app, or has paused Dimmer. */
    val settings: AppSettings?,
    val detections: List<Detection>,
    /** When each unlock ends. */
    val unlocks: Map<Target, Long>,
    /** Includes the visit in progress. */
    val usedTodayMillis: Long,
    /** The local calendar day that [usedTodayMillis] belongs to. */
    val epochDay: Long,
    val nowMillis: Long,
)

/** [waiting] means the section is set to Wait and its pause was turned down, so the cover offers to open it. */
data class CoverArea(val section: Section, val region: Bounds, val waiting: Boolean = false)

/** The whole wanted state: whatever the action doesn't mention must be hidden. */
sealed interface Action {
    data object None : Action
    /** [fallback] is what to cover if going back doesn't leave the section. */
    data class GoBack(val section: Section, val fallback: Bounds? = null) : Action
    data class Cover(val areas: List<CoverArea>) : Action
    data class ShowPause(
        val target: Target,
        val reason: PauseReason,
        val waitSeconds: Int,
        val unlockMinutes: Int,
        /** Everything one finished countdown unlocks, so two pauses never follow each other. */
        val grants: Set<Target>,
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
