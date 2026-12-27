package app.dimmer.overlay

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.res.Resources
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import app.dimmer.core.screen.Bounds

/**
 * One window over other apps. It is used once: [open], then [close].
 *
 * [onGone] runs if the system takes the window away before [close] is called.
 */
internal class OverlayWindow(service: AccessibilityService, private val onGone: () -> Unit) {
    private val windowManager: WindowManager? = attempt("Window manager") { service.getSystemService(WindowManager::class.java) }
    private var opened = false
    private var closed = false

    val isOpen: Boolean get() = opened && !closed

    private val view = object : CoverView(service) {
        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            if (!closed) {
                closed = true
                onGone()
            }
        }
    }

    /** Changes what is seen and read out, in the open window. [drawn] runs once it is on its way to the screen. */
    fun paint(face: Face, description: String, fades: Boolean, drawn: (() -> Unit)? = null) {
        val changes = view.show(face, fades)
        view.contentDescription = description
        when {
            drawn == null -> Unit
            changes -> view.viewTreeObserver.registerFrameCommitCallback { view.post(drawn) }
            else -> drawn()
        }
    }

    /** False if the system refused the window, such as when the service has just been turned off. */
    fun open(params: LayoutParams): Boolean {
        check(!closed) { "An overlay window is used once" }
        // BadTokenException, or IllegalStateException while the service is shutting down.
        opened = attempt("Opening a window") { windowManager?.addView(view, params) } != null
        if (!opened) closed = true
        return opened
    }

    fun update(params: LayoutParams) {
        if (!isOpen) return
        if (attempt("Changing a window") { windowManager?.updateViewLayout(view, params) } == null) {
            close()
            onGone()
        }
    }

    /** Safe to call more than once, and when the system has already removed the window. */
    fun close() {
        if (closed) return
        closed = true
        // Not removeView: that leaves the window up until the next frame.
        attempt("Removing a window") { windowManager?.removeViewImmediate(view) }
    }

    companion object {
        fun flagsOf(touchable: Boolean): Int = withTouches(
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN, touchable,
        )

        /** Every other flag stays, because Android adds some of its own when a window opens. */
        fun withTouches(flags: Int, touchable: Boolean): Int =
            if (touchable) flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv() else flags or LayoutParams.FLAG_NOT_TOUCHABLE

        /**
         * Takes the touches inside it and nothing else, or none if it isn't [touchable]. Translucent even for a flat colour: another
         * format would make Android replace the surface, which flickers, when a cover becomes invisible.
         */
        fun params(touchable: Boolean = true): LayoutParams =
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
                LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flagsOf(touchable),
                PixelFormat.TRANSLUCENT,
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
            service.getSystemService(WindowManager::class.java)?.let { usableScreen(it, service.resources) }
        }

        @SuppressLint("NewApi")
        private fun usableScreen(windowManager: WindowManager, resources: Resources): Bounds {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                return OldScreen.of(windowManager.defaultDisplay, resources).usable()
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
