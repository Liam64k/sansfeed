package app.dimmer.ui.preview

import androidx.compose.ui.graphics.ImageBitmap
import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.Use
import app.dimmer.ui.SectionSupport
import app.dimmer.ui.asSupport
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.homeState
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** Realistic settings for previews and tests. Not used by the app itself. */
class Samples(icons: Map<SocialApp, ImageBitmap> = emptyMap()) {
    /** The rules that ship with the app. */
    val support = RuleSet.bundled().asSupport()

    /** Every section, as once all of them have rules. */
    val laterSupport = object : SectionSupport {
        override fun supports(section: Section) = true
    }

    val phone = PhoneFacts(
        icons = icons, installed = SocialApp.entries.toSet(), access = Access.ON,
        now = ZonedDateTime.of(2027, 1, 4, 11, 30, 0, 0, ZoneOffset.UTC), // A Monday.
    )

    val settings = DimmerSettings(
        apps = mapOf(
            SocialApp.INSTAGRAM to AppSettings(
                sections = mapOf(
                    Section.INSTAGRAM_REELS to SectionMode.BLOCK,
                    Section.INSTAGRAM_EXPLORE to SectionMode.BLOCK,
                ),
                greyscale = GreyscaleMode.WHOLE_APP,
            ),
            SocialApp.TIKTOK to AppSettings(sections = mapOf(Section.TIKTOK_SUGGESTED to SectionMode.BLOCK)),
            SocialApp.YOUTUBE to AppSettings(sections = mapOf(Section.YOUTUBE_SHORTS to SectionMode.BLOCK)),
            SocialApp.REDDIT to AppSettings(
                sections = mapOf(Section.REDDIT_VIDEOS to SectionMode.BLOCK, Section.REDDIT_HOME to SectionMode.BLOCK),
                greyscale = GreyscaleMode.SHORT_VIDEOS,
            ),
        ),
        schedules = listOf(
            Schedule(
                1, Weekday.entries.toSet() - setOf(Weekday.SATURDAY, Weekday.SUNDAY), 9 * 60, 17 * 60,
                sections = Section.entries.filterTo(mutableSetOf()) { it.isShortVideo || it.displayName == "Stories" },
            ),
            Schedule(2, Weekday.entries.toSet(), 22 * 60, 7 * 60, greyscale = true),
            Schedule(
                3, setOf(Weekday.SATURDAY, Weekday.SUNDAY), 8 * 60, 12 * 60, apps = setOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE),
                sections = setOf(Section.INSTAGRAM_FEED, Section.YOUTUBE_HOME), enabled = false,
            ),
        ),
        onboardingDone = true,
        accessibilityConsent = true,
        pictureConsent = true,
    )

    /** Every app set the same way. */
    val even = settings.copy(
        apps = settings.apps.mapValues { (app, _) ->
            AppSettings(sections = app.sections.filter { it.isShortVideo }.associateWith { SectionMode.BLOCK })
        },
    )

    private val today = phone.now.toLocalDate().toEpochDay()
    val uses = listOf(
        Use(today, SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED, 31 * 60_000L),
        Use(today, SocialApp.INSTAGRAM, Section.INSTAGRAM_STORIES, 12 * 60_000L),
        Use(today, SocialApp.INSTAGRAM, null, 26 * 60_000L),
        Use(today, SocialApp.YOUTUBE, null, 48 * 60_000L),
        Use(today, SocialApp.REDDIT, Section.REDDIT_HOME, 9 * 60_000L),
    )

    fun home(s: DimmerSettings = settings, facts: PhoneFacts = phone) = homeState(s, facts, support)
    fun all(s: DimmerSettings = settings) = allAppsState(s, phone, support)
    fun app(
        app: SocialApp,
        greyscale: GreyStatus = GreyStatus.READY,
        rules: SectionSupport = support,
    ) = appState(app, settings.copy(apps = mapOf(app to AppSettings()) + settings.apps), phone.copy(greyscale = greyscale), rules)!!
}
