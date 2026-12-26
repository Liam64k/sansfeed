package app.dimmer.service

import app.dimmer.core.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Android's list of windows can be empty for a moment, such as when it has just started the service again. */
class MissedOpeningTest {
    private val pauseOnOpening = AppSettings(waitBeforeOpening = true)

    @Test fun `an app that was open before the start is noticed when the list is right at once`() {
        val h = Harness(pauseOnOpening)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.start(); h.pass(5_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `an app that was open before the start is noticed when the list is filled later, without any event`() {
        val h = Harness(pauseOnOpening)
        h.phone.windows = emptyList()
        h.start(); h.pass(100)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.pass(5_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `it is noticed when only its content still changes`() {
        val h = Harness(pauseOnOpening)
        h.phone.windows = emptyList()
        h.start(); h.pass(100)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.play(5_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `an opening is noticed when the list is filled over a quarter of a second after the event`() {
        val h = Harness(pauseOnOpening).start()
        h.windows(); h.pass(400)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.pass(5_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `an opening is noticed late but surely when the event comes late`() {
        val h = Harness(pauseOnOpening).start()
        h.windows(); h.pass(20_000)
        h.open(); h.pass(500)
        assertNotNull(h.pause.showing)
    }

    private fun Harness.looksIn(millis: Long): Int {
        val before = phone.windowLooks
        pass(millis)
        return phone.windowLooks - before
    }

    @Test fun `a list that stays empty costs five looks after a start and after each event`() {
        val h = Harness(pauseOnOpening)
        h.phone.windows = emptyList()
        h.start()
        assertEquals(5, h.looksIn(600_000))
        h.windows()
        assertEquals(5, h.looksIn(600_000))
        // A new event starts over instead of adding a second series.
        h.windows(); h.pass(1_000); h.windows()
        assertEquals(5, h.looksIn(600_000))
    }

    @Test fun `the looks stop once it is clear what is in front`() {
        for (front in listOf(LAUNCHER, INSTAGRAM)) {
            val h = Harness()
            h.phone.windows = emptyList()
            h.start(); h.pass(300)
            h.phone.windows = listOf(app(front))
            assertEquals(front, 1, h.looksIn(1_000))
            // Less than the minute after which a visit is checked anyway.
            assertEquals(front, 0, h.looksIn(30_000))
        }
    }

    @Test fun `no looks with the screen off, or once nothing is controlled`() {
        val dark = Harness(pauseOnOpening)
        dark.phone.windows = emptyList()
        dark.start()
        assertEquals("the series has begun", 1, dark.looksIn(300))
        dark.phone.usable = false
        assertEquals(0, dark.looksIn(600_000))

        val free = Harness(pauseOnOpening)
        free.phone.windows = emptyList()
        free.start()
        assertEquals("the series has begun", 1, free.looksIn(300))
        free.settings.value = free.settings.value.copy(enabled = false)
        assertEquals(0, free.looksIn(600_000))
    }
}
