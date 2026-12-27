package app.dimmer.core.model

import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionMode.*
import app.dimmer.core.model.SocialApp.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEditsTest {
    /** Fixed here, so that new rules don't change what these tests mean. */
    private val hidden = setOf(X_EXPLORE, X_VIDEOS, REDDIT_POPULAR, THREADS_HOME, SNAPCHAT_SPOTLIGHT_BUTTON)
    private val supports = { section: Section -> section !in hidden }
    private val none = DimmerSettings()
    private fun with(vararg apps: SocialApp) = SettingsEdits.addApps(none, apps.toList(), supports)
    private fun group(name: String) = SectionGroup.all.single { it.displayName == name }
    private val videos = group(SectionGroup.SHORT_VIDEOS)
    private val suggested = group(SectionGroup.SUGGESTED)
    private val buttons = group(SectionGroup.BUTTONS)
    private fun DimmerSettings.of(app: SocialApp) = apps.getValue(app)
    private fun DimmerSettings.set(section: Section, mode: SectionMode) = SettingsEdits.setSection(this, section, mode)
    private fun DimmerSettings.set(group: SectionGroup, mode: SectionMode) = SettingsEdits.setGroup(this, group, mode, supports)

    // Defaults

    @Test fun `defaults block short videos and allow everything else`() {
        for (app in SocialApp.entries - TIKTOK) {
            val defaults = SettingsEdits.defaultsFor(app) { true }
            for (section in app.sections) {
                assertEquals(section.name, if (section.isShortVideo) BLOCK else ALLOW, defaults.modeOf(section))
            }
            assertEquals(app.name, GreyscaleMode.OFF, defaults.greyscale)
        }
    }

    @Test fun `TikTok starts with following only and its feed allowed`() {
        assertEquals(AppSettings(mapOf(TIKTOK_SUGGESTED to BLOCK)), SettingsEdits.defaultsFor(TIKTOK, supports))
        assertEquals("not when that can't be recognised", AppSettings(), SettingsEdits.defaultsFor(TIKTOK) { it != TIKTOK_SUGGESTED })
    }

    // Adding and removing

    @Test fun `apps added together each get their own defaults`() {
        val s = with(TIKTOK, INSTAGRAM)
        assertEquals(SettingsEdits.defaultsFor(TIKTOK, supports), s.of(TIKTOK))
        assertEquals(SettingsEdits.defaultsFor(INSTAGRAM, supports), s.of(INSTAGRAM))
    }

    @Test fun `adding an app again keeps its settings`() {
        val s = with(INSTAGRAM).set(INSTAGRAM_REELS, ALLOW)
        assertSame(s, SettingsEdits.addApps(s, listOf(INSTAGRAM), supports))
    }

    @Test fun `a new app copies what all current apps share`() {
        val s = SettingsEdits.setGreyscaleEverywhere(
            with(INSTAGRAM, YOUTUBE).set(videos, ALLOW).set(group("Home feed"), BLOCK).set(buttons, BLOCK),
            GreyscaleMode.WHOLE_APP, supports,
        )
        val added = SettingsEdits.addApps(s, listOf(FACEBOOK), supports).of(FACEBOOK)
        assertEquals(AppSettings(mapOf(FACEBOOK_FEED to BLOCK, FACEBOOK_REELS_BUTTON to BLOCK), GreyscaleMode.WHOLE_APP), added)
    }

    @Test fun `a new app copies following only`() {
        val s = with(INSTAGRAM, X).set(suggested, BLOCK)
        assertEquals(BLOCK, SettingsEdits.addApps(s, listOf(THREADS), supports).of(THREADS).modeOf(THREADS_SUGGESTED))
    }

    @Test fun `a new app uses its defaults where current apps differ`() {
        val s = SettingsEdits.editApp(with(INSTAGRAM, YOUTUBE).set(YOUTUBE_SHORTS, ALLOW).set(YOUTUBE_HOME, BLOCK), YOUTUBE) {
            it.copy(greyscale = GreyscaleMode.WHOLE_APP)
        }
        assertEquals(SettingsEdits.defaultsFor(FACEBOOK, supports), SettingsEdits.addApps(s, listOf(FACEBOOK), supports).of(FACEBOOK))
    }

    @Test fun `TikTok added later still starts with following only and its feed allowed`() {
        val s = with(INSTAGRAM).set(group("Explore"), BLOCK)
        assertEquals(SettingsEdits.defaultsFor(TIKTOK, supports), SettingsEdits.addApps(s, listOf(TIKTOK), supports).of(TIKTOK))
    }

    @Test fun `TikTok's own start does not spread to other apps`() {
        assertEquals(SettingsEdits.defaultsFor(INSTAGRAM, supports), SettingsEdits.addApps(with(TIKTOK), listOf(INSTAGRAM), supports).of(INSTAGRAM))
    }

    @Test fun `apps without short videos do not decide the short video setting`() {
        assertEquals(BLOCK, SettingsEdits.addApps(with(THREADS), listOf(INSTAGRAM), supports).of(INSTAGRAM).modeOf(INSTAGRAM_REELS))
    }

    @Test fun `removing an app leaves the others`() {
        val s = SettingsEdits.removeApp(with(INSTAGRAM, YOUTUBE), INSTAGRAM)
        assertEquals(setOf(YOUTUBE), s.apps.keys)
        assertEquals(s, SettingsEdits.removeApp(s, INSTAGRAM))
    }

    @Test fun `putting an app back never replaces newer settings`() {
        val old = with(INSTAGRAM).of(INSTAGRAM).copy(greyscale = GreyscaleMode.WHOLE_APP)
        assertEquals(old, SettingsEdits.putBack(none, INSTAGRAM, old).of(INSTAGRAM))
        val again = with(INSTAGRAM)
        assertSame(again, SettingsEdits.putBack(again, INSTAGRAM, old))
    }

    // Sections without a rule

    @Test fun `a hidden section is never written`() {
        var s = with(*SocialApp.entries.toTypedArray())
        for (group in SectionGroup.all) s = s.set(group, BLOCK)
        for (section in SocialApp.entries.flatMap { it.sections }) {
            assertEquals(section.name, section !in hidden, section in s.of(section.app).sections)
        }
        val later = SettingsEdits.addApps(SettingsEdits.removeApp(s, X), listOf(X), supports).of(X)
        assertTrue(later.sections.keys.none { it in hidden })
    }

    @Test fun `a hidden section has no influence`() {
        // Saved by an older version, or before its rule was taken out.
        val old = DimmerSettings(mapOf(X to AppSettings(mapOf(X_VIDEOS to BLOCK)), INSTAGRAM to AppSettings()))
        assertEquals(setOf(ALLOW), SettingsEdits.modesOf(old, videos, supports))
        assertEquals(ALLOW, SettingsEdits.addApps(old, listOf(YOUTUBE), supports).of(YOUTUBE).modeOf(YOUTUBE_SHORTS))
    }

    // Greyscale only in short videos

    @Test fun `short video greyscale from all apps leaves apps without short videos alone`() {
        val s = SettingsEdits.editApp(with(INSTAGRAM, THREADS, PINTEREST), THREADS) { it.copy(greyscale = GreyscaleMode.WHOLE_APP) }
        val after = SettingsEdits.setGreyscaleEverywhere(s, GreyscaleMode.SHORT_VIDEOS, supports)
        assertEquals(GreyscaleMode.SHORT_VIDEOS, after.of(INSTAGRAM).greyscale)
        assertEquals(GreyscaleMode.WHOLE_APP, after.of(THREADS).greyscale)
        assertEquals(GreyscaleMode.OFF, after.of(PINTEREST).greyscale)
        assertNull("a real difference is not hidden", SettingsEdits.commonGreyscale(after, supports))
        assertEquals(GreyscaleMode.SHORT_VIDEOS, SettingsEdits.commonGreyscale(SettingsEdits.removeApp(after, THREADS), supports))
        assertEquals(GreyscaleMode.OFF, SettingsEdits.commonGreyscale(SettingsEdits.setGreyscaleEverywhere(after, GreyscaleMode.OFF, supports), supports))
        assertNull(SettingsEdits.commonGreyscale(none, supports))
    }

    @Test fun `a new app without short videos doesn't copy short video greyscale`() {
        val s = SettingsEdits.setGreyscaleEverywhere(with(INSTAGRAM), GreyscaleMode.SHORT_VIDEOS, supports)
        val added = SettingsEdits.addApps(s, listOf(THREADS, YOUTUBE), supports)
        assertEquals(GreyscaleMode.OFF, added.of(THREADS).greyscale)
        assertEquals(GreyscaleMode.SHORT_VIDEOS, added.of(YOUTUBE).greyscale)
    }

    // Editing

    @Test fun `editing one app leaves the others`() {
        val before = with(INSTAGRAM, YOUTUBE)
        val after = SettingsEdits.editApp(before, INSTAGRAM) { it.copy(greyscale = GreyscaleMode.WHOLE_APP) }
        assertEquals(GreyscaleMode.WHOLE_APP, after.of(INSTAGRAM).greyscale)
        assertEquals(before.of(YOUTUBE), after.of(YOUTUBE))
    }

    @Test fun `editing an app that is not added does not add it`() {
        val s = with(INSTAGRAM)
        assertEquals(s, SettingsEdits.editApp(s, YOUTUBE) { it.copy(greyscale = GreyscaleMode.WHOLE_APP) })
        assertEquals(s, s.set(YOUTUBE_SHORTS, BLOCK))
    }

    @Test fun `a section can be blocked and allowed again`() {
        val start = with(INSTAGRAM)
        for (section in INSTAGRAM.sections.filterNot { it.isShortVideo }) {
            val blocked = start.set(section, BLOCK)
            assertEquals(section.name, BLOCK, blocked.of(INSTAGRAM).modeOf(section))
            assertEquals(section.name, start, blocked.set(section, ALLOW))
        }
    }

    @Test fun `short videos everywhere leaves other sections alone`() {
        val start = with(INSTAGRAM, TIKTOK, THREADS).set(INSTAGRAM_STORIES, BLOCK)
        val s = start.set(videos, BLOCK)
        assertEquals(BLOCK, s.of(TIKTOK).modeOf(TIKTOK_FEED))
        assertEquals(setOf(INSTAGRAM_REELS, INSTAGRAM_STORIES), s.of(INSTAGRAM).sections.keys)
        assertEquals(start.of(THREADS), s.of(THREADS))
        val onlyButton = start.set(videos, ALLOW).set(buttons, BLOCK)
        assertEquals("the button and the page are separate", setOf(INSTAGRAM_REELS_BUTTON, INSTAGRAM_STORIES), onlyButton.of(INSTAGRAM).sections.keys)
    }

    @Test fun `an all apps edit followed by a single app edit keeps the single app edit`() {
        var s = with(INSTAGRAM, YOUTUBE).set(videos, BLOCK)
        assertEquals(setOf(BLOCK), SettingsEdits.modesOf(s, videos, supports))
        s = s.set(INSTAGRAM_REELS, ALLOW)
        assertEquals(BLOCK, s.of(YOUTUBE).modeOf(YOUTUBE_SHORTS))
        assertEquals(setOf(ALLOW, BLOCK), SettingsEdits.modesOf(s, videos, supports))
        s = SettingsEdits.editAll(s) { it.copy(greyscale = GreyscaleMode.WHOLE_APP) }
        assertEquals("a later edit touches nothing else", ALLOW, s.of(INSTAGRAM).modeOf(INSTAGRAM_REELS))
        assertEquals(setOf(BLOCK), SettingsEdits.modesOf(s.set(videos, BLOCK), videos, supports))
    }

    @Test fun `there are no modes without an app that has the section`() {
        assertTrue(SettingsEdits.modesOf(none, videos, supports).isEmpty())
        assertTrue(SettingsEdits.modesOf(with(THREADS), videos, supports).isEmpty())
    }

    // Schedules

    @Test fun `schedules are added, replaced in place and removed by id`() {
        val a = Schedule(1, setOf(Weekday.MONDAY))
        val b = Schedule(2, setOf(Weekday.SUNDAY))
        val both = SettingsEdits.putSchedule(SettingsEdits.putSchedule(none, a), b)
        assertEquals(listOf(a, b), both.schedules)
        val later = a.copy(start = 600)
        assertEquals(listOf(later, b), SettingsEdits.putSchedule(both, later).schedules)
        assertEquals(listOf(b), SettingsEdits.removeSchedule(both, 1).schedules)
        assertEquals(both, SettingsEdits.removeSchedule(both, 3))
    }

    @Test fun `a new schedule id is never one in use`() {
        assertEquals(1, SettingsEdits.newScheduleId(none))
        var s = none
        repeat(3) { s = SettingsEdits.putSchedule(s, Schedule(SettingsEdits.newScheduleId(s))) }
        assertEquals(3, s.schedules.map { it.id }.toSet().size)
        val gap = SettingsEdits.removeSchedule(s, s.schedules[1].id)
        assertTrue(SettingsEdits.newScheduleId(gap) !in gap.schedules.map { it.id })
    }

    @Test fun `a group in a schedule holds the sections of every app`() {
        val on = SettingsEdits.setGroup(Schedule(1, sections = setOf(INSTAGRAM_STORIES)), videos, true)
        assertEquals(videos.sections + INSTAGRAM_STORIES, on.sections)
        assertEquals(setOf(INSTAGRAM_STORIES), SettingsEdits.setGroup(on, videos, false).sections)
    }

    @Test fun `changing apps leaves the schedules`() {
        val s = SettingsEdits.putSchedule(with(INSTAGRAM), Schedule(1, apps = setOf(INSTAGRAM)))
        assertEquals(s.schedules, SettingsEdits.removeApp(s, INSTAGRAM).schedules)
        assertEquals(s.schedules, SettingsEdits.addApps(s, listOf(X), supports).schedules)
    }

    // Values that make no sense

    @Test fun `schedule times outside the day become the nearest time`() {
        fun fix(start: Int, end: Int) = SettingsEdits.putSchedule(none, Schedule(1, start = start, end = end)).schedules.single().let { it.start to it.end }
        assertEquals(0 to 1439, fix(-1, 1440))
        assertEquals(1439 to 0, fix(Int.MAX_VALUE, Int.MIN_VALUE))
        assertEquals(0 to 1439, fix(0, 1439))
        val saved = DimmerSettings(schedules = listOf(Schedule(1, start = 5000), Schedule(1), Schedule(2)))
        assertEquals("an id is used once", listOf(Schedule(1, start = 1439), Schedule(2)), SettingsEdits.valid(saved).schedules)
    }

    @Test fun `an app never keeps another app's sections, nor a note that one is allowed`() {
        val s = SettingsEdits.editAll(with(INSTAGRAM, YOUTUBE)) { it.copy(sections = mapOf(INSTAGRAM_REELS to BLOCK, YOUTUBE_HOME to ALLOW)) }
        assertEquals(mapOf(INSTAGRAM_REELS to BLOCK), s.of(INSTAGRAM).sections)
        assertEquals(emptyMap<Section, SectionMode>(), s.of(YOUTUBE).sections)
    }

    @Test fun `valid settings stay as they are`() {
        val s = SettingsEdits.putSchedule(with(*SocialApp.entries.toTypedArray()), Schedule(1, setOf(Weekday.FRIDAY), 1320, 420, setOf(X), setOf(X_HOME), true))
        assertEquals(s, SettingsEdits.valid(s))
    }

    @Test fun `the note about damaged settings ends with setup`() {
        assertTrue(SettingsEdits.valid(DimmerSettings(resetAfterDamage = true)).resetAfterDamage)
        assertEquals(DimmerSettings(onboardingDone = true), SettingsEdits.valid(DimmerSettings(resetAfterDamage = true, onboardingDone = true)))
    }

    @Test fun `while all data is being removed there are no apps, schedules or choices`() = assertEquals(
        DimmerSettings(removingData = true),
        SettingsEdits.valid(with(X).copy(schedules = listOf(Schedule(1)), onboardingDone = true, accessibilityConsent = true, removingData = true)),
    )
}
