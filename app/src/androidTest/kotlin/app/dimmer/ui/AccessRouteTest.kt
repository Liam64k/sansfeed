package app.dimmer.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** From Agree to access. On an app from outside a store Dimmer is grey in Android's list, and only our page says why. */
class AccessRouteTest {
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(60)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val saved = MutableStateFlow(DimmerSettings())
    private val fakes = Fakes(saved, installed = setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), accessOn = false)
    private val model by lazy { fakes.model() }
    private val opened = mutableListOf<Intent>()

    private fun start() {
        val phone = Phone(object : ContextWrapper(rule.activity) {
            override fun startActivity(intent: Intent) { opened += intent }
            override fun getApplicationContext(): Context = this
        })
        rule.setContent {
            val snapshot by model.snapshot.collectAsStateWithLifecycle()
            DimmerTheme { DimmerUi(model, snapshot, phone, "1") }
        }
        comeBack()
    }

    private fun comeBack(accessOn: Boolean = false) {
        fakes.accessOn = accessOn
        rule.runOnUiThread { model.refresh() }
        rule.waitForIdle()
    }

    private fun setUpUntilAgreed() {
        start()
        tap("Get started")
        tap("Instagram")
        tap("Continue")
        tap("Agree")
        see(TURN_ON)
    }

    @Test fun agreeingShowsTheStepsBeforeAndroidsList() {
        setUpUntilAgreed()
        assertTrue(saved.value.onboardingDone && saved.value.accessibilityConsent && saved.value.pictureConsent == true)
        assertTrue("Android was opened", opened.isEmpty())
        see("If Dimmer is grey there")

        tap("Open settings")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened.single().action)
        comeBack()
        see(TURN_ON)

        tap("Open App info")
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.last().action)
        // A page opened earlier can lack the menu that allows it.
        assertTrue(opened.last().flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        comeBack()
        see(TURN_ON)

        comeBack(accessOn = true)
        see("Add app")
        assertTrue(rule.onAllNodesWithText("Access is off").fetchSemanticsNodes().isEmpty())
    }

    @Test fun backFromTheStepsLeadsHomeAndNotIntoSettingUp() {
        setUpUntilAgreed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        see("Access is off")
        tap("Turn on")
        see(TURN_ON)
    }

    @Test fun aServiceThatDoesNotRunIsTurnedOffAndOnAgain() {
        fakes.switchedOn = true
        saved.value = DimmerSettings(
            apps = mapOf(SocialApp.INSTAGRAM to AppSettings()),
            onboardingDone = true, accessibilityConsent = true, pictureConsent = true,
        )
        start()
        rule.waitUntil(20_000) { rule.onAllNodesWithText("Dimmer isn't running").fetchSemanticsNodes().isNotEmpty() }
        tap("Show how")
        see("Turn Dimmer off and on again")
        tap("Open settings")
        assertEquals(Settings.ACTION_ACCESSIBILITY_SETTINGS, opened.single().action)
        comeBack(accessOn = true)
        see("Access is on")
    }

    @Test fun agreeingLaterShowsTheStepsToo() {
        saved.value = DimmerSettings(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true)
        start()
        tap("Turn on")
        tap("Agree")
        see(TURN_ON)
        assertTrue("Android was opened", opened.isEmpty())
        comeBack(accessOn = true)
        see("Access is on")
    }

    /** Agreed under 0.2.0, which took no pictures. Access stays on whatever the answer is. */
    private fun startAfterUpdate() {
        saved.value = DimmerSettings(
            apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true, accessibilityConsent = true,
        )
        start()
        comeBack(accessOn = true)
        tap("Review")
        see("Pictures")
    }

    private fun answered(pictures: Boolean) {
        see("Add app")
        assertTrue(rule.onAllNodesWithText("Review").fetchSemanticsNodes().isEmpty())
        assertEquals(true to pictures, saved.value.accessibilityConsent to saved.value.pictureConsent)
    }

    @Test fun anUpdateAsksOnceAboutPictures() {
        startAfterUpdate()
        tap("Agree")
        answered(true)
    }

    @Test fun picturesCanBeDeclined() {
        startAfterUpdate()
        tap("Not now")
        answered(false)
    }

    private fun see(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    private companion object {
        const val TURN_ON = "Turn on Dimmer in Android settings"
    }
}
