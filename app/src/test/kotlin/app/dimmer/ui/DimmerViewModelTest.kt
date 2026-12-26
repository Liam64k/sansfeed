package app.dimmer.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.engine.Target
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.state.Edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DimmerViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val log = mutableListOf<String>()
    private var failing = false

    private val start = DimmerSettings(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true)

    private val store = object : SettingsStore {
        override val settings = MutableStateFlow(start)
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
            log += "settings"
            if (failing) throw IOException("disk full")
            settings.value = transform(settings.value)
        }
    }
    private val unlocks = object : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) { log += "revoke ${app.name}" }
        override suspend fun clear() { log += "clear unlocks" }
    }
    private val usage = object : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = flowOf(epochDay * 1000)
        override suspend fun usedMillis(app: SocialApp, epochDay: Long) = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long) = Unit
        override suspend fun clear() { log += "clear usage" }
    }
    private val greyscale = object : Greyscale {
        override val availability = MutableStateFlow(GreyscaleAvailability.READY)
        override fun refresh() = Unit
        override fun set(enabled: Boolean) = Unit
        override fun recover() = Unit
    }
    private val support = object : SectionSupport {
        override fun supports(section: Section) = true
        override fun isProven(section: Section) = true
    }
    private val phone = object : PhoneInfo {
        override fun installedIcons(): Map<SocialApp, ImageBitmap> = emptyMap()
        override fun accessOn() = true
        override val today = MutableStateFlow(100L)
    }

    private fun model(load: suspend () -> UiServices = { UiServices(store, usage, unlocks, greyscale, support) }) =
        DimmerViewModel(phone, dispatcher, load).also { it.refresh() }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `nothing is shown until the services have loaded`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val model = model { gate.await(); UiServices(store, usage, unlocks, greyscale, support) }
        assertNull(model.snapshot.value)
        gate.complete(Unit)
        assertNotNull(model.snapshot.value)
    }

    @Test fun `removing an app revokes its unlocks first`() = runTest {
        val model = model()
        var saved = false
        model.remove(SocialApp.INSTAGRAM) { saved = true }
        assertEquals(listOf("revoke INSTAGRAM", "settings"), log)
        assertTrue(saved)
        assertTrue(model.snapshot.value!!.settings.apps.isEmpty())
    }

    @Test fun `a failed save says so and shows what is really saved`() = runTest {
        val model = model()
        val failures = mutableListOf<Unit>()
        backgroundScope.launch(dispatcher) { model.saveFailed.toList(failures) }
        failing = true
        var saved = false
        model.edit(SocialApp.INSTAGRAM, Edit.WaitBeforeOpening(true))
        model.finishSetup(emptySet(), agreed = true) { saved = true }
        assertEquals(2, failures.size)
        assertFalse(saved)
        assertEquals(start, model.snapshot.value!!.settings)
        // And the next one works.
        failing = false
        model.edit(SocialApp.INSTAGRAM, Edit.WaitBeforeOpening(true))
        assertTrue(model.snapshot.value!!.settings.apps.getValue(SocialApp.INSTAGRAM).waitBeforeOpening)
        assertEquals(2, failures.size)
    }

    @Test fun `used today follows the calendar day`() = runTest {
        val model = model()
        val seen = mutableListOf<Long>()
        backgroundScope.launch(dispatcher) { model.usedToday(SocialApp.INSTAGRAM).toList(seen) }
        phone.today.value = 101L
        assertEquals(listOf(100_000L, 101_000L), seen)
    }

    @Test fun `removing data clears everything`() = runTest {
        val model = model()
        model.removeData {}
        assertEquals(listOf("clear unlocks", "clear usage", "settings"), log)
        assertEquals(DimmerSettings(), model.snapshot.value!!.settings)
    }
}
