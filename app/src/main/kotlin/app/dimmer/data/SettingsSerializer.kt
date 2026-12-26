package app.dimmer.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.io.InputStream
import java.io.OutputStream

/** Defaults are written out, so changing a default in a later version doesn't change what someone already has. */
internal val storageJson = Json { encodeDefaults = true }

/**
 * Settings as JSON. Reading goes value by value: anything this version doesn't know or can't use is skipped and
 * the rest is kept. Only a file that isn't a JSON object at all counts as corrupted.
 */
internal object SettingsSerializer : Serializer<DimmerSettings> {
    override val defaultValue = DimmerSettings()

    override suspend fun readFrom(input: InputStream): DimmerSettings {
        val root = input.readJsonObject()
        val defaults = DimmerSettings()
        return SettingsEdits.valid(
            DimmerSettings(
                apps = root.objectAt("apps").mapKnown(SocialApp.serializer(), ::readApp),
                schedules = (root["schedules"] as? JsonArray).orEmpty().mapNotNull(::readSchedule),
                enabled = root.booleanAt("enabled") ?: defaults.enabled,
                onboardingDone = root.booleanAt("onboardingDone") ?: defaults.onboardingDone,
                accessibilityConsent = root.booleanAt("accessibilityConsent") ?: defaults.accessibilityConsent,
                pictureConsent = root.booleanAt("pictureConsent"),
                theme = root["theme"].decodeOrNull(ThemeMode.serializer()) ?: defaults.theme,
                resetAfterDamage = root.booleanAt("resetAfterDamage") ?: defaults.resetAfterDamage,
                removingData = root.booleanAt("removingData") ?: defaults.removingData,
            ),
        )
    }

    override suspend fun writeTo(t: DimmerSettings, output: OutputStream) =
        output.write(storageJson.encodeToString(DimmerSettings.serializer(), t).encodeToByteArray())

    private fun readApp(element: JsonElement): AppSettings {
        val app = element as? JsonObject ?: return AppSettings()
        val defaults = AppSettings()
        return AppSettings(
            sections = app.objectAt("sections").mapKnown(Section.serializer()) { it.decodeOrNull(SectionMode.serializer()) },
            greyscale = app["greyscale"].decodeOrNull(GreyscaleMode.serializer()) ?: defaults.greyscale,
        )
    }

    /** Null without an id or times: a schedule that runs at the wrong time is worse than none. */
    private fun readSchedule(element: JsonElement): Schedule? {
        val saved = element as? JsonObject ?: return null
        // A list of apps that is missing or can't be read must not turn into "every app". That is saved as null.
        val apps = when (val named = saved["apps"]) {
            JsonNull -> null
            else -> (named as? JsonArray)?.known(SocialApp.serializer()) ?: return null
        }
        return Schedule(
            id = saved.intAt("id") ?: return null,
            days = (saved["days"] as? JsonArray)?.known(Weekday.serializer()).orEmpty(),
            start = saved.minuteAt("start") ?: return null,
            end = saved.minuteAt("end") ?: return null,
            apps = apps,
            sections = (saved["sections"] as? JsonArray)?.known(Section.serializer()).orEmpty(),
            greyscale = saved.booleanAt("greyscale") ?: false,
            // Rather one that has to be turned on again than one that the user had turned off.
            enabled = saved.booleanAt("enabled") ?: false,
        )
    }
}

/** Throws [CorruptionException] if the file isn't a JSON object. */
internal fun InputStream.readJsonObject(): JsonObject = try {
    storageJson.parseToJsonElement(readBytes().decodeToString()) as? JsonObject
} catch (e: SerializationException) {
    throw CorruptionException("Not JSON", e)
} ?: throw CorruptionException("Not a JSON object")

/** For enums. Anything but text is left out first, because decoding an object or list as one throws an IndexOutOfBoundsException. */
internal fun <T> JsonElement?.decodeOrNull(type: DeserializationStrategy<T>): T? = try {
    (this as? JsonPrimitive)?.takeIf { it.isString }?.let { storageJson.decodeFromJsonElement(type, it) }
} catch (_: IllegalArgumentException) { // Includes SerializationException.
    null
}

private fun JsonObject.objectAt(key: String) = this[key] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonObject.booleanAt(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull

/** Read as a decimal so a number too large for an Int becomes the largest Int, and is then brought into range. */
private fun JsonObject.intAt(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeUnless { it.isNaN() }?.toInt()

private fun JsonObject.minuteAt(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull?.takeIf { it in 0 until Schedule.MINUTES_A_DAY }

private fun <T : Any> JsonArray.known(type: DeserializationStrategy<T>): Set<T> = mapNotNullTo(mutableSetOf()) { it.decodeOrNull(type) }

private fun <K : Any, V : Any> JsonObject.mapKnown(keys: DeserializationStrategy<K>, value: (JsonElement) -> V?): Map<K, V> =
    entries.mapNotNull { (name, element) ->
        val key = JsonPrimitive(name).decodeOrNull(keys) ?: return@mapNotNull null
        value(element)?.let { key to it }
    }.toMap()
