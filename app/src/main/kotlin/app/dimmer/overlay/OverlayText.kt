package app.dimmer.overlay

import app.dimmer.core.engine.CoverArea
import app.dimmer.core.engine.CoverStyle
import app.dimmer.core.model.SectionKind

/** What a screen reader says about a cover. Nothing is ever written on one. */
internal object OverlayText {
    fun of(area: CoverArea): String {
        val hidden = area.section.kind == SectionKind.BUTTON && area.style == CoverStyle.BLANK
        return "${area.section.displayName} ${if (hidden) "hidden" else "blocked"}"
    }
}
