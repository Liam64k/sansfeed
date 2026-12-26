package app.dimmer.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.drawable.toBitmap
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.screens.WelcomeScreen
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.theme.DimmerTheme
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Saves a picture of every screen and state, in whatever theme and text size the phone is set to now.
 * They land in the app's external files folder. `standInIcons` borrows the icons of other apps on the phone
 * for social apps that aren't installed, to judge colour. Those pictures never show the real icon of an app.
 */
class GalleryTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private class Shot(
        val name: String,
        val before: SemanticsNodeInteractionsProvider.() -> Unit = {},
        val content: @Composable () -> Unit,
    )

    @Test fun everyScreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val borrow = InstrumentationRegistry.getArguments().getString("standInIcons") == "true"
        val config = context.resources.configuration
        val prefix = (if (config.isNightModeActive) "dark" else "light") + (if (config.fontScale > 1.5f) "-large" else "")
        val folder = File(context.getExternalFilesDir(null), if (borrow) "borrowed" else "gallery").apply { mkdirs() }
        val icons = Phone(context).installedIcons() + if (borrow) borrowedIcons() else emptyMap()
        val s = Samples(icons)
        val faces = s.settings.addedApps().map { faceOf(it, s.settings.apps[it], s.phone, s.support) }

        fun up(text: String): SemanticsNodeInteractionsProvider.() -> Unit = { onNode(hasText(text)).performScrollTo() }
        fun open(text: String): SemanticsNodeInteractionsProvider.() -> Unit =
            { onNode(hasText(text)).performScrollTo().performClick() }
        val bottom: SemanticsNodeInteractionsProvider.() -> Unit =
            { repeat(4) { onNode(hasScrollAction()).performTouchInput { swipeUp() } } }

        val shots = listOf(
            Shot("welcome") { WelcomeScreen(SocialApp.entries.filter { it in icons }.map { faceOf(it, null, s.phone, s.support) }) {} },
            Shot("choose-apps") {
                PickAppsScreen(pickLines(DimmerSettings(), s.phone, s.support), setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), true, {}, {}, {})
            },
            Shot("choose-apps-none") { PickAppsScreen(emptyList(), emptySet(), true, {}, {}, {}) },
            Shot("add-apps") { PickAppsScreen(pickLines(s.settings, s.phone, s.support), emptySet(), false, {}, {}, {}) },
            Shot("access-ask") { AccessScreen(AccessState(AccessStep.ASK, true), {}, {}, {}, {}, {}) },
            Shot("access-turn-on") { AccessScreen(AccessState(AccessStep.TURN_ON, true), {}, {}, {}, {}, {}) },
            Shot("access-on") { AccessScreen(AccessState(AccessStep.ON, true), {}, {}, {}, {}, {}) },
            Shot("home") { HomeScreen(s.home(), {}, {}, {}, {}, {}, {}) },
            Shot("home-access-off") { HomeScreen(s.home(facts = s.phone.copy(accessOn = false)), {}, {}, {}, {}, {}, {}) },
            Shot("home-paused") { HomeScreen(s.home(s.settings.copy(enabled = false)), {}, {}, {}, {}, {}, {}) },
            Shot("home-empty") { HomeScreen(s.home(s.settings.copy(apps = emptyMap())), {}, {}, {}, {}, {}, {}) },
            Shot("app") { Rules(s, SocialApp.INSTAGRAM) },
            Shot("app-bottom", bottom) { Rules(s, SocialApp.INSTAGRAM) },
            Shot("app-one-part") { Rules(s, SocialApp.TIKTOK) },
            Shot("app-greyscale-needs-access", up("Daily limit")) { Rules(s, SocialApp.INSTAGRAM, GreyscaleAvailability.NEEDS_ACCESS) },
            Shot("app-greyscale-unsupported", up("Daily limit")) { Rules(s, SocialApp.INSTAGRAM, GreyscaleAvailability.UNSUPPORTED) },
            Shot("app-sheet-greyscale", open("Greyscale")) { Rules(s, SocialApp.INSTAGRAM) },
            Shot("app-sheet-limit", open("Daily limit")) { Rules(s, SocialApp.INSTAGRAM) },
            Shot("all-apps-mixed") { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
            Shot("all-apps-mixed-bottom", bottom) { RulesScreen(s.all(), faces, {}, {}, {}, {}) },
            Shot("all-apps-same") { RulesScreen(s.all(s.even), faces, {}, {}, {}, {}) },
            Shot("settings") { Settings() },
            Shot("settings-remove-data", open("Remove all data")) { Settings() },
        )

        var shot by mutableStateOf<Shot?>(null)
        rule.runOnUiThread { rule.activity.enableEdgeToEdge() }
        rule.setContent { shot?.let { key(it.name) { DimmerTheme { it.content() } } } }
        shots.forEach {
            shot = null
            rule.waitForIdle()
            shot = it
            rule.waitForIdle()
            it.before(rule)
            rule.waitForIdle()
            Thread.sleep(250)
            val picture = instrumentation.uiAutomation.takeScreenshot()
            File(folder, "$prefix-${it.name}.png").outputStream().use { out -> picture.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    @Composable
    private fun Rules(s: Samples, app: SocialApp, greyscale: GreyscaleAvailability = GreyscaleAvailability.READY) =
        RulesScreen(s.app(app, greyscale), emptyList(), {}, {}, {}, {})

    @Composable
    private fun Settings() = SettingsScreen(
        SettingsState(false, true, GreyscaleAvailability.NEEDS_ACCESS, ThemeMode.SYSTEM, "0.1.0"), {}, {}, {}, {}, {}, {},
    )

    private fun borrowedIcons(): Map<SocialApp, ImageBitmap> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lenders = listOf(
            "com.google.android.apps.photos", "com.google.android.apps.maps", "com.google.android.youtube", "com.android.chrome",
            "com.google.android.gm", "com.google.android.calendar", "com.google.android.apps.docs", "com.google.android.apps.messaging",
            "com.google.android.deskclock",
        )
        return SocialApp.entries.zip(lenders).mapNotNull { (app, lender) ->
            runCatching { context.packageManager.getApplicationIcon(lender).toBitmap(192, 192).asImageBitmap() }.getOrNull()
                ?.let { app to it }
        }.toMap()
    }
}
