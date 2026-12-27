package app.dimmer.service

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Walks through the apps as a person would, on hand-made pages with the names, places and flags of public captures.
 * Everything but the phone and the overlay is real: the reader, the shipped rules, the engine, the session and the
 * search for the button. The captures are named at each page; nothing of them is copied but names of elements and sizes.
 */
class ReplayTest {
    private fun box(
        id: String?, left: Int, top: Int, right: Int, bottom: Int, vararg children: ScreenNode, type: String = "android.widget.FrameLayout",
        selected: Boolean = false, scrollable: Boolean = false, clickable: Boolean = false, label: String? = null,
    ) = ScreenNode(
        viewId = id, className = type, label = label, bounds = Bounds(left, top, right, bottom),
        selected = selected, scrollable = scrollable, clickable = clickable, children = children.toList(),
    )

    private fun row(id: String?, top: Int, bottom: Int, vararg children: ScreenNode, type: String = "android.widget.FrameLayout", scrollable: Boolean = false) =
        box(id, 0, top, 1080, bottom, *children, type = type, scrollable = scrollable)

    private class Walk(settings: AppSettings, val app: SocialApp, val packageName: String, val home: ScreenNode) {
        val h = Harness(
            if (app == SocialApp.INSTAGRAM) settings else AppSettings(),
            if (app == SocialApp.INSTAGRAM) emptyMap() else mapOf(app to settings),
        ).start()
        val pressed = mutableListOf<Pair<String?, Bounds>>()
        private var before = home
        private var opened = 0L
        /** How long the page was open when Dimmer pressed something. */
        var left = -1L
        /** What was covered while the page was open, before Dimmer left it. */
        val seen = mutableSetOf<Map<Section, Bounds>>()

        init {
            h.phone.windowClass = null
            h.phone.onBack = { left = h.now() - opened; show(before) }
            h.phone.onTap = { pressed += it.viewId to it.bounds; left = h.now() - opened; show(home) }
            h.phone.shape = home
            h.windows(app(packageName))
            h.play(6_000, packageName = packageName)
        }

        private fun show(page: ScreenNode) {
            h.phone.shape = page
            h.session.onContent(packageName)
        }

        fun covers() = h.cover.areas.associate { it.section to it.region }

        /** Opens [page] from the one before and stays for four seconds. */
        fun open(page: ScreenNode): Walk {
            h.phone.log.clear(); pressed.clear(); seen.clear(); left = -1
            before = h.phone.shape!!
            opened = h.now()
            show(page)
            repeat(80) {
                h.play(50, packageName = packageName)
                if (h.phone.shape === page) seen += covers()
            }
            return this
        }

        fun assertStays(page: String, vararg covered: Pair<Section, Bounds>) {
            assertEquals("$page: nothing is pressed", emptyList<String>(), h.phone.log)
            assertEquals("$page: covered", covered.toMap(), covers())
        }
    }

    // Instagram: names and nesting from odisej (453), SingleD (455) and screenlimit (459.1), sizes from SingleD.

    private val reelsButton = Bounds(216, 2138, 432, 2270)
    private val feedArea = Bounds(0, 245, 1080, 2138)

