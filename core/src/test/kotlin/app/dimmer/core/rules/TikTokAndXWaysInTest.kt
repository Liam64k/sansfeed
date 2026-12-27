package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

/** Hand-made pages with the names, classes and places of public captures, for ways in and states the other tests don't have. */
class TikTokAndXWaysInTest {
    private val image = "android.widget.ImageView"
    private val text = "android.widget.TextView"

    // TikTok. SingleD, tt_inbox_video, 47.7.3: a video opened in a chat.

    private fun chatHeader(vararg names: String = arrayOf("name", "sent a video")) = node(null, row(91, 245),
        node("oyw", Bounds(0, 135, 110, 201), type = image, clickable = true),
        node("j3k", Bounds(143, 91, 816, 245), node("j3i", Bounds(154, 124, 242, 212), type = image),
            node(null, Bounds(242, 117, 816, 219), *names.map { node(null, Bounds(267, 117, 528, 172), type = text) }.toTypedArray(), type = LINEAR),
            type = LINEAR, clickable = true),
        node("mjh", Bounds(934, 100, 1071, 237), type = image, clickable = true), type = GROUP)

    private fun post(vararg shown: ScreenNode) = node("viewpager_container", row(0, 2270),
        node("view_pager_layout_wrapper", row(0, 2135), node("view_rootview", row(0, 2135), *shown)), type = LINEAR)
    private fun playerView(vararg shown: ScreenNode, at: Bounds = row(91, 2135)) = node("player_view", at, *shown)
    private val player = post(playerView(node("wpc", row(91, 2011), type = VIEW)))

    // taktik-bot, tt4703_fr_caption_photo_post_link, 47.0.3: the same frame with the same names, but pictures to leaf through.
    private val photos = node("r9r", row(91, 2135), node("r__", row(91, 2135), node("r9w", row(91, 2135),
        node("r9r", row(91, 2135), node("wu8", row(91, 2135), type = image)), type = GROUP), type = "X.05nV", scrollable = true), type = GROUP)

    private val searchBar = node(null, row(132, 268), node(null, Bounds(0, 134, 147, 268), type = image, clickable = true),
        node(null, Bounds(150, 150, 740, 250), node(null, Bounds(160, 160, 220, 240), type = image), node("tv_search_sug_word", Bounds(241, 175, 728, 225), type = text), type = LINEAR, clickable = true),
        node("tv_bar_search", Bounds(761, 153, 1038, 247), type = BUTTON, clickable = true), type = GROUP)

    @Test fun `a TikTok video sent in a chat is gone back from`() {
        for (header in listOf(chatHeader(), chatHeader("name only"))) {
            val found = screen(TIKTOK, player, header).detect().single()
            assertEquals(Section.TIKTOK_FEED, found.section)
            assertEquals(Escape.GO_BACK, found.escape)
            assertEquals("the phone's Back leads to the chat", null, found.tap)
            assertEquals(true, found.fromChat)
        }
    }

    @Test fun `a video sent in a chat is known by its picture, whatever its shape`() {
        for (surface in listOf(VIEW, "android.view.TextureView")) for (at in listOf(row(91, 2011), row(800, 1407)))
            assertEquals("$surface $at", Escape.GO_BACK, screen(TIKTOK, post(playerView(node(null, at, type = surface))), chatHeader()).detect().single().escape)
    }

    @Test fun `a photo sent in a chat stays open`() {
        val video = node(null, row(91, 2011), type = VIEW)
        val pages = mapOf(
            "photo post" to post(playerView(photos)),
            "photo post with the player's surface behind it" to post(playerView(video, photos)),
            "photo post with a video on the page below" to node(null, PHONE, post(playerView(photos)), playerView(node(null, row(2226, 4146), type = VIEW), at = row(2226, 4270))),
            "nothing loaded yet" to post(playerView()),
            "no player at all" to post(),
            "one picture without a player" to post(node(null, row(91, 2135), type = image)),
        )
        for ((name, page) in pages) assertNothing(name, screen(TIKTOK, page, chatHeader()))
    }

    @Test fun `the chat itself, and videos from a profile or search, are left alone`() {
        assertNothing("search or profile", screen(TIKTOK, player, searchBar))
        assertNothing("no bar at all", screen(TIKTOK, player))
        assertNothing("the chat", screen(TIKTOK, chatHeader(), node(null, row(300, 2100), type = RECYCLER, scrollable = true)))
        assertNothing("writing an answer", screen(TIKTOK, player, chatHeader(), node(null, row(1400, 1500), type = EDIT_TEXT)))
        assertNothing("a friend's story", screen(TIKTOK, node("vp_story_immersive_feed", PHONE, player), chatHeader()))
    }

