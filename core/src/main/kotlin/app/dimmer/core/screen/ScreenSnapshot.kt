package app.dimmer.core.screen

import app.dimmer.core.model.Section
import kotlinx.serialization.Serializable

/** Pixel bounds on screen. */
@Serializable
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val isEmpty: Boolean get() = width == 0 || height == 0
}

/** The part of this area inside [other]. Empty when they don't meet. */
fun Bounds.within(other: Bounds) = Bounds(
    maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom),
)

/** What is left of this area around [hole], in up to four parts that don't overlap, the largest first. */
fun Bounds.without(hole: Bounds?): List<Bounds> {
    val inside = hole?.within(this)?.takeUnless { it.isEmpty } ?: return listOf(this).filterNot { it.isEmpty }
    return listOf(
        copy(bottom = inside.top),
        inside.copy(left = left, right = inside.left),
        inside.copy(left = inside.right, right = right),
        copy(top = inside.bottom),
    ).filterNot { it.isEmpty }.sortedByDescending { it.width.toLong() * it.height }
}

/** One element on screen. Never holds what the user reads or types: only [label], which rules may match. */
@Serializable
data class ScreenNode(
    /** Resource name without the package, such as "clips_tab". */
    val viewId: String? = null,
    val className: String? = null,
    /** Accessibility label. Left out of saved captures. */
    val label: String? = null,
    val bounds: Bounds = Bounds(0, 0, 0, 0),
    val visible: Boolean = true,
    val selected: Boolean = false,
    val scrollable: Boolean = false,
    val clickable: Boolean = false,
    val children: List<ScreenNode> = emptyList(),
)

/** What is on screen in one app at one moment. */
@Serializable
data class ScreenSnapshot(
    val packageName: String,
    val appVersion: String? = null,
    /** The app's own window, which is smaller than the screen in split screen. */
    val window: Bounds,
    /** False when the read stopped early. A missing element then proves nothing. */
    val complete: Boolean = true,
    val root: ScreenNode,
    /** Class of the app's last opened screen, from TYPE_WINDOW_STATE_CHANGED. Null when unknown. */
    val windowClass: String? = null,
    /** The app counted elements that it then didn't return, so something can be on screen that isn't in here. */
    val hasGaps: Boolean = false,
)

/** How to take the user away from a section. [TAP] presses something in the app itself, such as its Following tab. */
@Serializable enum class Escape { GO_BACK, COVER, TAP }

/** An element to press, described well enough to find it again. */
data class TapTarget(
    val viewId: String?,
    val className: String?,
    val bounds: Bounds,
    val step: TapStep = TapStep.ONLY,
    /** The accessibility label of the element itself or of one inside it. */
    val label: String? = null,
)

/** Instagram's Following feed is a page behind a menu, which takes two taps. */
@Serializable
enum class TapStep {
    ONLY,
    /** Opens the menu. Going back from the page it leads to shows the suggested feed again, so this isn't repeated then. */
    OPENS_MENU,
    /** Only means anything right after [OPENS_MENU]. A menu that the user opened is theirs. */
    IN_MENU,
}

/**
 * A section found on screen. [region] is the area to cover when [escape] is COVER, or when the other ways
 * don't leave the section. It lies inside the app's window and leaves the app's own navigation usable.
 * [tap] is what to press when [escape] is TAP, or the app's own Home button when it is GO_BACK. Null when that isn't on screen.
 * [barsHidden] is true when a page to cover has scrolled all of the app's bars away. Covering it then leaves no way out,
 * as the cover takes the scrolling that brings them back.
 * [fromChat] is true when a page to go back from shows that it was opened in a chat. Back leads to that chat, so [tap] is null.
 * [spares] is the section that a row at the top of a feed belongs to, such as Stories. [region] then starts under that row
 * and [whole] includes it, for when that section is blocked too. The two are equal while the row isn't there.
 * [rowMargin] is the empty space at the bottom of that row, under its names.
 * [tiles] are the pictures of a grid inside [region] and [behindBar], on screen like it. All of [region] is covered, with or without them.
 * [behindBar] is set when the page goes on below [region], behind a bar that floats over it.
 * [marks] are the element that a page to go back from was recognised by, and the button in it if that is needed to tell it. To ask whether they
 * are still there.
 * [around] floats over [region] and stays usable, so only what is around it is covered.
 */
data class Detection(
    val section: Section,
    val escape: Escape,
    val region: Bounds? = null,
    val tap: TapTarget? = null,
    val barsHidden: Boolean = false,
    val fromChat: Boolean = false,
    val tiles: List<Bounds> = emptyList(),
    val spares: Section? = null,
    val whole: Bounds? = null,
    val behindBar: BehindBar? = null,
    val around: Bounds? = null,
    val rowMargin: Int = 0,
    val marks: List<Mark> = emptyList(),
)

/** Tells an element from the others of the same read. */
data class Mark(val viewId: String?, val className: String?, val bounds: Bounds)

/** The page shows in [area], below what is covered, around and between the [buttons] of the app's bar. The buttons have to stay usable.
 * [apart] has each of them where the page also shows between them. It is empty when they lie on one bar. */
data class BehindBar(val area: Bounds, val buttons: Bounds, val apart: List<Bounds> = emptyList())

/**
 * Finds which sections are on screen. Returns an empty list when unsure. A rule that depends on something
 * being absent must not match an incomplete snapshot.
 */
fun interface SectionDetector {
    fun detect(snapshot: ScreenSnapshot): List<Detection>
}
