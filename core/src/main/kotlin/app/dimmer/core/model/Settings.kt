package app.dimmer.core.model

import kotlinx.serialization.Serializable

@Serializable enum class SectionMode { ALLOW, WAIT, BLOCK }

@Serializable enum class GreyscaleMode { OFF, WHOLE_APP, SHORT_VIDEOS }

@Serializable enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Everything the user can choose for one app. Sections missing from [sections] are allowed. */
@Serializable
data class AppSettings(
    val sections: Map<Section, SectionMode> = emptyMap(),
    val waitBeforeOpening: Boolean = false,
    val waitSeconds: Int = DEFAULT_WAIT_SECONDS,
    val unlockMinutes: Int = DEFAULT_UNLOCK_MINUTES,
    val greyscale: GreyscaleMode = GreyscaleMode.OFF,
    /** Null means no limit. */
    val dailyLimitMinutes: Int? = null,
) {
    fun modeOf(section: Section): SectionMode = sections[section] ?: SectionMode.ALLOW

    companion object {
        const val DEFAULT_WAIT_SECONDS = 10
        const val DEFAULT_UNLOCK_MINUTES = 30
        val WAIT_SECONDS_CHOICES = listOf(5, 10, 15, 20, 30, 45, 60)
        val UNLOCK_MINUTES_CHOICES = listOf(5, 15, 30, 60)
        val DAILY_LIMIT_CHOICES: List<Int?> = listOf(null, 15, 30, 45, 60, 90, 120, 180, 240)
    }
}

/** All saved settings. Only apps in [apps] are controlled. */
@Serializable
data class DimmerSettings(
    val apps: Map<SocialApp, AppSettings> = emptyMap(),
    /** False when the user has paused Dimmer everywhere. */
    val enabled: Boolean = true,
    val onboardingDone: Boolean = false,
    val accessibilityConsent: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** The saved file was damaged and these settings replaced it. Until setup is finished, so that can be explained. */
    val resetAfterDamage: Boolean = false,
    /** "Remove all data" has begun and not everything is gone yet. There is nothing else in the settings then. */
    val removingData: Boolean = false,
)
