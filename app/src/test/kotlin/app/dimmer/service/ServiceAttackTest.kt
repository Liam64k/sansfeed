package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.within
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ways to get a cover, a guard or a press that shouldn't be there. */
class ServiceAttackTest {
    private val titled = SUGGESTED.copy(tap = MENU)
    private val menuOpen = SUGGESTED.copy(region = null, tap = FOLLOWING_ROW)
    private val menuBounds = Bounds(300, 190, 780, 500)
    private val feedOnly = SUGGESTED.region!!

    private fun Harness.menu(vararg sections: Detection = arrayOf(menuOpen), bounds: Bounds = menuBounds) {
        phone.sections = sections.toList()
        phone.windowClass = null
        phone.windows = listOf(app(INSTAGRAM, bounds, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        session.onWindows()
    }

    private fun Harness.main(vararg sections: Detection, id: Int = INSTAGRAM.hashCode()) {
        phone.sections = sections.toList()
        phone.windowClass = "MainActivity"
        phone.windows = listOf(app(INSTAGRAM, id = id))
        session.onWindows()
    }

    /** Went to the followed feed once, and is back on the suggested one, which is empty. */
    private fun onEmptyFeed(vararg blocked: Section = arrayOf(INSTAGRAM_SUGGESTED), with: List<Detection> = emptyList()) =
        Harness(blocked(*blocked)).start().apply {
            phone.sections = listOf(titled) + with
            phone.onTap = { if (it == MENU) menu() else main() }
            open(); play(5_000)
            main(titled, *with.toTypedArray()); play(3_000)
            assertEquals(feedOnly, cover.areas.single { it.section == INSTAGRAM_SUGGESTED }.region)
        }

    /** The longest time in a row for which [bad] holds during [millis]. */
    private fun Harness.longest(millis: Long, each: () -> Unit = {}, bad: () -> Boolean): Long {
        var longest = 0L
        var now = 0L
        repeat((millis / 50).toInt()) {
            each(); play(50)
            now = if (bad()) now + 50 else 0
            longest = maxOf(longest, now)
        }
        return longest
    }

    // Held under a menu of the user

    @Test fun `a menu that grows while it opens isn't covered`() {
        val h = onEmptyFeed()
        h.menu(bounds = menuBounds.copy(bottom = 250)); h.play(50)
        h.menu(); h.play(2_000)
        assertTrue("${h.cover.areas}", h.cover.areas.all { it.region.within(menuBounds).isEmpty })
    }

    @Test fun `messages in a window that starts small aren't covered`() {
        val h = onEmptyFeed()
        h.menu(bounds = Bounds(300, 800, 780, 1500)); h.play(100)
        h.phone.windowClass = "MessagesActivity"
        h.phone.windows = listOf(app(INSTAGRAM, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        h.phone.sections = emptyList()
        h.session.onWindows(fresh = true)
        assertTrue("for ${h.longest(20_000) { h.cover.areas.isNotEmpty() }} ms", h.cover.areas.isEmpty())
    }

    @Test fun `messages aren't covered when Android lost track of the windows while a menu closed`() {
        val h = onEmptyFeed()
        h.menu(); h.play(1_000)
        h.phone.windows = emptyList(); h.session.onWindows(); h.play(100)
        h.main()
        assertTrue("for ${h.longest(20_000) { h.cover.areas.isNotEmpty() }} ms", h.cover.areas.isEmpty())
    }

    @Test fun `nothing stays over a screen that Android can't tell anything about`() {
        val h = onEmptyFeed()
        h.menu(); h.play(1_000)
        h.phone.windows = emptyList(); h.session.onWindows()
        h.pass(10_000)
        assertTrue("${h.cover.areas}", h.cover.areas.isEmpty())
    }

    @Test fun `the keyboard of a small window stays free`() {
        val h = onEmptyFeed()
        h.menu(); h.play(1_000)
        h.windows(*h.phone.windows.toTypedArray(), keyboard()); h.play(2_000)
        assertTrue("${h.cover.areas}", h.cover.areas.all { it.region.bottom <= keyboard().bounds.top })
    }

    @Test fun `a button that is allowed again shows while a menu is open`() {
        val h = onEmptyFeed(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS_BUTTON, with = listOf(REELS_BUTTON))
        h.menu(); h.play(1_000)
        assertTrue(INSTAGRAM_REELS_BUTTON in h.cover.sections)
        h.change { blocked(INSTAGRAM_SUGGESTED) }; h.play(5_000)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
    }

    @Test fun `messages that can only be read with gaps are free as soon as after any other cover`() {
        val h = onEmptyFeed()
        h.menu(); h.play(1_000)
        h.main(); h.phone.hasGaps = true
        val held = h.longest(10_000) { h.cover.areas.isNotEmpty() }

        val plain = onEmptyFeed()
        plain.show(); plain.phone.hasGaps = true
        val usual = plain.longest(10_000) { plain.cover.areas.isNotEmpty() }
        assertTrue("$held ms, and $usual ms without a menu", held <= usual + 500)
    }

    @Test fun `however slow the phone is, a menu doesn't keep messages covered longer than usual`() {
        val late = mutableListOf<String>()
        for (takes in listOf(0L, 300, 700, 1_500)) for (gaps in listOf(false, true)) for (reports in listOf(false, true)) {
            fun freeAfter(menu: Boolean): Long {
                val h = onEmptyFeed()
                h.phone.readTakes = takes
                if (menu) { h.menu(); h.play(4_000) } else h.play(4_000)
                h.phone.hasGaps = gaps
                if (menu) h.main() else h.show()
                return h.longest(20_000, each = { if (reports) h.session.onWindows(fresh = true) }) { h.cover.areas.isNotEmpty() }
            }
            val held = freeAfter(menu = true); val usual = freeAfter(menu = false)
            println("SIM menu, reads $takes, gaps $gaps, windows $reports: $held ms, $usual ms without a menu")
            if (held > usual + 500) late += "$takes $gaps $reports: $held, $usual"
        }
        assertTrue("$late", late.isEmpty())
    }

    // The top bar, under which the menu opens

    private fun barCovered(h: Harness) = h.cover.areas.any { it.region.top < feedOnly.top }

    @Test fun `the top bar isn't covered for long in an app that reports new windows all the time`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(titled)
        h.open()
        val longest = h.longest(20_000, each = { h.session.onWindows(fresh = true) }) { barCovered(h) }
        assertTrue("$longest ms, ${h.phone.tapsTried.size} looked for", longest <= 4_000)
    }

    @Test fun `the top bar isn't covered for long on a slow page that keeps changing`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(titled)
        h.phone.readTakes = 700
        h.open()
        val longest = h.longest(20_000) { barCovered(h) }
        assertTrue("$longest ms, ${h.phone.tapsTried.size} looked for", longest <= 4_000)
    }

    // Presses

    @Test fun `a press that something always comes between isn't tried for ever`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(titled)
        h.phone.duringFind = { h.session.onWindows(fresh = true) }
        h.open()
        val longest = h.longest(60_000) { barCovered(h) }
        assertTrue("${h.phone.tapsTried.size} tries, the bar covered for $longest ms", h.phone.tapsTried.size <= 10)
    }

    @Test fun `an app that opens a new window after every press isn't pressed for ever`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(SUGGESTED)
        var id = 100
        h.phone.onTap = { h.main(SUGGESTED, id = ++id) }
        h.open(); h.play(60_000)
        assertTrue("${h.phone.taps} presses in a minute", h.phone.taps <= 4)
    }

