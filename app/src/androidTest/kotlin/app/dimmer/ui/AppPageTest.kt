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
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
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

    private val chosen = AppSettings(mapOf(Section.INSTAGRAM_STORIES to SectionMode.BLOCK), GreyscaleMode.WHOLE_APP)
    private val saved = MutableStateFlow(
        DimmerSettings(
            apps = mapOf(SocialApp.INSTAGRAM to chosen, SocialApp.YOUTUBE to AppSettings()),
            onboardingDone = true,
            accessibilityConsent = true, pictureConsent = true,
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
        rule.waitUntil(5_000) { saved.value.apps[SocialApp.INSTAGRAM] == chosen }
        // Used once, it is gone for good.
        turn()
        assertTrue(rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isEmpty())
    }

    @Test fun aScheduleThatBeginsShowsAtOnce() {
        saved.value = saved.value.copy(
            schedules = listOf(Schedule(1, Weekday.entries.toSet(), 12 * 60, 13 * 60, sections = setOf(Section.INSTAGRAM_REELS))),
        )
        start()
        tap("Instagram")
        waitFor(hasText("Reels"))
        assertEquals(0, count("by schedule"))
        fakes.time.value = fakes.time.value.withHour(12).withMinute(0)
        waitFor(hasText("Blocked by schedule until 1:00\u00A0PM"))
        fakes.time.value = fakes.time.value.withHour(13)
        rule.waitUntil(5_000) { count("by schedule") == 0 }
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

    private fun hideReelsButton(answer: String) {
        saved.value = saved.value.copy(pictureConsent = null)
        start()
        tap("Instagram")
        tap("Hide Reels button")
        waitFor(hasText("Match each app's background"))
        // On before the answer.
        rule.waitUntil(5_000) { saved.value.apps.getValue(SocialApp.INSTAGRAM).blocks(Section.INSTAGRAM_REELS_BUTTON) }
        tap(answer)
        rule.waitUntil(5_000) { saved.value.pictureConsent != null }
        waitFor(hasText("Hide Reels button"))
        rule.waitUntil(5_000) { count("Match each app's background") == 0 }
    }

    @Test fun hidingAButtonAsksAboutPictures() {
        hideReelsButton("Agree")
        assertEquals(true, saved.value.pictureConsent)
        assertEquals(0, count("Stays visible"))
        // Agreed, so it isn't asked again.
        tap("Hide Reels button")
        tap("Hide Reels button")
        assertEquals(0, count("Match each app's background"))
    }

    @Test fun aButtonIsHiddenWithoutPicturesToo() {
        hideReelsButton("Not now")
        assertEquals(false, saved.value.pictureConsent)
        waitFor(hasText("Stays visible but blocked"))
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
