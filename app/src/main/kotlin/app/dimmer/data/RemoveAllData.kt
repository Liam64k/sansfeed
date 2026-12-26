package app.dimmer.data

import app.dimmer.core.model.DimmerSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Settings go first: from then on the service saves nothing, so nothing deleted can come back. They say that a
 * removal is under way until the rest is gone, so [RemovalFinishingSettings] can finish one that was cut off.
 */
suspend fun removeAllData(settings: SettingsStore, unlocks: UnlockStore, usage: UsageStore) {
    settings.update { DimmerSettings(removingData = true) }
    clearRest(settings, unlocks, usage)
}

private suspend fun clearRest(settings: SettingsStore, unlocks: UnlockStore, usage: UsageStore) {
    unlocks.clear()
    usage.clear()
    settings.update { if (it.removingData) DimmerSettings() else it }
}

/**
 * The [stored] settings, after finishing a [removeAllData] that was cut off when Dimmer's process ended or that
 * failed. It is finished:
 * - before the first settings are given out. If that fails they are given out anyway, and hold no apps.
 * - before anything new is saved. If that fails, so does saving, because the next start would remove it as well.
 */
class RemovalFinishingSettings(
    private val stored: SettingsStore,
    private val unlocks: UnlockStore,
    private val usage: UsageStore,
) : SettingsStore {
    private val finishing = Mutex()
    @Volatile private var checked = false

    override val settings: Flow<DimmerSettings> = flow {
        if (!checked) {
            if (stored.settings.first().removingData) try {
                finish()
            } catch (e: IOException) {
                logStorageProblem("Removing the remaining data failed", e)
            }
            checked = true
        }
        emitAll(stored.settings)
    }

    override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
        var wait = false
        stored.update {
            val changed = transform(it)
            // Edits copy the settings and with them the mark. Only the removal itself takes it away.
            wait = it.removingData && changed.removingData && changed != it
            if (wait) it else changed
        }
        if (!wait) return
        finish()
        stored.update(transform)
    }

    private suspend fun finish() = finishing.withLock {
        // Someone else may have finished it while this waited for its turn.
        if (stored.settings.first().removingData) clearRest(stored, unlocks, usage)
    }
}
