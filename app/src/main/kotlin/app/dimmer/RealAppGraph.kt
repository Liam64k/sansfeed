package app.dimmer

import android.content.Context
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.DataStoreSettingsStore
import app.dimmer.data.DataStoreUnlockStore
import app.dimmer.data.RemovalFinishingSettings
import app.dimmer.data.RoomUsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.ui.UiServices
import app.dimmer.ui.asSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The one set of real parts in this process, shared by the service and the interface. */
class RealAppGraph(context: Context, override val greyscale: Greyscale) : AppGraph {
    override val settings by lazy { RemovalFinishingSettings(DataStoreSettingsStore(context), unlocks, usage) }
    override val usage by lazy { RoomUsageStore(context) }
    override val unlocks by lazy { DataStoreUnlockStore(context) }
    override val engine by lazy { DefaultDecisionEngine() }

    /** Reads a file, so first use must be off the main thread. */
    private val rules by lazy { RuleSet.bundled() }
    override val detector by lazy { RuleDetector(rules) }

    suspend fun uiServices(): UiServices = withContext(Dispatchers.IO) {
        UiServices(settings, usage, unlocks, greyscale, rules.asSupport())
    }
}
