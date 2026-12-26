package app.dimmer.overlay

import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColoursTest {
    private val white = 0xFFFFFFFF.toInt()
    private val dim = 0xFF15202B.toInt()
    private val page = Surroundings(SocialApp.X, dark = false, Place.PAGE)
    private val window = Bounds(0, 0, 1000, 2000)
    private val colours = AppColours()

    private class Asked(val stillWanted: () -> Boolean, val found: (Map<Place, Int>) -> Unit)
    private val pictures = mutableListOf<Asked>()
    private var shown = true
    private var repaints = 0

    private fun answer(consent: Boolean?) {
        colours.picturesAllowed = DimmerSettings(pictureConsent = consent).pictureConsent == true
    }

    private fun look(now: Long) = colours.look(
        SocialApp.X, dark = false, Look(1, window, mapOf(Place.PAGE to barsOf(window)), emptyList()), now,
        take = { _, stillWanted, found -> pictures += Asked(stillWanted, found) },
        stillShown = { shown }, learned = { repaints++ },
    )

    @Test fun `no picture without a yes`() {
        colours.coverAppeared()
        look(0)
        for (consent in listOf(null, false)) {
            answer(consent)
            colours.coverAppeared()
            look(100_000)
        }
        assertEquals(0, pictures.size)
        assertEquals(white, colours.of(page))
    }

    @Test fun `a yes counts at once, also for a cover that is already there`() {
        colours.coverAppeared()
        look(0)
        answer(true)
        look(1)
        assertTrue(pictures.single().stillWanted())
        pictures.single().found(mapOf(Place.PAGE to dim))
        assertEquals(dim, colours.of(page))
        assertEquals(1, repaints)
    }

    @Test fun `taking it back discards a picture in flight, even if the user agrees again`() {
        answer(true)
        look(0)
        answer(false)
        assertFalse(pictures.single().stillWanted())
        answer(true)
        assertFalse(pictures.single().stillWanted())
        pictures.single().found(mapOf(Place.PAGE to dim))
        assertEquals(white, colours.of(page))
        assertEquals(0, repaints)
    }

    @Test fun `taking it back forgets what was learned`() {
        answer(true)
        look(0)
        pictures.single().found(mapOf(Place.PAGE to dim))
        answer(false)
        assertEquals(white, colours.of(page))
        colours.coverAppeared()
        look(100_000)
        assertEquals(1, pictures.size)
    }

    @Test fun `a picture is dropped when the user has left the app`() {
        answer(true)
        look(0)
        shown = false
        pictures.single().found(mapOf(Place.PAGE to dim))
        assertEquals(white, colours.of(page))
    }
}
