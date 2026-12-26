package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Covers and grey while calls, other windows and settings come and go. */
class SurroundingsTest {
    private val wholeAppGrey = AppSettings(greyscale = GreyscaleMode.WHOLE_APP)
    private val explore = blocked(Section.INSTAGRAM_EXPLORE)

    private fun covered(settings: AppSettings = explore, others: Map<SocialApp, AppSettings> = emptyMap()) =
        Harness(settings, others).start().apply {
            phone.sections = listOf(EXPLORE)
            open(); pass(2_000)
            assertTrue(cover.areas.isNotEmpty())
        }

    @Test fun `leaving takes the cover down at once`() {
        for (other in listOf(LAUNCHER, CHROME, YOUTUBE, DIALER)) {
            val h = covered()
            h.windows(app(other))
            assertTrue(other, h.cover.areas.isEmpty())
            h.pass(60_000)
            assertEquals(other, 2, h.cover.log.size)
        }
    }

    @Test fun `a call that opens over the app takes the cover down`() {
        val h = covered()
        h.windows(app(DIALER, layer = 2), app(INSTAGRAM))
        assertTrue(h.cover.areas.isEmpty())
        h.windows(app(DIALER)); h.pass(60_000)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `ringing takes the cover down and it returns afterwards`() {
        val h = covered()
        h.phone.ringing = true
        h.session.onClockOrCallChanged()
        assertTrue(h.cover.areas.isEmpty())
        h.pass(20_000)
        assertTrue(h.cover.areas.isEmpty())
        h.phone.ringing = false
        h.pass(1_500)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `ringing is noticed on phones that don't report it`() {
        val h = covered()
        h.phone.ringing = true
        h.session.onWindows() // The call's notification.
        assertTrue(h.cover.areas.isEmpty())
        val silent = covered()
        silent.phone.ringing = true
        silent.play(1_500)
        assertTrue(silent.cover.areas.isEmpty())
    }

    @Test fun `the screen going off removes the cover and grey`() {
        val h = covered(explore.copy(greyscale = GreyscaleMode.WHOLE_APP))
        assertTrue(h.grey.on)
        h.phone.usable = false
        h.session.onWindows()
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
        h.pass(60_000)
        h.phone.usable = true
        h.session.onWindows(); h.pass(500)
        assertTrue(h.cover.areas.isNotEmpty())
        assertTrue(h.grey.on)
    }

    @Test fun `the shade and turning the phone are not leaving`() {
        val h = Harness(wholeAppGrey).start()
        h.open()
        repeat(5) {
            h.session.onWindows(); h.pass(300)
            h.windows(shade(), app(INSTAGRAM)); h.pass(300)
            h.windows(shade()); h.pass(300)
            h.phone.windows = emptyList(); h.session.onScreenChanged(); h.pass(300)
            h.windows(app(INSTAGRAM, Bounds(0, 0, 2400, 1080))); h.pass(300)
            h.open(); h.pass(300)
        }
        assertEquals("Grey all along", listOf("recover", "on"), h.grey.log)
    }

    @Test fun `split screen is only grey while that half is used`() {
        val h = Harness(wholeAppGrey).start()
        h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false))
        assertTrue(h.grey.on)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
        assertFalse(h.grey.on)
    }

    @Test fun `a call screen over the app isn't grey`() {
        val h = Harness(wholeAppGrey).start()
        h.open(); h.pass(10_000)
        assertTrue(h.grey.on)
        h.phone.ringing = true
        h.windows(app(DIALER, layer = 2), app(INSTAGRAM, focused = false))
        assertFalse(h.grey.on)
        h.phone.ringing = false
        h.open(); h.pass(1_000)
        assertTrue(h.grey.on)
    }

    @Test fun `a call that rings as a banner leaves the app grey until something else is in front`() {
        val h = Harness(wholeAppGrey).start()
        h.open(); h.pass(10_000)
        val changes = h.grey.log.size
        h.phone.ringing = true
        h.session.onClockOrCallChanged(); h.pass(5_000)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(5_000)
        h.open(); h.pass(5_000)
        assertEquals(changes, h.grey.log.size)
        assertTrue(h.grey.on)
        h.windows(app(DIALER, layer = 2), app(INSTAGRAM, focused = false))
        assertFalse(h.grey.on)
    }

    @Test fun `while the phone rings, grey also ends beside another app and when nothing is known to be in front`() {
        val h = Harness(wholeAppGrey).start()
        h.open(); h.pass(5_000)
        h.phone.ringing = true
        h.session.onClockOrCallChanged()
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
        assertFalse(h.grey.on)

        val unclear = Harness(wholeAppGrey).start()
        unclear.open(); unclear.pass(5_000)
        unclear.phone.ringing = true
        unclear.windows(); unclear.pass(1_900)
        assertTrue("The phone may only be turning", unclear.grey.on)
        unclear.pass(200)
        assertFalse(unclear.grey.on)
    }

    @Test fun `changing a setting applies while covered, grey and next to Dimmer's own screen`() {
        val h = Harness(explore.copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.phone.sections = listOf(EXPLORE)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app("app.dimmer", BOTTOM_HALF, layer = 2)); h.pass(500)
        assertTrue(h.cover.areas.isNotEmpty())
        assertFalse("The other app keeps its colour", h.grey.on)
        h.change { AppSettings() }
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
    }

    @Test fun `removing the app ends everything`() {
        val h = covered(explore.copy(greyscale = GreyscaleMode.WHOLE_APP))
        h.settings.value = h.settings.value.copy(apps = emptyMap()); h.pass(0)
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
        assertEquals(Listening.NOTHING, h.phone.level)
        val reads = h.phone.reads.size
        h.play(5_000)
        assertEquals(reads, h.phone.reads.size)
        // Added again, it works again.
        h.settings.value = h.settings.value.copy(apps = mapOf(SocialApp.INSTAGRAM to explore)); h.pass(500)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `removing the app ends its grey even when Android lists no windows`() {
        val h = Harness(wholeAppGrey, mapOf(SocialApp.YOUTUBE to AppSettings())).start()
        h.open(); h.windows()
        assertTrue(h.grey.on)
        h.settings.value = h.settings.value.copy(apps = h.settings.value.apps - SocialApp.INSTAGRAM); h.pass(0)
        assertFalse(h.grey.on)
    }

    @Test fun `pausing Dimmer everywhere takes everything down`() {
        val h = covered(explore.copy(greyscale = GreyscaleMode.WHOLE_APP))
        h.settings.value = h.settings.value.copy(enabled = false); h.pass(0)
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
    }

    @Test fun `a cover stays off the keyboard and inside the window`() {
        val h = covered()
        assertEquals(EXPLORE.region, h.cover.areas.single().region)
        h.windows(app(INSTAGRAM), keyboard())
        assertEquals(1500, h.cover.areas.single().region.bottom)
        h.windows(shade(), app(INSTAGRAM, focused = false))
        assertTrue("Covers sit above the shade", h.cover.areas.isEmpty())
    }
}
