package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.model.Section

/** Hides areas of another app, such as a video feed, and leaves the rest usable. All calls happen on the main thread. */
interface CoverOverlay {
    /** Replaces what is covered now. Regions are screen pixels. */
    fun show(areas: List<CoverArea>)
    fun hide()
}

/** A short message such as "Reels blocked". */
fun interface Notice {
    fun show(section: Section)
}
