package app.dimmer.data

import android.os.StrictMode
import android.os.strictmode.Violation
import androidx.test.platform.app.InstrumentationRegistry
import app.dimmer.core.model.SocialApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Run this class on its own, so its calls are the first ones and open every file. */
class StorageMainThreadTest {
    @Test fun firstCallsFromTheMainThreadDoNotTouchTheDiskThere() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val problems = CopyOnWriteArrayList<Violation>()
        withContext(Dispatchers.Main) {
            val before = StrictMode.getThreadPolicy()
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                    .penaltyListener(Runnable::run) { problems += it }.build(),
            )
            try {
                withTimeout(20_000) {
                    val usage = RoomUsageStore(context)
                    usage.usedMillis(SocialApp.X, 1)
                    usage.used(SocialApp.X, 1).first()
                    usage.add(SocialApp.X, 1_000_000, 1_000)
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
            } finally {
                StrictMode.setThreadPolicy(before)
            }
        }
        assertEquals("", problems.joinToString("\n\n") { it.stackTraceToString() })
    }
}
