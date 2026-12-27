package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Following only on slow phones, with windows reported all the time, and with someone who does anything at any time. */
class FollowingWalkTest {
    private enum class Page { SUGGESTED, FOLLOWED, MENU, OTHER, OUTSIDE }

    /** Instagram as an app that remembers where it is. With [inPlace] its menu changes the feed on Home itself. */
    private inner class Instagram(private val inPlace: Boolean, private val known: Boolean = true) {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        var page = Page.OUTSIDE
            private set
        private var feed = Page.SUGGESTED
        private var scrolled = false
        private var window = 1
        var pageSince = 0L
            private set
        private var menuByDimmer = false

        init {
            h.phone.onTap = {
                when {
                    it == MENU -> { menuByDimmer = true; go(Page.MENU) }
                    page != Page.MENU || !menuByDimmer -> error("a press on $page")
                    else -> pick(Page.FOLLOWED)
                }
            }
            h.phone.onScroll = { scroll(false) }
            h.phone.onBack = { check(page == Page.MENU && menuByDimmer) { "Back on $page" }; go(feed) }
        }

        fun go(to: Page) {
            if (to != page) pageSince = h.now()
            page = to
            val home = if (inPlace) arrayOf(FEED) else emptyArray()
            val title = when { scrolled -> SUGGESTED.copy(escape = Escape.COVER, tap = null); page == Page.SUGGESTED -> SUGGESTED.copy(tap = MENU); else -> null }
            h.phone.sections = when (to) {
                Page.SUGGESTED -> listOfNotNull(FEED, title)
                Page.FOLLOWED -> if (inPlace) listOfNotNull(*home, title) else emptyList()
                Page.MENU -> listOf(SUGGESTED.copy(region = null, tap = FOLLOWING_ROW.takeIf { known }))
                else -> emptyList<Detection>()
            }
            h.phone.windowClass = if (to == Page.MENU) null else "MainActivity"
            h.phone.windows = when (to) {
                Page.MENU -> listOf(app(INSTAGRAM, Bounds(300, 190, 780, 500), layer = 2, id = 77), app(INSTAGRAM, focused = false, id = window))
                Page.OUTSIDE -> listOf(app(LAUNCHER))
                else -> listOf(app(INSTAGRAM, id = window))
            }
            h.session.onWindows()
        }

        fun pick(to: Page) { feed = to; scrolled = false; go(to) }
        fun openMenu() { menuByDimmer = false; go(Page.MENU) }
        fun scroll(away: Boolean) { scrolled = away && (inPlace || page == Page.SUGGESTED); go(page) }
        fun enter() = go(feed)
        fun restart() { window++; feed = Page.SUGGESTED; scrolled = false; go(feed) }
        val covered get() = h.cover.areas.isNotEmpty()
    }

    @Test fun `slow phones get there too, without a gap in the cover`() {
        for (takes in listOf(0L, 700L, 1_570L)) for (inPlace in listOf(false, true)) for (quiet in listOf(false, true)) {
            val what = "reads of $takes ms, in place $inPlace, quiet $quiet"
            val app = Instagram(inPlace)
            app.h.phone.readTakes = takes
            app.restart()
            if (quiet) app.h.pass(20_000) else app.h.play(20_000)
            assertEquals(what, Page.FOLLOWED, app.page)
            assertEquals(what, listOf(MENU, FOLLOWING_ROW), app.h.phone.tapsTried)
            assertEquals(what, listOf(setOf(INSTAGRAM_SUGGESTED), emptySet()), app.h.cover.log)
            println("FOLLOWING $what: covered at ${app.h.cover.firstShownAt!! - 10_000_000L} ms, there at ${app.h.phone.tapTimes.last()} ms")
        }
    }

    @Test fun `windows that are reported all the time change nothing`() {
        for (takes in listOf(0L, 700L)) {
            val app = Instagram(inPlace = true)
            app.h.phone.readTakes = takes
            app.restart()
            repeat(200) { app.h.session.onWindows(fresh = it % 3 == 0); app.h.play(100) }
            // A slow read is never sure enough to press while pages seem to open all the time. Then the feed is empty.
            val there = takes == 0L
            assertEquals("$takes", if (there) Page.FOLLOWED else Page.SUGGESTED, app.page)
            assertEquals("$takes", if (there) listOf(MENU, FOLLOWING_ROW) else emptyList(), app.h.phone.tapsTried)
            assertEquals("$takes: ${app.h.cover.log}", if (there) 2 else 1, app.h.cover.log.size)
        }
    }

    @Test fun `twenty seconds of scrolling in the followed feed are never covered`() {
        val app = Instagram(inPlace = true)
        app.restart(); app.h.play(5_000)
        val before = app.h.cover.log.size
        val random = Random(5)
        repeat(80) { app.scroll(random.nextInt(4) > 0); app.h.play(250) }
        assertEquals(before, app.h.cover.log.size)
    }

    /** Whatever they do: the followed feed is seen, the suggested one isn't, and Dimmer presses at most twice for each opening. */
    @Test fun `someone who goes anywhere at any time`() {
        for (seed in 1..150) {
            val random = Random(seed)
            val app = Instagram(inPlace = seed % 2 == 0, known = seed % 5 != 0)
            app.h.phone.readTakes = if (seed % 3 == 0) 300L else 0L
            var steps = emptyList<String>()
            var openings = 1
            app.restart()
            repeat(40) {
                val step = when (random.nextInt(9)) {
                    0 -> "other".also { if (app.page != Page.OUTSIDE) app.go(Page.OTHER) }
                    1, 2 -> "feed".also { if (app.page != Page.OUTSIDE) app.enter() }
                    3 -> "scroll".also { if (app.page in setOf(Page.SUGGESTED, Page.FOLLOWED) && !app.covered) app.scroll(random.nextBoolean()) }
                    4 -> "menu".also { if (app.page == Page.SUGGESTED) { app.scroll(false); app.openMenu() } }
                    5 -> "pick suggested".also { if (app.page == Page.MENU || app.page == Page.FOLLOWED) app.pick(Page.SUGGESTED) }
                    6 -> "pick followed".also { if (app.page == Page.MENU) app.pick(Page.FOLLOWED) }
                    7 -> "leave".also {
                        app.go(Page.OUTSIDE); val away = if (random.nextInt(3) == 0) 40_000L else 3_000L
                        app.h.pass(away); if (away > 30_000L) openings++; app.enter()
                    }
                    else -> "restart".also { app.go(Page.OUTSIDE); app.h.pass(1_000); app.restart(); openings++ }
                }
                steps = steps + step
                val waits = listOf(60L, 300L, 1_000L, 6_000L).random(random)
                var left = waits
                while (left > 0) {
                    app.h.play(minOf(left, 50L)); left -= 50L
                    val here = app.h.now() - app.pageSince
                    val what = "seed $seed, $steps, on ${app.page} for $here ms"
                    if (here > 1_500) when (app.page) {
                        Page.SUGGESTED -> assertTrue("The suggested feed is seen: $what", app.covered)
                        Page.FOLLOWED, Page.OTHER -> assertTrue("Covered: $what ${app.h.cover.areas}", !app.covered)
                        else -> Unit
                    }
                    assertTrue("${app.h.phone.taps} presses: $what", app.h.phone.taps <= 4 * openings)
                }
            }
        }
    }
}
