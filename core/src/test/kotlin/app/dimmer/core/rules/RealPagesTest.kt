package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.otherapps.OtherAppScreens
import app.dimmer.core.rules.otherapps.Page.*
import app.dimmer.core.rules.otherapps.Variant
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class RealPagesTest {
    private data class Fixture(val name: String, val page: ScreenSnapshot, val expected: List<Section>)

    private fun MutableList<Fixture>.addPage(name: String, page: ScreenSnapshot, vararg sections: Section) {
        add(Fixture(name, page, sections.sorted()))
    }

    private val fixtures = buildList<Fixture> {
        instagram()
        youtube()
        tiktok()
        facebook()
        newPages()
        otherApps()
        overlays()
    }

    @Test fun `the original pages cover both outcomes for each shipped section`() {
        checkPages { check("original", page) }
        for (section in Section.entries.filter { bundled.supports(it) && it.kind != SectionKind.BUTTON }) {
            val pages = fixtures.filter { it.page.packageName in section.app.packages }
            val context = "$section / ${pages.map { it.name }} / fixture coverage"
            assertEquals(context, true, pages.any { section in it.expected } && pages.any { it.expected.isEmpty() })
        }
    }

    @Test fun `long lists and deep layouts keep the same sections`() = checkPages {
        for (count in listOf(900, 2500)) {
            check("lists with $count extra elements", page.withLists(count))
        }
        for (depth in listOf(1, 45)) {
            check("$depth unnamed containers around the page", page.copy(root = page.root.wrapped(depth)))
        }
    }

    @Test fun `empty copies and clipped elements do not change the page`() = checkPages {
        val empty = Bounds(0, 0, 0, 0)
        val copies = page.root.edit { it.copy(bounds = empty) }
        check("empty copy first", page.beside(copies))
        check("empty copy last", page.beside(copies, first = false))
        check("empty unnamed parent", page.copy(root = ScreenNode(children = listOf(page.root))))
        val w = page.window
        val boxes = listOf(
            empty, Bounds(90, 80, 10, 5), Bounds(-300, -90, -20, -10),
            Bounds(-80, -50, 200, 80), w.copy(left = w.right - 20, right = w.right + 180),
            Bounds(-500, -500, w.right + 500, w.bottom + 500),
        )
        check("anonymous and clipped rows", page.beside(ScreenNode(bounds = boxes.last(),
            children = boxes.map { ScreenNode(bounds = it) })))
        check("content extends beyond both sides", page.copy(root = page.root.edit {
            val b = it.bounds
            if (b.left == w.left && b.right == w.right)
                it.copy(bounds = b.copy(left = b.left - 90, right = b.right + 90))
            else it
        }))
    }

    @Test fun `sibling order outside tab rows does not matter`() = checkPages {
        val random = Random(4182)
        val shuffled = page.root.edit { parent ->
            val children = parent.children
            val movable = children.indices.filter { i ->
                val child = children[i]
                child.label != "tab" && children.none { it.viewId == "tabs_bar_text_tab_view" } && !child.selected && child.children.none { it.selected }
            }
            val order = movable.shuffled(random).let { if (it == movable) movable.reversed() else it }
            val result = children.toMutableList()
            movable.zip(order).forEach { (to, from) -> result[to] = children[from] }
            parent.copy(children = result)
        }
        val decoration = ScreenNode(bounds = page.window.copy(bottom = page.window.top + 10))
        check("shuffled siblings seed 4182", page.copy(root = shuffled).beside(decoration, first = false))
    }

    @Test fun `hidden branches and old pages cannot supply or veto a match`() = checkPages {
        val neighbours = fixtures.filter { it.page.packageName == page.packageName && it !== fixture }
        val hidden = neighbours.map { it.page.movedTo(page.window).root }
        check("hidden branch with app markers", page.beside(
            ScreenNode(bounds = page.window, visible = false, children = hidden)
        ))
        for (old in neighbours.filter { it.page.complete }.distinctBy { it.expected }) {
            val previous = old.page.movedTo(page.window).root
            check("hidden previous page ${old.name}", page.beside(previous.copy(visible = false)))
            val dx = page.window.right - previous.flatten().minOf { it.bounds.left }
            val outside = previous.edit {
                val b = it.bounds
                it.copy(bounds = b.copy(left = b.left + dx, right = b.right + dx))
            }
            check("previous page ${old.name} to the right", page.beside(outside))
        }
    }

    @Test fun `resizing the window and adding system bars keep the same sections`() = checkPages {
        val windows = listOf(
            Bounds(0, 0, 720, 1280), PHONE, Bounds(0, 0, 1440, 3200),
            Bounds(0, 0, 2208, 1840), Bounds(0, 0, 2400, 1080), Bounds(320, 1220, 1080, 2400),
        )
        for (window in windows) {
            // Bars are as high as on a phone that is 400 dp wide on its short side.
            val dp = minOf(window.width, window.height) / 400.0
            // In landscape the buttons are at the side. A short window with bars above and below is a known gap.
            val upright = window.left == 0 && window.height > window.width
            for (top in if (upright) listOf(0, 24, 52) else listOf(0)) for (bottom in if (upright) listOf(0, 48) else listOf(0)) {
                val content = window.copy(
                    top = window.top + (top * dp).toInt(), bottom = window.bottom - (bottom * dp).toInt(),
                )
                check("$window top bar $top dp, navigation $bottom dp", page.movedTo(content).copy(window = window))
            }
        }
    }

    private class Checks(val fixture: Fixture, val failures: MutableList<String>) {
        val page = fixture.page
        fun check(change: String, changed: ScreenSnapshot) {
            val sections = fixture.expected.ifEmpty { SocialApp.fromPackage(page.packageName)!!.sections }
            val context = "$sections / ${fixture.name} / $change"
            val found = try {
                changed.sections().sorted()
            } catch (e: Exception) {
                throw AssertionError(context, e)
            }
            if (found != fixture.expected) failures += "$context expected ${fixture.expected}, got $found"
        }
    }

    private fun checkPages(changes: Checks.() -> Unit) {
        val failures = mutableListOf<String>()
        for (fixture in fixtures) Checks(fixture, failures).changes()
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    private fun ScreenNode.wrapped(depth: Int): ScreenNode {
        var result = this
        repeat(depth) { result = ScreenNode(bounds = bounds, children = listOf(result)) }
        return result
    }

    private fun ScreenSnapshot.beside(other: ScreenNode, first: Boolean = true) =
        copy(root = ScreenNode(bounds = window, children = if (first) listOf(other, root) else listOf(root, other)))

    private fun ScreenSnapshot.withLists(count: Int): ScreenSnapshot {
        val random = Random(739)
        fun rows(box: Bounds) = ScreenNode(className = RECYCLER, bounds = box, scrollable = true,
            children = List(count / 2 - 1) { i ->
                val top = box.top + i * 64
                ScreenNode(viewId = if (random.nextBoolean()) "item_$i" else null,
                    bounds = box.copy(top = top, bottom = top + 64))
            })
        val side = rows(window.copy(left = window.right - 160))
        val below = rows(window.copy(top = window.bottom - 80, bottom = window.bottom + 800))
        val content = root.copy(children = root.children + below)
        return copy(root = ScreenNode(bounds = window, children = listOf(side, content)))
    }

    private fun MutableList<Fixture>.instagram() {
        fun app(vararg nodes: ScreenNode) = screen(INSTAGRAM, *nodes)
        fun tabs(on: String) = node("tab_bar", row(2211, 2337),
            *listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab").mapIndexed { i, id ->
                val box = Bounds(i * 216, 2211, i * 216 + 216, 2337)
                node(id, box, node("tab_icon", box, selected = id == on))
            }.toTypedArray())
        val body = row(132, 2211)
        val header = row(132, 279)
        val feed = node("sticky_header_list", body, node("list", body, type = RECYCLER, scrollable = true))
        val home = tabs("feed_tab")
        val pager = node("clips_viewer_view_pager", row(132, 2179), scrollable = true)
        val bar = node("clips_viewer_action_bar", header)
        val comment = node("comment_composer_text_view", Bounds(42, 2200, 1038, 2326), type = BUTTON)
        val sender = node("sender_username_or_fullname", Bounds(200, 150, 600, 210))
        val story = node("reel_viewer_root", row(132, 2337),
            node("reel_viewer_media_container", row(200, 2100)),
            node("reel_viewer_header_container", row(200, 380)),
            node("message_composer_container", row(2130, 2260), type = BUTTON))
        val grid = node("recycler_view", body, node("grid_card_layout_container", Bounds(0, 280, 356, 636)),
            type = RECYCLER, scrollable = true)
        val search = node("explore_action_bar", header, node("action_bar_search_edit_text", header, type = BUTTON))
        val explore = tabs("search_tab")
        addPage("home", app(feed, home, node("main_feed_action_bar", header),
            node("reels_tray_container", row(279, 624))), INSTAGRAM_FEED, INSTAGRAM_SUGGESTED)
        addPage("scrolled home", app(feed, home), INSTAGRAM_FEED, INSTAGRAM_SUGGESTED)
        addPage("selected tab", app(feed, home.edit { it.copy(selected = it.viewId == "feed_tab") }), INSTAGRAM_FEED, INSTAGRAM_SUGGESTED)
        addPage("following on home itself", app(feed, home, node("title_text", header, label = "Following")), INSTAGRAM_FEED)
        fun posts(title: String) = app(
            node("layout_listview_parent_container", body, node("list", body, type = RECYCLER, scrollable = true)),
            node("action_bar", header, node("action_bar_button_back", header), node("action_bar_title", header, label = title)))
        addPage("following", posts("Following"))
        addPage("posts of a profile", posts("Posts"))
        fun menu(items: Int) = app(node("context_menu_options_list", Bounds(40, 280, 600, 280 + items * 130),
            *Array(items) { node("context_menu_item", Bounds(40, 280 + it * 130, 600, 410 + it * 130), type = BUTTON, clickable = true) }, type = RECYCLER))
        addPage("profile selected", app(feed, tabs("profile_tab")))
        for (id in listOf("message_list", "direct_inbox_action_bar", "profile_header_container",
            "new_post_title", "action_bar_button_back")) addPage("$id over home", app(feed, home, node(id, header)))
        addPage("reels tab", app(pager, bar, tabs("clips_tab")), INSTAGRAM_REELS)
        addPage("opened reel", app(pager, bar, comment), INSTAGRAM_REELS)
        addPage("after swiping", app(pager, bar, node("suggested_title", sender.bounds)), INSTAGRAM_REELS)
        addPage("shared reel", app(pager, bar, sender, comment), INSTAGRAM_REELS)
        addPage("sender and reply", app(pager, bar, sender, node("reply_bar_container", row(2179, 2337),
            node("reel_viewer_message_composer", row(2190, 2330)))), INSTAGRAM_REELS)
        addPage("composer above keyboard", app(pager, bar, comment.copy(bounds = row(1300, 1450))), INSTAGRAM_REELS)
        addPage("reply bar", app(pager, bar, node("reply_bar_container", row(2179, 2337)), comment), INSTAGRAM_REELS)
        addPage("keyboard transition", app(pager, bar), INSTAGRAM_REELS)
        addPage("hidden pager", app(pager.copy(visible = false), comment, tabs("clips_tab")))
        addPage("reels tab still loading", app(tabs("clips_tab")))
        addPage("profile opened from reels", app(tabs("clips_tab"), node("profile_header_container", header)))
        fun paged(vararg nodes: ScreenNode) = node("swipeable_tab_view_pager", body, *nodes)
        addPage("reels tab without a selected tab", app(paged(pager, bar), tabs("")), INSTAGRAM_REELS)
        addPage("reels under a stale home tab", app(paged(pager, bar), tabs("feed_tab")), INSTAGRAM_REELS)
        addPage("inbox kept beside reels in a hidden page", app(paged(pager, bar, node(null, Bounds(1080, 132, 1080, 2211), node("direct_inbox_action_bar", header), visible = false)),
            node("tab_bar", row(2211, 2337))), INSTAGRAM_REELS)
        addPage("inbox before its tab is selected", app(paged(pager, node("direct_inbox_action_bar", header)), tabs("feed_tab")))
        addPage("inbox over reels", app(paged(pager, node("direct_inbox_action_bar", header)), tabs("direct_tab")))
        addPage("reels halfway through a swipe", app(paged(pager.copy(bounds = Bounds(400, 132, 1480, 2179))), tabs("feed_tab")))
        addPage("home after a cold start", app(feed, tabs("")), INSTAGRAM_FEED, INSTAGRAM_SUGGESTED)
        addPage("small preview", app(pager.copy(bounds = Bounds(0, 600, 540, 1500)), comment, home))
        addPage("story", app(story), INSTAGRAM_STORIES)
        addPage("resting reply", app(story, node(null, row(2130, 2260), type = EDIT_TEXT)), INSTAGRAM_STORIES)
        addPage("shared story", app(story, node("sender_timestamp", row(200, 300))))
        addPage("story reply", app(story, node(null, row(1200, 1330), type = EDIT_TEXT)))
        addPage("explore", app(grid, search, explore), INSTAGRAM_EXPLORE)
        addPage("explore with home selected", app(grid, search, home, node("sticky_header_list", Bounds(0, 132, -2160, 2211), visible = false)), INSTAGRAM_EXPLORE)
        addPage("explore after a cold start", app(grid, search, tabs("")), INSTAGRAM_EXPLORE)
        addPage("grid with the profile tab selected", app(grid, search, tabs("profile_tab")))
        addPage("search results", app(grid, explore, node("action_bar_search_edit_text", header, type = EDIT_TEXT)))
        addPage("back from search", app(grid, search, explore, node("action_bar_button_back", header)))
        val sheet = node("bottom_sheet_container", row(794, 2337))
        val thread = node(null, PHONE, node("direct_thread_header", header),
            node("message_list", row(279, 2200), scrollable = true),
            node("row_thread_composer_edittext", row(2200, 2337), type = EDIT_TEXT))
        addPage("conversation", app(thread))
        for (positive in filter { it.page.packageName == INSTAGRAM && it.expected.isNotEmpty() }) {
            addPage("sheet over ${positive.name}", positive.page.beside(sheet))
            addPage("conversation over ${positive.name}", positive.page.beside(thread))
        }
        addPage("menu of feeds", menu(2), INSTAGRAM_SUGGESTED)
        // Known as a menu, but nothing in it is pressed.
        addPage("another menu", menu(3), INSTAGRAM_SUGGESTED)
    }

    private fun MutableList<Fixture>.youtube() {
        for (name in listOf("youtube-home", "youtube-home-landscape")) addPage(name, saved(name), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        for (name in listOf("youtube-search-typing", "youtube-search-results", "youtube-subscriptions",
            "youtube-library", "youtube-shorts-tab-error")) addPage(name, saved(name))
        fun pivot(tab: Int) = node("pivot_bar", row(2208, 2400), node(null, row(2208, 2340),
            *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2340), type = BUTTON, selected = it == tab) },
            type = LINEAR))
        val toolbar = node("toolbar_container", row(0, 232), node("youtube_logo", Bounds(0, 97, 363, 232)))
        val results = node("results", row(367, 2400), type = RECYCLER, scrollable = true)
        fun home(vararg extra: ScreenNode) = screen(YOUTUBE, results, toolbar, pivot(0), *extra)
        val reel = node("reel_recycler", row(97, 2208), node("reel_player_page_container", row(97, 2208)), type = RECYCLER)
        addPage("current home", home(), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        val second = Bounds(216, 2200, 432, 2400)
        val other = node("pivot_bar", row(2200, 2400), node(null, Bounds(0, 2200, 216, 2400)),
            node(null, second, node(null, second, selected = true)))
        addPage("first child of second tab", screen(YOUTUBE, other, toolbar, results))
        addPage("subscriptions", screen(YOUTUBE, results, toolbar, pivot(3)))
        // Since 21.44, Subscriptions is a tab inside Home.
        fun subs(on: Int) = node("tabs_bar_view", row(232, 367), node("tabs_bar", row(232, 367), node(null, row(232, 367),
            *Array(3) { node("tabs_bar_text_tab_view", Bounds(it * 200, 232, it * 200 + 200, 367), type = BUTTON, selected = it == on, clickable = true) }, type = LINEAR)))
        addPage("home tab", home(subs(0)), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        addPage("subs tab", home(subs(1)))
        fun pictureFirst(on: Int) = subs(on).edit { if (it.viewId == "tabs_bar_text_tab_view" && it.bounds.left == 0) it.copy(viewId = "image") else it }
        addPage("home tab after a picture", home(pictureFirst(1)), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        addPage("subs tab after a picture", home(pictureFirst(2)))
        // Android leaves the first tab out then, and the second is at the edge.
        addPage("subs tab with home scrolled away", home(subs(1).edit {
            if (it.viewId != "tabs_bar_text_tab_view") it
            else it.copy(visible = it.bounds.left > 0, bounds = it.bounds.copy(left = it.bounds.left - 200, right = it.bounds.right - 200))
        }))
        addPage("older subscriptions", home(node("mysubs_filter_bar", row(232, 367))))
        addPage("mini player", home(node("watch_player", Bounds(560, 1900, 1050, 2180))), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        addPage("shelf", home(node("reel_recycler", row(700, 1400)), node("reel_time_bar", PHONE)), YOUTUBE_HOME, YOUTUBE_SUGGESTED)
        addPage("video above home", home(node("watch_player", row(97, 705))))
        addPage("full screen video", screen(YOUTUBE, node("watch_player", PHONE)))
        addPage("tablet comments", screen(YOUTUBE, reel,
            node("shorts_engagement_panel_top_bar", Bounds(650, 0, 1080, 200))).movedTo(Bounds(100, 50, 2100, 1250)))
        addPage("channel", screen(YOUTUBE, results, pivot(0), node("toolbar_container", row(0, 232))))
        addPage("shorts with tabs", screen(YOUTUBE, reel, node("toolbar_container", row(0, 232)), pivot(1)), YOUTUBE_SHORTS)
        addPage("shorts", screen(YOUTUBE, reel), YOUTUBE_SHORTS)
        val bar = node("toolbar_container", row(0, 232))
        addPage("channel opened from shorts", screen(YOUTUBE, bar, pivot(1), results))
        addPage("shorts with a mini player", screen(YOUTUBE, reel, bar, pivot(1), node("watch_player", row(2050, 2208))), YOUTUBE_SHORTS)
        addPage("video over shorts", screen(YOUTUBE, reel, node("watch_player", row(97, 705))))
        for (id in listOf("watch_player", "shorts_engagement_panel_top_bar", "search_query"))
            addPage("$id over shorts", screen(YOUTUBE, reel, node(id, row(900, 1050))))
    }

    private fun MutableList<Fixture>.tiktok() {
        val tabs = node(null, row(2208, 2337), *Array(5) {
            node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337))
        }, type = LINEAR)
        val top = node(null, Bounds(147, 132, 933, 284), type = "android.widget.HorizontalScrollView", scrollable = true)
        val search = node(null, Bounds(933, 134, 1080, 281), label = "search")
        fun host(vararg children: ScreenNode) = node("onj", PHONE, *children, type = "android.widget.TabHost")
        val video = node("view_pager_layout_wrapper", row(0, 2208), node("player_view", row(0, 2208)))
        for (app in SocialApp.TIKTOK.packages) {
            for (id in listOf("view_pager_layout_wrapper", "view_rootview"))
                addPage("$app $id", screen(app, host(video.copy(viewId = id), top, search, tabs)), TIKTOK_FEED)
            // As in captures from 43.1.4 to 47.7.3: the clickable tab is around its name.
            fun row(names: List<String>, on: Int) = top.copy(children = listOf(node(null, top.bounds, type = LINEAR, children = names.mapIndexed { i, name ->
                val box = Bounds(147 + i * 200, 132, 347 + i * 200, 284)
                node(null, box, node(null, box, label = name, selected = i == on), selected = i == on, clickable = true)
            }.toTypedArray())))
            val home = tabs.copy(children = tabs.children.mapIndexed { i, tab -> tab.copy(selected = i == 0) })
            for (names in listOf(listOf("Following", "For You"), listOf("Communauté", "Suivis", "Boutique", "Pour toi"))) {
                addPage("$app for you ${names.size}", screen(app, host(video, row(names, names.lastIndex), search, home)), TIKTOK_FEED, TIKTOK_SUGGESTED)
                addPage("$app following ${names.size}", screen(app, host(video, row(names, names.lastIndex - 1), search, home)), TIKTOK_FEED)
            }
            addPage("$app friends", screen(app, host(video, row(listOf("Friends"), 0), search, home)))
            addPage("$app second tab", screen(app, host(video, row(listOf("Following", "For You"), 1),
                tabs.copy(children = tabs.children.mapIndexed { i, tab -> tab.copy(selected = i == 1) }))), TIKTOK_FEED)
            val live = "com.ss.android.ugc.aweme.live.LivePlayActivity"
            addPage("$app live", screen(app, node(null, PHONE), windowClass = live), TIKTOK_LIVE)
            addPage("$app inbox after live", screen(app, host(node("l7b", row(248, 2208), type = RECYCLER), tabs), windowClass = live))
            addPage("$app without top tabs", screen(app, host(video, tabs)), TIKTOK_FEED)
            val tall = tabs.copy(bounds = row(1950, 2400), children = tabs.children.map {
                it.copy(bounds = it.bounds.copy(top = 1950, bottom = 2400))
            })
            addPage("$app tall tabs", screen(app, host(video, top, tall)).movedTo(Bounds(200, 100, 1800, 700)), TIKTOK_FEED)
            addPage("$app single video", screen(app, node("viewpager_container", row(0, 2337), video)))
            addPage("$app separate hosts", screen(app, host(video), host(top, tabs)))
            addPage("$app inbox", screen(app, host(node("l7b", row(248, 2208), type = RECYCLER), tabs)))
            addPage("$app comments", screen(app, host(video, top, tabs, node(null, row(1949, 2030), type = EDIT_TEXT))))
        }
    }

    private fun MutableList<Fixture>.facebook() {
        val hidden = "(name removed)"
        val header = node(null, row(80, 201), node(hidden, Bounds(827, 80, 948, 201), type = BUTTON, label = "Search"))
        fun tabs(selected: Int, top: Int) = Array(6) {
            node(hidden, Bounds(it * 180, top, it * 180 + 180, top + 121), type = VIEW, selected = it == selected, label = "tab")
        }
        val list = node("list", row(80, 2276), node(null, row(500, 1140), type = GROUP, label = "Stories"),
            type = RECYCLER, scrollable = true)
        val reels = node(hidden, row(80, 2150), node(null, row(81, 2150), type = BUTTON), type = RECYCLER, scrollable = true)
        val seek = node(hidden, row(2090, 2150), type = "android.widget.SeekBar")
        for (top in listOf(201, 2216))
            addPage("home tabs at $top", screen(FACEBOOK, list, header, *tabs(0, top)), FACEBOOK_FEED)
        for (tab in 1..5) addPage("tab $tab", screen(FACEBOOK, list, header, *tabs(tab, 201)))
        for (top in listOf(201, 2150))
            addPage("reels tabs at $top", screen(FACEBOOK, reels, seek, header, *tabs(1, top)), FACEBOOK_REELS)
        addPage("photo", screen(FACEBOOK, reels))
        // As on 587 and 588.
        fun named(selected: Int, top: Int, vararg names: String) = names.mapIndexed { i, name ->
            node(hidden, Bounds(i * 180, top, i * 180 + 180, top + 121), type = "android.app.ActionBar\$Tab", selected = i == selected, label = "$name, tab ${i + 1} of 6")
        }.toTypedArray()
        val names = arrayOf("Home", "Reels", "Friends", "Marketplace", "Notifications", "Menu")
        for (top in listOf(201, 2216)) {
            addPage("588 home $top", screen(FACEBOOK, list, header, *named(0, top, *names)), FACEBOOK_FEED)
            addPage("588 reels $top", screen(FACEBOOK, reels, seek, header, *named(1, top, *names)), FACEBOOK_REELS)
            addPage("588 reels loading $top", screen(FACEBOOK, header, *named(1, top, *names)), FACEBOOK_REELS)
            addPage("588 marketplace $top", screen(FACEBOOK, node(null, row(201, 2200), type = RECYCLER, scrollable = true), header, *named(3, top, *names)), FACEBOOK_MARKETPLACE)
            addPage("588 notifications $top", screen(FACEBOOK, list, header, *named(4, top, *names)))
        }
        val mirrored = tabs(5, 2200).mapIndexed { i, tab -> tab.copy(bounds = Bounds(900 - i * 180, 2200, 1080 - i * 180, 2400)) }
        addPage("notifications on left", screen(FACEBOOK, header, list, node(null, row(2200, 2400), *mirrored.toTypedArray())))
        addPage("single video", screen(FACEBOOK, node(null, PHONE, type = BUTTON), seek))
        addPage("unrelated seek bar", screen(FACEBOOK, header, node(null, row(0, 1800),
            node(null, row(0, 1800), type = BUTTON), type = RECYCLER, scrollable = true), seek))
        addPage("reels comment", screen(FACEBOOK, reels, seek, node(null, row(2100, 2250), type = EDIT_TEXT)))
        val viewer = "com.facebook.stories.viewer.activity.StoryViewerActivity"
        val progress = node(null, row(80, 100), type = "android.widget.ProgressBar")
        val reply = node(null, row(2200, 2337), type = EDIT_TEXT)
        val story = screen(FACEBOOK, progress, node(null, row(100, 2200), type = "android.view.TextureView"),
            reply, windowClass = viewer)
        addPage("story viewer", story, FACEBOOK_STORIES)
        addPage("unknown activity", story.copy(windowClass = null))
        addPage("story draft", screen(FACEBOOK, progress, reply.copy(bounds = row(1200, 1400)), windowClass = viewer))
        addPage("comments loading", screen(FACEBOOK, progress.copy(bounds = row(1200, 1300)), reply, windowClass = viewer))
        addPage("stale viewer", screen(FACEBOOK, windowClass = viewer))
        addPage("home after viewer", screen(FACEBOOK, list, header, *tabs(0, 201),
            progress.copy(bounds = row(1200, 1300)), windowClass = viewer), FACEBOOK_FEED)
    }

    private fun MutableList<Fixture>.overlays() {
        fun over(section: Section, vararg ids: String) {
            val base = first { section in it.expected && it.page.window == PHONE }.page
            for (id in ids) addPage("$id over $section", base.beside(node(id, PHONE)))
            addPage("typing over $section", base.beside(node(null, row(1200, 1330), type = EDIT_TEXT)))
        }
        over(SNAPCHAT_SPOTLIGHT, "chat_message_list")
        over(SNAPCHAT_STORIES, "opera_viewer", "base_image_layer_container", "send_to_send_button")
        over(X_HOME, "Search", "PostDetail", "UserProfileScreen", "MediaGallery", "VideoTab")
        over(REDDIT_HOME, "comment_lazy_column", "subreddit_screen_surface", "fbp_screen")
        over(REDDIT_VIDEOS, "comment_lazy_column")
        over(PINTEREST_HOME, "closeup_back_button", "fragment_news_hub_detail", "board_host_view_container",
            "user_profile", "message_edit_text", "fragment_search_typeahead", "search_landing_bundle",
            "lego_modal_container", "draggable_sheet")
    }

    /** Pages for which the generated screens below have nothing. */
    private fun MutableList<Fixture>.newPages() {
        val snapchat = "com.snapchat.android"
        val subscribe = "context_chrome_header/chrome_subscribe_button"
        fun story(vararg extra: ScreenNode) = screen(snapchat, node("opera_viewer", PHONE, *extra))
        addPage("public story", story(node(subscribe, Bounds(743, 120, 900, 200))), SNAPCHAT_DISCOVER)
        addPage("friend's story beside a public one", story(node(subscribe, Bounds(1823, 120, 1980, 200)), node(subscribe, Bounds(-1417, 120, -1260, 200))))
        addPage("public story with a reply", story(node(subscribe, Bounds(743, 120, 900, 200)), node(null, row(2200, 2330), type = EDIT_TEXT)))
        val map = node("map_screen_features", row(0, 2200), node("map_search_bar", row(100, 200)))
        val tab = node("ngs_map_icon_container", Bounds(0, 2200, 216, 2330))
        addPage("map", screen(snapchat, map, tab), SNAPCHAT_MAP)
        addPage("camera with the map's button", screen(snapchat, node("camera_page", row(0, 2200)), tab))
        val pinterest = "com.pinterest"
        val bar = node("bottom_nav_bar", row(2180, 2330), node("menu_search", Bounds(400, 2180, 680, 2330), selected = true))
        val ideas = node(null, row(260, 2330), type = RECYCLER, scrollable = true)
        val search = node("static_search_bar", row(120, 240))
        addPage("ideas", screen(pinterest, ideas, search, bar), PINTEREST_EXPLORE)
        for (id in listOf("fragment_search_typeahead", "fragment_search_content", "closeup_back_button"))
            addPage("$id over ideas", screen(pinterest, ideas, search, bar, node(id, row(240, 2180))))
    }

    private fun MutableList<Fixture>.otherApps() {
        for (app in listOf(SocialApp.SNAPCHAT, SocialApp.X, SocialApp.REDDIT, SocialApp.PINTEREST, SocialApp.THREADS)) {
            val pages = when (app) {
                SocialApp.SNAPCHAT -> listOf(SPOTLIGHT, STORIES, PUBLIC_STORY, PRIVATE_SNAP, FRIEND_STORY, CAMERA, CHAT_OVER_FEED)
                SocialApp.X -> listOf(FOLLOWING, SCROLLED, FOR_YOU, EXPLORE, PHOTO, VIDEO_FEED, POST_OVER_FEED, LABEL_IN_CONTENT)
                SocialApp.REDDIT -> listOf(HOME, POPULAR, VIDEO_FEED, SUBREDDIT, COMMENTS_OVER_FEED, IMAGE_PAGER)
                SocialApp.PINTEREST -> listOf(HOME, UPDATES, OPEN_PIN, PIN_OVER_FEED, UNSELECTED_HOME)
                else -> listOf(HOME, LINKED_POST, CHAT_OVER_FEED)
            }
            for (page in pages + listOf(MESSAGES, SEARCH, PROFILE, POSTING, COMMENTS, MESSAGE_VIDEO, TAPPED_VIDEO)) {
                for (variant in Variant.entries) {
                    val expected = when {
                        variant == Variant.CUT_OFF -> emptyList()
                        page == SPOTLIGHT -> listOf(SNAPCHAT_SPOTLIGHT)
                        page == STORIES -> listOf(SNAPCHAT_STORIES, SNAPCHAT_DISCOVER_TILES)
                        page == FOR_YOU -> listOf(X_HOME, X_FOR_YOU)
                        page in listOf(FOR_YOU, FOLLOWING, SCROLLED, LABEL_IN_CONTENT) -> listOf(X_HOME)
                        app == SocialApp.REDDIT && page == HOME -> listOf(REDDIT_HOME, REDDIT_SUGGESTED)
                        app == SocialApp.REDDIT && page in listOf(VIDEO_FEED, TAPPED_VIDEO, MESSAGE_VIDEO) -> listOf(REDDIT_VIDEOS)
                        app == SocialApp.PINTEREST && page == HOME -> listOf(PINTEREST_HOME)
                        app == SocialApp.THREADS && page in listOf(HOME, LINKED_POST) -> listOf(THREADS_HOME)
                        else -> emptyList()
                    }
                    add(Fixture("$app $page $variant", OtherAppScreens.build(app, page, variant), expected.sorted()))
                }
            }
        }
    }
}
