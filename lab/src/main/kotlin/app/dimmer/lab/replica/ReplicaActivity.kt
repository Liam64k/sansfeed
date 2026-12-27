package app.dimmer.lab.replica

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.PopupWindow
import app.dimmer.core.model.SectionKind
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Shows captured pages of the real app and leads from one to the next, as replica/<app>/journey.json says. The string
 * extra `page` is a page from there or the name of any capture, `journey` another file than journey.json.
 *
 * For tools/replica.sh it writes to its own files what the page looks like without Dimmer, where everything is, and what
 * was pressed.
 */
class ReplicaActivity : Activity(), ReplicaHost {
    private val journey by lazy { Journey(this, packageName.substringAfterLast('.'), intent.getStringExtra("journey") ?: "journey") }
    private val font by lazy { Typeface.createFromAsset(assets, "google_sans_flex.ttf") }
    private val dark by lazy { resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }
    private val screen by lazy {
        if (Build.VERSION.SDK_INT >= 30) Rect(windowManager.currentWindowMetrics.bounds)
        else resources.displayMetrics.let { Rect(0, 0, it.widthPixels, it.heightPixels) }
    }
    /** The pages that Back returns to, and the one that is open. */
    private val stack = ArrayDeque<String>()
    private lateinit var view: ReplicaView
    private var popup: PopupWindow? = null
    private var seen = false
    private val detector by lazy { RuleDetector(RuleSet.bundled()) }
    private var lastFound: String? = null
    private var popupView: ReplicaView? = null

    @Suppress("DEPRECATION")
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        if (saved == null && !intent.getBooleanExtra("inside", false)) {
            shown = 0
            files.execute { filesDir.listFiles { file -> file.name.startsWith("replica-") }?.forEach { it.delete() } }
        }
        stack += saved?.getStringArrayList("stack") ?: listOf(intent.getStringExtra("page") ?: journey.start)
        show()
    }

    override fun onResume() {
        super.onResume()
        // Again after another window was in front of this one.
        if (seen) {
            note("back on ${stack.last()}")
            // A number of its own, or its picture would replace the one of the page that was left.
            opened(stack.last())
            view.postDelayed({ settled() }, 250)
        }
        seen = true
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("stack", ArrayList(stack))
    }

    override fun onDestroy() {
        popup?.dismiss()
        super.onDestroy()
    }

    private fun make(page: Page) = ReplicaView(this, journey, page, nextBase(), screen, dark, this, font, intent.getStringExtra("tabs") == "late")

    @Suppress("DEPRECATION")
    private fun show() {
        val page = journey.page(stack.last())
        val isNew = !::view.isInitialized
        if (isNew) view = make(page) else view.open(page, nextBase())
        window.decorView.systemUiVisibility = if (dark || page.isDark) 0
            else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        if (isNew) setContentView(view)
        opened(page.name)
    }

    private fun opened(name: String) {
        shown++
        note("page $shown $name")
    }

    override fun follow(link: String) {
        val wasPopup = popup != null
        popup?.dismiss()
        if (link == "back") { if (!wasPopup) back(); return }
        if (link == stack.last()) return
        val page = journey.page(link)
        when {
            page.isPopup -> openPopup(page)
            page.isWindow -> startActivity(Intent(intent).setFlags(0).putExtra("page", link).putExtra("inside", true))
            else -> {
                if (page.isTab) {
                    stack.clear()
                    if (link != journey.start) stack += journey.start
                }
                // The next video takes the place of this one.
                if (link == journey.page(stack.lastOrNull() ?: link).next) stack.removeLast()
                stack += link
                show()
            }
        }
    }

    private fun openPopup(page: Page) {
        val content = make(page)
        popupView = content
        popup = PopupWindow(content, content.window.width(), content.window.height(), true).apply {
            isClippingEnabled = false
            setOnDismissListener { popup = null; popupView = null; note("menu closed"); if (!isDestroyed) { opened(stack.last()); settled() } }
            showAtLocation(view, Gravity.NO_GRAVITY, content.window.left, content.window.top)
        }
        opened(page.name)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()

    private fun back() {
        note("Back")
        if (stack.size < 2) return finish()
        stack.removeLast()
        show()
    }

    override fun note(text: String) {
        val line = "${System.currentTimeMillis()} $text\n"
        files.execute { File(filesDir, "replica-log.txt").appendText(line) }
    }

    override fun settled() {
        val number = shown
        val name = popupView?.page?.name ?: stack.last()
        val views = listOfNotNull(view, popupView)
        val snapshots = views.map { it.snapshot() }
        val blank = Picture().also { view.paintMask(it.beginRecording(screen.width(), screen.height())); it.endRecording() }
        // Not on the main thread: Dimmer would have to wait for it.
        files.execute {
            val all = snapshots.map(detector::detect)
            val found = "$number: " + all.joinToString("; ") { shown -> shown.joinToString { it.section.name }.ifEmpty { "nothing" } }
            if (found != lastFound) note("the rules find on page $found")
            lastFound = found
            // For tools/replica.py: red has to be blank while the page is blocked, green is a button that can be hidden.
            val mask = Bitmap.createBitmap(screen.width(), screen.height(), Bitmap.Config.ARGB_8888)
            Canvas(mask).apply {
                drawPicture(blank)
                val green = Paint().apply { color = Color.GREEN }
                all.first().filter { it.section.kind == SectionKind.BUTTON }.mapNotNull { it.region }
                    .forEach { drawRect(Rect(it.left, it.top, it.right, it.bottom), green) }
            }
            File(filesDir, "replica-mask-$number.png").outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val pictures = views.map { shown -> Picture().also { shown.paintPage(it.beginRecording(shown.window.width(), shown.window.height())); it.endRecording() } }
        val places = views.map { it.window.left.toFloat() to it.window.top.toFloat() }
        val targets = JSONObject()
        views.forEach { shown -> shown.targets().forEach { (key, at) -> targets.put(key, JSONArray(listOf(at.x, at.y))) } }
        files.execute {
            val bitmap = Bitmap.createBitmap(screen.width(), screen.height(), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            pictures.forEachIndexed { i, picture ->
                canvas.save()
                canvas.translate(places[i].first, places[i].second)
                picture.draw(canvas)
                canvas.restore()
            }
            // Under another name first, so that nobody reads half a file.
            File(filesDir, "replica-new.png").apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                .renameTo(File(filesDir, "replica-$number.png"))
            File(filesDir, "replica-new.json").apply { writeText(JSONObject().put("shown", number).put("page", name).put("targets", targets).toString()) }
                .renameTo(File(filesDir, "replica-state.json"))
        }
    }

    private companion object {
        val files = Executors.newSingleThreadExecutor()!!
        /** Counts the pages, also those in other windows. */
        var shown = 0
        /** Each page has its own numbers for its elements, as new views have. */
        var pages = 0
        fun nextBase() = (pages++ % 2_000) * 1_000_000 + 1
    }
}
