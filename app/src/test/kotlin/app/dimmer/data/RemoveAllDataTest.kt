package app.dimmer.data

import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZoneId

/** What is stored outlives [start], as it does when Dimmer's process is killed and starts again. */
class RemoveAllDataTest {
    private val used = DimmerSettings(
        apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true, accessibilityConsent = true, theme = ThemeMode.DARK,
    )
    private val saved = MutableStateFlow(used)
    private var hasUnlocks = true
    private var hasUsage = true
    private var usageFailing = false

    private class Killed : Error()
    /** The process ends right after this many more steps. */
    private var stepsLeft = Int.MAX_VALUE
    private fun stepDone() { if (--stepsLeft == 0) throw Killed() }

    private val stored = object : SettingsStore {
        override val settings: Flow<DimmerSettings> = saved
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
            saved.value = SettingsEdits.valid(transform(saved.value))
            stepDone()
        }
    }
    private val unlocks = object : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) = Unit
        override suspend fun clear() {
            hasUnlocks = false
            stepDone()
        }
    }
    private val usage = object : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = flowOf(0)
        override suspend fun usedMillis(app: SocialApp, epochDay: Long) = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId) = Unit
        override suspend fun clear() {
            if (usageFailing) throw IOException("disk full")
            hasUsage = false
            stepDone()
        }
    }

    private fun start(): SettingsStore {
        stepsLeft = Int.MAX_VALUE
        return RemovalFinishingSettings(stored, unlocks, usage)
    }

    private suspend fun removeAndStopAfter(steps: Int) {
        val settings = start()
        stepsLeft = steps
        val end = runCatching { removeAllData(settings, unlocks, usage) }.exceptionOrNull()
        assertTrue("stopped after $steps", end is Killed)
    }

    private fun assertAllGone(settings: DimmerSettings, message: String = "") {
        assertEquals(message, DimmerSettings(), settings)
        assertFalse("$message unlocks", hasUnlocks)
        assertFalse("$message usage", hasUsage)
    }

    @Test fun `a removal that isn't disturbed removes everything`() = runTest {
        val settings = start()
        removeAllData(settings, unlocks, usage)
        assertAllGone(settings.settings.first())
    }

    @Test fun `a removal stopped after any step is finished before the next start gives out settings`() = runTest {
        for (steps in 1..4) {
            saved.value = used
            hasUnlocks = true
            hasUsage = true
            removeAndStopAfter(steps)
            assertTrue("no apps after $steps", saved.value.apps.isEmpty())
            assertAllGone(start().settings.first(), "stopped after $steps")
        }
    }

    @Test fun `finishing can be stopped too`() = runTest {
        removeAndStopAfter(1)
        for (steps in 1..2) {
            val settings = start()
            stepsLeft = steps
            assertTrue(runCatching { settings.settings.first() }.exceptionOrNull() is Killed)
            assertTrue(saved.value.removingData)
        }
        assertAllGone(start().settings.first())
    }

    @Test fun `what can't be removed is an error, and is removed at the next start`() = runTest {
        usageFailing = true
        val settings = start()
        assertWriteFails { removeAllData(settings, unlocks, usage) }
        assertTrue(settings.settings.first().apps.isEmpty())
        // Still failing at the next start: Dimmer starts anyway, without any apps.
        assertEquals(DimmerSettings(removingData = true), start().settings.first())
        usageFailing = false
        assertAllGone(start().settings.first())
    }

    @Test fun `a new setup waits until the old data is gone, so a later start can't remove it`() = runTest {
        usageFailing = true
        val settings = start()
        assertWriteFails { removeAllData(settings, unlocks, usage) }
        assertWriteFails { settings.update { SettingsEdits.addApps(it, setOf(SocialApp.X)) { true }.copy(onboardingDone = true) } }
        assertTrue(saved.value.apps.isEmpty())
        usageFailing = false
        settings.update { SettingsEdits.addApps(it, setOf(SocialApp.X)) { true }.copy(onboardingDone = true) }
        assertFalse(hasUsage)
        val after = start().settings.first()
        assertEquals(setOf(SocialApp.X), after.apps.keys)
        assertTrue(after.onboardingDone)
        assertFalse(after.removingData)
    }

    @Test fun `without an unfinished removal nothing is touched`() = runTest {
        val settings = start()
        assertEquals(used, settings.settings.first())
        settings.update { it.copy(theme = ThemeMode.LIGHT) }
        assertEquals(used.copy(theme = ThemeMode.LIGHT), settings.settings.first())
        assertTrue(hasUnlocks && hasUsage)
    }

    @Test fun `several readers at the start all get the settings after the removal`() = runTest {
        removeAndStopAfter(1)
        val settings = start()
        val seen = mutableListOf<DimmerSettings>()
        repeat(3) { launch { seen += settings.settings.first() } }
        testScheduler.advanceUntilIdle()
        assertEquals(List(3) { DimmerSettings() }, seen)
        assertAllGone(saved.value)
    }
}
