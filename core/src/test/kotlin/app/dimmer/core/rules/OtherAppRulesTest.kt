package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sizes and nesting follow public captures. What stays in the tree behind another page is assumed. */
class OtherAppRulesTest {
    private val snapchat = "com.snapchat.android"
    private val x = "com.twitter.android"
    private val reddit = "com.reddit.frontpage"
    private val pinterest = "com.pinterest"
    private val typing = node(null, row(1200, 1330), type = EDIT_TEXT)

    // Snapchat

    private val snapTabs = node(
        null, row(2114, 2277),
        node("ngs_community_icon_container", Bounds(639, 2114, 838, 2272)), node("ngs_spotlight_icon_container", Bounds(838, 2114, 1079, 2272)),
    )
    private val spotlight = node("spotlight_container", PHONE, node("opera_viewer", PHONE))
    private val storyTiles = node(
        null, row(269, 2179),
        node("df_large_story", Bounds(28, 1282, 531, 2120)), node("df_large_story", Bounds(554, 1282, 1057, 2120)),
        type = RECYCLER, scrollable = true,
    )

    @Test fun `snapchat spotlight keeps the tabs usable`() {
        val found = assertFinds(Section.SNAPCHAT_SPOTLIGHT, screen(snapchat, spotlight, snapTabs), "ngs_community_icon_container")
        assertEquals(Escape.GO_BACK, found.escape)
        assertNothing("typing a comment", screen(snapchat, spotlight, snapTabs, typing))
        assertNothing("a video without the tabs may come from a chat", screen(snapchat, spotlight))
    }

    @Test fun `snapchat stories page keeps the tabs usable`() {
        val found = assertFinds(Section.SNAPCHAT_STORIES, screen(snapchat, storyTiles, snapTabs), "ngs_community_icon_container")
        assertEquals(Escape.COVER, found.escape)
    }

    @Test fun `an open snap or story isn't covered because the stories page is still behind it`() {
        assertNothing("viewer", screen(snapchat, storyTiles, snapTabs, node("opera_viewer", PHONE)))
        assertNothing("its picture", screen(snapchat, storyTiles, snapTabs, node("base_image_layer_container", PHONE)))
        assertFinds(Section.SNAPCHAT_STORIES, screen(snapchat, storyTiles, snapTabs, node("base_image_layer_container", Bounds(28, 1282, 531, 2120))))
        assertNothing("sending a snap", screen(snapchat, storyTiles, snapTabs, node("send_to_send_button", Bounds(900, 2100, 1060, 2260))))
        assertNothing("searching", screen(snapchat, storyTiles, snapTabs, typing))
    }

    // X

    private fun xBar(selected: Int) = node(null, row(2139, 2340), node(null, row(2140, 2298), node(null, row(2140, 2298), *Array(5) {
        node(null, Bounds(it * 220, 2140, it * 220 + 198, 2298), selected = it == selected, label = "tab")
    })))
    private fun xHeader(selected: Int, label: String) = node(
        null, Bounds(0, 0, 1058, 396),
        node("home_navigation_bar_title", Bounds(304, 103, 778, 261)),
        node(null, Bounds(23, 261, 935, 396), *Array(3) {
            val tab = Bounds(46 + it * 290, 261, 336 + it * 290, 396)
            node(null, tab, node(null, tab, label = if (it == 0) label else "Following"), selected = it == selected, label = "top tab")
        }, scrollable = true),
    )
    private fun timeline(vararg over: ScreenNode) =
        node("scaffold_home_tabbed", PHONE, node(null, PHONE, node("timeline_post", row(500, 900)), scrollable = true), *over)
    private fun xApp(bar: Int, vararg pages: ScreenNode) = screen(x, node("MainLanding", PHONE, *pages, xBar(bar)))

    @Test fun `x home keeps its tabs usable`() {
        val following = assertFinds(Section.X_HOME, xApp(0, timeline(xHeader(1, "For you"))), "home_navigation_bar_title", "top tab", "tab")
        assertEquals(Escape.COVER, following.escape)
        assertFinds(Section.X_HOME, xApp(0, timeline()), "tab")
    }

    @Test fun `x for you is found next to home, by its place in any language`() {
        val both = xApp(0, timeline(xHeader(0, "For you"))).detect()
        assertEquals(listOf(Section.X_HOME, Section.X_FOR_YOU), both.map { it.section })
        assertEquals(both[0].region, both[1].region)
        assertEquals(listOf(Section.X_HOME, Section.X_FOR_YOU), xApp(0, timeline(xHeader(0, "Für dich"))).sections())
        assertEquals("Following is open", listOf(Section.X_HOME), xApp(0, timeline(xHeader(1, "For you"))).sections())
        // While scrolling both rows are gone, and then nobody can tell which feed it is.
        assertEquals(listOf(Section.X_HOME), screen(x, node("MainLanding", PHONE, timeline())).sections())
    }

