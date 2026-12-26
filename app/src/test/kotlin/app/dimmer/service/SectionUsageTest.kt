package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.model.Section.INSTAGRAM_STORIES
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Escape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which section the time in an app counts for. */
class SectionUsageTest {
    private fun Harness.leave() { open(LAUNCHER); pass(0) }

    private fun assertAbout(what: String, expected: Long, actual: Long, within: Long = 2_500) =
        assertTrue("$what: $actual instead of $expected", actual in expected - within..expected + within)

    @Test fun `each section gets its own time, and the total is exact`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(20_000)
        h.show(REELS); h.play(30_000)
        h.show(EXPLORE); h.play(10_000)
        h.show(); h.play(15_000)
        h.leave()
        assertAbout("feed", 20_000, h.usage.of(INSTAGRAM_FEED))
        assertAbout("Reels", 30_000, h.usage.of(INSTAGRAM_REELS))
        assertAbout("Explore", 10_000, h.usage.of(INSTAGRAM_EXPLORE), within = 4_500)
        assertAbout("the rest", 15_000, h.usage.of(null), within = 4_500)
        assertEquals(75_000L, h.usage.total())
    }

    @Test fun `the time in a section ends soon after it on a page where nothing moves`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.pass(20_000)
        // They open a message, and then only read.
        h.show(); h.pass(50_000)
        h.leave()
        assertAbout("feed", 20_000, h.usage.of(INSTAGRAM_FEED), within = 4_500)
        assertEquals(70_000L, h.usage.total())
    }

    @Test fun `a page with something missing doesn't go on counting for the section before it`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(20_000)
        h.phone.hasGaps = true
        h.show(); h.play(60_000)
        h.leave()
        assertAbout("feed", 20_000, h.usage.of(INSTAGRAM_FEED), within = 9_000)
    }

    @Test fun `losing a section for a moment changes nothing`() {
        val h = Harness(blocked(INSTAGRAM_REELS)).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(5_000)
        repeat(10) {
            h.show(); h.play(700)
            h.show(FEED); h.play(700)
        }
        h.leave()
        assertAbout("feed", 19_000, h.usage.of(INSTAGRAM_FEED), within = 500)
    }

    @Test fun `a covered section doesn't count, but the app does`() {
        val h = Harness(blocked(INSTAGRAM_EXPLORE)).start()
        h.phone.sections = listOf(EXPLORE)
        h.open(); h.play(30_000)
        assertTrue(h.cover.areas.isNotEmpty())
        h.leave()
        assertTrue("${h.usage.of(INSTAGRAM_EXPLORE)}", h.usage.of(INSTAGRAM_EXPLORE) <= 500)
        assertEquals(30_000L, h.usage.total())
    }

    @Test fun `a feed under the cover of its suggested posts doesn't count`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(FEED, SUGGESTED)
        h.open(); h.play(60_000)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
        h.leave()
        assertTrue("${h.usage.of(INSTAGRAM_FEED)}", h.usage.of(INSTAGRAM_FEED) <= 4_000)
        assertEquals(60_000L, h.usage.total())
    }

    @Test fun `a story opened from a covered feed counts as a story`() {
        val h = Harness(blocked(INSTAGRAM_FEED)).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(5_000)
        h.show(FEED, STORY); h.play(20_000)
        h.leave()
        assertAbout("stories", 20_000, h.usage.of(INSTAGRAM_STORIES), within = 1_000)
    }

    @Test fun `suggested posts and buttons aren't sections of their own`() {
        val h = Harness().start()
        h.phone.sections = listOf(SUGGESTED, REELS_BUTTON, FEED)
        h.open(); h.play(20_000)
        h.show(SUGGESTED, REELS_BUTTON); h.play(20_000)
        h.leave()
        assertEquals(0L, h.usage.of(INSTAGRAM_SUGGESTED) + h.usage.of(INSTAGRAM_REELS_BUTTON))
        assertAbout("feed", 20_000, h.usage.of(INSTAGRAM_FEED), within = 4_500)
        assertEquals(40_000L, h.usage.total())
    }

    @Test fun `when nothing is blocked the screen is read every two seconds at most, and nothing is done`() {
        for (settings in listOf(AppSettings(), AppSettings(greyscale = GreyscaleMode.WHOLE_APP))) {
            val h = Harness(settings).start()
            h.phone.sections = listOf(REELS, SUGGESTED, REELS_BUTTON)
            h.open(); h.play(60_000)
            assertTrue("${h.phone.reads}", h.phone.reads.zipWithNext { a, b -> b - a }.min() >= 2_000)
            assertTrue("${h.phone.reads.size}", h.phone.reads.size in 20..31)
            assertEquals(0, h.phone.backs + h.phone.tapsTried.size)
            assertTrue(h.cover.log.isEmpty())
        }
    }

    @Test fun `a still page that nothing is blocked on isn't read again`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.pass(20_000)
        val reads = h.phone.reads.size
        h.pass(10 * MINUTE)
        assertEquals(reads, h.phone.reads.size)
        h.leave()
        assertAbout("feed", 10 * MINUTE + 20_000, h.usage.of(INSTAGRAM_FEED), within = 500)
    }

    @Test fun `reading becomes quick when something is blocked and slow again afterwards`() {
        val h = Harness().start()
        h.open(); h.play(10_000)
        h.change { blocked(INSTAGRAM_REELS) }
        val before = h.phone.reads.size
        h.play(2_000)
        assertTrue(h.phone.reads.size - before >= 5)
        h.change { AppSettings() }
        h.play(3_000)
        val from = h.now()
        h.play(20_000)
        assertTrue(h.phone.reads.filter { it >= from }.zipWithNext { a, b -> b - a }.min() >= 2_000)
    }

    @Test fun `failed saves keep every section's time apart and count it once`() {
        val h = Harness().start()
        h.usage.failing = true
        h.phone.sections = listOf(FEED)
        h.open(); h.play(100_000)
        h.show(REELS); h.play(100_000)
        assertEquals(0L, h.usage.total())
        assertTrue(h.usage.tries >= 3)
        h.usage.failing = false
        h.play(MINUTE)
        h.leave(); h.pass(5 * MINUTE)
        assertAbout("feed", 100_000, h.usage.of(INSTAGRAM_FEED))
        assertAbout("Reels", 160_000, h.usage.of(INSTAGRAM_REELS))
        assertEquals(260_000L, h.usage.total())
    }

    @Test fun `a dialog over a section counts for it only for a moment`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(20_000)
        h.phone.sections = emptyList()
        h.windows(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false)); h.play(5 * MINUTE)
        h.leave(); h.pass(5_000)
        assertTrue("${h.usage.of(INSTAGRAM_FEED)}", h.usage.of(INSTAGRAM_FEED) in 20_000L..33_000L)
        assertEquals(320_000L, h.usage.total())
    }

    @Test fun `removing the app discards the time of all its sections`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(10_000)
        h.show(REELS); h.play(10_000)
        h.settings.value = h.settings.value.copy(apps = emptyMap()); h.pass(5 * MINUTE)
        assertTrue(h.usage.adds.isEmpty())
    }

    @Test fun `the next app doesn't take over the section of the last one`() {
        val h = Harness(others = mapOf(SocialApp.YOUTUBE to AppSettings())).start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(10_000)
        h.open(YOUTUBE); h.play(10_000, packageName = YOUTUBE)
        h.leave()
        assertEquals(10_000L, h.usage.total(SocialApp.YOUTUBE))
        assertEquals(setOf<Section?>(null), h.usage.saved.value.filter { it.app == SocialApp.YOUTUBE }.map { it.section }.toSet())
    }

    @Test fun `after the notification shade the section goes on`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED)
        h.open(); h.play(10_000)
        h.windows(shade(), app(INSTAGRAM, focused = false)); h.pass(20_000)
        h.open(); h.pass(10_000)
        h.leave()
        assertAbout("feed", 20_000, h.usage.of(INSTAGRAM_FEED), within = 500)
        assertEquals(20_000L, h.usage.total())
    }

    @Test fun `in split screen the section counts, unless it is covered`() {
        for ((settings, page) in listOf(AppSettings() to REELS, blocked(INSTAGRAM_REELS) to REELS, blocked(INSTAGRAM_EXPLORE) to EXPLORE)) {
            val h = Harness(settings).start()
            h.phone.sections = listOf(page)
            h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)); h.play(20_000)
            h.leave()
            // Beside another app a blocked page can be watched, because nothing is pressed there.
            assertAbout("$settings", if (page == EXPLORE) 0 else 20_000, h.usage.of(page.section), within = 1_000)
            assertEquals(20_000L, h.usage.total())
        }
    }

    @Test fun `a viewer counts, not the page it was opened from`() {
        val h = Harness().start()
        h.phone.sections = listOf(FEED, STORY)
        assertEquals(Escape.GO_BACK, STORY.escape)
        h.open(); h.play(20_000)
        h.leave()
        assertEquals(0L, h.usage.of(INSTAGRAM_FEED))
        assertAbout("stories", 20_000, h.usage.of(INSTAGRAM_STORIES))
    }
}
