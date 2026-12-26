package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.PauseReason
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverlayTextTest {
    @Test fun `names the app or the section`() {
        assertEquals("Instagram", OverlayText.name(Target.WholeApp(SocialApp.INSTAGRAM)))
        assertEquals("Instagram", OverlayText.name(Target.PastLimit(SocialApp.INSTAGRAM, epochDay = 20_000)))
        assertEquals("Reels", OverlayText.name(Target.Part(Section.INSTAGRAM_REELS)))
    }

    private fun pause(target: Target, reason: PauseReason) =
        Action.ShowPause(target, reason, waitSeconds = 10, unlockMinutes = 30, grants = setOf(target))

    @Test fun `the small line names a section's app, or the limit`() {
        val instagram = Target.WholeApp(SocialApp.INSTAGRAM)
        val limit = Target.PastLimit(SocialApp.INSTAGRAM, epochDay = 20_000)
        assertEquals("Instagram", OverlayText.detail(pause(Target.Part(Section.INSTAGRAM_REELS), PauseReason.SECTION)))
        assertEquals("Daily limit reached", OverlayText.detail(pause(limit, PauseReason.DAILY_LIMIT)))
        assertNull(OverlayText.detail(pause(instagram, PauseReason.OPENING)))
    }

    @Test fun `a waiting section is paused, not blocked`() =
        assertEquals("Home feed paused", OverlayText.paused(Section.INSTAGRAM_FEED))

    @Test fun `says hours like the settings do`() {
        assertEquals("Open for 5 min", OverlayText.open(5))
        assertEquals("Open for 1 hour", OverlayText.open(60))
        assertEquals("Open for 1 hour 30 min", OverlayText.open(90))
        assertEquals("Open for 2 hours", OverlayText.open(120))
    }

    @Test fun `uses the agreed words`() {
        assertEquals("Open for 30 min", OverlayText.open(30))
        assertEquals("Not now", OverlayText.NOT_NOW)
        assertEquals("Daily limit reached", OverlayText.LIMIT_REACHED)
        assertEquals("Reels blocked", OverlayText.blocked(Section.INSTAGRAM_REELS))
        assertEquals("Stories blocked", OverlayText.blocked(Section.INSTAGRAM_STORIES))
        assertEquals("Home feed blocked", OverlayText.blocked(Section.INSTAGRAM_FEED))
    }

    @Test fun `reads the countdown as words`() {
        assertEquals("Wait 10 seconds", OverlayText.wait(10))
        assertEquals("7 seconds left", OverlayText.timeLeft(7))
        assertEquals("1 second left", OverlayText.timeLeft(1))
        assertEquals("You can open Reels", OverlayText.waitOver("Reels"))
    }
}
