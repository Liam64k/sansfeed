package app.dimmer.ui.state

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

    fun greyscale(mode: GreyscaleMode): String = when (mode) {
        GreyscaleMode.OFF -> "Off"
        GreyscaleMode.WHOLE_APP -> "Whole app"
        GreyscaleMode.SHORT_VIDEOS -> "Only in short videos"
    }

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
    fun summary(app: SocialApp, s: AppSettings, support: SectionSupport): String {
        val shown = app.sections.filter(support::supports)
        return phrases(
            blocked = shown.filter { s.modeOf(it) == SectionMode.BLOCK }.map { it.displayName },
            waits = shown.filter { s.modeOf(it) == SectionMode.WAIT }.map { it.displayName },
            waitBeforeOpening = s.waitBeforeOpening,
            greyscale = effectiveGreyscale(app, s, support),
            limitMinutes = s.dailyLimitMinutes,
        ) ?: NOTHING_SET
    }

    /** What every app has in common. */
    fun summary(all: RulesState): String {
        fun named(mode: SectionMode) = all.parts.filter { it.mode.valueOrNull == mode }.map { it.name }
        val shared = phrases(
            blocked = named(SectionMode.BLOCK),
            waits = named(SectionMode.WAIT),
            waitBeforeOpening = all.waitBeforeOpening.valueOrNull ?: false,
            greyscale = all.greyscale.valueOrNull ?: GreyscaleMode.OFF,
            limitMinutes = all.dailyLimitMinutes.valueOrNull,
        )
        val mixed = all.parts.any { it.mode == Shared.Mixed } ||
            listOf(all.waitBeforeOpening, all.greyscale, all.dailyLimitMinutes).any { it == Shared.Mixed }
        return shared ?: if (mixed) MIXED else NOTHING_SET
    }

    private fun phrases(
        blocked: List<String>,
        waits: List<String>,
        waitBeforeOpening: Boolean,
        greyscale: GreyscaleMode,
        limitMinutes: Int?,
    ): String? = listOfNotNull(
        blocked.takeIf { it.isNotEmpty() }?.let { "${list(it)} blocked" },
        waits.takeIf { it.isNotEmpty() }?.let { "wait on ${list(it)}" },
        "wait before opening".takeIf { waitBeforeOpening },
        when (greyscale) {
            GreyscaleMode.OFF -> null
            GreyscaleMode.WHOLE_APP -> "greyscale"
            GreyscaleMode.SHORT_VIDEOS -> "greyscale in short videos"
        },
        limitMinutes?.let { "${minutes(it)} a day" },
    ).takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
}

/** Off for "only in short videos" in an app that has none. */
fun effectiveGreyscale(app: SocialApp, s: AppSettings, support: SectionSupport): GreyscaleMode =
    if (s.greyscale == GreyscaleMode.SHORT_VIDEOS && !hasShortVideos(app, support)) GreyscaleMode.OFF else s.greyscale

fun hasShortVideos(app: SocialApp, support: SectionSupport): Boolean =
    app.sections.any { it.isShortVideo && support.supports(it) }
