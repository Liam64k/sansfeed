package app.dimmer.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import java.time.ZoneId

/** What the interface stands on, in memory, so a test never touches the phone's own settings. */
class Fakes(private val saved: MutableStateFlow<DimmerSettings>, installed: Set<SocialApp>, @Volatile var accessOn: Boolean) {
    private val store = object : SettingsStore {
        override val settings = saved
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) = saved.update(transform)
    }
    /** Null while the saved time is still being read. */
    val usedMillis = MutableStateFlow<Long?>(0)

    private val unlocks = object : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) = Unit
        override suspend fun clear() = Unit
    }
    private val usage = object : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = usedMillis.filterNotNull()
        override suspend fun usedMillis(app: SocialApp, epochDay: Long) = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long, zone: ZoneId) = Unit
        override suspend fun clear() = Unit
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
        override fun installed() = installed
        override fun installedIcons() = installed.associateWith { ImageBitmap(8, 8) }
        override fun accessOn() = accessOn
        override fun greyscaleAllowed() = true
        override fun messageMillis(millis: Long) = millis
        override val today = MutableStateFlow(100L)
    }

    fun model(phone: PhoneInfo = this.phone) = DimmerViewModel(phone) { UiServices(store, usage, unlocks, greyscale, support) }
}
