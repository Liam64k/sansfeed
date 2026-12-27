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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.screens.AccessScreen
import app.dimmer.ui.screens.HomeScreen
import app.dimmer.ui.screens.LicencesScreen
import app.dimmer.ui.screens.PickAppsScreen
import app.dimmer.ui.screens.RulesScreen
import app.dimmer.ui.screens.ScheduleScreen
import app.dimmer.ui.screens.SchedulesScreen
import app.dimmer.ui.screens.SettingsScreen
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.AccessState
import app.dimmer.ui.state.AccessStep
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.ScheduleFacts
import app.dimmer.ui.state.SettingsState
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.addedApps
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.applyEdit
import app.dimmer.ui.state.groupsFor
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.newSchedule
import app.dimmer.ui.state.readLicences
import app.dimmer.ui.state.scheduleLines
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
    @get:Rule(order = 0) val timeout: Timeout = Timeout.seconds(480)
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
        for (d in listOf(false, true)) for (f in listOf(1f, 2f)) shots(samples).filter { "dialog" !in it.name }.forEach { s ->
            shot = null
            dark = d
            scale = f
            rule.waitForIdle()
            shot = s
            rule.waitForIdle()
            // A sheet is only there after a tap. Its own window has the phone's text size.
            if ("sheet" in s.name) {
                if (f != 1f) return@forEach
                s.before(rule)
                rule.waitForIdle()
            }
            val density = rule.density.density
            rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { node ->
                val name = node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } +
                    node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
                val where = "${s.name} dark=$d text=$f $name"
                if (name.isEmpty()) problems += "no name: $where"
                val w = node.size.width / density
                val h = node.size.height / density
                // What Material adds to every sheet for screen readers.
                if (SHEET_PARTS.any { it in name }) return@forEach
                if (w < 47.9f || h < 47.9f) problems += "too small, $w x $h: $where"
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun appPageShowsEverySectionAndSavesEachTap() {
        showApp(SocialApp.INSTAGRAM)
        SocialApp.INSTAGRAM.sections.filter { it.kind == SectionKind.PAGE && samples.support.supports(it) }.forEach { section ->
            SectionMode.entries.forEach { mode ->
                val label = mode.name.lowercase().replaceFirstChar { it.uppercase() }
                rule.onNodeWithContentDescription("${section.displayName}, $label").performScrollTo().performClick()
                assertEquals(Edit.Mode(PartKey.One(section), mode), calls.last())
            }
        }
        rule.onNodeWithContentDescription("Reels, Block").assertIsSelected()
        rule.onNodeWithContentDescription("Reels, Allow").assertIsNotSelected()
    }

    @Test fun suggestedFeedsAndButtonsAreSwitches() {
        var state by mutableStateOf(samples.settings)
        show {
            RulesScreen(
                appState(SocialApp.INSTAGRAM, state, samples.phone, samples.laterSupport)!!, emptyList(),
                { calls += it; state = applyEdit(state, SocialApp.INSTAGRAM, it) { true } }, {}, {}, {},
            )
        }
        listOf("Following only" to Section.INSTAGRAM_SUGGESTED, "Hide Reels button" to Section.INSTAGRAM_REELS_BUTTON).forEach { (name, section) ->
            val line = rule.onNode(hasText(name) and isToggleable()).performScrollTo().assertIsOff()
            line.performClick().assertIsOn()
            assertEquals(Edit.Mode(PartKey.One(section), SectionMode.BLOCK), calls.last())
            line.performClick().assertIsOff()
            assertEquals(Edit.Mode(PartKey.One(section), SectionMode.ALLOW), calls.last())
        }
    }

    @Test fun aScheduleNoteLeavesTheOwnChoiceVisible() {
        val s = samples.settings.copy(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()))
        show { RulesScreen(appState(SocialApp.INSTAGRAM, s, samples.phone, samples.laterSupport)!!, emptyList(), {}, {}, {}, {}) }
        // Reels, Stories and nothing else.
        assertEquals(2, rule.onAllNodesWithText("Blocked by schedule until", substring = true).fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription("Reels, Allow").assertIsSelected()
    }

    @Test fun appPageOffersGreyscaleAndRemoving() {
        showApp(SocialApp.INSTAGRAM)
        pick("Greyscale", "Only in short videos")
        rule.onNodeWithText("Remove Instagram").performScrollTo().performClick()
        assertEquals(listOf(Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), "remove"), calls)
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

    @Test fun greyscaleIsSetUpInAndroidsSettings() {
        var status by mutableStateOf(GreyStatus.NEEDS_SETUP)
        show { RulesScreen(samples.app(SocialApp.YOUTUBE, status), emptyList(), { calls += it }, { calls += "open access" }, {}, {}) }
        pick("Greyscale", "Whole app")
        rule.onNodeWithText("Open settings").performClick()
        assertEquals(listOf(Edit.Greyscale(GreyscaleMode.WHOLE_APP), "open access"), calls)
        // The steps are still there on the way back, until it works.
        rule.onNodeWithText("Set up greyscale").assertExists()
        status = GreyStatus.READY
        rule.waitForIdle()
        rule.onNodeWithText("Set up greyscale").assertDoesNotExist()
    }

    @Test fun greyscaleCanStillBeAllowedFromAComputer() {
        showApp(SocialApp.YOUTUBE, GreyStatus.NEEDS_SETUP)
        pick("Greyscale", "Whole app")
        rule.onNodeWithText("Use a computer instead").performScrollTo().performClick()
        seeCommand("Back")
        rule.onNodeWithText("Set up greyscale").assertExists()
    }

    @Test fun greyscaleSetupCanBeOpenedAgain() {
        showApp(SocialApp.YOUTUBE, GreyStatus.NEEDS_SETUP)
        repeat(2) {
            pick("Greyscale", "Whole app")
            rule.onNodeWithText("Set up greyscale").assertExists()
            rule.onNodeWithText("Not now").performClick()
            rule.onNodeWithText("Set up greyscale").assertDoesNotExist()
        }
    }

    @Test fun greyscaleShowsTheCommandForAComputer() {
        showApp(SocialApp.YOUTUBE, GreyStatus.NEEDS_COMPUTER)
        pick("Greyscale", "Whole app")
        seeCommand()
        assertEquals(listOf<Any?>(Edit.Greyscale(GreyscaleMode.WHOLE_APP)), calls)
    }

    @Test fun settingsShowTheCommandForAComputer() {
        show {
            SettingsScreen(
                SettingsState(false, Access.ON, GreyStatus.NEEDS_COMPUTER, ThemeMode.SYSTEM, "1"), {},
                {}, {}, { calls += "open access" }, {}, {}, {}, {},
            )
        }
        rule.onNodeWithText("Needs a computer once").performScrollTo().performClick()
        seeCommand()
        assertTrue(calls.isEmpty())
    }

    /** Share opens Android's own sheet, so it is only looked at. */
    private fun seeCommand(leave: String = "Close") {
        val command = rule.onNodeWithText(Words.greyscaleCommand(rule.activity.packageName))
        command.assertExists()
        rule.onNodeWithText("Share").assertHasClickAction()
        rule.onNodeWithText(leave).performClick()
        command.assertDoesNotExist()
    }

    @Test fun greyscaleCannotBeTappedWhereItDoesNotExist() {
        showApp(SocialApp.YOUTUBE, GreyStatus.UNSUPPORTED)
        rule.onNodeWithText("Greyscale").assertHasNoClickAction()
        rule.onNodeWithText("Unavailable on this phone").assertExists()
    }

    @Test fun anAppWithoutSectionsShowsOnlyItsOtherSettings() {
        val nothing = object : SectionSupport {
            override fun supports(section: Section) = false
        }
        show { RulesScreen(samples.app(SocialApp.THREADS, rules = nothing), emptyList(), { calls += it }, {}, {}, {}) }
        listOf("Allow", "Block").forEach { rule.onAllNodesWithContentDescription(it, substring = true).assertCountEquals(0) }
        rule.onNodeWithText("Greyscale").performScrollTo().performClick()
        rule.onNodeWithText("Whole app").assertExists()
        assertTrue(rule.onAllNodesWithText("Only in short videos").fetchSemanticsNodes().isEmpty())
    }

    @Test fun mixedTurnsOnWithTheFirstTap() {
        val s = samples.settings
        show { RulesScreen(allAppsState(s, samples.phone, samples.laterSupport), emptyList(), { calls += it }, {}, {}, {}) }
        SectionMode.entries.forEach {
            val label = it.name.lowercase().replaceFirstChar { c -> c.uppercase() }
            rule.onNodeWithContentDescription("Short videos, $label").assertIsNotSelected()
        }
        assertTrue(rule.onAllNodesWithText("Mixed").fetchSemanticsNodes().isNotEmpty())
        // Following only is on in TikTok and off in Instagram.
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
            .performScrollTo().performClick()
        val edit = calls.single() as Edit.Mode
        assertEquals(SectionKind.SUGGESTED to SectionMode.BLOCK, (edit.key as PartKey.Group).group.kind to edit.mode)
    }

    @Test fun accessAsksForAgreementAndCanBeDeclined() {
        show { AccessScreen(AccessState(AccessStep.ASK, false), { calls += "agree" }, { calls += "not now" }, {}, {}, {}, {}) }
        listOf("What it reads", "Pictures", "Why", "Where it goes").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("Dimmer has no internet access", substring = true).assertExists()
        rule.onNodeWithText("Agree").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(listOf<Any?>("agree", "not now"), calls)
    }

    @Test fun picturesCanBeTurnedOffLater() {
        show { AccessScreen(AccessState(AccessStep.ON, false), {}, {}, { calls += it }, {}, {}, {}) }
        rule.onNode(hasText("Match background colours") and isToggleable()).performScrollTo().assertIsOn().performClick()
        assertEquals(listOf<Any?>(false), calls)
    }

    @Test fun onlySamsungHasAListOfAppsThatNeverSleep() {
        var samsung by mutableStateOf(false)
        show {
            SettingsScreen(
                SettingsState(false, Access.ON, GreyStatus.READY, ThemeMode.SYSTEM, "1", samsung),
                {}, {}, { calls += "never sleeping" }, {}, {}, {}, {}, {},
            )
        }
        rule.onNodeWithText("Never sleeping apps").assertDoesNotExist()
        samsung = true
        rule.onNodeWithText("Never sleeping apps").performScrollTo().performClick()
        assertEquals(listOf<Any?>("never sleeping"), calls)
    }

    @Test fun homeLeadsBackToAccess() {
        show {
            HomeScreen(samples.home(facts = samples.phone.copy(access = Access.OFF)), {}, {}, {}, {}, {}, { calls += "access" }, {})
        }
        rule.onNodeWithText("Access is off").assertExists()
        rule.onNodeWithText("Turn on").performClick()
        assertEquals(listOf<Any?>("access"), calls)
    }

    /** Every line there can be, next to an icon on a phone 320 dp wide. */
    @Test fun theAllAppsLineFitsTwoLinesOnTheNarrowestPhone() {
        val both = DimmerSettings(apps = listOf(SocialApp.INSTAGRAM, SocialApp.FACEBOOK).associateWith { AppSettings() })
        fun <T> List<DimmerSettings>.each(values: List<T>, edit: (T) -> Edit) =
            flatMap { s -> values.map { applyEdit(s, null, edit(it), samples.laterSupport::supports) } }
        val groups = allAppsState(both, samples.phone, samples.laterSupport).parts.filter { it.inEveryApp }.map { it.key }
        assertEquals(4, groups.size)
        val lines = groups.fold(listOf(both)) { all, key -> all.each(SectionMode.entries) { Edit.Mode(key, it) } }
            .each(GreyscaleMode.entries) { Edit.Greyscale(it) }
            .flatMap { s -> GreyStatus.entries.map { homeState(s, samples.phone.copy(greyscale = it), samples.laterSupport).allApps!! } }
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
        show { HomeScreen(samples.home(samples.settings.copy(apps = emptyMap())), {}, {}, { calls += "add" }, {}, {}, {}, {}) }
        rule.onNodeWithText("Add apps").performClick()
        assertEquals(listOf<Any?>("add"), calls)
    }

    @Test fun nothingToAddMeansNoButton() {
        val none = samples.phone.copy(installed = emptySet())
        show { HomeScreen(samples.home(facts = none), {}, {}, {}, {}, {}, {}, {}) }
        assertTrue(rule.onAllNodesWithText("Add app").fetchSemanticsNodes().isEmpty())
    }

    @Test fun choicesBecomeAListWhenTheyDoNotFit() {
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) {
                DimmerTheme { Box(Modifier.width(220.dp)) { RulesScreen(samples.app(SocialApp.TIKTOK), emptyList(), { calls += it }, {}, {}, {}) } }
            }
        }
        val (allow, block) = listOf("Allow", "Block").map {
            rule.onNodeWithContentDescription("Video feed, $it").performScrollTo().fetchSemanticsNode().boundsInRoot
        }
        assertEquals(allow.left, block.left)
        assertTrue(block.top >= allow.bottom)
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
                SettingsState(false, Access.ON, GreyStatus.READY, ThemeMode.SYSTEM, "1"), {},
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
                SettingsState(false, Access.ON, GreyStatus.READY, ThemeMode.SYSTEM, "1"), {},
                {}, {}, {}, {}, {}, { open = true }, {},
            )
        }
        rule.onNodeWithText("Licences").performScrollTo().performClick()
        rule.onNodeWithText("Copyright 2015 The Google Sans Flex Authors", substring = true).assertIsDisplayed()
        rule.onNodeWithText("DEALINGS IN THE FONT SOFTWARE.", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Version").assertExists()
    }

    // Schedules

    private fun showSchedule(saved: Schedule = newSchedule(samples.settings, samples.laterSupport), isNew: Boolean = true, grey: GreyStatus = GreyStatus.READY) = show {
        ScheduleScreen(
            saved, isNew,
            ScheduleFacts({ groupsFor(it, samples.settings, samples.laterSupport) }, samples.settings.addedApps(), false, grey),
            { calls += it }, { calls += "delete" }, { calls += "open access" }, { calls += "back" },
        )
    }

    @Test fun aNewScheduleCanBeSavedAsItIs() {
        showSchedule()
        rule.onNodeWithText("Delete schedule").assertDoesNotExist()
        rule.onNodeWithText("Save").performClick()
        assertEquals(listOf<Any?>(newSchedule(samples.settings, samples.laterSupport)), calls)
    }

    @Test fun everyPartOfAScheduleCanBeChanged() {
        val saved = samples.settings.schedules.first()
        showSchedule(saved, isNew = false)
        rule.onNodeWithContentDescription("Monday").assertIsOn().performClick().assertIsOff()
        rule.onNodeWithContentDescription("Sunday").assertIsOff().performClick().assertIsOn()

        tap("Apps")
        inSheet("All apps").assertIsOn()
        inSheet("Instagram").assertIsOff().performClick().assertIsOn()
        inSheet("All apps").assertIsOff()
        // Without any app left it is for all of them again.
        inSheet("Instagram").performClick()
        inSheet("All apps").assertIsOn()
        inSheet("Instagram").performClick()
        tap("Done")

        tap("Block")
        inSheet("Short videos").assertIsOn().performClick()
        inSheet("Suggested feeds").assertIsOff().performClick()
        tap("Done")
        rule.onNode(hasText("Greyscale") and isToggleable()).performScrollTo().performClick()
        tap("Save")
        val new = calls.single() as Schedule
        assertEquals(saved.days - Weekday.MONDAY + Weekday.SUNDAY, new.days)
        assertEquals(setOf(SocialApp.INSTAGRAM), new.apps)
        assertEquals(true, new.greyscale)
        val groups = SectionGroup.all.filter { group -> group.sections.any { it in new.sections } }.map { it.displayName }
        assertEquals(listOf("Stories", "Suggested feeds"), groups)
        assertEquals(saved.id to saved.start, new.id to new.start)

        tap("Delete schedule")
        assertEquals("delete", calls.last())
    }

    @Test fun aScheduleThatWouldDoNothingCannotBeSaved() {
        showSchedule(Schedule(1, setOf(Weekday.MONDAY), sections = setOf(Section.INSTAGRAM_STORIES)), isNew = false)
        val save = rule.onNodeWithText("Save").assertIsEnabled()
        rule.onNodeWithContentDescription("Monday").performClick()
        save.assertIsNotEnabled()
        rule.onNodeWithContentDescription("Tuesday").performClick()
        save.assertIsEnabled()
        // Only Reddit, which has no Stories.
        tap("Apps")
        inSheet("Reddit").performClick()
        tap("Done")
        save.assertIsNotEnabled()
        rule.onNodeWithText("Nothing").assertExists()
        rule.onNode(hasText("Greyscale") and isToggleable()).performScrollTo().performClick()
        save.assertIsEnabled()
    }

    @Test fun leavingAChangedScheduleAsksFirst() {
        showSchedule()
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf<Any?>("back"), calls)
        rule.onNodeWithContentDescription("Sunday").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        tap("Keep editing")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithText("Discard changes?").assertExists()
        assertEquals(1, calls.size)
        tap("Discard")
        assertEquals(listOf<Any?>("back", "back"), calls)
    }

    @Test fun aTimeIsPickedWithOk() {
        showSchedule()
        tap("From")
        tap("OK")
        rule.onNodeWithText("9:00 AM").assertExists()
        rule.onNodeWithText("5:00 PM").assertExists()
        tap("To")
        rule.onNodeWithText("AM").performClick()
        tap("OK")
        rule.onNodeWithText("5:00 AM, the next day").assertExists()
        tap("To")
        rule.onNodeWithText("PM").performClick()
        tap("Cancel")
        rule.onNodeWithText("5:00 AM, the next day").assertExists()
    }

    @Test fun greyscaleInAScheduleAsksForAccess() {
        showSchedule(grey = GreyStatus.NEEDS_ACCESS)
        rule.onNode(hasText("Greyscale") and isToggleable()).performScrollTo().performClick()
        rule.onNodeWithText("Allow ${Words.greyscaleAccess()}").assertExists()
        tap("Open settings")
        assertEquals(listOf<Any?>("open access"), calls)
        rule.onNodeWithText("Needs ${Words.greyscaleAccess()}").assertExists()
    }

    @Test fun greyscaleInAScheduleShowsTheCommandForAComputer() {
        showSchedule(grey = GreyStatus.NEEDS_COMPUTER)
        rule.onNode(hasText("Greyscale") and isToggleable()).performScrollTo().performClick()
        seeCommand()
        // And again, without turning it off first.
        tap("Needs a computer once")
        seeCommand()
    }

    @Test fun aScheduleOpensWithItsTextAndTurnsWithItsSwitch() {
        show { SchedulesScreen(scheduleLines(samples.settings, samples.phone, samples.laterSupport), { calls += it }, { id, on -> calls += id to on }, { calls += "add" }, {}) }
        rule.onNode(hasText("Short videos and Stories blocked", substring = true)).performClick()
        rule.onAllNodes(isToggleable()).assertCountEquals(3)
        // The earliest comes first: that of the weekend, which is off.
        rule.onAllNodes(isToggleable())[0].assertIsOff().performClick()
        rule.onAllNodes(isToggleable())[1].assertIsOn().performClick()
        rule.onNodeWithText("Add schedule").performScrollTo().performClick()
        assertEquals(listOf<Any?>(1, 3 to true, 1 to false, "add"), calls)
    }

    private fun inSheet(choice: String) = rule.onNode(hasText(choice) and isToggleable()).performScrollTo()

    private fun tap(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).run { runCatching { performScrollTo() }; performClick() }
        rule.waitForIdle()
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

    private companion object {
        val SHEET_PARTS = setOf("Drag handle", "Close sheet")
    }
}
