package app.dimmer.data

import androidx.datastore.core.DataStore
import app.dimmer.core.engine.Target
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UnlockStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val minute = 60_000L
    private val app = Target.WholeApp(SocialApp.INSTAGRAM)
    private val reels = Target.Part(Section.INSTAGRAM_REELS)
    private val start = 1_780_000_000_000L

    private class MemoryStore<T>(initial: T) : DataStore<T> {
        val state = MutableStateFlow(initial)
        override val data: Flow<T> = state
        override suspend fun updateData(transform: suspend (t: T) -> T): T = transform(state.value).also { state.value = it }
    }

    /** A phone whose clock, boot count and running time can be changed. */
    private inner class Phone(private val scope: TestScope) {
        val saved = MemoryStore(SavedUnlocks())
        val clockChanged = MutableSharedFlow<Unit>()
        private var clockOffset = start
        private var bootedAt = -500 * minute
        private var boot = 3
        val wall get() = clockOffset + scope.testScheduler.currentTime
        val now get() = Moment(wall, scope.testScheduler.currentTime - bootedAt, boot)
        val store = DataStoreUnlockStore(saved, { now }, clockChanged)

        suspend fun moveClock(millis: Long) { clockOffset += millis; clockChanged.emit(Unit); scope.runCurrent() }
        fun reboot(clockMove: Long = 0) { boot++; bootedAt = scope.testScheduler.currentTime; clockOffset += clockMove }
        suspend fun live() = store.unlocks.first()
        fun watch(): List<Map<Target, Long>> = mutableListOf<Map<Target, Long>>().also { seen ->
            scope.backgroundScope.launch { store.unlocks.toList(seen) }
            scope.runCurrent()
        }
    }

    private fun phone(test: suspend TestScope.(Phone) -> Unit) = runTest { test(Phone(this)) }
    private fun TestScope.pass(millis: Long) { advanceTimeBy(millis); runCurrent() }

    @Test fun `an app and a section unlock separately`() = phone { p ->
        p.store.unlock(app, p.wall + 5 * minute)
        p.store.unlock(reels, p.wall + 15 * minute)
        assertEquals(mapOf(app to start + 5 * minute, reels to start + 15 * minute), p.live())
    }

    @Test fun `an expired unlock is never returned`() = phone { p ->
        p.store.unlock(app, p.wall + 5 * minute)
        p.store.unlock(reels, p.wall + 15 * minute)
        pass(5 * minute - 1)
        assertEquals(setOf(app, reels), p.live().keys)
        pass(1)
        assertEquals(setOf(reels), p.live().keys)
        pass(10 * minute)
        assertTrue(p.live().isEmpty())
    }

    @Test fun `someone watching sees it end on time`() = phone { p ->
        p.store.unlock(app, p.wall + 5 * minute)
        val seen = p.watch()
        pass(5 * minute - 1)
        assertEquals(listOf(mapOf(app to start + 5 * minute)), seen)
        pass(1)
        assertEquals(listOf(mapOf(app to start + 5 * minute), emptyMap()), seen)
    }

    @Test fun `an end that has already passed ends the unlock`() = phone { p ->
        p.store.unlock(app, p.wall - 1)
        assertTrue(p.live().isEmpty())
        p.store.unlock(app, p.wall + 5 * minute)
        p.store.unlock(app, p.wall)
        assertTrue(p.live().isEmpty())
    }

    @Test fun `the latest unlock replaces the one before`() = phone { p ->
        p.store.unlock(app, p.wall + 60 * minute)
        p.store.unlock(app, p.wall + 5 * minute)
        assertEquals(mapOf(app to start + 5 * minute), p.live())
    }

    @Test fun `no unlock is longer than the longest choice`() = phone { p ->
        p.store.unlock(app, Long.MAX_VALUE)
        assertEquals(mapOf(app to start + 60 * minute), p.live())
    }

    @Test fun `clear ends every unlock`() = phone { p ->
        p.store.unlock(app, p.wall + 5 * minute)
        p.store.clear()
        assertTrue(p.live().isEmpty())
    }

    // Clock changes. The value given out must always end the same real time after the unlock began.

    @Test fun `moving the clock back does not lengthen an unlock`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        val seen = p.watch()
        pass(20 * minute)
        p.moveClock(-600 * minute)
        assertEquals("ends 10 minutes from the new time", p.wall + 10 * minute, seen.last()[app])
        pass(10 * minute - 1)
        assertEquals(setOf<Target>(app), seen.last().keys)
        pass(1)
        assertTrue(seen.last().isEmpty())
    }

    @Test fun `moving the clock back many times does not lengthen an unlock`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        val seen = p.watch()
        repeat(29) { pass(minute); p.moveClock(-minute); assertEquals(setOf<Target>(app), seen.last().keys) }
        pass(minute)
        assertTrue(seen.last().isEmpty())
    }

    @Test fun `moving the clock forward does not cut an unlock short`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        pass(10 * minute)
        p.moveClock(600 * minute)
        assertEquals(mapOf(app to p.wall + 20 * minute), p.live())
    }

    // Restarts

    @Test fun `an unlock survives a restart and still ends on time`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        pass(10 * minute)
        p.reboot()
        pass(minute)
        assertEquals(mapOf(app to start + 30 * minute), p.live())
        pass(19 * minute)
        assertTrue(p.live().isEmpty())
    }

    @Test fun `restarting with the clock moved back ends the unlock`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        p.reboot(clockMove = -minute)
        assertTrue(p.live().isEmpty())
    }

    @Test fun `restarting and moving the clock back to the start gives no extra time`() = phone { p ->
        val began = testScheduler.currentTime
        p.store.unlock(app, p.wall + 30 * minute)
        val seen = p.watch()
        pass(20 * minute + 59_999)
        // Just after the restart the clock shows the last minute that was saved.
        p.reboot(clockMove = -59_999)
        val after = p.live()
        assertTrue("at most 30 minutes in total", after.getValue(app) - p.wall + (testScheduler.currentTime - began) <= 30 * minute)
        assertTrue(seen.isNotEmpty())
    }

    @Test fun `restarting again and again gives no extra time`() = phone { p ->
        p.store.unlock(app, p.wall + 30 * minute)
        p.watch()
        repeat(15) { pass(2 * minute); p.reboot(clockMove = -2 * minute); p.clockChanged.emit(Unit); runCurrent() }
        assertTrue(p.live().isEmpty())
    }

    // Saved data

    private fun <T> file(block: suspend (DataStore<SavedUnlocks>) -> T): T =
        withFileStore(folder.root.resolve("unlocks.json"), UnlocksSerializer, block)

    @Test fun `unlocks are saved to disk and read back`() {
        val now = Moment(start, 1_000, 3)
        file { DataStoreUnlockStore(it, { now }, MutableSharedFlow()).run { unlock(app, start + 5 * minute); unlock(reels, start + 15 * minute) } }
        val read = file { DataStoreUnlockStore(it, { now }, MutableSharedFlow()).unlocks.first() }
        assertEquals(mapOf(app to start + 5 * minute, reels to start + 15 * minute), read)
    }

    @Test fun `unlocks for unknown apps or with broken values are skipped and the rest kept`() {
        val good = """{"section":"instagram_reels","until":${start + 5 * minute},"remaining":${5 * minute},"wall":$start,"elapsed":1000,"boot":3}"""
        folder.root.resolve("unlocks.json").writeText(
            """{"unlocks":[{"app":"bluesky","until":1,"remaining":1,"wall":1,"elapsed":1,"boot":3},{"section":"instagram_notes"},
                {"app":"instagram","until":"x"},7,null,$good]}""",
        )
        assertEquals(setOf<Target>(reels), file { DataStoreUnlockStore(it, { Moment(start, 1_000, 3) }, MutableSharedFlow()).unlocks.first() }.keys)
    }

    @Test fun `corrupted unlocks mean nothing is unlocked`() {
        for (bad in listOf("", "{", "[]", "junk")) {
            folder.root.resolve("unlocks.json").writeText(bad)
            assertTrue(bad, file { DataStoreUnlockStore(it, { Moment(start, 1_000, 3) }, MutableSharedFlow()).unlocks.first() }.isEmpty())
        }
    }

    @Test fun `saved numbers cannot make an unlock longer than the longest choice`() {
        folder.root.resolve("unlocks.json").writeText(
            """{"unlocks":[{"app":"instagram","until":${Long.MAX_VALUE},"remaining":${Long.MAX_VALUE},"wall":${Long.MIN_VALUE},"elapsed":${Long.MIN_VALUE},"boot":3}]}""",
        )
        val live = file { DataStoreUnlockStore(it, { Moment(start, 1_000, 3) }, MutableSharedFlow()).unlocks.first() }
        assertTrue(live.toString(), live.values.all { it <= start + 60 * minute })
    }

    @Test fun `a full disk does not crash`() = runBlocking {
        val store = DataStoreUnlockStore(FailingWrites(SavedUnlocks()), { Moment(start, 0, 1) }, MutableSharedFlow())
        store.unlock(app, start + minute)
        store.clear()
        assertTrue(store.unlocks.first().isEmpty())
    }
}
