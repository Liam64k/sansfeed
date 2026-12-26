package app.dimmer.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.data.Use
import app.dimmer.ui.theme.DimmerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** Schedules and Usage, from Home and back. */
class AdvancedTest {
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(60)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val work = Schedule(1, Weekday.entries.toSet(), sections = setOf(Section.INSTAGRAM_REELS))
    private val saved = MutableStateFlow(
        DimmerSettings(
            apps = mapOf(SocialApp.INSTAGRAM to AppSettings(), SocialApp.YOUTUBE to AppSettings()),
            onboardingDone = true,
            accessibilityConsent = true, pictureConsent = true,
        ),
    )
    private val fakes = Fakes(saved, installed = setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), accessOn = true)
    private val state = StateRestorationTester(rule)

    private fun start(page: String) {
        val model = fakes.model()
        val phone = Phone(rule.activity)
        state.setContent {
            val snapshot by model.snapshot.collectAsStateWithLifecycle()
            DimmerTheme { DimmerUi(model, snapshot, phone, "1") }
        }
        rule.runOnUiThread { model.refresh() }
        tap("Advanced")
        tap(page)
    }

    @Test fun aNewScheduleIsSavedOnceAndCanBeDeleted() {
        start("Schedules")
        tap("Add schedule")
        waitFor(hasText("Save"))
        // Taps go on while the page slides away.
        rule.mainClock.autoAdvance = false
        rule.onNode(hasText("Save")).performClick()
        repeat(12) {
            rule.mainClock.advanceTimeByFrame()
            val save = rule.onAllNodes(hasText("Save"))
            if (save.fetchSemanticsNodes().size == 1) runCatching { save[0].performClick() }
        }
        rule.mainClock.autoAdvance = true
        waitFor(hasText("Monday to Friday"))
        rule.waitForIdle()
        assertEquals(listOf(1), saved.value.schedules.map { it.id })

        tap("Monday to Friday")
        tap("Delete schedule")
        waitFor(hasText("Add schedule"))
        assertTrue(saved.value.schedules.isEmpty())
    }

    @Test fun aScheduleThatIsNotSavedKeepsItsPage() {
        saved.value = saved.value.copy(schedules = listOf(work))
        start("Schedules")
        tap("Every day")
        rule.onNode(hasContentDescription("Monday")).performClick()
        fakes.failing = true
        tap("Save")
        waitFor(hasText("Couldn't save. Try again."))
        rule.onNode(hasContentDescription("Monday")).assertIsOff()
        assertEquals(listOf(work), saved.value.schedules)
        fakes.failing = false
        tap("Save")
        waitFor(hasText("Add schedule"))
        assertEquals(work.days - Weekday.MONDAY, saved.value.schedules.single().days)
    }

    @Test fun turningThePhoneKeepsWhatWasChanged() {
        saved.value = saved.value.copy(schedules = listOf(work))
        start("Schedules")
        tap("Every day")
        rule.onNode(hasContentDescription("Sunday")).performClick()
        tap("Back")
        waitFor(hasText("Discard changes?"))
        state.emulateSavedInstanceStateRestore()
        waitFor(hasText("Discard changes?"))
        tap("Keep editing")
        rule.onNode(hasContentDescription("Sunday")).assertIsOff()
        tap("Back")
        tap("Discard")
        waitFor(hasText("Add schedule"))
        assertEquals(listOf(work), saved.value.schedules)
    }

    @Test fun theSwitchInTheListIsSaved() {
        saved.value = saved.value.copy(schedules = listOf(work))
        start("Schedules")
        waitFor(isToggleable())
        rule.onNode(isToggleable()).assertIsOn().performClick()
        rule.waitUntil(5_000) { !saved.value.schedules.single().enabled }
        rule.waitForIdle()
        rule.onNode(isToggleable()).assertIsOff()
    }

    @Test fun usageWaitsForTheRealNumbersAndFollowsTheDay() {
        val today = fakes.time.value.toLocalDate().toEpochDay()
        fakes.uses.value = null
        start("Usage")
        waitFor(hasContentDescription("Show, 7 days"))
        assertEquals(0, count("Nothing yet."))
        fakes.uses.value = listOf(
            Use(today, SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED, 5 * 60_000L), Use(today - 1, SocialApp.YOUTUBE, null, 20 * 60_000L),
        )
        waitFor(hasText("Home feed"))
        assertEquals(0, count("YouTube"))
        tap("7 days")
        waitFor(hasText("25 min"))
        tap("Today")
        rule.waitUntil(5_000) { count("YouTube") == 0 }
        fakes.time.value = fakes.time.value.plusDays(1)
        waitFor(hasText("Nothing yet."))
    }

    private fun count(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().size

    private fun waitFor(what: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    /** The words on something that can be tapped, or what it is called. */
    private fun tap(text: String) {
        val what = (hasText(text) or hasContentDescription(text) or hasContentDescription("Show, $text")) and hasClickAction()
        waitFor(what)
        rule.onNode(what).run { runCatching { performScrollTo() }; performClick() }
        rule.waitForIdle()
    }
}
