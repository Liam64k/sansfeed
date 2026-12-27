package app.dimmer.lab

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

internal const val STORY = "com.facebook.stories.viewer.activity.StoryViewerActivity"
internal const val LIVE = "com.ss.android.ugc.aweme.live.LivePlayActivity"
/** Pages that the real app opens in an activity of its own, by the class it is recognised by. */
internal val ownActivity = mapOf("facebook stories" to STORY, "tiktok live" to LIVE)
internal val sections = mapOf(
    "instagram" to listOf("feed", "following", "explore", "reels", "viewer", "stories", "next", "shared"),
    "facebook" to listOf("feed", "reels", "stories", "marketplace"),
    "youtube" to listOf("home", "subscriptions", "shorts"),
    "tiktok" to listOf("feed", "following", "live"),
    "snapchat" to listOf("stories", "spotlight", "discover", "map"),
    "x" to listOf("home", "for_you"),
    "reddit" to listOf("home", "following", "videos"),
    "pinterest" to listOf("home", "explore"),
    "threads" to listOf("home"),
)
/** The suggested feed of each app, and the page of people you follow that a tab or menu on it switches to. */
internal val following = mapOf(
    "instagram" to ("feed" to "following"),
    "youtube" to ("home" to "subscriptions"),
    "tiktok" to ("feed" to "following"),
    "x" to ("for_you" to "home"),
    "reddit" to ("home" to "following"),
)
/** Pages that are never blocked. A Reel from a friend is, but not a photo or an ordinary video in a chat. */
internal fun safePages(app: String) = listOf("messages", "conversation", "search", "profile", "comments", "draft") +
    if (app == "instagram") listOf("photo", "video") else listOf("shared")

/** The bar of the apps that switch its pages without opening a new activity. Only writing a post opens over them. */
internal val tabPages = mapOf(
    "instagram" to listOf("feed", "reels", "messages", "explore", "profile"),
    "facebook" to listOf("feed", "reels", "marketplace", "messages", "draft", "profile"),
    "youtube" to listOf("home", "shorts", "draft", "subscriptions", "profile"),
    "snapchat" to listOf("map", "messages", "draft", "stories", "spotlight"),
)
/** What the Home button in that bar opens. */
internal val homePages = mapOf("instagram" to "feed", "facebook" to "feed", "youtube" to "home", "snapchat" to "messages")
/**
 * Light and dark. Dimmer only takes a colour with every channel from 225 or up to 64 for an app's background, and each
 * is more than 6 away from what Dimmer uses before it has seen the app. So a cover in it was coloured after the app.
 */
private val backgrounds = mapOf(
    "instagram" to (0xfff6e4ec to 0xff3a1f2d),
    "youtube" to (0xfffae8e2 to 0xff3c241c),
    "tiktok" to (0xffe2f4f1 to 0xff16393a),
    "facebook" to (0xffe2ebfa to 0xff1a2a40),
    "snapchat" to (0xfffaf6e1 to 0xff383410),
    "x" to (0xffe4eff5 to 0xff1e2f3a),
    "reddit" to (0xfffcebe1 to 0xff402810),
    "pinterest" to (0xfff5e3e1 to 0xff3e1a1a),
    "threads" to (0xffeae5f5 to 0xff2a263e),
)

internal fun route(context: Context, page: String): Intent {
    val own = ownActivity["${context.packageName.substringAfterLast('.')} $page"]
    return Intent().setClassName(context, own ?: LabActivity::class.java.name)
        .putExtra("screen", page)
}

open class LabActivity : Activity() {
    private val app by lazy { packageName.substringAfterLast('.') }
    internal var page = ""
        private set
    /** The buttons in the app's own bar, by the page each opens. */
    internal val barButtons = ConcurrentHashMap<String, View>()
    /** What has to be blank when this feed is blocked: everything between the app's own bars. */
    internal val feedParts = CopyOnWriteArrayList<View>()
    /** Something to press in the bar at the top. */
    @Volatile internal var topButton: View? = null
        private set
    /** The tab that was pressed last. A page opened in another way leaves the tab as it was. */
    private var activeTab: String? = null
    private var menu: PopupWindow? = null

