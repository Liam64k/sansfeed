package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A blocked page is left with the app's own Home button, or else Back, or else the phone's home. Each is pressed only a
 * few times for one stay, and never at the wrong app. The page is never covered.
 */
class BackTest {
    private val blockReels = blocked(Section.INSTAGRAM_REELS)

    // The app's own Home button

    @Test fun `the phone's home isn't pressed while another app is next to this one, which it would close too`() {
        val h = Harness(blockReels).start()
        h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false)); h.pass(5_200)
        h.show(REELS); h.play(60_000)
        assertEquals(2, h.phone.backs)
        assertEquals(0, h.phone.homes)
        val reads = h.phone.reads.size
        h.pass(60_000)
        assertTrue("${h.phone.reads.size - reads}", h.phone.reads.size - reads <= 3)
        h.phone.onHome = { h.open(LAUNCHER) }
        h.open(); h.play(2_000)
        assertEquals("Once the other app is gone", 1, h.phone.homes)
    }

    @Test fun `an app behind this one or a small pop-up over it doesn't stop the phone's home`() {
        for (other in listOf(app(CHROME, layer = 0, focused = false), app(CHROME, Bounds(500, 1200, 1060, 2100), layer = 2, focused = false))) {
            val h = Harness(blockReels).start()
            h.windows(app(INSTAGRAM), other); h.pass(5_200)
            h.show(REELS); h.play(10_000)
            assertEquals(1, h.phone.homes)
        }
    }

    @Test fun `a Back that Android refuses costs no try`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_200)
        h.phone.refusesBack = true
        h.phone.onBack = { h.show() }
        h.show(REELS); h.play(1_500)
        assertEquals(2, h.phone.refused.size)
        h.phone.refusesBack = false
        h.play(1_500)
        assertEquals(listOf(1, 0), listOf(h.phone.backs, h.phone.homes))
    }

    @Test fun `when Android goes on refusing Back, the phone's home follows after three times`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_200)
        h.phone.refusesBack = true
        h.phone.onHome = { h.open(LAUNCHER) }
        h.show(REELS); h.play(10_000)
        assertEquals(3, h.phone.refused.size)
        assertEquals(listOf(0, 1), listOf(h.phone.backs, h.phone.homes))
    }

    @Test fun `the phone's home that Android refuses is tried again soon, and then less and less often`() {
        for (events in listOf(true, false)) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_200)
            h.phone.refusesHome = true
            h.show(REELS)
            if (events) h.play(120_000) else h.pass(120_000)
            val waits = h.phone.refused.zipWithNext { a, b -> b - a }
            assertTrue("events: $events: $waits", waits[0] in 1_000..1_300 && waits[1] in 2_000..2_300)
            assertTrue("events: $events: $waits", h.phone.refused.size in 6..9 && waits.last() >= 30_000)
            h.phone.refusesHome = false
            h.phone.onHome = { h.open(LAUNCHER) }
            if (events) h.play(31_000) else h.pass(31_000)
            assertEquals(1, h.phone.homes)
        }
    }

    // Between the read and the press

    private fun onReels(): Harness = Harness(blockReels).start().apply {
        open(); pass(5_200)
        phone.screen = pageWith("clips_viewer_view_pager")
        phone.onTap = { assertEquals(setOf("clips_viewer_view_pager"), ScreenSnapshot(INSTAGRAM, null, SCREEN, true, phone.screen).landmarks()); show() }
    }

    @Test fun `a user who has gone on to another page isn't sent to Home, although the button is there`() {
        val h = onReels()
        h.phone.duringFind = {
            h.phone.duringFind = {}
            // No event has said so yet, and the tabs are the same.
            h.phone.screen = pageWith("profile_list")
        }
        h.show(REELS_WITH_HOME); h.pass(0)
        assertEquals(1, h.phone.tapsTried.size)
        h.phone.sections = emptyList()
        h.pass(10_000)
        assertEquals(0, h.phone.taps + h.phone.backs + h.phone.homes)
    }

    @Test fun `when they were only gone for a moment the button is pressed after one more read`() {
        val h = onReels()
        h.phone.duringFind = { h.phone.duringFind = { h.phone.screen = pageWith("clips_viewer_view_pager") }; h.phone.screen = pageWith("profile_list") }
        h.phone.duringRead = { if (h.phone.tapsTried.isNotEmpty()) h.phone.screen = pageWith("clips_viewer_view_pager") }
        h.show(REELS_WITH_HOME); h.play(300)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `large elements that change all the time don't keep a page open`() {
        val h = onReels()
        var count = 0
        h.phone.onTap = { h.show() }
        h.phone.duringRead = { h.phone.screen = pageWith("video_${count++}") }
        h.phone.duringFind = { h.phone.screen = pageWith("video_${count++}") }
        h.show(REELS_WITH_HOME); h.play(600)
        assertEquals(3, h.phone.tapsTried.size)
        assertEquals(1, h.phone.taps)
    }

    @Test fun `a playing video doesn't stop a press that takes a while`() {
        val h = onReels()
        h.phone.sections = listOf(REELS_WITH_HOME)
        h.phone.tapTakes = 400
        h.phone.onTap = { h.show() }
        h.session.onContent(INSTAGRAM); h.play(600)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `with the app's Home button in sight that is pressed at once, and nothing else`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_200)
        h.phone.onTap = { assertEquals(HOME_TAB, it); h.show() }
        h.show(REELS_WITH_HOME); h.pass(0)
        assertEquals(1, h.phone.homeTaps)
        h.pass(10_000)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs + h.phone.homes)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `a Home button that does nothing is pressed again and followed by two Backs and the phone's home`() {
        val h = Harness(blockReels).start()
        val log = mutableListOf<Pair<String, Long>>()
        h.phone.onTap = { log += "tap" to h.now() }
        h.phone.onBack = { log += "back" to h.now() }
        h.phone.onHome = { log += "home" to h.now(); h.open(LAUNCHER) }
        h.open(); h.pass(5_000); h.show(REELS_WITH_HOME); h.play(20_000)
        assertEquals(listOf("tap", "tap", "back", "back", "home"), log.map { it.first })
        val waits = log.map { it.second }.zipWithNext { a, b -> b - a }
        assertTrue("$waits", waits[0] in 500..700 && waits[1] in 1_700..1_900 && waits[2] in 1_400..1_700 && waits[3] in 1_400..1_700)
        assertEquals("Empty once the second press was needed", listOf(setOf(Section.INSTAGRAM_REELS), emptySet()), h.cover.log)
    }

    @Test fun `a Home button that the app doesn't let be pressed is tried twice, and Back waits a moment`() {
        val h = Harness(blockReels).start()
        h.phone.onTap = { throw SecurityException("access withdrawn") }
        h.phone.onBack = { h.show() }
        h.open(); h.pass(5_000)
        h.show(REELS_WITH_HOME); h.play(600)
        assertEquals(listOf(2, 0), listOf(h.phone.homeTaps, h.phone.backs))
        h.play(500)
        assertEquals(listOf(2, 1), listOf(h.phone.homeTaps, h.phone.backs))
    }

    @Test fun `a Home button that has moved is pressed in its new place`() {
        val h = Harness(blockReels).start()
        h.phone.onTap = { h.show() }
        h.open(); h.pass(5_000)
        h.phone.duringRead = {
            h.phone.duringRead = {}
            h.phone.sections = listOf(REELS.copy(tap = HOME_TAB.copy(bounds = Bounds(0, 2111, 216, 2237))))
        }
        h.show(REELS_WITH_HOME); h.play(300)
        assertEquals(listOf(1, 0), listOf(h.phone.taps, h.phone.backs))
    }

    @Test fun `a page that opens while the button is looked for costs no try and hardly any time`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.onTap = { h.show() }
        h.phone.tapTakes = 80
        h.show(REELS_WITH_HOME); h.pass(40)
        h.session.onWindows(fresh = true)
        h.pass(360)
        assertEquals(1, h.phone.taps)
        h.pass(5_000)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `it lands on a feed that is blocked as well, which is empty at once`() {
        val h = Harness(blocked(Section.INSTAGRAM_REELS, Section.INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.pass(5_250)
        h.phone.onTap = { h.show(FEED) }
        h.show(REELS_WITH_HOME); h.pass(0)
        assertEquals(1, h.phone.taps)
        h.pass(110)
        assertEquals(setOf(Section.INSTAGRAM_FEED), h.cover.sections)
        h.play(10_000)
        assertEquals(1, h.phone.taps)
        assertEquals(0, h.phone.backs + h.phone.homes)
    }

    @Test fun `the Home button is pressed in no other app, and not while typing or ringing`() {
        val places = mapOf(
            "typing" to arrayOf(app(INSTAGRAM), keyboard()),
            "shade" to arrayOf(shade(), app(INSTAGRAM, focused = false)),
            "permission" to arrayOf(app("com.google.android.permissioncontroller", layer = 2), app(INSTAGRAM, focused = false)),
            "dialer on top" to arrayOf(app(INSTAGRAM), app(DIALER, layer = 2, focused = false)),
            "no focus" to arrayOf(app(INSTAGRAM, focused = false)),
            "other overlay" to arrayOf(ownOverlay(), app(INSTAGRAM, focused = false)),
        )
        for ((what, windows) in places) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_000)
            h.windows(*windows)
            h.show(REELS_WITH_HOME); h.play(40_000)
            assertEquals(what, 0, h.phone.tapsTried.size + h.phone.backs + h.phone.homes)
            h.phone.onTap = { h.show() }
            h.open(); h.play(1_500)
            assertEquals("After $what", 1, h.phone.taps)
        }
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.windowsWhenFresh = listOf(app(DIALER))
        h.show(REELS_WITH_HOME); h.pass(5_000)
        assertEquals("Android's list was out of date", 0, h.phone.taps + h.phone.backs + h.phone.homes)
        val ringing = Harness(blockReels).start()
        ringing.open(); ringing.pass(5_000)
        ringing.phone.ringing = true
        ringing.show(REELS_WITH_HOME); ringing.play(40_000)
        assertEquals("ringing", 0, ringing.phone.tapsTried.size + ringing.phone.backs + ringing.phone.homes)
    }

    @Test fun `a page that always has something missing is left as well`() {
        for (events in listOf(true, false)) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_200)
            h.phone.hasGaps = true
            h.phone.onTap = { h.show() }
            h.show(REELS_WITH_HOME); h.pass(0)
            assertEquals("One read is enough for the Home button", 1, h.phone.homeTaps)

            val back = Harness(blockReels).start()
            val times = mutableListOf<Long>()
            back.open(); back.pass(5_200)
            back.phone.hasGaps = true
            back.phone.onBack = { times += back.now() }
            back.phone.onHome = { back.open(LAUNCHER) }
            val from = back.now()
            back.show(REELS)
            if (events) back.play(10_000) else back.pass(10_000)
            assertEquals("events: $events", listOf(2, 1), listOf(back.phone.backs, back.phone.homes))
            assertTrue("events: $events: ${times[0] - from} ms", times[0] - from in 700..900)
            assertTrue(back.phone.freshReads.count { it in from..times[0] } >= 2)
            assertTrue(back.cover.log.isEmpty())
        }
    }

    @Test fun `with something missing, a read in between that is cut short, fails or lacks the page starts the proof over`() {
        val between = mapOf<String, (Harness) -> Unit>(
            "cut short" to { it.phone.complete = false },
            "failed" to { it.phone.readable = false },
            "lacks it" to { it.phone.sections = emptyList() },
        )
        for ((what, happens) in between) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_200)
            h.phone.hasGaps = true
            repeat(10) {
                h.phone.complete = true; h.phone.readable = true
                h.show(REELS); h.play(450)
                happens(h); h.play(300)
            }
            assertEquals(what, 0, h.phone.backs + h.phone.homes)
        }
    }

    @Test fun `a page whose reads are always cut short is left, and not read without a break`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_200)
        h.phone.complete = false
        h.phone.onBack = { h.show() }
        val before = h.phone.reads.size
        h.show(REELS); h.play(1_000)
        assertEquals(1, h.phone.backs)
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before <= 12)
    }

    @Test fun `gaps in a read that was cut short never lead to a press`() {
        for (page in listOf(REELS, REELS_WITH_HOME)) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_200)
            h.phone.hasGaps = true
            h.phone.complete = false
            h.show(page); h.play(20_000); h.pass(MINUTE)
            assertEquals(0, h.phone.tapsTried.size + h.phone.backs + h.phone.homes)
        }
    }

    @Test fun `going to the page again and again presses the app's Home button each time, and nothing else`() {
        for (away in listOf(500L, 700L, 1_400L)) {
            val h = Harness(blockReels).start()
            h.phone.sections = listOf(FEED)
            h.open(); h.pass(5_200)
            h.phone.onTap = { h.show(FEED) }
            repeat(30) { h.show(REELS_WITH_HOME); h.play(600); h.play(away) }
            assertEquals("$away ms", 30, h.phone.homeTaps)
            assertEquals("$away ms", 0, h.phone.backs + h.phone.homes)
        }
    }

    @Test fun `each video that is opened quickly after another gets one Back`() {
        val h = Harness(blockReels).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.pass(5_200)
        h.phone.onBack = { h.show(FEED) }
        repeat(14) { h.show(REELS); h.play(2_000) }
        assertEquals(listOf(14, 0), listOf(h.phone.backs, h.phone.homes))
    }

    // Back

    @Test fun `a blocked section is left with one Back`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.onBack = { h.show() }
        h.show(REELS); h.pass(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(0, h.phone.homes)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `Back that doesn't leave is tried twice, then the app is left`() {
        for (section in listOf(REELS, REELS_NO_REGION)) {
            val h = Harness(blockReels).start()
            h.open(); h.pass(5_000)
            h.phone.onHome = { h.open(LAUNCHER) }
            h.show(section)
            h.play(60_000)
            assertEquals(2, h.phone.backs)
            assertEquals(1, h.phone.homes)
            assertEquals("home", h.phone.log.last { it == "home" || it == "back" })
            assertTrue(h.cover.log.isEmpty())
        }
    }

    @Test fun `when nothing at all helps, only the phone's home is pressed again, twice a minute`() {
        for (events in listOf(true, false)) {
            val h = Harness(blockReels).start()
            val times = mutableListOf<Long>()
            h.phone.onHome = { times += h.now() }
            h.open(); h.pass(5_000); h.show(REELS_WITH_HOME)
            if (events) h.play(125_000) else h.pass(125_000)
            assertEquals("events: $events", 2, h.phone.homeTaps)
            assertEquals("events: $events", 2, h.phone.backs)
            assertEquals("events: $events, $times", 4, times.size)
            assertTrue("$times", times.zipWithNext { a, b -> b - a }.min() >= 30_000)
            assertEquals("Empty, without a gap", listOf(setOf(Section.INSTAGRAM_REELS)), h.cover.log)
        }
    }

    @Test fun `the second try waits for the screen to settle and is judged on a newer read`() {
        val h = Harness(blockReels).start()
        val times = mutableListOf<Long>()
        h.phone.onBack = { times += h.now() }
        h.open(); h.pass(5_000); h.show(REELS)
        h.play(5_000)
        assertTrue("$times", times[1] - times[0] >= 1_000)
        assertTrue(h.phone.reads.any { it >= times[0] + 1_000 && it <= times[1] })
    }

    @Test fun `a slow screen change doesn't cause a second Back`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(300)
        assertEquals(1, h.phone.backs)
        h.play(1_000)
        h.show()
        h.play(10_000)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `Back from a link that lands on the Reels tab is followed by the Home button there`() {
        val h = Harness(blockReels).start()
        h.open(CHROME); h.pass(5_000)
        h.phone.onBack = { h.show(REELS_WITH_HOME) }
        h.phone.onTap = { h.show() }
        h.phone.sections = listOf(REELS)
        h.open(); h.play(10_000)
        assertEquals(listOf(1, 1, 0), listOf(h.phone.backs, h.phone.homeTaps, h.phone.homes))
    }

    @Test fun `losing and finding the page by turns leads to a few presses and then hardly any, never the phone's home`() {
        val h = Harness(blockReels).start()
        h.phone.showsLeaving = false
        h.open(); h.pass(5_000)
        for (page in listOf(REELS_WITH_HOME, REELS)) {
            val before = h.phone.homeTaps + h.phone.backs
            repeat(43) {
                h.show(page); h.play(700)
                h.show(); h.play(700)
            }
            val presses = h.phone.homeTaps + h.phone.backs - before
            assertTrue("$presses in a minute", presses in 9..12)
            assertEquals(0, h.phone.homes)
            h.show(); h.play(10_000)
        }
    }

    @Test fun `a page that stays open during the rest after many presses is left in the end`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        repeat(7) { h.show(REELS); h.play(700); h.show(); h.play(700) }
        h.phone.onHome = { h.open(LAUNCHER) }
        h.show(REELS); h.play(20_000)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `on Android versions that can't read afresh a page isn't left on gaps, and isn't read all the time`() {
        val h = Harness(blockReels).start()
        h.phone.neverFresh = true
        h.open(); h.pass(5_200)
        h.phone.hasGaps = true
        h.show(REELS); h.play(10_000)
        assertEquals(0, h.phone.backs + h.phone.homes)
        assertTrue("${h.phone.reads.size}", h.phone.reads.size <= 130)
        // It could once, and then not again for a while.
        h.phone.neverFresh = false; h.play(300); h.phone.neverFresh = true
        val from = h.phone.reads.size
        h.play(2_000)
        assertEquals(0, h.phone.backs)
        assertTrue("${h.phone.reads.size - from}", h.phone.reads.size - from <= 25)
        h.phone.hasGaps = false
        h.play(1_000)
        assertEquals(1, h.phone.backs)
        h.show(FEED); h.pass(5_000)
        val before = h.phone.reads.size
        h.pass(MINUTE)
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before <= 130)
    }

    @Test fun `incomplete reads don't give new tries quickly`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        repeat(7) {
            h.phone.complete = true
            h.show(REELS); h.play(700)
            h.phone.complete = false
            h.show(); h.play(3_000)
        }
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `failed reads are neither proof nor a reason to act`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
        h.phone.readable = false
        h.play(40_000)
        assertEquals("Not without seeing it", 1, h.phone.homes)
        h.phone.readable = true
        h.play(6_000)
        assertEquals(2, h.phone.backs)
        assertEquals(2, h.phone.homes)
    }

    @Test fun `a cover that can't be checked is taken down`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(5_000)
        h.phone.readable = false
        h.play(20_000)
        assertTrue(h.cover.areas.isEmpty())
        h.phone.readable = true
        h.play(6_000)
        assertEquals(listOf(EXPLORE.region), h.cover.areas.map { it.region })
    }

    @Test fun `an app that can't be read is tried less and less often`() {
        val h = Harness(blockReels).start()
        h.phone.readable = false
        h.open(); h.pass(30_000)
        val before = h.phone.reads.size
        assertTrue("$before", before <= 7)
        h.pass(600_000)
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before in 10..21)
        h.phone.readable = true
        h.show(REELS); h.play(1_000)
        assertTrue("The next change is read again", h.phone.reads.size > before)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `when nothing is blocked any more, only the slow reads for usage are left`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.session.onContent(INSTAGRAM); h.pass(0)
        h.session.onContent(INSTAGRAM)
        val before = h.phone.reads.size
        h.change { app.dimmer.core.model.AppSettings() }
        h.play(10_000)
        assertEquals(0, h.phone.backs)
        // One was already planned.
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before in 5..6)
    }

    @Test fun `coming back to the section later gets new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.onBack = { h.show() }
        repeat(3) {
            h.show(REELS); h.play(1_000)
            h.play(4_000)
        }
        assertEquals(3, h.phone.backs)
        h.phone.onTap = { h.show() }
        repeat(3) {
            h.show(REELS_WITH_HOME); h.play(5_000)
        }
        assertEquals(3, h.phone.homeTaps)
        assertEquals(3, h.phone.backs)
        assertEquals(0, h.phone.homes)
    }

    @Test fun `leaving the section takes the cover down`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.open(); h.pass(5_000); h.show(EXPLORE); h.play(5_000)
        assertTrue(h.cover.areas.isNotEmpty())
        h.show(); h.play(1_300)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a link from another app gets one Back, never a second, and then the phone's home`() {
        val h = Harness(blockReels).start()
        h.open(CHROME); h.pass(5_000)
        h.phone.sections = listOf(REELS)
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(1, h.phone.homes)
        // Somewhere else in the app first, so the usual two tries apply again.
        h.show(); h.play(3_000)
        h.show(REELS); h.play(10_000)
        assertEquals(3, h.phone.backs)
        assertEquals(2, h.phone.homes)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `a link whose Back returns to the other app ends there`() {
        val h = Harness(blockReels).start()
        h.open(CHROME); h.pass(5_000)
        h.phone.onBack = { h.open(CHROME) }
        h.phone.sections = listOf(REELS)
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a new window of the same app voids what was read in the old one`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        val dialog = app(INSTAGRAM, layer = 2, id = 77)
        h.phone.duringRead = {
            h.phone.duringRead = {}
            h.phone.windows = listOf(dialog)
            h.phone.sections = emptyList()
        }
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `a new window of the same app gives no new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        h.play(5_000); h.open(); h.play(5_000)
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `a new window of the same app takes the cover down`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(5_000)
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `an app that opens on the section gets one Back, because there is nothing to go back to`() {
        val h = Harness(blockReels).start()
        // A start screen first, then the section.
        h.phone.screen = app.dimmer.core.screen.ScreenNode()
        h.open(); h.play(4_000)
        h.phone.screen = app.dimmer.core.screen.ScreenNode(children = List(40) { app.dimmer.core.screen.ScreenNode() })
        h.show(REELS); h.play(10_000)
        assertEquals(1, h.phone.backs)
        assertEquals(1, h.phone.homes)
        // After another screen there is something to go back to.
        h.show(); h.play(3_000)
        h.show(REELS); h.play(5_000)
        assertEquals(3, h.phone.backs)
        assertTrue(h.cover.log.isEmpty())
    }

    @Test fun `an app that opens on the section goes to its own home when it can`() {
        val h = Harness(blockReels).start()
        h.phone.sections = listOf(REELS_WITH_HOME)
        h.phone.onTap = { h.show() }
        h.open(); h.play(10_000)
        assertEquals(1, h.phone.homeTaps)
        assertEquals(0, h.phone.backs + h.phone.homes)
    }


    @Test fun `a dialog over the section gives no new tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        repeat(3) {
            h.phone.windowClass = null
            h.phone.sections = emptyList()
            h.windows(app(INSTAGRAM, layer = 2, id = 77)); h.play(4_000)
            h.phone.windowClass = "MainActivity"
            h.phone.sections = listOf(REELS)
            h.open(); h.play(4_000)
        }
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `another screen of the app in its own window does end the stay`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        h.phone.windowClass = "ProfileActivity"
        h.phone.sections = emptyList()
        h.windows(app(INSTAGRAM, id = 78)); h.play(3_000)
        h.phone.sections = listOf(REELS)
        h.open(); h.play(400)
        assertEquals(3, h.phone.backs)
    }

    @Test fun `a cover doesn't flicker when its area is lost for a moment`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(1_000)
        repeat(10) {
            h.show(EXPLORE.copy(region = null))
            repeat(8) { h.play(50); assertEquals(EXPLORE.region, h.cover.areas.single().region) }
            h.show(EXPLORE); h.play(500)
        }
    }

    @Test fun `a cover goes about a second after its area was last found`() {
        for (change in listOf<(Harness) -> Unit>({ it.phone.sections = emptyList() }, { it.phone.readable = false })) {
            val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
            h.phone.sections = listOf(EXPLORE)
            h.open(); h.play(5_000)
            change(h)
            h.pass(1_300) // Android reports nothing.
            assertTrue(h.cover.areas.isEmpty())
        }
    }

    @Test fun `a cover stays on a screen where nothing changes`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(1_000)
        repeat(100) { h.pass(100); assertEquals(1, h.cover.areas.size) }
        assertTrue("${h.phone.reads.size}", h.phone.reads.size < 30)
    }

    @Test fun `allowing a covered section takes the cover down at once`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(1_000)
        h.change { app.dimmer.core.model.AppSettings() }
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `the app is left while the screen is being read`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.duringRead = { h.phone.windows = listOf(app(YOUTUBE)) }
        h.show(REELS); h.pass(5_000)
        assertEquals(0, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `Android's window list is out of date when Back is about to be pressed`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.windowsWhenFresh = listOf(app(DIALER))
        h.show(REELS); h.pass(5_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `switching away and back quickly never presses Back in the other app`() {
        val h = Harness(blockReels).start()
        h.phone.onBack = { assertEquals(INSTAGRAM, h.phone.windows.single().packageName) }
        h.phone.sections = listOf(REELS)
        repeat(30) {
            h.open(); h.pass(37L * it % 200)
            h.open(CHROME); h.pass(53L * it % 170)
        }
        h.open(CHROME)
        val before = h.phone.backs
        h.pass(60_000)
        assertEquals(before, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `no Back while typing, but as soon as the keyboard closes`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.windows(app(INSTAGRAM), keyboard())
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
        h.open(); h.pass(300)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `the notification shade gets no Back and the tries are remembered`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(300)
        assertEquals(1, h.phone.backs)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.play(5_000)
        h.windows(shade()); h.play(5_000)
        assertEquals(1, h.phone.backs)
        assertEquals(0, h.phone.homes)
        h.open(); h.play(20_000)
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `a permission question gets no Back and the tries are remembered`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(300)
        h.windows(app("com.google.android.permissioncontroller")); h.play(5_000)
        assertEquals(1, h.phone.backs)
        h.open(); h.play(20_000)
        assertEquals(2, h.phone.backs)
    }

    private val besideChrome = arrayOf(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2))

    @Test fun `in split screen next to another app only the app's own Home button is pressed, and nothing covered`() {
        for (page in listOf(REELS, REELS_WITH_HOME)) {
            val h = Harness(blockReels).start()
            h.phone.sections = listOf(page)
            h.windows(*besideChrome)
            h.play(60_000)
            assertEquals(if (page == REELS) 0 else 2, h.phone.homeTaps)
            assertEquals("They would go to the other app", 0, h.phone.backs + h.phone.homes)
            assertTrue(h.cover.log.isEmpty())
            // Going back there by using this half works as usual.
            h.show(); h.windows(app(INSTAGRAM, TOP_HALF), app(CHROME, BOTTOM_HALF, layer = 2, focused = false))
            h.play(4_000)
            h.show(page); h.play(500)
            assertEquals(if (page == REELS) 1 else 3, h.phone.backs + h.phone.homeTaps)
        }
    }

    @Test fun `in split screen the Home button isn't pressed when the windows change, a call comes or someone types`() {
        val changes = mapOf<String, (Harness) -> Unit>(
            "left" to { it.phone.windows = listOf(app(CHROME)) },
            "another size" to { it.phone.windows = listOf(app(INSTAGRAM, BOTTOM_HALF, focused = false), app(CHROME, TOP_HALF, layer = 2)) },
            "ringing" to { it.phone.ringing = true },
        )
        for ((what, happens) in changes) {
            val h = Harness(blockReels).start()
            h.windows(*besideChrome); h.pass(5_200)
            h.phone.duringFind = { h.phone.duringFind = {}; happens(h) }
            h.show(REELS_WITH_HOME); h.pass(0)
            assertEquals(what, 1, h.phone.tapsTried.size)
            assertEquals(what, 0, h.phone.taps)
        }
        val typing = Harness(blockReels).start()
        typing.windows(*besideChrome, keyboard())
        typing.show(REELS_WITH_HOME); typing.play(10_000)
        assertEquals(0, typing.phone.tapsTried.size)
    }

    @Test fun `picture in picture is not being in the app`() {
        val h = Harness(others = mapOf(SocialApp.YOUTUBE to blocked(Section.YOUTUBE_SHORTS))).start()
        h.phone.sections = listOf(app.dimmer.core.screen.Detection(Section.YOUTUBE_SHORTS, app.dimmer.core.screen.Escape.GO_BACK, VIDEO))
        h.windows(app(LAUNCHER), app(YOUTUBE, Bounds(600, 1800, 1000, 2000), layer = 9, focused = false, pip = true))
        h.play(5_000, packageName = YOUTUBE)
        assertEquals(0, h.phone.backs)
        assertEquals(0, h.phone.reads.size)
    }

    @Test fun `turning the phone many times doesn't add tries`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        repeat(10) { h.turn(it) }
        assertEquals(2, h.phone.backs)
        assertEquals(1, h.phone.homes)
    }

    @Test fun `turning the phone takes a cover away until its new place is known`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(5_000)
        repeat(4) {
            h.turn(it)
            assertTrue(h.cover.areas.isNotEmpty())
        }
    }

    private fun Harness.turn(times: Int) {
        val wide = Bounds(0, 0, 2400, 1080)
        phone.windows = emptyList(); session.onScreenChanged()
        assertTrue("The old area is wrong now", cover.areas.isEmpty())
        pass(100)
        windows(app(INSTAGRAM, if (times % 2 == 0) wide else SCREEN))
        play(1_000)
    }

    @Test fun `a rule that fails does nothing`() {
        val h = Harness(blockReels).start()
        h.detectorFails = true
        h.open(); h.pass(5_000); h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `ringing holds everything until it stops`() {
        val h = Harness(blockReels).start()
        h.open(); h.pass(5_000)
        h.phone.ringing = true
        h.show(REELS); h.play(5_000)
        assertEquals(0, h.phone.backs)
        h.phone.ringing = false
        h.phone.onBack = { h.show() }
        h.play(1_500)
        assertEquals(1, h.phone.backs)
    }
}

private typealias Bounds = app.dimmer.core.screen.Bounds
