package app.dimmer.core.rules

import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.Mark
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot
import app.dimmer.core.screen.SectionDetector
import app.dimmer.core.screen.TapStep
import app.dimmer.core.screen.TapTarget
import app.dimmer.core.screen.within
import kotlin.math.abs
import kotlin.math.roundToInt

/** Finds sections by comparing the screen with [rules]. Each section is reported at most once. */
class RuleDetector(private val rules: RuleSet) : SectionDetector {

    override fun detect(snapshot: ScreenSnapshot): List<Detection> {
        val app = SocialApp.fromPackage(snapshot.packageName)?.let { rules.apps[it] } ?: return emptyList()
        if (snapshot.window.isEmpty) return emptyList()
        val screen = Screen(snapshot)
        val found = app.sections.mapNotNull { entry ->
            // Those are pages to leave alone, but a hidden button stays hidden there as well.
            val unless = if (entry.section.kind == SectionKind.BUTTON) emptyList() else app.unless
            entry.rules.firstOrNull { screen.matches(it, unless) }
                ?.let { rule ->
                    val whole = when {
                        rule.region != null -> screen.region(rule.region, button = entry.section.kind == SectionKind.BUTTON)
                        // Pages that fill the screen. When Back is no way out, all of it is covered.
                        rule.escape == Escape.GO_BACK -> snapshot.window
                        else -> null
                    }
                    val spares = rule.region?.spares
                    val region = if (spares == null || whole == null) whole else screen.under(spares.row, whole)
                    // Much larger than a button, so whatever it is, hiding it would hide something else.
                    if (entry.section.kind == SectionKind.BUTTON && (region == null || !screen.isSmall(region))) return@let null
                    val tap = rule.tap?.let { screen.tapTarget(it, anySize = rule.tapStep == TapStep.IN_MENU) }?.copy(step = rule.tapStep)
                    val barsHidden = rule.escape == Escape.COVER && region != null && rule.region?.let(screen::barsHidden) == true
                    val behindBar = region?.let { covered -> rule.region?.let { screen.behindBar(it, covered) } }
                    val grid = region?.copy(bottom = behindBar?.area?.bottom ?: region.bottom)
                    Detection(entry.section, rule.escape, region, tap, barsHidden, fromChat = rule.escape == Escape.GO_BACK && entry.fromChat.any(screen::shows),
                        tiles = rule.region?.tiles?.let { match -> grid?.let { screen.tiles(match, it) } }.orEmpty(),
                        spares = spares?.section, whole = whole.takeIf { spares != null }, behindBar = behindBar,
                        around = region?.let { screen.floatingIn(it, rule.region?.around.orEmpty()) },
                        rowMargin = spares?.let { screen.marginOf(it.row) } ?: 0,
                        marks = if (rule.escape == Escape.GO_BACK) screen.marks(rule) else emptyList())
                }
        }
        val home = app.home?.takeIf { found.any { it.escape == Escape.GO_BACK } }?.let { screen.homeButton(it, app.homeWhenSelected) } ?: return found
        // Some accounts have another button in its place.
        if (found.any { it.section.kind == SectionKind.BUTTON && it.region?.meets(home.bounds) == true }) return found
        // With something missing the marks of a chat may be what is missing, and Home would leave the chat. Back is right in both.
        val unsure = if (snapshot.hasGaps || !snapshot.complete) app.sections.filter { it.fromChat.isNotEmpty() }.map { it.section } else emptyList()
        return found.map {
            // A region leaves the bar of the app free, so a button within it lies under the page.
            if (it.escape == Escape.GO_BACK && !it.fromChat && it.section !in unsure && it.region?.meets(home.bounds) != true) it.copy(tap = home) else it
        }
    }

