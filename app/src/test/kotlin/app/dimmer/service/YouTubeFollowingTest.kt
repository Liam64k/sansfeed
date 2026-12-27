package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pages as in [ReplayTest], from tolerance and Break. */
class YouTubeFollowingTest {
    private fun box(id: String?, area: Bounds, vararg children: ScreenNode, label: String? = null, clickable: Boolean = false, selected: Boolean = false, scrollable: Boolean = false) =
        ScreenNode(id, "android.widget.Button", label, area, selected = selected, scrollable = scrollable, clickable = clickable, children = children.toList())
    private fun row(id: String?, top: Int, bottom: Int, vararg children: ScreenNode, scrollable: Boolean = false) =
        box(id, Bounds(0, top, 1080, bottom), *children, scrollable = scrollable)
    private fun page(vararg parts: ScreenNode) = row(null, 0, 2400, *parts, row("pivot_bar", 2082, 2214, row(null, 2082, 2214,
        *listOf("Home", "Shorts", "Create", "You").mapIndexed { i, name ->
            box(null, Bounds(i * 270, 2082, i * 270 + 270, 2214), label = name, clickable = true, selected = i == 0)
        }.toTypedArray())))

    private fun home(vararg more: ScreenNode) = page(
        row("toolbar_container", 0, 215, box("youtube_logo", Bounds(0, 80, 360, 215))),
        row("tabs_bar", 215, 347, row(null, 215, 347,
            box("tabs_bar_text_tab_view", Bounds(44, 215, 176, 347), label = "Home", clickable = true, selected = true),
            box("tabs_bar_text_tab_view", Bounds(176, 215, 354, 347), label = "Subs", clickable = true))),
        row("results", 347, 2214, scrollable = true), *more)

    private fun open(settings: AppSettings, first: ScreenNode) = Harness(AppSettings(), mapOf(SocialApp.YOUTUBE to settings)).start().apply {
        phone.windowClass = null
        phone.shape = first
        windows(app(YOUTUBE))
    }

    @Test fun `a small player stays usable when Subs doesn't open and Home is covered instead`() {
        val small = Bounds(540, 1770, 1060, 2062)
        val h = open(blocked(Section.YOUTUBE_SUGGESTED), home(box("watch_player", small)))
        h.play(8_000, packageName = YOUTUBE)
        val feed = h.cover.areas.filter { it.section == Section.YOUTUBE_SUGGESTED }.map { it.region }
        assertEquals(setOf(Bounds(0, 347, 1080, 1770), Bounds(0, 1770, 540, 2062), Bounds(1060, 1770, 1080, 2062), Bounds(0, 2062, 1080, 2082)), feed.toSet())
    }
}
