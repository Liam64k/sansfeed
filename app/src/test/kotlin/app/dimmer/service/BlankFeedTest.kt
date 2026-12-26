package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.screen.Escape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A blocked feed that was empty before is empty again as soon as it is back, and doesn't show itself in between. */
class BlankFeedTest {
    private val feed = setOf(INSTAGRAM_FEED)

    private fun onFeed() = Harness(blocked(INSTAGRAM_FEED)).apply {
        phone.sections = listOf(FEED)
        start(); open(); play(6_000)
        assertEquals(feed, cover.sections)
    }

    private val over = mapOf(
        "the shade" to arrayOf(shade(), app(INSTAGRAM, focused = false)),
        "a dialog of the app" to arrayOf(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false)),
        "a permission question" to arrayOf(app("com.google.android.permissioncontroller", layer = 2), app(INSTAGRAM, focused = false)),
        "a list of windows that is empty for a moment" to arrayOf(),
    )

    private fun Harness.away(windows: Array<WindowFacts>, millis: Long = 5_000) {
        phone.sections = emptyList()
        windows(*windows); pass(millis)
        assertTrue(cover.areas.isEmpty())
        cover.log.clear()
    }

    /** Without the moment that a read takes. */
    private fun Harness.back() {
        phone.windows = listOf(app(INSTAGRAM))
        session.onWindows()
    }

    @Test fun `after something over the app it is empty before the page has been read`() {
        for ((what, windows) in over) for (millis in listOf(100L, 5_000L, MINUTE)) {
            val h = onFeed()
            h.away(windows, millis)
            h.phone.sections = listOf(FEED)
            h.back()
            assertEquals(what, feed, h.cover.sections)
            h.play(5_000); h.pass(20_000)
            assertEquals("$what: ${h.cover.log}", listOf(feed), h.cover.log)
        }
    }

    @Test fun `when another page is there instead it goes with the first read`() {
        for ((what, windows) in over) {
            val h = onFeed()
            h.away(windows)
            h.back()
            h.pass(110)
            assertTrue(what, h.cover.areas.isEmpty())
            h.play(5_000)
            assertTrue("$what: ${h.cover.log}", h.cover.log.size <= 2)
        }
    }

    @Test fun `it isn't put back when it can't be checked for long`() {
        val h = onFeed()
        h.away(over.getValue("the shade"))
        h.phone.readable = false
        h.back()
        h.pass(1_300)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `it isn't put back when it is allowed by then, or when the phone was turned`() {
        val allowed = onFeed()
        allowed.away(over.getValue("the shade"))
        allowed.change { AppSettings() }
        allowed.back()
        assertTrue(allowed.cover.areas.isEmpty())

        val turned = onFeed()
        turned.away(over.getValue("the shade"))
        turned.session.onScreenChanged()
        turned.phone.readable = false
        turned.back()
        assertTrue(turned.cover.areas.isEmpty())
    }

    @Test fun `it never comes over another app`() {
        val h = onFeed()
        h.away(over.getValue("a dialog of the app"))
        h.windows(app(CHROME)); h.pass(1_000)
        h.windows(app(DIALER)); h.pass(1_000)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `from another tab it is empty within a quarter of a second, also while things move there`() {
        for (offset in 0L..300L step 20) {
            val h = onFeed()
            h.show(); h.play(6_000 + offset, step = 20)
            assertTrue(h.cover.areas.isEmpty())
            h.show(FEED)
            val from = h.now()
            while (h.cover.areas.isEmpty() && h.now() < from + 5_000) h.play(10, step = 10)
            assertTrue("${h.now() - from} ms", h.now() - from <= 260)
        }
    }

    @Test fun `losing it while scrolling never shows it`() {
        val h = Harness(blocked(INSTAGRAM_FEED))
        h.phone.screen = pageWith("sticky_header_list")
        h.phone.sections = listOf(FEED)
        h.start(); h.open(); h.play(6_000)
        h.cover.log.clear()
        repeat(20) {
            h.show(); h.play(1_000)
            h.show(FEED); h.play(300)
        }
        assertTrue("${h.cover.log}", h.cover.log.isEmpty())
    }

    @Test fun `reads that are cut short, have gaps or fail don't show it`() {
        val reasons = mapOf<String, (Harness, Boolean) -> Unit>(
            "cut short" to { h, bad -> h.phone.complete = !bad },
            "gaps" to { h, bad -> h.phone.hasGaps = bad },
            "failed" to { h, bad -> h.phone.readable = !bad },
        )
        for ((why, set) in reasons) {
            val h = onFeed()
            h.cover.log.clear()
            repeat(10) {
                set(h, true); h.show(); h.play(900)
                set(h, false); h.show(FEED); h.play(300)
            }
            assertTrue("$why: ${h.cover.log}", h.cover.log.isEmpty())
        }
    }

    @Test fun `it isn't gone when only Android's copy lacks it for a moment`() {
        val h = onFeed()
        h.cover.log.clear()
        h.phone.sectionsRemembered = emptyList()
        h.play(5_000)
        assertTrue("${h.cover.log}", h.cover.log.isEmpty())
    }

    @Test fun `on another known page it goes with the first read, on any other page with the second`() {
        for (still in listOf(false, true)) {
            val known = onFeed()
            if (still) known.pass(20_000) else known.play(1_030)
            known.show(REELS); known.pass(250)
            val times = mutableListOf<Long>()
            assertTrue("still: $still", known.cover.areas.isEmpty())
            val unknown = onFeed()
            if (still) unknown.pass(20_000) else unknown.play(1_030)
            unknown.show()
            val from = unknown.now()
            while (unknown.cover.areas.isNotEmpty() && unknown.now() < from + 5_000) unknown.pass(10)
            times += unknown.now() - from
            assertTrue("still: $still: $times", times.max() <= 360)
        }
    }

    // Reels stands for a slow page that is covered.

    private fun onSlowPage(page: SlowPage) = Harness(blocked(INSTAGRAM_REELS)).apply {
        reelsEscape = Escape.COVER
        phone.page = page
        start(); open(); pass(10_000)
        assertTrue(cover.blank.isNotEmpty())
        cover.log.clear()
    }

    @Test fun `on a slow phone it stays empty until the read after the shade is done`() {
        val h = onSlowPage(SlowPage(400, 6))
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(5_000)
        h.phone.page!!.forget()
        h.cover.log.clear()
        h.back()
        h.pass(20_000)
        assertTrue("${h.cover.log}", h.cover.log.isNotEmpty() && h.cover.log.all { INSTAGRAM_REELS in it })
    }

    @Test fun `on a slow phone one read is enough after another tab, although the page keeps changing`() {
        val slow = SlowPage(100, 6)
        val h = onSlowPage(slow)
        h.phone.page = SlowPage(20, 0, hasSection = false)
        h.play(5_000)
        assertTrue(h.cover.blank.isEmpty())
        h.phone.page = slow
        val from = h.now()
        while (h.cover.blank.isEmpty() && h.now() < from + 10_000) { slow.forget(); h.session.onContent(INSTAGRAM); h.pass(50) }
        assertTrue("${h.now() - from} ms", h.now() - from <= 950)
    }
}
