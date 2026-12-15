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

import android.hardware.camera2.CaptureRequest
import androidx.annotation.GuardedBy
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.FrameBuffer
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.FrameReference
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.TagBundle
import androidx.camera.camera2.pipe.config.FrameGraphCoroutineScope
import androidx.camera.camera2.pipe.config.FrameGraphScope
import androidx.camera.camera2.pipe.filterToCaptureRequestParameters
import androidx.camera.camera2.pipe.filterToMetadataParameters
import androidx.camera.camera2.pipe.internal.FrameDistributor
import androidx.camera.camera2.pipe.internal.FrameGraphResourceTrimmer
import androidx.camera.camera2.pipe.isTagKey
import androidx.camera.camera2.pipe.toTagBundle
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import java.util.Objects.deepEquals
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

@FrameGraphScope
internal class FrameGraphBuffers
@Inject
internal constructor(
    private val cameraGraph: CameraGraph,
    @FrameGraphCoroutineScope private val frameGraphCoroutineScope: CoroutineScope,
    private val frameGraphResourceTrimmer: FrameGraphResourceTrimmer,
    frameGraphConfig: FrameGraph.Config,
) : FrameDistributor.FrameStartedListener {
    private val logicalCameraId: CameraId = frameGraphConfig.cameraGraphConfig.camera
    // Note: This only collects physical cameras that have configured physical outputs on the
    // CameraGraph. If setting physical keys without configured physical outputs is ever allowed,
    // this check would reject that case and would instead need to look up physical cameras from
    // the logical camera's CameraMetadata.
    private val configuredPhysicalCameras: Set<CameraId> = buildSet {
        for (stream in frameGraphConfig.cameraGraphConfig.streams) {
            for (output in stream.outputs) {
                val outputCamera = output.camera
                if (outputCamera != null && outputCamera != logicalCameraId) {
                    add(outputCamera)
                }
            }
        }
    }

    private val lock = Any()
    @GuardedBy("lock") private val buffers = mutableListOf<FrameBufferImpl>()
    @GuardedBy("lock") private var streams = mutableSetOf<StreamId>()
    @GuardedBy("lock") private var parameters = mutableMapOf<Any, Any?>()
    @GuardedBy("lock") private var physicalParameters = mutableMapOf<CameraId, Map<Any, Any?>>()
    @GuardedBy("lock") private var dirty = false

    internal fun attach(
        streams: Set<StreamId>,
        parameters: Map<Any, Any?>,
        physicalParameters: Map<CameraId, Map<Any, Any?>> = emptyMap(),
        capacity: Int,
    ): FrameBuffer {
        for ((key, value) in parameters) {
            require(!key.isTagKey() || value is TagBundle<*>) {
                "Tag parameter $key needs a TagBundle value (use tagsOf), but was $value."
            }
        }
        val normalizedPhysicalParameters =
            validateAndNormalizePhysicalParameters(physicalParameters)
        val frameBuffer =
            FrameBufferImpl(this, streams, parameters, normalizedPhysicalParameters, capacity)
        val shouldFlush =
            synchronized(lock) {
                val modified = updateStreamsAndParameters(candidateBuffer = frameBuffer)
                buffers.add(frameBuffer)
                shouldApplyUpdate(modified)
            }
        if (shouldFlush) {
            invalidate()
        }
        frameGraphResourceTrimmer.onFrameBufferAttached(frameBuffer)

        return frameBuffer
    }

    private fun validateAndNormalizePhysicalParameters(
        physicalParameters: Map<CameraId, Map<Any, Any?>>
    ): Map<CameraId, Map<Any, Any?>> {
        if (physicalParameters.isEmpty()) {
            return emptyMap()
        }
        return buildMap {
            for ((cameraId, cameraParams) in physicalParameters) {
                require(cameraId != logicalCameraId) {
                    "Cannot specify physical parameters for logical camera $logicalCameraId. " +
                        "Use parameters instead."
                }
                require(cameraId in configuredPhysicalCameras) {
                    "Physical camera $cameraId is not configured in this CameraGraph. " +
                        "Configured physical cameras: $configuredPhysicalCameras"
                }
                for (key in cameraParams.keys) {
                    require(key is CaptureRequest.Key<*> || key is Metadata.Key<*>) {
                        "Physical parameters for camera $cameraId contains unsupported key: $key " +
                            "(expected CaptureRequest.Key or Metadata.Key)"
                    }
                }
                if (cameraParams.isNotEmpty()) {
                    put(cameraId, cameraParams.toMap())
                }
            }
        }
    }

    internal fun detach(frameBuffer: FrameBufferImpl) {
        val shouldFlush =
            synchronized(lock) {
                buffers.remove(frameBuffer)
                shouldApplyUpdate(updateStreamsAndParameters())
            }
        if (shouldFlush) {
            invalidate()
        }
        frameGraphResourceTrimmer.onFrameBufferDetached(frameBuffer)
    }

    @GuardedBy("lock")
    private fun updateStreamsAndParameters(candidateBuffer: FrameBufferImpl? = null): Boolean {
        val newStreams = mutableSetOf<StreamId>()
        val newParameters = mutableMapOf<Any, Any?>()
        val newPhysicalParameters = mutableMapOf<CameraId, MutableMap<Any, Any?>>()

        fun mergeBuffer(buffer: FrameBufferImpl) {
            newStreams.addAll(buffer.streams)

            for ((key, value) in buffer.parameters) {
                check(key is CaptureRequest.Key<*> || key is Metadata.Key<*>) {
                    "Invalid type for $key"
                }

                val existingValue = newParameters[key]
                if (key.isTagKey() && existingValue is TagBundle<*> && value is TagBundle<*>) {
                    // Tag bundles from different buffers are merged, so the repeating request
                    // carries every tag that at least one attached buffer has.
                    newParameters[key] = (existingValue + value).toTagBundle()
                    continue
                }

                // If the key is present the values shouldn't conflict.
                check(!newParameters.containsKey(key) || deepEquals(existingValue, value)) {
                    "Conflicting parameter values: $key has different values ($existingValue and $value)."
                }

                newParameters[key] = value
            }

            for ((cameraId, cameraParams) in buffer.physicalParameters) {
                val mergedCameraParams = newPhysicalParameters.getOrPut(cameraId) { mutableMapOf() }
                for ((key, value) in cameraParams) {
                    val existingValue = mergedCameraParams[key]
                    check(
                        !mergedCameraParams.containsKey(key) || deepEquals(existingValue, value)
                    ) {
                        "Conflicting physical parameter values for camera $cameraId: " +
                            "$key has different values ($existingValue and $value)."
                    }
                    mergedCameraParams[key] = value
                }
            }
        }

        for (buffer in buffers) {
            mergeBuffer(buffer)
        }
        if (candidateBuffer != null) {
            mergeBuffer(candidateBuffer)
        }

        val normalizedPhysical =
            newPhysicalParameters.mapValuesTo(mutableMapOf()) { (_, params) -> params.toMap() }
        val modified: Boolean =
            newStreams != streams ||
                newParameters != parameters ||
                normalizedPhysical != physicalParameters
        streams = newStreams
        parameters = newParameters
        physicalParameters = normalizedPhysical
        return modified
    }

    @GuardedBy("lock")
    private fun shouldApplyUpdate(modified: Boolean): Boolean {
        if (!modified) return false
        if (!dirty) {
            dirty = true
            return true
        }
        return false
    }

    fun flush(session: CameraGraph.Session) {
        synchronized(lock) { flushLocked(session) }
    }

    internal fun flushIfDirty(session: CameraGraph.Session) {
        synchronized(lock) {
            if (dirty) {
                flushLocked(session)
            }
        }
    }

    @GuardedBy("lock")
    private fun flushLocked(session: CameraGraph.Session) {
        dirty = false
        if (buffers.isEmpty()) {
            session.stopRepeating()
            frameGraphResourceTrimmer.onRepeatingRequestUpdated(null)
            return
        }
        val request =
            Request(
                streams = streams.toList(),
                parameters = parameters.filterToCaptureRequestParameters(),
                extras = parameters.filterToMetadataParameters(),
                physicalParameters =
                    filterPhysicalParametersForStreams(streams, physicalParameters),
            )
        session.startRepeating(request)
        frameGraphResourceTrimmer.onRepeatingRequestUpdated(request)
    }

    private fun filterPhysicalParametersForStreams(
        activeStreams: Set<StreamId>,
        allPhysicalParameters: Map<CameraId, Map<Any, Any?>>,
    ): Map<CameraId, Map<Any, Any?>> {
        if (allPhysicalParameters.isEmpty()) {
            return emptyMap()
        }
        val targetedPhysicalCameras = buildSet {
            for (streamId in activeStreams) {
                val stream = cameraGraph.streams[streamId] ?: continue
                for (output in stream.outputs) {
                    if (output.camera != logicalCameraId) {
                        add(output.camera)
                    }
                }
            }
        }
        if (targetedPhysicalCameras.isEmpty()) {
            return emptyMap()
        }
        return buildMap {
            for ((cameraId, cameraParams) in allPhysicalParameters) {
                if (cameraId in targetedPhysicalCameras && cameraParams.isNotEmpty()) {
                    put(cameraId, cameraParams.toMap())
                }
            }
        }
    }

    fun trimAll(streamId: StreamId) {
        val buffersToTrim = synchronized(lock) { buffers.filter { it.streams.contains(streamId) } }
        for (buffer in buffersToTrim) {
            buffer.trimAll()
        }
    }

    fun invalidate() {
        cameraGraph.useSessionIn(frameGraphCoroutineScope) { session -> flushIfDirty(session) }
    }

    override fun onFrameStarted(frameReference: FrameReference) {
        synchronized(lock) {
            for (buffer in buffers) {
                buffer.onFrameStarted(frameReference)
            }
        }
    }
}
