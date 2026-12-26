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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt

internal const val STORY = "com.facebook.stories.viewer.activity.StoryViewerActivity"
internal val sections = mapOf(
    "instagram" to listOf("feed", "explore", "reels", "viewer", "stories", "next"),
    "facebook" to listOf("feed", "reels", "stories"),
    "youtube" to listOf("home", "shorts"),
    "tiktok" to listOf("feed"),
    "snapchat" to listOf("stories", "spotlight"),
    "x" to listOf("home", "for_you"),
    "reddit" to listOf("home", "videos"),
    "pinterest" to listOf("home"),
    "threads" to listOf("home"), // Negative control. No rule.
)
internal val safePages = listOf("messages", "conversation", "search", "profile", "comments", "draft", "shared")

internal fun route(context: Context, page: String): Intent {
    val story = context.packageName == "app.dimmer.lab.facebook" && page == "stories"
    return Intent().setClassName(context, if (story) STORY else LabActivity::class.java.name)
        .putExtra("screen", page)
}

open class LabActivity : Activity() {
    private val app by lazy { packageName.substringAfterLast('.') }
    internal val page by lazy {
        val requested = intent.getStringExtra("screen")
        when {
            javaClass.name == STORY -> "stories"
            requested != null && (requested in sections.getValue(app) || requested in safePages ||
                (app == "instagram" && requested == "keyboard")) -> requested
            else -> "menu"
        }
    }
    private val font by lazy { Typeface.createFromAsset(assets, "google_sans_flex.ttf") }
    private val dark by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val ink get() = if (dark) 0xfff2f2f2.toInt() else 0xff000000.toInt()
    private val panel get() = if (dark) 0xff1a1a1a.toInt() else 0xfff1f1f1.toInt()
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private val bar get() = dp(52)
    private var focusField: EditText? = null
    /** Once it was up, closing it is up to the tester. */
    private var keyboardWasUp = false
    private var opening = false

    internal fun open(destination: String) {
        if (destination == page || opening) return
        opening = true
        startActivity(route(this, destination))
        if (page == "shared" && destination == "next") finish()
    }

    override fun onResume() {
        super.onResume()
        opening = false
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

    private fun tabs(destinations: List<String>, active: String = page, name: String? = null) =
        LinearLayout(this).mark(name).apply {
            destinations.forEach { target ->
                val resource = when (app) {
                    "instagram" -> mapOf("feed" to "feed_tab", "reels" to "clips_tab", "messages" to "direct_tab",
                        "explore" to "search_tab", "profile" to "profile_tab")[target]
                    "snapchat" -> when (target) {
                        "stories" -> "ngs_community_icon_container"
                        "spotlight" -> "ngs_spotlight_icon_container"
                        else -> null
                    }
                    "pinterest" -> if (target == "home") "bottom_nav_home_icon" else null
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
                    contentDescription = target
                    setOnClickListener { open(target) }
                } else label(if (target == "messages") "Inbox" else target, resource, target).apply { textSize = 14f }
                tab.isSelected = target == active && app != "snapchat"
                if (tab.isSelected) tab.setBackgroundColor(panel)
                addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
            }
        }

    private fun instagram() = column(if (page == "stories") "reel_viewer_root" else null).apply {
        when (page) {
            "stories" -> {
                strip(label("Stories", "reel_viewer_header_container"))
                fill(label("Story", "reel_viewer_media_container"))
                strip(label("Reply", "message_composer_container", "conversation"))
            }
            "feed" -> fill(column("sticky_header_list").apply {
                strip(label("Home", "main_feed_action_bar", "messages"))
                strip(label("Stories", "reels_tray_container", "stories"))
                fill(rows("list"))
            })
            "explore", "search" -> {
                strip(frame(if (page == "search") field("action_bar_search_edit_text")
                    else label("Search", "action_bar_search_edit_text", "search"), "explore_action_bar"))
                if (page == "search") strip(label("Back", "action_bar_button_back").apply {
                    setOnClickListener { finish() }
                })
                fill(rows("recycler_view", "grid_card_layout_container"))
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
                    fill(pager)
                    if (page == "comments") strip(label("Comments", "bottom_sheet_container"))
                    if (page != "reels" && page != "next") strip(label("Comment", "comment_composer_text_view",
                        if (shared) "keyboard" else "comments"))
                }
            }
        }
        if (page in listOf("feed", "explore", "search", "reels")) {
            strip(tabs(listOf("feed", "reels", "messages", "explore", "profile"),
                if (page == "search") "explore" else page, "tab_bar"))
        }
    }

