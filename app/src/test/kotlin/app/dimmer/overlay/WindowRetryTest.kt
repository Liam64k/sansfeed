package app.dimmer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowRetryTest {
    private class FakeLater : WindowRetry.Later {
        var action: (() -> Unit)? = null
        var delay = 0L
        override fun run(delayMillis: Long, action: () -> Unit) {
            this.action = action
            delay = delayMillis
        }
        override fun cancel() { action = null }
        fun pass() = action.also { action = null }?.invoke()
    }

    private val later = FakeLater()
    private val retry = WindowRetry(later)
    private var tries = 0
    private var refusals = 0

    /** Android refuses the first [refuse] tries. */
    private fun open(refuse: Int) = retry.open(open = { ++tries > refuse }, refused = { refusals++ })

    @Test fun `a window that opens isn't tried again`() {
        open(refuse = 0)
        assertFalse(retry.waiting)
        assertEquals(null, later.action)
        assertEquals(1, tries)
    }

    @Test fun `a refused window opens on the second try a second later`() {
        open(refuse = 1)
        assertTrue(retry.waiting)
        assertEquals(1000L, later.delay)
        later.pass()
        assertFalse(retry.waiting)
        assertEquals(2, tries)
        assertEquals(0, refusals)
    }

    @Test fun `it gives up after the second refusal`() {
        open(refuse = 9)
        later.pass()
        later.pass()
        assertEquals(2, tries)
        assertEquals(1, refusals)
        assertFalse(retry.waiting)
    }

    @Test fun `a window hidden meanwhile stays hidden`() {
        open(refuse = 1)
        retry.cancel()
        later.pass()
        assertFalse(retry.waiting)
        assertEquals(1, tries)
        assertEquals(0, refusals)
    }
}
