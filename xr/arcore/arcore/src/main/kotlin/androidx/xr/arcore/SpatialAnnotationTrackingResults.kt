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

import androidx.xr.arcore.runtime.SpatialAnnotationTrackingFailure as RuntimeSpatialAnnotationTrackingFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingPartialFailure as RuntimeSpatialAnnotationTrackingPartialFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingResult as RuntimeSpatialAnnotationTrackingResult
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingRuntimeFailure as RuntimeSpatialAnnotationTrackingRuntimeFailure
import androidx.xr.arcore.runtime.SpatialAnnotationTrackingSuccess as RuntimeSpatialAnnotationTrackingSuccess
import androidx.xr.runtime.ExperimentalSpatialAnnotationsApi

/** Result of an attempt to start tracking Spatial Annotations. */
@ExperimentalSpatialAnnotationsApi public sealed class SpatialAnnotationTrackingResult

/** All annotations in the request initialized and are being tracked. */
@ExperimentalSpatialAnnotationsApi
public class SpatialAnnotationTrackingSuccess : SpatialAnnotationTrackingResult()

/**
 * One or more, but not all, annotations in the request failed to start tracking (for example,
 * visual matching failed, or timed out).
 *
 * Annotations in [failedIds] failed to start; all other annotations from the same request
 * initialized and are being tracked. If an ID in [failedIds] was already tracked from an earlier
 * request, its previously tracked annotation remains unchanged. Retrying with the same reference
 * image usually fails again, and the image may already be too old for the runtime to accept, so
 * capture a fresh frame before retrying.
 *
 * @param failedIds non-empty list of [SpatialAnnotationId]s that failed to start tracking
 * @throws IllegalArgumentException if [failedIds] is empty
 */
@ExperimentalSpatialAnnotationsApi
public class SpatialAnnotationTrackingPartialFailure(failedIds: List<SpatialAnnotationId>) :
    SpatialAnnotationTrackingResult() {
    /** Non-empty list of [SpatialAnnotationId]s that failed to start tracking. */
    public val failedIds: List<SpatialAnnotationId> = failedIds.toList()

    init {
        require(this.failedIds.isNotEmpty()) { "failedIds must not be empty." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpatialAnnotationTrackingPartialFailure) return false
        return failedIds == other.failedIds
    }

    override fun hashCode(): Int = failedIds.hashCode()

    override fun toString(): String =
        "SpatialAnnotationTrackingPartialFailure(failedIds=$failedIds)"
}

/**
 * All annotations in the request failed to initialize from the supplied reference image and quads
 * (for example, visual matching failed or initialization timed out).
 *
 * Unlike [SpatialAnnotationTrackingRuntimeFailure], which indicates a system-level runtime
 * rejection or cancellation, this failure is specific to the input data in the request. None of the
 * annotations in the request are tracked. If an ID in the request was already tracked from an
 * earlier request, its previously tracked annotation remains unchanged. Retrying with the same
 * reference image usually fails again, and the image may already be too old for the runtime to
 * accept, so capture a fresh frame before retrying.
 */
@ExperimentalSpatialAnnotationsApi
public class SpatialAnnotationTrackingFailure : SpatialAnnotationTrackingResult()

/**
 * The runtime rejected or cancelled the request due to system state (for example, the tracking
 * service was unavailable, interrupted, or could not accept the request) rather than an issue with
 * the supplied reference image or quads.
 *
 * Unlike [SpatialAnnotationTrackingFailure], this does not indicate that visual matching failed for
 * the input data. None of the annotations in the request are tracked; retrying later when the
 * system is ready may succeed.
 */
@ExperimentalSpatialAnnotationsApi
public class SpatialAnnotationTrackingRuntimeFailure : SpatialAnnotationTrackingResult()

/**
 * Prevents exhaustive `when` expressions by consumers to allow future extension of
 * [SpatialAnnotationTrackingResult] without breaking binary or source compatibility.
 */
@ExperimentalSpatialAnnotationsApi
private class SpatialAnnotationTrackingResultHidden : SpatialAnnotationTrackingResult()

@ExperimentalSpatialAnnotationsApi
internal fun RuntimeSpatialAnnotationTrackingResult.toSpatialAnnotationTrackingResult():
    SpatialAnnotationTrackingResult =
    when (this) {
        is RuntimeSpatialAnnotationTrackingSuccess -> SpatialAnnotationTrackingSuccess()
        is RuntimeSpatialAnnotationTrackingPartialFailure ->
            SpatialAnnotationTrackingPartialFailure(
                failedIds.map { SpatialAnnotationId.fromString(it.toString()) }
            )
        is RuntimeSpatialAnnotationTrackingFailure -> SpatialAnnotationTrackingFailure()
        is RuntimeSpatialAnnotationTrackingRuntimeFailure ->
            SpatialAnnotationTrackingRuntimeFailure()
    }
