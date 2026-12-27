package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds

/** Hides areas of another app, such as a video feed, and leaves the rest usable. All calls happen on the main thread. */
interface CoverOverlay {
    /** Replaces what is covered now. Regions are screen pixels. One section may have several areas. */
    fun show(areas: List<CoverArea>, over: CoveredApp)
    fun hide()

    /** A watched app came to the front, and something in it may have to be covered soon. Nothing is seen of this. */
    fun prepare() = Unit

    /** The app was left. Nothing of Dimmer may stay on screen. */
    fun leave() = hide()
}

/**
 * The app window under the covers. Blank ones take its background colour. [page] stands for the page that is open: another number
 * for another page, and the same one when it is open again. The bar can have another colour on each. 0 when that isn't known.
 * With [menuTakesTouches] a menu of the app is open that gets every touch beside it and closes, so the covers let them through.
 */
data class CoveredApp(val app: SocialApp, val windowId: Int, val bounds: Bounds, val page: Int = 0, val menuTakesTouches: Boolean = false)
