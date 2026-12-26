package app.dimmer.overlay

/** Decides when a picture may be taken: after a blank cover appears, a few tries at most, never in quick succession. */
internal class PictureTurns {
    private var lastAt: Long? = null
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
    }

    /** True if a picture must be taken now. Counts as taken. */
    fun take(now: Long): Boolean {
        val tooSoon = lastAt?.let { now - it < PAUSE_MILLIS } ?: false
        if (triesLeft == 0 || tooSoon) return false
        triesLeft--
        lastAt = now
        appearedSince = false
        return true
    }

    /** The last picture showed every colour. */
    fun succeeded() {
        if (!appearedSince) triesLeft = 0
    }

    private companion object {
        const val MAX_TRIES = 3
        const val PAUSE_MILLIS = 4000L
    }
}
