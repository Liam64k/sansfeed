package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Dimmer pressed Home, and the user opens Reels again before a read has seen it gone. */
class QuickReturnTest {

    /** Everything that was pressed in 15 seconds, with the user back [away] ms after each of the first [returns] presses. */
    private fun presses(away: Long, returns: Int, changesEvery: Long = 0, readTakes: Long = 0): List<String> {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(FEED)
        h.phone.readTakes = readTakes
        h.open(); h.pass(8_000)
        var left = returns
        var returnAt = Long.MAX_VALUE
        h.phone.onTap = { h.show(FEED); if (left-- > 0) returnAt = h.now() + away }
        h.phone.onHome = { h.open(LAUNCHER) }
        h.show(REELS_WITH_HOME)
        repeat(1_500) {
            h.pass(10)
            if (changesEvery > 0 && h.now() % changesEvery == 0L) h.session.onContent(INSTAGRAM)
            if (h.now() >= returnAt) { returnAt = Long.MAX_VALUE; h.show(REELS_WITH_HOME) }
        }
        return h.phone.log.filter { it in listOf("tap", "back", "home") }
    }

    @Test fun `only the Home button is ever pressed, however quickly the user is back`() {
        val wrong = mutableListOf<String>()
        for (away in listOf(10L, 20L, 50L, 100L, 150L, 200L, 300L, 400L, 700L, 1_000L)) for (every in listOf(0L, 50L)) for (takes in listOf(0L, 300L)) {
            val presses = presses(away, returns = 8, every, takes)
            if (presses.any { it != "tap" } || presses.size < 6) wrong += "$away ms away, changes every $every, reads of $takes: $presses"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun `a Home button that does nothing is pressed twice, and then Back follows`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(FEED)
        h.phone.showsLeaving = false
        h.open(); h.pass(8_000)
        val times = mutableListOf<Long>()
        h.phone.onBack = { times += h.now(); h.show(FEED) }
        h.show(REELS_WITH_HOME); h.play(5_000)
        assertEquals(2, h.phone.taps)
        assertEquals(1, times.size)
        println("DEAD HOME BUTTON empty after ${h.cover.firstShownAt!! - (h.clock.elapsed() - h.now()) - h.phone.tapTimes[0]} ms, Back after ${times[0] - h.phone.tapTimes[0]} ms")
        assertTrue(times[0] - h.phone.tapTimes[0] <= 2_500)
        assertTrue(h.cover.firstShownAt!! - (h.clock.elapsed() - h.now()) - h.phone.tapTimes[0] <= 800)
        assertTrue(h.cover.areas.isEmpty())
    }

    /** The app has taken the press, but goes on showing the page before its Home. */
    private fun Sim.showsHomeLate(reaction: Reaction, oldPageStays: Long = 0) {
        open(0); pass(6_000)
        react = { reaction }
        draw = { Drawing(oldPageStays) }
        openPage(Kind.VIEWER)
        pass(12_000)
        stop()
        val story = trace.joinToString("\n", "\n")
        assertEquals("Not closed$story", Kind.HOME, front?.top)
        assertEquals("No Back$story", 0, backs + homes)
    }

    // Found by long random use, YouTube seed 131.
    @Test fun `an app that shows its Home late isn't closed with Back`() {
        for (model in listOf(Model.YOUTUBE)) for (late in listOf(300L, 700L, 1_000L, 1_500L)) for (read in listOf(60L, 250L)) {
            Sim(listOf(model), mapOf(model.app to blocked(model.sections.getValue(Kind.SHORTS))), read).start().showsHomeLate(Reaction(late))
        }
    }

    // Instagram seeds 7 and 56.
    @Test fun `nor is one that freezes and then shows the old page for a moment`() {
        for (stays in listOf(200L, 300L, 450L, 500L)) {
            val sim = Sim(listOf(Model.INSTAGRAM), mapOf(Model.INSTAGRAM.app to blocked(INSTAGRAM_REELS))).start()
            sim.react = { Reaction(1_300, stalls = true) }
            sim.draw = { Drawing(oldPageStays = stays) }
            sim.open(0, Kind.SHORTS)
            sim.pass(12_000)
            sim.stop()
            assertEquals("$stays" + sim.trace.joinToString("\n", "\n"), Kind.HOME, sim.front?.top)
        }
    }
}
