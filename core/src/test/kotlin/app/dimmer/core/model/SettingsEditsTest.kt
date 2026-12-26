package app.dimmer.core.model

import app.dimmer.core.model.Section.*
import app.dimmer.core.model.SectionMode.*
import app.dimmer.core.model.SocialApp.*
import app.dimmer.core.rules.RuleSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEditsTest {
    private val supports = RuleSet.bundled()::supports
    private val none = DimmerSettings()
    private fun with(vararg apps: SocialApp) = SettingsEdits.addApps(none, apps.toList(), supports)
    private val videos = SectionGroup.all.single { it.displayName == SectionGroup.SHORT_VIDEOS }
    private fun group(name: String) = SectionGroup.all.single { it.displayName == name }
    private fun DimmerSettings.of(app: SocialApp) = apps.getValue(app)

    // Defaults

    @Test fun `defaults block short videos and allow everything else`() {
        for (app in SocialApp.entries - TIKTOK) {
            val defaults = SettingsEdits.defaultsFor(app) { true }
            for (section in app.sections) {
                assertEquals(section.name, if (section.isShortVideo) BLOCK else ALLOW, defaults.modeOf(section))
            }
            assertFalse(app.name, defaults.waitBeforeOpening)
            assertNull(app.name, defaults.dailyLimitMinutes)
            assertEquals(app.name, GreyscaleMode.OFF, defaults.greyscale)
        }
    }

    @Test fun `TikTok starts with a wait and its feed allowed`() {
        val defaults = SettingsEdits.defaultsFor(TIKTOK, supports)
        assertEquals(ALLOW, defaults.modeOf(TIKTOK_FEED))
        assertTrue(defaults.waitBeforeOpening)
        assertEquals(10, defaults.waitSeconds)
        assertEquals(30, defaults.unlockMinutes)
    }

    // Adding and removing

    @Test fun `apps added together each get their own defaults`() {
        val s = with(TIKTOK, INSTAGRAM)
        assertEquals(SettingsEdits.defaultsFor(TIKTOK, supports), s.of(TIKTOK))
        assertEquals(SettingsEdits.defaultsFor(INSTAGRAM, supports), s.of(INSTAGRAM))
    }

    @Test fun `adding an app again keeps its settings`() {
        val s = SettingsEdits.setSection(with(INSTAGRAM), INSTAGRAM_REELS, WAIT)
        assertSame(s, SettingsEdits.addApps(s, listOf(INSTAGRAM), supports))
    }

    @Test fun `a new app copies what all current apps share`() {
        val s = SettingsEdits.editAll(SettingsEdits.setGroup(with(INSTAGRAM, YOUTUBE), videos, WAIT, supports)) {
            it.copy(waitBeforeOpening = true, waitSeconds = 20, unlockMinutes = 15,
                greyscale = GreyscaleMode.WHOLE_APP, dailyLimitMinutes = 60)
        }
        val added = SettingsEdits.addApps(s, listOf(FACEBOOK), supports).of(FACEBOOK)
        assertEquals(AppSettings(mapOf(FACEBOOK_REELS to WAIT), true, 20, 15, GreyscaleMode.WHOLE_APP, 60), added)
    }

    @Test fun `a new app uses its defaults where current apps differ`() {
        var s = SettingsEdits.setSection(with(INSTAGRAM, YOUTUBE), YOUTUBE_SHORTS, WAIT)
        s = SettingsEdits.editApp(s, YOUTUBE) { it.copy(waitSeconds = 60, dailyLimitMinutes = 30, unlockMinutes = 5) }
        s = SettingsEdits.editApp(s, INSTAGRAM) { it.copy(unlockMinutes = 5) }
        val added = SettingsEdits.addApps(s, listOf(SNAPCHAT), supports).of(SNAPCHAT)
        assertEquals(BLOCK, added.modeOf(SNAPCHAT_SPOTLIGHT))
        assertEquals(10, added.waitSeconds)
        assertNull(added.dailyLimitMinutes)
        assertEquals("shared values are still copied", 5, added.unlockMinutes)
    }

    @Test fun `TikTok added later still starts with a wait and its feed allowed`() {
        assertEquals(SettingsEdits.defaultsFor(TIKTOK, supports), SettingsEdits.addApps(with(INSTAGRAM), listOf(TIKTOK), supports).of(TIKTOK))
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

    @Test fun `a new app copies every section group its apps share`() {
        val s = SettingsEdits.setGroup(SettingsEdits.setGroup(with(INSTAGRAM, X), group("Home feed"), WAIT, supports), group("Stories"), BLOCK, supports)
        val added = SettingsEdits.addApps(s, listOf(FACEBOOK, REDDIT), supports)
        assertEquals(mapOf(FACEBOOK_REELS to BLOCK, FACEBOOK_FEED to WAIT, FACEBOOK_STORIES to BLOCK), added.of(FACEBOOK).sections)
        assertEquals(WAIT, added.of(REDDIT).modeOf(REDDIT_HOME))
        // Where they differ, the new app keeps its own start.
        val mixed = SettingsEdits.setSection(s, X_HOME, BLOCK)
        assertEquals(ALLOW, SettingsEdits.addApps(mixed, listOf(FACEBOOK), supports).of(FACEBOOK).modeOf(FACEBOOK_FEED))
    }

    @Test fun `putting an app back never replaces newer settings`() {
        val old = with(INSTAGRAM).of(INSTAGRAM).copy(waitSeconds = 60)
        assertEquals(old, SettingsEdits.putBack(none, INSTAGRAM, old).of(INSTAGRAM))
        val again = with(INSTAGRAM)
        assertSame(again, SettingsEdits.putBack(again, INSTAGRAM, old))
    }

    // Sections without a rule

    @Test fun `a hidden section is never written`() {
        val hidden = Section.entries.filterNot(supports)
        assertTrue(hidden.isNotEmpty())
        var s = with(*SocialApp.entries.toTypedArray())
        for (group in SectionGroup.all) s = SettingsEdits.setGroup(s, group, WAIT, supports)
        for (section in Section.entries) {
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
        val after = SettingsEdits.editApp(before, INSTAGRAM) { it.copy(dailyLimitMinutes = 45) }
        assertEquals(45, after.of(INSTAGRAM).dailyLimitMinutes)
        assertEquals(before.of(YOUTUBE), after.of(YOUTUBE))
    }

    @Test fun `editing an app that is not added does not add it`() {
        val s = with(INSTAGRAM)
        assertEquals(s, SettingsEdits.editApp(s, YOUTUBE) { it.copy(waitSeconds = 60) })
        assertEquals(s, SettingsEdits.setSection(s, YOUTUBE_SHORTS, WAIT))
    }

    @Test fun `every section mode can be set and undone`() {
        val start = with(INSTAGRAM)
        for (mode in SectionMode.entries) {
            assertEquals(mode, SettingsEdits.setSection(start, INSTAGRAM_STORIES, mode).of(INSTAGRAM).modeOf(INSTAGRAM_STORIES))
        }
        val undone = SettingsEdits.setSection(SettingsEdits.setSection(start, INSTAGRAM_STORIES, BLOCK), INSTAGRAM_STORIES, ALLOW)
        assertEquals(start, undone)
    }

    @Test fun `short videos everywhere leaves other sections alone`() {
        val start = SettingsEdits.setSection(with(INSTAGRAM, TIKTOK, THREADS), INSTAGRAM_STORIES, WAIT)
        val s = SettingsEdits.setGroup(start, videos, BLOCK, supports)
        assertEquals(BLOCK, s.of(INSTAGRAM).modeOf(INSTAGRAM_REELS))
        assertEquals(BLOCK, s.of(TIKTOK).modeOf(TIKTOK_FEED))
        assertEquals(WAIT, s.of(INSTAGRAM).modeOf(INSTAGRAM_STORIES))
        assertEquals(start.of(THREADS), s.of(THREADS))
    }

    @Test fun `an all apps edit followed by a single app edit keeps the single app edit`() {
        var s = SettingsEdits.editAll(with(INSTAGRAM, YOUTUBE)) { it.copy(waitSeconds = 30) }
        s = SettingsEdits.setGroup(s, videos, WAIT, supports)
        assertEquals(30, SettingsEdits.common(s) { it.waitSeconds })
        assertEquals(setOf(WAIT), SettingsEdits.modesOf(s, videos, supports))

        s = SettingsEdits.editApp(s, INSTAGRAM) { it.copy(waitSeconds = 5) }
        s = SettingsEdits.setSection(s, INSTAGRAM_REELS, ALLOW)
        assertEquals(5, s.of(INSTAGRAM).waitSeconds)
        assertEquals(30, s.of(YOUTUBE).waitSeconds)
        assertNull(SettingsEdits.common(s) { it.waitSeconds })
        assertEquals(setOf(ALLOW, WAIT), SettingsEdits.modesOf(s, videos, supports))

        s = SettingsEdits.editAll(s) { it.copy(waitSeconds = 20) }
        assertEquals("a later All apps edit wins again", 20, SettingsEdits.common(s) { it.waitSeconds })
        assertEquals("and touches nothing else", ALLOW, s.of(INSTAGRAM).modeOf(INSTAGRAM_REELS))
    }

    // Shared values

    @Test fun `nothing is shared when there are no apps`() {
        assertNull(SettingsEdits.common(none) { it.waitSeconds })
        assertTrue(SettingsEdits.modesOf(none, videos, supports).isEmpty())
        assertTrue(SettingsEdits.modesOf(with(THREADS), videos, supports).isEmpty())
    }

    // Numbers and sections that make no sense

    @Test fun `every offered choice is kept as it is`() {
        for (wait in AppSettings.WAIT_SECONDS_CHOICES) for (unlock in AppSettings.UNLOCK_MINUTES_CHOICES)
            for (limit in AppSettings.DAILY_LIMIT_CHOICES) {
                val s = DimmerSettings(mapOf(X to AppSettings(waitSeconds = wait, unlockMinutes = unlock, dailyLimitMinutes = limit)))
                assertEquals(s, SettingsEdits.valid(s))
            }
    }

    @Test fun `while all data is being removed there are no apps and no choices`() = assertEquals(
        DimmerSettings(removingData = true),
        SettingsEdits.valid(with(X).copy(onboardingDone = true, accessibilityConsent = true, removingData = true)),
    )

    @Test fun `out of range numbers become the nearest choice`() {
        fun fix(wait: Int, unlock: Int, limit: Int?) = SettingsEdits
            .editApp(with(X), X) { it.copy(waitSeconds = wait, unlockMinutes = unlock, dailyLimitMinutes = limit) }.of(X)
            .let { Triple(it.waitSeconds, it.unlockMinutes, it.dailyLimitMinutes) }
        assertEquals(Triple(5, 5, null), fix(-1, 0, 0))
        assertEquals(Triple(5, 5, null), fix(Int.MIN_VALUE, Int.MIN_VALUE, Int.MIN_VALUE))
        assertEquals(Triple(60, 60, 240), fix(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(Triple(15, 30, 15), fix(16, 40, 1))
    }

    @Test fun `an app never keeps another app's sections`() {
        val s = SettingsEdits.editAll(with(INSTAGRAM, YOUTUBE)) { it.copy(sections = mapOf(INSTAGRAM_REELS to WAIT)) }
        assertEquals(mapOf(INSTAGRAM_REELS to WAIT), s.of(INSTAGRAM).sections)
        assertEquals(emptyMap<Section, SectionMode>(), s.of(YOUTUBE).sections)
    }
}
