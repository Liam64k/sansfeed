package app.dimmer.ui.standin

import app.dimmer.core.engine.Target
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.data.SettingsStore
import app.dimmer.data.UnlockStore
import app.dimmer.data.UsageStore
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.SectionSupport
import app.dimmer.ui.UiServices
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

/**
 * Stand-ins until Tasks 2, 6 and 7 are merged. Everything is lost when the app stops. Delete this package at
 * merge and build [UiServices] from the real `AppGraph` in `MainActivity`.
 */
object StandIns {
    val services = UiServices(MemorySettings, NoUsage, NoUnlocks, IdleGreyscale, EverySection)

    private object MemorySettings : SettingsStore {
        override val settings = MutableStateFlow(DimmerSettings())
        override suspend fun update(transform: (DimmerSettings) -> DimmerSettings) = settings.update(transform)
    }

    private object NoUsage : UsageStore {
        override fun used(app: SocialApp, epochDay: Long): Flow<Long> = flowOf(0L)
        override suspend fun usedMillis(app: SocialApp, epochDay: Long): Long = 0L
        override suspend fun add(app: SocialApp, endMillis: Long, durationMillis: Long) = Unit
        override suspend fun clear() = Unit
    }

    private object NoUnlocks : UnlockStore {
        override val unlocks: Flow<Map<Target, Long>> = flowOf(emptyMap())
        override suspend fun unlock(targets: Set<Target>, durationMillis: Long) = Unit
        override suspend fun revoke(app: SocialApp) = Unit
        override suspend fun clear() = Unit
    }

    private object IdleGreyscale : Greyscale {
        override val availability: StateFlow<GreyscaleAvailability> = MutableStateFlow(GreyscaleAvailability.READY)
        override fun refresh() = Unit
        override fun set(enabled: Boolean) = Unit
        override fun recover() = Unit
    }

    /** Shows everything. "Not fully tested" is a guess taken from the design plan's list of detectable sections. */
    private object EverySection : SectionSupport {
        private val known = setOf(
            Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.YOUTUBE_SHORTS, Section.TIKTOK_FEED,
            Section.FACEBOOK_REELS,
        )
        override fun supports(section: Section) = true
        override fun isProven(section: Section) = section in known
    }
}
