package app.dimmer.ui.standin

import android.content.Context
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.DataStoreSettingsStore
import app.dimmer.data.DataStoreUnlockStore
import app.dimmer.data.RoomUsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.UiServices
import app.dimmer.ui.asSupport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Real storage and rules, but a stand-in for greyscale until Task 6 is merged. Delete this package at merge and
 * take the services from the app graph in `MainActivity`.
 */
object StandIns {
    fun services(context: Context) = UiServices(
        settings = DataStoreSettingsStore(context),
        usage = RoomUsageStore(context),
        unlocks = DataStoreUnlockStore(context),
        greyscale = IdleGreyscale,
        support = RuleSet.bundled().asSupport(),
    )

    private object IdleGreyscale : Greyscale {
        override val availability: StateFlow<GreyscaleAvailability> = MutableStateFlow(GreyscaleAvailability.READY)
        override fun refresh() = Unit
        override fun set(enabled: Boolean) = Unit
        override fun recover() = Unit
    }
}
