package app.dimmer.overlay

import android.annotation.SuppressLint
import android.content.res.Resources
import android.graphics.Point
import android.view.Display
import android.view.Surface
import app.dimmer.core.screen.Bounds

/** Sizes of the screen on Android 10, which can't tell a service where the system bars are. In pixels. */
internal data class OldScreen(
    val width: Int,
    val height: Int,
    /** What is lost at the sides, and above and below, to the navigation bar and the camera cutout. */
    val lostWidth: Int,
    val lostHeight: Int,
    val cutoutWidth: Int,
    val cutoutHeight: Int,
    val statusBar: Int,
    /** The navigation bar is on the left, if it is at a side at all. */
    val barOnLeft: Boolean,
    /** A lower bar than this is the gesture bar. */
    val buttonsFrom: Int,
) {
    fun usable(): Bounds {
        val side = (lostWidth - cutoutWidth).takeIf { it >= buttonsFrom } ?: 0
        val bottom = (lostHeight - cutoutHeight).takeIf { it >= buttonsFrom } ?: 0
        return Bounds(
            if (barOnLeft) side else 0, statusBar,
            if (barOnLeft) width else width - side, height - bottom,
        )
    }

    companion object {
        private const val BUTTONS_FROM_DP = 32

        @Suppress("DEPRECATION")
        @SuppressLint("InternalInsetResource", "DiscouragedApi") // Android 10 has no other way to ask.
        fun of(display: Display, resources: Resources): OldScreen {
            val real = Point().also(display::getRealSize)
            val app = Point().also(display::getSize)
            val cutout = display.cutout
            val statusBar = resources.getIdentifier("status_bar_height", "dimen", "android")
            return OldScreen(
                width = real.x,
                height = real.y,
                lostWidth = real.x - app.x,
                lostHeight = real.y - app.y,
                cutoutWidth = cutout?.let { it.safeInsetLeft + it.safeInsetRight } ?: 0,
                cutoutHeight = cutout?.let { it.safeInsetTop + it.safeInsetBottom } ?: 0,
                statusBar = if (statusBar == 0) 0 else resources.getDimensionPixelSize(statusBar),
                barOnLeft = display.rotation == Surface.ROTATION_270,
                buttonsFrom = (BUTTONS_FROM_DP * resources.displayMetrics.density).toInt(),
            )
        }
    }
}
