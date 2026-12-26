package app.dimmer.core.rules

import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.SectionDetector

/** Finds sections by comparing the screen with [rules]. Each section is reported at most once. */
class RuleDetector(private val rules: RuleSet) : SectionDetector {

    override fun detect(snapshot: ScreenSnapshot): List<Detection> {
        val app = SocialApp.fromPackage(snapshot.packageName)?.let { rules.apps[it] } ?: return emptyList()
        if (snapshot.window.isEmpty) return emptyList()
        val screen = Screen(snapshot)
        return app.sections.mapNotNull { entry ->
            entry.rules.firstOrNull { screen.matches(it, app.unless) }
                ?.let { Detection(entry.section, it.escape, it.region?.let(screen::region)) }
        }
    }
}

/** One element, with its place in the tree and the part of it that lies inside the window. */
private class Element(val node: ScreenNode, val parent: Element?, val index: Int, val position: Int, val area: Bounds) {
    /** Position of the last element within this one. Elements are numbered from the top of the tree down. */
    var last = position
}

private class Screen(private val snapshot: ScreenSnapshot) {
    private val window = snapshot.window

    /** Hidden elements are left out together with everything in them. */
    private val elements = buildList {
        val waiting = ArrayDeque<Pair<ScreenNode, Pair<Element?, Int>>>()
        waiting.addLast(snapshot.root to (null to 0))
        while (waiting.isNotEmpty()) {
            val (node, place) = waiting.removeLast()
            if (!node.visible) continue
            val element = Element(node, place.first, place.second, size, node.bounds.within(window))
            add(element)
            for (i in node.children.indices.reversed()) waiting.addLast(node.children[i] to (element to i))
        }
        asReversed().forEach { child -> child.parent?.let { it.last = maxOf(it.last, child.last) } }
    }

    fun matches(rule: Rule, unlessForApp: List<NodeMatch>): Boolean {
        if (rule.windowClasses.isNotEmpty() && snapshot.windowClass !in rule.windowClasses) return false
        val unless = unlessForApp + rule.unless
        // In a cut-off tree a missing element proves nothing.
        if (unless.isNotEmpty() && !snapshot.complete) return false
        return rule.all.all { find(it).any() } && unless.none { find(it).any() }
    }

    fun region(rule: RegionRule): Bounds? {
        val area = find(rule.of).map { it.area }.maxByOrNull { it.width.toLong() * it.height } ?: return null
        var top = area.top
        var bottom = area.bottom
        for (match in rule.below) top = maxOf(top, find(match).maxOfOrNull { it.area.bottom } ?: return null)
        for (match in rule.above) bottom = minOf(bottom, find(match).minOfOrNull { it.area.top } ?: return null)
        for (match in rule.belowIfShown) {
            top = maxOf(top, find(match).maxOfOrNull { it.area.bottom } ?: if (snapshot.complete) continue else return null)
        }
        for (match in rule.aboveIfShown) {
            bottom = minOf(bottom, find(match).minOfOrNull { it.area.top } ?: if (snapshot.complete) continue else return null)
        }
        return area.copy(top = top, bottom = bottom).takeUnless { it.isEmpty }
    }

    private fun find(match: NodeMatch): Sequence<Element> =
        elements.asSequence().filter { !it.area.isEmpty && it.fits(match) }

    private fun Element.fits(match: NodeMatch): Boolean =
        (match.ids.isEmpty() || node.viewId in match.ids) &&
            (match.idContains == null || node.viewId?.contains(match.idContains) == true) &&
            (match.className == null || node.className == match.className) &&
            (match.labelPrefixes.isEmpty() || match.labelPrefixes.any { node.label?.startsWith(it) == true }) &&
            (match.selected == null || node.selected == match.selected) &&
            (match.scrollable == null || node.scrollable == match.scrollable) &&
            (match.index == null || index == match.index) &&
            (match.minChildren == null || node.children.size >= match.minChildren) &&
            (match.minWidth == null || area.width >= match.minWidth * window.width) &&
            (match.maxWidth == null || area.width <= match.maxWidth * window.width) &&
            (match.minHeight == null || area.height >= match.minHeight * window.height) &&
            (match.maxHeight == null || area.height <= match.maxHeight * window.height) &&
            (match.maxLeft == null || area.left - window.left <= match.maxLeft * window.width) &&
            (match.minTop == null || area.top - window.top >= match.minTop * window.height) &&
            (match.maxBottom == null || area.bottom - window.top <= match.maxBottom * window.height) &&
            (match.any.isEmpty() || match.any.any { fits(it) }) &&
            (match.parent == null || parent?.fits(match.parent) == true) &&
            (match.inside == null || generateSequence(parent) { it.parent }.any { it.fits(match.inside) }) &&
            match.has.all { inner -> (position + 1..last).any { elements[it].let { e -> !e.area.isEmpty && e.fits(inner) } } } &&
            (match.over == null || find(match.over).any { it !== this && area.within(it.area) == area })
}

private fun Bounds.within(other: Bounds) = Bounds(
    maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom),
)
