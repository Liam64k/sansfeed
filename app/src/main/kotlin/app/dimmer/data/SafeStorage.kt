package app.dimmer.data

import android.util.Log
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private const val TAG = "DimmerData"
private const val FIRST_RETRY_MILLIS = 250L
private const val LONGEST_RETRY_MILLIS = 5_000L

internal fun logStorageProblem(what: String, cause: Throwable) {
    // Only the kind of problem. The message could contain saved data.
    Log.w(TAG, "$what: ${cause.javaClass.simpleName}")
}

/** Waits a little longer each time, so a short problem passes quickly and a lasting one doesn't drain the battery. */
internal suspend fun waitToRetry(attempt: Long) =
    delay((FIRST_RETRY_MILLIS shl attempt.coerceAtMost(5).toInt()).coerceAtMost(LONGEST_RETRY_MILLIS))

internal fun <T> defaultsWhenCorrupted(serializer: Serializer<T>, replacement: T = serializer.defaultValue) =
    ReplaceFileCorruptionHandler { problem ->
        logStorageProblem("Saved data was unreadable", problem)
        replacement
    }

/**
 * Tries again when the file can't be read. Watchers keep the value they have, or wait, because defaults would look
 * as if the user had removed every app.
 *
 * A [CorruptionException] only gets here if the damaged file couldn't be replaced, as on a full disk. What was
 * saved is gone then, so this gives [whenCorrupted] instead of waiting for something that can't come.
 */
internal fun <T> DataStore<T>.dataWithRetry(whenCorrupted: T): Flow<T> = data.retryWhen { cause, attempt ->
    if (cause !is IOException) return@retryWhen false
    logStorageProblem("Reading failed", cause)
    if (cause is CorruptionException) emit(whenCorrupted)
    waitToRetry(attempt)
    true
}
