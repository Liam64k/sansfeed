package app.dimmer.service

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * Runs storage work one piece at a time in the order it was asked for, a few times if it fails. [scope] must outlive the service: work already asked for is finished after [close].
 */
internal class SaveQueue(scope: CoroutineScope) {
    private val work = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (piece in work) {
                // Also after the service was stopped, when nothing would come along to try it again.
                for (wait in TRY_AGAIN_MILLIS + null) try {
                    piece()
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logProblem("Storage failed", e)
                    wait?.let { delay(it) }
                }
            }
        }
    }

    fun add(piece: suspend () -> Unit) { work.trySend(piece) }

    fun close() { work.close() }
}

/** Collects until cancelled, and starts again after a failure, so one bad read can't switch Dimmer off for good. */
internal suspend fun <T> keepCollecting(flow: () -> Flow<T>, action: suspend (T) -> Unit) {
    while (true) {
        try {
            return flow().collect { action(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logProblem("Watching storage failed", e)
            delay(RETRY_MILLIS)
        }
    }
}

/** Only the kind of error. Its message could hold something from the screen. */
internal fun logProblem(what: String, error: Exception) {
    Log.w("Dimmer", "$what: ${error.javaClass.simpleName}")
}

private const val RETRY_MILLIS = 5_000L
private val TRY_AGAIN_MILLIS = listOf(1_000L, 5_000L, 30_000L, 60_000L)
