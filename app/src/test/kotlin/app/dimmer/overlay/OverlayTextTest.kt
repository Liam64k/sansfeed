package app.dimmer.overlay

import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTextTest {
    @Test fun `names the app or the section`() {
        assertEquals("Instagram", OverlayText.name(Target.WholeApp(SocialApp.INSTAGRAM)))
        assertEquals("Instagram", OverlayText.name(Target.PastLimit(SocialApp.INSTAGRAM, epochDay = 20_000)))
        assertEquals("Reels", OverlayText.name(Target.Part(Section.INSTAGRAM_REELS)))
    }

    @Test fun `uses the agreed words`() {
        assertEquals("Open for 30 min", OverlayText.open(30))
        assertEquals("Not now", OverlayText.NOT_NOW)
        assertEquals("Daily limit reached", OverlayText.LIMIT_REACHED)
        assertEquals("Reels is blocked", OverlayText.blocked(Section.INSTAGRAM_REELS))
    }

    @Test fun `reads the countdown as words`() {
        assertEquals("10 seconds left", OverlayText.countdown(10, "Reels"))
        assertEquals("1 second left", OverlayText.countdown(1, "Reels"))
        assertEquals("You can open Reels", OverlayText.countdown(0, "Reels"))
    }
}
