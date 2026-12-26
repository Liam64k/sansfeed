package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotReaderTest {
    private class Node(
        override val resourceName: String? = null,
        private val children: List<Node?> = emptyList(),
        override val label: String? = null,
        override val editable: Boolean = false,
        override val visible: Boolean = true,
        override val bounds: Bounds = Bounds(0, 0, 10, 10),
        override val selected: Boolean = false,
    ) : UiNode {
        override val className = "android.view.View"
        override val scrollable = false
        override val clickable = false
        override val childCount get() = children.size
        override fun child(index: Int) = children[index]
    }

    private var now = 0L
    private fun read(root: UiNode, reader: SnapshotReader = SnapshotReader({ now }), keepGoing: () -> Boolean = { true }) =
        reader.read(root, INSTAGRAM, "1.0", SCREEN, keepGoing = keepGoing).snapshot

    private fun ScreenNode.count(): Int = 1 + children.sumOf { it.count() }
    private fun ScreenNode.levels(): Int = 1 + (children.maxOfOrNull { it.levels() } ?: 0)
    private fun ScreenNode.find(id: String): ScreenNode? =
        if (viewId == id) this else children.firstNotNullOfOrNull { it.find(id) }

    @Test fun `a small screen is copied whole, with short names`() {
        val shot = read(Node("$INSTAGRAM:id/root", listOf(Node("$INSTAGRAM:id/clips_tab", label = "Reels"))))
        assertTrue(shot.complete)
        assertEquals("root", shot.root.viewId)
        assertEquals("Reels", shot.root.children.single().label)
        assertEquals("clips_tab", shot.root.children.single().viewId)
    }

    @Test fun `an endless list stops at 3000 and still leaves room for the tabs after it`() {
        val list = Node("list", List(400) { Node("row", List(20) { Node("cell") }) })
        val shot = read(Node("root", listOf(list, Node("tabs", listOf(Node("clips_tab"))))))
        assertEquals(3_000, shot.root.count())
        assertFalse(shot.complete)
        assertTrue(shot.root.find("clips_tab") != null)
        assertTrue(read(Node("root", List(2_999) { Node() })).complete)
    }

    @Test fun `it stops at 200 levels`() {
        fun deep(levels: Int): Node = if (levels == 1) Node() else Node(children = listOf(deep(levels - 1)))
        assertTrue(read(deep(200)).complete)
        val shot = read(deep(201))
        assertFalse(shot.complete)
        assertEquals(200, shot.root.levels())
    }

    @Test fun `an element that is missing is asked for once more, and a gap doesn't make the page incomplete`() {
        var calls = 0
        fun page(there: Int) = object : UiNode by Node("root") {
            override val childCount = 2
            override fun child(index: Int): UiNode? = if (index == 1) Node("b") else { calls++; Node("a").takeIf { calls >= there } }
        }
        val reader = SnapshotReader({ now })
        reader.read(page(2), INSTAGRAM, null, SCREEN).let {
            assertTrue(it.snapshot.complete && !it.hasGaps)
            assertEquals(3, it.snapshot.root.count())
        }
        calls = 0
        reader.read(page(9), INSTAGRAM, null, SCREEN).let {
            assertTrue(it.snapshot.complete && it.hasGaps)
            assertEquals(2, calls)
            assertEquals("Its place is kept", listOf(false, true), it.snapshot.root.children.map { child -> child.visible })
        }
    }

    @Test fun `the tabs after a missing one keep their places`() {
        fun tab(index: Int, selected: Boolean) = Node(bounds = Bounds(index * 360, 2200, index * 360 + 360, 2300), selected = selected)
        fun homeFound(vararg tabs: Node?): Boolean {
            val bar = Bounds(0, 2200, 1080, 2300)
            val page = Node(
                "$YOUTUBE:id/root", bounds = SCREEN,
                children = listOf(
                    Node("$YOUTUBE:id/toolbar_container", listOf(Node("$YOUTUBE:id/youtube_logo")), bounds = Bounds(0, 0, 1080, 200)),
                    Node("$YOUTUBE:id/results", bounds = Bounds(0, 200, 1080, 2200)),
                    Node("$YOUTUBE:id/pivot_bar", listOf(Node(children = tabs.toList(), bounds = bar)), bounds = bar),
                ),
            )
            val reading = SnapshotReader({ now }).read(page, YOUTUBE, null, SCREEN)
            assertEquals(null in tabs, reading.hasGaps)
            return RuleDetector(RuleSet.bundled()).detect(reading.snapshot).any { it.section == Section.YOUTUBE_HOME }
        }
        assertTrue(homeFound(tab(0, true), tab(1, false), tab(2, false)))
        assertFalse(homeFound(tab(0, false), tab(1, true), tab(2, false)))
        assertFalse("Shorts or Subscriptions is open", homeFound(null, tab(1, true), tab(2, false)))
        assertTrue("Another tab is missing", homeFound(tab(0, true), null, tab(2, false)))
    }

    @Test fun `a missing element isn't asked for again when the time is up or nobody waits for the answer`() {
        fun callsWhen(each: Long, keepGoing: () -> Boolean): Pair<Int, Boolean> {
            var calls = 0
            val page = object : UiNode by Node("root") {
                override val childCount = 5
                override fun child(index: Int): UiNode? { calls++; now += each; return null }
            }
            val shot = SnapshotReader({ now }).read(page, INSTAGRAM, null, SCREEN, keepGoing = keepGoing).snapshot
            return calls to shot.complete
        }
        assertEquals(1 to false, callsWhen(6_000) { true })
        val start = now
        assertEquals(1 to false, callsWhen(100) { now == start })
    }

    @Test fun `a slow app and a cancelled read are incomplete`() {
        assertFalse(read(Node("root", List(10) { Node() }), keepGoing = { false }).complete)
        val slow = SnapshotReader({ now += 1_000; now })
        assertFalse(read(Node("root", List(10) { Node() }), slow).complete)
    }

    @Test fun `elements that are gone count towards the limit too`() {
        var calls = 0
        val root = object : UiNode by Node() {
            override val childCount = 4_000
            override fun child(index: Int): UiNode? { calls++; return null }
        }
        assertFalse(SnapshotReader({ 0L }).read(root, INSTAGRAM, null, SCREEN).snapshot.complete)
        assertTrue("$calls", calls <= 6_000)
    }

    @Test fun `what is typed is left out and long labels are cut`() {
        val shot = read(Node("root", listOf(Node("message", label = "secret", editable = true), Node("post", label = "x".repeat(500)))))
        assertNull(shot.root.find("message")!!.label)
        assertEquals(80, shot.root.find("post")!!.label!!.length)
    }

    @Test fun `an invisible top element proves nothing`() {
        val shot = read(Node("root", listOf(Node("clips_tab")), visible = false))
        assertFalse(shot.complete)
        assertFalse(shot.root.visible)
    }

    /** What a window's top element is when remembered and when asked afresh, and which of them were asked for. */
    private fun readWindow(remembered: Node?, afresh: Node?, fresh: Boolean = false, asked: MutableList<Boolean> = mutableListOf()) =
        SnapshotReader({ now }).readWindow(
            fresh, { asked += it; if (it) afresh else remembered }, INSTAGRAM, "1.0", SCREEN,
        )?.snapshot

    @Test fun `a window in front that is remembered as invisible is read afresh`() {
        val page = Node("root", listOf(Node("clips_tab")))
        val old = Node("root", listOf(Node("clips_tab")), visible = false)
        val asked = mutableListOf<Boolean>()
        val shot = readWindow(old, page, asked = asked)!!
        assertTrue(shot.complete)
        assertTrue(shot.root.find("clips_tab") != null)
        assertEquals(listOf(false, true), asked)
    }

    @Test fun `if it is still invisible, or gone, nothing is claimed about it`() {
        val hidden = Node("root", visible = false)
        assertFalse(readWindow(hidden, hidden)!!.complete)
        assertNull(readWindow(hidden, null))
        assertNull(readWindow(null, Node("root")))
        val asked = mutableListOf<Boolean>()
        assertFalse(readWindow(hidden, hidden, fresh = true, asked = asked)!!.complete)
        assertEquals("Asking again right away tells nothing new", listOf(true), asked)
    }

    /** 50 elements that take 10 ms each to ask the app for, and nothing once Android has a copy of them. */
    private inner class SlowPage {
        val copied = mutableSetOf<Int>()
        val asked = mutableListOf<Boolean>()
        fun top(fresh: Boolean): UiNode {
            asked += fresh
            if (fresh) copied.clear()
            return object : UiNode by Node("root") {
                override val childCount = 50
                override fun child(index: Int): UiNode {
                    if (copied.add(index)) now += 10
                    return Node("item$index")
                }
            }
        }
    }

    @Test fun `a slow page is read to its end`() {
        val page = SlowPage()
        val shot = SnapshotReader({ now }).readWindow(true, page::top, INSTAGRAM, "1.0", SCREEN)!!.snapshot
        assertTrue(shot.complete)
        assertEquals(51, shot.root.count())
        assertEquals(listOf(true), page.asked)
    }

    @Test fun `an app that hardly answers holds up the reader for 5 seconds at most, or until it is stopped`() {
        val endless = object : UiNode by Node("root") {
            override val childCount = 500
            override fun child(index: Int): UiNode { now += 300; return Node() }
        }
        val start = now
        assertFalse(read(endless).complete)
        assertTrue("${now - start}", now - start in 5_000..5_300)
        val again = now
        assertFalse(read(endless, keepGoing = { now - again < 1_000 }).complete)
        assertTrue(now - again <= 1_200)
    }

    @Test fun `asking for the window counts towards the 5 seconds as well`() {
        var children = 0
        val slow = object : UiNode by Node("root") {
            override val childCount = 5
            override fun child(index: Int): UiNode { children++; now += 4_000; return Node() }
        }
        val start = now
        SnapshotReader({ now }).readWindow(true, { now += 4_000; slow }, INSTAGRAM, null, SCREEN)
        assertEquals("One call can't be stopped halfway", 8_000L, now - start)
        assertEquals(1, children)
        var roots = 0
        SnapshotReader({ now }).readWindow(false, { roots++; now += 6_000; Node(visible = false) }, INSTAGRAM, null, SCREEN)
        assertEquals(1, roots)
        SnapshotReader({ now }).readWindow(false, { roots++; Node(visible = false) }, INSTAGRAM, null, SCREEN, keepGoing = { false })
        assertEquals("They have left", 2, roots)
    }

    @Test fun `a page with too many elements isn't read twice`() {
        val asked = mutableListOf<Boolean>()
        val huge = Node("root", List(3_500) { Node() })
        assertFalse(SnapshotReader({ now }).readWindow(true, { asked += it; huge }, INSTAGRAM, "1.0", SCREEN)!!.snapshot.complete)
        assertEquals(listOf(true), asked)
    }

    @Test fun `a visible window is asked for once`() {
        val asked = mutableListOf<Boolean>()
        assertTrue(readWindow(Node("root"), null, asked = asked)!!.complete)
        assertEquals(listOf(false), asked)
    }

    @Test fun `hidden parts are kept but not opened`() {
        val shot = read(Node("root", listOf(Node("hidden", listOf(Node("inside")), visible = false))))
        assertTrue(shot.complete)
        assertNull(shot.root.find("inside"))
        assertFalse(shot.root.find("hidden")!!.visible)
    }
}
