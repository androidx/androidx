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

package androidx.xr.arcore.testing.internal

import android.os.Binder
import android.os.IBinder
import androidx.xr.arcore.runtime.Anchor
import androidx.xr.arcore.runtime.AnchorInvalidUuidException
import androidx.xr.arcore.runtime.ConversationState
import androidx.xr.arcore.runtime.HitResult
import androidx.xr.arcore.runtime.PerceptionManager
import androidx.xr.arcore.runtime.SpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationImageFormat
import androidx.xr.arcore.runtime.SpatialAnnotationQuadAlignment
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingResult
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingSuccess
import androidx.xr.arcore.runtime.Trackable
import androidx.xr.arcore.runtime.TrackingState
import androidx.xr.runtime.Config
import androidx.xr.runtime.DeviceTrackingMode
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.EyeTrackingMode
import androidx.xr.runtime.FaceTrackingMode
import androidx.xr.runtime.GeospatialMode
import androidx.xr.runtime.HandTrackingMode
import androidx.xr.runtime.PlaneTrackingMode
import androidx.xr.runtime.QrCodeTrackingMode
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Ray
import androidx.xr.runtime.math.Vector3
import java.nio.ByteBuffer
import java.util.UUID

internal class FakePerceptionManager() : PerceptionManager, AnchorHolder {
    private val nativeAnchorToken: IBinder = Binder()
    private val fakeArDevice = FakeRuntimeArDevice()
    private val fakeLeftEye = FakeRuntimeEye()
    private val fakeRightEye = FakeRuntimeEye()
    private val fakeLeftHand = FakeRuntimeHand()
    private val fakeRightHand = FakeRuntimeHand()
    private val fakeLeftRenderViewpoint = FakeRuntimeRenderViewpoint()
    private val fakeRightRenderViewpoint = FakeRuntimeRenderViewpoint()
    private val fakeMonoRenderViewpoint = FakeRuntimeRenderViewpoint()
    private val fakeUserFace = FakeRuntimeFace()
    private val fakeGeospatial = FakeRuntimeGeospatial()
    private val fakeConversationSceneSignal = ConversationState(0f, 0)
    private val fakeLeftDepth = FakeRuntimeDepth()
    private val fakeRightDepth = FakeRuntimeDepth()
    private val fakeMonoDepth = FakeRuntimeDepth()

    override val trackables: MutableList<Trackable> = mutableListOf()

    override val leftEye: androidx.xr.arcore.runtime.Eye
        get() = fakeLeftEye

    override val rightEye: androidx.xr.arcore.runtime.Eye
        get() = fakeRightEye

    override val leftHand: androidx.xr.arcore.runtime.Hand
        get() = fakeLeftHand

    override val rightHand: androidx.xr.arcore.runtime.Hand
        get() = fakeRightHand

    override val arDevice: androidx.xr.arcore.runtime.ArDevice
        get() = fakeArDevice

    override val leftRenderViewpoint: androidx.xr.arcore.runtime.RenderViewpoint
        get() = fakeLeftRenderViewpoint

    override val rightRenderViewpoint: androidx.xr.arcore.runtime.RenderViewpoint
        get() = fakeRightRenderViewpoint

    override val monoRenderViewpoint: androidx.xr.arcore.runtime.RenderViewpoint
        get() = fakeMonoRenderViewpoint

    override val userFace: androidx.xr.arcore.runtime.Face
        get() = fakeUserFace

    override val conversationSceneSignal: androidx.xr.arcore.runtime.ConversationState
        get() = fakeConversationSceneSignal

    override val geospatial: androidx.xr.arcore.runtime.Geospatial
        get() = fakeGeospatial

    override val leftDepth: androidx.xr.arcore.runtime.Depth
        get() = fakeLeftDepth

    override val rightDepth: androidx.xr.arcore.runtime.Depth
        get() = fakeRightDepth

    override val monoDepth: androidx.xr.arcore.runtime.Depth
        get() = fakeMonoDepth

    override var maxSpatialAnnotationCount: Int = 10
        internal set(value) {
            require(value >= 0) { "maxSpatialAnnotationCount must be non-negative." }
            field = value
        }

    internal val persistedAnchorUUIDs: MutableMap<UUID, Pose> = mutableMapOf()
    internal val anchors: MutableList<FakeRuntimeAnchor> = mutableListOf()
    internal var isCameraTracking: Boolean = true
    internal var isSizeEstimationSupported: Boolean = true
    internal var isQrSizeEstimationSupported: Boolean = true
    internal var startSpatialAnnotationTrackingResult: SpatialAnnotationTrackingResult =
        SpatialAnnotationTrackingSuccess()

