package app.dimmer.data

import android.content.Context
import android.database.SQLException
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException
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
        .retryWhen { cause, attempt ->
            if (cause !is SQLException) return@retryWhen false
            logStorageProblem("Reading use failed", cause)
            waitToRetry(attempt)
            true
        }
        .distinctUntilChanged()

    /** Throws an [IOException] if it can't be read. Zero would look as if the daily limit had not been reached. */
    override suspend fun usedMillis(app: SocialApp, epochDay: Long): Long =
        orIoException { dao.millis(epochDay, app.savedName) } ?: 0L

    /** Saves all or nothing, so after a failure the same stretch can safely be added again. */
    override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long) {
        val rows = splitByDay(endMillis - durationMillis, endMillis, zone())
            .map { UsageRow(it.epochDay, app.savedName, it.millis) }
        if (rows.isNotEmpty()) orIoException { dao.record(rows, KEEP_DAYS) }
    }

    override suspend fun clear() = orIoException { dao.clear() }

    private suspend fun <T> orIoException(block: suspend () -> T): T = try {
        block()
    } catch (e: SQLException) {
        throw IOException("Usage database failed", e)
    }

    private companion object {
        const val KEEP_DAYS = 7
    }
}
