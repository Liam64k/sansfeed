package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A video under a cover reports its progress all the time, which is no reason to read the whole page again and again. */
class CalmPageTest {
    private val video = Bounds(0, 700, 1080, 1700)
    private val tab = Bounds(864, 2211, 1080, 2337)

    /** [seen] is false for Dimmer as it was: every change could be another page. */
    private fun Harness.ticks(millis: Long, every: Long = 500, seen: Boolean = true) = repeat((millis / every).toInt()) {
        tick(seen)
        pass(every)
    }

    private fun Harness.tick(seen: Boolean) = if (seen) session.onContent(INSTAGRAM) { video } else session.onContent(INSTAGRAM)

    private fun onEmptyFeed(every: Long = 500, readTakes: Long = 0, seen: Boolean = true, feed: Detection = FEED) = Harness(blocked(INSTAGRAM_FEED)).start().apply {
        phone.screen = pageWith("frame", "feed")
        phone.readTakes = readTakes
        phone.sections = listOf(feed)
        open(); ticks(12_000, every, seen)
        assertEquals(setOf(INSTAGRAM_FEED), cover.blank)
        cover.log.clear()
    }

    private fun Harness.readsDuring(during: Harness.() -> Unit): Int {
        val before = phone.reads.size
        during()
        return phone.reads.size - before
    }

    @Test fun `an empty page with a video in it is read rarely, and stays empty`() {
        val wrong = mutableListOf<String>()
        for (every in listOf(100L, 250, 500, 1_000, 3_000)) for (readTakes in listOf(0L, 120, 300, 700, 1_500)) {
            val (before, now) = listOf(false, true).map { seen ->
                val h = onEmptyFeed(every, readTakes, seen)
                val reads = h.readsDuring { ticks(60_000, every, seen) }
                if (h.cover.log.isNotEmpty()) wrong += "$every $readTakes $seen: ${h.cover.log}"
                reads
            }
            println("CALM changes every $every ms, reads of $readTakes ms: $before before, $now now")
            // One every 2 s, and one more at either end.
            if (now > 32) wrong += "$every $readTakes: $now reads"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    /** The time until messages are free, for each moment between two slow reads. The video may go on for a while. */
    private fun freeAfter(every: Long, readTakes: Long, seen: Boolean, at: Long, opens: Harness.() -> Unit): Long {
        val h = onEmptyFeed(every, readTakes, seen)
        h.pass(at)
        h.phone.sections = emptyList()
        h.phone.screen = pageWith("frame", "messages")
        h.opens()
        var millis = 0L
        while (h.cover.blank.isNotEmpty() && millis < 20_000) {
            if (millis % every == every - 10) h.tick(seen)
            h.pass(10); millis += 10
        }
        h.ticks(5_000, every, seen)
        assertTrue(h.cover.blank.isEmpty())
        return millis
    }

    @Test fun `messages are free as soon as before, also without a click`() {
        val ways = mapOf<String, Harness.() -> Unit>(
            "the page" to { session.onContent(INSTAGRAM) { SCREEN } },
            "what is in the page" to { session.onContent(INSTAGRAM) { FEED.region } },
            "a tab" to { session.onContent(INSTAGRAM) { tab } },
            "something that is gone" to { session.onContent(INSTAGRAM) { null } },
            "the video and then the page" to { tick(seen = true); session.onContent(INSTAGRAM) { SCREEN } },
            "a click" to { session.onTap(INSTAGRAM) { null } },
            "a scroll" to { session.onScroll(INSTAGRAM) { null }; session.onContent(INSTAGRAM) },
            "a window" to { session.onWindows(fresh = true) },
        )
        val late = mutableListOf<String>()
        for (every in listOf(100L, 500)) for (readTakes in listOf(0L, 120, 300, 700)) for ((what, opens) in ways) {
            // Not in step with the video, or one of the two would always be lucky.
            val moments = 0L..2_000L step 70
            val before = moments.maxOf { freeAfter(every, readTakes, seen = false, it, opens) }
            val now = moments.maxOf { freeAfter(every, readTakes, seen = true, it, opens) }
            println("CALM changes every $every ms, reads of $readTakes ms, $what: free after $before ms before, $now ms now")
            if (now > before) late += "$every $readTakes $what: $now, was $before"
        }
        assertTrue(late.joinToString("\n"), late.isEmpty())
    }

    @Test fun `without any sign of another page it is found by the next slow read`() {
        val longest = (0L..2_000L step 70).maxOf { freeAfter(500, 120, seen = true, it) {} }
        println("CALM no sign of another page: free after $longest ms")
        assertTrue("$longest", longest <= 2_500)
    }

    @Test fun `a page with something in it that stays usable is read as before`() {
        val feed = FEED.copy(around = Bounds(800, 1900, 1000, 2100))
        val (before, now) = listOf(false, true).map { seen -> onEmptyFeed(seen = seen, feed = feed).run { readsDuring { ticks(60_000, seen = seen) } } }
        assertEquals(before, now)
    }

    @Test fun `a page that isn't covered is read as before`() {
        val (before, now) = listOf(false, true).map { seen ->
            val h = Harness(blocked(INSTAGRAM_FEED)).start()
            h.phone.screen = pageWith("frame", "messages")
            h.open(); h.ticks(12_000, seen = seen)
            h.readsDuring { ticks(60_000, seen = seen) }
        }
        assertEquals(before, now)
    }

    @Test fun `the app is asked where something changed away from the main thread`() {
        val h = onEmptyFeed()
        h.holdReader()
        var asked = 0
        h.session.onContent(INSTAGRAM) { asked++; video }
        assertEquals(0, asked)
        h.letReaderGo(); h.pass(0)
        assertEquals(1, asked)
        assertEquals(setOf(INSTAGRAM_FEED), h.cover.blank)
    }
}
