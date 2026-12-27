package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

/** Ways to get a button of the wrong colour, or pictures without end. */
class OverlayAttackTest {
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val window = Bounds(0, 0, 1000, 2000)
    private val button = Section.INSTAGRAM_REELS_BUTTON
    private val area = Bounds(200, 1900, 400, 1902)

    /** A session that shows the same covers four times a second, as while a video plays. Every picture is answered after 50 ms. */
    private inner class Phone(var at: Place, val page: Boolean = false, val answer: Phone.() -> Found?) {
        var now = 0L
        private var due: Pair<Long, () -> Unit>? = null
        private val answers = mutableListOf<Pair<Long, () -> Unit>>()
        val pictures = mutableListOf<Long>()
        val colours = AppColours(object : Later {
            override fun run(delayMillis: Long, action: () -> Unit) { due = now + delayMillis to action }
            override fun cancel() { due = null }
        }).apply { picturesAllowed = true }

        fun look(): Unit = colours.look(
            at, Look(1, window, if (page) barsOf(window) else emptyList(), emptyList(), if (page) emptyMap() else mapOf(button to area), emptyMap(), emptyList()), { now },
            take = { _, _, found -> pictures += now; val seen = answer(this); answers += now + 50 to { found(seen) } },
            stillShown = { true }, learned = {}, again = ::look,
        )

        /** What WindowCoverOverlay.show does with the colours when nothing about the covers has changed. */
        fun show() { if (!page) colours.checkBar(now); look() }
        fun open(place: Place) { at = place; colours.pageChanged(at, mapOf(button to 2), now); look() }

        fun pass(millis: Long, each: Phone.() -> Unit = {}) {
            val end = now + millis
            while (now < end) {
                now += 50
                answers.filter { it.first <= now }.also { answers -= it.toSet() }.forEach { it.second() }
                due?.takeIf { it.first <= now }?.let { due = null; it.second() }
                if (now % 250 == 0L) show()
                each()
            }
        }

        fun bar() = colours.bar(at, button, 2)?.first()
    }

    private val home = Place(SocialApp.INSTAGRAM, dark = false, page = 1)
    private val other = home.copy(page = 2)
    private fun rows(colour: Int?) = Found(bars = if (colour == null) emptyMap() else mapOf(button to listOf(colour, colour)))

    // Pictures without end

    @Test fun `ten minutes on one page with a hidden button don't cost a picture every few seconds`() {
        val h = Phone(home) { rows(white) }.apply { open(home); pass(600_000) }
        assertTrue("${h.pictures.size} pictures", h.pictures.size <= 40)
    }

    @Test fun `ten minutes with a bar that is never clear don't either`() {
        val h = Phone(home) { rows(null) }.apply { open(home); pass(600_000) }
        assertTrue("${h.pictures.size} pictures", h.pictures.size <= 40)
    }

    @Ignore("Open: about 6 requests a minute for as long as the window refuses")
    @Test fun `a window that refuses every picture isn't asked for ever`() {
        val h = Phone(home) { null }.apply { open(home); pass(600_000) }
        assertTrue("asked ${h.pictures.size} times", h.pictures.size <= 40)
    }

    @Test fun `pages that take turns all the time don't cause pictures in quick succession`() {
        val h = Phone(home) { rows(white) }
        h.open(home)
        h.pass(59_000) { if (now % 500 == 0L) open(if (at == home) other else home) }
        assertTrue("${h.pictures.size} pictures in a minute", h.pictures.size <= 20)
    }

    @Test fun `a page that is open again needs no picture, unless it stays open`() {
        val h = Phone(home) { rows(if (at == home) black else white) }
        h.open(home); h.pass(3_000)
        h.open(other); h.pass(3_000)
        val before = h.pictures.size
        repeat(10) { h.open(if (it % 2 == 0) home else other); assertEquals(if (it % 2 == 0) black else white, h.bar()); h.pass(3_000) }
        assertEquals(before, h.pictures.size)
        h.pass(5_000)
        assertEquals(before + 1, h.pictures.size)
    }

