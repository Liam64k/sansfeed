package app.dimmer.data

import androidx.datastore.core.DataStore
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockStoreTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(20)

    private val minute = 60_000L
    private val app = Target.WholeApp(SocialApp.INSTAGRAM)
    private val reels = Target.Part(Section.INSTAGRAM_REELS)
    private val limit = Target.PastLimit(SocialApp.INSTAGRAM, 20_812)
    private val youtube = Target.WholeApp(SocialApp.YOUTUBE)
    private val startWall = 1_780_000_000_000L
    private val startElapsed = 500 * minute

    private class MemoryStore(initial: SavedUnlocks = SavedUnlocks()) : DataStore<SavedUnlocks> {
        var writes = 0
        var slowness = 0L
        var broken = false
        private val state = MutableStateFlow(initial)
        override val data: Flow<SavedUnlocks> = state
        override suspend fun updateData(transform: suspend (t: SavedUnlocks) -> SavedUnlocks): SavedUnlocks {
            if (broken) throw IOException()
            delay(slowness)
            return transform(state.value).also { state.value = it; writes++ }
        }
    }

    /** A phone whose clock can be changed and which can be restarted. */
    private inner class Phone(private val scope: TestScope) {
        val saved = MemoryStore()
        var wallOffset = startWall
        private var bootedAt = -startElapsed
        private var boot = 3
        private val elapsed get() = scope.testScheduler.currentTime - bootedAt
        val store = DataStoreUnlockStore(saved, { Moment(wallOffset + scope.testScheduler.currentTime, elapsed, boot) })

        fun reboot(clockMove: Long = 0) { boot++; bootedAt = scope.testScheduler.currentTime; wallOffset += clockMove }
        /** Time left for each live unlock. */
        suspend fun left(): Map<Target, Long> = store.unlocks.first().mapValues { it.value - elapsed }
        fun watch(): List<Map<Target, Long>> = mutableListOf<Map<Target, Long>>().also { seen ->
            scope.backgroundScope.launch { store.unlocks.toList(seen) }
            scope.runCurrent()
        }
    }

    private fun phone(test: suspend TestScope.(Phone) -> Unit) = runTest { test(Phone(this)) }
    private fun TestScope.pass(millis: Long) { advanceTimeBy(millis); runCurrent() }

    @Test fun `end times are in time since the phone started`() = phone { p ->
        p.store.unlock(setOf(app), 5 * minute)
        assertEquals(mapOf(app to startElapsed + 5 * minute), p.store.unlocks.first())
    }

    @Test fun `targets are saved together and reach watchers together`() = phone { p ->
        val seen = p.watch()
        p.store.unlock(setOf(limit, app, reels), 5 * minute)
        runCurrent()
        assertEquals(listOf(emptySet(), setOf(limit, app, reels)), seen.map { it.keys })
        assertEquals(1, p.saved.writes)
    }

    @Test fun `an expired unlock is never returned`() = phone { p ->
        p.store.unlock(setOf(app), 5 * minute)
        p.store.unlock(setOf(reels), 15 * minute)
        pass(5 * minute - 1)
        assertEquals(mapOf(app to 1L, reels to 10 * minute + 1), p.left())
        pass(1)
        assertEquals(setOf(reels), p.left().keys)
        pass(10 * minute)
        assertTrue(p.left().isEmpty())
    }

    @Test fun `someone watching sees one end time and then the end`() = phone { p ->
        p.store.unlock(setOf(app), 5 * minute)
        val seen = p.watch()
        pass(5 * minute - 1)
        assertEquals(listOf(mapOf(app to startElapsed + 5 * minute)), seen)
        pass(1)
        assertEquals(listOf(mapOf(app to startElapsed + 5 * minute), emptyMap()), seen)
    }

    @Test fun `a length of zero or less changes nothing`() = phone { p ->
        p.store.unlock(setOf(app), 5 * minute)
        for (length in listOf(0, -1, Long.MIN_VALUE)) p.store.unlock(setOf(app, reels), length)
        assertEquals(mapOf(app to 5 * minute), p.left())
    }

    @Test fun `a new unlock never shortens a longer one`() = phone { p ->
        p.store.unlock(setOf(app), 60 * minute)
        pass(10 * minute)
        p.store.unlock(setOf(app, reels), 30 * minute)
        assertEquals(mapOf(app to 50 * minute, reels to 30 * minute), p.left())
        pass(25 * minute)
        p.store.unlock(setOf(app), 30 * minute)
        assertEquals("30 minutes is now longer than what was left", mapOf(app to 30 * minute, reels to 5 * minute), p.left())
    }

    @Test fun `an end time that cannot be real does not stand in the way of a new unlock`() = phone { p ->
        p.store.unlock(setOf(app), 60 * minute)
        p.wallOffset -= 600 * minute
        pass(50 * minute)
        p.store.unlock(setOf(app), 15 * minute)
        assertEquals("clock moved back", mapOf(app to 15 * minute), p.left())
        p.reboot(clockMove = -600 * minute)
        p.store.unlock(setOf(app), 5 * minute)
        assertEquals("clock moved back during a restart", mapOf(app to 5 * minute), p.left())
    }

    @Test fun `no unlock is longer than the longest choice`() = phone { p ->
        p.store.unlock(setOf(app), Long.MAX_VALUE)
        assertEquals(mapOf(app to 60 * minute), p.left())
    }

    @Test fun `two unlocks at the same moment are both kept`() = phone { p ->
        backgroundScope.launch { p.store.unlock(setOf(app), 5 * minute) }
        backgroundScope.launch { p.store.unlock(setOf(youtube), 5 * minute) }
        runCurrent()
        assertEquals(setOf(app, youtube), p.left().keys)
    }

    @Test fun `revoking an app ends all its unlocks and no others`() = phone { p ->
        p.store.unlock(setOf(app, reels, limit, youtube), 5 * minute)
        p.store.revoke(SocialApp.INSTAGRAM)
        assertEquals(setOf(youtube), p.left().keys)
    }

    @Test fun `clear ends every unlock`() = phone { p ->
        p.store.unlock(setOf(app, youtube), 5 * minute)
        p.store.clear()
        assertTrue(p.left().isEmpty())
    }

    // Clock changes

    @Test fun `changing the clock neither lengthens nor shortens an unlock`() = phone { p ->
        for (move in listOf(-600 * minute, 600 * minute)) {
            p.store.unlock(setOf(app), 30 * minute)
            pass(20 * minute)
            p.wallOffset += move
            assertEquals(mapOf(app to 10 * minute), p.left())
            pass(10 * minute)
            assertTrue(p.left().isEmpty())
        }
    }

    // Restarts

    @Test fun `an unlock survives a restart and still ends on time`() = phone { p ->
        p.store.unlock(setOf(app, reels, limit), 30 * minute)
        pass(10 * minute)
        p.reboot()
        pass(minute)
        assertEquals(mapOf(app to 19 * minute, reels to 19 * minute, limit to 19 * minute), p.left())
        pass(19 * minute)
        assertTrue(p.left().isEmpty())
    }

    @Test fun `the end time stays the same after a restart, also when the clock then changes`() = phone { p ->
        p.store.unlock(setOf(app), 30 * minute)
        pass(10 * minute)
        p.reboot()
        val seen = p.watch()
        pass(5 * minute)
        p.wallOffset -= 600 * minute
        pass(5 * minute)
        assertEquals(1, seen.size)
        assertEquals(mapOf(app to 10 * minute), p.left())
    }

    @Test fun `time spent switched off counts`() = phone { p ->
        p.store.unlock(setOf(app), 30 * minute)
        p.reboot(clockMove = 29 * minute)
        assertEquals(mapOf(app to minute), p.left())
        p.reboot(clockMove = minute)
        assertTrue(p.left().isEmpty())
    }

    @Test fun `restarting with the clock moved back ends the unlock`() = phone { p ->
        p.store.unlock(setOf(app), 30 * minute)
        p.reboot(clockMove = -1)
        assertTrue(p.left().isEmpty())
    }

    @Test fun `restarting and moving the clock back gives no extra time`() = phone { p ->
        p.store.unlock(setOf(app), 30 * minute)
        p.watch()
        pass(20 * minute + 59_999)
        // The earliest clock that still counts is the last saved one, 59.999 seconds ago.
        p.reboot(clockMove = -59_999)
        assertEquals("20:59.999 used and 9:00 left", mapOf(app to 9 * minute), p.left())
    }

    @Test fun `restarting again and again gives no extra time`() = phone { p ->
        p.store.unlock(setOf(app), 30 * minute)
        var used = 0L
        while (p.left().isNotEmpty()) {
            val watching = launch { p.store.unlocks.collect {} }
            pass(90_000)
            watching.cancel()
            used += 90_000
            p.reboot(clockMove = -30_000)
        }
        assertTrue("used $used", used <= 30 * minute)
    }

    // Saved data

    private val now = Moment(startWall, startElapsed, 3)
    private val file by lazy { folder.root.resolve("unlocks.json") }
    private fun <T> open(block: suspend (UnlockStore) -> T): T =
        withFileStore(file, UnlocksSerializer) { block(DataStoreUnlockStore(it, { now })) }

    @Test fun `every kind of unlock is saved to disk and read back`() {
        open { it.unlock(setOf(app, limit), 5 * minute); it.unlock(setOf(reels), 15 * minute) }
        assertEquals(
            mapOf(app to startElapsed + 5 * minute, limit to startElapsed + 5 * minute, reels to startElapsed + 15 * minute),
            open { it.unlocks.first() },
        )
    }

    private fun entry(target: String, remaining: Long = 5 * minute, wall: Long = startWall, elapsed: Long = startElapsed) =
        """{$target,"remaining":$remaining,"wall":$wall,"elapsed":$elapsed,"boot":3}"""

    @Test fun `unknown or broken unlocks are skipped and the rest kept`() {
        file.writeText(
            """{"unlocks":[${entry("\"app\":\"bluesky\"")},${entry("\"section\":\"instagram_notes\"")},
                {"app":"instagram","remaining":"x"},7,null,${entry("\"section\":\"instagram_reels\"")}]}""",
        )
        assertEquals(setOf<Target>(reels), open { it.unlocks.first() }.keys)
    }

    @Test fun `corrupted unlocks mean nothing is unlocked`() {
        for (bad in listOf("", "{", "[]", "junk", "{}", """{"unlocks":7}""")) {
            file.writeText(bad)
            assertTrue(bad, open { it.unlocks.first() }.isEmpty())
        }
    }

    @Test fun `saved numbers cannot make an unlock longer than the longest choice`() {
        val extremes = listOf(Long.MIN_VALUE, 0, Long.MAX_VALUE)
        for (remaining in extremes) for (wall in extremes) for (elapsed in extremes) {
            file.writeText("""{"unlocks":[${entry("\"app\":\"instagram\"", remaining, wall, elapsed)}]}""")
            val end = open { it.unlocks.first() }[app] ?: continue
            assertTrue("$remaining $wall $elapsed", end - startElapsed in 1..60 * minute)
        }
    }

    // Disk problems

    @Test fun `a failed save throws and unlocks nothing`() {
        val disk = TestDisk()
        withFileStore(file, UnlocksSerializer, disk) {
            val store = DataStoreUnlockStore(it, { now })
            store.unlock(setOf(youtube), minute)
            disk.full = true
            assertWriteFails { store.unlock(setOf(app), minute) }
            assertWriteFails { store.revoke(SocialApp.YOUTUBE) }
            assertWriteFails { store.clear() }
            assertEquals(setOf<Target>(youtube), store.unlocks.first().keys)
        }
    }

    @Test fun `failing to save the time left does not disturb someone watching`() = phone { p ->
        p.store.unlock(setOf(app), 5 * minute)
        val seen = p.watch()
        p.saved.broken = true
        pass(5 * minute)
        assertEquals(listOf(mapOf(app to startElapsed + 5 * minute), emptyMap()), seen)
    }

    @Test fun `a slow save does not lengthen an unlock`() = phone { p ->
        p.saved.slowness = 2 * minute
        p.store.unlock(setOf(app), 5 * minute)
        assertEquals(mapOf(app to 3 * minute), p.left())
        p.saved.slowness = 10 * minute
        p.store.unlock(setOf(reels), 5 * minute)
        assertTrue("over before it was saved", p.left().isEmpty())
    }

    @Test fun `an unlock that adds nothing works on a full disk`() {
        val disk = TestDisk()
        withFileStore(folder.root.resolve("unlocks.json"), UnlocksSerializer, disk) { data ->
            var elapsed = 0L
            val store = DataStoreUnlockStore(data) { Moment(startWall + elapsed, elapsed, 1) }
            store.unlock(setOf(reels), 30 * minute)
            elapsed += 1_000
            disk.full = true
            store.unlock(setOf(reels), 5 * minute)
            assertEquals(30 * minute, store.unlocks.first().getValue(reels))
        }
    }
}
