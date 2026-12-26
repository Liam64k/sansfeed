package app.dimmer.overlay

import app.dimmer.core.engine.Action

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
 * The countdown for [next], shown while [current] is up with [running]. A pause for the same app
 * and wait length carries on, even if it moves from a section to the whole app, so nobody waits
 * twice. Anything else starts fresh.
 */
internal fun countdownFor(
    next: Action.ShowPause,
    current: Action.ShowPause?,
    running: Countdown?,
    now: Long,
): Countdown = running?.takeIf {
    current != null && current.target.app == next.target.app && current.waitSeconds == next.waitSeconds
} ?: Countdown(next.waitSeconds, now)
