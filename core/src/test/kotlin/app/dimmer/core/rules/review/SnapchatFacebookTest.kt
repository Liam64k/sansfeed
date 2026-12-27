package app.dimmer.core.rules.review

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.engine.EngineInput
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.*
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Names, nesting and sizes as in the public captures that rules.json names. Pages without a capture say so. */
class SnapchatFacebookTest {
    private val snapchat = "com.snapchat.android"

    private val snapTabs = node(null, row(2138, 2296), *listOf("map", "chat", "camera", "community", "spotlight").mapIndexed { i, name ->
        node("ngs_${name}_icon_container", Bounds(i * 216, 2138, i * 216 + 216, 2296), clickable = true)
    }.toTypedArray())
    private val chat = arrayOf(
        node("chat_message_list", row(200, 2100), type = RECYCLER, scrollable = true),
        node("chat_input_text_field", row(2114, 2272), type = EDIT_TEXT),
    )
    private val like = node("favorite", Bounds(948, 1405, 1066, 1564), clickable = true)
    private val video = node("opera_viewer", PHONE, node("base_video_layer_container", PHONE), like)
    private val spotlight = node("spotlight_container", PHONE, video)
    private val snap = node("opera_viewer", PHONE, node("base_image_layer_container", PHONE))

    private fun ScreenSnapshot.only(section: Section): Detection = detect().single().also { assertEquals(section, it.section) }

    // No capture shows a Spotlight that was opened in a chat.
    @Test fun `a Spotlight a friend sent leads back to the chat`() {
        val found = screen(snapchat, snapTabs, *chat, video).only(Section.SNAPCHAT_SPOTLIGHT)
        assertEquals(Escape.GO_BACK, found.escape)
        assertTrue(found.fromChat)
        assertNull(found.tap)
        assertEquals("The same player shows a friend's snap", listOf(video, like).map { it.bounds }, found.marks.map { it.bounds })
    }

    @Test fun `a friend's snap, a chat and a chat over Spotlight are never touched`() {
        assertEquals("snap", emptyList<Any>(), screen(snapchat, snapTabs, *chat, snap).detectAll())
        assertEquals("snap without the chat", emptyList<Any>(), screen(snapchat, snapTabs, snap).detectAll())
        assertEquals("chat", emptyList<Any>(), screen(snapchat, snapTabs, *chat).detectAll())
        for (page in listOf(spotlight, video))
            assertEquals("chat over Spotlight", emptyList<Any>(), screen(snapchat, page, snapTabs, *chat).detectAll())
        assertNothing("the Spotlight tab and a chat, whichever is on top", screen(snapchat, snapTabs, *chat, spotlight))
        assertNothing("a like button of the next video, off screen", screen(snapchat, node("opera_viewer", PHONE,
            node("favorite", Bounds(2028, 1405, 2146, 1564), clickable = true))))
    }

    @Test fun `a Spotlight from a link, a profile, a search or among stories is left with Back`() {
        for (page in listOf(screen(snapchat, spotlight), screen(snapchat, video), screen(snapchat, snapTabs, video))) {
            val found = page.only(Section.SNAPCHAT_SPOTLIGHT)
            assertEquals(Escape.GO_BACK, found.escape)
            assertEquals(false, found.fromChat)
            assertNull(found.tap)
        }
        val typing = node(null, row(1200, 1330), type = EDIT_TEXT)
        assertNothing("writing a comment", screen(snapchat, spotlight, typing))
        assertNothing("parts of the page are missing", screen(snapchat, spotlight).copy(complete = false))
    }

    @Test fun `public stories without a subscribe button are left as well`() {
        fun story(id: String, area: Bounds) = screen(snapchat, node("opera_viewer", PHONE, node(id, area)))
        val followed = "context_chrome_header/notification_opt_in_view"
        assertEquals(Section.SNAPCHAT_DISCOVER, story(followed, Bounds(743, 120, 900, 200)).detect().single().section)
        assertNothing("the story beside it", story(followed, Bounds(1823, 120, 1980, 200)))
        val show = "context_vertical_actions/context_vertical_action_favorite"
        assertEquals(Section.SNAPCHAT_DISCOVER, story(show, Bounds(948, 1405, 1066, 1564)).detect().single().section)
    }

