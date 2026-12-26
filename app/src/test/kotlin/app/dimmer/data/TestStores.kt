package app.dimmer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException

/** Opens a real DataStore on [file], then closes it so the file can be opened again. */
fun <S, T> withFileStore(file: File, serializer: Serializer<S>, block: suspend (DataStore<S>) -> T): T = runBlocking {
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    try {
        block(DataStoreFactory.create(serializer, defaultsWhenCorrupted(serializer), scope = scope) { file })
    } finally {
        scope.coroutineContext.job.cancelAndJoin()
    }
}

/** Behaves like a full disk: reading works, saving doesn't. */
class FailingWrites<S>(saved: S) : DataStore<S> {
    override val data: Flow<S> = flowOf(saved)
    override suspend fun updateData(transform: suspend (t: S) -> S): S = throw IOException("No space left on device")
}
