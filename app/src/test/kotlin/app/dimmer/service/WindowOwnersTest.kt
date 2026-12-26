package app.dimmer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowOwnersTest {
    private val background = ArrayDeque<() -> Unit>()
    private val later = mutableListOf<Pair<Long, () -> Unit>>()
    private var changes = 0
    private val owners = WindowOwners({ background += it }, { it() }, { millis, ask -> later += millis to ask }, { changes++ })

    @Test fun `a slow app is asked once at a time and never on the caller's thread`() {
        owners.onWindows(listOf(1))
        owners.ask(1) { INSTAGRAM }
        owners.ask(1) { INSTAGRAM }
        assertNull(owners[1])
        assertTrue(owners.mayStillBeNamed(1))
        assertEquals(1, background.size)
        background.removeFirst()()
        assertEquals(INSTAGRAM, owners[1])
        assertEquals(1, changes)
    }

    @Test fun `a window that gives no answer is asked three times, and then only now and then while it is open`() {
        owners.onWindows(listOf(1))
        repeat(5) {
            owners.ask(1) { if (it == 1) throw IllegalStateException("gone") else null }
            background.removeFirstOrNull()?.invoke()
        }
        assertEquals(3, changes)
        assertFalse(owners.mayStillBeNamed(1))
        val waits = List(6) {
            val (wait, again) = later.single()
            later.clear()
            again()
            // The caller asks at every occasion, but that counts only once.
            owners.ask(1) { null }
            background.removeFirst()()
            owners.ask(1) { null }
            assertTrue(background.isEmpty())
            wait
        }
        assertEquals(listOf(1_000L, 2_000L, 5_000L, 10_000L, 30_000L, 30_000L), waits)
        owners.onWindows(emptyList())
        val before = changes
        later.single().second()
        assertEquals("It has closed", before, changes)
        // An event can still name it.
        owners.learn(1, CHROME)
        assertEquals(CHROME, owners[1])
    }

    @Test fun `open windows keep their names however many have come and gone`() {
        owners.learn(1, INSTAGRAM)
        owners.onWindows(listOf(1))
        for (id in 2..200) owners.learn(id, CHROME)
        assertEquals(INSTAGRAM, owners[1])
    }

    @Test fun `a stopped reader can't be asked`() {
        val owners = WindowOwners({ throw java.util.concurrent.RejectedExecutionException() }, { it() }, { _, _ -> }, { changes++ })
        owners.ask(1) { INSTAGRAM }
        assertNull(owners[1])
        assertEquals(0, changes)
    }
}
