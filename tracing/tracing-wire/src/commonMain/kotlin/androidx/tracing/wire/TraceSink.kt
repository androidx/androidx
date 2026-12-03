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

package androidx.tracing.wire

import androidx.annotation.GuardedBy
import androidx.annotation.IntRange
import androidx.tracing.AbstractTraceSink
import androidx.tracing.PooledTracePacketArray
import androidx.tracing.Queue
import androidx.tracing.synchronized
import com.squareup.wire.ProtoWriter
import kotlin.concurrent.Volatile
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.createCoroutine
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.intercepted
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import okio.BufferedSink

/**
 * The trace sink that writes [BufferedSink], to a new file per trace session.
 *
 * This implementation converts [androidx.tracing.TraceEvent]s into binary protos using
 * [the Wire library](https://square.github.io/wire/).
 *
 * The outputs created by [TraceSink] can be visualized with
 * [ui.perfetto.dev](https://ui.perfetto.dev/), and queried by
 * [TraceProcessor](https://developer.android.com/reference/androidx/benchmark/traceprocessor/TraceProcessor)
 * from the `androidx.benchmark:benchmark-traceprocessor` library, the
 * [C++](https://perfetto.dev/docs/analysis/trace-processor) tool it's built on, or the
 * [Python](https://perfetto.dev/docs/analysis/trace-processor-python) wrapper.
 *
 * As binary protos embed strings as UTF-8, note that any strings serialized by TraceSink will be
 * serialized as UTF-8.
 *
 * ### Merging with system Perfetto traces
 *
 * In-process app traces can be combined with system Perfetto traces in a single
 * [trace archive](https://perfetto.dev/docs/concepts/merging-traces) (such as `.zip` or `.tar`):
 * - **Android:** Timestamps use `CLOCK_BOOTTIME` (`SystemClock.elapsedRealtimeNanos()`), matching
 *   Android Perfetto system traces. Bundle the in-process app and system traces together in an
 *   archive, using a distinct `sequenceId` per trace source.
 * - **Linux desktop:** Timestamps use `System.nanoTime()` (`CLOCK_MONOTONIC`) without clock-domain
 *   metadata, whereas Linux Perfetto system traces use `CLOCK_BOOTTIME`. When bundling into an
 *   archive, include a [perfetto_manifest](https://perfetto.dev/docs/reference/perfetto-manifest)
 *   pinning each in-process app trace to the system trace's `MONOTONIC` clock so timestamps stay
 *   aligned across host suspend:
 * ```json
 * {
 *   "perfetto_manifest": {
 *     "version": 1,
 *     "files": [
 *       { "path": "system.perfetto-trace" },
 *       {
 *         "path": "app.perfetto-trace",
 *         "clocks": {
 *           "sync_to": { "file": "system.perfetto-trace", "clock": "MONOTONIC" }
 *         }
 *       }
 *     ]
 *   }
 * }
 * ```
 *
 * If the archive may be consumed by `trace-processor` from
 * [Perfetto v59.1](https://github.com/google/perfetto/releases/tag/v59.1) or earlier, name the
 * system trace so it sorts alphabetically before in-process app traces (e.g.
 * `0_system.perfetto-trace`, `1_app.perfetto-trace`).
 */
