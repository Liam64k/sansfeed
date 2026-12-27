package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import kotlin.math.abs

/** What is open: an app, on a phone that is light or dark, and which of its pages, as in [CoveredApp.page]. */
internal data class Place(val app: SocialApp, val dark: Boolean, val page: Int = 0)

/**
 * The colours that were seen in each app, for as long as Dimmer runs. A bar can have another colour on each page: Snapchat's is
 * black under the camera and white under the chats. Until a page's own bar was seen, the button has the colour it had last: a hidden
 * button that shows up again on every new page looks worse than a wrong shade for a moment.
 */
internal class KnownColours {
    private val pages = mutableMapOf<Pair<SocialApp, Boolean>, Int>()
    private val bars = mutableMapOf<Pair<Place, Section>, List<Int>>()
    /** The newest of [bars] for each button, with page 0. */
    private val lastBars = mutableMapOf<Pair<Place, Section>, List<Int>>()
    /** Those of [bars] that two pictures in a row showed alike. */
    private val sure = mutableSetOf<Pair<Place, Section>>()
    /** Pages that a picture was asked for. */
    private val lookedAt = mutableSetOf<Place>()

    fun forget() {
        pages.clear()
        bars.clear()
        lastBars.clear()
        sure.clear()
        lookedAt.clear()
    }

    /** Whether nothing has to be learned about the bar on this page. */
    fun isSure(at: Place, buttons: Map<Section, Int>): Boolean =
        at.page != 0 && buttons.all { (button, height) -> at to button in sure && bars[at to button]?.size == height }

    fun isNew(at: Place): Boolean = at.page != 0 && at !in lookedAt

    fun looksAt(at: Place) {
        if (lookedAt.size >= MOST_BARS) lookedAt.clear()
        lookedAt += at
    }

    fun learnPage(at: Place, colour: Int) { pages[at.app to at.dark] = colour }

    /** [rows] as [barBeside] gives them. */
    fun learnBar(at: Place, button: Section, rows: List<Int>) {
        if (bars.size >= MOST_BARS) {
            bars.clear()
            sure.clear()
        }
        val before = bars.put(at to button, rows)
        if (before?.size == rows.size && before.zip(rows).all { (a, b) -> a.isLike(b) }) sure += at to button else sure -= at to button
        lastBars[at.copy(page = 0) to button] = rows
    }

    fun page(at: Place): Int = pages[at.app to at.dark] ?: usualBackground(at.app, isDark(at))

    /** As seen on this page, or else as seen last in this app and theme. Null when it never was for a button of this height. */
    fun bar(at: Place, button: Section, height: Int): List<Int>? =
        listOf(bars[at to button].takeIf { at.page != 0 }, lastBars[at.copy(page = 0) to button]).firstOrNull { it?.size == height }

    /** The app may be dark while the phone is light. */
    fun isDark(at: Place): Boolean {
        val seen = pages[at.app to at.dark] ?: bars.entries.firstOrNull { it.key.first == at }?.value?.let { it[it.size / 2] }
        return seen?.isDark() ?: at.dark
    }

    private companion object {
        const val MOST_BARS = 100
    }
}

/** The app's own shade, for when no picture can be taken, or the first one isn't there yet. */
internal fun usualBackground(app: SocialApp, dark: Boolean): Int = when (app) {
    // The video feed and the bar below it are black in light mode too.
    SocialApp.TIKTOK -> BLACK
    SocialApp.INSTAGRAM -> if (dark) 0xFF0C1014.toInt() else WHITE
    SocialApp.THREADS -> if (dark) 0xFF101010.toInt() else WHITE
    SocialApp.FACEBOOK -> if (dark) 0xFF252728.toInt() else WHITE
    SocialApp.YOUTUBE -> if (dark) 0xFF0F0F0F.toInt() else WHITE
    SocialApp.REDDIT -> if (dark) 0xFF0E1113.toInt() else WHITE
    SocialApp.SNAPCHAT -> if (dark) 0xFF121212.toInt() else WHITE
    SocialApp.X -> if (dark) 0xFF030303.toInt() else WHITE
    SocialApp.PINTEREST -> if (dark) BLACK else WHITE
}

/**
 * What a button gets before any picture came: the shade of the page, in the apps whose bar mostly has it. The rows at the very top
 * stay see-through, so that a line over the bar isn't broken. In the dark Instagram's bar is lighter than the page: #17191C
 * was measured in 456.1, whose bar [fills] the width. The shade of the floating one isn't known.
 */
internal fun firstBar(at: Place, page: Int, height: Int, fills: Boolean = false): List<Int>? {
    val shade = when (at.app) {
        SocialApp.INSTAGRAM -> if (!page.isDark()) page else INSTAGRAM_DARK_BAR.takeIf { fills }
        SocialApp.YOUTUBE, SocialApp.X, SocialApp.REDDIT, SocialApp.THREADS -> page
        else -> null
    }
    return shade?.let { List(height) { row -> if (row < height / LINE_SHARE) 0 else it } }
}

