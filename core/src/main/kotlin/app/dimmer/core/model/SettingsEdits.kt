package app.dimmer.core.model

/**
 * Sections of different apps that are set together: all short videos, all suggested feeds, all buttons, and otherwise
 * those with the same name. Built from the catalog, so a section added there shows up here by itself.
 */
data class SectionGroup(val displayName: String, val kind: SectionKind, val sections: Set<Section>) {
    companion object {
        const val SHORT_VIDEOS = "Short videos"
        const val SUGGESTED = "Suggested feeds"
        const val BUTTONS = "Short video buttons"

        private val otherButtons = setOf(Section.SNAPCHAT_MAP_BUTTON, Section.X_EXPLORE_BUTTON)

        /** Pages first, short videos at the top. */
        val all: List<SectionGroup> = Section.entries.filter { it.partOf == null }
            .groupBy {
                it.kind to when {
                    it.kind == SectionKind.SUGGESTED -> SUGGESTED
                    it.kind == SectionKind.BUTTON && it !in otherButtons -> BUTTONS
                    it.isShortVideo -> SHORT_VIDEOS
                    else -> it.displayName
                }
            }
            .map { (key, sections) -> SectionGroup(key.second, key.first, sections.toSet()) }
            .sortedWith(compareBy({ it.kind }, { it.displayName != SHORT_VIDEOS }))

        fun of(section: Section): SectionGroup = all.first { (section.partOf ?: section) in it.sections }
    }
}

/**
 * Every change the interface can make to the settings. Each returns a new value and always a valid one.
 *
 * `supports` says which sections have a detection rule. A section without one is hidden from the user, so it is never written here and never decides what is written.
 */
object SettingsEdits {
    fun defaultsFor(app: SocialApp, supports: (Section) -> Boolean): AppSettings =
        AppSettings(
            sections = app.sections.filter {
                // Blocking TikTok's feed is close to blocking all of TikTok, so it starts with following only.
                supports(it) && if (app == SocialApp.TIKTOK) it.kind == SectionKind.SUGGESTED else it.isShortVideo
            }.associateWith { SectionMode.BLOCK },
        )

    /** Adds [apps]. Each copies the values that all apps already in [s] share, with an exception for TikTok. Apps already there don't change. */
    fun addApps(
        s: DimmerSettings,
        apps: Iterable<SocialApp>,
        supports: (Section) -> Boolean,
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
        supports: (Section) -> Boolean,
    ): DimmerSettings = group.sections.filter(supports).fold(s) { all, section -> setSection(all, section, mode) }

    /** "Only in short videos" changes only the apps that have them. The others keep what they had. */
    fun setGreyscaleEverywhere(
        s: DimmerSettings,
        mode: GreyscaleMode,
        supports: (Section) -> Boolean,
    ): DimmerSettings = s.copy(apps = s.apps.mapValues { (app, old) ->
        if (mode == GreyscaleMode.SHORT_VIDEOS && !hasShortVideos(app, supports)) old else old.copy(greyscale = mode)
    })

    fun editAll(s: DimmerSettings, transform: (AppSettings) -> AppSettings): DimmerSettings =
        s.copy(apps = s.apps.mapValues { (app, old) -> valid(app, transform(old)) })

    /** The modes of the shown sections of [group] in the added apps. More than one when they differ. */
    fun modesOf(
        s: DimmerSettings,
        group: SectionGroup,
        supports: (Section) -> Boolean,
    ): Set<SectionMode> = group.sections.filter { it.app in s.apps && supports(it) }
        .mapTo(mutableSetOf()) { s.apps.getValue(it.app).modeOf(it) }

    fun hasShortVideos(app: SocialApp, supports: (Section) -> Boolean): Boolean =
        app.sections.any { it.isShortVideo && supports(it) }

