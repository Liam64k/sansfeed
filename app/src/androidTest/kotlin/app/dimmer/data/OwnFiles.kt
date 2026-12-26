package app.dimmer.data

import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.core.DataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import java.io.File

/** Dimmer's context with an empty folder of its own, so the tests never touch what someone has saved in the app. */
class OwnFiles private constructor(app: Context, private val folder: File) : ContextWrapper(app) {
    override fun getApplicationContext(): Context = this
    override fun getFilesDir(): File = File(folder, "files")
    override fun getDatabasePath(name: String): File = File(folder, "databases/$name")

    val settingsFile get() = File(filesDir, "datastore/settings.json")

    fun delete() { folder.deleteRecursively() }

    companion object {
        fun create(): OwnFiles {
            val app = InstrumentationRegistry.getInstrumentation().targetContext
            val folder = File(app.cacheDir, "storage-test")
            folder.deleteRecursively()
            for (name in listOf("files", "databases")) File(folder, name).mkdirs()
            return OwnFiles(app, folder)
        }
    }
}

/** Opens the files as a fresh start of Dimmer would, and closes them again. */
suspend fun <T> OwnFiles.start(block: suspend (SettingsStore, UsageStore) -> T): T {
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    val database = UsageDatabase.open(this)
    try {
        val data = DataStoreFactory.create(SettingsSerializer, settingsWhenCorrupted, scope = scope) { settingsFile }
        return block(DataStoreSettingsStore(data), RoomUsageStore(database.usage()))
    } finally {
        scope.coroutineContext.job.cancelAndJoin()
        database.close()
    }
}
