package app.dimmer.inspector

import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json

internal const val CAPTURE_DIRECTORY = "screen-captures"
private const val LIMIT = 200
private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")
private val qualifiedName = Regex("[A-Za-z_][A-Za-z0-9_.$]*")
private val version = Regex("[0-9][A-Za-z0-9._+-]*")

// Construct from an allowlist so adding optional text fields to the model stays safe.
private fun ScreenNode.structure(): ScreenNode = ScreenNode(
    viewId = viewId?.takeIf(identifier::matches),
    className = className?.takeIf(qualifiedName::matches),
    bounds = bounds,
    visible = visible,
    selected = selected,
    scrollable = scrollable,
    clickable = clickable,
    children = children.map { it.structure() },
)

internal fun ScreenSnapshot.forCapture() = ScreenSnapshot(
    packageName = packageName.takeIf(qualifiedName::matches).orEmpty(),
    appVersion = appVersion?.takeIf(version::matches),
    screenWidth = screenWidth,
    screenHeight = screenHeight,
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
    val stamp = maxOf(now, (times.firstOrNull() ?: 0L) + 1)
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