    private val tab = "android.app.ActionBar\$Tab"
    private fun fbTabs(selected: Int) = node(null, row(212, 333), *Array(6) { i ->
        node(null, Bounds(i * 180, 212, i * 180 + 180, 333), type = tab, selected = i == selected, clickable = i != selected, label = "x")
    }, type = LINEAR)
    private val topBar = node(null, row(91, 212), node(null, Bounds(948, 91, 1069, 212), type = BUTTON, clickable = true))

    private val empty = node(null, row(335, 335))
    private val composer = node(null, row(335, 511),
        node(null, Bounds(22, 368, 132, 478), type = BUTTON, clickable = true),
        node(null, Bounds(165, 376, 926, 471), type = BUTTON, clickable = true),
        node(null, Bounds(948, 368, 1058, 478), type = BUTTON, clickable = true), type = GROUP)
    private fun sideways(top: Int, bottom: Int) =
        node(null, row(top, bottom - 6), node(null, Bounds(20, top, 300, bottom - 6), type = BUTTON), type = RECYCLER, scrollable = true)
    private val stories = node(null, row(511, 1151), sideways(511, 1151), type = GROUP)
    private val post = node(null, row(1151, 2270), node(null, row(1300, 2000), type = BUTTON), type = GROUP)
    private fun feed(vararg items: ScreenNode) = node("list", row(91, 2270), *items, type = RECYCLER, scrollable = true)
    private fun region(vararg nodes: ScreenNode) = screen(FACEBOOK, *nodes).only(Section.FACEBOOK_FEED).region

    @Test fun `Facebook's feed is emptied below its stories`() {
        val found = screen(FACEBOOK, feed(empty, composer, stories, post), topBar, fbTabs(0)).only(Section.FACEBOOK_FEED)
        assertEquals(row(1151, 2270), found.region)
        assertEquals(Section.FACEBOOK_STORIES, found.spares)
        assertEquals("when Stories is blocked too", row(333, 2270), found.whole)
    }

    @Test fun `a shelf of reels is not the stories row`() {
        val shelf = node(null, row(511, 1151), node(null, row(511, 600), type = BUTTON), sideways(600, 1151), type = GROUP)
        assertEquals("with a title", row(333, 2270), region(feed(empty, composer, shelf, post), topBar, fbTabs(0)))
        assertEquals("further down", row(333, 2270), region(feed(post, stories), topBar, fbTabs(0)))
        assertEquals("no composer above it", row(333, 2270), region(feed(empty, post, stories), topBar, fbTabs(0)))
    }

    // whitelister on 588: both bars leave the tree while Home is scrolled down.
    @Test fun `a scrolled feed without its bars is emptied and marked`() {
        val found = screen(FACEBOOK, feed(post)).only(Section.FACEBOOK_FEED)
        assertEquals(row(91, 2270), found.region)
        assertTrue(found.barsHidden)
        assertNothing("a post with a way back", screen(FACEBOOK, feed(post), topBar))
        assertNothing("another tab", screen(FACEBOOK, feed(post), fbTabs(4)))
        assertNothing("low rows, as of notifications", screen(FACEBOOK, feed(node(null, row(91, 300)), node(null, row(300, 510)))))
        assertNothing("parts of the page are missing", screen(FACEBOOK, feed(post)).copy(complete = false))
    }

    private val column = node(null, Bounds(948, 1489, 1080, 2239), *Array(5) { i ->
        node(null, Bounds(948, 1489 + i * 150, 1080, 1639 + i * 150), type = BUTTON, clickable = true)
    }, type = GROUP)
    private val viewer = node(null, row(91, 2270), node(null, row(91, 2270), column), type = RECYCLER, scrollable = true)

    @Test fun `a Facebook reel from a message, link or profile is left with Back`() {
        val comment = node(null, row(2270, 2400), type = EDIT_TEXT)
        for (page in listOf(screen(FACEBOOK, viewer), screen(FACEBOOK, viewer, comment))) {
            val found = page.only(Section.FACEBOOK_REELS)
            assertEquals(Escape.GO_BACK, found.escape)
            assertNull(found.tap)
        }
        assertNothing("Home behind it is another matter", screen(FACEBOOK, viewer, topBar, fbTabs(0)))
        assertNothing("a photo", screen(FACEBOOK, node(null, row(91, 2270), node(null, row(91, 2270), type = BUTTON), type = RECYCLER, scrollable = true)))
    }

