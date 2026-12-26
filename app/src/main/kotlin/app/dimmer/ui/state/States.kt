package app.dimmer.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.greyscale.GreyscaleAvailability

/** One value, or [Mixed] when the apps it covers don't agree. */
sealed interface Shared<out T> {
    data class Same<T>(val value: T) : Shared<T>
    data object Mixed : Shared<Nothing>

    companion object {
        fun <T> of(values: Collection<T>): Shared<T> = if (values.distinct().size == 1) Same(values.first()) else Mixed
    }
}

val <T> Shared<T>.valueOrNull: T? get() = (this as? Shared.Same)?.value

/** An app as drawn on screen: its own icon, grey while greyscale is on for it. */
data class AppFace(val app: SocialApp, val icon: ImageBitmap?, val grey: Boolean) {
    val name: String get() = app.displayName
}

data class AppLine(val face: AppFace, val summary: String)

enum class HomeNotice { ACCESS_OFF, PAUSED }

data class HomeState(val notice: HomeNotice?, val allApps: String, val apps: List<AppLine>, val canAdd: Boolean)

/**
 * Sections of different apps that can be set together: all short videos, and otherwise those with the same name.
 * Built from the catalog, so a section added there shows up here by itself.
 */
data class SectionGroup(val displayName: String, val sections: Set<Section>) {
    companion object {
        const val SHORT_VIDEOS = "Short videos"

        val all: List<SectionGroup> = SocialApp.entries.flatMap { it.sections }
            .groupBy { if (it.isShortVideo) SHORT_VIDEOS else it.displayName }
            .map { (name, sections) -> SectionGroup(name, sections.toSet()) }
            .sortedBy { it.displayName != SHORT_VIDEOS }
    }
}

sealed interface PartKey {
    data class One(val section: Section) : PartKey
    data class Group(val group: SectionGroup) : PartKey
}

/** One line of Allow, Wait, Block. */
data class PartLine(val key: PartKey, val name: String, val note: String?, val mode: Shared<SectionMode>)

/** The page for one app, or for all of them when [app] is null. */
data class RulesState(
    val app: AppFace?,
    val parts: List<PartLine>,
    /** Said once under the parts, instead of on every line. */
    val noneProven: Boolean,
    val waitBeforeOpening: Shared<Boolean>,
    val waitSeconds: Shared<Int>,
    val unlockMinutes: Shared<Int>,
    val greyscale: Shared<GreyscaleMode>,
    val greyscaleChoices: List<GreyscaleMode>,
    val greyscaleAvailability: GreyscaleAvailability,
    val dailyLimitMinutes: Shared<Int?>,
    /** Shown only while a limit is set. */
    val usedTodayMinutes: Int?,
)

/** A change made on a rules page. */
sealed interface Edit {
    data class Mode(val key: PartKey, val mode: SectionMode) : Edit
    data class WaitBeforeOpening(val on: Boolean) : Edit
    data class WaitSeconds(val seconds: Int) : Edit
    data class UnlockMinutes(val minutes: Int) : Edit
    data class Greyscale(val mode: GreyscaleMode) : Edit
    data class DailyLimit(val minutes: Int?) : Edit
}

data class PickLine(val face: AppFace, val startsWith: String)

enum class AccessStep {
    /** Not agreed yet. */
    ASK,
    /** Agreed, but Android's switch is still off. */
    TURN_ON,
    ON,
}

data class AccessState(val step: AccessStep, val mayBeRestricted: Boolean)

data class SettingsState(
    val paused: Boolean,
    val accessOn: Boolean,
    val greyscaleAvailability: GreyscaleAvailability,
    val theme: ThemeMode,
    val version: String,
)
