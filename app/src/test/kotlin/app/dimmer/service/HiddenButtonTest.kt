package app.dimmer.service

import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A hidden button stays hidden whatever else happens on the page. */
class HiddenButtonTest {
    private fun hidden(vararg more: Section) = blocked(INSTAGRAM_REELS_BUTTON, *more)

    private fun Harness.openWithButton() = apply {
        phone.sections = listOf(REELS_BUTTON)
        start(); open(); play(6_000)
        assertEquals(listOf(REELS_BUTTON.region), cover.areas.map { it.region })
        cover.log.clear()
    }

    private val button = setOf(INSTAGRAM_REELS_BUTTON)

    @Test fun `only the button is covered, and nothing is pressed or said`() {
        val h = Harness(hidden()).openWithButton()
        h.play(30_000); h.pass(30_000)
        assertTrue("It never flickers: ${h.cover.log}", h.cover.log.isEmpty())
        assertEquals(0, h.phone.backs + h.phone.tapsTried.size + h.phone.homes)
    }

    @Test fun `it stays through Back`() {
        val h = Harness(hidden(INSTAGRAM_REELS)).openWithButton()
        h.phone.onBack = { assertEquals(button, h.cover.sections); h.show(REELS_BUTTON) }
        h.show(REELS, REELS_BUTTON); h.play(5_000)
        assertEquals(1, h.phone.backs)
        assertTrue("${h.cover.log}", h.cover.log.isEmpty())
    }

    @Test fun `it stays through a tap`() {
        for (takes in listOf(0L, 700L, 1_570L)) for (settings in listOf(hidden(INSTAGRAM_SUGGESTED), blocked(INSTAGRAM_REELS, INSTAGRAM_SUGGESTED))) {
            val h = Harness(settings).openWithButton()
            h.phone.readTakes = takes
            h.phone.switchesWhenTapped(to = listOf(REELS_BUTTON))
            h.watchButton { h.show(SUGGESTED, REELS_BUTTON); h.play(10_000) }
            assertEquals(1, h.phone.taps)
            assertEquals(button, h.cover.sections)
        }
    }

    @Test fun `it stays while the menu of the feeds is used, and when that fails`() {
        val titled = SUGGESTED.copy(tap = MENU)
        for (takes in listOf(0L, 700L, 1_570L)) for (row in listOf(FOLLOWING_ROW, null)) {
            val h = Harness(hidden(INSTAGRAM_SUGGESTED)).openWithButton()
            h.phone.readTakes = takes
            fun window(open: Boolean, vararg found: app.dimmer.core.screen.Detection) {
                h.phone.sections = found.toList()
                h.phone.windowClass = if (open) null else "MainActivity"
                h.phone.windows = if (open) listOf(app(INSTAGRAM, Bounds(300, 190, 780, 500), layer = 2, id = 77), app(INSTAGRAM, focused = false)) else listOf(app(INSTAGRAM))
                h.session.onWindows()
            }
            h.phone.onTap = { if (it == MENU) window(true, SUGGESTED.copy(region = null, tap = row)) else window(false, REELS_BUTTON) }
            h.phone.onBack = { window(false, titled, REELS_BUTTON) }
            h.watchButton { h.show(titled, REELS_BUTTON); h.play(15_000) }
            assertEquals("$takes, $row", if (row != null) button else button + INSTAGRAM_SUGGESTED, h.cover.sections)
        }
    }

    /** During [what] the area over the button is never taken away or moved, not even for a moment. */
    private fun Harness.watchButton(what: () -> Unit) {
        cover.asked.clear()
        what()
        assertTrue(cover.asked.isNotEmpty())
        cover.asked.forEachIndexed { i, areas ->
            assertEquals("$i of ${cover.asked.size}: ${cover.log}", REELS_BUTTON.region, areas.singleOrNull { it.section == INSTAGRAM_REELS_BUTTON }?.region)
        }
    }

    @Test fun `it stays next to the cover of a page, also when taps didn't help`() {
        for ((section, found) in listOf(INSTAGRAM_EXPLORE to EXPLORE, INSTAGRAM_SUGGESTED to SUGGESTED)) {
            val h = Harness(hidden(section)).openWithButton()
            h.show(found, REELS_BUTTON); h.play(10_000)
            assertEquals(button + section, h.cover.sections)
            h.show(REELS_BUTTON); h.play(5_000)
            assertEquals("Only once each way: ${h.cover.log}", listOf(button + section, button), h.cover.log)
        }
    }

    @Test fun `hidden or guarded, it stays through every way out of a page`() {
        for (settings in listOf(hidden(INSTAGRAM_REELS), blocked(INSTAGRAM_REELS))) {
            val h = Harness(settings).openWithButton()
            h.show(REELS_WITH_HOME, REELS_BUTTON); h.play(20_000)
            assertEquals(listOf(2, 2, 1), listOf(h.phone.homeTaps, h.phone.backs, h.phone.homes))
            assertEquals("The page is empty when Home does nothing", listOf(button + INSTAGRAM_REELS), h.cover.log)
            h.show(REELS_BUTTON); h.play(5_000)
            assertEquals(listOf(button + INSTAGRAM_REELS, button), h.cover.log)
        }
    }

