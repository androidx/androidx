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

import androidx.annotation.GuardedBy
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.media.Finalizer
import androidx.camera.common.CameraFrameNumber
import kotlinx.atomicfu.atomic

/**
 * The goal of this class is simple: Associate a start event with its associated output.
 *
 * In addition this class must:
 * 1. Track and cancel events due to skipped [onOutputStarted] events.
 * 2. Track and finalize resources due to skipped [onOutputResult] events.
 * 3. Track and cancel events that match [onOutputFailure] events.
 * 4. Track and handle out-of-order [onOutputStarted] events.
 * 5. Reset per-session tracking state and abort pending outputs during [reset].
 * 6. Finalize all resources and cancel all events during [close].
 *
 * This class makes several assumptions:
 * 1. [onOutputStarted] events *usually* arrive in order, relative to each other.
 * 2. [onOutputResult] events *usually* arrive in order, relative to each other.
 * 3. [onOutputStarted] events *usually* happen before a corresponding [onOutputResult] event
 * 4. [onOutputStarted] events may have a large number of events (1-50) before [onOutputResult]
 *    events start coming in.
 * 5. [onOutputStarted] and [onOutputResult] are 1:1 under normal circumstances.
 *
 * @param maximumCachedOutputs indicates how many available outputs this distributor will accept
 *   without matching [onOutputStarted] event before closing them with the [outputFinalizer].
 * @param outputFinalizer is responsible for closing outputs, if required.
 */