    // TimeHUD on 587: some stories have no field to reply in. Sizes are an assumption.
    @Test fun `a Facebook story without a reply field is a story`() {
        val name = "com.facebook.stories.viewer.activity.StoryViewerActivity"
        val progress = node(null, row(100, 110), type = "android.widget.ProgressBar")
        val picture = node(null, row(91, 2270), type = "android.widget.ImageView")
        assertEquals(Section.FACEBOOK_STORIES, screen(FACEBOOK, picture, progress, windowClass = name).detect().single().section)
        assertNothing("loading", screen(FACEBOOK, progress, windowClass = name))
        assertNothing("another page", screen(FACEBOOK, picture, progress))
    }

    // Notifications has the same list. That its rows stay low and that it can put its bars away as Home does are assumptions.
    @Test fun `scrolled notifications with a tall block of suggestions are not the feed`() {
        val rows = Array(5) { node(null, row(91 + it * 240, 331 + it * 240), type = GROUP, clickable = true) }
        assertNothing("notifications", screen(FACEBOOK, feed(*rows, node(null, row(1291, 2270)))))
        assertFinds(Section.FACEBOOK_FEED, screen(FACEBOOK, feed(node(null, row(91, 300)), node(null, row(300, 1900)), node(null, row(1900, 2100)), node(null, row(2100, 2270)))))
    }

    // Marketplace has its own section. Groups puts its bars away as well: TimeHUD on 587, whose list has another name in whitelister's notes on 588.
    @Test fun `Marketplace, Groups and Friends are left alone`() {
        val items = node(null, row(91, 2270), node(null, row(335, 1500)), post, type = RECYCLER, scrollable = true)
        assertNothing("Groups, scrolled", screen(FACEBOOK, items))
        for (tab in 2..5) assertNothing("tab $tab", screen(FACEBOOK, items, topBar, fbTabs(tab)))
        assertNothing("a photo in a group", screen(FACEBOOK, node(null, row(91, 2270), type = "android.widget.ImageView"), node(null, Bounds(948, 91, 1069, 212), type = BUTTON, clickable = true)))
    }

    // terminal-launcher, 14.31: the lists and the bar. No page is touched, whatever is blocked. Only the two hidden buttons are found there.
    @Test fun `Snapchat's chats, camera and sending are left alone`() {
        val chats = node(null, row(253, 2117), node("friend_card_frame", Bounds(11, 315, 299, 687)),
            *Array(8) { node("ff_item", row(700 + it * 148, 845 + it * 148), type = VIEW, clickable = true) }, type = RECYCLER, scrollable = true)
        assertNothing("list of chats", screen(snapchat, chats, snapTabs))
        assertNothing("camera", screen(snapchat, node("camera_page", PHONE), snapTabs))
        assertNothing("a snap over the list", screen(snapchat, chats, snapTabs, snap))
        assertNothing("a snap over the chat, with a field to reply", screen(snapchat, snapTabs, *chat, snap, node(null, row(2200, 2330), type = EDIT_TEXT)))
        assertNothing("a friend's story over the page of stories", screen(snapchat, node(null, row(253, 2117), node("df_large_story", Bounds(28, 1282, 531, 2110)), type = RECYCLER, scrollable = true), snapTabs, snap))
        assertNothing("a new snap", screen(snapchat, snapTabs, node("preview_frame", PHONE), node("send_to_send_button", Bounds(900, 2100, 1060, 2260))))
    }

    // Scroll-Sloth's capture of 583 doesn't say which tab is selected.
    @Test fun `Home is known by its stories when no tab says that it is selected`() {
        val found = screen(FACEBOOK, feed(empty, composer, stories, post), topBar, fbTabs(-1)).only(Section.FACEBOOK_FEED)
        assertEquals(row(1151, 2270), found.region)
        assertEquals(row(333, 2270), found.whole)
        assertNothing("another tab is selected", screen(FACEBOOK, feed(empty, composer, stories, post), topBar, fbTabs(3)))
        assertNothing("a list without stories", screen(FACEBOOK, feed(empty, composer, post), topBar, fbTabs(-1)))
        assertNothing("parts of the page are missing", screen(FACEBOOK, feed(empty, composer, stories, post), topBar, fbTabs(-1)).copy(complete = false))
    }

