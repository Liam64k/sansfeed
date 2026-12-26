package app.dimmer.data

import android.content.Context
import android.database.SQLException
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/**
 * Time is stored under the local date it was used on, in the zone the phone was in. Changing the time zone or
 * clock later doesn't move it to another date.
 */
class RoomUsageStore internal constructor(private val dao: UsageDao) : UsageStore {
    constructor(context: Context) : this(UsageDatabase.get(context).usage())

    private val writing = Mutex()

    override fun use(firstDay: Long, lastDay: Long): Flow<List<Use>> = dao.watch(firstDay, lastDay)
        .map { rows -> rows.mapNotNull { it.toUse() }.addedUp() }
        .retryWhen { cause, attempt ->
            if (cause !is SQLException) return@retryWhen false
            logStorageProblem("Reading use failed", cause)
            waitToRetry(attempt)
            true
        }
        .distinctUntilChanged()

    /** Null for an app this version doesn't know. The time in a section it doesn't know still counts for the app. */
    private fun UsageRow.toUse(): Use? {
        val app = apps[app] ?: return null
        return Use(day, app, sections[section]?.takeIf { it.app == app }, millis)
    }

    /** Several sections this version doesn't know become one entry together with the rest of their app. */
    private fun List<Use>.addedUp(): List<Use> =
        groupBy { it.copy(millis = 0) }.map { (key, same) -> key.copy(millis = same.sumOf { it.millis }) }

    /** Saves all or nothing, so after a failure the same stretches can safely be added again. */
    override suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean) = writing.withLock {
        val apps = stretches.mapTo(mutableSetOf()) { it.app }.filterTo(mutableSetOf()) { mayWrite(it) }
        val rows = stretches.filter { it.app in apps }.flatMap { stretch ->
            splitByDay(stretch.endMillis - stretch.durationMillis, stretch.endMillis, stretch.zone)
                .map { UsageRow(it.epochDay, stretch.app.savedName, stretch.section?.savedName.orEmpty(), it.millis) }
        }.groupBy { it.copy(millis = 0) }.map { (key, same) -> key.copy(millis = same.sumOf { it.millis }) }
        if (rows.isNotEmpty()) orIoException { dao.record(rows, UsageStore.KEEP_DAYS) }
    }

    override suspend fun clear() = writing.withLock {
        clears++
        orIoException { dao.clear() }
    }
    @Volatile override var clears = 0
        private set

    private suspend fun <T> orIoException(block: suspend () -> T): T = try {
        block()
    } catch (e: SQLException) {
        throw IOException("Usage database failed", e)
    }

    private companion object {
        val apps = SocialApp.entries.associateBy { it.savedName }
        val sections = Section.entries.associateBy { it.savedName }
    }
}
