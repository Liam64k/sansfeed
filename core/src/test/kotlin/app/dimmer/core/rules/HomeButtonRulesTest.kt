package app.dimmer.core.rules

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.engine.Decision
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/** The way out of a blocked page, and the guard on the button that opens it. */
class HomeButtonRulesTest {
    private val snapchat = "com.snapchat.android"
    private val facebookTab = "android.app.ActionBar\$Tab"

    private fun box(i: Int) = Bounds(i * 216, 2211, i * 216 + 216, 2337)
    private fun ScreenSnapshot.homeFrom(section: Section) =
        detectAll().single { it.section == section }.also { assertEquals(Escape.GO_BACK, it.escape) }.tap
    private fun ScreenSnapshot.decide(vararg blocked: Section) =
        DefaultDecisionEngine().decide(EngineInput(blocked.first().app, AppSettings(blocked.associateWith { SectionMode.BLOCK }), detectAll()))

    /** The page is left with Home while [button] is guarded, or blank when it is hidden as well. */
    private fun assertLeaves(screen: ScreenSnapshot, page: Section, button: Section, home: TapTarget, at: Bounds) {
        for ((style, blocked) in listOf(CoverStyle.GUARD to arrayOf(page), CoverStyle.BLANK to arrayOf(page, button))) {
            val decision = screen.decide(*blocked)
            assertEquals(home, (decision.action as Action.Leave).home)
            assertEquals(listOf(CoverArea(button, at, style)), decision.buttons)
        }
    }

