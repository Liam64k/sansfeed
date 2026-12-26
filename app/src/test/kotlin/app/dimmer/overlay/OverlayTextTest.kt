package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTextTest {
    @Test fun `a page or a suggested feed is blocked`() {
        assertEquals("Reels blocked", OverlayText.blocked(Section.INSTAGRAM_REELS))
        assertEquals("Stories blocked", OverlayText.blocked(Section.INSTAGRAM_STORIES))
        assertEquals("Suggested feed blocked", OverlayText.blocked(Section.INSTAGRAM_SUGGESTED))
    }

    @Test fun `a button is hidden`() {
        assertEquals("Reels button hidden", OverlayText.blocked(Section.INSTAGRAM_REELS_BUTTON))
        for (section in Section.entries) {
            assertEquals(section.name, section.kind == SectionKind.BUTTON, OverlayText.blocked(section).endsWith(" hidden"))
        }
    }
}
