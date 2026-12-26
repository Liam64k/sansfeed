package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.Stretch
import app.dimmer.data.UsageStore
import java.time.ZoneId
import kotlin.math.abs

/** Measures the time in the app in front, by section, and saves it once a minute and on leaving. Main thread only. */
internal class UsageMeter(
    private val store: UsageStore,
    private val saves: SaveQueue,
    private val clock: SessionClock,
    /** False once an app was removed. Its time may have been deleted, and a late write would bring it back. */
    private val mayWrite: suspend (SocialApp) -> Boolean,
) {
    /**
     * What is being counted. The wall time and time zone are taken at its start, so changing them in the middle can't
     * move it to another day.
     */
    private data class Now(val app: SocialApp, val section: Section?, val startElapsed: Long, val startWall: Long, val zone: ZoneId)

    private class Piece(val stretch: Stretch, val clears: Int) {
        var tries = 0
    }

    private var now: Now? = null
    private var unsaved = mutableListOf<Piece>()
    private var savedAt = clock.elapsed()
    /** Goes up with every [discard], so a save that is still waiting leaves out what was removed meanwhile. */
    private val discards = mutableMapOf<SocialApp, Int>()

    val counting: Boolean get() = now != null

    /** The section that is being counted, if any. */
    val section: Section? get() = now?.section

    fun millisUntilSave(): Long =
        if (now == null && unsaved.isEmpty()) SAVE_EVERY_MILLIS
        else (savedAt + SAVE_EVERY_MILLIS - clock.elapsed()).coerceAtLeast(0)

    /** From now on time counts for [section] of [app], or for the rest of it when that is null. */
    fun count(app: SocialApp, section: Section?) {
        val current = now
        if (current != null && current.app == app && current.section == section) return sync()
        if (current == null && unsaved.isEmpty()) savedAt = clock.elapsed()
        cut()
        now = Now(app, section, clock.elapsed(), clock.wall(), clock.zone())
    }

    /** Stops counting and saves. */
    fun stop() {
        // What couldn't be saved a moment ago waits, or this would use up its tries.
        if (now == null && (unsaved.isEmpty() || millisUntilSave() > 0)) return
        cut()
        now = null
        save()
    }

    /** Notices a changed clock or time zone and a full minute. */
    fun sync() {
        val current = now ?: return
        val passed = clock.elapsed() - current.startElapsed
        if (abs(clock.wall() - current.startWall - passed) >= CLOCK_CHANGE_MILLIS || clock.zone() != current.zone) cut()
        if (clock.elapsed() - savedAt >= SAVE_EVERY_MILLIS) {
            cut()
            save()
        }
    }

    /** The app was removed. What isn't saved yet never will be, so it can't undo a "remove data". */
    fun discard(app: SocialApp) {
        if (now?.app == app) now = null
        unsaved.removeAll { it.stretch.app == app }
        discards.merge(app, 1, Int::plus)
    }

    /** Ends the running stretch and starts the next one. */
    private fun cut() {
        val done = now ?: return
        val duration = clock.elapsed() - done.startElapsed
        now = done.copy(startElapsed = clock.elapsed(), startWall = clock.wall(), zone = clock.zone())
        if (duration <= 0) return
        unsaved += Piece(Stretch(done.app, done.section, done.startWall + duration, duration, done.zone), store.clears)
    }

    private fun save() {
        savedAt = clock.elapsed()
        val pieces = unsaved
        if (pieces.isEmpty()) return
        unsaved = mutableListOf()
        val before = discards.toMap()
        saves.add {
            fun wanted(app: SocialApp) = discards[app] == before[app]
            try {
                // A retry can come after all data was removed and the app was added again.
                val clears = store.clears
                store.add(pieces.filter { it.clears == clears }.map { it.stretch }) { store.clears == clears && wanted(it) && mayWrite(it) }
            } catch (e: Exception) {
                // Goes along with the next save, or by itself if the user has left.
                unsaved += pieces.filter { ++it.tries < MOST_TRIES && wanted(it.stretch.app) }
                saves.later(SAVE_EVERY_MILLIS) { if (now == null) stop() }
                throw e
            }
        }
    }

    companion object {
        const val SAVE_EVERY_MILLIS = 60_000L
        private const val MOST_TRIES = 10
        private const val CLOCK_CHANGE_MILLIS = 2_000L
    }
}
