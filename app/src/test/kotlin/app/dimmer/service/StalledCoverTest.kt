package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * After a cold start of the real YouTube the main thread is busy for up to 3 s right after the cover opens, so the next
 * read starts late. The cover was right, and only that read can say otherwise.
 */
class StalledCoverTest {
    private val home = Detection(Section.YOUTUBE_HOME, Escape.COVER, Bounds(0, 262, 1080, 2211))
    private val moved = app(YOUTUBE, SCREEN.copy(bottom = 2_399))
    private val stalls = listOf(1_000L, 1_300, 2_000, 3_000)
    private val slowness = listOf(10L, 130, 500, 1_200, 2_000)

    private fun covered(): Harness {
        val h = Harness(AppSettings(), mapOf(SocialApp.YOUTUBE to blocked(Section.YOUTUBE_HOME))).start()
        h.phone.screen = pageWith("frame")
        h.open(YOUTUBE); h.pass(2_000)
        h.phone.screen = pageWith("frame", "results")
        h.phone.sections = listOf(home)
        h.session.onContent(YOUTUBE); h.pass(300)
        assertEquals(setOf(Section.YOUTUBE_HOME), h.cover.blank)
        h.cover.log.clear()
        return h
    }

    /** What happens [first] once the main thread has time again, after which it gets to the read that is long due. */
    private fun Harness.stall(millis: Long, readTakes: Long, first: Harness.() -> Unit) {
        phone.readTakes = readTakes
        mainBusyUntil = now() + millis
        pass(millis - 1)
        first()
    }

    private fun staysThrough(what: String, first: Harness.() -> Unit) {
        for (stall in stalls) for (takes in slowness) {
            val h = covered()
            h.stall(stall, takes, first)
            h.pass(6_000)
            assertEquals("$what after $stall ms, reads of $takes ms", emptyList<Set<Section>>(), h.cover.log)
        }
    }

    @Test fun `a cover stays when its window moves before the read that is due`() = staysThrough("moved") { windows(moved) }

    @Test fun `a cover stays when the read that is due finds its window moved`() = staysThrough("found moved") { phone.windows = listOf(moved) }

    @Test fun `a cover stays when a call or the clock comes before the read that is due`() = staysThrough("clock") { session.onClockOrCallChanged() }

    @Test fun `a cover stays when the phone turns dark`() = staysThrough("dark") { session.onShadeChanged() }

    @Test fun `a cover stays when its window moves during a slow read`() {
        for (takes in listOf(900L, 1_300, 2_000, 4_000)) {
            val h = covered()
            h.phone.readTakes = takes
            h.pass(takes / 2 + 500)
            h.phone.windows = listOf(moved)
            h.pass(9_000)
            assertEquals("reads of $takes ms", emptyList<Set<Section>>(), h.cover.log)
        }
    }

    @Test fun `messages opened while the main thread was busy are free after the reads`() {
        for (first in listOf<Harness.() -> Unit>({}, { windows(moved) }, { session.onShadeChanged() }, { session.onContent(YOUTUBE) })) {
            for ((takes, within) in listOf(10L to 300L, 130L to 500L, 1_200L to 2_700L)) {
                val h = covered()
                h.stall(2_000, takes) {
                    phone.sections = emptyList()
                    phone.screen = pageWith("frame", "messages")
                    first(this)
                }
                h.pass(within)
                assertTrue("reads of $takes ms", h.cover.blank.isEmpty())
                h.pass(6_000)
                assertTrue("reads of $takes ms, later", h.cover.blank.isEmpty())
            }
        }
    }

    @Test fun `messages in another window are free at once`() {
        val h = covered()
        h.stall(2_000, 1_200) { phone.sections = emptyList(); windows(app(YOUTUBE, layer = 2, id = 77)) }
        assertTrue(h.cover.blank.isEmpty())
    }

    @Test fun `a read that never ends doesn't keep the cover`() {
        val h = covered()
        h.stall(2_000, 60_000) { windows(moved) }
        h.pass(4_000)
        assertEquals(setOf(Section.YOUTUBE_HOME), h.cover.blank)
        h.pass(1_100)
        assertTrue(h.cover.blank.isEmpty())
    }
}
