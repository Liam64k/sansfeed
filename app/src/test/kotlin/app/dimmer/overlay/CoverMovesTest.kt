package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import org.junit.Assert.assertEquals
import org.junit.Test

class CoverMovesTest {
    private val whole = CoverArea(INSTAGRAM_FEED, Bounds(0, 200, 1000, 2000))
    private val above = whole.copy(region = Bounds(0, 200, 1000, 600))
    private val left = whole.copy(region = Bounds(0, 600, 300, 1200))
    private val below = whole.copy(region = Bounds(0, 1200, 1000, 2000))
    private val button = CoverArea(INSTAGRAM_REELS_BUTTON, Bounds(400, 2000, 600, 2100))

    @Test fun `a feed in pieces keeps its window for the largest one`() {
        assertEquals(listOf(null, null, 0), reuse(listOf(whole), listOf(above, left, below)))
        assertEquals(listOf(2), reuse(listOf(above, left, below), listOf(whole)))
    }

    @Test fun `every piece keeps its own window when one goes or the order changes`() {
        assertEquals(listOf(1, 2), reuse(listOf(above, left, below), listOf(left, below)))
        assertEquals(listOf(2, 0, 1), reuse(listOf(above, left, below), listOf(below, above, left)))
    }

    @Test fun `the same section comes first, then any window that is left`() {
        assertEquals(listOf(1, 0), reuse(listOf(button, whole), listOf(below, button)))
        assertEquals(listOf(0), reuse(listOf(button), listOf(whole)))
        assertEquals(listOf(null), reuse(emptyList(), listOf(whole)))
    }

    @Test fun `only blank areas count as pieces, before or after`() {
        assertEquals(setOf(INSTAGRAM_FEED), inPieces(listOf(whole), listOf(above, below)))
        assertEquals(setOf(INSTAGRAM_FEED), inPieces(listOf(above, below), listOf(whole)))
        assertEquals(emptySet<Any>(), inPieces(listOf(whole), listOf(below, button)))
        val guard = button.copy(style = CoverStyle.GUARD)
        assertEquals(emptySet<Any>(), inPieces(emptyList(), listOf(guard, guard)))
    }

    @Test fun `on its way a window covers its old and new place`() {
        assertEquals(whole.region, above.region.around(below.region))
    }

    @Test fun `tiles are cut at the edges of the cover and counted from its corner`() {
        val tiles = listOf(Bounds(0, 100, 300, 400), Bounds(303, 403, 603, 703), Bounds(0, 2100, 300, 2400))
        assertEquals(listOf(Bounds(0, 0, 300, 200), Bounds(303, 203, 603, 503)), tilesOn(whole.region, tiles))
        assertEquals(emptyList<Bounds>(), tilesOn(whole.region, emptyList()))
    }

    @Test fun `the outline of Instagram's floating bar follows from its buttons`() {
        assertEquals(Bounds(56, 2840, 1384, 3036), pillAround(Bounds(84, 2854, 1356, 3022), density = 3.5f))
        assertEquals(Bounds(56, 28, 1384, 224), Bounds(56, 2840, 1384, 3036).from(Bounds(0, 2812, 1440, 3120)))
    }

    @Test fun `one hole for a bar, and one for each button that stands apart`() {
        val area = Bounds(0, 2075, 1080, 2400)
        val bar = BehindBar(area, Bounds(63, 2141, 1013, 2267))
        assertEquals(listOf(Hole(Bounds(43, 56, 1033, 202), 73f, shadow = true)), holesFor(bar, area, density = 2.5f))
        val buttons = listOf(Bounds(282, 2075, 439, 2232), Bounds(461, 2075, 618, 2232), Bounds(640, 2075, 797, 2232))
        val holes = holesFor(BehindBar(area, Bounds(282, 2075, 797, 2232), buttons), area, density = 2.625f)
        assertEquals(listOf(Bounds(282, 0, 439, 157), Bounds(461, 0, 618, 157), Bounds(640, 0, 797, 157)), holes.map { it.area })
        assertEquals(47f, holes.first().radius, 1f)
    }

    @Test fun `the phone's own buttons stay free under Pinterest's bar`() {
        val usable = OldScreen(1080, 2400, 0, 126, 0, 0, statusBar = 128, barOnLeft = false, buttonsFrom = 84).usable()
        assertEquals(Bounds(0, 2075, 1080, 2274), Bounds(0, 2075, 1080, 2400).within(usable))
    }

    @Test fun `a button keeps its window while the page's cover comes, moves and goes`() {
        assertEquals(listOf(1), reuse(listOf(whole, button), listOf(button)))
        assertEquals(listOf(null, 0), reuse(listOf(button), listOf(whole, button)))
        assertEquals(listOf(0, 1), reuse(listOf(whole, button), listOf(below, button.copy(region = Bounds(400, 1990, 600, 2090)))))
    }
}
