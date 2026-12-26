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

// Finding new element names is the point of a capture, so names are kept by shape, not from a fixed list.
// Developers write resource names in lower snake case. Anything else could be a person's text and is dropped,
// and so is a name with a long number, which could be an account or post id.
private val resourceName = Regex("[a-z][a-z0-9]*(_[a-z0-9]+)*")
private val longNumber = Regex("[0-9]{4,}")
private val qualifiedClassName = Regex("([a-z][a-z0-9_]*[.])+[A-Z][A-Za-z0-9_$]*")
private const val LONGEST_NAME = 80

private fun String.isResourceName() = length <= LONGEST_NAME && matches(resourceName) && !contains(longNumber)
private fun String.isClassName() = length <= 2 * LONGEST_NAME && matches(qualifiedClassName)

private val version = Regex("[0-9]{1,5}([.][0-9]{1,5}){1,4}")

// Construct from an allowlist so adding optional text fields to the model stays safe.
private fun ScreenNode.structure(): ScreenNode = ScreenNode(
    viewId = viewId?.takeIf { it.isResourceName() },
    className = className?.takeIf { it.isClassName() },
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
    windowClass = windowClass?.takeIf { it.isClassName() },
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
