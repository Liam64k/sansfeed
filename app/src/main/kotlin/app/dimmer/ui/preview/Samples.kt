package app.dimmer.ui.preview

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.greyscale.GreyscaleAvailability
import app.dimmer.ui.SectionSupport
import app.dimmer.ui.standin.StandIns
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.homeState

/** Realistic settings for previews and tests. Not used by the app itself. */
class Samples(icons: Map<SocialApp, ImageBitmap> = emptyMap()) {
    val support: SectionSupport = StandIns.services.support

    val phone = PhoneFacts(icons = icons, installed = SocialApp.entries.toSet(), accessOn = true)

    val settings = DimmerSettings(
        apps = mapOf(
            SocialApp.INSTAGRAM to AppSettings(
                sections = mapOf(
                    Section.INSTAGRAM_REELS to SectionMode.BLOCK,
                    Section.INSTAGRAM_EXPLORE to SectionMode.WAIT,
                ),
                greyscale = GreyscaleMode.WHOLE_APP,
                dailyLimitMinutes = 60,
            ),
            SocialApp.TIKTOK to AppSettings(waitBeforeOpening = true, waitSeconds = 20),
            SocialApp.YOUTUBE to AppSettings(sections = mapOf(Section.YOUTUBE_SHORTS to SectionMode.BLOCK)),
            SocialApp.REDDIT to AppSettings(
                sections = mapOf(Section.REDDIT_VIDEOS to SectionMode.BLOCK, Section.REDDIT_POPULAR to SectionMode.BLOCK),
                greyscale = GreyscaleMode.SHORT_VIDEOS,
            ),
        ),
        onboardingDone = true,
        accessibilityConsent = true,
    )

    /** Every app set the same way. */
    val even = settings.copy(
        apps = settings.apps.mapValues { (app, _) ->
            AppSettings(sections = app.sections.filter { it.isShortVideo }.associateWith { SectionMode.BLOCK })
        },
    )

    fun home(s: DimmerSettings = settings, facts: PhoneFacts = phone) = homeState(s, facts, support)
    fun all(s: DimmerSettings = settings) = allAppsState(s, phone, support)
    fun app(app: SocialApp, greyscale: GreyscaleAvailability = GreyscaleAvailability.READY) =
        appState(app, settings, phone.copy(greyscale = greyscale), support, usedMillis = 24 * 60_000L)!!
}
