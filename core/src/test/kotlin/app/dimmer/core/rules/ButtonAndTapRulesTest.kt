package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapStep
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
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
        fun tab(name: String, at: Int, type: String) = node(null, Bounds(at * 180, 201, at * 180 + 180, 322), type = type, label = name)
        for (type in listOf(VIEW, "android.app.ActionBar\$Tab")) for (at in 0..5) {
            val name = if (at % 2 == 0) "Reels, tab ${at + 1} of 6" else "Reels, onglet ${at + 1} sur 6"
            assertEquals(Bounds(at * 180, 201, at * 180 + 180, 322), screen(FACEBOOK, tab(name, at, type)).regionOf(Section.FACEBOOK_REELS_BUTTON))
        }
        val post = node(null, row(900, 1100), type = VIEW, label = "Reels")
        assertEquals("a shelf in the feed", null, screen(FACEBOOK, post).regionOf(Section.FACEBOOK_REELS_BUTTON))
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
        assertEquals("the header is scrolled away", null, home().tapFor(Section.INSTAGRAM_SUGGESTED))
    }

    @Test fun `the first of two is Following`() {
        val items = Array(2) { node("context_menu_item", Bounds(40, 280 + it * 130, 600, 410 + it * 130), type = BUTTON, clickable = true) }
        val menu = screen(INSTAGRAM, node("context_menu_options_list", Bounds(40, 280, 600, 540), *items, type = RECYCLER))
        assertEquals(TapTarget("context_menu_item", BUTTON, items[0].bounds, TapStep.IN_MENU), menu.tapFor(Section.INSTAGRAM_SUGGESTED))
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
}