    @Test fun `turning the phone isn't opening the app`() {
        val h = onEmptyFeed()
        val before = h.phone.taps
        h.session.onScreenChanged()
        h.main(titled, id = 5); h.play(5_000)
        assertEquals("They went back to the suggested feed before", before, h.phone.taps)
    }

    @Test fun `blocking the suggested feed again leads to the other one, also when it is done in Dimmer`() {
        val h = onEmptyFeed()
        val before = h.phone.taps
        h.open(LAUNCHER); h.pass(3_000)
        h.change { AppSettings() }
        h.main(titled); h.play(3_000)
        h.open(LAUNCHER); h.pass(3_000)
        h.change { blocked(INSTAGRAM_SUGGESTED) }
        h.main(titled); h.play(5_000)
        assertEquals(before + 2, h.phone.taps)
    }

    @Test fun `going in and out of the app all the time doesn't press for ever`() {
        for (away in listOf(100L, 1_000, 5_000)) for (opens in listOf(false, true)) {
            val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
            h.phone.sections = listOf(titled)
            h.phone.onTap = { if (opens) { if (it == MENU) h.menu() else h.main(titled) } }
            repeat(40) { h.main(titled); h.play(2_000); h.open(LAUNCHER); h.pass(away) }
            assertTrue("away $away, menu opens $opens: ${h.phone.taps} presses", h.phone.taps <= 3)
        }
    }

    // One window for two reads

    @Test fun `the search bar of an app that moves to the lower half is free after a moment`() {
        for (takes in listOf(0L, 300, 700, 1_500)) {
            val h = Harness(blocked(INSTAGRAM_EXPLORE)).start()
            h.phone.sections = listOf(EXPLORE)
            h.open(); h.play(5_000)
            h.phone.readTakes = takes
            h.phone.sections = listOf(EXPLORE.copy(region = Bounds(0, 1_510, 1080, 2200)))
            h.windows(app(INSTAGRAM, BOTTOM_HALF), app(CHROME, TOP_HALF, focused = false))
            val longest = h.longest(10_000) { h.cover.areas.any { it.region.top < 1_510 } }
            assertTrue("$longest ms with reads of $takes ms", longest <= 1_000 + takes)
        }
    }

    // Leaving with something held

    @Test fun `nothing held survives the screen going off, a call or another app`() {
        val ends = mapOf<String, (Harness) -> Unit>(
            "screen off" to { it.phone.usable = false; it.session.onWindows() },
            "a call" to { it.phone.ringing = true; it.session.onClockOrCallChanged() },
            "a call in front" to { it.windows(app(DIALER, layer = 5), *it.phone.windows.toTypedArray()) },
            "the shade" to { it.windows(shade(), app(INSTAGRAM, focused = false)) },
            "split screen" to { it.windows(app(CHROME, TOP_HALF), app(INSTAGRAM, BOTTOM_HALF, focused = false)); it.phone.sections = emptyList(); it.pass(2_000) },
            "turned" to { it.phone.sections = emptyList(); it.session.onScreenChanged() },
        )
        for ((why, happens) in ends) {
            val h = onEmptyFeed()
            h.menu(); h.play(1_000)
            assertTrue(why, h.cover.areas.isNotEmpty())
            happens(h); h.pass(0)
            assertTrue("$why: ${h.cover.areas}", h.cover.areas.isEmpty())
        }
    }

    @Test fun `an open menu costs no more than any still page`() {
        fun Harness.cost(): Int { val before = phone.windowLooks + phone.reads.size; pass(60_000); return phone.windowLooks + phone.reads.size - before }
        val held = onEmptyFeed().run { menu(); pass(5_000); cost() }
        val still = onEmptyFeed().run { pass(5_000); cost() }
        assertTrue("$held for the menu, $still for the page", held <= still * 3 / 2)
    }
}
