package app.dimmer.service

import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_REELS_BUTTON
import app.dimmer.core.model.Section.INSTAGRAM_STORIES
import app.dimmer.core.model.Section.INSTAGRAM_SUGGESTED
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.without
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What someone sees who only wants the feed of people they follow. */
class FollowingTest {
    private val titled = SUGGESTED.copy(tap = MENU)
    /** The title has scrolled away, so it can be either feed. */
    private val untitled = SUGGESTED.copy(escape = Escape.COVER, tap = null)
    private val menuOpen = SUGGESTED.copy(region = null, tap = FOLLOWING_ROW)
    private val menuBounds = Bounds(300, 190, 780, 500)

    private val SWITCH = listOf(SUGGESTED.region!!, Bounds(260, 100, 820, 200))
    /** With a stories row that is spared. */
    private val withStories = titled.copy(region = Bounds(0, 500, 1080, 2200), whole = Bounds(0, 200, 1080, 2200), spares = INSTAGRAM_STORIES)
    private val belowStories = listOf(withStories.region!!)
    private val regions: Harness.() -> List<Bounds> = { cover.areas.map { it.region } }

    private fun Harness.menu(vararg sections: Detection) {
        phone.sections = sections.toList()
        phone.windowClass = null
        phone.windows = listOf(app(INSTAGRAM, menuBounds, layer = 2, id = 77), app(INSTAGRAM, focused = false))
        session.onWindows()
    }

    private fun Harness.main(vararg sections: Detection, id: Int = INSTAGRAM.hashCode()) {
        phone.sections = sections.toList()
        phone.windowClass = "MainActivity"
        phone.windows = listOf(app(INSTAGRAM, id = id))
        session.onWindows()
    }

    /** Instagram with a menu in a window of its own. [opens] is what its row leads to. */
    private fun instagram(vararg opens: Detection) = Harness(blocked(INSTAGRAM_SUGGESTED)).start().apply {
        phone.sections = listOf(titled)
        phone.onTap = { if (it == MENU) menu(menuOpen) else main(*opens) }
        phone.onBack = { main(titled) }
    }

    /** Whether the suggested feed is empty in every step of [millis]. */
    private fun Harness.staysEmpty(millis: Long) {
        repeat((millis / 50).toInt()) {
            play(50)
            assertEquals("After ${now()} ms", setOf(INSTAGRAM_SUGGESTED), cover.sections)
        }
    }

    @Test fun `nothing of the suggested feed is seen on the way, and the bar and stories stay`() {
        val h = instagram()
        var underMenu = emptyList<Bounds>()
        h.phone.onTap = {
            if (it == MENU) { h.menu(menuOpen); underMenu = h.cover.areas.map { area -> area.region } } else h.main()
        }
        h.open(); h.play(10_000)
        assertEquals(listOf(MENU, FOLLOWING_ROW), h.phone.tapsTried)
        assertEquals("Empty once, until the other feed is there", listOf(setOf(INSTAGRAM_SUGGESTED), emptySet()), h.cover.log)
        assertEquals("Down to the tabs, and above the feed only where the menu opens", SWITCH, underMenu)
        assertTrue("${h.phone.tapTimes}", h.phone.tapTimes.last() <= 600)
    }

    /** As measured on a phone: nothing has the focus for up to 780 ms, then the menu can be nameless, then it is listed alone. */
    private fun Harness.slowly(gap: Long, vararg steps: () -> Unit) { steps.forEach { it(); play(gap) } }
    private fun popup(focused: Boolean = true) = app(INSTAGRAM, menuBounds, layer = 2, focused = focused, id = 77)
    private val nameless get() = popup(focused = false).copy(packageName = null, unnamed = true)
    private val behind get() = app(INSTAGRAM, focused = false)

