package app.dimmer.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.ui.theme.DimmerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** Android ends Dimmer and later brings back the page it was on, while the settings are no longer the same. */
class DamagedSettingsTest {
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(60)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val healthy = DimmerSettings(
        apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true, accessibilityConsent = true, pictureConsent = true,
    )
    private val damaged = DimmerSettings(resetAfterDamage = true)
    private val saved = MutableStateFlow(healthy)
    private val fakes = Fakes(saved, installed = setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), accessOn = true)

    /** What one process has. Only what [registry] saves reaches the next one. */
    private inner class Process(kept: Map<String, List<Any?>>?) {
        val model = fakes.model()
        val registry = SaveableStateRegistry(kept) { true }
    }
    private var process by mutableStateOf<Process?>(null)

    private fun start() {
        val phone = Phone(rule.activity)
        rule.setContent {
            val now = process ?: return@setContent
            CompositionLocalProvider(LocalSaveableStateRegistry provides now.registry) {
                val snapshot by now.model.snapshot.collectAsStateWithLifecycle()
                DimmerTheme { DimmerUi(now.model, snapshot, phone, "1") }
            }
        }
        next(healthy)
    }

    private fun next(settings: DimmerSettings) {
        val kept = rule.runOnUiThread { process?.registry?.performSave().also { process = null } }
        // Without a frame in between, the old screens would stay and nothing would be restored.
        rule.waitForIdle()
        rule.runOnUiThread {
            saved.value = settings
            process = Process(kept).also { it.model.refresh() }
        }
        rule.waitForIdle()
    }

    @Test fun welcomeSaysWhatHappenedWhateverPageAndroidBringsBack() {
        start()
        see("Add app")
        next(damaged)
        see(DAMAGED)
    }

    @Test fun alsoFromAPageAboveHome() {
        start()
        tap("Instagram")
        see("Remove Instagram")
        next(damaged)
        see(DAMAGED)
    }

    /** Or the tests above would prove nothing. */
    @Test fun withHealthySettingsThePageComesBack() {
        start()
        tap("Instagram")
        see("Remove Instagram")
        next(healthy)
        see("Remove Instagram")
    }

    @Test fun settingUpAgainGoesOnWhereItWas() {
        start()
        see("Add app")
        next(damaged)
        tap("Get started")
        tap("Instagram")
        next(damaged)
        see("Choose apps")
        assertTrue(rule.onAllNodesWithText(DAMAGED).fetchSemanticsNodes().isEmpty())
        tap("Continue")
        see("Agree")
    }

    private fun see(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    private companion object {
        const val DAMAGED =
            "Dimmer's settings were damaged and had to be reset. Nothing is blocked until you set it up again."
    }
}
