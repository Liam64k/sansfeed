package app.dimmer.core.rules.review

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.BUTTON
import app.dimmer.core.rules.LINEAR
import app.dimmer.core.rules.RECYCLER
import app.dimmer.core.rules.YOUTUBE
import app.dimmer.core.rules.detectAll
import app.dimmer.core.rules.node
import app.dimmer.core.rules.sections
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.within
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hand-made pages with the names and places of public captures from late 2026. Each capture is named at its page. */
class YouTubeVersion4Test {
    private val window = Bounds(0, 0, 1008, 2244)
    private fun row(top: Int, bottom: Int) = Bounds(0, top, 1008, bottom)
    private fun page(vararg children: ScreenNode, window: Bounds = this.window) =
        ScreenSnapshot(YOUTUBE, window = window, root = node(null, window, *children))

    // OmRanAlot/Break, youtube/home.xml: the list goes on under the tabs and the bottom bar. A button without a name comes first.
    private val results = node("results", window, type = RECYCLER, scrollable = true)
    private fun top(open: String = "Home", scrolledBy: Int = 0) = node("appbar_layout", row(0, 365),
        node("toolbar_container", row(0, 257), node("youtube_logo", Bounds(0, 149, 275, 257))),
        node("home_tabs_bar", row(257, 365), node(null, row(257, 365),
            node("image", Bounds(5, 257, 113, 365), type = BUTTON, clickable = true, visible = scrolledBy == 0),
            *listOf("Home", "Subs", "Music", "Live").mapIndexed { i, name ->
                node("tabs_bar_text_tab_view", Bounds(113 + i * 150 - scrolledBy, 257, 263 + i * 150 - scrolledBy, 365), type = BUTTON, label = name, selected = name == open, clickable = true)
            }.toTypedArray(), type = LINEAR)))
    private fun bottom(height: Int = 2244, open: Int = 0) = node("pivot_bar", row(height - 162, height), node(null, row(height - 162, height - 54),
        *listOf("Home", "Shorts", "Create", "You").mapIndexed { i, name ->
            node(null, Bounds(i * 252, height - 162, i * 252 + 252, height - 54), type = BUTTON, label = name, selected = i == open, clickable = true)
        }.toTypedArray(), type = LINEAR))

    private fun player(area: Bounds) = node("watch_player", area, node("modern_miniplayer_close", area.copy(left = area.right - 108, bottom = area.top + 108)))

    private fun ScreenSnapshot.covered(blocked: Section = Section.YOUTUBE_HOME): List<Bounds> {
        val settings = AppSettings(sections = mapOf(blocked to SectionMode.BLOCK))
        return when (val action = DefaultDecisionEngine().decide(EngineInput(SocialApp.YOUTUBE, settings, detectAll())).action) {
            is Action.Cover -> action.areas.map { it.region }
            is Action.Tap -> listOfNotNull(action.fallback) + action.others
            else -> emptyList()
        }
    }

    @Test fun `the tabs above a blocked Home stay usable, or Subs is out of reach`() {
        assertEquals(listOf(row(365, 2082)), page(results, top(), bottom()).covered())
    }

    // The place at the bottom: Break, subscriptions.xml. At the top: ZeroOS, where the user had moved it.
    @Test fun `nothing of the feed shows beside or below the small player, wherever it is`() {
        val places = listOf(Bounds(504, 1791, 990, 2064), Bounds(504, 480, 990, 753), Bounds(504, 149, 990, 422), Bounds(18, 1791, 504, 2064))
        // With following only this is what is covered when Subs doesn't open.
        for (blocked in listOf(Section.YOUTUBE_HOME, Section.YOUTUBE_SUGGESTED)) for (small in places) {
            val covers = page(results, top(), bottom(), player(small)).covered(blocked)
            assertTrue("$small is covered: $covers", covers.all { it.within(small).isEmpty })
            val feed = row(365, 2082)
            fun Bounds.size() = width.toLong() * height
            assertEquals("$blocked $small", feed.size() - small.within(feed).size(), covers.sumOf { it.size() })
        }
    }

    // Break, home_with_miniplayer.xml: the lower bar is away while the logo and tabs are there.
    @Test fun `Home is empty while only the lower bar is away`() {
        val home = page(results, top())
        assertEquals(listOf(row(365, 2244)), home.covered())
        assertTrue("the session scrolls until the bar is back", home.detectAll().single { it.section == Section.YOUTUBE_HOME }.barsHidden)
        for (other in listOf("Subs", "Music", "Live")) assertEquals(other, emptyList<Section>(), page(results, top(other)).sections())
    }

    @Test fun `moving the row of tabs doesn't bring the feed back`() {
        val moved = page(results, top(scrolledBy = 113), bottom())
        assertEquals(listOf(row(365, 2082)), moved.covered())
        assertEquals("Subs at the edge", emptyList<Section>(), page(results, top("Subs", scrolledBy = 263), bottom()).sections())
    }

    @Test fun `a low window in split screen is no way around`() {
        val low = Bounds(0, 0, 1008, 700)
        val home = page(node("results", low, type = RECYCLER, scrollable = true), top(), bottom(700), window = low)
        assertEquals(listOf(row(365, 538)), home.covered())
        assertEquals(Bounds(252, 538, 504, 646), home.detectAll().single { it.section == Section.YOUTUBE_SHORTS_BUTTON }.region)
    }

    // Read from YouTube 19.17.42 on the virtual phone, with "There was a problem with the server".
    @Test fun `the Shorts tab is left before it has a video, and nothing else that loads is`() {
        fun loading(open: Int, vararg more: ScreenNode) = page(node("toolbar_container", row(0, 257), node("youtube_logo", Bounds(0, 149, 275, 257))),
            node("pane_fragment_container", row(257, 2244), node("loading_layout", row(257, 2082))), *more, bottom(open = open))
        val shorts = loading(1).detectAll().single { it.section == Section.YOUTUBE_SHORTS }
        assertEquals(Escape.GO_BACK, shorts.escape)
        assertEquals("the way out is Home", Bounds(0, 2082, 252, 2190), shorts.tap?.bounds)
        for (tab in listOf(0, 2, 3)) assertTrue("tab $tab", Section.YOUTUBE_SHORTS !in loading(tab).sections())
        val video = node("watch_player", row(149, 716))
        for (other in listOf(video, results, node("search_edit_text", row(149, 257)))) {
            assertTrue("${other.viewId}", Section.YOUTUBE_SHORTS !in loading(1, other).sections())
        }
    }
}
