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

package androidx.xr.scenecore.runtime

import androidx.annotation.IntDef
import androidx.annotation.RestrictTo
import androidx.xr.runtime.math.Pose

/**
 * RotateEvent for XR Runtime Platform.
 *
 * @param rotateState the current state of the rotation gesture
 * @param newPose the entity's new [Pose] relative to its parent in meters, including any
 *   pivot-compensated translation around the geometry's bounding-box center
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RotateEvent(@RotateState public val rotateState: Int, public val newPose: Pose) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RotateEvent) return false
        if (rotateState != other.rotateState) return false
        if (newPose != other.newPose) return false
        return true
    }

    override fun hashCode(): Int {
        var result = rotateState.hashCode()
        result = 31 * result + newPose.hashCode()
        return result
    }

    override fun toString(): String = "RotateEvent(rotateState=$rotateState, newPose=$newPose)"

    /** States of the rotation gesture. */
    @RestrictTo(RestrictTo.Scope.LIBRARY)
    @IntDef(
        ROTATE_STATE_UNKNOWN,
        ROTATE_STATE_START,
        ROTATE_STATE_ONGOING,
        ROTATE_STATE_END,
    )
    @Retention(AnnotationRetention.SOURCE)
    public annotation class RotateState

    public companion object {
        public const val ROTATE_STATE_UNKNOWN: Int = 0
        public const val ROTATE_STATE_START: Int = 1
        public const val ROTATE_STATE_ONGOING: Int = 2
        public const val ROTATE_STATE_END: Int = 3
    }
}
