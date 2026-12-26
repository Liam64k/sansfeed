package app.dimmer.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode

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

/** Whether the screen can turn grey, and if not, what would fix it. */
enum class GreyStatus {
    READY,
    /** Dimmer isn't allowed to change Android's modes. */
    NEEDS_ACCESS,
    /** Dimmer is allowed to, but its mode was turned off in Android's settings. */
    MODE_OFF,
    UNSUPPORTED,
}

enum class HomeNotice { ACCESS_OFF, PAUSED }

/** [allApps] is null while there are fewer than two apps to set together. */
data class HomeState(val notice: HomeNotice?, val allApps: String?, val apps: List<AppLine>, val canAdd: Boolean)

sealed interface PartKey {
    data class One(val section: Section) : PartKey
    data class Group(val group: SectionGroup) : PartKey
}

/** One line of Allow, Wait, Block. [inEveryApp] is false while an app on this page has no such part. */
data class PartLine(
    val key: PartKey,
    val name: String,
    val note: String?,
    val mode: Shared<SectionMode>,
    val inEveryApp: Boolean = true,
)

/** The page for one app, or for all of them when [app] is null. */
data class RulesState(
    val app: AppFace?,
    val parts: List<PartLine>,
    /** Said once under the parts, instead of on every line. */
    val noneProven: Boolean,
    /** Something to know about these parts. */
    val partsNote: String?,
    val waitBeforeOpening: Shared<Boolean>,
    /** False while nothing here ever shows a pause. How long one lasts then makes no difference. */
    val canPause: Boolean,
    val waitSeconds: Shared<Int>,
    val unlockMinutes: Shared<Int>,
    val greyscale: Shared<GreyscaleMode>,
    val greyscaleChoices: List<GreyscaleMode>,
    /** True for all apps when "only in short videos" would leave some of them as they are. */
    val shortVideoGreyscaleSkipsApps: Boolean,
    /** While they all are, "only in short videos" has nothing to turn grey. */
    val shortVideosBlocked: Boolean,
    /** True when "only in short videos" would turn something grey in every app here. */
    val shortVideosCanBeGrey: Boolean,
    val greyscaleStatus: GreyStatus,
    val dailyLimitMinutes: Shared<Int?>,
    /** Shown only while a limit is set and once it is known. */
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

/** [accessOn] is Android's own switch. It can still be on from before when the user hasn't agreed yet. */
data class AccessState(val step: AccessStep, val mayBeRestricted: Boolean, val accessOn: Boolean = step == AccessStep.ON)

data class SettingsState(
    val paused: Boolean,
    val accessOn: Boolean,
    val greyscaleStatus: GreyStatus,
    val theme: ThemeMode,
    val version: String,
)
