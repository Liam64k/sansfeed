package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapStep
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hidden buttons, and what is pressed to get to the feed of people you follow. */
class ButtonAndTapRulesTest {
    private val snapchat = "com.snapchat.android"
    private val tab = Bounds(216, 2211, 432, 2337)

    private fun ScreenSnapshot.regionOf(section: Section) = detectAll().singleOrNull { it.section == section }?.region
    private fun ScreenSnapshot.tapFor(section: Section) = detectAll().single { it.section == section }.also { assertEquals(Escape.TAP, it.escape) }.tap

    @Test fun `the reels button is hidden wherever Instagram's bar is`() {
        val bar = node("tab_bar", row(2211, 2337), node("feed_tab", Bounds(0, 2211, 216, 2337)), node("clips_tab", tab))
        for (page in listOf("direct_inbox_action_bar", "profile_header_container", "list"))
            assertEquals(page, tab, screen(INSTAGRAM, node(page, row(100, 300)), bar).regionOf(Section.INSTAGRAM_REELS_BUTTON))
        val covered = listOf(node("bottom_sheet_container", row(794, 2337)), node("reel_viewer_root", PHONE))
        for (over in covered) assertEquals(over.viewId, null, screen(INSTAGRAM, bar, over).regionOf(Section.INSTAGRAM_REELS_BUTTON))
        assertEquals("the bar is gone", null, screen(INSTAGRAM, bar.edit { it.copy(visible = false) }).regionOf(Section.INSTAGRAM_REELS_BUTTON))
    }

    @Test fun `Snapchat's buttons`() {
        val map = Bounds(0, 2211, 216, 2337)
        val bar = node(null, row(2211, 2337), node("ngs_map_icon_container", map), node("ngs_spotlight_icon_container", tab))
        val chat = screen(snapchat, bar)
        assertEquals(tab, chat.regionOf(Section.SNAPCHAT_SPOTLIGHT_BUTTON))
        assertEquals(map, chat.regionOf(Section.SNAPCHAT_MAP_BUTTON))
        // They stay in the tree under an open story.
        assertEquals(emptyList<Section>(), screen(snapchat, bar, node("opera_viewer", PHONE)).detectAll().map { it.section })
    }

    @Test fun `Facebook's reels button is found by name in any place`() {
        fun tabs(name: String, at: Int, type: String, count: Int = 6) = Array(count) {
            node(null, Bounds(it * 180, 201, it * 180 + 180, 322), type = type, label = if (it == at) name else "x")
        }
        for (type in listOf(VIEW, "android.app.ActionBar\$Tab")) for (at in 0..5) {
            val name = if (at % 2 == 0) "Reels, tab ${at + 1} of 6" else "Reels, onglet ${at + 1} sur 6"
            assertEquals(Bounds(at * 180, 201, at * 180 + 180, 322), screen(FACEBOOK, node(null, row(201, 322), *tabs(name, at, type))).regionOf(Section.FACEBOOK_REELS_BUTTON))
        }
        val post = node(null, row(900, 1100), type = VIEW, label = "Reels")
        assertEquals("a shelf in the feed", null, screen(FACEBOOK, post).regionOf(Section.FACEBOOK_REELS_BUTTON))

        val parts = node(null, row(201, 322), *tabs("Reels", 2, VIEW))
        val list = node(null, row(80, 2276), parts, type = RECYCLER, scrollable = true)
        assertEquals("part of a profile", null, screen(FACEBOOK, list).regionOf(Section.FACEBOOK_REELS_BUTTON))
        assertEquals("parts that scroll sideways", null, screen(FACEBOOK, parts.copy(scrollable = true, children = listOf(parts))).regionOf(Section.FACEBOOK_REELS_BUTTON))
        assertEquals("too few", null, screen(FACEBOOK, node(null, row(201, 322), *tabs("Reels", 2, VIEW, count = 3))).regionOf(Section.FACEBOOK_REELS_BUTTON))
    }

