package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** The saved screens are from the real YouTube 19.17.42, signed out. It was too old to load any video. */
class YouTubeRulesTest {
    private fun pivotBar(selected: Int, top: Int = 2208) = node(
        "pivot_bar", row(top, 2400),
        node(null, row(top, 2340), *Array(5) { i ->
            val on = i == selected
            val left = i * 216
            node(
                null, Bounds(left, top, left + 216, 2340),
                node("thumbnail_layout", Bounds(left + 76, top + 10, left + 139, top + 73), selected = on),
                type = BUTTON, selected = on,
            )
        }, type = LINEAR),
    )

    private val toolbar = node(
        "toolbar_container", row(0, 232),
        node("youtube_logo", Bounds(0, 97, 363, 232)), node("menu_item_view", Bounds(945, 97, 1080, 232)),
    )
    private val results = node("results", row(367, 2400), type = RECYCLER, scrollable = true)
    private fun home(vararg extra: ScreenNode, tab: Int = 0) = screen(YOUTUBE, results, toolbar, pivotBar(tab), *extra)

    private val reel = node(
        "reel_recycler", row(97, 2208),
        node("reel_player_page_container", row(97, 2208)), type = RECYCLER,
    )
    private val reelToolbar = node("toolbar_container", row(0, 232))

    @Test fun `real home screen`() {
        for (name in listOf("youtube-home", "youtube-home-landscape")) {
            val found = assertFinds(Section.YOUTUBE_HOME, saved(name), "toolbar", "menu_search", "pivot_bar")
            assertEquals(Escape.COVER, found.escape)
        }
    }

    @Test fun `real screens that are not home`() {
        for (name in listOf("youtube-search-typing", "youtube-search-results", "youtube-subscriptions", "youtube-library", "youtube-shorts-tab-error"))
            assertNothing(name, saved(name))
    }

    @Test fun `home on a current version`() {
        assertFinds(Section.YOUTUBE_HOME, home(), "toolbar_container", "pivot_bar")
        assertNothing("subscriptions has the same list and logo", home(tab = 3))
    }

    @Test fun `shorts keep search and tabs usable`() {
        val found = assertFinds(Section.YOUTUBE_SHORTS, screen(YOUTUBE, reel, reelToolbar, pivotBar(1)), "toolbar_container", "pivot_bar")
        assertEquals(Escape.GO_BACK, found.escape)
        assertFinds(Section.YOUTUBE_SHORTS, screen(YOUTUBE, reel))
    }

    @Test fun `normal and full-screen videos are left alone`() {
        val portrait = node("watch_player", row(97, 705))
        assertNothing("video", screen(YOUTUBE, portrait, node("watch_panel", row(97, 2400)), node("results", row(705, 2400), scrollable = true)))
        assertNothing("video above home", home(portrait))
        val wide = Bounds(0, 0, 2400, 1080)
        val full = screen(YOUTUBE).copy(window = wide, root = node(null, wide, node("watch_player", wide)))
        assertNothing("full screen", full)
        assertNothing("upright full-screen video", screen(YOUTUBE, node("watch_player", PHONE)))
        assertNothing("full-screen comments", screen(YOUTUBE, portrait, node("engagement_panel_title_header", row(705, 850))))
    }

    @Test fun `the small player on home stays usable`() {
        val mini = node("watch_player", Bounds(560, 1900, 1050, 2180))
        assertEquals(mini.bounds, assertFinds(Section.YOUTUBE_HOME, home(mini), "pivot_bar").around)
        assertEquals(row(2050, 2208), assertFinds(Section.YOUTUBE_HOME, home(node("watch_player", row(2050, 2208))), "pivot_bar").around)
    }

    @Test fun `a shorts shelf and progress bar are not the player`() {
        val shelf = node("reel_recycler", row(700, 1400), type = RECYCLER)
        assertEquals(listOf(Section.YOUTUBE_HOME, Section.YOUTUBE_SUGGESTED), home(shelf, node("reel_time_bar", PHONE)).sections())
    }

    @Test fun `shorts comments are left alone`() {
        assertNothing("comments", screen(YOUTUBE, reel, node("shorts_engagement_panel_top_bar", row(900, 1050))))
    }

    @Test fun `posting and channels are left alone`() {
        assertNothing("camera", screen(YOUTUBE, node("shorts_camera_next_button_delegate", Bounds(800, 2200, 1000, 2300))))
        val channel = node("toolbar_container", row(0, 232), node(null, Bounds(0, 97, 147, 232)))
        assertNothing("channel page with Home still selected", screen(YOUTUBE, results, channel, pivotBar(0)))
    }
}
