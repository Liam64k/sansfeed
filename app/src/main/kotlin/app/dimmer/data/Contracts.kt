package app.dimmer.data

import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

/**
 * Both stores: writes throw [java.io.IOException] when they fail, and a failed read keeps the last good value.
 * Every call is safe from the main thread.
 */
interface SettingsStore {
    val settings: Flow<DimmerSettings>
    suspend fun update(transform: (DimmerSettings) -> DimmerSettings)
}

/** Time in [app] on one local calendar day (`LocalDate.toEpochDay`). [section] is null for the rest of the app. */
data class Use(val epochDay: Long, val app: SocialApp, val section: Section?, val millis: Long)

/**
 * A stretch of use that ended at wall-clock [endMillis] in [zone]. The phone may be in another zone by now.
 * [durationMillis] is measured with elapsed time, so a clock change can't stretch it.
 */
data class Stretch(
    val app: SocialApp,
    val section: Section?,
    val endMillis: Long,
    val durationMillis: Long,
    val zone: ZoneId,
)

interface UsageStore {
    /** Everything saved for the days from [firstDay] to [lastDay], both included. */
    fun use(firstDay: Long, lastDay: Long): Flow<List<Use>>
    /**
     * Saves all of them or none, each split at the midnights it crosses. Apps for which [mayWrite] is false are left
     * out. It is asked and acted on in one go, so a [clear] comes entirely before or after.
     */
    suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean = { true })
    suspend fun clear()
    /** Goes up with every [clear], so that what was used before it is never written after it. */
    val clears: Int get() = 0

    companion object {
        /** Days that are kept, today included. */
        const val KEEP_DAYS = 7
    }
}