    @Test fun `a button is hidden whole when only its name or icon is recognised`() {
        val name = Bounds(270, 2290, 378, 2320)
        fun youtube(tabTakesPress: Boolean, barTakesPress: Boolean = false) = screen(YOUTUBE, node("pivot_bar", row(2211, 2337),
            node(null, row(2211, 2337), node(null, tab, node(null, name, label = "Shorts"), type = BUTTON, clickable = tabTakesPress), type = LINEAR),
            clickable = barTakesPress)).regionOf(Section.YOUTUBE_SHORTS_BUTTON)
        assertEquals(tab, youtube(tabTakesPress = true))
        assertEquals("the nearest one", tab, youtube(tabTakesPress = true, barTakesPress = true))
        assertEquals("never the whole bar", name, youtube(tabTakesPress = false, barTakesPress = true))
        assertEquals("nothing takes the press", name, youtube(tabTakesPress = false))

        val icon = Bounds(292, 2242, 355, 2305)
        val instagram = node(null, tab, node("clips_tab", icon), clickable = true)
        assertEquals(tab, screen(INSTAGRAM, instagram).regionOf(Section.INSTAGRAM_REELS_BUTTON))
        val named = Array(6) { node(null, Bounds(it * 180, 2230, it * 180 + 180, 2320), type = VIEW, label = if (it == 1) "Reels, tab 2 of 6" else "x") }
        assertEquals("a page around it", named[1].bounds, screen(FACEBOOK, node(null, PHONE, *named, clickable = true)).regionOf(Section.FACEBOOK_REELS_BUTTON))
    }

    // Instagram: a menu, and Following in it.

    private fun home(vararg title: ScreenNode) = screen(
        INSTAGRAM,
        node("sticky_header_list", row(132, 2211), node("list", row(132, 2211), scrollable = true)),
        node("main_feed_action_bar", row(132, 279), *title),
        node("tab_bar", row(2211, 2337), node("feed_tab", Bounds(0, 2211, 216, 2337), selected = true)),
    )

    @Test fun `Instagram's title opens the menu`() {
        val area = Bounds(300, 132, 780, 279)
        val named = node("action_bar_title_view", area, node("title_logo_chevron_container", area, node("title_logo", area)), clickable = true)
        assertEquals(TapTarget("action_bar_title_view", FRAME, area, TapStep.OPENS_MENU), home(named).tapFor(Section.INSTAGRAM_SUGGESTED))
        // One capture has a button without a name around it, which can't be told from another one.
        val nameless = node(null, area, node("title_logo_chevron_container", area), type = BUTTON, clickable = true)
        assertEquals(null, home(nameless).tapFor(Section.INSTAGRAM_SUGGESTED))
    }

    private fun feedMenu(vararg names: String?, window: Bounds = PHONE) = names.mapIndexed { i, name ->
        node("context_menu_item", Bounds(40, 280 + i * 154, 521, 434 + i * 154), type = BUTTON, label = name, clickable = true)
    }.toTypedArray().let { rows ->
        val list = node("context_menu_options_list", Bounds(40, 280, 521, 280 + rows.size * 154), *rows, type = RECYCLER)
        ScreenSnapshot(INSTAGRAM, null, window, root = node(null, window, list))
    }

    @Test fun `the row in the menu is found by its name, wherever it is`() {
        for (names in listOf(listOf("Following", "Favorites"), listOf("For you", "Following", "Favorites"), listOf("Für dich", "Gefolgt", "Favoriten"), listOf("Favorieten", "Volgend"))) {
            val tap = checkNotNull(feedMenu(*names.toTypedArray()).tapFor(Section.INSTAGRAM_SUGGESTED))
            assertEquals(TapStep.IN_MENU, tap.step)
            assertTrue("$names: ${tap.label}", tap.label in setOf("Following", "Gefolgt", "Volgend"))
        }
        // Its name as text only.
        val rows = Array(2) { i -> node("context_menu_item", Bounds(40, 280 + i * 154, 521, 434 + i * 154),
            node("context_menu_item_label", Bounds(200, 300 + i * 154, 400, 400 + i * 154), label = listOf("Favorites", "Following")[i]), type = BUTTON, clickable = true) }
        val menu = screen(INSTAGRAM, node("context_menu_options_list", Bounds(40, 280, 521, 588), *rows, type = RECYCLER))
        assertEquals(rows[1].bounds, menu.tapFor(Section.INSTAGRAM_SUGGESTED)?.bounds)
    }

