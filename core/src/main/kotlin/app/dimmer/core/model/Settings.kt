package app.dimmer.core.model

import kotlinx.serialization.Serializable

@Serializable enum class SectionMode { ALLOW, BLOCK }

@Serializable enum class GreyscaleMode { OFF, WHOLE_APP, SHORT_VIDEOS }

@Serializable enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Everything the user can choose for one app. Sections missing from [sections] are allowed. */
@Serializable
data class AppSettings(
    val sections: Map<Section, SectionMode> = emptyMap(),
    val greyscale: GreyscaleMode = GreyscaleMode.OFF,
) {
    fun modeOf(section: Section): SectionMode = sections[section.partOf ?: section] ?: SectionMode.ALLOW
    fun blocks(section: Section): Boolean = modeOf(section) == SectionMode.BLOCK
}

/** All saved settings. Only apps in [apps] are controlled. */
@Serializable
data class DimmerSettings(
    val apps: Map<SocialApp, AppSettings> = emptyMap(),
    val schedules: List<Schedule> = emptyList(),
    /** False when the user has paused Dimmer everywhere. */
    val enabled: Boolean = true,
    val onboardingDone: Boolean = false,
    val accessibilityConsent: Boolean = false,
    /** Whether Dimmer may take pictures of an app to match its background. Null until asked, which 0.2.0 never did. */
    val pictureConsent: Boolean? = null,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** The saved file was damaged and these settings replaced it. Until setup is finished, so that can be explained. */
    val resetAfterDamage: Boolean = false,
    /** "Remove all data" has begun and not everything is gone yet. There is nothing else in the settings then. */
    val removingData: Boolean = false,
)
