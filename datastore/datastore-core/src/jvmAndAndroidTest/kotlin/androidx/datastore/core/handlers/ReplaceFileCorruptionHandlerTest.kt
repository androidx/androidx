/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.datastore.core.handlers

import androidx.datastore.TestingSerializerConfig
import androidx.datastore.core.DataStoreImpl
import androidx.datastore.core.FileStorage
import androidx.datastore.core.Serializer
import androidx.datastore.core.TestingSerializer
import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

@OptIn(ExperimentalCoroutinesApi::class)
class ReplaceFileCorruptionHandlerTest {
    @get:Rule val tmp = TemporaryFolder()

    @get:Rule val timeout = Timeout(10, TimeUnit.SECONDS)

    private lateinit var testFile: File

    @Before
    fun setUp() {
        testFile = tmp.newFile()
    }

    @Test
    fun testHandledRead() = runTest {
        preSeedData(testFile, 1)

        val store =
            DataStoreImpl<Byte>(
                FileStorage(
                    TestingSerializer(
                        TestingSerializerConfig(failReadWithCorruptionException = true)
                    )
                ) {
                    testFile
                },
                corruptionHandler = ReplaceFileCorruptionHandler<Byte> { 10 },
                context = backgroundScope.coroutineContext,
            )

        assertThat(store.data.first()).isEqualTo(10)
    }

    @Test
    fun testHandledWrite() = runTest {
        preSeedData(testFile, 1)

        val store =
            DataStoreImpl<Byte>(
                FileStorage(
                    TestingSerializer(
                        TestingSerializerConfig(
                            listOfFailReadWithCorruptionException = listOf(true, true)
                        )
                    )
                ) {
                    testFile
                },
                corruptionHandler = ReplaceFileCorruptionHandler<Byte> { 10 },
                context = backgroundScope.coroutineContext,
            )

        assertThat(store.updateData { it.inc() }).isEqualTo(11)
    }

    @Test
    fun testHandlerCalledOnce() = runTest {
        preSeedData(testFile, 1)

        val store =
            DataStoreImpl<Byte>(
                FileStorage(
                    TestingSerializer(
                        TestingSerializerConfig(
                            listOfFailReadWithCorruptionException = listOf(true, true)
                        )
                    )
                ) {
                    testFile
                },
                corruptionHandler = ReplaceFileCorruptionHandler<Byte> { 10 },
                context = backgroundScope.coroutineContext,
            )

        val plus1 = async { store.updateData { it.inc() } }
        val minus2 = async { store.updateData { it.dec().dec() } }

        plus1.await()
        minus2.await()

        assertThat(store.data.first()).isEqualTo(9)
    }

    @Test
    fun testFailingWritePropagates() = runTest {
        preSeedData(testFile, 1)

        val store =
            DataStoreImpl<Byte>(
                FileStorage(
                    TestingSerializer(
                        TestingSerializerConfig(
                            failReadWithCorruptionException = true,
                            failingWrite = true,
                        )
                    )
                ) {
                    testFile
                },
                corruptionHandler = ReplaceFileCorruptionHandler<Byte> { 10 },
                context = backgroundScope.coroutineContext,
            )

        assertThrows<IOException> { store.data.first() }

        // Confirm that the error is still thrown since data was never replaced:
        assertThrows<IOException> { store.data.first() }
    }

    @Test
    fun testCancelledWritePropagates() = runTest {
        preSeedData(testFile, 1)
        val delegate =
            TestingSerializer(TestingSerializerConfig(failReadWithCorruptionException = true))
        var cancelNextWrite = true
        val serializer =
            object : Serializer<Byte> by delegate {
                override suspend fun writeTo(t: Byte, output: OutputStream) {
                    if (cancelNextWrite) {
                        cancelNextWrite = false
                        throw CancellationException("Cancelled during replacement write")
                    }
                    delegate.writeTo(t, output)
                }
            }

        val store =
            DataStoreImpl<Byte>(
                FileStorage(serializer) { testFile },
                corruptionHandler = ReplaceFileCorruptionHandler<Byte> { 10 },
                context = backgroundScope.coroutineContext,
            )

        assertThrows<CancellationException> { store.data.first() }

        // Confirm subsequent recovery succeeds once the write is no longer cancelled:
        assertThat(store.data.first()).isEqualTo(10)
    }

    private suspend fun preSeedData(file: File, byte: Byte) {
        runTest {
            DataStoreImpl(
                    FileStorage(TestingSerializer()) { file },
                    context = backgroundScope.coroutineContext,
                )
                .updateData { byte }
        }
    }
}