    /** The list with one of the elements in it missing, for each of them. */
    private fun ScreenNode.withoutOne(): List<ScreenNode> = children.indices.flatMap { i ->
        fun with(child: ScreenNode) = copy(children = children.toMutableList().also { it[i] = child })
        listOf(with(ScreenNode(visible = false))) + children[i].withoutOne().map(::with)
    }

    @Test fun `with a part missing the stories stay free and the posts are covered`() {
        val read = node(null, row(1151, 2270), node(null, row(1151, 1300)), node(null, row(1300, 2270)))
        val pages = feed(empty, composer, stories, read).withoutOne()
        for (list in pages) {
            val region = screen(FACEBOOK, list, topBar, fbTabs(0)).copy(hasGaps = true).only(Section.FACEBOOK_FEED).region
            if (list.children[3].visible) assertEquals("$list", row(1151, 2270), region)
            else assertTrue("$region for $list", region == null || region.top >= 1151)
        }
        val scrolled = node(null, row(91, 1000), node(null, row(91, 1000)))
        val hole = ScreenNode(visible = false)
        fun gappy(vararg items: ScreenNode) = screen(FACEBOOK, feed(*items), topBar, fbTabs(0)).copy(hasGaps = true).only(Section.FACEBOOK_FEED).region
        assertEquals("scrolled, the first post is missing", row(1151, 2270), gappy(hole, read))
        assertEquals("the same with the next post close to the top", row(400, 2270), gappy(hole, read.copy(bounds = row(400, 2270))))
        assertNull("nothing tells it from the top of the list", gappy(hole, hole, read))
        assertEquals("scrolled", row(333, 2270), screen(FACEBOOK, feed(scrolled, read), topBar, fbTabs(0)).copy(hasGaps = true).only(Section.FACEBOOK_FEED).region)
    }

    private val large = node(null, row(1227, 2065), node("df_large_story", Bounds(28, 1227, 531, 2065)))
    private val friends = node(null, row(315, 687), node(null, row(315, 687), node("friend_card_frame", Bounds(11, 315, 299, 687)), type = RECYCLER, scrollable = true))
    private fun storiesPage(vararg items: ScreenNode) = screen(snapchat, node(null, row(253, 2117), *items, type = RECYCLER, scrollable = true), snapTabs)
    private fun covered(page: ScreenSnapshot, vararg blocked: Section) = DefaultDecisionEngine()
        .decide(EngineInput(SocialApp.SNAPCHAT, AppSettings(blocked.associateWith { SectionMode.BLOCK }), page.detect()))
        .let { (it.action as? Action.Cover)?.areas.orEmpty().map { area -> area.section to area.region } }

    @Test fun `with Discover blocked its tiles are gone and the stories of friends stay`() {
        val tiles = Section.SNAPCHAT_DISCOVER_TILES
        val page = storiesPage(node(null, row(256, 315)), friends, node(null, row(687, 746)), large)
        assertEquals("Discover", listOf(tiles to row(687, 2117)), covered(page, Section.SNAPCHAT_DISCOVER))
        assertEquals("Stories", listOf(Section.SNAPCHAT_STORIES to row(253, 2117)), covered(page, Section.SNAPCHAT_STORIES))
        assertEquals("both, one cover", listOf(Section.SNAPCHAT_STORIES to row(253, 2117)), covered(page, Section.SNAPCHAT_STORIES, Section.SNAPCHAT_DISCOVER))
        assertEquals("neither", emptyList<Any>(), covered(page))
        assertEquals("scrolled", listOf(tiles to row(253, 2117)), covered(storiesPage(large), Section.SNAPCHAT_DISCOVER))
        assertEquals("the tiles haven't loaded", emptyList<Any>(), covered(storiesPage(friends), Section.SNAPCHAT_DISCOVER))
        assertEquals("a part is missing", emptyList<Any>(), covered(page.copy(hasGaps = true), Section.SNAPCHAT_DISCOVER))
        for (over in listOf(snap, spotlight, *chat))
            assertEquals("${over.viewId} over it", emptyList<Any>(), covered(page.copy(root = page.root.copy(children = page.root.children + over)), Section.SNAPCHAT_DISCOVER))
        assertTrue("never offered on its own", tiles !in SocialApp.SNAPCHAT.sections && SectionGroup.all.none { tiles in it.sections })
    }
}
