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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.FrameId
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.RequestMetadata
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.internal.FrameState.State.COMPLETE
import androidx.camera.camera2.pipe.internal.FrameState.State.FRAME_INFO_COMPLETE
import androidx.camera.camera2.pipe.internal.FrameState.State.STARTED
import androidx.camera.camera2.pipe.internal.FrameState.State.STREAM_RESULTS_COMPLETE
import androidx.camera.camera2.pipe.internal.OutputResult.Companion.completeWithFailure
import androidx.camera.camera2.pipe.internal.OutputResult.Companion.completeWithOutput
import androidx.camera.camera2.pipe.internal.OutputResult.Companion.outputOrNull
import androidx.camera.camera2.pipe.internal.OutputResult.Companion.outputStatus
import androidx.camera.camera2.pipe.media.OutputImage
import androidx.camera.camera2.pipe.media.SharedOutputImage
import androidx.camera.camera2.pipe.media.TrackedOutputImage
import androidx.camera.common.CameraFrameNumber
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.atomicfu.AtomicInt
import kotlinx.atomicfu.atomic
import kotlinx.atomicfu.updateAndGet
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred

/**
 * This class represents a successfully started frame from the camera, and placeholders for the
 * images and metadata ([FrameInfo]) that we expect the camera to produce.
 */
