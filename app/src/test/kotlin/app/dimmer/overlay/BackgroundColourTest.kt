package app.dimmer.overlay

import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BackgroundColourTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val ink = 0xFF333333.toInt()

    private fun mix(vararg parts: Pair<Int, Int>) = parts.flatMap { (colour, count) -> List(count) { colour } }

    @Test fun `the background behind icons wins`() {
        assertEquals(white, clearColour(mix(white to 800, ink to 150, 0xFFFF0033.toInt() to 50)))
        assertEquals(0xFF0C1014.toInt(), clearColour(mix(0xFF0C1014.toInt() to 700, white to 300)))
        assertEquals("X's dim blue", 0xFF15202B.toInt(), clearColour(mix(0xFF15202B.toInt() to 900, white to 100)))
    }

    @Test fun `nearly equal shades count together`() {
        val shades = List(300) { 0xFFFAFAFA.toInt() } + List(250) { 0xFFFBFBFB.toInt() } + List(250) { 0xFFF8F9FA.toInt() }
        assertEquals(0xFFFAFAFA.toInt(), clearColour(shades + mix(ink to 200)))
    }

    @Test fun `half and half has no clear winner`() {
        assertNull(clearColour(mix(white to 500, black to 500)))
    }

    @Test fun `each bar is judged alone, the top one first`() {
        val top = mix(white to 900, ink to 100)
        val tabs = mix(black to 900, ink to 100)
        assertEquals(white, backgroundIn(listOf(top, tabs)))
        assertEquals("Under a cover", black, backgroundIn(listOf(emptyList(), tabs)))
        assertEquals("A photo", black, backgroundIn(listOf(mix(white to 500, ink to 500), tabs)))
        assertNull(backgroundIn(listOf(emptyList(), emptyList())))
    }

    @Test fun `a photo has no background`() {
        val random = Random(1)
        assertNull(clearColour(List(2000) { random.nextInt() or black }))
    }

    @Test fun `a coloured or dimmed bar is not believed`() {
        assertNull("Yellow", clearColour(mix(0xFFFFFC00.toInt() to 900, black to 100)))
        assertNull("White behind a menu", clearColour(mix(0xFF808080.toInt() to 900, ink to 100)))
    }

    @Test fun `an empty or see-through picture is not believed`() {
        assertNull("Protected window", clearColour(mix(black to 1000)))
        assertNull(clearColour(mix(0 to 900, white to 100)))
        assertNull(clearColour(emptyList()))
        assertNull(clearColour(mix(white to 10, ink to 1)))
    }

    @Test fun `the page is judged by the top and bottom of the window`() {
        val window = Bounds(0, 100, 1080, 2340)
        assertEquals(listOf(Bounds(0, 100, 1080, 240), Bounds(0, 2200, 1080, 2340)), barsOf(window))
    }

    @Test fun `a button is judged by both sides, inside the window`() {
        val window = Bounds(0, 0, 1000, 2000)
        assertEquals(
            listOf(Bounds(200, 1900, 400, 2000), Bounds(600, 1900, 800, 2000)),
            besides(Bounds(400, 1900, 600, 2000), window),
        )
        assertTrue(besides(Bounds(0, 1900, 200, 2000), window).first().isEmpty)
        assertTrue(sample(besides(Bounds(0, 1900, 1000, 2000), window), emptyList()) { _, _ -> white }.all { it.isEmpty() })
    }

    @Test fun `Dimmer's own covers in the picture don't count`() {
        val cover = Bounds(0, 0, 60, 100)
        val seen = sample(listOf(Bounds(0, 0, 100, 100)), listOf(cover)) { x, _ -> if (x < 60) black else white }.single()
        assertEquals(setOf(white), seen.toSet())
        assertEquals(10 * 25, seen.size)
    }

    @Test fun `the table is used until a colour was seen, for each of light and dark`() {
        val known = KnownColours()
        val page = Surroundings(SocialApp.YOUTUBE, dark = false, Place.PAGE)
        assertEquals(white, known.of(page))
        assertEquals(0xFF0F0F0F.toInt(), known.of(page.copy(dark = true)))
        known.learn(page, black)
        assertEquals(black, known.of(page))
        assertEquals("Its bar is dark too, in its usual shade", 0xFF0F0F0F.toInt(), known.of(page.copy(place = Place.BAR)))
        assertEquals(0xFF0F0F0F.toInt(), known.of(page.copy(dark = true)))
        assertEquals(white, known.of(page.copy(app = SocialApp.X)))
        known.learn(page.copy(place = Place.BAR), white)
        assertEquals(black, known.of(page))
        assertEquals(white, known.of(page.copy(place = Place.BAR)))
    }

    @Test fun `every colour in the table is opaque and would be believed`() {
        for (app in SocialApp.entries) for (dark in listOf(false, true)) {
            val colour = usualBackground(app, dark)
            assertEquals(app.name, colour, clearColour(mix(colour to 90, 0xFF777777.toInt() to 10)))
        }
    }
}
