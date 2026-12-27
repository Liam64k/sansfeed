package app.dimmer.lab.replica

import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One element of a captured page. Bounds are pixels of this phone. */
internal class Shape(
    val id: String?, val type: String, val label: String?, val at: Rect, private val flags: String,
    val parent: Shape?, val index: Int,
) {
    val children = mutableListOf<Shape>()
    val visible get() = 'h' !in flags
    val selected get() = 's' in flags
    val scrollable get() = 'r' in flags
    val clickable get() = 'c' in flags
    val kind = type.substringAfterLast('.')
    val all: Sequence<Shape> get() = sequence { yield(this@Shape); children.forEach { yieldAll(it.all) } }
    val upwards get() = generateSequence(this) { it.parent }
    /** The nearest name above it and which child it is, such as message_list#2. */
    val place: String? get() = parent?.let { parent -> parent.upwards.firstNotNullOfOrNull { it.id }?.let { "$it#${parent.children.indexOf(this)}" } }
    fun has(ids: Collection<String>) = all.any { it.id in ids }
}

/** A page of the real app, converted by tools/replica.py. Only names, classes, places and flags are from the app. */
internal class Capture(val name: String, val window: Rect, val root: Shape, val size: Int) {
    companion object {
        fun load(context: Context, app: String, name: String, width: Int, height: Int): Capture {
            val file = name.replace('/', '_') + ".json"
            // One that was pushed to the phone goes before one that came with the app.
            val pushed = File(context.filesDir, "replica/$app/$file")
            val text = if (pushed.exists()) pushed.readText() else context.assets.open("replica/$app/$file").use { it.reader().readText() }
            val json = JSONObject(text)
            val screen = json.getJSONArray("screen")
            val across = width / screen.getInt(0).toFloat()
            val down = height / screen.getInt(1).toFloat()
            fun rect(from: JSONArray, start: Int) = RectF(
                from.getInt(start) * across, from.getInt(start + 1) * down, from.getInt(start + 2) * across, from.getInt(start + 3) * down,
            ).let { Rect(Math.round(it.left), Math.round(it.top), Math.round(it.right), Math.round(it.bottom)) }
            var count = 0
            fun shape(from: JSONArray, parent: Shape?): Shape = Shape(
                from.getString(0).ifEmpty { null }, from.getString(1), from.getString(2).ifEmpty { null }, rect(from, 4), from.getString(3),
                parent, count++,
            ).also { made ->
                val children = from.getJSONArray(8)
                for (i in 0 until children.length()) made.children += shape(children.getJSONArray(i), made)
            }
            return Capture(name, rect(json.getJSONArray("window"), 0), shape(json.getJSONArray("root"), null), count)
        }
    }
}

/** What a page does, from replica/<app>/journey.json. A capture without an entry there can be opened by its own name. */
internal class Page(val name: String, private val json: JSONObject, private val app: JSONObject) {
    private fun names(key: String): List<String> = json.optJSONArray(key)?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty()

    val capture: String = json.optString("capture", name)
    /** Shown first, for so many milliseconds. */
    val loading: String? = json.optString("loading").ifEmpty { null }
    val loadingMillis = json.optLong("loadingMillis", 700)
    /** Shown instead while scrolling up, where the app brings its bars back over the feed. */
    val upwards: String? = json.optString("upwards").ifEmpty { null }
    /** A main page of the app: Back leads to the first one. */
    val isTab = json.optBoolean("tab")
    /** Opens in a window of its own, as another activity. */
    val isWindow = json.optBoolean("window")
    val isPopup = json.optBoolean("popup")
    val hasKeyboard = json.optBoolean("keyboard")
    /** Black in light mode too. */
    val isDark = json.optBoolean("dark")
    /** A video that plays, so the page never stops changing. */
    val plays = json.optBoolean("plays")
    /** Where a swipe up leads. */
    val next: String? = json.optString("next").ifEmpty { null }
    /** Where a swipe to the left leads. */
    val aside: String? = json.optString("aside").ifEmpty { null }
    /** Elements that go away while scrolling down. */
    val hides = names("hides")
    /** Rows of the list that don't come again further down. */
    val once = names("once")

    private fun find(shape: Shape, links: JSONObject): String? {
        shape.id?.let { id -> links.optString(id).ifEmpty { null }?.let { return it } }
        // X puts the name of a tab on the picture inside it.
        (shape.label ?: shape.takeIf { it.clickable }?.children?.firstNotNullOfOrNull { it.label })?.let { label -> links.optString("=$label").ifEmpty { null }?.let { return it } }
        return shape.place?.let { links.optString(it).ifEmpty { null } }
    }

    private val own = json.optJSONObject("links") ?: JSONObject()
    private val shared = app.optJSONObject("links") ?: JSONObject()

    /** It can be pressed, whatever the capture says. Real apps also follow fingers without saying so. */
    fun leads(shape: Shape) = shape.clickable || (find(shape, own) ?: find(shape, shared)) != null

    /** Where a press on [shape] leads: a page, "back", or null. */
    fun link(shape: Shape): String? {
        return shape.upwards.firstNotNullOfOrNull { find(it, own) ?: find(it, shared) } ?: own.optString("*").ifEmpty { null }
    }
}

internal class Journey(context: Context, val app: String, val name: String) {
    private val json = JSONObject(context.assets.open("replica/$app/$name.json").use { it.reader().readText() })
    val start: String = json.getString("start")
    val packageName: String = json.getString("package")
    /** The app gives its names without a package, as Compose does. */
    val bareNames = json.optBoolean("bare")
    fun background(dark: Boolean) = android.graphics.Color.parseColor(json.getString(if (dark) "dark" else "light"))
    fun page(name: String) = Page(name, json.getJSONObject("pages").optJSONObject(name) ?: JSONObject(), json)
}
