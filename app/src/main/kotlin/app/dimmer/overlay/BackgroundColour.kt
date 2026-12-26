package app.dimmer.overlay

import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds
import app.dimmer.core.screen.within
import kotlin.math.abs

/** What a blank cover lies on. An app's bar can have another colour than its pages. */
internal enum class Place { PAGE, BAR }

internal data class Surroundings(val app: SocialApp, val dark: Boolean, val place: Place)

/** The background colours that were seen, for as long as the service runs. */
internal class KnownColours {
    private val seen = mutableMapOf<Surroundings, Int>()

    fun forget() = seen.clear()

    fun learn(where: Surroundings, colour: Int) { seen[where] = colour }

    /**
     * What was seen elsewhere in the app only tells whether the app is dark, which it may be while the phone
     * is light. The shade itself can differ between a bar and a page.
     */
    fun of(where: Surroundings): Int = seen[where] ?: run {
        val elsewhere = Place.entries.firstNotNullOfOrNull { seen[where.copy(place = it)] }
        usualBackground(where.app, elsewhere?.isDark() ?: where.dark)
    }
}

/** For when no picture can be taken, or the first one isn't there yet. */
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

/** A strip of the app's top bar and one of its tab bar. The top one comes first: it more often has the shade of the page. */
internal fun barsOf(window: Bounds): List<Bounds> {
    val strip = window.height / STRIPS_IN_WINDOW
    return listOf(window.copy(bottom = window.top + strip), window.copy(top = window.bottom - strip))
}

/** The bar on both sides of a button. */
internal fun besides(button: Bounds, window: Bounds): List<Bounds> = listOf(
    button.copy(left = button.left - button.width, right = button.left),
    button.copy(left = button.right, right = button.right + button.width),
).map { it.within(window) }

/** Every few pixels of each of [areas], without what lies under [covers]. [colourAt] gets screen pixels. */
internal fun sample(areas: List<Bounds>, covers: List<Bounds>, colourAt: (x: Int, y: Int) -> Int): List<List<Int>> =
    areas.map { area ->
        val inTheWay = covers.filterNot { it.within(area).isEmpty }
        (area.top until area.bottom step SAMPLE_STEP).flatMap { y ->
            (area.left until area.right step SAMPLE_STEP)
                .filter { x -> inTheWay.none { x in it.left until it.right && y in it.top until it.bottom } }
                .map { x -> colourAt(x, y) }
        }
    }

/** The background in the first of [areas] that has a clear one. Each is judged alone, because two bars can differ. */
internal fun backgroundIn(areas: List<List<Int>>): Int? = areas.firstNotNullOfOrNull(::clearColour)

/** The colour that clearly wins, or null when it can't be an app's background. */
internal fun clearColour(pixels: List<Int>): Int? {
    if (pixels.size < MIN_SAMPLES) return null
    val counts = pixels.groupingBy { it }.eachCount()
    val winner = counts.maxBy { it.value }.key
    // A see-through bar gives slightly different shades of one colour.
    val share = counts.entries.sumOf { (colour, count) -> if (colour.isLike(winner)) count else 0 } / pixels.size.toFloat()
    // With no icon or letter at all, nothing was drawn yet, or Android blacked out a protected window.
    return winner.takeIf { share >= CLEAR_SHARE && counts.size > 1 && it.looksLikeBackground() }
}

private fun Int.channels() = listOf(this shr 16 and 0xFF, this shr 8 and 0xFF, this and 0xFF)

private fun Int.isLike(other: Int) =
    channels().zip(other.channels()).all { (a, b) -> abs(a - b) <= SAME_COLOUR }

private fun Int.isDark() = channels().max() <= DARK_TO

/** Close to white or black. Photos, coloured buttons and pages dimmed behind a menu are not. */
private fun Int.looksLikeBackground(): Boolean {
    val channels = channels()
    return this ushr 24 == 0xFF && (channels.min() >= LIGHT_FROM || isDark())
}

private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()
private const val STRIPS_IN_WINDOW = 16
private const val SAMPLE_STEP = 4
private const val MIN_SAMPLES = 50
private const val CLEAR_SHARE = 0.6f
private const val SAME_COLOUR = 6
private const val LIGHT_FROM = 225
private const val DARK_TO = 64
