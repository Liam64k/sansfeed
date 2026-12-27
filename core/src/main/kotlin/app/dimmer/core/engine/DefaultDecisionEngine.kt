package app.dimmer.core.engine

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.SectionKind
import app.dimmer.core.screen.Detection
import app.dimmer.core.screen.Escape
import app.dimmer.core.screen.without

/** First pages to go back from, then pages to cover, then a suggested feed to leave for the one with people you follow. */
class DefaultDecisionEngine : DecisionEngine {

    override fun decide(input: EngineInput): Decision {
        val settings = input.settings ?: return Decision.NOTHING
        val blocked = input.detections.filter { settings.blocks(it.section) }
            .map { if (it.spares?.let(settings::blocks) == true) it.copy(region = it.whole ?: it.region, whole = null) else it }.groupBy { it.section.kind }
        val found = blocked[SectionKind.PAGE].orEmpty()
        // When the section of the row at its top is blocked too, that one may cover all of the page already.
        val pages = found.filter { page -> found.none { it.section == page.spares && it.escape == Escape.COVER && it.region == page.region } }

        val action = pages.firstOrNull { it.escape == Escape.GO_BACK }?.let { Action.Leave(it.section, it.tap, it.region) }
            // A suggested feed on a page that is covered anyway is no reason to press anything.
            ?: covers(pages).takeIf { it.isNotEmpty() }?.let(Action::Cover)
            ?: blocked[SectionKind.SUGGESTED].orEmpty().firstNotNullOfOrNull(::leaveSuggested)
            ?: Action.None

        val greyscale = when (settings.greyscale) {
            GreyscaleMode.OFF -> false
            GreyscaleMode.WHOLE_APP -> true
            // Turning grey while already leaving would only flash. Blocked videos can't be watched, also under a cover.
            GreyscaleMode.SHORT_VIDEOS -> action !is Action.Leave &&
                (action as? Action.Cover)?.areas.orEmpty().none { it.section.kind == SectionKind.SUGGESTED } &&
                input.detections.any { it.section.isShortVideo && !settings.blocks(it.section) }
        }
        return Decision(action, buttons(settings, input.detections), greyscale)
    }

    private fun buttons(settings: AppSettings, found: List<Detection>): List<CoverArea> {
        val (hidden, others) = found.filter { it.section.kind == SectionKind.BUTTON }.partition { settings.blocks(it.section) }
        val guarded = others.filter { button -> button.section.opens?.let(settings::blocks) == true }
        return covers(hidden) + covers(guarded, CoverStyle.GUARD)
    }

    private fun leaveSuggested(found: Detection): Action? {
        val tap = found.tap
        return when {
            found.escape == Escape.GO_BACK -> Action.Leave(found.section, found.tap, found.region)
            tap != null -> found.region?.without(found.around).orEmpty().let { areas ->
                Action.Tap(found.section, tap, areas.firstOrNull(), found.behindBar, areas.drop(1))
            }
            else -> covers(listOf(found)).takeIf { it.isNotEmpty() }?.let(Action::Cover)
        }
    }

    private fun covers(found: List<Detection>, style: CoverStyle = CoverStyle.BLANK): List<CoverArea> = found.flatMap { detection ->
        detection.region?.without(detection.around).orEmpty().map { CoverArea(detection.section, it, style, detection.tiles, detection.behindBar, detection.whole) }
    }
}
