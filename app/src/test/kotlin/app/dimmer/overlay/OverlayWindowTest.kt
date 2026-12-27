package app.dimmer.overlay

import android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayWindowTest {
    @Test fun `switching the touches leaves the flags alone that Android has added`() {
        val open = OverlayWindow.flagsOf(touchable = true) or FLAG_HARDWARE_ACCELERATED
        assertEquals(open, OverlayWindow.withTouches(open, touchable = true))
        val menu = OverlayWindow.withTouches(open, touchable = false)
        assertEquals(open or FLAG_NOT_TOUCHABLE, menu)
        assertEquals(open, OverlayWindow.withTouches(menu, touchable = true))
    }
}