    override fun createAnchor(pose: Pose): Anchor {
        // TODO: b/349862231 - Modify it once detach is implemented.
        val anchor =
            FakeRuntimeAnchor(
                pose,
                anchorHolder = this,
                isTrackingAvailable = isCameraTracking,
                anchorToken = nativeAnchorToken,
            )
        anchors.add(anchor)
        return anchor
    }

    override fun hitTest(ray: Ray): List<HitResult> {
        val results: MutableList<HitResult> = mutableListOf()
        trackables.forEach {
            val centerPose =
                when (it) {
                    is FakeRuntimePlane -> it.centerPose
                    is FakeRuntimeAugmentedObject -> it.centerPose
                    is FakeRuntimeFace -> it.centerPose
                    else -> throw IllegalStateException("centerPose of $it is unknown")
                }
            val toTrackable = centerPose.translation - ray.origin
            if (toTrackable == Vector3.Zero) {
                results.add(HitResult(0f, centerPose, it))
            } else {
                val crossProduct = ray.direction.cross(toTrackable)
                val dotProduct = ray.direction.dot(toTrackable)
                if (crossProduct == Vector3.Zero && dotProduct >= 0.0f) {
                    results.add(HitResult(toTrackable.length, centerPose, it))
                }
            }
        }
        return results.toList()
    }

    override fun getPersistedAnchorUuids(): List<UUID> = persistedAnchorUUIDs.keys.toList()

    override fun loadAnchor(uuid: UUID): Anchor {
        if (!persistedAnchorUUIDs.contains(uuid)) {
            throw AnchorInvalidUuidException()
        }
        val anchor =
            FakeRuntimeAnchor(
                persistedAnchorUUIDs[uuid]!!,
                anchorHolder = this,
                isTrackingAvailable = isCameraTracking,
                anchorToken = nativeAnchorToken,
            )
        return anchor
    }

    override fun unpersistAnchor(uuid: UUID) {
        if (!persistedAnchorUUIDs.contains(uuid)) {
            throw AnchorInvalidUuidException()
        }
        persistedAnchorUUIDs.remove(uuid)
    }

    override val imageDatabaseMaxLoadedImageCount: Int = 5

    override val isPhysicalSizeEstimationSupported: Boolean = isSizeEstimationSupported

    override val isQrCodeSizeEstimationSupported: Boolean = isQrSizeEstimationSupported

    override fun onAnchorPersisted(anchor: Anchor) {
        require(anchor.uuid != null)
        persistedAnchorUUIDs[anchor.uuid!!] = anchor.pose
    }

    override fun detachAnchor(anchor: Anchor) {
        require(anchor is FakeRuntimeAnchor)
        anchor.trackingState = TrackingState.STOPPED
        anchors.remove(anchor)
        anchor.uuid?.let { persistedAnchorUUIDs.remove(it) }
    }

    /** Sets TrackingStates to STOPPED for any corresponding config mode that has been disabled. */
    @SuppressWarnings("RestrictedApiAndroidX")
    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    internal fun updateTrackingStates(config: Config) {
        fakeArDevice.trackingState =
            when (config.deviceTracking) {
                DeviceTrackingMode.DISABLED -> TrackingState.PAUSED
                DeviceTrackingMode.SPATIAL -> TrackingState.TRACKING
                else -> TrackingState.TRACKING // ASSUMED INERTIAL
            }
        if (config.planeTracking == PlaneTrackingMode.DISABLED) {
            trackables.filterIsInstance<FakeRuntimePlane>().forEach { plane ->
                plane.trackingState = TrackingState.STOPPED
                plane.anchors.forEach { anchor -> anchor.trackingState = TrackingState.STOPPED }
            }
        }
        if (config.faceTracking != FaceTrackingMode.MESHES) {
            trackables.filterIsInstance<FakeRuntimeFace>().forEach {
                it.trackingState = TrackingState.STOPPED
            }
        }
        if (config.augmentedImageDatabase == null) {
            trackables.filterIsInstance<FakeRuntimeAugmentedImage>().forEach {
                it.trackingState = TrackingState.STOPPED
            }
        }
        if (config.qrCodeTracking == QrCodeTrackingMode.DISABLED) {
            trackables.filterIsInstance<FakeRuntimeQrCode>().forEach {
                it.trackingState = TrackingState.STOPPED
            }
        }
        if (config.getSpatialAnnotationTracking() == SpatialAnnotationTrackingMode.DISABLED) {
            trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().forEach {
                it.trackingState = TrackingState.STOPPED
            }
        }
        trackables
            .filterIsInstance<FakeRuntimeAugmentedObject>()
            .filter { !config.augmentedObjectCategories.contains(it.category) }
            .forEach { it.trackingState = TrackingState.STOPPED }

        if (config.faceTracking != FaceTrackingMode.BLEND_SHAPES) {
            fakeUserFace.trackingState = TrackingState.STOPPED
        }
        if (config.handTracking == HandTrackingMode.DISABLED) {
            fakeLeftHand.trackingState = TrackingState.STOPPED
            fakeRightHand.trackingState = TrackingState.STOPPED
        }
        if (config.eyeTracking == EyeTrackingMode.DISABLED) {
            fakeLeftEye.trackingState = TrackingState.STOPPED
            fakeRightEye.trackingState = TrackingState.STOPPED
        }
        if (config.geospatial == GeospatialMode.DISABLED) {
            fakeGeospatial.state = androidx.xr.arcore.runtime.Geospatial.State.NOT_RUNNING
        }
        anchors.forEach {
            it.trackingState =
                if (isCameraTracking) {
                    TrackingState.TRACKING
                } else {
                    TrackingState.PAUSED
                }
        }
    }

    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    override suspend fun startSpatialAnnotationTracking(
        imageBuffer: ByteBuffer,
        imageSize: IntSize2d,
        rowStride: Int,
        format: SpatialAnnotationImageFormat,
        alignment: SpatialAnnotationQuadAlignment,
        quads: Map<SpatialAnnotationId, Quad>,
        timestampNanos: Long,
    ) {
        quads.forEach { (id, quad) ->
            trackables.add(
                FakeRuntimeSpatialAnnotation(
                    id = id,
                    trackingState = TrackingState.TRACKING,
                    alignment = alignment,
                    pose = Pose(),
                    quad = quad,
                )
            )
        }

        FakePerceptionRuntime.allowOneMoreCallToUpdate()
    }