public class TraceSink(
    /**
     * ID which uniquely identifies the trace capture system, within which uuids are guaranteed to
     * be unique.
     *
     * This is only relevant when merging traces across multiple sources (e.g. combining the trace
     * output of this library with a trace captured on Android with Perfetto).
     *
     * Value must be greater than 0.
     */
    @param:IntRange(from = 1) private val sequenceId: Int,

    /**
     * Provide the [BufferedSink] the trace will be written to.
     *
     * Note: Sometimes trying to obtain a buffered sink might fail. For e.g. on Android, calling
     * `context.filesDir` will throw a `NullPointerException` prior to `Application.onCreate()`.
     */
    private val sinkProvider: () -> BufferedSink,

    /** Coroutine context to execute the serialization on. */
    private val coroutineContext: CoroutineContext = NonCancellable + Dispatchers.IO,
) : AbstractTraceSink() {

    /**
     * Constructs an instance of [TraceSink].
     *
     * @param sequenceId ID which uniquely identifies the trace capture system. Value must be
     *   greater than 0.
     * @param bufferedSink The [BufferedSink] that the trace will be written to.
     * @param coroutineContext The [CoroutineContext] to execute the serialization on.
     */
    public constructor(
        @IntRange(from = 1) sequenceId: Int,
        bufferedSink: BufferedSink,
        coroutineContext: CoroutineContext,
    ) : this(
        sequenceId = sequenceId,
        sinkProvider = { bufferedSink },
        coroutineContext = coroutineContext,
    )

    private val wireTraceEventSerializer = WireTraceEventSerializer(sequenceId)

    // There are 2 distinct mechanisms for thread safety here, and they are not necessarily in sync.
    // The Queue by itself is thread-safe, but after we drain the queue we mark drainRequested
    // to false (not an atomic operation). So a writer can come along and add a pooled array of
    // trace packets. That is still okay given, those packets will get picked during the next
    // drain request; or on flush() prior to the close() of the Sink.
    // No packets are lost or dropped; and therefore we are still okay with this small
    // compromise with thread safety.
    internal val queue = Queue<PooledTracePacketArray>()

    // This lock controls who can consume `PooledTracePacketArray`s and serialize them.
    // Typically, this only happens on the designated `Dispatcher`. However, this can also happen
    // on the thread that calls `flush()`. To prevent multiple writers from draining the queue
    // concurrently, we use this lock.
    // Also, used to keep drainRequested, resumeDrain in sync.
    private val consumerControlLock = Any()

    // We are guarding the creation of bufferedSink, protoWriter with a lock because
    // enqueue() can be called from any Thread. However, the actual act of draining the queue,
    // is effectively single threaded. So reads don't have to be guarded.
    @GuardedBy("consumerControlLock") private var bufferedSink: BufferedSink? = null
    @GuardedBy("consumerControlLock") private var protoWriter: ProtoWriter? = null
    @GuardedBy("consumerControlLock") @Volatile private var drainRequested = false

    // Once the sink is marked as closed. No more enqueue()'s are allowed. This way we can never
    // race between a new drainRequest() after the last request for flush() happened. This
    // is because we simply disallow adding more items to the underlying queue.
    @Volatile private var closed = false

    @GuardedBy("consumerControlLock") private var resumeDrain: Continuation<Unit>

    init {
        require(sequenceId > 0) {
            "Provided sequenceId was $sequenceId, it must be greater than 0."
        }
        resumeDrain =
            suspend {
                    coroutineContext[Job]?.invokeOnCompletion { makeDrainRequest() }
                    while (true) {
                        suspendCoroutineUninterceptedOrReturn { continuation ->
                            synchronized(consumerControlLock) {
                                drainQueue()
                                if (queue.isNotEmpty()) {
                                    // If the queue is not empty, don't suspend yet.
                                    Unit
                                } else {
                                    // Mark completion.
                                    drainRequested = false
                                    // Use the intercepted() continuation here, to make sure
                                    // we dispatch on the correct dispatcher.
                                    resumeDrain = continuation.intercepted()
                                    COROUTINE_SUSPENDED // Suspend
                                }
                            }
                        }
                    }
                }
                .createCoroutine(Continuation(context = coroutineContext) {})

        // Kick things off and suspend
        makeDrainRequest()
    }

    override fun enqueue(pooledPacketArray: PooledTracePacketArray) {
        if (!closed) {
            queue.addLast(pooledPacketArray)
            makeDrainRequest()
        }
    }

    override fun onDroppedTraceEvent() {
        if (!closed && !queue.isDroppedTraceEvent) {
            queue.setDroppedTraceEvent(droppedTraceEvent = true)
            makeDrainRequest()
        }
    }

    override fun flush() {
        // Ideally we do something like:

        // makeDrainRequest()
        // while(protoWriter != null && queue.isNotEmpty()) {
        //   // Await completion
        // }
        // bufferedSink?.flush()

        // However, flush can never assume that we have a _free_ background worker thread.
        // When we don't have a dedicated thread to drain the queue, we never end up being able to
        // drain the queue (because of the busy wait on queue.isNotEmpty()).

        // Therefore, we simply drain the queue directly by holding the drain lock.
        // We acquire a lock because we don't want *2* writer threads writing packets at the same
        // time. If we have a free background worker, it simply yields and marks the end of the
        // trace packet stream after the continuation resumes.
        synchronized(consumerControlLock) {
            drainQueue()
            bufferedSink?.flush()
        }
    }

    private fun makeDrainRequest() {
        // Fast path
        // `drainRequested` is volatile, and is safe to read without a `consumerControlLock`.
        // This is really important to avoid priority inversion for enqueue()'s where we need to
        // make sure that the current consumer thread knows to drain the queue.
        if (drainRequested && protoWriter != null) return

        // Only make a request if one is not already ongoing
        synchronized(consumerControlLock) {
            if (protoWriter == null) {
                // Try and obtain a buffered sink from the provider. Be graceful, given the provider
                // may not be ready.
                val result = runCatching { sinkProvider() }
                if (result.isSuccess) {
                    val bufferedSink = result.getOrThrow()
                    this.bufferedSink = bufferedSink
                    protoWriter = ProtoWriter(sink = bufferedSink)
                }
            }
            // Even though drainQueue() will do nothing, if the protoWriter is not ready.
            // This prevents us for scheduling unnecessary work on the Coroutine scheduler.
            if (protoWriter != null && !drainRequested) {
                drainRequested = true
                resumeDrain.resume(Unit)
            }
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    @GuardedBy("consumerControlLock")
    // Always guard calls to drainQueue with `consumerControlLock`. Otherwise, we will end up
    // violating the 1-writer rule given drainQueue() might be called by flush()
    // or the dispatches to a background worker.
    private inline fun drainQueue() {
        val protoWriter = protoWriter ?: return
        while (queue.isNotEmpty()) {
            // We are not trying to be accurate about exactly which specific event has the
            // dropped flag set.
            val reportDroppedTraceEvent = queue.isDroppedTraceEvent
            val pooledPacketArray = queue.firstOrNull()
            if (pooledPacketArray != null) {
                // This is meant to represent the first trace event in a batch.
                var firstEvent = true
                // This is set to true only iff we managed to report the dropped event.
                // Sometimes we may not be able to do it right away, if you only have preamble
                // packets coming next.
                var reported = false
                pooledPacketArray.forEach { event ->
                    val isPreamble = event.trackDescriptor != null
                    // Only emit the packet dropped signal as part of the first non preamble
                    // write event in a batch.
                    val reportDroppedEvent =
                        if (!isPreamble && firstEvent) {
                            reportDroppedTraceEvent
                        } else {
                            false
                        }
                    wireTraceEventSerializer.writeTraceEvent(
                        protoWriter = protoWriter,
                        event = event,
                        reportDroppedTraceEvent = reportDroppedEvent,
                    )
                    reported = reported || reportDroppedEvent
                    // Only treat the first non-preamble event as the first event in a batch.
                    if (!isPreamble) {
                        firstEvent = false
                    }
                }
                // If there was a dropped event, and we reported it, we can clear the state.
                if (reported) {
                    queue.setDroppedTraceEvent(false)
                }
                pooledPacketArray.recycle()
                // Remove the item from the Queue to denote that we have written the underlying
                // bytes to the proto stream.
                queue.removeFirst()
            }
        }
    }

    override fun close() {
        // If already closed then we have nothing to do.
        if (closed) return

        // Mark closed.
        // We don't need a critical section here, given we have one final flush() that blocks
        // until the queue is drained. So even if we are racing against additions to the queue,
        // that should still be okay, because enqueue()'s will eventually start no-oping.

        // Note: Closed only means that we will no longer enqueue() new items into the Queue.
        // Flushing and closing of the underlying BufferedSink are still allowed.
        closed = true
        flush()
        bufferedSink?.close()
    }
}
