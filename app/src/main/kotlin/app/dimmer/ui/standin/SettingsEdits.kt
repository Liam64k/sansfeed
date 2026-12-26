package app.dimmer.ui.standin

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import kotlin.math.abs

/**
 * Stand-in: a copy of Task 7's `app.dimmer.core.model.SettingsEdits`. Delete it at merge and import the real one.
 *
 * Every change the interface can make to the settings. Each returns a new value and always a valid one.
 */
object SettingsEdits {

    fun defaultsFor(app: SocialApp): AppSettings =
        // Blocking TikTok's feed is close to blocking all of TikTok, so it starts with a wait instead.
        if (app == SocialApp.TIKTOK) AppSettings(waitBeforeOpening = true)
        else AppSettings(sections = shortVideos(app, SectionMode.BLOCK))

    /** Adds [apps]. Each copies the values that all apps already in [s] share. Apps already there don't change. */
    fun addApps(s: DimmerSettings, apps: Iterable<SocialApp>): DimmerSettings {
        val added = apps.filter { it !in s.apps }.associateWith { newApp(s, it) }
        return if (added.isEmpty()) s else s.copy(apps = s.apps + added)
    }

    fun removeApp(s: DimmerSettings, app: SocialApp): DimmerSettings = s.copy(apps = s.apps - app)

    /** Does nothing if [app] hasn't been added. */
    fun editApp(s: DimmerSettings, app: SocialApp, transform: (AppSettings) -> AppSettings): DimmerSettings {
        val current = s.apps[app] ?: return s
        return s.copy(apps = s.apps + (app to valid(app, transform(current))))
    }

    /** Does nothing if the section's app hasn't been added. */
    fun setSection(s: DimmerSettings, section: Section, mode: SectionMode): DimmerSettings =
        editApp(s, section.app) { it.copy(sections = it.sections + (section to mode)) }

    fun setShortVideosEverywhere(s: DimmerSettings, mode: SectionMode): DimmerSettings =
        s.copy(apps = s.apps.mapValues { (app, old) ->
            valid(app, old.copy(sections = old.sections + shortVideos(app, mode)))
        })

    fun editAll(s: DimmerSettings, transform: (AppSettings) -> AppSettings): DimmerSettings =
        s.copy(apps = s.apps.mapValues { (app, old) -> valid(app, transform(old)) })

    /** Null when the apps differ, or none of them has short videos. */
    fun commonShortVideoMode(s: DimmerSettings): SectionMode? =
        s.apps.flatMap { (app, settings) -> app.sections.filter { it.isShortVideo }.map(settings::modeOf) }
            .distinct().singleOrNull()

    /**
     * The value every app shares. Null when they differ or there are no apps. For a value that can itself be
     * null, such as the daily limit, use [differs] to tell "no limit" from "mixed".
     */
    fun <T> common(s: DimmerSettings, selector: (AppSettings) -> T): T? =
        s.apps.values.map(selector).distinct().singleOrNull()

    fun <T> differs(s: DimmerSettings, selector: (AppSettings) -> T): Boolean =
        s.apps.values.map(selector).distinct().size > 1

    /** Moves numbers to the nearest choice on offer and drops sections that belong to another app. */
    fun valid(s: DimmerSettings): DimmerSettings =
        s.copy(apps = s.apps.mapValues { (app, settings) -> valid(app, settings) })

    private fun valid(app: SocialApp, a: AppSettings) = a.copy(
        // Allowed sections are left out, so equal settings always compare as equal.
        sections = a.sections.filter { (section, mode) -> section.app == app && mode != SectionMode.ALLOW },
        waitSeconds = nearest(a.waitSeconds, AppSettings.WAIT_SECONDS_CHOICES),
        unlockMinutes = nearest(a.unlockMinutes, AppSettings.UNLOCK_MINUTES_CHOICES),
        // A limit of zero or less can't have been chosen, so it means no limit, not a very strict one.
        dailyLimitMinutes = a.dailyLimitMinutes?.takeIf { it > 0 }
            ?.let { nearest(it, AppSettings.DAILY_LIMIT_CHOICES.filterNotNull()) },
    )

    private fun newApp(s: DimmerSettings, app: SocialApp): AppSettings {
        val defaults = defaultsFor(app)
        return AppSettings(
            sections = commonShortVideoMode(s)?.let { shortVideos(app, it) } ?: defaults.sections,
            waitBeforeOpening = common(s) { it.waitBeforeOpening } ?: defaults.waitBeforeOpening,
            waitSeconds = common(s) { it.waitSeconds } ?: defaults.waitSeconds,
            unlockMinutes = common(s) { it.unlockMinutes } ?: defaults.unlockMinutes,
            greyscale = common(s) { it.greyscale } ?: defaults.greyscale,
            dailyLimitMinutes = common(s) { it.dailyLimitMinutes } ?: defaults.dailyLimitMinutes,
        ).let { valid(app, it) }
    }

    private fun shortVideos(app: SocialApp, mode: SectionMode) =
        app.sections.filter { it.isShortVideo }.associateWith { mode }

    private fun nearest(value: Int, choices: List<Int>) = choices.minBy { abs(it.toLong() - value) }
}
