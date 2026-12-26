package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.PauseReason
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownTest {
    private val start = 5_000L
    private val countdown = Countdown(waitSeconds = 10, startedAt = start)

    @Test fun `starts at the full wait`() {
        assertEquals(10, countdown.secondsLeft(start))
        assertFalse(countdown.isOver(start))
    }

    @Test fun `each number shows for one second`() {
        assertEquals(10, countdown.secondsLeft(start + 999))
        assertEquals(9, countdown.secondsLeft(start + 1000))
        assertEquals(1, countdown.secondsLeft(start + 9_999))
    }

    @Test fun `is over only when the whole wait has passed`() {
        assertFalse(countdown.isOver(start + 9_999))
        assertTrue(countdown.isOver(start + 10_000))
        assertEquals(0, countdown.secondsLeft(start + 10_000))
        assertEquals(0, countdown.secondsLeft(start + 1_000_000))
    }

    @Test fun `waiting for the next change always lands on a new number`() {
        var now = start + 137
        val seen = mutableListOf(countdown.secondsLeft(now))
        while (!countdown.isOver(now)) {
            now += countdown.millisToNextChange(now)
            seen += countdown.secondsLeft(now)
        }
        assertEquals((10 downTo 0).toList(), seen)
        assertEquals(0L, countdown.millisToNextChange(now))
    }

    @Test fun `no wait is over at once`() {
        assertTrue(Countdown(0, start).isOver(start))
        assertEquals(0, Countdown(0, start).secondsLeft(start))
        assertTrue(Countdown(-3, start).isOver(start))
    }

    private fun pause(target: Target, wait: Int = 10) =
        Action.ShowPause(target, PauseReason.SECTION, wait, unlockMinutes = 30, grants = setOf(target))

    private val reels = pause(Target.Part(Section.INSTAGRAM_REELS))
    private val instagram = pause(Target.WholeApp(SocialApp.INSTAGRAM))

    @Test fun `carries on when the target changes within the same app`() {
        val next = countdownFor(instagram, current = reels, running = countdown, now = start + 4_000)
        assertEquals(6, next.secondsLeft(start + 4_000))
        val limit = pause(Target.PastLimit(SocialApp.INSTAGRAM, epochDay = 20_000))
        assertEquals(6, countdownFor(limit, instagram, countdown, start + 4_000).secondsLeft(start + 4_000))
    }

    @Test fun `carries on when the same pause is shown again`() =
        assertEquals(countdown, countdownFor(reels, reels, countdown, start + 4_000))

    @Test fun `starts fresh for a different app`() {
        val next = countdownFor(pause(Target.WholeApp(SocialApp.X)), instagram, countdown, start + 4_000)
        assertEquals(10, next.secondsLeft(start + 4_000))
    }

    @Test fun `starts fresh for a different wait length or when nothing is showing`() {
        val longer = pause(Target.Part(Section.INSTAGRAM_REELS), wait = 20)
        assertEquals(20, countdownFor(longer, reels, countdown, start + 4_000).secondsLeft(start + 4_000))
        assertEquals(10, countdownFor(reels, null, null, start + 4_000).secondsLeft(start + 4_000))
    }
}
