package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.screen.Detection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tab with short videos on a phone where a read takes long, while the video goes on changing the page. */
class ShortsTabTest {
    private val takes = listOf(410L, 700L, 1_000L)

    /** On the feed, which is allowed, with [from] in front before. */
    private fun onFeed(from: String = LAUNCHER) = Harness(blocked(INSTAGRAM_REELS)).start().apply {
        windows(app(from)); pass(6_000)
        phone.screen = pageWith("frame", "feed")
        phone.sections = listOf(FEED)
        open(); pass(8_000)
    }

    /** Opens short videos and gives the number of reads until the app's Home was pressed, or null when it wasn't. */
    private fun Harness.readsUntilHome(
        readTakes: Long, tapped: Boolean = true, landmark: String = "videos", video: Detection = REELS_WITH_HOME, opens: Harness.() -> Unit = {},
    ): Int? {
        phone.readTakes = readTakes
        phone.screen = pageWith("frame", landmark)
        val before = phone.reads.size
        var reads: Int? = null
        val openedAt = now()
        phone.onTap = { if (reads == null) assertTrue("The read was slow", now() - openedAt >= readTakes); reads = reads ?: (phone.reads.size - before); phone.screen = pageWith("frame", "feed"); phone.sections = listOf(FEED) }
        if (tapped) session.onTap(INSTAGRAM) { null }
        phone.sections = listOf(video)
        opens()
        // Android's copy isn't used right after a page has opened. Reading that would take no time.
        session.onWindows(fresh = true)
        repeat(800) { if (reads == null) play(10, step = 10) }
        return reads
    }

    @Test fun `one slow read is enough`() {
        for (millis in takes) assertEquals("reads of $millis ms", 1, onFeed().readsUntilHome(millis))
    }

    @Test fun `also without a click, and after coming from another app`() {
        assertEquals(1, onFeed().readsUntilHome(700, tapped = false))
        assertEquals(1, onFeed(from = CHROME).readsUntilHome(700))
    }

    @Test fun `nothing is pressed when they went to another tab during the read`() {
        for (millis in takes) {
            val h = onFeed()
            h.phone.readTakes = millis
            h.phone.screen = pageWith("frame", "videos")
            h.phone.sections = listOf(REELS_WITH_HOME)
            // The other tab has the same Home button in the same place.
            h.phone.duringRead = { h.phone.screen = pageWith("frame", "inbox") }
            h.session.onTap(INSTAGRAM) { null }
            h.session.onWindows(fresh = true)
            while (h.phone.tapsTried.isEmpty() && h.now() < 60_000) h.play(10, step = 10)
            assertEquals("It was looked for", 1, h.phone.tapsTried.size)
            h.phone.sections = emptyList()
            h.play(8_000)
            assertEquals("reads of $millis ms", listOf(0, 0, 0), listOf(h.phone.taps, h.phone.backs, h.phone.homes))
        }
    }

    @Test fun `without a landmark of its own the page is read twice`() {
        for (millis in takes) {
            val reads = onFeed().readsUntilHome(millis, landmark = "feed")
            assertTrue("reads of $millis ms: $reads", reads != null && reads >= 2)
        }
    }

    @Test fun `a video that a link opened is read twice`() {
        for (millis in takes) {
            val atOnce = Harness(blocked(INSTAGRAM_REELS)).start().apply { windows(app(CHROME)); pass(6_000) }
                .readsUntilHome(millis, tapped = false) { open() }
            val overFeed = onFeed(from = CHROME).readsUntilHome(millis, tapped = false)
            val fromShade = onFeed().apply { windows(shade(), app(INSTAGRAM, focused = false)); pass(1_000) }
                .readsUntilHome(millis, tapped = false) { open() }
            // Android never said what was there before, and no other app was named.
            val unknown = Harness(blocked(INSTAGRAM_REELS)).apply {
                phone.windows = emptyList(); phone.screen = pageWith("frame", "feed"); phone.sections = listOf(FEED)
                start(); pass(6_000); open(); pass(8_000)
            }.readsUntilHome(millis, tapped = false)
            for ((what, reads) in mapOf("from an unknown app" to unknown, "at once" to atOnce, "after the feed" to overFeed, "from the shade" to fromShade)) {
                assertTrue("$what, reads of $millis ms: $reads", reads != null && reads >= 2)
            }
        }
    }

    @Test fun `a video from a chat never leads to Home`() {
        for (millis in takes) {
            val h = onFeed()
            assertEquals("reads of $millis ms", null, h.readsUntilHome(millis, video = REELS_WITH_HOME.copy(fromChat = true)))
            assertEquals(0, h.phone.homes)
        }
    }
}
