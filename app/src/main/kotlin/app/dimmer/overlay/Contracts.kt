package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.model.Section
import app.dimmer.core.screen.Bounds

/** The full-screen pause. All calls happen on the main thread. */
interface PauseOverlay {
    val showing: Action.ShowPause?
    /** Showing the same target again keeps the running countdown. */
    fun show(request: Action.ShowPause, onUnlock: () -> Unit, onLeave: () -> Unit)
    fun hide()
}

/** Hides one area of another app, such as a video feed, and leaves the rest usable. */
interface CoverOverlay {
    fun show(section: Section, region: Bounds)
    fun hide()
}

/** A short message such as "Reels is blocked". */
fun interface Notice {
    fun show(section: Section)
}
