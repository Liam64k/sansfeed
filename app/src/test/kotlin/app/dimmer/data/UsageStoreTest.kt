package app.dimmer.data

import android.database.SQLException
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.SocialApp.INSTAGRAM
import app.dimmer.core.model.SocialApp.YOUTUBE
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class UsageStoreTest {
    private val london = ZoneId.of("Europe/London")
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun at(text: String, zone: ZoneId = london) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    /** Keeps rows in memory. The real queries run on a phone in RoomUsageStoreDeviceTest. */
    private class FakeDao : UsageDao {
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

    private class World(private val scope: TestScope, var startWall: Long, var zone: ZoneId) {
        val dao = FakeDao()
        val clockChanged = MutableSharedFlow<Unit>()
        val wall get() = startWall + scope.testScheduler.currentTime
        val store = RoomUsageStore(dao, { wall }, { zone }, clockChanged)
        fun watch(app: SocialApp): List<Long> = mutableListOf<Long>().also { seen ->
            scope.backgroundScope.launch { store.usedToday(app).toList(seen) }
            scope.runCurrent()
        }
        suspend fun changeClock(wall: Long = this.wall, zone: ZoneId = this.zone) {
            startWall = wall - scope.testScheduler.currentTime
            this.zone = zone
            clockChanged.emit(Unit)
            scope.runCurrent()
        }
    }

    private fun world(start: String, test: suspend TestScope.(World) -> Unit) = runTest { test(World(this, at(start), london)) }

    @Test fun `use adds up per app`() = world("2026-12-25T12:00") { w ->
        val t = at("2026-12-25T10:00")
        w.store.add(INSTAGRAM, t, t + minute)
        w.store.add(INSTAGRAM, t + hour, t + hour + minute)
        w.store.add(YOUTUBE, t, t + 5 * minute)
        assertEquals(2 * minute, w.store.usedTodayMillis(INSTAGRAM))
        assertEquals(5 * minute, w.store.usedTodayMillis(YOUTUBE))
        assertEquals(0L, w.store.usedTodayMillis(SocialApp.REDDIT))
    }

    @Test fun `only the part after midnight counts today`() = world("2026-12-26T00:20") { w ->
        w.store.add(INSTAGRAM, at("2026-12-25T23:30"), at("2026-12-26T00:20"))
        assertEquals(20 * minute, w.store.usedTodayMillis(INSTAGRAM))
    }

    @Test fun `end before start counts nothing`() = world("2026-12-25T12:00") { w ->
        w.store.add(INSTAGRAM, w.wall, w.wall - hour)
        assertTrue(w.dao.rows.value.isEmpty())
    }

    @Test fun `someone watching sees new use, then zero at midnight`() = world("2026-12-25T23:58") { w ->
        val seen = w.watch(INSTAGRAM)
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        runCurrent()
        assertEquals(listOf(0L, minute), seen)
        advanceTimeBy(2 * minute - 1); runCurrent()
        assertEquals(listOf(0L, minute), seen)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf(0L, minute, 0L), seen)
    }

    @Test fun `changing time zone or clock moves to that day at once`() = world("2026-12-25T23:30") { w ->
        w.store.add(INSTAGRAM, w.wall - 10 * minute, w.wall)
        val seen = w.watch(INSTAGRAM)
        w.changeClock(zone = ZoneId.of("Asia/Tokyo"))
        w.changeClock(zone = london)
        w.changeClock(wall = at("2027-01-03T12:00"))
        w.changeClock(wall = at("2026-12-25T12:00"))
        assertEquals(listOf(10 * minute, 0L, 10 * minute, 0L, 10 * minute), seen)
        assertEquals(10 * minute, w.store.usedTodayMillis(INSTAGRAM))
    }

    @Test fun `a missed clock change is noticed within a minute`() = world("2026-12-25T12:00") { w ->
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        val seen = w.watch(INSTAGRAM)
        w.startWall += 24 * hour
        advanceTimeBy(minute + 1); runCurrent()
        assertEquals(listOf(minute, 0L), seen)
    }

    @Test fun `only the last seven days of use are kept`() = world("2026-12-25T12:00") { w ->
        for (day in 1..20) at("2026-12-%02dT10:00".format(day)).let { w.store.add(INSTAGRAM, it, it + minute) }
        assertEquals((14..20).map { LocalDate.of(2026, 12, it).toEpochDay() }, w.dao.rows.value.keys.map { it.first }.sorted())
    }

    @Test fun `a clock that was wrong for a while does not lose today's use`() = world("2026-12-25T12:00") { w ->
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        for (day in 1..9) at("2030-06-%02dT10:00".format(day)).let { w.changeClock(it); w.store.add(INSTAGRAM, it - minute, it) }
        w.changeClock(at("2026-12-25T13:00"))
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        // The first minute goes with the old days, the time used since the clock was put right does not.
        assertEquals(minute, w.store.usedTodayMillis(INSTAGRAM))
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        assertEquals(2 * minute, w.store.usedTodayMillis(INSTAGRAM))
    }

    @Test fun `clear removes everything`() = world("2026-12-25T12:00") { w ->
        w.store.add(INSTAGRAM, w.wall - minute, w.wall)
        val seen = w.watch(INSTAGRAM)
        w.store.clear()
        runCurrent()
        assertEquals(listOf(minute, 0L), seen)
    }

    @Test fun `a full or broken database does not crash the service`() = runTest {
        val broken = object : UsageDao by FakeDao() {
            override suspend fun insertIfMissing(row: UsageRow) = throw SQLException()
            override suspend fun record(rows: List<UsageRow>, today: Long, keep: Int) = throw SQLException()
            override suspend fun millis(day: Long, app: String) = throw SQLException()
            override suspend fun clear() = throw SQLException()
        }
        val store = RoomUsageStore(broken, { hour }, { london }, MutableSharedFlow())
        store.add(INSTAGRAM, 0, minute)
        store.clear()
        assertEquals(0L, store.usedTodayMillis(INSTAGRAM))
    }
}
