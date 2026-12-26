package app.dimmer.data

import android.os.StrictMode
import android.os.strictmode.Violation
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList

/** Run this class on its own, so its calls are the first ones and open every file. */
class StorageMainThreadTest {
    /** Android reports disk use only after the running main-thread task has ended. */
    private val reportMillis = 200L

    @Test fun firstCallsFromTheMainThreadDoNotTouchTheDiskThere() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val problems = CopyOnWriteArrayList<Violation>()
        withContext(Dispatchers.Main) {
            val before = StrictMode.getThreadPolicy()
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                    .penaltyListener(Runnable::run) { problems += it }.build(),
            )
            try {
                File(context.cacheDir, "deliberate").apply { writeText("x"); delete() }
                delay(reportMillis)
                assertTrue("the detector works", problems.isNotEmpty())
                problems.clear()
                withTimeout(20_000) {
                    val usage = RoomUsageStore(context)
                    usage.usedMillis(SocialApp.X, 1)
                    usage.used(SocialApp.X, 1).first()
                    usage.add(SocialApp.X, 1_000_000, 1_000, ZoneOffset.UTC)
                    usage.clear()
                    val settings = DataStoreSettingsStore(context)
                    settings.settings.first()
                    settings.update { it }
                    val unlocks = DataStoreUnlockStore(context)
                    unlocks.unlocks.first()
                    unlocks.unlock(emptySet(), 1)
                    unlocks.revoke(SocialApp.X)
                    unlocks.clear()
                }
                delay(reportMillis)
            } finally {
                StrictMode.setThreadPolicy(before)
            }
        }
        assertEquals("", problems.joinToString("\n\n") { it.stackTraceToString() })
    }
}
