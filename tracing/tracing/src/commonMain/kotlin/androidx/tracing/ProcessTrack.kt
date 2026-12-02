/*
 * Copyright 2024 The Android Open Source Project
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
import androidx.annotation.RestrictTo.Scope
import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableScatterMap
import androidx.collection.mutableLongObjectMapOf
import androidx.collection.mutableScatterMapOf
import kotlin.concurrent.Volatile

/** Represents a track for a process in a perfetto trace. */
@RestrictTo(Scope.LIBRARY_GROUP)
public open class ProcessTrack(
    /** The tracing context. */
    context: TraceContext,
    /** The process id */
    public val id: Int,
    /** The name of the process. */
    public val name: String,
    /** The initial packet array pool size for this track. */
    initialPoolSize: Int = PROCESS_TRACK_POOL_SIZE,
) : SliceTrack(context = context, uuid = monotonicId(), initialPoolSize = initialPoolSize) {

    public val threads: MutableLongObjectMap<ThreadTrack> = mutableLongObjectMapOf()
    internal val counters: MutableScatterMap<String, CounterTrack> = mutableScatterMapOf()

    @JvmField @Volatile public var l1ThreadTrack: ThreadTrack? = null
    @JvmField @Volatile public var l2ThreadTrack: ThreadTrack? = null

    init {
        if (context.isGloballyEnabled) {
            synchronized(lock) {
                val event = obtainTraceEvent()
                if (event != null) {
                    event.setPreamble(
                        TrackDescriptor(
                            name,
                            uuid,
                            parentUuid = DEFAULT_LONG,
                            type = TRACK_DESCRIPTOR_TYPE_PROCESS,
                            pid = id,
                            tid = DEFAULT_LONG,
                        )
                    )
                    dispatchTraceEvent(event, immediateDispatch = true)
                    preamble = true
                }
            }
        }
    }

    override fun preamblePacket(): TraceEvent? {
        // We eagerly emit the process track preamble packet. So nothing to do here.
        return null
    }

    /**
     * @return A [ThreadTrack] for a given [ProcessTrack] using the unique thread [id] and a thread
     *   [name].
     */
    public open fun getOrCreateThreadTrack(
        id: Long,
        kernelTaskId: Long,
        name: String,
    ): ThreadTrack {
        return synchronized(threads) {
            threads.getOrPut(key = id) {
                ThreadTrack(id = id, kernelTaskId = kernelTaskId, name = name, process = this)
            }
        }
    }

    @PublishedApi
    internal open fun getOrCreateCurrentThreadTrack(id: Long, name: String): ThreadTrack {
        return synchronized(threads) {
            threads[id]
                ?: getOrCreateThreadTrack(id = id, kernelTaskId = currentTaskId(), name = name)
        }
    }

    /** @return A [CounterTrack] for a given [ProcessTrack] and the provided counter [name]. */
    public open fun getOrCreateCounterTrack(name: String): CounterTrack {
        return synchronized(counters) {
            counters.getOrPut(key = name) { CounterTrack(name = name, parent = this) }
        }
    }

    // We have a small cache of ThreadTracks here. This is because in particularly hot code
    // on the same thread, or in suspending contexts where a lot of the work ends up happening on
    // the same dispatcher, we can avoid looking up a map for the last used thread tracks. So we
    // maintain the 2 most recently used ThreadTracks.

    /** @return The [ThreadTrack] instance based on the current execution context. */
    @Suppress("NOTHING_TO_INLINE", "DEPRECATION")
    public inline fun currentThreadTrack(): ThreadTrack {
        val current = Thread.currentThread()
        val id = current.id
        val l1 = l1ThreadTrack
        val l2 = l2ThreadTrack
        return when {
            l1 != null && l1.id == id -> l1
            l2 != null && l2.id == id -> l2
            else -> {
                val track = getOrCreateCurrentThreadTrack(id = id, name = current.name)
                l2ThreadTrack = l1ThreadTrack
                l1ThreadTrack = track
                track
            }
        }
    }
}

// An empty process track when tracing is disabled.

private const val EMPTY_PROCESS_ID = -1
private const val EMPTY_PROCESS_NAME = "Empty Process"

internal class EmptyProcessTrack(context: EmptyTraceContext) :
    ProcessTrack(context = context, id = EMPTY_PROCESS_ID, name = EMPTY_PROCESS_NAME) {

    private val emptyContext: EmptyTraceContext = context

    override fun getOrCreateThreadTrack(id: Long, kernelTaskId: Long, name: String): ThreadTrack =
        emptyContext.thread

    override fun getOrCreateCurrentThreadTrack(id: Long, name: String): ThreadTrack =
        emptyContext.thread

    override fun getOrCreateCounterTrack(name: String): CounterTrack = emptyContext.counter
}
