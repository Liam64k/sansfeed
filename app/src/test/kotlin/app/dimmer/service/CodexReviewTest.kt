package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Findings of an independent review of version 3: evidence that was too old, or too weak, to press something. */
class CodexReviewTest {
    private fun inApp(settings: AppSettings = blocked(INSTAGRAM_REELS)) =
        Harness(settings).start().also { it.phone.sections = listOf(FEED); it.open(); it.pass(5_200) }

    @Test fun `a Home button from a slow search isn't kept for a later visit to the page`() {
        val h = inApp()
        h.phone.tapTakes = 600
        // It is found, but they leave before the read that follows.
        h.phone.duringRead = {
            if (h.phone.tapsTried.size == 1) {
                h.phone.duringRead = {}
                h.phone.sections = listOf(FEED)
                h.detected = h.phone.sections
            }
        }
        h.show(REELS_WITH_HOME); h.play(5_000)
        assertEquals(listOf(1, 0), listOf(h.phone.tapsTried.size, h.phone.taps))
        h.phone.tapTakes = 0
        h.show(REELS_WITH_HOME); h.play(300)
        assertEquals("Looked for again", listOf(2, 1), listOf(h.phone.tapsTried.size, h.phone.taps))
    }

    // Following only: the menu

    private val withTitle = SUGGESTED.copy(tap = MENU)
    private val menuRow = SUGGESTED.copy(region = null, tap = FOLLOWING_ROW)

    /** Dimmer has pressed the title, and no menu came. */
    private fun pressedTitle() = Harness(blocked(INSTAGRAM_SUGGESTED)).start().apply {
        phone.sections = listOf(withTitle)
        phone.onTap = { if (it == MENU) phone.sections = emptyList() }
        open()
        while (phone.tapsTried.isEmpty() && now() < 10_000) play(50)
        assertEquals(listOf(MENU), phone.tapsTried)
    }

    private fun Harness.menu(id: Int) {
        phone.sections = listOf(menuRow)
        phone.windowClass = null
        windows(app(INSTAGRAM, layer = 2, id = id), app(INSTAGRAM, focused = false))
    }

    @Test fun `a menu that comes too late isn't Dimmer's, also when nothing could be read until then`() {
        for (sameWindow in listOf(true, false)) {
            val h = pressedTitle()
            h.phone.readable = false
            h.play(6_000)
            h.phone.readable = true
            if (sameWindow) h.show(menuRow) else h.menu(77)
            h.play(5_000)
            assertEquals("same window: $sameWindow", listOf(MENU), h.phone.tapsTried)
            assertEquals(0, h.phone.backs)
        }
    }

    @Test fun `only the next window after the press can be Dimmer's menu`() {
        val h = pressedTitle()
        // Its menu opens and is closed before it could be read, and then they open another one.
        h.phone.readable = false
        h.menu(77); h.play(300)
        h.open(); h.play(300)
        h.phone.readable = true
        h.menu(78); h.play(4_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `on another page of the same window a menu isn't Dimmer's either`() {
        val h = pressedTitle()
        h.phone.readable = false
        repeat(2) { h.session.onWindows(fresh = true); h.play(300) }
        h.phone.readable = true
        h.show(menuRow); h.play(4_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
    }

    @Test fun `when the press brought no menu, one that is opened a little later is theirs`() {
        val h = pressedTitle()
        h.play(2_000)
        h.menu(77); h.play(5_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
    }

    // Leaving a page

    @Test fun `a detector that switches between two pages doesn't lead to press after press`() {
        for (every in listOf(200L, 300L, 450L)) {
            val h = inApp()
            var worst = 0
            repeat((MINUTE / every / 2).toInt()) { h.show(REELS_WITH_HOME); h.play(every); h.show(FEED); h.play(every) }
            for (from in h.phone.tapTimes) worst = maxOf(worst, h.phone.tapTimes.count { it in from until from + 10_000 })
            assertTrue("$every: $worst in 10 s", worst <= 12)
            assertTrue("$every: ${h.phone.taps} in a minute", h.phone.taps <= 20)
            assertEquals(0, h.phone.backs + h.phone.homes)
        }
    }

    @Test fun `a page that opens takes away what was known before it, so Back waits for two reads of the new one`() {
        for (after in listOf(50L, 100L, 140L)) {
            val h = inApp()
            h.show(REELS); h.play(after)
            // They go to a profile. The video can still be seen while it slides in.
            h.session.onWindows(fresh = true); h.play(130)
            h.show(); h.play(3_000)
            assertEquals("after $after ms", 0, h.phone.backs)
        }
    }

    @Test fun `also on a page that was open for long, unless new windows are reported all the time`() {
        val h = inApp()
        h.phone.ringing = true
        h.show(REELS); h.play(5_000)
        h.phone.ringing = false
        h.session.onWindows(fresh = true); h.play(130)
        assertEquals(0, h.phone.backs)
        h.play(300)
        assertEquals(1, h.phone.backs)
    }
}
