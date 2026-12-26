package app.dimmer.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okio.BufferedSink
import okio.BufferedSource
import okio.FileHandle
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.Sink
import okio.Source
import org.junit.Assert.assertTrue
import java.io.File
import java.io.IOException

/**
 * Opens a real DataStore on [file], then closes it so the file can be opened again.
 *
 * Uses DataStore's Okio storage because its Android storage can't replace a file in PC tests on Windows: there the
 * Android version reads as 0, which makes it use `File.renameTo`, and on Windows that fails if the target exists.
 * StorageDeviceTest covers the storage phones use.
 */
fun <S, T> withFileStore(
    file: File,
    serializer: Serializer<S>,
    disk: FileSystem = FileSystem.SYSTEM,
    whenCorrupted: ReplaceFileCorruptionHandler<S> = defaultsWhenCorrupted(serializer),
    block: suspend (DataStore<S>) -> T,
): T = runBlocking {
    val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    try {
        block(DataStoreFactory.create(
            OkioStorage(disk, OkioVersion(serializer)) { file.toOkioPath() },
            whenCorrupted,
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

/** The disk under a DataStore. While [full], nothing can be saved. While [unreadable], files can't be opened. */
class TestDisk : ForwardingFileSystem(FileSystem.SYSTEM) {
    var full = false
    var unreadable = false
    override fun sink(file: Path, mustCreate: Boolean): Sink =
        if (full) throw IOException("No space left on device") else super.sink(file, mustCreate)
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle =
        if (full) throw IOException("No space left on device") else super.openReadWrite(file, mustCreate, mustExist)
    override fun source(file: Path): Source = if (unreadable) throw IOException("I/O error") else super.source(file)
    override fun openReadOnly(file: Path): FileHandle = if (unreadable) throw IOException("I/O error") else super.openReadOnly(file)
}

suspend fun assertWriteFails(write: suspend () -> Unit) {
    val problem = runCatching { write() }.exceptionOrNull()
    assertTrue("expected an IOException, got $problem", problem is IOException)
}
