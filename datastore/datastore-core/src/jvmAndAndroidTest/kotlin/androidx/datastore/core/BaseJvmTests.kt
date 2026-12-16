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

package androidx.datastore.core

import androidx.datastore.FileTestIO
import androidx.datastore.JavaIOFile
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.lang.ref.PhantomReference
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

@InternalCoroutinesApi
class DataMigrationInitializerTestFileTest :
    DataMigrationInitializerTest<JavaIOFile, IOException>(FileTestIO())

class CloseDownstreamOnCloseJavaTest : CloseDownstreamOnCloseTest<JavaIOFile>(FileTestIO())

@InternalCoroutinesApi
abstract class SingleProcessDataStoreJavaTest :
    SingleProcessDataStoreTest<JavaIOFile>(FileTestIO()) {
    abstract fun <T> createDataStore(
        serializer: Serializer<T>,
        corruptionHandler: ReplaceFileCorruptionHandler<T>? = null,
        migrations: List<DataMigration<T>> = listOf(),
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        produceFile: () -> File,
    ): DataStore<T>

    @Test
    fun testMutatingDataStoreFails() = runTest {
        val dataStore =
            createDataStore(serializer = ByteWrapperSerializer(), scope = dataStoreScope) {
                testFile.file
            }

        assertThrows<IllegalStateException> {
            dataStore.updateData { input: ByteWrapper ->
                // mutating our wrapper causes us to fail
                input.byte = 123.toByte()
                input
            }
        }
    }

    @Test
    fun testClosingOutputStreamDoesntCloseUnderlyingStream() = runTest {
        val delegate = TestingSerializer()
        val serializer =
            object : Serializer<Byte> by delegate {
                override suspend fun writeTo(t: Byte, output: OutputStream) {
                    delegate.writeTo(t, output)
                    output.close() // This will be a no-op so the fd.sync() call will succeed.
                }
            }

        val dataStore =
            DataStoreImpl(FileStorage(serializer) { testFile.file }, context = coroutineContext)

        // Shouldn't throw:
        dataStore.data.first()

        // Shouldn't throw:
        dataStore.updateData { it.inc() }
    }

    @Test
    fun testReadUnreadableFile() = runTest {
        // ensure the file exists by writing into it
        testFile.file.writeText("")
        testFile.file.setReadable(false)
        val result = runCatching { store.data.first() }

        assertThat(result.exceptionOrNull()).isInstanceOf<IOException>()
        // Don't assert hasCauseThat().hasMessageThat() as it's platform dependent
        assertThat(result.exceptionOrNull()).hasMessageThat().contains("Inoperable file")
    }

    @Test
    fun testReadAfterTransientBadRead() = runTest {
        // ensure the file exists by writing into it
        testFile.file.writeText("")
        testFile.file.setReadable(false)

        // Don't assert hasCauseThat().hasMessageThat() as it's platform dependent
        assertThrows<IOException> { store.data.first() }
            .hasMessageThat()
            .contains("Inoperable file")

        testFile.file.setReadable(true)
        assertThat(store.data.first()).isEqualTo(0)
    }

    @Test
    fun testDataCollectorDoesNotRetainInitialState() = runTest {
        val dataStore =
            createDataStore(serializer = ByteWrapperSerializer(), scope = dataStoreScope) {
                testFile.file
            }
        // Populate in a separate frame so the returned ByteWrapper(1) is not retained in a
        // register of this suspend frame on ART.
        populateInitialByteWrapper(dataStore, value = 1)

        val firstEmissionRef = CompletableDeferred<WeakReference<ByteWrapper>>()
        val firstEmissionByte = CompletableDeferred<Byte>()
        val secondEmissionReceived = CompletableDeferred<Byte>()

        val collectorJob = launch {
            dataStore.data.collect { value ->
                if (!firstEmissionRef.isCompleted) {
                    firstEmissionRef.complete(WeakReference(value))
                    firstEmissionByte.complete(value.byte)
                } else {
                    secondEmissionReceived.complete(value.byte)
                }
            }
        }

        val initialRef = firstEmissionRef.await()
        assertThat(firstEmissionByte.await()).isEqualTo(1.toByte())

        // Supersede the initial state while the collector remains active.
        populateInitialByteWrapper(dataStore, value = 2)
        assertThat(secondEmissionReceived.await()).isEqualTo(2.toByte())

        // Wait for GC while collectorJob is still active; the initial snapshot should be cleared.
        awaitGarbageCollected(initialRef, timeoutMs = 5_000L)

        assertThat(initialRef.get()).isNull()
        collectorJob.cancel()
    }

    private suspend fun populateInitialByteWrapper(dataStore: DataStore<ByteWrapper>, value: Byte) {
        dataStore.updateData { ByteWrapper(value) }
    }

    private suspend fun awaitGarbageCollected(ref: WeakReference<*>, timeoutMs: Long) {
        val deadlineNanos = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadlineNanos) {
            // Check in a separate frame so calling .get() does not pin the referent in a local
            // Dalvik register across GC on ART.
            if (isWeakRefCleared(ref)) return
            val queue = ReferenceQueue<Any>()
            val sentinel = createSentinelPhantomRef(queue)
            Runtime.getRuntime().gc()
            Runtime.getRuntime().runFinalization()
            queue.remove(200L)
            sentinel.clear()
            if (isWeakRefCleared(ref)) return
            withContext(Dispatchers.Default) { delay(50L) }
        }
    }

    private fun createSentinelPhantomRef(queue: ReferenceQueue<Any>): PhantomReference<Any> =
        PhantomReference(Any(), queue)

    private fun isWeakRefCleared(ref: WeakReference<*>): Boolean = ref.get() == null

    // Mutable wrapper around a byte
    internal class ByteWrapperSerializer() : Serializer<ByteWrapper> {
        private val delegate = TestingSerializer()

        override val defaultValue = ByteWrapper(delegate.defaultValue)

        override suspend fun readFrom(input: InputStream): ByteWrapper {
            return ByteWrapper(delegate.readFrom(input))
        }

        override suspend fun writeTo(t: ByteWrapper, output: OutputStream) {
            delegate.writeTo(t.byte, output)
        }
    }

    // Mutable wrapper around a byte
    data class ByteWrapper(var byte: Byte)
}
