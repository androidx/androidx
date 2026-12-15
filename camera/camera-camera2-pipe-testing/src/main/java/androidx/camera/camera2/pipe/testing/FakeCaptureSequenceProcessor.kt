/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.camera2.pipe.testing

import android.hardware.camera2.CaptureRequest
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.camera.camera2.pipe.CaptureSequence.CaptureSequenceListener
import androidx.camera.camera2.pipe.CaptureSequenceProcessor
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraId
import kotlinx.atomicfu.atomic

/**
 * Fake implementation of a [CaptureSequenceProcessor] that records events and simulates some low
 * level behavior.
 *
 * This allows kotlin tests to check sequences of interactions that dispatch in the background
 * without blocking between events.
 */
public class FakeCaptureSequenceProcessor(
    private val cameraId: CameraId = FakeCameraIds.default,
    private val defaultTemplate: RequestTemplate = RequestTemplate(1),
    private val requestTemplateParameters: Map<RequestTemplate, Map<CaptureRequest.Key<*>, Any?>> =
        emptyMap(),
) : CaptureSequenceProcessor<Request, FakeCaptureSequence> {
    private val debugId = debugIds.incrementAndGet()
    private val lock = Any()
    private val sequenceIds = atomic(0)

    @GuardedBy("lock") private val captureQueue = mutableListOf<FakeCaptureSequence>()

    @GuardedBy("lock") private var repeatingCapture: FakeCaptureSequence? = null

    @GuardedBy("lock") private var shutdown = false

    @GuardedBy("lock") private val _events = mutableListOf<Event>()

    @GuardedBy("lock") private var nextEventIndex = 0
    public val events: List<Event>
        get() = synchronized(lock) { _events }

    /** Get the next event from queue with an option to specify a timeout for tests. */
    public fun nextEvent(): Event {
        synchronized(lock) {
            val eventIdx = nextEventIndex++
            check(_events.isNotEmpty()) {
                "Failed to get next event for $this, there have been no interactions."
            }
            check(eventIdx < _events.size) {
                "Failed to get next event. Last event was ${events[eventIdx - 1]}"
            }
            return events[eventIdx]
        }
    }

    public fun clearEvents() {
        synchronized(lock) {
            _events.clear()
            nextEventIndex = 0
        }
    }

    public var rejectBuild: Boolean = false
        get() = synchronized(lock) { field }
        set(value) = synchronized(lock) { field = value }

    public var rejectSubmit: Boolean = false
        get() = synchronized(lock) { field }
        set(value) = synchronized(lock) { field = value }

    public var surfaceMap: Map<StreamId, Surface> = emptyMap()
        get() = synchronized(lock) { field }
        set(value) =
            synchronized(lock) {
                field = value
                println("Configured surfaceMap for $this")
            }

    public var streamGraph: StreamGraph? = null
        get() = synchronized(lock) { field }
        set(value) = synchronized(lock) { field = value }

    @Volatile public var throwOnBuild: Boolean = false

    @Volatile public var throwOnSubmit: Boolean = false

    @Volatile public var throwOnStop: Boolean = false

    @Volatile public var throwOnAbort: Boolean = false

    @Volatile public var throwOnShutdown: Boolean = false

    override fun build(
        isRepeating: Boolean,
        requests: List<Request>,
        defaultParameters: Map<*, Any?>,
        graphParameters: Map<*, Any?>,
        requiredParameters: Map<*, Any?>,
        sequenceListener: CaptureSequenceListener,
        listeners: List<Request.Listener>,
    ): FakeCaptureSequence? =
        build(
            isRepeating = isRepeating,
            requests = requests,
            defaultParameters = defaultParameters,
            defaultPhysicalParameters = emptyMap(),
            graphParameters = graphParameters,
            graphPhysicalParameters = emptyMap(),
            requiredParameters = requiredParameters,
            requiredPhysicalParameters = emptyMap(),
            sequenceListener = sequenceListener,
            listeners = listeners,
        )

    override fun build(
        isRepeating: Boolean,
        requests: List<Request>,
        defaultParameters: Map<*, Any?>,
        defaultPhysicalParameters: Map<CameraId, Map<*, Any?>>,
        graphParameters: Map<*, Any?>,
        graphPhysicalParameters: Map<CameraId, Map<Any, Any?>>,
        requiredParameters: Map<*, Any?>,
        requiredPhysicalParameters: Map<CameraId, Map<*, Any?>>,
        sequenceListener: CaptureSequenceListener,
        listeners: List<Request.Listener>,
    ): FakeCaptureSequence? {
        throwTestExceptionIf(throwOnBuild)

        val captureSequence =
            FakeCaptureSequence.create(
                cameraId = cameraId,
                repeating = isRepeating,
                requests = requests,
                surfaceMap = surfaceMap,
                defaultTemplate = defaultTemplate,
                defaultParameters = defaultParameters,
                requiredParameters = requiredParameters,
                graphParameters = graphParameters,
                listeners = listeners,
                sequenceListener = sequenceListener,
                requestTemplateParameters = requestTemplateParameters,
                defaultPhysicalParameters = defaultPhysicalParameters,
                graphPhysicalParameters = graphPhysicalParameters,
                requiredPhysicalParameters = requiredPhysicalParameters,
                streamGraph = streamGraph,
            )
        synchronized(lock) {
            if (rejectBuild || shutdown || captureSequence == null) {
                println("$this: BuildRejected $captureSequence")
                _events.add(BuildRejected(captureSequence))
                return null
            }
        }
        println("$this: Build $captureSequence")
        return captureSequence
    }

    override fun submit(captureSequence: FakeCaptureSequence): Int {
        throwTestExceptionIf(throwOnSubmit)
        synchronized(lock) {
            if (rejectSubmit || shutdown) {
                println("$this: SubmitRejected $captureSequence")
                _events.add(SubmitRejected(captureSequence))
                return -1
            }
            captureQueue.add(captureSequence)
            if (captureSequence.repeating) {
                repeatingCapture = captureSequence
            }
            println("$this: Submit $captureSequence")
            _events.add(Submit(captureSequence))
            return sequenceIds.incrementAndGet()
        }
    }

    override fun abortCaptures() {
        throwTestExceptionIf(throwOnAbort)

        val requestSequencesToAbort: List<FakeCaptureSequence>
        synchronized(lock) {
            println("$this: AbortCaptures")
            _events.add(AbortCaptures)
            requestSequencesToAbort = captureQueue.toList()
            captureQueue.clear()
        }

        for (sequence in requestSequencesToAbort) {
            sequence.invokeOnSequenceAborted()
        }
    }

    override fun stopRepeating() {
        throwTestExceptionIf(throwOnStop)
        synchronized(lock) {
            println("$this: StopRepeating")
            _events.add(StopRepeating)
            repeatingCapture = null
        }
    }

    override suspend fun shutdown() {
        throwTestExceptionIf(throwOnShutdown)
        synchronized(lock) {
            println("$this: Shutdown")
            shutdown = true
            _events.add(Shutdown)
        }
    }

    override fun toString(): String {
        return "FakeCaptureSequenceProcessor-$debugId($cameraId)"
    }

    /**
     * Get the next CaptureSequence from this CaptureSequenceProcessor. If there are non-repeating
     * capture requests in the queue, remove the first item from the queue. Otherwise, return the
     * current repeating CaptureSequence, or null if there are no active CaptureSequences.
     */
    internal fun nextCaptureSequence(): FakeCaptureSequence? =
        synchronized(lock) { captureQueue.removeFirstOrNull() ?: repeatingCapture }

    private fun throwTestExceptionIf(condition: Boolean) {
        if (condition) {
            throw RuntimeException("Test Exception")
        }
    }

    public sealed interface Event

    public object Shutdown : Event

    public object StopRepeating : Event

    public object AbortCaptures : Event

    public data class BuildRejected(val captureSequence: FakeCaptureSequence?) : Event

    public data class SubmitRejected(val captureSequence: FakeCaptureSequence) : Event

    public data class Submit(val captureSequence: FakeCaptureSequence) : Event

    public companion object {
        private val debugIds = atomic(0)
        public val Event.requests: List<Request>
            get() = checkNotNull(captureSequence).captureRequestList

        public val Event.requiredParameters: Map<*, Any?>
            get() = checkNotNull(captureSequence).requiredParameters

        public val Event.defaultParameters: Map<*, Any?>
            get() = checkNotNull(captureSequence).defaultParameters

        public val Event.graphParameters: Map<*, Any?>
            get() = checkNotNull(captureSequence).graphParameters

        public val Event.defaultPhysicalParameters: Map<CameraId, Map<*, Any?>>
            get() = checkNotNull(captureSequence).defaultPhysicalParameters

        public val Event.graphPhysicalParameters: Map<CameraId, Map<Any, Any?>>
            get() = checkNotNull(captureSequence).graphPhysicalParameters

        public val Event.requiredPhysicalParameters: Map<CameraId, Map<*, Any?>>
            get() = checkNotNull(captureSequence).requiredPhysicalParameters

        public val Event.listeners: List<Request.Listener>
            get() = checkNotNull(captureSequence).listeners

        public val Event.isRepeating: Boolean
            get() =
                when (this) {
                    is Submit -> captureSequence.repeating == true
                    is SubmitRejected -> captureSequence.repeating == true
                    is BuildRejected -> captureSequence?.repeating == true
                    else -> false
                }

        public val Event.isCapture: Boolean
            get() =
                when (this) {
                    is Submit -> captureSequence.repeating == false
                    is SubmitRejected -> captureSequence.repeating == false
                    is BuildRejected -> captureSequence?.repeating == false
                    else -> false
                }

        public val Event.isRejected: Boolean
            get() =
                when (this) {
                    is BuildRejected,
                    is SubmitRejected -> true
                    else -> false
                }

        public val Event.isAbort: Boolean
            get() = this is AbortCaptures

        public val Event.isStopRepeating: Boolean
            get() = this is StopRepeating

        public val Event.isClose: Boolean
            get() = this is Shutdown

        public val Event.captureSequence: FakeCaptureSequence?
            get() =
                when (this) {
                    is Submit -> captureSequence
                    is BuildRejected -> captureSequence
                    is SubmitRejected -> captureSequence
                    else -> null
                }
    }
}