    @Test fun `nothing is seen while Android doesn't know the menu's window yet, or nothing has the focus`() {
        for (gap in listOf(20L, 100, 390)) for (byUser in listOf(false, true)) {
            val h = instagram()
            val steps = mutableListOf<Long>()
            fun open() = h.slowly(gap,
                { h.windows(behind) }, { h.windows(nameless) }, {
                    h.phone.sections = listOf(menuOpen); h.phone.windowClass = null; h.windows(popup())
                })
            var next: (() -> Unit)? = null
            h.phone.onTap = { next = if (it == MENU) ({ open() }) else ({
                h.slowly(gap, { h.windows(popup(focused = false)) }, { h.main() })
            }) }
            if (byUser) h.phone.onTap = {}
            h.open()
            if (byUser) {
                h.play(15_000); h.cover.log.clear()
                open(); h.pass(60_000); h.main(titled); h.play(3_000)
                assertEquals("every $gap ms", emptyList<Any>(), h.cover.log)
                continue
            }
            repeat(100) { h.play(50); next?.let { act -> next = null; act() }; steps += h.now() }
            assertEquals("every $gap ms", listOf(MENU, FOLLOWING_ROW), h.phone.tapsTried)
            assertEquals("every $gap ms", listOf(setOf(INSTAGRAM_SUGGESTED), emptySet()), h.cover.log)
        }
    }

    @Test fun `a menu that is closed and opened again at once leaves no gap`() {
        val h = instagram()
        h.phone.onTap = {}
        h.open(); h.play(15_000); h.cover.log.clear()
        for (id in 77..80) {
            h.windows(behind); h.play(150)
            h.phone.sections = listOf(menuOpen); h.phone.windowClass = null
            h.windows(popup().copy(id = id)); h.play(150)
            h.main(titled); h.play(20)
        }
        h.play(3_000)
        assertEquals(emptyList<Any>(), h.cover.log)
    }

    private fun withStories(opens: () -> Detection?) = instagram().apply {
        phone.sections = listOf(withStories)
        phone.onTap = { if (it == MENU) menu(menuOpen) else main(*listOfNotNull(opens()).toTypedArray()) }
        phone.onBack = { main(withStories) }
    }

    @Test fun `the stories are empty only during the switch, and come back when it fails`() {
        val h = withStories { withStories }
        val seen = mutableListOf<List<Bounds>>()
        val tap = h.phone.onTap
        h.phone.onTap = { tap(it); seen += h.regions() }
        h.open(); h.play(4_100)
        assertTrue("$seen", seen.isNotEmpty() && seen.first() == SWITCH)
        repeat(100) { h.play(50); assertEquals("After ${h.now()} ms", belowStories, h.regions()) }
        assertTrue("${h.phone.tapsTried}", h.phone.tapsTried.size <= 3)
    }

    @Test fun `a menu that never comes gives the stories back`() {
        val h = withStories { withStories }
        h.phone.onTap = {}
        h.open(); h.play(4_500)
        assertEquals(belowStories, h.regions())
    }

    @Test fun `back from Following, the stories are never empty`() {
        val h = withStories { null }
        h.open(); h.play(5_000)
        val presses = h.phone.tapsTried.size
        h.main(withStories)
        repeat(100) { h.play(50); assertTrue("After ${h.now()} ms: ${h.regions()}", h.regions().all { it.top >= 500 }) }
        assertEquals(belowStories, h.regions())
        assertEquals(presses, h.phone.tapsTried.size)
    }

    @Test fun `a tap of the user ends the switch at once, and nothing is pressed after it`() {
        for (place in listOf(Bounds(900, 100, 1080, 200), Bounds(0, 200, 200, 480), Bounds(432, 2211, 648, 2337))) tapsDuringSwitch(place)
    }

    private fun tapsDuringSwitch(place: Bounds) {
        val h = withStories { null }
        h.phone.onTap = {}
        h.open()
        var waited = 0
        while (h.phone.tapsTried.isEmpty() && waited++ < 60) h.play(50)
        h.play(600)
        assertEquals("Still switching", SWITCH, h.regions())
        val presses = h.phone.tapsTried.size
        h.session.onTap(INSTAGRAM) { Tapped(place, isOpen = false) }
        // Whoever taps a tab leaves the feed, and its row goes with it.
        val top = if (place.top > 2200) 200 else 500
        assertTrue("$place: ${h.regions()}", h.regions().all { it.top >= top })
        h.play(10_000)
        assertEquals(presses, h.phone.tapsTried.size)
        assertEquals(belowStories, h.regions())
    }

