package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On a slow or busy phone a section must still be found soon after its page is really there. */
@OptIn(ExperimentalCoroutinesApi::class)
class SlowPhoneTest {
    /** How long it takes until Reels, opened directly, is covered. Null if that doesn't happen within 20 seconds. */
    private fun Harness.untilCovered(from: Long, events: Boolean, pages: Boolean = false): Long? {
        while (clock.elapsed() < from + 20_000) {
            if (cover.areas.isNotEmpty()) return cover.firstShownAt!! - from
            if (events) { phone.page?.changed(); session.onContent(INSTAGRAM) }
            if (pages) session.onWindows(fresh = true)
            pass(50)
        }
        return null
    }

    private fun check(size: Int, millisEach: Long, invisibleFor: Long = 0, sectionAt: Int = size - 1, pages: Boolean = false, within: Long) {
        for (events in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val visibleFrom = h.clock.elapsed() + invisibleFor
            h.phone.sections = listOf(REELS)
            h.phone.page = SlowPage(size, millisEach, visibleFrom, sectionAt)
            h.open()
            val took = h.untilCovered(visibleFrom, events, pages)
            val what = "$size elements of $millisEach ms, invisible for $invisibleFor ms, events: $events"
            assertNotNull("$what: never", took)
            assertEquals("$what: it opened here, so Back would close the app", 0, h.phone.backs)
            assertTrue("$what: $took ms", took!! <= within)
        }
    }

    @Test fun `a fast page is covered at once`() = check(size = 50, millisEach = 0, within = 50)

    @Test fun `on a normal phone the first read is enough`() = check(size = 390, millisEach = 1, within = 400)

    @Test fun `a page that takes longer than one read is covered`() = check(size = 100, millisEach = 6, within = 1_500)

    /** One full read takes 2.4 seconds here. */
    @Test fun `a page that takes many reads is covered`() = check(size = 400, millisEach = 6, within = 3_000)

    @Test fun `news about the page doesn't make a slow read start over`() = check(size = 400, millisEach = 6, pages = true, within = 3_000)

    @Test fun `a page that is never read completely still gets its section found`() {
        check(size = 5_000, millisEach = 6, sectionAt = 300, within = 3_000)
        check(size = 5_000, millisEach = 0, sectionAt = 300, within = 50)
    }

    @Test fun `waiting between failed reads holds back nothing that Android reports, and starts over on a new page`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(REELS)
        h.phone.readable = false
        h.open(); h.pass(60_000)
        h.phone.readable = true
        h.session.onContent(INSTAGRAM); h.pass(450)
        assertTrue(h.cover.areas.isNotEmpty())

        val other = Harness(blocked(INSTAGRAM_REELS)).start()
        other.phone.readable = false
        other.open(); other.pass(60_000)
        other.session.onWindows(fresh = true)
        val start = other.scheduler.currentTime
        other.pass(4_000)
        val tries = other.phone.reads.map { it - start }.filter { it >= 0 }
        assertTrue("$tries", tries.size >= 4 && tries[1] <= 700)
    }

    @Test fun `a page that is invisible at first is covered soon after it can be seen`() {
        for (time in listOf(300L, 1_000L, 2_000L, 3_600L, 6_000L, 15_000L)) check(size = 50, millisEach = 1, invisibleFor = time, within = 2_600)
    }

    @Test fun `a slow page that is invisible at first is covered too`() {
        for (time in listOf(1_000L, 3_600L, 10_000L)) check(size = 200, millisEach = 6, invisibleFor = time, within = 4_500)
    }

    @Test fun `Back still leaves a section that was opened from a slow page, or from one that is never read completely`() {
        for ((size, millisEach) in listOf(200 to 6L, 5_000 to 0L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.phone.page = SlowPage(size, millisEach)
            h.open(); h.pass(5_000)
            h.phone.page = null
            h.phone.onBack = { h.phone.sections = emptyList() }
            h.show(REELS); h.pass(1_500)
            assertEquals("$size elements", 1, h.phone.backs)
        }
    }

    @Test fun `the cover over a slow still page stays, without reading all the time`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(REELS)
        h.phone.page = SlowPage(400, 6)
        h.open()
        assertNotNull(h.untilCovered(h.clock.elapsed(), events = false))
        h.pass(3_000)
        val reads = h.phone.reads.size
        repeat(600) {
            h.pass(100)
            assertTrue("covered after ${it * 100} ms", h.cover.areas.isNotEmpty())
        }
        assertTrue("${h.phone.reads.size - reads} reads in a minute", h.phone.reads.size - reads <= 30)
    }

    @Test fun `an uncovered slow page that is still isn't read for ever`() {
        for (size in listOf(400, 900)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.phone.page = SlowPage(size, 6)
            h.open(); h.pass(20_000)
            val reads = h.phone.reads.size
            h.pass(60_000)
            assertEquals("$size elements", reads, h.phone.reads.size)
        }
    }

    @Test fun `an app that doesn't answer at first is covered soon after it does`() {
        for (events in listOf(false, true)) for (time in listOf(1_000L, 4_000L, 12_000L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.phone.sections = listOf(REELS)
            h.phone.readable = false
            h.open()
            if (events) h.play(time) else h.pass(time)
            assertNull(h.cover.areas.firstOrNull())
            h.phone.readable = true
            // An app that has just drawn its page reports that.
            h.session.onContent(INSTAGRAM)
            val took = h.untilCovered(h.clock.elapsed(), events)
            assertTrue("after $time ms, events: $events: $took ms", took != null && took <= 500)
        }
    }
}
