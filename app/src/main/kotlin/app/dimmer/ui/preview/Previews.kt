package app.dimmer.ui.preview

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.theme.DimmerTheme

@Preview(name = "Light", widthDp = 411, heightDp = 914)
@Preview(name = "Dark", widthDp = 411, heightDp = 914, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Largest text", widthDp = 411, heightDp = 914, fontScale = 2f)
@Preview(name = "Dark, largest text", widthDp = 411, heightDp = 914, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
private annotation class Everywhere

private val samples = Samples()
private val faces = samples.settings.addedApps().map { faceOf(it, samples.settings.apps[it], samples.phone, samples.support) }

@Everywhere @Composable private fun Welcome() = DimmerTheme { WelcomeScreen {} }

@Everywhere @Composable private fun ChooseApps() = DimmerTheme {
    PickAppsScreen(pickLines(DimmerSettings(), samples.phone, samples.support), setOf(SocialApp.INSTAGRAM), true, {}, {}, {})
}

@Everywhere @Composable private fun Access() = DimmerTheme {
    AccessScreen(AccessState(AccessStep.ASK, mayBeRestricted = true), {}, {}, {}, {}, {}, {})
}

@Everywhere @Composable private fun Home() = DimmerTheme { HomeScreen(samples.home(), {}, {}, {}, {}, {}, {}, {}) }

@Everywhere @Composable private fun HomeAccessOff() = DimmerTheme {
    HomeScreen(samples.home(facts = samples.phone.copy(access = Access.OFF)), {}, {}, {}, {}, {}, {}, {})
}

@Everywhere @Composable private fun HomeEmpty() = DimmerTheme {
    HomeScreen(samples.home(samples.settings.copy(apps = emptyMap())), {}, {}, {}, {}, {}, {}, {})
}

@Everywhere @Composable private fun App() = DimmerTheme {
    RulesScreen(samples.app(SocialApp.INSTAGRAM), emptyList(), {}, {}, {}, {})
}

@Everywhere @Composable private fun AllApps() = DimmerTheme { RulesScreen(samples.all(), faces, {}, {}, {}, {}) }

@Everywhere @Composable private fun Settings() = DimmerTheme {
    SettingsScreen(
        SettingsState(false, Access.ON, GreyStatus.NEEDS_ACCESS, ThemeMode.SYSTEM, "0.3.0"), {}, {}, {}, {}, {}, {}, {}, {},
    )
}
