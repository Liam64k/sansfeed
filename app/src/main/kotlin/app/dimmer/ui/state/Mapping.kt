package app.dimmer.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Effective
import app.dimmer.core.model.Ending
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Schedules
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.data.Use
import app.dimmer.ui.DimmerViewModel
import app.dimmer.ui.SectionSupport
import java.time.ZonedDateTime

/** What the phone knows, apart from the user's settings. */
data class PhoneFacts(
    val icons: Map<SocialApp, ImageBitmap> = emptyMap(),
    val installed: Set<SocialApp> = emptySet(),
    val access: Access = Access.OFF,
    val greyscale: GreyStatus = GreyStatus.READY,
    /** To the minute. */
    val now: ZonedDateTime = ZonedDateTime.now(),
    val clock24: Boolean = false,
    /** False where Android has no way to, so there is nothing to ask. */
    val takesPictures: Boolean = true,
)

/** Apps always appear in the same order, whatever order they were added in. */
fun DimmerSettings.addedApps(): List<SocialApp> = SocialApp.entries.filter { it in apps }

fun faceOf(app: SocialApp, s: AppSettings?, phone: PhoneFacts, support: SectionSupport) = AppFace(
    app = app,
    icon = phone.icons[app],
    // Only when the screen really will turn grey, so the list never shows something that isn't happening.
    grey = s != null && phone.greyscale == GreyStatus.READY &&
        activeGreyscale(app, s, support) != GreyscaleMode.OFF,
)

/**
 * A button is only hidden in the exact colours of its bar, which takes a picture. Before the user agreed to access at all
 * nothing is said about it, because that question includes this one.
 */
private fun buttonsStayVisible(s: DimmerSettings, phone: PhoneFacts): Boolean =
    !phone.takesPictures || s.accessibilityConsent && s.pictureConsent != true

/** True when [edit] hides a button and the user can still agree to what that takes. */
fun asksForPictures(edit: Edit, s: DimmerSettings, phone: PhoneFacts): Boolean =
    edit is Edit.Mode && edit.mode == SectionMode.BLOCK && edit.key.kind == SectionKind.BUTTON &&
        phone.takesPictures && buttonsStayVisible(s, phone)

/** What will really be seen: "only in short videos" turns nothing grey while all of those are blocked. */
fun activeGreyscale(app: SocialApp, s: AppSettings, support: SectionSupport): GreyscaleMode =
    SettingsEdits.greyscaleOf(app, s, support::supports)
        .takeUnless { it == GreyscaleMode.SHORT_VIDEOS && shortVideosBlocked(mapOf(app to s), support) } ?: GreyscaleMode.OFF

private fun shortVideosBlocked(apps: Map<SocialApp, AppSettings>, support: SectionSupport): Boolean {
    val modes = apps.flatMap { (app, s) -> app.sections.filter { it.isShortVideo && support.supports(it) }.map(s::modeOf) }
    return modes.isNotEmpty() && modes.all { it == SectionMode.BLOCK }
}

private fun shortVideosCanBeGrey(app: SocialApp, s: AppSettings, support: SectionSupport): Boolean =
    SettingsEdits.hasShortVideos(app, support::supports) && !shortVideosBlocked(mapOf(app to s), support)

private fun DimmerSettings.effective(app: SocialApp, phone: PhoneFacts): Effective {
    val s = apps.getValue(app)
    return if (enabled) Schedules.effective(schedules, app, s, phone.now) else Effective(s)
}

/** What is really happening now, for the lists. */
private fun DimmerSettings.withSchedules(phone: PhoneFacts) = copy(apps = apps.mapValues { (app, _) -> effective(app, phone).settings })

fun homeState(s: DimmerSettings, phone: PhoneFacts, support: SectionSupport) = HomeState(
    notice = when {
        // Nothing to turn on for yet.
        s.apps.isEmpty() -> null
        phone.access == Access.OFF || !s.accessibilityConsent -> HomeNotice.ACCESS_OFF
        phone.access == Access.STUCK -> HomeNotice.ACCESS_STUCK
        !s.enabled -> HomeNotice.PAUSED
        phone.takesPictures && s.pictureConsent == null -> HomeNotice.ASK_PICTURES
        else -> null
    },
    allApps = if (s.apps.size < 2) null else Words.summary(allAppsState(s.withSchedules(phone), phone, support)),
    apps = s.withSchedules(phone).let { real ->
        real.addedApps().map { app ->
            AppLine(
                face = faceOf(app, real.apps[app], phone, support),
                summary = if (app in phone.installed) Words.summary(app, real.apps.getValue(app), phone.greyscale, support) else "Not installed",
            )
        }
    },
    canAdd = phone.installed.any { it !in s.apps },
)

