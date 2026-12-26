package app.dimmer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException

/**
 * Opens a real DataStore on [file], then closes it so the file can be opened again.
 *
 * Uses DataStore's Okio storage because its Android storage can't replace a file in PC tests on Windows: there the
 * Android version reads as 0, which makes it use `File.renameTo`, and on Windows that fails if the target exists.
 * StorageDeviceTest covers the storage phones use.
 */
fun <S, T> withFileStore(file: File, serializer: Serializer<S>, block: suspend (DataStore<S>) -> T): T = runBlocking {
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    try {
        block(DataStoreFactory.create(
            OkioStorage(FileSystem.SYSTEM, OkioVersion(serializer)) { file.toOkioPath() },
            defaultsWhenCorrupted(serializer),
            scope = scope,
        ))
    } finally {
        scope.coroutineContext.job.cancelAndJoin()
    }
}

private class OkioVersion<S>(private val serializer: Serializer<S>) : OkioSerializer<S> {
    override val defaultValue get() = serializer.defaultValue
    override suspend fun readFrom(source: BufferedSource) = serializer.readFrom(source.inputStream())
    override suspend fun writeTo(t: S, sink: BufferedSink) = serializer.writeTo(t, sink.outputStream())
}

/** Fails to read the first [failures] times, as when a damaged file can't be replaced because the disk is full. */
class FailingReads<S>(private val saved: S, private var failures: Int) : DataStore<S> {
    override val data: Flow<S> = flow { if (failures-- > 0) throw IOException("read failed") else emit(saved) }
    override suspend fun updateData(transform: suspend (t: S) -> S): S = throw IOException("read failed")
}

/** Behaves like a full disk: reading works, saving doesn't. */
class FailingWrites<S>(saved: S) : DataStore<S> {
    override val data: Flow<S> = flowOf(saved)
    override suspend fun updateData(transform: suspend (t: S) -> S): S = throw IOException("No space left on device")
}