    private fun requestedPage(): String {
        val requested = intent.getStringExtra("screen")
        return when {
            javaClass.name == STORY -> "stories"
            javaClass.name == LIVE -> "live"
            requested != null && (requested in sections.getValue(app) || requested in safePages(app) ||
                (app == "instagram" && requested == "keyboard")) -> requested
            else -> "menu"
        }
    }
    private val font by lazy { Typeface.createFromAsset(assets, "google_sans_flex.ttf") }
    internal val dark by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val ink get() = if (dark) 0xfff2f2f2.toInt() else 0xff000000.toInt()
    internal val background by lazy { backgrounds.getValue(app).let { (light, night) -> if (dark) night else light }.toInt() }
    /** Posts, so that a feed that isn't covered never looks blank. */
    private val panel by lazy { ColorUtils.blendARGB(background, ink, 0.15f) }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private val bar get() = dp(52)
    private var focusField: EditText? = null
    /** Once it was up, closing it is up to the tester. */
    private var keyboardWasUp = false
    private var opening = false

    internal fun open(destination: String, byTab: Boolean = false) = pressed(destination) {
        if (destination == page || opening) return@pressed
        // Real apps switch between these without opening anything new.
        val feeds = following[app]?.toList().orEmpty()
        val switches = byTab && destination != "draft" && destination in tabPages[app].orEmpty()
        if (switches) activeTab = destination
        if (switches || page in feeds && destination in feeds) return@pressed show(destination)
        opening = true
        startActivity(route(this, destination))
        if (page == "shared" && destination == "next") finish()
    }

    private fun pressed(name: String, act: () -> Unit) {
        LabLog.pressed = name
        if (!LabLog.holdStill) act()
    }

    override fun onResume() {
        super.onResume()
        opening = false
        LabLog.shown(page)
    }

    override fun onPause() {
        LabLog.closed()
        super.onPause()
    }