    private fun tabs(selected: String?) = row(
        "tab_bar", 2138, 2270,
        *listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab").mapIndexed { i, id ->
            box(id, i * 216, 2138, i * 216 + 216, 2270, clickable = true, selected = id == selected, label = id)
        }.toTypedArray(),
        type = "android.widget.LinearLayout",
    )

    private fun instagram(vararg page: ScreenNode, tab: String? = null) =
        row(null, 0, 2400, row("layout_container_main", 91, 2270, *page, *listOfNotNull(tab?.let(::tabs)).toTypedArray()))

    private fun pager(vararg page: ScreenNode) = row("swipeable_tab_view_pager", 91, 2138, *page, type = "androidx.viewpager.widget.ViewPager")

    private val feed = instagram(
        pager(
            row(
                "sticky_header_list", 91, 2138,
                row("list", 91, 2138, row("reels_tray_container", 245, 640), row("row_feed_profile_header", 640, 760), type = RECYCLER, scrollable = true),
            ),
            row("main_feed_action_bar", 91, 245),
        ),
        tab = "feed_tab",
    )

    private fun player(vararg over: ScreenNode) = row(
        "clips_viewer_container", 91, 2138,
        row("clips_viewer_view_pager", 91, 2138, row("clips_video_container", 91, 2138), type = "androidx.viewpager.widget.ViewPager", scrollable = true),
        row("clips_viewer_action_bar", 91, 245, *over),
    )

    private val commentField = box("comment_composer_text_view", 40, 2160, 1040, 2255, type = "android.widget.Button", clickable = true)
    private val reelsTab = instagram(pager(player()), tab = "clips_tab")
    private val reelFromPage = instagram(pager(player()), commentField)
    private val reelFromProfile = instagram(player(), commentField)
    private val reelFromMessage = instagram(
        player(box("sender_username_or_fullname", 250, 110, 500, 170), box("sender_timestamp", 250, 170, 360, 215)),
        row("reply_bar_container", 2138, 2270, box("reply_bar_edittext", 80, 2150, 600, 2260, type = "android.widget.AutoCompleteTextView")),
    )
    private val nextReelFromMessage = instagram(player(box("suggested_title", 144, 110, 519, 220)), row("clips_footer_mask_container", 2138, 2270))
    private val inbox = instagram(
        row("direct_inbox_action_bar", 91, 245), row("inbox_refreshable_thread_list_recyclerview", 245, 2138, type = RECYCLER, scrollable = true),
        tab = "direct_tab",
    )
    private val chat = instagram(
        row("direct_thread_header", 91, 245), row("message_list", 245, 2110, type = RECYCLER, scrollable = true),
        row("row_thread_composer_edittext", 2130, 2260, type = "android.widget.EditText"),
    )
    private val explore = instagram(
        pager(
            row("explore_action_bar", 91, 245),
            row("recycler_view", 245, 2138, box("grid_card_layout_container", 0, 245, 358, 720), type = RECYCLER, scrollable = true),
        ),
        tab = "search_tab",
    )
    private val profile = instagram(
        pager(row("profile_header_container", 245, 900), row("profile_viewpager", 900, 2138, scrollable = true)), tab = "profile_tab",
    )
    private val post = instagram(pager(box("action_bar_button_back", 0, 91, 154, 245, clickable = true), row("recycler_view", 245, 2138, type = RECYCLER, scrollable = true)))
    private val comments = instagram(row("bottom_sheet_container", 800, 2270, row("sticky_header_list", 960, 2000, type = RECYCLER, scrollable = true)))
    private val story = instagram(
        pager(
            row(
                "reel_viewer_root", 91, 2270, row("reel_viewer_media_container", 137, 2060), row("reel_viewer_header_container", 137, 310),
                box("message_composer_container", 20, 2090, 740, 2210, type = "android.widget.Button", clickable = true),
            ),
        ),
    )

    private fun instagramWalk() = Walk(
        blocked(Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.INSTAGRAM_EXPLORE, Section.INSTAGRAM_FEED),
        SocialApp.INSTAGRAM, INSTAGRAM, feed,
    )

    @Test fun `Instagram, from the feed to Reels and back by its own Home button`() {
        val walk = instagramWalk()
        val home = arrayOf(Section.INSTAGRAM_FEED to feedArea, Section.INSTAGRAM_REELS_BUTTON to reelsButton)
        walk.assertStays("feed", *home)
        walk.open(reelsTab)
        assertEquals(listOf("feed_tab" to Bounds(0, 2138, 216, 2270)), walk.pressed)
        assertEquals(listOf("tap"), walk.h.phone.log)
        assertTrue("left after ${walk.left} ms", walk.left <= 300)
        assertEquals("the feed is empty again, and only the Reels button guarded", home.toMap(), walk.covers())
    }

    @Test fun `Instagram, the inbox and a chat are left alone, a Reel in it goes back to the chat`() {
        val walk = instagramWalk()
        walk.open(inbox).assertStays("inbox", Section.INSTAGRAM_REELS_BUTTON to reelsButton)
        walk.open(chat).assertStays("chat")
        for (reel in listOf(reelFromMessage, nextReelFromMessage)) {
            walk.open(reel)
            assertEquals(listOf("back"), walk.h.phone.log)
            assertTrue("left after ${walk.left} ms", walk.left <= 500)
            assertEquals("the chat isn't covered", emptyMap<Section, Bounds>(), walk.covers())
            walk.open(chat).assertStays("chat again")
        }
    }

    @Test fun `Instagram, a Reel opened from Explore, a profile or a post goes back there`() {
        val walk = instagramWalk()
        val button = Section.INSTAGRAM_REELS_BUTTON to reelsButton
        walk.open(explore).assertStays("Explore", Section.INSTAGRAM_EXPLORE to feedArea, button)
        walk.open(reelFromPage)
        assertEquals(listOf("back"), walk.h.phone.log)
        assertEquals(mapOf(Section.INSTAGRAM_EXPLORE to feedArea, button), walk.covers())
        walk.open(profile).assertStays("profile", button)
        walk.open(reelFromProfile)
        assertEquals(listOf("back"), walk.h.phone.log)
        assertEquals(mapOf(button), walk.covers())
        walk.open(post).assertStays("post")
        walk.open(comments).assertStays("comments")
    }

    @Test fun `Instagram, a story goes back to the empty feed and is never covered itself`() {
        val walk = instagramWalk().open(story)
        assertEquals(listOf("back"), walk.h.phone.log)
        assertTrue("left after ${walk.left} ms", walk.left <= 500)
        assertTrue("no area of the story's own: ${walk.seen}", walk.seen.none { Section.INSTAGRAM_STORIES in it })
        assertEquals(feedArea, walk.covers()[Section.INSTAGRAM_FEED])
    }

    // YouTube: tolerance (21.44). The buttons of the bar have a label and no name.

    private fun youtube(top: ScreenNode, vararg page: ScreenNode) = row(
        null, 0, 2400, top, *page,
        row(
            "pivot_bar", 2082, 2214,
            row(
                null, 2082, 2214,
                *listOf("Home", "Shorts", "Subscriptions", "You").mapIndexed { i, label ->
                    box(null, i * 270, 2082, i * 270 + 270, 2214, type = "android.widget.Button", clickable = true, selected = i == 0, label = label)
                }.toTypedArray(),
                type = "android.widget.LinearLayout",
            ),
            type = "android.widget.HorizontalScrollView",
        ),
    )

    @Test fun `YouTube, from Home to a Short and back by its own Home button, although that is still selected`() {
        val home = youtube(row("toolbar_container", 0, 347, box("youtube_logo", 0, 80, 360, 215)), row("results", 215, 2214, type = RECYCLER, scrollable = true))
        val short = youtube(row("toolbar_container", 0, 215), row("reel_recycler", 0, 2082, row("reel_player_page_container", 0, 2082), type = RECYCLER, scrollable = true))
        val walk = Walk(blocked(Section.YOUTUBE_HOME, Section.YOUTUBE_SHORTS), SocialApp.YOUTUBE, YOUTUBE, home)
        val covers = arrayOf(Section.YOUTUBE_HOME to Bounds(0, 347, 1080, 2082), Section.YOUTUBE_SHORTS_BUTTON to Bounds(270, 2082, 540, 2214))
        walk.assertStays("Home", *covers)
        walk.open(short)
        assertEquals(listOf<Pair<String?, Bounds>>(null to Bounds(0, 2082, 270, 2214)), walk.pressed)
        assertTrue("left after ${walk.left} ms", walk.left <= 300)
        assertEquals(covers.toMap(), walk.covers())
    }

    // The player: Break, subscriptions.xml, on the page of the capture above.
    @Test fun `YouTube, the feed stays empty beside a small player, also after that is moved to the top`() {
        fun home(player: ScreenNode?) = youtube(
            row("toolbar_container", 0, 215, box("youtube_logo", 0, 80, 360, 215)),
            *listOfNotNull(row("results", 215, 2214, type = RECYCLER, scrollable = true), player).toTypedArray(),
        )
        fun player(top: Int) = box("watch_player", 540, top, 1060, top + 292, box("modern_miniplayer_close", 940, top, 1060, top + 120, clickable = true))
        val walk = Walk(blocked(Section.YOUTUBE_HOME), SocialApp.YOUTUBE, YOUTUBE, home(null))
        for (top in listOf(1770, 300)) {
            walk.open(home(player(top)))
            assertEquals("nothing is pressed", emptyList<String>(), walk.h.phone.log)
            assertEquals(
                setOf(
                    Bounds(0, 215, 1080, top), Bounds(0, top, 540, top + 292), Bounds(1060, top, 1080, top + 292), Bounds(0, top + 292, 1080, 2082),
                ),
                walk.h.cover.areas.map { it.region }.toSet(),
            )
        }
    }

    // TikTok: enkaku, com.ss.android.ugc.trill on a Samsung SM-A075F, September 2026.

    private fun tiktok(vararg inPlayer: ScreenNode) = row(
        null, 0, 2400,
        row(
            "okr", 0, 2337,
            row("view_pager_layout_wrapper", 0, 2208, row("view_rootview", 0, 2208, row("player_view", 96, 2208, *inPlayer))),
            box(null, 147, 132, 933, 284, type = "android.widget.HorizontalScrollView"),
            row(
                "ok6", 2208, 2337, *Array(5) { box(null, it * 216, 2208, it * 216 + 216, 2337, clickable = true, selected = it == 0) },
                type = "android.widget.LinearLayout",
            ),
            type = "android.widget.TabHost",
        ),
    )

    @Test fun `TikTok, a video with text fields in the player stays covered`() {
        val feed = Section.TIKTOK_FEED to Bounds(0, 284, 1080, 2208)
        val walk = Walk(blocked(Section.TIKTOK_FEED), SocialApp.TIKTOK, TIKTOK, tiktok())
        walk.assertStays("feed", feed)
        walk.open(tiktok(box(null, 514, 570, 570, 620, type = "android.widget.EditText", clickable = true)))
        walk.assertStays("a video with a text field in it", feed)
    }

    // Snapchat: terminal-launcher (14.31) and slowth (14.37). No capture has a Spotlight opened in a chat: the chat stays in the tree
    // under it here, as the Stories page does under an open story.

    private fun snapchat(vararg page: ScreenNode) = row(
        null, 0, 2400,
        row(null, 2138, 2296, *listOf("map", "chat", "camera", "community", "spotlight").mapIndexed { i, name ->
            box("ngs_${name}_icon_container", i * 216, 2138, i * 216 + 216, 2296, clickable = true)
        }.toTypedArray()),
        *page,
    )
    private val snapchatChat = arrayOf(
        row("chat_message_list", 200, 2100, type = RECYCLER, scrollable = true),
        row("chat_input_text_field", 2114, 2272, type = "android.widget.EditText"),
    )
    private val spotlight = row("spotlight_container", 0, 2400, row("opera_viewer", 0, 2400, box("favorite", 948, 1405, 1066, 1564, clickable = true)))

    @Test fun `Snapchat, a Spotlight in a chat goes back to the chat, a snap stays`() {
        val walk = Walk(blocked(Section.SNAPCHAT_SPOTLIGHT, Section.SNAPCHAT_STORIES), SocialApp.SNAPCHAT, "com.snapchat.android", snapchat(row("camera_page", 0, 2138)))
        walk.open(snapchat(*snapchatChat)).assertStays("chat")
        walk.open(snapchat(*snapchatChat, spotlight.children.single()))
        assertEquals(listOf("back"), walk.h.phone.log)
        assertEquals("the Home button isn't pressed", emptyList<Any>(), walk.pressed)
        walk.open(snapchat(*snapchatChat, row("opera_viewer", 0, 2400, row("base_image_layer_container", 0, 2400)))).assertStays("a friend's snap")
    }

    @Test fun `Snapchat, from a chat to the stories without Discover's tiles and back`() {
        val friends = row(null, 315, 687, row(null, 315, 687, box("friend_card_frame", 11, 315, 299, 687), type = RECYCLER, scrollable = true))
        val tiles = row(null, 1227, 2065, box("df_large_story", 28, 1227, 531, 2065))
        val stories = snapchat(row(null, 253, 2117, row(null, 256, 315), friends, row(null, 687, 746), tiles, type = RECYCLER, scrollable = true))
        val below = Section.SNAPCHAT_DISCOVER_TILES to Bounds(0, 687, 1080, 2117)
        val chat = snapchat(*snapchatChat)
        val friendsStory = snapchat(*stories.children.drop(1).toTypedArray(), row("opera_viewer", 0, 2400, row("base_image_layer_container", 0, 2400)))
        val walk = Walk(blocked(Section.SNAPCHAT_DISCOVER), SocialApp.SNAPCHAT, "com.snapchat.android", chat)
        walk.assertStays("chat")
        walk.open(stories).assertStays("stories", below)
        walk.open(friendsStory).assertStays("a friend's story")
        walk.open(stories).assertStays("stories again", below)
        walk.open(chat).assertStays("the chat again")
    }

    @Test fun `the cover is told which page is open, whatever scrolls through it`() {
        val posts = row("list", 91, 2138, row("row_feed_photo_imageview", 300, 1900, box("row_feed_button_like", 30, 1910, 100, 1980, selected = true)), type = RECYCLER, scrollable = true)
        val scrolled = instagram(pager(row("sticky_header_list", 91, 2138, posts), row("main_feed_action_bar", 91, 245)), tab = "feed_tab")
        val walk = Walk(blocked(Section.INSTAGRAM_REELS_BUTTON), SocialApp.INSTAGRAM, INSTAGRAM, feed)
        walk.h.cover.pages.clear()
        walk.open(scrolled).open(inbox).open(explore).open(feed)
        val pages = walk.h.cover.pages
        assertEquals("$pages", 4, pages.size)
        assertEquals(pages.first(), pages.last())
        assertEquals("$pages", 3, pages.toSet().size)
        assertTrue(0 !in pages)
    }

    @Test fun `Snapchat's camera and chats are two pages, and going back is the first again`() {
        val camera = snapchat(row("camera_page", 0, 2138)); val chats = snapchat(*snapchatChat)
        val pages = PageNumbers()
        val numbers = listOf(camera, chats, camera).map { pages.of(ScreenSnapshot("com.snapchat.android", window = SCREEN, root = it), emptyList(), isWhole = true) }
        assertEquals(numbers.first(), numbers.last())
        assertEquals(2, numbers.toSet().size)
    }

    @Test fun `Snapchat, the Spotlight tab leads to the chats by the app's own button`() {
        val walk = Walk(blocked(Section.SNAPCHAT_SPOTLIGHT), SocialApp.SNAPCHAT, "com.snapchat.android", snapchat(row("camera_page", 0, 2138)))
        walk.open(snapchat(spotlight))
        assertEquals(listOf<Pair<String?, Bounds>>("ngs_chat_icon_container" to Bounds(216, 2138, 432, 2296)), walk.pressed)
    }

    // Facebook: SingleD (587) for Home and the column of buttons, whitelister (588) for the page a reel from a message opens in.

    @Test fun `Facebook, a reel from a message or link goes back`() {
        val home = row(
            null, 0, 2400, row("list", 91, 2270, type = RECYCLER, scrollable = true),
            row(null, 212, 333, *Array(6) { box(null, it * 180, 212, it * 180 + 180, 333, type = "android.app.ActionBar\$Tab", selected = it == 0, clickable = true) }),
        )
        val column = box(null, 948, 1489, 1080, 2239, *Array(5) {
            box(null, 948, 1489 + it * 150, 1080, 1639 + it * 150, type = "android.widget.Button", clickable = true)
        }, type = "android.view.ViewGroup")
        val reel = row(null, 0, 2400, row(null, 91, 2270, row(null, 91, 2270, column), type = RECYCLER, scrollable = true))
        val walk = Walk(blocked(Section.FACEBOOK_REELS), SocialApp.FACEBOOK, "com.facebook.katana", home).open(reel)
        assertEquals(listOf("back"), walk.h.phone.log)
        assertEquals(emptyList<Any>(), walk.pressed)
    }

    private companion object {
        const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
        const val TIKTOK = "com.zhiliaoapp.musically"
    }
}
