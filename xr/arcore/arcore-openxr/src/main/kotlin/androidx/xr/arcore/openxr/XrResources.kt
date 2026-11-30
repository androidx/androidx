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
@file:Suppress("BanConcurrentHashMap")

package androidx.xr.arcore.openxr

import androidx.xr.arcore.runtime.SpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationQuadAlignment
import androidx.xr.arcore.runtime.Trackable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Object that holds resources that are used in the XR session. */
internal class XrResources(timeSource: OpenXrTimeSource) {
    /** Map of native trackable pointer to [androidx.xr.arcore.runtime.Trackable]. */
    private val _trackablesMap = ConcurrentHashMap<Long, Trackable>()
    val trackablesMap: Map<Long, Trackable> = _trackablesMap

    /** Configuration and handle for a spatial annotation. */
    internal data class SpatialAnnotationConfig(
        val handle: Long,
        val alignment: SpatialAnnotationQuadAlignment? = null,
    )

    /** Map of spatial annotation id to its native tracking configuration. */
    private val _annotationConfigs =
        ConcurrentHashMap<SpatialAnnotationId, SpatialAnnotationConfig>()
    val annotationConfigs: Map<SpatialAnnotationId, SpatialAnnotationConfig> = _annotationConfigs

    /** List of [Updatable]s that are updated every frame. */
    private val _updatables = CopyOnWriteArrayList<Updatable>()
    val updatables: List<Updatable> = _updatables

    /** The data of eyes */
    val leftEye: OpenXrEye
    val rightEye: OpenXrEye

    /** The data of hands */
    val leftHand: OpenXrHand
    val rightHand: OpenXrHand

    /** The Device tracking data */
    val arDevice: OpenXrDevice

    /** The view camera data */
    val leftRenderViewpoint: OpenXrRenderViewpoint
    val rightRenderViewpoint: OpenXrRenderViewpoint

    /** The data of face */
    val userFace: OpenXrFace

    /** The data of Geospatial */
    val geospatial: OpenXrGeospatial = OpenXrGeospatial(this, timeSource)

    val leftDepth: OpenXrDepth
    val rightDepth: OpenXrDepth

    init {
        this.leftEye = OpenXrEye()
        this.rightEye = OpenXrEye()
        this.leftHand = OpenXrHand(isLeftHand = true)
        this.rightHand = OpenXrHand(isLeftHand = false)
        this.arDevice = OpenXrDevice()
        this.leftRenderViewpoint = OpenXrRenderViewpoint()
        this.rightRenderViewpoint = OpenXrRenderViewpoint()
        this.leftDepth = OpenXrDepth(/* viewIndex= */ 0)
        this.rightDepth = OpenXrDepth(/* viewIndex= */ 1)
        this.userFace = OpenXrFace()
    }

    internal fun addTrackable(trackableId: Long, trackable: Trackable) {
        _trackablesMap[trackableId] = trackable
    }

    internal fun removeTrackable(trackableId: Long): Trackable? = _trackablesMap.remove(trackableId)

    internal fun addUpdatable(updatable: Updatable) {
        _updatables.add(updatable)
    }

    internal fun removeUpdatable(updatable: Updatable) {
        _updatables.remove(updatable)
    }

    /**
     * Registers [handle] as the native tracking handle for [id].
     *
     * @return the handle previously registered for [id], or null if there was none. The caller is
     *   responsible for stopping the returned handle natively so it is not leaked.
     */
    internal fun addAnnotationHandle(
        id: SpatialAnnotationId,
        handle: Long,
        alignment: SpatialAnnotationQuadAlignment? = null,
    ): Long? = _annotationConfigs.put(id, SpatialAnnotationConfig(handle, alignment))?.handle

    internal fun removeAnnotationHandle(id: SpatialAnnotationId): Long? {
        return _annotationConfigs.remove(id)?.handle
    }

    /**
     * Removes the annotation config for [id] only if its currently registered handle equals
     * [handle], avoiding clobbering a newer handle after re-tracking.
     *
     * @return true if the config was removed; the caller is then responsible for stopping [handle]
     *   natively.
     */
    internal fun removeAnnotationHandleIfMatches(id: SpatialAnnotationId, handle: Long): Boolean {
        val current = _annotationConfigs[id] ?: return false
        if (current.handle != handle) return false
        return _annotationConfigs.remove(id, current)
    }

    internal fun clear() {
        _annotationConfigs.clear()
        _trackablesMap.clear()
        _updatables.clear()
        arDevice.resetTrackingState()
    }
}
