package app.dimmer.core.model

import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionMode.ALLOW
import app.dimmer.core.model.SectionMode.BLOCK
import app.dimmer.core.model.SocialApp.*
import app.dimmer.core.model.Weekday.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.random.Random

class SchedulesTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val newYork = ZoneId.of("America/New_York")
    private val berlin = ZoneId.of("Europe/Berlin")
    private val everyDay = Weekday.entries.toSet()
    private val normal = AppSettings()

    private fun time(hour: Int, minute: Int = 0) = hour * 60 + minute

    /** Monday 4 January 2027 is day 4. */
    private fun jan(day: Int, hour: Int, minute: Int = 0, second: Int = 0) =
        ZonedDateTime.of(2027, 1, day, hour, minute, second, 0, utc)

    private fun at(text: String, zone: ZoneId) = LocalDateTime.parse(text).atZone(zone)

    private fun reels(
        start: Int, end: Int, vararg days: Weekday = arrayOf(MONDAY), id: Int = 1, apps: Set<SocialApp>? = null,
        sections: Set<Section> = setOf(INSTAGRAM_REELS), greyscale: Boolean = false, enabled: Boolean = true,
    ) = Schedule(id, days.toSet(), start, end, apps, sections, greyscale, enabled)

    private fun effective(now: ZonedDateTime, vararg schedules: Schedule, app: SocialApp = INSTAGRAM, settings: AppSettings = normal) =
        Schedules.effective(schedules.toList(), app, settings, now)

    private fun Schedule.runsAt(now: ZonedDateTime) = Schedules.isRunning(this, now)
    private fun next(now: ZonedDateTime, vararg schedules: Schedule) = Schedules.nextChange(schedules.toList(), now)

    private val Effective.blockedUntil get() = blocked.mapValues { it.value.at }
    private val Effective.greyUntil get() = grey?.at

    // Days and times

    @Test fun `weekdays match the calendar`() {
        assertEquals(everyDay.map { it.name }, DayOfWeek.entries.map { Weekday.of(it).name })
        assertEquals(MONDAY, Weekday.of(jan(4, 0).dayOfWeek))
    }

    @Test fun `it runs from its start until just before its end, on its days only`() {
        val work = reels(time(9), time(17), MONDAY, WEDNESDAY)
        for (day in listOf(4, 6)) {
            assertFalse(work.runsAt(jan(day, 8, 59, 59)))
            assertTrue(work.runsAt(jan(day, 9)))
            assertTrue(work.runsAt(jan(day, 16, 59, 59)))
            assertFalse(work.runsAt(jan(day, 17)))
        }
        for (day in listOf(3, 5, 7, 8, 9)) assertFalse("day $day", work.runsAt(jan(day, 12)))
        assertFalse("no days chosen", reels(time(9), time(17), *emptyArray()).runsAt(jan(4, 12)))
    }

    @Test fun `overnight it belongs to the day it began`() {
        val night = reels(time(22), time(7), FRIDAY)
        assertFalse("Friday's own morning belongs to Thursday", night.runsAt(jan(8, 6)))
        assertFalse(night.runsAt(jan(8, 21, 59)))
        assertTrue(night.runsAt(jan(8, 22)))
        assertTrue(night.runsAt(jan(9, 0)))
        assertTrue(night.runsAt(jan(9, 6, 59, 59)))
        assertFalse(night.runsAt(jan(9, 7)))
        assertFalse("Saturday isn't chosen", night.runsAt(jan(9, 22)))
        assertEquals(mapOf(INSTAGRAM_REELS to jan(9, 7)), effective(jan(8, 23), night).blockedUntil)
        assertEquals(mapOf(INSTAGRAM_REELS to jan(9, 7)), effective(jan(9, 1), night).blockedUntil)
    }

    @Test fun `Sunday night runs into Monday morning`() {
        val night = reels(time(23), time(1), SUNDAY)
        assertTrue(night.runsAt(jan(4, 0, 30)))
        assertFalse(night.runsAt(jan(4, 23, 30)))
    }

    @Test fun `the same start and end means 24 hours`() {
        val day = reels(time(9), time(9))
        assertFalse(day.runsAt(jan(4, 8, 59)))
        assertTrue(day.runsAt(jan(4, 9)))
        assertTrue(day.runsAt(jan(5, 8, 59, 59)))
        assertFalse(day.runsAt(jan(5, 9)))
        assertEquals(jan(5, 9), effective(jan(4, 9), day).blockedUntil[INSTAGRAM_REELS])

        val always = reels(time(9), time(9), *Weekday.entries.toTypedArray())
        for (hour in 0 until 24 * 7) assertTrue("hour $hour", always.runsAt(jan(4, 0).plusHours(hour.toLong())))
    }

    @Test fun `midnight as start and as end`() {
        val morning = reels(0, time(6))
        assertFalse(morning.runsAt(jan(3, 23, 59, 59)))
        assertTrue(morning.runsAt(jan(4, 0)))
        val evening = reels(time(18), 0)
        assertTrue(evening.runsAt(jan(4, 23, 59, 59)))
        assertFalse(evening.runsAt(jan(5, 0)))
        assertEquals(jan(5, 0), effective(jan(4, 18), evening).blockedUntil[INSTAGRAM_REELS])
        val whole = reels(0, 0)
        assertFalse(whole.runsAt(jan(3, 23, 59, 59)))
        assertTrue(whole.runsAt(jan(4, 0)))
        assertTrue(whole.runsAt(jan(4, 23, 59, 59)))
        assertFalse(whole.runsAt(jan(5, 0)))
    }

    // What it does to the settings

    @Test fun `outside its time the settings are the normal ones`() {
        val settings = AppSettings(mapOf(INSTAGRAM_FEED to BLOCK), GreyscaleMode.SHORT_VIDEOS)
        assertEquals(Effective(settings), effective(jan(4, 8), reels(time(9), time(17), greyscale = true), settings = settings))
        assertEquals(Effective(settings), effective(jan(4, 8), settings = settings))
    }

    @Test fun `it adds blocks and grey and keeps everything else`() {
        val settings = AppSettings(mapOf(INSTAGRAM_FEED to BLOCK, INSTAGRAM_REELS to ALLOW), GreyscaleMode.SHORT_VIDEOS)
        val now = effective(jan(4, 12), reels(time(9), time(17), greyscale = true), settings = settings)
        assertEquals(AppSettings(mapOf(INSTAGRAM_FEED to BLOCK, INSTAGRAM_REELS to BLOCK), GreyscaleMode.WHOLE_APP), now.settings)
        assertEquals(mapOf(INSTAGRAM_REELS to jan(4, 17)), now.blockedUntil)
        assertEquals(jan(4, 17), now.greyUntil)
    }

    @Test fun `without greyscale it leaves the normal greyscale`() {
        for (mode in GreyscaleMode.entries) {
            val now = effective(jan(4, 12), reels(time(9), time(17)), settings = AppSettings(greyscale = mode))
            assertEquals(mode, now.settings.greyscale)
            assertNull(now.greyUntil)
        }
    }

    @Test fun `what is blocked or grey anyway has no end`() {
        val settings = AppSettings(mapOf(INSTAGRAM_REELS to BLOCK), GreyscaleMode.WHOLE_APP)
        val now = effective(jan(4, 12), reels(time(9), time(17), sections = setOf(INSTAGRAM_REELS, INSTAGRAM_FEED), greyscale = true), settings = settings)
        assertEquals(setOf(INSTAGRAM_FEED), now.blockedUntil.keys)
        assertNull(now.greyUntil)
        assertEquals(GreyscaleMode.WHOLE_APP, now.settings.greyscale)
    }

    @Test fun `suggested feeds and buttons can be scheduled too`() {
        val sections = setOf(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS_BUTTON)
        assertEquals(sections.associateWith { BLOCK }, effective(jan(4, 12), reels(time(9), time(17), sections = sections)).settings.sections)
    }

    @Test fun `an app only gets its own sections`() {
        val schedule = reels(time(9), time(17), sections = setOf(INSTAGRAM_REELS, YOUTUBE_SHORTS))
        assertEquals(mapOf(YOUTUBE_SHORTS to BLOCK), effective(jan(4, 12), schedule, app = YOUTUBE).settings.sections)
        assertEquals(Effective(normal), effective(jan(4, 12), schedule, app = REDDIT))
    }

    @Test fun `no app set means every app, otherwise only those chosen`() {
        fun grey(apps: Set<SocialApp>?, app: SocialApp) =
            effective(jan(4, 12), reels(time(9), time(17), apps = apps, greyscale = true), app = app).settings.greyscale == GreyscaleMode.WHOLE_APP
        for (app in SocialApp.entries) {
            assertTrue(app.name, grey(null, app))
            assertEquals(app.name, app == TIKTOK || app == X, grey(setOf(TIKTOK, X), app))
            assertFalse(app.name, grey(emptySet(), app))
        }
        val onlyYouTube = reels(time(9), time(17), apps = setOf(YOUTUBE))
        assertEquals("its sections don't widen its apps", Effective(normal), effective(jan(4, 12), onlyYouTube))
    }

    @Test fun `a disabled schedule does nothing and changes nothing`() {
        val off = reels(time(9), time(17), greyscale = true, enabled = false)
        assertFalse(off.runsAt(jan(4, 12)))
        assertEquals(Effective(normal), effective(jan(4, 12), off))
        assertNull(next(jan(4, 8), off))
        assertEquals(jan(4, 10), next(jan(4, 8), off, reels(time(10), time(11), id = 2)))
    }

    @Test fun `schedules running together add up and the last one to end counts`() {
        val long = reels(time(9), time(17), id = 1)
        val short = reels(time(10), time(12), id = 2, sections = setOf(INSTAGRAM_REELS, INSTAGRAM_EXPLORE), greyscale = true)
        val lateGrey = reels(time(11), time(13), id = 3, sections = emptySet(), greyscale = true)
        for (order in listOf(listOf(long, short, lateGrey), listOf(lateGrey, short, long))) {
            val now = effective(jan(4, 11), *order.toTypedArray())
            assertEquals(mapOf(INSTAGRAM_REELS to jan(4, 17), INSTAGRAM_EXPLORE to jan(4, 12)), now.blockedUntil)
            assertEquals(jan(4, 13), now.greyUntil)
            assertEquals(setOf(INSTAGRAM_REELS, INSTAGRAM_EXPLORE), now.settings.sections.keys)
        }
        assertEquals(setOf(INSTAGRAM_REELS), effective(jan(4, 12), long, short, lateGrey).blockedUntil.keys)
    }

    @Test fun `it ends when the last of those that follow each other does`() {
        val morning = reels(time(9), time(12), id = 1)
        val noon = reels(time(12), time(14), id = 2, sections = setOf(INSTAGRAM_REELS, INSTAGRAM_EXPLORE))
        val evening = reels(time(15), time(17), id = 3)
        for (order in listOf(listOf(morning, noon, evening), listOf(evening, noon, morning))) {
            val now = effective(jan(4, 10), *order.toTypedArray())
            assertEquals("not the one after a break", mapOf(INSTAGRAM_REELS to jan(4, 14)), now.blockedUntil)
        }
    }

    @Test fun `one that never stops has no end`() {
        val always = reels(time(9), time(9), *Weekday.entries.toTypedArray(), greyscale = true)
        val now = effective(jan(4, 10), always)
        assertEquals(mapOf(INSTAGRAM_REELS to Ending(null)), now.blocked)
        assertEquals(Ending(null), now.grey)
        assertTrue(now.settings.blocks(INSTAGRAM_REELS))
    }

    @Test fun `one that began yesterday runs beside today's`() {
        val night = reels(time(22), time(9), SUNDAY, id = 1)
        val early = reels(time(6), time(8), MONDAY, id = 2)
        assertEquals(jan(4, 9), effective(jan(4, 7), night, early).blockedUntil[INSTAGRAM_REELS])
    }

    // The next change

    @Test fun `the next change is the nearest start or end after now`() {
        val a = reels(time(9), time(17), id = 1)
        val b = reels(time(12), time(13), id = 2)
        assertEquals(jan(4, 9), next(jan(4, 8), a, b))
        assertEquals("a change happening now has happened", jan(4, 12), next(jan(4, 9), a, b))
        assertEquals(jan(4, 13), next(jan(4, 12, 30), b, a))
        assertEquals(jan(4, 17), next(jan(4, 13), a, b))
        assertEquals("tomorrow", jan(4, 9), next(jan(3, 17), a))
        assertEquals("one from yesterday ends", jan(5, 6), next(jan(5, 1), reels(time(22), time(6))))
    }

    @Test fun `without a schedule nearby there is no next change`() {
        assertNull(next(jan(4, 8)))
        assertNull(next(jan(5, 8), reels(time(9), time(17))))
        assertNull(next(jan(4, 8), reels(time(9), time(17), *emptyArray())))
    }

    // Daylight saving. Clocks go from 2:00 to 3:00 on 14 March 2027 in New York and on 28 March in Berlin,
    // and back an hour at 2:00 on 7 November in New York and at 3:00 on 31 October in Berlin.

    @Test fun `a start that is skipped moves on with the clock`() {
        for ((day, zone) in listOf("2027-03-14" to newYork, "2027-03-28" to berlin)) {
            val early = reels(time(2, 30), time(5), SUNDAY)
            assertFalse(early.runsAt(at("${day}T01:59:59", zone)))
            assertFalse(early.runsAt(at("${day}T03:29:59", zone)))
            assertTrue(early.runsAt(at("${day}T03:30", zone)))
            assertFalse(early.runsAt(at("${day}T05:00", zone)))
            assertEquals(at("${day}T03:30", zone), next(at("${day}T01:00", zone), early))
        }
    }

    @Test fun `an end that is skipped moves on with the clock`() {
        for ((day, eve, zone) in listOf(Triple("2027-03-14", "2027-03-13", newYork), Triple("2027-03-28", "2027-03-27", berlin))) {
            val night = reels(time(22), time(2, 30), SATURDAY)
            assertTrue(night.runsAt(at("${day}T01:59:59", zone)))
            assertTrue(night.runsAt(at("${day}T03:29:59", zone)))
            assertFalse(night.runsAt(at("${day}T03:30", zone)))
            assertEquals(at("${day}T03:30", zone), effective(at("${eve}T23:00", zone), night).blockedUntil[INSTAGRAM_REELS])
        }
    }

    @Test fun `one that would begin after its end on the short day doesn't run, and isn't a change`() {
        for ((day, zone) in listOf("2027-03-14" to newYork, "2027-03-28" to berlin)) {
            val skipped = reels(time(2, 30), time(3), SUNDAY)
            for (minute in 0L until 300) assertFalse(skipped.runsAt(at("${day}T00:00", zone).plusMinutes(minute)))
            assertNull(next(at("${day}T00:00", zone), skipped))
        }
    }

    @Test fun `a time that comes twice counts the first time only`() {
        for ((day, zone, hour) in listOf(Triple("2027-11-07", newYork, 1), Triple("2027-10-31", berlin, 2))) {
            val first = at("${day}T0$hour:00", zone).withEarlierOffsetAtOverlap()
            val second = first.withLaterOffsetAtOverlap()
            assertNotEquals(first.toInstant(), second.toInstant())

            val inside = reels(time(hour, 15), time(hour, 45), SUNDAY)
            assertTrue(inside.runsAt(first.plusMinutes(30)))
            assertFalse(inside.runsAt(second.plusMinutes(30)))

            // It goes on through the repeated hour, without a gap.
            val across = reels(time(hour, 30), time(hour + 2), SUNDAY)
            assertFalse(across.runsAt(first.plusMinutes(29)))
            for (minute in 30L until 180) assertTrue("minute $minute", across.runsAt(first.plusMinutes(minute)))
            assertFalse(across.runsAt(first.plusMinutes(180)))
            assertEquals(first.plusMinutes(180).toInstant(), next(second.plusMinutes(10), across)?.toInstant())

            val night = reels(time(22), time(hour, 30), SATURDAY)
            assertTrue(night.runsAt(first.plusMinutes(29)))
            assertFalse(night.runsAt(first.plusMinutes(30)))
            assertFalse("not again", night.runsAt(second.plusMinutes(10)))
        }
    }

    @Test fun `overnight and all day keep their clock times when the clock changes`() {
        val changes = listOf(
            Triple("2027-03-13", "2027-03-14", newYork), Triple("2027-11-06", "2027-11-07", newYork),
            Triple("2027-03-27", "2027-03-28", berlin), Triple("2027-10-30", "2027-10-31", berlin),
        )
        for ((saturday, sunday, zone) in changes) {
            for (schedule in listOf(reels(time(22), time(7), SATURDAY), reels(time(7), time(7), SATURDAY))) {
                val now = effective(at("${saturday}T22:00", zone), schedule)
                assertEquals(at("${sunday}T07:00", zone), now.blockedUntil[INSTAGRAM_REELS])
                assertTrue(schedule.runsAt(at("${sunday}T06:59:59", zone)))
                assertFalse(schedule.runsAt(at("${sunday}T07:00", zone)))
            }
            for (clock in listOf(0, time(1, 30), time(2, 30), time(9))) {
                val always = reels(clock, clock, *Weekday.entries.toTypedArray())
                val from = at("${saturday}T00:00", zone)
                for (step in 0L until 72 * 4) assertTrue("$zone $clock $step", always.runsAt(from.plusMinutes(step * 15)))
            }
        }
    }

    // Random schedules

    private fun Random.minute() = if (nextInt(4) == 0) time(nextInt(4), 30) else nextInt(Schedule.MINUTES_A_DAY)

    private fun Random.schedule(id: Int): Schedule {
        val start = minute()
        return Schedule(
            id, everyDay.filter { nextBoolean() }.toSet(), start, if (nextInt(5) == 0) start else minute(),
            if (nextBoolean()) null else SocialApp.entries.filter { nextBoolean() }.toSet(),
            SocialApp.entries.flatMap { it.sections }.filter { nextInt(3) == 0 }.toSet(), nextBoolean(), nextInt(5) != 0,
        )
    }

    private fun Random.schedules() = List(nextInt(5)) { schedule(it) }

    private fun Random.settings(app: SocialApp) = AppSettings(
        app.sections.filter { nextBoolean() }.associateWith { SectionMode.entries.random(this) }, GreyscaleMode.entries.random(this),
    )

    @Test fun `nothing changes before the next change, and nothing blocked is ever allowed`() {
        val seed = 20270314
        val random = Random(seed)
        // Days with a clock change, in Havana at midnight and on Lord Howe by half an hour, and an ordinary one.
        val days = listOf(
            at("2027-03-14T00:00", newYork), at("2027-11-07T00:00", newYork), at("2027-03-28T00:00", berlin), at("2027-10-31T00:00", berlin),
            at("2027-03-14T00:00", ZoneId.of("America/Havana")), at("2027-11-07T00:00", ZoneId.of("America/Havana")),
            at("2027-04-04T00:00", ZoneId.of("Australia/Lord_Howe")), at("2027-10-03T00:00", ZoneId.of("Australia/Lord_Howe")), jan(6, 0),
        )
        repeat(20_000) { case ->
            val schedules = random.schedules()
            val app = SocialApp.entries.random(random)
            val settings = random.settings(app)
            val now = days.random(random).plusSeconds(random.nextLong(-2 * 86_400L, 2 * 86_400L))
            val label = "seed=$seed case=$case now=$now $schedules"
            val answer = Schedules.effective(schedules, app, settings, now)

            val next = Schedules.nextChange(schedules, now)
            if (next != null) assertTrue(label, next.isAfter(now))
            // Without one the answer holds for a day.
            val holds = next ?: now.plusHours(23)
            val seconds = java.time.Duration.between(now, holds).seconds
            val moments = List(4) { now.plusSeconds(random.nextLong(seconds + 1)) }.filter { it.isBefore(holds) } + holds.minusNanos(1)
            for (moment in moments) assertEquals("$label at $moment", answer.settings, Schedules.effective(schedules, app, settings, moment).settings)

            for (section in SocialApp.entries.flatMap { it.sections }) {
                if (settings.blocks(section)) assertTrue(label, answer.settings.blocks(section))
                val added = answer.settings.blocks(section) && !settings.blocks(section)
                assertEquals(label, added, section in answer.blockedUntil)
                if (added) assertTrue(label, section.app == app && schedules.any { section in it.sections && it.covers(app) && it.runsAt(now) })
            }
            assertEquals(label, if (answer.grey != null) GreyscaleMode.WHOLE_APP else settings.greyscale, answer.settings.greyscale)
            for (end in (answer.blocked.values + answer.grey).mapNotNull { it?.at }) assertTrue(label, end.isAfter(now))
        }
    }

    /** Compares with the plain reading of a wall clock, where no clock change gets in the way. */
    @Test fun `every minute of a week agrees with the clock`() {
        val random = Random(4)
        repeat(60) {
            val schedule = random.schedule(1).copy(enabled = true)
            var change = Schedules.nextChange(listOf(schedule), jan(4, 0).minusMinutes(1))
            var before = schedule.runsAt(jan(4, 0).minusMinutes(1))
            for (minute in 0L until 7 * Schedule.MINUTES_A_DAY) {
                val now = jan(4, 0).plusMinutes(minute)
                val today = Weekday.of(now.dayOfWeek) in schedule.days
                val yesterday = Weekday.of(now.dayOfWeek.minus(1)) in schedule.days
                val clock = now.hour * 60 + now.minute
                val expected = if (schedule.start < schedule.end) today && clock >= schedule.start && clock < schedule.end
                else today && clock >= schedule.start || yesterday && clock < schedule.end
                val running = schedule.runsAt(now)
                assertEquals("$schedule at $now", expected, running)
                if (running != before) assertEquals("$schedule changed", now, change)
                before = running
                change = Schedules.nextChange(listOf(schedule), now)
            }
        }
    }
}
