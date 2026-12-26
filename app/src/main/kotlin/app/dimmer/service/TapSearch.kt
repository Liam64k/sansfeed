package app.dimmer.service

import app.dimmer.core.screen.TapTarget

/** Finds an element again that a rule found in a copy of the screen. */
internal class TapSearch(private val now: () -> Long) {

    /** Null when nothing that can be pressed is exactly like [target], in the same place. */
    fun <N : UiNode> find(top: N, target: TapTarget): N? {
        val stopAt = now() + MOST_MILLIS
        var level = listOf<UiNode>(top)
        var asked = 0
        while (level.isNotEmpty()) {
            val next = mutableListOf<UiNode>()
            for (node in level) {
                if (++asked > MOST_NODES || now() >= stopAt) return null
                if (!node.visible) continue
                @Suppress("UNCHECKED_CAST") // A node's children are of its own kind.
                if (node.isLike(target) && target.label.let { it == null || node.says(it) }) return node as N
                for (index in 0 until node.childCount) {
                    if (next.size >= MOST_NODES || now() >= stopAt) return null
                    node.child(index)?.let(next::add)
                }
            }
            level = next
        }
        return null
    }

    private fun UiNode.isLike(target: TapTarget) = bounds == target.bounds && clickable && className == target.className &&
        resourceName?.substringAfter(":id/") == target.viewId

    private fun UiNode.says(label: String): Boolean {
        var left = MOST_IN_BUTTON
        fun UiNode.visit(): Boolean = --left >= 0 && (this.label == label || (0 until childCount).any { child(it)?.visit() == true })
        return visit()
    }

    private companion object {
        const val MOST_IN_BUTTON = 30
        const val MOST_NODES = 3_000
        const val MOST_MILLIS = 1_500L
    }
}
