package app.dimmer.data

import android.database.SQLException
import app.dimmer.core.model.SocialApp.INSTAGRAM
import app.dimmer.core.model.SocialApp.REDDIT
import app.dimmer.core.model.SocialApp.YOUTUBE
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class UsageStoreTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(20)
    private val london = ZoneId.of("Europe/London")
    private val minute = 60_000L
    private val hour = 60 * minute

    /** Keeps rows in memory. The real queries run on a phone in StorageDeviceTest. */
    private open class FakeDao : UsageDao {
        val rows = MutableStateFlow(emptyMap<Pair<Long, String>, Long>())
        override fun watch(day: Long, app: String): Flow<Long?> = rows.map { it[day to app] }
        override suspend fun millis(day: Long, app: String): Long? = rows.value[day to app]
        override suspend fun insertIfMissing(row: UsageRow) =
            rows.update { if (row.day to row.app in it) it else it + ((row.day to row.app) to row.millis) }
        override suspend fun increase(day: Long, app: String, millis: Long) =
            rows.update { all -> all.mapValues { (key, old) -> if (key == day to app) old + millis else old } }
        override suspend fun prune(today: Long, keep: Int) = rows.update { all ->
            val recent = all.keys.map { it.first }.distinct().sortedDescending().take(keep)
            all.filterKeys { it.first in recent || it.first >= today }
        }
        override suspend fun clear() = rows.update { emptyMap() }
    }

    private val dao = FakeDao()
    private val store = RoomUsageStore(dao)

    private fun at(text: String) = LocalDateTime.parse(text).atZone(london).toInstant().toEpochMilli()
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private val today = day("2026-12-25")
    private val noon = at("2026-12-25T12:00")

    @Test fun `use adds up per app`() = runTest {
        store.add(INSTAGRAM, noon, minute, london)
        store.add(INSTAGRAM, noon + hour, minute, london)
        store.add(YOUTUBE, noon, 5 * minute, london)
        assertEquals(2 * minute, store.usedMillis(INSTAGRAM, today))
        assertEquals(5 * minute, store.usedMillis(YOUTUBE, today))
        assertEquals(0L, store.usedMillis(REDDIT, today))
        assertEquals(0L, store.usedMillis(INSTAGRAM, today + 1))
    }

    @Test fun `use across midnight goes to both days`() = runTest {
        store.add(INSTAGRAM, at("2026-12-26T00:20"), 50 * minute, london)
        assertEquals(30 * minute, store.usedMillis(INSTAGRAM, today))
        assertEquals(20 * minute, store.usedMillis(INSTAGRAM, today + 1))
    }

    @Test fun `a duration that makes no sense counts nothing`() = runTest {
        for (bad in listOf(0, -1, -hour, 24 * hour + 1, Long.MAX_VALUE, Long.MIN_VALUE)) {
            store.add(INSTAGRAM, noon, bad, london)
            store.add(INSTAGRAM, Long.MIN_VALUE, bad, london)
            store.add(INSTAGRAM, Long.MAX_VALUE, bad, london)
        }
        assertTrue(dao.rows.value.toString(), dao.rows.value.isEmpty())
    }

    @Test fun `use goes to the date in the zone it was used in`() = runTest {
        val end = at("2026-12-25T23:30")
        store.add(INSTAGRAM, end, 10 * minute, london)
        store.add(INSTAGRAM, end, 5 * minute, ZoneId.of("Asia/Tokyo"))
        assertEquals(10 * minute, store.usedMillis(INSTAGRAM, today))
        assertEquals(5 * minute, store.usedMillis(INSTAGRAM, today + 1))
    }

    @Test fun `someone watching sees new use for that app and day only`() = runTest {
        val seen = mutableListOf<Long>()
        backgroundScope.launch { store.used(INSTAGRAM, today).toList(seen) }
        runCurrent()
        store.add(INSTAGRAM, noon, minute, london); runCurrent()
        store.add(YOUTUBE, noon, minute, london); runCurrent()
        store.add(INSTAGRAM, noon + 24 * hour, minute, london); runCurrent()
        store.clear(); runCurrent()
        assertEquals(listOf(0L, minute, 0L), seen)
    }

    @Test fun `only the last seven days of use are kept`() = runTest {
        for (date in 1..20) store.add(INSTAGRAM, at("2026-12-%02dT10:00".format(date)), minute, london)
        assertEquals((14..20).map { day("2026-12-$it") }, dao.rows.value.keys.map { it.first }.sorted())
    }

    @Test fun `a clock set wrong for a moment does not lose today's use`() = runTest {
        store.add(INSTAGRAM, noon, minute, london)
        store.add(INSTAGRAM, at("2030-06-01T10:00"), minute, london)
        store.add(INSTAGRAM, at("1970-01-02T10:00"), minute, london)
        store.add(INSTAGRAM, noon + hour, minute, london)
        assertEquals(2 * minute, store.usedMillis(INSTAGRAM, today))
    }

    @Test fun `days saved while the clock was years ahead do not push out today`() = runTest {
        for (date in 1..9) store.add(INSTAGRAM, at("2030-06-%02dT10:00".format(date)), minute, london)
        store.add(INSTAGRAM, noon, minute, london)
        store.add(INSTAGRAM, noon + hour, minute, london)
        assertEquals(2 * minute, store.usedMillis(INSTAGRAM, today))
    }

    @Test fun `a broken database throws, and trying again counts the time once`() = runTest {
        val flaky = object : FakeDao() {
            var broken = true
            private fun check() { if (broken) throw SQLException() }
            override suspend fun record(rows: List<UsageRow>, keep: Int) { check(); super.record(rows, keep) }
            override suspend fun millis(day: Long, app: String): Long? { check(); return super.millis(day, app) }
            override suspend fun clear() { check(); super.clear() }
        }
        val store = RoomUsageStore(flaky)
        assertWriteFails { store.add(INSTAGRAM, noon, minute, london) }
        assertWriteFails { store.clear() }
        // A made-up zero would look like the daily limit had not been reached.
        assertWriteFails { store.usedMillis(INSTAGRAM, today) }
        flaky.broken = false
        store.add(INSTAGRAM, noon, minute, london)
        assertEquals(minute, store.usedMillis(INSTAGRAM, today))
    }

    @Test fun `watching keeps the last value when a later read fails`() = runTest {
        var broken = false
        val changes = MutableStateFlow(minute)
        val flaky = object : FakeDao() {
            override fun watch(day: Long, app: String): Flow<Long?> =
                changes.map { if (broken) throw SQLException() else it }
        }
        val seen = mutableListOf<Long>()
        backgroundScope.launch { RoomUsageStore(flaky).used(INSTAGRAM, today).toList(seen) }
        runCurrent()
        broken = true
        changes.value = 2 * minute
        advanceTimeBy(minute); runCurrent()
        assertEquals(listOf(minute), seen)
        broken = false
        advanceTimeBy(minute); runCurrent()
        assertEquals(listOf(minute, 2 * minute), seen)
    }

    @Test fun `watching tries again after a read fails`() = runTest {
        var tries = 0
        val flaky = object : FakeDao() {
            override fun watch(day: Long, app: String): Flow<Long?> = flow { if (tries++ == 0) throw SQLException() else emit(minute) }
        }
        assertEquals(minute, RoomUsageStore(flaky).used(INSTAGRAM, today).first())
    }
}
