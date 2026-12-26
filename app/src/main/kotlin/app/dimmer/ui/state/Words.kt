package app.dimmer.ui.state

import android.os.Build
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.ui.SectionSupport

/** Turns settings into the short phrases shown on screen. */
object Words {
    const val MIXED = "Mixed"
    const val NOTHING_SET = "Everything allowed"
    const val ALL_APPS = "Change every app at once"
    /** Letters that always fit two lines next to an icon on a phone 320 dp wide. A shortened line breaks less evenly. */
    private const val WHOLE_LINE = 57
    private const val SHORTENED_LINE = 54

    /** For when none of them is there. */
    val WORKS_WITH: String get() =
        "Dimmer works with ${list(SocialApp.entries.map { it.displayName })}. Install one and it will show up here."

    fun mode(mode: SectionMode): String = when (mode) {
        SectionMode.ALLOW -> "Allow"
        SectionMode.WAIT -> "Wait"
        SectionMode.BLOCK -> "Block"
    }

    fun seconds(seconds: Int): String = "$seconds sec"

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

    fun limit(minutes: Int?): String = if (minutes == null) "None" else minutes(minutes)

    /** A number stays with its unit when a line breaks. */
    private fun unbroken(length: String) = length.replace(' ', '\u00A0')

    fun aDay(minutes: Int): String = "${unbroken(minutes(minutes))} a day"

    fun usedToday(minutes: Int): String = "used ${unbroken(minutes(minutes))} today"

    fun waitThenOpen(seconds: Int, minutes: Int): String =
        "${unbroken(seconds(seconds))}, then open for ${unbroken(minutes(minutes))}"

    /** Every app has its own limit, they don't share one. */
    fun limitForEach(minutes: Int): String = "${aDay(minutes)} for each app"

    fun greyscale(mode: GreyscaleMode): String = when (mode) {
        GreyscaleMode.OFF -> "Off"
        GreyscaleMode.WHOLE_APP -> "Whole app"
        GreyscaleMode.SHORT_VIDEOS -> "Only in short videos"
    }

    /** What Android's own settings call the access that greyscale needs. Renamed in Android 16. */
    fun greyscaleAccess(sdk: Int = Build.VERSION.SDK_INT): String =
        if (sdk >= Build.VERSION_CODES.BAKLAVA) "Modes access" else "Do Not Disturb access"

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
        return phrases(
            blocked = shown.filter { s.modeOf(it) == SectionMode.BLOCK }.map { it.displayName },
            waits = shown.filter { s.modeOf(it) == SectionMode.WAIT }.map { it.displayName },
            waitBeforeOpening = s.waitBeforeOpening,
            greyscale = greyscale(activeGreyscale(app, s, support), grey),
            limit = s.dailyLimitMinutes?.let { aDay(it) },
        ).let(::sentence) ?: NOTHING_SET
    }

    /** What every app has in common. Parts that only some apps have are left out, so it is true of all of them. */
    fun summary(all: RulesState): String {
        fun named(mode: SectionMode) = all.parts.filter { it.inEveryApp && it.mode.valueOrNull == mode }.map { it.name }
        val videosOnlyMeansNothing = all.shortVideosBlocked || all.shortVideoGreyscaleSkipsApps
        return phrases(
            blocked = named(SectionMode.BLOCK),
            waits = named(SectionMode.WAIT),
            waitBeforeOpening = all.waitBeforeOpening.valueOrNull ?: false,
            greyscale = greyscale(
                all.greyscale.valueOrNull?.takeUnless { it == GreyscaleMode.SHORT_VIDEOS && videosOnlyMeansNothing }
                    ?: GreyscaleMode.OFF,
                all.greyscaleStatus,
            ),
            limit = all.dailyLimitMinutes.valueOrNull?.let { "${aDay(it)} each" },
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
        mode == GreyscaleMode.WHOLE_APP -> "greyscale"
        else -> "greyscale in short videos"
    }

    private fun phrases(
        blocked: List<String>,
        waits: List<String>,
        waitBeforeOpening: Boolean,
        greyscale: String?,
        limit: String?,
    ): List<String> = listOfNotNull(
        blocked.takeIf { it.isNotEmpty() }?.let { "${list(it)} blocked" },
        waits.takeIf { it.isNotEmpty() }?.let { "wait before ${list(it)}" },
        "wait before opening".takeIf { waitBeforeOpening },
        greyscale,
        limit,
    )

    private fun sentence(phrases: List<String>): String? =
        phrases.takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
}
