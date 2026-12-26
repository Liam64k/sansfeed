package app.dimmer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.data.Use
import app.dimmer.data.UsageStore
import app.dimmer.data.removeAllData
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.applyEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Everything the screens draw from. */
data class Snapshot(val settings: DimmerSettings, val phone: PhoneFacts, val support: SectionSupport)

data class Used(val today: Long, val uses: List<Use>)

/** Something that was saved, for which the screens may have to move on. [page] is the page it was asked from. */
sealed interface Done {
    val page: String

    data class SetUp(override val page: String, val agreed: Boolean) : Done
    data class Added(override val page: String) : Done
    data class Removed(override val page: String) : Done
    data class ScheduleChanged(override val page: String) : Done
    data class DataRemoved(override val page: String) : Done
}

/** An app that was just removed and can still be put back. Two are never equal, even with the same settings. */
class Removal(val app: SocialApp, val old: AppSettings)

enum class Problem { NOT_SAVED, DATA_NOT_REMOVED }

enum class Loading {
    /** Usually over before anyone notices. */
    QUIET,
    FAILED,
    RETRYING,
}

/** [load] may be slow: it runs in the background and [snapshot] stays null until it and the settings are ready. */
@OptIn(ExperimentalCoroutinesApi::class)
class DimmerViewModel(
    private val phone: PhoneInfo,
    private val background: CoroutineDispatcher = Dispatchers.Default,
    private val load: suspend () -> UiServices,
) : ViewModel() {
    private val loadOnce = Mutex()
    private var loaded: UiServices? = null

    /** Tries again after a failure. */
    private suspend fun services(): UiServices = loadOnce.withLock {
        loaded ?: withContext(background) { load() }.also { loaded = it }
    }

    /** What the phone answered last. Null until it has been asked. */
    private val asked = MutableStateFlow<PhoneFacts?>(null)

    private val greyscaleAllowed = MutableStateFlow(false)

    private val attempt = MutableStateFlow(0)

    val snapshot: StateFlow<Snapshot?> = attempt.flatMapLatest {
        flow {
            val s = services()
            emitAll(
                combine(
                    s.settings.settings, asked.filterNotNull(), s.greyscale.availability, greyscaleAllowed, phone.now,
                ) { settings, known, greyscale, allowed, now ->
                    Snapshot(settings, known.copy(greyscale = statusOf(greyscale, allowed), now = now), s.support)
                },
            )
        }.retryWhen { _, failures ->
            // Waits twice as long each time, up to a minute. The Retry button starts over at once.
            delay((LOADING_MILLIS shl failures.coerceAtMost(5).toInt()).coerceAtMost(LONGEST_RETRY_MILLIS))
            true
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _loading = MutableStateFlow(Loading.QUIET)
    /** Matters only while [snapshot] is null. */
    val loading: StateFlow<Loading> = _loading.asStateFlow()

    init {
        failIfStillLoading()
    }

    fun retryLoading() {
        if (_loading.value != Loading.FAILED) return
        _loading.value = Loading.RETRYING
        attempt.value++
        refresh()
        failIfStillLoading()
    }

    private fun failIfStillLoading() {
        viewModelScope.launch {
            delay(LOADING_MILLIS)
            if (snapshot.value == null) _loading.value = Loading.FAILED
        }
    }

    private val problems = Channel<Problem>(Channel.CONFLATED)
    /** One item each time something couldn't be saved. The screens keep showing what really is saved. */
    val problem: Flow<Problem> = problems.receiveAsFlow()

    private val finished = Channel<Done>(Channel.UNLIMITED)
    /** Waits for whichever screen is there, so turning the phone during a save loses nothing. */
    val done: Flow<Done> = finished.receiveAsFlow()

    private val _removal = MutableStateFlow<Removal?>(null)
    /** Null once the time for Undo is over. Kept here, so turning the phone doesn't take it away. */
    val removal: StateFlow<Removal?> = _removal.asStateFlow()

    private fun offerUndo(removal: Removal) {
        _removal.value = removal
        viewModelScope.launch {
            delay(ask(UNDO_MILLIS) { messageMillis(UNDO_MILLIS) })
            endUndo(removal)
        }
    }

    /** Leaves a newer removal alone. True if [removal] could still be undone until now. */
    fun endUndo(removal: Removal): Boolean = _removal.compareAndSet(removal, null)

    /** For when putting it back would no longer be right. */
    fun endUndo() {
        _removal.value = null
    }

    fun undo(removal: Removal) {
        // A screen can still show one that is over.
        if (!endUndo(removal)) return
        save { update { SettingsEdits.putBack(it, removal.app, removal.old) } }
    }

    /** Called each time the user comes back, because all of this can change in Android's own settings. */
    fun refresh() {
        asked.value = asked.value?.copy(access = access())
        viewModelScope.launch {
            asked.value = withContext(background) {
                greyscaleAllowed.value = ask(false) { greyscaleAllowed() }
                PhoneFacts(
                    icons = ask(emptyMap()) { installedIcons() },
                    installed = ask(emptySet()) { installed() },
                    access = access(),
                    clock24 = ask(false) { clock24() },
                    takesPictures = picturesPossible(),
                )
            }
            waitForAccess()
            // A failure here shows up as settings that can't be loaded.
            servicesOrNull()?.greyscale?.refresh()
        }
    }

    /** Whether the time for the service to come up by itself is over. */
    private var gaveUp = false
    private var waiting: Job? = null

    private fun access(): Access = when {
        ask(false) { accessOn() } -> Access.ON
        !ask(false) { accessSwitchedOn() } -> Access.OFF
        gaveUp -> Access.STUCK
        else -> Access.STARTING
    }

    /** Android needs a moment to start the service, such as after an update. Main thread only. */
    private fun waitForAccess() {
        waiting?.cancel()
        waiting = viewModelScope.launch {
            repeat(STARTING_SECONDS) {
                if (showAccess()) return@launch
                delay(1_000)
            }
            gaveUp = true
            showAccess()
        }
    }

    /** True when there is nothing to wait for. */
    private fun showAccess(): Boolean {
        val access = access()
        val settled = access == Access.ON || access == Access.OFF
        if (settled) gaveUp = false
        asked.value = asked.value?.copy(access = access)
        return settled
    }

    /** Android can refuse a question, such as right after access was taken away. That must not end the app. */
    private fun <T> ask(otherwise: T, question: PhoneInfo.() -> T): T = try {
        phone.question()
    } catch (_: RuntimeException) {
        otherwise
    }

    private suspend fun servicesOrNull(): UiServices? = try {
        services()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /**
     * The use on the days that are kept, today last. Follows the calendar day, so it starts again at midnight and
     * after a clock or time zone change. Says nothing until it has been read, so coming back keeps what was there.
     */
    val usage: Flow<Used> = phone.now.map { it.toLocalDate().toEpochDay() }.distinctUntilChanged().flatMapLatest { day ->
        flow { emitAll(services().usage.use(day - UsageStore.KEEP_DAYS + 1, day).map { Used(day, it) }) }
    }

    fun edit(app: SocialApp?, edit: Edit) = save { update { applyEdit(it, app, edit, support::supports) } }

    fun addApps(page: String, apps: Set<SocialApp>) = submit(page) {
        update { SettingsEdits.addApps(it, apps, support::supports) }
        Done.Added(page)
    }

    fun remove(page: String, app: SocialApp) {
        val before = wipes
        submit(page) {
            var old: AppSettings? = null
            update {
                old = it.apps[app]
                SettingsEdits.removeApp(it, app)
            }
            old?.let {
                if (wipes == before) offerUndo(Removal(app, it))
                Done.Removed(page)
            }
        }
    }

    /** A schedule without an id of its own yet is a new one. */
    fun saveSchedule(page: String, schedule: Schedule) = submit(page) {
        update {
            SettingsEdits.putSchedule(it, if (schedule.id == NEW_SCHEDULE) schedule.copy(id = SettingsEdits.newScheduleId(it)) else schedule)
        }
        Done.ScheduleChanged(page)
    }

    fun removeSchedule(page: String, id: Int) = submit(page) {
        update { SettingsEdits.removeSchedule(it, id) }
        Done.ScheduleChanged(page)
    }

    fun turnSchedule(id: Int, on: Boolean) = save {
        update { s -> s.copy(schedules = s.schedules.map { if (it.id == id) it.copy(enabled = on) else it }) }
    }

    fun setPaused(paused: Boolean) = save { update { it.copy(enabled = !paused) } }

    fun setTheme(mode: ThemeMode) = save { update { it.copy(theme = mode) } }

    fun agree(page: String) = submit(page) {
        update { it.copy(accessibilityConsent = true, pictureConsent = agreedToPictures()) }
        null
    }

    private fun picturesPossible() = ask(false) { takesPictures() }

    /** Where nothing was said about pictures, it stays unanswered. */
    private fun agreedToPictures(): Boolean? = if (picturesPossible()) true else null

    fun setPictures(allowed: Boolean) = save { update { it.copy(pictureConsent = allowed) } }

    fun finishSetup(page: String, apps: Set<SocialApp>, agreed: Boolean) = submit(page) {
        update {
            SettingsEdits.addApps(it, apps, support::supports).copy(
                onboardingDone = true, accessibilityConsent = agreed, pictureConsent = if (agreed) agreedToPictures() else null,
            )
        }
        Done.SetUp(page, agreed)
    }

    /** How often all data was removed. An app removed before that can't be put back after it. Main thread only. */
    private var wipes = 0

    fun removeData(page: String) {
        wipes++
        endUndo()
        submit(page, Problem.DATA_NOT_REMOVED) {
            removeAllData(settings, usage)
            Done.DataRemoved(page)
        }
    }

    private suspend fun UiServices.update(change: (DimmerSettings) -> DimmerSettings) = settings.update(change)

    /**
     * Pages with a save under way, or that are over since one. A second tap does nothing there, also while the page
     * slides away. Main thread only.
     */
    private val saving = mutableSetOf<String>()

    /** For buttons that leave their page. What [work] returns is sent to [done] once everything is stored. */
    private fun submit(page: String, problem: Problem = Problem.NOT_SAVED, work: suspend UiServices.() -> Done?) {
        if (!saving.add(page)) return
        save(problem) {
            var over = false
            try {
                work()?.let { over = true; finished.trySend(it) }
            } finally {
                if (!over) saving -= page
            }
        }
    }

    private fun save(problem: Problem = Problem.NOT_SAVED, work: suspend UiServices.() -> Unit) {
        viewModelScope.launch {
            try {
                // Several steps, so closing the app must not stop halfway.
                withContext(NonCancellable) { services().work() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problems.trySend(problem)
            }
        }
    }

    companion object {
        /** The id of a schedule that isn't saved yet. */
        const val NEW_SCHEDULE = 0

        private const val LOADING_MILLIS = 3_000L
        private const val LONGEST_RETRY_MILLIS = 60_000L
        private const val STARTING_SECONDS = 10
        private const val UNDO_MILLIS = 10_000L

        private fun statusOf(availability: GreyscaleAvailability, allowed: Boolean): GreyStatus = when (availability) {
            GreyscaleAvailability.READY -> GreyStatus.READY
            GreyscaleAvailability.NEEDS_ACCESS -> if (allowed) GreyStatus.MODE_OFF else GreyStatus.NEEDS_ACCESS
            GreyscaleAvailability.NEEDS_SETUP -> GreyStatus.NEEDS_SETUP
            GreyscaleAvailability.NEEDS_COMPUTER -> GreyStatus.NEEDS_COMPUTER
            GreyscaleAvailability.UNSUPPORTED -> GreyStatus.UNSUPPORTED
        }
    }
}
