package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.screen.Escape

/** Checks the daily limit first, then the opening wait, then sections to leave, wait for and cover. */
class DefaultDecisionEngine : DecisionEngine {

    override fun decide(input: EngineInput): Decision {
        val settings = input.settings ?: return Decision.NOTHING

        // For You is one tab of X's home feed. Waiting for it would only lead to a blocked feed.
        val homeBlocked = input.detections.any { it.section == Section.X_HOME } &&
            settings.modeOf(Section.X_HOME) == SectionMode.BLOCK
        val detections = input.detections.filterNot { homeBlocked && it.section == Section.X_FOR_YOU }

        val untilLimit = settings.dailyLimitMinutes?.let {
            it * MINUTE_MILLIS - input.usedTodayMillis.coerceAtLeast(0)
        }
        val limitReached = untilLimit != null && untilLimit <= 0
        val limitAt = untilLimit?.takeIf { it > 0 }?.let { input.nowMillis + it }

        val wholeApp = Target.WholeApp(input.app)
        val pastLimit = Target.PastLimit(input.app, input.epochDay)
        val pastLimitEnd = input.liveUnlockEnd(pastLimit)
        val openUntil = listOfNotNull(input.liveUnlockEnd(wholeApp), pastLimitEnd).maxOrNull()

        val blocked = detections.filter { settings.modeOf(it.section) == SectionMode.BLOCK }
        val leave = blocked.firstOrNull { it.escape == Escape.GO_BACK }
        val covers = blocked.filter { it.escape == Escape.COVER }.mapNotNull { found ->
            found.region?.takeUnless { it.isEmpty }?.let { CoverArea(found.section, it) }
        }
        val waiting = detections
            .filter { settings.modeOf(it.section) == SectionMode.WAIT }
            .map { Target.Part(it.section) }
        val locked = waiting.firstOrNull { input.liveUnlockEnd(it) == null }

        fun pause(target: Target, reason: PauseReason, grants: Set<Target>) =
            Action.ShowPause(target, reason, settings.waitSeconds, settings.unlockMinutes, grants)

        val action = when {
            limitReached && pastLimitEnd == null ->
                pause(pastLimit, PauseReason.DAILY_LIMIT, waiting.toSet() + pastLimit + wholeApp)
            settings.waitBeforeOpening && openUntil == null ->
                pause(wholeApp, PauseReason.OPENING, waiting.toSet() + wholeApp)
            leave != null -> Action.GoBack(leave.section, leave.region)
            locked != null -> pause(locked, PauseReason.SECTION, waiting.toSet())
            covers.isNotEmpty() -> Action.Cover(covers)
            else -> Action.None
        }

        val greyscale = when (settings.greyscale) {
            GreyscaleMode.OFF -> false
            GreyscaleMode.WHOLE_APP -> true
            // Turning grey while already leaving would only flash. Blocked videos can't be watched, also under a cover.
            GreyscaleMode.SHORT_VIDEOS -> action !is Action.GoBack &&
                detections.any { it.section.isShortVideo && settings.modeOf(it.section) != SectionMode.BLOCK }
        }

        val appPauseAt = when {
            limitReached -> pastLimitEnd
            settings.waitBeforeOpening -> openUntil
            else -> null
        }
        // While going back or paused, a section's unlock ending changes nothing: a pause grants them all anyway.
        val sectionPauseAt = if (action is Action.None || action is Action.Cover) {
            waiting.mapNotNull { input.liveUnlockEnd(it) }.minOrNull()
        } else {
            null
        }
        return Decision(action, greyscale, listOfNotNull(limitAt, appPauseAt, sectionPauseAt).minOrNull())
    }

    /** When the unlock for [target] ends, or null if there is none, it has ended, or its time can't be real. */
    private fun EngineInput.liveUnlockEnd(target: Target): Long? =
        unlocks[target]?.takeIf { it > nowMillis && it <= nowMillis + LONGEST_REAL_UNLOCK_MILLIS }

    private companion object {
        const val MINUTE_MILLIS = 60_000L

        /** Safety check: a wrong saved time, such as one from before a restart, must not keep an app open for long. */
        val LONGEST_REAL_UNLOCK_MILLIS = 2 * AppSettings.UNLOCK_MINUTES_CHOICES.max() * MINUTE_MILLIS
    }
}
