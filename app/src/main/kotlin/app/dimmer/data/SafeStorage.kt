package app.dimmer.data

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private const val TAG = "DimmerData"
internal const val RETRY_MILLIS = 5_000L

internal fun logStorageProblem(what: String, cause: Exception) {
    // Only the kind of problem. The message could contain saved data.
    Log.w(TAG, "$what: ${cause.javaClass.simpleName}")
}

internal fun <T> defaultsWhenCorrupted(serializer: Serializer<T>) = ReplaceFileCorruptionHandler { problem ->
    logStorageProblem("Saved data was unreadable", problem)
    serializer.defaultValue
}

/** Tries again if the file can't be read, instead of crashing or acting as if nothing was saved. */
internal fun <T> DataStore<T>.safeData(): Flow<T> = data.retryWhen { cause, _ ->
    if (cause !is IOException) return@retryWhen false
    logStorageProblem("Reading failed", cause)
    delay(RETRY_MILLIS)
    true
}

/**
 * Saves a change. If the disk is full the change is dropped and watchers keep the last saved value, because an
 * uncaught error here would crash the accessibility service.
 */
internal suspend fun <T> DataStore<T>.safeUpdate(transform: (T) -> T) {
    try {
        updateData { transform(it) }
    } catch (e: IOException) {
        logStorageProblem("Saving failed", e)
    }
}
