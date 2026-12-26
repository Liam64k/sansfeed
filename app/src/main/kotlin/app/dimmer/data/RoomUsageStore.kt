package app.dimmer.data

import android.content.Context
import android.database.SQLException
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Time is stored under the local date it was used on. If the time zone or clock changes, "today" becomes whatever
 * date the phone now shows, and time already stored stays on its own date.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoomUsageStore internal constructor(
    private val dao: UsageDao,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
    clockChanges: Flow<Unit>,
) : UsageStore {
    constructor(context: Context) : this(
        UsageDatabase.get(context).usage(),
        System::currentTimeMillis,
        ZoneId::systemDefault,
        clockChanges(context.applicationContext),
    )

    private val todayFlow: Flow<LocalDate> = clockChanges.onStart { emit(Unit) }.transformLatest {
        while (true) {
            emit(today())
            // Checked every minute too, because timers stop while the phone sleeps.
            delay(untilMidnight().coerceIn(1, CHECK_MILLIS))
        }
    }.distinctUntilChanged()

    override fun usedToday(app: SocialApp): Flow<Long> = todayFlow
        .flatMapLatest { dao.watch(it.toEpochDay(), app.savedName) }
        .map { it ?: 0L }
        .retryWhen { cause, _ ->
            (cause is SQLException).also { if (it) { logStorageProblem("Reading use failed", cause as SQLException); delay(CHECK_MILLIS) } }
        }
        .distinctUntilChanged()

    override suspend fun usedTodayMillis(app: SocialApp): Long =
        guarded("Reading use failed") { dao.millis(today().toEpochDay(), app.savedName) } ?: 0L

    override suspend fun add(app: SocialApp, startMillis: Long, endMillis: Long) {
        val rows = splitByDay(startMillis, endMillis, zone()).map { UsageRow(it.epochDay, app.savedName, it.millis) }
        if (rows.isNotEmpty()) guarded("Saving use failed") { dao.record(rows, today().toEpochDay(), KEEP_DAYS) }
    }

    override suspend fun clear() { guarded("Clearing use failed") { dao.clear() } }

    private fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    private fun untilMidnight(): Long =
        today().plusDays(1).atStartOfDay(zone()).toInstant().toEpochMilli() - now()

    /** A full or damaged database must not crash the accessibility service. */
    private suspend fun <T> guarded(problem: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: SQLException) {
        logStorageProblem(problem, e)
        null
    }

    private companion object {
        const val KEEP_DAYS = 7
        const val CHECK_MILLIS = 60_000L
    }
}
