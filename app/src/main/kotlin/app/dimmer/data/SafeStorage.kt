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

/**
 * Gives [fallback] if the file can't be read, and keeps trying. Waiting in silence would hang the app at start, for
 * example when a damaged file can't be replaced because the disk is full. The fallback is never saved by this.
 */
internal fun <T> DataStore<T>.safeData(fallback: T): Flow<T> = data.retryWhen { cause, _ ->
    if (cause !is IOException) return@retryWhen false
    logStorageProblem("Reading failed", cause)
    emit(fallback)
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