    private fun bar(left: Int, right: Int, top: Int, bottom: Int, open: Int = 0) = node(null, Bounds(left, top, right, bottom), *Array(5) {
        val width = (right - left) / 5
        node(null, Bounds(left + it * width, top, left + (it + 1) * width, bottom), selected = it == open, clickable = true)
    }, type = LINEAR)

    // taktik-bot, tt4314_fr_feed_people_card and tt4703_fr_draft_banner_for_you: it lies where the row of tabs is.
    @Test fun `a notice over TikTok's tabs stays readable`() {
        val notice = node("uvl", row(132, 653), node(null, Bounds(21, 158, 1059, 432), node(null, Bounds(211, 190, 1006, 290), type = text),
            node(null, Bounds(211, 316, 608, 400), type = BUTTON, clickable = true), type = GROUP))
        val feed = node("view_pager_layout_wrapper", row(0, 2208))
        val page = screen(TIKTOK, node("onj", PHONE, feed, bar(0, 1080, 2208, 2337), type = "android.widget.TabHost"), notice)
        val found = page.detect().single { it.section == Section.TIKTOK_FEED }
        assertEquals(row(432, 2208), found.region)
        assertEquals("the feed is no page from a chat", false, found.fromChat)
    }

    // amara, tps-home-controls, 47.0.3 on a screen of 800 by 1216: the bar floats.
    @Test fun `TikTok on a wide screen`() {
        val window = Bounds(0, 0, 800, 1216)
        fun tab(left: Int, right: Int, name: String, on: Boolean = false) = Bounds(left, 32, right, 109).let { node(null, it, node(null, it, label = name, selected = on), selected = on, clickable = true) }
        val tabs = node(null, Bounds(250, 32, 551, 109), node(null, Bounds(250, 32, 551, 109), tab(250, 331, "Friends"), tab(331, 449, "Following"), tab(449, 551, "For You", on = true), type = LINEAR),
            type = "android.widget.HorizontalScrollView")
        // The caption is as wide and has as many children.
        val caption = node("bs1", Bounds(20, 1000, 640, 1118), *Array(5) { node(null, Bounds(20, 1000 + it * 20, 640, 1020 + it * 20)) }, type = LINEAR)
        val found = ScreenSnapshot(TIKTOK, null, window, root = node("onj", window, node("view_pager_layout_wrapper", window, caption), tabs, bar(110, 690, 1141, 1203),
            type = "android.widget.TabHost")).detect().associateBy { it.section }
        assertEquals(setOf(Section.TIKTOK_FEED, Section.TIKTOK_SUGGESTED), found.keys)
        found.values.forEach { assertEquals(Bounds(0, 109, 800, 1141), it.region) }
        assertEquals("Following", found[Section.TIKTOK_SUGGESTED]?.tap?.label)
    }

    /** The inbox, the shop and the profile, also with the feed's player still in the tree below. The camera has no bar at all. */
    @Test fun `TikTok's other tabs are left alone, also on a wide screen and under a notice`() {
        for (window in listOf(PHONE, Bounds(0, 0, 800, 1216))) for (open in 1..4) {
            val (w, h) = window.right to window.bottom
            val list = node(null, Bounds(0, 100, w, h * 9 / 10), type = RECYCLER, scrollable = true)
            val below = if (w == 800) bar(110, 690, 1141, 1203, open) else bar(0, w, h - 130, h, open)
            val notice = node(null, Bounds(0, 60, w, 200), node(null, Bounds(20, 70, w - 20, 190), node(null, Bounds(60, 80, w / 2, 120), type = text), type = GROUP))
            val page = node(null, window, list, below, type = "android.widget.TabHost")
            // Tab 1 can be Friends, which is a feed of videos: only its list is tried here.
            assertNothing("tab $open, $window", ScreenSnapshot(TIKTOK, null, window, root = node(null, window, page)))
            assertNothing("tab $open under a notice, $window", ScreenSnapshot(TIKTOK, null, window, root = node(null, window, page, notice)))
        }
        val camera = node(null, PHONE, node(null, row(80, 2100), type = "android.view.TextureView"), chatHeader(), type = GROUP)
        assertNothing("camera", screen(TIKTOK, camera))
    }

