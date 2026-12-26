package app.dimmer.core.rules.review

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review of version 3. Unless it says "assumption", the shape and the bounds are
 * those of a public capture, named above the test, without its content.
 */
class Version3PagesTest {
    private val x = "com.twitter.android"
    private val snapchat = "com.snapchat.android"
    private val facebookTab = "android.app.ActionBar\$Tab"

    private fun page(app: String, window: Bounds, vararg nodes: ScreenNode) =
        ScreenSnapshot(app, window = window, root = node(null, window, *nodes))

    private fun ScreenSnapshot.region(section: Section): Bounds? = detectAll().singleOrNull { it.section == section }?.region

    // screenlimit, youtube/home.xml, December 2026: an unnamed button for Explore comes before Home in the row of tabs.
    private fun youtubeHome(iconFirst: Boolean): ScreenSnapshot {
        val window = Bounds(0, 0, 1440, 3120)
        val tabs = listOf(175 to 382, 382 to 563, 563 to 771).mapIndexed { i, (left, right) ->
            node("tabs_bar_text_tab_view", Bounds(left, 313, right, 481), type = BUTTON, selected = i == 0, clickable = true, label = if (i == 0) "Home" else null)
        }
        val icon = node("image", Bounds(7, 313, 175, 481), type = BUTTON, clickable = true)
        return page(YOUTUBE, window,
            node("toolbar_container", Bounds(0, 0, 1440, 313), node("youtube_logo", Bounds(0, 145, 427, 313))),
            node("home_tabs_bar", Bounds(0, 313, 1440, 481), node(null, Bounds(0, 313, 1440, 481), *(if (iconFirst) listOf(icon) + tabs else tabs).toTypedArray(), type = LINEAR)),
            node("results", Bounds(0, 481, 1440, 2868), type = RECYCLER, scrollable = true),
            node("pivot_bar", Bounds(0, 2868, 1440, 3036), node(null, Bounds(0, 2868, 1440, 3036), *Array(4) {
                node(null, Bounds(it * 360, 2868, it * 360 + 360, 3036), type = BUTTON, selected = it == 0, clickable = true)
            }, type = LINEAR)))
    }

    @Test fun `YouTube's Home feed is found when an icon comes before its tabs`() {
        assertEquals("without the icon", Bounds(0, 481, 1440, 2868), youtubeHome(iconFirst = false).region(Section.YOUTUBE_HOME))
        assertEquals("with the icon", Bounds(0, 481, 1440, 2868), youtubeHome(iconFirst = true).region(Section.YOUTUBE_HOME))
    }

