package app.dimmer.data

import app.dimmer.core.model.AppSettings
import app.dimmer.core.model.DimmerSettings
import app.dimmer.core.model.Schedule
import app.dimmer.core.model.Section
import app.dimmer.core.model.SectionMode
import app.dimmer.core.model.SocialApp
import app.dimmer.core.model.ThemeMode
import app.dimmer.core.model.Weekday
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Runs the real queries and files on a phone. The rules themselves are tested on the PC. */
class StorageDeviceTest {
    private val files = OwnFiles.create()
    private val day = 24 * 60 * 60 * 1000L
    private val insta = SocialApp.INSTAGRAM
    private val reels = Section.INSTAGRAM_REELS

    @After fun delete() = files.delete()

    private fun stretch(section: Section?, end: Long, millis: Long, app: SocialApp = insta) = Stretch(app, section, end, millis, ZoneOffset.UTC)

    @Test fun useAddsUpSplitsAndIsPruned() = runBlocking<Unit> {
        files.start { _, usage ->
            for (date in 100L..109L) usage.add(listOf(stretch(reels, date * day + 5_000, 5_000), stretch(null, date * day + 9_000, 1_000)))
            usage.add(listOf(stretch(reels, 109 * day + 9_000, 1_000), stretch(reels, 110 * day + 1_000, 3_000)))
            assertEquals((104L..110L).toSet(), usage.use(0, 200).first().map { it.epochDay }.toSet())
            assertEquals(setOf(Use(104, insta, reels, 5_000), Use(104, insta, null, 1_000)), usage.use(104, 104).first().toSet())
            assertEquals(setOf(Use(109, insta, reels, 8_000), Use(109, insta, null, 1_000), Use(110, insta, reels, 1_000)), usage.use(109, 110).first().toSet())
        }
        files.start { _, usage ->
            assertEquals("after a restart", 7, usage.use(0, 200).first().map { it.epochDay }.distinct().size)
            usage.clear()
            assertEquals(emptyList<Use>(), usage.use(0, 200).first())
        }
    }

    @Test fun watchingARangeSeesNewUse() = runBlocking<Unit> {
        files.start { _, usage ->
            withTimeout(10_000) {
                val seen = launch { usage.use(100, 101).first { it.toSet() == setOf(Use(100, insta, null, 5), Use(101, insta, reels, 7)) } }
                usage.add(listOf(stretch(null, 100 * day + 5, 5)))
                usage.add(listOf(stretch(null, 102 * day + 5, 5)))
                usage.add(listOf(stretch(reels, 101 * day + 7, 7)))
                seen.join()
            }
        }
    }

    /** The second app can't be saved. Then the first one mustn't be either, or trying again would count it twice. */
    @Test fun stretchesOfOneCallAreSavedAllOrNone() = runBlocking<Unit> {
        val database = UsageDatabase.open(files)
        val usage = RoomUsageStore(database.usage())
        val both = listOf(stretch(null, 100 * day + 5, 5), stretch(null, 100 * day + 5, 5, SocialApp.YOUTUBE))
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER broken BEFORE UPDATE ON section_usage WHEN NEW.app = 'youtube' BEGIN SELECT RAISE(ABORT, 'test'); END")
        assertTrue(runCatching { usage.add(both) }.exceptionOrNull() is java.io.IOException)
        assertEquals(emptyList<Use>(), usage.use(0, 200).first())
        sql.execSQL("DROP TRIGGER broken")
        usage.add(both)
        assertEquals(listOf(5L, 5L), usage.use(0, 200).first().map { it.millis })
        database.close()
    }

    /** The file phones use, damaged. It must give the defaults, never hang, and be replaced by the next save. */
    @Test fun damagedSettingsAreReplaced() = runBlocking<Unit> {
        files.settingsFile.parentFile!!.mkdirs()
        for (bad in listOf("", "{", "not json", "[]")) {
            files.settingsFile.writeText(bad)
            files.start { settings, _ ->
                withTimeout(5_000) {
                    assertEquals(DimmerSettings(resetAfterDamage = true), settings.settings.first())
                    settings.update { it.copy(onboardingDone = true) }
                    assertEquals(DimmerSettings(onboardingDone = true), settings.settings.first())
                }
            }
            assertTrue("\"onboardingDone\":true" in files.settingsFile.readText())
        }
    }

    @Test fun settingsAndSchedulesAreSaved() = runBlocking<Unit> {
        val chosen = DimmerSettings(
            mapOf(insta to AppSettings(mapOf(reels to SectionMode.BLOCK))),
            listOf(Schedule(1, setOf(Weekday.MONDAY), 60, 30, setOf(insta), setOf(reels), greyscale = true), Schedule(2)),
            theme = ThemeMode.DARK,
        )
        files.start { settings, _ -> settings.update { chosen } }
        assertEquals(chosen, files.start { settings, _ -> settings.settings.first() })
    }

    private class Killed : Error()

    @Test fun aRemovalThatIsKilledHalfWayIsFinishedAtTheNextStart() = runBlocking<Unit> {
        for (usageGone in listOf(false, true)) {
            files.start { settings, usage ->
                settings.update { DimmerSettings(mapOf(insta to AppSettings()), listOf(Schedule(1)), onboardingDone = true) }
                usage.add(listOf(stretch(reels, 100 * day + 5, 5)))
                val stopping = object : UsageStore by usage {
                    override suspend fun clear() {
                        if (usageGone) usage.clear()
                        throw Killed()
                    }
                }
                assertTrue(runCatching { removeAllData(settings, stopping) }.exceptionOrNull() is Killed)
            }
            files.start { stored, usage ->
                assertEquals(DimmerSettings(removingData = true), stored.settings.first())
                assertEquals(if (usageGone) 0 else 1, usage.use(0, 200).first().size)
                assertEquals(DimmerSettings(), RemovalFinishingSettings(stored, usage).settings.first())
                assertEquals(emptyList<Use>(), usage.use(0, 200).first())
            }
            files.start { stored, _ -> assertEquals(DimmerSettings(), stored.settings.first()) }
        }
    }
}