    /** What greyscale does in [app]: nothing for "only in short videos" where there are none. */
    fun greyscaleOf(
        app: SocialApp,
        settings: AppSettings,
        supports: (Section) -> Boolean,
    ): GreyscaleMode =
        if (settings.greyscale == GreyscaleMode.SHORT_VIDEOS && !hasShortVideos(app, supports)) GreyscaleMode.OFF
        else settings.greyscale

    /**
     * Null when the apps differ or there are none. An app without short videos agrees with "only in short videos"
     * as long as its own greyscale is off.
     */
    fun commonGreyscale(s: DimmerSettings, supports: (Section) -> Boolean): GreyscaleMode? {
        val modes = s.apps.mapValues { (app, settings) -> greyscaleOf(app, settings, supports) }
        val (able, unable) = modes.entries.partition { hasShortVideos(it.key, supports) }
        val onlyVideos = able.isNotEmpty() && able.all { it.value == GreyscaleMode.SHORT_VIDEOS } &&
            unable.all { it.value == GreyscaleMode.OFF }
        return if (onlyVideos) GreyscaleMode.SHORT_VIDEOS else modes.values.distinct().singleOrNull()
    }

    /** An [Schedule.id] that isn't in use. */
    fun newScheduleId(s: DimmerSettings): Int {
        val used = s.schedules.mapTo(mutableSetOf()) { it.id }
        return generateSequence(1) { it + 1 }.first { it !in used }
    }

    /** Adds [schedule], or replaces the one with its id. */
    fun putSchedule(s: DimmerSettings, schedule: Schedule): DimmerSettings {
        val new = valid(schedule)
        return s.copy(
            schedules = if (s.schedules.any { it.id == new.id }) s.schedules.map { if (it.id == new.id) new else it }
            else s.schedules + new,
        )
    }

    fun removeSchedule(s: DimmerSettings, id: Int): DimmerSettings = s.copy(schedules = s.schedules.filter { it.id != id })

    /** Every section of [group], so an app added later is included as well. */
    fun setGroup(schedule: Schedule, group: SectionGroup, blocked: Boolean): Schedule =
        schedule.copy(sections = if (blocked) schedule.sections + group.sections else schedule.sections - group.sections)

    /**
     * Drops sections that belong to another app and schedules that can't be. Setting up again ends the note about
     * damaged settings. While all data is being removed, nothing else is kept.
     */
    fun valid(s: DimmerSettings): DimmerSettings = if (s.removingData) DimmerSettings(removingData = true) else s.copy(
        apps = s.apps.mapValues { (app, settings) -> valid(app, settings) },
        schedules = s.schedules.distinctBy { it.id }.map(::valid),
        resetAfterDamage = s.resetAfterDamage && !s.onboardingDone,
    )

    private fun valid(schedule: Schedule) = schedule.copy(
        start = schedule.start.coerceIn(0, Schedule.MINUTES_A_DAY - 1),
        end = schedule.end.coerceIn(0, Schedule.MINUTES_A_DAY - 1),
    )

    private fun valid(app: SocialApp, a: AppSettings) = a.copy(
        // Allowed sections are left out, so equal settings always compare as equal.
        sections = a.sections.filter { (section, mode) -> section.app == app && mode != SectionMode.ALLOW },
    )

    private fun newApp(s: DimmerSettings, app: SocialApp, supports: (Section) -> Boolean): AppSettings {
        val defaults = defaultsFor(app, supports)
        // TikTok is mostly one feed, so what it blocks is neither copied to it nor from it.
        val others = s.copy(apps = s.apps - SocialApp.TIKTOK)
        val shown = if (app == SocialApp.TIKTOK) emptyList() else app.sections.filter(supports)
        val shared = shown.mapNotNull { section ->
            modesOf(others, SectionGroup.of(section), supports).singleOrNull()?.let { section to it }
        }
        return AppSettings(
            sections = defaults.sections + shared,
            greyscale = commonGreyscale(s, supports)
                ?.takeIf { it != GreyscaleMode.SHORT_VIDEOS || hasShortVideos(app, supports) } ?: defaults.greyscale,
        ).let { valid(app, it) }
    }
}
