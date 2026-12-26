package app.dimmer.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

/** An app's page and what is left of it after the app was removed. */
class AppPageTest {
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(60)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val limited = AppSettings(waitSeconds = 45, dailyLimitMinutes = 60)
    private val saved = MutableStateFlow(
        DimmerSettings(
            apps = mapOf(SocialApp.INSTAGRAM to limited, SocialApp.YOUTUBE to AppSettings()),
            onboardingDone = true,
            accessibilityConsent = true,
        ),
    )
    private val fakes = Fakes(saved, installed = setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), accessOn = true)
    private var turns by mutableIntStateOf(0)

    private fun start(model: DimmerViewModel = fakes.model()) {
        val phone = Phone(rule.activity)
        rule.setContent {
            val snapshot by model.snapshot.collectAsStateWithLifecycle()
            // Turning the phone builds every screen anew and keeps only the view model.
            key(turns) { DimmerTheme { DimmerUi(model, snapshot, phone, "1") } }
        }
        rule.runOnUiThread { model.refresh() }
    }

    private fun turn() {
        rule.runOnUiThread { turns++ }
        rule.waitForIdle()
    }

    @Test fun undoIsStillThereAfterTurningThePhone() {
        start()
        tap("Instagram")
        tap("Remove Instagram")
        waitFor(hasText("Undo"))
        turn()
        waitFor(hasText("Instagram removed"))
        tap("Undo")
        rule.waitUntil(5_000) { saved.value.apps[SocialApp.INSTAGRAM] == limited }
        // Used once, it is gone for good.
        turn()
        assertTrue(rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isEmpty())
    }

    @Test fun usedTodayWaitsForTheRealNumber() {
        fakes.usedMillis.value = null
        start()
        tap("Instagram")
        waitFor(hasText("Daily limit"))
        assertEquals(0, count("used"))
        assertEquals(1, count("a day"))
        fakes.usedMillis.value = 0
        waitFor(hasText("used 0\u00A0min today", substring = true))
        fakes.usedMillis.value = 24 * 60_000L
        waitFor(hasText("used 24\u00A0min today", substring = true))
    }

    /** At this density an icon has no size, so none can be drawn. */
    @Test fun anAppWhoseIconCannotBeDrawnIsStillInstalled() {
        val here = Phone(rule.activity).installedIcons().keys
        assertTrue("needs an app or practice app", here.isNotEmpty())
        val tiny = Configuration(rule.activity.resources.configuration).apply { densityDpi = 1 }
        val phone = Phone(rule.activity.createConfigurationContext(tiny))
        assertTrue(phone.installedIcons().isEmpty())
        saved.value = saved.value.copy(apps = here.associateWith { AppSettings() })
        start(fakes.model(phone))
        waitFor(hasText(here.first().displayName))
        assertEquals(0, count("Not installed"))
    }

    private fun count(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun waitFor(what: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        waitFor(hasText(text))
        rule.onNodeWithText(text).run { runCatching { performScrollTo() }; performClick() }
        rule.waitForIdle()
    }
}
