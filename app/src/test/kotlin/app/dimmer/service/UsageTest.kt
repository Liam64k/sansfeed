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
import java.time.ZoneId

/** Time counted, days, clocks, consent and restarts. */
class UsageTest {
    @Test fun `time is saved every minute and when leaving, and counted once`() {
        val h = Harness().start()
        h.open(); h.pass(150_000)
        assertEquals(120_000L, h.usage.on("2026-03-10"))
        h.open(LAUNCHER); h.pass(10_000)
        assertEquals(150_000L, h.usage.on("2026-03-10"))
        h.pass(600_000)
        assertEquals(150_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `slow storage doesn't change the total`() {
        val h = Harness().start()
        h.usage.slow = 700
        h.open(); h.pass(15 * MINUTE)
        h.open(LAUNCHER); h.pass(5_000)
        assertEquals(15 * MINUTE, h.usage.on("2026-03-10"))
    }

    @Test fun `failed saving keeps the time and saves it once, later`() {
        val h = Harness().start()
        h.open(); h.pass(8 * MINUTE)
        h.usage.failing = true
        h.pass(6 * MINUTE)
        assertEquals(8 * MINUTE, h.usage.on("2026-03-10"))
        h.usage.failing = false
        h.pass(2 * MINUTE)
        assertEquals(16 * MINUTE, h.usage.on("2026-03-10"))
        h.open(LAUNCHER); h.pass(10 * MINUTE)
        assertEquals(16 * MINUTE, h.usage.on("2026-03-10"))
    }

    @Test fun `time that couldn't be saved on leaving is saved with the next visit`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(20_000)
        h.open(LAUNCHER); h.pass(MINUTE)
        h.usage.failing = false
        h.open(); h.pass(5_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(25_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `saving that never works is given up`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(40 * MINUTE)
        h.usage.failing = false
        h.pass(2 * MINUTE)
        assertTrue("Only recent pieces are tried again", h.usage.on("2026-03-10") in 5 * MINUTE..13 * MINUTE)
    }

    @Test fun `while storage fails, the notification shade doesn't use up the tries`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(50_000)
        repeat(20) { h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(100); h.session.onClockOrCallChanged(); h.pass(100) }
        h.usage.failing = false
        h.open(); h.pass(10_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(60_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `removing the app throws away unsaved time, even when it is already waiting to be saved`() {
        val h = Harness().start()
        h.usage.slow = 2_000
        h.open(); h.pass(10_000)
        h.open(LAUNCHER) // Asks to save ten seconds.
        h.open(); h.pass(0)
        h.open(LAUNCHER); h.open(); h.pass(500)
        h.settings.value = h.settings.value.copy(apps = emptyMap()); h.pass(0)
        h.usage.saved.value = emptyList()
        h.pass(60_000)
        assertTrue("At most the write already under way", h.usage.adds.size <= 1)
        val h2 = Harness().start()
        h2.open(); h2.pass(30_000)
        h2.settings.value = h2.settings.value.copy(apps = emptyMap()); h2.pass(60_000)
        assertTrue(h2.usage.adds.isEmpty())
    }

    @Test fun `removing an app and adding it again at once doesn't bring back its unsaved time`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(70_000)
        val before = h.settings.value
        h.settings.value = before.copy(apps = emptyMap()); h.pass(0)
        h.settings.value = before; h.pass(0)
        h.usage.failing = false
        h.pass(5_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(5_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `removing one app leaves the unsaved time of the others`() {
        val h = Harness(others = mapOf(SocialApp.YOUTUBE to AppSettings())).start()
        h.usage.failing = true
        h.open(YOUTUBE); h.pass(20_000)
        h.open(); h.pass(20_000)
        h.settings.value = h.settings.value.copy(apps = h.settings.value.apps - SocialApp.INSTAGRAM); h.pass(0)
        h.usage.failing = false
        h.open(YOUTUBE); h.pass(5_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(25_000L, h.usage.on("2026-03-10", SocialApp.YOUTUBE))
        assertEquals(0L, h.usage.on("2026-03-10"))
    }

    @Test fun `queued time isn't written after the service stopped and the app was removed`() {
        val h = Harness().start()
        h.usage.slow = 2_000
        h.open(); h.pass(3_000)
        h.open(LAUNCHER); h.open(); h.pass(1_000)
        h.session.stop() // The first save is still under way, so the second one waits.
        h.settings.value = h.settings.value.copy(apps = emptyMap())
        h.pass(20_000)
        assertEquals(listOf(3_000L), h.usage.adds.flatten().map { it.durationMillis })
    }

    @Test fun `what couldn't be saved is tried again after the service stopped`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(20_000)
        h.session.stop(); h.pass(1_000)
        h.usage.failing = false
        h.pass(3 * MINUTE)
        assertEquals(20_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `a retry after all data was removed writes nothing, also when the app is back by then`() {
        val h = Harness().start()
        h.usage.failing = true
        h.open(); h.pass(20_000)
        h.session.stop(); h.pass(1_000)
        h.usage.clears++
        h.usage.failing = false
        h.pass(3 * MINUTE)
        assertTrue(h.usage.adds.isEmpty())
    }

    @Test fun `time is saved every minute while the phone rings`() {
        val h = Harness().start()
        h.open(); h.pass(55_000)
        h.phone.ringing = true
        h.session.onClockOrCallChanged(); h.pass(5_000)
        assertEquals(MINUTE, h.usage.on("2026-03-10"))
        h.pass(MINUTE)
        assertEquals(2 * MINUTE, h.usage.on("2026-03-10"))
    }

    @Test fun `a phone that rings while time should be saved isn't kept busy`() {
        val h = Harness().start()
        h.open(); h.pass(55_000)
        h.phone.ringing = true
        h.session.onClockOrCallChanged(); h.pass(5_000)
        val looks = h.phone.windowLooks
        h.pass(MINUTE)
        // One a second, to see when it stops ringing.
        assertTrue("${h.phone.windowLooks - looks}", h.phone.windowLooks - looks <= 65)
    }

    @Test fun `other timers don't push back the save`() {
        val h = Harness().start()
        h.open(); h.pass(59_000)
        h.session.onClockOrCallChanged(); h.pass(1_000)
        assertEquals(MINUTE, h.usage.on("2026-03-10"))
    }

    @Test fun `the shade, a dialog, the lock screen and picture in picture don't count`() {
        val h = Harness().start()
        h.open(); h.pass(10_000)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(20_000)
        h.open(); h.pass(5_000)
        h.windows(app("com.google.android.permissioncontroller")); h.pass(20_000)
        h.open(); h.pass(5_000)
        h.windows(app(LAUNCHER), app(INSTAGRAM, Bounds(0, 0, 300, 300), layer = 5, focused = false, pip = true)); h.pass(20_000)
        h.open(); h.pass(5_000)
        h.phone.usable = false; h.session.onWindows(); h.pass(600_000)
        assertEquals(25_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `both halves of a split screen are on screen, so the time counts`() {
        val h = Harness().start()
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)); h.pass(30_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(30_000L, h.usage.on("2026-03-10"))
    }

    @Test fun `the phone isn't kept busy while no time is counted`() {
        val covering = listOf(shade(), app("com.google.android.permissioncontroller", layer = 2))
        for (window in covering) {
            val h = Harness().start()
            h.open(); h.pass(90_000)
            h.windows(window, app(INSTAGRAM, focused = false)); h.pass(MINUTE)
            val looks = h.phone.windowLooks
            h.pass(10 * MINUTE)
            assertTrue("${h.phone.windowLooks - looks} looks in ten minutes", h.phone.windowLooks - looks <= 11)
        }
    }

    @Test fun `midnight splits the time and starts a new day`() {
        val h = Harness(startAt = "2026-03-10T23:59:30").start()
        h.open(); h.pass(50_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(30_000L, h.usage.on("2026-03-10"))
        assertEquals(20_000L, h.usage.on("2026-03-11"))
    }

    @Test fun `moving the clock adds nothing to the time used`() {
        for (jump in listOf(2 * 60 * MINUTE, -60 * MINUTE)) {
            val h = Harness().start()
            h.open(); h.pass(5_000)
            h.clock.wallOffset += jump
            h.session.onClockOrCallChanged(); h.pass(5_000)
            h.open(LAUNCHER); h.pass(0)
            assertEquals(10_000L, h.usage.on("2026-03-10"))
        }
    }

    @Test fun `moving the clock to another day keeps the old time on the old day, even if Android doesn't say so`() {
        val h = Harness().start()
        h.open(); h.pass(15 * MINUTE + 30_000)
        h.clock.wallOffset += 48 * 60 * MINUTE
        h.pass(31_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(15 * MINUTE + 61_000, h.usage.on("2026-03-10") + h.usage.on("2026-03-12"))
        assertTrue(h.usage.on("2026-03-12") <= 31_000)
    }

    @Test fun `time used before the time zone changed stays on its own day`() {
        val h = Harness(startAt = "2026-12-26T23:30", zone = ZoneId.of("America/Toronto")).start()
        h.open(); h.pass(45_000)
        h.clock.zoneNow = ZoneId.of("Europe/London")
        h.session.onClockOrCallChanged(); h.pass(10_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(45_000L, h.usage.on("2026-12-26"))
        assertEquals(10_000L, h.usage.on("2026-12-27"))
    }

    @Test fun `a time zone further west doesn't move today's time to yesterday`() {
        val h = Harness(startAt = "2026-12-27T00:30").start()
        h.open(); h.pass(45_000)
        h.clock.zoneNow = ZoneId.of("America/Toronto")
        h.open(LAUNCHER); h.pass(0)
        assertEquals(45_000L, h.usage.on("2026-12-27"))
        assertEquals(0L, h.usage.on("2026-12-26"))
    }

    @Test fun `time saved late still counts for the zone it was used in`() {
        val h = Harness(startAt = "2026-12-26T23:30", zone = ZoneId.of("America/Toronto")).start()
        h.usage.failing = true
        h.open(); h.pass(MINUTE)
        h.clock.zoneNow = ZoneId.of("Europe/London")
        h.usage.failing = false
        h.session.onClockOrCallChanged(); h.pass(10_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(MINUTE, h.usage.on("2026-12-26"))
        assertEquals(10_000L, h.usage.on("2026-12-27"))
    }

    @Test fun `after the zone changes, midnight is the one of the new zone`() {
        val h = Harness(startAt = "2026-12-26T23:59:30", zone = ZoneId.of("Europe/Paris")).start()
        h.open(); h.pass(10_000)
        h.clock.zoneNow = ZoneId.of("Europe/London") // 22:59:40, still the same day.
        h.session.onClockOrCallChanged(); h.pass(40_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(50_000L, h.usage.on("2026-12-26"))
        assertEquals(0L, h.usage.on("2026-12-27"))
    }

    @Test fun `quick switches between two apps count each one's own time`() {
        val h = Harness(others = mapOf(SocialApp.YOUTUBE to AppSettings())).start()
        repeat(100) {
            h.open(INSTAGRAM); h.pass(300)
            h.open(YOUTUBE); h.pass(200)
        }
        h.open(LAUNCHER); h.pass(0)
        assertEquals(30_000L, h.usage.on("2026-03-10"))
        assertEquals(20_000L, h.usage.on("2026-03-10", SocialApp.YOUTUBE))
    }

    @Test fun `nothing is looked at without consent`() {
        val h = Harness(blocked(Section.INSTAGRAM_REELS).copy(greyscale = GreyscaleMode.WHOLE_APP))
        h.settings.value = h.settings.value.copy(accessibilityConsent = false)
        h.phone.sections = listOf(REELS)
        h.start(); h.open(); h.play(10_000)
        assertEquals(0, h.phone.windowLooks)
        assertEquals(0, h.phone.reads.size)
        assertEquals(Listening.NOTHING, h.phone.level)
        assertFalse(h.grey.on)
        h.settings.value = h.settings.value.copy(accessibilityConsent = true); h.pass(0)
        assertTrue("Agreeing starts it without a restart", h.grey.on)
        h.settings.value = h.settings.value.copy(accessibilityConsent = false); h.pass(0)
        val looks = h.phone.windowLooks
        assertFalse(h.grey.on)
        h.play(10_000)
        assertEquals(looks, h.phone.windowLooks)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `apps that aren't controlled are never read, saved or listened to`() {
        val h = Harness(blocked(Section.INSTAGRAM_REELS)).start()
        h.open(YOUTUBE); h.play(10_000, packageName = YOUTUBE)
        assertEquals(0, h.phone.reads.size)
        assertTrue(h.usage.adds.isEmpty())
        assertEquals(Listening.WINDOWS, h.phone.level)
        h.open(INSTAGRAM)
        assertEquals(Listening.SCREEN, h.phone.level)
        h.open(LAUNCHER)
        assertEquals(Listening.WINDOWS, h.phone.level)
    }

    @Test fun `reads are never closer than 100 ms and slow down when nothing changes`() {
        val h = Harness(blocked(Section.INSTAGRAM_REELS)).start()
        h.open(); h.play(10_000, step = 10)
        assertTrue(h.phone.reads.zipWithNext { a, b -> b - a }.min() >= 100)
        assertTrue("${h.phone.reads.size}", h.phone.reads.size < 55)
    }

    @Test fun `killed and started again while grey and covered`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE).copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(10 * MINUTE)
        val dead = h.session
        h.grey.log.clear()
        h.restart()
        assertEquals("recover", h.grey.log.first())
        assertTrue(h.grey.on)
        h.pass(500)
        assertTrue(h.cover.areas.isNotEmpty())
        dead.stop()
    }

    @Test fun `stopping removes everything and still saves the last seconds`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE).copy(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(10_000)
        h.session.stop(); h.pass(0)
        assertTrue(h.cover.areas.isEmpty())
        assertFalse(h.grey.on)
        assertEquals(10_000L, h.usage.on("2026-03-10"))
        assertEquals(Listening.NOTHING, h.phone.level)
        assertEquals(listOf("left", "close"), h.captures.log.takeLast(2))
        val reads = h.phone.reads.size
        h.session.onContent(INSTAGRAM); h.session.onWindows(); h.pass(5_000)
        assertEquals(reads, h.phone.reads.size)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `greyscale for short videos follows the section and doesn't flash when the phone turns`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)).start()
        h.open(); h.pass(500)
        assertFalse(h.grey.on)
        h.show(REELS); h.pass(500)
        assertTrue(h.grey.on)
        val changes = h.grey.log.size
        h.windows(app(INSTAGRAM, Bounds(0, 0, 2400, 1080))); h.pass(500)
        assertEquals(changes, h.grey.log.size)
        h.show(); h.pass(500)
        assertFalse(h.grey.on)
    }

    @Test fun `the capture hook sees reads, leaving and nothing else, and makes reading quick`() {
        val h = Harness().start()
        h.captures.wantsScreen = true
        h.open(); h.play(2_000)
        assertTrue("${h.phone.reads}", h.phone.reads.size >= 8)
        h.open(LAUNCHER)
        assertEquals("left", h.captures.log.last())
        assertTrue("capture" in h.captures.log)
        h.open(); h.pass(500)
        assertEquals("capture", h.captures.log.last())
        h.windows(app("com.android.permissioncontroller", layer = 2), app(INSTAGRAM, focused = false))
        assertEquals("A dialog hides it", "left", h.captures.log.last())
    }
}