    @Test fun `new pages without end get pictures, but not in quick succession`() {
        val h = Phone(home) { rows(null) }
        h.pass(600_000) { if (now % 500 == 0L) open(home.copy(page = (now / 500).toInt())) }
        assertTrue("${h.pictures.size} pictures in ten minutes", h.pictures.size <= 330)
    }

    // Colours of something else

    @Test fun `a page that is drawn a second late doesn't leave the colour of the one before for long`() {
        lateinit var drawn: Place
        val h = Phone(home) { rows(if (drawn == home) black else white) }
        drawn = home
        h.open(home); h.pass(10_000)
        h.open(other)
        var wrong = 0L
        val from = h.now
        h.pass(20_000) { if (now - from >= 1_000) { drawn = other; if (bar() == black) wrong += 50 } }
        assertEquals(white, h.bar())
        assertTrue("black for $wrong ms in the white bar", wrong <= 1_000)
    }

    @Ignore("Open: a page that stays open is looked at less and less often, at last every 64 s")
    @Test fun `a bar that changes under the same page number isn't wrong for long`() {
        var colour = black
        val h = Phone(home) { rows(colour) }
        h.open(home); h.pass(300_000)
        assertEquals(black, h.bar())
        colour = white
        var wrong = 0L
        h.pass(100_000) { if (bar() == black) wrong += 50 }
        assertTrue("black for $wrong ms in the white bar", wrong <= 5_000)
    }

    /** Ten pages use up the twenty pictures of a minute. */
    @Test fun `after many pages in a row the next one still gets its own colour`() {
        val h = Phone(home) { rows(if (at.page < 20) black else white) }
        for (page in 1..10) { h.open(home.copy(page = page)); h.pass(1_000) }
        h.open(home.copy(page = 20))
        var wrong = 0L
        h.pass(70_000) { if (bar() == black) wrong += 50 }
        assertEquals(white, h.bar())
        assertTrue("black for $wrong ms in the white bar", wrong <= 5_000)
    }

    @Ignore("Open: after an unclear check the first colour stays")
    @Test fun `a page's colour from a starting app is corrected, also when the check isn't clear`() {
        var taken = 0
        val h = Phone(home, page = true) { Found(page = when (++taken) { 1 -> black; 2 -> null; else -> white }) }
        h.colours.coverAppeared(newApp = true)
        h.pass(60_000)
        assertEquals("after $taken pictures", white, h.colours.page(home))
    }

    @Test fun `a picture answered after the phone turned dark doesn't count`() {
        val h = Phone(home) { rows(white) }
        h.open(home)
        h.at = home.copy(dark = true); h.colours.coloursChange(h.now)
        h.pass(100)
        for (place in listOf(home, h.at)) assertEquals(null, h.colours.knownBar(place, button, 2))
    }

    @Test fun `Instagram in the dark has no colour before its first picture, also not the light one`() {
        for (page in listOf(0, 1)) {
            val h = Phone(Place(SocialApp.INSTAGRAM, dark = false, page = page)) { rows(white) }
            h.open(h.at); h.pass(3_000)
            assertEquals(white, h.bar())
            h.at = h.at.copy(dark = true); h.colours.coloursChange(h.now)
            assertEquals("page $page", null, h.bar())
        }
    }

    // Beside the button

    private val screen = Bounds(0, 0, 1080, 2400)
    private fun beside(button: Bounds, covers: List<Bounds>) =
        barBeside(button, screen, covers) { x, y -> if (x % 216 in 72 until 144 && y in 2236 until 2308) black else white }

    @Ignore("Open: no visible bar is left beside the button on Android 11 to 13")
    @Test fun `a hidden button at the edge gets its colour next to another hidden one, in a picture of the screen`() {
        val last = Bounds(864, 2200, 1080, 2344)
        assertNotNull("alone", beside(last, listOf(last)))
        assertNotNull("beside another", beside(last, listOf(last, Bounds(648, 2200, 864, 2344))))
    }

    @Test fun `a white bar on a black page isn't read as the page`() {
        val bars = barsOf(screen)
        assertNotEquals(white, pageColour(bars, emptyList(), listOf(white, black)) { x, y -> if (y < 1200) (if (x in 500..560 && y in 60..90) white else black) else white })
    }
}
