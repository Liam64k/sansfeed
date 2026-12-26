package app.dimmer.data

import android.database.SQLException
import app.dimmer.core.model.Section
import app.dimmer.core.model.Section.INSTAGRAM_REELS
import app.dimmer.core.model.Section.INSTAGRAM_STORIES
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.SocialApp.INSTAGRAM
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
        val rows = MutableStateFlow(emptyList<UsageRow>())
        val records = mutableListOf<List<UsageRow>>()
        private fun UsageRow.key() = Triple(day, app, section)
        override fun watch(first: Long, last: Long): Flow<List<UsageRow>> = rows.map { all -> all.filter { it.day in first..last } }
        override suspend fun insertIfMissing(row: UsageRow) =
            rows.update { all -> if (all.any { it.key() == row.key() }) all else all + row }
        override suspend fun increase(day: Long, app: String, section: String, millis: Long) = rows.update { all ->
            all.map { if (it.key() == Triple(day, app, section)) it.copy(millis = it.millis + millis) else it }
        }
        override suspend fun prune(today: Long, keep: Int) = rows.update { all ->
            val recent = all.map { it.day }.distinct().sortedDescending().take(keep)
            all.filter { it.day in recent || it.day >= today }
        }
        override suspend fun clear() = rows.update { emptyList() }
        override suspend fun record(rows: List<UsageRow>, keep: Int) {
            records += rows
            super.record(rows, keep)
        }
    }

    private val dao = FakeDao()
    private val store = RoomUsageStore(dao)

    private fun at(text: String) = LocalDateTime.parse(text).atZone(london).toInstant().toEpochMilli()
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()
    private val today = day("2026-12-25")
    private val noon = at("2026-12-25T12:00")

    private fun stretch(section: Section?, end: Long = noon, millis: Long = minute, app: SocialApp = INSTAGRAM, zone: ZoneId = london) =
        Stretch(app, section, end, millis, zone)
    private suspend fun RoomUsageStore.on(day: Long) = use(day, day).first().toSet()

    @Test fun `sections and the rest of the app add up apart from each other`() = runTest {
        store.add(listOf(stretch(INSTAGRAM_REELS), stretch(null, millis = 2 * minute), stretch(INSTAGRAM_REELS, noon + hour, 3 * minute)))
        store.add(listOf(stretch(null), stretch(INSTAGRAM_STORIES), stretch(null, millis = 5 * minute, app = YOUTUBE)))
        assertEquals(
            setOf(
                Use(today, INSTAGRAM, INSTAGRAM_REELS, 4 * minute), Use(today, INSTAGRAM, INSTAGRAM_STORIES, minute),
                Use(today, INSTAGRAM, null, 3 * minute), Use(today, YOUTUBE, null, 5 * minute),
            ),
            store.on(today),
        )
        assertEquals(emptySet<Use>(), store.on(today + 1))
    }

    @Test fun `each stretch is split at midnight`() = runTest {
        val end = at("2026-12-26T00:20")
        store.add(listOf(stretch(INSTAGRAM_REELS, end, 50 * minute), stretch(null, end, 21 * minute), stretch(INSTAGRAM_REELS, end + hour, hour)))
        assertEquals(setOf(Use(today, INSTAGRAM, INSTAGRAM_REELS, 30 * minute), Use(today, INSTAGRAM, null, minute)), store.on(today))
        assertEquals(
            setOf(Use(today + 1, INSTAGRAM, INSTAGRAM_REELS, 80 * minute), Use(today + 1, INSTAGRAM, null, 20 * minute)),
            store.on(today + 1),
        )
    }

    @Test fun `a duration that makes no sense counts nothing, and the good ones beside it still count`() = runTest {
        val bad = listOf(0, -1, -hour, 24 * hour + 1, Long.MAX_VALUE, Long.MIN_VALUE).flatMap { millis ->
            listOf(noon, Long.MIN_VALUE, Long.MAX_VALUE).map { stretch(INSTAGRAM_REELS, it, millis) }
        }
        store.add(bad)
        store.add(emptyList())
        assertTrue(dao.records.toString(), dao.records.isEmpty())
        store.add(bad + stretch(null))
        assertEquals(setOf(Use(today, INSTAGRAM, null, minute)), store.on(today))
    }

    @Test fun `use goes to the date in the zone it was used in`() = runTest {
        val end = at("2026-12-25T23:30")
        store.add(listOf(stretch(null, end, 10 * minute), stretch(null, end, 5 * minute, zone = ZoneId.of("Asia/Tokyo"))))
        assertEquals(setOf(Use(today, INSTAGRAM, null, 10 * minute)), store.on(today))
        assertEquals(setOf(Use(today + 1, INSTAGRAM, null, 5 * minute)), store.on(today + 1))
    }

    @Test fun `someone watching a range sees new use on those days only`() = runTest {
        val seen = mutableListOf<List<Use>>()
        backgroundScope.launch { store.use(today - 1, today).toList(seen) }
        runCurrent()
        val yesterday = Use(today - 1, INSTAGRAM, null, minute)
        val reels = Use(today, INSTAGRAM, INSTAGRAM_REELS, minute)
        store.add(listOf(stretch(null, noon - 24 * hour))); runCurrent()
        store.add(listOf(stretch(null, noon - 48 * hour))); runCurrent()
        store.add(listOf(stretch(INSTAGRAM_REELS))); runCurrent()
        store.add(listOf(stretch(null, noon + 24 * hour))); runCurrent()
        store.clear(); runCurrent()
        assertEquals(listOf(emptyList(), listOf(yesterday), listOf(yesterday, reels), emptyList()), seen)
    }

    @Test fun `only the last seven days with use are kept, with all their sections`() = runTest {
        val dates = (1..19 step 2).map { "2026-12-%02d".format(it) }
        for (date in dates) store.add(listOf(stretch(INSTAGRAM_REELS, at("${date}T10:00")), stretch(null, at("${date}T11:00"), app = YOUTUBE)))
        val kept = dates.takeLast(7).map(::day)
        assertEquals(kept.flatMap { listOf(it, it) }, store.use(0, today).first().map { it.epochDay }.sorted())
    }

    @Test fun `several old days in one call don't push out the newest`() = runTest {
        store.add((0L..9L).map { stretch(null, noon - it * 24 * hour) })
        assertEquals((today - 6..today).toList(), store.use(0, today).first().map { it.epochDay }.sorted())
    }

    @Test fun `a clock set wrong for a moment does not lose today's use`() = runTest {
        for (end in listOf(noon, at("2030-06-01T10:00"), at("1970-01-02T10:00"), noon + hour)) store.add(listOf(stretch(null, end)))
        assertEquals(setOf(Use(today, INSTAGRAM, null, 2 * minute)), store.on(today))
    }

    @Test fun `days saved while the clock was years ahead do not push out today`() = runTest {
        for (date in 1..9) store.add(listOf(stretch(null, at("2030-06-%02dT10:00".format(date)))))
        store.add(listOf(stretch(null)))
        store.add(listOf(stretch(null, noon + hour)))
        assertEquals(setOf(Use(today, INSTAGRAM, null, 2 * minute)), store.on(today))
    }

    @Test fun `an unknown app is left out, and an unknown section counts for the rest of its app`() = runTest {
        dao.rows.value = listOf(
            UsageRow(today, "bluesky", "", 1), UsageRow(today, "bluesky", "instagram_reels", 2), UsageRow(today, "INSTAGRAM", "", 4),
            UsageRow(today, "instagram", "", 10), UsageRow(today, "instagram", "instagram_notes", 20),
            UsageRow(today, "instagram", "youtube_shorts", 40), UsageRow(today, "instagram", "instagram_reels", 80),
            UsageRow(today - 1, "instagram", "instagram_notes", 160),
        )
        // One entry for each app and section, so nobody who looks one up misses the others.
        assertEquals(setOf(Use(today, INSTAGRAM, null, 70), Use(today, INSTAGRAM, INSTAGRAM_REELS, 80)), store.on(today))
        assertEquals(2, store.use(today, today).first().size)
        assertEquals(setOf(Use(today - 1, INSTAGRAM, null, 160)), store.on(today - 1))
    }

    @Test fun `all stretches of one call go to the database together`() = runTest {
        store.add(listOf(stretch(null), stretch(INSTAGRAM_REELS), stretch(null, app = YOUTUBE), stretch(null, at("2026-12-26T00:20"), hour)))
        assertEquals(1, dao.records.size)
        assertEquals(3 * minute + hour, dao.records.single().sumOf { it.millis })
    }

    @Test fun `a broken database throws, and trying again counts the time once`() = runTest {
        val flaky = object : FakeDao() {
            var broken = true
            private fun check() { if (broken) throw SQLException() }
            override suspend fun record(rows: List<UsageRow>, keep: Int) { check(); super.record(rows, keep) }
            override suspend fun clear() { check(); super.clear() }
        }
        val store = RoomUsageStore(flaky)
        val stretches = listOf(stretch(null), stretch(INSTAGRAM_REELS))
        assertWriteFails { store.add(stretches) }
        assertWriteFails { store.clear() }
        flaky.broken = false
        store.add(stretches)
        assertEquals(setOf(Use(today, INSTAGRAM, null, minute), Use(today, INSTAGRAM, INSTAGRAM_REELS, minute)), store.on(today))
    }

    private fun row(millis: Long) = listOf(UsageRow(today, "instagram", "", millis))

    @Test fun `watching keeps the last value when a later read fails`() = runTest {
        var broken = false
        val changes = MutableStateFlow(minute)
        val flaky = object : FakeDao() {
            override fun watch(first: Long, last: Long) = changes.map { if (broken) throw SQLException() else row(it) }
        }
        val seen = mutableListOf<Long>()
        backgroundScope.launch { RoomUsageStore(flaky).use(today, today).collect { seen += it.single().millis } }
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
            override fun watch(first: Long, last: Long) = flow { if (tries++ == 0) throw SQLException() else emit(row(minute)) }
        }
        assertEquals(listOf(Use(today, INSTAGRAM, null, minute)), RoomUsageStore(flaky).use(today, today).first())
    }
}
