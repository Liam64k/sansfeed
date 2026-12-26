package app.dimmer.inspector

import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json

internal const val CAPTURE_DIRECTORY = "screen-captures"
private const val LIMIT = 200

// Virtual accessibility nodes can supply arbitrary strings, even valid resource names.
// Extend these sets only with reviewed constants. Unknown IDs are never hashed or saved.
private val resourceIds = setOf("clips_tab")
private val widgetClasses = setOf(
    "android.view.View", "android.view.ViewGroup", "android.widget.Button",
    "android.widget.ImageButton", "android.widget.ImageView", "android.widget.TextView",
    "android.widget.EditText", "android.widget.FrameLayout", "android.widget.LinearLayout",
    "android.widget.ScrollView", "androidx.recyclerview.widget.RecyclerView",
)
private val version = Regex("[0-9]{1,5}([.][0-9]{1,5}){1,4}")

// Construct from an allowlist so adding optional text fields to the model stays safe.
private fun ScreenNode.structure(): ScreenNode = ScreenNode(
    viewId = viewId?.takeIf(resourceIds::contains),
    className = className?.takeIf(widgetClasses::contains),
    bounds = bounds,
    visible = visible,
    selected = selected,
    scrollable = scrollable,
    clickable = clickable,
    children = children.map { it.structure() },
)

internal fun ScreenSnapshot.forCapture() = ScreenSnapshot(
    packageName = packageName.takeIf { SocialApp.fromPackage(it) != null }.orEmpty(),
    appVersion = appVersion?.takeIf(version::matches),
    window = window,
    complete = complete,
    root = root.structure(),
)

@Synchronized
internal fun captureTimes(directory: File): List<Long> {
    if (!directory.exists()) return emptyList()
    return checkNotNull(directory.list()).mapNotNull { name ->
        name.substringBeforeLast('.').toLongOrNull()?.takeIf { name == "$it.json" }
    }.sortedDescending()
}

@Synchronized
internal fun saveCapture(directory: File, snapshot: ScreenSnapshot, now: Long = System.currentTimeMillis()) {
    check(directory.isDirectory || directory.mkdirs())
    val times = captureTimes(directory)
    val stamp = maxOf(now, Math.addExact(times.firstOrNull() ?: 0L, 1L))
    val pending = File(directory, "pending")
    try {
        val json = Json.encodeToString(ScreenSnapshot.serializer(), snapshot.forCapture())
        for (old in times.drop(LIMIT - 1)) check(File(directory, "$old.json").delete())
        pending.writeText(json)
        Files.move(pending.toPath(), File(directory, "$stamp.json").toPath(), StandardCopyOption.ATOMIC_MOVE)
    } finally {
        pending.delete()
    }
}