    // X. TimeHUD, after-back.xml, 12.33.1: the bar is beside scaffold_home_tabbed, not in it.

    private val phone = Bounds(0, 0, 1080, 2340)
    private fun xPage(window: Bounds = phone, inFeed: ScreenNode? = null, over: ScreenNode? = null): ScreenSnapshot {
        val h = window.height
        val tabs = node(null, row(261, 396), *Array(3) { node(null, Bounds(it * 290, 261, it * 290 + 290, 396), type = VIEW, selected = it == 0, clickable = it != 0, label = "tab") }, type = VIEW, scrollable = true)
        val feed = node("scaffold_home_tabbed", window, node(null, window, *listOfNotNull(inFeed).toTypedArray(), type = VIEW, scrollable = true),
            node("home_navigation_bar_title", Bounds(304, 103, 778, 261), type = VIEW), tabs, type = VIEW)
        val bar = node(null, row(h - 201, h), node(null, row(h - 200, h - 42), node(null, row(h - 200, h - 42), *Array(5) {
            node(null, Bounds(it * 220, h - 200, it * 220 + 198, h - 42), type = VIEW, selected = it == 0, clickable = it != 0)
        }, type = VIEW), type = VIEW), type = VIEW)
        return ScreenSnapshot("com.twitter.android", null, window, root = node(null, window,
            node(null, window, node("MainLanding", window, node(null, window, feed, bar, type = VIEW), *listOfNotNull(over).toTypedArray(), type = VIEW),
                type = "androidx.compose.ui.platform.ComposeView")))
    }
    private val everything = listOf(Section.X_HOME, Section.X_FOR_YOU, Section.X_EXPLORE_BUTTON)

    @Test fun `X in a small part of a split screen keeps its bars`() {
        val found = xPage(Bounds(0, 0, 1080, 760)).detectAll().associateBy { it.section }
        assertEquals(everything.toSet(), found.keys)
        assertEquals(row(396, 560), found[Section.X_HOME]?.region)
        assertEquals(row(396, 560), found[Section.X_FOR_YOU]?.region)
    }

    @Test fun `a button of a post at the bottom isn't one of X's tabs`() {
        val post = node(null, row(1900, 2340), *Array(6) { node(null, Bounds(141 + it * 150, 1950, 291 + it * 150, 2060), type = VIEW, selected = it == 2, clickable = true) }, type = VIEW, clickable = true)
        assertEquals(everything, xPage(inFeed = post).detectAll().map { it.section })
    }

    /** Assumed, not captured: Compose's own menu from the side has a shade that is one button as large as the window. */
    @Test fun `nothing is covered while X's menu with Profile and Settings is open`() {
        val shade = node(null, phone, type = VIEW, clickable = true, label = "Close navigation menu")
        assertEquals(emptyList<Section>(), xPage(over = shade).detectAll().map { it.section })
    }

    /** The other tabs have no scaffold_home_tabbed. tolerance's message list, 12.33: the bar is there, and only its hidden button is found. */
    @Test fun `X's notifications, messages, profiles and posts are never blanked`() {
        for (window in listOf(phone, Bounds(0, 0, 1080, 760))) {
            val h = window.height
            val tabs = node(null, row(261, 396), *Array(3) { node(null, Bounds(it * 290, 261, it * 290 + 290, 396), type = VIEW, selected = it == 0, clickable = it != 0) }, type = VIEW, scrollable = true)
            val list = node(null, window, node(null, row(396, h - 201), type = VIEW, scrollable = true), tabs, type = VIEW)
            fun page(vararg parts: ScreenNode) = ScreenSnapshot("com.twitter.android", null, window,
                root = node(null, window, node("MainLanding", window, *parts, type = VIEW), type = "androidx.compose.ui.platform.ComposeView"))
            for (open in 1..4) {
                val bar = node(null, row(h - 200, h - 42), *Array(5) { node(null, Bounds(it * 220, h - 200, it * 220 + 198, h - 42), type = VIEW, selected = it == open, clickable = it != open) }, type = VIEW)
                assertEquals("tab $open", emptyList<Section>(), page(list, bar).detectAll().map { it.section } - Section.X_EXPLORE_BUTTON)
            }
            assertEquals("a post or profile without the bar", emptyList<Section>(), page(list).detectAll().map { it.section })
        }
    }
}