internal class FrameState(
    val requestMetadata: RequestMetadata,
    val frameNumber: CameraFrameNumber,
    val frameTimestamp: CameraTimestamp,
    imageStreams: Set<CameraStream>,
    val concurrentImageStreams: Set<StreamId>?,
    private val listenerScope: CoroutineScope,
) {
    val frameId = nextFrameId()
    val frameInfoOutput: FrameInfoOutput = FrameInfoOutput()
    val exposureImageOutputs: List<ImageOutput>
    val readoutImageOutputs: List<ImageOutput>
    val imageOutputs: List<ImageOutput>
    val expectsReadoutTimestamp: Boolean
        get() = readoutImageOutputs.isNotEmpty()

    init {
        val exposureList = mutableListOf<ImageOutput>()
        val readoutList = mutableListOf<ImageOutput>()
        val allList = mutableListOf<ImageOutput>()
        for (streamId in requestMetadata.streams.keys) {
            // Only create StreamResult's for streams that this OutputFrameDistributor supports.
            val imageStream = imageStreams.find { it.id == streamId }
            if (imageStream != null) {
                val outputs = imageStream.outputs
                val remainingOutputResults = atomic(outputs.size)
                for (i in outputs.indices) {
                    val useReadoutTimestamp = outputs[i].useReadoutTimestamp
                    val imageOutput =
                        ImageOutput(
                            streamId,
                            outputs[i].id,
                            useReadoutTimestamp,
                            remainingOutputResults,
                        )
                    if (useReadoutTimestamp) {
                        readoutList.add(imageOutput)
                    } else {
                        exposureList.add(imageOutput)
                    }
                    allList.add(imageOutput)
                }
            }
        }
        exposureImageOutputs = exposureList
        readoutImageOutputs = readoutList
        imageOutputs = allList
    }

    /**
     * State always begins in the [STARTED] state, and ends in the [COMPLETE] state. There are three
     * paths to get there, and is used to control when certain methods on the listener are invoked.
     *
     * [STARTED] -> [COMPLETE] [STARTED] -> [FRAME_INFO_COMPLETE] -> [COMPLETE] [STARTED] ->
     * [STREAM_RESULTS_COMPLETE] -> [COMPLETE]
     */
    private enum class State {
        STARTED,
        FRAME_INFO_COMPLETE,
        STREAM_RESULTS_COMPLETE,
        COMPLETE,
    }

    private enum class FrameInfoListenerHoldState {
        /** No listener has acquired a hold on [frameInfoOutput] yet. */
        NONE,
        /** At least one listener holds a reference on [frameInfoOutput] until completion. */
        HELD,
        /** [FrameInfo] has completed and any listener hold has been released. */
        RELEASED,
    }

    // The state is initialized as STARTED, and we are expected to receive all stream results and
    // the frame info to mark the frame as completed. However, if we are not expecting any stream
    // outputs then arrival of frame info is sufficient for frame completion.
    private val state = atomic(if (imageOutputs.isEmpty()) STREAM_RESULTS_COMPLETE else STARTED)
    private val remainingStreamCount = atomic(imageOutputs.map { it.streamId }.distinct().size)
    private val frameInfoListenerHoldState = atomic(FrameInfoListenerHoldState.NONE)

    // A list of ListenerState, one for each listener.
    private val listenerStates = CopyOnWriteArrayList<ListenerState>()

    fun addListener(listener: Frame.Listener) {
        // Keep FrameInfoOutput alive until FrameInfo completes so closing all Frame references
        // early does not cancel FrameInfo delivery.
        acquireListenerFrameInfoHold()

        val listenerState = ListenerState(listener, frameNumber, frameTimestamp, listenerScope)
        listenerStates.add(listenerState)

        val currentFrameState = state.value

        // Listeners can be added during any Frame state. We want to trigger the callbacks that were
        // already triggered before the listener is added.
        when (currentFrameState) {
            STARTED -> listenerState.invokeOnStarted()
            FRAME_INFO_COMPLETE -> listenerState.invokeOnFrameInfoAvailable()
            STREAM_RESULTS_COMPLETE -> listenerState.invokeOnImagesAvailable()
            COMPLETE -> listenerState.invokeOnFrameComplete()
        }
    }

    fun onFrameInfoComplete() {
        val state = state.updateAndGet { current ->
            when (current) {
                STARTED -> FRAME_INFO_COMPLETE
                STREAM_RESULTS_COMPLETE -> COMPLETE
                else ->
                    throw IllegalStateException(
                        "Unexpected frame state for $this! State is $current "
                    )
            }
        }

        releaseListenerFrameInfoHold()

        for (listenerState in listenerStates) {
            listenerState.invokeOnFrameInfoAvailable()
        }

        if (state == COMPLETE) {
            invokeOnFrameComplete()
        }
    }

    private fun acquireListenerFrameInfoHold() {
        if (frameInfoListenerHoldState.value != FrameInfoListenerHoldState.NONE) return

        // Acquire the reference before publishing HELD so a concurrent release cannot decrement
        // before this increment takes effect.
        if (!frameInfoOutput.increment()) return

        if (
            !frameInfoListenerHoldState.compareAndSet(
                expect = FrameInfoListenerHoldState.NONE,
                update = FrameInfoListenerHoldState.HELD,
            )
        ) {
            frameInfoOutput.decrement()
        }
    }

    private fun releaseListenerFrameInfoHold() {
        if (
            frameInfoListenerHoldState.getAndSet(FrameInfoListenerHoldState.RELEASED) ==
                FrameInfoListenerHoldState.HELD
        ) {
            frameInfoOutput.decrement()
        }
    }

    fun onStreamResultComplete(streamId: StreamId) {
        val hasStreamsRemaining = remainingStreamCount.decrementAndGet() != 0
        if (hasStreamsRemaining) return

        val state = state.updateAndGet { current ->
            when (current) {
                STARTED -> STREAM_RESULTS_COMPLETE
                FRAME_INFO_COMPLETE -> COMPLETE
                else ->
                    throw IllegalStateException(
                        "Unexpected frame state for $this! State is $current "
                    )
            }
        }

        for (listenerState in listenerStates) {
            listenerState.invokeOnImagesAvailable()
        }

        if (state == COMPLETE) {
            invokeOnFrameComplete()
        }
    }

    private fun invokeOnFrameComplete() {
        for (listenerState in listenerStates) {
            listenerState.invokeOnFrameComplete()
        }
    }

    override fun toString(): String = "Frame-$frameId(${frameNumber.value}@${frameTimestamp.value})"

    /**
     * [FrameOutput] handles the logic and reference counting that is required to safely handle a
     * shared `CompletableDeferred` instance that may contain an expensive closable resource.
     */
    internal abstract class FrameOutput<T : Any> {
        private val count = atomic(1)

        /**
         * To avoid holding onto multiple status objects, this Deferred will hold *either* an object
         * of type T OR the [OutputStatus] that was passed down when this output was completed.
         */
        protected val internalResult = CompletableDeferred<OutputResult<T>>()
        val result: Deferred<OutputResult<T>>
            get() = internalResult

        fun increment(): Boolean {
            val current = count.updateAndGet { current ->
                if (current <= 0) {
                    0
                } else {
                    current + 1
                }
            }
            return current != 0
        }

        fun decrement() {
            if (count.decrementAndGet() == 0) {
                // UNAVAILABLE is used to indicate outputs that have been closed or released during
                // normal operation.
                internalResult.completeWithFailure(OutputStatus.UNAVAILABLE)
                release()
            }
        }

        val status: OutputStatus
            get() {
                // A result of `isCancelled` indicates the frame was closed before the Output
                // arrived.
                if (count.value == 0) {
                    return OutputStatus.UNAVAILABLE
                }
                return internalResult.outputStatus()
            }

        abstract fun outputOrNull(): T?

        abstract suspend fun await(): T?

        protected abstract fun release()
    }

    inner class FrameInfoOutput :
        FrameOutput<FrameInfo>(), OutputDistributor.OutputListener<FrameInfo> {

        override fun onOutputComplete(
            cameraFrameNumber: CameraFrameNumber,
            cameraTimestamp: CameraTimestamp,
            cameraOutputSequence: Long,
            outputNumber: Long,
            outputResult: OutputResult<FrameInfo>,
        ) {
            internalResult.complete(outputResult)
            onFrameInfoComplete()
        }

        override suspend fun await(): FrameInfo? = result.await().output

        override fun outputOrNull() = result.outputOrNull()

        override fun release() {
            // NoOp
        }
    }

    inner class ImageOutput(
        val streamId: StreamId,
        val outputId: OutputId,
        val useReadoutTimestamp: Boolean,
        private val remainingOutputResults: AtomicInt, // Number of remaining outputs in this stream
    ) : FrameOutput<SharedOutputImage>(), OutputDistributor.OutputListener<OutputImage> {
        // This tracks the external use calls registered before the arrival of the image.
        private val pendingExternalUseCount = atomic(0)
        private val trackedImage = atomic<TrackedOutputImage?>(null)

        /** True when this output's image has arrived and is not held for external use. */
        val isImageEvictable: Boolean
            get() = trackedImage.value?.isEvictable == true

        fun incrementExternalUseCount() {
            val count =
                pendingExternalUseCount.updateAndGet() { count ->
                    if (count != Int.MIN_VALUE) count + 1 else Int.MIN_VALUE
                }

            if (count == Int.MIN_VALUE) {
                trackedImage.value?.incrementExternalUse()
            }
        }

        fun decrementExternalUseCount() {
            val count =
                pendingExternalUseCount.updateAndGet() { count ->
                    if (count != Int.MIN_VALUE) count - 1 else Int.MIN_VALUE
                }

            if (count == Int.MIN_VALUE) {
                trackedImage.value?.decrementExternalUse()
            }
        }

        fun acquireOrNullForExternalUse(): SharedOutputImage? {
            val sharedImage = internalResult.outputOrNull() ?: return null
            return sharedImage.acquireOrNullForExternalUse()
        }

        suspend fun awaitForExternalUse(): SharedOutputImage? {
            val sharedImage = internalResult.await().output ?: return null
            return sharedImage.acquireOrNullForExternalUse()
        }

        override fun onOutputComplete(
            cameraFrameNumber: CameraFrameNumber,
            cameraTimestamp: CameraTimestamp,
            cameraOutputSequence: Long,
            outputNumber: Long,
            outputResult: OutputResult<OutputImage>,
        ) {
            val output = outputResult.output
            if (output != null) {
                val sharedImage = SharedOutputImage.from(output)
                if (internalResult.completeWithOutput(sharedImage)) {
                    sharedImage.unwrapAs(TrackedOutputImage::class.java)?.let { trackedOutputImage
                        ->
                        trackedImage.value = trackedOutputImage
                        // First update the trackedImage so that any call to increment/decrement
                        // external usage at this exact moment is picked up.
                        // Note - Int.MIN_VALUE indicates that we are setting the pending count to
                        // zero after adding the current pendingExternalUseCount. After the actual
                        // image has been received, the call to update external use count can be
                        // made directly on it.
                        val pending = pendingExternalUseCount.getAndSet(Int.MIN_VALUE)
                        if (pending != Int.MIN_VALUE) {
                            trackedOutputImage.addExternalUse(pending)
                        }
                    }
                } else {
                    sharedImage.close()
                }
            } else {
                internalResult.completeWithFailure(outputResult.status)
            }

            if (remainingOutputResults.decrementAndGet() == 0) {
                for (listenerState in listenerStates) {
                    listenerState.invokeOnImageAvailable(streamId)
                }

                onStreamResultComplete(streamId)
            }
        }

        override fun outputOrNull(): SharedOutputImage? = result.outputOrNull()?.acquireOrNull()

        override suspend fun await(): SharedOutputImage? = result.await().output?.acquireOrNull()

        override fun release() {
            internalResult.outputOrNull()?.close()
        }
    }

    companion object {
        private val frameIds = atomic(0L)

        private fun nextFrameId(): FrameId = FrameId(frameIds.incrementAndGet())
    }
}

internal fun SharedOutputImage.acquireOrNullForExternalUse(): SharedOutputImage? {
    // We try to unwrap it as TrackedOutputImage, if it fails for any reason, fallback to simply
    // calling acquireOrNull and exit.
    val trackedOutputImage =
        this.unwrapAs(TrackedOutputImage::class.java) ?: return this.acquireOrNull()

    // Increment the external use count in anticipation of a new fork that is meant to be used
    // externally.
    trackedOutputImage.incrementExternalUse()

    // Pass in a lambda to decrement the external use count when the forked image closes.
    val acquiredImage = this.acquireOrNull(onClose = { trackedOutputImage.decrementExternalUse() })

    // Decrement the external use count if we were unable to fork the image.
    if (acquiredImage == null) {
        trackedOutputImage.decrementExternalUse()
    }

    return acquiredImage
}
