package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.PauseReason
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Test

class PauseTimerTest {
    private val start = 5_000L
    private val timer = PauseTimer()

    private val reels = pause(Target.Part(Section.INSTAGRAM_REELS))
    private val stories = pause(Target.Part(Section.INSTAGRAM_STORIES))
    private val instagram = pause(Target.WholeApp(SocialApp.INSTAGRAM))

    private fun pause(target: Target, wait: Int = 10) =
        Action.ShowPause(target, PauseReason.SECTION, wait, unlockMinutes = 30, grants = setOf(target))

    /** Shows the pause at [now] and says how many seconds are left. */
    private fun left(request: Action.ShowPause, now: Long) = timer.shown(request, now).secondsLeft(now)

    @Test fun `carries on when the same pause is shown again`() {
        left(reels, start)
        assertEquals(6, left(reels, start + 4_000))
    }

    @Test fun `carries on when the target changes within the same app`() {
        left(reels, start)
        assertEquals(6, left(instagram, start + 4_000))
        assertEquals(5, left(pause(Target.PastLimit(SocialApp.INSTAGRAM, epochDay = 20_000)), start + 5_000))
    }

    @Test fun `starts fresh for a different app`() {
        left(instagram, start)
        assertEquals(10, left(pause(Target.WholeApp(SocialApp.X)), start + 4_000))
        assertEquals(10, left(instagram, start + 5_000))
    }

    @Test fun `starts fresh for a different wait length`() {
        left(reels, start)
        assertEquals(20, left(reels.copy(waitSeconds = 20), start + 4_000))
        assertEquals(10, left(reels, start + 5_000))
    }

    @Test fun `resumes 59 seconds after an interruption without counting the time away`() {
        left(reels, start)
        timer.interrupted(start + 4_000)
        assertEquals(6, left(reels, start + 63_000))
        assertEquals(5, left(reels, start + 64_000))
    }

    @Test fun `an interrupted wait does not count for another section`() {
        left(reels, start)
        timer.interrupted(start + 9_000)
        assertEquals(10, left(stories, start + 10_000))
    }

    @Test fun `a finished wait that was interrupted does not open another section`() {
        left(reels, start)
        timer.interrupted(start + 12_000)
        assertEquals(10, left(stories, start + 13_000))
    }

    @Test fun `an interrupted wait for a section does not count for opening the whole app`() {
        left(reels, start)
        timer.interrupted(start + 9_000)
        assertEquals(10, left(instagram, start + 10_000))
    }

    @Test fun `an interrupted wait for opening the whole app carries on for it, not for a section`() {
        left(instagram, start)
        timer.interrupted(start + 4_000)
        assertEquals(6, left(instagram, start + 10_000))
        timer.interrupted(start + 11_000)
        assertEquals(10, left(reels, start + 12_000))
    }

    @Test fun `after moving to the whole app without a break, that is what an interruption remembers`() {
        left(reels, start)
        assertEquals(6, left(instagram, start + 4_000))
        timer.interrupted(start + 5_000)
        assertEquals(5, left(instagram, start + 10_000))
        timer.interrupted(start + 10_000)
        assertEquals(10, left(reels, start + 11_000))
    }

    @Test fun `going to another section in between does not bring back the first wait`() {
        left(reels, start)
        timer.interrupted(start + 4_000)
        left(stories, start + 5_000)
        timer.interrupted(start + 6_000)
        assertEquals(10, left(reels, start + 7_000))
    }

    @Test fun `starts fresh 61 seconds after an interruption`() {
        left(reels, start)
        timer.interrupted(start + 4_000)
        assertEquals(10, left(reels, start + 65_000))
    }

    @Test fun `hiding again doesn't extend the time to come back`() {
        left(reels, start)
        timer.interrupted(start + 4_000)
        timer.interrupted(start + 50_000)
        assertEquals(10, left(reels, start + 65_000))
    }

    @Test fun `can be interrupted more than once`() {
        left(reels, start)
        timer.interrupted(start + 4_000)
        left(reels, start + 30_000)
        timer.interrupted(start + 32_000)
        assertEquals(4, left(reels, start + 60_000))
    }

    @Test fun `a finished countdown comes back finished`() {
        left(reels, start)
        timer.interrupted(start + 12_000)
        assertEquals(0, left(reels, start + 40_000))
    }

    @Test fun `a choice forgets the countdown`() {
        left(reels, start)
        timer.chosen()
        assertEquals(10, left(reels, start + 4_000))
    }

    @Test fun `hiding after a choice brings nothing back`() {
        left(reels, start)
        timer.chosen()
        timer.interrupted(start + 4_000)
        assertEquals(10, left(reels, start + 5_000))
    }
}
