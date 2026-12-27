package app.dimmer.data

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.GreyscaleMode
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SettingsEdits
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import app.dimmer.core.rules.RuleSet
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
                mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK, Section.INSTAGRAM_REELS_BUTTON to SectionMode.BLOCK),
                greyscale = GreyscaleMode.SHORT_VIDEOS,
            ),
            SocialApp.TIKTOK to SettingsEdits.defaultsFor(SocialApp.TIKTOK, supports),
        ),
        schedules = listOf(
            Schedule(
                id = 3, days = setOf(Weekday.MONDAY, Weekday.SUNDAY), start = 22 * 60 + 5, end = 6 * 60,
                apps = setOf(SocialApp.INSTAGRAM, SocialApp.X), sections = setOf(Section.INSTAGRAM_FEED, Section.X_FOR_YOU),
                greyscale = true, enabled = false,
            ),
            Schedule(id = 1, days = Weekday.entries.toSet(), sections = setOf(Section.YOUTUBE_SHORTS)),
            Schedule(id = 2, apps = emptySet()),
        ),
        enabled = false, onboardingDone = true, accessibilityConsent = true, pictureConsent = false, theme = ThemeMode.DARK,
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
        open { store -> store.update { DimmerSettings(mapOf(SocialApp.X to AppSettings()), listOf(Schedule(id = 1))) } }
        assertEquals(
            """{"apps":{"x":{"sections":{},"greyscale":"OFF"}},"schedules":[{"id":1,"days":[],"start":540,"end":1020,""" +
                """"apps":null,"sections":[],"greyscale":false,"enabled":true}],"enabled":true,"onboardingDone":false,""" +
                """"accessibilityConsent":false,"pictureConsent":null,"theme":"SYSTEM","resetAfterDamage":false,"removingData":false}""",
            file.readText(),
        )
    }

    // Files from version 1

    /** What version 1 wrote for settings where every value had been changed. */
    private val version1 = """{"apps":{"instagram":{"sections":{"instagram_reels":"BLOCK","instagram_explore":"WAIT","instagram_stories":"ALLOW"},""" +
        """"waitBeforeOpening":true,"waitSeconds":45,"unlockMinutes":60,"greyscale":"SHORT_VIDEOS","dailyLimitMinutes":90},""" +
        """"tiktok":{"sections":{"tiktok_feed":"WAIT"},"waitBeforeOpening":false,"waitSeconds":10,"unlockMinutes":30,""" +
        """"greyscale":"WHOLE_APP","dailyLimitMinutes":null}},"enabled":false,"onboardingDone":true,""" +
        """"accessibilityConsent":true,"theme":"DARK","resetAfterDamage":false,"removingData":false}"""

    private val fromVersion1 = DimmerSettings(
        apps = mapOf(
            SocialApp.INSTAGRAM to AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK), GreyscaleMode.SHORT_VIDEOS),
            SocialApp.TIKTOK to AppSettings(greyscale = GreyscaleMode.WHOLE_APP),
        ),
        enabled = false, onboardingDone = true, accessibilityConsent = true, theme = ThemeMode.DARK,
    )

    @Test fun `a file from version 1 keeps everything but waits and limits`() = assertEquals(fromVersion1, load(version1))

    @Test fun `every section version 1 could block is still blocked`() {
        val sections = listOf(
            "instagram_feed", "instagram_reels", "instagram_explore", "instagram_stories", "tiktok_feed",
            "youtube_home", "youtube_shorts", "snapchat_spotlight", "snapchat_stories", "x_home", "x_for_you", "x_explore",
            "x_videos", "facebook_feed", "facebook_reels", "facebook_stories", "reddit_home", "reddit_popular",
            "reddit_videos", "threads_home", "pinterest_home",
        )
        val apps = sections.groupBy { it.substringBefore('_') }.entries.joinToString(",") { (app, own) ->
            """"$app":{"sections":{${own.joinToString(",") { """"$it":"BLOCK"""" }}}}"""
        }
        assertEquals(
            sections.toSet(),
            load("""{"apps":{$apps}}""").apps.values.flatMapTo(mutableSetOf()) { app -> app.sections.keys.map { it.savedName } },
        )
    }

    @Test fun `the first edit after the update writes a version 2 file`() {
        file.writeText(version1)
        open { store -> store.update { SettingsEdits.putSchedule(it, Schedule(id = 1)) } }
        val text = file.readText()
        for (old in listOf("WAIT", "wait", "unlock", "Limit")) assertEquals(old, false, old in text)
        assertEquals(fromVersion1.copy(schedules = listOf(Schedule(id = 1))), open { it.settings.first() })
    }

    @Test fun `a removal that version 1 did not finish is still known`() = assertEquals(
        DimmerSettings(removingData = true),
        load("""{"apps":{},"enabled":true,"onboardingDone":false,"accessibilityConsent":false,"theme":"SYSTEM","resetAfterDamage":false,"removingData":true}"""),
    )

    // Unknown and unusable values

    @Test fun `a file from a newer version keeps what this one knows`() {
        val s = load(
            """{"version":9,"apps":{
                "instagram":{"sections":{"instagram_reels":"BLOCK","instagram_notes":"BLOCK","instagram_stories":"HIDE"},
                             "greyscale":"SEPIA","newThing":{"a":[1]}},
                "bluesky":{"sections":{"bluesky_feed":"BLOCK"}},
                "youtube":{"greyscale":"WHOLE_APP"}},
              "schedules":[{"id":4,"name":"Work","days":["mon","holiday"],"start":60,"end":120,"apps":["x","bluesky"],
                            "sections":["x_home","bluesky_feed"],"greyscale":true,"enabled":true,"repeat":{"weeks":2}}],
              "onboardingDone":true,"accessibilityConsent":true,"theme":"MIDNIGHT"}""",
        )
        assertEquals(
            DimmerSettings(
                mapOf(
                    SocialApp.INSTAGRAM to AppSettings(mapOf(Section.INSTAGRAM_REELS to SectionMode.BLOCK)),
                    SocialApp.YOUTUBE to AppSettings(greyscale = GreyscaleMode.WHOLE_APP),
                ),
                listOf(Schedule(4, setOf(Weekday.MONDAY), 60, 120, setOf(SocialApp.X), setOf(Section.X_HOME), greyscale = true)),
                onboardingDone = true, accessibilityConsent = true,
            ),
            s,
        )
        open { store -> store.update { it.copy(theme = ThemeMode.LIGHT) } }
        assertEquals("after an edit", s.copy(theme = ThemeMode.LIGHT), open { it.settings.first() })
    }

    @Test fun `values of the wrong type fall back one by one`() {
        val s = load(
            """{"apps":{"instagram":{"sections":[],"greyscale":7},"youtube":5,"x":{"sections":{"x_home":null,"x_explore":{},"x_videos":"BLOCK"}}},
                "schedules":{"id":1},"enabled":"maybe","onboardingDone":true}""",
        )
        assertEquals(
            DimmerSettings(
                mapOf(
                    SocialApp.INSTAGRAM to AppSettings(), SocialApp.YOUTUBE to AppSettings(),
                    SocialApp.X to AppSettings(mapOf(Section.X_VIDEOS to SectionMode.BLOCK)),
                ),
                onboardingDone = true,
            ),
            s,
        )
    }

    @Test fun `a section saved under another app is dropped`() = assertEquals(
        AppSettings(), load("""{"apps":{"x":{"sections":{"instagram_reels":"BLOCK"}}}}""").apps[SocialApp.X],
    )

    // Schedules

    /** The schedules in the file, next to a good one with id 99 that must always survive. */
    private fun schedules(vararg json: String): List<Schedule> {
        val good = """{"id":99,"days":["fri"],"start":1,"end":2,"apps":null,"sections":[],"greyscale":true,"enabled":true}"""
        val all = load("""{"schedules":[${(json.toList() + good).joinToString(",")}],"onboardingDone":true}""")
        assertEquals(true, all.onboardingDone)
        assertEquals(Schedule(99, setOf(Weekday.FRIDAY), 1, 2, greyscale = true), all.schedules.last())
        return all.schedules.dropLast(1)
    }

    @Test fun `only null means every app`() {
        fun apps(value: String) = schedules("""{"id":1,"start":60,"end":120$value}""").map { it.apps }
        assertEquals(listOf(null), apps(""","apps":null"""))
        assertEquals(listOf(emptySet<SocialApp>()), apps(""","apps":[]"""))
        assertEquals(listOf(setOf(SocialApp.X)), apps(""","apps":["bluesky",null,7,{},["tiktok"],"x"]"""))
        assertEquals("only apps it doesn't know", listOf(emptySet<SocialApp>()), apps(""","apps":["bluesky"]"""))
        for (bad in listOf("", ""","apps":"x"""", ""","apps":{"x":true}""", ""","apps":7""", ""","apps":true""")) {
            assertEquals("'$bad'", emptyList<Any>(), apps(bad))
        }
    }

    @Test fun `a schedule without an id or times is dropped`() {
        for (bad in listOf(
            "null", "5", "[]", "{}", "\"x\"",
            """{"start":60,"end":120,"apps":null}""",
            """{"id":1,"end":120,"apps":null}""",
            """{"id":1,"start":60,"apps":null}""",
            """{"id":1,"start":"nine","end":120,"apps":null}""",
            """{"id":1,"start":60,"end":null,"apps":null}""",
            """{"id":{},"start":60,"end":120,"apps":null}""",
            """{"id":1,"start":"NaN","end":120,"apps":null}""",
        )) assertEquals(bad, emptyList<Schedule>(), schedules(bad))
    }

    @Test fun `unknown days and sections are dropped and the rest of the schedule is kept`() {
        assertEquals(
            listOf(Schedule(1, setOf(Weekday.TUESDAY), 60, 120, sections = setOf(Section.REDDIT_HOME))),
            schedules(
                """{"id":1,"days":["tue","MONDAY","someday",1,null],"start":60,"end":120,"apps":null,"enabled":true,
                    "sections":["reddit_home","reddit_home","reddit_answers",{},null]}""",
            ),
        )
        assertEquals(
            "lists that can't be read", listOf(Schedule(1, emptySet(), 60, 120)),
            schedules("""{"id":1,"days":"mon","start":60,"end":120,"apps":null,"sections":7,"greyscale":[],"enabled":true}"""),
        )
    }

    @Test fun `a schedule with times out of range is dropped, and saved ones are brought into range`() {
        fun times(start: String, end: String) =
            schedules("""{"id":1,"start":$start,"end":$end,"apps":null}""").single().let { it.start to it.end }
        assertEquals(540 to 1439, times("540", "1439"))
        // Two of them brought into range could be equal, and that means all day.
        for ((start, end) in listOf("-5" to "60", "-0.5" to "480", "540.9" to "600", "\"60\"" to "600", "60" to "1440", "2000" to "2100", "99999999999" to "-1e300", "1e999" to "1"))
            assertEquals("$start $end", emptyList<Schedule>(), schedules("""{"id":1,"start":$start,"end":$end,"apps":null,"enabled":true}"""))
        file.delete()
        open { store -> store.update { DimmerSettings(schedules = listOf(Schedule(1, start = -1, end = 5000))) } }
        assertEquals(listOf(Schedule(1, start = 0, end = 1439)), open { it.settings.first() }.schedules)
    }

    @Test fun `the first of two schedules with the same id is kept`() = assertEquals(
        listOf(60),
        schedules("""{"id":1,"start":60,"end":120,"apps":null}""", """{"id":1,"start":70,"end":120,"apps":null}""").map { it.start },
    )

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
            (apps.map { app -> store.edit { SettingsEdits.editApp(it, app) { a -> a.copy(greyscale = GreyscaleMode.WHOLE_APP) } } } +
                apps.flatMap { it.sections }.map { section -> store.edit { SettingsEdits.setSection(it, section, SectionMode.BLOCK) } } +
                (1..5).map { id -> store.edit { SettingsEdits.putSchedule(it, Schedule(id)) } } +
                store.edit { it.copy(theme = ThemeMode.DARK) }).joinAll()
        }
        val s = open { it.settings.first() }
        assertEquals(setOf(GreyscaleMode.WHOLE_APP), s.apps.values.mapTo(mutableSetOf()) { it.greyscale })
        assertEquals(apps.flatMap { it.sections }.toSet(), s.apps.values.flatMapTo(mutableSetOf()) { it.sections.keys })
        assertEquals((1..5).toSet(), s.schedules.mapTo(mutableSetOf()) { it.id })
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
