package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.ScreenNode
import app.dimmer.core.screen.ScreenSnapshot

/**
 * Gives each page of one app a number, and the same one when it is open again. A page is known by its open tab, the sections on it
 * and its large elements. Some of those come and go while it is open, such as a player, and that is still the same page.
 */
internal class PageNumbers {
    private class Page(val fixed: Set<String>, var parts: Set<String>, val number: Int)

    private val pages = mutableListOf<Page>()
    private var current: Page? = null

    /** 0 when that isn't known: the page wasn't read whole and doesn't look like the one before. */
    fun of(snapshot: ScreenSnapshot, sections: Collection<Section>, isWhole: Boolean): Int {
        val tabs = mutableSetOf<String>()
        val parts = mutableSetOf<String>()
        snapshot.collect(tabs, parts)
        val fixed = tabs + sections.filter { it.kind != SectionKind.BUTTON }.map { it.name }
        val before = current
        if (!isWhole) {
            current = before?.takeIf { it.fixed.containsAll(fixed) && it.parts.containsAll(parts) }
            return current?.number ?: 0
        }
        fun fits(page: Page) = page.fixed == fixed && (page.parts.containsAll(parts) || parts.containsAll(page.parts))
        val page = pages.firstOrNull { it.fixed == fixed && it.parts == parts }
            ?: before?.takeIf(::fits)
            // Without a tab, a few frames that are there while a page loads would fit any other page.
            ?: pages.firstOrNull { tabs.isNotEmpty() && fits(it) }
            ?: Page(fixed, parts, (31 * fixed.hashCode() + parts.hashCode()).takeIf { it != 0 } ?: 1).also {
                if (pages.size >= MOST_PAGES) pages.clear()
                pages += it
            }
        if (parts.size > page.parts.size) page.parts = parts
        current = page
        return page.number
    }

    /** What scrolls through a list doesn't count. */
    private fun ScreenSnapshot.collect(tabs: MutableSet<String>, parts: MutableSet<String>) {
        fun add(node: ScreenNode) {
            if (!node.visible) return
            if (node.selected && node.bounds.isInBar(window)) tabs += "${node.viewId} at ${node.bounds.left}"
            if (node.viewId != null && node.bounds.fillsMostOf(window)) parts += node.viewId!!
            if (!node.scrollable || node.className.orEmpty().contains("Pager")) node.children.forEach(::add)
        }
        add(root)
    }

    /** Tabs are at the top or bottom. A like that was given is selected as well, in the middle of the page. */
    private fun Bounds.isInBar(window: Bounds): Boolean =
        (window.height / BAR_SHARE).let { bar -> bottom <= window.top + bar || top >= window.bottom - bar }

    private companion object {
        const val MOST_PAGES = 100
        const val BAR_SHARE = 5
    }
}
