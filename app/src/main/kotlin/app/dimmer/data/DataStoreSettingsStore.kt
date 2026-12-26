package app.dimmer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SettingsEdits
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Nothing is controlled any more, so unlike a first start this has to be explained. */
private val afterDamage = DimmerSettings(resetAfterDamage = true)

internal val settingsWhenCorrupted = defaultsWhenCorrupted(SettingsSerializer, afterDamage)

private val Context.settingsData by dataStore("settings.json", SettingsSerializer, settingsWhenCorrupted)

/** Edits are applied one after another, each to the result of the one before, so none is lost. */
class DataStoreSettingsStore internal constructor(private val data: DataStore<DimmerSettings>) : SettingsStore {
    constructor(context: Context) : this(context.applicationContext.settingsData)

    override val settings: Flow<DimmerSettings> = data.dataWithRetry(whenCorrupted = afterDamage).distinctUntilChanged()

    override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
        data.updateData { SettingsEdits.valid(transform(it)) }
    }
}
