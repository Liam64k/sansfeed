package app.dimmer.overlay

import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Test

class OldScreenTest {
    private val upright = OldScreen(
        width = 1080, height = 2340, lostWidth = 0, lostHeight = 144, cutoutWidth = 0, cutoutHeight = 0,
        statusBar = 72, barOnLeft = false, buttonsFrom = 96,
    )
    private val turned = upright.copy(width = 2340, height = 1080, lostWidth = 144, lostHeight = 0)

    @Test fun `the status bar and the buttons stay free`() {
        assertEquals(Bounds(0, 72, 1080, 2196), upright.usable())
    }

    @Test fun `a camera cutout isn't taken for buttons`() {
        assertEquals(Bounds(0, 90, 1080, 2196), upright.copy(lostHeight = 234, cutoutHeight = 90, statusBar = 90).usable())
    }

    @Test fun `the gesture bar may be covered`() {
        assertEquals(Bounds(0, 72, 1080, 2340), upright.copy(lostHeight = 48).usable())
    }

    @Test fun `buttons at the side stay free when the phone is turned`() {
        assertEquals(Bounds(0, 72, 2196, 1080), turned.usable())
        assertEquals(Bounds(144, 72, 2340, 1080), turned.copy(barOnLeft = true).usable())
    }
}