    private fun tabBar(on: String?, vararg ids: String = arrayOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")) =
        node("tab_bar", row(2142, 2274), *ids.mapIndexed { i, id ->
            node(id, Bounds(i * 216, 2142, i * 216 + 216, 2274), selected = id == on, clickable = true)
        }.toTypedArray())

    private val stickyList = node("sticky_header_list", row(136, 2142), node("list", row(136, 2142), type = RECYCLER, scrollable = true))

    // envoy, 22-home-clean.xml: Home with action_bar_container and without main_feed_action_bar.
    @Test fun `Instagram's other top bar stays usable`() {
        val home = page(INSTAGRAM, Bounds(0, 0, 1080, 2340), stickyList,
            node("action_bar_container", row(136, 290), node("action_bar", row(136, 290),
                node("action_bar_left_button", Bounds(0, 136, 99, 290), type = BUTTON, clickable = true),
                node("title_logo_chevron_container", Bounds(369, 172, 689, 263), type = LINEAR),
                node("news_tab", Bounds(926, 136, 1058, 290), type = BUTTON, clickable = true))),
            tabBar("feed_tab"))
        assertEquals(row(290, 2142), home.region(Section.INSTAGRAM_FEED))
    }

    // Hush, explore_with_home_tab_selected.json. In explore_loading_no_search_box.json the bar has no buttons at all.
    @Test fun `Explore is found while the Home button still counts as selected`() {
        val explore = page(INSTAGRAM, Bounds(0, 0, 1080, 2412),
            node("recycler_view", row(114, 2142), node("grid_card_layout_container", Bounds(0, 283, 356, 759)), type = RECYCLER, scrollable = true),
            node("explore_action_bar", row(114, 282), node("action_bar_search_edit_text", Bounds(36, 114, 936, 220), type = BUTTON)),
            tabBar("feed_tab"))
        assertEquals(row(282, 2142), explore.region(Section.INSTAGRAM_EXPLORE))
    }

    // Assumption, from FeurStagram's and Curbox's notes. No capture.
    @Test fun `Instagram's Home with another first button is still Home`() {
        val home = page(INSTAGRAM, Bounds(0, 0, 1080, 2340), stickyList, node("main_feed_action_bar", row(136, 290)),
            tabBar("feed_switcher", "feed_switcher", "clips_tab", "direct_tab", "search_tab", "profile_tab"))
        assertEquals(row(290, 2142), home.region(Section.INSTAGRAM_FEED))
    }

    // Assumption, from HushGram's and FeurStagram's notes: on some accounts Following opens on Home itself. Its name was only ever seen
    // as text, which isn't read, so this holds only where it is an accessibility label.
    @Test fun `someone's Following feed stays visible in the languages known`() {
        for (name in listOf("Following", "Siguiendo", "Gefolgt", "Seguindo")) {
            val following = page(INSTAGRAM, Bounds(0, 0, 1080, 2340), stickyList,
                node("main_feed_action_bar", row(136, 290), node("title_text", Bounds(136, 146, 700, 262), label = name)), tabBar("feed_tab"))
            assertEquals(name, null, following.region(Section.INSTAGRAM_SUGGESTED))
        }
    }

    // SingleD, fb_reels_after_swipe.txt, 587: after one swipe the seek bar is gone. The column of buttons (948,1489,1080,2239) is still in the page.
    // The review had the page without that column, and nothing then tells a video from a full-page photo.
    @Test fun `Facebook Reels are found after a swipe, also when their tab has another name`() {
        val column = node(null, Bounds(948, 1489, 1080, 2239), *Array(5) {
            node(null, Bounds(948, 1489 + it * 150, 1080, 1639 + it * 150), node(null, Bounds(948, 1489 + it * 150, 1080, 1639 + it * 150), type = BUTTON, clickable = true), type = GROUP)
        }, type = GROUP)
        fun reels(tab: String, seekBar: Boolean, buttons: Boolean = true, on: Int = 1) = screen(FACEBOOK,
            node(null, row(214, 2270), node(null, row(214, 2270), node(null, row(214, 2270), *(if (buttons) arrayOf(column) else emptyArray()), type = BUTTON, clickable = true)), type = RECYCLER, scrollable = true),
            node(null, row(91, 212), *Array(6) { i ->
                node(null, Bounds(i * 180, 91, i * 180 + 180, 212), type = facebookTab, selected = i == on, clickable = i != on, label = if (i == 1) tab else "x")
            }, type = LINEAR),
            *listOfNotNull(node(null, row(2205, 2270), type = "android.widget.SeekBar").takeIf { seekBar }).toTypedArray())
        assertEquals("English", listOf(Section.FACEBOOK_REELS), reels("Reels, tab 2 of 6", seekBar = false).sections())
        assertEquals("first video", listOf(Section.FACEBOOK_REELS), reels("Thước phim, tab 2/6", seekBar = true).sections())
        assertEquals("after a swipe", listOf(Section.FACEBOOK_REELS), reels("Thước phim, tab 2/6", seekBar = false).sections())
        assertEquals("a full-page photo", emptyList<Section>(), reels("Thước phim, tab 2/6", seekBar = false, buttons = false).sections())
        assertEquals("a video on Home", emptyList<Section>(), reels("Thước phim, tab 2/6", seekBar = false, on = 0).sections())
    }

    // Assumption: Android mirrors the row in Arabic, Hebrew and Persian, so the first tab is the rightmost.
    @Test fun `Facebook's Home feed is found from right to left`() {
        fun home(mirrored: Boolean) = screen(FACEBOOK,
            node("list", row(91, 2270), type = RECYCLER, scrollable = true),
            node(null, row(212, 333), *Array(6) { i ->
                val left = (if (mirrored) 5 - i else i) * 180
                node(null, Bounds(left, 212, left + 180, 333), type = facebookTab, selected = i == 0, clickable = i != 0, label = "x")
            }, type = LINEAR))
        assertEquals(listOf(Section.FACEBOOK_FEED), home(mirrored = false).sections())
        assertEquals(listOf(Section.FACEBOOK_FEED), home(mirrored = true).sections())
    }

    // TimeHUD timeline.xml and tolerance feed.xml: scrolled, the top bar, the tabs and the bottom bar are not in the tree.
    // The blank takes the scrolling that would bring them back. The review asked for a smaller region or something to press, but nothing
    // on such a page says where the bars will be. So it is marked, and whoever covers it scrolls back first.
    @Test fun `an X feed that was already scrolled is marked as having no way out`() {
        val scrolled = page(x, Bounds(0, 0, 1080, 2340), node("MainLanding", Bounds(0, 0, 1080, 2340),
            node("scaffold_home_tabbed", Bounds(0, 0, 1080, 2340), node(null, Bounds(0, 0, 1080, 2340), type = VIEW, scrollable = true), type = VIEW), type = VIEW))
        val found = scrolled.detectAll().single { it.section == Section.X_HOME }
        assertTrue(found.barsHidden)
        val bar = node("home_navigation_bar_title", row(100, 260))
        val shown = scrolled.copy(root = scrolled.root.copy(children = scrolled.root.children + bar)).detectAll().single { it.section == Section.X_HOME }
        assertEquals("with a bar", false, shown.barsHidden)
    }

    // Veil, home-no-ad.json, 14 November 2026: the same on Reddit, below the status bar.
    @Test fun `a Reddit feed that was already scrolled is marked as having no way out`() {
        val page = Bounds(0, 160, 1440, 3168)
        val scrolled = page("com.reddit.frontpage", Bounds(0, 0, 1440, 3168),
            node("home_screen_surface", page, node("feed_lazy_column", page, type = VIEW, scrollable = true), type = VIEW))
        val found = scrolled.detectAll().single { it.section == Section.REDDIT_HOME }
        assertTrue(found.barsHidden)
    }

    // The bar stays in the tree, not marked as hidden, under an open story: terminal-launcher, 14.31.
    // Assumption: the same under a conversation, whose text field is then in its place.
    @Test fun `nothing guards the text field of a Snapchat conversation`() {
        val bar = row(2114, 2272)
        val chat = screen(snapchat,
            node(null, bar, *listOf("map", "chat", "camera", "community", "spotlight").mapIndexed { i, name ->
                node("ngs_${name}_icon_container", Bounds(i * 216, 2114, i * 216 + 216, 2272), type = GROUP, clickable = true)
            }.toTypedArray()),
            node("chat_message_list", row(200, 2100), type = RECYCLER, scrollable = true),
            node("chat_input_text_field", bar, type = EDIT_TEXT))
        assertEquals(emptyList<Any>(), chat.detectAll())
    }

    // Kobiton benchmark, 1d38afd0, October 2026: the bar is as wide as the screen, its buttons are not, and pins show beside them.
    // The review asked for the sides to be covered. A section has one region and the sides need more, so they stay visible: a known gap.
    // What matters is that the buttons are free.
    @Test fun `Pinterest's floating buttons stay free, and pins show beside them`() {
        val home = page("com.pinterest", PHONE,
            node("home_feed_view_pager", row(254, 2274), node("home_feed_container", row(380, 2274))),
            node("home_feed_greeting_header_view", row(128, 254)),
            node("bottom_nav_bar", row(2075, 2274), node(null, Bounds(282, 2075, 797, 2232),
                node("bottom_nav_home_icon", Bounds(282, 2075, 439, 2232), selected = true, clickable = true),
                node("menu_search", Bounds(461, 2075, 618, 2232), clickable = true),
                node("profile_menu_view", Bounds(640, 2075, 797, 2232), clickable = true)), type = LINEAR))
        val blank = DefaultDecisionEngine().decide(EngineInput(SocialApp.PINTEREST, AppSettings(mapOf(Section.PINTEREST_HOME to SectionMode.BLOCK)), home.detectAll()))
            .let { (it.action as Action.Cover).areas }.map { it.region }
        fun covered(x: Int) = blank.any { x in it.left until it.right && 2150 in it.top until it.bottom }
        assertEquals("left, on Home, right", listOf(false, false, false), listOf(100, 360, 1000).map(::covered))
        assertEquals(2075, blank.single().bottom)
    }

    private fun tikTok(video: ScreenNode, tabs: Boolean) = screen(TIKTOK, node("onj", PHONE, video,
        *listOfNotNull(node(null, Bounds(159, 132, 922, 284), node(null, Bounds(159, 132, 922, 284),
            node(null, Bounds(468, 132, 590, 284), clickable = true), node(null, Bounds(760, 132, 922, 284), selected = true, clickable = true), type = LINEAR),
            type = "android.widget.HorizontalScrollView", scrollable = true).takeIf { tabs }).toTypedArray(),
        node(null, row(2208, 2337), *Array(5) { node(null, Bounds(it * 216, 2208, it * 216 + 216, 2337), selected = it == 0, clickable = true) }, type = LINEAR),
        type = "android.widget.TabHost"))

    // taktik-bot, tt4314_fr_feed_people_card and tt4703_fr_draft_banner_for_you: Home is selected, the row of tabs at the top is not in the tree.
    @Test fun `TikTok's feed is emptied while its row of tabs is away`() {
        val video = node("view_pager_layout_wrapper", row(0, 2208), node("view_rootview", row(0, 2208)))
        assertEquals("with the row", row(284, 2208), tikTok(video, tabs = true).region(Section.TIKTOK_FEED))
        assertEquals("without it", 2208, tikTok(video, tabs = false).region(Section.TIKTOK_FEED)?.bottom)
    }

    // taktik-bot, tt4314_fr_for_you_stories_card: someone's story as a card in For You has neither of the two ids. 47.0.3 does have one.
    @Test fun `a story among TikTok's videos is emptied as well`() {
        val card = node("zpg", row(0, 2208), node("player_view", row(0, 2208)), type = "androidx.viewpager.widget.ViewPager", scrollable = true)
        assertEquals(row(284, 2208), tikTok(card, tabs = true).region(Section.TIKTOK_FEED))
    }

    // Assumption: a profile with Posts, About, Reels, Photos below its name, Reels chosen. No capture.
    @Test fun `the Reels part of someone's Facebook profile is not the Reels tab`() {
        val profile = screen(FACEBOOK, node(null, row(91, 2270),
            node(null, row(600, 720), *listOf("Posts", "About", "Reels").mapIndexed { i, name ->
                node(null, Bounds(i * 200, 600, i * 200 + 200, 720), type = VIEW, selected = name == "Reels", clickable = true, label = name)
            }.toTypedArray(), type = "android.widget.HorizontalScrollView", scrollable = true), type = RECYCLER, scrollable = true))
        assertEquals(emptyList<Any>(), profile.detectAll())
    }
}
