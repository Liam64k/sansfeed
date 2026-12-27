package app.dimmer.service

import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HangTest {
    @Test fun `steps without the clock moving end, and with it they don't`() {
        var now = 0L
        val hang = Hang { now }
        repeat(3 * Hang.MOST_STEPS) { now = it / 1_000L; hang.step() }
        now++
        val error = assertThrows(AssertionError::class.java) { while (true) hang.step() }
        assertTrue(error.message, error.message!!.lines().size == 21 && "HangTest" !in error.message!!.lines()[0])
    }

    @Test fun `a session that looks at its clock for ever fails the test`() {
        val h = Harness().start()
        h.phone.duringRead = { while (true) h.clock.elapsed() }
        assertThrows(AssertionError::class.java) { h.open(); h.pass(5_000) }
    }
}
