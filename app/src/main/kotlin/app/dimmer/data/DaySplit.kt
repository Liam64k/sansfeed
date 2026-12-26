package app.dimmer.data

import java.time.Instant
import java.time.ZoneId

/** Time used on one local calendar day. */
data class DayUse(val epochDay: Long, val millis: Long)

private const val LONGEST_STRETCH = 24 * 60 * 60 * 1000L

/**
 * Splits a stretch of use at each local midnight in [zone]. Counts real time, so daylight saving changes add or
 * remove nothing. Returns nothing if the end isn't after the start, or if the stretch is over 24 hours, because
 * both mean the clock was changed in between.
 */
fun splitByDay(startMillis: Long, endMillis: Long, zone: ZoneId): List<DayUse> {
    if (endMillis <= startMillis) return emptyList()
    val length = endMillis - startMillis
    if (length !in 1..LONGEST_STRETCH) return emptyList() // Also catches a difference too large for a Long.
    val days = mutableListOf<DayUse>()
    var from = startMillis
    while (from < endMillis) {
        val day = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
        val to = minOf(endMillis, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        days += DayUse(day.toEpochDay(), to - from)
        from = to
    }
    return days
}
