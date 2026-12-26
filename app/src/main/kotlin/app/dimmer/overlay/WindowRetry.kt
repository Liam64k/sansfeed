package app.dimmer.overlay

import android.os.Handler
import android.os.Looper

/**
 * Tries once more, about a second later, when Android refuses a window. It can refuse one while the
 * service is still being connected, and then nothing else would bring the pause or cover back.
 */
internal class WindowRetry(private val later: Later = HandlerLater()) {

    interface Later {
        fun run(delayMillis: Long, action: () -> Unit)
        fun cancel()
    }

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

    private class HandlerLater : Later {
        private val handler = Handler(Looper.getMainLooper())
        override fun run(delayMillis: Long, action: () -> Unit) {
            handler.postDelayed(action, delayMillis)
        }
        override fun cancel() = handler.removeCallbacksAndMessages(null)
    }

    private companion object {
        const val DELAY_MILLIS = 1000L
    }
}
