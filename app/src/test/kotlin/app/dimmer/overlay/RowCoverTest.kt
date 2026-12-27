package app.dimmer.overlay

import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowCoverTest {
    private val later = object : Later {
        val waiting = mutableListOf<() -> Unit>()
        override fun run(delayMillis: Long, action: () -> Unit) { waiting += action }
        override fun cancel() = waiting.clear()
        fun pass() = waiting.toList().also { waiting.clear() }.forEach { it() }
    }
    private class Strip(val place: Bounds) : RowWindow {
        override var isOpen = true
        var line: Int? = null
        var touches = false
        val log = mutableListOf<String>()
        override fun blankFrom(line: Int?) { this.line = line; log += "blank from $line" }
        override fun takeTouches(on: Boolean) { touches = on; log += "touches $on" }
        override fun close() { isOpen = false }
    }
    private val strips = mutableListOf<Strip>()
    private val strip get() = strips.last()
    private val row = RowCover(later) { Strip(it).also(strips::add) }

    private val whole = Bounds(0, 281, 1080, 2143)
    private val feed = whole.copy(top = 583)
    /** Where the big cover is, and how often it had to change. */
    private var cover = feed
    private var resizes = 0

    private fun show(wanted: Bounds, whole: Bounds? = this.whole, menu: Boolean = false) {
        if (!row.takes(wanted, cover)) move(wanted)
        row.follow(wanted, cover, whole, menu) { move(wanted) }
    }
    private fun move(to: Bounds) { if (to != cover) { cover = to; resizes++ } }
    private fun ready() { show(feed); later.pass() }

    @Test fun `it waits see-through over the row, a little over the cover too, and opens after it`() {
        show(feed)
        assertTrue(strips.isEmpty())
        show(feed)
        later.pass()
        assertEquals(Bounds(0, 281, 1080, 615), strip.place)
        assertNull(strip.line)
        assertFalse(strip.touches)
        show(feed)
        assertTrue("Nothing more to do", later.waiting.isEmpty())
        assertEquals(1, strips.size)
    }

    @Test fun `the whole feed is blank by painting alone, and touches follow`() {
        ready()
        show(whole)
        assertEquals(listOf("blank from 281"), strip.log)
        assertEquals(whole.copy(bottom = 615), row.hidden)
        later.pass()
        assertTrue(strip.touches)
        show(feed)
        assertEquals("Free before it is seen", listOf("touches false", "blank from null"), strip.log.takeLast(2))
        assertNull(row.hidden)
        assertEquals(0, resizes)
    }

    @Test fun `without it the cover changes as before`() {
        show(whole)
        assertEquals(whole, cover)
    }

    @Test fun `a page with a lower top gets its cover once the place is blank, and then the strip goes`() {
        ready()
        show(whole)
        val explore = whole.copy(top = 425)
        show(explore, whole = null)
        assertEquals(425, strip.line)
        assertEquals(0, resizes)
        later.pass()
        assertEquals(explore, cover)
        assertTrue(strip.isOpen)
        show(explore, whole = null)
        assertEquals("It stays until the cover is drawn", 425, strip.line)
        later.pass()
        assertFalse(strip.isOpen)
        assertFalse(strip.touches)
    }

    @Test fun `the strip goes too when nothing changes on the page any more`() {
        ready()
        show(whole.copy(top = 425), whole = null)
        later.pass(); later.pass()
        assertFalse(strip.isOpen)
    }

    @Test fun `a small move of the edge while the strip is there opens no other one`() {
        ready()
        show(feed.copy(top = 559)); show(feed)
        assertTrue(later.waiting.isEmpty())
        assertEquals(1, strips.size)
    }

    @Test fun `when the app's header goes away too, the place stays blank until the cover has grown over it`() {
        ready()
        show(whole)
        val higher = whole.copy(top = 136)
        show(higher, whole = higher)
        assertEquals("The cover has to grow", higher, cover)
        assertEquals("Blank until it has", 281, strip.line)
        show(higher, whole = higher)
        assertEquals(281, strip.line)
        later.pass()
        assertFalse(strip.isOpen)
    }

    @Test fun `it goes with another page, a keyboard and a pop-up`() {
        for (other in listOf(Bounds(0, 136, 1080, 2143), whole.copy(bottom = 1400), Bounds(0, 281, 500, 2143))) {
            cover = feed
            ready()
            show(other, whole = null)
            assertFalse("$other", strip.isOpen)
            assertEquals(other, cover)
        }
    }

    @Test fun `a menu gets the touches`() {
        ready()
        show(whole); later.pass()
        show(whole, menu = true)
        assertFalse(strip.touches)
        assertEquals(281, strip.line)
        show(whole); later.pass()
        assertTrue(strip.touches)
    }

    @Test fun `nothing is left when the app is, also when it was about to open`() {
        ready()
        show(whole)
        row.close()
        assertFalse(strip.isOpen)
        assertNull(row.hidden)
        show(feed)
        row.close()
        later.pass()
        assertEquals(1, strips.size)
    }

    @Test fun `one that Android took away is no help, and comes back`() {
        ready()
        strip.isOpen = false
        show(whole)
        assertEquals(whole, cover)
        show(feed); later.pass()
        assertEquals(2, strips.size)
    }
}
