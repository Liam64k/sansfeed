package app.dimmer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import app.dimmer.data.Use
import app.dimmer.ui.parts.AppFolder
import app.dimmer.ui.parts.AppIcon
import app.dimmer.ui.parts.Page
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.AdvancedScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.LicencesScreen
import app.dimmer.ui.screens.LoadFailedScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.ScheduleScreen
import app.dimmer.ui.screens.SchedulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.UsageScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.AppFace
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.ScheduleFacts
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.UsagePeriod
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.groupsFor
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.newSchedule
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.state.readLicences
import app.dimmer.ui.state.scheduleLines
import app.dimmer.ui.state.usageState

/** One screen in one state. [before] scrolls or taps to reach it. */
class Shot(
    val name: String,
    val before: SemanticsNodeInteractionsProvider.() -> Unit = {},
    val content: @Composable () -> Unit,
)

/** Every screen in every state. */
fun shots(s: Samples): List<Shot> {
    val faces = s.settings.addedApps().map { faceOf(it, s.settings.apps[it], s.phone, s.support) }

    fun up(text: String): SemanticsNodeInteractionsProvider.() -> Unit = { onNode(hasText(text)).performScrollTo() }
    fun open(text: String): SemanticsNodeInteractionsProvider.() -> Unit =
        { onNode(hasText(text)).performScrollTo().performClick() }
    val bottom: SemanticsNodeInteractionsProvider.() -> Unit =
        { repeat(4) { onNode(hasScrollAction()).performTouchInput { swipeUp() } } }

    val withThreads = s.settings.copy(apps = s.settings.apps + (SocialApp.THREADS to AppSettings()))

    val nothing = object : SectionSupport {
        override fun supports(section: Section) = false
    }
    val everyApp = s.settings.copy(apps = SocialApp.entries.associateWith { s.settings.apps[it] ?: AppSettings() }, schedules = emptyList())
    // Long hours and names, which are the hardest to fit.
    val week = s.uses.map { it.copy(millis = it.millis * 13) } + listOf(
        Section.FACEBOOK_MARKETPLACE to 754, Section.FACEBOOK_FEED to 1439, Section.TIKTOK_FEED to 721,
        Section.PINTEREST_HOME to 60, Section.X_HOME to 1,
    ).map { (section, minutes) -> Use(s.uses[0].epochDay - 1, section.app, section, minutes * 60_000L) }

    return listOf(
        Shot("welcome") { WelcomeScreen {} },
        Shot("welcome-after-damage") { WelcomeScreen(resetAfterDamage = true) {} },
        Shot("load-failed") { LoadFailedScreen(false) {} },
        Shot("choose-apps") {
            PickAppsScreen(pickLines(DimmerSettings(), s.phone, s.support), setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), true, {}, {}, {})
        },
        Shot("choose-apps-none") { PickAppsScreen(emptyList(), emptySet(), true, {}, {}, {}) },
        Shot("add-apps") { PickAppsScreen(pickLines(s.settings, s.phone, s.support), emptySet(), false, {}, {}, {}) },
        Shot("access-ask") { AccessScreen(AccessState(AccessStep.ASK, true), {}, {}, {}, {}, {}, {}) },
        Shot("access-ask-already-on", bottom) { AccessScreen(AccessState(AccessStep.ASK, true, accessOn = true), {}, {}, {}, {}, {}, {}) },
        Shot("access-turn-on") { AccessScreen(AccessState(AccessStep.TURN_ON, true), {}, {}, {}, {}, {}, {}) },
        Shot("access-restart") { AccessScreen(AccessState(AccessStep.RESTART, true), {}, {}, {}, {}, {}, {}) },
        Shot("access-pictures") { AccessScreen(AccessState(AccessStep.PICTURES, true), {}, {}, {}, {}, {}, {}) },
        Shot("access-on") { AccessScreen(AccessState(AccessStep.ON, true), {}, {}, {}, {}, {}, {}) },
        Shot("home") { HomeScreen(s.home(), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-access-off") { HomeScreen(s.home(facts = s.phone.copy(access = Access.OFF)), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-not-running") { HomeScreen(s.home(facts = s.phone.copy(access = Access.STUCK)), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-paused") { HomeScreen(s.home(s.settings.copy(enabled = false)), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-ask-pictures") { HomeScreen(s.home(s.settings.copy(pictureConsent = null)), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-none-installed") { HomeScreen(s.home(s.settings.copy(apps = emptyMap()), s.phone.copy(installed = emptySet())), {}, {}, {}, {}, {}, {}, {}) },
        Shot("home-empty") { HomeScreen(s.home(s.settings.copy(apps = emptyMap())), {}, {}, {}, {}, {}, {}, {}) },
        Shot("app") { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-bottom", bottom) { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-all-sections") { RulesScreen(s.app(SocialApp.INSTAGRAM, rules = s.laterSupport), emptyList(), {}, {}, {}, {}) },
        Shot("app-all-sections-bottom", bottom) { RulesScreen(s.app(SocialApp.INSTAGRAM, rules = s.laterSupport), emptyList(), {}, {}, {}, {}) },
        Shot("app-snapchat-all-sections") { RulesScreen(s.app(SocialApp.SNAPCHAT, rules = s.laterSupport), emptyList(), {}, {}, {}, {}) },
        Shot("app-schedule-notes") { ScheduledPage(s) },
        Shot("app-schedule-notes-bottom", bottom) { ScheduledPage(s) },
        Shot("app-button-visible") {
            val hides = s.settings.apps.getValue(SocialApp.INSTAGRAM).let { it.copy(sections = it.sections + (Section.INSTAGRAM_REELS_BUTTON to SectionMode.BLOCK)) }
            val settings = s.settings.copy(apps = mapOf(SocialApp.INSTAGRAM to hides), schedules = emptyList(), pictureConsent = false)
            RulesScreen(appState(SocialApp.INSTAGRAM, settings, s.phone, s.support)!!, emptyList(), {}, {}, {}, {})
        },
        Shot("app-no-parts") { RulesScreen(s.app(SocialApp.THREADS, rules = nothing), emptyList(), {}, {}, {}, {}) },
        Shot("app-x") { Rules(s, SocialApp.X) },
        Shot("app-narrow") { Box(Modifier.width(200.dp)) { Rules(s, SocialApp.INSTAGRAM) } },
        Shot("app-one-part") { Rules(s, SocialApp.TIKTOK) },
        Shot("app-greyscale-needs-access", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.NEEDS_ACCESS) },
        Shot("app-greyscale-mode-off", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.MODE_OFF) },
        Shot("app-greyscale-needs-setup", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.NEEDS_SETUP) },
        Shot("app-greyscale-needs-computer", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.NEEDS_COMPUTER) },
        Shot("app-greyscale-unsupported", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.UNSUPPORTED) },
        Shot("app-sheet-greyscale", open("Greyscale")) { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-sheet-greyscale-videos-blocked", open("Greyscale")) { Rules(s, SocialApp.REDDIT) },
        Shot("all-apps-mixed") { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
        Shot("all-apps-mixed-bottom", bottom) { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
        Shot("all-apps-all-sections") { RulesScreen(allAppsState(s.settings, s.phone, s.laterSupport), faces, {}, {}, {}, {}) },
        Shot("all-apps-all-sections-bottom", bottom) { RulesScreen(allAppsState(s.settings, s.phone, s.laterSupport), faces, {}, {}, {}, {}) },
        Shot("all-apps-same") { RulesScreen(s.all(s.even), faces, {}, {}, {}, {}) },
        Shot("all-apps-sheet-greyscale", open("Greyscale")) { RulesScreen(s.all(withThreads), faces, {}, {}, {}, {}) },
        Shot("advanced") { AdvancedScreen({}, {}, {}) },
        Shot("schedules") { SchedulesScreen(scheduleLines(s.settings, s.phone, s.laterSupport), {}, { _, _ -> }, {}, {}) },
        Shot("schedules-empty") { SchedulesScreen(emptyList(), {}, { _, _ -> }, {}, {}) },
        Shot("schedule-new") { ScheduleNew(s) },
        Shot("schedule-new-no-access", open("Greyscale")) { ScheduleNew(s, GreyStatus.NEEDS_ACCESS) },
        Shot("schedule-dialog-greyscale-setup", open("Greyscale")) { ScheduleNew(s, GreyStatus.NEEDS_SETUP) },
        Shot("schedule-dialog-greyscale-computer", open("Greyscale")) { ScheduleNew(s, GreyStatus.NEEDS_COMPUTER) },
        Shot("schedule-new-24h") { ScheduleNew(s, clock24 = true) },
        Shot("schedule-edit") { ScheduleEdit(s) },
        Shot("schedule-edit-bottom", bottom) { ScheduleEdit(s) },
        Shot("schedule-sheet-apps", open("Apps")) { ScheduleEdit(s) },
        Shot("schedule-sheet-block", open("Block")) { ScheduleNew(s) },
        Shot("schedule-dialog-from", open("From")) { ScheduleNew(s) },
        Shot("schedule-dialog-to-24h", open("To")) { ScheduleNew(s, clock24 = true) },
        Shot("schedule-dialog-discard", {
            onNode(hasContentDescription("Sunday")).performClick()
            onNode(hasContentDescription("Back")).performClick()
        }) { ScheduleNew(s) },
        Shot("usage-today") { UsageScreen(UsagePeriod.TODAY, {}, usageState(s.uses, s.settings, s.phone, s.support), {}) },
        Shot("usage-week") { UsageScreen(UsagePeriod.WEEK, {}, usageState(week, s.settings, s.phone, s.support), {}) },
        Shot("usage-week-bottom", bottom) { UsageScreen(UsagePeriod.WEEK, {}, usageState(week, s.settings, s.phone, s.support), {}) },
        Shot("usage-empty") { UsageScreen(UsagePeriod.TODAY, {}, usageState(emptyList(), s.settings, s.phone, s.support), {}) },
        Shot("home-no-icons") { HomeScreen(homeState(everyApp, Samples().phone, s.laterSupport), {}, {}, {}, {}, {}, {}, {}) },
        Shot("icons") { Icons() },
        Shot("settings") { Settings() },
        Shot("settings-samsung") { Settings(GreyStatus.READY, Access.STUCK, sleepsApps = true) },
        Shot("settings-needs-computer") { Settings(GreyStatus.NEEDS_COMPUTER) },
        Shot("settings-bottom", bottom) { Settings() },
        Shot("licences") {
            val assets = LocalContext.current.assets
            LicencesScreen(remember { readLicences(assets) }) {}
        },
        Shot("settings-sheet-theme", open("Theme")) { Settings() },
        Shot("settings-remove-data", open("Remove all data")) { Settings() },
    )
}

@Composable
private fun Rules(s: Samples, app: SocialApp, greyscale: GreyStatus = GreyStatus.READY) =
    RulesScreen(s.app(app, greyscale), emptyList(), {}, {}, {}, {})

@Composable
private fun Settings(
    greyscale: GreyStatus = GreyStatus.NEEDS_ACCESS, access: Access = Access.ON, sleepsApps: Boolean = false,
) = SettingsScreen(
    SettingsState(false, access, greyscale, ThemeMode.SYSTEM, "0.3.0", sleepsApps), {}, {}, {}, {}, {}, {}, {}, {},
)

private fun scheduleFacts(s: Samples, clock24: Boolean, greyscale: GreyStatus) =
    ScheduleFacts({ groupsFor(it, s.settings, s.laterSupport) }, s.settings.addedApps(), clock24, greyscale)

@Composable
private fun ScheduleNew(s: Samples, greyscale: GreyStatus = GreyStatus.READY, clock24: Boolean = false) =
    ScheduleScreen(newSchedule(s.settings, s.laterSupport), true, scheduleFacts(s, clock24, greyscale), {}, {}, {}, {})

/** One that lasts into the next day, with a lot chosen. */
@Composable
private fun ScheduleEdit(s: Samples) = ScheduleScreen(
    s.settings.schedules.first().copy(
        days = setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.SUNDAY), start = 22 * 60 + 30, end = 11 * 60 + 45,
        apps = setOf(SocialApp.INSTAGRAM, SocialApp.TIKTOK, SocialApp.YOUTUBE), greyscale = true,
    ),
    false, scheduleFacts(s, clock24 = false, GreyStatus.READY), {}, {}, {}, {},
)

/** Everything here is on because of a schedule. */
@Composable
private fun ScheduledPage(s: Samples) {
    val schedule = s.settings.schedules.first().copy(sections = SocialApp.INSTAGRAM.sections.toSet(), end = 12 * 60 + 45, greyscale = true)
    val settings = s.settings.copy(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), schedules = listOf(schedule))
    RulesScreen(appState(SocialApp.INSTAGRAM, settings, s.phone, s.laterSupport)!!, emptyList(), {}, {}, {}, {})
}

/** Every logo as it looks on the page of its app, in a list, grey, and in the folder. */
@Composable
private fun Icons() = Page(title = "Icons") {
    SocialApp.entries.forEach { app ->
        val face = AppFace(app, null, grey = false)
        val grey = face.copy(grey = true)
        Row(
            Modifier.padding(horizontal = 24.dp, vertical = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            AppIcon(face, size = 48.dp)
            AppIcon(face)
            AppIcon(grey)
            AppFolder(listOf(face, grey, grey, face))
        }
    }
    Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), Arrangement.spacedBy(16.dp)) {
        SocialApp.entries.map { AppFace(it, null, grey = false) }.chunked(4).forEach { AppFolder(it, size = 48.dp) }
    }
}
