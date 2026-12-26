package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Findings of an adversarial review of leaving blocked pages. Each test shows wanted behaviour that is missing. */
class ReviewATest {
    private val blockReels = blocked(INSTAGRAM_REELS)

    private fun inApp(): Harness = Harness(blockReels).start().also { it.phone.sections = listOf(FEED); it.open(); it.pass(5_200) }

    @Test fun `an app that needs 700 ms to answer its Home button gets no Back on top`() {
        for (takes in listOf(300L, 500L, 700L, 900L)) {
            val h = inApp()
            h.show(REELS_WITH_HOME); h.pass(0)
            assertEquals(1, h.phone.taps)
            h.play(takes)
            h.show(FEED); h.play(3_000)
            assertEquals("$takes ms", 0, h.phone.backs + h.phone.homes)
        }
    }

    @Test fun `a page that takes 1400 ms to close gets no second Back`() {
        val h = inApp()
        h.show(REELS); h.play(1_400)
        h.show(FEED); h.play(3_000)
        assertEquals(1, h.phone.backs)
    }

    @Test fun `an app that opens on Reels isn't closed because its tab bar is drawn a moment later`() {
        for (later in listOf(100L, 300L, 600L)) {
            val h = Harness(blockReels).start()
            h.phone.onBack = { h.open(LAUNCHER) }
            h.phone.onTap = { h.show(FEED) }
            h.phone.sections = listOf(REELS)
            h.open(); h.play(later)
            h.show(REELS_WITH_HOME); h.play(3_000)
            assertEquals("$later ms", listOf(0, 1), listOf(h.phone.backs, h.phone.homeTaps))
        }
    }

    @Test fun `on pages with gaps going back to Reels a few times doesn't throw the user out of the app`() {
        val h = inApp()
        h.phone.hasGaps = true
        h.phone.onTap = { h.show(FEED) }
        h.phone.onBack = { h.show(FEED) }
        h.phone.onHome = { h.open(LAUNCHER) }
        repeat(6) { h.show(REELS_WITH_HOME); h.play(1_500); h.show(FEED); h.play(2_500) }
        assertEquals(0, h.phone.homes)
    }

    @Test fun `three videos opened quickly from a profile don't end on the phone's home screen when every Back worked`() {
        val h = inApp()
        h.phone.onHome = { h.open(LAUNCHER) }
        repeat(4) { h.phone.onBack = { h.show() }; h.show(REELS); h.play(1_200) }
        assertEquals(0, h.phone.homes)
    }

    @Test fun `the Home button isn't pressed on the page that the user went to while it was looked for`() {
        val h = inApp()
        h.phone.tapTakes = 600
        h.show(REELS_WITH_HOME); h.play(200)
        // Their messages, which have the same bar with the same button.
        h.show(Detection(Section.INSTAGRAM_EXPLORE, Escape.COVER, VIDEO, HOME_TAB))
        h.play(3_000)
        assertEquals(0, h.phone.taps)
    }

    @Test fun `window events that keep coming don't keep a blocked page open`() {
        for (takes in listOf(50L, 150L, 300L)) {
            val h = inApp()
            h.phone.tapTakes = takes
            h.phone.onTap = { h.show(FEED) }
            h.show(REELS_WITH_HOME)
            var after = 0L
            while (h.phone.taps + h.phone.backs + h.phone.homes == 0 && after < 20_000) { h.session.onWindows(fresh = true); h.play(200); after += 200 }
            assertTrue("$takes: $after ms", after < 3_000)
        }
    }

    @Test fun `window events that keep coming don't keep a page without a Home button open either`() {
        for (every in listOf(50L, 100L, 200L)) {
            val h = inApp()
            h.phone.onBack = { h.show(FEED) }
            h.show(REELS)
            val from = h.now()
            while (h.phone.backs == 0 && h.now() < from + 20_000) { h.session.onWindows(fresh = true); h.play(every) }
            assertTrue("$every: ${h.now() - from} ms", h.now() - from < 3_000)
        }
    }

    @Test fun `a video from a message isn't closed because the sender's name is drawn a moment later`() {
        val h = inApp()
        h.show(REELS); h.play(100)
        h.show(); h.play(3_000)
        assertEquals(0, h.phone.backs)
    }

    @Test fun `scrolling an allowed feed isn't read ten times a second for ever`() {
        val h = inApp()
        val before = h.phone.reads.size
        val fresh = h.phone.freshReads.size
        repeat(600) { h.show(FEED.copy(region = Bounds(0, 200 + it % 100, 1080, 2200))); h.play(100) }
        assertTrue("${h.phone.reads.size - before}", h.phone.reads.size - before <= 300)
    }

    @Test fun `a guard doesn't take touches for long on a page without the button`() {
        for (busy in listOf(true, false)) {
            val h = inApp()
            h.show(FEED, REELS_BUTTON); h.play(3_000)
            assertEquals(setOf(Section.INSTAGRAM_REELS_BUTTON), h.cover.sections)
            h.show()
            val from = h.now()
            while (h.cover.areas.isNotEmpty() && h.now() < from + 5_000) if (busy) h.play(20) else h.pass(20)
            assertTrue("${h.now() - from}", h.now() - from <= 400)
        }
    }

    @Test fun `without a known page in between quick returns don't end on the phone's home screen`() {
        val h = inApp()
        h.phone.onTap = { h.show() }; h.phone.onBack = { h.show() }
        h.phone.onHome = { h.open(LAUNCHER) }
        repeat(8) { if (h.phone.homes == 0) { h.show(REELS_WITH_HOME); h.play(1_300) } }
        assertEquals(0, h.phone.homes)
    }

    @Test fun `the Home button that a slow read found is found again`() {
        var now = 0L
        class Node(override val resourceName: String?, override val bounds: Bounds, val inside: List<Node> = emptyList(), override val clickable: Boolean = false) : UiNode {
            override val className = "android.widget.FrameLayout"
            override val label: String? = null
            override val editable = false
            override val visible = true
            override val selected = false
            override val scrollable = false
            override val childCount get() = inside.size
            override fun child(index: Int): UiNode { now += 10; return inside[index] }
        }
        val tab = Node("$INSTAGRAM:id/feed_tab", HOME_TAB.bounds, clickable = true)
        val page = Node("root", SCREEN, listOf(Node("pager", VIDEO, List(200) { Node("item$it", VIDEO) }), Node("tab_bar", SCREEN, listOf(tab))))
        val read = SnapshotReader({ now }).read(page, INSTAGRAM, null, SCREEN)
        assertTrue("The read itself is fine, $now ms", read.snapshot.complete)
        assertNotNull(TapSearch { now }.find(page, HOME_TAB).node)
    }

    @Test fun `a long label is recognised again`() {
        val long = "Home, tab 1 of 6, " + "new ".repeat(30)
        val node = object : UiNode {
            override val resourceName: String? = null
            override val className = "android.view.View"
            override val label = long
            override val editable = false
            override val bounds = HOME_TAB.bounds
            override val visible = true
            override val selected = false
            override val scrollable = false
            override val clickable = true
            override val childCount = 0
            override fun child(index: Int): UiNode? = null
        }
        val copy = SnapshotReader({ 0L }).read(node, INSTAGRAM, null, SCREEN).snapshot.root
        assertNotNull(TapSearch { 0L }.find(node, TapTarget(null, copy.className, copy.bounds, label = copy.label)).node)
    }
}
