package app.dimmer.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Runs the real queries and files on a phone. The rules themselves are tested on the PC. */
class StorageDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, UsageDatabase::class.java).build()
    private val usage = RoomUsageStore(database.usage()) { ZoneOffset.UTC }
    private val day = 24 * 60 * 60 * 1000L

    @After fun close() = database.close()

    @Test fun useAddsUpSplitsAndIsPruned() = runBlocking {
        val app = SocialApp.INSTAGRAM
        for (date in 100L..109L) usage.add(app, date * day + 5_000, 5_000)
        usage.add(app, 109 * day + 9_000, 1_000)
        usage.add(app, 110 * day + 1_000, 3_000)
        assertEquals(0L, usage.usedMillis(app, 103))
        assertEquals(5_000L, usage.usedMillis(app, 104))
        assertEquals(8_000L, usage.usedMillis(app, 109))
        assertEquals(1_000L, usage.used(app, 110).first())
        assertEquals(0L, usage.usedMillis(SocialApp.YOUTUBE, 110))
        usage.clear()
        assertEquals(0L, usage.used(app, 110).first())
    }

    @Test fun settingsAndUnlocksAreSaved() = runBlocking {
        val settings = DataStoreSettingsStore(context)
        settings.update { SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.TIKTOK)) }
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
