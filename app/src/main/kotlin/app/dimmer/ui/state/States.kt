package app.dimmer.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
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
    /** Works once the user has set up Android's accessibility shortcut for it. */
    NEEDS_SETUP,
    /** Works after one command from a computer. */
    NEEDS_COMPUTER,
    UNSUPPORTED,
}

/** Android's switch for Dimmer, and whether the service behind it runs. */
enum class Access {
    OFF,
    /** Switched on, and it may still come up by itself, as after an update. */
    STARTING,
    /** Switched on, but it doesn't run. Only turning the switch off and on again helps. */
    STUCK,
    ON,
}

enum class HomeNotice {
    ACCESS_OFF,
    ACCESS_STUCK,
    PAUSED,
    /** Agreed to access before Dimmer took pictures. */
    ASK_PICTURES,
}

/** [allApps] is null while there are fewer than two apps to set together. */
data class HomeState(val notice: HomeNotice?, val allApps: String?, val apps: List<AppLine>, val canAdd: Boolean)

sealed interface PartKey {
    val kind: SectionKind

    data class One(val section: Section) : PartKey {
        override val kind get() = section.kind
    }
    data class Group(val group: SectionGroup) : PartKey {
        override val kind get() = group.kind
    }
}

/** A page of an app with Allow or Block, or a switch. [inEveryApp] is false while an app on this page has no such part. */
data class PartLine(
    val key: PartKey,
    val kind: SectionKind,
    val name: String,
    val note: String?,
    val mode: Shared<SectionMode>,
    val inEveryApp: Boolean = true,
)

/** The page for one app, or for all of them when [app] is null. */
data class RulesState(
    val app: AppFace?,
    val parts: List<PartLine>,
    val greyscale: Shared<GreyscaleMode>,
    val greyscaleChoices: List<GreyscaleMode>,
    /** While a schedule turns it grey. */
    val greyscaleNote: String?,
    /** True for all apps when "only in short videos" would leave some of them as they are. */
    val shortVideoGreyscaleSkipsApps: Boolean,
    /** While they all are, "only in short videos" has nothing to turn grey. */
    val shortVideosBlocked: Boolean,
    /** True when "only in short videos" would turn something grey in every app here. */
    val shortVideosCanBeGrey: Boolean,
    val greyscaleStatus: GreyStatus,
)

/** A change made on a rules page. */
sealed interface Edit {
    data class Mode(val key: PartKey, val mode: SectionMode) : Edit
    data class Greyscale(val mode: GreyscaleMode) : Edit
}

data class ScheduleLine(val id: Int, val time: String, val whenAndWhere: String, val what: String, val on: Boolean)

/** What the page for one schedule needs besides the schedule. */
data class ScheduleFacts(
    /** What it can block in the apps it is for. */
    val groups: (Schedule) -> List<SectionGroup>,
    val apps: List<SocialApp>,
    val clock24: Boolean,
    val greyscaleStatus: GreyStatus,
)

enum class UsagePeriod { TODAY, WEEK }

/** [parts] are the names and times of its sections, the longest first. */
data class UsageLine(val face: AppFace, val time: String, val parts: List<Pair<String, String>>)

/** [total] is null for less than a minute. */
data class UsageState(val total: String?, val apps: List<UsageLine>)

data class PickLine(val face: AppFace, val startsWith: String)

enum class AccessStep {
    /** Not agreed yet. */
    ASK,
    /** Agreed, but Android's switch is still off. */
    TURN_ON,
    /** Agreed, and the switch is on, but Dimmer isn't running. */
    RESTART,
    /** On, but not asked yet about pictures. */
    PICTURES,
    ON,
}

/** [accessOn] is Android's own switch. It can still be on from before when the user hasn't agreed yet. */
data class AccessState(
    val step: AccessStep,
    val mayBeRestricted: Boolean,
    val accessOn: Boolean = step == AccessStep.ON,
    /** Whether the user agreed to pictures. Null where Android can't take any. */
    val pictures: Boolean? = true,
)

data class SettingsState(
    val paused: Boolean,
    val access: Access,
    val greyscaleStatus: GreyStatus,
    val theme: ThemeMode,
    val version: String,
    /** Samsung puts apps to sleep that haven't been opened for a while. */
    val sleepsApps: Boolean = false,
)
