package app.dimmer.core.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AroundTest {
    private val page = Bounds(0, 100, 1080, 2100)
    private fun Bounds.size() = width.toLong() * height

    @Test fun `the parts around something touch it and each other, and never overlap`() {
        for (left in listOf(-50, 0, 24, 540)) for (top in listOf(0, 100, 700, 1900)) for (width in listOf(300, 540, 1200)) {
            val hole = Bounds(left, top, left + width, top + 292)
            val parts = page.without(hole)
            assertTrue("$hole: $parts", parts.all { it.within(hole).isEmpty && it.within(page) == it && !it.isEmpty })
            for (one in parts) for (other in parts) if (one !== other) assertTrue("$one and $other", one.within(other).isEmpty)
            // Without an overlap the sizes only add up when nothing is left out.
            assertEquals("$hole", page.size() - hole.within(page).size(), parts.sumOf { it.size() })
            assertEquals(parts.sortedByDescending { it.size() }, parts)
        }
    }

    @Test fun `without anything in the way it stays whole`() {
        for (hole in listOf(null, Bounds(0, 0, 1080, 100), Bounds(5, 500, 5, 900))) assertEquals(listOf(page), page.without(hole))
        assertEquals("all of it", emptyList<Bounds>(), page.without(Bounds(0, 0, 1080, 2400)))
        assertEquals(emptyList<Bounds>(), Bounds(0, 0, 0, 0).without(null))
    }
}
