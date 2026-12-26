package app.dimmer.service

import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId

/** Durations use [elapsed], which never jumps. [wall] only says which calendar day it is. */
internal interface SessionClock {
    /** Milliseconds since the phone started, sleep included. */
    fun elapsed(): Long
    fun wall(): Long
    fun zone(): ZoneId
}

internal object PhoneClock : SessionClock {
    override fun elapsed() = SystemClock.elapsedRealtime()
    override fun wall() = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

/** Today, as `LocalDate.toEpochDay`. */
internal fun SessionClock.epochDay(): Long = today().toEpochDay()

/** Days aren't always 24 hours long, so this asks the calendar. */
internal fun SessionClock.millisUntilTomorrow(): Long =
    (today().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli() - wall()).coerceAtLeast(1)

private fun SessionClock.today() = Instant.ofEpochMilli(wall()).atZone(zone()).toLocalDate()
