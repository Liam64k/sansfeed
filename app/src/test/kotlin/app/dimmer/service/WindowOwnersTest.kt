package app.dimmer.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowOwnersTest {
    private val background = ArrayDeque<() -> Unit>()
    private var changes = 0
    private val owners = WindowOwners({ background += it }, { it() }, { changes++ })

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

    @Test fun `a window that gives no answer is asked three times at most`() {
        owners.onWindows(listOf(1))
        repeat(5) {
            owners.ask(1) { if (it == 1) throw IllegalStateException("gone") else null }
            background.removeFirstOrNull()?.invoke()
        }
        assertEquals(3, changes)
        assertFalse(owners.mayStillBeNamed(1))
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
        val owners = WindowOwners({ throw java.util.concurrent.RejectedExecutionException() }, { it() }, { changes++ })
        owners.ask(1) { INSTAGRAM }
        assertNull(owners[1])
        assertEquals(0, changes)
    }
}
