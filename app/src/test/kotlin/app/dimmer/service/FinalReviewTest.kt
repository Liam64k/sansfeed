package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.SectionMode
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Findings of the last review rounds. Each test states what should happen. */
@OptIn(ExperimentalCoroutinesApi::class)
class FinalReviewTest {
    private val grey = AppSettings(greyscale = GreyscaleMode.WHOLE_APP)
    private val explore = blocked(Section.INSTAGRAM_EXPLORE)

    private fun beforeReels() = Harness(blocked(INSTAGRAM_REELS)).start().apply {
        open()
        pass(5_500)
        assertTrue(phone.reads.isNotEmpty())
    }

    @Test fun `an exit that Android never reports doesn't leave a cover on other apps`() {
        with(Harness(explore).start()) {
            phone.sections = listOf(EXPLORE)
            open(); pass(2_000)
            assertTrue(cover.areas.isNotEmpty())
            phone.windows = listOf(app(LAUNCHER))
            pass(7_000)
            assertTrue(cover.areas.isEmpty())
        }
    }

    @Test fun `an empty list of windows can't keep a cover up`() {
        with(Harness(explore).start()) {
            phone.sections = listOf(EXPLORE)
            open(); pass(2_000)
            assertTrue(cover.areas.isNotEmpty())
            windows()
            assertTrue(cover.areas.isEmpty())
            pass(10_000)
            assertTrue(cover.areas.isEmpty())
        }
    }

    @Test fun ambiguousFocusCannotAuthorizeGlobalBack() {
        with(beforeReels()) {
            windows(app(INSTAGRAM), app(DIALER, layer = 2))
            show(REELS)
            pass(500)
            assertEquals(0, phone.backs)
        }
    }

    @Test fun lateWindowNotificationCannotRestartListeningAfterStop() {
        with(Harness(explore).start()) {
            open()
            session.stop()
            session.onWindows(fresh = true)
            pass(0)
            assertEquals(Listening.NOTHING, phone.level)
        }
    }

    @Test fun `time used is exactly the time in front, across midnight and quick switching`() = repeat(60) { seed ->
        val random = Random(seed)
        val h = Harness(startAt = "2026-03-10T23:55").start()
        h.usage.slow = listOf(0L, 40, 3_000).random(random)
        var expected = 0L
        repeat(200) {
            val here = random.nextBoolean()
            if (here) h.open() else h.open(LAUNCHER)
            val time = listOf(5L, 200, 900, 4_000, 70_000).random(random)
            h.pass(time)
            if (here) expected += time
        }
        h.open(LAUNCHER); h.pass(3_000_000)
        assertEquals("Seed $seed", expected, h.usage.total())
    }

    @Test fun `when Android can't say what is in front for long, grey goes, and comes back with the app`() {
        with(Harness(grey).start()) {
            open(); pass(3_000)
            windows(); pass(1_900)
            assertTrue(this.grey.on)
            pass(200)
            assertFalse(this.grey.on)
            open()
            assertTrue(this.grey.on)
        }
    }

    @Test fun newerContentInvalidatesBackEvenWithTheSameWindowId() {
        with(beforeReels()) {
            phone.duringRead = {
                phone.duringRead = {}
                show() // The reader already copied Reels. The same activity now shows messages.
            }
            show(REELS)
            pass(500)
            assertEquals(0, phone.backs)
        }
    }

    @Test fun configurationChangeInvalidatesAnInFlightReadEvenAtTheSameSize() {
        with(beforeReels()) {
            phone.duringRead = {
                phone.duringRead = {}
                phone.sections = emptyList()
                session.onScreenChanged()
            }
            show(REELS)
            pass(500)
            assertEquals(0, phone.backs)
        }
    }

