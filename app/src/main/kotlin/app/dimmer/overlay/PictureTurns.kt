package app.dimmer.overlay

/**
 * Decides when a picture may be taken: after a blank cover appears, soon again if it showed no clear colour, but a few tries at most.
 * The first colour is checked once: the page may still have been opening, or changing its own theme.
 */
internal class PictureTurns {
    private var lastAt: Long? = null
    private var pause = RETRY_MILLIS
    private var triesLeft = 0
    private var refusedInARow = 0
    private var checked = false

    /** The long pause is for covers that come and go in one app. What was learned there says nothing about a [newApp]. */
    fun coverAppeared(newApp: Boolean = false) {
        if (newApp) pause = RETRY_MILLIS else if (pause == CHECK_MILLIS) pause = PAUSE_MILLIS
        triesLeft = MAX_TRIES
        refusedInARow = 0
        checked = false
    }

    /** The app is about to redraw itself in other colours, so a picture taken now would show the old ones. */
    fun coloursChange(now: Long) {
        coverAppeared()
        lastAt = now
        pause = RETRY_MILLIS
    }

    /** How long until the next picture. Null when none is wanted any more. */
    fun nextIn(now: Long): Long? {
        if (triesLeft == 0) return null
        return lastAt?.let { (it + pause - now).coerceAtLeast(0) } ?: 0
    }

    /** True if a picture must be taken now. Counts as taken. */
    fun take(now: Long): Boolean {
        if (nextIn(now) != 0L) return false
        triesLeft--
        lastAt = now
        pause = RETRY_MILLIS
        return true
    }

    /** The last picture showed every colour. */
    fun succeeded() {
        refusedInARow = 0
        pause = if (checked) PAUSE_MILLIS else CHECK_MILLIS
        triesLeft = if (checked) 0 else 1
        checked = true
    }

    /** There was a picture, but without a clear colour. */
    fun unclear() {
        refusedInARow = 0
    }

    /** Android gave no picture. That costs no try the first times, but a window can also refuse forever. */
    fun refused() {
        if (refusedInARow < FREE_REFUSALS) triesLeft++
        refusedInARow++
    }

    private companion object {
        const val MAX_TRIES = 4
        const val FREE_REFUSALS = 2
        const val RETRY_MILLIS = 1000L
        const val CHECK_MILLIS = 1500L
        const val PAUSE_MILLIS = 4000L
    }
}
