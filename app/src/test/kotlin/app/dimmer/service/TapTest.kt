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
        assertEquals("The page says it all", 0, h.notices.size)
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
        while (pressed == 0L) h.play(50)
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
}
