package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feed is blocked and Stories aren't, so the row of stories at the top of the feed stays free. */
class StoriesRowTest {
    private val list = Bounds(0, 125, 1080, 2200)
    private val row = Bounds(0, 125, 1080, 451)
    private fun feed(rowEnds: Int) = FEED.copy(region = list.copy(top = rowEnds), whole = list, spares = Section.INSTAGRAM_STORIES)

    private fun covered(): Harness {
        val h = Harness(blocked(Section.INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(feed(451))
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
