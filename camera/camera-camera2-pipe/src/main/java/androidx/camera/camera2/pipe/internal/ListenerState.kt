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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.core.CoroutineMutex
import androidx.camera.camera2.pipe.core.withLockLaunch
import androidx.camera.common.CameraFrameNumber
import kotlinx.coroutines.CoroutineScope

internal class ListenerState(val listener: Frame.Listener, private val scope: CoroutineScope) {
    private val coroutineMutex = CoroutineMutex()

    private var isStarted = false
    private var isImagesInvoked = false
    private var isFrameInfoInvoked = false
    private var isCompletedInvoked = false

    /**
     * Invokes [listener.onFrameStarted].
     *
     * @param frameNumber The [CameraFrameNumber] associated with the frame.
     * @param frameTimestamp The [CameraTimestamp] associated with the frame.
     */
    fun invokeOnStarted(frameNumber: CameraFrameNumber, frameTimestamp: CameraTimestamp) {
        coroutineMutex.withLockLaunch(scope) { dispatchOnStarted(frameNumber, frameTimestamp) }
    }

    /**
     * Invokes [listener.onImagesAvailable]. This method ensures that [listener.onFrameStarted] is
     * called before [listener.onImagesAvailable].
     *
     * @param frameNumber The [CameraFrameNumber] associated with the frame.
     * @param frameTimestamp The [CameraTimestamp] associated with the frame.
     */
    fun invokeOnImagesAvailable(frameNumber: CameraFrameNumber, frameTimestamp: CameraTimestamp) {
        coroutineMutex.withLockLaunch(scope) {
            dispatchOnImagesAvailable(frameNumber, frameTimestamp)
        }
    }

    /**
     * Invokes [listener.onFrameInfoAvailable]. This method ensures that [listener.onFrameStarted]
     * is called before [listener.onFrameInfoAvailable].
     *
     * @param frameNumber The [CameraFrameNumber] associated with the frame.
     * @param frameTimestamp The [CameraTimestamp] associated with the frame.
     */
    fun invokeOnFrameInfoAvailable(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
    ) {
        coroutineMutex.withLockLaunch(scope) {
            dispatchOnFrameInfoAvailable(frameNumber, frameTimestamp)
        }
    }

    /**
     * Invokes [listener.onFrameComplete]. This method ensures that [listener.onFrameInfoAvailable]
     * and [listener.onImagesAvailable] are called before [listener.onFrameComplete].
     *
     * @param frameNumber The [CameraFrameNumber] associated with the frame.
     * @param frameTimestamp The [CameraTimestamp] associated with the frame.
     */
    fun invokeOnFrameComplete(frameNumber: CameraFrameNumber, frameTimestamp: CameraTimestamp) {
        coroutineMutex.withLockLaunch(scope) {
            dispatchOnFrameComplete(frameNumber, frameTimestamp)
        }
    }

    /**
     * Invokes [listener.onImageAvailable(streamId)]. This method ensures that
     * [listener.onFrameStarted] is called before [listener.onImageAvailable].
     *
     * @param frameNumber The [CameraFrameNumber] associated with the frame.
     * @param frameTimestamp The [CameraTimestamp] associated with the frame.
     * @param streamId The [StreamId] that the image is available.
     */
    fun invokeOnImageAvailable(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
        streamId: StreamId,
    ) {
        coroutineMutex.withLockLaunch(scope) {
            dispatchOnImageAvailable(frameNumber, frameTimestamp, streamId)
        }
    }

    private fun dispatchOnStarted(frameNumber: CameraFrameNumber, frameTimestamp: CameraTimestamp) {
        if (!isStarted) {
            isStarted = true
            listener.onFrameStarted(frameNumber, frameTimestamp)
        }
    }

    private fun dispatchOnImagesAvailable(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
    ) {
        dispatchOnStarted(frameNumber, frameTimestamp)
        if (!isImagesInvoked) {
            isImagesInvoked = true
            listener.onImagesAvailable()
        }
    }

    private fun dispatchOnFrameInfoAvailable(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
    ) {
        dispatchOnStarted(frameNumber, frameTimestamp)
        if (!isFrameInfoInvoked) {
            isFrameInfoInvoked = true
            listener.onFrameInfoAvailable()
        }
    }

    private fun dispatchOnFrameComplete(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
    ) {
        dispatchOnImagesAvailable(frameNumber, frameTimestamp)
        dispatchOnFrameInfoAvailable(frameNumber, frameTimestamp)
        if (!isCompletedInvoked) {
            isCompletedInvoked = true
            listener.onFrameComplete()
        }
    }

    private fun dispatchOnImageAvailable(
        frameNumber: CameraFrameNumber,
        frameTimestamp: CameraTimestamp,
        streamId: StreamId,
    ) {
        dispatchOnStarted(frameNumber, frameTimestamp)
        listener.onImageAvailable(streamId)
    }
}
