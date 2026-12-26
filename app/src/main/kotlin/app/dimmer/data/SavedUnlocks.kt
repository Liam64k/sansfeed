package app.dimmer.data

import androidx.datastore.core.Serializer
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.InputStream
import java.io.OutputStream

/** How often the time left is saved while something is unlocked. */
internal const val SAVE_EVERY_MILLIS = 60_000L
internal val LONGEST_UNLOCK_MILLIS = AppSettings.UNLOCK_MINUTES_CHOICES.max() * 60_000L
private const val CLOCK_DRIFT_MILLIS = 2_000L

/** [wall] is the clock the user sees and can change. [elapsed] is time since the phone started, which nobody can. */
internal data class Moment(val wall: Long, val elapsed: Long, val boot: Int)

/**
 * An unlock with [remaining] milliseconds left at the moment [at].
 *
 * The time left is measured with the time since the phone started, so changing the clock neither lengthens nor
 * shortens an unlock. That count restarts with the phone, so after a restart the clock is used, with two limits:
 * a clock earlier than [at] ends the unlock, and the time the phone could have been on since [at] always counts.
 */
internal data class SavedUnlock(val until: Long, val remaining: Long, val at: Moment) {
    fun remainingAt(now: Moment): Long {
        val sinceSaved = now.elapsed - at.elapsed
        val passed = when {
            now.boot == at.boot && sinceSaved >= 0 -> sinceSaved
            now.wall < at.wall -> return 0
            // Up to SAVE_EVERY_MILLIS could have passed unsaved before the restart.
            else -> maxOf(now.wall - at.wall, now.elapsed + SAVE_EVERY_MILLIS)
        }
        return (remaining - passed).coerceIn(0, maxOf(0, remaining))
    }

    /** When it ends on the clock as it reads [now]. Keeps [until] through tiny clock corrections. */
    fun endAt(now: Moment): Long {
        val end = now.wall + remainingAt(now)
        return if (end - until in 0..CLOCK_DRIFT_MILLIS) until else end
    }

    fun savedAt(now: Moment) = SavedUnlock(endAt(now), remainingAt(now), now)
}

internal data class SavedUnlocks(val byTarget: Map<Target, SavedUnlock> = emptyMap()) {
    fun liveAt(now: Moment): Map<Target, SavedUnlock> = byTarget.filterValues { it.remainingAt(now) > 0 }

    /** Drops what has ended and saves the time left on the rest. */
    fun savedAt(now: Moment) = SavedUnlocks(liveAt(now).mapValues { it.value.savedAt(now) })
}

internal object UnlocksSerializer : Serializer<SavedUnlocks> {
    @Serializable
    private data class Entry(
        val app: String? = null,
        val section: String? = null,
        val until: Long,
        val remaining: Long,
        val wall: Long,
        val elapsed: Long,
        val boot: Int,
    )

    @Serializable private data class Saved(val unlocks: List<Entry>)

    override val defaultValue = SavedUnlocks()

    override suspend fun readFrom(input: InputStream): SavedUnlocks {
        val entries = input.readJsonObject()["unlocks"] as? JsonArray ?: return defaultValue
        return SavedUnlocks(entries.mapNotNull { element ->
            val entry = element.decodeOrNull(Entry.serializer()) ?: return@mapNotNull null
            val target = entry.target() ?: return@mapNotNull null
            target to SavedUnlock(
                entry.until,
                entry.remaining.coerceIn(0, LONGEST_UNLOCK_MILLIS),
                Moment(entry.wall, entry.elapsed, entry.boot),
            )
        }.toMap())
    }

    override suspend fun writeTo(t: SavedUnlocks, output: OutputStream) {
        val entries = t.byTarget.map { (target, unlock) ->
            Entry(
                app = (target as? Target.WholeApp)?.app?.savedName,
                section = (target as? Target.Part)?.section?.savedName,
                until = unlock.until,
                remaining = unlock.remaining,
                wall = unlock.at.wall,
                elapsed = unlock.at.elapsed,
                boot = unlock.at.boot,
            )
        }
        output.write(storageJson.encodeToString(Saved.serializer(), Saved(entries)).encodeToByteArray())
    }

    private fun Entry.target(): Target? =
        app?.let { JsonPrimitive(it).decodeOrNull(SocialApp.serializer()) }?.let { Target.WholeApp(it) }
            ?: section?.let { JsonPrimitive(it).decodeOrNull(Section.serializer()) }?.let { Target.Part(it) }
}
