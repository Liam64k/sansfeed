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
    /** Instagram's way from the suggested feed to the one of people you follow. */
    MENU, FOLLOWING,
}

private const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
private const val EDIT = "android.widget.EditText"
private const val BUTTON = "android.widget.Button"
private const val GROUP = "android.view.ViewGroup"
private const val FB_TAB = "android.app.ActionBar\$Tab"
private fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)
private fun box(i: Int) = Bounds(i * 216, 2211, i * 216 + 216, 2337)
private fun fill(of: String, top: Int = 400) = Array(40) { El("$of$it", Bounds(20, top + it * 10, 200, top + 10 + it * 10), id = null) }

/** The shapes are those of the rule tests in core, which follow real pages. */
internal enum class Model(
    val app: SocialApp,
    val tabs: List<Kind?>,
    /** Where the app's Home button leads, which page it opens on, and where Back ends before it closes the app. */
    val home: Kind, val start: Kind,
    val sections: Map<Kind, Section>,
    val button: Pair<Section, Kind>,
    val opens: Map<Kind, List<Kind>>,
) {
    INSTAGRAM(
        SocialApp.INSTAGRAM, listOf(Kind.HOME, Kind.SHORTS, Kind.INBOX, Kind.EXPLORE, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.INSTAGRAM_FEED, Kind.SHORTS to Section.INSTAGRAM_REELS, Kind.VIEWER to Section.INSTAGRAM_REELS,
            Kind.SHARED to Section.INSTAGRAM_REELS, Kind.STORY to Section.INSTAGRAM_STORIES, Kind.EXPLORE to Section.INSTAGRAM_EXPLORE),
        Section.INSTAGRAM_REELS_BUTTON to Kind.SHORTS,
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
                    El("menu$it", Bounds(300, 279 + 120 * it, 780, 399 + 120 * it), id = "context_menu_item", cls = BUTTON, label = "row $it", clickable = true)
                }))
                Kind.FOLLOWING -> feed(El("action_bar_button_back", Bounds(0, 132, 147, 279)), El("title_text", Bounds(300, 150, 700, 260), label = "Following")) + bar(tab)
                Kind.CAMERA -> error("no such page")
            }
        }
    },
    YOUTUBE(
        SocialApp.YOUTUBE, listOf(Kind.HOME, Kind.SHORTS, null, Kind.INBOX, Kind.PROFILE), Kind.HOME, Kind.HOME,
        mapOf(Kind.HOME to Section.YOUTUBE_HOME, Kind.SHORTS to Section.YOUTUBE_SHORTS, Kind.VIEWER to Section.YOUTUBE_SHORTS),
        Section.YOUTUBE_SHORTS_BUTTON to Kind.SHORTS,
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
        mapOf(Kind.EXPLORE to Section.SNAPCHAT_MAP, Kind.HOME to Section.SNAPCHAT_STORIES, Kind.SHORTS to Section.SNAPCHAT_SPOTLIGHT, Kind.STORY to Section.SNAPCHAT_DISCOVER),
        Section.SNAPCHAT_SPOTLIGHT_BUTTON to Kind.SHORTS,
        mapOf(Kind.HOME to listOf(Kind.STORY, Kind.USER), Kind.INBOX to listOf(Kind.CHAT, Kind.SEARCH), Kind.CHAT to listOf(Kind.SHARED), Kind.SHORTS to listOf(Kind.USER)),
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
        Section.FACEBOOK_REELS_BUTTON to Kind.SHORTS,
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
                Kind.HOME -> listOf(list("home"), header, bar)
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
    };

    /** What stays the same for one account or phone. */
    class Variant(val swipeable: Boolean = true)

    val suggested get() = when (this) { INSTAGRAM -> Section.INSTAGRAM_SUGGESTED; YOUTUBE -> Section.YOUTUBE_SUGGESTED; else -> null }

    abstract fun page(kind: Kind, under: Kind, tab: Kind, v: Variant): List<El?>

    /** Pages that are an activity of their own, with another window. */
    val ownWindow get() = when (this) { FACEBOOK -> setOf(Kind.STORY); INSTAGRAM -> setOf(Kind.MENU); else -> emptySet() }
    fun classOf(kind: Kind) = if (this == FACEBOOK && kind == Kind.STORY) "com.facebook.stories.viewer.activity.StoryViewerActivity" else "MainActivity"
}
