package app.dimmer.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.theme.DimmerTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.time.ZoneId

/** The Add apps page next to a removal that is undone while the page is open. */
class AddAppsTest {
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(60)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()

    private val saved = MutableStateFlow(
        DimmerSettings(
            apps = mapOf(
                SocialApp.INSTAGRAM to AppSettings(dailyLimitMinutes = 15),
                SocialApp.YOUTUBE to AppSettings(dailyLimitMinutes = 60),
            ),
            onboardingDone = true,
            accessibilityConsent = true,
        ),
    )

    private val store = object : SettingsStore {
        override val settings = saved
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) = saved.update(transform)
    }
    private val unlocks = object : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) = Unit
        override suspend fun clear() = Unit
    }
    private val usage = object : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = flowOf(0)
        override suspend fun usedMillis(app: SocialApp, epochDay: Long) = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId) = Unit
        override suspend fun clear() = Unit
    }
    private val greyscale = object : Greyscale {
        override val availability = MutableStateFlow(GreyscaleAvailability.READY)
        override fun refresh() = Unit
        override fun set(enabled: Boolean) = Unit
        override fun recover() = Unit
    }
    private val support = object : SectionSupport {
        override fun supports(section: Section) = true
        override fun isProven(section: Section) = true
    }
    private val info = object : PhoneInfo {
        override fun installedIcons() = listOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE, SocialApp.SNAPCHAT, SocialApp.REDDIT)
            .associateWith { ImageBitmap(8, 8) }
        override fun accessOn() = true
        override fun greyscaleAllowed() = true
        override val today = MutableStateFlow(100L)
    }

    /** Removes YouTube and opens Add apps, with the message that offers Undo still there. */
    private fun removeYouTubeAndOpenAddApps() {
        val model = DimmerViewModel(info) { UiServices(store, usage, unlocks, greyscale, support) }
        val phone = Phone(rule.activity)
        rule.setContent {
            val snapshot by model.snapshot.collectAsStateWithLifecycle()
            DimmerTheme { DimmerUi(model, snapshot, phone, "1") }
        }
        rule.runOnUiThread { model.refresh() }
        tap("YouTube")
        tap("Remove YouTube")
        waitFor(hasText("Undo"))
        tap("Add app")
        waitFor(line("Snapchat"))
    }

    @Test fun undoChangesWhatTheOtherAppsStartWith() {
        removeYouTubeAndOpenAddApps()
        assertTrue(rowSays("Snapchat", "15 min a day"))

        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { SocialApp.YOUTUBE in saved.value.apps }
        rule.waitForIdle()
        // The two limits differ, so a new app gets none. The page has to say the same.
        val promisesLimit = rowSays("Snapchat", "a day")
        rule.onNode(line("Snapchat")).performClick()
        rule.onNodeWithText("Add").performClick()
        rule.waitUntil(5_000) { SocialApp.SNAPCHAT in saved.value.apps }
        assertEquals(null, saved.value.apps.getValue(SocialApp.SNAPCHAT).dailyLimitMinutes)
        assertEquals("the page promised a limit", false, promisesLimit)
    }

    @Test fun anAppThatIsBackCanNoLongerBeAdded() {
        removeYouTubeAndOpenAddApps()
        rule.onNode(line("YouTube")).performClick()
        rule.onNodeWithText("Undo").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(line("YouTube")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Add").assertIsNotEnabled()
    }

    @Test fun theListStandsStillWhileThePageLeaves() {
        removeYouTubeAndOpenAddApps()
        rule.onNode(line("Snapchat")).performClick()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Add").performClick()
        var framesAfterSaving = 0
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end) {
            rule.mainClock.advanceTimeByFrame()
            val wasSaved = SocialApp.SNAPCHAT in saved.value.apps
            if (rule.onAllNodesWithText(EXPLANATION).fetchSemanticsNodes().isEmpty()) break
            assertEquals("frame $framesAfterSaving", 1, rule.onAllNodes(line("Snapchat")).fetchSemanticsNodes().size)
            assertTrue("frame $framesAfterSaving", rowSays("Snapchat", "15 min a day"))
            if (wasSaved) framesAfterSaving++
        }
        rule.mainClock.autoAdvance = true
        assertTrue("the page never left", rule.onAllNodesWithText(EXPLANATION).fetchSemanticsNodes().isEmpty())
        assertTrue("the page was gone before it could be watched", framesAfterSaving > 1)
    }

    private fun line(app: String) = hasText(app) and isToggleable()

    /** Numbers are held to their unit with non-breaking spaces. */
    private fun rowSays(app: String, words: String): Boolean = rule.onNode(line(app)).fetchSemanticsNode()
        .config[SemanticsProperties.Text].any { words in it.text.replace('\u00A0', ' ') }

    private fun waitFor(what: SemanticsMatcher) =
        rule.waitUntil(10_000) { rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        waitFor(hasText(text))
        rule.onNodeWithText(text).run { runCatching { performScrollTo() }; performClick() }
        rule.waitForIdle()
    }

    private companion object {
        const val EXPLANATION = "Each app starts with the setting shown under it. You can change everything later."
    }
}
