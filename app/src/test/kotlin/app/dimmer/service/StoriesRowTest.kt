package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feed is blocked and Stories aren't, so the row of stories at the top of the feed stays free. */
class StoriesRowTest {
    private val list = Bounds(0, 125, 1080, 2200)
    private val row = Bounds(0, 125, 1080, 451)
    private fun feed(rowEnds: Int) = FEED.copy(region = list.copy(top = rowEnds), whole = list, spares = Section.INSTAGRAM_STORIES)

    private val reels = REELS_BUTTON.region!!
    private fun tab(bounds: Bounds, isOpen: Boolean) = ScreenNode(bounds = bounds, clickable = true, children = listOf(ScreenNode(bounds = bounds, selected = isOpen)))

    private fun covered(): Harness {
        val h = Harness(blocked(Section.INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(feed(451))
        h.phone.screen = ScreenNode(children = List(40) { ScreenNode() } + tab(HOME_TAB.bounds, isOpen = true) + tab(reels, isOpen = false))
        h.open(); h.pass(5_000)
        assertEquals(451, h.top())
        return h
    }

    private fun Harness.top() = cover.areas.single { it.section == Section.INSTAGRAM_FEED }.region.top

    /** A finger moves [what], which Android reports every 100 ms. */
    private fun Harness.scroll(what: Bounds = list, upOrDown: Boolean = true, seen: MutableList<Int> = mutableListOf()) = seen.also {
        repeat(8) {
            session.onScroll(INSTAGRAM) { Scrolled(what, upOrDown) }
            session.onContent(INSTAGRAM)
            repeat(10) { pass(10); if (seen.lastOrNull() != top()) seen += top() }
        }
        repeat(200) { pass(10); if (seen.lastOrNull() != top()) seen += top() }
    }

    @Test fun `all of the feed is covered as soon as it is scrolled`() {
        val h = covered()
        h.phone.sections = listOf(feed(251))
        h.session.onScroll(INSTAGRAM) { Scrolled(list, true) }
        h.pass(0)
        assertEquals(125, h.top())
    }

    @Test fun `the row is free again once the feed has come to rest, without a flicker`() {
        val h = covered()
        assertEquals(listOf(125, 451), h.scroll())
        assertEquals(listOf(setOf(Section.INSTAGRAM_FEED)), h.cover.log)
        assertEquals("nothing to scroll back", 0, h.phone.scrolls.size)
    }

    @Test fun `the first bit of a scroll shows nothing of the feed`() {
        val h = Harness(blocked(Section.INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(feed(451).copy(rowMargin = 24))
        h.open(); h.pass(5_000)
        assertEquals(427, h.top())
        // A read with something missing knows nothing about it.
        h.phone.sections = listOf(feed(451)); h.phone.hasGaps = true
        h.session.onContent(INSTAGRAM); h.pass(3_000)
        assertEquals(427, h.top())
        assertEquals("nothing to scroll back", 0, h.phone.scrolls.size)
        h.phone.hasGaps = false; h.phone.sections = listOf(feed(125).copy(rowMargin = 24)); h.phone.hasList = false
        h.scroll(); h.pass(5_000)
        assertEquals("the row is gone", 125, h.top())
    }

    @Test fun `swiping through the stories or to another tab changes nothing`() {
        val h = covered()
        assertEquals("the row", listOf(451), h.scroll(row))
        assertEquals("a tab", listOf(451), h.scroll(list, upOrDown = false))
    }

    @Test fun `a tap on another tab covers the place of the row, a tap in the row or on the open tab doesn't`() {
        val h = covered()
        h.session.onTap(INSTAGRAM) { Tapped(row, isOpen = false) }
        h.pass(1_000)
        h.session.onTap(INSTAGRAM) { Tapped(HOME_TAB.bounds, isOpen = true) }
        h.pass(0)
        assertEquals(451, h.top())
        h.pass(1_000)
        h.session.onTap(INSTAGRAM) { Tapped(REELS_BUTTON.region!!, isOpen = false) }
        h.pass(0)
        assertEquals(125, h.top())
        h.pass(2_000)
        assertEquals("The tab did nothing", 451, h.top())
    }

    @Test fun `it makes no difference whether the app selects a tab before or after it reports the tap`() {
        for (selectedFirst in listOf(false, true)) {
            val h = covered()
            h.session.onTap(INSTAGRAM) { Tapped(reels, isOpen = selectedFirst) }
            h.pass(0)
            assertEquals("another tab, $selectedFirst", 125, h.top())
            // The open tab can have been reported while the app draws it again.
            val same = covered()
            same.session.onTap(INSTAGRAM) { Tapped(HOME_TAB.bounds, isOpen = selectedFirst) }
            same.pass(0)
            assertEquals("the open tab, $selectedFirst", 451, same.top())
        }
    }

    @Test fun `a tab that the last read lacks covers the place of the row, but the feed stays covered`() {
        for (selectedFirst in listOf(false, true)) for (takes in listOf(0L, 700)) {
            val h = covered()
            h.phone.readTakes = takes
            h.session.onContent(INSTAGRAM); h.pass(3_000)
            assertEquals(451, h.top())
            h.session.onTap(INSTAGRAM) { Tapped(Bounds(860, 2200, 1080, 2340), isOpen = selectedFirst) }
            h.pass(0)
            assertEquals("$selectedFirst $takes", 125, h.top())
            // It was the open one after all.
            if (selectedFirst) repeat(300) { h.pass(10); assertTrue("$takes", h.cover.areas.isNotEmpty()) }
            h.pass(3_000)
            assertEquals("$selectedFirst $takes", 451, h.top())
        }
    }

    @Test fun `messages are free as soon as before, in either order`() {
        for (takes in listOf(0L, 300, 700)) {
            val times = listOf(false, true).map { selectedFirst ->
                val h = covered()
                h.phone.readTakes = takes
                h.session.onContent(INSTAGRAM); h.pass(3_000)
                h.phone.sections = emptyList()
                h.session.onTap(INSTAGRAM) { Tapped(reels, isOpen = selectedFirst) }
                h.session.onContent(INSTAGRAM)
                var millis = 0
                while (h.cover.areas.isNotEmpty() && millis < 10_000) { h.pass(10); millis += 10 }
                millis
            }
            println("SIM tab, reads $takes: messages free after ${times[0]} ms, selected first ${times[1]} ms")
            assertTrue("$takes: $times", times[1] <= times[0])
        }
    }

    @Test fun `a row that is gone or cut off is brought back`() {
        for (left in listOf(125, 251)) {
            val h = covered()
            h.phone.sections = listOf(feed(left))
            h.phone.onScroll = { h.phone.sections = listOf(feed(451)); h.session.onScroll(INSTAGRAM) { Scrolled(list, true) } }
            assertEquals("$left", listOf(125, 451), h.scroll())
            assertEquals("$left", 1, h.phone.scrolls.size)
        }
    }

    @Test fun `a feed that can't be scrolled back is only tried a few times`() {
        val h = covered()
        h.phone.sections = listOf(feed(251))
        assertEquals(listOf(125, 251), h.scroll())
        h.play(30_000)
        assertEquals(3, h.phone.scrolls.size)
        assertEquals(251, h.top())
    }

    @Test fun `a feed without the row is covered from its top, and tried a few times`() {
        val h = Harness(blocked(Section.INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(feed(125))
        h.open(); h.play(30_000)
        assertEquals(125, h.top())
        assertTrue("${h.phone.scrolls.size}", h.phone.scrolls.size in 1..3)
    }

    @Test fun `with stories blocked too, nothing is free and nothing scrolled`() {
        val h = Harness(blocked(Section.INSTAGRAM_FEED, Section.INSTAGRAM_STORIES)).start()
        h.phone.sections = listOf(feed(451))
        h.open(); h.pass(5_000)
        assertEquals(125, h.top())
        h.phone.sections = listOf(feed(251))
        assertEquals(listOf(125), h.scroll())
        assertEquals(0, h.phone.scrolls.size)
    }
}
