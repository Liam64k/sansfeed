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
            // An app reports a few while it opens.
            if (pages && clock.elapsed() < from + 1_000) session.onWindows(fresh = true)
            pass(50)
        }
        return null
    }

    private fun check(size: Int, millisEach: Long, invisibleFor: Long = 0, sectionAt: Int = size - 1, pages: Boolean = false, within: Long) {
        for (events in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val visibleFrom = h.clock.elapsed() + invisibleFor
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

    @Test fun `news about the page only means that one more read has to confirm it`() = check(size = 400, millisEach = 6, pages = true, within = 5_000)

    @Test fun `a very big page still gets its section found`() {
        check(size = 900, millisEach = 0, within = 50)
        check(size = 900, millisEach = 1, within = 2_000)
        check(size = 2_500, millisEach = 1, sectionAt = 300, within = 2_800)
    }

    @Test fun `one element that is always missing doesn't hide a section`() {
        for (events in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.phone.page = SlowPage(50, 0, missing = setOf(20))
            h.open()
            val took = h.untilCovered(h.clock.elapsed(), events)
            assertTrue("events: $events: $took ms", took != null && took <= 50)
        }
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

    @Test fun `Back still leaves a section that was opened from a slow page`() {
        for ((size, millisEach) in listOf(200 to 6L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.phone.page = SlowPage(size, millisEach, hasSection = false)
            h.open(); h.pass(5_000)
            h.phone.page = null
            h.phone.onBack = { h.phone.sections = emptyList() }
            h.show(REELS); h.pass(1_500)
            assertEquals("$size elements", 1, h.phone.backs)
        }
    }

    @Test fun `the cover over a slow still page stays, without reading all the time`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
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
            h.phone.page = SlowPage(size, 6, hasSection = false)
            h.open(); h.pass(20_000)
            val reads = h.phone.reads.size
            h.pass(60_000)
            val more = h.phone.reads.size - reads
            // What lies beyond the limit is unknown, so that page is looked at again now and then.
            assertTrue("$size elements: $more", more <= if (size <= 600) 1 else 3)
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

    private fun Harness.show(page: SlowPage) = apply { phone.page = page; open() }

    @Test fun `a slow section opened from another page is left or covered, also while it keeps changing`() {
        for (events in listOf(false, true)) for (millisEach in listOf(3L, 6L, 12L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, millisEach, hasSection = false)); h.pass(5_000)
            h.phone.onBack = { h.phone.page = SlowPage(100, millisEach, hasSection = false) }
            val page = SlowPage(200, millisEach)
            h.phone.page = page
            val from = h.clock.elapsed()
            while (h.phone.backs == 0 && h.cover.areas.isEmpty() && h.clock.elapsed() < from + 20_000) {
                if (events) page.changed()
                h.session.onContent(INSTAGRAM); h.pass(50)
            }
            val took = h.clock.elapsed() - from
            assertTrue("$millisEach ms each, events: $events: $took ms", took <= 2 * 200 * millisEach + 500)
        }
    }

    /** The app shows [from], and half a second into a read of it the user swipes to [to] in the same window. */
    private fun Harness.swipe(from: SlowPage, to: SlowPage, settled: Boolean) {
        show(from)
        if (settled) { pass(6_000); session.onWindows(fresh = true) }
        pass(500)
        phone.page = to
        session.onContent(INSTAGRAM)
    }

    @Test fun `a swipe to a section in the middle of a slow read is noticed soon`() {
        val limits = mapOf((100 to 100) to 1_500L, (400 to 100) to 3_000L, (400 to 400) to 5_000L, (600 to 100) to 4_000L)
        val took = mutableListOf<String>()
        var late = false
        for ((sizes, within) in limits) for (events in listOf(false, true)) for (settled in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val reels = SlowPage(sizes.second, 6)
            h.swipe(SlowPage(sizes.first, 6, hasSection = false), reels, settled)
            h.phone.onBack = { h.phone.page = SlowPage(100, 6, hasSection = false) }
            val from = h.clock.elapsed()
            while (h.phone.backs == 0 && h.cover.areas.isEmpty() && h.clock.elapsed() < from + 20_000) {
                if (events) { reels.changed(); h.session.onContent(INSTAGRAM) }
                h.pass(50)
            }
            val time = h.clock.elapsed() - from
            took += "$sizes events=$events settled=$settled: $time ms"
            if (time > within) late = true
        }
        println("SWIPE\n" + took.joinToString("\n"))
        assertTrue(took.joinToString("\n"), !late)
    }

    @Test fun `what was found before a swipe away never leads to Back on the next page`() {
        val wrong = mutableListOf<String>()
        for (millisEach in listOf(2L, 6L)) for (sectionAt in listOf(10, 60, 150)) for (after in 50L..2_500L step 50) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, millisEach, hasSection = false)); h.pass(6_000)
            h.phone.page = SlowPage(300, millisEach, sectionAt = sectionAt)
            // A video plays, so something changes all the time and each read needs most of the page anew.
            repeat((after / 50).toInt()) { h.phone.page?.forget(); h.session.onContent(INSTAGRAM); h.pass(50) }
            if (h.phone.backs > 0) continue
            h.phone.page = SlowPage(100, millisEach, hasSection = false)
            h.play(4_000)
            if (h.phone.backs > 0) wrong += "$millisEach ms each, section at $sectionAt, swiped after $after ms"
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun `a cover never lands on an area that was found before the page changed`() {
        for (after in 500L..2_200L step 100) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            // Until the time used today is known nothing can be decided.
            h.usage.slow = 2_300
            h.show(SlowPage(400, 6, sectionAt = 10)); h.pass(after)
            val next = SlowPage(100, 6, hasSection = false)
            h.phone.page = next
            h.session.onContent(INSTAGRAM); h.pass(6_000)
            val at = h.cover.firstShownAt?.minus(h.clock.elapsed() - 6_000)
            assertTrue("changed after $after ms, covered $at ms later", at == null || at <= 1_000)
        }
    }

    @Test fun `a cover goes soon after a swipe away from a slow page`() {
        val took = mutableListOf<Long>()
        // At every moment, so also in the middle of the read that checks the page.
        for (after in 5_000L..32_000L step 300) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(400, 6)); h.pass(after)
            assertTrue(h.cover.areas.isNotEmpty())
            h.phone.page = SlowPage(100, 6, hasSection = false)
            h.session.onContent(INSTAGRAM)
            val from = h.clock.elapsed()
            while (h.cover.areas.isNotEmpty() && h.clock.elapsed() < from + 20_000) h.pass(50)
            took += h.clock.elapsed() - from
        }
        println("COVER GONE after ${took.min()} to ${took.max()} ms, median ${took.sorted()[took.size / 2]}")
        assertTrue("${took.max()} ms", took.max() <= 4_500)
    }

    @Test fun `a slow section that never stops changing doesn't stay open`() {
        for (millisEach in listOf(2L, 4L, 6L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, millisEach, hasSection = false)); h.pass(6_000)
            h.phone.page = SlowPage(300, millisEach)
            val from = h.clock.elapsed()
            while (h.phone.backs == 0 && h.cover.areas.isEmpty() && h.clock.elapsed() < from + 20_000) {
                h.phone.page?.forget(); h.session.onContent(INSTAGRAM); h.pass(50)
            }
            val took = h.clock.elapsed() - from
            assertTrue("$millisEach ms each: $took ms", took <= 4_000)
        }
    }

    @Test fun `one slow but complete read doesn't end the fresh reads`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        val page = SlowPage(100, 5, hasSection = false)
        h.show(page); h.pass(3_000)
        page.millisEach = 0
        // Reels opens in the same window, and Android's copy goes on without it.
        page.hasSection = true
        h.session.onContent(INSTAGRAM); h.pass(6_000)
        assertTrue("on a screen that is still", h.phone.backs > 0 || h.cover.areas.isNotEmpty())

        val busy = Harness(blocked(INSTAGRAM_REELS)).start()
        val video = SlowPage(100, 5, hasSection = false)
        busy.show(video); busy.play(3_000)
        video.millisEach = 0
        video.hasSection = true
        busy.play(6_000)
        assertTrue("while changes go on", busy.phone.backs > 0 || busy.cover.areas.isNotEmpty())
    }

    @Test fun `window checks during a slow read don't undo its progress`() {
        for (every in listOf(250L, 500L)) for (events in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val from = h.clock.elapsed()
            h.show(SlowPage(400, 6, forgottenEvery = every))
            while (h.cover.firstShownAt == null && h.clock.elapsed() < from + 20_000) {
                if (events && h.clock.elapsed() < from + 1_000) h.session.onWindows(fresh = true)
                h.pass(50)
            }
            val took = h.cover.firstShownAt?.minus(from)
            // An event says that a page opened, so then a second read has to confirm it.
            assertTrue("every $every ms, events: $events: $took", took != null && took <= if (events) 5_000 else 3_000)
        }
    }

    @Test fun `a page that can't be read to its end proves nothing, and is tried again without any event`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        val page = SlowPage(200, 1, missing = (130 until 200).toSet())
        h.show(page); h.pass(20_000)
        page.missing = emptySet()
        h.pass(31_000)
        assertTrue(h.cover.areas.isNotEmpty())
        assertEquals("The app opened here", 0, h.phone.backs)
    }

    @Test fun `a section beyond what can be read doesn't count as absent`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(5_000, 0, sectionAt = 4_000)); h.pass(5_000)
        h.phone.page = SlowPage(50, 0)
        h.session.onContent(INSTAGRAM); h.pass(2_000)
        assertTrue(h.cover.areas.isNotEmpty())
        assertEquals(0, h.phone.backs)
    }

    @Test fun `one missing window after a series of invisible ones doesn't end the checks`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(50, 0, visibleFrom = h.clock.elapsed() + 14_000)); h.pass(11_000)
        h.phone.readable = false
        val reads = h.phone.reads.size
        while (h.phone.reads.size == reads) h.pass(50)
        h.phone.readable = true; h.pass(6_000)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `a slow page isn't kept busy by checking it`() {
        for (events in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val page = SlowPage(400, 6)
            h.show(page); h.pass(5_000)
            val before = page.spent
            val from = h.scheduler.currentTime
            while (h.scheduler.currentTime < from + 60_000) {
                if (events) h.session.onContent(INSTAGRAM)
                h.pass(100)
                assertTrue("covered, events: $events", h.cover.areas.isNotEmpty())
            }
            assertTrue("events: $events: ${page.spent - before} ms of reading in a minute", page.spent - before <= 13_000)
        }
    }

    // From the review of 459e3c0

    @Test fun `opening a page makes what a slow read found before it useless`() {
        for (after in 100L..2_300L step 200) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, 6, hasSection = false)); h.pass(6_000)
            h.phone.page = SlowPage(400, 6)
            h.session.onContent(INSTAGRAM); h.pass(after)
            // Android reports the page, but no change inside it.
            h.phone.page = SlowPage(100, 6, hasSection = false)
            h.session.onWindows(fresh = true); h.pass(6_000)
            assertEquals("after $after ms", 0, h.phone.backs)
            assertNull("after $after ms", h.cover.firstShownAt)
        }
    }

    @Test fun `a page that changed while it was read is nothing to go back to`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(400, 6, hasSection = false)); h.pass(500)
        h.phone.page = SlowPage(50, 0)
        h.session.onContent(INSTAGRAM); h.pass(6_000)
        assertEquals("The app opened on it", 0, h.phone.backs)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `on a quiet slow screen a section that Android's copy hides is found within seconds`() {
        for (quiet in listOf(3_000L, 8_000L, 20_000L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val page = SlowPage(400, 6, hasSection = false)
            h.show(page); h.pass(quiet)
            page.hasSection = true
            val from = h.clock.elapsed()
            while (h.phone.backs == 0 && h.cover.areas.isEmpty() && h.clock.elapsed() < from + 40_000) {
                page.changed(); h.session.onContent(INSTAGRAM); h.pass(50)
            }
            val took = h.clock.elapsed() - from
            assertTrue("after $quiet ms: $took ms", took <= 6_500)
        }
    }

    @Test fun `a page that is drawn seconds after the app opened is found without any event`() {
        for (after in listOf(1_200L, 1_800L, 2_700L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val page = SlowPage(50, 0, hasSection = false)
            h.show(page); h.pass(after)
            page.hasSection = true
            h.pass(3_200 - after)
            assertTrue("drawn after $after ms", h.cover.areas.isNotEmpty())
        }
    }

    @Test fun `what was found doesn't get younger while the main thread is held up`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(100, 6, hasSection = false)); h.pass(6_000)
        val page = SlowPage(100, 6)
        h.phone.page = page
        h.session.onContent(INSTAGRAM); h.pass(100)
        h.mainBusyUntil = h.now() + 3_500
        h.pass(1_500)
        // They have gone on, and that news is waiting as well.
        h.phone.page = SlowPage(100, 6, hasSection = false)
        h.pass(2_050)
        h.session.onContent(INSTAGRAM); h.pass(4_000)
        assertEquals(0, h.phone.backs)
        assertNull(h.cover.firstShownAt)
    }

    @Test fun `a blocked section doesn't wait for the time used today`() {
        for (settings in listOf(blocked(INSTAGRAM_REELS), blocked(INSTAGRAM_REELS).copy(dailyLimitMinutes = 30))) {
            val h = Harness(settings).start()
            h.usage.slow = 4_000
            h.show(SlowPage(50, 0)); h.pass(100)
            assertTrue(h.cover.areas.isNotEmpty())
        }
        val paused = Harness(waiting(INSTAGRAM_REELS).copy(dailyLimitMinutes = 30)).start()
        paused.usage.slow = 4_000
        paused.show(SlowPage(50, 0)); paused.pass(100)
        assertNull("Which pause it is depends on it", paused.pause.showing)
    }

    @Test fun `a slow page that changes completely all the time isn't read all the time, and stays covered`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        val page = SlowPage(400, 6)
        h.show(page)
        fun play(millis: Long, each: () -> Unit = {}) = repeat((millis / 50).toInt()) {
            page.forget(); h.session.onContent(INSTAGRAM); h.pass(50); each()
        }
        play(10_000)
        val before = page.spent
        play(60_000) { assertTrue(h.cover.areas.isNotEmpty()) }
        assertTrue("${page.spent - before} ms of reading in a minute", page.spent - before <= 36_000)
    }

    @Test fun `reads that are cut off don't end the stay in a section`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(50, 0, hasSection = false, isFeed = true)); h.pass(3_000)
        h.phone.page = SlowPage(50, 0)
        h.session.onContent(INSTAGRAM); h.pass(5_000)
        assertEquals(2, h.phone.backs)
        // It takes 10 seconds to read this now, and the video comes last.
        h.phone.page = SlowPage(100, 100)
        h.play(30_000)
        h.phone.page = SlowPage(50, 0)
        h.play(3_000)
        assertEquals("Back didn't help here before", 2, h.phone.backs)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    // From the review of bbaca1e

    private val reports = listOf<Harness.() -> Unit>({ session.onContent(INSTAGRAM) }, { session.onWindows(fresh = true) })

    @Test fun `a page that is only loading is nothing to go back to`() {
        for ((how, report) in reports.withIndex()) for (after in listOf(1_800L, 3_100L, 4_500L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(40, 0, hasSection = false)); h.pass(after)
            h.phone.page = SlowPage(50, 0)
            h.report(); h.pass(6_000)
            assertEquals("report $how after $after ms: the app opened on Reels", 0, h.phone.backs)
            assertTrue(h.cover.areas.isNotEmpty())
        }
    }

    @Test fun `from the feed Back comes at once, and from any page after five seconds`() {
        for ((how, report) in reports.withIndex()) for ((isFeed, after) in listOf(true to 2_000L, true to 4_000L, false to 5_200L, false to 9_000L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            val before = SlowPage(40, 0, hasSection = false, isFeed = isFeed)
            h.show(before); h.pass(after)
            h.phone.page = SlowPage(50, 0)
            h.phone.onBack = { h.phone.page = before }
            h.report(); h.pass(200)
            assertEquals("report $how after $after ms, feed: $isFeed", 1, h.phone.backs)
            assertNull(h.cover.firstShownAt)
        }
    }

    @Test fun `a small feed is a page to go back to as well`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        val feed = SlowPage(20, 0, hasSection = false, isFeed = true)
        h.show(feed); h.pass(2_000)
        h.phone.page = SlowPage(20, 0)
        h.phone.onBack = { h.phone.page = feed }
        h.session.onContent(INSTAGRAM); h.pass(200)
        assertEquals(1, h.phone.backs)
        // Without the feed it is a logo or a message about the connection.
        val other = Harness(blocked(INSTAGRAM_REELS)).start()
        other.show(SlowPage(20, 0, hasSection = false)); other.pass(9_000)
        other.phone.page = SlowPage(20, 0)
        other.session.onContent(INSTAGRAM); other.pass(200)
        assertEquals(0, other.phone.backs)
        assertTrue(other.cover.areas.isNotEmpty())
    }

    @Test fun `a cover goes when its area is gone, also while the time used is unknown`() {
        val h = Harness(blocked(app.dimmer.core.model.Section.INSTAGRAM_EXPLORE)).start()
        h.usage.slow = 4_000
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(300)
        assertTrue(h.cover.areas.isNotEmpty())
        h.show(EXPLORE.copy(region = null)); h.pass(1_700)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `a pause for a section doesn't come up on what was found before a page opened`() {
        for (millisEach in listOf(1L, 6L)) for (part in listOf(1, 5, 9)) {
            val h = Harness(waiting(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, millisEach, hasSection = false, isFeed = true)); h.pass(6_000)
            val reads = h.phone.reads.size
            h.phone.page = SlowPage(100, millisEach, sectionAt = 5)
            h.session.onContent(INSTAGRAM)
            while (h.phone.reads.size == reads) h.pass(1)
            h.pass(10 * millisEach * part)
            h.phone.page = SlowPage(100, millisEach, hasSection = false)
            h.session.onWindows(fresh = true); h.pass(6_000)
            assertEquals("$millisEach ms each, $part tenths read", 0, h.pause.shown)
        }
        // On the page itself it does come, and one that is up stays when Android reports a page.
        val h = Harness(waiting(INSTAGRAM_REELS)).start()
        h.show(SlowPage(50, 0)); h.pass(200)
        assertNotNull(h.pause.showing)
        h.session.onWindows(fresh = true); h.pass(0)
        assertNotNull(h.pause.showing)
        h.pass(3_000)
        assertNotNull(h.pause.showing)
        assertEquals(1, h.pause.shown)
    }

    @Test fun `a cover goes when its section is gone, also while the time used is unknown`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.usage.slow = 4_000
        h.show(SlowPage(50, 0)); h.pass(300)
        assertTrue(h.cover.areas.isNotEmpty())
        h.phone.page = SlowPage(50, 0, hasSection = false)
        h.session.onContent(INSTAGRAM); h.pass(1_700)
        assertTrue("After two seconds", h.cover.areas.isEmpty())
    }

    @Test fun `a cover goes after two reads without its section, however slow and busy the next page is`() {
        val took = mutableListOf<Long>()
        for (settled in listOf(200L, 8_000L)) for (after in 0L..500L step 50) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(50, 0)); h.pass(settled + after)
            assertTrue(h.cover.areas.isNotEmpty())
            val next = SlowPage(100, 5, hasSection = false)
            h.phone.page = next
            val from = h.clock.elapsed()
            while (h.cover.areas.isNotEmpty() && h.clock.elapsed() < from + 20_000) {
                next.forget(); h.session.onContent(INSTAGRAM); h.pass(50)
            }
            took += h.clock.elapsed() - from
        }
        assertTrue("$took", took.max() <= 2_000)
    }

    @Test fun `a cover goes from a page that is quiet and busy by turns`() {
        for (quiet in listOf(700L, 1_000L, 1_700L, 2_500L)) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(50, 0)); h.pass(8_000)
            h.phone.page = SlowPage(50, 0, hasSection = false)
            val from = h.clock.elapsed()
            while (h.cover.areas.isNotEmpty() && h.clock.elapsed() < from + 20_000) { h.session.onContent(INSTAGRAM); h.pass(quiet) }
            assertTrue("$quiet: ${h.clock.elapsed() - from} ms", h.clock.elapsed() - from <= 2_500)
        }
    }

    @Test fun `what was found before a page opened doesn't confirm what is found after it`() {
        for (after in 700L..1_900L step 50) {
            val h = Harness(blocked(INSTAGRAM_REELS)).start()
            h.show(SlowPage(100, 6, hasSection = false, isFeed = true)); h.pass(6_000)
            val reels = SlowPage(100, 6, sectionAt = 10)
            h.phone.page = reels
            while (h.now() < 6_000 + after && h.cover.areas.isEmpty()) { reels.forget(); h.session.onContent(INSTAGRAM); h.pass(50) }
            // It may have been covered by then, and rightly so.
            if (h.cover.firstShownAt != null || h.phone.backs > 0) continue
            h.phone.page = SlowPage(100, 6, hasSection = false)
            h.session.onWindows(fresh = true); h.pass(6_000)
            assertNull("opened after $after ms", h.cover.firstShownAt)
            assertEquals(0, h.phone.backs)
        }
        // The same for Back. With a gap in the page it takes two reads.
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.show(SlowPage(50, 0, hasSection = false, isFeed = true)); h.pass(6_000)
        h.phone.page = SlowPage(50, 0, missing = setOf(20))
        h.session.onContent(INSTAGRAM); h.pass(0)
        assertEquals(0, h.phone.backs)
        val reads = h.phone.reads.size
        h.session.onWindows(fresh = true)
        while (h.phone.backs == 0 && h.phone.reads.size < reads + 5) h.pass(10)
        assertEquals("Two reads of this page", reads + 2, h.phone.reads.size)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `an app that takes long to say nothing isn't asked all the time`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        val page = SlowPage(50, 0)
        page.refusesAfter = 2_000
        h.show(page); h.play(10_000)
        val before = page.spent
        h.play(60_000)
        assertTrue("${page.spent - before} ms in a minute", page.spent - before in 20_000..34_000)
        // But at once when a page opens in the middle of such a rest.
        while (h.phone.reads.last() + 2_500 != h.now()) h.play(50)
        page.refusesAfter = null
        h.session.onWindows(fresh = true); h.pass(200)
        assertTrue(h.cover.areas.isNotEmpty())
    }
}
