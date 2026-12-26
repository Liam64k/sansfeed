package app.dimmer.ui.preview

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleSet
import app.dimmer.ui.SectionSupport
import app.dimmer.ui.asSupport
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.homeState

/** Realistic settings for previews and tests. Not used by the app itself. */
class Samples(icons: Map<SocialApp, ImageBitmap> = emptyMap()) {
    /** The rules that ship with the app. */
    val support = RuleSet.bundled().asSupport()

    /** Every section, some proven and some not. The real rules become a mix like this once they've been checked. */
    val laterSupport = object : SectionSupport {
        private val proven = setOf(
            Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.YOUTUBE_SHORTS, Section.TIKTOK_FEED,
        )
        override fun supports(section: Section) = true
        override fun isProven(section: Section) = section in proven
    }

    /** Nothing proven, and no rules at all for Reddit. */
    val earlySupport = object : SectionSupport {
        override fun supports(section: Section) = section.app != SocialApp.REDDIT
        override fun isProven(section: Section) = false
    }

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
                sections = mapOf(Section.REDDIT_VIDEOS to SectionMode.BLOCK, Section.REDDIT_HOME to SectionMode.BLOCK),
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
    fun app(
        app: SocialApp,
        greyscale: GreyStatus = GreyStatus.READY,
        rules: SectionSupport = support,
    ) = appState(app, settings.copy(apps = mapOf(app to AppSettings()) + settings.apps), phone.copy(greyscale = greyscale), rules, usedMillis = 24 * 60_000L)!!
}
