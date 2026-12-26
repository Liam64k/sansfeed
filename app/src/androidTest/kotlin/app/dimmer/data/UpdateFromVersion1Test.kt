package app.dimmer.data

import android.database.sqlite.SQLiteDatabase
import app.dimmer.RealAppGraph
import app.dimmer.core.model.Section
import app.dimmer.core.model.SocialApp
import app.dimmer.greyscale.Greyscale
import app.dimmer.greyscale.GreyscaleAvailability
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

/** Files as version 1 left them, opened by the code that Dimmer starts with now. */
class UpdateFromVersion1Test {
    private val files = OwnFiles.create()

    @After fun delete() = files.delete()

    /** The statements are copied from schemas/1.json. */
    private fun version1Database(vararg rows: String) = files.getDatabasePath("usage.db").let { path ->
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `usage` (`day` INTEGER NOT NULL, `app` TEXT NOT NULL, `millis` INTEGER NOT NULL, PRIMARY KEY(`day`, `app`))")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '79ade14870f8fd481acab78e4187e896')")
            for (row in rows) db.execSQL("INSERT INTO usage (day, app, millis) VALUES ($row)")
            db.version = 1
        }
    }

    private fun tables() = SQLiteDatabase.openDatabase(files.getDatabasePath("usage.db").path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { found ->
            buildList { while (found.moveToNext()) add(found.getString(0)) }
        } to db.version
    }

    @Test fun totalsSurviveAndNewUseIsAddedToThem() = runBlocking<Unit> {
        version1Database("100, 'instagram', 5000", "100, 'youtube', 7000", "101, 'instagram', 9000", "101, 'bluesky', 1")
        val old = setOf(
            Use(100, SocialApp.INSTAGRAM, null, 5_000), Use(100, SocialApp.YOUTUBE, null, 7_000), Use(101, SocialApp.INSTAGRAM, null, 9_000),
        )
        files.start { _, usage ->
            assertEquals(old, usage.use(0, 200).first().toSet())
            val end = 101 * 24 * 60 * 60 * 1000L + 60_000
            usage.add(listOf(null, Section.INSTAGRAM_REELS).map { Stretch(SocialApp.INSTAGRAM, it, end, 500, ZoneOffset.UTC) })
        }
        files.start { _, usage ->
            assertEquals(
                old - Use(101, SocialApp.INSTAGRAM, null, 9_000) + Use(101, SocialApp.INSTAGRAM, null, 9_500) +
                    Use(101, SocialApp.INSTAGRAM, Section.INSTAGRAM_REELS, 500),
                usage.use(0, 200).first().toSet(),
            )
        }
        val (tables, version) = tables()
        assertEquals(2, version)
        assertTrue(tables.toString(), "section_usage" in tables && "usage" !in tables)
    }

    @Test fun anEmptyDatabaseIsUpdatedToo() = runBlocking<Unit> {
        version1Database()
        assertEquals(emptyList<Use>(), files.start { _, usage -> usage.use(0, 200).first() })
    }

    @Test fun aDatabaseFromANewerVersionStartsEmpty() = runBlocking<Unit> {
        version1Database("100, 'instagram', 5000")
        SQLiteDatabase.openOrCreateDatabase(files.getDatabasePath("usage.db"), null).use { it.version = 9 }
        assertEquals(emptyList<Use>(), files.start { _, usage -> usage.use(0, 200).first() })
    }

    @Test fun oldSettingsAreRead() = runBlocking<Unit> {
        files.settingsFile.parentFile!!.mkdirs()
        files.settingsFile.writeText(
            """{"apps":{"x":{"sections":{"x_home":"WAIT","x_videos":"BLOCK"},"waitBeforeOpening":true,"waitSeconds":10,""" +
                """"unlockMinutes":30,"greyscale":"OFF","dailyLimitMinutes":60}},"enabled":true,"onboardingDone":true,""" +
                """"accessibilityConsent":true,"theme":"SYSTEM","resetAfterDamage":false,"removingData":false}""",
        )
        val settings = files.start { settings, _ -> settings.settings.first() }
        assertEquals(setOf(Section.X_VIDEOS), settings.apps.getValue(SocialApp.X).sections.keys)
        assertTrue(settings.onboardingDone && settings.accessibilityConsent)
    }

    private object NoGrey : Greyscale {
        override val availability: StateFlow<GreyscaleAvailability> get() = error("not used")
        override fun refresh() = Unit
        override fun set(enabled: Boolean) = Unit
        override fun recover() = Unit
    }

    @Test fun theUnlocksFileIsDeletedAndNothingElse() = runBlocking<Unit> {
        val folder = files.settingsFile.parentFile!!.apply { mkdirs() }
        val unlocks = File(folder, "unlocks.json").apply { writeText("{}") }
        files.settingsFile.writeText("{}")
        val graph = RealAppGraph(files, NoGrey)
        graph.removeOldFiles()
        assertFalse(unlocks.exists())
        assertTrue(files.settingsFile.exists())
        graph.removeOldFiles() // Nothing left to delete is fine.
    }
}
