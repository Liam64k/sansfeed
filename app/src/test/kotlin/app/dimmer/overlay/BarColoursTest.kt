package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

/** A bar of five buttons, 144 high at the bottom of a 1080 by 2400 screen. */
class BarColoursTest {
    private val window = Bounds(0, 0, 1080, 2400)
    private val button = Bounds(216, 2200, 432, 2344)
    private val dark = 0xFF17191C.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val line = 0xFFDBDBDB.toInt()
    private val icon = 0xFF808A95.toInt()

    /** Every icon is 72 wide and in the middle of its button. */
    private fun onIcon(x: Int, y: Int) = x % 216 in 72 until 144 && y in 2236 until 2308

    private fun seen(covers: List<Bounds> = emptyList(), colour: (Int, Int) -> Int) =
        barBeside(button, window, covers) { x, y -> if (onIcon(x, y)) icon else colour(x, y) }

    @Test fun `the hidden button gets the colour of its bar, not the usual one of the app`() {
        val rows = seen { _, _ -> dark }
        assertEquals(List(144) { dark }, rows)
        // What the owner saw: the usual colour of a page, on a bar of another shade.
        assertNotEquals(dark, KnownColours().page(Place(SocialApp.INSTAGRAM, dark = true)))
        assertNull(KnownColours().bar(Place(SocialApp.INSTAGRAM, dark = true), Section.INSTAGRAM_REELS_BUTTON, 144))
    }

    @Test fun `the line above a bar goes on`() {
        assertEquals(listOf(line, line) + List(142) { white }, seen { _, y -> if (y < 2202) line else white })
    }

    @Test fun `a gradient goes on row by row`() {
        val shade = { y: Int -> (0xFF shl 24) or (0x010101 * (250 - (y - 2200) / 10)) }
        assertEquals((2200 until 2344).map(shade), seen { _, y -> shade(y) })
    }

    @Test fun `around a floating bar the content stays visible`() {
        val random = Random(1)
        val rows = seen { _, y -> if (y in 2215 until 2330) white else random.nextInt() or (0xFF shl 24) }!!
        assertEquals(List(15) { 0 } + List(115) { white } + List(14) { 0 }, rows)
    }

    @Test fun `a see-through bar over a picture has no colour`() {
        val random = Random(1)
        assertNull(seen { _, _ -> (0xFF shl 24) or (0x010101 * random.nextInt(225, 256)) })
    }

    @Test fun `a bar dimmed behind a menu, a coloured one and an empty one have no colour`() {
        assertNull(seen { _, _ -> 0xFF808080.toInt() })
        assertNull(seen { _, _ -> 0xFFFFFC00.toInt() })
        assertNull("Protected window", barBeside(button, window, emptyList()) { _, _ -> 0xFF000000.toInt() })
    }

    @Test fun `something drawn right through the bar isn't its colour`() {
        assertNull(seen { _, y -> if (y in 2260 until 2280) dark else white })
    }

    @Test fun `Dimmer's own cover in a picture of the screen isn't taken for the bar`() {
        assertEquals(List(144) { white }, seen(listOf(button)) { x, _ -> if (x in 216 until 432) dark else white })
    }

    @Test fun `a button at the edge of the screen has one side`() {
        val last = Bounds(864, 2200, 1080, 2344)
        assertEquals(List(144) { white }, barBeside(last, window, emptyList()) { x, y -> if (onIcon(x, y)) icon else white })
        assertNull("Partly outside", barBeside(last.copy(right = 1100), window, emptyList()) { _, _ -> white })
    }

    @Test fun `a picture is matched with the window or the whole screen, by its shape`() {
        val inset = Bounds(0, 0, 1080, 2205)
        assertEquals(window, pictured(1080, 2400, window, window))
        assertEquals("Smaller, as on a Samsung with a lower resolution", window, pictured(720, 1600, window, window))
        assertEquals("Reported without the navigation bar", window, pictured(1080, 2400, inset, window))
        assertEquals("Split screen", inset, pictured(1080, 2205, inset, window))
        assertNull(pictured(1080, 1200, inset, window))
    }

    @Test fun `rows are drawn in runs`() {
        assertEquals(listOf(Triple(0, 2, line), Triple(2, 5, white)), listOf(line, line, white, white, white).runs())
        assertEquals(emptyList<Any>(), emptyList<Int>().runs())
    }

    /** Real YouTube 19.17.42: four buttons, and a line over the bar where the button's own area starts. */
    @Test fun `the line over YouTube's bar goes on where Shorts was`() {
        val shorts = Bounds(270, 2211, 540, 2337)
        for ((line, bar) in listOf(0xFFE1E1E1.toInt() to white, 0xFF2B2B2B.toInt() to 0xFF0F0F0F.toInt())) {
            val rows = barBeside(shorts, window, listOf(shorts)) { x, y ->
                if (x % 270 in 99 until 171 && y in 2230 until 2310) icon else if (y in 2211..2213) line else bar
            }
            assertEquals(List(3) { line } + List(123) { bar }, rows)
        }
    }

    @Test fun `where a line differs on both sides the app's own one stays visible`() {
        val rows = seen { x, y -> if (y >= 2203) white else if (x < 324) line else icon }
        assertEquals(List(3) { 0 } + List(141) { white }, rows)
    }

    private fun Int.darker(share: Float): Int = (0xFF shl 24) or channels().fold(0) { sum, c -> (sum shl 8) + (c * share).toInt() }

    private fun dimmed(known: List<Int>, colour: (Int, Int) -> Int) =
        dimmedBeside(button, window, emptyList(), known) { x, y -> if (onIcon(x, y)) icon.darker(0.5f) else colour(x, y) }

    @Test fun `a bar that is evenly darker is dimmed, with its line`() {
        for ((line, bar) in listOf(line to white, 0xFF404448.toInt() to 0xFF2A2C30.toInt())) {
            val known = List(2) { line } + List(142) { bar }
            assertEquals(known.map { it.darker(0.5f) }, dimmed(known) { _, y -> (if (y < 2202) line else bar).darker(0.5f) })
            assertNull("As before", dimmed(known) { _, y -> if (y < 2202) line else bar })
        }
    }

    @Test fun `another bar or a picture isn't a dimmed one`() {
        val known = List(144) { white }
        assertNull("Black", dimmed(known) { _, _ -> 0xFF000000.toInt() })
        assertNull("Yellow", dimmed(known) { _, _ -> 0xFFFFFC00.toInt() })
        assertNull("Half of it", dimmed(known) { _, y -> if (y < 2270) white else white.darker(0.5f) })
        val random = Random(1)
        assertNull(dimmed(known) { _, _ -> random.nextInt() or (0xFF shl 24) })
    }

    @Test fun `what lies outside a floating bar stays visible while it is dimmed`() {
        val known = List(15) { 0 } + List(129) { white }
        val random = Random(1)
        val rows = dimmed(known) { _, y -> if (y < 2215) random.nextInt() or (0xFF shl 24) else white.darker(0.5f) }
        assertEquals(List(15) { 0 } + List(129) { white.darker(0.5f) }, rows)
    }
}
