package app.dimmer.overlay

import app.dimmer.core.engine.Action
import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section

/** The full-screen pause. All calls happen on the main thread. */
interface PauseOverlay {
    val showing: Action.ShowPause?
    /**
     * Showing a request with the same target and wait length keeps the running countdown.
     * Neither callback runs after [hide], and at most one of them runs, once.
     */
    fun show(request: Action.ShowPause, onUnlock: () -> Unit, onLeave: () -> Unit)
    fun hide()
}

/** Hides areas of another app, such as a video feed, and leaves the rest usable. */
interface CoverOverlay {
    /** Replaces what is covered now. Regions are screen pixels. [onOpen] is for areas that are waiting: show their pause. */
    fun show(areas: List<CoverArea>, onOpen: (Section) -> Unit = {})
    fun hide()
}

/** A short message such as "Reels is blocked". */
fun interface Notice {
    fun show(section: Section)
}
