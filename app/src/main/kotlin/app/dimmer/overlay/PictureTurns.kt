package app.dimmer.overlay

/**
 * Decides when a picture may be taken: after a blank cover appears, soon again if it showed no clear colour, then a few times more slowly:
 * a slow phone may still be opening the app, and a page that then stays still gives no other reason to look.
 * The first colour is checked once: the page may still have been opening, or changing its own theme.
 */
internal class PictureTurns {
    private var lastAt: Long? = null
    private var pause = RETRY_MILLIS
    private var triesLeft = 0
    private var refusedInARow = 0
    private var checked = false
    private var checkAfter = CHECK_MILLIS
    private var recheckAfter = RECHECK_MILLIS
    /** When the pictures of the last minute were taken. */
    private val taken = ArrayDeque<Long>()
    /** Pictures kept for a page that was never seen, although a minute has had its share. */
    private var kept = 0
    private var knownSince: Long? = null

    /** The long pause is for covers that come and go in one app. What was learned there says nothing about a [newApp]. */
    fun coverAppeared(newApp: Boolean = false) {
        if (newApp) pause = RETRY_MILLIS else if (pause == checkAfter) pause = PAUSE_MILLIS
        triesLeft = MAX_TRIES
        refusedInARow = 0
        checked = false
        checkAfter = CHECK_MILLIS
        recheckAfter = RECHECK_MILLIS
    }

    /** Until the first few pictures all came to nothing. */
    val areFirst: Boolean get() = triesLeft > SLOW_TRIES

    /** What was hidden before shows until the next picture, so that one can't wait. It may be too early, so the check follows soon. */
    fun pageChanged(isNew: Boolean = false) {
        kept = if (isNew) KEPT_FOR_NEW else 0
        // The app may draw the page later than that.
        recheckAfter = FIRST_RECHECK_MILLIS
        triesLeft = MAX_TRIES
        refusedInARow = 0
        checked = false
        checkAfter = SOON_MILLIS
        pause = minOf(pause, SOON_MILLIS)
    }

    /** All colours of this page are known, so it is only looked at if it stays open. */
    fun knownPage(now: Long) {
        knownSince = now
        kept = 0
        triesLeft = 0
        checked = true
        recheckAfter = RECHECK_MILLIS
    }

    /** The app is about to redraw itself in other colours, so a picture taken now would show the old ones. */
    fun coloursChange(now: Long) {
        coverAppeared()
        lastAt = now
        pause = RETRY_MILLIS
    }

    /** Looks at a bar once more after a while. Less and less often on the same page: each picture costs some battery. */
    fun lookAgain(now: Long) {
        val before = listOfNotNull(lastAt, knownSince).maxOrNull()
        if (triesLeft > 0 || before != null && now - before < recheckAfter) return
        pause = minOf(pause, recheckAfter)
        recheckAfter = minOf(recheckAfter * 2, RAREST_RECHECK_MILLIS)
        triesLeft = RECHECK_TRIES
        refusedInARow = 0
        checked = true
    }

    /** How long until the next picture. Null when none is wanted any more. */
    fun nextIn(now: Long): Long? {
        if (triesLeft == 0) return null
        while (taken.isNotEmpty() && now - taken.first() >= MINUTE) taken.removeFirst()
        // Pages can take turns without end.
        val last = lastAt ?: return 0
        val room = when {
            taken.size < MOST_IN_A_MINUTE -> now
            kept > 0 -> last + KEPT_PAUSE_MILLIS
            else -> taken.first() + MINUTE
        }
        return (maxOf(room, last + pause) - now).coerceAtLeast(0)
    }

    /** True if a picture must be taken now. Counts as taken. */
    fun take(now: Long): Boolean {
        if (nextIn(now) != 0L) return false
        triesLeft--
        if (kept > 0) kept--
        lastAt = now
        taken += now
        pause = if (!checked && triesLeft <= SLOW_TRIES) SLOW_MILLIS else RETRY_MILLIS
        return true
    }

    /** The last picture showed every colour. */
    fun succeeded() {
        refusedInARow = 0
        pause = if (checked) PAUSE_MILLIS else checkAfter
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
        const val SLOW_TRIES = 6
        const val MAX_TRIES = 4 + SLOW_TRIES
        const val FREE_REFUSALS = 2
        const val RETRY_MILLIS = 1000L
        const val SLOW_MILLIS = 5000L
        const val CHECK_MILLIS = 1500L
        const val PAUSE_MILLIS = 4000L
        /** Android refuses pictures that follow within a third of a second. */
        const val SOON_MILLIS = 400L
        const val FIRST_RECHECK_MILLIS = 1200L
        const val RECHECK_MILLIS = 4000L
        const val RAREST_RECHECK_MILLIS = 64_000L
        const val MINUTE = 60_000L
        const val MOST_IN_A_MINUTE = 20
        const val KEPT_FOR_NEW = 2
        const val KEPT_PAUSE_MILLIS = 2000L
        const val RECHECK_TRIES = 2
    }
}