    private fun instagram(on: String, vararg page: ScreenNode) = screen(INSTAGRAM, *page, node("tab_bar", row(2211, 2337),
        *listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab").mapIndexed { i, id ->
            node(id, box(i), node("tab_icon", box(i), selected = id == on), clickable = true)
        }.toTypedArray()))

    @Test fun `Instagram`() {
        val home = TapTarget("feed_tab", FRAME, box(0))
        val pager = node("clips_viewer_view_pager", row(132, 2211))
        for (page in listOf(arrayOf(pager), emptyArray()))
            assertLeaves(instagram("clips_tab", *page), Section.INSTAGRAM_REELS, Section.INSTAGRAM_REELS_BUTTON, home, box(1))
        val opened = arrayOf(pager, node("suggested_title", row(150, 210)))
        assertEquals(home, instagram("search_tab", *opened).homeFrom(Section.INSTAGRAM_REELS))
        assertEquals("Home is open under it", null, instagram("feed_tab", *opened).homeFrom(Section.INSTAGRAM_REELS))
        assertEquals("no tabs", null, screen(INSTAGRAM, *opened).homeFrom(Section.INSTAGRAM_REELS))
        val inbox = instagram("direct_tab", node("direct_inbox_action_bar", row(132, 279)))
        assertEquals(Decision(Action.None, listOf(CoverArea(Section.INSTAGRAM_REELS_BUTTON, box(1), CoverStyle.GUARD))), inbox.decide(Section.INSTAGRAM_REELS))
    }

    @Test fun `a button under the page is no way out`() {
        val story = node("reel_viewer_root", PHONE, node("reel_viewer_media_container", PHONE), node("reel_viewer_header_container", row(0, 200)))
        assertEquals(null, instagram("search_tab", story).homeFrom(Section.INSTAGRAM_STORIES))
        val public = node("opera_viewer", PHONE, node("context_chrome_header/chrome_subscribe_button", Bounds(743, 120, 900, 200)))
        assertEquals(null, screen(snapchat, snapTabs, public).homeFrom(Section.SNAPCHAT_DISCOVER))
    }

    @Test fun `hidden, off screen, huge or dead buttons are no way out`() {
        val page = instagram("clips_tab")
        fun with(change: (ScreenNode) -> ScreenNode) =
            page.copy(root = page.root.edit { if (it.viewId == "feed_tab") change(it) else it }).homeFrom(Section.INSTAGRAM_REELS)
        assertEquals(box(0), with { it }?.bounds)
        assertEquals(null, with { it.copy(visible = false) })
        assertEquals(null, with { it.copy(bounds = Bounds(-300, 2211, -84, 2337)) })
        assertEquals(null, with { it.copy(clickable = false) })
        assertEquals(null, with { it.copy(bounds = row(1900, 2337)) })
    }

    private fun youtube(on: Int, vararg page: ScreenNode) = screen(YOUTUBE, *page, node("toolbar_container", row(0, 232)),
        node("pivot_bar", row(2211, 2337), node(null, row(2211, 2337), *listOf("Home", "Shorts", "Create", "Subscriptions", "You").mapIndexed { i, name ->
            node(null, box(i), type = BUTTON, label = name, selected = i == on, clickable = true)
        }.toTypedArray(), type = LINEAR)))

    @Test fun `YouTube`() {
        val home = TapTarget(null, BUTTON, box(0), label = "Home")
        val player = node("reel_recycler", row(97, 2211))
        for (page in listOf(arrayOf(player), emptyArray()))
            assertLeaves(youtube(1, *page), Section.YOUTUBE_SHORTS, Section.YOUTUBE_SHORTS_BUTTON, home, box(1))
        assertEquals("opened from Home", null, youtube(0, player).homeFrom(Section.YOUTUBE_SHORTS))
        assertNothing("another tab", youtube(3))
    }

    private val snapTabs = node(null, row(2211, 2337), *listOf("map", "chat", "camera", "community", "spotlight").mapIndexed { i, name ->
        node("ngs_${name}_icon_container", box(i), type = GROUP, clickable = true)
    }.toTypedArray())

    @Test fun `Snapchat`() {
        val chat = TapTarget("ngs_chat_icon_container", GROUP, box(1))
        assertLeaves(screen(snapchat, node("spotlight_container", PHONE), snapTabs), Section.SNAPCHAT_SPOTLIGHT, Section.SNAPCHAT_SPOTLIGHT_BUTTON, chat, box(4))
        assertLeaves(screen(snapchat, node("mapview", row(0, 2211)), snapTabs), Section.SNAPCHAT_MAP, Section.SNAPCHAT_MAP_BUTTON, chat, box(0))
        val inChat = screen(snapchat, node("chat_message_list", row(200, 2200)), snapTabs).decide(Section.SNAPCHAT_MAP, Section.SNAPCHAT_SPOTLIGHT)
        assertEquals(setOf(box(0), box(4)), inChat.buttons.map { it.region }.toSet())
        assertEquals(setOf(CoverStyle.GUARD), inChat.buttons.map { it.style }.toSet())
    }

    private fun facebook(on: Int, top: Int, vararg names: String) = screen(FACEBOOK, node(null, row(80, 201)), *names.mapIndexed { i, name ->
        node("(name removed)", Bounds(i * 180, top, i * 180 + 180, top + 121), type = facebookTab, label = "$name, tab ${i + 1} of 6", selected = i == on, clickable = i != on)
    }.toTypedArray())

    @Test fun `Facebook`() {
        for (top in listOf(201, 2216)) {
            val home = TapTarget("(name removed)", facebookTab, Bounds(0, top, 180, top + 121), label = "Home, tab 1 of 6")
            assertLeaves(facebook(2, top, "Home", "Friends", "Reels", "Marketplace", "Notifications", "Menu"),
                Section.FACEBOOK_REELS, Section.FACEBOOK_REELS_BUTTON, home, Bounds(360, top, 540, top + 121))
            assertEquals(home, facebook(3, top, "Home", "Friends", "Reels", "Marketplace", "Notifications", "Menu").homeFrom(Section.FACEBOOK_MARKETPLACE))
            assertEquals("Reels is the first tab and open", null, facebook(0, top, "Reels", "Home", "Friends", "Marketplace").homeFrom(Section.FACEBOOK_REELS))
            assertEquals("Reels is the first tab", null, facebook(3, top, "Reels", "Home", "Friends", "Marketplace").homeFrom(Section.FACEBOOK_MARKETPLACE))
        }
    }

    @Test fun `Reddit`() {
        val pager = node("fbp_vertical_pager", PHONE, node("fbp_video", row(110, 2100)))
        fun page(on: Int) = screen("com.reddit.frontpage", pager, node("bottom_nav", row(2211, 2337), *Array(4) {
            node("bottom_nav_button", box(it), node("bottom_nav_button_label", box(it)), type = VIEW, selected = it == on, clickable = it != on)
        }))
        assertEquals(TapTarget("bottom_nav_button", VIEW, box(0)), page(2).homeFrom(Section.REDDIT_VIDEOS))
        assertEquals("opened from Home", null, page(0).homeFrom(Section.REDDIT_VIDEOS))
    }
}
