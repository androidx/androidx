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

package androidx.xr.arcore

import androidx.annotation.IntRange
import androidx.xr.arcore.runtime.SpatialAnnotation as RuntimeSpatialAnnotation
import androidx.xr.arcore.runtime.SpatialAnnotationId as RuntimeSpatialAnnotationId
import androidx.xr.arcore.runtime.SpatialAnnotationImageFormat as RuntimeSpatialAnnotationImageFormat
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi
import androidx.xr.runtime.Session
import androidx.xr.runtime.SpatialAnnotationTrackingMode
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform

/**
 * Base class for all tracked Spatial Annotations (Quads, Points, Masks, etc.).
 *
 * @property id the caller-defined unique [SpatialAnnotationId] associated with this annotation
 * @property quadAlignment the runtime alignment configuration bound to this [SpatialAnnotation], it
 *   will only have a value when the spatial tracking mode is set to quad
 */
@SuppressWarnings("HiddenSuperclass")
@ExperimentalSpatialAnnotationsApi
public class SpatialAnnotation
internal constructor(internal val runtimeSpatialAnnotation: RuntimeSpatialAnnotation) :
    Trackable<SpatialAnnotation.State>, Updatable() {

    public val id: SpatialAnnotationId =
        SpatialAnnotationId.fromString(runtimeSpatialAnnotation.id.toString())

    public val quadAlignment: SpatialAnnotationQuadAlignment? =
        runtimeSpatialAnnotation.alignment?.toSpatialAnnotationQuadAlignment()

    public companion object {

        /**
         * Emits the Spatial Annotations that are currently being tracked in the [session].
         *
         * Only instances of [SpatialAnnotation] that are
         * [androidx.xr.arcore.TrackingState.TRACKING] will be emitted in the [Collection].
         * Instances of the same [SpatialAnnotation] will remain between subsequent emits to the
         * [StateFlow] as long as they remain tracking.
         *
         * @param session the [Session] to subscribe to
         * @return a [StateFlow] that emits a collection of tracked annotations
         * @throws [IllegalStateException] if [SpatialAnnotationTrackingMode] is set to
         *   [SpatialAnnotationTrackingMode.DISABLED]
         */
        @JvmStatic
        public fun subscribe(session: Session): StateFlow<List<SpatialAnnotation>> {
            check(
                session.perceptionRuntime.config.getSpatialAnnotationTracking() !=
                    SpatialAnnotationTrackingMode.DISABLED
            ) {
                "Config.SpatialAnnotationTrackingMode is set to DISABLED."
            }

            return session.state
                .transform { state ->
                    state.perceptionState?.let { perceptionState ->
                        emit(
                            perceptionState.trackableStates
                                .filterIsInstance<SpatialAnnotation.State>()
                                .map { it.owner }
                        )
                    }
                }
                .stateIn(
                    session.coroutineScope,
                    SharingStarted.WhileSubscribed(),
                    session.state.value.perceptionState
                        ?.trackableStates
                        ?.filterIsInstance<SpatialAnnotation.State>()
                        ?.map { it.owner } ?: emptyList(),
                )
        }

        /**
         * Returns the maximum number of [SpatialAnnotation] instances this device can track
         * simultaneously.
         *
         * Call this before [startTracking] to ensure active and requested annotations stay within
         * the device's capacity. This queries device capability and may be called regardless of
         * whether [SpatialAnnotationTrackingMode] is currently enabled.
         *
         * @param session the active [Session]
         * @return the maximum number of simultaneously tracked annotations supported by the runtime
         * @throws IllegalStateException if [session] has been destroyed
         * @throws UnsupportedOperationException if spatial annotation tracking is not supported or
         *   the maximum annotation count is unavailable on this device
         */
        @JvmStatic
        @IntRange(from = 1)
        public fun getMaxAnnotationCount(session: Session): Int {
            val maxCount = session.perceptionRuntime.perceptionManager.maxSpatialAnnotationCount
            if (maxCount <= 0) {
                throw UnsupportedOperationException(
                    "Spatial annotation tracking is not supported or the maximum annotation count is unavailable."
                )
            }
            return maxCount
        }

        /**
         * Starts tracking one or more Spatial Annotations in 3D physical space.
         *
         * Suspends until every annotation in [options] has finished initializing:
         * - [SpatialAnnotationTrackingSuccess]: every ID in [options] initialized and appears in
         *   [subscribe] once [TrackingState.TRACKING].
         * - [SpatialAnnotationTrackingPartialFailure]: IDs in
         *   [SpatialAnnotationTrackingPartialFailure.failedIds] failed to start; every other ID in
         *   [options] initialized and is tracked.
         * - [SpatialAnnotationTrackingFailure]: all IDs in [options] failed to start; nothing from
         *   this request is tracked.
         * - [SpatialAnnotationTrackingRuntimeFailure]: the runtime rejected or cancelled the
         *   request; nothing from this request is tracked.
         *
         * No annotations from the request are exposed in [subscribe] until initialization finishes;
         * if the coroutine is cancelled before `startTracking` returns, all annotations from this
         * request (including any that had already initialized while others were still pending) are
         * stopped so none become tracked.
         *
         * If an ID in [options] is already tracked from an earlier request, its existing annotation
         * is replaced only if the new attempt succeeds; if it fails or the request is cancelled,
         * the previously tracked annotation remains unchanged. Because the existing annotation
         * stays tracked until the replacement succeeds, re-tracking an already-tracked ID counts
         * against [getMaxAnnotationCount] while the new attempt is initializing. Annotations from
         * other `startTracking` calls that are still initializing also count toward
         * [getMaxAnnotationCount].
         *
         * @param session the active [Session]
         * @param options configuration generated via [SpatialAnnotationTrackingOptions.Builder]
         * @return a [SpatialAnnotationTrackingResult] indicating the outcome of the tracking
         *   request
         * @throws IllegalArgumentException if [options] are invalid, or if starting tracking would
         *   exceed [getMaxAnnotationCount] (call [stopTracking] or [stopTrackingAllAnnotations]
         *   first to free capacity)
         * @throws IllegalStateException if [SpatialAnnotationTrackingMode] is set to
         *   [SpatialAnnotationTrackingMode.DISABLED], or if [session] is destroyed before or while
         *   waiting
         * @throws UnsupportedOperationException if the current runtime does not support spatial
         *   annotation tracking
         */
        @JvmStatic
        public suspend fun startTracking(
            session: Session,
            options: SpatialAnnotationTrackingOptions,
        ): SpatialAnnotationTrackingResult {
            val perceptionRuntime = session.perceptionRuntime
            check(
                perceptionRuntime.config.getSpatialAnnotationTracking() !=
                    SpatialAnnotationTrackingMode.DISABLED
            ) {
                "Config.SpatialAnnotationTrackingMode is set to DISABLED."
            }

            val runtimeFormat =
                when (options.format) {
                    SpatialAnnotationImageFormat.RGBA -> RuntimeSpatialAnnotationImageFormat.RGBA
                    SpatialAnnotationImageFormat.GRAYSCALE ->
                        RuntimeSpatialAnnotationImageFormat.GRAYSCALE
                    else -> throw IllegalArgumentException("Unknown format!")
                }

            val runtimeAlignment = options.alignment.toRuntimeAlignment()

            return perceptionRuntime.perceptionManager
                .startSpatialAnnotationTrackingWithResult(
                    options.imageBuffer,
                    options.imageSize,
                    options.rowStride,
                    runtimeFormat,
                    runtimeAlignment,
                    options.quads.mapKeys {
                        RuntimeSpatialAnnotationId.fromString(it.key.toString())
                    },
                    options.timestampNanos,
                )
                .toSpatialAnnotationTrackingResult(requestedCount = options.quads.size)
        }

        /**
         * Stops tracking all actively tracked Spatial Annotations in the active [session].
         *
         * @param session the [Session] executing the XR tracking
         */
        @JvmStatic
        public fun stopTrackingAllAnnotations(session: Session) {
            getPerceptionStateExtender(session)
                .perceptionManager
                .stopSpatialAnnotationTracking(emptyList())
        }

        /**
         * Stops tracking the provided Spatial Annotations.
         *
         * @param session the [Session] executing the XR tracking
         * @param ids the specific list of [SpatialAnnotationId]s to cease tracking
         * @throws IllegalArgumentException if the provided list of ids is empty, use
         *   [stopTrackingAllAnnotations] to halt all active tracking
         */
        @JvmStatic
        public fun stopTracking(session: Session, ids: List<SpatialAnnotationId>) {
            require(ids.isNotEmpty()) {
                "The list of ids to stop tracking must not be empty. Use stopTrackingAllAnnotations() to stop all tracking."
            }
            getPerceptionStateExtender(session)
                .perceptionManager
                .stopSpatialAnnotationTracking(
                    ids.map { RuntimeSpatialAnnotationId.fromString(it.toString()) }
                )
        }

        private fun getPerceptionStateExtender(session: Session): PerceptionStateExtender {
            val perceptionStateExtender: PerceptionStateExtender? =
                session.stateExtenders.filterIsInstance<PerceptionStateExtender>().firstOrNull()
            check(perceptionStateExtender != null) { "PerceptionStateExtender is not available." }
            return perceptionStateExtender
        }
    }

    /**
     * State containing physical properties that update frame-to-frame.
     *
     * @property trackingState the [TrackingState] of the SpatialAnnotation
     * @property pose the [Pose] of the 2D plane origin where the annotation quad is rooted. The
     *   local +Z axis relative to the [pose] is equivalent to the surface normal, with the quad
     *   residing on the local XY plane
     * @property quad the physical spatial geometry (in meters) residing on the local XY plane
     *   relative to the [pose], this will only have a value when the spatial tracking mode is set
     *   to quad
     * @property owner the [SpatialAnnotation] that owns this state
     */
    public class State
    internal constructor(
        public override val trackingState: TrackingState,
        public val pose: Pose,
        public val quad: Quad?,
        public val owner: SpatialAnnotation,
    ) : Trackable.State {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is State) return false
            return trackingState == other.trackingState &&
                pose == other.pose &&
                quad == other.quad &&
                owner == other.owner
        }

        override fun hashCode(): Int {
            var result = trackingState.hashCode()
            result = 31 * result + pose.hashCode()
            result = 31 * result + (quad?.hashCode() ?: 0)
            result = 31 * result + owner.hashCode()
            return result
        }

        override fun toString(): String =
            "State(trackingState=$trackingState, pose=$pose, quad=$quad)"
    }

    private val _state =
        MutableStateFlow(
            State(
                trackingState = runtimeSpatialAnnotation.trackingState.toTrackingState(),
                pose = runtimeSpatialAnnotation.pose,
                quad = runtimeSpatialAnnotation.quad,
                owner = this,
            )
        )

    /** The current reactive state of the [SpatialAnnotation] */
    public override val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Reads the most recent physical boundaries and poses (State) for this single Spatial
     * Annotation from the C++ OpenXR engine and pushes them to developers.
     */
    internal override suspend fun update() {
        _state.emit(
            State(
                trackingState = runtimeSpatialAnnotation.trackingState.toTrackingState(),
                pose = runtimeSpatialAnnotation.pose,
                quad = runtimeSpatialAnnotation.quad,
                owner = this,
            )
        )
    }

    override fun toString(): String = "SpatialAnnotation(id=$id, state=${state.value})"
}