    @Test fun nullPackageExitFromShortVideoDoesNotStrandGreyscale() {
        with(Harness(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)).start()) {
            phone.sections = listOf(REELS)
            open()
            pass(2000)
            assertTrue(grey.on)
            phone.sections = emptyList()
            session.onContent(null)
            pass(5000)
            assertFalse(grey.on)
        }
    }

    @Test fun `a video that changes all the time is still left`() {
        with(beforeReels()) {
            phone.duringRead = { session.onContent(INSTAGRAM) }
            phone.onBack = { phone.sections = emptyList() }
            show(REELS); play(1_000)
            assertEquals(1, phone.backs)
        }
    }

    @Test fun rejectedGlobalActionDoesNotEscapeTheMainCoroutine() {
        with(beforeReels()) {
            phone.onBack = { throw SecurityException("access withdrawn") }
            show(REELS)
            pass(200) // Harness reports uncaught exceptions here.
            assertEquals(1, phone.backs)
        }
    }

    @Test fun `every clean-up step runs even if one fails`() {
        val h = Harness(grey).start()
        h.open(); h.pass(3_000)
        assertTrue(h.grey.on)
        h.cover.failsToHide = true
        h.session.stop(); h.pass(0)
        assertFalse(h.grey.on)
        assertEquals(Listening.NOTHING, h.phone.level)
        assertEquals("close", h.captures.log.last())
    }

    @Test fun `if Android refuses the choice of events it is asked again`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.refusesToListen = true
        h.open(); h.pass(1_000)
        h.phone.refusesToListen = false
        h.session.onWindows(); h.pass(0)
        assertEquals(Listening.SCREEN, h.phone.level)
    }

    /** A read that ran out of time or elements proves nothing about what it lacks. */
    @Test fun `reads cut short do not switch grey off and on`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)).start()
        h.phone.sections = listOf(REELS)
        h.open()
        h.play(3_000)
        assertTrue("grey in Reels", h.grey.on)
        val before = h.grey.log.size
        repeat(10) {
            h.phone.complete = false
            h.phone.sections = emptyList()
            h.play(400)
            h.phone.complete = true
            h.phone.sections = listOf(REELS)
            h.play(400)
        }
        assertEquals("changes of the whole display in 8 seconds inside Reels", 0, h.grey.log.size - before)
    }

    /** Nothing moves and Android reports nothing, yet the screen is read for as long as the cover is up. */
    @Test fun `a cover over a still screen settles`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open()
        h.pass(10_000)
        assertTrue("covered", h.cover.areas.isNotEmpty())
        val before = h.phone.reads.size
        h.pass(60_000)
        val reads = h.phone.reads.size - before
        assertTrue("still covered", h.cover.areas.isNotEmpty())
        assertTrue("$reads reads in a minute without any event", reads <= 30)
    }

    /** The same still screen without a cover, to show that only the cover keeps reading. */
    @Test fun `control - an uncovered still screen settles`() {
        val h = Harness(AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK))).start()
        h.open()
        h.pass(10_000)
        val before = h.phone.reads.size
        h.pass(60_000)
        assertEquals(0, h.phone.reads.size - before)
    }

    @Test fun `when every read is cut short, grey ends after a while`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)).start()
        h.phone.sections = listOf(REELS)
        h.open(); h.play(3_000)
        h.phone.complete = false
        h.show(); h.pass(4_000)
        assertTrue(h.grey.on)
        h.pass(3_000)
        assertFalse(h.grey.on)
    }

    @Test fun `a change under a cover on a still screen is noticed at once`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(13_000)
        val moved = EXPLORE.copy(region = TOP_HALF)
        h.show(moved); h.pass(400)
        assertEquals(TOP_HALF, h.cover.areas.single().region)
        h.pass(13_000)
        h.phone.hasGaps = true
        h.show(); h.pass(300)
        assertTrue("It doesn't flicker", h.cover.areas.isNotEmpty())
        h.phone.hasGaps = false
        h.session.onContent(INSTAGRAM); h.pass(300)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `grey that failed to start is tried once more in a visit`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.WHOLE_APP)).start()
        h.grey.failures = 2
        h.open(); h.pass(4_900)
        assertEquals(1, h.grey.failures)
        h.pass(60_000)
        assertFalse(h.grey.on)
        assertEquals(0, h.grey.failures)
        h.open(LAUNCHER); h.open(); h.pass(0)
        assertTrue(h.grey.on)
    }

    private val popUp = app(CHROME, Bounds(500, 1200, 1060, 2100), layer = 2, focused = false)

    @Test fun `with a small pop-up window over the app, everything works as usual`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.windows(app(INSTAGRAM), popUp); h.pass(5_500)
        h.phone.onBack = { h.phone.sections = emptyList() }
        h.show(REELS); h.pass(500)
        assertEquals(1, h.phone.backs)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(6_000, h.usage.on("2026-03-10"))
    }

    @Test fun `while the pop-up window is being used, nothing is pressed and it isn't covered`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.windows(app(INSTAGRAM), popUp); h.pass(5_500)
        h.windows(popUp.copy(focused = true), app(INSTAGRAM, focused = false))
        h.show(REELS); h.play(2_000)
        assertEquals(0, h.phone.backs)
        assertTrue(h.cover.areas.isEmpty())
        h.phone.onBack = { h.phone.sections = emptyList() }
        h.windows(app(INSTAGRAM), popUp); h.play(1_000)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `a full-screen window over the app means it isn't in use, whatever has the focus`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.pass(3_000)
        h.windows(app(INSTAGRAM), app(DIALER, layer = 2, focused = false))
        h.show(REELS); h.play(3_000)
        assertTrue(h.cover.areas.isEmpty())
        assertEquals(0, h.phone.backs)
    }

    @Test fun `a cover makes way for a pop-up in use, and stays around it`() {
        val video = REELS.copy(region = Bounds(0, 200, 1000, 2000))
        fun coverWith(popUp: Bounds): List<Bounds> {
            val h = Harness(blocked(INSTAGRAM_REELS)).apply { reelsEscape = Escape.COVER }.start()
            h.windows(app(CHROME, popUp, layer = 2), app(INSTAGRAM, focused = false))
            h.show(video); h.play(1_000)
            return h.cover.areas.map { it.region }
        }
        assertEquals("200 x 150 pixels", listOf(Bounds(0, 200, 1000, 1850), Bounds(0, 1850, 800, 2000)), coverWith(Bounds(800, 1850, 1080, 2300)))
        assertEquals("only the edge", listOf(video.region), coverWith(Bounds(0, 1990, 1080, 2400)))
    }

    @Test fun `in split screen a shared edge or rounded corner doesn't take the cover away`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).apply { reelsEscape = Escape.COVER }.start()
        val top = Bounds(0, 0, 1080, 1210)
        h.windows(app(CHROME, Bounds(0, 1190, 1080, 2400), layer = 2), app(INSTAGRAM, top, focused = false))
        h.show(REELS.copy(region = Bounds(0, 200, 1080, 1210))); h.play(1_000)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `an invisible app window in front doesn't end grey, and is read again without any event`() {
        val h = Harness(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)).start()
        h.phone.sections = listOf(REELS)
        h.open(); h.play(3_000)
        val before = h.grey.log.size
        val screen = h.phone.screen
        h.phone.screen = ScreenNode(visible = false)
        h.show(); h.pass(2_000)
        assertTrue(h.grey.on)
        h.phone.screen = screen
        h.phone.sections = listOf(REELS); h.pass(4_000)
        assertTrue(h.grey.on)
        assertEquals(before, h.grey.log.size)
        h.show(); h.pass(2_000)
        assertFalse("Really gone", h.grey.on)
    }

    @Test fun `Reels that Android first reports as invisible is still left, without any event`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.pass(5_500)
        h.phone.onBack = { h.phone.sections = emptyList() }
        val screen = h.phone.screen
        h.phone.screen = ScreenNode(visible = false)
        h.show(); h.pass(300)
        h.phone.screen = screen
        h.phone.sections = listOf(REELS); h.pass(1_500)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `a window that stays invisible is not read over and over`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).apply { reelsEscape = Escape.COVER }.start()
        h.phone.screen = ScreenNode(visible = false)
        h.open(); h.pass(60_000)
        assertTrue("${h.phone.reads.size} reads", h.phone.reads.size <= 35)
        // Android can call a window invisible for a long time and never report that it isn't any more.
        h.phone.screen = ScreenNode(children = List(40) { ScreenNode() })
        h.phone.sections = listOf(REELS); h.pass(6_000)
        assertTrue(h.cover.areas.isNotEmpty())
    }

    @Test fun `when the keyboard opens or closes, the screen is read afresh, also once it has settled`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.play(3_000)
        fun freshFrom(start: Long) = h.phone.freshReads.filter { it >= start }
        for (windows in listOf(listOf(keyboard(), app(INSTAGRAM)), listOf(app(INSTAGRAM)))) {
            val start = h.scheduler.currentTime
            h.windows(*windows.toTypedArray()); h.pass(1_500)
            assertTrue(freshFrom(start).any { it - start <= 400 })
            assertTrue(freshFrom(start).any { it - start >= 500 })
            val later = h.scheduler.currentTime
            h.play(2_000)
            assertTrue("Then as usual", freshFrom(later).isEmpty())
        }
    }

    @Test fun `a new window is read afresh at once and when it has settled`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.play(3_030)
        val start = h.scheduler.currentTime
        h.windows(app(INSTAGRAM).copy(id = 77)); h.play(1_500)
        val fresh = h.phone.freshReads.map { it - start }.filter { it >= 0 }
        assertTrue("$fresh", fresh.first() <= 400 && fresh.any { it in 500..1_000 })
        assertEquals("Every read in the first second", h.phone.reads.map { it - start }.filter { it in 0..999 }, fresh.filter { it < 1_000 })
    }

    @Test fun `a new page in the same window is read afresh`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.play(4_000)
        val start = h.scheduler.currentTime
        h.session.onWindows(fresh = true); h.play(1_500)
        val fresh = h.phone.freshReads.map { it - start }.filter { it >= 0 }
        assertTrue("$fresh", fresh.first() <= 400 && fresh.any { it in 500..1_000 })
    }

    @Test fun `a section that Android's copy lacks is found once the screen is still, and then reading stops`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.play(5_500)
        h.phone.onBack = { h.phone.sections = emptyList() }
        h.phone.sectionsRemembered = emptyList()
        h.show(REELS); h.pass(1_500)
        assertEquals(1, h.phone.backs)
        h.pass(5_000)
        val before = h.phone.reads.size
        h.pass(60_000)
        assertEquals(before, h.phone.reads.size)
    }

    @Test fun `while a cover is over a still screen, no read uses Android's copy`() {
        val h = Harness(blocked(Section.INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.pass(10_000)
        val start = h.scheduler.currentTime
        h.pass(30_000)
        val reads = h.phone.reads.filter { it > start }
        assertTrue(reads.isNotEmpty())
        assertEquals(reads, h.phone.freshReads.filter { it > start })
        h.phone.sectionsRemembered = listOf(EXPLORE)
        h.phone.sections = emptyList(); h.pass(8_000)
        assertTrue("The section was gone without an event", h.cover.areas.isEmpty())
    }

    @Test fun `a stream of changes is read from Android's copy, with a fresh read every few seconds`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.open(); h.play(5_000)
        val start = h.scheduler.currentTime
        h.play(30_000)
        val fresh = h.phone.freshReads.count { it > start }
        val all = h.phone.reads.count { it > start }
        assertTrue("$fresh of $all", all >= 50 && fresh in 5..7)
        h.phone.onBack = { h.phone.sections = emptyList() }
        h.phone.sectionsRemembered = emptyList()
        h.phone.sections = listOf(REELS); h.play(6_000)
        assertEquals("Found although the copy never shows it", 1, h.phone.backs)
    }
}
