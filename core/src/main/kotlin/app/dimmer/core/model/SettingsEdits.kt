package app.dimmer.core.model

import app.dimmer.core.rules.RuleSet
import kotlin.math.abs

/**
 * Sections of different apps that are set together: all short videos, and otherwise those with the same name.
 * Built from the catalog, so a section added there shows up here by itself.
 */
data class SectionGroup(val displayName: String, val sections: Set<Section>) {
    companion object {
        const val SHORT_VIDEOS = "Short videos"

        val all: List<SectionGroup> = Section.entries
            .groupBy { if (it.isShortVideo) SHORT_VIDEOS else it.displayName }
            .map { (name, sections) -> SectionGroup(name, sections.toSet()) }
            .sortedBy { it.displayName != SHORT_VIDEOS }

        fun of(section: Section): SectionGroup = all.first { section in it.sections }
    }
}

/**
 * Every change the interface can make to the settings. Each returns a new value and always a valid one.
 *
 * `supports` says which sections have a detection rule, and is the bundled rules unless a test says otherwise.
 * A section without one is hidden from the user, so it is never written here and never decides what is written.
 */
object SettingsEdits {
    private val bundled by lazy { RuleSet.bundled() }

    /** Reads a file the first time, so that must not be on the main thread. */
    val bundledSupport: (Section) -> Boolean = { bundled.supports(it) }

    fun defaultsFor(app: SocialApp, supports: (Section) -> Boolean = bundledSupport): AppSettings =
        // Blocking TikTok's feed is close to blocking all of TikTok, so it starts with a wait instead.
        if (app == SocialApp.TIKTOK) AppSettings(waitBeforeOpening = true)
        else AppSettings(
            sections = app.sections.filter { it.isShortVideo && supports(it) }.associateWith { SectionMode.BLOCK },
        )

    /** Adds [apps]. Each copies the values that all apps already in [s] share, with an exception for TikTok. Apps already there don't change. */
    fun addApps(
        s: DimmerSettings,
        apps: Iterable<SocialApp>,
        supports: (Section) -> Boolean = bundledSupport,
    ): DimmerSettings {
        val added = apps.filter { it !in s.apps }.associateWith { newApp(s, it, supports) }
        return if (added.isEmpty()) s else s.copy(apps = s.apps + added)
    }

    fun removeApp(s: DimmerSettings, app: SocialApp): DimmerSettings = s.copy(apps = s.apps - app)

    /** Undoes a removal. Does nothing if [app] has been added again meanwhile, because those settings are newer. */
    fun putBack(s: DimmerSettings, app: SocialApp, old: AppSettings): DimmerSettings =
        if (app in s.apps) s else s.copy(apps = s.apps + (app to valid(app, old)))

    /** Does nothing if [app] hasn't been added. */
    fun editApp(s: DimmerSettings, app: SocialApp, transform: (AppSettings) -> AppSettings): DimmerSettings {
        val current = s.apps[app] ?: return s
        return s.copy(apps = s.apps + (app to valid(app, transform(current))))
    }

    /** Does nothing if the section's app hasn't been added. */
    fun setSection(s: DimmerSettings, section: Section, mode: SectionMode): DimmerSettings =
        editApp(s, section.app) { it.copy(sections = it.sections + (section to mode)) }

    /** Changes the sections of [group] that are shown in the added apps. */
    fun setGroup(
        s: DimmerSettings,
        group: SectionGroup,
        mode: SectionMode,
        supports: (Section) -> Boolean = bundledSupport,
    ): DimmerSettings = group.sections.filter(supports).fold(s) { all, section -> setSection(all, section, mode) }

    /** "Only in short videos" changes only the apps that have them. The others keep what they had. */
    fun setGreyscaleEverywhere(
        s: DimmerSettings,
        mode: GreyscaleMode,
        supports: (Section) -> Boolean = bundledSupport,
    ): DimmerSettings = s.copy(apps = s.apps.mapValues { (app, old) ->
        if (mode == GreyscaleMode.SHORT_VIDEOS && !hasShortVideos(app, supports)) old else old.copy(greyscale = mode)
    })

    fun editAll(s: DimmerSettings, transform: (AppSettings) -> AppSettings): DimmerSettings =
        s.copy(apps = s.apps.mapValues { (app, old) -> valid(app, transform(old)) })

    /** The modes of the shown sections of [group] in the added apps. More than one when they differ. */
    fun modesOf(
        s: DimmerSettings,
        group: SectionGroup,
        supports: (Section) -> Boolean = bundledSupport,
    ): Set<SectionMode> = group.sections.filter { it.app in s.apps && supports(it) }
        .mapTo(mutableSetOf()) { s.apps.getValue(it.app).modeOf(it) }

    fun hasShortVideos(app: SocialApp, supports: (Section) -> Boolean = bundledSupport): Boolean =
        app.sections.any { it.isShortVideo && supports(it) }

    /** What greyscale does in [app]: nothing for "only in short videos" where there are none. */
    fun greyscaleOf(
        app: SocialApp,
        settings: AppSettings,
        supports: (Section) -> Boolean = bundledSupport,
    ): GreyscaleMode =
        if (settings.greyscale == GreyscaleMode.SHORT_VIDEOS && !hasShortVideos(app, supports)) GreyscaleMode.OFF
        else settings.greyscale

    /**
     * Null when the apps differ or there are none. An app without short videos agrees with "only in short videos"
     * as long as its own greyscale is off.
     */
    fun commonGreyscale(s: DimmerSettings, supports: (Section) -> Boolean = bundledSupport): GreyscaleMode? {
        val modes = s.apps.mapValues { (app, settings) -> greyscaleOf(app, settings, supports) }
        val (able, unable) = modes.entries.partition { hasShortVideos(it.key, supports) }
        val onlyVideos = able.isNotEmpty() && able.all { it.value == GreyscaleMode.SHORT_VIDEOS } &&
            unable.all { it.value == GreyscaleMode.OFF }
        return if (onlyVideos) GreyscaleMode.SHORT_VIDEOS else modes.values.distinct().singleOrNull()
    }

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

    private fun newApp(s: DimmerSettings, app: SocialApp, supports: (Section) -> Boolean): AppSettings {
        val defaults = defaultsFor(app, supports)
        // TikTok is mostly one feed, so what it blocks and how it opens is neither copied to it nor from it.
        val others = s.copy(apps = s.apps - SocialApp.TIKTOK)
        val shown = if (app == SocialApp.TIKTOK) emptyList() else app.sections.filter(supports)
        val shared = shown.mapNotNull { section ->
            modesOf(others, SectionGroup.of(section), supports).singleOrNull()?.let { section to it }
        }
        return AppSettings(
            sections = defaults.sections + shared,
            waitBeforeOpening = defaults.waitBeforeOpening || common(others) { it.waitBeforeOpening } == true,
            waitSeconds = common(s) { it.waitSeconds } ?: defaults.waitSeconds,
            unlockMinutes = common(s) { it.unlockMinutes } ?: defaults.unlockMinutes,
            greyscale = commonGreyscale(s, supports)
                ?.takeIf { it != GreyscaleMode.SHORT_VIDEOS || hasShortVideos(app, supports) } ?: defaults.greyscale,
            dailyLimitMinutes = common(s) { it.dailyLimitMinutes } ?: defaults.dailyLimitMinutes,
        ).let { valid(app, it) }
    }

    private fun nearest(value: Int, choices: List<Int>) = choices.minBy { abs(it.toLong() - value) }
}
