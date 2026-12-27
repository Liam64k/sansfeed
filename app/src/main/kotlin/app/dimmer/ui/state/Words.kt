package app.dimmer.ui.state

import android.Manifest
import android.os.Build
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.Ending
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import app.dimmer.ui.SectionSupport
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Turns settings into the short phrases shown on screen. */
object Words {
    const val MIXED = "Mixed"
    const val NOTHING_SET = "Everything allowed"
    const val FOLLOWING_ONLY = "Following only"
    const val ALL_APPS = "Change every app at once"
    /** Under the switch that hides a button, while Dimmer takes no pictures. */
    const val STAYS_VISIBLE = "Stays visible but blocked"
    /** Letters that always fit two lines next to an icon on a phone 320 dp wide. A shortened line breaks less evenly. */
    private const val WHOLE_LINE = 57
    private const val SHORTENED_LINE = 54

    /** For when none of them is there. */
    val WORKS_WITH: String get() =
        "Dimmer works with ${list(SocialApp.entries.map { it.displayName })}. Install one and it will show up here."

    fun mode(mode: SectionMode): String = when (mode) {
        SectionMode.ALLOW -> "Allow"
        SectionMode.BLOCK -> "Block"
    }

    /** On the page of its app. */
    fun section(section: Section): String = when (section.kind) {
        SectionKind.PAGE -> section.displayName
        SectionKind.SUGGESTED -> FOLLOWING_ONLY
        SectionKind.BUTTON -> "Hide ${section.displayName}"
    }

    /** On the page for all apps. */
    fun group(group: SectionGroup): String = when (group.kind) {
        SectionKind.PAGE -> group.displayName
        SectionKind.SUGGESTED -> FOLLOWING_ONLY
        SectionKind.BUTTON -> if (group.displayName == SectionGroup.BUTTONS) "Hide short video buttons" else "Hide ${group.displayName}"
    }

    fun bySchedule(kind: SectionKind, ending: Ending, clock24: Boolean): String =
        (if (kind == SectionKind.PAGE) "Blocked" else "On") + " by schedule" + until(ending, clock24)

    fun greyBySchedule(ending: Ending, clock24: Boolean): String = "On by schedule" + until(ending, clock24)

    /** For all apps, when a schedule changes only some of them. */
    fun bySchedule(kind: SectionKind): String = (if (kind == SectionKind.PAGE) "Blocked" else "On") + " by schedule in some apps"

    private fun until(ending: Ending, clock24: Boolean): String =
        ending.at?.let { " until ${unbroken(time(it.hour * 60 + it.minute, clock24))}" }.orEmpty()

    /** [minute] of the day, the way the phone shows times. */
    fun time(minute: Int, clock24: Boolean): String =
        LocalTime.of(minute / 60, minute % 60).format(if (clock24) Clock24 else Clock12)

    fun times(schedule: Schedule, clock24: Boolean): String =
        "${unbroken(time(schedule.start, clock24))} to ${unbroken(time(schedule.end, clock24))}"

    private val Clock24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val Clock12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    fun day(day: Weekday): String = day.name.lowercase().replaceFirstChar { it.uppercase() }

    fun days(days: Set<Weekday>): String {
        val weekend = setOf(Weekday.SATURDAY, Weekday.SUNDAY)
        return when {
            days.size == Weekday.entries.size -> "Every day"
            days == Weekday.entries.toSet() - weekend -> "Monday to Friday"
            days == weekend -> "Weekends"
            days.size == 1 -> day(days.single())
            else -> list(Weekday.entries.filter { it in days }.map { day(it).take(3) })
        }
    }

    fun apps(apps: Set<SocialApp>): String = list(SocialApp.entries.filter { it in apps }.map { it.displayName })

    /** [groups] are those the schedule could block. */
    fun what(schedule: Schedule, groups: List<SectionGroup>, grey: GreyStatus): String {
        val blocked = groups.filter { group -> group.sections.any { it in schedule.sections } }
        fun named(kind: SectionKind) = blocked.filter { it.kind == kind }.map { it.displayName }
        return phrases(
            blocked = named(SectionKind.PAGE),
            following = named(SectionKind.SUGGESTED).isNotEmpty(),
            hidden = named(SectionKind.BUTTON),
            greyscale = greyscale(if (schedule.greyscale) GreyscaleMode.WHOLE_APP else GreyscaleMode.OFF, grey),
        ).let(::sentence) ?: "Nothing"
    }

    /** What a schedule blocks, as a short list. */
    fun blocks(schedule: Schedule, groups: List<SectionGroup>): String =
        groups.filter { group -> group.sections.any { it in schedule.sections } }.map { it.displayName }
            .let { if (it.isEmpty()) "Nothing" else list(it) }

    fun used(millis: Long): String = minutes((millis / 60_000).toInt())

    fun minutes(minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        val h = if (hours == 1) "1 hour" else "$hours hours"
        return when {
            hours == 0 -> "$rest min"
            rest == 0 -> h
            else -> "$h $rest min"
        }
    }

    /** A number stays with its unit when a line breaks. */
    private fun unbroken(length: String) = length.replace(' ', '\u00A0')

    fun greyscale(mode: GreyscaleMode): String = when (mode) {
        GreyscaleMode.OFF -> "Off"
        GreyscaleMode.WHOLE_APP -> "Whole app"
        GreyscaleMode.SHORT_VIDEOS -> "Only in short videos"
    }

