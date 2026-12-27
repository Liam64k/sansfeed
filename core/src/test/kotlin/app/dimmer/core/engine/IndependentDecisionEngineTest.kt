package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapTarget
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Compares the engine with a second one, written from the plan in another way, on random screens. */
class IndependentDecisionEngineTest {
    private val engine: DecisionEngine = DefaultDecisionEngine()

    @Test fun randomizedDecisionsMatchReferenceAndRespectUserChoices() {
        val seed = 20261226
        val random = Random(seed)
        val seen = mutableSetOf<String?>()
        repeat(12_000) { index ->
            val input = sample(random)
            val label = "seed=$seed case=$index $input"
            val result = engine.decide(input)
            assertEquals(label, reference(input), result)
            assertEquals("same answer twice: $label", result, engine.decide(input))

            fun assertChosen(section: Section) {
                assertEquals(label, SectionMode.BLOCK, input.settings?.sections?.get(section))
                if (section !in pageOf.values) assertTrue(label, input.detections.any { it.section == section })
            }
            val action = result.action
            seen += action::class.simpleName
            when (action) {
                Action.None -> Unit
                is Action.Leave -> assertChosen(action.section)
                is Action.Tap -> assertChosen(action.section)
                is Action.Cover -> {
                    assertTrue(label, action.areas.isNotEmpty())
                    action.areas.forEach { assertChosen(it.section) }
                }
            }
            result.buttons.forEach {
                assertChosen(if (it.style == CoverStyle.BLANK) it.section else checkNotNull(pageOf[it.section]))
                assertEquals(label, SectionKind.BUTTON, it.section.kind)
            }
            assertEquals("one area for each button: $label", result.buttons.size, result.buttons.distinctBy { it.section }.size)
            // The page may not change what happens to the buttons.
            val onlyButtons = input.copy(detections = input.detections.filter { it.section.kind == SectionKind.BUTTON })
            assertEquals(label, engine.decide(onlyButtons).buttons, result.buttons)
        }
        assertEquals("every action came up", setOf<String?>("None", "Leave", "Tap", "Cover"), seen)
    }

    private val pageOf = mapOf(
        Section.INSTAGRAM_REELS_BUTTON to Section.INSTAGRAM_REELS, Section.YOUTUBE_SHORTS_BUTTON to Section.YOUTUBE_SHORTS,
        Section.SNAPCHAT_SPOTLIGHT_BUTTON to Section.SNAPCHAT_SPOTLIGHT, Section.SNAPCHAT_MAP_BUTTON to Section.SNAPCHAT_MAP,
        Section.FACEBOOK_REELS_BUTTON to Section.FACEBOOK_REELS,
    )

    /** Ranks every possible action and takes the first of the best rank. */
    private fun reference(input: EngineInput): Decision {
        val config = input.settings ?: return Decision.NOTHING
        val candidates = mutableListOf<Pair<Int, Action>>()
        val pages = mutableListOf<CoverArea>()
        val buttons = mutableListOf<CoverArea>()
        val guards = mutableListOf<CoverArea>()
        for ((section, escape, region, target) in input.detections) {
            val guarded = section !in config.sections.filterValues { it == SectionMode.BLOCK } && config.sections[pageOf[section]] == SectionMode.BLOCK
            if (guarded && region != null && !region.isEmpty) guards += CoverArea(section, region, CoverStyle.GUARD)
            if (config.sections[section] != SectionMode.BLOCK) continue
            val area = if (region == null || region.isEmpty) null else CoverArea(section, region)
            when (section.kind) {
                SectionKind.BUTTON -> area?.let(buttons::add)
                SectionKind.PAGE -> if (escape == Escape.GO_BACK) candidates += 0 to Action.Leave(section, target, region) else area?.let(pages::add)
                SectionKind.SUGGESTED -> when {
                    escape == Escape.GO_BACK -> candidates += 2 to Action.Leave(section, target, region)
                    escape == Escape.TAP && target != null -> candidates += 2 to Action.Tap(section, target, area?.region)
                    area != null -> candidates += 2 to Action.Cover(listOf(area))
                }
            }
        }
        if (pages.isNotEmpty()) candidates += 1 to Action.Cover(pages)
        val action = candidates.minByOrNull { it.first }?.second ?: Action.None
        val video = input.detections.any { it.section.isShortVideo && config.sections[it.section] != SectionMode.BLOCK }
        val grey = config.greyscale == GreyscaleMode.WHOLE_APP ||
            config.greyscale == GreyscaleMode.SHORT_VIDEOS && video && action !is Action.Leave &&
            !(action is Action.Cover && action.areas.any { it.section.kind == SectionKind.SUGGESTED })
        return Decision(action, buttons + guards, grey)
    }

    private fun sample(random: Random): EngineInput = with(random) {
        val app = SocialApp.entries.random(this)
        val config = if (nextInt(10) == 0) null else AppSettings(
            sections = app.sections.filter { nextInt(5) != 0 }.associateWith { SectionMode.entries.random(this) },
            greyscale = GreyscaleMode.entries.random(this),
        )
        val visible = app.sections.shuffled(this).filter { nextInt(3) == 0 }.mapIndexed { i, section ->
            val region = listOf(null, Bounds(i, 81, 702, 980), Bounds(i, 81, 702, 980), Bounds(i, 81, 702, 81)).random(this)
            // What to tap, or the Home button of the app.
            val escape = if (section.kind == SectionKind.BUTTON) Escape.COVER else Escape.entries.random(this)
            val target = if (escape != Escape.COVER && nextBoolean()) TapTarget("tab$i", null, Bounds(i, 0, 90, 80)) else null
            Detection(section, escape, region, target)
        }
        EngineInput(app, config, visible)
    }
}
