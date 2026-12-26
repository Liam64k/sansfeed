package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** Schedules that begin and end while the app is open. 10 March 2026 is a Tuesday. */
class ScheduleTest {
    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute
    private fun schedule(start: Int, end: Int, vararg sections: Section, days: Set<Weekday> = Weekday.entries.toSet(), id: Int = 1) =
        Schedule(id, days, start, end, sections = sections.toSet())

    private fun Harness.with(vararg schedules: Schedule) = apply { start(); schedule(*schedules) }

    @Test fun `a cover comes and goes with the schedule, on a page where nothing moves`() {
        val h = Harness(startAt = "2026-03-10T11:50").with(schedule(at(12), at(12, 30), INSTAGRAM_EXPLORE))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(10 * MINUTE - 100)
        assertTrue(h.cover.log.isEmpty())
        h.pass(1_100)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
        h.pass(29 * MINUTE + 58_900)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
        h.pass(200)
        assertTrue(h.cover.areas.isEmpty())
        h.pass(60 * MINUTE)
        assertEquals(2, h.cover.log.size)
    }

    @Test fun `a section that is open when it begins is left, on a fresh read`() {
        val h = Harness(startAt = "2026-03-10T11:59").with(schedule(at(12), at(13), INSTAGRAM_REELS))
        h.open(); h.pass(6_000)
        h.phone.onBack = { h.show() }
        h.show(REELS); h.play(53_900)
        assertEquals(0, h.phone.backs)
        val reads = h.phone.reads.size
        h.play(1_500)
        assertEquals(1, h.phone.backs)
        assertTrue(h.phone.reads.size > reads)
        assertEquals(listOf(INSTAGRAM_REELS), h.notices)
    }

    @Test fun `following only and hidden buttons follow a schedule as well`() {
        val h = Harness(startAt = "2026-03-10T11:59").with(schedule(at(12), at(12, 5), INSTAGRAM_SUGGESTED, INSTAGRAM_REELS_BUTTON))
        h.phone.sections = listOf(SUGGESTED, REELS_BUTTON)
        h.phone.switchesWhenTapped(to = listOf(REELS_BUTTON))
        h.open(); h.pass(59_900)
        assertEquals(0, h.phone.tapsTried.size)
        h.pass(1_600)
        assertEquals(1, h.phone.taps)
        assertEquals(setOf(INSTAGRAM_REELS_BUTTON), h.cover.sections)
        h.pass(5 * MINUTE)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `grey comes and goes with the schedule`() {
        val h = Harness(startAt = "2026-03-10T11:59").with(schedule(at(12), at(12, 5)).copy(greyscale = true))
        h.open(); h.pass(59_900)
        assertFalse(h.grey.on)
        h.pass(1_100)
        assertTrue(h.grey.on)
        h.pass(5 * MINUTE)
        assertFalse(h.grey.on)
    }

    @Test fun `the end of a schedule leaves what is always blocked`() {
        val h = Harness(blocked(INSTAGRAM_EXPLORE), startAt = "2026-03-10T11:59")
            .with(schedule(at(11), at(12), INSTAGRAM_EXPLORE, INSTAGRAM_REELS_BUTTON))
        h.phone.sections = listOf(EXPLORE, REELS_BUTTON)
        h.open(); h.pass(30_000)
        assertEquals(setOf(INSTAGRAM_EXPLORE, INSTAGRAM_REELS_BUTTON), h.cover.sections)
        h.pass(MINUTE)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
        assertEquals(2, h.cover.log.size)
    }

    @Test fun `one that lasts into the next day isn't interrupted by midnight and belongs to the day it began`() {
        val h = Harness(startAt = "2026-03-10T23:55")
            .with(schedule(at(22), at(6), INSTAGRAM_EXPLORE, days = setOf(Weekday.TUESDAY)))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(1_000)
        repeat(10) { assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections); h.pass(MINUTE) }
        assertEquals(1, h.cover.log.size)
        h.pass(6 * 60 * MINUTE)
        assertTrue(h.cover.areas.isEmpty())
        h.pass(17 * 60 * MINUTE)
        assertTrue("Not on Wednesday evening", h.cover.areas.isEmpty())
    }

