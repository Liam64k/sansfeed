package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page that AppSession tells the overlay, on which the colour of a hidden button depends. */
class PageNumberAttackTest {
    /** A page with its open tab. [extra] lies in the page. */
    private fun page(name: String, tab: Int, vararg extra: ScreenNode) = ScreenNode(
        bounds = SCREEN,
        children = listOf(ScreenNode(viewId = name, bounds = VIDEO, children = extra.toList())) +
            List(5) { ScreenNode(viewId = "tab_$it", bounds = Bounds(it * 216, 2211, it * 216 + 216, 2337), selected = it == tab) } +
            List(40) { ScreenNode() },
    )

    private fun hidden(first: ScreenNode) = Harness(blocked(INSTAGRAM_REELS_BUTTON)).start().apply {
        phone.sections = listOf(REELS_BUTTON)
        phone.screen = first
        open(); play(5_000)
        assertEquals(setOf(INSTAGRAM_REELS_BUTTON), cover.sections)
    }

    private fun Harness.goTo(page: ScreenNode, millis: Long = 3_000): Int {
        phone.screen = page
        play(millis)
        return cover.pages.last()
    }

    private val camera = page("camera", 2)
    private val chats = page("chats", 1)

    @Test fun `each tab has its own number, also when it is open again`() {
        val h = hidden(camera)
        val first = h.cover.pages.last()
        assertNotEquals(0, first)
        val second = h.goTo(chats)
        assertNotEquals(first, second)
        assertEquals(first, h.goTo(camera))
        assertEquals(second, h.goTo(chats))
    }

    @Test fun `another tab is told soon`() {
        val h = hidden(camera)
        val first = h.cover.pages.last()
        assertNotEquals(first, h.goTo(chats, millis = 500))
    }

    @Test fun `a tab that can only be read with gaps doesn't have the number of the one before`() {
        val h = hidden(camera)
        val first = h.cover.pages.last()
        h.phone.hasGaps = true
        assertNotEquals("after 10 seconds on another tab", first, h.goTo(chats, millis = 10_000))
    }

    @Test fun `a page that still loads belongs to the page before, and then to its own`() {
        fun plain(vararg names: String) = ScreenNode(bounds = SCREEN, children = names.map { ScreenNode(viewId = it, bounds = VIDEO) } + List(40) { ScreenNode() })
        val h = hidden(plain("frame", "camera"))
        val first = h.cover.pages.last()
        assertEquals(first, h.goTo(plain("frame")))
        val second = h.goTo(plain("frame", "chats"))
        assertNotEquals(first, second)
        h.goTo(plain("frame"))
        assertEquals(first, h.goTo(plain("frame", "camera")))
        assertEquals(second, h.goTo(plain("frame", "chats")))
    }

    /** Every new number costs up to two pictures, and twenty a minute are all there are. */
    @Test fun `a like on a video isn't another page`() {
        fun video(liked: Boolean) = page("videos", 0, ScreenNode(viewId = "like_button", bounds = Bounds(950, 1200, 1050, 1300), selected = liked))
        val h = hidden(video(false))
        val before = h.cover.pages.size
        repeat(10) { h.goTo(video(it % 2 == 0), millis = 1_000) }
        assertTrue("${h.cover.pages.size - before} other pages", h.cover.pages.size == before)
    }

    /** A video that loads, a bar that comes and goes. */
    @Test fun `a page whose large parts come and go doesn't change its number all the time`() {
        val player = ScreenNode(viewId = "player", bounds = VIDEO)
        val h = hidden(page("videos", 0, player))
        val before = h.cover.pages.size
        repeat(20) { h.goTo(if (it % 2 == 0) page("videos", 0) else page("videos", 0, player), millis = 500) }
        assertTrue("${h.cover.pages.size - before} changes in 10 s", h.cover.pages.size - before <= 4)
    }
}
