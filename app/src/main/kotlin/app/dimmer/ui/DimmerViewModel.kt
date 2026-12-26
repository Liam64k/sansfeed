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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class DimmerViewModel(
    private val services: UiServices,
    private val phone: Phone,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val support: SectionSupport = services.support

    /** Null until the saved settings have been read. */
    val settings: StateFlow<DimmerSettings?> =
        services.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the phone has been asked which apps are installed. */
    private val asked = MutableStateFlow<PhoneFacts?>(null)
    val facts: StateFlow<PhoneFacts?> = combine(asked, services.greyscale.availability) { known, greyscale ->
        known?.copy(greyscale = greyscale)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Called each time the user comes back, because all of this can change in Android's own settings. */
    fun refresh() {
        services.greyscale.refresh()
        asked.value = asked.value?.copy(accessOn = phone.accessOn())
        viewModelScope.launch {
            asked.value = withContext(io) {
                val icons = phone.installedIcons()
                PhoneFacts(icons = icons, installed = icons.keys, accessOn = phone.accessOn())
            }
        }
    }

    fun usedToday(app: SocialApp): Flow<Long> = services.usage.used(app, LocalDate.now().toEpochDay())

    fun edit(app: SocialApp?, edit: Edit) = save { applyEdit(it, app, edit) }

    fun addApps(apps: Set<SocialApp>) = save { SettingsEdits.addApps(it, apps) }

    fun remove(app: SocialApp) = save(after = { services.unlocks.revoke(app) }) { SettingsEdits.removeApp(it, app) }

    fun putBack(app: SocialApp, old: AppSettings) = save { it.copy(apps = it.apps + (app to old)) }

    fun setPaused(paused: Boolean) = save { it.copy(enabled = !paused) }

    fun setTheme(mode: ThemeMode) = save { it.copy(theme = mode) }

    fun agree() = save { it.copy(accessibilityConsent = true) }

    fun finishSetup(apps: Set<SocialApp>, agreed: Boolean) = save {
        SettingsEdits.addApps(it, apps).copy(onboardingDone = true, accessibilityConsent = agreed)
    }

    fun removeData() = save(after = { services.usage.clear(); services.unlocks.clear() }) { DimmerSettings() }

    private fun save(after: suspend () -> Unit = {}, change: (DimmerSettings) -> DimmerSettings) {
        viewModelScope.launch {
            services.settings.update(change)
            after()
        }
    }
}
