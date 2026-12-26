package app.dimmer.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.data.SettingsStore
import app.dimmer.data.Stretch
import app.dimmer.data.UsageStore
import app.dimmer.data.Use
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PartKey
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.io.IOException
import java.time.LocalDate
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class DimmerViewModelTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private val dispatcher = UnconfinedTestDispatcher()
    private val log = mutableListOf<String>()
    private var failing = false
    private var usageFailing = false
    private var slow: CompletableDeferred<Unit>? = null

    private val start = DimmerSettings(apps = mapOf(SocialApp.INSTAGRAM to AppSettings()), onboardingDone = true)

    private val store = object : SettingsStore {
        val saved = MutableStateFlow(start)
        /** How often someone began to watch. */
        var watched = 0
        override val settings = saved.onStart { watched++ }
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
            log += "settings"
            slow?.await()
            if (failing) throw IOException("disk full")
            saved.value = transform(saved.value)
        }
    }
    private val usage = object : UsageStore {
        val saved = MutableStateFlow(emptyList<Use>())
        /** The first and last day of each question. */
        val asked = mutableListOf<Pair<Long, Long>>()
        override fun use(firstDay: Long, lastDay: Long): Flow<List<Use>> {
            asked += firstDay to lastDay
            return saved.map { all -> all.filter { it.epochDay in firstDay..lastDay } }
        }
        override suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean) = Unit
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
    }
    private var allowed = false
    private var refusing = false
    private var picturesPossible = true
    private var running = true
    private var switchedOn = true
    private fun <T> answer(value: T): T = if (refusing) throw SecurityException("service unavailable") else value
    private val phone = object : PhoneInfo {
        override fun installed() = answer(setOf(SocialApp.INSTAGRAM))
        override fun installedIcons(): Map<SocialApp, ImageBitmap> = throw IllegalStateException("no icon can be drawn")
        override fun accessOn() = answer(running)
        override fun accessSwitchedOn() = answer(switchedOn)
        override fun greyscaleAllowed() = answer(allowed)
        override fun messageMillis(millis: Long) = answer(millis)
        override fun clock24() = answer(true)
        override fun takesPictures() = answer(picturesPossible)
        override val now = MutableStateFlow(NOON)
    }

    private fun model(load: suspend () -> UiServices = { UiServices(store, usage, greyscale, support) }) =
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
        val model = model { gate.await(); UiServices(store, usage, greyscale, support) }
        assertNull(model.snapshot.value)
        gate.complete(Unit)
        assertNotNull(model.snapshot.value)
    }

    private val grey = Edit.Greyscale(GreyscaleMode.WHOLE_APP)

    private fun <T> TestScope.collected(flow: Flow<T>): List<T> =
        mutableListOf<T>().also { seen -> backgroundScope.launch(dispatcher) { flow.toList(seen) } }

    @Test fun `loading that fails says so after three seconds and can be retried`() = test {
        var tries = 0
        val model = model { if (++tries < 4) throw IOException("unreadable") else UiServices(store, usage, greyscale, support) }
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

    @Test fun `undo after adding the app again changes nothing`() = test {
        val model = model()
        model.remove("page", SocialApp.INSTAGRAM)
        val removal = model.removal.value!!
        model.addApps("add", setOf(SocialApp.INSTAGRAM))
        model.edit(SocialApp.INSTAGRAM, grey)
        val newer = model.snapshot.value!!.settings
        model.undo(removal)
        assertEquals(newer, model.snapshot.value!!.settings)
    }

    @Test fun `a removal can be undone for ten seconds, whatever happens to the screen`() = test {
        val model = model()
        model.edit(SocialApp.INSTAGRAM, grey)
        val before = model.snapshot.value!!.settings
        model.remove("page", SocialApp.INSTAGRAM)
        advanceTimeBy(9_900)
        val removal = model.removal.value!!
        model.undo(removal)
        assertEquals(before, model.snapshot.value!!.settings)
        assertNull(model.removal.value)
        // The time of the first one is over soon. It must not end the second.
        model.remove("opened again", SocialApp.INSTAGRAM)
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
        assertEquals(DimmerSettings(), store.saved.value)
        assertNull(offered)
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
        // Another page works, and this one is over although it can still be seen leaving.
        model.addApps("page", setOf(SocialApp.TIKTOK))
        assertEquals(1, done.size)
        model.addApps("another", setOf(SocialApp.TIKTOK))
        assertEquals(2, done.size)
    }

    @Test fun `a page works again after a save that failed`() = test {
        val model = model()
        val done = collected(model.done)
        failing = true
        model.addApps("page", setOf(SocialApp.YOUTUBE))
        assertTrue(done.isEmpty())
        failing = false
        model.addApps("page", setOf(SocialApp.YOUTUBE))
        assertEquals(listOf<Done>(Done.Added("page")), done)
    }

    @Test fun `a removal under way when all data is removed offers no undo`() = test {
        val model = model()
        slow = CompletableDeferred()
        model.remove("page", SocialApp.INSTAGRAM)
        model.removeData("settings")
        slow!!.complete(Unit)
        assertNull(model.removal.value)
        assertEquals(DimmerSettings(), store.saved.value)
    }

    // Schedules

    private val new = Schedule(DimmerViewModel.NEW_SCHEDULE, Weekday.entries.toSet(), sections = setOf(Section.INSTAGRAM_REELS))
    private val schedules get() = store.saved.value.schedules

    @Test fun `a new schedule gets an id that is free`() = test {
        val model = model()
        val done = collected(model.done)
        model.saveSchedule("one", new)
        model.saveSchedule("two", new.copy(greyscale = true))
        model.saveSchedule("three", new)
        assertEquals(listOf(1, 2, 3), schedules.map { it.id })
        assertEquals(new.copy(id = 2, greyscale = true), schedules[1])
        assertEquals(listOf<Done>(Done.ScheduleChanged("one"), Done.ScheduleChanged("two"), Done.ScheduleChanged("three")), done)
        model.removeSchedule("four", 2)
        assertEquals(listOf(1, 3), schedules.map { it.id })
        model.saveSchedule("five", new)
        assertEquals(setOf(1, 2, 3), schedules.map { it.id }.toSet())
    }

    @Test fun `saving a schedule again replaces it`() = test {
        val model = model()
        model.saveSchedule("one", new)
        model.saveSchedule("two", new)
        model.saveSchedule("three", schedules[0].copy(start = 60))
        assertEquals(listOf(60, 9 * 60), schedules.map { it.start })
    }

    @Test fun `a double tap on Save makes one schedule`() = test {
        val model = model()
        slow = CompletableDeferred()
        repeat(2) { model.saveSchedule("page", new) }
        slow!!.complete(Unit)
        assertEquals(1, schedules.size)
        // The page can still be tapped while it slides away.
        model.saveSchedule("page", new)
        assertEquals(1, schedules.size)
    }

    @Test fun `turning a schedule changes nothing else`() = test {
        val model = model()
        model.saveSchedule("one", new)
        model.saveSchedule("two", new)
        val done = collected(model.done)
        model.turnSchedule(1, false)
        assertEquals(listOf(new.copy(id = 1, enabled = false), new.copy(id = 2)), schedules)
        model.turnSchedule(1, true)
        assertEquals(listOf(new.copy(id = 1), new.copy(id = 2)), schedules)
        model.turnSchedule(7, false)
        assertEquals(listOf(new.copy(id = 1), new.copy(id = 2)), schedules)
        assertEquals("no page is left for it", 2, done.size)
    }

    @Test fun `a schedule that can't be saved, turned or deleted stays and says so`() = test {
        val model = model()
        model.saveSchedule("first", new)
        val before = schedules
        val problems = collected(model.problem)
        val done = collected(model.done)
        failing = true
        model.saveSchedule("page", new)
        model.turnSchedule(1, false)
        model.removeSchedule("page", 1)
        assertEquals(List(3) { Problem.NOT_SAVED }, problems)
        assertEquals(listOf<Done>(Done.ScheduleChanged("first")), done)
        assertEquals(before, model.snapshot.value!!.settings.schedules)
        failing = false
        model.removeSchedule("page", 1)
        assertTrue(schedules.isEmpty())
        assertEquals(Done.ScheduleChanged("page"), done.last())
    }

    // The clock

    @Test fun `a minute that passes only moves the time`() = test {
        val model = model()
        val seen = collected(model.snapshot)
        collected(model.usage)
        repeat(5) { phone.now.value = phone.now.value.plusMinutes(1) }
        assertEquals(NOON.plusMinutes(5), model.snapshot.value!!.phone.now)
        assertEquals(6, seen.size)
        assertEquals("settings are watched once", 1, store.watched)
        assertEquals("usage is read once", 1, usage.asked.size)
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
        model.edit(SocialApp.INSTAGRAM, grey)
        model.finishSetup("page", emptySet(), agreed = true)
        assertEquals(listOf(Problem.NOT_SAVED, Problem.NOT_SAVED), problems)
        assertTrue(done.isEmpty())
        assertEquals(start, model.snapshot.value!!.settings)
        // And the next one works.
        failing = false
        model.edit(SocialApp.INSTAGRAM, grey)
        assertEquals(GreyscaleMode.WHOLE_APP, model.snapshot.value!!.settings.apps.getValue(SocialApp.INSTAGRAM).greyscale)
        assertEquals(2, problems.size)
    }

    @Test fun `agreeing covers pictures, and they can be turned off alone`() = test {
        val model = model()
        fun consent() = model.snapshot.value!!.settings.let { it.accessibilityConsent to it.pictureConsent }
        model.finishSetup("later", emptySet(), agreed = false)
        assertEquals(false to null, consent())
        model.agree("page")
        assertEquals(true to true, consent())
        model.setPictures(false)
        assertEquals(true to false, consent())
    }

    @Test fun `a phone that can't take pictures leaves the question open`() = test {
        picturesPossible = false
        val model = model()
        model.agree("page")
        assertEquals(null, model.snapshot.value!!.settings.pictureConsent)
    }

    @Test fun `a mode turned off in Android is not mistaken for missing access`() = test {
        greyscale.availability.value = GreyscaleAvailability.NEEDS_ACCESS
        val model = model()
        assertEquals(GreyStatus.NEEDS_ACCESS, model.snapshot.value!!.phone.greyscale)
        allowed = true
        model.refresh()
        assertEquals(GreyStatus.MODE_OFF, model.snapshot.value!!.phone.greyscale)
        greyscale.availability.value = GreyscaleAvailability.NEEDS_SETUP
        assertEquals(GreyStatus.NEEDS_SETUP, model.snapshot.value!!.phone.greyscale)
        greyscale.availability.value = GreyscaleAvailability.NEEDS_COMPUTER
        assertEquals(GreyStatus.NEEDS_COMPUTER, model.snapshot.value!!.phone.greyscale)
        greyscale.availability.value = GreyscaleAvailability.READY
        assertEquals(GreyStatus.READY, model.snapshot.value!!.phone.greyscale)
    }

    @Test fun `a phone that refuses to answer doesn't crash the app`() = test {
        val model = model()
        assertEquals(Access.ON, model.snapshot.value!!.phone.access)
        refusing = true
        model.refresh()
        val facts = model.snapshot.value!!.phone
        assertEquals(false to emptySet<SocialApp>(), (facts.access == Access.ON) to facts.installed)
        refusing = false
        model.refresh()
        assertEquals(Access.ON, model.snapshot.value!!.phone.access)
    }

    @Test fun `a service that doesn't run gets ten seconds to come up`() = test {
        running = false
        val model = model()
        fun access() = model.snapshot.value!!.phone.access
        assertEquals(Access.STARTING, access())
        advanceTimeBy(9_500)
        assertEquals(Access.STARTING, access())
        advanceTimeBy(1_000)
        assertEquals(Access.STUCK, access())
        // Coming back changes nothing by itself.
        model.refresh()
        assertEquals(Access.STUCK, access())
        // Turned off and on again. It is noticed without leaving Dimmer.
        running = true
        advanceTimeBy(1_500)
        assertEquals(Access.ON, access())
        running = false
        switchedOn = false
        model.refresh()
        assertEquals(Access.OFF, access())
        switchedOn = true
        model.refresh()
        assertEquals(Access.STARTING, access())
    }

    @Test fun `Android's list names services in full or in short`() {
        val names = arrayOf("app.dimmer/app.dimmer.service.S", "app.dimmer/.service.S")
        names.forEach { assertTrue(isListed("a.b/.C:$it", *names)) }
        listOf(null, "", "a.b/.C", "app.dimmer.debug/app.dimmer.service.S").forEach { assertFalse(isListed(it, *names)) }
    }

    @Test fun `an app without an icon is still installed`() = test {
        val facts = model().snapshot.value!!.phone
        assertEquals(setOf(SocialApp.INSTAGRAM), facts.installed)
        assertTrue(facts.icons.isEmpty())
    }

    @Test fun `usage covers seven days and moves on at midnight`() = test {
        val model = model()
        val today = NOON.toLocalDate().toEpochDay()
        fun use(day: Long) = Use(day, SocialApp.INSTAGRAM, null, 60_000 * (100 + day - today))
        usage.saved.value = listOf(use(today - 7), use(today - 6), use(today))
        val seen = collected(model.usage)
        assertEquals(listOf(Used(today, listOf(use(today - 6), use(today)))), seen)
        phone.now.value = LocalDate.ofEpochDay(today + 1).atStartOfDay(NOON.zone)
        // The day it is for always comes with it, so yesterday never shows as today.
        assertEquals(Used(today + 1, listOf(use(today))), seen.last())
        assertEquals(2, seen.size)
        // New use shows at once.
        usage.saved.value += use(today + 1)
        assertEquals(Used(today + 1, listOf(use(today), use(today + 1))), seen.last())
        assertEquals(listOf(today - 6 to today, today - 5 to today + 1), usage.asked)
    }

    @Test fun `usage follows the date of a new time zone`() = test {
        val seen = collected(model().usage)
        phone.now.value = NOON.withZoneSameInstant(java.time.ZoneId.of("Pacific/Kiritimati"))
        assertEquals(listOf(NOON.toLocalDate().toEpochDay(), NOON.toLocalDate().toEpochDay() + 1), seen.map { it.today })
    }

    @Test fun `an edit reaches the section it is for`() = test {
        val model = model()
        model.edit(SocialApp.INSTAGRAM, Edit.Mode(PartKey.One(Section.INSTAGRAM_REELS_BUTTON), SectionMode.BLOCK))
        assertEquals(mapOf(Section.INSTAGRAM_REELS_BUTTON to SectionMode.BLOCK), store.saved.value.apps.getValue(SocialApp.INSTAGRAM).sections)
    }

    @Test fun `removing data empties the settings first, and only ends once everything else is gone`() = test {
        val model = model()
        val done = collected(model.done)
        model.removeData("page")
        assertEquals(listOf("settings", "clear usage", "settings"), log)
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
        assertEquals(DimmerSettings(removingData = true), store.saved.value)
        usageFailing = false
        model.removeData("page")
        assertEquals(1, done.size)
        assertEquals(DimmerSettings(), store.saved.value)
    }

    private companion object {
        val NOON: ZonedDateTime = ZonedDateTime.parse("2027-01-04T12:00:00Z[Europe/London]")
    }
}
