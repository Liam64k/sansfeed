package app.dimmer

import app.dimmer.core.engine.DecisionEngine
import app.dimmer.core.screen.SectionDetector
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale

/** Everything shared between the interface and the background service. One instance per process. */
interface AppGraph {
    val settings: SettingsStore
    val usage: UsageStore
    val unlocks: UnlockStore
    val greyscale: Greyscale
    val detector: SectionDetector
    val engine: DecisionEngine
}
