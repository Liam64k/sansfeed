package app.dimmer.service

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
    ) : UiNode {
        override val className = "android.view.View"
        override val bounds = Bounds(0, 0, 10, 10)
        override val selected = false
        override val scrollable = false
        override val clickable = false
        override val childCount get() = children.size
        override fun child(index: Int) = children[index]
    }

    private var now = 0L
    private fun read(root: Node, reader: SnapshotReader = SnapshotReader({ now }), keepGoing: () -> Boolean = { true }) =
        reader.read(root, INSTAGRAM, "1.0", SCREEN, keepGoing = keepGoing)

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

    @Test fun `a long list stops at 600 and still leaves room for the tabs after it`() {
        val list = Node("list", List(100) { Node("row", List(20) { Node("cell") }) })
        val shot = read(Node("root", listOf(list, Node("tabs", listOf(Node("clips_tab"))))))
        assertEquals(600, shot.root.count())
        assertFalse(shot.complete)
        assertTrue(shot.root.find("clips_tab") != null)
    }

    @Test fun `exactly 600 elements is complete`() {
        assertTrue(read(Node("root", List(599) { Node() })).complete)
        assertFalse(read(Node("root", List(600) { Node() })).complete)
    }

    @Test fun `it stops at 60 levels`() {
        fun deep(levels: Int): Node = if (levels == 1) Node() else Node(children = listOf(deep(levels - 1)))
        assertTrue(read(deep(60)).complete)
        val shot = read(deep(61))
        assertFalse(shot.complete)
        assertEquals(60, shot.root.levels())
    }

    @Test fun `a missing element, a slow app and a cancelled read are incomplete`() {
        assertFalse(read(Node("root", listOf(null, Node("a")))).complete)
        assertFalse(read(Node("root", List(10) { Node() }), keepGoing = { false }).complete)
        val slow = SnapshotReader({ now += 100; now })
        assertFalse(read(Node("root", List(10) { Node() }), slow).complete)
    }

    @Test fun `elements that are gone count towards the limit too`() {
        var calls = 0
        val root = object : UiNode by Node() {
            override val childCount = 2_000
            override fun child(index: Int): UiNode? { calls++; return null }
        }
        assertFalse(SnapshotReader({ 0L }).read(root, INSTAGRAM, null, SCREEN).complete)
        assertTrue("$calls", calls < 600)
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
        )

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
        fun read(fresh: Boolean, keepGoing: () -> Boolean = { true }) =
            SnapshotReader({ now }).readWindow(fresh, ::top, INSTAGRAM, "1.0", SCREEN, keepGoing = keepGoing)!!
    }

    @Test fun `a fresh read that runs out of time goes on from what it has just copied`() {
        val page = SlowPage()
        val shot = page.read(fresh = true)
        assertTrue(shot.complete)
        assertEquals(51, shot.root.count())
        assertEquals(listOf(true, false), page.asked)
    }

    @Test fun `it goes on only once, and not after a read of the copy or when stopped`() {
        val slow = SlowPage()
        assertFalse(slow.read(fresh = false).complete)
        assertEquals(listOf(false), slow.asked)
        val stopped = SlowPage()
        assertFalse(stopped.read(fresh = true, keepGoing = { false }).complete)
        assertEquals(listOf(true), stopped.asked)
        val asked = mutableListOf<Boolean>()
        val endless = object : UiNode by Node("root") {
            override val childCount = 500
            override fun child(index: Int): UiNode { now += 10; return Node() }
        }
        val shot = SnapshotReader({ now }).readWindow(true, { asked += it; endless }, INSTAGRAM, "1.0", SCREEN)!!
        assertFalse(shot.complete)
        assertEquals(listOf(true, false), asked)
    }

    @Test fun `a page with too many elements isn't read twice`() {
        val asked = mutableListOf<Boolean>()
        val huge = Node("root", List(700) { Node() })
        assertFalse(SnapshotReader({ now }).readWindow(true, { asked += it; huge }, INSTAGRAM, "1.0", SCREEN)!!.complete)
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
