package app.dimmer.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import app.dimmer.core.engine.Target
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import java.io.IOException

private val Context.unlockData by dataStore("unlocks.json", UnlocksSerializer, defaultsWhenCorrupted(UnlocksSerializer))

/** [SavedUnlock] explains why neither changing the clock nor restarting the phone gains any time. */
class DataStoreUnlockStore internal constructor(
    private val data: DataStore<SavedUnlocks>,
    private val now: () -> Moment,
) : UnlockStore {
    constructor(context: Context) : this(
        context.applicationContext.unlockData,
        { currentMoment(context.applicationContext) },
    )

    /** While something is unlocked and this is watched, the time left is saved every minute in case of a restart. */
    @OptIn(ExperimentalCoroutinesApi::class)
    override val unlocks: Flow<Map<Target, Long>> = data.dataWithRetry(whenCorrupted = SavedUnlocks()).transformLatest { saved ->
        while (true) {
            val moment = now()
            val live = saved.liveAt(moment)
            emit(live.mapValues { it.value.endAt(moment) })
            if (live.isEmpty()) break
            val nextEnd = live.values.minOf { it.remainingAt(moment) }
            val untilSave = live.values.minOf { it.untilSave(moment) }
            if (untilSave > 0) {
                delay(minOf(nextEnd, untilSave))
            } else {
                // Saving starts this block again with the new data. If saving fails, it is tried again later.
                try {
                    data.updateData { it.savedAt(now()) }
                } catch (e: IOException) {
                    logStorageProblem("Saving the time left failed", e)
                }
                delay(minOf(nextEnd, SAVE_EVERY_MILLIS))
            }
        }
    }.distinctUntilChanged()

    /**
     * Never shortens an unlock that already lasts longer. Time left is compared, not clock times, and it is never
     * more than the longest choice, so a clock change can't leave behind an end time that blocks new ones.
     * The length counts from this call, however long saving takes.
     */
    override suspend fun unlock(targets: Set<Target>, durationMillis: Long) {
        val new = SavedUnlock(durationMillis.coerceIn(0, LONGEST_UNLOCK_MILLIS), now())
        data.updateData { saved ->
            val moment = now()
            val live = saved.savedAt(moment).byTarget
            val longer = targets.filter { new.remainingAt(moment) > (live[it]?.remaining ?: 0) }
            // Returning the same data skips the write, which could fail.
            if (longer.isEmpty()) saved else SavedUnlocks(live + longer.associateWith { new })
        }
    }

    override suspend fun revoke(app: SocialApp) {
        data.updateData { saved -> SavedUnlocks(saved.byTarget.filterKeys { it.app != app }) }
    }

    override suspend fun clear() { data.updateData { SavedUnlocks() } }
}

private fun currentMoment(context: Context) = Moment(
    wall = System.currentTimeMillis(),
    elapsed = SystemClock.elapsedRealtime(),
    boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
)
