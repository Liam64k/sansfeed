package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private val window = Bounds(0, 128, 1080, 2400)
    private val field = Bounds(32, 128, 954, 242)
    private val shades = listOf(white, 0xFF0C1014.toInt())
    private val picture = { x: Int, y: Int -> black or (x * 7919 + y * 104729 and 0xFFFFFF) }

    /** A page with a search field on top and a bar at the bottom, both with something written on them. */
    private fun page(page: Int, inField: Int, field: Bounds = this.field, tabs: (Int, Int) -> Int = { _, _ -> page }) = { x: Int, y: Int ->
        when {
            y in 170 until 200 && x % 60 in 40 until 50 -> ink
            y >= 2000 -> if (y in 2300 until 2340 && x % 216 in 80 until 130) ink else tabs(x, y)
            x in field.left until field.right && y in field.top until field.bottom -> inField
            else -> page
        }
    }

    private fun seen(shades: List<Int> = this.shades, colourAt: (Int, Int) -> Int) = pageColour(barsOf(window), emptyList(), shades, colourAt)

    /** Measured in 005240-21 and -23, the replica of Instagram 459. Pictures show around its floating bar. */
    @Test fun `Explore doesn't get the colour of its search field`() {
        val dark = 0xFF0C1014.toInt()
        assertEquals(white, seen(colourAt = page(white, 0xFFE2E2E2.toInt(), tabs = picture)))
        assertEquals(dark, seen(colourAt = page(dark, 0xFF25292E.toInt(), tabs = picture)))
    }

    /** The shades of the fields are made up. The narrow margins are Pinterest's. */
    @Test fun `no app's page gets the colour of a search field`() {
        for (app in SocialApp.entries) for (dark in listOf(false, true)) {
            val page = usualBackground(app, dark)
            for (inField in listOf(0xFFE2E2E2, 0xFFF2F2F2, 0xFF202327, 0xFF3A3A3C)) for (edges in listOf(21 to 1059, 150 to 1059, 32 to 900)) {
                val field = Bounds(edges.first, 149, edges.second, 275)
                val both = listOf(usualBackground(app, false), usualBackground(app, true))
                assertEquals("$app dark=$dark $edges", page, seen(both, page(page, inField.toInt(), field)))
            }
        }
    }

    @Test fun `a shade the app isn't known for must be in both bars`() {
        val dim = 0xFF15202B.toInt()
        assertEquals("X's dim blue", dim, seen(colourAt = page(dim, ink)))
        assertNull("Only at the top", seen(colourAt = page(0xFFE2E2E2.toInt(), white, tabs = picture)))
        assertNull("Only the tab bar", seen(colourAt = { x, y -> if (y < 1200) picture(x, y) else page(white, white) { _, _ -> 0xFF17191C.toInt() }(x, y) }))
        assertEquals("A picture on top", white, seen(colourAt = { x, y -> if (y < 1200) picture(x, y) else page(white, white)(x, y) }))
        assertNull(seen(colourAt = picture))
    }

    @Test fun `a page that is empty, protected or under covers isn't judged`() {
        assertNull(seen { _, _ -> white })
        assertNull(seen { _, _ -> black })
        assertNull(pageColour(barsOf(window), listOf(window), shades, page(white, ink)))
    }

    @Test fun `a photo has no background`() {
        val random = Random(1)
        assertNull(clearColour(List(2000) { random.nextInt() or black }))
    }

    @Test fun `a coloured or dimmed bar is not believed`() {
        assertNull("Yellow", clearColour(mix(0xFFFFFC00.toInt() to 900, black to 100)))
        assertNull("White behind a menu", clearColour(mix(0xFF808080.toInt() to 900, ink to 100)))
    }

    @Test fun `a see-through picture or too little of one is not believed`() {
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
        val light = Place(SocialApp.X, dark = false)
        assertEquals(white, known.page(light))
        known.learnPage(light, 0xFF15202B.toInt())
        assertEquals(0xFF15202B.toInt(), known.page(light.copy(page = 7)))
        assertEquals(usualBackground(SocialApp.X, true), known.page(light.copy(dark = true)))
        assertEquals(white, known.page(Place(SocialApp.REDDIT, dark = false)))
    }

    @Test fun `a bar only tells whether its page is dark`() {
        val known = KnownColours()
        val shorts = Place(SocialApp.YOUTUBE, dark = false, page = 1)
        known.learnBar(shorts, Section.YOUTUBE_SHORTS_BUTTON, List(9) { 0xFF212121.toInt() })
        assertEquals(usualBackground(SocialApp.YOUTUBE, true), known.page(shorts))
        assertEquals(white, known.page(shorts.copy(page = 2)))
    }

    @Test fun `without a picture a page has the app's own shade`() {
        for (app in SocialApp.entries - SocialApp.TIKTOK) {
            assertEquals(app.name, white, usualBackground(app, dark = false))
            assertTrue(app.name, usualBackground(app, dark = true).isDark())
        }
        assertEquals("Measured on a public picture", 0xFF030303.toInt(), usualBackground(SocialApp.X, dark = true))
        assertEquals("Its video feed is always black", black, usualBackground(SocialApp.TIKTOK, dark = false))
    }

    @Test fun `in the dark Instagram's bar is guessed only when it doesn't float`() {
        val dark = Place(SocialApp.INSTAGRAM, dark = true)
        assertNull(firstBar(dark, usualBackground(dark.app, dark = true), height = 100))
        assertEquals(List(3) { 0 } + List(97) { 0xFF17191C.toInt() }, firstBar(dark, usualBackground(dark.app, dark = true), height = 100, fills = true))
        assertEquals(List(3) { 0 } + List(97) { white }, firstBar(dark.copy(dark = false), white, height = 100))
    }

    @Test fun `the width of Instagram's button tells a floating bar from the other`() {
        fun fills(left: Int, right: Int, width: Int) = fillsWidth(Bounds(left, 2200, right, 2330), Bounds(0, 0, width, 2400))
        // From captures of 410 to 459.1.
        for ((left, right, width) in listOf(Triple(115, 230, 576), Triple(214, 427, 1066), Triple(216, 432, 1080), Triple(288, 576, 1440))) assertTrue(fills(left, right, width))
        for ((left, right, width) in listOf(Triple(253, 444, 1080), Triple(338, 592, 1440))) assertFalse(fills(left, right, width))
    }
}
