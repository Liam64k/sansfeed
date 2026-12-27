package app.dimmer.service

import app.dimmer.core.model.Section
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What [LongUseTest] found, each in as few steps as possible. */
class LongUseFindingsTest {
    private var sim: Sim? = null
    @After fun stop() { sim?.stop() }

    /** Someone who blocks Reels uses the app, and what they open next is a blocked page. */
    private fun phone(model: Model, section: Section, readMillis: Long = 60) =
        Sim(listOf(model), mapOf(model.app to blocked(section)), readMillis).also { sim = it }.start()

    private fun Sim.staysOpen(what: String, from: Kind = Kind.HOME) {
        pass(10_000)
        val story = trace.joinToString("\n", "\n")
        assertTrue("$what$story", front != null)
        assertEquals("$what$story", from, front!!.top)
    }

    // LongUseTest, Instagram seed 7. The app starts on Reels, and its main thread is busy for 1.3 s after Home was pressed.
    // Then it draws the old page for another half second.
    @Test fun `FAILS a frozen app that takes the Home button late isn't closed with Back`() {
        val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS)
        sim.react = { Reaction(1_300, stalls = true) }
        sim.draw = { Drawing(oldPageStays = 500) }
        sim.open(0, Kind.SHORTS)
        sim.staysOpen("Home worked, then Back closed the app")
    }

    // The same after Back out of a video: the second Back lands on the page below it.
    @Test fun `FAILS a frozen app that takes Back late doesn't get a second one`() {
        val sim = phone(Model.INSTAGRAM, Section.INSTAGRAM_REELS)
        sim.open(0); sim.pass(6_000)
        sim.tapTab(Kind.PROFILE); sim.pass(3_000)
        sim.openPage(Kind.VIEWER); sim.pass(150)
        sim.react = { Reaction(1_600, stalls = true) }
        sim.draw = { Drawing(oldPageStays = 500) }
        sim.staysOpen("one Back was enough", from = Kind.PROFILE)
    }

    // LongUseTest, YouTube seed 131. Nothing is frozen, but Home is only drawn after 1.5 s.
    @Test fun `FAILS an app that shows its Home late isn't closed with Back`() {
        val sim = phone(Model.YOUTUBE, Section.YOUTUBE_SHORTS)
        sim.open(0); sim.pass(6_000)
        sim.react = { Reaction(1_500) }
        sim.openPage(Kind.VIEWER)
        sim.staysOpen("Home worked, then Back closed the app")
    }

    @Test fun `the same with an app that takes a second is fine`() {
        for (stalls in listOf(true, false)) for (model in listOf(Model.INSTAGRAM, Model.YOUTUBE, Model.FACEBOOK)) {
            val sim = phone(model, model.sections.getValue(Kind.SHORTS))
            sim.react = { Reaction(1_000, stalls) }
            sim.open(0, Kind.SHORTS)
            sim.staysOpen("$model, frozen: $stalls")
            sim.stop()
        }
        sim = null
    }
}
