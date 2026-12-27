package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within

/**
 * Which window to use for each of [wanted], as an index in [open], or null for a new one. The same section comes
 * first, and among its pieces the one that moves least. A window left over from another section is used again too:
 * a new one takes a moment to draw, and the app underneath would show in between.
 */
internal fun reuse(open: List<CoverArea>, wanted: List<CoverArea>): List<Int?> {
    val chosen = arrayOfNulls<Int>(wanted.size)
    val spare = open.indices.toMutableSet()
    val pairs = wanted.indices.flatMap { w -> open.indices.filter { open[it].section == wanted[w].section }.map { w to it } }
    for ((w, o) in pairs.sortedByDescending { (w, o) -> wanted[w].region.shared(open[o].region) }) {
        if (chosen[w] == null && spare.remove(o)) chosen[w] = o
    }
    for (w in wanted.indices) if (chosen[w] == null) chosen[w] = spare.firstOrNull()?.also { spare -= it }
    return chosen.toList()
}

/** Sections with several blank areas, now or before. Their windows change places with each other. */
internal fun inPieces(open: List<CoverArea>, wanted: List<CoverArea>): Set<Section> =
    listOf(open, wanted).flatMapTo(mutableSetOf()) { areas ->
        areas.filter { it.isBlank }.groupBy { it.section }.filterValues { it.size > 1 }.keys
    }

/** The parts of [tiles] inside [cover], counted from its corner. */
internal fun tilesOn(cover: Bounds, tiles: List<Bounds>): List<Bounds> = tiles.map { it.within(cover) }.filterNot { it.isEmpty }
    .map { Bounds(it.left - cover.left, it.top - cover.top, it.right - cover.left, it.bottom - cover.top) }

private fun Bounds.shared(other: Bounds): Long = within(other).let { it.width.toLong() * it.height }

/** The smallest area around both. */
internal fun Bounds.around(other: Bounds) =
    Bounds(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
