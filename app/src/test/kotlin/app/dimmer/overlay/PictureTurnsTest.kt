package app.dimmer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureTurnsTest {
    private val turns = PictureTurns()

    @Test fun `only when a cover appears, and at once`() {
        assertFalse(turns.take(0))
        turns.coverAppeared()
        assertTrue(turns.take(0))
    }

    @Test fun `not again once the colours are known`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        assertFalse(turns.take(100_000))
        turns.coverAppeared()
        assertTrue(turns.take(100_001))
    }

    @Test fun `covers that come and go don't cause pictures in quick succession`() {
        val taken = (0L until 12_000L step 100).count {
            turns.coverAppeared()
            turns.take(it).also { turns.succeeded() }
        }
        assertEquals(3, taken)
    }

    @Test fun `it gives up after three failed pictures`() {
        turns.coverAppeared()
        assertEquals(3, (0L until 100_000L step 100).count { turns.take(it) })
    }

    @Test fun `a cover that appears while a picture is being read gets its own`() {
        turns.coverAppeared()
        turns.take(0)
        turns.coverAppeared()
        turns.succeeded()
        assertFalse(turns.take(1000))
        assertTrue(turns.take(4000))
    }

    @Test fun `after a switch to dark the app gets time to redraw`() {
        turns.coloursChange(10_000)
        assertFalse(turns.take(10_000))
        assertTrue(turns.take(14_000))
    }
}
