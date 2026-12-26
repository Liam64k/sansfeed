package app.dimmer.service

import app.dimmer.core.model.SocialApp
import app.dimmer.data.UsageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId
import kotlin.math.abs

/**
 * Time spent in the app in front today: what is saved, plus what isn't saved yet, counted once.
 * Main thread only.
 */
internal class UsageMeter(
    private val store: UsageStore,
    private val saves: SaveQueue,
    private val scope: CoroutineScope,
    private val clock: SessionClock,
    /** False once an app was removed. Its time may have been deleted, and a late write would bring it back. */
    private val mayWrite: suspend (SocialApp) -> Boolean,
    /** Saved time has been read or has changed. */
    private val onLoaded: () -> Unit,
) {
    private class Day(val app: SocialApp, val epochDay: Long) {
        /** The last value read. Null when it has never been read: that is unknown, not zero. */
        var saved: Long? = null
        /** Whether [saved] has been checked, or tried in vain, since the app was opened. */
        var checked = false
        /** A read is waiting in the queue. It will see everything that was saved before it. */
        var loadQueued = false
        var unsaved = 0L
        var discarded = false
        var watching: Job? = null
    }

    /**
     * A running stretch. The wall time and time zone are taken at its start, so changing them in the middle can't move
     * it to another day.
     */
    private class Stretch(val startElapsed: Long, val startWall: Long, val zone: ZoneId)

    private class Piece(val endWall: Long, val duration: Long, val zone: ZoneId, val day: Day) {
        var tries = 0
    }

    private var day: Day? = null
    private var stretch: Stretch? = null
    /** Kept after leaving, so going back to an app still knows its time when storage can't be read. */
    private val today = mutableMapOf<SocialApp, Day>()
    private val lost = mutableListOf<Piece>()

    val counting: Boolean get() = stretch != null

    /** The day [usedToday] belongs to. */
    val epochDay: Long get() = day?.epochDay ?: clock.epochDay()

    /**
     * Null while saved time is being read. When that fails, it is what is known for sure: blocking a section doesn't
     * depend on the time used, so it mustn't wait for storage to work again.
     */
    fun usedToday(): Long? {
        val day = day?.takeIf { it.checked } ?: return null
        return (day.saved ?: 0L) + day.unsaved + (stretch?.let { clock.elapsed() - it.startElapsed } ?: 0L)
    }

    /** Counts from the start of the stretch, so other timers can't push it back. */
    fun millisUntilSave(): Long =
        stretch?.let { SAVE_EVERY_MILLIS - (clock.elapsed() - it.startElapsed) } ?: SAVE_EVERY_MILLIS

    fun open(app: SocialApp) {
        close()
        start(app)
    }

    fun close() {
        setCounting(false)
        day?.watching?.cancel()
        day = null
    }

    /** The app was removed. What isn't saved yet never will be, so it can't undo a "remove data". */
    fun discard(app: SocialApp) {
        if (day?.app == app) {
            stretch = null
            close()
        }
        today.remove(app)?.discarded = true
        lost.filter { it.day.app == app }.forEach { it.day.discarded = true }
        lost.removeAll { it.day.discarded }
    }

    fun setCounting(on: Boolean) {
        if (day == null || on == counting) return
        if (on) stretch = newStretch() else { save(); stretch = null }
    }

    /** Notices a new day, a changed clock or time zone and a full minute. Call before using [usedToday]. */
    fun sync() {
        val day = day ?: return
        stretch?.let {
            val passed = clock.elapsed() - it.startElapsed
            val clockChanged = abs(clock.wall() - it.startWall - passed) >= CLOCK_CHANGE_MILLIS || clock.zone() != it.zone
            if (passed >= SAVE_EVERY_MILLIS || clockChanged || day.epochDay != clock.epochDay()) save()
        }
        if (day.epochDay != clock.epochDay()) {
            day.watching?.cancel()
            start(day.app)
        }
    }

    private fun start(app: SocialApp) {
        val day = today[app]?.takeIf { it.epochDay == clock.epochDay() } ?: Day(app, clock.epochDay()).also { today[app] = it }
        this.day = day
        day.checked = false
        load(day)
        // Another part of Dimmer can clear saved time. The value itself may be older than our last save, so read again.
        day.watching = scope.launch {
            keepCollecting({ store.used(app, day.epochDay) }) { load(day) }
        }
    }

    private fun load(day: Day) {
        if (day.loadQueued) return
        day.loadQueued = true
        saves.add { loadNow(day) }
    }

    private suspend fun loadNow(day: Day) {
        day.loadQueued = false
        // They have left. Opening the app again reads it again.
        if (this.day !== day) return
        try {
            day.saved = store.usedMillis(day.app, day.epochDay)
        } catch (e: IOException) {
            scope.launch {
                delay(READ_AGAIN_MILLIS)
                if (this@UsageMeter.day === day) load(day)
            }
            throw e
        } finally {
            day.checked = true
            if (this.day === day) onLoaded()
        }
    }

    private fun newStretch() = Stretch(clock.elapsed(), clock.wall(), clock.zone())

    /** Ends the running stretch, saves it and starts the next one. */
    private fun save() {
        val day = day ?: return
        val done = stretch ?: return
        stretch = newStretch()
        val duration = clock.elapsed() - done.startElapsed
        val again = lost.toList()
        lost.clear()
        again.forEach(::record)
        if (duration > 0) {
            day.unsaved += duration
            record(Piece(done.startWall + duration, duration, done.zone, day))
        }
    }

    private fun record(piece: Piece) = saves.add {
        try {
            if (piece.day.discarded || !mayWrite(piece.day.app)) return@add
            store.add(piece.day.app, piece.endWall, piece.duration, piece.zone)
        } catch (e: Exception) {
            // Still counted for this visit after the last try, only no longer saved.
            if (++piece.tries < MOST_TRIES) lost += piece
            throw e
        }
        // If reading it back fails, this is right as well, unless the time from before was never known.
        piece.day.unsaved -= piece.duration
        piece.day.saved = (piece.day.saved ?: 0L) + piece.duration
        piece.day.saved = store.usedMillis(piece.day.app, piece.day.epochDay)
    }

    companion object {
        const val SAVE_EVERY_MILLIS = 60_000L
        private const val READ_AGAIN_MILLIS = 5_000L
        private const val MOST_TRIES = 10
        private const val CLOCK_CHANGE_MILLIS = 2_000L
    }
}
