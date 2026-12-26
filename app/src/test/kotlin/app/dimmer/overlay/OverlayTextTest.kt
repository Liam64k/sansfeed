package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTextTest {
    private fun text(section: Section, style: CoverStyle) = OverlayText.of(CoverArea(section, Bounds(0, 0, 1, 1), style))

    @Test fun `a covered page is blocked`() {
        assertEquals("Home feed blocked", text(Section.INSTAGRAM_FEED, CoverStyle.BLANK))
        assertEquals("Suggested feed blocked", text(Section.INSTAGRAM_SUGGESTED, CoverStyle.BLANK))
    }

    @Test fun `a button is hidden by a blank cover and blocked by a guard`() {
        assertEquals("Reels button hidden", text(Section.INSTAGRAM_REELS_BUTTON, CoverStyle.BLANK))
        assertEquals("Reels button blocked", text(Section.INSTAGRAM_REELS_BUTTON, CoverStyle.GUARD))
        assertEquals("Reels blocked", text(Section.INSTAGRAM_REELS, CoverStyle.GUARD))
    }
}
