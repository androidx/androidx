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
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

internal const val DEFAULT_MAX_IPC_SIZE_BYTES: Int = 64 * 1024

/**
 * FD-free [Binder] helper that serves a large byte array across processes in chunks sized under
 * [getSuggestedMaxIpcSizeBytes], releasing the backing buffer as soon as transfer completes or
 * [clear] is invoked.
 */
internal class SliceBinder(
    payload: ByteArray,
    private val maxChunkSizeBytesProvider: () -> Int = ::getSuggestedMaxIpcSizeBytes,
) : Binder() {
    private val payloadRef = AtomicReference<ByteArray?>(payload)

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code != FIRST_CALL_TRANSACTION) {
            return super.onTransact(code, data, reply, flags)
        }
        val out = reply ?: return false
        val currentPayload = payloadRef.get()
        if (currentPayload == null) {
            out.writeException(IllegalStateException("SliceBinder transfer already completed"))
            return true
        }
        val size = currentPayload.size
        val offset = data.readInt()
        if (offset < 0 || offset >= size) {
            out.writeException(
                IllegalArgumentException("Invalid slice offset=$offset for size=$size")
            )
            return true
        }
        val maxChunkSize = maxChunkSizeBytesProvider().coerceAtLeast(1)
        val len = min(size - offset, maxChunkSize)
        out.writeNoException()
        out.writeByteArray(currentPayload, offset, len)
        if (offset + len >= size) {
            // Release memory immediately so slow receiver GC does not pin sender heap.
            payloadRef.set(null)
        }
        return true
    }

    internal fun clear() {
        payloadRef.set(null)
    }

    internal fun isCleared(): Boolean = payloadRef.get() == null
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