    @Test fun `a row with a name that isn't known is never pressed`() {
        for (names in listOf(listOf(null, null), listOf("Obserwowani", "Ulubione"), listOf("Delete", "Archive", "Following account"))) {
            assertEquals("$names", null, feedMenu(*names.toTypedArray()).tapFor(Section.INSTAGRAM_SUGGESTED))
            assertEquals("Still known as a menu", listOf(Section.INSTAGRAM_SUGGESTED), feedMenu(*names.toTypedArray()).sections())
        }
    }

    @Test fun `without its title Instagram's Home can be either feed`() {
        val scrolled = screen(INSTAGRAM,
            node("sticky_header_list", row(132, 2211), node("list", row(132, 2211), scrollable = true)),
            node("tab_bar", row(2211, 2337), node("feed_tab", Bounds(0, 2211, 216, 2337), selected = true)))
        fun found(page: ScreenSnapshot) = page.detect().singleOrNull { it.section == Section.INSTAGRAM_SUGGESTED }
        assertEquals(Escape.COVER, found(scrolled)?.escape)
        assertEquals(row(132, 2211), found(scrolled)?.region)
        assertEquals(Escape.COVER, found(home())?.escape)
        val title = Bounds(300, 132, 780, 279)
        for (name in listOf("For you", "Pour vous", null)) {
            val shown = found(home(node("action_bar_title_view", title, node("title_text", title, label = name), clickable = true)))
            assertEquals("$name", Escape.TAP, shown?.escape)
        }
        for (name in listOf("Following", "Favorites")) assertEquals(name, null, found(home(node("action_bar_title_view", title, node("title_text", title, label = name), clickable = true))))
    }

    @Test fun `Instagram's Home is never taken for the followed feed without its name`() {
        val title = Bounds(300, 132, 780, 279)
        fun page(name: String?, scrollable: Boolean, tabs: Boolean) = screen(INSTAGRAM,
            node("sticky_header_list", row(132, 2211), node("list", row(132, 2211), scrollable = scrollable)),
            node("main_feed_action_bar", row(132, 279), node("action_bar_title_view", title, node("title_text", title, label = name), clickable = true)),
            *if (tabs) arrayOf(node("tab_bar", row(2211, 2337), node("feed_tab", Bounds(0, 2211, 216, 2337), selected = true))) else emptyArray())
        for ((scrollable, tabs) in listOf(false to true, true to false, false to false)) {
            for (name in listOf(null, "For you")) {
                val found = page(name, scrollable, tabs).detect().associateBy { it.section }
                assertEquals("$name, scrollable $scrollable, tabs $tabs", Escape.COVER, found[Section.INSTAGRAM_SUGGESTED]?.escape)
                assertEquals(found.getValue(Section.INSTAGRAM_FEED).region, found[Section.INSTAGRAM_SUGGESTED]?.region)
            }
            assertEquals(listOf(Section.INSTAGRAM_FEED), page("Following", scrollable, tabs).detect().map { it.section })
        }
    }

    @Test fun `the stories row stays above an empty suggested feed`() {
        val title = Bounds(300, 132, 780, 279)
        for (named in listOf(true, false)) {
            val page = screen(INSTAGRAM,
                node("sticky_header_list", row(132, 2211), node("list", row(132, 2211), node("reels_tray_container", row(279, 624)), scrollable = true)),
                node("main_feed_action_bar", row(132, 279), *if (named) arrayOf(node("action_bar_title_view", title, clickable = true)) else emptyArray()),
                node("tab_bar", row(2211, 2337), node("feed_tab", Bounds(0, 2211, 216, 2337), selected = true)))
            val found = page.detect().associateBy { it.section }
            val suggested = found.getValue(Section.INSTAGRAM_SUGGESTED)
            assertEquals(row(624, 2211), suggested.region)
            assertEquals(row(279, 2211), suggested.whole)
            assertEquals(found[Section.INSTAGRAM_FEED]?.region, suggested.region)
        }
    }

