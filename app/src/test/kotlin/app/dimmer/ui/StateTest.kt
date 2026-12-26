package app.dimmer.ui

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionGroup
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleSet
import app.dimmer.ui.preview.Samples
import app.dimmer.ui.state.Edit
import app.dimmer.ui.state.GreyStatus
import app.dimmer.ui.state.HomeNotice
import app.dimmer.ui.state.PartKey
import app.dimmer.ui.state.PhoneFacts
import app.dimmer.ui.state.Shared
import app.dimmer.ui.state.Words
import app.dimmer.ui.state.allAppsState
import app.dimmer.ui.state.appState
import app.dimmer.ui.state.applyEdit
import app.dimmer.ui.state.faceOf
import app.dimmer.ui.state.homeState
import app.dimmer.ui.state.pickLines
import app.dimmer.ui.state.valueOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class StateTest {
    @get:Rule val timeout: Timeout = Timeout.seconds(10)

    private val all = object : SectionSupport {
        override fun supports(section: Section) = true
        override fun isProven(section: Section) = true
    }
    private fun without(vararg hidden: Section) = object : SectionSupport {
        override fun supports(section: Section) = section !in hidden
        override fun isProven(section: Section) = false
    }
    private val phone = PhoneFacts(installed = SocialApp.entries.toSet(), accessOn = true)
    private val samples = Samples()

    /** Phrases are held together with non-breaking spaces. */
    private fun plain(text: String) = text.replace('\u00A0', ' ')

    private fun settings(vararg apps: Pair<SocialApp, AppSettings>) =
        DimmerSettings(apps = mapOf(*apps), onboardingDone = true, accessibilityConsent = true)

    // Words

    @Test fun `greyscale access has the name Android gives it`() {
        assertEquals("Do Not Disturb access", Words.greyscaleAccess(sdk = 35))
        assertEquals("Modes access", Words.greyscaleAccess(sdk = 36))
    }

    @Test fun `times read naturally`() {
        assertEquals(
            listOf("5 min", "45 min", "1 hour", "1 hour 30 min", "2 hours", "4 hours"),
            listOf(5, 45, 60, 90, 120, 240).map(Words::minutes),
        )
        assertEquals("None", Words.limit(null))
    }

    @Test fun `summary names what is set`() {
        assertEquals("Everything allowed", Words.summary(SocialApp.INSTAGRAM, AppSettings(), GreyStatus.READY, all))
        assertEquals(
            "Reels blocked, greyscale",
            plain(Words.summary(
                SocialApp.INSTAGRAM,
                AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK), greyscale = GreyscaleMode.WHOLE_APP),
                GreyStatus.READY, all,
            )),
        )
        assertEquals(
            "Reels and Explore blocked, wait before Stories, 1 hour a day",
            plain(Words.summary(
                SocialApp.INSTAGRAM,
                AppSettings(
                    mapOf(
                        Section.INSTAGRAM_REELS to SectionMode.BLOCK, Section.INSTAGRAM_EXPLORE to SectionMode.BLOCK,
                        Section.INSTAGRAM_STORIES to SectionMode.WAIT,
                    ),
                    dailyLimitMinutes = 60,
                ),
                GreyStatus.READY, all,
            )),
        )
        assertEquals("Wait before opening", plain(Words.summary(SocialApp.TIKTOK, AppSettings(waitBeforeOpening = true), GreyStatus.READY, all)))
    }

    @Test fun `summary never mentions a hidden section`() {
        val s = AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK))
        assertEquals("Everything allowed", Words.summary(SocialApp.INSTAGRAM, s, GreyStatus.READY, without(Section.INSTAGRAM_REELS)))
    }

    // App page

    @Test fun `every supported section has a line and unproven ones say so`() {
        SocialApp.entries.forEach { app ->
            val state = appState(app, settings(app to AppSettings()), phone, all, 0)!!
            assertEquals(app.sections, state.parts.map { (it.key as PartKey.One).section })
            assertTrue(state.parts.all { it.note == null })
        }
        val hidden = appState(
            SocialApp.INSTAGRAM, settings(SocialApp.INSTAGRAM to AppSettings()), phone, without(Section.INSTAGRAM_FEED), 0,
        )!!
        assertEquals(3, hidden.parts.size)
        val mixed = appState(SocialApp.INSTAGRAM, settings(SocialApp.INSTAGRAM to AppSettings()), phone, samples.laterSupport, 0)!!
        assertEquals(listOf("Home feed", "Explore"), mixed.parts.filter { it.note == "Not fully tested" }.map { it.name })
        assertFalse(mixed.noneProven)
    }

    @Test fun `when nothing is proven it is said once`() {
        val s = settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.REDDIT to AppSettings())
        val page = appState(SocialApp.INSTAGRAM, s, phone, samples.earlySupport, 0)!!
        assertTrue(page.noneProven)
        assertTrue(page.parts.all { it.note == null })
        assertTrue(allAppsState(s, phone, samples.earlySupport).noneProven)
        // An app without any rules has nothing to call untested.
        assertFalse(appState(SocialApp.REDDIT, s, phone, samples.earlySupport, 0)!!.noneProven)
    }

    @Test fun `an app that was removed has no page`() {
        assertNull(appState(SocialApp.X, settings(), phone, all, 0))
    }

    @Test fun `used time shows only with a limit`() {
        val s = settings(SocialApp.X to AppSettings(dailyLimitMinutes = 30), SocialApp.REDDIT to AppSettings())
        assertEquals(12, appState(SocialApp.X, s, phone, all, 12 * 60_000L + 59_000)!!.usedTodayMinutes)
        assertNull(appState(SocialApp.REDDIT, s, phone, all, 12 * 60_000L)!!.usedTodayMinutes)
        assertNull("not read yet", appState(SocialApp.X, s, phone, all, null)!!.usedTodayMinutes)
        assertEquals(0, appState(SocialApp.X, s, phone, all, 0)!!.usedTodayMinutes)
    }

    @Test fun `short video greyscale is offered only where there are short videos`() {
        val s = settings(SocialApp.THREADS to AppSettings(), SocialApp.YOUTUBE to AppSettings())
        assertFalse(GreyscaleMode.SHORT_VIDEOS in appState(SocialApp.THREADS, s, phone, all, 0)!!.greyscaleChoices)
        assertTrue(GreyscaleMode.SHORT_VIDEOS in appState(SocialApp.YOUTUBE, s, phone, all, 0)!!.greyscaleChoices)
    }

    // Nothing is offered that would do nothing

    private val rules = RuleSet.bundled().asSupport()

    @Test fun `sections without a rule are never shown`() {
        SocialApp.entries.forEach { app ->
            val shown = appState(app, settings(app to AppSettings()), phone, rules, 0)!!.parts.map { (it.key as PartKey.One).section }
            assertEquals(app.sections.filter(rules::supports), shown)
        }
        listOf(Section.X_EXPLORE, Section.X_VIDEOS, Section.REDDIT_POPULAR, Section.THREADS_HOME).forEach {
            assertFalse(it.name, rules.supports(it))
        }
    }

    @Test fun `an app without sections keeps its other settings and says nothing about sections`() {
        val page = appState(SocialApp.THREADS, settings(SocialApp.THREADS to AppSettings(dailyLimitMinutes = 30)), phone, rules, 0)!!
        assertTrue(page.parts.isEmpty())
        assertFalse(page.noneProven)
        assertEquals(Shared.Same(30), page.dailyLimitMinutes)
        assertEquals(listOf(GreyscaleMode.OFF, GreyscaleMode.WHOLE_APP), page.greyscaleChoices)
    }

    @Test fun `short video greyscale is hidden for every app without a short video rule`() {
        SocialApp.entries.forEach { app ->
            val s = settings(app to AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS))
            val page = appState(app, s, phone, rules, 0)!!
            val has = app.sections.any { it.isShortVideo && rules.supports(it) }
            assertEquals(app.name, has, GreyscaleMode.SHORT_VIDEOS in page.greyscaleChoices)
            // Set through All apps, it does nothing here, so the page says Off.
            assertEquals(app.name, if (has) GreyscaleMode.SHORT_VIDEOS else GreyscaleMode.OFF, page.greyscale.valueOrNull)
        }
    }

    @Test fun `all apps offers only what does something for the apps chosen`() {
        val threads = allAppsState(settings(SocialApp.THREADS to AppSettings()), phone, rules)
        assertTrue(threads.parts.isEmpty())
        assertFalse(GreyscaleMode.SHORT_VIDEOS in threads.greyscaleChoices)

        // Neither of these has a short video rule.
        val none = allAppsState(settings(SocialApp.X to AppSettings(), SocialApp.PINTEREST to AppSettings()), phone, rules)
        assertFalse(none.parts.any { it.name == SectionGroup.SHORT_VIDEOS || it.name == "Explore" })
        assertFalse(GreyscaleMode.SHORT_VIDEOS in none.greyscaleChoices)

        // Whatever apps are chosen, each line covers at least one section that works.
        SocialApp.entries.forEach { first ->
            SocialApp.entries.forEach { second ->
                val apps = setOf(first, second)
                val page = allAppsState(settings(*apps.map { it to AppSettings() }.toTypedArray()), phone, rules)
                page.parts.forEach { line ->
                    assertTrue(line.name, (line.key as PartKey.Group).group.sections.any { it.app in apps && rules.supports(it) })
                }
            }
        }
    }

    @Test fun `an app without short videos doesn't make short video greyscale mixed`() {
        val videos = AppSettings(greyscale = GreyscaleMode.SHORT_VIDEOS)
        val both = settings(SocialApp.INSTAGRAM to videos, SocialApp.THREADS to videos)
        assertEquals(Shared.Same(GreyscaleMode.SHORT_VIDEOS), allAppsState(both, phone, rules).greyscale)
        val whole = settings(
            SocialApp.INSTAGRAM to videos, SocialApp.THREADS to AppSettings(greyscale = GreyscaleMode.WHOLE_APP),
        )
        assertEquals(Shared.Mixed, allAppsState(whole, phone, rules).greyscale)
        assertEquals(Shared.Same(GreyscaleMode.OFF), allAppsState(settings(SocialApp.THREADS to videos), phone, rules).greyscale)
        // An app that can't do it, and has greyscale off, doesn't disagree.
        val picked = applyEdit(settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.THREADS to AppSettings()), null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), rules::supports)
        assertEquals(GreyscaleMode.OFF, picked.apps.getValue(SocialApp.THREADS).greyscale)
        assertEquals(Shared.Same(GreyscaleMode.SHORT_VIDEOS), allAppsState(picked, phone, rules).greyscale)
        assertTrue(allAppsState(picked, phone, rules).shortVideoGreyscaleSkipsApps)
        assertFalse(allAppsState(settings(SocialApp.INSTAGRAM to videos), phone, rules).shortVideoGreyscaleSkipsApps)
    }

    // The three cases from the interface review

    @Test fun `short video grey keeps whole app grey where there are no videos`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM, SocialApp.THREADS), rules::supports)
        val grey = applyEdit(start, SocialApp.THREADS, Edit.Greyscale(GreyscaleMode.WHOLE_APP), rules::supports)
        val changed = applyEdit(grey, null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), rules::supports)
        assertEquals(GreyscaleMode.WHOLE_APP, changed.apps.getValue(SocialApp.THREADS).greyscale)
    }

    @Test fun `adding YouTube copies a home feed rule set for all apps`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM), rules::supports)
        val group = SectionGroup.all.single { Section.INSTAGRAM_FEED in it.sections }
        val changed = applyEdit(start, null, Edit.Mode(PartKey.Group(group), SectionMode.WAIT), rules::supports)
        val added = SettingsEdits.addApps(changed, listOf(SocialApp.YOUTUBE), rules::supports)
        assertEquals(SectionMode.WAIT, added.apps.getValue(SocialApp.YOUTUBE).modeOf(Section.YOUTUBE_HOME))
    }

    @Test fun `unseen video defaults do not change the next app`() {
        val start = SettingsEdits.addApps(DimmerSettings(), listOf(SocialApp.INSTAGRAM, SocialApp.X), rules::supports)
        val allowed = applyEdit(
            start, SocialApp.INSTAGRAM, Edit.Mode(PartKey.One(Section.INSTAGRAM_REELS), SectionMode.ALLOW), rules::supports)
        val added = SettingsEdits.addApps(allowed, listOf(SocialApp.YOUTUBE), rules::supports)
        val videos = allAppsState(added, PhoneFacts(), rules).parts.single { it.name == SectionGroup.SHORT_VIDEOS }
        assertEquals(Shared.Same(SectionMode.ALLOW), videos.mode)
    }

    // Pauses

    @Test fun `wait length and open for matter only where something pauses`() {
        fun can(s: AppSettings) = appState(SocialApp.X, settings(SocialApp.X to s), phone, rules, 0)!!.canPause
        assertFalse(can(AppSettings()))
        assertFalse(can(AppSettings(mapOf(Section.X_HOME to SectionMode.BLOCK))))
        assertFalse("hidden", can(AppSettings(mapOf(Section.X_VIDEOS to SectionMode.WAIT))))
        assertTrue(can(AppSettings(mapOf(Section.X_HOME to SectionMode.WAIT))))
        assertTrue(can(AppSettings(waitBeforeOpening = true)))
        assertTrue(can(AppSettings(dailyLimitMinutes = 15)))
        val quiet = settings(SocialApp.X to AppSettings(), SocialApp.REDDIT to AppSettings())
        assertFalse(allAppsState(quiet, phone, rules).canPause)
        assertTrue(allAppsState(applyEdit(quiet, SocialApp.X, Edit.DailyLimit(30), rules::supports), phone, rules).canPause)
    }

    // Greyscale that can't work

    @Test fun `no summary claims greyscale while it can't work`() {
        val s = settings(SocialApp.YOUTUBE to AppSettings(greyscale = GreyscaleMode.WHOLE_APP))
        val expected = mapOf(
            GreyStatus.READY to "Greyscale",
            GreyStatus.NEEDS_ACCESS to "Greyscale needs access",
            GreyStatus.MODE_OFF to "Greyscale is off in Android",
            GreyStatus.UNSUPPORTED to null,
        )
        assertEquals(GreyStatus.entries.toSet(), expected.keys)
        expected.forEach { (status, words) ->
            val home = homeState(s, phone.copy(greyscale = status), rules)
            assertEquals(words ?: "Everything allowed", home.apps.single().summary)
            assertNull("one app needs no All apps", home.allApps)
            val two = homeState(applyEdit(SettingsEdits.addApps(s, listOf(SocialApp.THREADS), rules::supports), null, Edit.Mode(PartKey.Group(SectionGroup.all.first()), SectionMode.ALLOW), rules::supports), phone.copy(greyscale = status), rules)
            assertEquals(words ?: Words.ALL_APPS, two.allApps)
            assertEquals(status == GreyStatus.READY, home.apps.single().face.grey)
        }
    }

    @Test fun `short video greyscale isn't mentioned while those videos are blocked`() {
        fun videos(app: SocialApp, mode: SectionMode) =
            app to AppSettings(app.sections.filter { it.isShortVideo }.associateWith { mode }, greyscale = GreyscaleMode.SHORT_VIDEOS)
        val blocked = settings(videos(SocialApp.INSTAGRAM, SectionMode.BLOCK), videos(SocialApp.YOUTUBE, SectionMode.BLOCK))
        val home = homeState(blocked, phone, rules)
        assertEquals(listOf("Reels blocked", "Shorts blocked"), home.apps.map { it.summary })
        assertEquals("Short videos blocked", home.allApps)
        assertTrue(home.apps.none { it.face.grey })
        val page = appState(SocialApp.INSTAGRAM, blocked, phone, rules, 0)!!
        assertEquals("the choice itself stays as it was made", Shared.Same(GreyscaleMode.SHORT_VIDEOS), page.greyscale)
        assertTrue(page.shortVideosBlocked)
        assertTrue(allAppsState(blocked, phone, rules).shortVideosBlocked)

        val one = settings(videos(SocialApp.INSTAGRAM, SectionMode.WAIT), videos(SocialApp.YOUTUBE, SectionMode.BLOCK))
        assertEquals("Wait before Reels, greyscale in short videos", homeState(one, phone, rules).apps.first().summary)
        assertFalse(allAppsState(one, phone, rules).shortVideosBlocked)
        // In YouTube nothing turns grey, so it isn't true of all of them.
        assertEquals(Words.ALL_APPS, homeState(one, phone, rules).allApps)
        val allowed = settings(videos(SocialApp.INSTAGRAM, SectionMode.WAIT), videos(SocialApp.YOUTUBE, SectionMode.ALLOW))
        assertEquals("Greyscale in short videos", homeState(allowed, phone, rules).allApps)
        assertFalse(appState(SocialApp.THREADS, settings(SocialApp.THREADS to AppSettings()), phone, rules, 0)!!.shortVideosBlocked)
    }

    @Test fun `a limit for all apps says it is for each app`() {
        val s = settings(SocialApp.X to AppSettings(dailyLimitMinutes = 60), SocialApp.REDDIT to AppSettings(dailyLimitMinutes = 60))
        assertEquals("1 hour a day each", plain(homeState(s, phone, rules).allApps!!))
        assertEquals("1 hour a day", plain(homeState(s, phone, rules).apps.first().summary))
    }

    @Test fun `a number stays with its unit`() {
        assertEquals("20\u00A0sec, then open for 30\u00A0min", Words.waitThenOpen(20, 30))
        assertEquals("used 24\u00A0min today", Words.usedToday(24))
        assertEquals("1\u00A0hour a day", Words.aDay(60))
    }

    @Test fun `X explains For You`() {
        fun note(app: SocialApp) = appState(app, settings(app to AppSettings()), phone, rules, 0)!!.partsNote
        SocialApp.entries.forEach { assertEquals(it.name, it == SocialApp.X, note(it) != null) }
        assertNull(appState(SocialApp.X, settings(SocialApp.X to AppSettings()), phone, without(Section.X_FOR_YOU), 0)!!.partsNote)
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
        val off = phone.copy(accessOn = false)
        assertEquals(HomeNotice.ACCESS_OFF, homeState(s.copy(enabled = false), off, all).notice)
        // Android's switch is on, but the user never agreed.
        assertEquals(HomeNotice.ACCESS_OFF, homeState(s.copy(accessibilityConsent = false), phone, all).notice)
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
            SocialApp.INSTAGRAM to AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK), dailyLimitMinutes = 30),
            SocialApp.YOUTUBE to AppSettings(mapOf(Section.YOUTUBE_SHORTS to SectionMode.BLOCK)),
        )
        val state = allAppsState(s, phone, all)
        assertEquals(Shared.Same(SectionMode.BLOCK), state.parts.first { it.name == SectionGroup.SHORT_VIDEOS }.mode)
        assertEquals(Shared.Mixed, state.dailyLimitMinutes)
        assertEquals(Shared.Same(10), state.waitSeconds)
        assertEquals("Short videos blocked", plain(Words.summary(state)))
        assertEquals("Change every app at once", Words.summary(samples.all()))
    }

    private fun blocking(app: SocialApp, vararg parts: Section, mode: SectionMode = SectionMode.BLOCK) =
        app to AppSettings(parts.associateWith { mode })

    @Test fun `all apps names every part they all have and set alike`() {
        val home = settings(
            blocking(SocialApp.INSTAGRAM, Section.INSTAGRAM_FEED),
            blocking(SocialApp.YOUTUBE, Section.YOUTUBE_HOME),
            blocking(SocialApp.FACEBOOK, Section.FACEBOOK_FEED),
        )
        assertEquals("Home feed blocked", homeState(home, phone, rules).allApps)

        val more = settings(
            SocialApp.INSTAGRAM to AppSettings(mapOf(
                Section.INSTAGRAM_FEED to SectionMode.BLOCK, Section.INSTAGRAM_REELS to SectionMode.BLOCK, Section.INSTAGRAM_STORIES to SectionMode.WAIT)),
            SocialApp.FACEBOOK to AppSettings(mapOf(
                Section.FACEBOOK_FEED to SectionMode.BLOCK, Section.FACEBOOK_REELS to SectionMode.BLOCK, Section.FACEBOOK_STORIES to SectionMode.WAIT)),
        )
        assertEquals("Short videos and Home feed blocked, wait before Stories", homeState(more, phone, rules).allApps)
        // One app that differs is enough.
        val differs = SettingsEdits.setSection(more, Section.FACEBOOK_FEED, SectionMode.ALLOW)
        assertEquals("Short videos blocked, wait before Stories", homeState(differs, phone, rules).allApps)
    }

    @Test fun `all apps leaves out what one of them doesn't have`() {
        val reels = blocking(SocialApp.INSTAGRAM, Section.INSTAGRAM_REELS, Section.INSTAGRAM_FEED)
        // Pinterest has no short videos, and Threads has no parts at all.
        val pinterest = settings(reels, blocking(SocialApp.PINTEREST, Section.PINTEREST_HOME))
        assertEquals("Home feed blocked", homeState(pinterest, phone, rules).allApps)
        val threads = settings(reels, SocialApp.THREADS to AppSettings())
        assertEquals(Words.ALL_APPS, homeState(threads, phone, rules).allApps)
        val grey = applyEdit(threads, null, Edit.Greyscale(GreyscaleMode.SHORT_VIDEOS), rules::supports)
            .let { SettingsEdits.setSection(it, Section.INSTAGRAM_REELS, SectionMode.WAIT) }
        assertEquals(Words.ALL_APPS, homeState(grey, phone, rules).allApps)
    }

    @Test fun `all apps says so when it leaves something out for length`() {
        fun line(vararg edits: Edit) = edits.fold(settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.FACEBOOK to AppSettings())) { s, edit ->
            applyEdit(s, null, edit, rules::supports)
        }.let { plain(homeState(it, phone, rules).allApps!!) }
        fun block(name: String) = Edit.Mode(PartKey.Group(SectionGroup.all.single { it.displayName == name }), SectionMode.BLOCK)
        val videos = block(SectionGroup.SHORT_VIDEOS)
        val grey = Edit.Greyscale(GreyscaleMode.WHOLE_APP)
        val hour = Edit.DailyLimit(60)
        assertEquals("Short videos blocked, greyscale, 1 hour a day each", line(videos, grey, hour))
        assertEquals("Short videos and Home feed blocked, and more", line(videos, block("Home feed"), grey, hour))
        assertEquals(
            "Short videos, Home feed and Stories blocked, and more", line(videos, block("Home feed"), block("Stories"), grey, hour),
        )
    }

    @Test fun `a section only one app has says which app`() {
        val s = settings(SocialApp.REDDIT to AppSettings(), SocialApp.INSTAGRAM to AppSettings())
        val notes = allAppsState(s, phone, all).parts.associate { it.name to it.note }
        assertEquals("Reddit", notes["Popular"])
        assertNull(notes["Home feed"])
    }

    @Test fun `no limit on every app is not mixed`() {
        val s = settings(SocialApp.INSTAGRAM to AppSettings(), SocialApp.YOUTUBE to AppSettings())
        assertEquals(Shared.Same(null), allAppsState(s, phone, all).dailyLimitMinutes)
    }

    @Test fun `a hidden section never makes a group mixed`() {
        val s = settings(
            SocialApp.TIKTOK to AppSettings(),
            SocialApp.YOUTUBE to AppSettings(mapOf(Section.YOUTUBE_SHORTS to SectionMode.BLOCK)),
        )
        val state = allAppsState(s, phone, without(Section.TIKTOK_FEED))
        assertEquals(Shared.Same(SectionMode.BLOCK), state.parts.first { it.name == SectionGroup.SHORT_VIDEOS }.mode)
    }

    @Test fun `changing all apps reaches every app and nothing else`() {
        SectionGroup.all.forEach { group ->
            val before = samples.settings
            val after = applyEdit(before, null, Edit.Mode(PartKey.Group(group), SectionMode.WAIT)) { true }
            before.apps.keys.forEach { app ->
                app.sections.forEach { section ->
                    val expected = if (section in group.sections) SectionMode.WAIT else before.apps.getValue(app).modeOf(section)
                    assertEquals(section.name, expected, after.apps.getValue(app).modeOf(section))
                }
            }
            assertEquals(before.apps.keys, after.apps.keys)
        }
    }

    @Test fun `each edit changes one app or all of them`() {
        val edits = mapOf<Edit, (AppSettings) -> Any?>(
            Edit.WaitBeforeOpening(true) to { it.waitBeforeOpening },
            Edit.WaitSeconds(45) to { it.waitSeconds },
            Edit.UnlockMinutes(5) to { it.unlockMinutes },
            Edit.Greyscale(GreyscaleMode.WHOLE_APP) to { it.greyscale },
            Edit.DailyLimit(120) to { it.dailyLimitMinutes },
        )
        val wanted = listOf(true, 45, 5, GreyscaleMode.WHOLE_APP, 120)
        edits.entries.zip(wanted).forEach { (edit, value) ->
            val one = applyEdit(samples.even, SocialApp.YOUTUBE, edit.key, rules::supports)
            assertEquals(value, edit.value(one.apps.getValue(SocialApp.YOUTUBE)))
            assertEquals(samples.even.apps - SocialApp.YOUTUBE, one.apps - SocialApp.YOUTUBE)
            assertTrue(applyEdit(samples.even, null, edit.key, rules::supports).apps.values.all { edit.value(it) == value })
        }
        val none = applyEdit(applyEdit(samples.even, null, Edit.DailyLimit(60), rules::supports), null, Edit.DailyLimit(null), rules::supports)
        assertTrue(none.apps.values.all { it.dailyLimitMinutes == null })
    }

    // Choosing apps

    @Test fun `only installed apps that are not added are offered`() {
        val s = settings(SocialApp.YOUTUBE to AppSettings())
        val facts = phone.copy(installed = setOf(SocialApp.YOUTUBE, SocialApp.TIKTOK, SocialApp.INSTAGRAM))
        assertEquals(listOf(SocialApp.INSTAGRAM, SocialApp.TIKTOK), pickLines(s, facts, all).map { it.face.app })
    }

    @Test fun `each app says what it starts with`() {
        val lines = pickLines(DimmerSettings(), phone, all).associate { it.face.app to plain(it.startsWith) }
        assertEquals("Reels blocked", lines[SocialApp.INSTAGRAM])
        assertEquals("Wait before opening", lines[SocialApp.TIKTOK])
        assertEquals("Everything allowed", lines[SocialApp.PINTEREST])
    }
}