    private fun facebook() = column().apply {
        if (page == "stories") {
            strip(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).mark().apply { progress = 40 })
            fill(label("Story"))
            strip(field())
        } else {
            strip(frame(label("Search", to = "search")))
            val reel = page == "reels" || page == "comments"
            val body = frame(rows(if (reel) null else "list", fullPage = reel))
            if (reel) body.addView(SeekBar(context).mark(), FrameLayout.LayoutParams(-1, bar, Gravity.BOTTOM))
            if (page == "comments") body.addView(field(), FrameLayout.LayoutParams(-1, bar, Gravity.CENTER))
            fill(body)
            strip(tabs(listOf("feed", "reels", "stories", "messages", "draft", "profile")))
        }
    }

    private fun youtube() = column().apply {
        strip(frame(label("Home", "youtube_logo", "search"), "toolbar_container"))
        if (page == "home") fill(rows("results"))
        else {
            fill(frame(label("Shorts", "reel_player_page_container", "comments"), "reel_recycler"))
            if (page == "comments") strip(label("Comments", "engagement_panel_title_header"))
        }
        strip(frame(tabs(listOf("home", "shorts", "draft", "messages", "profile")), "pivot_bar"))
    }

    private fun carousel(child: View) = HorizontalScrollView(this).mark().apply {
        child.minimumWidth = resources.displayMetrics.widthPixels * 5 / 4
        addView(child, -2, -1)
    }

    @Suppress("DEPRECATION")
    private fun tiktok() = TabHost(this).mark().apply {
        addView(column().apply {
            strip(carousel(label("Following                 For you                 Search", to = "search")))
            fill(frame(label("Video", "player_view", "comments"), "view_pager_layout_wrapper"))
            if (page == "comments") strip(field())
            strip(tabs(listOf("feed", "search", "draft", "messages", "profile")))
        }, -1, -1)
    }

    private fun snapchat() = column().apply {
        if (page == "stories") fill(rows(item = "df_large_story"))
        else fill(frame(label("Video", "opera_viewer", "comments"), "spotlight_container"))
        strip(tabs(listOf("profile", "messages", "draft", "stories", "spotlight")))
    }

    private fun timeline() = column("MainLanding").apply {
        strip(label("Home", "home_navigation_bar_title"))
        fill(column("scaffold_home_tabbed").apply {
            val choices = LinearLayout(context).mark()
            listOf("for_you", "home").forEach { choice ->
                val title = if (choice == "home") "Following" else "For you"
                val option = frame(label(title).apply { contentDescription = title }).apply {
                    isSelected = page == choice
                    setOnClickListener { open(choice) }
                }
                choices.addView(option, LinearLayout.LayoutParams(0, -1, 1f))
            }
            strip(carousel(choices))
            fill(rows())
        })
        strip(tabs(listOf("home", "search", "draft", "profile", "messages"), "home"))
    }

    private fun reddit() = column(if (page == "home") null else "fbp_screen").apply {
        if (page == "home") {
            strip(label("Search", "home_revamp_m1_app_bar", "search"))
            fill(frame(rows("feed_lazy_column"), "home_screen_surface"))
            strip(tabs(listOf("home", "videos", "draft", "messages", "profile"), name = "bottom_nav"))
        } else {
            strip(label("Video", "fbp_header"))
            val video = frame(label("Video", "content_video_view", "comments"), "fbp_video")
            fill(frame(video, if (page == "shared") "fbp_horizontal_pager" else "fbp_vertical_pager"))
            strip(label("Comments", "fbp_comment_footer", "comments"))
        }
    }

    private fun pinterest() = column().apply {
        strip(label("Home", "home_feed_greeting_header_view"))
        strip(label("Search", "home_feed_view_pager_tab_layout_container", "search"))
        fill(rows("home_feed_container"))
        strip(tabs(listOf("home", "search", "draft", "messages", "profile"), "home", "bottom_nav_bar"))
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
            "snapchat" -> mapOf("messages" to "chat_message_list", "draft" to "preview_frame")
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
                strip(tabs(listOf("feed", "messages", "profile"), "feed", "tab_bar"))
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
                (sections.getValue(app) + safePages).forEach { strip(label(it, to = it)) }
            })
        }
        in safePages -> safe()
        else -> when (app) {
            "instagram" -> instagram()
            "facebook" -> facebook()
            "youtube" -> youtube()
            "tiktok" -> tiktok()
            "snapchat" -> snapchat()
            "x" -> timeline()
            "reddit" -> reddit()
            "pinterest" -> pinterest()
            else -> frame(frame(rows(), "MainFeedScreen"), "compose_view")
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (app == "facebook" && page == "stories" && javaClass.name != STORY) {
            startActivity(route(this, page))
            finish()
            return
        }
        if (page == "keyboard") window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.decorView.systemUiVisibility = if (dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val root = frame(content()).apply {
            contentDescription = "Lab $page"
            setBackgroundColor(if (dark) 0xff000000.toInt() else 0xffffffff.toInt())
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30 && insets.isVisible(WindowInsets.Type.ime())) keyboardWasUp = true
                val safe = if (page == "keyboard") insets.stableInsets else insets.systemWindowInsets
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        setContentView(root)
    }
}
