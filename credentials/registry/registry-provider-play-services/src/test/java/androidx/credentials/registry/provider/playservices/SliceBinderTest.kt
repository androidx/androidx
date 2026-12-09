/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.credentials.registry.provider.playservices

import android.os.IBinder
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SliceBinderTest {

    @Test
    fun onTransact_transfersPayloadIn64KbChunksAndClearsOnCompletion() {
        val payloadSize = 200 * 1024 + 137 // > 3 x 64 KiB chunks with remainder
        val expected = ByteArray(payloadSize) { index -> (index * 31 + 7).toByte() }
        val binder = SliceBinder(expected)

        val chunks = mutableListOf<ByteArray>()
        val actual = pullAllChunks(binder, payloadSize, chunks)

        assertThat(actual).isEqualTo(expected)
        assertThat(chunks).hasSize(4)
        for (chunk in chunks) {
            assertThat(chunk.size).isAtMost(DEFAULT_MAX_IPC_SIZE_BYTES)
            assertThat(chunk.size).isGreaterThan(0)
        }
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun onTransact_overOneMegabytePayload_transfersIntact() {
        val payloadSize = 1_200_000 // > 1 MB
        val expected = ByteArray(payloadSize) { index -> (index and 0xFF).toByte() }
        val binder = SliceBinder(expected)

        val actual = pullAllChunks(binder, payloadSize)

        assertThat(actual).isEqualTo(expected)
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun onTransact_overTwoPointFiveMegabytePayload_transfersIntact() {
        val payloadSize = 2_700_000 // > 2.5 MB
        val expected = ByteArray(payloadSize) { index -> ((index * 17) xor 0x5A).toByte() }
        val binder = SliceBinder(expected)

        val actual = pullAllChunks(binder, payloadSize)

        assertThat(actual).isEqualTo(expected)
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun onTransact_afterTransferCompleted_throwsIllegalStateException() {
        val expected = ByteArray(1024) { it.toByte() }
        val binder = SliceBinder(expected)

        assertThat(pullAllChunks(binder, expected.size)).isEqualTo(expected)
        assertThat(binder.isCleared()).isTrue()

        assertThrows(IllegalStateException::class.java) { transactChunk(binder, offset = 0) }
    }

    @Test
    fun onTransact_afterClearCalled_throwsIllegalStateException() {
        val binder = SliceBinder(ByteArray(128 * 1024) { 1 })

        binder.clear()

        assertThat(binder.isCleared()).isTrue()
        assertThrows(IllegalStateException::class.java) { transactChunk(binder, offset = 0) }
    }

    @Test
    fun onTransact_invalidOffsets_throwsIllegalArgumentExceptionAndKeepsBuffer() {
        val payload = ByteArray(128) { it.toByte() }
        val binder = SliceBinder(payload)

        assertThrows(IllegalArgumentException::class.java) { transactChunk(binder, offset = -1) }
        assertThrows(IllegalArgumentException::class.java) {
            transactChunk(binder, offset = payload.size)
        }
        assertThrows(IllegalArgumentException::class.java) {
            transactChunk(binder, offset = payload.size + 10)
        }
        // Buffer was not cleared by rejected invalid offsets; valid read still succeeds.
        assertThat(binder.isCleared()).isFalse()
        assertThat(pullAllChunks(binder, payload.size)).isEqualTo(payload)
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun onTransact_nullReply_returnsFalse() {
        val binder = SliceBinder(ByteArray(16))
        val data = Parcel.obtain()
        try {
            data.writeInt(0)
            data.setDataPosition(0)
            assertThat(binder.transact(IBinder.FIRST_CALL_TRANSACTION, data, null, 0)).isFalse()
        } finally {
            data.recycle()
        }
        assertThat(binder.isCleared()).isFalse()
    }

    @Test
    fun getSuggestedMaxIpcSizeBytes_returnsPositiveBoundedValue() {
        val maxIpc = getSuggestedMaxIpcSizeBytes()
        assertThat(maxIpc).isGreaterThan(0)
        assertThat(maxIpc).isAtMost(DEFAULT_MAX_IPC_SIZE_BYTES)
    }

    internal companion object {
        internal fun pullAllChunks(
            binder: IBinder,
            declaredSize: Int,
            recordedChunks: MutableList<ByteArray>? = null,
        ): ByteArray {
            val result = ByteArray(declaredSize)
            var offset = 0
            while (offset < declaredSize) {
                val chunk = transactChunk(binder, offset)
                assertThat(chunk).isNotNull()
                assertThat(chunk!!.size).isGreaterThan(0)
                assertThat(offset + chunk.size).isAtMost(declaredSize)
                recordedChunks?.add(chunk)
                chunk.copyInto(result, offset)
                offset += chunk.size
            }
            return result
        }

        internal fun transactChunk(binder: IBinder, offset: Int): ByteArray? {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInt(offset)
                data.setDataPosition(0)
                val handled = binder.transact(IBinder.FIRST_CALL_TRANSACTION, data, reply, 0)
                assertThat(handled).isTrue()
                reply.setDataPosition(0)
                reply.readException()
                reply.createByteArray()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }
}
