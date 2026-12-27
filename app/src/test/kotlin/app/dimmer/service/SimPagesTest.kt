package app.dimmer.service

import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** The simulated pages are what the shipped rules take them for. */
class SimPagesTest {
    @Test fun `every page of the simulated apps is recognised, and nothing else`() {
        for (model in Model.entries) for (swipeable in listOf(true, false)) {
            val kinds = (model.tabs + model.start + model.opens.values.flatten()).filterNotNull().toSet()
            for (kind in kinds) {
                val sim = Sim(listOf(model), emptyMap(), variant = Model.Variant(swipeable)).start()
                val app = sim.apps[0]
                sim.open(0, model.opens.entries.firstOrNull { kind in it.value && kind !in model.tabs }?.key)
                if (kind in model.tabs) app.tab = kind else app.stack += kind
                app.show(); sim.pass(0)
                val found = app.truth().filter { it.section.kind == SectionKind.PAGE }.map { it.section }
                // Snapchat's page of stories holds the tiles of Discover as well.
                val tiles = Section.SNAPCHAT_DISCOVER_TILES.takeIf { model == Model.SNAPCHAT && kind == Kind.HOME }
                assertEquals("$model $kind", listOfNotNull(model.sections[kind], tiles), found)
                sim.stop()
            }
        }
    }

    @Test fun `a short video from a chat is recognised as one`() {
        for (model in Model.entries.filter { it.sent != null }) {
            val sim = Sim(listOf(model), emptyMap()).start()
            val app = sim.apps[0]
            sim.open(0, Kind.INBOX)
            app.stack += Kind.CHAT; app.stack += model.sentKind
            app.show(); sim.pass(0)
            assertEquals("$model", listOf(model.sent), app.truth().filter { it.section.kind == SectionKind.PAGE }.map { it.section })
            sim.stop()
        }
    }
}
