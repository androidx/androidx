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
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val DEFAULT_MAX_IPC_SIZE_BYTES: Int = 64 * 1024

/**
 * FD-free [Binder] that serves a large byte array across processes in chunks sized under
 * [getSuggestedMaxIpcSizeBytes].
 *
 * The receiver sends a oneway [PULL_SLICE] carrying `[offset][chunkCallback]`. The chunk is
 * delivered by a synchronous [ON_CHUNK] call on the receiver-implemented `chunkCallback`, made from
 * [dispatcher] (serialized, in arrival order) so the oneway Binder thread is never blocked by the
 * receiver. The last chunk is implicit: it ends at the payload size. Protocol violations are
 * reported via [ON_ERROR].
 *
 * The backing buffer is released after the last chunk is delivered, on any delivery failure or
 * protocol violation, on [CANCEL], or [ttlMillis] after construction if the receiver stops pulling.
 */
internal class SliceBinder(
    payload: ByteArray,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxChunkSizeBytesProvider: () -> Int = ::getSuggestedMaxIpcSizeBytes,
    ttlMillis: Long = DEFAULT_TTL_MILLIS,
) : Binder() {
    init {
        require(payload.isNotEmpty()) { "SliceBinder payload must not be empty" }
    }

    private val payloadRef = AtomicReference<ByteArray?>(payload)
    private val scope =
        CoroutineScope(
            SupervisorJob() +
                dispatcher +
                CoroutineExceptionHandler { _, e ->
                    Log.w(TAG, "Unexpected slice delivery failure; releasing slice", e)
                    clear()
                }
        )
    private val serialDispatcher = dispatcher.limitedParallelism(1)

    /** Next offset the receiver may pull; only accessed from [serialDispatcher]. */
    private var nextOffset = 0

    // Runs on the unrestricted dispatcher so it fires even while a chunk delivery is in flight.
    // Started lazily so the field is assigned before a failing dispatch can reach clear().
    private val ttlJob: Job =
        scope.launch(start = CoroutineStart.LAZY) {
            delay(ttlMillis)
            if (payloadRef.getAndSet(null) != null) {
                Log.w(TAG, "Receiver stopped pulling; released slice after ${ttlMillis}ms")
            }
        }

    init {
        ttlJob.start()
    }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
        when (code) {
            PULL_SLICE -> {
                data.enforceInterface(DESCRIPTOR)
                val offset = data.readInt()
                val callback = data.readStrongBinder()
                if (callback == null) {
                    Log.w(TAG, "Missing chunk callback; releasing slice")
                    clear()
                } else {
                    enqueuePull(offset, callback)
                }
                true
            }
            CANCEL -> {
                data.enforceInterface(DESCRIPTOR)
                clear()
                true
            }
            else -> super.onTransact(code, data, reply, flags)
        }

    internal fun clear() {
        payloadRef.set(null)
        ttlJob.cancel()
    }

    internal fun isCleared(): Boolean = payloadRef.get() == null

    private fun enqueuePull(offset: Int, callback: IBinder) {
        try {
            scope.launch(serialDispatcher) { servePull(offset, callback) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to schedule slice delivery; releasing slice", e)
            clear()
        }
    }

    private fun servePull(offset: Int, callback: IBinder) {
        val payload = payloadRef.get()
        if (payload == null || offset != nextOffset) {
            clear()
            callback.sendError(
                offset,
                if (payload == null) "SliceBinder transfer already completed or released"
                else "Unexpected slice offset=$offset, expected=$nextOffset size=${payload.size}",
            )
            return
        }
        val len = min(payload.size - offset, maxChunkSizeBytesProvider().coerceAtLeast(1))
        val end = offset + len
        val last = end == payload.size
        // `payload` is not read after the transact, so a hung receiver doesn't pin it once cleared.
        val delivered = callback.sendChunk(offset, payload, len)
        nextOffset = end
        if (!delivered || last) {
            // Release memory right away so slow receiver GC does not pin sender heap.
            clear()
        }
    }

    private fun IBinder.sendChunk(offset: Int, payload: ByteArray, len: Int): Boolean =
        transactCallback(ON_CHUNK) {
            writeInt(offset)
            writeByteArray(payload, offset, len)
        }

    private fun IBinder.sendError(offset: Int, message: String) {
        Log.w(TAG, message)
        transactCallback(ON_ERROR) {
            writeInt(offset)
            writeString(message)
        }
    }

    /**
     * Synchronously calls the receiver's chunk callback, returning `true` only if it accepted the
     * call (handled it and replied without an exception).
     */
    private inline fun IBinder.transactCallback(code: Int, writeArgs: Parcel.() -> Unit): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(CALLBACK_DESCRIPTOR)
            data.writeArgs()
            if (!transact(code, data, reply, /* flags= */ 0)) {
                Log.w(TAG, "Chunk callback rejected transaction code=$code")
                return false
            }
            reply.setDataPosition(0)
            reply.readException()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Chunk callback failed for transaction code=$code", e)
            false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    internal companion object {
        private const val TAG = "SliceBinder"

        // Wire protocol shared with Google Play Services; values must not change.
        internal const val DESCRIPTOR =
            "androidx.credentials.registry.provider.playservices.SliceBinder"
        internal const val CALLBACK_DESCRIPTOR =
            "androidx.credentials.registry.provider.playservices.SliceChunkCallback"

        /** Oneway; `[token][offset: Int][chunkCallback: IBinder]`. */
        internal const val PULL_SLICE = IBinder.FIRST_CALL_TRANSACTION + 1

        /** Oneway; `[token]`. Releases the slice immediately. */
        internal const val CANCEL = IBinder.FIRST_CALL_TRANSACTION + 2

        /** Chunk callback, synchronous; `[token][offset: Int][chunk: ByteArray]`. */
        internal const val ON_CHUNK = IBinder.FIRST_CALL_TRANSACTION

        /** Chunk callback, synchronous; `[token][offset: Int][message: String]`. */
        internal const val ON_ERROR = IBinder.FIRST_CALL_TRANSACTION + 1

        internal const val DEFAULT_TTL_MILLIS = 10_000L
    }
}

internal fun getSuggestedMaxIpcSizeBytes(): Int {
    val suggested =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Api30Impl.getSuggestedMaxIpcSizeBytes()
        } else {
            DEFAULT_MAX_IPC_SIZE_BYTES
        }
    return if (suggested > 0) suggested else DEFAULT_MAX_IPC_SIZE_BYTES
}

@RequiresApi(Build.VERSION_CODES.R)
private object Api30Impl {
    fun getSuggestedMaxIpcSizeBytes(): Int = IBinder.getSuggestedMaxIpcSizeBytes()
}
