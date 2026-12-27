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
    private var at = Place(SocialApp.X, dark = false)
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
        at, Look(1, window, barsOf(window), emptyList(), buttons, emptyMap(), emptyList()), { now },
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
        assertEquals(white, colours.page(at))
    }

    @Test fun `a yes counts at once, also for a cover that is already there`() {
        colours.coverAppeared()
        look(0)
        answer(true)
        look(1)
        assertTrue(pictures.single().stillWanted())
        pictures.single().found(Found(dim))
        assertEquals(dim, colours.page(at))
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
        assertEquals(white, colours.page(at))
        assertEquals(0, repaints)
    }

    @Test fun `taking it back forgets what was learned`() {
        answer(true)
        look(0)
        pictures.single().found(Found(dim))
        answer(false)
        assertEquals(white, colours.page(at))
        colours.coverAppeared()
        look(100_000)
        assertEquals(1, pictures.size)
    }

    @Test fun `a picture is dropped when the user has left the app`() {
        answer(true)
        look(0)
        shown = false
        pictures.single().found(Found(dim))
        assertEquals(white, colours.page(at))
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
        assertEquals(dim, colours.page(at))
        assertEquals("Known now", null, later.due)
    }

    @Test fun `an unclear picture is tried again until the tries are used up`() {
        answer(true)
        look(0)
        assertEquals(listOf(0L, 1000L, 2000L, 3000L) + (1..6).map { 3000L + it * 5000L }, stayStill { Found() })
        assertEquals(white, colours.page(at))
    }

    @Test fun `a window that always refuses isn't asked forever`() {
        answer(true)
        look(0)
        assertEquals(12, stayStill { null }.size)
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
        assertEquals(dim, colours.page(at))
    }

    @Test fun `an older picture that comes in late doesn't replace a newer one`() {
        answer(true)
        look(0)
        look(1000)
        pictures[1].found(Found(dim))
        val due = later.due
        pictures[0].found(Found(black))
        assertEquals(dim, colours.page(at))
        assertEquals(due, later.due)
    }

    @Test fun `a picture asked for before another cover appeared doesn't count`() {
        answer(true)
        look(0)
        colours.coverAppeared()
        assertFalse(pictures.single().stillWanted())
        pictures.single().found(Found(black))
        assertEquals(white, colours.page(at))
        look(1000)
        pictures.last().found(Found(dim))
        assertEquals(dim, colours.page(at))
    }

    private val button = Section.SNAPCHAT_SPOTLIGHT_BUTTON
    private val camera = Place(SocialApp.SNAPCHAT, dark = false, page = 1)
    private val chats = camera.copy(page = 2)
    private fun bar() = colours.bar(at, button, height = 2)

    private fun see(colour: Int?) = pictures.last().found(Found(white, if (colour == null) emptyMap() else mapOf(button to listOf(colour, colour))))

    private fun open(place: Place) {
        at = place
        colours.pageChanged(at, buttons.mapValues { it.value.height }, now)
        look(now + 1000)
    }

    /** The camera is open, and its black bar was seen. */
    private fun startOnCamera() {
        at = camera
        buttons = mapOf(button to Bounds(800, 1900, 1000, 1902))
        answer(true)
        look(0)
        see(black)
        assertEquals(listOf(black, black), bar())
    }

    @Test fun `a hidden button has no colour until its bar was seen, nor for another height`() {
        at = camera
        buttons = mapOf(button to Bounds(800, 1900, 1000, 1902))
        answer(true)
        assertEquals(null, bar())
        look(0)
        see(null)
        assertEquals("Only the page was clear", null, bar())
        look(1000)
        see(black)
        assertEquals(listOf(black, black), bar())
        assertEquals(null, colours.bar(at, button, height = 3))
    }

    /** youtube-v3b-button.mp4: the button showed for more than a second on every new page. */
    @Test fun `a hidden button stays hidden when another page opens, and then gets that page's colour`() {
        startOnCamera()
        open(chats)
        assertEquals("As before, until the picture", listOf(black, black), bar())
        see(white)
        assertEquals(listOf(white, white), bar())
        open(chats.copy(page = 3))
        assertEquals("White to black", listOf(white, white), bar())
        see(black)
        assertEquals(listOf(black, black), bar())
        assertEquals("Another height", null, colours.bar(at, button, height = 3))
    }

    @Test fun `the first picture of a new page follows within 400 ms`() {
        startOnCamera()
        at = chats
        colours.pageChanged(at, buttons.mapValues { it.value.height }, now)
        look(now)
        assertEquals(400L, later.due)
    }

    @Test fun `a page that is open again has its own colour, and is looked at again`() {
        startOnCamera()
        open(chats)
        see(white)
        val before = pictures.size
        open(camera)
        assertEquals(listOf(black, black), bar())
        assertEquals(before + 1, pictures.size)
    }

    @Test fun `without a page number the bar is looked at again on every change`() {
        startOnCamera()
        val before = pictures.size
        open(camera.copy(page = 0))
        see(white)
        open(at)
        assertEquals(listOf(white, white), bar())
        assertEquals(before + 2, pictures.size)
    }

    @Test fun `a picture of the page before is dropped`() {
        startOnCamera()
        look(1500)
        val old = pictures.last()
        open(chats)
        assertFalse(old.stillWanted())
        old.found(Found(white, mapOf(button to listOf(white, white))))
        assertEquals(listOf(black, black), bar())
    }

    @Test fun `light and dark have their own colours`() {
        startOnCamera()
        at = camera.copy(dark = true)
        colours.coloursChange(now)
        assertEquals(null, bar())
        look(now + 1000)
        see(0xFF121212.toInt())
        at = camera
        assertEquals("Turned back", listOf(black, black), bar())
    }

    @Test fun `over a picture, or dimmed behind a menu, the button stays hidden`() {
        startOnCamera()
        look(1500)
        see(null)
        assertEquals(listOf(black, black), bar())
    }

    @Test fun `a bar that a menu makes darker is matched for as long as that lasts`() {
        startOnCamera()
        see(white)
        val grey = 0xFF999999.toInt()
        look(1500)
        pictures.last().found(Found(white, dimmed = mapOf(button to listOf(grey, grey))))
        assertEquals(listOf(grey, grey), bar())
        assertEquals("Not stored", listOf(white, white), colours.knownBar(at, button, height = 2))
        look(2500)
        see(white)
        assertEquals(listOf(white, white), bar())
        look(4000)
        pictures.last().found(Found(white, dimmed = mapOf(button to listOf(grey, grey))))
        colours.pageChanged(at, buttons.mapValues { it.value.height }, now)
        assertEquals("At once when the menu closes", listOf(white, white), bar())
    }

    @Test fun `before the first picture the button has the page's shade, but not for good`() {
        at = Place(SocialApp.YOUTUBE, dark = true, page = 1)
        val shorts = Section.YOUTUBE_SHORTS_BUTTON
        buttons = mapOf(shorts to Bounds(270, 1800, 540, 1926))
        fun bar() = colours.bar(at, shorts, height = 126)
        colours.coverAppeared(newApp = true)
        assertEquals("No pictures, no guess", null, bar())
        answer(true)
        val guess = List(3) { 0 } + List(123) { 0xFF0F0F0F.toInt() }
        assertEquals(guess, bar())
        look(0)
        pictures.last().found(null)
        assertEquals("One refusal is nothing", guess, bar())
        stayStill { Found() }
        assertEquals("Nothing corrected it", null, bar())
        at = Place(SocialApp.FACEBOOK, dark = false)
        colours.coverAppeared(newApp = true)
        assertEquals("Its bar has a shade of its own", null, bar())
    }
}
