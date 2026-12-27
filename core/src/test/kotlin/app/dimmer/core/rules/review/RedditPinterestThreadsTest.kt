package app.dimmer.core.rules.review

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Names and bounds are those of the public capture named above each page, without its content. "Assumption" marks the rest. */
class RedditPinterestThreadsTest {
    private val phone = Bounds(0, 0, 1080, 2400)

    private fun page(app: SocialApp, window: Bounds, vararg nodes: ScreenNode) =
        ScreenSnapshot(app.packages.single(), window = window, root = node(null, window, *nodes))

    private fun ScreenSnapshot.region(section: Section) = detectAll().singleOrNull { it.section == section }?.region

    // Pinterest: Kobiton benchmark, October 2026, 1d38afd0 (Home) and 3a2f5b27 (search page).

    private val pinterestButtons = listOf(Bounds(282, 2075, 439, 2232), Bounds(461, 2075, 618, 2232), Bounds(640, 2075, 797, 2232))

    private fun pinterestBar(open: Int) = node("bottom_nav_bar", row(2075, 2274), node(null, Bounds(282, 2075, 797, 2232),
        *listOf("bottom_nav_home_icon", "menu_search", "profile_menu_view").mapIndexed { i, id ->
            node(id, pinterestButtons[i], node("tab_item_root", pinterestButtons[i], type = GROUP, selected = i == open), type = GROUP, selected = i == open, clickable = true)
        }.toTypedArray()), type = LINEAR)

    private fun pinterestHome() = page(SocialApp.PINTEREST, phone,
        node("main_container", phone,
            node("home_feed_greeting_header_view", row(128, 254), type = GROUP),
            node("home_feed_view_pager_tab_layout_container", row(254, 380)),
            node(null, row(380, 2274), node("home_feed_container", row(380, 2274), node("recycler_adapter_view", row(380, 2274), type = RECYCLER, scrollable = true)), scrollable = true)),
        pinterestBar(open = 0))

    private val searchBar = Bounds(21, 149, 1059, 275)

    private fun pinterestSearch(loaded: Boolean = true) = page(SocialApp.PINTEREST, phone,
        node("loading_container", phone,
            node("swipe_container", row(128, 2274), node("p_recycler_view", row(128, 2274), node("recycler_adapter_view", row(128, 2274), type = RECYCLER, scrollable = loaded))),
            node("static_search_bar", row(128, 296), node("header_static_search_bar", searchBar, node("static_search_text", Bounds(21, 149, 950, 275), clickable = true)))),
        pinterestBar(open = 1))

    @Test fun `Pinterest's feed and search page are empty between their bars`() {
        assertEquals(row(254, 2075), pinterestHome().region(Section.PINTEREST_HOME))
        assertEquals(row(296, 2075), pinterestSearch().region(Section.PINTEREST_EXPLORE))
    }

    @Test fun `the strip behind Pinterest's floating buttons is known`() {
        val buttons = Bounds(282, 2075, 797, 2232)
        for ((name, page) in listOf("feed" to pinterestHome(), "search page" to pinterestSearch())) {
            val found = page.detect().single().behindBar
            assertEquals(name, buttons, found?.buttons)
            assertEquals("$name: the page shows between them too", pinterestButtons, found?.apart)
            assertEquals("$name: beside and under them", Bounds(0, 2075, 1080, 2274), found?.area?.copy(bottom = 2274))
        }
    }

    // Assumption: some accounts have more buttons, HushPinterest's audit counts five kinds. None of them may be painted over.
    @Test fun `a button that isn't known counts as part of Pinterest's bar`() {
        fun extra(left: Int) = node("some_new_tab", Bounds(left, 2075, left + 157, 2232), clickable = true)
        fun home(vararg more: ScreenNode) = pinterestHome().let { page ->
            page.copy(root = page.root.edit { if (it.viewId == "bottom_nav_bar") it.copy(children = it.children + more) else it })
        }.detect().single().behindBar?.buttons
        assertEquals(Bounds(103, 2075, 976, 2232), home(extra(103), extra(819)))
    }

    // Assumption: the list can't be scrolled before anything is in it.
    @Test fun `Pinterest's search page is empty while it loads`() =
        assertEquals(row(296, 2075), pinterestSearch(loaded = false).region(Section.PINTEREST_EXPLORE))

    @Test fun `Pinterest's search page is found in a third of the screen`() {
        // The bar keeps its height when the window shrinks.
        val small = page(SocialApp.PINTEREST, Bounds(0, 0, 1080, 800),
            node("recycler_adapter_view", row(128, 750), type = RECYCLER, scrollable = true),
            node("static_search_bar", row(128, 296), node("header_static_search_bar", searchBar)),
            node("bottom_nav_bar", row(550, 750), node("menu_search", Bounds(461, 550, 618, 707), selected = true, clickable = true)))
        assertEquals(row(296, 550), small.region(Section.PINTEREST_EXPLORE))
    }

