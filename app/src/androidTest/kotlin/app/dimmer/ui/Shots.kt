package app.dimmer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.LicencesScreen
import app.dimmer.ui.screens.LoadFailedScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.state.readLicences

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

    return listOf(
        Shot("welcome") { WelcomeScreen {} },
        Shot("welcome-after-damage") { WelcomeScreen(resetAfterDamage = true) {} },
        Shot("load-failed") { LoadFailedScreen(false) {} },
        Shot("choose-apps") {
            PickAppsScreen(pickLines(DimmerSettings(), s.phone, s.support), setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), true, {}, {}, {})
        },
        Shot("choose-apps-none") { PickAppsScreen(emptyList(), emptySet(), true, {}, {}, {}) },
        Shot("add-apps") { PickAppsScreen(pickLines(s.settings, s.phone, s.support), emptySet(), false, {}, {}, {}) },
        Shot("access-ask") { AccessScreen(AccessState(AccessStep.ASK, true), {}, {}, {}, {}, {}) },
        Shot("access-ask-already-on", bottom) { AccessScreen(AccessState(AccessStep.ASK, true, accessOn = true), {}, {}, {}, {}, {}) },
        Shot("access-turn-on") { AccessScreen(AccessState(AccessStep.TURN_ON, true), {}, {}, {}, {}, {}) },
        Shot("access-on") { AccessScreen(AccessState(AccessStep.ON, true), {}, {}, {}, {}, {}) },
        Shot("home") { HomeScreen(s.home(), {}, {}, {}, {}, {}, {}) },
        Shot("home-access-off") { HomeScreen(s.home(facts = s.phone.copy(accessOn = false)), {}, {}, {}, {}, {}, {}) },
        Shot("home-paused") { HomeScreen(s.home(s.settings.copy(enabled = false)), {}, {}, {}, {}, {}, {}) },
        Shot("home-none-installed") { HomeScreen(s.home(s.settings.copy(apps = emptyMap()), s.phone.copy(installed = emptySet())), {}, {}, {}, {}, {}, {}) },
        Shot("home-empty") { HomeScreen(s.home(s.settings.copy(apps = emptyMap())), {}, {}, {}, {}, {}, {}) },
        Shot("app") { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-bottom", bottom) { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-some-tested") { RulesScreen(s.app(SocialApp.INSTAGRAM, rules = s.laterSupport), emptyList(), {}, {}, {}, {}) },
        Shot("app-no-parts") { RulesScreen(s.app(SocialApp.THREADS, rules = s.support), emptyList(), {}, {}, {}, {}) },
        Shot("app-x") { Rules(s, SocialApp.X) },
        Shot("app-narrow") { Box(Modifier.width(200.dp)) { Rules(s, SocialApp.INSTAGRAM) } },
        Shot("app-one-part") { Rules(s, SocialApp.TIKTOK) },
        Shot("app-greyscale-needs-access", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.NEEDS_ACCESS) },
        Shot("app-greyscale-mode-off", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.MODE_OFF) },
        Shot("app-greyscale-unsupported", up("Greyscale")) { Rules(s, SocialApp.INSTAGRAM, GreyStatus.UNSUPPORTED) },
        Shot("app-sheet-greyscale", open("Greyscale")) { Rules(s, SocialApp.INSTAGRAM) },
        Shot("app-sheet-greyscale-videos-blocked", open("Greyscale")) { Rules(s, SocialApp.REDDIT) },
        Shot("app-sheet-limit", open("Daily limit")) { Rules(s, SocialApp.INSTAGRAM) },
        Shot("all-apps-mixed") { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
        Shot("all-apps-mixed-bottom", bottom) { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
        Shot("all-apps-same") { RulesScreen(s.all(s.even), faces, {}, {}, {}, {}) },
        Shot("all-apps-sheet-greyscale", open("Greyscale")) { RulesScreen(s.all(withThreads), faces, {}, {}, {}, {}) },
        Shot("all-apps-sheet-limit", open("Daily limit")) { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
        Shot("settings") { Settings() },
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
private fun Settings() = SettingsScreen(
    SettingsState(false, true, GreyStatus.NEEDS_ACCESS, ThemeMode.SYSTEM, "0.1.0"), {}, {}, {}, {}, {}, {}, {},
)
