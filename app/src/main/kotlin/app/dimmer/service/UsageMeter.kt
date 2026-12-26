package app.dimmer.service

import app.dimmer.core.model.SocialApp
import app.dimmer.data.UsageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    /** Saved time has been read or has changed. */
    private val onLoaded: () -> Unit,
) {
    private class Day(val app: SocialApp, val epochDay: Long) {
        /** Null until read. */
        var saved: Long? = null
        var unsaved = 0L
        var discarded = false
        var watching: Job? = null
    }

    /** A running stretch. The wall time is taken at its start, so a clock change in the middle can't move it. */
    private class Stretch(val startElapsed: Long, val startWall: Long)

    private class Piece(val endWall: Long, val duration: Long, val day: Day) {
        var tries = 0
    }

    private var day: Day? = null
    private var stretch: Stretch? = null
    /** Days that may still have something waiting to be saved. */
    private val opened = mutableListOf<Day>()
    private val lost = mutableListOf<Piece>()

    val counting: Boolean get() = stretch != null

    /** The day [usedToday] belongs to. */
    val epochDay: Long get() = day?.epochDay ?: clock.epochDay()

    /** Null while saved time is still being read. */
    fun usedToday(): Long? {
        val day = day ?: return null
        val saved = day.saved ?: return null
        return saved + day.unsaved + (stretch?.let { clock.elapsed() - it.startElapsed } ?: 0L)
    }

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
        opened.forEach { if (it.app == app) it.discarded = true }
        if (day?.app == app) {
            stretch = null
            close()
        }
        lost.removeAll { it.day.discarded }
    }

    fun setCounting(on: Boolean) {
        if (day == null || on == counting) return
        if (on) stretch = Stretch(clock.elapsed(), clock.wall()) else { save(); stretch = null }
    }

    /** Notices a new day, a changed clock and a full minute. Call before using [usedToday]. */
    fun sync() {
        val day = day ?: return
        stretch?.let {
            val passed = clock.elapsed() - it.startElapsed
            val clockChanged = abs(clock.wall() - it.startWall - passed) >= CLOCK_CHANGE_MILLIS
            if (passed >= SAVE_EVERY_MILLIS || clockChanged || day.epochDay != clock.epochDay()) save()
        }
        if (day.epochDay != clock.epochDay()) {
            day.watching?.cancel()
            start(day.app)
        }
    }

    private fun start(app: SocialApp) {
        val day = Day(app, clock.epochDay())
        this.day = day
        opened.removeAll { it.unsaved == 0L }
        opened += day
        load(day)
        // Another part of Dimmer can clear saved time. The value itself may be older than our last save, so read again.
        day.watching = scope.launch {
            keepCollecting({ store.used(app, day.epochDay) }) { load(day) }
        }
    }

    private fun load(day: Day) = saves.add {
        try {
            day.saved = store.usedMillis(day.app, day.epochDay)
        } finally {
            // Blocking a section doesn't depend on time used, so carry on without it.
            if (day.saved == null) day.saved = 0L
            if (this.day === day) onLoaded()
        }
    }

    /** Ends the running stretch, saves it and starts the next one. */
    private fun save() {
        val day = day ?: return
        val done = stretch ?: return
        stretch = Stretch(clock.elapsed(), clock.wall())
        val duration = clock.elapsed() - done.startElapsed
        val again = lost.toList()
        lost.clear()
        again.forEach(::record)
        if (duration > 0) {
            day.unsaved += duration
            record(Piece(done.startWall + duration, duration, day))
        }
    }

    private fun record(piece: Piece) = saves.add {
        if (piece.day.discarded) return@add
        try {
            store.add(piece.day.app, piece.endWall, piece.duration)
        } catch (e: Exception) {
            // Still counted for this visit after the last try, only no longer saved.
            if (++piece.tries < MOST_TRIES) lost += piece
            throw e
        }
        val before = piece.day.saved ?: 0L
        piece.day.unsaved -= piece.duration
        // The larger one, in case saving quietly failed. Time is only ever cleared through the watched flow.
        piece.day.saved = before + piece.duration
        piece.day.saved = maxOf(before + piece.duration, store.usedMillis(piece.day.app, piece.day.epochDay))
    }

    companion object {
        const val SAVE_EVERY_MILLIS = 60_000L
        private const val MOST_TRIES = 10
        private const val CLOCK_CHANGE_MILLIS = 2_000L
    }
}
