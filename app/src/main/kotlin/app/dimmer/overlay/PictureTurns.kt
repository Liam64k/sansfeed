package app.dimmer.overlay

/** Decides when a picture may be taken: after a blank cover appears, soon again if it showed no clear colour, but a few tries at most. */
internal class PictureTurns {
    private var lastAt: Long? = null
    private var pause = RETRY_MILLIS
    private var triesLeft = 0
    private var appearedSince = false

    fun coverAppeared() {
        triesLeft = MAX_TRIES
        appearedSince = true
    }

    /** The app is about to redraw itself in other colours, so a picture taken now would show the old ones. */
    fun coloursChange(now: Long) {
        coverAppeared()
        lastAt = now
        pause = RETRY_MILLIS
    }

    /** True if a picture must be taken now. Counts as taken. */
    fun take(now: Long): Boolean {
        val tooSoon = lastAt?.let { now - it < pause } ?: false
        if (triesLeft == 0 || tooSoon) return false
        triesLeft--
        lastAt = now
        pause = RETRY_MILLIS
        appearedSince = false
        return true
    }

    /** The last picture showed every colour. */
    fun succeeded() {
        pause = PAUSE_MILLIS
        if (!appearedSince) triesLeft = 0
    }

    private companion object {
        const val MAX_TRIES = 4
        const val RETRY_MILLIS = 1000L
        const val PAUSE_MILLIS = 4000L
    }
}
