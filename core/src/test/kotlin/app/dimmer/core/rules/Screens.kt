package app.dimmer.core.rules

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal const val INSTAGRAM = "com.instagram.android"
internal const val YOUTUBE = "com.google.android.youtube"
internal const val TIKTOK = "com.zhiliaoapp.musically"
internal const val FACEBOOK = "com.facebook.katana"

internal const val FRAME = "android.widget.FrameLayout"
internal const val LINEAR = "android.widget.LinearLayout"
internal const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"
internal const val EDIT_TEXT = "android.widget.EditText"
internal const val GROUP = "android.view.ViewGroup"
internal const val VIEW = "android.view.View"
internal const val BUTTON = "android.widget.Button"

internal val PHONE = Bounds(0, 0, 1080, 2400)

/** One element. Hand-made screens copy the names and rough sizes of real ones, never their content. */
internal fun node(
    id: String?,
    bounds: Bounds,
    vararg children: ScreenNode,
    type: String = FRAME,
    selected: Boolean = false,
    scrollable: Boolean = false,
    visible: Boolean = true,
    label: String? = null,
    clickable: Boolean = false,
) = ScreenNode(id, type, label, bounds, visible, selected, scrollable, clickable, children.toList())

/** Full width, from [top] to [bottom]. */
internal fun row(top: Int, bottom: Int) = Bounds(0, top, 1080, bottom)

internal fun screen(packageName: String, vararg children: ScreenNode, windowClass: String? = null) =
    ScreenSnapshot(packageName, "1.0", PHONE, root = node(null, PHONE, *children), windowClass = windowClass)

internal fun ScreenNode.edit(change: (ScreenNode) -> ScreenNode): ScreenNode =
    change(copy(children = children.map { it.edit(change) }))

internal fun ScreenNode.flatten(): List<ScreenNode> = listOf(this) + children.flatMap { it.flatten() }

/** The same screen squeezed into [window]. */
internal fun ScreenSnapshot.movedTo(window: Bounds): ScreenSnapshot {
    val old = this.window
    fun x(value: Int) = window.left + (value - old.left) * window.width / old.width
    fun y(value: Int) = window.top + (value - old.top) * window.height / old.height
    return copy(
        window = window,
        root = root.edit { with(it.bounds) { it.copy(bounds = Bounds(x(left), y(top), x(right), y(bottom))) } },
    )
}

internal fun saved(name: String): ScreenSnapshot = Json.decodeFromString(
    ScreenSnapshot.serializer(),
    checkNotNull(ScreenSnapshot::class.java.getResourceAsStream("/screens/$name.json")) { name }
        .use { it.readBytes().decodeToString() },
)

internal val bundled = RuleSet.bundled()

/** Without the hidden buttons, which are found on nearly every page and have tests of their own. */
internal fun ScreenSnapshot.detect(): List<Detection> =
    detectAll().filter { it.section.kind != SectionKind.BUTTON }

internal fun ScreenSnapshot.detectAll(): List<Detection> = RuleDetector(bundled).detect(this)

internal fun ScreenSnapshot.sections(): List<Section> = detect().map { it.section }

internal fun assertNothing(what: String, screen: ScreenSnapshot) = assertEquals(what, emptyList<Detection>(), screen.detect())

/** Finds only [section] among those of its kind, inside the window, without covering any element named in [usable]. */
internal fun assertFinds(section: Section, screen: ScreenSnapshot, vararg usable: String): Detection {
    val found = screen.detectAll().filter { it.section.kind == section.kind && it.section.partOf == null }
    assertEquals(listOf(section), found.map { it.section })
    val region = checkNotNull(found.single().region) { "$section has no region" }
    assertTrue("$region leaves ${screen.window}", region.left >= screen.window.left && region.top >= screen.window.top &&
        region.right <= screen.window.right && region.bottom <= screen.window.bottom && !region.isEmpty)
    for (name in usable) {
        val elements = screen.root.flatten().filter { it.viewId == name || it.label == name }
        assertTrue("$name is missing from the test screen", elements.isNotEmpty())
        elements.forEach { assertTrue("$region covers $name at ${it.bounds}", !region.overlaps(it.bounds)) }
    }
    return found.single()
}

private fun Bounds.overlaps(other: Bounds) =
    left < other.right && other.left < right && top < other.bottom && other.top < bottom
