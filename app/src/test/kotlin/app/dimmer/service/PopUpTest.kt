package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A small window over an empty feed can be used, and the feed around it stays out of sight. */
class PopUpTest {
    private val permission = "com.google.android.permissioncontroller"
    private val page = app(INSTAGRAM, focused = false)
    private val menu = app(INSTAGRAM, Bounds(300, 900, 780, 1500), layer = 2, id = 77)
    private val dialog = app(permission, Bounds(90, 800, 990, 1600), layer = 2)
    private val popUp = app(CHROME, Bounds(500, 1200, 1060, 2100), layer = 2)
    private val all = listOf(menu, dialog, popUp)
    private val whole = FEED.region!!
    private val Bounds.size get() = width.toLong() * height

    private fun onEmptyFeed() = Harness(blocked(Section.INSTAGRAM_FEED)).start().apply {
        phone.sections = listOf(FEED)
        open(); play(5_000)
        assertEquals(listOf(whole), cover.areas.map { it.region })
        cover.log.clear()
    }

    @Test fun `it is free, all around it is empty, and nothing is pressed`() {
        for (window in all) {
            val h = onEmptyFeed()
            if (window == menu) h.phone.sections = emptyList()
            h.windows(window, page)
            repeat(100) {
                val regions = h.cover.areas.map { it.region }
                assertTrue("$window: $regions", regions.all { it.within(window.bounds).isEmpty })
                assertEquals("$window: $regions", whole.size - whole.within(window.bounds).size, regions.sumOf { it.size })
                h.play(100)
            }
            h.phone.sections = listOf(FEED)
            h.open(); h.play(5_000)
            assertEquals("$window", listOf(whole), h.cover.areas.map { it.region })
            assertTrue("$window, without a gap: ${h.cover.log}", h.cover.log.isEmpty())
            assertTrue("$window: ${h.phone.log}", h.phone.log.isEmpty())
        }
    }

    @Test fun `a tap beside a menu of the app closes it, and never reaches the feed`() {
        val h = onEmptyFeed()
        assertFalse(h.cover.letsThrough)
        h.phone.sections = emptyList()
        h.windows(menu, page)
        repeat(100) { h.play(100); assertTrue(h.cover.letsThrough) }
        assertTrue(h.cover.areas.isNotEmpty())
        h.phone.sections = listOf(FEED)
        h.open()
        assertFalse("as soon as Android reports that it closed", h.cover.letsThrough)
        assertTrue(h.cover.areas.isNotEmpty())
        repeat(100) { h.play(50); assertFalse(h.cover.letsThrough) }
    }

    @Test fun `beside any other window a tap stays on the cover`() {
        val others = mapOf(
            "a dialog of Android" to listOf(dialog, page),
            "a pop-up of another app" to listOf(popUp, page),
            "a menu without the focus" to listOf(menu.copy(focused = false), page.copy(focused = true)),
            "a menu while the shade has the focus" to listOf(menu.copy(focused = false), page),
        )
        for ((what, windows) in others) {
            val h = onEmptyFeed()
            h.windows(*windows.toTypedArray())
            repeat(40) { h.play(100); assertFalse(what, h.cover.letsThrough) }
        }
    }

    @Test fun `a large one is left alone`() {
        for (window in listOf(menu, dialog)) {
            val h = onEmptyFeed()
            h.phone.sections = emptyList()
            h.windows(window.copy(bounds = Bounds(0, 200, 1080, 2400)), page); h.play(100)
            assertTrue("$window", h.cover.areas.isEmpty())
        }
    }

    @Test fun `what opens from it is free`() {
        for (window in listOf(menu, dialog)) {
            val h = onEmptyFeed()
            h.phone.sections = emptyList()
            h.windows(window, page); h.play(1_000)
            h.windows(app(INSTAGRAM, layer = 3, id = 78), page); h.play(50)
            assertTrue("$window, another window", h.cover.areas.isEmpty())
        }
        val h = onEmptyFeed()
        h.phone.sections = emptyList()
        h.windows(menu, page); h.play(1_000)
        h.windows(menu.copy(bounds = SCREEN), page); h.play(50)
        assertTrue("it grows to a page", h.cover.areas.isEmpty())
    }

    @Test fun `a page without the feed behind it is free soon`() {
        for (window in listOf(menu, dialog)) {
            val h = onEmptyFeed()
            h.phone.sections = emptyList()
            h.windows(window, page); h.play(1_000)
            h.open(); h.play(1_300)
            assertTrue("$window: ${h.cover.areas}", h.cover.areas.isEmpty())
        }
    }

    @Test fun `messages aren't covered for long by a menu that opens and closes all the time`() {
        val h = onEmptyFeed()
        h.phone.sections = emptyList()
        var covered = 0L
        repeat(40) {
            h.windows(menu, page); repeat(6) { h.play(50); if (h.cover.areas.isNotEmpty()) covered += 50 }
            h.open(); repeat(6) { h.play(50); if (h.cover.areas.isNotEmpty()) covered += 50 }
        }
        assertTrue("$covered ms", covered <= 1_500)
    }
}