    // TikTok

    private fun forYou(vararg names: String) = screen(TIKTOK, node(null, PHONE,
        node("view_pager_layout_wrapper", row(0, 2208)),
        node(null, Bounds(147, 132, 933, 284), node(null, Bounds(147, 132, 933, 284), *names.mapIndexed { i, name ->
            val box = Bounds(147 + i * 190, 132, 337 + i * 190, 284)
            node(null, box, node(null, box, label = name), type = "X.${i}", selected = i == names.lastIndex, clickable = true)
        }.toTypedArray(), type = LINEAR), type = "android.widget.HorizontalScrollView"),
        node(null, row(2208, 2337), *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337), selected = it == 0) }, type = LINEAR),
        type = "android.widget.TabHost",
    ))

    @Test fun `TikTok's Following tab is found by name, wherever it is in the row`() {
        fun box(i: Int) = Bounds(147 + i * 190, 132, 337 + i * 190, 284)
        assertEquals(TapTarget(null, "X.0", box(0), label = "Following"), forYou("Following", "For You").tapFor(Section.TIKTOK_SUGGESTED))
        assertEquals(TapTarget(null, "X.1", box(1), label = "Suivis"), forYou("Communauté", "Suivis", "Boutique", "Pour toi").tapFor(Section.TIKTOK_SUGGESTED))
    }

    @Test fun `in another language For You is covered and its tabs stay usable`() {
        val found = assertFinds(Section.TIKTOK_SUGGESTED, forYou("Følger", "For deg"), "Følger")
        assertEquals(null, found.tap)
    }

    // The others

    @Test fun `YouTube's Shorts button and Subscriptions`() {
        val names = listOf("Home", "Shorts", "Create", "Subscriptions", "You")
        fun box(i: Int) = Bounds(i * 216, 2211, i * 216 + 216, 2337)
        val pivot = node("pivot_bar", row(2211, 2337), node(null, row(2211, 2337), *names.mapIndexed { i, name ->
            node(null, box(i), type = BUTTON, label = name, selected = i == 0, clickable = true)
        }.toTypedArray(), type = LINEAR))
        val top = node("toolbar_container", row(0, 232), node("youtube_logo", Bounds(0, 97, 363, 232)))
        val home = screen(YOUTUBE, node("results", row(367, 2400), scrollable = true), top, pivot)
        assertEquals(box(1), home.regionOf(Section.YOUTUBE_SHORTS_BUTTON))
        assertEquals(TapTarget(null, BUTTON, box(3), label = "Subscriptions"), home.tapFor(Section.YOUTUBE_SUGGESTED))
        val subs = node("tabs_bar_text_tab_view", Bounds(200, 232, 400, 367), type = BUTTON, label = "Subs", clickable = true)
        val newer = screen(YOUTUBE, top, node("tabs_bar", row(232, 367), subs), home.root.edit { if (it.label == "Subscriptions") it.copy(label = "Other") else it })
        assertEquals(TapTarget("tabs_bar_text_tab_view", BUTTON, subs.bounds, label = "Subs"), newer.tapFor(Section.YOUTUBE_SUGGESTED))
    }

    private val x = "com.twitter.android"
    private fun xHome(on: Int, tabs: Int = 5) = screen(x, node("MainLanding", PHONE,
        node("scaffold_home_tabbed", PHONE, node(null, row(261, 396), *Array(3) {
            val box = Bounds(it * 290, 261, it * 290 + 290, 396)
            node(null, box, node(null, box, label = listOf("Für dich", "Folge ich", "Liste")[it]), type = VIEW, selected = it == on, clickable = it != on)
        }, scrollable = true)),
        node(null, row(2140, 2298), *Array(tabs) { node(null, Bounds(it * 216, 2140, it * 216 + 216, 2298), selected = it == 0) })))

    @Test fun `X's second tab and its Explore button`() {
        assertEquals(TapTarget(null, VIEW, Bounds(290, 261, 580, 396), label = "Folge ich"), xHome(0).tapFor(Section.X_FOR_YOU))
        assertEquals(emptyList<Section>(), xHome(1).detectAll().map { it.section } - listOf(Section.X_HOME, Section.X_EXPLORE_BUTTON))
        assertEquals(Bounds(216, 2140, 432, 2298), xHome(2).regionOf(Section.X_EXPLORE_BUTTON))
        assertEquals("with another number of buttons it could be any of them", null, xHome(0, tabs = 4).regionOf(Section.X_EXPLORE_BUTTON))
    }

    @Test fun `Reddit's Following tab`() {
        fun home(open: String?) = screen("com.reddit.frontpage",
            node("home_screen_surface", row(200, 2180), node("feed_lazy_column", row(200, 2180), scrollable = true)),
            node("home_tab_bar", row(60, 200), *listOf("home_tab_home", "home_tab_following").mapIndexed { i, id ->
                node(id, Bounds(i * 400, 60, i * 400 + 400, 200), type = VIEW, clickable = open != null && id != open)
            }.toTypedArray()))
        assertEquals(TapTarget("home_tab_following", VIEW, Bounds(400, 60, 800, 200)), home("home_tab_home").tapFor(Section.REDDIT_SUGGESTED))
        for (open in listOf("home_tab_following", null)) assertEquals("$open", listOf(Section.REDDIT_HOME), home(open).sections())
    }

    // Found in the review of version 2

    @Test fun `the row is found in a menu window hardly larger than it`() {
        val menu = feedMenu("Following", "Favorites", window = Bounds(40, 280, 521, 610))
        assertEquals(Bounds(40, 280, 521, 434), menu.tapFor(Section.INSTAGRAM_SUGGESTED)?.bounds)
    }

    @Test fun `YouTube's other tabs inside Home are left alone, wherever Subs is`() {
        fun home(open: String) = screen(YOUTUBE,
            node("results", row(367, 2200), scrollable = true),
            node("toolbar_container", row(0, 232), node("youtube_logo", Bounds(0, 97, 363, 232))),
            node("tabs_bar", row(232, 367), *listOf("Home", "Music", "Subs", "Live").mapIndexed { i, name ->
                node("tabs_bar_text_tab_view", Bounds(i * 200, 232, i * 200 + 200, 367), type = BUTTON, label = name, clickable = true, selected = name == open)
            }.toTypedArray()),
            node("pivot_bar", row(2211, 2337), node(null, row(2211, 2337), *Array(5) {
                node(null, Bounds(it * 216, 2211, it * 216 + 216, 2337), type = BUTTON, selected = it == 0, clickable = true)
            }, type = LINEAR)))
        assertEquals(listOf(Section.YOUTUBE_HOME, Section.YOUTUBE_SUGGESTED), home("Home").sections())
        for (tab in listOf("Music", "Subs", "Live")) assertEquals(tab, emptyList<Section>(), home(tab).sections())
    }

    @Test fun `pages known only by their window are covered whole when Back is no way out`() {
        val live = screen("com.zhiliaoapp.musically", node(null, PHONE), windowClass = "com.ss.android.ugc.aweme.live.LivePlayActivity")
        assertEquals(PHONE, live.regionOf(Section.TIKTOK_LIVE))
        val story = screen(FACEBOOK, node(null, row(80, 100), type = "android.widget.ProgressBar"), node(null, row(2200, 2337), type = EDIT_TEXT), windowClass = "com.facebook.stories.viewer.activity.StoryViewerActivity")
        assertEquals(PHONE, story.regionOf(Section.FACEBOOK_STORIES))
    }

    @Test fun `a small map on another page of Snapchat isn't the Map`() {
        assertEquals(listOf(Section.SNAPCHAT_MAP), screen(snapchat, node("mapview", row(0, 2200))).sections())
        assertEquals(emptyList<Section>(), screen(snapchat, node("mapview", row(900, 1300))).sections())
    }
}
