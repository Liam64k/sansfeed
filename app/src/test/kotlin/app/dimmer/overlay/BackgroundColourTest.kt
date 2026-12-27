package app.dimmer.overlay

import app.dimmer.core.model.Section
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

    @Test fun `Dimmer's own covers in the picture don't count`() {
        val cover = Bounds(0, 0, 60, 100)
        val seen = sample(listOf(Bounds(0, 0, 100, 100)), listOf(cover)) { x, _ -> if (x < 60) black else white }.single()
        assertEquals(setOf(white), seen.toSet())
        assertEquals(10 * 25, seen.size)
    }

    @Test fun `the table is used until a colour was seen, for each of light and dark`() {
        val known = KnownColours()
        assertEquals(white, known.page(SocialApp.X, false))
        known.learnPage(SocialApp.X, false, 0xFF15202B.toInt())
        assertEquals(0xFF15202B.toInt(), known.page(SocialApp.X, false))
        assertEquals(usualBackground(SocialApp.X, true), known.page(SocialApp.X, true))
        assertEquals(white, known.page(SocialApp.REDDIT, false))
    }

    @Test fun `a bar only tells whether the app is dark`() {
        val known = KnownColours()
        known.learnBar(SocialApp.YOUTUBE, false, Section.YOUTUBE_SHORTS_BUTTON, List(9) { 0xFF212121.toInt() })
        assertEquals(usualBackground(SocialApp.YOUTUBE, true), known.page(SocialApp.YOUTUBE, false))
        known.learnBar(SocialApp.YOUTUBE, false, Section.YOUTUBE_SHORTS_BUTTON, null)
        assertEquals(white, known.page(SocialApp.YOUTUBE, false))
    }

    @Test fun `without a picture a page is white or black, as light or dark as the app was last seen`() {
        for (app in SocialApp.entries - SocialApp.TIKTOK) {
            assertEquals(app.name, listOf(white, black), listOf(false, true).map { usualBackground(app, it) })
        }
        assertEquals("Its video feed is always black", black, usualBackground(SocialApp.TIKTOK, dark = false))
        val known = KnownColours()
        known.learnBar(SocialApp.INSTAGRAM, false, Section.INSTAGRAM_REELS_BUTTON, List(9) { 0xFF17191C.toInt() })
        assertEquals("A dark app on a light phone", black, known.page(SocialApp.INSTAGRAM, false))
    }
}
