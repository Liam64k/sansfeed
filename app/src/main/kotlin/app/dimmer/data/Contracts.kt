package app.dimmer.data

import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.Flow

interface SettingsStore {
    val settings: Flow<DimmerSettings>
    suspend fun update(transform: (DimmerSettings) -> DimmerSettings)
}

/** Time spent in each app, by local calendar day. */
interface UsageStore {
    fun usedToday(app: SocialApp): Flow<Long>
    suspend fun usedTodayMillis(app: SocialApp): Long
    /** Adds a stretch of use, splitting it if it crosses midnight. */
    suspend fun add(app: SocialApp, startMillis: Long, endMillis: Long)
    suspend fun clear()
}

/** Unlocks survive a restart. Expired ones are never returned. */
interface UnlockStore {
    val unlocks: Flow<Map<Target, Long>>
    suspend fun unlock(target: Target, untilMillis: Long)
    suspend fun clear()
}
