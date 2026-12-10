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

package androidx.camera.camera2.pipe.graph

import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.media.ImageReaderImageSource
import androidx.camera.camera2.pipe.media.ImageSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Aggregates capacity and memory information for streams across the entire StreamGraph. This can be
 * used to estimate how many frames can be requested for a given set of streams.
 */
internal class StreamGraphCapacity(
    private val memoryEstimator: MemoryEstimator,
    imageSourceMap: Map<StreamId, ImageSource>,
    cameraStreams: List<CameraStream>,
) {
    private val imageReaderSourceMap: Map<StreamId, ImageReaderImageSource> = buildMap {
        for ((streamId, imageSource) in imageSourceMap) {
            put(streamId, checkNotNull(imageSource.unwrapAs(ImageReaderImageSource::class.java)))
        }
    }

    private val outputBytesMap = mutableMapOf<OutputId, Long>()

    // Track the first output size for each stream. This is used as a fallback whenever the primary
    // output for a stream is not yet determined.
    private val defaultOutputBytesPerStream = mutableMapOf<StreamId, Long>()

    // Streams whose outputs have more than one distinct estimated byte size. Only these streams
    // can change their memory footprint when their primaryOutputIdFlow changes.
    private val variableSizeStreamIds = mutableSetOf<StreamId>()

    init {
        for (cameraStream in cameraStreams) {
            var firstBytes: Long? = null
            var hasDistinctSizes = false
            for (output in cameraStream.outputs) {
                val bytes =
                    StreamFormat.bytesPerImage(output.format, output.size.width, output.size.height)
                outputBytesMap[output.id] = bytes
                if (firstBytes == null) {
                    firstBytes = bytes
                } else if (bytes != firstBytes) {
                    hasDistinctSizes = true
                }
            }

            // Use the first output in the stream's list of outputs as the fallback.
            defaultOutputBytesPerStream[cameraStream.id] = checkNotNull(firstBytes)
            if (hasDistinctSizes) {
                variableSizeStreamIds.add(cameraStream.id)
            }
        }
    }

    fun estimateAvailableFramesFlow(streamIds: Set<StreamId>): Flow<Int> {
        require(streamIds.isNotEmpty()) { "StreamId set is empty." }

        // Filter out streams that do not have an ImageSource.
        val validStreamIds =
            streamIds.filter { imageReaderSourceMap.containsKey(it) }.toTypedArray()

        // If none of the requested streams have an ImageSource, they have infinite capacity because
        // they do not consume managed memory or ImageReader slots.
        if (validStreamIds.isEmpty()) {
            return flowOf(Int.MAX_VALUE)
        }

        val sources =
            Array(validStreamIds.size) { i ->
                checkNotNull(imageReaderSourceMap[validStreamIds[i]])
            }

        val trackMemory =
            memoryEstimator.maxCapacity != Long.MAX_VALUE &&
                validStreamIds.indices.any { i ->
                    sources[i].enforceMemoryLimits &&
                        (validStreamIds[i] in variableSizeStreamIds ||
                            checkNotNull(defaultOutputBytesPerStream[validStreamIds[i]]) > 0L)
                }

        val flows =
            buildList<Flow<*>> {
                for (source in sources) {
                    add(source.nonEvictableImages)
                }
                if (trackMemory) {
                    for (i in validStreamIds.indices) {
                        if (
                            sources[i].enforceMemoryLimits &&
                                validStreamIds[i] in variableSizeStreamIds
                        ) {
                            add(sources[i].primaryOutputIdFlow)
                        }
                    }
                    add(memoryEstimator.availableMemoryFlow)
                }
            }

        val capacityFlow =
            if (flows.size == 1) {
                flows[0].map { estimate(validStreamIds, sources) }
            } else {
                combine(flows) { values ->
                    val availableMemory =
                        if (trackMemory) values.last() as Long else memoryEstimator.availableMemory
                    estimate(validStreamIds, sources, availableMemory)
                }
            }
        return capacityFlow.distinctUntilChanged()
    }

    fun estimateAvailableFrames(streamIds: Set<StreamId>): Int {
        require(streamIds.isNotEmpty()) { "StreamId set is empty." }

        // Filter out streams that do not have an ImageSource. We treat the streams without an
        // ImageSource as external and having infinite capacity.
        val validStreamIds =
            streamIds.filter { imageReaderSourceMap.containsKey(it) }.toTypedArray()

        if (validStreamIds.isEmpty()) {
            return Int.MAX_VALUE
        }

        val imageSources =
            Array(validStreamIds.size) { i ->
                checkNotNull(imageReaderSourceMap[validStreamIds[i]])
            }

        return estimate(validStreamIds, imageSources)
    }

    private fun estimate(
        streamIds: Array<StreamId>,
        imageSources: Array<ImageReaderImageSource>,
        availableMemory: Long = memoryEstimator.availableMemory,
    ): Int {
        var minAvailableAtSource = Int.MAX_VALUE
        for (i in imageSources.indices) {
            val source = imageSources[i]
            val availableAtSource =
                (source.maxImages - source.nonEvictableImages.value).coerceIn(0, source.maxImages)
            minAvailableAtSource = minOf(minAvailableAtSource, availableAtSource)
        }

        if (memoryEstimator.maxCapacity == Long.MAX_VALUE) {
            return minAvailableAtSource
        }

        var totalBytesRequired = 0L
        for (i in streamIds.indices) {
            if (!imageSources[i].enforceMemoryLimits) {
                continue
            }
            val outputId = imageSources[i].primaryOutputIdFlow.value
            totalBytesRequired +=
                if (outputId == null) {
                    // If primary output is null, e.g. if camera has not started producing image(s)
                    // from the given stream, we use the size of the outputId that is first in the
                    // list of outputs for a given camera stream as fallback.
                    checkNotNull(defaultOutputBytesPerStream[streamIds[i]])
                } else {
                    checkNotNull(outputBytesMap[outputId])
                }
        }

        if (totalBytesRequired <= 0L) {
            return minAvailableAtSource
        }

        val availableMemorySlots =
            (availableMemory / totalBytesRequired).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        return minOf(minAvailableAtSource, availableMemorySlots)
    }
}
