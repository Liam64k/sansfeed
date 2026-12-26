package app.dimmer.service

import app.dimmer.core.engine.PauseReason
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pause screen, its buttons, and what happens when the user leaves or changes a setting meanwhile. */
class PauseTest {
    private val waitToOpen = AppSettings(waitBeforeOpening = true)
    private val waitForReels = waiting(Section.INSTAGRAM_REELS)
    private val instagram = Target.WholeApp(SocialApp.INSTAGRAM)
    private val reels = Target.Part(Section.INSTAGRAM_REELS)

    @Test fun `opening shows one pause, and Open lets the app through until the unlock ends`() {
        val h = Harness(waitToOpen).start()
        h.open()
        assertEquals(PauseReason.OPENING, h.pause.showing?.reason)
        h.pass(10_000); h.pause.tapOpen(); h.pass(0)
        assertNull(h.pause.showing)
        h.play(29 * MINUTE + 59_000, step = 1_000)
        assertNull(h.pause.showing)
        h.pass(1_000)
        assertNotNull("The unlock ended while still in the app", h.pause.showing)
        assertEquals(2, h.pause.shown)
    }

    @Test fun `a slow store doesn't bring the pause back after Open`() {
        val h = Harness(waitToOpen).start()
        h.unlocks.slow = 3_000
        h.open(); h.pass(10_000); h.pause.tapOpen()
        h.play(5_000)
        assertEquals(1, h.pause.shown)
        assertTrue(instagram in h.unlocks.unlocks.value)
    }

    @Test fun `leaving takes the pause down at once and makes its buttons useless`() {
        for (other in listOf(LAUNCHER, CHROME, YOUTUBE, DIALER)) {
            val h = Harness(waitToOpen).start()
            h.open()
            h.windows(app(other))
            assertNull(other, h.pause.showing)
            h.pause.lateTapOpen(); h.pause.lateTapNotNow(); h.pass(5_000)
            assertTrue(h.unlocks.unlocks.value.isEmpty())
            assertEquals(0, h.phone.homes)
            assertEquals(0, h.phone.backs)
        }
    }

    @Test fun `an old pause's buttons do nothing in a new visit to the same app`() {
        val h = Harness(waitToOpen).start()
        h.open()
        val old = h.pause
        val late = { old.lateTapNotNow() }
        h.open(YOUTUBE)
        late()
        assertEquals(0, h.phone.homes)
        h.open()
        assertNotNull(h.pause.showing)
    }