    @Test fun `a guard doesn't flicker when the button is lost for a moment, and hides nothing`() {
        val h = Harness(blocked(INSTAGRAM_REELS).copy(greyscale = GreyscaleMode.WHOLE_APP))
        h.phone.sections = listOf(FEED, REELS_BUTTON)
        h.start(); h.open(); h.play(5_000)
        assertEquals(listOf(CoverStyle.GUARD), h.cover.areas.map { it.style })
        h.cover.log.clear()
        repeat(10) {
            h.phone.hasGaps = true
            h.show(FEED); h.play(700)
            h.phone.hasGaps = false
            h.show(FEED, REELS_BUTTON); h.play(700)
        }
        assertTrue("${h.cover.log}", h.cover.log.isEmpty())
        assertEquals(listOf("recover", "on"), h.grey.log)
        h.open(LAUNCHER); h.pass(0)
        assertEquals("Counts for the feed", 19_000L, h.usage.of(Section.INSTAGRAM_FEED))
    }

    @Test fun `hidden or guarded, it takes no touches on a page without the button`() {
        for (settings in listOf(hidden(), blocked(INSTAGRAM_REELS))) for (page in listOf(emptyList(), listOf(FEED))) {
            val h = Harness(settings)
            h.phone.screen = pageWith("pager")
            h.openWithButton()
            h.show(*page.toTypedArray()); h.play(360)
            assertTrue("$page", h.cover.areas.isEmpty())
        }
    }

    @Test fun `hidden or guarded, it is back at once after the shade and a dialog`() {
        for (settings in listOf(hidden(), blocked(INSTAGRAM_REELS))) {
            val h = Harness(settings).openWithButton()
            for (over in listOf(arrayOf(shade(), app(INSTAGRAM, focused = false)), arrayOf(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false)))) {
                h.phone.sections = emptyList()
                h.windows(*over); h.pass(5_000)
                assertTrue(h.cover.areas.isEmpty())
                h.phone.sections = listOf(REELS_BUTTON)
                h.phone.windows = listOf(app(INSTAGRAM)); h.session.onWindows()
                assertEquals(button, h.cover.sections)
                h.cover.log.clear(); h.pass(5_000)
                assertTrue("${h.cover.log}", h.cover.log.isEmpty())
            }
        }
    }

    @Test fun `it stays while typing if the keyboard leaves it in sight`() {
        val h = Harness(hidden()).openWithButton()
        h.show(REELS_BUTTON.copy(region = Bounds(216, 1300, 432, 1450)))
        h.windows(app(INSTAGRAM), keyboard()); h.play(2_000)
        assertEquals(1450, h.cover.areas.single().region.bottom)
        h.show(REELS_BUTTON); h.play(2_000)
        assertTrue("It would cover keys", h.cover.areas.isEmpty())
        h.open(); h.play(1_000)
        assertEquals(button, h.cover.sections)
    }

    @Test fun `it goes on pages without it, when the setting changes and when the app is left`() {
        val h = Harness(hidden()).openWithButton()
        h.show(); h.play(1_500)
        assertTrue(h.cover.areas.isEmpty())
        h.show(REELS_BUTTON); h.play(500)
        assertEquals(button, h.cover.sections)
        h.change { AppSettings() }
        assertTrue(h.cover.areas.isEmpty())
        h.pass(5_000)
        h.change { hidden() }
        h.pass(500)
        assertEquals("Without any change on screen", button, h.cover.sections)
        h.open(LAUNCHER)
        assertTrue(h.cover.areas.isEmpty())
        h.open(); h.pass(300)
        h.windows(shade(), app(INSTAGRAM, focused = false))
        assertTrue("Covers sit above the shade", h.cover.areas.isEmpty())
    }

    @Test fun `ringing takes it away and it comes back`() {
        val h = Harness(hidden()).openWithButton()
        h.phone.ringing = true
        h.session.onClockOrCallChanged()
        assertTrue(h.cover.areas.isEmpty())
        h.pass(20_000)
        h.phone.ringing = false
        h.pass(1_500)
        assertEquals(button, h.cover.sections)
    }

    @Test fun `it follows the button to another place`() {
        val h = Harness(hidden()).openWithButton()
        val higher = REELS_BUTTON.region!!.copy(top = 2_100, bottom = 2_226)
        h.show(REELS_BUTTON.copy(region = higher)); h.play(500)
        assertEquals(higher, h.cover.areas.single().region)
    }

    @Test fun `its time counts for the page that is open`() {
        val h = Harness(hidden())
        h.phone.sections = listOf(FEED, REELS_BUTTON)
        h.start(); h.open(); h.play(20_000)
        h.open(LAUNCHER); h.pass(0)
        assertEquals(0L, h.usage.of(INSTAGRAM_REELS_BUTTON))
        assertTrue("${h.usage.of(Section.INSTAGRAM_FEED)}", h.usage.of(Section.INSTAGRAM_FEED) >= 19_500)
        assertEquals(20_000L, h.usage.total())
    }

    @Test fun `in split screen it is hidden inside its own half`() {
        val h = Harness(hidden()).start()
        val region = Bounds(216, 1_050, 432, 1_180)
        h.phone.sections = listOf(REELS_BUTTON.copy(region = region))
        h.windows(app(INSTAGRAM, TOP_HALF, focused = false), app(CHROME, BOTTOM_HALF, layer = 2)); h.play(2_000)
        assertEquals(region, h.cover.areas.single().region)
    }
}
