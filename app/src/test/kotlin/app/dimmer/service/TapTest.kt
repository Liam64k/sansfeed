package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Following only: the app's own way out is pressed, at most three times for one stay, and never without being sure. */
class TapTest {
    private val following = blocked(INSTAGRAM_SUGGESTED)

    private fun onSuggested(settings: AppSettings = following) = Harness(settings).start().apply { phone.sections = listOf(SUGGESTED) }

    @Test fun `an app that opens on its suggested feed is switched to following at once`() {
        val h = onSuggested()
        h.phone.switchesWhenTapped()
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.taps)
        assertEquals(listOf(FOLLOWING_TAB), h.phone.tapsTried)
        assertTrue("${h.phone.tapTimes}", h.phone.tapTimes.single() <= 200)
        assertTrue("Nothing flashes up", h.cover.log.isEmpty())
        assertEquals(0, h.phone.backs)
    }

    @Test fun `it works without any reported change as well`() {
        val h = onSuggested()
        h.phone.onTap = { h.phone.sections = emptyList() }
        h.open(); h.pass(10_000)
        assertEquals(1, h.phone.taps)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `an app that ignores it gets three taps and then a cover that stays`() {
        val h = onSuggested()
        h.open(); h.play(60_000)
        assertEquals(3, h.phone.taps)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
        assertTrue("${h.phone.tapTimes}", h.phone.tapTimes.zipWithNext { a, b -> b - a }.min() >= 600)
        assertTrue("${h.phone.tapTimes}", h.phone.tapTimes.last() <= 5_000)
        // Without a change it stays as it is, too.
        h.pass(60_000)
        assertEquals(3, h.phone.taps)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `an app whose choice is in a menu is switched in two steps`() {
        val h = Harness(following).start()
        h.phone.sections = listOf(SUGGESTED.copy(tap = MENU))
        h.phone.needsTwoSteps()
        h.open(); h.play(10_000)
        assertEquals(listOf(MENU, FOLLOWING_ROW), h.phone.tapsTried)
        assertEquals(2, h.phone.taps)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `the menu may open in a window of its own`() {
        val h = Harness(following).start()
        h.phone.sections = listOf(SUGGESTED.copy(tap = MENU))
        h.phone.onTap = {
            if (it == MENU) {
                h.phone.sections = listOf(SUGGESTED.copy(tap = FOLLOWING_ROW))
                h.phone.windows = listOf(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
            } else {
                h.phone.sections = emptyList()
                h.phone.windows = listOf(app(INSTAGRAM))
            }
            h.session.onWindows()
        }
        h.open(); h.play(10_000)
        assertEquals(listOf(MENU, FOLLOWING_ROW), h.phone.tapsTried)
    }

    @Test fun `with nothing to press the suggested feed is covered`() {
        val h = Harness(following).start()
        h.phone.sections = listOf(SUGGESTED.copy(tap = null))
        h.open(); h.play(5_000)
        assertEquals(0, h.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
        // Once there is something to press, the cover makes way for it.
        h.phone.switchesWhenTapped()
        h.show(SUGGESTED); h.play(5_000)
        assertEquals(1, h.phone.taps)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a target that is gone when it should be pressed isn't pressed, and three misses are enough`() {
        val h = Harness(following).start()
        // It moves each time after the page has been read.
        fun place(left: Int) = SUGGESTED.copy(tap = FOLLOWING_TAB.copy(bounds = FOLLOWING_TAB.bounds.copy(left = left)))
        h.phone.sections = listOf(place(0))
        h.phone.duringRead = { h.phone.sections = listOf(place(h.phone.reads.size)) }
        h.open(); h.play(60_000)
        assertEquals(0, h.phone.taps)
        assertEquals(3, h.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }

    @Test fun `going back to the suggested feed later is answered again`() {
        val h = onSuggested()
        h.phone.switchesWhenTapped()
        h.open(); h.play(5_000)
        repeat(4) { h.show(SUGGESTED); h.play(3_000) }
        assertEquals(5, h.phone.taps)
    }

    @Test fun `losing sight of the feed for a moment gives no new taps`() {
        val h = Harness(following).start()
        h.open(); h.play(1_000)
        repeat(20) {
            h.show(SUGGESTED); h.play(700)
            h.show(); h.play(700)
        }
        assertEquals(3, h.phone.taps)
    }

    @Test fun `only a read from after the last tap leads to the next one`() {
        val h = onSuggested()
        h.open(); h.play(3_000)
        for (tap in h.phone.tapTimes.drop(1)) {
            val before = h.phone.tapTimes.last { it < tap }
            assertTrue(h.phone.reads.any { it in before + 600..tap })
        }
    }

    @Test fun `on a slow phone the next tap waits until the last one had time to work`() {
        val h = onSuggested()
        h.phone.tapTakes = 1_400
        // The app needs a moment after the press as well.
        h.phone.onTap = { h.phone.onTap = {}; pressed = h.now() }
        h.open()
        while (pressed == 0L && h.now() < 20_000) h.play(50)
        h.play(400)
        h.show(); h.play(10_000)
        assertEquals("${h.phone.tapsTried}", 1, h.phone.tapsTried.size)
    }
    private var pressed = 0L

    @Test fun `ringing, typing, the shade, a dialog, a window on top and split screen get no tap`() {
        val typing = arrayOf(app(INSTAGRAM), keyboard())
        val places = mapOf(
            "typing" to typing,
            "shade" to arrayOf(shade(), app(INSTAGRAM, focused = false)),
            "permission" to arrayOf(app("com.google.android.permissioncontroller", layer = 2), app(INSTAGRAM, focused = false)),
            "dialer on top" to arrayOf(app(INSTAGRAM), app(DIALER, layer = 2, focused = false)),
            "split screen" to arrayOf(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)),
            "no focus" to arrayOf(app(INSTAGRAM, focused = false)),
            "other overlay" to arrayOf(ownOverlay(), app(INSTAGRAM, focused = false)),
        )
        for ((what, windows) in places) {
            val h = Harness(following).start()
            h.open(); h.pass(5_000)
            h.windows(*windows)
            h.show(SUGGESTED); h.play(5_000); h.pass(5_000)
            assertEquals(what, 0, h.phone.tapsTried.size)
            if (what == "split screen") assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
            h.phone.switchesWhenTapped()
            h.open(); h.play(1_500)
            assertEquals("After $what", 1, h.phone.taps)
        }
        val h = Harness(following).start()
        h.open(); h.pass(5_000)
        h.phone.ringing = true
        h.show(SUGGESTED); h.play(5_000)
        assertEquals("ringing", 0, h.phone.tapsTried.size)
        h.phone.ringing = false
        h.phone.switchesWhenTapped()
        h.play(1_500)
        assertEquals(1, h.phone.taps)
    }

    @Test fun `the app is left while its screen is read`() {
        val h = Harness(following).start()
        h.open(); h.pass(5_000)
        h.phone.duringRead = { h.phone.windows = listOf(app(YOUTUBE)) }
        h.show(SUGGESTED); h.pass(5_000)
        assertEquals(0, h.phone.tapsTried.size)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `Android's window list is out of date when it is about to press`() {
        val h = Harness(following).start()
        h.open(); h.pass(5_000)
        h.phone.windowsWhenFresh = listOf(app(DIALER))
        h.show(SUGGESTED); h.pass(5_000)
        assertEquals(0, h.phone.tapsTried.size)
    }

    @Test fun `the page changes while it is read`() {
        val h = Harness(following).start()
        h.open(); h.pass(5_000)
        h.phone.duringRead = {
            h.phone.duringRead = {}
            h.show() // Copied already, but now messages are open.
        }
        h.show(SUGGESTED); h.pass(2_000)
        assertEquals(0, h.phone.tapsTried.size)
    }

    /** The thread that presses can still be busy. Whatever happens until then has to stop it. */
    @Test fun `a tap that still waits is dropped when it is no longer right`() {
        val reasons = mapOf<String, (Harness) -> Unit>(
            "allowed" to { it.change { AppSettings() } },
            "left" to { it.open(LAUNCHER) },
            "ringing" to { it.phone.ringing = true; it.session.onClockOrCallChanged() },
            "a dialog" to { it.windows(app("com.google.android.permissioncontroller", layer = 2), app(INSTAGRAM, focused = false)) },
            "typing" to { it.windows(app(INSTAGRAM), keyboard()) },
            "another page" to { it.session.onWindows(fresh = true) },
            "turned" to { it.session.onScreenChanged() },
            "paused" to { it.settings.value = it.settings.value.copy(enabled = false); it.pass(0) },
        )
        for ((why, happens) in reasons) {
            val h = Harness(following).start()
            h.open(); h.pass(5_000)
            h.phone.duringRead = { h.holdReader() }
            h.show(SUGGESTED); h.pass(200)
            assertTrue(why, h.phone.reads.last() >= 5_000)
            assertEquals("Waiting, $why", 0, h.phone.tapsTried.size)
            h.phone.duringRead = {}
            happens(h)
            h.letReaderGo(); h.pass(0)
            assertEquals(why, 0, h.phone.tapsTried.size)
        }
    }

    @Test fun `it stops at once when following only is switched off, and starts when it is switched on`() {
        val h = onSuggested()
        h.open(); h.play(500)
        assertEquals(1, h.phone.taps)
        h.change { AppSettings() }
        h.play(20_000)
        assertEquals(1, h.phone.taps)
        assertTrue(h.cover.areas.isEmpty())
        val fresh = onSuggested(AppSettings())
        fresh.phone.switchesWhenTapped()
        fresh.open(); fresh.pass(20_000)
        assertEquals(0, fresh.phone.tapsTried.size)
        fresh.change { following }
        fresh.pass(1_000)
        assertEquals("On a page where nothing moves", 1, fresh.phone.taps)
    }

    @Test fun `switching it off takes its cover down at once`() {
        val h = onSuggested()
        h.open(); h.play(10_000)
        assertTrue(h.cover.areas.isNotEmpty())
        h.change { AppSettings() }
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a page to go back from comes first, and a covered feed needs no tap`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS)).start()
        h.open(); h.pass(5_500)
        h.phone.onBack = { h.show() }
        h.show(SUGGESTED, REELS); h.play(5_000)
        assertEquals(1, h.phone.backs)
        assertEquals(0, h.phone.tapsTried.size)

        val covered = Harness(blocked(INSTAGRAM_SUGGESTED, INSTAGRAM_FEED)).start()
        covered.phone.sections = listOf(FEED, SUGGESTED)
        covered.open(); covered.play(5_000)
        assertEquals(0, covered.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_FEED), covered.cover.sections)
    }

    @Test fun `messages, search and other pages are never touched`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS, INSTAGRAM_EXPLORE)).start()
        h.open(); h.play(60_000)
        assertEquals(0, h.phone.tapsTried.size + h.phone.backs)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `an app that refuses the press doesn't end the session`() {
        val h = onSuggested()
        h.phone.onTap = { throw SecurityException("access withdrawn") }
        h.open(); h.play(10_000)
        assertEquals(3, h.phone.taps)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    // A menu in between, as on Instagram

    private val menuOpen = SUGGESTED.copy(region = null, tap = FOLLOWING_ROW)

    /** Shows [sections] in a window that lies over the app, or in the app's own one again. */
    private fun Harness.window(open: Boolean, vararg sections: app.dimmer.core.screen.Detection) {
        phone.sections = sections.toList()
        phone.windowClass = if (open) null else "MainActivity"
        phone.windows = if (open) listOf(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false)) else listOf(app(INSTAGRAM))
        session.onWindows()
    }

    private fun withMenu(onRow: Harness.() -> Unit, onTitle: Harness.() -> Unit = { window(true, menuOpen) }): Harness {
        val h = Harness(following).start()
        h.phone.sections = listOf(SUGGESTED.copy(tap = MENU))
        h.phone.onTap = { if (it == MENU) h.onTitle() else h.onRow() }
        h.phone.onBack = { h.window(false, SUGGESTED.copy(tap = MENU)) }
        return h
    }

    @Test fun `a menu that the user opens is left alone`() {
        val h = Harness(following).start()
        h.open(); h.pass(10_000)
        h.window(true, menuOpen); h.play(20_000)
        assertEquals(0, h.phone.tapsTried.size + h.phone.backs)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `closing Dimmer's menu and opening another one at once gets no press`() {
        val h = withMenu(onRow = {})
        h.phone.onTap = { h.window(true, menuOpen); h.phone.sections = emptyList() } // Still empty.
        h.open(); h.play(250)
        assertEquals(listOf(MENU), h.phone.tapsTried)
        h.window(false); h.play(700)
        h.window(true, menuOpen); h.play(3_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `another page that opens instead of the menu is no menu to close`() {
        val h = withMenu(onRow = {}, onTitle = { window(true); phone.windowClass = "ModalActivity" })
        h.open(); h.play(20_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `a dialog that opens instead of the menu is left alone`() {
        val h = withMenu(onRow = {}, onTitle = { window(true) })
        h.open(); h.play(20_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `a menu without the row is closed once, and then the feed is covered`() {
        val h = withMenu(onRow = {}, onTitle = { window(true, menuOpen.copy(tap = null)) })
        h.open(); h.play(20_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
        assertEquals(1, h.phone.backs)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }

    @Test fun `closing a menu that Android refuses at first is tried again, three times at most`() {
        for (always in listOf(false, true)) {
            val h = withMenu(onRow = {}, onTitle = { window(true, menuOpen.copy(tap = null)) })
            h.phone.refusesBack = true
            h.open()
            while (h.phone.refused.isEmpty() && h.now() < 20_000) h.play(50)
            h.phone.refusesBack = always
            h.play(20_000)
            assertEquals(if (always) 3 else 1, h.phone.refused.size)
            assertEquals(if (always) 0 else 1, h.phone.backs)
        }
    }

    @Test fun `a menu that ignores the press is closed as well`() {
        val h = withMenu(onRow = {})
        h.open(); h.play(30_000)
        assertEquals(listOf(MENU, FOLLOWING_ROW, FOLLOWING_ROW), h.phone.tapsTried)
        assertEquals(1, h.phone.backs)
        assertEquals("Nothing in it worked", setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }

    @Test fun `opening the menu always leaves a press for the row in it`() {
        val h = withMenu(onRow = { window(false) })
        // The title moves twice before it can be pressed.
        fun moved(by: Int) = SUGGESTED.copy(tap = MENU.copy(bounds = MENU.bounds.copy(left = by)))
        var reads = 0
        h.phone.sections = listOf(moved(0))
        h.phone.duringRead = { if (++reads <= 2 && h.phone.taps == 0) h.phone.sections = listOf(moved(reads)) }
        h.open(); h.play(20_000)
        val last = h.phone.tapsTried.last()
        assertTrue("A menu is never left open: ${h.phone.tapsTried}", last == FOLLOWING_ROW || h.phone.windows.size == 1)
    }

    @Test fun `when the other feed opens in the same place it isn't covered`() {
        val h = withMenu(onRow = { window(false, SUGGESTED.copy(tap = MENU)) })
        h.open(); h.play(30_000)
        assertEquals(listOf(MENU, FOLLOWING_ROW), h.phone.tapsTried)
        assertTrue(h.cover.log.isEmpty())
        // Its title scrolls away, and the bar with it.
        h.show(SUGGESTED.copy(tap = null)); h.play(5_000)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `going back from the other feed shows a cover, and no menu again`() {
        val h = withMenu(onRow = { window(false) })
        h.open(); h.play(10_000)
        assertTrue(h.cover.log.isEmpty())
        h.show(SUGGESTED.copy(tap = MENU)); h.play(10_000)
        assertEquals(2, h.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }

    @Test fun `nothing flashes up while the app still changes to the other feed`() {
        val h = withMenu(onRow = { window(false, SUGGESTED.copy(tap = MENU)) })
        h.open()
        while (h.phone.tapsTried.size < 2 && h.now() < 20_000) h.play(50)
        h.play(500)
        h.show(); h.play(5_000)
        assertTrue("${h.cover.log}", h.cover.log.isEmpty())
    }

    @Test fun `a read with gaps never leads to a press`() {
        val h = onSuggested()
        h.phone.hasGaps = true
        h.open(); h.play(20_000)
        assertEquals(0, h.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }
}
