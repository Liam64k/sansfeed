package app.dimmer.data

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.dataStore
import app.dimmer.core.engine.Target
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest

private val Context.unlockData by dataStore("unlocks.json", UnlocksSerializer, defaultsWhenCorrupted(UnlocksSerializer))

/**
 * Gives out end times on the current clock, and gives out new ones when the clock changes, so comparing them with
 * `System.currentTimeMillis()` is always right. [SavedUnlock] explains why changing the clock gains no time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreUnlockStore internal constructor(
    private val data: DataStore<SavedUnlocks>,
    private val now: () -> Moment,
    clockChanges: Flow<Unit>,
) : UnlockStore {
    constructor(context: Context) : this(
        context.applicationContext.unlockData,
        { currentMoment(context.applicationContext) },
        clockChanges(context.applicationContext),
    )

    override val unlocks: Flow<Map<Target, Long>> =
        combine(data.safeData(), clockChanges.onStart { emit(Unit) }) { saved, _ -> saved }
            .transformLatest { saved ->
                while (true) {
                    val moment = now()
                    val live = saved.liveAt(moment)
                    emit(live.mapValues { it.value.endAt(moment) })
                    if (live.isEmpty()) break
                    val nextEnd = live.values.minOf { it.remainingAt(moment) }
                    val nextSave = live.values.minOf { SAVE_EVERY_MILLIS - (moment.elapsed - it.at.elapsed) }
                    // After a restart the times since start can't be compared, so save at once.
                    val restarted = live.values.any { it.at.boot != moment.boot }
                    if (restarted || nextSave <= 0) {
                        // Saving restarts this block with the new data. If it fails, carry on as before.
                        data.safeUpdate { it.savedAt(now()) }
                        delay(minOf(nextEnd, SAVE_EVERY_MILLIS))
                    } else {
                        delay(minOf(nextEnd, nextSave))
                    }
                }
            }
            .distinctUntilChanged()

    override suspend fun unlock(target: Target, untilMillis: Long) {
        data.safeUpdate { saved ->
            val moment = now()
            val others = saved.savedAt(moment).byTarget - target
            // Compared before subtracting, so an extreme value can't overflow.
            val until = untilMillis.coerceAtMost(moment.wall + LONGEST_UNLOCK_MILLIS)
            if (until <= moment.wall) SavedUnlocks(others)
            else SavedUnlocks(others + (target to SavedUnlock(until, until - moment.wall, moment)))
        }
    }

    override suspend fun clear() { data.safeUpdate { SavedUnlocks() } }
}

private fun currentMoment(context: Context) = Moment(
    wall = System.currentTimeMillis(),
    elapsed = SystemClock.elapsedRealtime(),
    boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
)
