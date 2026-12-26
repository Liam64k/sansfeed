package app.dimmer

import android.content.Context
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.DataStoreSettingsStore
import app.dimmer.data.RemovalFinishingSettings
import app.dimmer.data.RoomUsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.ui.UiServices
import app.dimmer.ui.asSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The one set of real parts in this process, shared by the service and the interface. */
class RealAppGraph(private val context: Context, override val greyscale: Greyscale) : AppGraph {
    override val settings by lazy { RemovalFinishingSettings(DataStoreSettingsStore(context), usage) }
    override val usage by lazy { RoomUsageStore(context) }
    override val engine by lazy { DefaultDecisionEngine() }

    /** Reads a file, so first use must be off the main thread. */
    private val rules by lazy { RuleSet.bundled() }
    override val detector by lazy { RuleDetector(rules) }

    suspend fun uiServices(): UiServices = withContext(Dispatchers.IO) {
        UiServices(settings, usage, greyscale, rules.asSupport())
    }

    /** The first version kept unlocks here. Nothing reads them any more. */
    suspend fun removeOldFiles(): Unit = withContext(Dispatchers.IO) { File(context.filesDir, "datastore/unlocks.json").delete() }
}
