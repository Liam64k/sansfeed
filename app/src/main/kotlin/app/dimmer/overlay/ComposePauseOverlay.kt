package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dimmer.core.engine.Action

/**
 * The full-screen pause. It takes itself down before it runs a callback, so [showing] is null by
 * then. onLeave runs a moment after the tap, once the app underneath can receive a Back press.
 */
class ComposePauseOverlay(
    private val service: AccessibilityService,
    private val theme: OverlayTheme = OverlayTheme(),
) : PauseOverlay {

    private data class Shown(
        val request: Action.ShowPause,
        val countdown: Countdown,
        val onUnlock: () -> Unit,
        val onLeave: () -> Unit,
    )

    private var shown by mutableStateOf<Shown?>(null)
    private var window: OverlayWindow? = null
    private var leaving = false
    private var finishing = false
    private val timer = PauseTimer()
    private val retry = WindowRetry()
    private val media = MediaPause(service)

    /** Also set in the second before a refused window is tried again, so that leaving the app still hides it. */
    override val showing: Action.ShowPause? get() = shown?.request

    override fun show(request: Action.ShowPause, onUnlock: () -> Unit, onLeave: () -> Unit) {
        // A choice stands if the same app is shown again before it is carried out.
        if (leaving && shown?.request?.target?.app != request.target.app) {
            leaving = false
            window?.takeFocusBack()
        }
        shown = Shown(
            request = request,
            countdown = timer.shown(request, SystemClock.elapsedRealtime()),
            onUnlock = onUnlock,
            onLeave = onLeave,
        )
        if (window == null && !retry.waiting) retry.open(::openWindow, refused = ::hide)
    }

    override fun hide() {
        if (leaving) timer.chosen() else timer.interrupted(SystemClock.elapsedRealtime())
        takeDown()
        // While a choice is carried out, finish() decides when the sound may come back.
        if (!finishing) media.stop()
    }

    private fun openWindow(): Boolean {
        val now = SystemClock.elapsedRealtime()
        // Time without a visible countdown doesn't count, which matters on the second try.
        shown = shown?.let { it.copy(countdown = timer.shown(it.request, now)) } ?: return true
        val opened = OverlayWindow(service, onBack = ::leave, onGone = ::hide) {
            shown?.let { PauseScreen(it.request, it.countdown, ::unlock, ::leave, theme.colors()) }
        }
        if (!opened.open(windowParams())) {
            timer.interrupted(now)
            return false
        }
        window = opened
        media.start()
        return true
    }

    private fun takeDown() {
        retry.cancel()
        shown = null
        leaving = false
        window?.close()
        window = null
    }

    private fun unlock() {
        val current = shown ?: return
        if (leaving) return
        if (current.countdown.isOver(SystemClock.elapsedRealtime())) finish(current.onUnlock, media::stop)
    }

    private fun leave() {
        if (shown == null || leaving) return
        leaving = true
        window?.giveUpFocus { shown?.let { finish(it.onLeave, media::stopSoon) } }
    }

    private fun finish(callback: () -> Unit, releaseMedia: () -> Unit) {
        timer.chosen()
        takeDown()
        finishing = true
        try {
            callback()
        } finally {
            finishing = false
            // The callback may have shown the next pause, which still needs the focus.
            if (shown == null) releaseMedia()
        }
    }

    private fun windowParams(): LayoutParams =
        OverlayWindow.params(flags = 0, format = PixelFormat.OPAQUE).apply {
            softInputMode = LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            // Leave the navigation buttons usable: this window would sit on top of them.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = WindowInsets.Type.tappableElement()
                fitInsetsSides = WindowInsets.Side.LEFT or WindowInsets.Side.RIGHT or WindowInsets.Side.BOTTOM
            }
        }
}
