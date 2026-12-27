package app.dimmer.ui

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Ending
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionKind
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.Weekday
import app.dimmer.core.rules.RuleSet
import app.dimmer.data.Use
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.state.Access
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.HomeNotice
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.RulesState
import app.dimmer.ui.state.Shared
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.applyEdit
import app.dimmer.ui.state.asksForPictures
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.groupsFor
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.newSchedule
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.state.scheduleLines
import app.dimmer.ui.state.usageState
import app.dimmer.ui.state.valueOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.time.ZoneId
import java.time.ZonedDateTime

class StateTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private fun only(shown: (Section) -> Boolean) = object : SectionSupport {
        override fun supports(section: Section) = shown(section)
    }
    private val all = only { true }
    private fun without(vararg hidden: Section) = only { it !in hidden }

    /** Some apps with only a few sections and Threads with none. Fixed, so a new rule doesn't change these tests. */
    private val few = only {
        it in setOf(
            Section.INSTAGRAM_REELS, Section.INSTAGRAM_STORIES, Section.INSTAGRAM_EXPLORE, Section.INSTAGRAM_FEED,
            Section.YOUTUBE_SHORTS, Section.YOUTUBE_HOME, Section.TIKTOK_FEED, Section.FACEBOOK_REELS,
            Section.FACEBOOK_STORIES, Section.FACEBOOK_FEED, Section.X_HOME, Section.X_FOR_YOU, Section.REDDIT_HOME,
            Section.REDDIT_VIDEOS, Section.PINTEREST_HOME,
        )
    }

    /** A Monday. */
    private fun at(time: String, zone: String = "Europe/London") = ZonedDateTime.parse("2027-01-04T$time:00Z[$zone]")
    private val phone = PhoneFacts(installed = SocialApp.entries.toSet(), access = Access.ON, now = at("11:30"), clock24 = true)
    private val samples = Samples()

    /** Times are held together with non-breaking spaces. */
    private fun plain(text: String) = text.replace('\u00A0', ' ')

    private fun settings(vararg apps: Pair<SocialApp, AppSettings>) =
        DimmerSettings(apps = mapOf(*apps), onboardingDone = true, accessibilityConsent = true)

    private fun blocking(vararg parts: Section) = AppSettings(parts.associateWith { SectionMode.BLOCK })
    private fun group(name: String) = SectionGroup.all.single { it.displayName == name }
    private fun appPage(app: SocialApp, s: DimmerSettings, facts: PhoneFacts = phone, support: SectionSupport = all) =
        appState(app, s, facts, support)!!

    // Words

    @Test fun `greyscale access has the name Android gives it`() {
        assertEquals("Do Not Disturb access", Words.greyscaleAccess(sdk = 35))
        assertEquals("Modes access", Words.greyscaleAccess(sdk = 36))
    }

    @Test fun `lengths read naturally`() {
        assertEquals(
            listOf("0 min", "5 min", "1 hour", "1 hour 30 min", "2 hours", "12 hours 1 min"),
            listOf(0, 5, 60, 90, 120, 721).map(Words::minutes),
        )
        assertEquals("1 min", Words.used(119_999))
    }

    @Test fun `each kind of section is named for what its control does`() {
        assertEquals("Reels", Words.section(Section.INSTAGRAM_REELS))
        assertEquals("Following only", Words.section(Section.INSTAGRAM_SUGGESTED))
        assertEquals("Following only", Words.section(Section.X_FOR_YOU))
        assertEquals("Hide Reels button", Words.section(Section.INSTAGRAM_REELS_BUTTON))
        assertEquals("Hide Shorts button", Words.section(Section.YOUTUBE_SHORTS_BUTTON))
        assertEquals("Short videos", Words.group(group(SectionGroup.SHORT_VIDEOS)))
        assertEquals("Following only", Words.group(group(SectionGroup.SUGGESTED)))
        assertEquals("Hide short video buttons", Words.group(group(SectionGroup.BUTTONS)))
        assertEquals("Hide Map button", Words.group(SectionGroup.of(Section.SNAPCHAT_MAP_BUTTON)))
        assertEquals("no two lines have the same name", SectionGroup.all.size, SectionGroup.all.map(Words::group).distinct().size)
        Section.entries.forEach { assertEquals(it.name, it.kind == SectionKind.PAGE, Words.section(it) == it.displayName) }
    }

    @Test fun `summary names what is set`() {
        fun summary(s: AppSettings) = Words.summary(SocialApp.INSTAGRAM, s, GreyStatus.READY, all)
        assertEquals("Everything allowed", summary(AppSettings()))
        assertEquals("Reels blocked", summary(blocking(Section.INSTAGRAM_REELS)))
        assertEquals("Following only", summary(blocking(Section.INSTAGRAM_SUGGESTED)))
        assertEquals("Reels button hidden", summary(blocking(Section.INSTAGRAM_REELS_BUTTON)))
        assertEquals("Greyscale in short videos", summary(AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)))
        assertEquals("Reels, Explore and Stories blocked",
            summary(blocking(Section.INSTAGRAM_STORIES, Section.INSTAGRAM_EXPLORE, Section.INSTAGRAM_REELS)))
        assertEquals(
            "Reels blocked, following only, Reels button hidden, greyscale",
            summary(
                blocking(Section.INSTAGRAM_REELS, Section.INSTAGRAM_SUGGESTED, Section.INSTAGRAM_REELS_BUTTON)
                    .copy(greyscale = GreyscaleMode.WHOLE_APP),
            ),
        )
    }

    @Test fun `summary never mentions a hidden section`() {
        val s = blocking(Section.INSTAGRAM_REELS, Section.INSTAGRAM_SUGGESTED, Section.INSTAGRAM_REELS_BUTTON)
        assertEquals("Everything allowed", Words.summary(SocialApp.INSTAGRAM, s, GreyStatus.READY, without(*s.sections.keys.toTypedArray())))
    }

    // Words for schedules

    @Test fun `days are said as shortly as they can be`() {
        val week = Weekday.entries.toSet()
        val weekend = setOf(Weekday.SUNDAY, Weekday.SATURDAY)
        assertEquals("Every day", Words.days(week))
        assertEquals("Monday to Friday", Words.days(week - weekend))
        assertEquals("Weekends", Words.days(weekend))
        assertEquals("Wednesday", Words.days(setOf(Weekday.WEDNESDAY)))
        assertEquals("Mon and Sat", Words.days(setOf(Weekday.SATURDAY, Weekday.MONDAY)))
        assertEquals("Mon, Tue, Wed, Thu, Fri and Sat", Words.days(week - Weekday.SUNDAY))
    }

    @Test fun `times follow the phone's own clock`() {
        val minutes = listOf(0, 9 * 60, 12 * 60, 13 * 60 + 5, 24 * 60 - 1)
        assertEquals(listOf("00:00", "09:00", "12:00", "13:05", "23:59"), minutes.map { Words.time(it, clock24 = true) })
        assertEquals(listOf("12:00 AM", "9:00 AM", "12:00 PM", "1:05 PM", "11:59 PM"), minutes.map { Words.time(it, clock24 = false) })
        val night = Schedule(1, start = 22 * 60, end = 7 * 60)
        assertEquals("22:00 to 07:00", Words.times(night, clock24 = true))
        // "PM" never starts a line.
        assertEquals("10:00\u00A0PM to 7:00\u00A0AM", Words.times(night, clock24 = false))
    }

    @Test fun `a note says until when a schedule lasts, if that is known`() {
        val end = Ending(at("17:00"))
        assertEquals("Blocked by schedule until 17:00", plain(Words.bySchedule(SectionKind.PAGE, end, true)))
        assertEquals("On by schedule until 5:00 PM", plain(Words.bySchedule(SectionKind.SUGGESTED, end, false)))
        assertEquals("On by schedule until 17:00", plain(Words.bySchedule(SectionKind.BUTTON, end, true)))
        assertEquals("On by schedule until 17:00", plain(Words.greyBySchedule(end, true)))
        assertEquals("Blocked by schedule", Words.bySchedule(SectionKind.PAGE, Ending(null), true))
        assertEquals("On by schedule", Words.greyBySchedule(Ending(null), true))
    }

    @Test fun `a schedule says what it does`() {
        val s = settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.YOUTUBE to AppSettings())
        fun what(schedule: Schedule, grey: GreyStatus = GreyStatus.READY, support: SectionSupport = all) =
            Words.what(schedule, groupsFor(schedule, s, support), grey)
        val videos = SettingsEdits.setGroup(Schedule(1), group(SectionGroup.SHORT_VIDEOS), blocked = true)
        val everything = listOf("Home feed", SectionGroup.SUGGESTED, SectionGroup.BUTTONS)
            .fold(videos) { it, name -> SettingsEdits.setGroup(it, group(name), blocked = true) }.copy(greyscale = true)
        assertEquals("Nothing", what(Schedule(1)))
        assertEquals("Short videos blocked", what(videos))
        assertEquals("Greyscale", what(Schedule(1, greyscale = true)))
        assertEquals("Greyscale needs access", what(Schedule(1, greyscale = true), GreyStatus.NEEDS_ACCESS))
        assertEquals("Nothing", what(Schedule(1, greyscale = true), GreyStatus.UNSUPPORTED))
        assertEquals("Short videos and Home feed blocked, following only, Short video buttons hidden, greyscale", what(everything))
        // What it can't recognise in these apps is left out.
        assertEquals("Short videos and Home feed blocked, greyscale", what(everything, support = few))
        assertEquals("Nothing", what(Schedule(1, sections = setOf(Section.REDDIT_POPULAR))))
        assertEquals("Short videos and Home feed", Words.blocks(SettingsEdits.setGroup(videos, group("Home feed"), true), groupsFor(videos, s, few)))
        assertEquals("Nothing", Words.blocks(Schedule(1), groupsFor(videos, s, few)))
    }

    // App page

    @Test fun `every supported section has a line`() {
        SocialApp.entries.forEach { app ->
            val state = appPage(app, settings(app to AppSettings()))
            assertEquals(app.sections, state.parts.map { (it.key as PartKey.One).section })
            assertEquals(app.sections.map { it.kind }, state.parts.map { it.kind })
            assertTrue(state.parts.all { it.note == null })
        }
        val hidden = appPage(SocialApp.INSTAGRAM, settings(SocialApp.INSTAGRAM to AppSettings()), support = without(Section.INSTAGRAM_FEED))
        assertEquals(SocialApp.INSTAGRAM.sections - Section.INSTAGRAM_FEED, hidden.parts.map { (it.key as PartKey.One).section })
    }

    // Hidden buttons, which take a picture

    private val hides = settings(
        SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_REELS_BUTTON, Section.INSTAGRAM_REELS),
        SocialApp.SNAPCHAT to blocking(Section.SNAPCHAT_MAP_BUTTON),
    )
    private val android10 = phone.copy(takesPictures = false)

    @Test fun `without pictures a hidden button is said to stay visible`() {
        val line = mapOf("Hide Reels button" to "Stays visible but blocked")
        assertEquals(line, notes(hides))
        assertEquals(line, notes(hides.copy(pictureConsent = false)))
        assertEquals(line, notes(hides.copy(pictureConsent = true), android10))
        assertTrue(notes(hides.copy(pictureConsent = true)).isEmpty())
        // Its own question comes first, and includes the one about pictures.
        assertTrue(notes(hides.copy(accessibilityConsent = false)).isEmpty())
    }

    @Test fun `the page for all apps says it only where every such button is hidden`() {
        fun note(s: DimmerSettings, name: String) = allAppsState(s, phone, all).parts.single { it.name == name }.note
        assertEquals("Snapchat, stays visible but blocked", note(hides, "Hide Map button"))
        assertEquals("Snapchat", note(hides.copy(pictureConsent = true), "Hide Map button"))
        assertNull("mixed", note(hides, "Hide short video buttons"))
        val every = SettingsEdits.setGroup(hides, group(SectionGroup.BUTTONS), SectionMode.BLOCK, all::supports)
        assertEquals("Stays visible but blocked", note(every, "Hide short video buttons"))
    }

    @Test fun `only hiding a button asks about pictures, until the user agrees`() {
        fun asks(key: PartKey, mode: SectionMode = SectionMode.BLOCK, s: DimmerSettings = hides, facts: PhoneFacts = phone) =
            asksForPictures(Edit.Mode(key, mode), s, facts)
        val button = PartKey.One(Section.INSTAGRAM_REELS_BUTTON)
        assertTrue(asks(button))
        assertTrue(asks(PartKey.Group(group(SectionGroup.BUTTONS))))
        assertTrue("declined before", asks(button, s = hides.copy(pictureConsent = false)))
        assertFalse(asks(button, SectionMode.ALLOW))
        assertFalse(asks(button, s = hides.copy(pictureConsent = true)))
        assertFalse(asks(button, facts = android10))
        assertFalse(asks(button, s = hides.copy(accessibilityConsent = false)))
        assertFalse(asks(PartKey.One(Section.INSTAGRAM_REELS)))
        assertFalse(asks(PartKey.One(Section.INSTAGRAM_SUGGESTED)))
        assertFalse(asksForPictures(Edit.Greyscale(GreyscaleMode.WHOLE_APP), hides, phone))
    }

    @Test fun `an app that was removed has no page`() {
        assertNull(appState(SocialApp.X, settings(), phone, all))
    }

    @Test fun `short video greyscale is offered only where there are short videos`() {
        val s = settings(SocialApp.THREADS to AppSettings(), SocialApp.YOUTUBE to AppSettings())
        assertFalse(GreyscaleMode.SHORT_VIDEOS in appPage(SocialApp.THREADS, s).greyscaleChoices)
        assertTrue(GreyscaleMode.SHORT_VIDEOS in appPage(SocialApp.YOUTUBE, s).greyscaleChoices)
    }

    // Schedules on the page of an app and on Home

    private val work = Schedule(
        1, days = Weekday.entries.toSet(), start = 9 * 60, end = 17 * 60,
        sections = setOf(Section.INSTAGRAM_REELS, Section.INSTAGRAM_SUGGESTED, Section.INSTAGRAM_REELS_BUTTON, Section.YOUTUBE_SHORTS),
    )
    private val night = Schedule(2, days = Weekday.entries.toSet(), start = 22 * 60, end = 7 * 60, greyscale = true)
    private val plainInstagram = settings(SocialApp.INSTAGRAM to AppSettings())
    private fun notes(s: DimmerSettings, facts: PhoneFacts = phone) =
        appPage(SocialApp.INSTAGRAM, s, facts).parts.filter { it.note != null }.associate { it.name to plain(it.note!!) }

    @Test fun `the page of an app says what a schedule does now and keeps the user's own choice`() {
        val s = plainInstagram.copy(schedules = listOf(work, night))
        assertEquals(
            mapOf(
                "Following only" to "On by schedule until 17:00",
                "Reels" to "Blocked by schedule until 17:00",
                "Hide Reels button" to "On by schedule until 17:00",
            ),
            notes(s),
        )
        val page = appPage(SocialApp.INSTAGRAM, s)
        assertTrue(page.parts.all { it.mode == Shared.Same(SectionMode.ALLOW) })
        assertNull(page.greyscaleNote)
        assertFalse(page.app!!.grey)

        val late = phone.copy(now = at("23:10"), clock24 = false)
        assertTrue(notes(s, late).isEmpty())
        val greyPage = appPage(SocialApp.INSTAGRAM, s, late)
        assertEquals("On by schedule until 7:00 AM", plain(greyPage.greyscaleNote!!))
        assertEquals(Shared.Same(GreyscaleMode.OFF), greyPage.greyscale)
        assertTrue(greyPage.app!!.grey)
        // The end isn't part of it.
        assertTrue(notes(s, phone.copy(now = at("17:00"))).isEmpty())
    }

    @Test fun `no note where the user blocks it anyway`() {
        val s = settings(SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_REELS).copy(greyscale = GreyscaleMode.WHOLE_APP))
            .copy(schedules = listOf(work.copy(greyscale = true)))
        assertEquals(setOf("Following only", "Hide Reels button"), notes(s).keys)
        assertNull(appPage(SocialApp.INSTAGRAM, s).greyscaleNote)
    }

    @Test fun `a schedule that never ends has no end in its note`() {
        val always = work.copy(start = 0, end = 0, sections = setOf(Section.INSTAGRAM_REELS), greyscale = true)
        val s = plainInstagram.copy(schedules = listOf(always))
        assertEquals(mapOf("Reels" to "Blocked by schedule"), notes(s))
        assertEquals("On by schedule", appPage(SocialApp.INSTAGRAM, s).greyscaleNote)
    }

    @Test fun `paused Dimmer has no schedule notes`() {
        val s = plainInstagram.copy(schedules = listOf(work.copy(greyscale = true)), enabled = false)
        assertTrue(notes(s).isEmpty())
        val page = appPage(SocialApp.INSTAGRAM, s)
        assertNull(page.greyscaleNote)
        assertFalse(page.app!!.grey)
        assertEquals("Everything allowed", homeState(s, phone, all).apps.single().summary)
    }

    @Test fun `home shows what is really happening now`() {
        val s = settings(SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_EXPLORE), SocialApp.YOUTUBE to AppSettings())
            .copy(schedules = listOf(work, night))
        val day = homeState(s, phone, all)
        assertEquals(listOf("Reels and Explore blocked, following only, Reels button hidden", "Shorts blocked"), day.apps.map { it.summary })
        assertEquals("Short videos blocked", day.allApps)
        assertTrue(day.apps.none { it.face.grey })
        val evening = homeState(s, phone.copy(now = at("22:00")), all)
        assertEquals(listOf("Explore blocked, greyscale", "Greyscale"), evening.apps.map { it.summary })
        assertEquals("Greyscale", evening.allApps)
        assertTrue(evening.apps.all { it.face.grey })
        val between = homeState(s, phone.copy(now = at("18:00")), all)
        assertEquals(listOf("Explore blocked", "Everything allowed"), between.apps.map { it.summary })
        // One for other apps, and one that is turned off.
        val others = s.copy(schedules = listOf(work.copy(apps = setOf(SocialApp.YOUTUBE)), night.copy(start = 0, end = 0, enabled = false)))
        assertEquals(listOf("Explore blocked", "Shorts blocked"), homeState(others, phone, all).apps.map { it.summary })
    }

    // Nothing is offered that would do nothing

    @Test fun `sections without a rule are never shown`() {
        listOf(few, RuleSet.bundled().asSupport()).forEach { rules ->
            SocialApp.entries.forEach { app ->
                val shown = appPage(app, settings(app to AppSettings()), support = rules).parts.map { (it.key as PartKey.One).section }
                assertEquals(app.sections.filter(rules::supports), shown)
            }
        }
    }

    @Test fun `an app without sections keeps greyscale`() {
        val page = appPage(SocialApp.THREADS, settings(SocialApp.THREADS to AppSettings()), support = few)
        assertTrue(page.parts.isEmpty())
        assertEquals(listOf(GreyscaleMode.OFF, GreyscaleMode.WHOLE_APP), page.greyscaleChoices)
    }

    @Test fun `short video greyscale is hidden for every app without a short video rule`() {
        SocialApp.entries.forEach { app ->
            val s = settings(app to AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS))
            val page = appPage(app, s, support = few)
            val has = app.sections.any { it.isShortVideo && few.supports(it) }
            assertEquals(app.name, has, GreyscaleMode.SHORT_VIDEOS in page.greyscaleChoices)
            // Set through All apps, it does nothing here, so the page says Off.
            assertEquals(app.name, if (has) GreyscaleMode.SHORT_VIDEOS else GreyscaleMode.OFF, page.greyscale.valueOrNull)
        }
    }

    @Test fun `all apps offers only what does something for the apps chosen`() {
        val threads = allAppsState(settings(SocialApp.THREADS to AppSettings()), phone, few)
        assertTrue(threads.parts.isEmpty())
        assertFalse(GreyscaleMode.SHORT_VIDEOS in threads.greyscaleChoices)

        // Neither of these has a short video rule.
        val none = allAppsState(settings(SocialApp.X to AppSettings(), SocialApp.PINTEREST to AppSettings()), phone, few)
        assertEquals(listOf("Home feed", "Following only"), none.parts.map { it.name })
        assertFalse(GreyscaleMode.SHORT_VIDEOS in none.greyscaleChoices)

        // Whatever apps are chosen, each line covers at least one section that works.
        SocialApp.entries.forEach { first ->
            SocialApp.entries.forEach { second ->
                val apps = setOf(first, second)
                val page = allAppsState(settings(*apps.map { it to AppSettings() }.toTypedArray()), phone, few)
                page.parts.forEach { line ->
                    assertTrue(line.name, (line.key as PartKey.Group).group.sections.any { it.app in apps && few.supports(it) })
                }
            }
        }
    }

    @Test fun `an app without short videos doesn't make short video greyscale mixed`() {
        val videos = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)
        val both = settings(SocialApp.INSTAGRAM to videos, SocialApp.THREADS to videos)
        assertEquals(Shared.Same(GreyscaleMode.SHORT_VIDEOS), allAppsState(both, phone, few).greyscale)
        val whole = settings(
            SocialApp.INSTAGRAM to videos, SocialApp.THREADS to AppSettings(greyscale = GreyscaleMode.WHOLE_APP),
        )
        assertEquals(Shared.Mixed, allAppsState(whole, phone, few).greyscale)
        assertEquals(Shared.Same(GreyscaleMode.OFF), allAppsState(settings(SocialApp.THREADS to videos), phone, few).greyscale)
        // An app that can't do it, and has greyscale off, doesn't disagree.
        val picked = applyEdit(settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.THREADS to AppSettings()), null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), few::supports)
        assertEquals(GreyscaleMode.OFF, picked.apps.getValue(SocialApp.THREADS).greyscale)
        assertEquals(Shared.Same(GreyscaleMode.SHORT_VIDEOS), allAppsState(picked, phone, few).greyscale)
        assertTrue(allAppsState(picked, phone, few).shortVideoGreyscaleSkipsApps)
        assertFalse(allAppsState(settings(SocialApp.INSTAGRAM to videos), phone, few).shortVideoGreyscaleSkipsApps)
    }

    // The three cases from the interface review

    @Test fun `short video grey keeps whole app grey where there are no videos`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM, SocialApp.THREADS), few::supports)
        val grey = applyEdit(start, SocialApp.THREADS, Edit.Greyscale(GreyscaleMode.WHOLE_APP), few::supports)
        val changed = applyEdit(grey, null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), few::supports)
        assertEquals(GreyscaleMode.WHOLE_APP, changed.apps.getValue(SocialApp.THREADS).greyscale)
    }

    @Test fun `adding YouTube copies a home feed rule set for all apps`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM), few::supports)
        val changed = applyEdit(start, null, Edit.Mode(PartKey.Group(group("Home feed")), SectionMode.BLOCK), few::supports)
        val added = SettingsEdits.addApps(changed, listOf(SocialApp.YOUTUBE), few::supports)
        assertEquals(SectionMode.BLOCK, added.apps.getValue(SocialApp.YOUTUBE).modeOf(Section.YOUTUBE_HOME))
    }

    @Test fun `unseen video defaults do not change the next app`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM, SocialApp.X), few::supports)
        val allowed = applyEdit(
            start, SocialApp.INSTAGRAM, Edit.Mode(PartKey.One(Section.INSTAGRAM_REELS), SectionMode.ALLOW), few::supports)
        val added = SettingsEdits.addApps(allowed, listOf(SocialApp.YOUTUBE), few::supports)
        val videos = allAppsState(added, phone, few).parts.single { it.name == SectionGroup.SHORT_VIDEOS }
        assertEquals(Shared.Same(SectionMode.ALLOW), videos.mode)
    }

    // Greyscale that can't work

    @Test fun `no summary claims greyscale while it can't work`() {
        val s = settings(SocialApp.YOUTUBE to AppSettings(greyscale = GreyscaleMode.WHOLE_APP))
        val expected = mapOf(
            GreyStatus.READY to "Greyscale",
            GreyStatus.NEEDS_ACCESS to "Greyscale needs access",
            GreyStatus.MODE_OFF to "Greyscale is off in Android",
            GreyStatus.NEEDS_SETUP to "Greyscale needs setup",
            GreyStatus.NEEDS_COMPUTER to "Greyscale needs a computer",
            GreyStatus.UNSUPPORTED to null,
        )
        assertEquals(GreyStatus.entries.toSet(), expected.keys)
        val both = settings(*listOf(SocialApp.YOUTUBE, SocialApp.THREADS).map { it to AppSettings(greyscale = GreyscaleMode.WHOLE_APP) }.toTypedArray())
        expected.forEach { (status, words) ->
            val home = homeState(s, phone.copy(greyscale = status), few)
            assertEquals(words ?: "Everything allowed", home.apps.single().summary)
            assertNull("one app needs no All apps", home.allApps)
            assertEquals(words ?: Words.ALL_APPS, homeState(both, phone.copy(greyscale = status), few).allApps)
            assertEquals(status == GreyStatus.READY, home.apps.single().face.grey)
        }
    }

    @Test fun `the command names the build that is running`() {
        assertEquals(
            "adb shell pm grant app.dimmer.debug android.permission.WRITE_SECURE_SETTINGS",
            Words.greyscaleCommand("app.dimmer.debug"),
        )
    }

    @Test fun `short video greyscale isn't mentioned while those videos are blocked`() {
        fun videos(app: SocialApp, mode: SectionMode) =
            app to AppSettings(app.sections.filter { it.isShortVideo }.associateWith { mode }, greyscale = GreyscaleMode.SHORT_VIDEOS)
        val blocked = settings(videos(SocialApp.INSTAGRAM, SectionMode.BLOCK), videos(SocialApp.YOUTUBE, SectionMode.BLOCK))
        val home = homeState(blocked, phone, few)
        assertEquals(listOf("Reels blocked", "Shorts blocked"), home.apps.map { it.summary })
        assertEquals("Short videos blocked", home.allApps)
        assertTrue(home.apps.none { it.face.grey })
        val page = appPage(SocialApp.INSTAGRAM, blocked, support = few)
        assertEquals("the choice itself stays as it was made", Shared.Same(GreyscaleMode.SHORT_VIDEOS), page.greyscale)
        assertTrue(page.shortVideosBlocked)
        assertTrue(allAppsState(blocked, phone, few).shortVideosBlocked)

        val one = settings(videos(SocialApp.INSTAGRAM, SectionMode.ALLOW), videos(SocialApp.YOUTUBE, SectionMode.BLOCK))
        assertEquals("Greyscale in short videos", homeState(one, phone, few).apps.first().summary)
        assertFalse(allAppsState(one, phone, few).shortVideosBlocked)
        // In YouTube nothing turns grey, so it isn't true of all of them.
        assertEquals(Words.ALL_APPS, homeState(one, phone, few).allApps)
        val allowed = settings(videos(SocialApp.INSTAGRAM, SectionMode.ALLOW), videos(SocialApp.YOUTUBE, SectionMode.ALLOW))
        assertEquals("Greyscale in short videos", homeState(allowed, phone, few).allApps)
        assertFalse(appPage(SocialApp.THREADS, settings(SocialApp.THREADS to AppSettings()), support = few).shortVideosBlocked)
    }

    // Icon

    @Test fun `icon is grey only when the screen will be`() {
        val grey = AppSettings(greyscale = GreyscaleMode.WHOLE_APP)
        val videos = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)
        assertTrue(faceOf(SocialApp.INSTAGRAM, grey, phone, all).grey)
        assertTrue(faceOf(SocialApp.INSTAGRAM, videos, phone, all).grey)
        assertFalse(faceOf(SocialApp.THREADS, videos, phone, all).grey)
        assertFalse(faceOf(SocialApp.INSTAGRAM, AppSettings(), phone, all).grey)
        val noAccess = phone.copy(greyscale = GreyStatus.NEEDS_ACCESS)
        assertFalse(faceOf(SocialApp.INSTAGRAM, grey, noAccess, all).grey)
    }

    // Home

    @Test fun `home says when access is off, then when paused`() {
        val s = samples.settings
        assertNull(homeState(s, phone, all).notice)
        assertEquals(HomeNotice.PAUSED, homeState(s.copy(enabled = false), phone, all).notice)
        val off = phone.copy(access = Access.OFF)
        assertEquals(HomeNotice.ACCESS_OFF, homeState(s.copy(enabled = false), off, all).notice)
        val stuck = phone.copy(access = Access.STUCK)
        assertEquals(HomeNotice.ACCESS_STUCK, homeState(s.copy(enabled = false), stuck, all).notice)
        assertNull(homeState(s, phone.copy(access = Access.STARTING), all).notice)
        // Android's switch is on, but the user never agreed.
        assertEquals(HomeNotice.ACCESS_OFF, homeState(s.copy(accessibilityConsent = false), stuck, all).notice)
        assertEquals(HomeNotice.ACCESS_OFF, homeState(s.copy(accessibilityConsent = false), phone, all).notice)
        // Agreed under 0.2.0, which took no pictures.
        val before = s.copy(pictureConsent = null)
        assertEquals(HomeNotice.ASK_PICTURES, homeState(before, phone, all).notice)
        assertEquals(HomeNotice.PAUSED, homeState(before.copy(enabled = false), phone, all).notice)
        assertNull(homeState(s.copy(pictureConsent = false), phone, all).notice)
        assertNull(homeState(before, phone.copy(takesPictures = false), all).notice)
        // With no apps there is nothing to ask for.
        assertNull(homeState(settings(), off, all).notice)
    }

    @Test fun `home keeps apps in one order and marks missing ones`() {
        val s = settings(SocialApp.YOUTUBE to AppSettings(), SocialApp.INSTAGRAM to AppSettings())
        val home = homeState(s, phone.copy(installed = setOf(SocialApp.YOUTUBE)), all)
        assertEquals(listOf(SocialApp.INSTAGRAM, SocialApp.YOUTUBE), home.apps.map { it.face.app })
        assertEquals("Not installed", home.apps[0].summary)
        assertFalse(home.canAdd)
    }

    // All apps

    @Test fun `all apps shows mixed only where apps differ`() {
        val s = settings(
            SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_REELS, Section.INSTAGRAM_REELS_BUTTON),
            SocialApp.YOUTUBE to blocking(Section.YOUTUBE_SHORTS),
        )
        val modes = allAppsState(s, phone, all).parts.associate { it.name to it.mode }
        assertEquals(Shared.Same(SectionMode.BLOCK), modes["Short videos"])
        assertEquals(Shared.Mixed, modes["Hide short video buttons"])
        assertEquals(Shared.Same(SectionMode.ALLOW), modes["Home feed"])
        assertEquals("Short videos blocked", Words.summary(allAppsState(s, phone, all)))
        assertEquals("Change every app at once", Words.summary(samples.all()))
    }

    @Test fun `all apps names every part they all have and set alike`() {
        val home = settings(
            SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_FEED),
            SocialApp.YOUTUBE to blocking(Section.YOUTUBE_HOME),
            SocialApp.FACEBOOK to blocking(Section.FACEBOOK_FEED),
        )
        assertEquals("Home feed blocked", homeState(home, phone, few).allApps)

        val more = settings(
            SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_FEED, Section.INSTAGRAM_REELS, Section.INSTAGRAM_REELS_BUTTON),
            SocialApp.FACEBOOK to blocking(Section.FACEBOOK_FEED, Section.FACEBOOK_REELS, Section.FACEBOOK_REELS_BUTTON),
        )
        assertEquals("Short videos and Home feed blocked", homeState(more, phone, few).allApps)
        assertEquals("Short videos and Home feed blocked, and more", homeState(more, phone, all).allApps)
        // One app that differs is enough.
        val differs = SettingsEdits.setSection(more, Section.FACEBOOK_FEED, SectionMode.ALLOW)
        assertEquals("Short videos blocked, Short video buttons hidden", homeState(differs, phone, all).allApps)
        val following = settings(SocialApp.X to blocking(Section.X_FOR_YOU), SocialApp.THREADS to blocking(Section.THREADS_SUGGESTED))
        assertEquals("Following only", homeState(following, phone, all).allApps)
    }

    @Test fun `all apps leaves out what one of them doesn't have`() {
        val reels = SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_REELS, Section.INSTAGRAM_FEED)
        // Pinterest has no short videos, and Threads has no parts at all.
        val pinterest = settings(reels, SocialApp.PINTEREST to blocking(Section.PINTEREST_HOME))
        assertEquals("Home feed blocked", homeState(pinterest, phone, few).allApps)
        val threads = settings(reels, SocialApp.THREADS to AppSettings())
        assertEquals(Words.ALL_APPS, homeState(threads, phone, few).allApps)
        val grey = applyEdit(threads, null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), few::supports)
            .let { SettingsEdits.setSection(it, Section.INSTAGRAM_REELS, SectionMode.ALLOW) }
        assertEquals(Words.ALL_APPS, homeState(grey, phone, few).allApps)
    }

    @Test fun `all apps says so when it leaves something out for length`() {
        fun line(vararg edits: Edit) = edits.fold(settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.FACEBOOK to AppSettings())) { s, edit ->
            applyEdit(s, null, edit, all::supports)
        }.let { homeState(it, phone, all).allApps!! }
        fun block(name: String) = Edit.Mode(PartKey.Group(group(name)), SectionMode.BLOCK)
        val videos = block(SectionGroup.SHORT_VIDEOS)
        val buttons = block(SectionGroup.BUTTONS)
        val grey = Edit.Greyscale(GreyscaleMode.WHOLE_APP)
        assertEquals("Short videos blocked, greyscale", line(videos, grey))
        assertEquals("Short videos and Home feed blocked, greyscale", line(videos, block("Home feed"), grey))
        assertEquals("Short videos and Home feed blocked, and more", line(videos, block("Home feed"), buttons, grey))
        assertEquals("Short videos, Home feed and Stories blocked, and more", line(videos, block("Home feed"), block("Stories"), buttons, grey))
    }

    @Test fun `a section only one app has says which app`() {
        val s = settings(SocialApp.REDDIT to AppSettings(), SocialApp.INSTAGRAM to AppSettings())
        val notes = allAppsState(s, phone, all).parts.associate { it.name to it.note }
        assertEquals("Reddit", notes["Popular"])
        assertEquals("Instagram", notes["Stories"])
        assertNull(notes["Home feed"])
    }

    @Test fun `the greyscale steps name the page the phone has`() {
        assertTrue("Volume up and down buttons" in Words.greyscaleSteps("samsung")[1])
        assertTrue("Color correction shortcut" in Words.greyscaleSteps("Google")[1])
    }

    @Test fun `all apps says what a schedule changes, so it agrees with home`() {
        val s = settings(SocialApp.INSTAGRAM to blocking(Section.INSTAGRAM_REELS), SocialApp.REDDIT to AppSettings())
        val sections = setOf(Section.REDDIT_VIDEOS, Section.INSTAGRAM_FEED, Section.INSTAGRAM_STORIES)
        val running = work.copy(days = Weekday.entries.toSet(), start = 0, end = 17 * 60, apps = null, sections = sections, greyscale = true)
        fun page(vararg schedules: Schedule) = allAppsState(s.copy(schedules = schedules.toList()), phone, all)
        fun RulesState.line(name: String) = parts.single { it.name == name }

        val state = page(running)
        // Mixed on its own, blocked everywhere while the schedule runs, as Home says.
        assertEquals(Shared.Mixed, state.line("Short videos").mode)
        assertEquals("Blocked by schedule until 17:00", state.line("Short videos").note)
        assertEquals("Blocked by schedule in some apps", state.line("Home feed").note)
        assertEquals("Instagram, blocked by schedule until 17:00", state.line("Stories").note)
        assertEquals("Instagram", state.line("Hide short video buttons").note)
        assertEquals("On by schedule until 17:00", state.greyscaleNote)
        assertEquals("Short videos blocked, greyscale", homeState(s.copy(schedules = listOf(running)), phone, all).allApps)

        assertEquals("On by schedule in some apps", page(running.copy(apps = setOf(SocialApp.REDDIT))).greyscaleNote)
        // It holds for all of them only until the first one ends.
        val apart = page(running.copy(apps = setOf(SocialApp.REDDIT)), running.copy(id = 9, end = 15 * 60, apps = setOf(SocialApp.INSTAGRAM)))
        assertEquals("On by schedule until 15:00", apart.greyscaleNote)
        assertNull(page(running.copy(enabled = false)).greyscaleNote)
    }

    @Test fun `a hidden section never makes a group mixed`() {
        val s = settings(SocialApp.TIKTOK to AppSettings(), SocialApp.YOUTUBE to blocking(Section.YOUTUBE_SHORTS))
        val state = allAppsState(s, phone, without(Section.TIKTOK_FEED))
        assertEquals(Shared.Same(SectionMode.BLOCK), state.parts.first { it.name == SectionGroup.SHORT_VIDEOS }.mode)
    }

    @Test fun `changing all apps reaches every app and nothing else`() {
        SectionGroup.all.forEach { group ->
            SectionMode.entries.forEach { mode ->
                val before = samples.settings
                val after = applyEdit(before, null, Edit.Mode(PartKey.Group(group), mode)) { true }
                before.apps.keys.forEach { app ->
                    app.sections.forEach { section ->
                        val expected = if (section in group.sections) mode else before.apps.getValue(app).modeOf(section)
                        assertEquals(section.name, expected, after.apps.getValue(app).modeOf(section))
                    }
                }
                assertEquals(before.apps.keys, after.apps.keys)
            }
        }
    }

    @Test fun `greyscale changes one app or all of them`() {
        val edit = Edit.Greyscale(GreyscaleMode.WHOLE_APP)
        val one = applyEdit(samples.even, SocialApp.YOUTUBE, edit, few::supports)
        assertEquals(GreyscaleMode.WHOLE_APP, one.apps.getValue(SocialApp.YOUTUBE).greyscale)
        assertEquals(samples.even.apps - SocialApp.YOUTUBE, one.apps - SocialApp.YOUTUBE)
        assertTrue(applyEdit(samples.even, null, edit, few::supports).apps.values.all { it.greyscale == GreyscaleMode.WHOLE_APP })
    }

    // Choosing apps

    @Test fun `only installed apps that are not added are offered`() {
        val s = settings(SocialApp.YOUTUBE to AppSettings())
        val facts = phone.copy(installed = setOf(SocialApp.YOUTUBE, SocialApp.TIKTOK, SocialApp.INSTAGRAM))
        assertEquals(listOf(SocialApp.INSTAGRAM, SocialApp.TIKTOK), pickLines(s, facts, all).map { it.face.app })
    }

    @Test fun `each app says what it starts with`() {
        val lines = pickLines(DimmerSettings(), phone, all).associate { it.face.app to it.startsWith }
        assertEquals("Reels blocked", lines[SocialApp.INSTAGRAM])
        assertEquals("Following only", lines[SocialApp.TIKTOK])
        assertEquals("Everything allowed", lines[SocialApp.PINTEREST])
    }

    // Schedules

    @Test fun `a schedule offers what its apps have`() {
        val s = settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.REDDIT to AppSettings())
        val some = only { few.supports(it) || it == Section.REDDIT_POPULAR || it == Section.INSTAGRAM_SUGGESTED || it == Section.INSTAGRAM_REELS_BUTTON }
        fun offered(schedule: Schedule, support: SectionSupport = some) = groupsFor(schedule, s, support).map { it.displayName }
        assertEquals(
            listOf("Short videos", "Home feed", "Explore", "Stories", "Popular", "Suggested feeds", "Short video buttons"), offered(Schedule(1)),
        )
        assertEquals(listOf("Short videos", "Home feed", "Popular"), offered(Schedule(1, apps = setOf(SocialApp.REDDIT))))
        assertEquals(listOf("Short videos", "Home feed"), offered(Schedule(1, apps = setOf(SocialApp.REDDIT)), few))
        // Chosen once, but no longer in Dimmer.
        assertTrue(offered(Schedule(1, apps = setOf(SocialApp.YOUTUBE))).isEmpty())
    }

    @Test fun `a new schedule keeps short videos away during work`() {
        val new = newSchedule(plainInstagram, all)
        assertEquals(DimmerViewModel.NEW_SCHEDULE, new.id)
        assertEquals("Monday to Friday", Words.days(new.days))
        assertEquals("09:00 to 17:00", Words.times(new, true))
        assertNull(new.apps)
        assertTrue(new.enabled)
        // All of them, so an app that is added later is included.
        assertEquals(Section.entries.filter { it.isShortVideo }.toSet(), new.sections)
        assertTrue(newSchedule(settings(SocialApp.THREADS to AppSettings()), all).sections.isEmpty())
    }

    @Test fun `the list of schedules starts with the earliest`() {
        val s = plainInstagram.copy(
            schedules = listOf(
                night, work.copy(id = 5, apps = setOf(SocialApp.YOUTUBE, SocialApp.INSTAGRAM), enabled = false), work.copy(id = 3),
            ),
        )
        val lines = scheduleLines(s, phone, all)
        assertEquals(listOf(3, 5, 2), lines.map { it.id })
        assertEquals(listOf(true, false, true), lines.map { it.on })
        assertEquals(listOf("Every day", "Every day, Instagram and YouTube", "Every day"), lines.map { it.whenAndWhere })
        assertEquals(listOf("09:00 to 17:00", "09:00 to 17:00", "22:00 to 07:00"), lines.map { plain(it.time) })
        assertEquals("Greyscale", lines.last().what)
        assertEquals("Greyscale needs access", scheduleLines(s, phone.copy(greyscale = GreyStatus.NEEDS_ACCESS), all).last().what)
    }

    // Usage

    private fun minutes(app: SocialApp, section: Section?, minutes: Double, day: Long = 1) = Use(day, app, section, (minutes * 60_000).toLong())
    private fun usage(vararg uses: Use, s: DimmerSettings = samples.settings) = usageState(uses.toList(), s, phone, all)

    @Test fun `usage puts the longest first and the rest last`() {
        val state = usage(
            minutes(SocialApp.INSTAGRAM, null, 40.0),
            minutes(SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED, 5.0),
            minutes(SocialApp.INSTAGRAM, Section.INSTAGRAM_STORIES, 12.0),
            // The same on another day.
            minutes(SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED, 10.0, day = 2),
            minutes(SocialApp.YOUTUBE, null, 90.0),
        )
        assertEquals("2 hours 37 min", state.total)
        assertEquals(listOf("YouTube" to "1 hour 30 min", "Instagram" to "1 hour 7 min"), state.apps.map { it.face.name to it.time })
        assertEquals(listOf("Home feed" to "15 min", "Stories" to "12 min", "Other" to "40 min"), state.apps.last().parts)
        // With nothing to tell apart there is no Other.
        assertTrue(state.apps.first().parts.isEmpty())
    }

    @Test fun `usage leaves out what is under a minute`() {
        val state = usage(
            minutes(SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED, 0.6), minutes(SocialApp.INSTAGRAM, null, 0.6),
            minutes(SocialApp.YOUTUBE, null, 0.99),
            minutes(SocialApp.REDDIT, Section.REDDIT_HOME, 3.0), minutes(SocialApp.REDDIT, null, 0.5),
        )
        assertEquals(listOf("Reddit" to "3 min", "Instagram" to "1 min"), state.apps.map { it.face.name to it.time })
        assertEquals(listOf("Home feed" to "3 min"), state.apps[0].parts)
        // Together a minute, apart too little to name.
        assertTrue(state.apps[1].parts.isEmpty())
        assertTrue(usage(minutes(SocialApp.YOUTUBE, null, 0.99)).apps.isEmpty())
        assertTrue(usage().apps.isEmpty())
    }

    @Test fun `usage still counts an app that was removed`() {
        val line = usage(minutes(SocialApp.X, Section.X_HOME, 8.0), s = settings()).apps.single()
        assertEquals("X" to "8 min", line.face.name to line.time)
        assertFalse(line.face.grey)
    }

    @Test fun `a section Dimmer no longer knows counts as other time`() {
        // The store gives null for it, next to the null that was saved for the rest of the app.
        val state = usage(
            minutes(SocialApp.REDDIT, null, 4.0), minutes(SocialApp.REDDIT, null, 6.0), minutes(SocialApp.REDDIT, Section.REDDIT_HOME, 2.0),
        )
        assertEquals(listOf("Home feed" to "2 min", "Other" to "10 min"), state.apps.single().parts)
    }
}