    private fun Bounds.meets(other: Bounds) = !within(other).isEmpty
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
        if (rule.needsWhole && snapshot.hasGaps) return false
        val unless = unlessForApp + rule.unless
        // In a cut-off tree a missing element proves nothing.
        if (unless.isNotEmpty() && !snapshot.complete) return false
        return rule.all.all { find(it).any() } && unless.none { find(it).any() }
    }

    fun shows(match: NodeMatch): Boolean = find(match).any()

    /** The largest element that [rule] asks for, and the buttons that it has to have. For a rule that only names the screen, what fills it. */
    fun marks(rule: Rule): List<Mark> {
        val (match, page) = rule.all.mapNotNull { match -> largest(match)?.let { match to it } }
            .maxByOrNull { (_, found) -> found.size }
            ?: return listOfNotNull(elements.drop(1).firstOrNull { it.area.within(window) == window }?.mark())
        val buttons = match.has.filter { it.clickable == true }.mapNotNull { button -> find(button).firstOrNull { it.position in page.position..page.last } }
        return (listOf(page) + buttons).map { it.mark() }
    }

    private fun Element.mark() = Mark(node.viewId, node.className, node.bounds)

    private val Element.size get() = area.width.toLong() * area.height
    private fun largest(match: NodeMatch): Element? = find(match).maxByOrNull { it.size }

    private fun page(rule: RegionRule): Element? = largest(rule.of)

    fun region(rule: RegionRule, button: Boolean): Bounds? {
        val largest = page(rule) ?: return null
        val area = if (button) pressable(largest) else largest.area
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

    /**
     * What is left of [area] below the row, or null if that is nothing. All of it when the row isn't there. The row keeps its size in a
     * low window, so its height is measured by the longer side.
     */
    fun under(row: NodeMatch, area: Bounds): Bounds? {
        val shown = find(row, maxOf(window.width, window.height)).maxOfOrNull { it.area.bottom }
        val top = shown ?: if (snapshot.hasGaps || !snapshot.complete) firstItem(area, row.index) ?: return null else area.top
        return area.copy(top = maxOf(area.top, top)).takeUnless { it.isEmpty }
    }

    /** The empty space under everything in [row]. None when something in it may be missing. */
    fun marginOf(row: NodeMatch): Int {
        if (snapshot.hasGaps || !snapshot.complete) return 0
        val shown = find(row, maxOf(window.width, window.height)).maxByOrNull { it.area.bottom } ?: return 0
        fun ScreenNode.lowest(): Int = when {
            !visible || bounds.isEmpty -> 0
            children.isEmpty() -> bounds.bottom
            else -> children.maxOf { it.lowest() }
        }
        val content = shown.node.children.maxOfOrNull { it.lowest() } ?: 0
        return if (content == 0) 0 else (shown.area.bottom - content).coerceIn(0, shown.area.height / 10)
    }

    /**
     * Where the first item starts that was read in the list filling [area]. An empty place above it can be a row that couldn't be read.
     * A row with a [place] in the list has other items above it, which aren't what lies below the row either. A list at its top begins
     * with an item without a height there, and one that was scrolled doesn't. When that one is missing, the second tells it by where it starts.
     */
    private fun firstItem(area: Bounds, place: Int?): Int? {
        val list = elements.firstOrNull { it.node.scrollable && it.area.within(area).run { width * 10 >= area.width * 8 && height * 2 >= area.height } }
        val items = elements.filter { it.parent === list && list != null && !it.area.isEmpty }
        val scrolled = items.any { it.index == 0 || it.index == 1 && it.area.top > area.top + window.height / 100 }
        val from = if (place == null || scrolled) 0 else place + 1
        // An item without anything in it may be the row, with its contents missing.
        return items.filter { it.index >= from && it.last > it.position && it.area.bottom > area.top }.minOfOrNull { it.area.top }
    }

    /** What shows of the page below [covered], around the buttons of a bar that stands off both sides of it. With a button missing at one
     * side the two distances differ, and it would be painted over. */
    fun behindBar(rule: RegionRule, covered: Bounds): BehindBar? {
        val boxes = rule.floats?.let { find(it).map { found -> found.area }.distinct().toList() }.orEmpty()
        // A badge may be a box of its own inside its button.
        val buttons = boxes.filter { box -> boxes.none { it != box && box.within(it) == box } }.sortedBy { it.left }
        val area = page(rule)?.area?.copy(top = covered.bottom)
        if (buttons.isEmpty() || area == null || area.isEmpty) return null
        val all = Bounds(buttons.minOf { it.left }, buttons.minOf { it.top }, buttons.maxOf { it.right }, buttons.maxOf { it.bottom })
        val left = all.left - area.left
        val right = area.right - all.right
        val apart = buttons.size > 1 && buttons.zipWithNext().all { (one, next) -> next.left - one.right > one.width * SMALLEST_GAP }
        return BehindBar(area, all, if (apart) buttons else emptyList()).takeIf { left > 0 && right > 0 && abs(left - right) < all.width / buttons.size / 2 && all.within(area) == all }
    }

    /** The pictures of a grid inside [area]. Where some aren't loaded yet, the grid goes on in the same columns down to the end of the area. */
    fun tiles(match: NodeMatch, area: Bounds): List<Bounds> {
        val shown = find(match).map { it.area }.toList()
        val width = shown.minOfOrNull { it.width } ?: return emptyList()
        val columns = (area.width.toFloat() / width).roundToInt()
        if (columns < 2) return shown.map { it.within(area) }.filterNot { it.isEmpty }
        val gap = (area.width - columns * width) / (columns - 1)
        val height = shown.filter { it.width < width + width / 2 }.maxOf { it.height }
        // Pictures that don't fit beside each other are no columns to go on with.
        if (gap < -columns || height + gap <= 0) return shown.map { it.within(area) }.filterNot { it.isEmpty }
        val more = (0 until columns).asSequence().flatMap { column ->
            val left = area.left + column * (area.width - width) / (columns - 1)
            val above = shown.filter { it.left < left + width / 2 && it.right > left + width / 2 }
            val top = above.maxOfOrNull { it.bottom + gap } ?: shown.minOf { it.top }
            generateSequence(top) { it + height + gap }.takeWhile { it < area.bottom }.map { Bounds(left, it, left + width, it + height) }
        }.take(MOST_TILES)
        return (shown + more).map { it.within(area) }.filterNot { it.isEmpty }
    }

    /** The part of [region] that all elements matching [matches] take up together, or null. */
    fun floatingIn(region: Bounds, matches: List<NodeMatch>): Bounds? = matches.flatMap { find(it) }.map { it.area }
        .reduceOrNull { a, b -> Bounds(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
        ?.within(region)?.takeUnless { it.isEmpty }

    /** The rule names bars to keep free, and none of them is there. */
    fun barsHidden(rule: RegionRule): Boolean {
        val bars = rule.wayOut.ifEmpty { rule.below + rule.above + rule.belowIfShown + rule.aboveIfShown }
        return bars.isNotEmpty() && bars.none { find(it).any() }
    }

    /** All of the button that [found] is, or is the name or icon of. Never the whole bar, which can take presses as well. */
    private fun pressable(found: Element): Bounds =
        generateSequence(found) { it.parent }.firstOrNull { it.node.clickable }?.area
            ?.takeIf { isSmall(it) && it.width <= WIDEST_BUTTON * window.width } ?: found.area

    fun isSmall(area: Bounds): Boolean =
        area.width.toLong() * area.height <= LARGEST_BUTTON * window.width * window.height

    private fun labelIn(element: Element): String? = (element.position..element.last).firstNotNullOfOrNull { elements[it].node.label }

    /** The first element that matches, or the nearest one around it that can be pressed. Never a whole page,
     * but a menu can be a window hardly larger than its rows. */
    fun tapTarget(match: NodeMatch, anySize: Boolean): TapTarget? = find(match).firstNotNullOfOrNull { found ->
        generateSequence(found) { it.parent }.firstOrNull { it.node.clickable }?.takeIf { anySize || isSmall(it.area) }
            ?.let { TapTarget(it.node.viewId, it.node.className, it.node.bounds, label = labelIn(found)) }
            // Without a name, anything else in its place would do as well.
            ?.takeIf { it.viewId != null || it.label != null }
    }

    /** Null when Home is open already, as pressing it then leaves nothing, unless [whenSelected]. The app marks the button or something in it. */
    fun homeButton(match: NodeMatch, whenSelected: Boolean): TapTarget? =
        if (!whenSelected && find(match).any { found -> (found.position..found.last).any { elements[it].node.selected } }) null
        else tapTarget(match, anySize = false)

    /** Shares of the height are of [height]. */
    private fun find(match: NodeMatch, height: Int = window.height): Sequence<Element> =
        elements.asSequence().filter { !it.area.isEmpty && it.fits(match, height) }

    private fun Element.fits(match: NodeMatch, height: Int): Boolean =
        (match.ids.isEmpty() || node.viewId in match.ids) &&
            (match.idContains == null || node.viewId?.contains(match.idContains) == true) &&
            (match.className == null || node.className == match.className) &&
            (match.classNames.isEmpty() || node.className in match.classNames) &&
            (match.labels.isEmpty() || node.label in match.labels) &&
            (match.labelPrefixes.isEmpty() || match.labelPrefixes.any { node.label?.startsWith(it) == true }) &&
            (match.selected == null || node.selected == match.selected) &&
            (match.scrollable == null || node.scrollable == match.scrollable) &&
            (match.clickable == null || node.clickable == match.clickable) &&
            (match.index == null || index == match.index) &&
            (match.minIndex == null || index >= match.minIndex) &&
            (match.last == null || (index == (parent?.node?.children?.size ?: 1) - 1) == match.last) &&
            (match.minChildren == null || node.children.size >= match.minChildren) &&
            (match.maxChildren == null || node.children.size <= match.maxChildren) &&
            (match.minWidth == null || area.width >= match.minWidth * window.width) &&
            (match.maxWidth == null || area.width <= match.maxWidth * window.width) &&
            (match.minHeight == null || area.height >= match.minHeight * height) &&
            (match.maxHeight == null || area.height <= match.maxHeight * height) &&
            (match.maxLeft == null || area.left - window.left <= match.maxLeft * window.width) &&
            (match.minRight == null || area.right - window.left >= match.minRight * window.width) &&
            (match.minTop == null || area.top - window.top >= match.minTop * height) &&
            (match.maxBottom == null || area.bottom - window.top <= match.maxBottom * height) &&
            (match.any.isEmpty() || match.any.any { fits(it, height) }) &&
            (match.parent == null || parent?.fits(match.parent, height) == true) &&
            (match.inside == null || generateSequence(parent) { it.parent }.any { it.fits(match.inside, height) }) &&
            (match.outside == null || generateSequence(parent) { it.parent }.none { it.fits(match.outside, height) }) &&
            match.has.all { inner -> (position + 1..last).any { elements[it].let { e -> !e.area.isEmpty && e.fits(inner, height) } } } &&
            (match.over == null || find(match.over, height).any { it !== this && area.within(it.area) == area }) &&
            (match.after == null || find(match.after, height).any { it.last < position })

    private companion object {
        /** Far more than fit on a screen. */
        const val MOST_TILES = 200
        /** Share of the window. */
        const val LARGEST_BUTTON = 0.1
        /** Share of the window's width. */
        const val WIDEST_BUTTON = 0.35
        /** Share of a button's width. The page shows between buttons that stand further apart. */
        const val SMALLEST_GAP = 0.05
    }
}
