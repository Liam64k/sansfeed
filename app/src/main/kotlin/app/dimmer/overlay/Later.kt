package app.dimmer.overlay

import android.os.Handler
import android.os.Looper

/** Runs things later on the main thread. */
internal interface Later {
    fun run(delayMillis: Long, action: () -> Unit)
    fun cancel()
}

internal class HandlerLater : Later {
    private val handler = Handler(Looper.getMainLooper())
    override fun run(delayMillis: Long, action: () -> Unit) {
        handler.postDelayed(action, delayMillis)
    }
    override fun cancel() = handler.removeCallbacksAndMessages(null)
}
