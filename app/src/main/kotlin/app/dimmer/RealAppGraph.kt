package app.dimmer

import android.app.Application
import app.dimmer.core.engine.DefaultDecisionEngine
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleDetector
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.DataStoreSettingsStore
import app.dimmer.data.DataStoreUnlockStore
import app.dimmer.data.RoomUsageStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.SectionSupport
import app.dimmer.ui.UiServices
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class RealAppGraph internal constructor(app: Application, override val greyscale: Greyscale) : AppGraph {
    override val settings by lazy { DataStoreSettingsStore(app) }
    override val unlocks: UnlockStore by lazy {
        val store = DataStoreUnlockStore(app)
        object : UnlockStore by store {
            // currentMoment reads BOOT_COUNT through the content resolver.
            override val unlocks = store.unlocks.flowOn(Dispatchers.IO)
        }
    }
    override val usage: UsageStore = LazyUsage(app)
    override val engine by lazy { DefaultDecisionEngine() }

    private val rules by lazy { RuleSet.bundled() }
    // AppSession detects inside its background read context.
    override val detector by lazy { RuleDetector(rules) }

    // Prepare support before the UI starts asking synchronous questions about sections.
    suspend fun uiServices(): UiServices = withContext(Dispatchers.IO) {
        val bundled = rules
        UiServices(settings, usage, unlocks, greyscale, object : SectionSupport {
            override fun supports(section: Section) = bundled.supports(section)
            override fun isProven(section: Section) = bundled.isProven(section)
        })
    }
}

// AppSession requests usage on main. Room builds the database in the store constructor.
private class LazyUsage(app: Application) : UsageStore {
    private val store by lazy { RoomUsageStore(app) }
    override fun used(app: SocialApp, epochDay: Long) = flow<Long> {
        emitAll(store.used(app, epochDay))
    }.flowOn(Dispatchers.IO)

    override suspend fun usedMillis(app: SocialApp, epochDay: Long) =
        withContext(Dispatchers.IO) { store.usedMillis(app, epochDay) }

    override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long) =
        withContext(Dispatchers.IO) { store.add(app, endMillis, durationMillis) }

    override suspend fun clear() = withContext(Dispatchers.IO) { store.clear() }
}

// Serialize recovery and subsequent requests so a late startup cleanup cannot undo set(true).
internal class ProcessGreyscale(scope: CoroutineScope, create: () -> Greyscale) : Greyscale {
    private val commands = Channel<Greyscale.() -> Unit>(Channel.UNLIMITED)
    override val availability = MutableStateFlow(GreyscaleAvailability.UNSUPPORTED)

    init {
        scope.launch {
            val mode = create()
            mode.applySafely { recover() }
            launch { mode.availability.collect { availability.value = it } }
            for (command in commands) mode.applySafely(command)
        }
    }

    // Access can be revoked between checking availability and applying the mode.
    private fun Greyscale.applySafely(command: Greyscale.() -> Unit) {
        try {
            command()
        } catch (_: SecurityException) {
            this@ProcessGreyscale.availability.value = GreyscaleAvailability.NEEDS_ACCESS
        }
    }

    override fun recover() { commands.trySend { recover() } }
    override fun refresh() { commands.trySend { refresh() } }
    override fun set(enabled: Boolean) { commands.trySend { set(enabled) } }
}
