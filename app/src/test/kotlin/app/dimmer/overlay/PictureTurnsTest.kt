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

    @Test fun `once more to check the colours, then not again`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        assertFalse(turns.take(1400))
        assertTrue(turns.take(1500))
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

    @Test fun `it tries again soon after a failed picture, then more slowly, and gives up after ten`() {
        turns.coverAppeared()
        assertEquals(listOf(0L, 1000L, 2000L, 3000L) + (1..6).map { 3000L + it * 5000L }, (0L until 100_000L step 100).filter { turns.take(it) })
    }

    @Test fun `a check that shows nothing isn't repeated, and one that is refused is`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        turns.take(1500)
        turns.refused()
        assertTrue(turns.take(2500))
        turns.unclear()
        assertFalse(turns.take(100_000))
    }

    @Test fun `after a switch to dark the app gets time to redraw`() {
        turns.coloursChange(10_000)
        assertFalse(turns.take(10_900))
        assertTrue(turns.take(11_000))
    }

    @Test fun `two refusals in a row are free, and again after a picture`() {
        turns.coverAppeared()
        val taken = (0L until 100_000L step 1000).filter { now ->
            turns.take(now).also { if (it) { if (now == 2000L) turns.unclear() else turns.refused() } }
        }
        // Refused twice for free, one unclear, refused twice for free, then nine that count.
        assertEquals(14, taken.size)
    }

    @Test fun `it says when the next picture is due`() {
        assertEquals(null, turns.nextIn(0))
        turns.coverAppeared()
        assertEquals(0L, turns.nextIn(0))
        turns.take(0)
        assertEquals(700L, turns.nextIn(300))
        turns.succeeded()
        assertEquals(1200L, turns.nextIn(300))
        turns.coverAppeared()
        assertEquals(3700L, turns.nextIn(300))
    }

    @Test fun `another app gets its picture a second after the last one`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        turns.coverAppeared(newApp = true)
        assertFalse(turns.take(900))
        assertTrue(turns.take(1000))
    }

    @Test fun `a bar is looked at again after a while`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        turns.take(1500)
        turns.succeeded()
        turns.lookAgain(5400)
        assertFalse(turns.take(5400))
        turns.lookAgain(5500)
        assertTrue(turns.take(5500))
        turns.succeeded()
        assertFalse(turns.take(60_000))
    }

    @Test fun `a new page gets its picture at once, and a check soon after`() {
        turns.coverAppeared()
        turns.take(0)
        turns.succeeded()
        turns.pageChanged()
        assertFalse(turns.take(300))
        assertTrue(turns.take(400))
        turns.succeeded()
        assertFalse(turns.take(700))
        assertTrue(turns.take(800))
        turns.succeeded()
        assertFalse(turns.take(60_000))
    }

    @Test fun `ten quiet minutes on a page with a hidden button take few pictures`() {
        turns.coverAppeared()
        val taken = (0L until 600_000L step 100).count { now ->
            turns.lookAgain(now)
            turns.take(now).also { if (it) turns.succeeded() }
        }
        // Two at first, one after 4, 8, 16 and 32 seconds, then one in 64.
        assertTrue("$taken", taken in 10..16)
    }

    @Test fun `pages that take turns without end don't take pictures without end`() {
        turns.coverAppeared()
        val taken = (0L until 600_000L step 100).count { now ->
            if (now % 500 == 0L) turns.pageChanged()
            turns.take(now).also { if (it) turns.succeeded() }
        }
        assertTrue("$taken", taken in 180..200)
    }
}
