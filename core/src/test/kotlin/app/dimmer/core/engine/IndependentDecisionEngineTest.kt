package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndependentDecisionEngineTest {
    private val engine: DecisionEngine = DefaultDecisionEngine()
    private val now = 1_800_000_000_000L
    private val whole = Target.WholeApp(SocialApp.INSTAGRAM)
    private val reels = Section.INSTAGRAM_REELS
    private val feed = Section.INSTAGRAM_FEED
    private val stories = Section.INSTAGRAM_STORIES
    private val region = Bounds(12, 81, 702, 980)
    private val settings = AppSettings(
        sections = mapOf(reels to SectionMode.WAIT, feed to SectionMode.BLOCK, stories to SectionMode.BLOCK),
        waitSeconds = 45,
        unlockMinutes = 15,
        greyscale = GreyscaleMode.SHORT_VIDEOS,
    )
    private val screen = EngineInput(
        app = whole.app,
        settings = settings,
        detections = listOf(
            Detection(reels, Escape.GO_BACK),
            Detection(feed, Escape.COVER, region),
            Detection(stories, Escape.GO_BACK),
        ),
        unlocks = emptyMap(),
        usedTodayMillis = 0L,
        nowMillis = now,
    )

    @Test fun uncontrolledAppIgnoresDetectionsUsageAndTimers() {
        val input = screen.copy(settings = null, usedTodayMillis = 20_000_000L, unlocks = mapOf(whole to now + 1))
        assertEquals(Decision.NOTHING, engine.decide(input))
    }

    @Test fun dailyLimitOvertakesOpeningAtTheExactMillisecond() {
        val input = screen.copy(
            settings = settings.copy(waitBeforeOpening = true, dailyLimitMinutes = 15),
            usedTodayMillis = 899_999L,
            unlocks = mapOf(whole to now),
        )
        val opening = Action.ShowPause(whole, PauseReason.OPENING, 45, 15)
        val limit = Action.ShowPause(whole, PauseReason.DAILY_LIMIT, 45, 15)
        assertEquals(Decision(opening, true, now + 1), engine.decide(input))
        assertEquals(Decision(limit, true), engine.decide(input.copy(usedTodayMillis = 900_000L)))
        val unlocked = input.copy(usedTodayMillis = 900_001L, unlocks = mapOf(whole to now + 1))
        assertEquals(Decision(Action.Cover(feed, region), true, now + 1), engine.decide(unlocked))
        assertEquals(Decision(limit, true), engine.decide(unlocked.copy(nowMillis = now + 1)))
    }

    @Test fun openingUnlockSpansTheLimitUntilItsOwnExpiry() {
        val input = screen.copy(
            settings = settings.copy(waitBeforeOpening = true, dailyLimitMinutes = 15),
            detections = emptyList(),
            usedTodayMillis = 899_995L,
            unlocks = mapOf(whole to now + 10),
        )
        assertEquals(Decision(Action.None, false, now + 5), engine.decide(input))
        val reached = input.copy(nowMillis = now + 5, usedTodayMillis = 900_000L)
        assertEquals(Decision(Action.None, false, now + 10), engine.decide(reached))
        val pause = Action.ShowPause(whole, PauseReason.DAILY_LIMIT, 45, 15)
        assertEquals(Decision(pause, false), engine.decide(reached.copy(nowMillis = now + 10)))
    }

    @Test fun firstBlockWinsEvenWithAnOldPartUnlockOrMissingCoverRegion() {
        val input = screen.copy(unlocks = mapOf(Target.Part(feed) to now + 100))
        assertEquals(Action.Cover(feed, region), engine.decide(input).action)
        assertEquals(Action.GoBack(stories), engine.decide(input.copy(detections = input.detections.reversed())).action)
        val missing = input.copy(detections = input.detections.map { it.copy(region = null) })
        assertEquals(Decision(Action.None, true), engine.decide(missing))
    }

    @Test fun appUnlockAndPartUnlockAreIndependentAndFirstLockedWaitWins() {
        val input = screen.copy(
            settings = settings.copy(
                sections = mapOf(reels to SectionMode.WAIT, feed to SectionMode.WAIT),
                waitBeforeOpening = true,
            ),
            unlocks = mapOf(whole to now + 10, Target.Part(reels) to now + 4),
        )
        fun pause(section: Section) = Action.ShowPause(Target.Part(section), PauseReason.SECTION, 45, 15)
        assertEquals(pause(feed), engine.decide(input).action)
        assertEquals(pause(reels), engine.decide(input.copy(nowMillis = now + 4)).action)
        val both = input.copy(unlocks = input.unlocks + (Target.Part(feed) to now + 6))
        assertEquals(Decision(Action.None, true, now + 4), engine.decide(both))
        val expired = both.copy(unlocks = both.unlocks - whole)
        assertEquals(Action.ShowPause(whole, PauseReason.OPENING, 45, 15), engine.decide(expired).action)
    }

    @Test fun onlyVisibleWaitsCompeteWithRemainingUsageForNextCheck() {
        val input = screen.copy(
            settings = settings.copy(dailyLimitMinutes = 15, sections = mapOf(
                reels to SectionMode.WAIT, stories to SectionMode.WAIT,
            )),
            detections = screen.detections.take(2),
            unlocks = mapOf(
                Target.Part(stories) to now + 1,
                Target.Part(feed) to now + 2,
                Target.WholeApp(SocialApp.TIKTOK) to now + 3,
                Target.Part(reels) to now + 20,
            ),
        )
        assertEquals(Decision(Action.None, true, now + 20), engine.decide(input))
        assertEquals(Decision(Action.None, true, now + 5), engine.decide(input.copy(usedTodayMillis = 899_995L)))
    }

    @Test fun greyscaleDoesNotRequireAnIntervention() {
        val allowed = screen.copy(settings = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS))
        assertEquals(Decision(Action.None, true), engine.decide(allowed))
        assertEquals(Decision.NOTHING, engine.decide(allowed.copy(detections = screen.detections.drop(1))))
        val empty = screen.copy(settings = AppSettings(greyscale = GreyscaleMode.WHOLE_APP), detections = emptyList())
        assertEquals(Decision(Action.None, true), engine.decide(empty))
    }

    @Test fun randomizedDecisionsMatchReferenceAndRespectUserChoices() {
        val seed = 20261225
        val random = Random(seed)
        repeat(12_000) { index ->
            val input = sample(random)
            val label = "seed=$seed case=$index"
            val expected = reference(input)
            val result = engine.decide(input)
            val modes = input.settings?.sections.orEmpty()
            val restricted = input.detections.filter {
                (modes[it.section] ?: SectionMode.ALLOW) != SectionMode.ALLOW
            }
            // Allowed videos can still change greyscale. Compare only the action.
            assertEquals(label, result.action, engine.decide(input.copy(detections = restricted)).action)
            assertEquals(label, result, engine.decide(input))
            result.recheckAtMillis?.let { assertTrue(label, it >= input.nowMillis) }

            fun chosen(section: Section, mode: SectionMode) {
                assertEquals(label, input.app, section.app)
                assertEquals(label, mode, modes[section])
                assertTrue(label, input.detections.any { it.section == section })
            }
            when (val action = result.action) {
                Action.None -> Unit
                is Action.GoBack -> chosen(action.section, SectionMode.BLOCK)
                is Action.Cover -> chosen(action.section, SectionMode.BLOCK)
                is Action.ShowPause -> when (val target = action.target) {
                    is Target.Part -> chosen(target.section, SectionMode.WAIT)
                    is Target.WholeApp -> assertEquals(label, input.app, target.app)
                }
            }
            assertEquals(label, expected, result)
        }
    }

    // Rank candidates in insertion order within each priority. A regionless block
    // still occupies its position, even though its winning action is None.
    private fun reference(input: EngineInput): Decision = with(input) {
        val config = settings ?: return Decision.NOTHING
        val appTarget = Target.WholeApp(app)
        val remaining = config.dailyLimitMinutes?.let { it * 60_000L - usedTodayMillis }
        val due = remaining != null && remaining <= 0
        val timers = mutableListOf<Long>()
        if (remaining != null && remaining > 0) timers.add(nowMillis + remaining)
        val candidates = mutableListOf<Pair<Int, Action>>()
        fun waitFor(target: Target, reason: PauseReason, priority: Int) {
            val end = unlocks[target]
            if (end != null && end > nowMillis) timers.add(end)
            else candidates.add(priority to Action.ShowPause(target, reason, config.waitSeconds, config.unlockMinutes))
        }
        for ((section, escape, area) in detections) {
            when (config.sections[section]) {
                SectionMode.WAIT -> waitFor(Target.Part(section), PauseReason.SECTION, 3)
                SectionMode.BLOCK -> candidates.add(2 to when {
                    escape == Escape.GO_BACK -> Action.GoBack(section)
                    area != null -> Action.Cover(section, area)
                    else -> Action.None
                })
                else -> Unit
            }
        }
        if (config.waitBeforeOpening) waitFor(appTarget, PauseReason.OPENING, 1)
        if (due) waitFor(appTarget, PauseReason.DAILY_LIMIT, 0)
        val grey = when (config.greyscale) {
            GreyscaleMode.OFF -> false
            GreyscaleMode.WHOLE_APP -> true
            GreyscaleMode.SHORT_VIDEOS -> detections.any { it.section.isShortVideo }
        }
        Decision(candidates.minByOrNull { it.first }?.second ?: Action.None, grey, timers.minOrNull())
    }

    private fun sample(random: Random): EngineInput = with(random) {
        val app = SocialApp.entries.random(this)
        val sections = app.sections
        val time = now + nextLong(86_400_000L)
        val limit = AppSettings.DAILY_LIMIT_CHOICES.random(this)
        val boundary = (limit ?: 60) * 60_000L
        val usage = when (nextInt(5)) {
            0 -> 0L
            1 -> nextLong(18_000_000L)
            else -> boundary + nextInt(-1, 2)
        }
        val config = if (nextInt(10) == 0) null else AppSettings(
            sections = sections.filter { nextInt(5) != 0 }.associateWith { SectionMode.entries.random(this) },
            waitBeforeOpening = nextBoolean(),
            waitSeconds = AppSettings.WAIT_SECONDS_CHOICES.random(this),
            unlockMinutes = AppSettings.UNLOCK_MINUTES_CHOICES.random(this),
            greyscale = GreyscaleMode.entries.random(this),
            dailyLimitMinutes = limit,
        )
        val visible = sections.shuffled(this).filter { nextInt(4) != 0 }.mapIndexed { i, section ->
            Detection(section, Escape.entries.random(this), if (nextBoolean()) region.copy(left = i) else null)
        }
        val ends = mutableMapOf<Target, Long>()
        fun grant(target: Target) {
            when (nextInt(6)) {
                0 -> ends[target] = time - 1
                1 -> ends[target] = time
                2 -> ends[target] = time + 1
                3 -> ends[target] = time + nextLong(2L, 3_600_001L)
            }
        }
        grant(Target.WholeApp(app))
        sections.forEach { grant(Target.Part(it)) }
        val other = SocialApp.entries.first { it != app }
        ends[Target.WholeApp(other)] = time + 1
        ends[Target.Part(other.sections.first())] = time + 1
        EngineInput(app, config, visible, ends, usage, time)
    }
}
