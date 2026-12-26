package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.model.SocialApp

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
 * It carries on for the same app and wait length, also when the pause moves from a section to the
 * whole app, and for [RESUME_MILLIS] after something else, such as a ringing call, made it go away.
 * Time away doesn't count towards the wait. Times are milliseconds since boot.
 */
internal class PauseTimer {
    private class Run(val app: SocialApp, val countdown: Countdown, val hiddenAt: Long? = null)

    private var run: Run? = null

    fun shown(request: Action.ShowPause, now: Long): Countdown {
        val app = request.target.app
        val earlier = run?.takeIf {
            it.app == app && it.countdown.waitSeconds == request.waitSeconds &&
                (it.hiddenAt == null || now - it.hiddenAt <= RESUME_MILLIS)
        }
        val countdown = when {
            earlier == null -> Countdown(request.waitSeconds, now)
            earlier.hiddenAt == null -> earlier.countdown
            else -> earlier.countdown.run { copy(startedAt = startedAt + (now - earlier.hiddenAt)) }
        }
        run = Run(app, countdown)
        return countdown
    }

    /** The pause went away without a choice. */
    fun interrupted(now: Long) {
        val current = run ?: return
        if (current.hiddenAt == null) run = Run(current.app, current.countdown, hiddenAt = now)
    }

    /** The user tapped Open or "Not now", so the next pause starts fresh. */
    fun chosen() {
        run = null
    }

    private companion object {
        const val RESUME_MILLIS = 60_000L
    }
}
