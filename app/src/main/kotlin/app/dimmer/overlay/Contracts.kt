package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.SocialApp
import app.dimmer.core.screen.Bounds

/** Hides areas of another app, such as a video feed, and leaves the rest usable. All calls happen on the main thread. */
interface CoverOverlay {
    /** Replaces what is covered now. Regions are screen pixels. One section may have several areas. */
    fun show(areas: List<CoverArea>, over: CoveredApp)
    fun hide()
}

/**
 * The app window under the covers. Blank ones take its background colour. [page] changes when another page may be open:
 * the bar can have another colour there.
 */
data class CoveredApp(val app: SocialApp, val windowId: Int, val bounds: Bounds, val page: Int = 0)
