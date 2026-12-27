package app.dimmer.overlay

import android.graphics.Color
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import kotlin.math.abs

/**
 * The colours of the bar beside a button, one for each row of pixels in it, so that a line, a gradient or the edge of
 * a floating bar goes on where the button was. Null when that isn't clear, such as when content shines through.
 *
 * Only looks close to both ends of the button: its icon is in the middle, and its neighbour's too.
 */
internal fun barBeside(button: Bounds, window: Bounds, covers: List<Bounds>, colourAt: (x: Int, y: Int) -> Int): List<Int>? {
    val rows = rowsBeside(button, window, covers, colourAt) ?: return null
    val edge = rows.size / 4
    // What is unclear at the very top or bottom is outside a floating bar.
    val middle = rows.subList(edge, rows.size - edge)
    if (middle.any { it == null || !it.looksLikeBackground() }) return null
    if (middle.zipWithNext().any { (a, b) -> !a!!.isLike(b!!) }) return null
    if (!hasIcons(button, window, covers, colourAt)) return null
    val top = rows.subList(0, edge).indexOfLast { it == null } + 1
    val bottom = rows.size - edge + rows.subList(rows.size - edge, rows.size).indexOfFirst { it == null }.let { if (it < 0) edge else it }
    return rows.mapIndexed { i, colour -> if (i in top until bottom) colour!! else Color.TRANSPARENT }
}

/** The clear colour of each row close to both ends of the button, or null where there is none. */
private fun rowsBeside(button: Bounds, window: Bounds, covers: List<Bounds>, colourAt: (x: Int, y: Int) -> Int): List<Int?>? {
    if (button.isEmpty || button.within(window) != button) return null
    val reach = button.width / REACH
    val columns = listOf(button.left - reach until button.left + reach, button.right - reach until button.right + reach)
        .flatMap { it step 2 }.filter { it in window.left until window.right }
    return (button.top until button.bottom).map { y ->
        val inTheWay = covers.filter { y in it.top until it.bottom }
        rowColour(columns.filter { x -> inTheWay.none { x in it.left until it.right } }.map { colourAt(it, y) })
    }
}

/**
 * The rows beside [button] while the app dims its bar behind a menu, or null if that isn't what is seen: every row must be the
 * [known] one, darker by the same share in every channel.
 */
internal fun dimmedBeside(
    button: Bounds, window: Bounds, covers: List<Bounds>, known: List<Int>, colourAt: (x: Int, y: Int) -> Int,
): List<Int>? {
    val rows = rowsBeside(button, window, covers, colourAt) ?: return null
    val seen = known.zip(rows).filter { (before, _) -> before != Color.TRANSPARENT }
    if (known.size != rows.size || seen.isEmpty() || seen.any { (_, now) -> now == null }) return null
    val light = seen.sumOf { (before, _) -> before.channels().sum() }
    if (light == 0) return null
    val share = seen.sumOf { (_, now) -> now!!.channels().sum() } / light.toFloat()
    val even = seen.all { (before, now) -> before.channels().zip(now!!.channels()).all { (a, b) -> abs(a * share - b) <= DIMMED_EVENLY } }
    if (share !in DIMMED_SHARE || !even || seen.all { (before, now) -> before.isLike(now!!) }) return null
    return known.zip(rows) { before, now -> if (before == Color.TRANSPARENT) before else now!! }
}

private fun rowColour(pixels: List<Int>): Int? {
    if (pixels.size < MIN_IN_ROW) return null
    val winner = pixels.groupingBy { it }.eachCount().maxBy { it.value }.key
    return winner.takeIf { pixels.count { it.isLike(winner) } >= pixels.size * CLEAR_IN_ROW }
}

/** Without a single icon around, the bar wasn't drawn yet, or Android blacked out a protected window. */
private fun hasIcons(button: Bounds, window: Bounds, covers: List<Bounds>, colourAt: (x: Int, y: Int) -> Int): Boolean {
    val around = button.copy(left = button.left - button.width, right = button.right + button.width).within(window)
    val pixels = sample(listOf(around), covers, colourAt = colourAt).single()
    val some = pixels.firstOrNull() ?: return false
    return pixels.any { !it.isLike(some) }
}

/**
 * Which part of the screen a picture shows: the window, or all of the screen when Android reports the window without
 * its edges. Null when it is neither, because then every colour would come from the wrong place.
 */
internal fun pictured(width: Int, height: Int, window: Bounds, screen: Bounds): Bounds? = listOf(window, screen).firstOrNull {
    !it.isEmpty && abs(width.toLong() * it.height - height.toLong() * it.width) <= SHAPE_TOLERANCE * maxOf(it.width, it.height)
}

private const val REACH = 8
private const val DIMMED_EVENLY = 4f
/** Darker than this, a white bar that turned black would pass for a dimmed one. */
private val DIMMED_SHARE = 0.2f..0.97f
private const val MIN_IN_ROW = 8
private const val CLEAR_IN_ROW = 0.7f
/** In pixels. A picture can be scaled and rounded. */
private const val SHAPE_TOLERANCE = 3L