    @Test fun `whoever leaves is never held up, although it begins like a menu`() {
        val next = mapOf(
            "no app at all" to arrayOf(),
            "the launcher over the page" to arrayOf(app(LAUNCHER, layer = 3), behind),
            "another app without a name" to arrayOf(app(CHROME, layer = 3).copy(packageName = null, unnamed = true), behind),
            "a call" to arrayOf(app(DIALER, layer = 5), behind),
            "the shade" to arrayOf(shade()),
            "messages in a large window" to arrayOf(app(INSTAGRAM, layer = 2, id = 77)),
        )
        for ((what, windows) in next) {
            val h = instagram()
            h.phone.onTap = {}
            h.open(); h.play(15_000)
            h.windows(behind); h.pass(270)
            assertEquals(what, setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
            h.phone.sections = emptyList()
            h.windows(*windows); h.pass(0)
            assertTrue("$what: ${h.cover.areas}", h.cover.areas.isEmpty())
        }
    }

    @Test fun `without the focus for long, the page is free`() {
        val h = instagram()
        h.phone.onTap = {}
        h.open(); h.play(15_000)
        h.windows(behind); h.pass(900)
        assertTrue("${h.cover.areas}", h.cover.areas.isEmpty())
    }

    @Test fun `a tab is pressed under the cover as well`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(SUGGESTED)
        var covered = false
        h.phone.onTap = { covered = h.cover.areas.isNotEmpty(); h.show() }
        h.open(); h.play(10_000)
        assertTrue(covered)
        assertEquals(listOf(setOf(INSTAGRAM_SUGGESTED), emptySet()), h.cover.log)
    }

    @Test fun `going back to the suggested feed finds it empty, and nothing is pressed`() {
        val h = instagram()
        h.open(); h.play(5_000)
        repeat(3) {
            h.main(titled); h.play(500)
            h.staysEmpty(10_000)
            h.main(); h.play(3_000)
            assertTrue(h.cover.areas.isEmpty())
        }
        assertEquals(2, h.phone.tapsTried.size)
        // The top bar is free again.
        h.main(titled); h.play(3_000)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
    }

    @Test fun `leaving the app for a moment opens no menu again`() {
        val h = instagram()
        h.open(); h.play(5_000)
        h.phone.sections = listOf(titled)
        repeat(3) { h.open(LAUNCHER); h.pass(5_000); h.open(); h.play(5_000) }
        assertEquals(2, h.phone.tapsTried.size)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
        // Later, it is opened anew.
        h.open(LAUNCHER); h.pass(60_000)
        h.open(); h.play(5_000)
        assertEquals(4, h.phone.tapsTried.size)
        assertTrue(h.cover.areas.isEmpty())
    }

    @Test fun `an app that starts again is taken there again`() {
        val h = instagram()
        h.open(); h.play(5_000)
        h.open(LAUNCHER); h.pass(2_000)
        h.phone.onTap = { if (it == MENU) h.menu(menuOpen) else h.main(id = 5) }
        h.main(titled, id = 5); h.play(5_000)
        assertEquals(4, h.phone.tapsTried.size)
    }

    @Test fun `the followed feed in the same place isn't touched, also when its title scrolls away`() {
        val h = instagram(FEED)
        h.open(); h.play(3_000)
        assertTrue(h.cover.areas.isEmpty())
        val covers = h.cover.log.size
        repeat(5) {
            h.show(FEED, untitled); h.play(4_000)
            h.show(FEED); h.play(1_000)
            h.show(); h.play(3_000) // Another tab.
        }
        h.show(FEED, untitled); h.play(1_000)
        h.open(LAUNCHER); h.pass(20_000); h.open(); h.play(5_000)
        assertEquals("Never covered: ${h.cover.log}", covers, h.cover.log.size)
        // After a longer time what was seen is no proof any more, until its title is seen again.
        h.open(LAUNCHER); h.pass(120_000); h.open(); h.play(3_000)
        assertEquals(setOf(INSTAGRAM_SUGGESTED), h.cover.sections)
        h.show(FEED); h.play(1_000)
        assertTrue(h.cover.areas.isEmpty())
        assertEquals(2, h.phone.tapsTried.size)
        // Its title says that it is the suggested one again.
        h.show(FEED, titled); h.play(5_000)
        assertTrue(h.phone.tapsTried.size <= 4)
    }

    @Test fun `without a title from the start it is empty, and scrolled back twice at most to find out`() {
        val h = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        h.phone.sections = listOf(FEED, untitled)
        h.open(); h.play(500)
        h.staysEmpty(20_000)
        assertEquals(2, h.phone.scrolls.size)
        h.phone.scrolls.clear()

        val back = Harness(blocked(INSTAGRAM_SUGGESTED)).start()
        back.phone.sections = listOf(FEED, untitled)
        back.phone.onScroll = { back.show(FEED) }
        back.open(); back.play(5_000)
        assertEquals(1, back.phone.scrolls.size)
        assertTrue("It was the followed one", back.cover.areas.isEmpty())
    }

