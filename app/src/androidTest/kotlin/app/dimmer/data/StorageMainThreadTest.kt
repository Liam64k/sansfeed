package app.dimmer.data

import android.os.StrictMode
import android.os.strictmode.Violation
import app.dimmer.RealAppGraph
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.greyscale.ModeGreyscale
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
        val context = OwnFiles.create()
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
                    val usage = RoomUsageStore(UsageDatabase.open(context).usage())
                    usage.use(0, 1).first()
                    usage.add(listOf(Stretch(SocialApp.X, Section.X_HOME, 1_000_000, 1_000, ZoneOffset.UTC)))
                    usage.clear()
                    val settings = DataStoreSettingsStore(context)
                    settings.settings.first()
                    settings.update { it }
                    RealAppGraph(context, ModeGreyscale(context)).removeOldFiles()
                }
                delay(reportMillis)
            } finally {
                StrictMode.setThreadPolicy(before)
            }
        }
        assertEquals("", problems.joinToString("\n\n") { it.stackTraceToString() })
    }
}
