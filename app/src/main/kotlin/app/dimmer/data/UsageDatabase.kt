package app.dimmer.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Time used on one local calendar day in one section of an app. [day] counts days since 1970, [app] and [section] are
 * saved names. An empty [section] is the rest of the app.
 */
@Entity(tableName = "section_usage", primaryKeys = ["day", "app", "section"])
data class UsageRow(val day: Long, val app: String, val section: String, val millis: Long)

@Dao
interface UsageDao {
    @Query("SELECT * FROM section_usage WHERE day BETWEEN :first AND :last")
    fun watch(first: Long, last: Long): Flow<List<UsageRow>>

    // Insert, then update. SQLite's single "upsert" statement needs Android 11, and Dimmer runs on Android 10.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(row: UsageRow)

    @Query("UPDATE section_usage SET millis = millis + :millis WHERE day = :day AND app = :app AND section = :section")
    suspend fun increase(day: Long, app: String, section: String, millis: Long)

    /**
     * Keeps the newest [keep] days that have use, plus [today] and later. Counting days instead of comparing
     * dates means a clock that is wrong for a moment doesn't wipe everything.
     */
    @Query(
        "DELETE FROM section_usage WHERE day < :today AND " +
            "day NOT IN (SELECT DISTINCT day FROM section_usage ORDER BY day DESC LIMIT :keep)",
    )
    suspend fun prune(today: Long, keep: Int)

    @Query("DELETE FROM section_usage")
    suspend fun clear()

    @Transaction
    suspend fun record(rows: List<UsageRow>, keep: Int) {
        for (row in rows) {
            insertIfMissing(row.copy(millis = 0))
            increase(row.day, row.app, row.section, row.millis)
        }
        prune(rows.maxOf { it.day }, keep)
    }
}

@Database(entities = [UsageRow::class], version = 2)
abstract class UsageDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao

    companion object {
        @Volatile private var instance: UsageDatabase? = null

        /** The first version only knew the app. */
        internal val AddSections = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `section_usage` (`day` INTEGER NOT NULL, `app` TEXT NOT NULL, " +
                        "`section` TEXT NOT NULL, `millis` INTEGER NOT NULL, PRIMARY KEY(`day`, `app`, `section`))",
                )
                db.execSQL("INSERT INTO section_usage (day, app, section, millis) SELECT day, app, '', millis FROM usage")
                db.execSQL("DROP TABLE usage")
            }
        }

        fun get(context: Context): UsageDatabase = instance ?: synchronized(this) {
            instance ?: open(context.applicationContext).also { instance = it }
        }

        internal fun open(context: Context): UsageDatabase =
            Room.databaseBuilder(context, UsageDatabase::class.java, "usage.db")
                .addMigrations(AddSections)
                // Going back to an older app version loses a few days of use instead of crashing.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
