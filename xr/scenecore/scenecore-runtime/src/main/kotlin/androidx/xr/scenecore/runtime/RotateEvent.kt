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

/**
 * RotateEvent for XR Runtime Platform.
 *
 * @param rotateState the current state of the rotation gesture
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RotateEvent(@RotateState public val rotateState: Int) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RotateEvent) return false
        return rotateState == other.rotateState
    }

    override fun hashCode(): Int = rotateState.hashCode()

    override fun toString(): String = "RotateEvent(rotateState=$rotateState)"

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
