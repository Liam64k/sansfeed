package app.dimmer.ui.state

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.SectionSupport

/** What the phone knows, apart from the user's settings. */
data class PhoneFacts(
    val icons: Map<SocialApp, ImageBitmap> = emptyMap(),
    val installed: Set<SocialApp> = emptySet(),
    val accessOn: Boolean = false,
    val greyscale: GreyStatus = GreyStatus.READY,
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

fun homeState(s: DimmerSettings, phone: PhoneFacts, support: SectionSupport) = HomeState(
    notice = when {
        // Nothing to turn on for yet.
        s.apps.isEmpty() -> null
        !phone.accessOn || !s.accessibilityConsent -> HomeNotice.ACCESS_OFF
        !s.enabled -> HomeNotice.PAUSED
        else -> null
    },
    allApps = if (s.apps.size < 2) null else Words.summary(allAppsState(s, phone, support)),
    apps = s.addedApps().map { app ->
        AppLine(
            face = faceOf(app, s.apps[app], phone, support),
            summary = if (app in phone.installed) Words.summary(app, s.apps.getValue(app), phone.greyscale, support) else "Not installed",
        )
    },
    canAdd = phone.installed.any { it !in s.apps },
)

/** [usedMillis] null means it isn't known yet. */
fun appState(app: SocialApp, all: DimmerSettings, phone: PhoneFacts, support: SectionSupport, usedMillis: Long?): RulesState? {
    val s = all.apps[app] ?: return null
    val shown = app.sections.filter(support::supports)
    val noneProven = shown.isNotEmpty() && shown.none(support::isProven)
    return RulesState(
        app = faceOf(app, s, phone, support),
        noneProven = noneProven,
        parts = shown.map { section ->
            PartLine(
                key = PartKey.One(section),
                name = section.displayName,
                note = if (noneProven || support.isProven(section)) null else "Not fully tested",
                mode = Shared.Same(s.modeOf(section)),
            )
        },
        partsNote = "Home feed includes For You. For You is only recognised in English."
            .takeIf { Section.X_FOR_YOU in shown },
        waitBeforeOpening = Shared.Same(s.waitBeforeOpening),
        canPause = canPause(app, s, support),
        waitSeconds = Shared.Same(s.waitSeconds),
        unlockMinutes = Shared.Same(s.unlockMinutes),
        greyscale = Shared.Same(SettingsEdits.greyscaleOf(app, s, support::supports)),
        greyscaleChoices = GreyscaleMode.entries.filter {
            it != GreyscaleMode.SHORT_VIDEOS || SettingsEdits.hasShortVideos(app, support::supports)
        },
        shortVideoGreyscaleSkipsApps = false,
        shortVideosBlocked = shortVideosBlocked(mapOf(app to s), support),
        shortVideosCanBeGrey = shortVideosCanBeGrey(app, s, support),
        greyscaleStatus = phone.greyscale,
        dailyLimitMinutes = Shared.Same(s.dailyLimitMinutes),
        usedTodayMinutes = usedMillis?.takeIf { s.dailyLimitMinutes != null }?.let { (it / 60_000).toInt() },
    )
}

/** A wait before opening, a waiting section and a daily limit each end in a pause. A blocked section never does. */
private fun canPause(app: SocialApp, s: AppSettings, support: SectionSupport) =
    s.waitBeforeOpening || s.dailyLimitMinutes != null ||
        app.sections.any { support.supports(it) && s.modeOf(it) == SectionMode.WAIT }

fun allAppsState(all: DimmerSettings, phone: PhoneFacts, support: SectionSupport): RulesState {
    fun <T> shared(selector: (AppSettings) -> T): Shared<T> = Shared.of(all.apps.values.map(selector))
    val shown = all.apps.keys.flatMap { it.sections }.filter(support::supports)
    return RulesState(
        app = null,
        noneProven = shown.isNotEmpty() && shown.none(support::isProven),
        parts = SectionGroup.all.mapNotNull { group ->
            val here = group.sections.filter { it.app in all.apps && support.supports(it) }.sortedBy { it.ordinal }
            if (here.isEmpty()) return@mapNotNull null
            val apps = here.map { it.app }.distinct()
            PartLine(
                key = PartKey.Group(group),
                name = group.displayName,
                // Clearer than leaving people to wonder which app "Popular" is in.
                note = apps.singleOrNull()?.displayName,
                mode = Shared.of(SettingsEdits.modesOf(all, group, support::supports)),
                inEveryApp = apps.size == all.apps.size,
            )
        },
        partsNote = null,
        waitBeforeOpening = shared { it.waitBeforeOpening },
        canPause = all.apps.any { (app, s) -> canPause(app, s, support) },
        waitSeconds = shared { it.waitSeconds },
        unlockMinutes = shared { it.unlockMinutes },
        greyscale = when {
            all.apps.isEmpty() -> Shared.Same(GreyscaleMode.OFF)
            else -> SettingsEdits.commonGreyscale(all, support::supports)?.let { Shared.Same(it) } ?: Shared.Mixed
        },
        greyscaleChoices = GreyscaleMode.entries.filter {
            it != GreyscaleMode.SHORT_VIDEOS || all.apps.keys.any { app -> SettingsEdits.hasShortVideos(app, support::supports) }
        },
        shortVideoGreyscaleSkipsApps = all.apps.keys.any { !SettingsEdits.hasShortVideos(it, support::supports) },
        shortVideosBlocked = shortVideosBlocked(all.apps, support),
        shortVideosCanBeGrey = all.apps.all { (app, s) -> shortVideosCanBeGrey(app, s, support) },
        greyscaleStatus = phone.greyscale,
        dailyLimitMinutes = shared { it.dailyLimitMinutes },
        usedTodayMinutes = null,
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
    fun change(transform: (AppSettings) -> AppSettings) =
        if (app == null) SettingsEdits.editAll(s, transform) else SettingsEdits.editApp(s, app, transform)
    return when (edit) {
        is Edit.Mode -> when (val key = edit.key) {
            is PartKey.One -> SettingsEdits.setSection(s, key.section, edit.mode)
            is PartKey.Group -> SettingsEdits.setGroup(s, key.group, edit.mode, supports)
        }
        is Edit.WaitBeforeOpening -> change { it.copy(waitBeforeOpening = edit.on) }
        is Edit.WaitSeconds -> change { it.copy(waitSeconds = edit.seconds) }
        is Edit.UnlockMinutes -> change { it.copy(unlockMinutes = edit.minutes) }
        is Edit.Greyscale ->
            if (app == null) SettingsEdits.setGreyscaleEverywhere(s, edit.mode, supports)
            else change { it.copy(greyscale = edit.mode) }
        is Edit.DailyLimit -> change { it.copy(dailyLimitMinutes = edit.minutes) }
    }
}
