package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dimmer's windows are open before something has to be covered, and never after the app was left. */
class PreparedWindowsTest {
    private fun opened(settings: AppSettings = blocked(Section.INSTAGRAM_FEED)) = Harness(settings).start().apply { open(); pass(3_000) }

    @Test fun `they are ready once for each visit, before anything is shown`() {
        val h = opened()
        assertEquals(listOf(true), h.cover.prepared)
        assertTrue(h.cover.ready)
        h.open(LAUNCHER); h.pass(3_000)
        h.open(); h.pass(3_000)
        assertEquals(2, h.cover.prepared.size)
    }

    @Test fun `a hidden button is reason enough, greyscale and other apps are not`() {
        assertTrue(opened(blocked(Section.INSTAGRAM_REELS_BUTTON)).cover.ready)
        assertFalse(opened(AppSettings(greyscale = GreyscaleMode.WHOLE_APP)).cover.ready)
        assertFalse(Harness(blocked(Section.INSTAGRAM_FEED)).start().apply { open(LAUNCHER); pass(3_000) }.cover.ready)
    }

    @Test fun `none stays when another app or the home screen comes to the front`() {
        for (next in listOf(LAUNCHER, "com.example.messages")) {
            val h = opened()
            h.open(next); h.pass(3_000)
            assertFalse(next, h.cover.ready)
        }
    }

    @Test fun `none stays when the phone is locked`() {
        val h = opened()
        h.phone.usable = false
        h.windows(); h.pass(3_000)
        assertFalse(h.cover.ready)
    }

    @Test fun `none stays when the service stops`() {
        val h = opened()
        h.session.stop()
        assertFalse(h.cover.ready)
    }
}
