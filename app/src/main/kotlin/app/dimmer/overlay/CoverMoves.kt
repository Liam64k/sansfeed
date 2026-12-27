package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section
import app.dimmer.core.screen.BehindBar
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import kotlin.math.roundToInt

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

/** The outline of a floating bar around its [buttons], as Instagram draws it: 8 dp more at the sides, 4 above and below. */
internal fun pillAround(buttons: Bounds, density: Float): Bounds {
    val side = (PILL_SIDE_DP * density).roundToInt()
    val end = (PILL_END_DP * density).roundToInt()
    return Bounds(buttons.left - side, buttons.top - end, buttons.right + side, buttons.bottom + end)
}

/** What stays free in a cover at [cover]: each button where they stand apart, as in Pinterest, else the bar they lie on. */
internal fun holesFor(behind: BehindBar, cover: Bounds, density: Float): List<Hole> =
    if (behind.apart.isNotEmpty()) behind.apart.map { Hole(it.from(cover), it.height * APART_RADIUS, shadow = false) }
    else listOf(pillAround(behind.buttons, density).from(cover).let { Hole(it, it.height / 2f, shadow = true) })

/** Pinterest's buttons are 157 pixels high with corners of about 47. */
private const val APART_RADIUS = 0.3f
private const val PILL_SIDE_DP = 8
private const val PILL_END_DP = 4

/** The parts of [tiles] inside [cover], counted from its corner. */
internal fun tilesOn(cover: Bounds, tiles: List<Bounds>): List<Bounds> = tiles.map { it.within(cover) }.filterNot { it.isEmpty }
    .map { it.from(cover) }

/** The same area, counted from the corner of [cover]. */
internal fun Bounds.from(cover: Bounds) = Bounds(left - cover.left, top - cover.top, right - cover.left, bottom - cover.top)

private fun Bounds.shared(other: Bounds): Long = within(other).let { it.width.toLong() * it.height }

/** The smallest area around both. */
internal fun Bounds.around(other: Bounds) =
    Bounds(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
