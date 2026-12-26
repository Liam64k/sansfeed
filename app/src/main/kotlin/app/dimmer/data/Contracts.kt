package app.dimmer.data

import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/**
 * All three stores: writes throw [java.io.IOException] when they fail, and a failed read keeps the last good value.
 * Every call is safe from the main thread.
 */
interface SettingsStore {
    val settings: Flow<DimmerSettings>
    suspend fun update(transform: (DimmerSettings) -> DimmerSettings)
}

/** Time spent in each app, by local calendar day (`LocalDate.toEpochDay`). */
interface UsageStore {
    fun used(app: SocialApp, epochDay: Long): Flow<Long>
    suspend fun usedMillis(app: SocialApp, epochDay: Long): Long
    /**
     * Adds a stretch of use that ended at wall-clock [endMillis], split if it crosses midnight in [zone],
     * the zone it was used in. The phone may be in another one by now.
     * [durationMillis] is measured with elapsed time, so a clock change can't stretch it.
     */
    suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId)
    suspend fun clear()
}

/**
 * End times are in elapsed time since boot, so changing the clock never lengthens an unlock. After a restart
 * they are rebuilt from the wall clock and never exceed the original length. Expired ones are never returned.
 */
interface UnlockStore {
    val unlocks: Flow<Map<Target, Long>>
    /** Saves all of [targets] together. */
    suspend fun unlock(targets: Set<Target>, durationMillis: Long)
    /** Forgets every unlock for [app], used when it is removed. */
    suspend fun revoke(app: SocialApp)
    suspend fun clear()
}
