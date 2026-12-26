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
 * The full-screen pause. It stays up after a tap until [hide] is called, so the app underneath
 * doesn't flash into view while the caller is still leaving it.
 */
class ComposePauseOverlay(private val service: AccessibilityService) : PauseOverlay {

    private class Shown(val request: Action.ShowPause, val countdown: Countdown)

    private var shown by mutableStateOf<Shown?>(null)
    private var window: OverlayWindow? = null
    private var onUnlock: () -> Unit = {}
    private var onLeave: () -> Unit = {}
    private var lastChoiceAt = NEVER
    private val media = MediaPause(service)

    override val showing: Action.ShowPause? get() = shown?.request

    override fun show(request: Action.ShowPause, onUnlock: () -> Unit, onLeave: () -> Unit) {
        this.onUnlock = onUnlock
        this.onLeave = onLeave

        val current = shown
        if (current != null && current.request.target == request.target) {
            if (current.request != request) shown = Shown(request, current.countdown)
            return
        }

        shown = Shown(request, Countdown(request.waitSeconds, SystemClock.elapsedRealtime()))
        lastChoiceAt = NEVER
        if (window != null) return

        val window = OverlayWindow(service, onBack = ::leave, onGone = ::hide) {
            shown?.let {
                PauseScreen(
                    name = OverlayText.name(it.request.target),
                    unlockMinutes = it.request.unlockMinutes,
                    countdown = it.countdown,
                    onOpen = ::open,
                    onLeave = ::leave,
                )
            }
        }
        if (window.open(windowParams())) {
            this.window = window
            media.start()
        } else {
            hide()
        }
    }

    override fun hide() {
        media.stop()
        window?.close()
        window = null
        shown = null
        onUnlock = {}
        onLeave = {}
    }

    private fun open() {
        val over = shown?.countdown?.isOver(SystemClock.elapsedRealtime()) ?: return
        if (over) choose(onUnlock)
    }

    private fun leave() {
        if (shown != null) choose(onLeave)
    }

    /** A double tap must not press Back twice in the app underneath, but a later tap still works. */
    private fun choose(action: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (lastChoiceAt != NEVER && now - lastChoiceAt < REPEAT_GUARD_MILLIS) return
        lastChoiceAt = now
        action()
    }

    private fun windowParams(): LayoutParams =
        OverlayWindow.params(title = "Dimmer", flags = 0, format = PixelFormat.OPAQUE).apply {
            softInputMode = LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            // Leave the navigation buttons usable: this window would sit on top of them.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = WindowInsets.Type.tappableElement()
                fitInsetsSides = WindowInsets.Side.LEFT or WindowInsets.Side.RIGHT or WindowInsets.Side.BOTTOM
            }
        }

    private companion object {
        const val NEVER = -1L
        const val REPEAT_GUARD_MILLIS = 1000L
    }
}
