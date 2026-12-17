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

package androidx.xr.arcore.runtime

import androidx.annotation.RestrictTo
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import androidx.xr.runtime.math.Ray
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Describes the perception functionality that is required from a [PerceptionRuntime]
 * implementation.
 *
 * It is expected that these functions are only valid while the [PerceptionRuntime] is in a resumed
 * state.
 *
 * @property trackables the [Collection] of all known [Trackables][Trackable]
 * @property leftEye the left [Eye], or null if not available
 * @property rightEye the right [Eye], or null if not available
 * @property leftHand the left [Hand], or null if not available
 * @property rightHand the right [Hand], or null if not available
 * @property arDevice the [ArDevice] instance
 * @property leftRenderViewpoint the left [RenderViewpoint], or null if not available
 * @property rightRenderViewpoint the right [RenderViewpoint], or null if not available
 * @property monoRenderViewpoint the mono [RenderViewpoint], or null if not available
 * @property geospatial the [Geospatial] instance
 * @property leftDepth the left [Depth], or null if not available
 * @property rightDepth the right [Depth], or null if not available
 * @property monoDepth the mono [Depth], or null if not available
 * @property userFace the user's [Face], or null if not available
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface PerceptionManager {
    /**
     * Tracked location in the physical world.
     *
     * @param pose the [Pose] of the anchor
     * @return the created [Anchor]
     */
    public fun createAnchor(pose: Pose): Anchor

    /**
     * Performs a ray cast in direction of [ray].
     *
     * @param ray the [Ray] to cast
     * @return a list of [HitResult] objects
     */
    public fun hitTest(ray: Ray): List<HitResult>

    /**
     * Retrieves all the [UUID] instances from [Anchor] objects that have been persisted.
     *
     * @return a list of [UUID]s
     */
    public fun getPersistedAnchorUuids(): List<UUID>

    /**
     * Loads an [Anchor] from local storage.
     *
     * @param uuid the [UUID] of the anchor to load
     * @return the loaded [Anchor]
     */
    public fun loadAnchor(uuid: UUID): Anchor

    /**
     * Deletes a persisted [Anchor] from local storage.
     *
     * @param uuid the [UUID] of the anchor to unpersist
     */
    public fun unpersistAnchor(uuid: UUID)

    /**
     * Sets the display rotation on supported devices.
     *
     * @param rotation the angle in degrees to rotate the display from its default orientation, with
     *   positive values representing clockwise rotations
     * @param width the new display width after rotation
     * @param height the new display width after rotation
     * @throws [UnsupportedOperationException] if the current runtime does not support display
     *   rotation
     */
    public fun setDisplayRotation(rotation: Int, width: Int, height: Int) {
        throw UnsupportedOperationException()
    }

    /**
     * Starts tracking a [SpatialAnnotation]
     *
     * Suspends until the underlying perception engine initializes tracking for the annotations.
     *
     * @param imageBuffer the [ByteBuffer] containing the input image data
     * @param imageSize the [IntSize2d] of the input image
     * @param rowStride the row stride of the input image in bytes
     * @param format the format of the input image
     * @param alignment the requested tracking alignment
     * @param quads a map of SpatialAnnotationIds to bounding quads
     * @param timestampNanos the system timestamp of the input image in nanoseconds (typically
     *   provided via [System.nanoTime])
     * @throws IllegalStateException if tracking cannot be started or is cancelled by the runtime
     * @throws [UnsupportedOperationException] if the current runtime does not support spatial
     *   annotation tracking
     * @throws [IllegalArgumentException] if any of the provided [quads] violate the geometric
     *   constraints of the specified [alignment]
     */
    @OptIn(ExperimentalSpatialAnnotationsApi::class)
    public suspend fun startSpatialAnnotationTracking(
        imageBuffer: ByteBuffer,
        imageSize: IntSize2d,
        rowStride: Int,
        format: SpatialAnnotationImageFormat,
        alignment: SpatialAnnotationQuadAlignment,
        quads: Map<SpatialAnnotationId, Quad>,
        timestampNanos: Long,
    ) {
        throw UnsupportedOperationException()
    }

    /**
     * Starts tracking [SpatialAnnotation]s and returns per-annotation initialization outcomes.
     *
     * Suspends until every annotation in [quads] finishes initializing:
     * - [SpatialAnnotationTrackingSuccess]: every ID in [quads] is tracked.
     * - [SpatialAnnotationTrackingPartialFailure]: IDs in
     *   [SpatialAnnotationTrackingPartialFailure.failedIds] failed to start; every other ID in
     *   [quads] is tracked.
     * - [SpatialAnnotationTrackingFailure]: all IDs in [quads] failed to start; nothing from this
     *   request is tracked.
     * - [SpatialAnnotationTrackingRuntimeFailure]: nothing from this request is tracked.
     * - Coroutine cancellation: nothing from this request stays tracked.
     *
     * If an ID in [quads] is already tracked from an earlier request, its existing annotation is
     * replaced only if the new attempt succeeds; if it fails or the request is cancelled, the
     * previously tracked annotation remains unchanged.
     *
     * @param imageBuffer direct [ByteBuffer] containing the reference image data
     * @param imageSize dimensions of the reference image in pixels
     * @param rowStride row stride of the reference image in bytes
     * @param format pixel format of the reference image
     * @param alignment requested tracking alignment for the annotations
     * @param quads map of [SpatialAnnotationId]s to bounding [Quad]s
     * @param timestampNanos reference image timestamp in nanoseconds (from [System.nanoTime])
     * @return [SpatialAnnotationTrackingResult] describing whether all annotations initialized,
     *   specific annotations failed, or the runtime rejected or cancelled the request
     * @throws IllegalStateException if tracking is disabled or the session is destroyed
     * @throws UnsupportedOperationException if this runtime does not support spatial annotation
     *   tracking
     * @throws IllegalArgumentException if the image or [quads] violate runtime constraints
     */
    public suspend fun startSpatialAnnotationTrackingWithResult(
        imageBuffer: ByteBuffer,
        imageSize: IntSize2d,
        rowStride: Int,
        format: SpatialAnnotationImageFormat,
        alignment: SpatialAnnotationQuadAlignment,
        quads: Map<SpatialAnnotationId, Quad>,
        timestampNanos: Long,
    ): SpatialAnnotationTrackingResult {
        throw UnsupportedOperationException()
    }

    /**
     * Maximum number of [SpatialAnnotation] instances this runtime can track simultaneously, or `0`
     * if unavailable or unsupported.
     */
    public val maxSpatialAnnotationCount: Int
        get() = 0

    /**
     * Tells the engine to stop tracking specific SpatialAnnotations by ID. If no IDs are provided,
     * all SpatialAnnotations will be stopped.
     *
     * @param ids the list of unique SpatialAnnotationIds to stop tracking
     */
    public fun stopSpatialAnnotationTracking(ids: List<SpatialAnnotationId>) {
        throw UnsupportedOperationException()
    }

    /**
     * Returns the maximum number of images that can be added to an
     * [androidx.xr.runtime.AugmentedImageDatabase]
     */
    public val imageDatabaseMaxLoadedImageCount: Int

    /** Returns if the device support physical size estimation. Used for image tracking. */
    public val isPhysicalSizeEstimationSupported: Boolean

    /** Returns if the device supports QR code size estimation. Used for QR code tracking. */
    public val isQrCodeSizeEstimationSupported: Boolean

    public val trackables: Collection<Trackable>
    public val leftEye: Eye?
    public val rightEye: Eye?
    public val leftHand: Hand?
    public val rightHand: Hand?
    public val arDevice: ArDevice
    public val leftRenderViewpoint: RenderViewpoint?
    public val rightRenderViewpoint: RenderViewpoint?
    public val monoRenderViewpoint: RenderViewpoint?
    public val geospatial: Geospatial
    public val leftDepth: Depth?
    public val rightDepth: Depth?
    public val monoDepth: Depth?
    public val userFace: Face?
    public val conversationSceneSignal: ConversationState?
}
