package app.dimmer.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class DaySplitTest {
    private val london = ZoneId.of("Europe/London")
    private val hour = 3_600_000L

    private fun at(text: String, zone: ZoneId = london) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()
    private fun split(start: Long, end: Long, zone: ZoneId = london) =
        splitByDay(start, end, zone).map { LocalDate.ofEpochDay(it.epochDay).toString() to it.millis }

    @Test fun `use inside one day stays whole`() =
        assertEquals(listOf("2026-12-25" to hour), split(at("2026-12-25T10:00"), at("2026-12-25T11:00")))

    @Test fun `use across midnight is split`() = assertEquals(
        listOf("2026-12-25" to hour / 2, "2026-12-26" to hour),
        split(at("2026-12-25T23:30"), at("2026-12-26T01:00")),
    )

    @Test fun `ending exactly at midnight adds nothing to the next day`() =
        assertEquals(listOf("2026-12-25" to hour), split(at("2026-12-25T23:00"), at("2026-12-26T00:00")))

    @Test fun `starting exactly at midnight belongs to the new day`() =
        assertEquals(listOf("2026-12-26" to hour), split(at("2026-12-26T00:00"), at("2026-12-26T01:00")))

    @Test fun `end before or at start counts nothing`() {
        val t = at("2026-12-25T10:00")
        assertEquals(emptyList<Any>(), split(t, t - 1))
        assertEquals(emptyList<Any>(), split(t, t))
        assertEquals(emptyList<Any>(), split(Long.MAX_VALUE, Long.MIN_VALUE))
    }

    @Test fun `a stretch over a day long is a clock change and counts nothing`() {
        val t = at("2026-12-25T10:00")
        assertEquals(24 * hour, split(t, t + 24 * hour).sumOf { it.second })
        assertEquals(emptyList<Any>(), split(t, t + 24 * hour + 1))
        assertEquals(emptyList<Any>(), split(Long.MIN_VALUE, Long.MAX_VALUE))
    }

    @Test fun `the same moments fall on different days in different zones`() {
        val start = at("2026-12-25T23:30")
        val end = start + hour
        assertEquals(listOf("2026-12-25" to hour / 2, "2026-12-26" to hour / 2), split(start, end))
        assertEquals(listOf("2026-12-26" to hour), split(start, end, ZoneId.of("Asia/Tokyo")))
        assertEquals(listOf("2026-12-25" to hour), split(start, end, ZoneId.of("America/New_York")))
    }

    @Test fun `short and long daylight saving days count real time`() {
        // Clocks go forward at 01:00 on 29 March 2026, and back at 02:00 on 25 October 2026.
        assertEquals(listOf("2026-03-29" to hour), split(at("2026-03-29T00:30"), at("2026-03-29T02:30")))
        assertEquals(listOf("2026-10-25" to 4 * hour), split(at("2026-10-25T00:00"), at("2026-10-25T03:00")))
        assertEquals(
            listOf("2026-10-24" to hour, "2026-10-25" to 23 * hour),
            split(at("2026-10-24T23:00"), at("2026-10-24T23:00") + 24 * hour),
        )
    }

    @Test fun `a day that starts at one in the morning is handled`() {
        // Cairo skips from 00:00 to 01:00 on Friday 24 April 2026.
        val cairo = ZoneId.of("Africa/Cairo")
        assertEquals(
            listOf("2026-04-23" to hour, "2026-04-24" to hour),
            split(at("2026-04-23T23:00", cairo), at("2026-04-24T02:00", cairo), cairo),
        )
    }

    @Test fun `a day the zone skipped is not counted`() {
        // Samoa had no 30 December 2011.
        val apia = ZoneId.of("Pacific/Apia")
        assertEquals(
            listOf("2011-12-29" to hour, "2011-12-31" to hour),
            split(at("2011-12-29T23:00", apia), at("2011-12-31T01:00", apia), apia),
        )
    }
}
