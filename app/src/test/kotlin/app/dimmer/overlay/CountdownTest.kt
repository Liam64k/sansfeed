package app.dimmer.overlay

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
}