    override suspend fun startSpatialAnnotationTrackingWithResult(
        imageBuffer: ByteBuffer,
        imageSize: IntSize2d,
        rowStride: Int,
        format: SpatialAnnotationImageFormat,
        alignment: SpatialAnnotationQuadAlignment,
        quads: Map<SpatialAnnotationId, Quad>,
        timestampNanos: Long,
    ): SpatialAnnotationTrackingResult {
        if (maxSpatialAnnotationCount > 0) {
            val activeCount =
                trackables.filterIsInstance<FakeRuntimeSpatialAnnotation>().count {
                    it.trackingState != TrackingState.STOPPED
                }
            require(activeCount + quads.size <= maxSpatialAnnotationCount) {
                "Starting ${quads.size} spatial annotations with $activeCount active " +
                    "would exceed the maximum annotation count ($maxSpatialAnnotationCount)."
            }
        }

        val result = startSpatialAnnotationTrackingResult
        val configuredFailedIds =
            when (result) {
                is SpatialAnnotationTrackingSuccess -> emptySet()
                is SpatialAnnotationTrackingPartialFailure -> result.failedIds.toSet()
                is SpatialAnnotationTrackingFailure ->
                    return if (quads.isEmpty()) {
                        SpatialAnnotationTrackingSuccess()
                    } else {
                        SpatialAnnotationTrackingFailure()
                    }
                is SpatialAnnotationTrackingRuntimeFailure -> return result
            }
        val requestFailedIds = quads.keys.filter { it in configuredFailedIds }

        var updatedTrackables = false
        quads.forEach { (id, quad) ->
            if (id !in configuredFailedIds) {
                val iterator = trackables.iterator()
                while (iterator.hasNext()) {
                    val trackable = iterator.next()
                    if (trackable is FakeRuntimeSpatialAnnotation && trackable.id == id) {
                        trackable.trackingState = TrackingState.STOPPED
                        iterator.remove()
                    }
                }
                trackables.add(
                    FakeRuntimeSpatialAnnotation(
                        id = id,
                        trackingState = TrackingState.TRACKING,
                        alignment = alignment,
                        pose = Pose(),
                        quad = quad,
                    )
                )
                updatedTrackables = true
            }
        }

        if (updatedTrackables) {
            FakePerceptionRuntime.allowOneMoreCallToUpdate()
        }

        return when {
            requestFailedIds.isEmpty() -> SpatialAnnotationTrackingSuccess()
            requestFailedIds.size == quads.size -> SpatialAnnotationTrackingFailure()
            else -> SpatialAnnotationTrackingPartialFailure(requestFailedIds)
        }
    }

    override fun stopSpatialAnnotationTracking(ids: List<SpatialAnnotationId>) {
        trackables
            .filterIsInstance<FakeRuntimeSpatialAnnotation>()
            .filter { ids.isEmpty() || it.id in ids }
            .forEach {
                it.trackingState = TrackingState.STOPPED
                FakePerceptionRuntime.allowOneMoreCallToUpdate()
            }
    }
}
