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

import android.os.Binder
import android.os.DeadObjectException
import android.os.IBinder
import android.os.Parcel
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.CALLBACK_DESCRIPTOR
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.CANCEL
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.DEFAULT_TTL_MILLIS
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.DESCRIPTOR
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.ON_CHUNK
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.ON_ERROR
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.PULL_SLICE
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SliceBinderTest {

    private val dispatcher = StandardTestDispatcher()
    private val scheduler = dispatcher.scheduler

    private fun sliceBinder(payload: ByteArray, maxChunkBytes: Int = DEFAULT_MAX_IPC_SIZE_BYTES) =
        SliceBinder(payload, dispatcher, { maxChunkBytes })

    @Test
    fun pull_deliversChunksViaCallbackAndClearsAfterLastChunk() {
        val payloadSize = 200 * 1024 + 137 // > 3 x 64 KiB chunks with remainder
        val expected = ByteArray(payloadSize) { index -> (index * 31 + 7).toByte() }
        val binder = sliceBinder(expected)

        val chunks = mutableListOf<ByteArray>()
        val actual = pullAllChunks(binder, payloadSize, chunks, drain = scheduler::runCurrent)

        assertThat(actual).isEqualTo(expected)
        assertThat(chunks).hasSize(4)
        for (chunk in chunks) {
            assertThat(chunk.size).isGreaterThan(0)
            assertThat(chunk.size).isAtMost(DEFAULT_MAX_IPC_SIZE_BYTES)
        }
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun pull_multiMegabytePayloads_transferIntact() {
        for (payloadSize in listOf(1_200_000, 2_700_000)) {
            val expected = ByteArray(payloadSize) { index -> ((index * 17) xor 0x5A).toByte() }
            val binder = sliceBinder(expected)

            assertThat(pullAllChunks(binder, payloadSize, drain = scheduler::runCurrent))
                .isEqualTo(expected)
            assertThat(binder.isCleared()).isTrue()
        }
    }

    @Test
    fun pull_returnsBeforeChunkIsDelivered() {
        val binder = sliceBinder(ByteArray(1024) { 1 })
        val receiver = FakeChunkReceiver(binder, declaredSize = 1024)

        assertThat(sendPull(binder, offset = 0, receiver)).isTrue()
        // The oneway call only enqueued the delivery; nothing ran on the calling thread.
        assertThat(receiver.chunks).isEmpty()

        scheduler.runCurrent()
        assertThat(receiver.chunks.single().size).isEqualTo(1024)
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun pull_hungReceiverCallback_doesNotBlockPullOrCancel() {
        val executor = Executors.newSingleThreadExecutor()
        val enteredCallback = CountDownLatch(1)
        val releaseCallback = CountDownLatch(1)
        try {
            val binder =
                SliceBinder(
                    ByteArray(256 * 1024) { 2 },
                    executor.asCoroutineDispatcher(),
                    { DEFAULT_MAX_IPC_SIZE_BYTES },
                )
            val hungReceiver =
                object : Binder() {
                    override fun onTransact(
                        code: Int,
                        data: Parcel,
                        reply: Parcel?,
                        flags: Int,
                    ): Boolean {
                        enteredCallback.countDown()
                        releaseCallback.await(10, TimeUnit.SECONDS)
                        reply?.writeNoException()
                        return true
                    }
                }

            assertThat(sendPull(binder, offset = 0, hungReceiver)).isTrue()
            assertThat(enteredCallback.await(5, TimeUnit.SECONDS)).isTrue()
            // Delivery is stuck inside ON_CHUNK, yet further oneway calls return immediately.
            assertThat(sendPull(binder, offset = DEFAULT_MAX_IPC_SIZE_BYTES, hungReceiver)).isTrue()
            assertThat(sendCancel(binder)).isTrue()
            assertThat(binder.isCleared()).isTrue()
        } finally {
            releaseCallback.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun pull_afterTransferCompleted_reportsErrorViaCallback() {
        val payload = ByteArray(1024) { it.toByte() }
        val binder = sliceBinder(payload)
        assertThat(pullAllChunks(binder, payload.size, drain = scheduler::runCurrent))
            .isEqualTo(payload)

        val receiver = FakeChunkReceiver(binder, payload.size)
        sendPull(binder, offset = 0, receiver)
        scheduler.runCurrent()

        assertThat(receiver.chunks).isEmpty()
        assertThat(receiver.errors.single().first).isEqualTo(0)
        assertThat(receiver.errors.single().second).contains("already completed")
    }

    @Test
    fun pull_unexpectedOffset_reportsErrorAndClears() {
        val size = 128 * 1024
        for (offset in listOf(-1, 1, DEFAULT_MAX_IPC_SIZE_BYTES, size, size + 10)) {
            val binder = sliceBinder(ByteArray(size) { 3 })
            val receiver = FakeChunkReceiver(binder, size)

            sendPull(binder, offset, receiver)
            scheduler.runCurrent()

            assertThat(receiver.chunks).isEmpty()
            assertThat(receiver.errors.single().first).isEqualTo(offset)
            assertThat(receiver.errors.single().second).contains("Unexpected slice offset=$offset")
            assertThat(binder.isCleared()).isTrue()
        }
    }

    @Test
    fun pull_duplicateConcurrentPull_servesFirstThenReportsErrorAndClears() {
        val binder = sliceBinder(ByteArray(128 * 1024) { 4 })
        val receiver = FakeChunkReceiver(binder, declaredSize = 128 * 1024, autoPull = false)

        sendPull(binder, offset = 0, receiver)
        sendPull(binder, offset = 0, receiver)
        scheduler.runCurrent()

        assertThat(receiver.chunks).hasSize(1)
        assertThat(receiver.errors.single().second).contains("expected=$DEFAULT_MAX_IPC_SIZE_BYTES")
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun pull_receiverRejectsOrFailsChunk_clearsBuffer() {
        val failures: List<(Parcel?) -> Boolean> =
            listOf(
                { reply ->
                    reply?.writeException(IllegalStateException("rejected by receiver"))
                    true
                },
                { _ -> false },
                { _ -> throw DeadObjectException() },
                { _ -> throw IllegalStateException("receiver crashed") },
            )
        for (failure in failures) {
            val binder = sliceBinder(ByteArray(128 * 1024) { 5 })
            var chunkCalls = 0
            val receiver =
                object : Binder() {
                    override fun onTransact(
                        code: Int,
                        data: Parcel,
                        reply: Parcel?,
                        flags: Int,
                    ): Boolean {
                        chunkCalls++
                        return failure(reply)
                    }
                }

            sendPull(binder, offset = 0, receiver)
            scheduler.runCurrent()

            assertThat(chunkCalls).isEqualTo(1)
            assertThat(binder.isCleared()).isTrue()
        }
    }

    @Test
    fun pull_missingCallback_clears() {
        val binder = sliceBinder(ByteArray(16))

        assertThat(sendPull(binder, offset = 0, callback = null)).isTrue()

        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun cancel_midTransfer_clearsAndRejectsFurtherPulls() {
        val binder = sliceBinder(ByteArray(128 * 1024) { 6 })
        val receiver = FakeChunkReceiver(binder, declaredSize = 128 * 1024, autoPull = false)
        sendPull(binder, offset = 0, receiver)
        scheduler.runCurrent()
        assertThat(binder.isCleared()).isFalse()

        assertThat(sendCancel(binder)).isTrue()
        assertThat(binder.isCleared()).isTrue()

        sendPull(binder, offset = DEFAULT_MAX_IPC_SIZE_BYTES, receiver)
        scheduler.runCurrent()
        assertThat(receiver.chunks).hasSize(1)
        assertThat(receiver.errors.single().second).contains("released")
    }

    @Test
    fun ttl_receiverStopsPulling_clearsAfterTtl() {
        val binder = sliceBinder(ByteArray(128 * 1024) { 7 })
        val receiver = FakeChunkReceiver(binder, declaredSize = 128 * 1024, autoPull = false)
        sendPull(binder, offset = 0, receiver)
        scheduler.runCurrent()

        scheduler.advanceTimeBy(DEFAULT_TTL_MILLIS - 1)
        assertThat(binder.isCleared()).isFalse()

        scheduler.advanceTimeBy(1)
        scheduler.runCurrent()
        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun ttl_customValue_neverPulled_clears() {
        val binder = SliceBinder(ByteArray(16), dispatcher, ttlMillis = 50)

        scheduler.advanceTimeBy(50)
        scheduler.runCurrent()

        assertThat(binder.isCleared()).isTrue()
    }

    @Test
    fun constructor_emptyPayload_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) { SliceBinder(ByteArray(0), dispatcher) }
    }

    @Test
    fun constructor_dispatcherThrows_failsWithoutUncaughtException() {
        val error = RejectedExecutionException("rejected")
        val throwingDispatcher =
            object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) {
                    throw error
                }
            }
        val thread = Thread.currentThread()
        val previousHandler = thread.uncaughtExceptionHandler
        val uncaught = mutableListOf<Throwable>()
        thread.setUncaughtExceptionHandler { _, e -> uncaught += e }
        try {
            val thrown =
                assertThrows(RejectedExecutionException::class.java) {
                    SliceBinder(ByteArray(16), throwingDispatcher)
                }

            assertThat(thrown).isSameInstanceAs(error)
            assertThat(uncaught).isEmpty()
        } finally {
            thread.uncaughtExceptionHandler = previousHandler
        }
    }

    @Test
    fun getSuggestedMaxIpcSizeBytes_returnsPositiveBoundedValue() {
        val maxIpc = getSuggestedMaxIpcSizeBytes()
        assertThat(maxIpc).isGreaterThan(0)
        assertThat(maxIpc).isAtMost(DEFAULT_MAX_IPC_SIZE_BYTES)
    }

    /**
     * Receiver-side chunk callback following the wire protocol: validates the token, records chunks
     * and errors, replies with no exception, and (if [autoPull]) pulls the next chunk.
     */
    internal class FakeChunkReceiver(
        private val sliceBinder: IBinder,
        private val declaredSize: Int,
        private val autoPull: Boolean = true,
    ) : Binder() {
        val chunks = mutableListOf<ByteArray>()
        val errors = mutableListOf<Pair<Int, String?>>()
        private var received = 0

        val isComplete: Boolean
            get() = received == declaredSize

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                ON_CHUNK -> {
                    data.enforceInterface(CALLBACK_DESCRIPTOR)
                    val offset = data.readInt()
                    val chunk = data.createByteArray()!!
                    assertThat(offset).isEqualTo(received)
                    chunks += chunk
                    received += chunk.size
                    reply?.writeNoException()
                    if (autoPull && received < declaredSize) {
                        sendPull(sliceBinder, received, this)
                    }
                }
                ON_ERROR -> {
                    data.enforceInterface(CALLBACK_DESCRIPTOR)
                    errors += data.readInt() to data.readString()
                    reply?.writeNoException()
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }

        fun assembled(): ByteArray {
            val result = ByteArray(received)
            var offset = 0
            chunks.forEach {
                it.copyInto(result, offset)
                offset += it.size
            }
            return result
        }
    }

    internal companion object {
        /**
         * Pulls every chunk from [binder] over the oneway protocol, running [drain] to let queued
         * deliveries execute.
         */
        internal fun pullAllChunks(
            binder: IBinder,
            declaredSize: Int,
            recordedChunks: MutableList<ByteArray>? = null,
            drain: () -> Unit = {},
        ): ByteArray {
            val receiver = FakeChunkReceiver(binder, declaredSize)
            assertThat(sendPull(binder, offset = 0, receiver)).isTrue()
            drain()
            assertThat(receiver.errors).isEmpty()
            assertThat(receiver.isComplete).isTrue()
            recordedChunks?.addAll(receiver.chunks)
            return receiver.assembled()
        }

        internal fun sendPull(binder: IBinder, offset: Int, callback: IBinder?): Boolean =
            transactOneway(binder, PULL_SLICE) {
                writeInt(offset)
                writeStrongBinder(callback)
            }

        internal fun sendCancel(binder: IBinder): Boolean = transactOneway(binder, CANCEL) {}

        private fun transactOneway(
            binder: IBinder,
            code: Int,
            writeArgs: Parcel.() -> Unit,
        ): Boolean {
            val data = Parcel.obtain()
            return try {
                data.writeInterfaceToken(DESCRIPTOR)
                data.writeArgs()
                binder.transact(code, data, null, IBinder.FLAG_ONEWAY)
            } finally {
                data.recycle()
            }
        }
    }
}
