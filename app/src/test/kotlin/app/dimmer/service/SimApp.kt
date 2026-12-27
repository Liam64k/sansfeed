package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode

/** One element of a simulated page. It is the same element as long as [key] stays the same. */
internal class El(
    val key: String,
    val bounds: Bounds,
    vararg kids: El?,
    val id: String? = key,
    val cls: String = "android.widget.FrameLayout",
    val label: String? = null,
    val selected: Boolean = false,
    val scrollable: Boolean = false,
    val clickable: Boolean = false,
    val editable: Boolean = false,
) {
    var kids: List<El> = kids.filterNotNull()
        private set

    fun all(): Sequence<El> = sequenceOf(this) + kids.asSequence().flatMap { it.all() }

    fun edit(change: (El) -> El?): El? = change(copy(kids.mapNotNull { it.edit(change) }, bounds))

    fun copy(kids: List<El>, bounds: Bounds) =
        El(key, bounds, id = id, cls = cls, label = label, selected = selected, scrollable = scrollable, clickable = clickable, editable = editable)
            .also { it.kids = kids }

    /** What was in this list is [by] pixels higher, and what is above [top] is gone. */
    fun scrolledBy(by: Int, top: Int): El {
        fun up(e: El): El? = e.bounds.copy(top = maxOf(e.bounds.top - by, top), bottom = e.bounds.bottom - by).takeIf { it.bottom > it.top }?.let { e.copy(e.kids.mapNotNull(::up), it) }
        return copy(kids.mapNotNull(::up), bounds)
    }

    fun toNode(): ScreenNode = ScreenNode(id, cls, if (editable) null else label, bounds, true, selected, scrollable, clickable, kids.map { it.toNode() })
}

/** Where someone can be in an app. What it looks like and whether it is a section differs per app. */
internal enum class Kind {
    // Tabs
    HOME, SHORTS, EXPLORE, INBOX, PROFILE, CAMERA,
    // Opened from another page
    /** A short video opened from a feed or a profile. */
    VIEWER, STORY, CHAT,
    /** A video someone sent. */
    SHARED, SEARCH, USER, COMMENTS,
    /** The feed of people you follow, and Instagram's menu that leads there. */
    MENU, FOLLOWING,
}

private const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
private const val EDIT = "android.widget.EditText"
private const val BUTTON = "android.widget.Button"
private const val GROUP = "android.view.ViewGroup"
private const val FB_TAB = "android.app.ActionBar\$Tab"
private const val TAB_HOST = "android.widget.TabHost"
private const val LINEAR = "android.widget.LinearLayout"
private fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)
/** The rows of stories at the top of the feeds. */
private val STORIES = Bounds(0, 279, 1080, 624)
private val FB_STORIES = Bounds(0, 498, 1080, 1138)
private fun box(i: Int) = Bounds(i * 216, 2211, i * 216 + 216, 2337)
private fun fill(of: String, top: Int = 400) = Array(40) { El("$of$it", Bounds(20, top + it * 10, 200, top + 10 + it * 10), id = null) }

