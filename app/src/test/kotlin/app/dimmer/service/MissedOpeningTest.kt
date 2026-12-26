package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android's list of windows can be empty for a moment, such as when it has just started the service again. */
class MissedOpeningTest {
    private val grey = AppSettings(greyscale = GreyscaleMode.WHOLE_APP)

    @Test fun `an app that was open before the start is noticed when the list is right at once`() {
        val h = Harness(grey)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.start(); h.pass(5_000)
        assertTrue(h.grey.on)
    }

    @Test fun `an app that was open before the start is noticed when the list is filled later, without any event`() {
        val h = Harness(grey)
        h.phone.windows = emptyList()
        h.start(); h.pass(100)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.pass(5_000)
        assertTrue(h.grey.on)
    }

    @Test fun `it is noticed when only its content still changes`() {
        val h = Harness(grey)
        h.phone.windows = emptyList()
        h.start(); h.pass(100)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.play(5_000)
        assertTrue(h.grey.on)
    }

    @Test fun `an opening is noticed when the list is filled over a quarter of a second after the event`() {
        val h = Harness(grey).start()
        h.windows(); h.pass(400)
        h.phone.windows = listOf(app(INSTAGRAM))
        h.pass(5_000)
        assertTrue(h.grey.on)
    }

    @Test fun `an opening is noticed late but surely when the event comes late`() {
        val h = Harness(grey).start()
        h.windows(); h.pass(20_000)
        h.open(); h.pass(500)
        assertTrue(h.grey.on)
    }

    private fun Harness.looksIn(millis: Long): Int {
        val before = phone.windowLooks
        pass(millis)
        return phone.windowLooks - before
    }

    @Test fun `a list that stays empty costs five looks after a start and after each event`() {
        val h = Harness(grey)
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
            val looks = h.looksIn(10_000)
            if (front == LAUNCHER) assertEquals(1, looks)
            // The first reads of an app that has just opened are over as well. A visit is checked once a minute.
            assertEquals(front, 0, h.looksIn(30_000))
        }
    }

    @Test fun `no looks with the screen off, or once nothing is controlled`() {
        val dark = Harness(grey)
        dark.phone.windows = emptyList()
        dark.start()
        assertEquals("the series has begun", 1, dark.looksIn(300))
        dark.phone.usable = false
        assertEquals(0, dark.looksIn(600_000))

        val free = Harness(grey)
        free.phone.windows = emptyList()
        free.start()
        assertEquals("the series has begun", 1, free.looksIn(300))
        free.settings.value = free.settings.value.copy(enabled = false)
        assertEquals(0, free.looksIn(600_000))
    }
}
