package app.dimmer.data

import androidx.datastore.core.DataStoreFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

/** Runs the real queries and files on a phone. The rules themselves are tested on the PC. */
class StorageDeviceTest {
    private val supports = RuleSet.bundled()::supports

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, UsageDatabase::class.java).build()
    private val usage = RoomUsageStore(database.usage())
    private val day = 24 * 60 * 60 * 1000L

    @After fun close() = database.close()

    @Test fun useAddsUpSplitsAndIsPruned() = runBlocking<Unit> {
        val app = SocialApp.INSTAGRAM
        for (date in 100L..109L) usage.add(app, date * day + 5_000, 5_000, ZoneOffset.UTC)
        usage.add(app, 109 * day + 9_000, 1_000, ZoneOffset.UTC)
        usage.add(app, 110 * day + 1_000, 3_000, ZoneOffset.UTC)
        assertEquals(0L, usage.usedMillis(app, 103))
        assertEquals(5_000L, usage.usedMillis(app, 104))
        assertEquals(8_000L, usage.usedMillis(app, 109))
        assertEquals(1_000L, usage.used(app, 110).first())
        assertEquals(0L, usage.usedMillis(SocialApp.YOUTUBE, 110))
        usage.clear()
        assertEquals(0L, usage.used(app, 110).first())
    }

    /** The file phones use, damaged. It must give the defaults, never hang, and be replaced by the next save. */
    @Test fun damagedSettingsAreReplaced() = runBlocking<Unit> {
        val file = File(context.cacheDir, "damaged.json")
        for (bad in listOf("", "{", "not json", "[]")) {
            file.writeText(bad)
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val data = DataStoreFactory.create(SettingsSerializer, defaultsWhenCorrupted(SettingsSerializer), scope = scope) { file }
            val store = DataStoreSettingsStore(data)
            withTimeout(5_000) {
                assertEquals(DimmerSettings(), store.settings.first())
                store.update { it.copy(onboardingDone = true) }
                assertTrue(store.settings.first().onboardingDone)
            }
            scope.coroutineContext.job.cancelAndJoin()
            assertTrue("\"onboardingDone\":true" in file.readText())
        }
        file.delete()
    }

    @Test fun settingsAndUnlocksAreSaved() = runBlocking<Unit> {
        val settings = DataStoreSettingsStore(context)
        settings.update { SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.TIKTOK), supports) }
        assertEquals(setOf(SocialApp.TIKTOK), DataStoreSettingsStore(context).settings.first().apps.keys)
        settings.update { DimmerSettings() }

        val unlocks = DataStoreUnlockStore(context)
        val target = Target.PastLimit(SocialApp.TIKTOK, 20_000)
        val before = android.os.SystemClock.elapsedRealtime()
        unlocks.unlock(setOf(target), 60_000)
        val end = DataStoreUnlockStore(context).unlocks.first().getValue(target)
        assertTrue(end - before in 60_000..70_000)
        unlocks.clear()
        assertTrue(unlocks.unlocks.first().isEmpty())
    }
}