/** Instagram's five buttons share the whole width of a bar that doesn't float. On a floating one each is a ninth narrower. */
internal fun fillsWidth(button: Bounds, window: Bounds): Boolean = abs(button.width * INSTAGRAM_BUTTONS - window.width) <= window.width / 50

private const val INSTAGRAM_BUTTONS = 5
private const val INSTAGRAM_DARK_BAR = 0xFF17191C.toInt()

/** A strip of the app's top bar and one of its tab bar. The top one comes first: it more often has the shade of the page. */
internal fun barsOf(window: Bounds): List<Bounds> {
    val strip = window.height / STRIPS_IN_WINDOW
    return listOf(window.copy(bottom = window.top + strip), window.copy(top = window.bottom - strip))
}

/** Every few pixels of each of [areas], without what lies under [covers]. [colourAt] gets screen pixels. */
internal fun sample(areas: List<Bounds>, covers: List<Bounds>, step: Int = SAMPLE_STEP, colourAt: (x: Int, y: Int) -> Int): List<List<Int>> =
    areas.map { area ->
        val inTheWay = covers.filterNot { it.within(area).isEmpty }
        (area.top until area.bottom step step).flatMap { y ->
            (area.left until area.right step step)
                .filter { x -> inTheWay.none { x in it.left until it.right && y in it.top until it.bottom } }
                .map { x -> colourAt(x, y) }
        }
    }

/**
 * The background of a page, seen in its two [bars] as [barsOf] gives them, or null when it isn't certain: then the usual shade is better.
 *
 * Only the margins at both sides of a bar count. What fills most of it can be a search field, but no field or button reaches the
 * edge of the window. A tab bar often has a shade of its own, so the top bar comes first, and a colour that isn't one of the app's
 * usual [shades] must be in both.
 */
internal fun pageColour(bars: List<Bounds>, covers: List<Bounds>, shades: List<Int>, colourAt: (x: Int, y: Int) -> Int): Int? {
    val seen = bars.map { marginColour(it, covers, colourAt) }
    return seen.firstOrNull { colour -> colour != null && shades.any { it.isLike(colour) } }
        ?: seen.first()?.takeIf { top -> seen.size > 1 && seen.all { it != null && it.isLike(top) } }
}

private fun marginColour(bar: Bounds, covers: List<Bounds>, colourAt: (x: Int, y: Int) -> Int): Int? {
    val margin = bar.width / MARGINS_IN_WINDOW
    val sides = listOf(bar.copy(right = bar.left + margin), bar.copy(left = bar.right - margin))
    val (left, right) = sample(sides, covers, step = 2, colourAt).map { clearColour(it) }
    if (left == null || right == null || !left.isLike(right)) return null
    // With no icon or letter at all, nothing was drawn yet, or Android blacked out a protected window.
    return left.takeIf { sample(listOf(bar), covers, colourAt = colourAt).single().any { !it.isLike(left) } }
}

/** The colour that clearly wins, or null when it can't be an app's background. */
internal fun clearColour(pixels: List<Int>): Int? {
    if (pixels.size < MIN_SAMPLES) return null
    val counts = pixels.groupingBy { it }.eachCount()
    val winner = counts.maxBy { it.value }.key
    // A see-through bar gives slightly different shades of one colour.
    val share = counts.entries.sumOf { (colour, count) -> if (colour.isLike(winner)) count else 0 } / pixels.size.toFloat()
    return winner.takeIf { share >= CLEAR_SHARE && it.looksLikeBackground() }
}

internal fun Int.channels() = listOf(this shr 16 and 0xFF, this shr 8 and 0xFF, this and 0xFF)

internal fun Int.isLike(other: Int) =
    channels().zip(other.channels()).all { (a, b) -> abs(a - b) <= SAME_COLOUR }

internal fun Int.isDark() = channels().max() <= DARK_TO

/** Close to white or black. Photos, coloured buttons and pages dimmed behind a menu are not. */
internal fun Int.looksLikeBackground(): Boolean {
    val channels = channels()
    return this ushr 24 == 0xFF && (channels.min() >= LIGHT_FROM || isDark())
}

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()
/** YouTube's line is 3 pixels of 126. */
private const val LINE_SHARE = 32
private const val STRIPS_IN_WINDOW = 16
private const val SAMPLE_STEP = 4
/** 12 pixels on most phones. Pinterest's search field begins at 21. */
private const val MARGINS_IN_WINDOW = 90
private const val MIN_SAMPLES = 50
private const val CLEAR_SHARE = 0.6f
private const val SAME_COLOUR = 6
private const val LIGHT_FROM = 225
private const val DARK_TO = 64
