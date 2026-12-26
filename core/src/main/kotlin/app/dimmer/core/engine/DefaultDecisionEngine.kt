package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionMode
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape

/** App-wide pauses come first, then blocked sections, then sections with a wait. */
class DefaultDecisionEngine : DecisionEngine {

    override fun decide(input: EngineInput): Decision {
        val settings = input.settings ?: return Decision.NOTHING
        val greyscale = when (settings.greyscale) {
            GreyscaleMode.OFF -> false
            GreyscaleMode.WHOLE_APP -> true
            GreyscaleMode.SHORT_VIDEOS -> input.detections.any { it.section.isShortVideo }
        }

        val untilLimit = settings.dailyLimitMinutes?.let {
            it * MINUTE_MILLIS - input.usedTodayMillis.coerceAtLeast(0)
        }
        val limitReached = untilLimit != null && untilLimit <= 0
        val limitAt = untilLimit?.takeIf { it > 0 }?.let { input.nowMillis + it }

        val app = Target.WholeApp(input.app)
        val appUnlockEnd = input.liveUnlockEnd(app)
        val appPause = when {
            limitReached -> PauseReason.DAILY_LIMIT
            settings.waitBeforeOpening -> PauseReason.OPENING
            else -> null
        }
        if (appPause != null && appUnlockEnd == null) {
            return Decision(settings.pause(app, appPause), greyscale, limitAt)
        }
        val appChangesAt = listOfNotNull(limitAt, appUnlockEnd.takeIf { appPause != null }).minOrNull()

        val blocked = input.detections.firstOrNull { settings.modeOf(it.section) == SectionMode.BLOCK }
        if (blocked != null) return Decision(blocked.leave(), greyscale, appChangesAt)

        val waiting = input.detections
            .filter { settings.modeOf(it.section) == SectionMode.WAIT }
            .map { Target.Part(it.section) }
        val locked = waiting.firstOrNull { input.liveUnlockEnd(it) == null }
        return Decision(
            action = locked?.let { settings.pause(it, PauseReason.SECTION) } ?: Action.None,
            greyscale = greyscale,
            recheckAtMillis = (waiting.mapNotNull { input.liveUnlockEnd(it) } + listOfNotNull(appChangesAt)).minOrNull(),
        )
    }

    private fun Detection.leave(): Action = when (escape) {
        Escape.GO_BACK -> Action.GoBack(section)
        Escape.COVER -> region?.takeUnless { it.isEmpty }?.let { Action.Cover(section, it) } ?: Action.None
    }

    private fun AppSettings.pause(target: Target, reason: PauseReason) =
        Action.ShowPause(target, reason, waitSeconds, unlockMinutes)

    /** When the unlock for [target] ends, or null if there is none, it has ended, or its time can't be real. */
    private fun EngineInput.liveUnlockEnd(target: Target): Long? =
        unlocks[target]?.takeIf { it > nowMillis && it <= nowMillis + LONGEST_REAL_UNLOCK_MILLIS }

    private companion object {
        const val MINUTE_MILLIS = 60_000L

        /**
         * An unlock ending later than this was saved before the clock was moved back, and would otherwise
         * last for hours or years. Twice the longest choice, so small clock corrections don't end an unlock.
         */
        val LONGEST_REAL_UNLOCK_MILLIS = 2 * AppSettings.UNLOCK_MINUTES_CHOICES.max() * MINUTE_MILLIS
    }
}
