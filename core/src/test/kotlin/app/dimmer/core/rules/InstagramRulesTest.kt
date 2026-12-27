package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class InstagramRulesTest {
    private val tabs = listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")

    /** Instagram marks either the tab itself or only its icon as selected. */
    private fun tabBar(selected: String?, onIcon: Boolean = true) = node(
        "tab_bar", row(2211, 2337),
        *tabs.mapIndexed { i, tab ->
            val on = tab == selected
            val area = Bounds(i * 216, 2211, i * 216 + 216, 2337)
            node(tab, area, node("tab_icon", Bounds(area.left + 76, 2242, area.left + 139, 2305), selected = on), selected = on && !onIcon)
        }.toTypedArray(),
    )

    private fun app(vararg children: ScreenNode) = screen(INSTAGRAM, *children)

    private fun feed(vararg extra: ScreenNode, scrolled: Boolean = false, onIcon: Boolean = true, selected: String = "feed_tab"): ScreenSnapshot {
        val tray = node("reels_tray_container", row(279, 624))
        val header = node("main_feed_action_bar", row(132, 279), node("notification", Bounds(953, 132, 1080, 279)))
        val post = node("row_feed_profile_header", row(700, 830))
        val list = node("list", row(132, 2211), *(if (scrolled) listOf(post) else listOf(tray, post)).toTypedArray(), type = RECYCLER, scrollable = true)
        return app(
            node("sticky_header_list", row(132, 2211), *listOfNotNull(list, header.takeUnless { scrolled }).toTypedArray()),
            tabBar(selected, onIcon), *extra,
        )
    }

    private val pager = node("clips_viewer_view_pager", row(132, 2179), node("clips_video_container", row(132, 2179)), scrollable = true)
    private val reelHeader = node("clips_viewer_action_bar", row(132, 279))
    private fun reelsTab(vararg extra: ScreenNode) = app(node("root_clips_layout", row(132, 2211), pager, reelHeader), tabBar("clips_tab"), *extra)
    private fun viewer(vararg extra: ScreenNode) = app(node("root_clips_layout", row(132, 2337), pager, reelHeader, *extra))
    private val addComment = node("comment_composer_text_view", Bounds(42, 2200, 1038, 2326), type = BUTTON)
    private val sheet = node("bottom_sheet_container", row(794, 2337), node("sticky_header_list", row(934, 2104), scrollable = true))

    private fun story(vararg extra: ScreenNode) = app(
        node(
            "reel_viewer_root", row(132, 2337),
            node("reel_viewer_media_container", row(200, 2100)),
            node("reel_viewer_header_container", row(200, 380)),
            node("message_composer_container", Bounds(20, 2130, 820, 2260), type = BUTTON),
            *extra,
        ),
    )

    private fun explore(vararg extra: ScreenNode) = app(
        node("recycler_view", row(132, 2211), node("grid_card_layout_container", Bounds(0, 280, 356, 636)), type = RECYCLER, scrollable = true),
        node("explore_action_bar", row(132, 279), node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = BUTTON)),
        tabBar("search_tab"), *extra,
    )

    @Test fun `home feed is empty between the top bar and the tabs`() {
        val found = assertFinds(Section.INSTAGRAM_FEED, feed(), "main_feed_action_bar", "tab_bar")
        assertEquals(Escape.COVER, found.escape)
        assertEquals("the stories row stays", row(624, 2211), found.region)
        assertEquals("unless Stories is blocked too", row(279, 2211), found.whole)
        assertEquals(Section.INSTAGRAM_STORIES, found.spares)
    }

    /** Home as in captures of 410 to 459: a gap as high as the top bar, the stories row, posts. Each part ends where the next one begins. */
    private fun home(barBottom: Int, rowTop: Int?, rowBottom: Int, vararg over: ScreenNode): ScreenSnapshot {
        val row = rowTop?.let { node(null, row(it, rowBottom), node("reels_tray_container", row(it, rowBottom))) }
        val list = node("list", row(132, 2211),
            *listOfNotNull(node("gap_binder_group", row(132, rowTop ?: 132)), row, node(null, row(rowBottom, 2211))).toTypedArray(), type = RECYCLER, scrollable = true)
        return app(
            node("layout_container_swipeable", row(132, 2211), node("sticky_header_list", row(132, 2211), node("refreshable_container", row(132, 2211), list)),
                node("action_bar_LinearLayout", row(132, 279), node("main_feed_action_bar", row(132, barBottom)), *over)),
            tabBar("feed_tab"),
        )
    }

    @Test fun `the feed is blank from right under the stories row, wherever that is`() {
        fun regions(page: ScreenSnapshot) = page.detect().single { it.section == Section.INSTAGRAM_FEED }.let { it.region to it.whole }
        assertEquals("at rest", row(624, 2211) to row(279, 2211), regions(home(279, 279, 624)))
        assertEquals("pulled down to refresh", row(900, 2211) to row(279, 2211), regions(home(279, 555, 900)))
        assertEquals("half away, odisej 453", row(251, 2211) to row(133, 2211), regions(home(133, 132, 251)))
        assertEquals("under the top bar", row(279, 2211) to row(279, 2211), regions(home(279, 132, 200)))
        assertEquals("scrolled away or not loaded", row(279, 2211) to row(279, 2211), regions(home(279, null, 132)))
    }

    /** 24 pixels are free under the names in a Hush capture, 28 on the larger screen of screenlimit 459.1. */
    @Test fun `the empty space under the names of the stories row is known when all of it was read`() {
        fun margin(namesEnd: Int?, gaps: Boolean = false): Int {
            val name = namesEnd?.let { node("username", Bounds(20, it - 46, 200, it)) }
            fun ScreenNode.withName(): ScreenNode = if (viewId == "reels_tray_container") copy(children = listOfNotNull(name)) else copy(children = children.map { it.withName() })
            val page = home(279, 279, 632)
            return page.copy(root = page.root.withName(), hasGaps = gaps).detect().single { it.section == Section.INSTAGRAM_FEED }.rowMargin
        }
        assertEquals(24, margin(608))
        assertEquals("nothing free", 0, margin(632))
        assertEquals("the names may be missing", 35, margin(400))
        assertEquals(0, margin(608, gaps = true))
        assertEquals(0, margin(null))
    }

    @Test fun `only the row at the top of the feed is spared`() {
        fun region(page: ScreenSnapshot) = page.detect().single { it.section == Section.INSTAGRAM_FEED }.region
        val floating = node("overlay_stories_tray_container", row(279, 624), node("reels_tray_container", row(279, 624)))
        assertEquals("a second row over posts, Hush", row(279, 2211), region(home(279, null, 132, floating)))
        assertEquals("posts above it", row(279, 2211), region(home(279, 1500, 1845)))
        assertEquals("not a row", row(279, 2211), region(home(279, 279, 1300)))
    }

    /** screenlimit 459.1 has Home at rest without a tab bar. */
    @Test fun `home is found while the tabs aren't there`() {
        val page = feed().let { it.copy(root = it.root.copy(children = it.root.children.filterNot { child -> child.viewId == "tab_bar" })) }
        fun with(vararg over: ScreenNode) = page.copy(root = page.root.copy(children = page.root.children + over))
        fun ScreenSnapshot.feedArea() = detect().filter { it.section == Section.INSTAGRAM_FEED }.map { it.region }
        assertEquals(listOf(row(624, 2211)), page.feedArea())
        assertEquals("the tabs may only not have been returned", emptyList<Bounds>(), page.copy(hasGaps = true).feedArea())
        for (over in listOf(node("action_bar_button_back", Bounds(0, 132, 147, 279)), node("profile_header_container", row(279, 900)), node("camera_preview", PHONE),
            node("cam_dest_story", row(2100, 2300)), node("reel_viewer_root", PHONE), pager, node(null, row(1200, 1330), type = EDIT_TEXT), sheet))
            assertEquals("${over.viewId} over it", emptyList<Bounds>(), with(over).feedArea())
    }

    @Test fun `scrolled feed is found without its header`() {
        assertEquals(row(132, 2211), assertFinds(Section.INSTAGRAM_FEED, feed(scrolled = true), "tab_bar").region)
    }

    @Test fun `a tab counts as selected on itself or on its icon`() {
        assertFinds(Section.INSTAGRAM_FEED, feed(onIcon = false))
        assertNothing("another tab is selected", feed(selected = "profile_tab"))
    }

    @Test fun `reels tab`() {
        val found = assertFinds(Section.INSTAGRAM_REELS, reelsTab(), "tab_bar", "clips_viewer_action_bar")
        assertEquals(Escape.GO_BACK, found.escape)
    }

    @Test fun `the page of Reels counts without a selected tab, but the tab alone doesn't`() {
        fun paged(vararg extra: ScreenNode, on: String? = null) = app(node("swipeable_tab_view_pager", row(132, 2211), pager, reelHeader), tabBar(on), *extra)
        for (on in listOf(null, "feed_tab", "clips_tab")) assertFinds(Section.INSTAGRAM_REELS, paged(on = on), "tab_bar", "clips_viewer_action_bar")
        assertNothing("messages are open", paged(on = "direct_tab"))
        assertNothing("a sheet", paged(sheet))
        assertNothing("no video", app(tabBar("clips_tab")))
        assertNothing("a profile opened from Reels", app(tabBar("clips_tab"), node("profile_header_container", row(279, 900))))
    }

    @Test fun `home is found after a cold start, when no tab is selected`() {
        for (section in listOf(Section.INSTAGRAM_FEED, Section.INSTAGRAM_SUGGESTED)) {
            val page = feed(node("overlay_stories_tray_container", row(279, 624)), node("action_bar_LinearLayout", row(132, 635)), selected = "")
            assertEquals(row(624, 2211), assertFinds(section, page, "main_feed_action_bar", "tab_bar").region)
        }
    }

    @Test fun `reels opened from the feed or a profile`() {
        assertFinds(Section.INSTAGRAM_REELS, viewer(addComment), "comment_composer_text_view", "clips_viewer_action_bar")
    }

    /** odisej 453, SingleD 455, screenlimit 459.1 and Hush: a player without a tab bar, the sender at the top and a field for a reply below. */
    @Test fun `a reel opened in a chat is left, back to that chat`() {
        val sender = node("sender_username_or_fullname", Bounds(200, 150, 600, 210))
        val reply = node("reply_bar_container", row(2179, 2337), node("reel_viewer_message_composer", row(2190, 2330)))
        val next = node("suggested_title", Bounds(200, 150, 600, 210))
        for (page in listOf(viewer(sender, reply), viewer(sender, addComment), viewer(reply), viewer(next), viewer(sender, tabBar("")), viewer(sender, tabBar("direct_tab")))) {
            val found = assertFinds(Section.INSTAGRAM_REELS, page, "clips_viewer_action_bar")
            assertEquals(Escape.GO_BACK, found.escape)
            assertEquals(true, found.fromChat)
            assertEquals("never the Home button", null, found.tap)
        }
    }

    @Test fun `a reel is a reel before anything else of its page is drawn`() {
        for (page in listOf(viewer(), viewer(addComment), reelsTab())) assertEquals(false, assertFinds(Section.INSTAGRAM_REELS, page).fromChat)
        assertFinds(Section.INSTAGRAM_REELS, viewer().copy(hasGaps = true))
        assertFinds(Section.INSTAGRAM_REELS, app(pager.copy(bounds = Bounds(100, 132, 1000, 2179))))
    }

    /** Posts in captures of 410 to 459 hold their video in media_group and never have a name of the Reels player. A photo or video sent as a message: no capture. */
    @Test fun `a post or a video opened in a chat is no reel`() {
        val sender = node("sender_username_or_fullname", Bounds(200, 150, 600, 210))
        val reply = node("reply_bar_container", row(2179, 2337), node("reel_viewer_message_composer", row(2190, 2330)))
        for (id in listOf("media_group", "video_container", "zoomable_view_container")) for (gaps in listOf(false, true))
            assertNothing(id, app(node("list", row(279, 2337), node(id, row(279, 2170)), scrollable = true), sender, reply).copy(hasGaps = gaps))
    }

    /** Made up, as no capture shows one: the chat goes on under it or not, with the names seen elsewhere or with none, and with a field for a reply. */
    @Test fun `a photo or video sent as a message is never left or covered`() {
        val sender = node("sender_username_or_fullname", Bounds(200, 150, 600, 210))
        val fields = listOf(node("reel_viewer_message_composer", row(2190, 2330)), node("row_thread_composer_edittext", row(2190, 2330), type = EDIT_TEXT), node("message_composer_container", row(2190, 2330), type = BUTTON))
        val chat = arrayOf(node("direct_thread_header", row(132, 279)), node("message_list", row(279, 2200), scrollable = true))
        for (id in listOf(null, "video_container", "media_container", "zoomable_view_container", "image_preview", "reel_viewer_media_container", "clips_video_container"))
            for (field in fields) for (under in listOf(emptyArray(), chat)) for (tabs in listOf(emptyArray(), arrayOf(tabBar("direct_tab")))) for (gaps in listOf(false, true)) {
                val media = node(null, PHONE, node(id, row(132, 2180)), sender, node("sender_timestamp", Bounds(620, 150, 800, 210)), field)
                assertNothing("$id, ${field.viewId}", app(*under, media, *tabs).copy(hasGaps = gaps))
            }
    }

    @Test fun `what a chat shows of a reel is left alone`() {
        val preview = node("clips_viewer_view_pager", Bounds(300, 600, 860, 1600))
        val thread = arrayOf(node("direct_thread_header", row(132, 279)), node("message_list", row(279, 2200), preview))
        assertNothing("a preview in the chat", app(*thread))
        assertNothing("a preview by itself", app(preview))
        assertNothing("on its way in", app(node("clips_viewer_view_pager", row(1500, 2337))))
    }

    @Test fun `stories keep the reply field usable`() {
        val found = assertFinds(Section.INSTAGRAM_STORIES, story(), "message_composer_container", "reel_viewer_header_container")
        assertEquals(Escape.GO_BACK, found.escape)
    }

    @Test fun `explore keeps search usable`() {
        val found = assertFinds(Section.INSTAGRAM_EXPLORE, explore(), "explore_action_bar", "tab_bar")
        assertEquals(Escape.COVER, found.escape)
    }

    private fun grid(vararg tiles: Bounds, scrollable: Boolean = true) = node("recycler_view", row(132, 2211),
        *tiles.map { node("grid_card_layout_container", it) }.toTypedArray(), type = RECYCLER, scrollable = scrollable)
    private val searchBar = node("explore_action_bar", row(132, 279), node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = BUTTON))

    @Test fun `explore is blank down to the tabs in every state`() {
        fun region(vararg page: ScreenNode) = app(*page).detect().single().let { assertEquals(Section.INSTAGRAM_EXPLORE, it.section); it.region }
        val row = Bounds(0, 279, 356, 754)
        assertEquals("nothing loaded", row(279, 2211), region(grid(scrollable = false), searchBar, tabBar("search_tab")))
        assertEquals("one row", row(279, 2211), region(grid(row, scrollable = false), searchBar, tabBar("search_tab")))
        assertEquals("the tabs are hidden", row(279, 2211), region(grid(row), searchBar))
        assertEquals("the search bar is hidden", row(132, 2211), region(grid(row), tabBar("search_tab")))
        assertEquals("the field is there and its bar has no name", row(224, 2211),
            region(grid(row), node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = BUTTON), tabBar("search_tab")))
    }

    /** Hush: three columns of 356 with 6 between them. The list cuts off its last row. */
    @Test fun `a search that opens while explore is still there is never covered`() {
        val field = node("action_bar_search_edit_text", Bounds(147, 161, 1038, 253), type = EDIT_TEXT)
        fun results(vararg rows: ScreenNode) = node("recycler_view", row(279, 2337), *rows, type = RECYCLER, scrollable = true)
        val account = node("row_search_user_container", row(279, 450))
        val keyword = node("row_search_keyword", row(279, 450), node("row_search_keyword_title", Bounds(150, 300, 900, 360)))
        assertNothing("typing", explore(node("action_bar", row(132, 279), field), results()))
        assertNothing("accounts", explore(results(account)))
        assertNothing("words", explore(results(keyword)))
        assertNothing("its bar", explore(node("action_bar_container", row(132, 279))))
        assertNothing("results", explore(node("tabbed_pager", row(279, 2337))))
    }

    @Test fun `explore of 410 has a text field for its closed search box`() {
        val box = node("action_bar_search_edit_text", Bounds(32, 132, 943, 224), type = EDIT_TEXT)
        for (bar in listOf("explore_action_bar", "explore_action_bar_container")) {
            val page = app(
                node("recycler_view", row(132, 2211), node("grid_card_layout_container", Bounds(0, 280, 356, 636)), type = RECYCLER, scrollable = true),
                node(bar, row(132, 279), box), tabBar("search_tab"),
            )
            assertEquals(bar, row(279, 2211), assertFinds(Section.INSTAGRAM_EXPLORE, page, "action_bar_search_edit_text", "tab_bar").region)
        }
    }

    @Test fun `explore keeps the tiles of its grid`() {
        fun tiles(vararg shown: Bounds) = app(grid(*shown), searchBar, tabBar("search_tab")).detect().single().tiles
        fun tile(column: Int, top: Int, bottom: Int = top + 480) = Bounds(362 * column, top, 362 * column + 356, bottom)
        val rows = listOf(279, 765, 1251, 1737)
        val full = rows.flatMap { top -> (0..2).map { tile(it, top, minOf(top + 480, 2211)) } }.toSet()
        assertEquals("as shown", full, tiles(*full.toTypedArray()).toSet())
        assertEquals("the rest isn't loaded yet", full, tiles(*full.filter { it.top < 1000 }.toTypedArray()).toSet())
        assertEquals("one tile is enough", full, tiles(tile(0, 279)).toSet())
        assertEquals("scrolled, the first row lies under the search bar", tile(1, 279, 600), tiles(tile(0, 120, 600), tile(1, 120, 600), tile(2, 120, 600), tile(0, 606)).first { it.left == 362 })
        val large = Bounds(0, 279, 718, 1245)
        val beside = tiles(large, tile(2, 279), tile(2, 765), tile(0, 1251), tile(1, 1251), tile(2, 1251))
        assertEquals("a tile over two columns", setOf(large, tile(2, 279), tile(2, 765)) + full.filter { it.top > 1245 }, beside.toSet())
        assertEquals("nothing loaded, so no grid to copy", emptyList<Bounds>(), tiles())
    }

    /** screenlimit 459.1 and slowth 459.0: the page goes on behind a bar whose buttons stand off the edges. Up to 456 it ends at the bar. */
    @Test fun `what shows around a floating bar is known`() {
        val floating = node("tab_bar", row(2109, 2400), *listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab").mapIndexed { i, id ->
            node(id, Bounds(63 + i * 190, 2141, 253 + i * 190, 2267), clickable = true) }.toTypedArray())
        val behind = BehindBar(row(2109, 2400), Bounds(63, 2141, 1013, 2267))
        fun longer(page: ScreenSnapshot) = page.copy(root = page.root.edit {
            when { it.viewId == "tab_bar" -> floating; it.bounds.bottom == 2211 -> it.copy(bounds = it.bounds.copy(bottom = 2400)); else -> it }
        })
        fun ScreenSnapshot.found(section: Section) = detect().single { it.section == section }

        assertEquals(behind, longer(feed()).found(Section.INSTAGRAM_FEED).behindBar)
        assertEquals(row(624, 2109), longer(feed()).found(Section.INSTAGRAM_FEED).region)
        val explore = longer(explore()).found(Section.INSTAGRAM_EXPLORE)
        assertEquals(behind, explore.behindBar)
        assertEquals("the tiles go on behind it", 2400, explore.tiles.maxOf { it.bottom })

        assertEquals("a bar of its own", null, feed().found(Section.INSTAGRAM_FEED).behindBar)
        assertEquals("a bar over the page from edge to edge", null,
            longer(feed()).let { page -> page.copy(root = page.root.edit { if (it.viewId == "tab_bar") tabBar("feed_tab") else it }) }.found(Section.INSTAGRAM_FEED).behindBar)
        val reels = app(node("clips_viewer_view_pager", row(132, 2109)), floating)
        assertEquals("the page of Reels ends at the bar", null, reels.found(Section.INSTAGRAM_REELS).behindBar)
    }

    @Test fun `search is left alone`() {
        val results = node("recycler_view", row(231, 2300), node("row_search_user_container", row(319, 517)), type = RECYCLER, scrollable = true)
        val typing = node("action_bar_container", row(77, 231), node("action_bar_search_edit_text", Bounds(154, 107, 1025, 204), type = EDIT_TEXT))
        assertNothing("typing", app(results, typing))
        val grid = node("recycler_view", row(395, 2211), node("grid_card_layout_container", Bounds(0, 821, 537, 1539)), scrollable = true)
        assertNothing("results with a grid of videos", app(grid, typing, tabBar("search_tab")))
    }

    @Test fun `messages are left alone`() {
        assertNothing("inbox", app(node("list", row(279, 2211), scrollable = true), tabBar("direct_tab")))
        val thread = arrayOf(
            node("direct_thread_header", row(132, 279)),
            node("message_list", row(279, 2200), scrollable = true),
            node("row_thread_composer_edittext", row(2200, 2337), type = EDIT_TEXT),
        )
        assertNothing("conversation", app(*thread))
        assertNothing("conversation above a feed that is still there", feed(*thread))
        assertNothing("conversation above Reels", reelsTab(*thread))
        assertNothing("conversation above a story", story(*thread))
    }

    @Test fun `profiles are left alone`() {
        val profile = node("profile_header_container", row(279, 900))
        assertNothing("own", app(profile, node("list", row(279, 2211), scrollable = true), tabBar("profile_tab")))
        assertNothing("opened from the feed", feed(profile))
        assertNothing("a post opened from a grid", feed(node("action_bar_button_back", Bounds(0, 132, 147, 279))))
    }

    @Test fun `posting is left alone`() {
        assertNothing("camera", app(node("cam_dest_story", row(2100, 2300)), node("camera_preview", row(0, 2000))))
        assertNothing("caption", app(node("caption_input_text_view", row(300, 700), type = EDIT_TEXT), node("action_bar_button_back", Bounds(0, 132, 147, 279))))
    }

    @Test fun `comments and sheets are left alone`() {
        for ((name, screen) in listOf("feed" to feed(sheet), "reels tab" to reelsTab(sheet), "viewer" to viewer(addComment, sheet), "explore" to explore(sheet), "story" to story(sheet)))
            assertNothing(name, screen)
    }

    @Test fun `typing a reply or comment is left alone`() {
        val typing = node(null, row(1200, 1330), type = EDIT_TEXT)
        assertNothing("story", story(typing))
        assertNothing("reels tab", reelsTab(typing))
        assertNothing("viewer", viewer(node("suggested_title", Bounds(200, 150, 600, 210)), typing))
        val resting = node(null, row(2130, 2260), type = EDIT_TEXT)
        assertFinds(Section.INSTAGRAM_STORIES, story(resting))
    }

    private fun ScreenSnapshot.renamed(vararg ids: String) =
        copy(root = root.edit { if (it.viewId in ids) it.copy(viewId = "renamed") else it })

    /** The layout of a Reel in captures of 410 to 459: the video in the pager, its buttons beside the video. */
    private fun reel(vararg inVideo: ScreenNode) = node(
        "clips_viewer_view_pager", row(132, 2179),
        node("clips_media_component", row(132, 2179), *inVideo),
        node("clips_ufi_component", Bounds(924, 900, 1080, 2150)), scrollable = true,
    )

    @Test fun `reels are still found when the pager has another name`() {
        val paged = app(node("swipeable_tab_view_pager", row(132, 2211), reel(), reelHeader), tabBar("clips_tab"))
        val fromProfile = app(reel(), reelHeader, addComment)
        val next = app(reel(), node("suggested_title", Bounds(200, 150, 600, 210)))
        for (page in listOf(paged, fromProfile, next)) {
            val found = assertFinds(Section.INSTAGRAM_REELS, page.renamed("clips_viewer_view_pager"))
            assertEquals(Escape.GO_BACK, found.escape)
            assertEquals(page.detect().single().region, found.region)
        }
    }

    @Test fun `with another name for the pager the same pages are left alone`() {
        fun nothing(what: String, vararg extra: ScreenNode) = assertNothing(what, app(*extra).renamed("clips_viewer_view_pager"))
        val paged = node("swipeable_tab_view_pager", row(132, 2211), reel())
        nothing("comments", paged, sheet)
        nothing("typing", paged, node(null, row(1200, 1330), type = EDIT_TEXT))
        nothing("messages are open", paged, tabBar("direct_tab"))
        nothing("a small video in the feed", node("swipeable_tab_view_pager", row(132, 2211),
            node("clips_media_component", row(600, 1500)), node("clips_ufi_component", row(1500, 1600))))
    }

    @Test fun `a text field in the video doesn't keep Reels open`() {
        val question = node(null, Bounds(240, 900, 840, 1020), type = EDIT_TEXT)
        for (page in listOf(
            app(node("swipeable_tab_view_pager", row(132, 2211), reel(question)), tabBar("clips_tab")),
            app(reel(question), tabBar("clips_tab")),
            app(reel(question), addComment),
        )) assertFinds(Section.INSTAGRAM_REELS, page)
    }

    /** The layout of a story in captures of 410 to 459. The field for a reply lies below the media. */
    private fun fullStory(vararg stickers: ScreenNode, beside: List<ScreenNode> = emptyList()) = app(
        node(
            "reel_viewer_root", row(114, 2298),
            node(
                "reel_viewer_media_layout", row(150, 2070),
                node("reel_viewer_media_container", row(150, 2070)),
                node("reel_sticker_overlay_container", row(150, 2070), *stickers),
                node("reel_viewer_header_container", row(150, 365), node("reel_viewer_progress_bar", row(174, 179), type = VIEW)),
            ),
            node("message_composer_container", Bounds(24, 2094, 792, 2238), type = BUTTON),
            *beside.toTypedArray(),
        ),
    )

    @Test fun `a question sticker doesn't keep a story open`() {
        val field = node(null, Bounds(240, 1000, 840, 1120), type = EDIT_TEXT)
        assertFinds(Section.INSTAGRAM_STORIES, fullStory(field), "message_composer_container")
        assertNothing("a reply", fullStory(beside = listOf(field)))
    }

    @Test fun `stories are still found when one part has another name`() {
        for (id in listOf("reel_viewer_root", "reel_viewer_media_container", "reel_viewer_media_layout", "reel_viewer_progress_bar"))
            assertEquals(id, fullStory().detect().map { it.copy(marks = emptyList()) }, fullStory().renamed(id).detect().map { it.copy(marks = emptyList()) })
        assertNothing("only the media", app(node("reel_viewer_media_layout", row(150, 2070), node("reel_viewer_media_container", row(150, 2070)))))
    }

    @Test fun `home is still found when the element around the feed has another name`() {
        val list = node("list", row(132, 2211), node("row_feed_profile_header", row(700, 830)), type = RECYCLER, scrollable = true)
        val around = node("sticky_header_list", row(132, 2211), node("refreshable_container", row(132, 2211), list))
        val top = node("action_bar_LinearLayout", row(132, 279), node("main_feed_action_bar", row(132, 279)))
        fun page(vararg parts: ScreenNode) = app(node("layout_container_swipeable", row(132, 2211), *parts), tabBar("feed_tab")).renamed("sticky_header_list")
        for (section in listOf(Section.INSTAGRAM_FEED, Section.INSTAGRAM_SUGGESTED))
            assertEquals(row(279, 2211), assertFinds(section, page(around, top), "main_feed_action_bar", "tab_bar").region)
        assertNothing("a list of posts elsewhere", page(around))
        assertNothing("posts of a profile", page(around, top, node("action_bar_button_back", Bounds(0, 132, 147, 279))))
    }

    /** Home and Explore as in all full captures: the list lies in refreshable_container. */
    @Test fun `home and explore are still found when a tab or the list has another name`() {
        val home = home(279, 279, 624)
        for (id in listOf("feed_tab", "list")) {
            val found = home.renamed(id).detect().single { it.section == Section.INSTAGRAM_FEED }
            assertEquals(id, row(279, 2211), found.whole)
        }
        assertEquals("the row is still known", row(624, 2211), home.renamed("feed_tab").detect().single { it.section == Section.INSTAGRAM_FEED }.region)
        for (tab in listOf("search_tab", "profile_tab", "direct_tab", "clips_tab"))
            assertNothing(tab, home.copy(root = home.root.edit { if (it.viewId == "tab_bar") tabBar(tab) else it }).renamed("feed_tab"))
        val explore = app(node("refreshable_container", row(132, 2211), grid(Bounds(0, 279, 356, 754))), searchBar, tabBar("search_tab"))
        assertEquals(row(279, 2211), explore.renamed("recycler_view").detect().single { it.section == Section.INSTAGRAM_EXPLORE }.region)
    }

    @Test fun `explore is still found when its bar has another name`() {
        val inner = node("explore_action_bar_container", Bounds(36, 132, 1044, 238))
        val page = app(
            node("recycler_view", row(132, 2211), node("grid_card_layout_container", Bounds(0, 280, 356, 636)), type = RECYCLER, scrollable = true),
            node("explore_action_bar", row(132, 279), inner), tabBar("search_tab"),
        )
        assertEquals(row(279, 2211), assertFinds(Section.INSTAGRAM_EXPLORE, page, "explore_action_bar", "tab_bar").region)
        assertFinds(Section.INSTAGRAM_EXPLORE, page.renamed("explore_action_bar"), "explore_action_bar_container", "tab_bar")
    }

    @Test fun `neighbouring pages kept off screen don't count`() {
        val offScreenReels = pager.copy(bounds = Bounds(1080, 132, 2160, 2179))
        assertEquals(listOf(Section.INSTAGRAM_FEED, Section.INSTAGRAM_SUGGESTED), feed(offScreenReels).sections())
        assertNothing("hidden pager", app(pager.copy(visible = false), addComment, tabBar("feed_tab")))
        assertNothing("small preview", app(pager.copy(bounds = Bounds(0, 600, 540, 1500)), addComment, tabBar("feed_tab")))
    }
}
