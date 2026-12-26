package app.dimmer.overlay

import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipTest {
    private val usable = Bounds(0, 100, 1080, 2300)

    @Test fun `an area inside is unchanged`() =
        assertEquals(Bounds(10, 200, 500, 900), Bounds(10, 200, 500, 900).clipTo(usable))

    @Test fun `parts under the bars or off screen are cut off`() =
        assertEquals(usable, Bounds(-50, 0, 1200, 2400).clipTo(usable))

    @Test fun `an area outside is empty`() {
        assertTrue(Bounds(0, 0, 1080, 90).clipTo(usable).isEmpty)
        assertTrue(Bounds(1080, 200, 2160, 900).clipTo(usable).isEmpty)
    }
}
