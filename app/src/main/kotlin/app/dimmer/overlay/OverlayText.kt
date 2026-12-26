package app.dimmer.overlay

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind

/** Every word the overlays show or read out. */
internal object OverlayText {
    fun blocked(section: Section): String =
        if (section.kind == SectionKind.BUTTON) "${section.displayName} hidden" else "${section.displayName} blocked"
}
