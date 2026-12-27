package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Mark
import app.dimmer.core.screen.TapTarget
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TapSearchTest {
    private val place = Bounds(540, 100, 1080, 200)

    private open class Node(
        override val resourceName: String? = null,
        override val bounds: Bounds = Bounds(0, 0, 10, 10),
        private val children: List<Node?> = emptyList(),
        override val clickable: Boolean = true,
        override val visible: Boolean = true,
        override val className: String? = "android.widget.TextView",
    ) : UiNode {
        override val label: String? = null
        override val editable = false
        override var selected = false
        var gone = false
        override fun refresh() = !gone
        override val scrollable = false
        override val childCount get() = children.size
        override fun child(index: Int): Node? = children[index]
    }

    private var now = 0L
    private val target = TapTarget("following_tab", "android.widget.TextView", place)
    private fun tab(clickable: Boolean = true, visible: Boolean = true, name: String? = "$INSTAGRAM:id/following_tab", bounds: Bounds = place, className: String? = "android.widget.TextView") =
        Node(name, bounds, clickable = clickable, visible = visible, className = className)
    private fun find(top: Node, target: TapTarget = this.target) = TapSearch { now }.find(top, target).node
    private fun page(vararg nodes: Node?, visible: Boolean = true) = Node("root", SCREEN, listOf(Node(), Node(children = nodes.toList())), visible = visible)

    @Test fun `the same element is found, however deep and next to missing ones`() {
        val tab = tab()
        assertSame(tab, find(page(null, Node(), tab)))
        assertSame(tab, find(tab))
    }

    @Test fun `one without a name is found by its class and place`() {
        val tab = tab(name = null)
        assertSame(tab, find(page(tab(), tab), target.copy(viewId = null)))
        assertNull(find(page(tab()), target.copy(viewId = null)))
    }

    @Test fun `anything that differs is left alone`() {
        val others = mapOf(
            "moved" to tab(bounds = place.copy(top = 101)),
            "another name" to tab(name = "$INSTAGRAM:id/for_you_tab"),
            "another class" to tab(className = "android.widget.Button"),
            "takes no press" to tab(clickable = false),
            "invisible" to tab(visible = false),
        )
        for ((what, other) in others) assertNull(what, find(page(other)))
        assertNull(find(page()))
    }

    @Test fun `only the elements that tell a page say whether it has gone`() {
        val before = Node(bounds = SCREEN)
        val player = Node("player", SCREEN)
        val button = Node("favorite", place)
        fun Node.mark() = Mark(resourceName, className, bounds)
        val marks = listOf(player.mark(), button.mark())
        val hasGone = TapSearch { now }.watch(listOf(before, player, button), marks, SCREEN)!!
        before.gone = true
        assertFalse("What lay under it went", hasGone())
        button.gone = true
        assertTrue("Another page in the same frame", hasGone())
        assertFalse("The button wasn't read", TapSearch { now }.watch(listOf(player), marks, SCREEN)!!())
        player.gone = true
        assertTrue(TapSearch { now }.watch(listOf(player), marks, SCREEN)!!())
        assertNull("The page wasn't read", TapSearch { now }.watch(listOf(before, button), marks, SCREEN))
    }

    @Test fun `a press has worked when the tab opens or a landmark goes`() {
        val large = Bounds(0, 100, 1080, 2200)
        fun worked(tab: Node, landmark: Node = Node("pager", large), after: () -> Unit): Boolean =
            TapSearch { now }.leaving(tab, listOf(landmark), SCREEN).also { assertFalse("Too early", it()); after() }()
        val tab = tab()
        assertFalse(worked(tab) {})
        assertTrue(worked(tab) { tab.selected = true })
        assertFalse("It was the open one already", worked(tab) {})
        val icon = Node()
        assertTrue("In its icon", worked(Node(children = listOf(icon))) { icon.selected = true })
        val page = Node("pager", large)
        assertTrue(worked(tab(), page) { page.gone = true })
        assertFalse("It was gone before", worked(tab(), page) {})
    }

    @Test fun `a landmark counts when it is large and visible, also after the button`() {
        val video = Bounds(0, 100, 1080, 2200)
        fun pager(bounds: Bounds = video, visible: Boolean = true) = Node("$INSTAGRAM:id/pager", bounds, visible = visible)
        fun has(vararg nodes: Node) = TapSearch { now }.find(page(*nodes), target, setOf("pager"), SCREEN).also { assertSame(nodes[0], it.node) }.hasLandmarks
        assertTrue(has(tab(), pager()))
        assertTrue(has(tab(), Node(children = listOf(pager()))))
        assertFalse(has(tab()))
        assertFalse(has(tab(), pager(visible = false)))
        assertFalse("Swiped out of sight", has(tab(), pager(Bounds(1080, 100, 2160, 2200))))
        assertFalse(has(tab(), pager(Bounds(0, 100, 500, 600))))
    }

    @Test fun `what the last read kept is used only when the app says that it is all still there`() {
        class Kept(name: String, bounds: Bounds, val now: Bounds? = bounds) : Node("$INSTAGRAM:id/$name", bounds) {
            var asked = false
            override val bounds get() = if (asked) now ?: super.bounds else super.bounds
            override fun refresh() = now != null.also { asked = true }
        }
        fun find(vararg kept: Node) = TapSearch { 0L }.findKept(kept.toList(), target, setOf("pager"), SCREEN)
        fun tab() = Kept("following_tab", place)
        val tab = tab()
        assertSame(tab, find(Kept("pager", SCREEN), tab))
        assertNull("Gone", find(Kept("pager", SCREEN), Kept("following_tab", place, null)))
        assertNull("Moved", find(Kept("pager", SCREEN), Kept("following_tab", place, place.copy(top = 101))))
        assertNull("The page is gone", find(Kept("pager", SCREEN, null), tab()))
        assertNull("The page was swiped away", find(Kept("pager", SCREEN, Bounds(1080, 0, 2160, 2400)), tab()))
        assertNull("The page wasn't kept", find(tab()))
    }

    @Test fun `the list to scroll is the innermost one that fills the area, never a row of pages`() {
        val area = Bounds(0, 200, 1080, 2300)
        class Scrolls(bounds: Bounds, name: String, visible: Boolean = true, vararg inside: Node) :
            Node(bounds = bounds, children = inside.toList(), className = name, visible = visible) { override val scrollable = true }
        val list = Scrolls(area, "androidx.recyclerview.widget.RecyclerView", true, Scrolls(Bounds(0, 500, 1080, 900), "android.widget.HorizontalScrollView"))
        fun find(vararg nodes: Node) = TapSearch { 0L }.findList(page(*nodes), area)
        assertSame(list, find(Scrolls(area, "androidx.viewpager.widget.ViewPager", true, list)))
        assertNull(find(Scrolls(area, "androidx.viewpager.widget.ViewPager")))
        assertNull(find(Scrolls(area, "androidx.recyclerview.widget.RecyclerView", false)))
        assertNull(find(Scrolls(Bounds(0, 200, 1080, 600), "androidx.recyclerview.widget.RecyclerView")))
        assertNull(find())
    }

    @Test fun `one that has become another control isn't the same any more`() {
        class Reused(val newName: String, val newPlace: Bounds = place, val answers: Boolean = true) : Node("$INSTAGRAM:id/following_tab", place) {
            var asked = false
            override val resourceName get() = if (asked) "$INSTAGRAM:id/$newName" else super.resourceName
            override val bounds get() = if (asked) newPlace else super.bounds
            override fun refresh() = answers.also { asked = true }
        }
        fun isStill(node: Node) = TapSearch { 0L }.isStill(node, target)
        assertTrue(isStill(Reused("following_tab")))
        assertFalse(isStill(Reused("send_button")))
        assertFalse(isStill(Reused("following_tab", place.copy(top = 101))))
        assertFalse(isStill(Reused("following_tab", answers = false)))
    }

    @Test fun `what is inside something invisible can't be pressed`() {
        assertNull(find(page(tab(), visible = false)))
    }

    @Test fun `a slow app or an endless page ends the search`() {
        var asked = 0
        val slow = object : Node("root", SCREEN) {
            override val childCount get() = 500
            override fun child(index: Int): Node { asked++; now += 100; return Node() }
        }
        assertNull(find(slow))
        assertTrue("$now ms", now <= 5_100)
        val endless = object : Node("root", SCREEN) {
            override val childCount = 100_000
            override fun child(index: Int): Node { asked++; return Node() }
        }
        asked = 0
        assertNull(find(endless))
        assertTrue("$asked", asked <= 3_001)
    }
}