/** The shapes are those of the rule tests in core, which follow real pages. */
internal enum class Model(
    val app: SocialApp,
    val tabs: List<Kind?>,
    /** Where the app's Home button leads, which page it opens on, and where Back ends before it closes the app. */
    val home: Kind, val start: Kind,
    val sections: Map<Kind, Section>,
    val opens: Map<Kind, List<Kind>>,
) {
    INSTAGRAM(
        SocialApp.INSTAGRAM, listOf(Kind.HOME, Kind.SHORTS, Kind.INBOX, Kind.EXPLORE, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.INSTAGRAM_FEED, Kind.SHORTS to Section.INSTAGRAM_REELS, Kind.VIEWER to Section.INSTAGRAM_REELS,
            Kind.SHARED to Section.INSTAGRAM_REELS, Kind.STORY to Section.INSTAGRAM_STORIES, Kind.EXPLORE to Section.INSTAGRAM_EXPLORE),
        mapOf(Kind.HOME to listOf(Kind.STORY, Kind.VIEWER, Kind.USER, Kind.COMMENTS), Kind.SHORTS to listOf(Kind.COMMENTS, Kind.USER),
            Kind.EXPLORE to listOf(Kind.SEARCH, Kind.VIEWER), Kind.INBOX to listOf(Kind.CHAT, Kind.CHAT), Kind.PROFILE to listOf(Kind.VIEWER),
            Kind.VIEWER to listOf(Kind.COMMENTS, Kind.USER), Kind.CHAT to listOf(Kind.SHARED, Kind.USER, Kind.STORY), Kind.SEARCH to listOf(Kind.USER),
            Kind.USER to listOf(Kind.STORY, Kind.VIEWER, Kind.CHAT)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            fun bar(on: Kind?) = El("tab_bar", row(2211, 2337), *tabs.mapIndexed { i, k ->
                val name = listOf("feed_tab", "clips_tab", "direct_tab", "search_tab", "profile_tab")[i]
                El(name, box(i), El("$name.icon", box(i), id = "tab_icon", selected = k == on), clickable = true)
            }.toTypedArray())
            fun feed(vararg extra: El) = listOf(El("sticky_header_list", row(132, 2211),
                El("list", row(132, 2211), El("reels_tray_container", row(279, 624)), *fill("post"), cls = RECYCLER, scrollable = true),
                El("main_feed_action_bar", row(132, 279), El("feed_title", Bounds(369, 172, 689, 263), id = "action_bar_title_view", clickable = true))), *extra)
            val pager = El("clips_viewer_view_pager", row(132, 2179), El("clips_video_container", row(132, 2179)), *fill("clip"), scrollable = true)
            val header = El("clips_viewer_action_bar", row(132, 279))
            fun viewer(vararg extra: El) = listOf(El("root_clips_layout", row(132, 2337), pager, header, *extra))
            return when (kind) {
                Kind.HOME -> feed() + bar(tab)
                Kind.SHORTS -> listOf(El(if (v.swipeable) "swipeable_tab_view_pager" else "root_clips_layout.tab", row(132, 2211), pager, header,
                    id = if (v.swipeable) "swipeable_tab_view_pager" else "root_clips_layout"), bar(tab))
                Kind.EXPLORE -> listOf(El("recycler_view", row(132, 2211), El("grid_card_layout_container", Bounds(0, 280, 356, 636)), *fill("grid"), cls = RECYCLER, scrollable = true),
                    El("explore_action_bar", row(132, 279), El("action_bar_search_edit_text", Bounds(32, 132, 943, 224), cls = BUTTON)), bar(tab))
                Kind.INBOX -> listOf(El("direct_inbox_action_bar", row(132, 279)), El("inbox_list", row(279, 2211), *fill("chat"), id = "list", cls = RECYCLER, scrollable = true), bar(tab))
                Kind.PROFILE, Kind.USER -> listOf(El("profile_header_container.$kind", row(279, 900), id = "profile_header_container"),
                    El("list.$kind", row(279, 2211), *fill("photo$kind", 900), id = "list", cls = RECYCLER, scrollable = true), bar(tab))
                Kind.VIEWER -> viewer(El("comment_composer_text_view", Bounds(42, 2200, 1038, 2326), cls = BUTTON))
                Kind.SHARED -> viewer(El("sender_username_or_fullname", Bounds(200, 150, 600, 210)),
                    El("reply_bar_container", row(2179, 2337), El("reel_viewer_message_composer", row(2190, 2330))))
                Kind.STORY -> listOf(El("reel_viewer_root", row(132, 2337), El("reel_viewer_media_container", row(200, 2100), *fill("story")),
                    El("reel_viewer_header_container", row(200, 380)), El("message_composer_container", Bounds(20, 2130, 820, 2260), cls = BUTTON)))
                Kind.CHAT -> listOf(El("direct_thread_header", row(132, 279)), El("message_list", row(279, 2200), *fill("message"), scrollable = true),
                    El("row_thread_composer_edittext", row(2200, 2337), cls = EDIT, editable = true))
                Kind.SEARCH -> listOf(El("results", row(231, 2300), *fill("found"), id = "recycler_view", cls = RECYCLER, scrollable = true),
                    El("action_bar_container", row(77, 231), El("typing", Bounds(154, 107, 1025, 204), id = "action_bar_search_edit_text", cls = EDIT, editable = true)))
                Kind.COMMENTS -> page(under, under, tab, v) + El("bottom_sheet_container", row(794, 2337),
                    El("sheet.list", row(934, 2104), id = "sticky_header_list", scrollable = true))
                Kind.MENU -> listOf(El("context_menu_options_list", Bounds(300, 279, 780, 519), *Array(2) {
                    El("menu$it", Bounds(300, 279 + 120 * it, 780, 399 + 120 * it), id = "context_menu_item", cls = BUTTON, label = if (it == 0) "Following" else "Favorites", clickable = true)
                }))
                Kind.FOLLOWING -> feed(El("action_bar_button_back", Bounds(0, 132, 147, 279)), El("title_text", Bounds(300, 150, 700, 260), label = "Following")) + bar(tab)
                Kind.CAMERA -> error("no such page")
            }
        }
    },
    YOUTUBE(
        SocialApp.YOUTUBE, listOf(Kind.HOME, Kind.SHORTS, null, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.YOUTUBE_HOME, Kind.SHORTS to Section.YOUTUBE_SHORTS, Kind.VIEWER to Section.YOUTUBE_SHORTS),
        mapOf(Kind.HOME to listOf(Kind.CHAT, Kind.VIEWER, Kind.SEARCH), Kind.SHORTS to listOf(Kind.COMMENTS, Kind.USER), Kind.INBOX to listOf(Kind.CHAT, Kind.VIEWER),
            Kind.PROFILE to listOf(Kind.CHAT), Kind.VIEWER to listOf(Kind.COMMENTS, Kind.USER), Kind.SEARCH to listOf(Kind.CHAT, Kind.VIEWER), Kind.USER to listOf(Kind.CHAT, Kind.VIEWER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            fun bar() = El("pivot_bar", row(2211, 2337), El("pivot_row", row(2211, 2337), *listOf("Home", "Shorts", "Create", "Subscriptions", "You").mapIndexed { i, name ->
                El("pivot$i", box(i), id = null, cls = BUTTON, label = name, selected = tabs[i] == tab, clickable = true)
            }.toTypedArray(), id = null, cls = "android.widget.LinearLayout"))
            fun top(logo: Boolean) = El("toolbar_container", row(0, 232), if (logo) El("youtube_logo", Bounds(0, 97, 363, 232)) else null, El("menu_item_view", Bounds(945, 97, 1080, 232)))
            fun list(of: String) = El("results.$of", row(367, 2400), *fill(of), id = "results", cls = RECYCLER, scrollable = true)
            fun reel() = El("reel_recycler", row(97, 2211), El("reel_player_page_container", row(97, 2211), *fill("reel")), cls = RECYCLER, scrollable = true)
            return when (kind) {
                Kind.HOME -> listOf(list("home"), top(true), bar())
                Kind.SHORTS, Kind.VIEWER -> listOf(reel(), top(false), bar())
                Kind.INBOX -> listOf(list("subs"), top(true), bar())
                Kind.PROFILE -> listOf(list("you"), top(false), bar())
                Kind.USER -> listOf(list("channel"), top(false), bar())
                Kind.SEARCH -> listOf(list("found"), El("search_edit_text", Bounds(154, 97, 1025, 232), cls = EDIT, editable = true), bar())
                // A normal video.
                Kind.CHAT -> listOf(El("watch_player", row(97, 705)), El("watch_panel", row(97, 2400)), El("results.watch", row(705, 2400), *fill("next", 800), id = "results", scrollable = true))
                Kind.COMMENTS -> page(under, under, tab, v) + El("shorts_engagement_panel_top_bar", row(900, 1050))
                else -> error("no such page")
            }
        }
    },
    SNAPCHAT(
        SocialApp.SNAPCHAT, listOf(Kind.EXPLORE, Kind.INBOX, Kind.CAMERA, Kind.HOME, Kind.SHORTS), Kind.INBOX, Kind.CAMERA,
        mapOf(Kind.EXPLORE to Section.SNAPCHAT_MAP, Kind.HOME to Section.SNAPCHAT_STORIES, Kind.SHORTS to Section.SNAPCHAT_SPOTLIGHT, Kind.STORY to Section.SNAPCHAT_DISCOVER, Kind.VIEWER to Section.SNAPCHAT_SPOTLIGHT),
        mapOf(Kind.HOME to listOf(Kind.STORY, Kind.USER), Kind.INBOX to listOf(Kind.CHAT, Kind.SEARCH), Kind.CHAT to listOf(Kind.SHARED, Kind.VIEWER), Kind.SHORTS to listOf(Kind.USER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            val bar = El("snap_bar", row(2211, 2337), *listOf("map", "chat", "camera", "community", "spotlight").mapIndexed { i, name ->
                El("ngs_${name}_icon_container", box(i), cls = GROUP, clickable = true)
            }.toTypedArray(), id = null)
            return when (kind) {
                Kind.EXPLORE -> listOf(El("mapview", row(0, 2211), *fill("pin")), bar)
                Kind.INBOX -> listOf(El("friends", row(200, 2211), *fill("friend"), id = "friends_feed", cls = RECYCLER, scrollable = true), bar)
                Kind.CAMERA -> listOf(El("camera_page", row(0, 2211), *fill("lens")), bar)
                Kind.HOME -> listOf(El("stories_page", row(200, 2211), El("df_large_story", Bounds(0, 300, 500, 900)), *fill("s"), id = null, cls = RECYCLER, scrollable = true), bar)
                Kind.SHORTS -> listOf(El("spotlight_container", SCREEN, *fill("spot")), bar)
                Kind.STORY -> listOf(El("opera_viewer", SCREEN, El("subscribe", Bounds(743, 120, 900, 200), id = "context_chrome_header/chrome_subscribe_button"), *fill("opera")))
                Kind.SHARED -> listOf(El("opera_viewer", SCREEN, *fill("opera")))
                // A Spotlight that was sent, which lies over the chat.
                Kind.VIEWER -> page(Kind.CHAT, under, tab, v) + El("opera_viewer", SCREEN, El("favorite", Bounds(940, 1_200, 1_060, 1_320), clickable = true), *fill("opera"))
                Kind.CHAT -> listOf(El("chat_message_list", row(200, 2100), *fill("message"), cls = RECYCLER, scrollable = true),
                    El("chat_input_text_field", row(2114, 2272), cls = EDIT, editable = true))
                Kind.SEARCH -> listOf(El("search-textfield", row(80, 200), cls = EDIT, editable = true), El("results", row(200, 2300), *fill("found"), scrollable = true))
                Kind.USER -> listOf(El("profile_page", SCREEN, *fill("profile"), id = "unified_profile", scrollable = true))
                else -> error("no such page")
            }
        }
    },
    FACEBOOK(
        SocialApp.FACEBOOK, listOf(Kind.HOME, Kind.SHORTS, null, Kind.EXPLORE, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.FACEBOOK_FEED, Kind.SHORTS to Section.FACEBOOK_REELS, Kind.VIEWER to Section.FACEBOOK_REELS,
            Kind.EXPLORE to Section.FACEBOOK_MARKETPLACE, Kind.STORY to Section.FACEBOOK_STORIES),
        mapOf(Kind.HOME to listOf(Kind.STORY, Kind.VIEWER, Kind.USER, Kind.COMMENTS), Kind.INBOX to listOf(Kind.CHAT), Kind.PROFILE to listOf(Kind.USER),
            Kind.SHORTS to listOf(Kind.USER), Kind.USER to listOf(Kind.CHAT, Kind.VIEWER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            val header = El("fb_header", row(80, 201), id = null)
            val bar = El("fb_tabs", row(201, 322), *listOf("Home", "Reels", "Friends", "Marketplace", "Notifications", "Menu").mapIndexed { i, name ->
                El("fb_tab$i", Bounds(i * 180, 201, i * 180 + 180, 322), id = null, cls = FB_TAB, label = "$name, tab ${i + 1} of 6", selected = tabs[i] == tab, clickable = tabs[i] != tab)
            }.toTypedArray(), id = null)
            fun list(of: String) = El("list.$of", row(80, 2276), *fill(of), id = "list", cls = RECYCLER, scrollable = true)
            val reels = El("fb_reels", row(80, 2150), El("fb_reel", row(81, 2150), *fill("reel"), id = null, cls = BUTTON), id = null, cls = RECYCLER, scrollable = true)
            val seek = El("fb_seek", row(2090, 2150), id = null, cls = "android.widget.SeekBar")
            return when (kind) {
                Kind.HOME -> listOf(El("list.home", row(80, 2276),
                    El("fb_top", row(322, 322), id = null),
                    El("fb_composer", row(322, 498), El("fb_photo", Bounds(22, 355, 132, 465), id = null, cls = BUTTON, clickable = true),
                        El("fb_write_post", Bounds(165, 363, 926, 458), id = null, cls = BUTTON, clickable = true), id = null, cls = GROUP),
                    El("fb_stories", FB_STORIES, El("fb_story_list", FB_STORIES.copy(bottom = FB_STORIES.bottom - 6),
                        El("fb_story0", Bounds(20, 498, 300, 1132), id = null, cls = BUTTON), id = null, cls = RECYCLER, scrollable = true), id = null, cls = GROUP).takeIf { v.stories },
                    *Array(4) { i ->
                        val top = (if (v.stories) FB_STORIES.bottom else FB_STORIES.top) + i * 280
                        El("home$i", row(top, if (i == 3) 2276 else top + 280), *Array(8) { El("home$i.$it", Bounds(20, top + it * 30, 1000, top + 30 + it * 30), id = null, cls = BUTTON) }, id = null, cls = GROUP)
                    }, id = "list", cls = RECYCLER, scrollable = true), header, bar)
                Kind.SHORTS -> listOf(reels, seek, header, bar)
                Kind.VIEWER -> listOf(reels, seek, header)
                Kind.EXPLORE -> listOf(El("market", row(322, 2276), *fill("item"), id = null, cls = RECYCLER, scrollable = true), header, bar)
                Kind.INBOX -> listOf(list("notices"), header, bar)
                Kind.PROFILE -> listOf(list("menu"), header, bar)
                Kind.USER -> listOf(El("fb_profile", row(201, 2276), *fill("person"), id = null, cls = RECYCLER, scrollable = true), header)
                Kind.CHAT, Kind.COMMENTS -> listOf(El("fb_post", row(201, 2100), *fill("comment"), id = null, cls = RECYCLER, scrollable = true),
                    El("fb_write", row(2150, 2276), id = null, cls = EDIT, editable = true))
                Kind.STORY -> listOf(El("fb_bar", row(80, 100), id = null, cls = "android.widget.ProgressBar"), El("fb_story", row(100, 2200), *fill("story"), id = null, cls = "android.view.TextureView"),
                    El("fb_reply", row(2200, 2337), id = null, cls = EDIT, editable = true))
                else -> error("no such page")
            }
        }
    },
    TIKTOK(
        SocialApp.TIKTOK, listOf(Kind.HOME, Kind.EXPLORE, null, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.TIKTOK_FEED, Kind.FOLLOWING to Section.TIKTOK_FEED, Kind.STORY to Section.TIKTOK_LIVE),
        mapOf(Kind.HOME to listOf(Kind.COMMENTS, Kind.USER, Kind.STORY, Kind.SEARCH), Kind.EXPLORE to listOf(Kind.USER), Kind.INBOX to listOf(Kind.CHAT, Kind.STORY),
            Kind.PROFILE to listOf(Kind.SHARED), Kind.CHAT to listOf(Kind.SHARED, Kind.USER), Kind.SEARCH to listOf(Kind.USER, Kind.SHARED), Kind.USER to listOf(Kind.SHARED, Kind.STORY)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            fun main(vararg page: El) = listOf(El("onj", SCREEN, *page, El("tt_tabs", row(2211, 2337), *Array(5) {
                El("tt_tab$it", box(it), id = null, selected = tabs[it] == tab, clickable = true)
            }, id = null, cls = LINEAR), cls = TAB_HOST))
            val video = El("view_pager_layout_wrapper", row(0, 2211), El("player_view", row(0, 2211), *fill("post")))
            fun top(following: Boolean) = El("tt_top", Bounds(147, 132, 933, 284), El("tt_feeds", Bounds(147, 132, 933, 284),
                El("following_tab", Bounds(300, 132, 540, 284), id = null, label = "Following", selected = following, clickable = true),
                El("for_you_tab", Bounds(540, 132, 780, 284), id = null, label = "For You", selected = !following, clickable = true), id = null, cls = LINEAR),
                id = null, cls = "android.widget.HorizontalScrollView", scrollable = true)
            fun list(of: String) = El("list.$of", row(248, 2211), *fill(of), id = "l7b", cls = RECYCLER, scrollable = true)
            return when (kind) {
                Kind.HOME -> main(video, top(false))
                Kind.FOLLOWING -> main(video, top(true))
                Kind.EXPLORE, Kind.INBOX, Kind.PROFILE -> main(list("$kind"))
                Kind.COMMENTS -> main(video, El("tt_comments", row(900, 2000), *fill("comment", 950), cls = RECYCLER, scrollable = true), El("tt_write", row(2000, 2100), id = null, cls = EDIT, editable = true))
                Kind.USER -> listOf(list("person"))
                Kind.CHAT -> listOf(list("message"), El("tt_message", row(2211, 2337), id = null, cls = EDIT, editable = true))
                Kind.SEARCH -> listOf(list("found"), El("tt_search", row(132, 248), id = null, cls = EDIT, editable = true))
                // Only a video from a chat names its sender at the top.
                Kind.SHARED -> listOf(El("viewpager_container", SCREEN,
                    El("view_pager_layout_wrapper", row(0, 2211), El("player_view", row(0, 2211), El("tt_player", row(0, 2211), *fill("post"), id = null, cls = "android.view.TextureView"))),
                    El("tt_sent", row(132, 284),
                        El("tt_back", Bounds(0, 132, 130, 284), id = null, cls = "android.widget.ImageView", clickable = true),
                        El("tt_sender", Bounds(130, 132, 800, 284), El("tt_face", Bounds(140, 150, 250, 260), id = null, cls = "android.widget.ImageView"),
                            El("tt_names", Bounds(260, 150, 780, 260), El("tt_name", Bounds(260, 150, 780, 200), id = null, cls = "android.widget.TextView"), id = null, cls = LINEAR),
                            id = null, cls = LINEAR, clickable = true),
                        El("tt_more", Bounds(950, 132, 1080, 284), id = null, cls = "android.widget.ImageView", clickable = true),
                        id = null, cls = "android.view.ViewGroup").takeIf { under == Kind.CHAT }))
                Kind.STORY -> listOf(El("live", SCREEN, *fill("live"), id = null))
                else -> error("no such page")
            }
        }
    },
    X(
        SocialApp.X, listOf(Kind.HOME, Kind.EXPLORE, Kind.CAMERA, Kind.PROFILE, Kind.INBOX), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.X_HOME, Kind.FOLLOWING to Section.X_HOME),
        mapOf(Kind.HOME to listOf(Kind.COMMENTS, Kind.USER, Kind.VIEWER), Kind.EXPLORE to listOf(Kind.SEARCH, Kind.COMMENTS), Kind.INBOX to listOf(Kind.CHAT),
            Kind.PROFILE to listOf(Kind.COMMENTS), Kind.COMMENTS to listOf(Kind.USER, Kind.VIEWER), Kind.USER to listOf(Kind.COMMENTS), Kind.SEARCH to listOf(Kind.USER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            fun main(vararg page: El?) = listOf(El("MainLanding", SCREEN, *page, El("x_tabs", row(2211, 2337), *Array(5) {
                El("x_tab$it", box(it), id = null, selected = tabs[it] == tab, clickable = true)
            }, id = null)))
            fun timeline(following: Boolean) = El("scaffold_home_tabbed", SCREEN, El("x_list", SCREEN, *fill("post"), id = null, scrollable = true),
                El("x_header", Bounds(0, 0, 1058, 360), El("home_navigation_bar_title", Bounds(304, 103, 778, 240)), El("x_feeds", Bounds(23, 240, 935, 360),
                    El("for_you_tab", Bounds(46, 240, 336, 360), id = null, selected = !following, clickable = true),
                    El("following_tab", Bounds(336, 240, 626, 360), id = null, selected = following, clickable = true), id = null, scrollable = true), id = null))
            fun page(name: String) = El(name, SCREEN, El("list.$name", row(200, 2211), *fill(name), id = null, scrollable = true))
            // The timeline stays behind what is opened from it.
            val behind = if (tab == Kind.HOME) timeline(false) else null
            return when (kind) {
                Kind.HOME -> main(timeline(false))
                Kind.FOLLOWING -> main(timeline(true))
                Kind.EXPLORE -> main(page("ExploreTabbed"))
                Kind.CAMERA -> main(page("Grok"))
                Kind.PROFILE -> main(page("NotificationTabbed"))
                Kind.INBOX -> main(page("RootDm"))
                Kind.COMMENTS -> main(behind, page("PostDetail"))
                Kind.USER -> main(behind, page("UserProfileScreen"))
                Kind.VIEWER -> main(behind, page("MediaGallery"))
                Kind.SEARCH -> main(page("Search"), El("x_search", row(80, 200), id = null, cls = EDIT, editable = true))
                Kind.CHAT -> listOf(page("message_list_v2"), El("x_message", row(2211, 2337), id = null, cls = EDIT, editable = true))
                else -> error("no such page")
            }
        }
    },
    REDDIT(
        SocialApp.REDDIT, listOf(Kind.HOME, Kind.EXPLORE, null, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.REDDIT_HOME, Kind.FOLLOWING to Section.REDDIT_HOME, Kind.VIEWER to Section.REDDIT_VIDEOS, Kind.SHARED to Section.REDDIT_VIDEOS),
        mapOf(Kind.HOME to listOf(Kind.COMMENTS, Kind.VIEWER, Kind.USER), Kind.EXPLORE to listOf(Kind.USER), Kind.INBOX to listOf(Kind.CHAT), Kind.PROFILE to listOf(Kind.COMMENTS),
            Kind.USER to listOf(Kind.COMMENTS, Kind.VIEWER, Kind.SHARED), Kind.COMMENTS to listOf(Kind.USER, Kind.SHARED)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            val bar = El("bottom_nav", row(2178, 2337), *Array(5) { El("rd_tab$it", box(it), id = null, selected = tabs[it] == tab, clickable = true) })
            fun feed(following: Boolean) = listOf(El("home_screen_surface", row(120, 2337), El("feed_lazy_column", row(120, 2337), *fill("post"), scrollable = true)),
                El("home_revamp_m1_app_bar", row(120, 390), El("main_top_app_bar_search", Bounds(180, 126, 900, 270)),
                    El("home_tab_home", Bounds(0, 270, 300, 390), clickable = following), El("following_tab", Bounds(300, 270, 600, 390), id = "home_tab_following", clickable = !following)))
            fun viewer(pager: String) = listOf(El("fbp_screen", SCREEN, El(pager, SCREEN, El("fbp_video", row(110, 2300), *fill("reel")), scrollable = true),
                El("fbp_header", row(130, 240)), El("fbp_comment_footer", row(2250, 2337))))
            fun list(of: String) = El("list.$of", row(200, 2178), *fill(of), id = null, scrollable = true)
            return when (kind) {
                Kind.HOME -> feed(false) + bar
                Kind.FOLLOWING -> feed(true) + bar
                Kind.EXPLORE, Kind.INBOX, Kind.PROFILE -> listOf(list("$kind"), bar)
                Kind.USER -> listOf(El("subreddit_screen_surface", row(120, 2337), El("feed_lazy_column.sub", row(120, 2337), *fill("sub"), id = "feed_lazy_column", scrollable = true)), bar)
                Kind.COMMENTS -> listOf(El("comment_lazy_column", row(120, 2337), *fill("comment"), scrollable = true))
                Kind.VIEWER -> viewer("fbp_vertical_pager")
                Kind.SHARED -> viewer("fbp_horizontal_pager")
                Kind.CHAT -> listOf(list("message"), El("rd_message", row(2178, 2337), id = null, cls = EDIT, editable = true))
                else -> error("no such page")
            }
        }
    },
    THREADS(
        SocialApp.THREADS, listOf(Kind.HOME, Kind.INBOX, null, Kind.EXPLORE, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.THREADS_HOME),
        mapOf(Kind.HOME to listOf(Kind.COMMENTS, Kind.USER), Kind.EXPLORE to listOf(Kind.SEARCH, Kind.USER), Kind.INBOX to listOf(Kind.CHAT), Kind.PROFILE to listOf(Kind.COMMENTS), Kind.SEARCH to listOf(Kind.USER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            val bar = El("tabs_bottom_bar", row(2211, 2337), *listOf("main_feed", "inbox", "compose", "search", "profile").mapIndexed { i, name ->
                El("barcelona_tab_$name", box(i), selected = tabs[i] == tab, clickable = true)
            }.toTypedArray())
            fun page(name: String, vararg more: El) = listOf(El(name, row(100, 2211), *fill(name), *more, scrollable = true), bar)
            return when (kind) {
                Kind.HOME -> listOf(El("MainFeedScreen", SCREEN, El("th_list", SCREEN, *fill("post"), id = null, scrollable = true)), El("main_feed_search_button", Bounds(900, 100, 1040, 230)), bar)
                Kind.INBOX -> page("messages", El("messaging_thread_row", row(400, 500)))
                Kind.EXPLORE -> page("explore", El("BdsSearchBar", row(120, 230)))
                Kind.PROFILE, Kind.USER -> page("ProfileScreen")
                Kind.COMMENTS -> page("PostScreen")
                Kind.SEARCH -> page("found", El("BdsSearchBarInput", row(120, 230), cls = EDIT, editable = true))
                Kind.CHAT -> listOf(El("conversation", row(100, 2200), *fill("message"), scrollable = true), El("messaging_message_box", row(2200, 2337), cls = EDIT, editable = true))
                else -> error("no such page")
            }
        }
    },
    PINTEREST(
        SocialApp.PINTEREST, listOf(Kind.HOME, Kind.EXPLORE, null, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.PINTEREST_HOME, Kind.EXPLORE to Section.PINTEREST_EXPLORE),
        mapOf(Kind.HOME to listOf(Kind.VIEWER), Kind.EXPLORE to listOf(Kind.SEARCH, Kind.VIEWER), Kind.INBOX to listOf(Kind.CHAT, Kind.VIEWER), Kind.PROFILE to listOf(Kind.USER),
            Kind.VIEWER to listOf(Kind.USER, Kind.COMMENTS), Kind.SEARCH to listOf(Kind.VIEWER), Kind.USER to listOf(Kind.VIEWER)),
    ) {
        override fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?> {
            val bar = El("bottom_nav_bar", row(2075, 2337), *listOf("bottom_nav_home_icon", "menu_search", "menu_creation", "menu_notifications", "menu_profile").mapIndexed { i, name ->
                El(name, Bounds(i * 216, 2075, i * 216 + 216, 2232), selected = tabs[i] == tab, clickable = true)
            }.toTypedArray())
            fun list(of: String, top: Int = 380) = El("list.$of", row(top, 2274), *fill(of), id = "recycler_adapter_view", cls = RECYCLER, scrollable = true)
            val feed = listOf(El("home_feed_greeting_header_view", row(128, 254)), El("home_feed_view_pager_tab_layout_container", row(254, 380)),
                El("home_feed_container", row(380, 2274), list("post")))
            val behind = if (tab == Kind.HOME) feed else emptyList()
            return when (kind) {
                Kind.HOME -> feed + bar
                Kind.EXPLORE -> listOf(El("static_search_bar", row(128, 254)), list("idea"), bar)
                Kind.INBOX -> listOf(list("update"), bar)
                Kind.PROFILE -> listOf(El("user_profile", row(128, 380)), list("mine"), bar)
                Kind.USER -> listOf(El("board_host_view_container", row(128, 2274), list("board")), bar)
                Kind.VIEWER -> behind + listOf(El("closeup", SCREEN, El("closeup_back_button", Bounds(20, 120, 140, 240)), *fill("pin"), scrollable = true))
                Kind.COMMENTS -> behind + listOf(El("closeup_back_button", Bounds(20, 120, 140, 240)), El("lego_modal_container", row(900, 2337), *fill("comment", 950), scrollable = true))
                Kind.SEARCH -> listOf(El("fragment_search_content", row(254, 2274), list("found")), bar)
                Kind.CHAT -> listOf(list("message"), El("message_edit_text", row(2211, 2337), cls = EDIT, editable = true))
                else -> error("no such page")
            }
        }
    };

    /** What stays the same for one account or phone. */
    class Variant(val swipeable: Boolean = true, val stories: Boolean = true)

    val suggested get() = when (this) {
        INSTAGRAM -> Section.INSTAGRAM_SUGGESTED; YOUTUBE -> Section.YOUTUBE_SUGGESTED
        TIKTOK -> Section.TIKTOK_SUGGESTED; X -> Section.X_FOR_YOU; REDDIT -> Section.REDDIT_SUGGESTED
        else -> null
    }

    /** Where the pictures of a page to cover are. What lies above and below it belongs to the app's bars. */
    private val pictures: Map<Kind, Bounds> get() = when (this) {
        INSTAGRAM -> mapOf(Kind.HOME to row(279, 2211), Kind.EXPLORE to row(279, 2211))
        YOUTUBE -> mapOf(Kind.HOME to row(367, 2211))
        SNAPCHAT -> mapOf(Kind.HOME to row(200, 2211))
        FACEBOOK -> mapOf(Kind.HOME to row(322, 2276))
        TIKTOK -> mapOf(Kind.HOME to row(284, 2211), Kind.FOLLOWING to row(284, 2211))
        X -> mapOf(Kind.HOME to row(360, 2211), Kind.FOLLOWING to row(360, 2211))
        REDDIT -> mapOf(Kind.HOME to row(390, 2178), Kind.FOLLOWING to row(390, 2178))
        THREADS -> mapOf(Kind.HOME to row(230, 2211))
        PINTEREST -> mapOf(Kind.HOME to row(254, 2075), Kind.EXPLORE to row(380, 2075))
    }

    /** The list of the feed, the row of stories in it and what that belongs to. */
    val feedList get() = when (this) { INSTAGRAM -> "list"; FACEBOOK -> "list.home"; else -> null }
    val trayTop get() = pictures.getValue(Kind.HOME).top
    val tray get() = when (this) { INSTAGRAM -> STORIES; FACEBOOK -> FB_STORIES; else -> null }
    private val traySection get() = if (this == FACEBOOK) Section.FACEBOOK_STORIES else Section.INSTAGRAM_STORIES
    /** What is left of the row in a feed that was [scrolled]. */
    fun trayAt(scrolled: Int): Bounds? = tray?.let { it.copy(top = maxOf(it.top - scrolled, pictures.getValue(Kind.HOME).top), bottom = it.bottom - scrolled) }?.takeIf { it.bottom > it.top }

    /** What must not be seen on this page, or null. */
    fun content(kind: Kind, scrolled: Int = 0, blocked: (Section) -> Boolean): Bounds? {
        val area = pictures[kind] ?: return null
        if (sections[kind]?.let(blocked) != true && !(kind == Kind.HOME && suggested?.let(blocked) == true)) return null
        val row = trayAt(scrolled)?.takeIf { kind == Kind.HOME } ?: return area
        return area.copy(top = if (blocked(traySection)) row.top else row.bottom)
    }

    /** What must stay usable on this page, by name. */
    fun free(kind: Kind, scrolled: Int = 0, blocked: (Section) -> Boolean): List<Pair<String, Bounds>> = when {
        kind == Kind.CHAT || kind == Kind.INBOX -> listOf("MESSAGES" to SCREEN)
        kind == Kind.COMMENTS || kind == Kind.MENU || kind == Kind.FOLLOWING -> emptyList()
        tray != null && kind == Kind.HOME -> listOfNotNull(trayAt(scrolled)?.takeUnless { blocked(traySection) }?.let { "STORIES" to it })
        this == INSTAGRAM && kind == Kind.EXPLORE -> listOf("SEARCH" to row(132, 279))
        kind in sections -> emptyList()
        else -> listOf("ALLOWED PAGE" to SCREEN)
    }

    /** A tab that can't be blocked. */
    val quiet get() = tabs.filterNotNull().last { it !in sections }

    /** The section of a short video that someone sent, and its page. The other apps have no chats with videos. */
    val sent get() = when (this) { INSTAGRAM -> Section.INSTAGRAM_REELS; TIKTOK -> Section.TIKTOK_FEED; SNAPCHAT -> Section.SNAPCHAT_SPOTLIGHT; else -> null }
    val sentKind get() = if (this == SNAPCHAT) Kind.VIEWER else Kind.SHARED

    abstract fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?>

    /** Pages that are an activity of their own, with another window. */
    val ownWindow get() = when (this) { FACEBOOK, TIKTOK -> setOf(Kind.STORY); INSTAGRAM -> setOf(Kind.MENU); else -> emptySet() }
    fun classOf(kind: Kind) = when {
        this == FACEBOOK && kind == Kind.STORY -> "com.facebook.stories.viewer.activity.StoryViewerActivity"
        this == TIKTOK && kind == Kind.STORY -> "com.ss.android.ugc.aweme.live.LivePlayActivity"
        else -> "MainActivity"
    }
    /** Pages on which a video plays. */
    val playing get() = setOf(Kind.SHORTS, Kind.VIEWER, Kind.STORY, Kind.SHARED) + when (this) {
        TIKTOK -> setOf(Kind.HOME, Kind.FOLLOWING)
        INSTAGRAM, FACEBOOK -> setOf(Kind.HOME)
        else -> emptySet()
    }
}
