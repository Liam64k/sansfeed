package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Mark
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapTarget
import app.dimmer.core.screen.within

/** The names of the large elements on a page. When one is gone, another page has opened. */
internal fun ScreenSnapshot.landmarks(): Set<String> = buildSet {
    val waiting = ArrayDeque(listOf(root))
    while (waiting.isNotEmpty()) {
        val node = waiting.removeLast()
        if (!node.visible) continue
        if (node.bounds.fillsMostOf(window)) node.viewId?.takeUnless { it in IN_EVERY_WINDOW }?.let(::add)
        waiting += node.children
    }
}

/** A number for the page: its large elements and the open tab. What scrolls through a list doesn't change it. Never 0. */
internal fun ScreenSnapshot.pageNumber(): Int {
    val parts = sortedSetOf<String>()
    fun add(node: ScreenNode) {
        if (!node.visible) return
        if (node.selected) parts += "${node.viewId} at ${node.bounds.left}"
        if (node.viewId != null && node.bounds.fillsMostOf(window)) parts += node.viewId!!
        if (!node.scrollable || node.className.orEmpty().contains("Pager")) node.children.forEach(::add)
    }
    add(root)
    return parts.hashCode().takeIf { it != 0 } ?: 1
}

/** The frames that Android itself puts around every page. */
private val IN_EVERY_WINDOW = setOf("content", "action_bar_root", "decor_content_parent")

internal fun Bounds.fillsMostOf(window: Bounds) = window.shareIn(within(window)) > 0.5

/** Finds an element again that a rule found in a copy of the screen. */
internal class TapSearch(private val now: () -> Long) {

    /** [node] is null when nothing that can be pressed is exactly like the target, in the same place. */
    class Result<N>(val node: N?, val hasLandmarks: Boolean)

    fun <N : UiNode> find(top: N, target: TapTarget, landmarks: Set<String> = emptySet(), window: Bounds = top.bounds): Result<N> {
        var found: N? = null
        val missing = landmarks.toMutableSet()
        walk(top) { node ->
            if (missing.isNotEmpty() && node.bounds.fillsMostOf(window)) missing -= node.resourceName?.substringAfter(":id/").orEmpty()
            if (found == null && node.isLike(target) && target.label.let { it == null || node.says(it) }) found = node
            found != null && missing.isEmpty()
        }
        return Result(found, missing.isEmpty())
    }

    /** The innermost list that fills most of [region]. What lies around it can be a row of pages, which would turn to another one. */
    fun <N : UiNode> findList(top: N, region: Bounds): N? {
        var found: N? = null
        walk(top) { node ->
            if (node.scrollable && region.shareIn(node.bounds) > 0.5) found = node
            false
        }
        return found?.takeUnless { it.className.orEmpty().contains("Pager") || it.className.orEmpty().contains("Horizontal") }
    }

    /** Level by level through what is visible, until [isDone] or it takes too long. */
    private fun <N : UiNode> walk(top: N, isDone: (N) -> Boolean) {
        val stopAt = now() + MOST_MILLIS
        var level = listOf(top)
        var asked = 0
        while (level.isNotEmpty()) {
            val next = mutableListOf<N>()
            for (node in level) {
                if (++asked > MOST_NODES || now() >= stopAt) return
                if (!node.visible) continue
                if (isDone(node)) return
                for (index in 0 until node.childCount) {
                    if (next.size >= MOST_NODES || now() >= stopAt) return
                    @Suppress("UNCHECKED_CAST") // A node's children are of its own kind.
                    node.child(index)?.let { next += it as N }
                }
            }
            level = next
        }
    }

    /**
     * The same among the elements that the last read [kept], which takes a few questions instead of hundreds.
     * Null when that isn't certain, and then only a search can tell.
     */
    fun <N : UiNode> findKept(kept: List<N>, target: TapTarget, landmarks: Set<String>, window: Bounds): N? {
        fun N.isStillThere(fits: (N) -> Boolean) = fits(this) && refresh() && visible && fits(this)
        val hasLandmarks = landmarks.all { name ->
            kept.any { node -> node.isStillThere { it.bounds.fillsMostOf(window) && it.resourceName?.substringAfter(":id/") == name } }
        }
        if (!hasLandmarks) return null
        return kept.firstOrNull { node -> node.isStillThere { it.isLike(target) && target.label.let { label -> label == null || it.says(label) } } }
    }

    /** It was found a moment ago. The app can have made another control of it since. */
    fun isStill(node: UiNode, target: TapTarget): Boolean =
        node.refresh() && node.visible && node.isLike(target) && target.label.let { it == null || node.says(it) }

    /**
     * Asks whether pressing [tab] has led away from the page with these [landmarks]: the tab has become the open one,
     * or a landmark is gone. That shows even if the user is back before the next read.
     */
    fun leaving(tab: UiNode, landmarks: List<UiNode>, window: Bounds): () -> Boolean {
        fun UiNode.isThere() = refresh() && visible && bounds.fillsMostOf(window)
        val wasOpen = isOpen(tab)
        val there = landmarks.filter { it.isThere() }
        return { !wasOpen && isOpen(tab) || there.any { !it.isThere() } }
    }

    /**
     * Asks whether the page with these [marks] has gone, the first of which fills it. Only those same elements are asked,
     * so a page that opens again is another one. What else was read may go while the page stays, such as the one before it.
     */
    fun watch(kept: List<UiNode>, marks: List<Mark>, window: Bounds): (() -> Boolean)? {
        val nodes = marks.map { mark -> kept.firstOrNull { it.bounds == mark.bounds && it.className == mark.className && it.resourceName?.substringAfter(":id/") == mark.viewId } }
        val page = nodes.firstOrNull()?.takeIf { it.bounds.fillsMostOf(window) } ?: return null
        return { nodes.filterNotNull().any { !(it.refresh() && it.visible && (it !== page || it.bounds.fillsMostOf(window))) } }
    }

    private fun isOpen(tab: UiNode): Boolean {
        var left = MOST_IN_BUTTON
        fun UiNode.hasSelected(): Boolean =
            --left >= 0 && refresh() && visible && (selected || (0 until childCount).any { child(it)?.hasSelected() == true })
        return tab.hasSelected()
    }

    private fun UiNode.isLike(target: TapTarget) = bounds == target.bounds && clickable && className == target.className &&
        resourceName?.substringAfter(":id/") == target.viewId

    private fun UiNode.says(label: String): Boolean {
        var left = MOST_IN_BUTTON
        fun UiNode.visit(): Boolean = --left >= 0 && (this.label?.cut() == label || (0 until childCount).any { child(it)?.visit() == true })
        return visit()
    }

    private companion object {
        const val MOST_IN_BUTTON = 30
        const val MOST_NODES = 3_000
        /** As long as reading the page may take. */
        const val MOST_MILLIS = 5_000L
    }
}
