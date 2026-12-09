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

package androidx.camera.camera2.pipe.framegraph

import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.FrameCapture
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.config.FrameGraphScope
import androidx.camera.camera2.pipe.graph.Controller3A
import androidx.camera.camera2.pipe.internal.FrameCaptureQueue
import androidx.camera.camera2.pipe.internal.FrameGraphResourceTrimmer
import kotlinx.atomicfu.atomic

internal val frameGraphSessionIds = atomic(0)

@FrameGraphScope
internal class FrameGraphSessionImpl(
    private val cameraGraphSession: CameraGraph.Session,
    private val frameGraphBuffers: FrameGraphBuffers,
    private val controller3A: Controller3A,
    private val frameCaptureQueue: FrameCaptureQueue,
    private val frameGraphResourceTrimmer: FrameGraphResourceTrimmer,
) : FrameGraph.Session, CameraGraph.Session by cameraGraphSession {

    private val repeatingRequestModified = atomic(false)

    override var repeatingRequest: Request?
        get() = cameraGraphSession.repeatingRequest
        set(value) {
            repeatingRequestModified.value = true
            cameraGraphSession.repeatingRequest = value
            frameGraphResourceTrimmer.onRepeatingRequestUpdated(value)
        }

    override fun startRepeating(request: Request) {
        repeatingRequestModified.value = true
        cameraGraphSession.startRepeating(request)
        frameGraphResourceTrimmer.onRepeatingRequestUpdated(request)
    }

    override fun stopRepeating() {
        repeatingRequestModified.value = true
        cameraGraphSession.stopRepeating()
        frameGraphResourceTrimmer.onRepeatingRequestUpdated(null)
    }

    override fun abort() {
        repeatingRequestModified.value = true
        cameraGraphSession.abort()
        frameGraphResourceTrimmer.onRepeatingRequestUpdated(null)
    }

    override fun capture(request: Request): FrameCapture {
        val frameCapture = frameCaptureQueue.enqueue(request)
        cameraGraphSession.submit(request)
        // Signal the resource trimmer about change in the frame capture queue, to kick off any
        // trimming to make room for upcoming images.
        frameGraphResourceTrimmer.invalidate()
        return frameCapture
    }

    override fun capture(requests: List<Request>): List<FrameCapture> {
        val frameCaptures = frameCaptureQueue.enqueue(requests)
        cameraGraphSession.submit(requests)
        // Signal the resource trimmer about change in the frame capture queue, to kick off any
        // trimming to make room for upcoming images.
        frameGraphResourceTrimmer.invalidate()
        return frameCaptures
    }

    private val debugId = frameGraphSessionIds.incrementAndGet()
    private val state3ASnapshot = controller3A.state3ASnapshot()
    private val closed = atomic(false)
    private val _reset3AOnClose = atomic(true)

    override var reset3AOnClose: Boolean
        get() = _reset3AOnClose.value
        set(value) {
            check(!closed.value) { "Cannot set reset3AOnClose on $this after close." }
            _reset3AOnClose.value = value
        }

    /**
     * Closes and invalidates the session, reverting 3A state to the pre-session snapshot when
     * [reset3AOnClose] is `true` and restoring the [FrameGraph] repeating request.
     */
    override fun close() {
        if (closed.compareAndSet(expect = false, update = true)) {
            if (repeatingRequestModified.value) {
                frameGraphBuffers.flush(cameraGraphSession)
            } else {
                frameGraphBuffers.flushIfDirty(cameraGraphSession)
            }
            if (_reset3AOnClose.value) {
                controller3A.reset3A(state3ASnapshot)
            }
            cameraGraphSession.close()
        }
    }

    override fun toString(): String = "FrameGraph.Session-$debugId"
}
