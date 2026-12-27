package app.dimmer.overlay

import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppColoursTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val dim = 0xFF15202B.toInt()
    private var buttons = emptyMap<Section, Bounds>()
    private val window = Bounds(0, 0, 1000, 2000)
    private var now = 0L
    private val later = object : Later {
        var due: Long? = null
        var action = {}
        override fun run(delayMillis: Long, action: () -> Unit) {
            due = now + delayMillis
            this.action = action
        }
        override fun cancel() { due = null }
    }
    private val colours = AppColours(later)

    private class Asked(val stillWanted: () -> Boolean, val found: (Found?) -> Unit)
    private val pictures = mutableListOf<Asked>()
    private var shown = true
    private var repaints = 0

    private fun answer(consent: Boolean?) {
        colours.picturesAllowed = DimmerSettings(pictureConsent = consent).pictureConsent == true
    }

    private fun look(at: Long) {
        now = at
        look()
    }

    private fun look(): Unit = colours.look(
        SocialApp.X, dark = false, Look(1, window, barsOf(window), buttons, emptyList()), { now },
        take = { _, stillWanted, found -> pictures += Asked(stillWanted, found) },
        stillShown = { shown }, learned = { repaints++ }, again = ::look,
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
        assertEquals(white, colours.page(SocialApp.X, dark = false))
    }

    @Test fun `a yes counts at once, also for a cover that is already there`() {
        colours.coverAppeared()
        look(0)
        answer(true)
        look(1)
        assertTrue(pictures.single().stillWanted())
        pictures.single().found(Found(dim))
        assertEquals(dim, colours.page(SocialApp.X, dark = false))
        assertEquals(1, repaints)
    }

    @Test fun `taking it back discards a picture in flight, even if the user agrees again`() {
        answer(true)
        look(0)
        answer(false)
        assertFalse(pictures.single().stillWanted())
        answer(true)
        assertFalse(pictures.single().stillWanted())
        pictures.single().found(Found(dim))
        assertEquals(white, colours.page(SocialApp.X, dark = false))
        assertEquals(0, repaints)
    }

    @Test fun `taking it back forgets what was learned`() {
        answer(true)
        look(0)
        pictures.single().found(Found(dim))
        answer(false)
        assertEquals(white, colours.page(SocialApp.X, dark = false))
        colours.coverAppeared()
        look(100_000)
        assertEquals(1, pictures.size)
    }

    @Test fun `a picture is dropped when the user has left the app`() {
        answer(true)
        look(0)
        shown = false
        pictures.single().found(Found(dim))
        assertEquals(white, colours.page(SocialApp.X, dark = false))
    }

    /** Nothing on the page changes. Every picture is answered with [answer] 50 ms after it was asked for. */
    private fun stayStill(answer: (Int) -> Found?): List<Long> {
        val takenAt = mutableListOf<Long>()
        fun answerNew() {
            while (takenAt.size < pictures.size) {
                takenAt += now
                now += 50
                pictures[takenAt.size - 1].found(answer(takenAt.size))
            }
        }
        answerNew()
        while (now < 60_000) {
            now = later.due ?: break
            later.due = null
            later.action()
            answerNew()
        }
        return takenAt
    }

    @Test fun `a refused picture is tried again a second later without any change on screen`() {
        answer(true)
        look(0)
        assertEquals("The third one checks", listOf(0L, 1000L, 2500L), stayStill { if (it == 1) null else Found(dim) })
        assertEquals(dim, colours.page(SocialApp.X, dark = false))
        assertEquals("Known now", null, later.due)
    }

    @Test fun `an unclear picture is tried again until the tries are used up`() {
        answer(true)
        look(0)
        assertEquals(listOf(0L, 1000L, 2000L, 3000L), stayStill { Found() })
        assertEquals(white, colours.page(SocialApp.X, dark = false))
    }

    @Test fun `a window that always refuses isn't asked forever`() {
        answer(true)
        look(0)
        assertEquals(6, stayStill { null }.size)
    }

    @Test fun `it tries again when no answer comes at all`() {
        answer(true)
        look(0)
        assertEquals(1000L, later.due)
    }

    @Test fun `no more tries once the covers go or the user takes it back`() {
        answer(true)
        look(0)
        colours.stopLooking()
        assertEquals(null, later.due)
        look(1000)
        assertEquals(2000L, later.due)
        answer(false)
        assertEquals(null, later.due)
        pictures.last().found(null)
        assertEquals(null, later.due)
    }

    @Test fun `a late answer about another app starts nothing`() {
        answer(true)
        look(0)
        colours.stopLooking()
        shown = false
        pictures.single().found(null)
        assertEquals(null, later.due)
    }

    @Test fun `a colour seen while the page was still opening is corrected`() {
        answer(true)
        look(0)
        assertEquals(listOf(0L, 1500L), stayStill { Found(if (it == 1) black else dim) })
        assertEquals(dim, colours.page(SocialApp.X, dark = false))
    }

    @Test fun `an older picture that comes in late doesn't replace a newer one`() {
        answer(true)
        look(0)
        look(1000)
        pictures[1].found(Found(dim))
        val due = later.due
        pictures[0].found(Found(black))
        assertEquals(dim, colours.page(SocialApp.X, dark = false))
        assertEquals(due, later.due)
    }

    @Test fun `a picture asked for before another cover appeared doesn't count`() {
        answer(true)
        look(0)
        colours.coverAppeared()
        assertFalse(pictures.single().stillWanted())
        pictures.single().found(Found(black))
        assertEquals(white, colours.page(SocialApp.X, dark = false))
        look(1000)
        pictures.last().found(Found(dim))
        assertEquals(dim, colours.page(SocialApp.X, dark = false))
    }

    @Test fun `a hidden button has no colour until its bar was seen, and none after it was unclear twice`() {
        val button = Section.X_EXPLORE_BUTTON
        buttons = mapOf(button to Bounds(200, 1900, 400, 1902))
        fun bar() = colours.bar(SocialApp.X, dark = false, button, height = 2)
        answer(true)
        assertEquals(null, bar())
        look(0)
        pictures.last().found(Found(white))
        assertEquals("Only the page was clear", null, bar())
        look(1000)
        pictures.last().found(Found(white, mapOf(button to listOf(white, white))))
        assertEquals(listOf(white, white), bar())
        assertEquals("Another height", null, colours.bar(SocialApp.X, dark = false, button, height = 3))
        look(2500)
        pictures.last().found(Found(white))
        assertEquals("Once is nothing", listOf(white, white), bar())
        colours.checkBar(10_000, newPage = false)
        look(10_000)
        pictures.last().found(Found(white))
        assertEquals(null, bar())
    }
}
