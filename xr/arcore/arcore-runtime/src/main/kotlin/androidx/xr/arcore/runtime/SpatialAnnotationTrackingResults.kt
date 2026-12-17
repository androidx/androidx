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

package androidx.xr.arcore.runtime

import androidx.annotation.RestrictTo

/** Result of [PerceptionManager.startSpatialAnnotationTrackingWithResult]. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public sealed class SpatialAnnotationTrackingResult

/** All annotations in the request initialized and are actively tracked. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SpatialAnnotationTrackingSuccess : SpatialAnnotationTrackingResult()

/**
 * One or more, but not all, annotations in the request failed to initialize.
 *
 * @property failedIds non-empty list of [SpatialAnnotationId]s that failed to initialize
 * @throws IllegalArgumentException if [failedIds] is empty
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SpatialAnnotationTrackingPartialFailure(failedIds: List<SpatialAnnotationId>) :
    SpatialAnnotationTrackingResult() {
    /** Non-empty list of [SpatialAnnotationId]s that failed to initialize. */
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

/** All annotations in the request failed to initialize from the supplied input data. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SpatialAnnotationTrackingFailure : SpatialAnnotationTrackingResult()

/** The runtime rejected or cancelled the request before completion. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class SpatialAnnotationTrackingRuntimeFailure : SpatialAnnotationTrackingResult()
