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
import kotlinx.coroutines.flow.Flow

/** Time used in one app on one local calendar day. [day] counts days since 1970, [app] is the app's saved name. */
@Entity(tableName = "usage", primaryKeys = ["day", "app"])
data class UsageRow(val day: Long, val app: String, val millis: Long)

@Dao
interface UsageDao {
    @Query("SELECT millis FROM usage WHERE day = :day AND app = :app")
    fun watch(day: Long, app: String): Flow<Long?>

    @Query("SELECT millis FROM usage WHERE day = :day AND app = :app")
    suspend fun millis(day: Long, app: String): Long?

    // Insert, then update. SQLite's single "upsert" statement needs Android 11, and Dimmer runs on Android 10.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfMissing(row: UsageRow)

    @Query("UPDATE usage SET millis = millis + :millis WHERE day = :day AND app = :app")
    suspend fun increase(day: Long, app: String, millis: Long)

    /**
     * Keeps the newest [keep] days that have use, plus [today] and later. Counting days instead of comparing
     * dates means a clock that is wrong for a moment doesn't wipe everything.
     */
    @Query("DELETE FROM usage WHERE day < :today AND day NOT IN (SELECT DISTINCT day FROM usage ORDER BY day DESC LIMIT :keep)")
    suspend fun prune(today: Long, keep: Int)

    @Query("DELETE FROM usage")
    suspend fun clear()

    @Transaction
    suspend fun record(rows: List<UsageRow>, keep: Int) {
        for (row in rows) {
            insertIfMissing(row.copy(millis = 0))
            increase(row.day, row.app, row.millis)
        }
        prune(rows.maxOf { it.day }, keep)
    }
}

@Database(entities = [UsageRow::class], version = 1)
abstract class UsageDatabase : RoomDatabase() {
    abstract fun usage(): UsageDao

    companion object {
        @Volatile private var instance: UsageDatabase? = null

        fun get(context: Context): UsageDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, UsageDatabase::class.java, "usage.db")
                // Going back to an older app version loses a few days of use instead of crashing.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build().also { instance = it }
        }
    }
}