    /** What Android's own settings call the access that greyscale needs. Renamed in Android 16. */
    fun greyscaleAccess(sdk: Int = Build.VERSION.SDK_INT): String =
        if (sdk >= Build.VERSION_CODES.BAKLAVA) "Modes access" else "Do Not Disturb access"

    const val NEEDS_SETUP = "Needs a one-time setup"
    const val NEEDS_COMPUTER = "Needs a computer once"

    fun isSamsung(manufacturer: String = Build.MANUFACTURER): Boolean = manufacturer.equals("samsung", ignoreCase = true)

    fun access(access: Access): String = when (access) {
        Access.OFF -> "Off"
        Access.STARTING -> "Starting"
        Access.STUCK -> "On, but not running"
        Access.ON -> "On"
    }

    /** For the shortcut that Dimmer presses. The names are those in Android's settings, which Samsung changed. */
    fun greyscaleSteps(manufacturer: String = Build.MANUFACTURER): List<String> = listOf(
        "Turn on Color correction, choose Grayscale, then turn it off again.",
        if (isSamsung(manufacturer))
            "In Accessibility > Accessibility shortcuts > Volume up and down buttons, choose only Color correction."
        else "Tap Color correction shortcut and choose the volume keys. Nothing else may use them.",
        "Come back. Dimmer then presses the shortcut for you.",
    )

    /** What allows greyscale from a computer. [packageName] differs in debug builds. */
    fun greyscaleCommand(packageName: String): String =
        "adb shell pm grant $packageName ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    /** What Dimmer takes a picture of. One window alone is possible since Android 14. */
    fun pictured(sdk: Int = Build.VERSION.SDK_INT): String =
        if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) "its window" else "the screen"

    fun theme(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> "Same as phone"
        ThemeMode.LIGHT -> "Light"
        ThemeMode.DARK -> "Dark"
    }

    fun list(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }

    /** Such as "Reels blocked, greyscale". */
    fun summary(app: SocialApp, s: AppSettings, grey: GreyStatus, support: SectionSupport): String {
        val shown = app.sections.filter(support::supports)
        fun named(kind: SectionKind) = shown.filter { it.kind == kind && s.blocks(it) }.map { it.displayName }
        return phrases(
            blocked = named(SectionKind.PAGE),
            following = named(SectionKind.SUGGESTED).isNotEmpty(),
            hidden = named(SectionKind.BUTTON),
            greyscale = greyscale(activeGreyscale(app, s, support), grey),
        ).let(::sentence) ?: NOTHING_SET
    }

    /** What every app has in common. Parts that only some apps have are left out, so it is true of all of them. */
    fun summary(all: RulesState): String {
        fun named(kind: SectionKind) = all.parts
            .filter { it.kind == kind && it.inEveryApp && it.mode.valueOrNull == SectionMode.BLOCK }.map { it.name }
        return phrases(
            blocked = named(SectionKind.PAGE),
            following = named(SectionKind.SUGGESTED).isNotEmpty(),
            hidden = if (named(SectionKind.BUTTON).isEmpty()) emptyList() else listOf(SectionGroup.BUTTONS),
            greyscale = greyscale(
                all.greyscale.valueOrNull?.takeUnless { it == GreyscaleMode.SHORT_VIDEOS && !all.shortVideosCanBeGrey }
                    ?: GreyscaleMode.OFF,
                all.greyscaleStatus,
            ),
        ).let(::inTwoLines) ?: ALL_APPS
    }

    /** Fits the narrowest phone at normal text size. What comes last gives way first, and the line says so. */
    private fun inTwoLines(phrases: List<String>): String? {
        val whole = sentence(phrases)
        if (whole == null || whole.length <= WHOLE_LINE || phrases.size == 1) return whole
        val shorter = (phrases.size - 1 downTo 1).mapNotNull { sentence(phrases.take(it) + "and more") }
        return shorter.firstOrNull { it.length <= SHORTENED_LINE } ?: shorter.last()
    }

    /** Never says the screen turns grey while it can't. */
    private fun greyscale(mode: GreyscaleMode, status: GreyStatus): String? = when {
        mode == GreyscaleMode.OFF || status == GreyStatus.UNSUPPORTED -> null
        status == GreyStatus.NEEDS_ACCESS -> "greyscale needs access"
        status == GreyStatus.MODE_OFF -> "greyscale is off in Android"
        status == GreyStatus.NEEDS_SETUP -> "greyscale needs setup"
        status == GreyStatus.NEEDS_COMPUTER -> "greyscale needs a computer"
        mode == GreyscaleMode.WHOLE_APP -> "greyscale"
        else -> "greyscale in short videos"
    }

    private fun phrases(
        blocked: List<String>,
        following: Boolean,
        hidden: List<String>,
        greyscale: String?,
    ): List<String> = listOfNotNull(
        blocked.takeIf { it.isNotEmpty() }?.let { "${list(it)} blocked" },
        FOLLOWING_ONLY.lowercase().takeIf { following },
        hidden.takeIf { it.isNotEmpty() }?.let { "${list(it)} hidden" },
        greyscale,
    )

    private fun sentence(phrases: List<String>): String? =
        phrases.takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
}
