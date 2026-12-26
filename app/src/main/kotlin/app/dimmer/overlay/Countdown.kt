package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.Target

/** A wait that started at [startedAt]. Times are milliseconds since boot, so clock changes don't matter. */
internal data class Countdown(val waitSeconds: Int, val startedAt: Long) {

    private fun millisLeft(now: Long): Long =
        (waitSeconds * 1000L - (now - startedAt)).coerceIn(0L, waitSeconds.coerceAtLeast(0) * 1000L)

    /** Rounded up, so it reaches 0 only when the wait is over. */
    fun secondsLeft(now: Long): Int = ((millisLeft(now) + 999) / 1000).toInt()

    fun isOver(now: Long): Boolean = millisLeft(now) == 0L

    /** How long until [secondsLeft] changes. 0 once the wait is over. */
    fun millisToNextChange(now: Long): Long {
        val left = millisLeft(now)
        return if (left == 0L) 0L else (left - 1) % 1000 + 1
    }
}

/**
 * Decides whether a pause carries on with an earlier countdown, so nobody waits twice.
 *
 * While the pause stays up it carries on for the same app and wait length, also when it moves from a
 * section to the whole app. After something else, such as a ringing call or Home, made it go away, it
 * carries on for [RESUME_MILLIS] and only for the same target, so waiting for one section never opens
 * another. Time away doesn't count towards the wait. Times are milliseconds since boot.
 */
internal class PauseTimer {
    /** [target] is what the pause was last shown for. */
    private class Run(val target: Target, val countdown: Countdown, val hiddenAt: Long? = null) {
        fun carriesOnFor(target: Target, now: Long): Boolean =
            if (hiddenAt == null) this.target.app == target.app
            else this.target == target && now - hiddenAt <= RESUME_MILLIS
    }

    private var run: Run? = null

    fun shown(request: Action.ShowPause, now: Long): Countdown {
        val earlier = run?.takeIf {
            it.countdown.waitSeconds == request.waitSeconds && it.carriesOnFor(request.target, now)
        }
        val countdown = when {
            earlier == null -> Countdown(request.waitSeconds, now)
            earlier.hiddenAt == null -> earlier.countdown
            else -> earlier.countdown.run { copy(startedAt = startedAt + (now - earlier.hiddenAt)) }
        }
        run = Run(request.target, countdown)
        return countdown
    }

    /** The pause went away without a choice. */
    fun interrupted(now: Long) {
        val current = run ?: return
        if (current.hiddenAt == null) run = Run(current.target, current.countdown, hiddenAt = now)
    }

    /** The user tapped Open or "Not now", so the next pause starts fresh. */
    fun chosen() {
        run = null
    }

    private companion object {
        const val RESUME_MILLIS = 60_000L
    }
}
