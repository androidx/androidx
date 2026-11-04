/*
 * Copyright 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:Suppress("FacadeClassJvmName") // Cannot be updated, the Kt name has been released

package androidx.datastore.core.okio

import androidx.datastore.core.InterProcessCoordinator
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import androidx.datastore.core.use
import androidx.datastore.core.wrapExceptionIfDueToDirectBoot
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileNotFoundException
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.buffer
import okio.use

/**
 * OKIO implementation of the Storage interface, providing cross platform IO using the OKIO library.
 *
 * @param fileSystem The file system to perform IO operations on.
 * @param serializer The serializer for `T`.
 * @param coordinatorProducer The producer to provide [InterProcessCoordinator] that coordinates IO
 *   operations across processes if needed. By default it provides single process coordinator, which
 *   doesn't support cross process use cases.
 * @param producePath The file producer that returns the file path that will be read and written.
 */
public class OkioStorage<T>(
    private val fileSystem: FileSystem,
    private val serializer: OkioSerializer<T>,
    private val coordinatorProducer: (Path, FileSystem) -> InterProcessCoordinator = { path, _ ->
        createSingleProcessCoordinator(path)
    },
    private val producePath: () -> Path,
) : Storage<T> {
    private val canonicalPath by lazy {
        val path = producePath()
        check(path.isAbsolute) {
            "OkioStorage requires absolute paths, but did not get an absolute path from " +
                "producePath = $producePath, instead got $path"
        }
        path.normalized()
    }

    override fun createConnection(): StorageConnection<T> {
        canonicalPath.toString().let { path ->
            activeFilesLock.withLock {
                check(!activeFiles.contains(path)) {
                    "There are multiple DataStores active for the same file: $path. You should " +
                        "either maintain your DataStore as a singleton or confirm that there is " +
                        "no two DataStore's active on the same file (by confirming that the scope" +
                        " is cancelled)."
                }
                activeFiles.add(path)
            }
        }
        return OkioStorageConnection(
            fileSystem,
            canonicalPath,
            serializer,
            coordinatorProducer(canonicalPath, fileSystem),
        ) {
            activeFilesLock.withLock { activeFiles.remove(canonicalPath.toString()) }
        }
    }

    internal companion object {
        internal val activeFiles = mutableSetOf<String>()
        val activeFilesLock = Synchronizer()
    }
}

internal class OkioStorageConnection<T>(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val serializer: OkioSerializer<T>,
    override val coordinator: InterProcessCoordinator,
    private val onClose: () -> Unit,
) : StorageConnection<T> {

    private val closed = AtomicBoolean(false)

    // TODO:(b/233402915) support multiple readers
    private val transactionMutex = Mutex()

    // TODO(b/394876261): Add exception handling for exceptions thrown due to direct boot.
    override suspend fun <R> readScope(block: suspend ReadScope<T>.(locked: Boolean) -> R): R {
        checkNotClosed()

        val lock = transactionMutex.tryLock()
        try {
            OkioReadScope(fileSystem, path, serializer).use {
                return block(it, lock)
            }
        } finally {
            if (lock) {
                transactionMutex.unlock()
            }
        }
    }

    // TODO(b/394876261): Add exception handling for exceptions thrown due to direct boot.
    override suspend fun writeScope(block: suspend WriteScope<T>.() -> Unit) {
        checkNotClosed()
        val parentDir = path.parent ?: error("must have a parent path")
        fileSystem.createDirectories(dir = parentDir, mustCreate = false)
        transactionMutex.withLock {
            val scratchPath = parentDir / "${path.name}.tmp"
            try {
                fileSystem.delete(path = scratchPath, mustExist = false)
                OkioWriteScope(fileSystem, scratchPath, serializer).use { block(it) }
                if (fileSystem.exists(scratchPath)) {
                    fileSystem.atomicMove(scratchPath, path)
                }
            } catch (ex: IOException) {
                if (fileSystem.exists(scratchPath)) {
                    try {
                        fileSystem.delete(scratchPath)
                    } catch (e: IOException) {
                        // swallow failure to delete
                    }
                }
                throw ex
            }
        }
    }

    private fun checkNotClosed() {
        check(!closed.get()) { "StorageConnection has already been disposed." }
    }

    override fun close() {
        closed.set(true)
        onClose()
    }
}

internal open class OkioReadScope<T>(
    protected val fileSystem: FileSystem,
    protected val path: Path,
    protected val serializer: OkioSerializer<T>,
) : ReadScope<T> {

    private val closed = AtomicBoolean(false)

    override suspend fun readData(): T {
        checkClose()

        return try {
            fileSystem.read(file = path) { serializer.readFrom(this) }
        } catch (ex: FileNotFoundException) {
            if (fileSystem.exists(path)) {
                // Attempt a second read in case a race condition resulted in the file being created
                // by a different process. If we can't read again, a FileNotFoundException is
                // thrown.
                try {
                    fileSystem.read(file = path) { serializer.readFrom(this) }
                } catch (e: Exception) {
                    throw if (e is FileNotFoundException) {
                        wrapExceptionIfDueToDirectBoot(
                            parentDirPath = path.parent.toString(),
                            exception = e,
                        )
                    } else e
                }
            } else {
                // File does not exist, return default value.
                serializer.defaultValue
            }
        }
    }

    override fun close() {
        closed.set(true)
    }

    protected fun checkClose() {
        check(!closed.get()) { "This scope has already been closed." }
    }
}

internal class OkioWriteScope<T>(
    fileSystem: FileSystem,
    path: Path,
    serializer: OkioSerializer<T>,
) : OkioReadScope<T>(fileSystem, path, serializer), WriteScope<T> {

    override suspend fun writeData(value: T) {
        checkClose()
        try {
            val fileHandle = fileSystem.openReadWrite(path)
            fileHandle.use { handle ->
                // Flush the FileHandle only after the buffered sink closes so that all buffered
                // bytes (up to one 8 KiB Okio segment) are written to the FileHandle before fsync.
                handle.sink().buffer().use { sink -> serializer.writeTo(value, sink) }
                handle.flush()
            }
        } catch (e: Exception) {
            throw if (e is FileNotFoundException) {
                wrapExceptionIfDueToDirectBoot(
                    parentDirPath = path.parent.toString(),
                    exception = e,
                )
            } else e
        }
    }
}

/**
 * Create a coordinator for single process use cases.
 *
 * @param path The canonical path of the file managed by [createSingleProcessCoordinator]
 */
public fun createSingleProcessCoordinator(path: Path): InterProcessCoordinator =
    createSingleProcessCoordinator(path.normalized().toString())