    @Test fun `x timeline behind another page doesn't count`() {
        for (tab in 1..4) assertNothing("tab $tab, such as messages", xApp(tab, timeline(xHeader(0, "For you"))))
        assertNothing("writing a post", xApp(0, timeline(), typing))
        for (page in listOf("Search", "PostDetail", "UserProfileScreen", "MediaGallery", "VideoTab"))
            assertNothing(page, xApp(0, timeline(), node(page, PHONE)))
    }

    // Reddit

    private val redditFeed = node("home_screen_surface", row(120, 2400), node("feed_lazy_column", row(120, 2400), scrollable = true))
    private val redditSearch = node("main_top_app_bar_search", Bounds(180, 126, 900, 270))
    private val redditHeader = node("home_revamp_m1_app_bar", row(120, 390), redditSearch)
    private val redditTabs = node("bottom_nav", row(2178, 2400))

    @Test fun `reddit home keeps search and tabs usable`() {
        val found = assertFinds(Section.REDDIT_HOME, screen(reddit, redditFeed, redditHeader, redditTabs), "home_revamp_m1_app_bar", "bottom_nav")
        assertEquals(Escape.COVER, found.escape)
        val older = node(null, row(83, 248), node("main_top_app_bar_navigation_icon", Bounds(50, 128, 105, 183)), node(null, Bounds(166, 89, 853, 221), label = "search"))
        assertFinds(Section.REDDIT_HOME, screen(reddit, redditFeed, older, redditTabs), "search", "bottom_nav")
        assertFinds(Section.REDDIT_HOME, screen(reddit, redditFeed))
    }

    @Test fun `reddit home behind another page doesn't count`() {
        for (page in listOf("comment_lazy_column", "subreddit_screen_surface", "fbp_screen"))
            assertNothing(page, screen(reddit, redditFeed, node(page, PHONE)))
        assertNothing("searching, posting or a chat", screen(reddit, redditFeed, redditTabs, typing))
    }

    private fun redditViewer(pager: String, media: String) = node("fbp_screen", PHONE,
        node(pager, PHONE, node(media, row(110, 2300)), scrollable = true),
        node("fbp_header", row(130, 240)), node("fbp_comment_footer", row(2250, 2400)))

    @Test fun `every full-screen video on reddit is left`() {
        val found = assertFinds(Section.REDDIT_VIDEOS, screen(reddit, redditViewer("fbp_vertical_pager", "fbp_video")), "fbp_header", "fbp_comment_footer")
        assertEquals(Escape.GO_BACK, found.escape)
        assertFinds(Section.REDDIT_VIDEOS, screen(reddit, redditViewer("fbp_horizontal_pager", "fbp_video")), "fbp_header", "fbp_comment_footer")
        assertNothing("pictures", screen(reddit, redditViewer("fbp_vertical_pager", "fbp_image_screen")))
        val feed = redditViewer("fbp_vertical_pager", "fbp_video")
        assertNothing("comments", screen(reddit, feed, node("comment_lazy_column", row(900, 2400))))
        assertNothing("writing a comment", screen(reddit, feed, typing))
    }

    // Pinterest

    private val pins = node("home_feed_container", row(380, 2274), node("recycler_adapter_view", row(380, 2274), type = RECYCLER, scrollable = true))
    private val pinHeader = node("home_feed_greeting_header_view", row(128, 254))
    private val pinTopics = node("home_feed_view_pager_tab_layout_container", row(254, 380))
    private fun pinBar(home: Boolean) = node("bottom_nav_bar", row(2075, 2274), node("bottom_nav_home_icon", Bounds(282, 2075, 439, 2232), selected = home))

    @Test fun `pinterest home keeps its bars usable`() {
        val found = assertFinds(Section.PINTEREST_HOME, screen(pinterest, pinHeader, pinTopics, pins, pinBar(true)),
            "home_feed_greeting_header_view", "bottom_nav_bar")
        assertEquals(Escape.COVER, found.escape)
        assertEquals("its topics are part of the feed", row(254, 2075), found.region)
        assertEquals("without a header", row(380, 2075), assertFinds(Section.PINTEREST_HOME, screen(pinterest, pinTopics, pins, pinBar(true))).region)
        assertNothing("another tab", screen(pinterest, pins, pinBar(false)))
    }

    @Test fun `pinterest home behind another page doesn't count`() {
        for (page in listOf("closeup_back_button", "fragment_news_hub_detail", "board_host_view_container", "user_profile", "message_edit_text",
            "fragment_search_typeahead", "search_landing_bundle", "lego_modal_container", "draggable_sheet"))
            assertNothing(page, screen(pinterest, pins, pinBar(true), node(page, row(600, 2274))))
        assertNothing("typing", screen(pinterest, pins, pinBar(true), typing))
    }

    // Threads

    @Test fun `threads has no rule because an opened post looks like the feed`() {
        assertNothing("feed", screen("com.instagram.barcelona", node("MainFeedScreen", PHONE)))
    }
}
