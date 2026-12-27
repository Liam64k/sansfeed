package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** While a new window opens, Android reports it many times and moves its edges. None of that is another page. */
class SettlingWindowTest {
    private val explore = blocked(Section.INSTAGRAM_EXPLORE)
    private val gaps = listOf(20L, 30, 50, 80, 100)

    /** Another page of the app, and then Explore in a window of its own that [moves] for half a second. */
    private fun opens(gap: Long, readTakes: Long = 0, moves: (step: Int) -> Bounds): Harness {
        val h = Harness(explore).start()
        h.open(); h.pass(5_000)
        h.phone.readTakes = readTakes
        h.phone.sections = listOf(EXPLORE)
        for (step in 0 until (500 / gap).toInt()) {
            h.windows(app(INSTAGRAM, moves(step), layer = 2, id = 77), app(INSTAGRAM, focused = false))
            h.pass(gap)
        }
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        h.pass(1_000)
        return h
    }

    private fun Harness.stayed(what: String) = assertEquals(what, listOf(setOf(Section.INSTAGRAM_EXPLORE)), cover.log)

    @Test fun `a cover stays while its new window is reported again and again`() {
        for (gap in gaps) for (takes in listOf(0L, 30, 100)) opens(gap, takes) { SCREEN }.stayed("every $gap ms, reads of $takes ms")
    }

    @Test fun `a cover stays while the edges of its new window move`() {
        for (gap in gaps) for (takes in listOf(0L, 30, 100)) {
            opens(gap, takes) { step -> maxOf(0, 100 - step * gap.toInt() / 5).let { Bounds(it, it * 2, 1080 - it, 2400 - it * 2) } }
                .stayed("every $gap ms, reads of $takes ms")
        }
    }

    @Test fun `the cover moves with its window`() {
        val h = Harness(explore).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(5_000)
        h.windows(app(INSTAGRAM, SCREEN.copy(bottom = 1_500)))
        assertTrue(h.cover.areas.all { it.region.bottom <= 1_500 })
        h.pass(3_000)
        h.stayed("a window that got smaller")
    }

    @Test fun `a cover goes at once when another window or app comes in front of a window that still moves`() {
        for (other in listOf(app(INSTAGRAM, layer = 3, id = 78), app(CHROME, layer = 3), app(LAUNCHER, layer = 3))) {
            val h = opens(50) { step -> SCREEN.copy(top = 100 - step * 10) }
            h.phone.sections = emptyList()
            h.windows(other, app(INSTAGRAM, layer = 2, id = 77, focused = false))
            assertTrue("$other", h.cover.areas.isEmpty())
        }
    }

    @Test fun `messages in a window that still moves are uncovered within two reads`() {
        val h = opens(50) { SCREEN }
        h.phone.sections = emptyList()
        h.phone.screen = pageWith("messages")
        repeat(10) { step ->
            h.windows(app(INSTAGRAM, SCREEN.copy(top = 50 - step * 5), layer = 2, id = 77))
            h.pass(50)
        }
        assertTrue(h.cover.areas.isEmpty())
    }
}