    @Test fun `the wait carries on after less than a minute away, without counting that time`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pass(4_000)
        h.open(LAUNCHER); h.pass(30_000)
        h.open()
        assertEquals(4_000, h.now() - h.pause.countdownStart)
        h.open(LAUNCHER); h.pass(61_000)
        h.open()
        assertEquals("Longer away starts a new one", h.now(), h.pause.countdownStart)
    }

    @Test fun `a call that opens under the pause while the pause has the focus`() {
        val h = Harness(waitToOpen).start()
        h.open()
        h.windows(app(DIALER, layer = 2), app(INSTAGRAM))
        assertNull(h.pause.showing)
        h.windows(app(DIALER)); h.pass(60_000)
        assertNull(h.pause.showing)
    }

    @Test fun `ringing takes the pause down and it returns afterwards`() {
        val h = Harness(waitToOpen).start()
        h.open()
        h.phone.call = CallState.RINGING
        h.session.onClockOrCallChanged()
        assertNull(h.pause.showing)
        h.phone.call = CallState.NONE
        h.pass(1_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `ringing is noticed on phones that don't report it`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pass(3_000)
        h.phone.call = CallState.RINGING
        h.pass(1_000)
        assertNull(h.pause.showing)
        val h2 = Harness(waitToOpen).start()
        h2.open(); h2.pass(100)
        h2.phone.call = CallState.RINGING
        h2.session.onWindows() // The call's notification.
        assertNull(h2.pause.showing)
    }

    @Test fun `Not now in an app that opened on the section covers it`() {
        val h = Harness(waitForReels).start()
        h.phone.sections = listOf(REELS)
        h.open(); h.pass(500)
        h.pause.tapNotNow(); h.play(5_000)
        assertEquals(0, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
    }

    @Test fun `a dialog of the app behind the pause doesn't end it`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.pass(500)
        h.phone.windowClass = null
        h.phone.sections = emptyList()
        h.windows(app(INSTAGRAM, layer = 2, id = 77)); h.play(5_000)
        assertNotNull(h.pause.showing)
        h.phone.windowClass = "MainActivity"
        h.phone.sections = listOf(REELS)
        h.open(); h.play(1_000)
        assertEquals(1, h.pause.shown)
    }

    @Test fun `a call inside an app is never hidden by a pause`() {
        val h = Harness(waitToOpen).start()
        h.phone.call = CallState.INTERNET_CALL
        h.open(); h.pass(5_000)
        assertNull(h.pause.showing)
        h.phone.call = CallState.NONE
        h.pass(1_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `the screen going off removes the pause`() {
        val h = Harness(waitToOpen.copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.open()
        h.phone.usable = false
        h.session.onWindows()
        assertNull(h.pause.showing)
        assertFalse(h.grey.on)
        h.pass(60_000)
        h.phone.usable = true
        h.session.onWindows(); h.pass(0)
        assertNotNull(h.pause.showing)
    }

    @Test fun `the pause taking the focus is not leaving, and neither are the shade and turning the phone`() {
        val h = Harness(waitToOpen).start()
        h.open()
        repeat(5) {
            h.session.onWindows(); h.pass(300)
            h.windows(shade(), app(INSTAGRAM)); h.pass(300)
            h.windows(shade()); h.pass(300)
            h.phone.windows = emptyList(); h.session.onScreenChanged(); h.pass(300)
            h.windows(app(INSTAGRAM, Bounds(0, 0, 2400, 1080))); h.pass(300)
            h.open(); h.pass(300)
        }
        assertEquals("One countdown all along", 1, h.pause.shown)
        assertNotNull(h.pause.showing)
    }

    @Test fun `no pause appears over an open notification shade`() {
        val h = Harness(waitToOpen).start()
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(5_000)
        assertNull(h.pause.showing)
        h.open()
        assertNotNull(h.pause.showing)
    }

    @Test fun `split screen is only grey while that half is used`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false))
        assertTrue(h.grey.on)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
        assertFalse(h.grey.on)
    }

    private val wholeAppGrey = AppSettings(greyscale = GreyscaleMode.WHOLE_APP)

    @Test fun `a call screen over the app isn't grey`() {
        val h = Harness(wholeAppGrey).start()
        h.open(); h.pass(10_000)
        assertTrue(h.grey.on)
        h.phone.call = CallState.RINGING
        h.windows(app(DIALER, layer = 2), app(INSTAGRAM, focused = false))
        assertFalse(h.grey.on)
        h.phone.call = CallState.NONE
        h.open(); h.pass(1_000)
        assertTrue(h.grey.on)
    }

    @Test fun `a call that rings as a banner leaves the app grey until something else is in front`() {
        val h = Harness(wholeAppGrey).start()
        h.open(); h.pass(10_000)
        val changes = h.grey.log.size
        h.phone.call = CallState.RINGING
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
        h.phone.call = CallState.RINGING
        h.session.onClockOrCallChanged()
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))
        assertFalse(h.grey.on)

        val unclear = Harness(wholeAppGrey).start()
        unclear.open(); unclear.pass(5_000)
        unclear.phone.call = CallState.RINGING
        unclear.windows(); unclear.pass(1_900)
        assertTrue("The phone may only be turning", unclear.grey.on)
        unclear.pass(200)
        assertFalse(unclear.grey.on)
    }

    @Test fun `split screen is only paused while that half is used`() {
        val h = Harness(waitToOpen).start()
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)); h.pass(5_000)
        assertNull(h.pause.showing)
        h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false))
        assertNotNull(h.pause.showing)
        h.session.onWindows(); h.pass(5_000)
        assertEquals(1, h.pause.shown)
    }

    @Test fun `Not now on the app goes to the home screen once`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pause.tapNotNow()
        assertEquals(1, h.phone.homes)
        h.play(500)
        assertNull("It must not flash up while the home screen opens", h.pause.showing)
        h.open(LAUNCHER); h.pass(10_000)
        assertEquals(1, h.phone.homes)
        assertNull(h.pause.showing)
    }

    @Test fun `if the home screen doesn't open the pause returns`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pause.tapNotNow(); h.pass(2_500)
        assertNotNull(h.pause.showing)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `leaving between the tap on Not now and its result does nothing in the next app`() {
        for (next in listOf(LAUNCHER, CHROME, YOUTUBE)) {
            val h = Harness(waitToOpen).start()
            h.open(); h.pause.startNotNow(); h.pass(50)
            h.open(next); h.pass(200)
            h.pause.finishNotNow(); h.pass(5_000)
            assertEquals(next, 0, h.phone.homes + h.phone.backs)
            assertNull(h.pause.showing)
        }
    }

    @Test fun `events between the tap on Not now and its result don't disturb it`() {
        val h = Harness(waiting(Section.INSTAGRAM_REELS)).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(1_000)
        assertNotNull(h.pause.showing)
        h.phone.onBack = { h.show() }
        h.pause.startNotNow(); h.session.onWindows(); h.play(300)
        assertNotNull(h.pause.showing)
        assertEquals(0, h.phone.backs)
        h.pause.finishNotNow(); h.play(5_000)
        assertEquals(1, h.phone.backs)
        assertFalse("lost back" in h.phone.log)
        assertNull(h.pause.showing)
    }

    @Test fun `Not now on a section goes back, without calling it blocked`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.show(REELS); h.pass(500)
        assertEquals(reels, h.pause.showing?.target)
        h.phone.onBack = { h.show() }
        h.pause.tapNotNow(); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(0, h.phone.homes)
        assertNull(h.pause.showing)
        assertTrue(h.notices.isEmpty())
    }

    @Test fun `Not now where Back doesn't work tries twice, then covers`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.show(REELS); h.pass(500)
        h.pause.tapNotNow(); h.play(30_000)
        assertEquals(2, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
        assertEquals(1, h.pause.shown)
    }

    @Test fun `Not now with no way out never traps the user`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.show(REELS_NO_REGION); h.pass(500)
        h.pause.tapNotNow(); h.play(5_000)
        assertEquals(2, h.phone.backs)
        assertNotNull("The wait still applies", h.pause.showing)
        h.pause.tapNotNow(); h.pass(100)
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `Not now that can't press Back brings the pause back`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.show(REELS); h.pass(500)
        h.phone.readable = false
        h.pause.tapNotNow(); h.play(10_000)
        h.phone.readable = true
        h.phone.windows = listOf(app(INSTAGRAM), keyboard())
        h.session.onWindows(); h.play(10_000)
        assertEquals(0, h.phone.backs)
        assertNotNull(h.pause.showing)
    }

    @Test fun `Not now on a feed that Back would close covers it`() {
        val feed = Detection(Section.TIKTOK_FEED, Escape.COVER, VIDEO)
        val h = Harness(others = mapOf(SocialApp.TIKTOK to waiting(Section.TIKTOK_FEED))).start()
        h.phone.sections = listOf(feed)
        h.open("com.zhiliaoapp.musically"); h.pass(500)
        h.pause.tapNotNow(); h.pass(2_000)
        assertEquals(0, h.phone.backs)
        assertEquals(listOf(VIDEO), h.cover.areas.map { it.region })
    }

    @Test fun `coming back to a section after Not now asks again`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.phone.onBack = { h.show() }
        h.show(REELS); h.pass(500)
        h.pause.tapNotNow(); h.play(1_200)
        h.show(REELS); h.play(500)
        assertNotNull(h.pause.showing)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `the detector losing the section behind the pause doesn't restart the countdown`() {
        val h = Harness(waitForReels).start()
        h.open(); h.pass(5_000)
        h.show(REELS); h.pass(500)
        repeat(5) {
            h.show(); h.play(800)
            h.show(REELS); h.play(300)
        }
        assertEquals(1, h.pause.shown)
        h.show(); h.pass(5_000)
        assertNull("Really gone", h.pause.showing)
    }

    @Test fun `a section pause turning into an app pause keeps one countdown`() {
        val h = Harness(waitForReels.copy(waitBeforeOpening = true)).start()
        h.open(); h.pause.tapOpen(); h.pass(0)
        h.play(29 * MINUTE + 55_000, step = 1_000)
        h.show(REELS); h.play(1_000)
        assertEquals(reels, h.pause.showing?.target)
        val started = h.pause.countdownStart
        h.play(6_000)
        assertEquals(instagram, h.pause.showing?.target)
        assertEquals(started, h.pause.countdownStart)
        assertEquals("Open grants what is on screen now", setOf(instagram, reels), h.pause.showing?.grants)
    }

    @Test fun `Open grants the newest set, not the one from when the pause appeared`() {
        val h = Harness(waitForReels.copy(waitBeforeOpening = true)).start()
        h.open()
        assertEquals(setOf(instagram), h.pause.showing?.grants)
        h.show(REELS); h.pass(1_000)
        h.pause.tapOpen(); h.play(5_000)
        assertEquals(setOf(instagram, reels), h.unlocks.unlocks.value.keys)
        assertNull("No second pause", h.pause.showing)
    }

    @Test fun `a grant never shortens a longer unlock`() {
        val h = Harness(waitForReels.copy(waitBeforeOpening = true, unlockMinutes = 5)).start()
        val later = h.clock.elapsed() + 50 * MINUTE
        h.unlocks.unlocks.value = mapOf(reels to later)
        h.phone.sections = listOf(REELS)
        h.open(); h.pass(1_000)
        assertTrue(reels in h.pause.showing!!.grants)
        h.pause.tapOpen(); h.pass(1_000)
        assertEquals(later, h.unlocks.unlocks.value[reels])
        assertTrue(instagram in h.unlocks.unlocks.value)
    }

    @Test fun `changing a setting applies while the pause is up`() {
        val h = Harness(waitToOpen).start()
        h.open()
        h.change { it.copy(waitSeconds = 30, unlockMinutes = 5) }
        assertEquals(30, h.pause.showing?.waitSeconds)
        h.change { it.copy(waitBeforeOpening = false) }
        assertNull(h.pause.showing)
    }

    @Test fun `changing a setting applies while covered, grey and next to Dimmer's own screen`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE).copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.phone.sections = listOf(EXPLORE)
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app("app.dimmer", BOTTOM_HALF, layer = 2)); h.pass(500)
        assertTrue(h.cover.areas.isNotEmpty())
        assertFalse("The other app keeps its colour", h.grey.on)
        h.change { it.copy(sections = mapOf(Section.INSTAGRAM_EXPLORE to SectionMode.ALLOW), greyscale = GreyscaleMode.OFF) }
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
        assertEquals(Listening.WINDOWS, h.phone.level)
    }

    @Test fun `a new window of the same app doesn't restart the wait or end the unlock`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pass(3_000)
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false)); h.pass(3_000)
        h.open(); h.pass(3_000)
        assertEquals(1, h.pause.shown)
        h.pause.tapOpen(); h.pass(0)
        h.windows(app(INSTAGRAM, layer = 2, id = 77)); h.pass(3_000)
        assertNull(h.pause.showing)
    }

    @Test fun `an unlock starts with the tap, however late it is saved`() {
        val h = Harness(waitToOpen).start()
        h.usage.slow = 5_000
        h.open(); h.pass(20_000)
        val tapped = h.clock.elapsed()
        h.windows(app(INSTAGRAM, id = 78)) // Any event may come between the tap and the save.
        h.pause.tapOpen(); h.pass(30_000)
        assertEquals(tapped + 30 * MINUTE, h.unlocks.unlocks.value[instagram])
    }

    @Test fun `an unlock that can't be saved still counts for now`() {
        val h = Harness(waitToOpen).start()
        h.unlocks.failing = true
        h.open(); h.pass(10_000); h.pause.tapOpen(); h.play(10_000)
        assertNull(h.pause.showing)
        h.pass(30 * MINUTE)
        assertNotNull(h.pause.showing)
    }

    @Test fun `removing the app while paused ends everything and writes nothing afterwards`() {
        val h = Harness(waitToOpen.copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.usage.slow = 1_000
        h.open(); h.pass(1_500); h.pause.tapOpen(); h.pass(0); h.pass(61_000)
        h.unlocks.log.clear(); h.unlocks.unlocks.value = emptyMap()
        h.settings.value = h.settings.value.copy(apps = emptyMap()); h.pass(0)
        assertNull(h.pause.showing)
        assertFalse(h.grey.on)
        assertEquals(Listening.NOTHING, h.phone.level)
        h.pause.lateTapOpen(); h.pass(5_000)
        assertTrue("The interface revokes, not the service", h.unlocks.log.isEmpty())
        assertTrue(h.unlocks.unlocks.value.isEmpty())
        // Added again, it asks again.
        h.settings.value = h.settings.value.copy(apps = mapOf(SocialApp.INSTAGRAM to waitToOpen)); h.pass(5_000)
        assertNotNull(h.pause.showing)
    }

    @Test fun `removing the app ends its pause even when Android lists no windows`() {
        val h = Harness(waitToOpen, mapOf(SocialApp.YOUTUBE to AppSettings())).start()
        h.open(); h.windows()
        assertNotNull(h.pause.showing)
        h.settings.value = h.settings.value.copy(apps = h.settings.value.apps - SocialApp.INSTAGRAM); h.pass(0)
        assertNull(h.pause.showing)
    }

    @Test fun `an unlock still waiting to be saved is dropped when the app is removed`() {
        val h = Harness(waitToOpen).start()
        h.open(); h.pass(10_000)
        h.usage.slow = 2_000
        h.pause.tapOpen(); h.pass(0)
        h.open(LAUNCHER); h.open(); h.pass(0)
        h.unlocks.unlocks.value = emptyMap(); h.unlocks.log.clear()
        h.settings.value = h.settings.value.copy(apps = emptyMap()); h.pass(20_000)
        assertTrue(h.unlocks.log.isEmpty())
    }

    @Test fun `pausing Dimmer everywhere takes everything down`() {
        val h = Harness(waitToOpen).start()
        h.open()
        h.settings.value = h.settings.value.copy(enabled = false); h.pass(0)
        assertNull(h.pause.showing)
        assertTrue("Unlocks aren't touched", h.unlocks.log.isEmpty())
    }

    @Test fun `a cover stays off the keyboard and inside the window`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(500)
        assertEquals(EXPLORE.region, h.cover.areas.single().region)
        h.windows(app(INSTAGRAM), keyboard())
        assertEquals(1500, h.cover.areas.single().region.bottom)
        h.windows(shade(), app(INSTAGRAM, focused = false))
        assertTrue("Covers sit above the shade", h.cover.areas.isEmpty())
    }

    @Test fun `a section unlock ending in the middle of a video pauses it`() {
        val h = Harness(waitForReels.copy(unlockMinutes = 5)).start()
        h.open(); h.pass(5_000); h.show(REELS); h.pass(500)
        h.pause.tapOpen(); h.pass(5 * MINUTE - 1_000)
        assertNull(h.pause.showing)
        h.pass(1_000)
        assertEquals(reels, h.pause.showing?.target)
    }
}
