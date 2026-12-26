package app.dimmer.overlay

/**
 * Tries once more, about a second later, when Android refuses a window. It can refuse one while the
 * service is still being connected, and then nothing else would bring the cover back.
 */
internal class WindowRetry(private val later: Later = HandlerLater()) {

    var waiting = false
        private set

    /** [open] says whether the window opened. [refused] runs if it was refused both times. */
    fun open(open: () -> Boolean, refused: () -> Unit) {
        cancel()
        if (open()) return
        waiting = true
        later.run(DELAY_MILLIS) {
            waiting = false
            if (!open()) refused()
        }
    }

    /** Call when the window is no longer wanted. */
    fun cancel() {
        waiting = false
        later.cancel()
    }

    private companion object {
        const val DELAY_MILLIS = 1000L
    }
}
