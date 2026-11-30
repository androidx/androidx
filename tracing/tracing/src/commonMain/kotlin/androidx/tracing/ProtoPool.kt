/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.tracing

import androidx.annotation.RestrictTo

// The size of the array
// With a max pool size of 64, each hot track can pool up to 32 * 64 (2048) trace packets
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val TRACE_PACKET_BUFFER_SIZE: Int = 32
// Maximum size a Track's packet array pool can dynamically grow to
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public const val TRACE_PACKET_POOL_ARRAY_POOL_SIZE: Int = 64

// Initial per-Track packet array pool sizes before dynamic resizing
internal const val PROCESS_TRACK_POOL_SIZE: Int = 1
internal const val COUNTER_TRACK_POOL_SIZE: Int = 2
internal const val THREAD_TRACK_POOL_SIZE: Int = 4

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val DEFAULT_INT: Int = 0

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val DEFAULT_LONG: Long = 0L

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public const val DEFAULT_STRING: String = ""

/** The uber proto pool that knows how to create all the necessary protos. */
@PublishedApi
internal class ProtoPool
internal constructor(
    initialPoolSize: Int,
    maxPoolSize: Int,
    @JvmField internal val isDebug: Boolean,
) {
    public constructor(
        isDebug: Boolean
    ) : this(
        initialPoolSize = THREAD_TRACK_POOL_SIZE,
        maxPoolSize = TRACE_PACKET_POOL_ARRAY_POOL_SIZE,
        isDebug = isDebug,
    )

    internal val tracePacketArrayPool: Pool<PooledTracePacketArray> =
        Pool(initialSize = initialPoolSize, maxSize = maxPoolSize, isDebug = isDebug) { pool ->
            PooledTracePacketArray(
                owner = pool,
                packets = Array(TRACE_PACKET_BUFFER_SIZE) { TraceEvent() },
                fillCount = 0,
            )
        }

    fun obtainTracePacketArray(): PooledTracePacketArray {
        return tracePacketArrayPool.obtain()
    }

    // Debug only
    fun poolableCount(): Long {
        if (!isDebug) {
            return 0L
        }

        return tracePacketArrayPool.count()
    }
}