    @Test fun `one that begins at midnight begins on its own day`() {
        val h = Harness(startAt = "2026-03-10T23:59")
            .with(schedule(at(0), at(1), INSTAGRAM_EXPLORE, days = setOf(Weekday.WEDNESDAY)))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(59_900)
        assertTrue(h.cover.log.isEmpty())
        h.pass(1_100)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
    }

    @Test fun `changing the time zone or the clock starts and ends it`() {
        for (tells in listOf(true, false)) {
            val h = Harness(startAt = "2026-03-10T12:00").with(schedule(at(13), at(14), INSTAGRAM_EXPLORE))
            h.phone.sections = listOf(EXPLORE)
            h.open(); h.pass(20_000)
            // Android doesn't always say so. Then it takes a minute at most.
            fun changed() { if (tells) h.session.onClockOrCallChanged(); h.pass(if (tells) 500L else MINUTE + 1_000) }
            assertTrue(h.cover.log.isEmpty())
            h.clock.zoneNow = ZoneId.of("Europe/Paris"); changed()
            assertEquals("told: $tells", setOf(INSTAGRAM_EXPLORE), h.cover.sections)
            h.clock.zoneNow = ZoneId.of("Europe/London"); changed()
            assertTrue(h.cover.areas.isEmpty())
            h.clock.wallOffset += 60 * MINUTE; changed()
            assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
            h.clock.wallOffset += 60 * MINUTE; changed()
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `changing a schedule applies at once`() {
        val h = Harness(startAt = "2026-03-10T12:00").with()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(20_000)
        val now = schedule(at(11), at(13), INSTAGRAM_EXPLORE)
        h.schedule(now); h.pass(500)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
        h.schedule(now.copy(enabled = false))
        assertTrue(h.cover.areas.isEmpty())
        h.schedule(now); h.pass(500)
        h.schedule()
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `it only touches its own apps, and only adds`() {
        val other = schedule(at(11), at(13), INSTAGRAM_EXPLORE).copy(apps = setOf(SocialApp.YOUTUBE), greyscale = true)
        val h = Harness(AppSettings(greyscale = GreyscaleMode.OFF), startAt = "2026-03-10T12:00").with(other)
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(20_000)
        assertTrue(h.cover.log.isEmpty())
        assertFalse(h.grey.on)
    }

    @Test fun `it blocks an app that is opened while it runs, and nothing before it begins`() {
        val h = Harness(startAt = "2026-03-10T11:30").with(schedule(at(12), at(13), INSTAGRAM_EXPLORE))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(5_000); h.open(LAUNCHER)
        assertTrue(h.cover.log.isEmpty())
        h.pass(40 * MINUTE)
        h.open(); h.pass(300)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
    }

    @Test fun `it begins under the notification shade and shows once that is closed`() {
        val h = Harness(startAt = "2026-03-10T11:59").with(schedule(at(12), at(13), INSTAGRAM_EXPLORE))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(5_000)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(2 * MINUTE)
        assertTrue(h.cover.areas.isEmpty())
        h.open(); h.pass(500)
        assertEquals(setOf(INSTAGRAM_EXPLORE), h.cover.sections)
    }

    @Test fun `waiting for a schedule costs nothing, and waking up for it isn't repeated`() {
        val h = Harness(startAt = "2026-03-10T11:00")
            .with(schedule(at(12), at(12, 1), INSTAGRAM_EXPLORE), schedule(at(12), at(12, 1), INSTAGRAM_REELS, id = 2))
        h.open(); h.pass(MINUTE)
        val decisions = h.decisions
        h.pass(50 * MINUTE)
        assertTrue("${h.decisions - decisions}", h.decisions - decisions in 50..52)
        h.pass(8 * MINUTE)
        val before = h.decisions
        h.pass(3 * MINUTE) // It begins and ends.
        assertTrue("${h.decisions - before}", h.decisions - before <= 20)
    }

    @Test fun `with the app left nothing wakes up for a schedule`() {
        val h = Harness(startAt = "2026-03-10T11:59").with(schedule(at(12), at(13), INSTAGRAM_EXPLORE).copy(greyscale = true))
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(5_000); h.open(LAUNCHER); h.pass(1_000)
        val looks = h.phone.windowLooks
        h.pass(2 * 60 * MINUTE)
        assertEquals(looks, h.phone.windowLooks)
        assertFalse(h.grey.on)
        assertTrue(h.cover.log.isEmpty())
    }
}
