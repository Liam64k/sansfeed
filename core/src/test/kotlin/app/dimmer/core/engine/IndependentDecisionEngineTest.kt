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
    private val today = 20_812L
    private val past = Target.PastLimit(SocialApp.INSTAGRAM, today)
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
        epochDay = today,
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
        val part = Target.Part(reels)
        val opening = Action.ShowPause(whole, PauseReason.OPENING, 45, 15, setOf(whole, part))
        val limit = Action.ShowPause(past, PauseReason.DAILY_LIMIT, 45, 15, setOf(past, whole, part))
        assertEquals(Decision(opening, true, now + 1), engine.decide(input))
        assertEquals(Decision(limit, true), engine.decide(input.copy(usedTodayMillis = 900_000L)))
        val unlocked = input.copy(usedTodayMillis = 900_001L, unlocks = mapOf(past to now + 1))
        assertEquals(Decision(Action.GoBack(stories), false, now + 1), engine.decide(unlocked))
        assertEquals(Decision(limit, true), engine.decide(unlocked.copy(nowMillis = now + 1)))
        val tomorrow = Target.PastLimit(whole.app, today + 1)
        val nextDay = limit.copy(target = tomorrow, grants = setOf(tomorrow, whole, part))
        assertEquals(Decision(nextDay, true), engine.decide(unlocked.copy(epochDay = today + 1)))
    }

    @Test fun openingUnlockStopsAtTheLimit() {
        val input = screen.copy(
            settings = settings.copy(waitBeforeOpening = true, dailyLimitMinutes = 15),
            detections = emptyList(),
            usedTodayMillis = 899_995L,
            unlocks = mapOf(whole to now + 10),
        )
        assertEquals(Decision(Action.None, false, now + 5), engine.decide(input))
        val reached = input.copy(nowMillis = now + 5, usedTodayMillis = 900_000L)
        val pause = Action.ShowPause(past, PauseReason.DAILY_LIMIT, 45, 15, setOf(past, whole))
        assertEquals(Decision(pause, false), engine.decide(reached))
    }

    @Test fun goingBackWinsThenWaitThenCoverWhateverTheOrder() {
        val input = screen.copy(unlocks = mapOf(Target.Part(feed) to now + 100))
        assertEquals(Action.GoBack(stories), engine.decide(input).action)
        assertEquals(Action.GoBack(stories), engine.decide(input.copy(detections = input.detections.reversed())).action)
        val staying = input.copy(detections = input.detections.dropLast(1).reversed())
        val part = Target.Part(reels)
        val pause = Action.ShowPause(part, PauseReason.SECTION, 45, 15, setOf(part))
        assertEquals(Decision(pause, true), engine.decide(staying))
        val open = staying.copy(unlocks = mapOf(part to now + 7))
        assertEquals(Decision(Action.Cover(listOf(CoverArea(feed, region))), true, now + 7), engine.decide(open))
        val missing = open.copy(detections = open.detections.map { it.copy(region = null) })
        assertEquals(Decision(Action.None, true, now + 7), engine.decide(missing))
    }

    @Test fun appUnlockAndPartUnlockAreIndependentAndFirstLockedWaitWins() {
        val input = screen.copy(
            settings = settings.copy(
                sections = mapOf(reels to SectionMode.WAIT, feed to SectionMode.WAIT),
                waitBeforeOpening = true,
            ),
            unlocks = mapOf(whole to now + 10, Target.Part(reels) to now + 4),
        )
        fun pause(section: Section) = Action.ShowPause(
            Target.Part(section), PauseReason.SECTION, 45, 15, setOf(Target.Part(reels), Target.Part(feed)),
        )
        assertEquals(pause(feed), engine.decide(input).action)
        assertEquals(pause(reels), engine.decide(input.copy(nowMillis = now + 4)).action)
        val both = input.copy(unlocks = input.unlocks + (Target.Part(feed) to now + 6))
        assertEquals(Decision(Action.None, true, now + 4), engine.decide(both))
        val expired = both.copy(unlocks = both.unlocks - whole)
        val opening = Action.ShowPause(
            whole, PauseReason.OPENING, 45, 15, setOf(whole, Target.Part(reels), Target.Part(feed)),
        )
        assertEquals(opening, engine.decide(expired).action)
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
            checkRecheck(label, input, result)
            if (result.action is Action.ShowPause) checkFinishedPause(label, input)

            fun chosen(section: Section, mode: SectionMode) {
                assertEquals(label, input.app, section.app)
                assertEquals(label, mode, modes[section])
                assertTrue(label, input.detections.any { it.section == section })
            }
            when (val action = result.action) {
                Action.None -> Unit
                is Action.GoBack -> chosen(action.section, SectionMode.BLOCK)
                is Action.Cover -> action.areas.forEach { chosen(it.section, SectionMode.BLOCK) }
                is Action.ShowPause -> {
                    assertTrue(label, action.target in action.grants)
                    action.grants.forEach { target ->
                        when (target) {
                            is Target.Part -> chosen(target.section, SectionMode.WAIT)
                            is Target.WholeApp -> assertEquals(label, input.app, target.app)
                            is Target.PastLimit -> assertEquals(label, Target.PastLimit(input.app, input.epochDay), target)
                        }
                    }
                }
            }
            assertEquals(label, expected, result.copy(recheckAtMillis = null))
        }
    }

    /** Nothing may change before the recheck time, and an unlock is only listed when its end brings a pause. */
    private fun checkRecheck(label: String, input: EngineInput, result: Decision) {
        fun after(millis: Long) = engine.decide(
            input.copy(nowMillis = input.nowMillis + millis, usedTodayMillis = input.usedTodayMillis + millis),
        )
        fun Decision.outcome() =
            (if (action is Action.ShowPause) "pause" else action.toString()) to greyscale

        val recheck = result.recheckAtMillis
        if (recheck == null) {
            // Every sampled unlock is over by then.
            for (millis in listOf(1L, 1_800_000L, 7_200_000L)) {
                assertEquals(label, result.outcome(), after(millis).outcome())
            }
            return
        }
        val wait = recheck - input.nowMillis
        assertTrue(label, wait > 0)
        assertEquals(label, result.outcome(), after(wait - 1).outcome())
        assertEquals(label, result.outcome(), after(wait / 2).outcome())
        val untilLimit = input.settings?.dailyLimitMinutes?.let { it * 60_000L - input.usedTodayMillis }
        if (wait != untilLimit) {
            val next = after(wait).action
            assertTrue(label, next is Action.ShowPause && next != result.action)
        }
    }

    /** Runs one countdown, deciding again at each recheck time. Pause time is not use, so no new limit is reached. */
    private fun checkFinishedPause(label: String, input: EngineInput) {
        val config = checkNotNull(input.settings)
        val limit = config.dailyLimitMinutes?.takeIf { input.usedTodayMillis >= it * 60_000L }
        val paused = input.copy(settings = config.copy(dailyLimitMinutes = limit))
        val done = input.nowMillis + config.waitSeconds * 1_000L
        var decision = engine.decide(paused)
        while (true) {
            val next = decision.recheckAtMillis?.takeIf { it <= done } ?: break
            decision = engine.decide(paused.copy(nowMillis = next))
        }
        val shown = decision.action
        assertTrue(label, shown is Action.ShowPause)
        val end = done + config.unlockMinutes * 60_000L
        val granted = input.unlocks + (shown as Action.ShowPause).grants.associateWith { end }
        val after = engine.decide(input.copy(nowMillis = done, unlocks = granted)).action
        assertTrue(label, after !is Action.ShowPause)
    }

    // Rank candidates in insertion order within each priority. Recheck times are checked separately.
    /** Added after the final review: a blocked X home feed makes its For You tab irrelevant. */
    private fun withoutHiddenTab(input: EngineInput): EngineInput {
        val feedIsBlocked = input.settings?.sections?.get(Section.X_HOME) == SectionMode.BLOCK &&
            Section.X_HOME in input.detections.map { it.section }
        return if (feedIsBlocked) input.copy(detections = input.detections.filter { it.section != Section.X_FOR_YOU }) else input
    }

    private fun reference(original: EngineInput): Decision = with(withoutHiddenTab(original)) {
        val config = settings ?: return Decision.NOTHING
        val app = Target.WholeApp(app)
        val carryOn = Target.PastLimit(app.app, epochDay)
        fun open(target: Target) = (unlocks[target] ?: 0L) > nowMillis
        val waits = detections.filter { config.sections[it.section] == SectionMode.WAIT }.map { Target.Part(it.section) }
        val candidates = mutableListOf<Pair<Int, Action>>()
        fun pause(priority: Int, target: Target, reason: PauseReason, vararg extra: Target) {
            val grants = waits.toSet() + target + extra
            candidates.add(priority to Action.ShowPause(target, reason, config.waitSeconds, config.unlockMinutes, grants))
        }
        val areas = mutableListOf<CoverArea>()
        for ((section, escape, area) in detections) {
            when (config.sections[section]) {
                SectionMode.WAIT -> Target.Part(section).let { if (!open(it)) pause(3, it, PauseReason.SECTION) }
                SectionMode.BLOCK -> when {
                    escape == Escape.GO_BACK -> candidates.add(2 to Action.GoBack(section, area))
                    area != null -> areas.add(CoverArea(section, area))
                }
                else -> Unit
            }
        }
        if (areas.isNotEmpty()) candidates.add(4 to Action.Cover(areas))
        if (config.waitBeforeOpening && !open(app) && !open(carryOn)) pause(1, app, PauseReason.OPENING)
        val limit = config.dailyLimitMinutes
        if (limit != null && usedTodayMillis >= limit * 60_000L && !open(carryOn)) {
            pause(0, carryOn, PauseReason.DAILY_LIMIT, app)
        }
        val action = candidates.minByOrNull { it.first }?.second ?: Action.None
        val grey = when (config.greyscale) {
            GreyscaleMode.OFF -> false
            GreyscaleMode.WHOLE_APP -> true
            GreyscaleMode.SHORT_VIDEOS -> action !is Action.GoBack &&
                detections.any { it.section.isShortVideo && config.sections[it.section] != SectionMode.BLOCK }
        }
        Decision(action, grey)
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
        grant(Target.PastLimit(app, today))
        grant(Target.PastLimit(app, today - 1))
        sections.forEach { grant(Target.Part(it)) }
        val other = SocialApp.entries.first { it != app }
        ends[Target.WholeApp(other)] = time + 1
        ends[Target.Part(other.sections.first())] = time + 1
        EngineInput(app, config, visible, ends, usage, today, time)
    }
}
