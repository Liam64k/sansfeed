package app.dimmer.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.rules.RuleSet
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.LicencesScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.applyEdit
import app.dimmer.ui.state.readLicences
import app.dimmer.ui.theme.DimmerSize
import app.dimmer.ui.theme.DimmerTheme
import app.dimmer.ui.theme.DimmerType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class ScreensTest {
    /** Long, because one test here goes through every screen. */
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(240)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()
    private val samples = Samples()
    private val calls = mutableListOf<Any?>()

    private fun show(content: @Composable () -> Unit) = rule.setContent { DimmerTheme { content() } }

    private fun showApp(app: SocialApp, greyscale: GreyStatus = GreyStatus.READY) = show {
        RulesScreen(samples.app(app, greyscale), emptyList(), { calls += it }, { calls += "open access" }, { calls += "remove" }, {})
    }

    /** Every screen, light and dark, at normal and largest text. */
    @Test fun everyControlIsNamedAndBigEnough() {
        var shot by mutableStateOf<Shot?>(null)
        var dark by mutableStateOf(false)
        var scale by mutableStateOf(1f)
        rule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.DarkMode(dark) then DeviceConfigurationOverride.FontScale(scale),
            ) { shot?.let { key(it.name) { DimmerTheme { it.content() } } } }
        }
        val problems = mutableListOf<String>()
        for (d in listOf(false, true)) for (f in listOf(1f, 2f)) shots(samples).filter { "sheet" !in it.name }.forEach { s ->
            shot = null
            dark = d
            scale = f
            rule.waitForIdle()
            shot = s
            rule.waitForIdle()
            val density = rule.density.density
            rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { node ->
                val name = node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } +
                    node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
                val where = "${s.name} dark=$d text=$f $name"
                if (name.isEmpty()) problems += "no name: $where"
                val w = node.size.width / density
                val h = node.size.height / density
                if (w < 47.9f || h < 47.9f) problems += "too small, $w x $h: $where"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun appPageShowsEverySectionAndSavesEachTap() {
        showApp(SocialApp.INSTAGRAM)
        SocialApp.INSTAGRAM.sections.forEach { section ->
            SectionMode.entries.forEach { mode ->
                val label = mode.name.lowercase().replaceFirstChar { it.uppercase() }
                rule.onNodeWithContentDescription("${section.displayName}, $label").performScrollTo().performClick()
                assertEquals(Edit.Mode(PartKey.One(section), mode), calls.last())
            }
        }
        rule.onNodeWithContentDescription("Reels, Block").assertIsSelected()
        rule.onNodeWithContentDescription("Reels, Allow").assertIsNotSelected()
    }

    @Test fun appPageOffersEveryOtherSetting() {
        showApp(SocialApp.INSTAGRAM)
        rule.onNodeWithText("Wait before opening").performScrollTo().performClick()
        pick("Wait length", "45 sec")
        pick("Open for", "5 min")
        pick("Greyscale", "Only in short videos")
        pick("Daily limit", "1 hour 30 min")
        rule.onNodeWithText("Remove Instagram").performScrollTo().performClick()
        assertEquals(
            listOf(
                Edit.WaitBeforeOpening(true), Edit.WaitSeconds(45), Edit.UnlockMinutes(5),
                Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), Edit.DailyLimit(90), "remove",
            ),
            calls,
        )
    }

    @Test fun greyscaleExplainsTheAccessItNeeds() {
        showApp(SocialApp.YOUTUBE, GreyStatus.NEEDS_ACCESS)
        pick("Greyscale", "Whole app")
        rule.onNodeWithText("Allow ${Words.greyscaleAccess()}").assertExists()
        rule.onNodeWithText("Open settings").performClick()
        assertEquals(listOf(Edit.Greyscale(GreyscaleMode.WHOLE_APP), "open access"), calls)
    }

    @Test fun greyscaleLeadsBackToAModeThatWasTurnedOff() {
        showApp(SocialApp.YOUTUBE, GreyStatus.MODE_OFF)
        pick("Greyscale", "Whole app")
        rule.onNodeWithText("Turn on Dimmer's greyscale mode").assertExists()
        rule.onNodeWithText("Open settings").performClick()
        assertEquals(listOf(Edit.Greyscale(GreyscaleMode.WHOLE_APP), "open access"), calls)
    }

    @Test fun greyscaleCannotBeTappedWhereItDoesNotExist() {
        showApp(SocialApp.YOUTUBE, GreyStatus.UNSUPPORTED)
        rule.onNodeWithText("Greyscale").assertHasNoClickAction()
        rule.onNodeWithText("Unavailable on this phone").assertExists()
    }

    @Test fun anAppWithoutSectionsShowsOnlyItsOtherSettings() {
        val rules = RuleSet.bundled().asSupport()
        show { RulesScreen(samples.app(SocialApp.THREADS, rules = rules), emptyList(), { calls += it }, {}, {}, {}) }
        assertTrue(rule.onAllNodesWithText("Wait shows", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("tested", substring = true).fetchSemanticsNodes().isEmpty())
        listOf("Wait before opening", "Daily limit").forEach { rule.onNodeWithText(it).assertExists() }
        // Nothing here pauses, so how long a pause lasts isn't asked.
        listOf("Wait length", "Open for").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithText("Greyscale").performScrollTo().performClick()
        rule.onNodeWithText("Whole app").assertExists()
        assertTrue(rule.onAllNodesWithText("Only in short videos").fetchSemanticsNodes().isEmpty())
    }

    @Test fun mixedTurnsOnWithTheFirstTap() {
        show { RulesScreen(samples.all(), emptyList(), { calls += it }, {}, {}, {}) }
        SectionMode.entries.forEach {
            val label = it.name.lowercase().replaceFirstChar { c -> c.uppercase() }
            rule.onNodeWithContentDescription("Short videos, $label").assertIsNotSelected()
        }
        assertTrue(rule.onAllNodesWithText("Mixed").fetchSemanticsNodes().isNotEmpty())
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
            .performScrollTo().performClick()
        assertEquals(listOf<Any?>(Edit.WaitBeforeOpening(true)), calls)
    }

    @Test fun accessAsksForAgreementAndCanBeDeclined() {
        show { AccessScreen(AccessState(AccessStep.ASK, false), { calls += "agree" }, { calls += "not now" }, {}, {}, {}) }
        listOf("What it reads", "Why", "Where it goes").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("Nothing leaves this phone", substring = true).assertExists()
        rule.onNodeWithText("Agree").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(listOf<Any?>("agree", "not now"), calls)
    }

    @Test fun homeLeadsBackToAccess() {
        show {
            HomeScreen(samples.home(facts = samples.phone.copy(accessOn = false)), {}, {}, {}, {}, { calls += "access" }, {})
        }
        rule.onNodeWithText("Access is off").assertExists()
        rule.onNodeWithText("Turn on").performClick()
        assertEquals(listOf<Any?>("access"), calls)
    }

    /** Every line there can be, next to an icon on a phone 320 dp wide. */
    @Test fun theAllAppsLineFitsTwoLinesOnTheNarrowestPhone() {
        val both = DimmerSettings(apps = listOf(SocialApp.INSTAGRAM, SocialApp.FACEBOOK).associateWith { AppSettings() })
        fun <T> List<DimmerSettings>.each(values: List<T>, edit: (T) -> Edit) =
            flatMap { s -> values.map { applyEdit(s, null, edit(it), samples.support::supports) } }
        val groups = samples.all(both).parts.filter { it.inEveryApp }.map { it.key }
        assertEquals(3, groups.size)
        val lines = groups.fold(listOf(both)) { all, key -> all.each(SectionMode.entries) { Edit.Mode(key, it) } }
            .each(listOf(false, true)) { Edit.WaitBeforeOpening(it) }
            .each(GreyscaleMode.entries) { Edit.Greyscale(it) }
            .each(AppSettings.DAILY_LIMIT_CHOICES) { Edit.DailyLimit(it) }
            .flatMap { s -> GreyStatus.entries.map { samples.home(s, samples.phone.copy(greyscale = it)).allApps!! } }
            .distinct()
        val tooLong = mutableListOf<String>()
        rule.setContent {
            val narrow = Density(LocalDensity.current.density, fontScale = 1f)
            val measurer = rememberTextMeasurer()
            val width = with(narrow) { (320.dp - DimmerSize.margin * 2 - 40.dp - 16.dp).roundToPx() }
            lines.filterTo(tooLong) {
                measurer.measure(it, DimmerType.secondary, constraints = Constraints(maxWidth = width), density = narrow).lineCount > 2
            }
        }
        rule.waitForIdle()
        assertEquals("of ${lines.size}", emptyList<String>(), tooLong)
    }

    @Test fun emptyHomeInvitesAdding() {
        show { HomeScreen(samples.home(samples.settings.copy(apps = emptyMap())), {}, {}, { calls += "add" }, {}, {}, {}) }
        rule.onNodeWithText("Add apps").performClick()
        assertEquals(listOf<Any?>("add"), calls)
    }

    @Test fun nothingToAddMeansNoButton() {
        val none = samples.phone.copy(installed = emptySet())
        show { HomeScreen(samples.home(facts = none), {}, {}, {}, {}, {}, {}) }
        assertTrue(rule.onAllNodesWithText("Add app").fetchSemanticsNodes().isEmpty())
    }

    @Test fun choicesBecomeAListWhenTheyDoNotFit() {
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                DimmerTheme { Box(Modifier.width(220.dp)) { RulesScreen(samples.app(SocialApp.TIKTOK), emptyList(), { calls += it }, {}, {}, {}) } }
            }
        }
        val (allow, wait) = listOf("Allow", "Wait").map {
            rule.onNodeWithContentDescription("Video feed, $it").performScrollTo().fetchSemanticsNode().boundsInRoot
        }
        assertEquals(allow.left, wait.left)
        assertTrue(wait.top >= allow.bottom)
        rule.onNodeWithContentDescription("Video feed, Block").performScrollTo().performClick()
        assertEquals(SectionMode.BLOCK, (calls.single() as Edit.Mode).mode)
    }

    @Test fun addWaitsForAChoice() {
        show { PickAppsScreen(emptyList(), emptySet(), false, {}, {}, {}) }
        assertTrue(rule.onAllNodesWithText("Add").fetchSemanticsNodes().isEmpty())
    }

    @Test fun removingDataAsksFirst() {
        show {
            SettingsScreen(
                SettingsState(false, true, GreyStatus.READY, ThemeMode.SYSTEM, "1"),
                {}, {}, {}, {}, { calls += "remove" }, {}, {},
            )
        }
        rule.onNodeWithText("Remove all data").performClick()
        assertTrue(calls.isEmpty())
        rule.onNodeWithText("Remove").performClick()
        assertEquals(listOf<Any?>("remove"), calls)
    }

    @Test fun theFontsLicenceIsOneTapFromSettings() {
        var open by mutableStateOf(false)
        show {
            val assets = LocalContext.current.assets
            if (open) LicencesScreen(remember { readLicences(assets) }) { open = false }
            else SettingsScreen(
                SettingsState(false, true, GreyStatus.READY, ThemeMode.SYSTEM, "1"),
                {}, {}, {}, {}, {}, { open = true }, {},
            )
        }
        rule.onNodeWithText("Licences").performScrollTo().performClick()
        rule.onNodeWithText("Copyright 2015 The Google Sans Flex Authors", substring = true).assertIsDisplayed()
        rule.onNodeWithText("DEALINGS IN THE FONT SOFTWARE.", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Version").assertExists()
    }

    private fun pick(row: String, choice: String) {
        rule.onNodeWithText(row).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNode(
            SemanticsMatcher("$choice in a sheet") {
                it.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { t -> t.text == choice } &&
                    SemanticsActions.OnClick in it.config && SemanticsProperties.Selected in it.config
            },
        ).performScrollTo().performClick()
        rule.waitForIdle()
    }
}