internal class OutputDistributor<T>(
    private val maximumCachedOutputs: Int = 3,
    private val outputFinalizer: Finalizer<T>,
    private val outputMatcher: OutputMatcher,
) : AutoCloseable {

    internal interface OutputListener<T> {
        /**
         * Invoked when an output is in a completed state, and will *always* be invoked exactly once
         * per [OutputDistributor.onOutputStarted] event.
         *
         * On failures (The output being unavailable, the [OutputDistributor] being closed before an
         * output has arrived, or an explicit output failure event).
         */
        fun onOutputComplete(
            cameraFrameNumber: CameraFrameNumber,
            cameraTimestamp: CameraTimestamp,
            cameraOutputSequence: Long,
            outputNumber: Long,
            outputResult: OutputResult<T>,
        )
    }

    private val lock = Any()

    @GuardedBy("lock") private var closed = false

    @GuardedBy("lock") private var cameraOutputSequenceNumbers = 1L

    @GuardedBy("lock") private var newestCameraOutputNumber = Long.MIN_VALUE

    @GuardedBy("lock") private var newestFrameNumber: CameraFrameNumber? = null

    @GuardedBy("lock") private var lastFailedFrameNumber = Long.MIN_VALUE

    @GuardedBy("lock") private var lastFailedCameraOutputNumber = Long.MIN_VALUE

    private val startedOutputs = mutableListOf<StartedOutput<T>>()
    private val availableOutputs = mutableMapOf<Long, OutputResult<T>>()

    /**
     * Indicates a camera2 output has started at a particular frameNumber and timestamp as well as
     * supplying the callback to listen for the output to become available. The [outputListener] can
     * be invoked synchronously if the output is already available.
     *
     * @param cameraFrameNumber The Camera2 CameraFrameNumber for this output
     * @param cameraTimestamp The Camera2 CameraTimestamp for this output
     * @param cameraOutputNumber untyped number that corresponds to the number provided by
     *   [onOutputResult]. For Images, this will likely be the timestamp of the image (Which may be
     *   the same as the CameraTimestamp, but may also be different if the timebase of the images is
     *   different), or the value of the frameNumber if this OutputDistributor is handling metadata.
     * @param outputListener will be invoked whenever the output is fully resolved, either because
     *   the output has been successfully matched, or because the output has failed, or because this
     *   OutputDistributor is now closed.
     */
    fun onOutputStarted(
        cameraFrameNumber: CameraFrameNumber,
        cameraTimestamp: CameraTimestamp,
        cameraOutputNumber: Long,
        outputListener: OutputListener<T>,
    ) {
        var missingOutputs: List<StartedOutput<T>>? = null
        var matchingOutput: OutputResult<T>? = null
        var invokeOutputListener = false
        var outputNumber: Long? = null
        var outputToFinalize: OutputResult<T>? = null
        val isClosed: Boolean

        val cameraOutputSequence: Long
        synchronized(lock) {
            // onOutputStarted should only be invoked once per frame per camera CTS requirements.
            // Check to see that there are no duplicate events. Note that on some platforms,
            // non-compliant camera HALs may return frames with identical frame numbers or
            // timestamps (output numbers):
            //
            // - When we receive frames with identical timestamps (output numbers), the frames are
            //   still accepted, and the outputs could still be completed (provided there were no
            //   errors during the capture).
            // - When we receive frames with identical frame numbers, that onOutputStarted event
            //   is ignored, and nothing will be done for it.
            //
            // Please see b/324320062 and b/324940238 for context.
            // TODO(b/327289130): Make sure we finalize all OutputResults if multiple are returned.
            startedOutputs
                .firstOrNull { it.cameraFrameNumber == cameraFrameNumber }
                ?.let {
                    Log.warn {
                        "onOutputStarted was invoked multiple times with a previously started output!" +
                            "onOutputStarted with $cameraFrameNumber, $cameraTimestamp, $cameraOutputNumber" +
                            ". Previously started output: $it. Ignoring."
                    }
                    return
                }

            isClosed = closed
            cameraOutputSequence = cameraOutputSequenceNumbers++
            if (
                closed ||
                    lastFailedFrameNumber == cameraFrameNumber.value ||
                    lastFailedCameraOutputNumber == cameraOutputNumber
            ) {
                val outputToFinalizeKey =
                    availableOutputs.keys.firstOrNull {
                        outputMatcher.fuzzyEqual(
                            cameraOutputNumber = cameraOutputNumber,
                            outputNumber = it,
                        )
                    }
                outputToFinalize = outputToFinalizeKey?.let {
                    availableOutputs.remove(outputToFinalizeKey)
                }
                outputNumber = outputToFinalizeKey
                invokeOutputListener = true
                return@synchronized
            }

            // Determine if the frameNumber is out of order relative to other onOutputStarted calls
            val isFrameNumberOutOfOrder =
                newestFrameNumber?.let { cameraFrameNumber.value < it.value } ?: false
            if (!isFrameNumberOutOfOrder) {
                newestFrameNumber = cameraFrameNumber
            }

            // Determine if the outputNumber is out of order relative to other onOutputStarted calls
            val isOutputNumberOutOfOrder = cameraOutputNumber < newestCameraOutputNumber
            if (!isOutputNumberOutOfOrder) {
                newestCameraOutputNumber = cameraOutputNumber
            }
            val isOutOfOrder = isFrameNumberOutOfOrder || isOutputNumberOutOfOrder

            // Check for matching outputs
            val matchingOutputKey =
                availableOutputs.keys.firstOrNull {
                    outputMatcher.fuzzyEqual(
                        cameraOutputNumber = cameraOutputNumber,
                        outputNumber = it,
                    )
                }
            if (matchingOutputKey != null) {
                // If we found a matching output, get and remove it from the list of
                // availableOutputs.
                matchingOutput = availableOutputs.remove(matchingOutputKey)
                outputNumber = matchingOutputKey
                invokeOutputListener = true
                missingOutputs =
                    removeOutputsOlderThan(isOutOfOrder, cameraOutputSequence, cameraOutputNumber)
                return@synchronized
            }

            // If there are no available outputs that match the outputNumber, add it to the list
            // of startedOutputs.
            startedOutputs.add(
                StartedOutput(
                    isOutOfOrder,
                    cameraFrameNumber,
                    cameraTimestamp,
                    cameraOutputSequence,
                    cameraOutputNumber,
                    outputListener,
                )
            )
        }

        // Handle missing outputs, finalizers, and listeners outside of the synchronized block.
        missingOutputs?.forEach { it.completeWithFailure(OutputStatus.ERROR_OUTPUT_MISSING) }
        outputToFinalize?.output?.let { outputFinalizer.finalize(it) }

        if (invokeOutputListener) {
            val outputResult =
                if (isClosed) {
                    OutputResult.failure(OutputStatus.ERROR_OUTPUT_ABORTED)
                } else {
                    matchingOutput ?: OutputResult.failure(OutputStatus.ERROR_OUTPUT_FAILED)
                }

            // TODO: Consider if outputMatcher should convert the cameraOutputNumber to output
            //   output number for the -1 case. For exact matches this would work all the time, but
            //   for inexact matches it could be off by some delta.
            val outputNumberForListener = outputNumber ?: -1
            outputListener.onOutputComplete(
                cameraFrameNumber = cameraFrameNumber,
                cameraTimestamp = cameraTimestamp,
                cameraOutputSequence = cameraOutputSequence,
                outputNumber = outputNumberForListener,
                outputResult,
            )
        }
    }

    /**
     * Indicates a camera2 output has arrived for a specific [outputNumber].
     *
     * This value is the primary key used to match `onOutputStart` events with `onOutputResult`
     * events. For images, these values will often refer to the nanosecond timestamp of the Image,
     * and for TotalCaptureResults, this value will often reference the associated
     * CameraFrameNumber.
     */
    fun onOutputResult(outputNumber: Long, outputResult: OutputResult<T>) {
        var outputToFinalize: OutputResult<T>? = null
        var outputsToCancel: List<StartedOutput<T>>? = null

        synchronized(lock) {
            if (
                closed ||
                    outputMatcher.fuzzyEqual(
                        cameraOutputNumber = lastFailedCameraOutputNumber,
                        outputNumber = outputNumber,
                    )
            ) {
                outputToFinalize = outputResult
                return@synchronized
            }

            val matchingOutput = startedOutputs.firstOrNull {
                outputMatcher.fuzzyEqual(
                    cameraOutputNumber = it.cameraOutputNumber,
                    outputNumber = outputNumber,
                )
            }

            // Complete the matching output, if possible, and remove it from the list of started
            // outputs.
            if (matchingOutput != null) {
                outputsToCancel = removeOutputsOlderThan(matchingOutput)

                matchingOutput.completeWith(outputNumber, outputResult)

                startedOutputs.remove(matchingOutput)
                return@synchronized
            }

            // If there is no started output, put this output into the queue of pending outputs.
            availableOutputs[outputNumber] = outputResult

            // If there are too many pending outputs, remove the oldest one.
            if (availableOutputs.size > maximumCachedOutputs) {
                val oldestOutput = availableOutputs.keys.first()
                outputToFinalize = availableOutputs.remove(oldestOutput)
                return@synchronized
            }
        }

        // Invoke finalizers and listeners outside of the synchronized block to avoid holding locks.
        outputToFinalize?.output?.let { outputFinalizer.finalize(it) }
        outputsToCancel?.forEach { it.completeWithFailure(OutputStatus.ERROR_OUTPUT_MISSING) }
    }

    /** Indicates an output will not arrive for a specific [CameraFrameNumber]. */
    fun onOutputFailure(frameNumber: CameraFrameNumber) {
        var outputWithFailure: StartedOutput<T>? = null

        synchronized(lock) {
            if (closed) {
                return
            }
            lastFailedFrameNumber = frameNumber.value
            startedOutputs
                .singleOrNull { it.cameraFrameNumber == frameNumber }
                ?.let {
                    lastFailedCameraOutputNumber = it.cameraOutputNumber
                    startedOutputs.remove(it)
                    outputWithFailure = it
                }
        }

        // Invoke listeners outside of the synchronized block to avoid holding locks.
        outputWithFailure?.completeWithFailure(OutputStatus.ERROR_OUTPUT_FAILED)
    }

    @GuardedBy("lock")
    private fun removeOutputsOlderThan(output: StartedOutput<T>): List<StartedOutput<T>> =
        removeOutputsOlderThan(
            output.isOutOfOrder,
            output.cameraOutputSequence,
            output.cameraOutputNumber,
        )

    private fun removeOutputsOlderThan(
        isOutOfOrder: Boolean,
        cameraOutputSequence: Long,
        cameraOutputNumber: Long,
    ): List<StartedOutput<T>> {
        // This filter is bi-modal: If [output] is outOfOrder, it will only remove *other* out of
        // order events that are older than the most recent event. Similarly, if it's normal and in
        // order, then this will ignore other outOfOrder events.
        val outputsToCancel = startedOutputs.filter {
            it.isOutOfOrder == isOutOfOrder &&
                it.cameraOutputSequence < cameraOutputSequence &&
                it.cameraOutputNumber < cameraOutputNumber
        }
        startedOutputs.removeAll(outputsToCancel)
        return outputsToCancel
    }

    /**
     * Resets per-session tracking state (frame and output watermarks, last failed frame/output
     * numbers, pending started outputs, and cached available outputs) for a new capture session
     * while keeping this distributor open.
     *
     * Any pending started outputs from the previous session are completed with
     * [OutputStatus.ERROR_OUTPUT_ABORTED], and any cached available outputs are finalized via
     * [outputFinalizer]. Calling [reset] after [close] is a no-op.
     */
    fun reset() {
        val outputsToFinalize: List<OutputResult<T>>
        val outputsToCancel: List<StartedOutput<T>>

        synchronized(lock) {
            if (closed) {
                return
            }

            newestCameraOutputNumber = Long.MIN_VALUE
            newestFrameNumber = null
            lastFailedFrameNumber = Long.MIN_VALUE
            lastFailedCameraOutputNumber = Long.MIN_VALUE

            outputsToFinalize = availableOutputs.values.toList()
            availableOutputs.clear()
            outputsToCancel = startedOutputs.toList()
            startedOutputs.clear()
        }

        for (pendingOutput in outputsToFinalize) {
            outputFinalizer.finalize(pendingOutput.output)
        }
        for (startedOutput in outputsToCancel) {
            startedOutput.completeWithFailure(OutputStatus.ERROR_OUTPUT_ABORTED)
        }
    }

    override fun close() {
        val outputsToFinalize: List<OutputResult<T>>
        val outputsToCancel: List<StartedOutput<T>>

        synchronized(lock) {
            if (closed) {
                return
            }
            closed = true

            outputsToFinalize = availableOutputs.values.toMutableList()
            availableOutputs.clear()
            outputsToCancel = startedOutputs.toMutableList()
            startedOutputs.clear()
        }

        for (pendingOutput in outputsToFinalize) {
            outputFinalizer.finalize(pendingOutput.output)
        }
        for (startedOutput in outputsToCancel) {
            startedOutput.completeWithFailure(OutputStatus.ERROR_OUTPUT_ABORTED)
        }
    }

    /**
     * Utility class that holds the parameters of an [onOutputStarted] event until the output
     * arrives.
     */
    private data class StartedOutput<T>(
        val isOutOfOrder: Boolean,
        val cameraFrameNumber: CameraFrameNumber,
        val cameraTimestamp: CameraTimestamp,
        val cameraOutputSequence: Long,
        val cameraOutputNumber: Long,
        private val outputListener: OutputListener<T>,
    ) {
        private val complete = atomic(false)

        fun completeWithFailure(failureReason: OutputStatus) =
            completeWith(-1L, OutputResult.failure(failureReason))

        fun completeWith(outputNumber: Long, outputResult: OutputResult<T>) {
            check(complete.compareAndSet(expect = false, update = true)) {
                "Output $cameraOutputSequence at $cameraFrameNumber for $outputNumber was " +
                    "completed multiple times!"
            }
            outputListener.onOutputComplete(
                cameraFrameNumber,
                cameraTimestamp,
                cameraOutputSequence,
                outputNumber,
                outputResult,
            )
        }
    }
}
