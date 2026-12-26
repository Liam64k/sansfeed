package app.dimmer.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.ui.standin.SettingsEdits
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.applyEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the screens draw from. */
data class Snapshot(val settings: DimmerSettings, val phone: PhoneFacts, val support: SectionSupport)

/** [load] may be slow: it runs in the background and [snapshot] stays null until it and the settings are ready. */
@OptIn(ExperimentalCoroutinesApi::class)
class DimmerViewModel(
    private val phone: PhoneInfo,
    private val background: CoroutineDispatcher = Dispatchers.Default,
    load: suspend () -> UiServices,
) : ViewModel() {
    private val services: Deferred<UiServices> = viewModelScope.async(background) { load() }

    /** What the phone answered last. Null until it has been asked. */
    private val asked = MutableStateFlow<PhoneFacts?>(null)

    val snapshot: StateFlow<Snapshot?> = flow {
        val s = services.await()
        emitAll(
            combine(s.settings.settings, asked.filterNotNull(), s.greyscale.availability) { settings, known, greyscale ->
                Snapshot(settings, known.copy(greyscale = greyscale), s.support)
            },
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val failures = Channel<Unit>(Channel.CONFLATED)
    /** One item each time a change couldn't be saved. The screens keep showing what really is saved. */
    val saveFailed: Flow<Unit> = failures.receiveAsFlow()

    /** Called each time the user comes back, because all of this can change in Android's own settings. */
    fun refresh() {
        asked.value = asked.value?.copy(accessOn = phone.accessOn())
        viewModelScope.launch {
            asked.value = withContext(background) {
                val icons = phone.installedIcons()
                PhoneFacts(icons = icons, installed = icons.keys, accessOn = phone.accessOn())
            }
            services.await().greyscale.refresh()
        }
    }

    /** Follows the calendar day, so it starts again at midnight and after a clock or time zone change. */
    fun usedToday(app: SocialApp): Flow<Long> = phone.today.flatMapLatest { day -> services.await().usage.used(app, day) }

    fun edit(app: SocialApp?, edit: Edit) = save { update { applyEdit(it, app, edit) } }

    fun addApps(apps: Set<SocialApp>, saved: () -> Unit) = save(saved) { update { SettingsEdits.addApps(it, apps) } }

    /** Unlocks go first. If they can't be, the app stays, so an old unlock never outlives a removed app. */
    fun remove(app: SocialApp, saved: () -> Unit) = save(saved) {
        unlocks.revoke(app)
        update { SettingsEdits.removeApp(it, app) }
    }

    fun putBack(app: SocialApp, old: AppSettings) = save { update { it.copy(apps = it.apps + (app to old)) } }

    fun setPaused(paused: Boolean) = save { update { it.copy(enabled = !paused) } }

    fun setTheme(mode: ThemeMode) = save { update { it.copy(theme = mode) } }

    fun agree(saved: () -> Unit) = save(saved) { update { it.copy(accessibilityConsent = true) } }

    fun finishSetup(apps: Set<SocialApp>, agreed: Boolean, saved: () -> Unit) = save(saved) {
        update { SettingsEdits.addApps(it, apps).copy(onboardingDone = true, accessibilityConsent = agreed) }
    }

    fun removeData(saved: () -> Unit) = save(saved) {
        unlocks.clear()
        usage.clear()
        update { DimmerSettings() }
    }

    private suspend fun UiServices.update(change: (DimmerSettings) -> DimmerSettings) = settings.update(change)

    /** [saved] runs only once everything is stored. */
    private fun save(saved: () -> Unit = {}, work: suspend UiServices.() -> Unit) {
        viewModelScope.launch {
            try {
                services.await().work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failures.trySend(Unit)
                return@launch
            }
            saved()
        }
    }
}
