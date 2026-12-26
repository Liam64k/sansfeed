package app.dimmer.service

import app.dimmer.core.engine.Target
import app.dimmer.core.model.SocialApp
import app.dimmer.data.UnlockStore

/**
 * What is unlocked now, including what the store hasn't confirmed yet. Without that, the pause would come straight
 * back after "Open". Main thread only.
 */
internal class OpenUnlocks(
    private val store: UnlockStore,
    private val saves: SaveQueue,
    private val clock: SessionClock,
    /** False once an app was removed. */
    private val mayWrite: suspend (SocialApp) -> Boolean,
) {
    private var saved: Map<Target, Long>? = null
    private val unsaved = mutableMapOf<Target, Long>()
    /** How often each app was removed, so an unlock from before can't return with "Undo". */
    private val removals = mutableMapOf<SocialApp, Int>()

    /** When each unlock ends. Null until the store has answered. */
    fun current(): Map<Target, Long>? {
        val saved = saved ?: return null
        unsaved.values.removeAll { it <= clock.elapsed() }
        return saved + unsaved.filter { (target, end) -> end > (saved[target] ?: 0L) }
    }

    fun onSaved(new: Map<Target, Long>) {
        saved = new
        unsaved.entries.removeAll { (target, end) -> new[target].let { it != null && it >= end - SAVED_WITHIN_MILLIS } }
    }

    /** Never shortens one that lasts longer. */
    fun unlock(app: SocialApp, targets: Set<Target>, duration: Long) {
        val end = clock.elapsed() + duration
        val open = current().orEmpty()
        val longer = targets.filterTo(mutableSetOf()) { (open[it] ?: 0L) < end }
        longer.forEach { unsaved[it] = end }
        val removalsBefore = removals[app]
        saves.add {
            // The unlock started with the tap, however long this waited. The app may have been removed since.
            val left = end - clock.elapsed()
            if (left > 0 && mayWrite(app) && removals[app] == removalsBefore) store.unlock(longer, left)
        }
    }

    /** The interface revokes what is saved. */
    fun discard(app: SocialApp) {
        unsaved.keys.removeAll { it.app == app }
        removals.merge(app, 1, Int::plus)
    }

    private companion object {
        /** Allows for the store's own rounding. */
        const val SAVED_WITHIN_MILLIS = 1_000L
    }
}
