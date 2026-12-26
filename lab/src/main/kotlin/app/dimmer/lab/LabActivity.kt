package app.dimmer.lab

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

class LabActivity : Activity() {
    private enum class Screen { Feed, Video, Stories, Explore, Messages, Shared }

    private val screen by lazy {
        Screen.entries.getOrNull(intent.getIntExtra("screen", 0)) ?: Screen.Feed
    }
    private val font by lazy { Typeface.createFromAsset(assets, "google_sans_flex.ttf") }
    private val dark by lazy {
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }
    private val targets = linkedMapOf<String, View>()
    private lateinit var root: LinearLayout
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun navigate(to: Screen) {
        if (to == screen) return
        startActivity(Intent(this, LabActivity::class.java).putExtra("screen", to.ordinal))
        // Advancing leaves the shared viewer. Back from the feed returns to the inbox.
        if (screen == Screen.Shared && to == Screen.Video) finish()
    }

    private fun label(value: String, size: Int, selected: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            typeface = Typeface.create(font, if (selected) 500 else 400, false)
            setTextColor(if (dark) 0xfff2f2f2.toInt() else 0xff000000.toInt())
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(56)
            isSelected = selected
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i("DimmerLabRoute", screen.name)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (dark) 0xff000000.toInt() else 0xffffffff.toInt())
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                val safe = insets.systemWindowInsets
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.decorView.systemUiVisibility = if (dark) 0 else
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val titles = listOf(getString(R.string.feed_name), getString(R.string.video_name),
            "Stories", getString(R.string.explore_name), "Direct messages", "Shared video")
        val group = if (dark) 0xff1a1a1a.toInt() else 0xfff1f1f1.toInt()
        root.addView(label(getString(R.string.lab_name), 28, true).apply {
            setPadding(dp(24), dp(8), dp(24), dp(8))
        })
        val panels = resources.obtainTypedArray(R.array.panels)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            id = panels.getResourceId(screen.ordinal, View.NO_ID)
            setBackgroundColor(group)
            setPadding(dp(24), dp(8), dp(24), dp(8))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(label(titles[screen.ordinal], 16))
        }
        panels.recycle()
        root.addView(panel, LinearLayout.LayoutParams(-1, 0, 1f))
        if (screen == Screen.Messages || screen == Screen.Shared) {
            val shared = screen == Screen.Shared
            val action = label(if (shared) "Next video" else "Open shared video", 16, true)
            action.setOnClickListener { navigate(if (shared) Screen.Video else Screen.Shared) }
            targets[if (shared) "next" else "open"] = action
            panel.addView(action)
            if (shared) {
                var down = 0f
                panel.setOnTouchListener { view, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> down = event.y
                        MotionEvent.ACTION_UP -> if (down - event.y > dp(64)) {
                            action.performClick()
                        } else view.performClick()
                    }
                    true
                }
            }
        }

        val tabs = resources.obtainTypedArray(R.array.tabs)
        val bar = LinearLayout(this)
        val captions = listOf("Feed", titles[1], "Stories", titles[3], "Inbox")
        val keys = listOf("feed", "video", "stories", "explore", "messages")
        captions.forEachIndexed { index, caption ->
            val destination = Screen.entries[index]
            val selected = screen == destination ||
                (screen == Screen.Shared && destination == Screen.Messages)
            val tab = label(caption, 14, selected).apply {
                id = tabs.getResourceId(index, View.NO_ID)
                contentDescription = titles[index]
                gravity = Gravity.CENTER
                if (selected) setBackgroundColor(group)
                setOnClickListener { navigate(destination) }
            }
            targets[keys[index]] = tab
            bar.addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
        }
        tabs.recycle()
        bar.minimumHeight = dp(56)
        root.addView(bar, -1, -2)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // Fixed test coordinates only. Never inspect other windows or their contents.
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                val points = targets.map { (key, view) ->
                    val xy = IntArray(2)
                    view.getLocationOnScreen(xy)
                    "$key=${xy[0] + view.width / 2},${xy[1] + view.height / 2}"
                }
                Log.i("DimmerLab", "$screen ${points.joinToString(" ")}")
                return true
            }
        })
        root.invalidate()
    }
}