    // Light and dark start the activity again.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("page", page)
        outState.putString("tab", activeTab)
    }

    // Native IDs keep the Lab package. Compose semantics publish the exact bare string.
    private fun <T : View> T.mark(name: String? = null): T = apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        if (name != null) {
            val bare = app == "x" || (app == "reddit" && name != "search") ||
                (app == "threads" && name != "compose_view") || name == "search-textfield"
            if (bare || name.contains(":id/")) {
                val original = accessibilityDelegate
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        if (original != null) original.onInitializeAccessibilityNodeInfo(host, info)
                        else super.onInitializeAccessibilityNodeInfo(host, info)
                        info.viewIdResourceName = name
                    }
                }
            } else {
                id = if (name == "list" && app == "facebook") android.R.id.list
                    else resources.getIdentifier(name, "id", packageName).also { check(it != 0) { name } }
            }
        }
    }

    private fun <T : View> T.inFeed(): T = apply { feedParts += this }
    private fun <T : View> T.atTop(): T = apply { topButton = this }

    private fun column(name: String? = null) = LinearLayout(this).mark(name).apply {
        orientation = LinearLayout.VERTICAL
    }
    private fun LinearLayout.fill(view: View) = addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
    private fun LinearLayout.strip(view: View) = addView(view, -1, bar)
    private fun frame(child: View, name: String? = null) = FrameLayout(this).mark(name).apply {
        addView(child, -1, -1)
    }
    private fun label(title: String, name: String? = null, to: String? = null) =
        TextView(this).mark(name).apply {
            text = title.replace('_', ' ').replaceFirstChar { it.uppercase() }
            typeface = font
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(ink)
            if (to != null) setOnClickListener { open(to) }
        }

    private fun field(name: String? = null, keyboard: Boolean = false) = EditText(this).mark(name).apply {
        typeface = font
        setTextColor(ink)
        setSingleLine()
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        // No text is retained or displayed, even if a tester types into the IME.
        filters = arrayOf(android.text.InputFilter.LengthFilter(0))
        if (keyboard) focusField = this
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val editor = focusField ?: return
        focusField = null
        editor.requestFocus()
        askForKeyboard(editor, tries = 10)
    }

    /** Android ignores the request while the keyboard is still starting. */
    private fun askForKeyboard(editor: EditText, tries: Int) {
        editor.post { if (!keyboardWasUp) getSystemService(InputMethodManager::class.java)?.showSoftInput(editor, 0) }
        editor.postDelayed({
            if (Build.VERSION.SDK_INT >= 30 && !keyboardWasUp && tries > 1 && editor.hasWindowFocus()) askForKeyboard(editor, tries - 1)
        }, 700)
    }

    private fun rows(name: String? = null, item: String? = null, fullPage: Boolean = false) =
        RecyclerView(this).mark(name).apply {
            setBackgroundColor(panel)
            layoutManager = LinearLayoutManager(context)
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = 24
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val child = if (fullPage) Button(context, null, 0).mark().apply {
                        text = "Reels"
                        typeface = font
                        setTextColor(ink)
                        gravity = Gravity.CENTER
                        setOnClickListener { open("comments") }
                    } else label(if (item == "df_large_story") "Story" else "Post", item, "comments")
                    child.layoutParams = RecyclerView.LayoutParams(-1, if (fullPage) -1 else dp(144))
                    return object : RecyclerView.ViewHolder(child) {}
                }
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
            }
        }

    /** The two items under Instagram's title, in a window of their own. */
    private fun openMenu(under: View) {
        val items = column("context_menu_options_list").apply {
            setBackgroundColor(panel)
            for (item in listOf("following", "favorites")) strip(label(item, "context_menu_item").apply {
                setOnClickListener { menu?.dismiss(); menu = null; if (item == "following") open(item) }
            })
        }
        menu = PopupWindow(items, dp(220), -2, true).apply { showAsDropDown(under) }
    }

    override fun onDestroy() {
        menu?.dismiss()
        super.onDestroy()
    }

    private fun tabs(destinations: List<String>, active: String = page, name: String? = null) =
        LinearLayout(this).mark(name).apply {
            destinations.forEach { target ->
                val resource = when (app) {
                    "instagram" -> mapOf("feed" to "feed_tab", "reels" to "clips_tab", "messages" to "direct_tab",
                        "explore" to "search_tab", "profile" to "profile_tab")[target]
                    "snapchat" -> when (target) {
                        "messages" -> "ngs_chat_icon_container"
                        "stories" -> "ngs_community_icon_container"
                        "spotlight" -> "ngs_spotlight_icon_container"
                        "map" -> "ngs_map_icon_container"
                        else -> null
                    }
                    "pinterest" -> mapOf("home" to "bottom_nav_home_icon", "explore" to "menu_search")[target]
                    "threads" -> if (target == "home") "barcelona_tab_main_feed" else null
                    else -> null
                }
                val tab = if (app == "facebook") object : TextView(context) {
                    override fun getAccessibilityClassName(): CharSequence = View::class.java.name
                }.mark().apply {
                    text = if (target == "messages") "Inbox" else target.replaceFirstChar { it.uppercase() }
                    textSize = 13f
                    typeface = font
                    setTextColor(ink)
                    gravity = Gravity.CENTER
                    contentDescription = target.replaceFirstChar { it.uppercase() }
                } else label(if (target == "messages") "Inbox" else target, resource, target).apply {
                    textSize = 13f
                    if (app == "youtube") contentDescription = target.replaceFirstChar { it.uppercase() }
                }
                tab.setOnClickListener { open(target, byTab = true) }
                barButtons[target] = tab
                tab.isSelected = target == active && app != "snapchat"
                // Not by another background: the bars have the app's own colour everywhere.
                if (tab.isSelected) tab.setTypeface(font, Typeface.BOLD)
                addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
            }
        }

    /** Instagram puts accounts to follow between the stories. */
    private fun stories() = LinearLayout(this).mark("reels_tray_container").apply {
        setBackgroundColor(panel)
        for (account in listOf("Your story", "Friend", "Someone\nSuggested for you")) {
            addView(label(account, to = "stories"), LinearLayout.LayoutParams(0, -1, 1f))
        }
    }

    private fun instagram() = column(if (page == "stories") "reel_viewer_root" else null).apply {
        when (page) {
            "stories" -> {
                strip(label("Stories", "reel_viewer_header_container"))
                fill(label("Story", "reel_viewer_media_container"))
                strip(label("Reply", "message_composer_container", "conversation"))
            }
            "feed", "following" -> fill(column("sticky_header_list").apply {
                strip(frame(if (page == "feed") label("Instagram", "action_bar_title_view").apply {
                    setOnClickListener { pressed("title") { openMenu(this) } }
                }.atTop() else label("Following", "title_text"), "main_feed_action_bar"))
                addView(stories().inFeed(), -1, bar * 2)
                fill(rows("list").inFeed())
            })
            "explore", "search" -> {
                strip(frame(if (page == "search") field("action_bar_search_edit_text")
                    else label("Search", "action_bar_search_edit_text", "search").atTop(), "explore_action_bar"))
                if (page == "search") strip(label("Back", "action_bar_button_back").apply {
                    setOnClickListener { finish() }
                })
                fill(rows("recycler_view", "grid_card_layout_container").inFeed())
            }
            else -> {
                strip(label("Reels", "clips_viewer_action_bar"))
                val shared = page == "shared"
                if (shared) {
                    strip(label("From messages", "sender_username_or_fullname"))
                    strip(label("Reply", "reel_viewer_message_composer"))
                }
                if (page == "next") strip(label("Suggested", "suggested_title"))
                val video = label(if (shared) "Next video" else "Video", "clips_video_container",
                    if (shared) "next" else "comments")
                val pager = ScrollView(context).mark("clips_viewer_view_pager").apply {
                    addView(video, -1, -2)
                    video.minHeight = resources.displayMetrics.heightPixels * 2
                    video.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    video.setPadding(0, bar, 0, 0)
                    if (shared) setOnScrollChangeListener { _, _, y, _, _ -> if (y > dp(64)) open("next") }
                }
                if (page == "keyboard") {
                    // Sender and sheet disappear. Keep the pager full height behind the raised composer.
                    fill(frame(pager).apply {
                        addView(field("comment_composer_text_view", true),
                            FrameLayout.LayoutParams(-1, bar, Gravity.CENTER_VERTICAL))
                    })
                } else {
                    // Home and the tabs lie in a pager of their own. A Reel from a message doesn't.
                    fill(if (page == "reels") frame(pager, "swipeable_tab_view_pager") else pager)
                    if (page == "comments") strip(label("Comments", "bottom_sheet_container"))
                    if (page != "reels" && page != "next") strip(label("Comment", "comment_composer_text_view",
                        if (shared) "keyboard" else "comments"))
                }
            }
        }
        if (page in listOf("feed", "following", "explore", "search", "reels")) {
            strip(tabs(tabPages.getValue(app),
                when (page) { "search" -> "explore"; "following" -> "feed"; else -> page }, "tab_bar"))
        }
    }

    private fun facebook() = column().apply {
        if (page == "stories") {
            strip(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).mark().apply { progress = 40 })
            fill(label("Story"))
            strip(field())
        } else {
            strip(frame(label("Search", to = "search").atTop()))
            val reel = page == "reels" || page == "comments"
            val body = frame(rows(if (reel) null else "list", fullPage = reel))
            if (reel) body.addView(SeekBar(context).mark(), FrameLayout.LayoutParams(-1, bar, Gravity.BOTTOM))
            if (page == "comments") body.addView(field(), FrameLayout.LayoutParams(-1, bar, Gravity.CENTER))
            fill(body.inFeed())
            strip(tabs(tabPages.getValue(app)))
        }
    }

    /**
     * As in the newest version: the list goes on under every bar, with tabs above it. Only for looking at, with
     * `am start -n app.dimmer.lab.youtube/app.dimmer.lab.LabActivity --es screen home --es player bottom`, or top or none.
     */
    private fun newYoutubeHome(player: String) = frame(rows("results")).apply {
        addView(column().apply {
            strip(frame(label("Home", "youtube_logo"), "toolbar_container").apply { setBackgroundColor(this@LabActivity.background) })
            strip(frame(LinearLayout(context).mark().apply {
                for ((i, name) in listOf("Home", "Subs", "Music", "Live").withIndex()) addView(label(name, "tabs_bar_text_tab_view").apply {
                    contentDescription = name
                    isSelected = i == 0
                    setOnClickListener { }
                }, LinearLayout.LayoutParams(0, -1, 1f))
            }, "tabs_bar").apply { setBackgroundColor(this@LabActivity.background) })
            addView(View(context), LinearLayout.LayoutParams(-1, 0, 1f))
            strip(frame(tabs(tabPages.getValue(app)), "pivot_bar").apply { setBackgroundColor(this@LabActivity.background) })
        }, -1, -1)
        if (player == "none") return@apply
        addView(label("Small player", "watch_player").apply {
            setTextColor(0xffffffff.toInt())
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xff303030.toInt()); cornerRadius = dp(12).toFloat() }
            // A press moves it to the other end, and a long one closes it.
            setOnClickListener {
                layoutParams = (layoutParams as FrameLayout.LayoutParams).apply { gravity = gravity xor Gravity.TOP xor Gravity.BOTTOM }
            }
            setOnLongClickListener { visibility = View.GONE; true }
        }, FrameLayout.LayoutParams(dp(198), dp(111), Gravity.END or if (player == "top") Gravity.TOP else Gravity.BOTTOM).apply {
            marginEnd = dp(8)
            topMargin = dp(150)
            bottomMargin = dp(60)
        })
    }

    private fun youtube(): View = intent.getStringExtra("player")?.takeIf { page == "home" }?.let(::newYoutubeHome) ?: column().apply {
        strip(frame(label("Home", "youtube_logo", "search").atTop(), "toolbar_container"))
        if (page == "home" || page == "subscriptions") fill(rows("results").inFeed())
        else {
            fill(frame(label("Shorts", "reel_player_page_container", "comments"), "reel_recycler"))
            if (page == "comments") strip(label("Comments", "engagement_panel_title_header"))
        }
        strip(frame(tabs(tabPages.getValue(app)), "pivot_bar"))
    }

    @Suppress("DEPRECATION")
    private fun tiktok() = TabHost(this).mark().apply {
        addView(column().apply {
            strip(HorizontalScrollView(context).mark().apply {
                addView(LinearLayout(context).mark().apply {
                    for ((title, target) in listOf("Friends" to null, "Following" to "following", "For you" to "feed")) {
                        addView(label(title, to = target).apply {
                            if (target == "following") atTop()
                            contentDescription = title
                            isSelected = target == if (this@LabActivity.page == "following") "following" else "feed"
                        }, resources.displayMetrics.widthPixels / 3, -1)
                    }
                }, -2, -1)
            })
            fill(frame(label("Video", "player_view", "comments"), "view_pager_layout_wrapper").inFeed().apply {
                setBackgroundColor(panel)
            })
            if (page == "comments") strip(field())
            strip(tabs(listOf("feed", "search", "draft", "messages", "profile"), "feed"))
        }, -1, -1)
    }

    private fun snapchat() = column().apply {
        if (page == "stories") fill(rows(item = "df_large_story").inFeed())
        else if (page == "map") fill(label("Map", "mapview"))
        else if (page == "discover") {
            // Aapt doesn't take a slash in a name.
            strip(label("Subscribe", "app.dimmer.lab.snapchat:id/context_chrome_header/chrome_subscribe_button"))
            fill(label("Video", "opera_viewer"))
            return@apply
        } else fill(frame(label("Video", "opera_viewer", "comments"), "spotlight_container"))
        strip(tabs(tabPages.getValue(app)))
    }

    private fun timeline() = column("MainLanding").apply {
        strip(label("Home", "home_navigation_bar_title"))
        fill(column("scaffold_home_tabbed").apply {
            // In the real app the row itself scrolls and holds its tabs directly, and the open one can't be pressed.
            val choices = LinearLayout(context).mark().apply {
                accessibilityDelegate = object : View.AccessibilityDelegate() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.isScrollable = true
                    }
                }
            }
            listOf("for_you", "home").forEach { choice ->
                val title = if (choice == "home") "Following" else "For you"
                val option = frame(label(title).apply { contentDescription = title }).apply {
                    isSelected = page == choice
                    if (!isSelected) {
                        setOnClickListener { open(choice) }
                        atTop()
                    }
                }
                choices.addView(option, LinearLayout.LayoutParams(0, -1, 1f))
            }
            strip(choices)
            fill(rows().inFeed())
        })
        strip(tabs(listOf("home", "search", "draft", "profile", "messages"), "home"))
    }

    private fun reddit() = column(if (page == "home" || page == "following") null else "fbp_screen").apply {
        if (page == "home" || page == "following") {
            strip(label("Search", "home_revamp_m1_app_bar", "search").atTop())
            strip(LinearLayout(context).mark("home_tab_bar").apply {
                for (target in listOf("home", "following")) {
                    val tab = frame(label(if (target == "home") "For you" else "Following"), "home_tab_$target")
                    if (this@LabActivity.page != target) tab.setOnClickListener { open(target) }
                    addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
                }
            })
            fill(frame(rows("feed_lazy_column"), "home_screen_surface").inFeed())
            strip(tabs(listOf("home", "videos", "draft", "messages", "profile"), "home", "bottom_nav"))
        } else {
            strip(label("Video", "fbp_header"))
            val video = frame(label("Video", "content_video_view", "comments"), "fbp_video")
            fill(frame(video, if (page == "shared") "fbp_horizontal_pager" else "fbp_vertical_pager"))
            strip(label("Comments", "fbp_comment_footer", "comments"))
        }
    }

    private fun pinterest() = column().apply {
        if (page == "explore") {
            strip(label("Search", "static_search_bar", "search").atTop())
            fill(rows().inFeed())
            strip(tabs(listOf("home", "explore", "draft", "messages", "profile"), name = "bottom_nav_bar"))
            return@apply
        }
        strip(label("Home", "home_feed_greeting_header_view", "search").atTop())
        strip(label("Topics", "home_feed_view_pager_tab_layout_container").inFeed())
        fill(rows("home_feed_container").inFeed())
        strip(tabs(listOf("home", "explore", "draft", "messages", "profile"), "home", "bottom_nav_bar"))
    }

    private fun sharedVideo(): View = when (app) {
        "instagram" -> instagram()
        "reddit" -> reddit()
        "x" -> frame(label("Video", "ImmersiveVideo"), "VideoTab")
        "youtube" -> label("Video", "watch_player")
        "snapchat" -> label("Video", "opera_viewer")
        "tiktok" -> frame(label("Video", "view_pager_layout_wrapper"), "viewpager_container")
        "pinterest" -> column().apply {
            strip(label("Back", "closeup_back_button").apply { setOnClickListener { finish() } })
            fill(label("Video"))
        }
        else -> label("Video")
    }

    private fun safe(): View {
        if (page == "shared") return sharedVideo()
        if (page == "photo" || page == "video") return column().apply {
            strip(label("Back").apply { setOnClickListener { finish() } })
            // Names from posts. No public capture shows what Instagram opens here.
            fill(frame(label(page, if (page == "photo") "zoomable_view_container" else "video_container"), "media_group"))
        }
        if (app == "instagram" && page == "search") return instagram()
        if (page == "comments") when (app) {
            "instagram" -> return instagram()
            "facebook" -> return facebook()
            "youtube" -> return youtube()
            "tiktok" -> return tiktok()
        }
        val marker = when (app) {
            "instagram" -> mapOf("messages" to "direct_inbox_action_bar", "conversation" to "direct_thread_header",
                "profile" to "profile_header_metrics_full_width", "draft" to "new_post_title")
            "snapchat" -> mapOf("draft" to "preview_frame")
            "x" -> mapOf("search" to "Search", "profile" to "UserProfileScreen", "comments" to "PostDetail")
            "reddit" -> mapOf("comments" to "comment_lazy_column")
            "pinterest" -> mapOf("search" to "search_landing_bundle", "profile" to "user_profile",
                "comments" to "draggable_sheet")
            "threads" -> mapOf("messages" to "messaging_thread_row", "profile" to "ProfileScreen",
                "draft" to "new_thread_screen_composer")
            else -> emptyMap()
        }[page]
        val foreground = column().apply {
            strip(label(page, marker).apply { setBackgroundColor(panel) })
            when (page) {
                "messages" -> {
                    strip(label("Open conversation", to = "conversation"))
                    strip(label("Open shared video", to = "shared"))
                    if (app == "instagram") for (media in listOf("photo", "video")) strip(label("Open $media", to = media))
                }
                "conversation" -> {
                    val list = mapOf("instagram" to "message_list", "snapchat" to "chat_message_list")[app]
                    fill(label("Open shared video", list, "shared"))
                    strip(field(mapOf("instagram" to "row_thread_composer_edittext", "snapchat" to "chat_input_text_field",
                        "threads" to "messaging_message_box", "pinterest" to "com.pinterest.conversation:id/message_edit_text")[app], true))
                }
                "search" -> strip(field(mapOf("youtube" to "search_edit_text", "snapchat" to "search-textfield",
                    "reddit" to "search", "threads" to "BdsSearchBarInput", "pinterest" to "view_typeahead_search_bar_container")[app]))
                "comments" -> strip(label("Reply", to = "conversation"))
                "draft" -> {
                    strip(field())
                    strip(label("Post draft", if (app == "snapchat") "send_to_send_button" else null).apply {
                        setOnClickListener { finish() }
                    })
                }
                "profile" -> strip(label("Posts", to = "comments"))
            }
        }
        val background = when {
            app == "x" && marker != null -> timeline()
            app == "pinterest" && marker != null -> pinterest()
            app == "reddit" && page == "comments" -> column().apply {
                fill(frame(rows("feed_lazy_column"), "home_screen_surface"))
            }
            app == "instagram" && page != "conversation" -> column().apply {
                fill(frame(rows("list"), "sticky_header_list"))
                strip(tabs(tabPages.getValue(app), activeTab ?: "feed", "tab_bar"))
            }
            // The bar stays under every page that one of its buttons opens.
            page != "draft" && page in tabPages[app].orEmpty() -> return column().apply {
                fill(foreground)
                strip(if (app == "youtube") frame(tabs(tabPages.getValue(app)), "pivot_bar") else tabs(tabPages.getValue(app)))
            }
            else -> null
        }
        if (background == null) return foreground
        return frame(background).apply {
            foreground.setBackgroundColor(panel)
            addView(foreground, -1, bar * 4)
        }
    }

    private fun content(): View = when (page) {
        "menu" -> ScrollView(this).apply {
            addView(column().apply {
                strip(label(getString(R.string.lab_name)).apply { textSize = 24f })
                // As full as a real page. Dimmer takes an emptier one for a start screen and never presses Back to it.
                repeat(3) {
                    strip(LinearLayout(context).mark().apply {
                        repeat(8) { addView(label("Post"), LinearLayout.LayoutParams(0, -1, 1f)) }
                    })
                }
                (sections.getValue(app) + safePages(app)).forEach { strip(label(it, to = it)) }
            })
        }
        in safePages(app) -> safe()
        else -> when (app) {
            "instagram" -> instagram()
            "facebook" -> facebook()
            "youtube" -> youtube()
            "tiktok" -> if (page == "live") label("Live video") else tiktok()
            "snapchat" -> snapchat()
            "x" -> timeline()
            "reddit" -> reddit()
            "pinterest" -> pinterest()
            else -> frame(column().apply {
                fill(frame(rows(), "MainFeedScreen").inFeed())
                strip(tabs(listOf("home", "search", "draft", "messages", "profile"), name = "tabs_bottom_bar"))
            }, "compose_view")
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getString("page") ?: requestedPage()
        activeTab = savedInstanceState?.getString("tab")
        val own = ownActivity["$app $page"]
        if (own != null && javaClass.name != own) {
            startActivity(route(this, page))
            finish()
            return
        }
        if (page == "keyboard") window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.decorView.systemUiVisibility = if (dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        show(page)
    }

    private fun show(destination: String) {
        page = destination
        barButtons.clear()
        feedParts.clear()
        topButton = null
        val root = frame(content()).apply {
            contentDescription = "Lab $page"
            setBackgroundColor(this@LabActivity.background)
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30 && insets.isVisible(WindowInsets.Type.ime())) keyboardWasUp = true
                val safe = if (page == "keyboard") insets.stableInsets else insets.systemWindowInsets
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        setContentView(root)
        LabLog.shown(page)
    }
}
