package app.dimmer.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.SettingsStore
import app.dimmer.data.Stretch
import app.dimmer.data.UsageStore
import app.dimmer.data.Use
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.time.ZonedDateTime

/** What the interface stands on, in memory, so a test never touches the phone's own settings. */
class Fakes(private val saved: MutableStateFlow<DimmerSettings>, installed: Set<SocialApp>, @Volatile var accessOn: Boolean) {
    private val store = object : SettingsStore {
        override val settings = saved
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) {
            if (failing) throw IOException("disk full")
            saved.update(transform)
        }
    }
    @Volatile var failing = false
    /** On in Android's settings, without a service that runs. */
    @Volatile var switchedOn = false
    /** A Monday. */
    val time = MutableStateFlow<ZonedDateTime>(ZonedDateTime.parse("2027-01-04T11:30:00Z[Europe/London]"))
    /** Null while the saved time is still being read. */
    val uses = MutableStateFlow<List<Use>?>(emptyList())

    private val usage = object : UsageStore {
        override fun use(firstDay: Long, lastDay: Long): Flow<List<Use>> =
            uses.filterNotNull().map { all -> all.filter { it.epochDay in firstDay..lastDay } }
        override suspend fun add(stretches: List<Stretch>, mayWrite: suspend (SocialApp) -> Boolean) = Unit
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
    }
    private val phone = object : PhoneInfo {
        override fun installed() = installed
        override fun installedIcons() = installed.associateWith { ImageBitmap(8, 8) }
        override fun accessOn() = accessOn
        override fun accessSwitchedOn() = accessOn || switchedOn
        override fun greyscaleAllowed() = true
        override fun messageMillis(millis: Long) = millis
        override fun clock24() = false
        override fun takesPictures() = true
        override val now = time
    }

    fun model(phone: PhoneInfo = this.phone) = DimmerViewModel(phone) { UiServices(store, usage, greyscale, support) }
}
