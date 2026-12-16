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

package androidx.camera.camera2.pipe.core

import android.hardware.camera2.CaptureRequest
import android.view.Surface
import androidx.annotation.RestrictTo
import androidx.camera.camera2.pipe.CameraControls3A.Companion.REQUEST_3A_KEYS
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata

/** Shared validation and merging helpers for per-physical-camera request parameters. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object PhysicalParameters {
    /**
     * Returns the set of physical [CameraId]s that have at least one configured output in
     * [streamGraph] distinct from [logicalCameraId].
     */
    public fun getConfiguredPhysicalCameras(
        logicalCameraId: CameraId,
        streamGraph: StreamGraph,
    ): Set<CameraId> = buildSet {
        for (output in streamGraph.outputs) {
            if (output.camera != logicalCameraId) {
                add(output.camera)
            }
        }
    }

    /**
     * Validates graph-level physical parameter maps (`defaultPhysicalParameters`,
     * `graphPhysicalParameters`, and `requiredPhysicalParameters`).
     *
     * When [configuredPhysicalCameras] is non-null, every physical camera key must appear in it.
     */
    public fun validateGraphPhysicalParameters(
        logicalCameraId: CameraId,
        configuredPhysicalCameras: Set<CameraId>?,
        defaultPhysicalParameters: Map<CameraId, Map<*, Any?>>,
        graphPhysicalParameters: Map<CameraId, Map<Any, Any?>>,
        requiredPhysicalParameters: Map<CameraId, Map<*, Any?>>,
    ) {
        validateSingleGraphPhysicalParameterMap(
            name = "defaultPhysicalParameters",
            logicalCameraId = logicalCameraId,
            physicalParameters = defaultPhysicalParameters,
            configuredPhysicalCameras = configuredPhysicalCameras,
        )
        validateSingleGraphPhysicalParameterMap(
            name = "graphPhysicalParameters",
            logicalCameraId = logicalCameraId,
            physicalParameters = graphPhysicalParameters,
            configuredPhysicalCameras = configuredPhysicalCameras,
        )
        validateSingleGraphPhysicalParameterMap(
            name = "requiredPhysicalParameters",
            logicalCameraId = logicalCameraId,
            physicalParameters = requiredPhysicalParameters,
            configuredPhysicalCameras = configuredPhysicalCameras,
        )
    }

    private fun validateSingleGraphPhysicalParameterMap(
        name: String,
        logicalCameraId: CameraId,
        physicalParameters: Map<CameraId, Map<*, Any?>>,
        configuredPhysicalCameras: Set<CameraId>?,
    ) {
        for ((physicalCameraId, params) in physicalParameters) {
            require(physicalCameraId != logicalCameraId) {
                "$name cannot target logical camera $logicalCameraId. " +
                    "Use logical parameters instead."
            }
            if (configuredPhysicalCameras != null) {
                require(physicalCameraId in configuredPhysicalCameras) {
                    "$name contains unconfigured physical camera $physicalCameraId. " +
                        "Configured physical cameras: $configuredPhysicalCameras"
                }
            }
            validateParameterKeys("$name for camera $physicalCameraId", params)
        }
    }

    /**
     * Validates request-level physical parameters and merges the 4 physical parameter layers
     * (`defaultPhysicalParameters` < `graphPhysicalParameters` < `request.physicalParameters` <
     * `requiredPhysicalParameters`, with `REQUEST_3A_KEYS` protection on
     * `requiredPhysicalParameters`) for the physical cameras targeted by [request].
     *
     * When [streamGraph] is null, stream targeting checks are skipped and all graph-level physical
     * cameras are retained. When [streamToSurfaceMap] is non-null, only streams present in
     * [streamToSurfaceMap] contribute to targeted physical cameras.
     */
    public fun mergePhysicalParameters(
        logicalCameraId: CameraId,
        request: Request,
        configuredPhysicalCameras: Set<CameraId>?,
        streamGraph: StreamGraph?,
        streamToSurfaceMap: Map<StreamId, Surface>? = null,
        defaultPhysicalParameters: Map<CameraId, Map<*, Any?>>,
        graphPhysicalParameters: Map<CameraId, Map<Any, Any?>>,
        requiredPhysicalParameters: Map<CameraId, Map<*, Any?>>,
    ): Map<CameraId, Map<Any, Any?>> {
        if (
            defaultPhysicalParameters.isEmpty() &&
                graphPhysicalParameters.isEmpty() &&
                requiredPhysicalParameters.isEmpty() &&
                request.physicalParameters.isEmpty()
        ) {
            return emptyMap()
        }

        val targetedPhysicalCameras: Set<CameraId>? = streamGraph?.let { graph ->
            buildSet {
                for (streamId in request.streams) {
                    if (streamToSurfaceMap != null && !streamToSurfaceMap.containsKey(streamId)) {
                        continue
                    }
                    val stream = graph[streamId] ?: continue
                    for (output in stream.outputs) {
                        if (output.camera != logicalCameraId) {
                            add(output.camera)
                        }
                    }
                }
            }
        }

        for ((physicalCameraId, params) in request.physicalParameters) {
            require(physicalCameraId != logicalCameraId) {
                "Request.physicalParameters cannot target logical camera $logicalCameraId. " +
                    "Use Request.parameters instead."
            }
            if (configuredPhysicalCameras != null) {
                require(physicalCameraId in configuredPhysicalCameras) {
                    "Request.physicalParameters contains unconfigured physical camera " +
                        "$physicalCameraId. Configured physical cameras: " +
                        "$configuredPhysicalCameras"
                }
            }
            if (targetedPhysicalCameras != null) {
                require(physicalCameraId in targetedPhysicalCameras) {
                    "Request.physicalParameters targets physical camera $physicalCameraId " +
                        "which is not targeted by request streams ${request.streams}. " +
                        "Targeted physical cameras: $targetedPhysicalCameras"
                }
            }
            validateParameterKeys(
                "Request.physicalParameters for camera $physicalCameraId",
                params,
            )
        }

        val activePhysicalCameras = buildSet {
            addTargetedPhysicalCameras(defaultPhysicalParameters, targetedPhysicalCameras)
            addTargetedPhysicalCameras(graphPhysicalParameters, targetedPhysicalCameras)
            addTargetedPhysicalCameras(requiredPhysicalParameters, targetedPhysicalCameras)
            addAll(request.physicalParameters.keys)
        }

        if (activePhysicalCameras.isEmpty()) {
            return emptyMap()
        }

        return buildMap {
            for (physicalCameraId in activePhysicalCameras) {
                val defaultParams = defaultPhysicalParameters[physicalCameraId]
                val graphParams = graphPhysicalParameters[physicalCameraId]
                val requestParams = request.physicalParameters[physicalCameraId]
                val requiredParams = requiredPhysicalParameters[physicalCameraId]

                val merged = mutableMapOf<Any, Any?>()
                if (defaultParams != null) {
                    for ((k, v) in defaultParams) {
                        if (k != null) {
                            merged[k] = v
                        }
                    }
                }
                if (graphParams != null) {
                    for ((k, v) in graphParams) {
                        merged[k] = v
                    }
                }
                if (requestParams != null) {
                    for ((k, v) in requestParams) {
                        merged[k] = v
                    }
                }
                if (requiredParams != null) {
                    for ((k, v) in requiredParams) {
                        if (k != null) {
                            if (k is CaptureRequest.Key<*>) {
                                val isAlreadySet3AKey =
                                    REQUEST_3A_KEYS.contains(k) &&
                                        (defaultParams?.containsKey(k) == true ||
                                            graphParams?.containsKey(k) == true ||
                                            requestParams?.containsKey(k) == true)
                                if (!isAlreadySet3AKey) {
                                    merged[k] = v
                                }
                            } else if (k is Metadata.Key<*>) {
                                merged[k] = v
                            }
                        }
                    }
                }
                if (merged.isNotEmpty()) {
                    put(physicalCameraId, merged)
                }
            }
        }
    }

    private fun validateParameterKeys(context: String, params: Map<*, Any?>) {
        for (key in params.keys) {
            require(key is CaptureRequest.Key<*> || key is Metadata.Key<*>) {
                "$context contains unsupported key: $key " +
                    "(expected CaptureRequest.Key or Metadata.Key)"
            }
        }
    }

    private fun MutableSet<CameraId>.addTargetedPhysicalCameras(
        physicalParameters: Map<CameraId, Map<*, Any?>>,
        targetedPhysicalCameras: Set<CameraId>?,
    ) {
        for (physicalCameraId in physicalParameters.keys) {
            if (targetedPhysicalCameras == null || physicalCameraId in targetedPhysicalCameras) {
                add(physicalCameraId)
            }
        }
    }
}
