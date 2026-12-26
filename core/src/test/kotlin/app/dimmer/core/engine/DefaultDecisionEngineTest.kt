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
    ) = engine.decide(EngineInput(SocialApp.INSTAGRAM, settings, detections.toList(), unlocks, used, at))

    private fun pause(target: Target, reason: PauseReason) = Action.ShowPause(target, reason, 10, 30)

    // Rule 1: not controlled

    @Test fun `an app that is not controlled is left alone`() {
        val decision = decide(null, on(INSTAGRAM_REELS), unlocks = mapOf(app to now + 5.min()), used = 500.min())
        assertEquals(Decision.NOTHING, decision)
    }

    // Rule 2: daily limit

    @Test fun `going over the limit pauses the app`() =
        assertEquals(pause(app, PauseReason.DAILY_LIMIT), decide(limited, used = 61.min()).action)

    @Test fun `the limit is reached at exactly the limit`() {
        assertEquals(Action.None, decide(limited, used = 60.min() - 1).action)
        assertEquals(pause(app, PauseReason.DAILY_LIMIT), decide(limited, used = 60.min()).action)
    }

    @Test fun `no limit never pauses`() =
        assertEquals(Decision(Action.None, greyscale = false), decide(AppSettings(), used = 1440.min()))

    @Test fun `an app unlock lifts the limit pause until it ends`() {
        val end = now + 30.min()
        val decision = decide(limited, unlocks = mapOf(app to end), used = 60.min())
        assertEquals(Decision(Action.None, greyscale = false, recheckAtMillis = end), decision)
        val after = decide(limited, unlocks = mapOf(app to end), used = 90.min(), at = end)
        assertEquals(pause(app, PauseReason.DAILY_LIMIT), after.action)
    }

    @Test fun `a section unlock does not lift the limit`() {
        val decision = decide(limited, on(INSTAGRAM_REELS), unlocks = mapOf(reels to now + 5.min()), used = 60.min())
        assertEquals(pause(app, PauseReason.DAILY_LIMIT), decision.action)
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
        assertEquals(Action.ShowPause(app, PauseReason.OPENING, 45, 15), decide(settings).action)
    }

    // Rules 2 and 3 together: one pause, one unlock

    @Test fun `the limit is the reason shown when both pauses apply`() {
        val decision = decide(limited.copy(waitBeforeOpening = true), used = 60.min())
        assertEquals(pause(app, PauseReason.DAILY_LIMIT), decision.action)
    }

    @Test fun `unlocking at the limit does not lead to an opening wait`() {
        val both = limited.copy(waitBeforeOpening = true)
        assertEquals(Action.None, decide(both, unlocks = mapOf(app to now + 30.min()), used = 60.min()).action)
    }

    @Test fun `reaching the limit during an opening unlock pauses once, when the unlock ends`() {
        val both = limited.copy(waitBeforeOpening = true)
        val unlocks = mapOf<Target, Long>(app to now + 30.min())

        val opened = decide(both, unlocks = unlocks, used = 50.min())
        assertEquals(Decision(Action.None, false, now + 10.min()), opened)

        val atLimit = decide(both, unlocks = unlocks, used = 60.min(), at = now + 10.min())
        assertEquals(Decision(Action.None, false, now + 30.min()), atLimit)

        val ended = decide(both, unlocks = unlocks, used = 80.min(), at = now + 30.min())
        assertEquals(Decision(pause(app, PauseReason.DAILY_LIMIT), false), ended)

        val again = decide(both, unlocks = mapOf(app to now + 60.min()), used = 80.min(), at = now + 30.min())
        assertEquals(Action.None, again.action)
    }

    // Rule 4: blocked sections

    @Test fun `a blocked section goes back`() =
        assertEquals(
            Action.GoBack(INSTAGRAM_REELS),
            decide(modes(INSTAGRAM_REELS to BLOCK), on(INSTAGRAM_REELS)).action,
        )

    @Test fun `a blocked section that cannot go back is covered`() =
        assertEquals(
            Action.Cover(INSTAGRAM_REELS, region),
            decide(modes(INSTAGRAM_REELS to BLOCK), coverable(INSTAGRAM_REELS, region)).action,
        )

    @Test fun `nothing happens when there is no area to cover`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK)
        assertEquals(Action.None, decide(settings, coverable(INSTAGRAM_REELS, null)).action)
        assertEquals(Action.None, decide(settings, coverable(INSTAGRAM_REELS, Bounds(0, 500, 1080, 500))).action)
    }

    @Test fun `a blocked section that goes back ignores its region`() =
        assertEquals(
            Action.GoBack(INSTAGRAM_REELS),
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
            pause(app, PauseReason.DAILY_LIMIT),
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
        assertEquals(pause(app, PauseReason.OPENING), decide(settings, on(INSTAGRAM_REELS)).action)
    }

    // Rule 6, and several sections at once

    @Test fun `allowed and unset sections are left alone`() {
        val decision = decide(modes(INSTAGRAM_REELS to ALLOW), on(INSTAGRAM_REELS), on(INSTAGRAM_FEED))
        assertEquals(Decision(Action.None, greyscale = false), decision)
    }

    @Test fun `a blocked section wins over a waiting one in either order`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT, INSTAGRAM_FEED to ALLOW)
        val found = listOf(on(INSTAGRAM_FEED), on(INSTAGRAM_EXPLORE), on(INSTAGRAM_REELS))
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.toTypedArray()).action)
        assertEquals(Action.GoBack(INSTAGRAM_REELS), decide(settings, *found.reversed().toTypedArray()).action)
    }

    @Test fun `the first of two blocked sections decides`() {
        val settings = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_STORIES to BLOCK)
        assertEquals(
            Action.Cover(INSTAGRAM_STORIES, region),
            decide(settings, coverable(INSTAGRAM_STORIES, region), on(INSTAGRAM_REELS)).action,
        )
        assertEquals(
            Action.GoBack(INSTAGRAM_REELS),
            decide(settings, on(INSTAGRAM_REELS), coverable(INSTAGRAM_STORIES, region)).action,
        )
    }

    @Test fun `a blocked section with nothing to cover still ends the decision`() {
        val settings = modes(INSTAGRAM_STORIES to BLOCK, INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT)
        val decision = decide(settings, coverable(INSTAGRAM_STORIES, null), on(INSTAGRAM_REELS), on(INSTAGRAM_EXPLORE))
        assertEquals(Action.None, decision.action)
    }

    @Test fun `the first waiting section that is still locked is paused`() {
        val settings = modes(INSTAGRAM_REELS to WAIT, INSTAGRAM_EXPLORE to WAIT)
        val found = arrayOf(on(INSTAGRAM_REELS), on(INSTAGRAM_EXPLORE))
        assertEquals(pause(reels, PauseReason.SECTION), decide(settings, *found).action)
        val end = now + 5.min()
        assertEquals(
            Decision(pause(explore, PauseReason.SECTION), false, end),
            decide(settings, *found, unlocks = mapOf(reels to end)),
        )
    }

    // Unlock times after a clock change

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

    @Test fun `a small clock correction does not cancel the longest unlock`() {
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
                val unlocks = mapOf(app to now + appEnd, reels to now + reelsEnd)
                val recheck = decide(settings, on(INSTAGRAM_REELS), unlocks = unlocks, used = used).recheckAtMillis
                assertTrue("$recheck for $settings $unlocks $used", recheck == null || recheck > now)
            }
    }

    // Greyscale

    @Test fun `whole app greyscale is on everywhere, also while paused or blocked`() {
        val grey = modes(INSTAGRAM_REELS to BLOCK, INSTAGRAM_EXPLORE to WAIT).copy(greyscale = GreyscaleMode.WHOLE_APP)
        assertTrue(decide(grey).greyscale)
        assertTrue(decide(grey, on(INSTAGRAM_REELS)).greyscale)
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

    @Test fun `greyscale off stays off in short videos`() =
        assertFalse(decide(AppSettings(), on(INSTAGRAM_REELS)).greyscale)
}
