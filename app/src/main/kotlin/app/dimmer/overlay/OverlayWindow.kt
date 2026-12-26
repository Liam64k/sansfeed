package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.dimmer.core.screen.Bounds

/**
 * One Compose window over other apps. It is used once: [open], then [close].
 *
 * A window that isn't part of an activity has none of the owners Compose looks for, so it
 * brings its own and ends them in [close].
 *
 * [onGone] runs if the system takes the window away before [close] is called.
 */
internal class OverlayWindow(
    private val service: AccessibilityService,
    private val onBack: (() -> Unit)? = null,
    private val onGone: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    private val windowManager: WindowManager? = attempt("Window manager") { service.getSystemService(WindowManager::class.java) }
    private val owners = Owners()
    private val handler = Handler(Looper.getMainLooper())
    private var backCallback: Any? = null
    private var params: LayoutParams? = null
    private var afterFocus: (() -> Unit)? = null
    private var opened = false
    private var closed = false

    val isOpen: Boolean get() = opened && !closed

    private val composeView = ComposeView(service).apply { setContent(content) }

    private val root = object : FrameLayout(service) {
        // Back arrives as a key before Android 13, and as a callback after it.
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (onBack == null || event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
            return true
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            listenForBack()
        }

        override fun onWindowFocusChanged(hasFocus: Boolean) {
            super.onWindowFocusChanged(hasFocus)
            if (!hasFocus && afterFocus != null) focusGivenUpIn(FOCUS_SETTLE_MILLIS)
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            if (!closed) {
                release()
                onGone()
            }
        }
    }.apply {
        setViewTreeLifecycleOwner(owners)
        setViewTreeSavedStateRegistryOwner(owners)
        setViewTreeViewModelStoreOwner(owners)
        addView(composeView)
    }

    /** False if the system refused the window, such as when the service has just been turned off. */
    fun open(params: LayoutParams): Boolean {
        check(!closed) { "An overlay window is used once" }
        owners.start()
        // BadTokenException, or IllegalStateException while the service is shutting down.
        opened = attempt("Opening a window") { windowManager?.addView(root, params) } != null
        if (opened) this.params = params else release()
        return opened
    }

    fun update(params: LayoutParams) {
        if (closed) return
        this.params = params
        if (attempt("Changing a window") { windowManager?.updateViewLayout(root, params) } == null) {
            close()
            onGone()
        }
    }

    /**
     * Lets the app underneath have key input while this window still covers it, then runs [then].
     * A Back press sent sooner is lost, because Android moves the focus a few frames later.
     */
    fun giveUpFocus(then: () -> Unit) {
        val params = params ?: return
        afterFocus = then
        focusGivenUpIn(FOCUS_TIMEOUT_MILLIS)
        update(params.apply { flags = flags or LayoutParams.FLAG_NOT_FOCUSABLE })
    }

    /** Undoes [giveUpFocus] if its callback hasn't run yet. */
    fun takeFocusBack() {
        val params = params ?: return
        if (afterFocus == null) return
        afterFocus = null
        handler.removeCallbacksAndMessages(null)
        update(params.apply { flags = flags and LayoutParams.FLAG_NOT_FOCUSABLE.inv() })
    }

    private fun focusGivenUpIn(millis: Long) {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            val then = afterFocus
            afterFocus = null
            then?.invoke()
        }, millis)
    }

    /** Safe to call more than once, and when the system has already removed the window. */
    fun close() {
        if (closed) return
        closed = true
        // Not removeView: that leaves the window up until the next frame.
        attempt("Removing a window") { windowManager?.removeViewImmediate(root) }
        release()
    }

    @Suppress("DEPRECATION") // The replacement, a live region, isn't read out when it is new on screen.
    fun announce(text: String) {
        attempt("Announcing") { root.announceForAccessibility(text) }
    }

    private fun release() {
        closed = true
        afterFocus = null
        handler.removeCallbacksAndMessages(null)
        stopListeningForBack()
        try {
            composeView.disposeComposition()
        } finally {
            owners.stop()
        }
    }

    private fun listenForBack() {
        val onBack = onBack ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return
        val callback = OnBackInvokedCallback { onBack() }
        attempt("Listening for Back") {
            root.findOnBackInvokedDispatcher()
                ?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        }
    }

    private fun stopListeningForBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        (backCallback as? OnBackInvokedCallback)?.let {
            attempt("Ending Back") { root.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null
    }

    private class Owners : SavedStateRegistryOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
        override val viewModelStore = ViewModelStore()

        fun start() {
            savedState.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() {
            registry.currentState = Lifecycle.State.DESTROYED
            viewModelStore.clear()
        }
    }

    companion object {
        private const val FOCUS_SETTLE_MILLIS = 50L
        private const val FOCUS_TIMEOUT_MILLIS = 300L

        /**
         * Covers the whole screen, system bars included, unless the caller changes that.
         */
        fun params(flags: Int, format: Int = PixelFormat.TRANSLUCENT): LayoutParams =
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
                LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                format,
            ).apply {
                title = "Dimmer"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    fitInsetsTypes = 0
                } else {
                    layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setCanPlayMoveAnimation(false)
            }

        /**
         * The screen without the status bar and the navigation buttons. Accessibility windows sit
         * above both, so covering them would leave the user without Home. The gesture bar isn't
         * left out, because gestures work through any window. Null if the display can't be read.
         */
        @SuppressLint("NewApi")
        fun usableScreen(service: AccessibilityService): Bounds? = attempt("Measuring the screen") {
            service.getSystemService(WindowManager::class.java)?.let(::usableScreen)
        }

        @SuppressLint("NewApi")
        private fun usableScreen(windowManager: WindowManager): Bounds {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val size = android.graphics.Point()
                @Suppress("DEPRECATION") windowManager.defaultDisplay.getRealSize(size)
                return Bounds(0, 0, size.x, size.y)
            }
            val metrics = windowManager.currentWindowMetrics
            val bars = metrics.windowInsets
                .getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.tappableElement())
            val screen = metrics.bounds
            return Bounds(
                screen.left + bars.left, screen.top + bars.top,
                screen.right - bars.right, screen.bottom - bars.bottom,
            )
        }
    }
}

/** The part of this area inside [other]. Empty when they don't meet. */
internal fun Bounds.clipTo(other: Bounds) = Bounds(
    left = maxOf(left, other.left),
    top = maxOf(top, other.top),
    right = minOf(right, other.right),
    bottom = minOf(bottom, other.bottom),
)

/**
 * Runs a call into Android that may fail for reasons Dimmer can't control, such as a service that
 * was just switched off. Null means it failed. Only the kind of failure is logged.
 */
internal inline fun <T : Any> attempt(what: String, call: () -> T?): T? = try {
    call()
} catch (e: RuntimeException) {
    Log.w("DimmerOverlay", "$what failed: ${e.javaClass.simpleName}")
    null
}
