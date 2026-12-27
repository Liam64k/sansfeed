package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Review of version 3. Each test fails on 94da0d8.
 * unrot measured Instagram 456.1 in dark mode on a OnePlus: #17191C in the tab bar. HushGram has #0C1014 for the page.
 */
class Version3ColourTest {
    private val page = 0xFF0C1014.toInt()
    private val tabBar = 0xFF17191C.toInt()
    private val icon = 0xFFF5F5F5.toInt()

    @Test fun `the colour of a tab bar is not taken for that of the page`() {
        val known = KnownColours()
        val before = known.page(SocialApp.INSTAGRAM, dark = true)
        known.learnBar(SocialApp.INSTAGRAM, dark = true, Section.INSTAGRAM_REELS_BUTTON, List(9) { tabBar })
        assertEquals(before, known.page(SocialApp.INSTAGRAM, dark = true))
    }

    @Test fun `a page is judged by its top bar when the tab bar has another shade`() {
        val window = Bounds(0, 63, 1080, 2400)
        // A tenth of each bar is icons.
        val seen = backgroundIn(sample(barsOf(window), emptyList()) { x, y ->
            if (x % 40 == 0) icon else if (y < 1200) page else tabBar
        })
        assertEquals("on a light phone the blank would stay white on this dark page", page, seen)
    }
}
