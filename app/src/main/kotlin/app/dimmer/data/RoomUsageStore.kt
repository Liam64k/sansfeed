package app.dimmer.data

import android.content.Context
import android.database.SQLException
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.time.ZoneId

/**
 * Time is stored under the local date it was used on, in the zone the phone was in. Changing the time zone or
 * clock later doesn't move it to another date.
 */
class RoomUsageStore internal constructor(
    private val dao: UsageDao,
    private val zone: () -> ZoneId,
) : UsageStore {
    constructor(context: Context) : this(UsageDatabase.get(context).usage(), ZoneId::systemDefault)

    override fun used(app: SocialApp, epochDay: Long): Flow<Long> = dao.watch(epochDay, app.savedName)
        .map { it ?: 0L }
        .retryWhen { cause, _ ->
            if (cause !is SQLException) return@retryWhen false
            logStorageProblem("Reading use failed", cause)
            delay(RETRY_MILLIS)
            true
        }
        .distinctUntilChanged()

    override suspend fun usedMillis(app: SocialApp, epochDay: Long): Long =
        guarded("Reading use failed") { dao.millis(epochDay, app.savedName) } ?: 0L

    override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long) {
        val rows = splitByDay(endMillis - durationMillis, endMillis, zone())
            .map { UsageRow(it.epochDay, app.savedName, it.millis) }
        if (rows.isNotEmpty()) guarded("Saving use failed") { dao.record(rows, KEEP_DAYS) }
    }

    override suspend fun clear() { guarded("Clearing use failed") { dao.clear() } }

    /** A full or damaged database must not crash the accessibility service. */
    private suspend fun <T> guarded(problem: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: SQLException) {
        logStorageProblem(problem, e)
        null
    }

    private companion object {
        const val KEEP_DAYS = 7
    }
}