    @Test fun `a menu in a language that isn't known is opened and closed once, unseen`() {
        val h = instagram()
        h.phone.onTap = { h.menu(menuOpen.copy(tap = null)) }
        h.open(); h.play(200)
        h.staysEmpty(60_000)
        assertEquals(listOf(MENU), h.phone.tapsTried)
        assertEquals(1, h.phone.backs)
        assertEquals(1, h.cover.log.size)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
    }

    @Test fun `a menu that never comes leaves an empty feed after two presses`() {
        val h = instagram()
        h.phone.onTap = {}
        h.open(); h.play(200)
        h.staysEmpty(60_000)
        assertEquals(listOf(MENU, MENU), h.phone.tapsTried)
        assertEquals(0, h.phone.backs)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
    }

    @Test fun `the top bar stays free on a page that can't be read well enough to press anything`() {
        val h = instagram()
        h.phone.hasGaps = true
        h.open(); h.play(20_000)
        assertEquals(0, h.phone.tapsTried.size)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
    }

    @Test fun `a menu that the user opens over the empty feed shows nothing of it`() {
        val h = instagram()
        h.open(); h.play(5_000)
        h.main(titled); h.play(3_000)
        val changes = h.cover.log.size
        h.menu(menuOpen); h.play(20_000)
        assertEquals("The menu can be used, and the feed beside it is empty", SUGGESTED.region!!.without(menuBounds), h.cover.areas.map { it.region })
        assertEquals(changes, h.cover.log.size)
        assertEquals(2, h.phone.tapsTried.size)
        // They pick the followed feed.
        h.main(FEED); h.play(1_000)
        assertTrue(h.cover.areas.isEmpty())
        // Or close it.
        h.main(titled); h.play(3_000)
        h.menu(menuOpen); h.play(2_000)
        h.main(titled); h.play(3_000)
        assertEquals(SUGGESTED.region, h.cover.areas.single().region)
        assertEquals(2, h.phone.tapsTried.size)
    }

    @Test fun `what is held over the menu goes at once when something else needs the screen`() {
        val reasons = mapOf<String, (Harness) -> Unit>(
            "left" to { it.open(LAUNCHER) },
            "ringing" to { it.phone.ringing = true; it.session.onClockOrCallChanged() },
            "a permission" to { it.windows(app("com.google.android.permissioncontroller", layer = 3), app(INSTAGRAM, focused = false)) },
            "allowed" to { it.change { app.dimmer.core.model.AppSettings() } },
            "turned" to { it.phone.windows = listOf(app(LAUNCHER)); it.session.onScreenChanged() },
        )
        for ((why, happens) in reasons) {
            val h = instagram()
            // The row can't be pressed yet.
            h.phone.onTap = { h.menu() }
            h.open(); h.play(400)
            assertEquals(why, listOf(MENU), h.phone.tapsTried)
            assertTrue(why, h.cover.areas.isNotEmpty())
            happens(h); h.pass(0)
            assertTrue(why, h.cover.areas.isEmpty())
        }
    }

    @Test fun `a button that is allowed while the menu is open is free at once`() {
        for (byUser in listOf(false, true)) for (before in listOf(blocked(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS), blocked(INSTAGRAM_SUGGESTED, INSTAGRAM_REELS_BUTTON))) {
            val h = instagram()
            h.change { before }
            h.phone.sections = listOf(titled, REELS_BUTTON)
            h.phone.onTap = if (byUser) ({}) else ({ h.menu() })
            h.open(); h.play(400)
            if (byUser) { h.play(10_000); h.menu(menuOpen); h.play(1_000) }
            assertTrue("${h.cover.sections}", INSTAGRAM_REELS_BUTTON in h.cover.sections)
            h.change { blocked(INSTAGRAM_SUGGESTED) }
            assertTrue("${h.cover.sections}", INSTAGRAM_REELS_BUTTON !in h.cover.sections)
        }
    }

    @Test fun `nothing is held for longer than a few seconds`() {
        val h = instagram()
        h.phone.onTap = { h.menu() }
        h.open(); h.play(400)
        h.phone.readable = false
        h.pass(5_500)
        assertTrue(h.cover.areas.isEmpty())
    }
}
