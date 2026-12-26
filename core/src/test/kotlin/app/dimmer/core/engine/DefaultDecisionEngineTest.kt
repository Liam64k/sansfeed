package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_EXPLORE
import app.dimmer.core.model.Section.INSTAGRAM_FEED
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_STORIES
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SectionMode.ALLOW
import app.dimmer.core.model.SectionMode.BLOCK
import app.dimmer.core.model.SectionMode.WAIT
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultDecisionEngineTest {
    private val engine = DefaultDecisionEngine()
    private val now = 1_800_000_000_000L
    private val region = Bounds(0, 100, 1080, 2000)
    private val app = Target.WholeApp(SocialApp.INSTAGRAM)
    private val today = 20_812L
    private val pastLimit = Target.PastLimit(SocialApp.INSTAGRAM, today)
    private val reels = Target.Part(INSTAGRAM_REELS)
    private val explore = Target.Part(INSTAGRAM_EXPLORE)

    private val limited = AppSettings(dailyLimitMinutes = 60)
    private val waitToOpen = AppSettings(waitBeforeOpening = true)

    private fun Int.min() = this * 60_000L
    private fun modes(vararg modes: Pair<Section, SectionMode>) = AppSettings(sections = mapOf(*modes))
    private fun on(section: Section) = Detection(section, Escape.GO_BACK)
    private fun coverable(section: Section, region: Bounds?) = Detection(section, Escape.COVER, region)

    private fun decide(
        settings: AppSettings?,
        vararg detections: Detection,
        unlocks: Map<Target, Long> = emptyMap(),
        used: Long = 0,
        at: Long = now,
    ) = engine.decide(EngineInput(SocialApp.INSTAGRAM, settings, detections.toList(), unlocks, used, today, at))

    private fun pause(target: Target, reason: PauseReason, grants: Set<Target> = setOf(target)) =
        Action.ShowPause(target, reason, 10, 30, grants)

    private fun limitPause(vararg waiting: Target) =
        pause(pastLimit, PauseReason.DAILY_LIMIT, setOf(pastLimit, app, *waiting))

    // Rule 1: not controlled

    @Test fun `an app that is not controlled is left alone`() {
        val decision = decide(null, on(INSTAGRAM_REELS), unlocks = mapOf(app to now + 5.min()), used = 500.min())
        assertEquals(Decision.NOTHING, decision)
    }

    // Rule 2: daily limit

    @Test fun `going over the limit pauses the app`() =
        assertEquals(limitPause(), decide(limited, used = 61.min()).action)

    @Test fun `the limit is reached at exactly the limit`() {
        assertEquals(Action.None, decide(limited, used = 60.min() - 1).action)
        assertEquals(limitPause(), decide(limited, used = 60.min()).action)
    }

    @Test fun `no limit never pauses`() =
        assertEquals(Decision(Action.None, greyscale = false), decide(AppSettings(), used = 1440.min()))

    @Test fun `carrying on past the limit lasts until that unlock ends`() {
        val end = now + 30.min()
        val unlocks = mapOf<Target, Long>(pastLimit to end)
        assertEquals(Decision(Action.None, false, end), decide(limited, unlocks = unlocks, used = 60.min()))
        assertEquals(Decision(limitPause(), false), decide(limited, unlocks = unlocks, used = 90.min(), at = end))
    }

    @Test fun `opening and section unlocks do not lift the limit`() {
        val unlocks = mapOf(app to now + 5.min(), reels to now + 5.min())
        assertEquals(limitPause(), decide(limited, on(INSTAGRAM_REELS), unlocks = unlocks, used = 60.min()).action)
    }

    @Test fun `yesterday's limit unlock does not count today`() {
        val yesterday = mapOf<Target, Long>(Target.PastLimit(SocialApp.INSTAGRAM, today - 1) to now + 30.min())
        assertEquals(Decision(limitPause(), false), decide(limited, unlocks = yesterday, used = 60.min()))
        assertEquals(pause(app, PauseReason.OPENING), decide(waitToOpen, unlocks = yesterday).action)
    }

    // Rule 3: wait before opening

    @Test fun `wait before opening pauses the app`() =
        assertEquals(pause(app, PauseReason.OPENING), decide(waitToOpen).action)

    @Test fun `an app unlock opens the app until it ends`() {
        val end = now + 5.min()
        assertEquals(Decision(Action.None, false, end), decide(waitToOpen, unlocks = mapOf(app to end)))
    }

    @Test fun `another app's unlock does not count`() {
        val other = Target.WholeApp(SocialApp.TIKTOK)
        assertEquals(pause(app, PauseReason.OPENING), decide(waitToOpen, unlocks = mapOf(other to now + 5.min())).action)
    }

    @Test fun `the pause carries the user's own times`() {
        val settings = AppSettings(waitBeforeOpening = true, waitSeconds = 45, unlockMinutes = 15)
        assertEquals(Action.ShowPause(app, PauseReason.OPENING, 45, 15, setOf(app)), decide(settings).action)
    }

    // Rules 2 and 3 together: one pause, one unlock

    @Test fun `the limit is the reason shown when both pauses apply`() {
        val decision = decide(limited.copy(waitBeforeOpening = true), used = 60.min())
        assertEquals(limitPause(), decision.action)
    }

    @Test fun `unlocking at the limit does not lead to an opening wait`() {
        val both = limited.copy(waitBeforeOpening = true)
        val end = now + 30.min()
        val decision = decide(both, unlocks = mapOf(pastLimit to end), used = 60.min())
        assertEquals(Decision(Action.None, false, end), decision)
    }

    @Test fun `an opening unlock does not hide the limit`() {
        val both = limited.copy(waitBeforeOpening = true)
        val unlocks = mapOf<Target, Long>(app to now + 60.min())
        assertEquals(Decision(Action.None, false, now + 1.min()), decide(both, unlocks = unlocks, used = 59.min()))
        val atLimit = decide(both, unlocks = unlocks, used = 60.min(), at = now + 1.min())
        assertEquals(Decision(limitPause(), false), atLimit)
    }

    @Test fun `the app stays open until the later of its two unlocks ends`() {
        val unlocks = mapOf(app to now + 5.min(), pastLimit to now + 9.min())
        assertEquals(Decision(Action.None, false, now + 9.min()), decide(waitToOpen, unlocks = unlocks))
        // The limit is only lifted by its own unlock.
        val swapped = mapOf(app to now + 9.min(), pastLimit to now + 5.min())
        val decision = decide(limited.copy(waitBeforeOpening = true), unlocks = swapped, used = 60.min())
        assertEquals(Decision(Action.None, false, now + 5.min()), decision)
    }

    // What a finished pause unlocks

    @Test fun `every pause also unlocks the waiting sections on screen, but never a blocked one`() {
        val settings = modes(INSTAGRAM_REELS to WAIT, INSTAGRAM_EXPLORE to WAIT, INSTAGRAM_STORIES to BLOCK)
        val found = arrayOf(on(INSTAGRAM_FEED), coverable(INSTAGRAM_STORIES, region), on(INSTAGRAM_REELS), on(INSTAGRAM_EXPLORE))
        assertEquals(
            limitPause(reels, explore),
            decide(settings.copy(dailyLimitMinutes = 60), *found, used = 60.min()).action,
        )
        assertEquals(
            pause(app, PauseReason.OPENING, setOf(app, reels, explore)),
            decide(settings.copy(waitBeforeOpening = true), *found).action,
        )
        assertEquals(pause(reels, PauseReason.SECTION, setOf(reels, explore)), decide(settings, *found).action)
    }

    @Test fun `finishing one pause leads to the app, not to another pause`() {
        val settings = modes(INSTAGRAM_FEED to WAIT, INSTAGRAM_REELS to WAIT, INSTAGRAM_STORIES to BLOCK)
            .copy(waitBeforeOpening = true, dailyLimitMinutes = 60)
        val found = arrayOf(coverable(INSTAGRAM_STORIES, region), on(INSTAGRAM_FEED), on(INSTAGRAM_REELS))
        val starts = listOf(0 to emptyMap<Target, Long>(), 60 to emptyMap(), 0 to mapOf<Target, Long>(app to now + 20.min()))
        val reasons = starts.map { (used, unlocks) ->
            val shown = decide(settings, *found, unlocks = unlocks, used = used.min()).action as Action.ShowPause
            val after = unlocks + shown.grants.associateWith { now + 30.min() }
            assertEquals(
                Action.Cover(listOf(CoverArea(INSTAGRAM_STORIES, region))),
                decide(settings, *found, unlocks = after, used = used.min()).action,
            )
            shown.reason
        }
        assertEquals(listOf(PauseReason.OPENING, PauseReason.DAILY_LIMIT, PauseReason.SECTION), reasons)
    }

    // Rule 4: blocked sections

    @Test fun `a blocked section goes back`() =
        assertEquals(
            Action.GoBack(INSTAGRAM_REELS),
            decide(modes(INSTAGRAM_REELS to BLOCK), on(INSTAGRAM_REELS)).action,
        )

    @Test fun `a blocked section that cannot go back is covered`() =
        assertEquals(
            Action.Cover(listOf(CoverArea(INSTAGRAM_REELS, region))),
            decide(modes(INSTAGRAM_REELS to BLOCK), coverable(INSTAGRAM_REELS, region)).action,
        )

    @Test fun `nothing happens when there is no area to cover`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK)
        assertEquals(Action.None, decide(settings, coverable(INSTAGRAM_REELS, null)).action)
        assertEquals(Action.None, decide(settings, coverable(INSTAGRAM_REELS, Bounds(0, 500, 1080, 500))).action)
    }

    @Test fun `going back carries the area to cover if it does not work`() =
        assertEquals(
            Action.GoBack(INSTAGRAM_REELS, region),
            decide(modes(INSTAGRAM_REELS to BLOCK), Detection(INSTAGRAM_REELS, Escape.GO_BACK, region)).action,
        )

    @Test fun `a blocked section that is not on screen does nothing`() =
        assertEquals(Action.None, decide(modes(INSTAGRAM_REELS to BLOCK), on(INSTAGRAM_FEED)).action)

    @Test fun `a blocked section stays blocked during an app unlock`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK).copy(waitBeforeOpening = true)
        val end = now + 5.min()
        val decision = decide(settings, on(INSTAGRAM_REELS), unlocks = mapOf(app to end))
        assertEquals(Decision(Action.GoBack(INSTAGRAM_REELS), false, end), decision)
    }

    @Test fun `a leftover section unlock does not open a section that is now blocked`() {
        val decision = decide(modes(INSTAGRAM_REELS to BLOCK), on(INSTAGRAM_REELS), unlocks = mapOf(reels to now + 5.min()))
        assertEquals(Decision(Action.GoBack(INSTAGRAM_REELS), false), decision)
    }

    @Test fun `an app pause comes before a blocked section`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK)
        assertEquals(
            pause(app, PauseReason.OPENING),
            decide(settings.copy(waitBeforeOpening = true), on(INSTAGRAM_REELS)).action,
        )
        assertEquals(
            limitPause(),
            decide(settings.copy(dailyLimitMinutes = 60), on(INSTAGRAM_REELS), used = 60.min()).action,
        )
    }

    // Rule 5: sections with a wait

    @Test fun `a section with a wait shows its own pause`() =
        assertEquals(
            pause(reels, PauseReason.SECTION),
            decide(modes(INSTAGRAM_REELS to WAIT), on(INSTAGRAM_REELS)).action,
        )

    @Test fun `a section unlock opens the section until it ends`() {
        val end = now + 5.min()
        val settings = modes(INSTAGRAM_REELS to WAIT)
        val unlocks = mapOf<Target, Long>(reels to end)
        assertEquals(Decision(Action.None, false, end), decide(settings, on(INSTAGRAM_REELS), unlocks = unlocks))
        val after = decide(settings, on(INSTAGRAM_REELS), unlocks = unlocks, at = end)
        assertEquals(Decision(pause(reels, PauseReason.SECTION), false), after)
    }

    @Test fun `an app unlock does not open a section with a wait`() {
        val decision = decide(modes(INSTAGRAM_REELS to WAIT), on(INSTAGRAM_REELS), unlocks = mapOf(app to now + 5.min()))
        assertEquals(pause(reels, PauseReason.SECTION), decision.action)
    }

    @Test fun `an app pause comes before a section pause`() {
        val settings = modes(INSTAGRAM_REELS to WAIT).copy(waitBeforeOpening = true)
        assertEquals(
            pause(app, PauseReason.OPENING, setOf(app, reels)),
            decide(settings, on(INSTAGRAM_REELS)).action,
        )
    }

    // Rule 6, and several sections at once

    @Test fun `allowed and unset sections are left alone`() {
        val decision = decide(modes(INSTAGRAM_REELS to ALLOW), on(INSTAGRAM_REELS), on(INSTAGRAM_FEED))
        assertEquals(Decision(Action.None, greyscale = false), decision)
    }

    @Test fun `going back wins over a wait in either order`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT, INSTAGRAM_FEED to ALLOW)
        val found = listOf(on(INSTAGRAM_FEED), on(INSTAGRAM_EXPLORE), on(INSTAGRAM_REELS))
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.toTypedArray()).action)
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.reversed().toTypedArray()).action)
    }

    @Test fun `going back wins over a cover in either order`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_STORIES to BLOCK)
        val found = listOf(coverable(INSTAGRAM_STORIES, region), on(INSTAGRAM_REELS))
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.toTypedArray()).action)
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.reversed().toTypedArray()).action)
    }

    @Test fun `a wait beside a covered section still pauses, then the cover returns`() {
        val settings = modes(INSTAGRAM_STORIES to BLOCK, INSTAGRAM_FEED to WAIT)
        val feed = Target.Part(INSTAGRAM_FEED)
        val found = arrayOf(coverable(INSTAGRAM_STORIES, region), on(INSTAGRAM_FEED))
        assertEquals(pause(feed, PauseReason.SECTION), decide(settings, *found).action)
        val end = now + 5.min()
        val cover = Action.Cover(listOf(CoverArea(INSTAGRAM_STORIES, region)))
        assertEquals(Decision(cover, false, end), decide(settings, *found, unlocks = mapOf(feed to end)))
    }

    @Test fun `every blocked section with an area is covered at once`() {
        val settings = modes(INSTAGRAM_STORIES to BLOCK, INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to BLOCK)
        val other = Bounds(0, 0, 1080, 90)
        val decision = decide(
            settings,
            coverable(INSTAGRAM_STORIES, region), coverable(INSTAGRAM_EXPLORE, null), coverable(INSTAGRAM_REELS, other),
            coverable(INSTAGRAM_FEED, region),
        )
        val areas = listOf(CoverArea(INSTAGRAM_STORIES, region), CoverArea(INSTAGRAM_REELS, other))
        assertEquals(Action.Cover(areas), decision.action)
    }

    @Test fun `a blocked section with nothing to cover does not hide the others`() {
        val settings = modes(INSTAGRAM_STORIES to BLOCK, INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT)
        val stories = coverable(INSTAGRAM_STORIES, null)
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, stories, on(INSTAGRAM_REELS)).action)
        assertEquals(pause(explore, PauseReason.SECTION), decide(settings, stories, on(INSTAGRAM_EXPLORE)).action)
    }

    @Test fun `the first waiting section that is still locked is paused`() {
        val settings = modes(INSTAGRAM_REELS to WAIT, INSTAGRAM_EXPLORE to WAIT)
        val found = arrayOf(on(INSTAGRAM_REELS), on(INSTAGRAM_EXPLORE))
        val grants = setOf<Target>(reels, explore)
        assertEquals(pause(reels, PauseReason.SECTION, grants), decide(settings, *found).action)
        val end = now + 5.min()
        assertEquals(
            Decision(pause(explore, PauseReason.SECTION, grants), false),
            decide(settings, *found, unlocks = mapOf(reels to end)),
        )
    }

    // Unlock times that have passed or are wrong

    @Test fun `an unlock ending exactly now has ended`() {
        assertEquals(pause(app, PauseReason.OPENING), decide(waitToOpen, unlocks = mapOf(app to now)).action)
        assertEquals(Action.None, decide(waitToOpen, unlocks = mapOf(app to now + 1)).action)
    }

    @Test fun `an unlock in the past has ended and is not rechecked`() {
        val decision = decide(waitToOpen, unlocks = mapOf(app to now - 5.min(), reels to 0L))
        assertEquals(Decision(pause(app, PauseReason.OPENING), false), decision)
    }

    @Test fun `an unlock too far ahead to be real does not count`() {
        assertEquals(Action.None, decide(waitToOpen, unlocks = mapOf(app to now + 120.min())).action)
        val wayOff = now + 120.min() + 1
        assertEquals(
            Decision(pause(app, PauseReason.OPENING), false),
            decide(waitToOpen, unlocks = mapOf(app to wayOff)),
        )
        assertEquals(
            Decision(pause(reels, PauseReason.SECTION), false),
            decide(modes(INSTAGRAM_REELS to WAIT), on(INSTAGRAM_REELS), unlocks = mapOf(reels to Long.MAX_VALUE)),
        )
    }

    @Test fun `the length check leaves room above the longest unlock`() {
        val end = now + 60.min() + 5.min()
        assertEquals(Decision(Action.None, false, end), decide(waitToOpen, unlocks = mapOf(app to end)))
    }

    @Test fun `choosing a shorter unlock does not cut off one already running`() {
        val settings = waitToOpen.copy(unlockMinutes = 5)
        assertEquals(Action.None, decide(settings, unlocks = mapOf(app to now + 55.min())).action)
    }

    // Recheck times

    @Test fun `the limit is rechecked when it would be reached`() {
        assertEquals(now + 20.min(), decide(limited, used = 40.min()).recheckAtMillis)
        assertEquals(now + 1, decide(limited, used = 60.min() - 1).recheckAtMillis)
    }

    @Test fun `negative usage never pushes the limit further away`() =
        assertEquals(now + 60.min(), decide(limited, used = -30.min()).recheckAtMillis)

    @Test fun `the earliest time that matters wins`() {
        val settings = modes(INSTAGRAM_REELS to WAIT, INSTAGRAM_EXPLORE to WAIT)
            .copy(waitBeforeOpening = true, dailyLimitMinutes = 60)
        fun recheck(appEnd: Int, reelsEnd: Int, used: Int) = decide(
            settings, on(INSTAGRAM_REELS),
            unlocks = mapOf(app to now + appEnd.min(), reels to now + reelsEnd.min(), explore to now + 1),
            used = used.min(),
        ).recheckAtMillis
        assertEquals(now + 3.min(), recheck(appEnd = 3, reelsEnd = 9, used = 40))
        assertEquals(now + 9.min(), recheck(appEnd = 12, reelsEnd = 9, used = 40))
        assertEquals(now + 5.min(), recheck(appEnd = 12, reelsEnd = 9, used = 55))
    }

    @Test fun `unlocks that change nothing are not rechecked`() {
        val end = now + 5.min()
        assertNull(decide(AppSettings(), unlocks = mapOf(app to end)).recheckAtMillis)
        val allowed = decide(modes(INSTAGRAM_REELS to ALLOW), on(INSTAGRAM_REELS), unlocks = mapOf(reels to end))
        assertNull(allowed.recheckAtMillis)
        val paused = modes(INSTAGRAM_REELS to WAIT).copy(waitBeforeOpening = true)
        assertNull(decide(paused, on(INSTAGRAM_REELS), unlocks = mapOf(reels to end)).recheckAtMillis)
    }

    @Test fun `a recheck is always later than now`() {
        val offsets = listOf(Long.MIN_VALUE / 2, -1L, 0L, 1L, 30.min(), Long.MAX_VALUE / 2)
        val sectionModes = SectionMode.entries
        for (appEnd in offsets) for (reelsEnd in offsets) for (used in listOf(-1L, 0L, 60.min() - 1, 60.min(), 90.min()))
            for (mode in sectionModes) for (opening in listOf(true, false)) {
                val settings = modes(INSTAGRAM_REELS to mode).copy(waitBeforeOpening = opening, dailyLimitMinutes = 60)
                val unlocks = mapOf(app to now + appEnd, pastLimit to now + appEnd, reels to now + reelsEnd)
                val recheck = decide(settings, on(INSTAGRAM_REELS), unlocks = unlocks, used = used).recheckAtMillis
                assertTrue("$recheck for $settings $unlocks $used", recheck == null || recheck > now)
            }
    }

    // Greyscale

    @Test fun `whole app greyscale is on everywhere, also while paused or blocked`() {
        val grey = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT).copy(greyscale = GreyscaleMode.WHOLE_APP)
        assertTrue(decide(grey).greyscale)
        assertEquals(Decision(Action.GoBack(INSTAGRAM_REELS), greyscale = true), decide(grey, on(INSTAGRAM_REELS)))
        assertTrue(decide(grey, on(INSTAGRAM_EXPLORE)).greyscale)
        assertTrue(decide(grey.copy(waitBeforeOpening = true)).greyscale)
        assertTrue(decide(grey.copy(dailyLimitMinutes = 60), used = 60.min()).greyscale)
    }

    @Test fun `short video greyscale follows what is on screen, also while paused`() {
        val grey = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)
        assertFalse(decide(grey).greyscale)
        assertFalse(decide(grey, on(INSTAGRAM_FEED)).greyscale)
        assertTrue(decide(grey, on(INSTAGRAM_FEED), on(INSTAGRAM_REELS)).greyscale)
        val paused = grey.copy(waitBeforeOpening = true)
        assertFalse(decide(paused, on(INSTAGRAM_FEED)).greyscale)
        assertTrue(decide(paused, on(INSTAGRAM_REELS)).greyscale)
    }

    @Test fun `short video greyscale leaves out blocked sections, however they are blocked`() {
        fun grey(mode: SectionMode, found: Detection) =
            decide(modes(INSTAGRAM_REELS to mode).copy(greyscale = GreyscaleMode.SHORT_VIDEOS), found).greyscale
        assertFalse("left with Back", grey(BLOCK, on(INSTAGRAM_REELS)))
        assertFalse("covered", grey(BLOCK, coverable(INSTAGRAM_REELS, region)))
        assertFalse("no area to cover", grey(BLOCK, coverable(INSTAGRAM_REELS, null)))
        for (mode in listOf(WAIT, ALLOW)) {
            assertTrue("$mode", grey(mode, on(INSTAGRAM_REELS)))
            assertTrue("$mode", grey(mode, coverable(INSTAGRAM_REELS, region)))
        }
    }

    @Test fun `greyscale off stays off in short videos`() =
        assertFalse(decide(AppSettings(), on(INSTAGRAM_REELS)).greyscale)

    @Test fun `blocking X's home feed leaves no pause for its For You tab`() {
        val settings = modes(Section.X_HOME to BLOCK, Section.X_FOR_YOU to WAIT)
        val input = EngineInput(
            app = SocialApp.X, settings = settings,
            detections = listOf(coverable(Section.X_HOME, region), coverable(Section.X_FOR_YOU, region)),
            unlocks = emptyMap(), usedTodayMillis = 0, epochDay = today, nowMillis = now,
        )
        assertEquals(Action.Cover(listOf(CoverArea(Section.X_HOME, region))), engine.decide(input).action)
    }
}
