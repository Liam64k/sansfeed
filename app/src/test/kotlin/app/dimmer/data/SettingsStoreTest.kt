package app.dimmer.data

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.rules.RuleSet
import app.dimmer.core.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class SettingsStoreTest {
    private val supports = RuleSet.bundled()::supports

    @get:Rule val folder = TemporaryFolder()
    @get:Rule val timeout: Timeout = Timeout.seconds(20)
    private val file by lazy { folder.root.resolve("settings.json") }

    private val full = DimmerSettings(
        apps = mapOf(
            SocialApp.INSTAGRAM to AppSettings(
                mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK, Section.INSTAGRAM_EXPLORE to SectionMode.WAIT),
                waitBeforeOpening = true, waitSeconds = 45, unlockMinutes = 60,
                greyscale = GreyscaleMode.SHORT_VIDEOS, dailyLimitMinutes = 90,
            ),
            SocialApp.TIKTOK to SettingsEdits.defaultsFor(SocialApp.TIKTOK, supports),
        ),
        enabled = false, onboardingDone = true, accessibilityConsent = true, theme = ThemeMode.DARK,
    )

    /** Opens the file as the app would after a fresh start. */
    private fun <T> open(block: suspend (SettingsStore) -> T): T =
        withFileStore(file, SettingsSerializer, whenCorrupted = settingsWhenCorrupted) { block(DataStoreSettingsStore(it)) }

    private fun load(json: String): DimmerSettings {
        file.writeText(json)
        return open { it.settings.first() }
    }

    @Test fun `first start gives the defaults`() = assertEquals(DimmerSettings(), open { it.settings.first() })

    @Test fun `settings survive a restart`() {
        open { store -> store.update { full } }
        assertEquals(full, open { it.settings.first() })
    }

    @Test fun `saved data states every value, so a later change of defaults cannot alter it`() {
        open { store -> store.update { DimmerSettings(mapOf(SocialApp.X to AppSettings())) } }
        val text = file.readText()
        for (key in listOf("waitBeforeOpening", "waitSeconds", "unlockMinutes", "greyscale", "dailyLimitMinutes", "enabled", "theme")) {
            assertEquals(key, true, "\"$key\"" in text)
        }
    }

    @Test fun `unknown apps, sections, modes and fields are skipped and the rest is kept`() {
        val s = load(
            """{"apps":{
                "instagram":{"sections":{"instagram_reels":"BLOCK","instagram_notes":"BLOCK","instagram_stories":"HIDE"},
                             "waitSeconds":20,"greyscale":"SEPIA","newThing":{"a":[1]}},
                "bluesky":{"sections":{"bluesky_feed":"WAIT"}},
                "youtube":{"dailyLimitMinutes":60}},
              "onboardingDone":true,"accessibilityConsent":true,"theme":"MIDNIGHT","schedule":[1,2]}""",
        )
        assertEquals(
            DimmerSettings(
                mapOf(
                    SocialApp.INSTAGRAM to AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK), waitSeconds = 20),
                    SocialApp.YOUTUBE to AppSettings(dailyLimitMinutes = 60),
                ),
                onboardingDone = true, accessibilityConsent = true,
            ),
            s,
        )
    }

    @Test fun `an edit after reading newer data keeps the settings this version knows`() {
        file.writeText("""{"apps":{"instagram":{"waitSeconds":20},"bluesky":{}},"onboardingDone":true}""")
        open { store -> store.update { it.copy(theme = ThemeMode.LIGHT) } }
        assertEquals(
            DimmerSettings(mapOf(SocialApp.INSTAGRAM to AppSettings(waitSeconds = 20)), onboardingDone = true, theme = ThemeMode.LIGHT),
            open { it.settings.first() },
        )
    }

    @Test fun `values of the wrong type fall back one by one`() {
        val s = load(
            """{"apps":{"instagram":{"sections":[],"waitSeconds":"soon","unlockMinutes":null,"waitBeforeOpening":7,"dailyLimitMinutes":{}},
                "youtube":5},"enabled":"maybe","onboardingDone":true}""",
        )
        assertEquals(
            DimmerSettings(mapOf(SocialApp.INSTAGRAM to AppSettings(), SocialApp.YOUTUBE to AppSettings()), onboardingDone = true),
            s,
        )
    }

    @Test fun `out of range numbers are brought into range when read`() {
        fun numbers(wait: String, unlock: String, limit: String) =
            load("""{"apps":{"x":{"waitSeconds":$wait,"unlockMinutes":$unlock,"dailyLimitMinutes":$limit}}}""")
                .apps.getValue(SocialApp.X).let { Triple(it.waitSeconds, it.unlockMinutes, it.dailyLimitMinutes) }
        assertEquals(Triple(5, 5, null), numbers("-5", "0", "-10"))
        assertEquals(Triple(60, 60, 240), numbers("99999999999", "1e300", "100000"))
        assertEquals(Triple(10, 30, null), numbers("null", "null", "null"))
    }

    @Test fun `out of range numbers are brought into range when saved`() {
        open { store -> store.update { DimmerSettings(mapOf(SocialApp.X to AppSettings(waitSeconds = 0, unlockMinutes = 999))) } }
        assertEquals(AppSettings(waitSeconds = 5, unlockMinutes = 60), open { it.settings.first() }.apps[SocialApp.X])
    }

    @Test fun `corrupted data gives the defaults with a note and can be saved over`() {
        for (bad in listOf("", "{", "not json", "[]", "null", "7", "\u0000\u0000\u0000", """{"apps":{"instagram":""")) {
            assertEquals("'$bad'", DimmerSettings(resetAfterDamage = true), load(bad))
            file.writeText(bad)
            open { store -> store.update { full } }
            assertEquals("'$bad'", full, open { it.settings.first() })
        }
    }

    @Test fun `the note about damaged settings stays until setup is finished`() {
        assertEquals(true, load("{").resetAfterDamage)
        assertEquals("after a restart", true, open { it.settings.first() }.resetAfterDamage)
        open { store -> store.update { it.copy(theme = ThemeMode.DARK) } }
        assertEquals("after another edit", true, open { it.settings.first() }.resetAfterDamage)
        open { store -> store.update { it.copy(onboardingDone = true) } }
        assertEquals("after setup", false, open { it.settings.first() }.resetAfterDamage)
    }

    @Test fun `a fresh start and settings from an older version have no note about damage`() {
        assertEquals(false, open { it.settings.first() }.resetAfterDamage)
        assertEquals(false, load("""{"apps":{"x":{}},"onboardingDone":false}""").resetAfterDamage)
    }

    @Test fun `an unfinished removal is remembered after a restart`() {
        open { store -> store.update { DimmerSettings(removingData = true) } }
        assertEquals(DimmerSettings(removingData = true), open { it.settings.first() })
    }

    @Test fun `edits at the same moment are all kept`() {
        val apps = SocialApp.entries
        open { store ->
            store.update { SettingsEdits.addApps(it, apps, supports) }
            (apps.map { app -> store.edit { SettingsEdits.editApp(it, app) { a -> a.copy(waitSeconds = 45) } } } +
                apps.map { app -> store.edit { SettingsEdits.editApp(it, app) { a -> a.copy(dailyLimitMinutes = 120) } } } +
                store.edit { it.copy(theme = ThemeMode.DARK) }).joinAll()
        }
        val s = open { it.settings.first() }
        assertEquals(45, SettingsEdits.common(s) { it.waitSeconds })
        assertEquals(120, SettingsEdits.common(s) { it.dailyLimitMinutes })
        assertEquals(ThemeMode.DARK, s.theme)
    }

    private fun SettingsStore.edit(change: (DimmerSettings) -> DimmerSettings) =
        CoroutineScope(Dispatchers.Default).launch { update(change) }

    @Test fun `a mistake inside an edit reaches the caller and changes nothing`() {
        open { store -> store.update { full } }
        assertThrows(IllegalStateException::class.java) { open { store -> store.update { error("bug") } } }
        assertEquals(full, open { it.settings.first() })
    }

    // Disk problems

    private val disk = TestDisk()
    private fun <T> onDisk(block: suspend (SettingsStore) -> T): T =
        withFileStore(file, SettingsSerializer, disk, settingsWhenCorrupted) { block(DataStoreSettingsStore(it)) }

    @Test fun `a failed save throws and keeps the last saved settings`() = onDisk { store ->
        store.update { full }
        disk.full = true
        assertWriteFails { store.update { DimmerSettings() } }
        assertEquals(full, store.settings.first())
        disk.full = false
        store.update { it.copy(theme = ThemeMode.LIGHT) }
        assertEquals("a second try works", full.copy(theme = ThemeMode.LIGHT), store.settings.first())
    }

    @Test fun `settings that cannot be read for a moment never look like the defaults`() {
        open { store -> store.update { full } }
        disk.unreadable = true
        onDisk { store ->
            val seen = mutableListOf<DimmerSettings>()
            val watching = CoroutineScope(Dispatchers.Default).launch { store.settings.take(1).toList(seen) }
            delay(1_000)
            assertEquals(emptyList<DimmerSettings>(), seen)
            assertWriteFails { store.update { it.copy(enabled = true) } }
            disk.unreadable = false
            watching.join()
            assertEquals(listOf(full), seen)
        }
    }

    @Test fun `corrupted settings on a full disk give the defaults instead of hanging`() {
        file.writeText("{")
        disk.full = true
        onDisk { store ->
            assertEquals(DimmerSettings(resetAfterDamage = true), store.settings.first())
            assertWriteFails { store.update { full } }
            disk.full = false
            store.update { full }
            assertEquals(full, store.settings.first { it == full })
        }
    }
}