    // Reddit: DPS, reddit_ui.xml, March 2026.
    private fun redditHome(vararg inDrawerLayout: ScreenNode, window: Bounds = Bounds(0, 0, 1080, 2148)) = page(SocialApp.REDDIT, window,
        node("drawer_layout", window,
            node("frame_container", window,
                node("home_screen_surface", window.copy(top = 83), node("feed_lazy_column", window.copy(top = 83), type = VIEW, scrollable = true), type = VIEW),
                node(null, row(83, 248), node(null, Bounds(12, 90, 144, 222), node("main_top_app_bar_navigation_icon", Bounds(50, 128, 105, 183), type = VIEW), type = VIEW, clickable = true), type = VIEW),
                node("bottom_nav", window.copy(top = window.bottom - 138), type = VIEW)),
            *inDrawerLayout, type = "androidx.drawerlayout.widget.DrawerLayout"))

    // Assumption: the community menu is a second page of drawer_layout. The feed stays in the tree, because the service asks for everything.
    @Test fun `Reddit's community menu isn't emptied with the feed under it`() {
        assertEquals("closed", row(248, 2010), redditHome().region(Section.REDDIT_HOME))
        assertEquals("closed, off screen", row(248, 2010), redditHome(node(null, Bounds(-900, 0, 0, 2148))).region(Section.REDDIT_HOME))
        assertNothing("open", redditHome(node(null, Bounds(0, 0, 900, 2148))))
        assertNothing("open on the right", redditHome(node(null, Bounds(180, 0, 1080, 2148))))
    }

    @Test fun `Reddit's top bar stays free in a third of the screen`() =
        assertEquals(row(248, 662), redditHome(window = Bounds(0, 0, 1080, 800)).region(Section.REDDIT_HOME))

    // DPS, reddit_detail.xml, March 2026: the only public capture of the player. Reddit said in February 2022 that
    // a tap on a video opens it in the feed player, where a swipe leads to more videos.
    private fun redditVideo(vararg more: ScreenNode, inside: String = "fbp_video") = page(SocialApp.REDDIT, Bounds(0, 0, 1440, 3120),
        node("fbp_screen", Bounds(0, 0, 1440, 3120),
            node("fbp_horizontal_pager", Bounds(0, 0, 1440, 3120), node(inside, Bounds(0, 145, 1440, 3036), type = VIEW), type = "android.widget.ScrollView"),
            node("fbp_header", Bounds(28, 173, 1412, 313), type = VIEW), *more, type = VIEW))

    @Test fun `a video opened from a post or a chat on Reddit is left`() {
        val found = redditVideo().detect().single()
        assertEquals(Section.REDDIT_VIDEOS to Escape.GO_BACK, found.section to found.escape)
        assertNothing("a photo", redditVideo(inside = "fbp_image_screen"))
        assertNothing("comments over it", redditVideo(node("comment_lazy_column", Bounds(0, 1500, 1440, 3120), type = VIEW)))
    }

    // Threads: taktik-bot, notes on captures of 23 April 2026 at 576 x 1280. The search button at [498,49][570,121] has no name there,
    // main_feed_menu_button is across from it. Its bounds are an assumption, and so are those of the feed.
    private fun threads(vararg more: ScreenNode) = page(SocialApp.THREADS, Bounds(0, 0, 576, 1280),
        node("MainFeedScreen", Bounds(0, 0, 576, 1280), node("main_feed_menu_button", Bounds(6, 49, 78, 121), type = VIEW, clickable = true),
            node(null, Bounds(498, 49, 570, 121), type = VIEW, clickable = true), *more, type = VIEW),
        node("tabs_bottom_bar", Bounds(0, 1180, 576, 1280), node("barcelona_tab_main_feed", Bounds(0, 1180, 115, 1280), type = VIEW), type = VIEW))

    @Test fun `search and menu stay free above Threads' feed`() =
        assertEquals(Bounds(0, 121, 576, 1180), threads().region(Section.THREADS_HOME))

    // Names from public sources: ActivityFeedScreen and SettingsScreen (HushThreads, walk-app-core.ps1), the results' menu and
    // the back button (taktik-bot). Assumption: the feed is still in the tree under them.
    @Test fun `no other page of Threads is emptied with a feed that lies under it`() {
        for (id in listOf("ActivityFeedScreen", "SettingsScreen", "ProfileScreen", "BdsSearchBar", "serp_navigation_bar_menu_button",
            "navigation_bar_back_button", "messaging_message_box", "new_thread_screen_composer"))
            assertNothing(id, threads(node(id, Bounds(0, 49, 576, 1180), type = VIEW)))
    }

    // inbox_screen: a script whose author names a phone of March 2026. Assumption: the feed is still in the tree under it.
    @Test fun `no other page of Reddit is emptied with a feed that lies under it`() {
        for (id in listOf("inbox_screen", "subreddit_screen_surface", "comment_lazy_column", "fbp_screen")) {
            val home = redditHome()
            assertNothing(id, home.copy(root = home.root.copy(children = home.root.children + node(id, Bounds(0, 83, 1080, 2010), type = VIEW))))
        }
    }

    @Test fun `no other page of Pinterest is emptied with a feed or search page that lies under it`() {
        for (id in listOf("user_profile", "board_host_view_container", "closeup_back_button", "fragment_news_hub_detail", "unified_inbox_toolbar_container",
            "fragment_search_content", "fragment_search_typeahead", "lego_modal_container"))
            for (page in listOf(pinterestHome(), pinterestSearch()))
                assertNothing(id, page.copy(root = page.root.copy(children = page.root.children + node(id, row(128, 2274)))))
    }
}