fun appState(app: SocialApp, all: DimmerSettings, phone: PhoneFacts, support: SectionSupport): RulesState? {
    val s = all.apps[app] ?: return null
    val now = all.effective(app, phone)
    val visible = buttonsStayVisible(all, phone)
    return RulesState(
        app = faceOf(app, now.settings, phone, support),
        parts = app.sections.filter(support::supports).map { section ->
            PartLine(
                key = PartKey.One(section),
                kind = section.kind,
                name = Words.section(section),
                note = now.blocked[section]?.let { Words.bySchedule(section.kind, it, phone.clock24) }
                    ?: Words.STAYS_VISIBLE.takeIf { visible && section.kind == SectionKind.BUTTON && s.blocks(section) },
                mode = Shared.Same(s.modeOf(section)),
            )
        },
        greyscale = Shared.Same(SettingsEdits.greyscaleOf(app, s, support::supports)),
        greyscaleChoices = GreyscaleMode.entries.filter {
            it != GreyscaleMode.SHORT_VIDEOS || SettingsEdits.hasShortVideos(app, support::supports)
        },
        greyscaleNote = now.grey?.let { Words.greyBySchedule(it, phone.clock24) },
        shortVideoGreyscaleSkipsApps = false,
        shortVideosBlocked = shortVideosBlocked(mapOf(app to s), support),
        shortVideosCanBeGrey = shortVideosCanBeGrey(app, s, support),
        greyscaleStatus = phone.greyscale,
    )
}

/** From then on it no longer holds for every app. */
private fun List<Ending>.earliest() = Ending(mapNotNull { it.at }.minOrNull())

fun allAppsState(all: DimmerSettings, phone: PhoneFacts, support: SectionSupport): RulesState {
    val now = all.apps.keys.associateWith { all.effective(it, phone) }
    val grey = now.values.mapNotNull { it.grey }
    val visible = buttonsStayVisible(all, phone)
    return RulesState(
        app = null,
        parts = SectionGroup.all.mapNotNull { group ->
            val here = group.sections.filter { it.app in all.apps && support.supports(it) }.sortedBy { it.ordinal }
            if (here.isEmpty()) return@mapNotNull null
            val apps = here.map { it.app }.distinct()
            val scheduled = here.mapNotNull { now.getValue(it.app).blocked[it] }
            val bySchedule = when {
                scheduled.isEmpty() -> null
                here.all { now.getValue(it.app).settings.blocks(it) } -> Words.bySchedule(group.kind, scheduled.earliest(), phone.clock24)
                else -> Words.bySchedule(group.kind)
            }
            val mode = Shared.of(SettingsEdits.modesOf(all, group, support::supports))
            val hint = bySchedule
                ?: Words.STAYS_VISIBLE.takeIf { visible && group.kind == SectionKind.BUTTON && mode.valueOrNull == SectionMode.BLOCK }
            PartLine(
                key = PartKey.Group(group),
                kind = group.kind,
                name = Words.group(group),
                // Clearer than leaving people to wonder which app "Popular" is in.
                note = apps.singleOrNull()?.displayName?.let { app ->
                    app + hint?.let { ", " + it.replaceFirstChar(Char::lowercase) }.orEmpty()
                } ?: hint,
                mode = mode,
                inEveryApp = apps.size == all.apps.size,
            )
        },
        greyscale = when {
            all.apps.isEmpty() -> Shared.Same(GreyscaleMode.OFF)
            else -> SettingsEdits.commonGreyscale(all, support::supports)?.let { Shared.Same(it) } ?: Shared.Mixed
        },
        greyscaleChoices = GreyscaleMode.entries.filter {
            it != GreyscaleMode.SHORT_VIDEOS || all.apps.keys.any { app -> SettingsEdits.hasShortVideos(app, support::supports) }
        },
        greyscaleNote = when {
            grey.isEmpty() -> null
            now.values.all { it.settings.greyscale == GreyscaleMode.WHOLE_APP } -> Words.greyBySchedule(grey.earliest(), phone.clock24)
            else -> Words.bySchedule(SectionKind.BUTTON)
        },
        shortVideoGreyscaleSkipsApps = all.apps.keys.any { !SettingsEdits.hasShortVideos(it, support::supports) },
        shortVideosBlocked = shortVideosBlocked(all.apps, support),
        shortVideosCanBeGrey = all.apps.all { (app, s) -> shortVideosCanBeGrey(app, s, support) },
        greyscaleStatus = phone.greyscale,
    )
}

