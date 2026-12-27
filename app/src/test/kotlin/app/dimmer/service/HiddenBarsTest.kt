package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.SectionMode
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.without
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A feed that was scrolled before it was blocked has put its bars away. Covered like that, it would have no way out. */
class HiddenBarsTest {
    private val hidden = FEED.copy(barsHidden = true)
    private val withStrip = FEED.region!!.run { copy(bottom = bottom - 168) }

    private fun Harness.regions() = cover.areas.map { it.region }

    /** They are reading the feed when the block starts. */
    private fun scrolled(before: Harness.() -> Unit = {}): Harness = Harness(AppSettings()).start().apply {
        phone.sections = listOf(hidden)
        open(); pass(5_200)
        before()
        change { AppSettings(mapOf(INSTAGRAM_FEED to SectionMode.BLOCK)) }
    }

    @Test fun `scrolling back once brings the bars, and then the whole feed is covered`() {
        for (busy in listOf(true, false)) {
            val h = scrolled { phone.onScroll = { show(FEED) } }
            if (busy) h.play(1_000) else h.pass(1_000)
            assertEquals(1, h.phone.scrolls.size)
            assertEquals(listOf(FEED.region), h.regions())
            assertEquals("Never with the bars away", 1, h.cover.log.size)
            h.play(20_000)
            assertEquals(1, h.phone.scrolls.size)
        }
    }

    @Test fun `when they don't come after two tries, or there is no list, a strip at the bottom stays free`() {
        for (hasList in listOf(true, false)) {
            val h = scrolled { phone.hasList = hasList }
            h.play(1_500)
            assertEquals(listOf(withStrip), h.regions())
            h.play(60_000); h.pass(MINUTE)
            assertEquals(if (hasList) 2 else 0, h.phone.scrolls.size)
            assertEquals(listOf(withStrip), h.regions())
            // The user scrolled in the strip.
            h.show(FEED); h.play(500)
            assertEquals(listOf(FEED.region), h.regions())
            h.show(hidden); h.play(5_000)
            assertEquals(listOf(withStrip), h.regions())
            assertEquals(if (hasList) 2 else 0, h.phone.scrolls.size)
            assertEquals(0, h.phone.backs + h.phone.homes + h.phone.taps)
        }
    }

    @Test fun `the next visit may scroll again`() {
        val h = scrolled()
        h.play(5_000)
        h.open(LAUNCHER); h.pass(1_000)
        h.phone.onScroll = { h.show(FEED) }
        h.open(); h.play(2_000)
        assertEquals(3, h.phone.scrolls.size)
        assertEquals(listOf(FEED.region), h.regions())
    }

    @Test fun `around a small player only the end of the page stays free, not a strip above the player`() {
        val end = FEED.region!!.bottom
        for (player in listOf(Bounds(540, end - 900, 1060, end - 600), Bounds(540, end - 300, 1060, end - 8))) {
            val h = Harness(AppSettings()).start()
            h.phone.sections = listOf(hidden.copy(around = player))
            h.open(); h.pass(5_200)
            h.change { AppSettings(mapOf(INSTAGRAM_FEED to SectionMode.BLOCK)) }
            h.play(3_000)
            assertEquals("$player", withStrip.without(player).toSet(), h.regions().filterNot { it.isEmpty }.toSet())
        }
    }

    @Test fun `nothing is scrolled in a feed that is allowed, that has gone, while typing, or beside another app in use`() {
        val allowed = Harness(AppSettings()).start()
        allowed.phone.sections = listOf(hidden)
        allowed.open(); allowed.play(10_000)
        assertEquals(0, allowed.phone.scrolls.size)

        val gone = scrolled { show() }
        gone.play(5_000)
        assertTrue("${gone.phone.scrolls}", gone.phone.scrolls.isEmpty() && gone.cover.areas.isEmpty())

        val typing = scrolled { windows(app(INSTAGRAM), keyboard()) }
        typing.play(5_000)
        assertEquals(0, typing.phone.scrolls.size)
        assertTrue(typing.cover.areas.isNotEmpty())

        val beside = scrolled { windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)) }
        beside.play(5_000)
        assertEquals(0, beside.phone.scrolls.size)
        assertTrue(beside.cover.areas.isNotEmpty())
    }

    @Test fun `with something always missing in the page it is covered all the same`() {
        val h = scrolled { phone.hasGaps = true }
        h.play(3_000)
        assertEquals(listOf(withStrip), h.regions())
    }
}
