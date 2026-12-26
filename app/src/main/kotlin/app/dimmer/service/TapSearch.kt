package app.dimmer.service

import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.TapTarget
import app.dimmer.core.screen.within

/** The names of the large elements on a page. When one is gone, another page has opened. */
internal fun ScreenSnapshot.landmarks(): Set<String> = buildSet {
    val waiting = ArrayDeque(listOf(root))
    while (waiting.isNotEmpty()) {
        val node = waiting.removeLast()
        if (!node.visible) continue
        if (node.bounds.fillsMostOf(window)) node.viewId?.let(::add)
        waiting += node.children
    }
}

internal fun Bounds.fillsMostOf(window: Bounds) = window.shareIn(within(window)) > 0.5

/** Finds an element again that a rule found in a copy of the screen. */
internal class TapSearch(private val now: () -> Long) {

    /** [node] is null when nothing that can be pressed is exactly like the target, in the same place. */
    class Result<N>(val node: N?, val hasLandmarks: Boolean)

    fun <N : UiNode> find(top: N, target: TapTarget, landmarks: Set<String> = emptySet(), window: Bounds = top.bounds): Result<N> {
        var found: N? = null
        val missing = landmarks.toMutableSet()
        fun result() = Result(found, missing.isEmpty())
        val stopAt = now() + MOST_MILLIS
        var level = listOf<UiNode>(top)
        var asked = 0
        while (level.isNotEmpty()) {
            val next = mutableListOf<UiNode>()
            for (node in level) {
                if (++asked > MOST_NODES || now() >= stopAt) return result()
                if (!node.visible) continue
                if (missing.isNotEmpty() && node.bounds.fillsMostOf(window)) missing -= node.resourceName?.substringAfter(":id/").orEmpty()
                @Suppress("UNCHECKED_CAST") // A node's children are of its own kind.
                if (found == null && node.isLike(target) && target.label.let { it == null || node.says(it) }) found = node as N
                if (found != null && missing.isEmpty()) return result()
                for (index in 0 until node.childCount) {
                    if (next.size >= MOST_NODES || now() >= stopAt) return result()
                    node.child(index)?.let(next::add)
                }
            }
            level = next
        }
        return result()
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