/** Installed apps that aren't added yet, with the settings each would start with. */
fun pickLines(s: DimmerSettings, phone: PhoneFacts, support: SectionSupport): List<PickLine> =
    SocialApp.entries.filter { it in phone.installed && it !in s.apps }.map { app ->
        val start = SettingsEdits.addApps(s, listOf(app), support::supports).apps.getValue(app)
        PickLine(faceOf(app, start, phone, support), Words.summary(app, start, phone.greyscale, support))
    }

/** [app] null means every app. */
fun applyEdit(
    s: DimmerSettings,
    app: SocialApp?,
    edit: Edit,
    supports: (Section) -> Boolean,
): DimmerSettings {
    return when (edit) {
        is Edit.Mode -> when (val key = edit.key) {
            is PartKey.One -> SettingsEdits.setSection(s, key.section, edit.mode)
            is PartKey.Group -> SettingsEdits.setGroup(s, key.group, edit.mode, supports)
        }
        is Edit.Greyscale ->
            if (app == null) SettingsEdits.setGreyscaleEverywhere(s, edit.mode, supports)
            else SettingsEdits.editApp(s, app) { it.copy(greyscale = edit.mode) }
    }
}

/** What [schedule] can block in the apps it is for. */
fun groupsFor(schedule: Schedule, s: DimmerSettings, support: SectionSupport): List<SectionGroup> =
    SectionGroup.all.filter { group ->
        group.sections.any { it.app in s.apps && schedule.covers(it.app) && support.supports(it) }
    }

/** Weekdays from nine to five without short videos, or all of it still to choose where there are none. */
fun newSchedule(s: DimmerSettings, support: SectionSupport): Schedule {
    val weekdays = Weekday.entries.toSet() - setOf(Weekday.SATURDAY, Weekday.SUNDAY)
    val empty = Schedule(DimmerViewModel.NEW_SCHEDULE, days = weekdays)
    val videos = groupsFor(empty, s, support).find { it.displayName == SectionGroup.SHORT_VIDEOS } ?: return empty
    return SettingsEdits.setGroup(empty, videos, blocked = true)
}

fun scheduleLines(s: DimmerSettings, phone: PhoneFacts, support: SectionSupport): List<ScheduleLine> =
    s.schedules.sortedWith(compareBy({ it.start }, { it.id })).map { schedule ->
        ScheduleLine(
            id = schedule.id,
            time = Words.times(schedule, phone.clock24),
            whenAndWhere = listOfNotNull(Words.days(schedule.days), schedule.apps?.let(Words::apps)).joinToString(", "),
            what = Words.what(schedule, groupsFor(schedule, s, support), phone.greyscale),
            on = schedule.enabled,
        )
    }

/** [uses] are those of the period that is shown. Lines under a minute are left out, but count in the total. */
fun usageState(uses: List<Use>, s: DimmerSettings, phone: PhoneFacts, support: SectionSupport): UsageState {
    val now = s.withSchedules(phone)
    val byApp = uses.groupBy { it.app }.mapValues { (_, its) -> its.sumOf { it.millis } }
    return UsageState(
        total = Words.used(byApp.values.sum()).takeIf { byApp.values.sum() >= MINUTE_MILLIS },
        apps = byApp.filterValues { it >= MINUTE_MILLIS }.entries.sortedByDescending { it.value }.map { (app, millis) ->
            val parts = uses.filter { it.app == app }.groupBy { it.section }.mapValues { (_, its) -> its.sumOf { it.millis } }
                .filterValues { it >= MINUTE_MILLIS }
            UsageLine(
                face = faceOf(app, now.apps[app], phone, support),
                time = Words.used(millis),
                // With nothing to tell apart, "Other" would only repeat the total.
                parts = if (parts.keys.all { it == null }) emptyList()
                else parts.entries.sortedWith(compareBy({ it.key == null }, { -it.value }))
                    .map { (section, time) -> (section?.displayName ?: "Other") to Words.used(time) },
            )
        },
    )
}

private const val MINUTE_MILLIS = 60_000L
