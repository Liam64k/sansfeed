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
import app.dimmer.ui.state.GreyStatus
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.IOException
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class DimmerViewModelTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private val dispatcher = UnconfinedTestDispatcher()
    private val log = mutableListOf<String>()
    private var failing = false
    private var unlocksFailing = false
    private var usageFailing = false
    private var slow: CompletableDeferred<Unit>? = null
    /** Holds up the revoking that follows once an app is gone. */
    private var slowRevoke: CompletableDeferred<Unit>? = null

    private val start = DimmerSettings(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true)

    private val store = object : SettingsStore {
        override val settings = MutableStateFlow(start)
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
            log += "settings"
            slow?.await()
            if (failing) throw IOException("disk full")
            settings.value = transform(settings.value)
        }
    }
    private val unlocks = object : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) {
            log += "revoke ${app.name}"
            if (unlocksFailing) throw IOException("disk full")
            if (app !in store.settings.value.apps) slowRevoke?.await()
        }
        override suspend fun clear() { log += "clear unlocks" }
    }
    private val usage = object : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = flowOf(epochDay * 1000)
        override suspend fun usedMillis(app: SocialApp, epochDay: Long) = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId) = Unit
        override suspend fun clear() {
            log += "clear usage"
            if (usageFailing) throw IOException("disk full")
        }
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
    private var allowed = false
    private var refusing = false
    private fun <T> answer(value: T): T = if (refusing) throw SecurityException("service unavailable") else value
    private val phone = object : PhoneInfo {
        override fun installed() = answer(setOf(SocialApp.INSTAGRAM))
        override fun installedIcons(): Map<SocialApp, ImageBitmap> = throw IllegalStateException("no icon can be drawn")
        override fun accessOn() = answer(true)
        override fun greyscaleAllowed() = answer(allowed)
        override fun messageMillis(millis: Long) = answer(millis)
        override val today = MutableStateFlow(100L)
    }

    private fun model(load: suspend () -> UiServices = { UiServices(store, usage, unlocks, greyscale, support) }) =
        DimmerViewModel(phone, dispatcher, load).also { it.refresh(); models += it }

    private val models = mutableListOf<DimmerViewModel>()

    /** Ends every model before `runTest` waits for what is left, because a model that keeps retrying never ends. */
    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            body()
        } finally {
            models.forEach { it.viewModelScope.cancel() }
        }
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `nothing is shown until the services have loaded`() = test {
        val gate = CompletableDeferred<Unit>()
        val model = model { gate.await(); UiServices(store, usage, unlocks, greyscale, support) }
        assertNull(model.snapshot.value)
        gate.complete(Unit)
        assertNotNull(model.snapshot.value)
    }

    private fun <T> TestScope.collected(flow: Flow<T>): List<T> =
        mutableListOf<T>().also { seen -> backgroundScope.launch(dispatcher) { flow.toList(seen) } }

    @Test fun `loading that fails says so after three seconds and can be retried`() = test {
        var tries = 0
        val model = model { if (++tries < 4) throw IOException("unreadable") else UiServices(store, usage, unlocks, greyscale, support) }
        advanceTimeBy(2_900)
        assertEquals(Loading.QUIET, model.loading.value)
        advanceTimeBy(200)
        assertEquals(Loading.FAILED, model.loading.value)
        assertNull(model.snapshot.value)
        tries = 3
        model.retryLoading()
        assertNotNull(model.snapshot.value)
        assertEquals(start, model.snapshot.value!!.settings)
    }

    @Test fun `a store that keeps failing is asked less and less often`() = test {
        var tries = 0
        model { tries++; throw IOException("unreadable") }
        advanceTimeBy(60_000)
        assertTrue("$tries in the first minute", tries <= 8)
        val before = tries
        advanceTimeBy(600_000)
        assertTrue("${tries - before} in ten more minutes", tries - before <= 11)
    }

    @Test fun `a retry that doesn't help offers itself again`() = test {
        val model = model { throw IOException("unreadable") }
        advanceTimeBy(3_100)
        model.retryLoading()
        assertEquals(Loading.RETRYING, model.loading.value)
        advanceTimeBy(3_100)
        assertEquals(Loading.FAILED, model.loading.value)
    }

    @Test fun `removing an app revokes its unlocks before and after`() = test {
        val model = model()
        val done = collected(model.done)
        model.remove("page", SocialApp.INSTAGRAM)
        assertEquals(listOf("revoke INSTAGRAM", "settings", "revoke INSTAGRAM"), log)
        assertEquals(listOf<Done>(Done.Removed("page")), done)
        assertTrue(model.snapshot.value!!.settings.apps.isEmpty())
    }

    @Test fun `an app whose unlocks can't be revoked stays`() = test {
        val model = model()
        val done = collected(model.done)
        val problems = collected(model.problem)
        unlocksFailing = true
        model.remove("page", SocialApp.INSTAGRAM)
        assertEquals(start, model.snapshot.value!!.settings)
        assertEquals(listOf(Problem.NOT_SAVED), problems)
        assertTrue(done.isEmpty())
    }

    @Test fun `undo after adding the app again changes nothing`() = test {
        val model = model()
        model.remove("page", SocialApp.INSTAGRAM)
        val removal = model.removal.value!!
        model.addApps("add", setOf(SocialApp.INSTAGRAM))
        model.edit(SocialApp.INSTAGRAM, Edit.WaitSeconds(45))
        val newer = model.snapshot.value!!.settings
        model.undo(removal)
        assertEquals(newer, model.snapshot.value!!.settings)
    }

    @Test fun `a removal can be undone for ten seconds, whatever happens to the screen`() = test {
        val model = model()
        model.edit(SocialApp.INSTAGRAM, Edit.WaitSeconds(45))
        val before = model.snapshot.value!!.settings
        model.remove("page", SocialApp.INSTAGRAM)
        advanceTimeBy(9_900)
        val removal = model.removal.value!!
        model.undo(removal)
        assertEquals(before, model.snapshot.value!!.settings)
        assertNull(model.removal.value)
        // The time of the first one is over soon. It must not end the second.
        model.remove("page", SocialApp.INSTAGRAM)
        advanceTimeBy(5_000)
        assertNotNull(model.removal.value)
        advanceTimeBy(5_100)
        assertNull(model.removal.value)
        assertTrue(model.snapshot.value!!.settings.apps.isEmpty())
    }

    @Test fun `removing all data ends undo before anything is saved`() = test {
        val model = model()
        model.remove("page", SocialApp.INSTAGRAM)
        val removal = model.removal.value!!
        slow = CompletableDeferred()
        model.removeData("settings")
        // Still on a screen that hasn't been drawn again.
        val offered = model.removal.value
        model.undo(removal)
        slow!!.complete(Unit)
        assertEquals(DimmerSettings(), store.settings.value)
        assertNull(offered)
    }

    @Test fun `a removal that ends after all data was removed offers no undo`() = test {
        val model = model()
        slowRevoke = CompletableDeferred()
        model.remove("page", SocialApp.INSTAGRAM)
        model.removeData("settings")
        slowRevoke!!.complete(Unit)
        assertNull(model.removal.value)
    }

    @Test fun `a removal that failed offers no undo`() = test {
        val model = model()
        failing = true
        model.remove("page", SocialApp.INSTAGRAM)
        assertNull(model.removal.value)
    }

    @Test fun `a second tap during a slow save does nothing`() = test {
        val model = model()
        val done = collected(model.done)
        slow = CompletableDeferred()
        repeat(2) { model.addApps("page", setOf(SocialApp.YOUTUBE)) }
        assertTrue(done.isEmpty())
        slow!!.complete(Unit)
        assertEquals(listOf<Done>(Done.Added("page")), done)
        assertEquals(listOf("settings"), log)
        // The page works again afterwards.
        model.addApps("page", setOf(SocialApp.TIKTOK))
        assertEquals(2, done.size)
    }

    @Test fun `what finished while no screen was there is told to the next one`() = test {
        val model = model()
        model.addApps("page", setOf(SocialApp.YOUTUBE))
        assertEquals(listOf<Done>(Done.Added("page")), collected(model.done))
    }

    @Test fun `a failed save says so and shows what is really saved`() = test {
        val model = model()
        val problems = collected(model.problem)
        val done = collected(model.done)
        failing = true
        model.edit(SocialApp.INSTAGRAM, Edit.WaitBeforeOpening(true))
        model.finishSetup("page", emptySet(), agreed = true)
        assertEquals(listOf(Problem.NOT_SAVED, Problem.NOT_SAVED), problems)
        assertTrue(done.isEmpty())
        assertEquals(start, model.snapshot.value!!.settings)
        // And the next one works.
        failing = false
        model.edit(SocialApp.INSTAGRAM, Edit.WaitBeforeOpening(true))
        assertTrue(model.snapshot.value!!.settings.apps.getValue(SocialApp.INSTAGRAM).waitBeforeOpening)
        assertEquals(2, problems.size)
    }

    @Test fun `a mode turned off in Android is not mistaken for missing access`() = test {
        greyscale.availability.value = GreyscaleAvailability.NEEDS_ACCESS
        val model = model()
        assertEquals(GreyStatus.NEEDS_ACCESS, model.snapshot.value!!.phone.greyscale)
        allowed = true
        model.refresh()
        assertEquals(GreyStatus.MODE_OFF, model.snapshot.value!!.phone.greyscale)
        greyscale.availability.value = GreyscaleAvailability.READY
        assertEquals(GreyStatus.READY, model.snapshot.value!!.phone.greyscale)
    }

    @Test fun `a phone that refuses to answer doesn't crash the app`() = test {
        val model = model()
        assertTrue(model.snapshot.value!!.phone.accessOn)
        refusing = true
        model.refresh()
        val facts = model.snapshot.value!!.phone
        assertEquals(false to emptySet<SocialApp>(), facts.accessOn to facts.installed)
        refusing = false
        model.refresh()
        assertTrue(model.snapshot.value!!.phone.accessOn)
    }

    @Test fun `an app without an icon is still installed`() = test {
        val facts = model().snapshot.value!!.phone
        assertEquals(setOf(SocialApp.INSTAGRAM), facts.installed)
        assertTrue(facts.icons.isEmpty())
    }

    @Test fun `used today follows the calendar day`() = test {
        val model = model()
        val seen = mutableListOf<Long?>()
        backgroundScope.launch(dispatcher) { model.usedToday(SocialApp.INSTAGRAM).toList(seen) }
        phone.today.value = 101L
        // Nothing is known about a day until its own number is there.
        assertEquals(listOf(null, 100_000L, null, 101_000L), seen)
    }

    @Test fun `removing data empties the settings first, and only ends once everything else is gone`() = test {
        val model = model()
        val done = collected(model.done)
        model.removeData("page")
        assertEquals(listOf("settings", "clear unlocks", "clear usage", "settings"), log)
        assertEquals(DimmerSettings(), model.snapshot.value!!.settings)
        assertEquals(listOf<Done>(Done.DataRemoved("page")), done)
    }

    @Test fun `data that couldn't all be removed says so and can be removed again`() = test {
        val model = model()
        val problems = collected(model.problem)
        val done = collected(model.done)
        usageFailing = true
        model.removeData("page")
        assertEquals(listOf(Problem.DATA_NOT_REMOVED), problems)
        assertTrue(done.isEmpty())
        assertEquals(DimmerSettings(removingData = true), store.settings.value)
        usageFailing = false
        model.removeData("page")
        assertEquals(1, done.size)
        assertEquals(DimmerSettings(), store.settings.value)
    }
}
