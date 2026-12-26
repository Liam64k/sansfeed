package app.dimmer.service

import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Durations use [elapsed], which never jumps. [wall] only says what date and time it is. */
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

/** The date and time where the user is. */
internal fun SessionClock.now(): ZonedDateTime = Instant.ofEpochMilli(wall()).atZone(zone())
