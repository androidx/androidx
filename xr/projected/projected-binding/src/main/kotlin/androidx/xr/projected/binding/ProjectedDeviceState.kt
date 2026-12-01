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

package androidx.xr.projected.binding

import androidx.annotation.RestrictTo
import androidx.xr.projected.platform.ProjectedDeviceState as AidlProjectedDeviceState

/** Represents the state of a Projected device. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
public class ProjectedDeviceState private constructor(private val code: Int) {
    override fun toString(): String =
        when (code) {
            AidlProjectedDeviceState.INACTIVE -> "INACTIVE"
            AidlProjectedDeviceState.ACTIVE -> "ACTIVE"
            AidlProjectedDeviceState.DESTROYED -> "DESTROYED"
            else -> "UNKNOWN($code)"
        }

    public companion object {
        /** The Projected device can't be used right now, usually because it isn't being worn. */
        @JvmField
        public val INACTIVE: ProjectedDeviceState =
            ProjectedDeviceState(AidlProjectedDeviceState.INACTIVE)

        /** The Projected device can be used, so apps can project content to it. */
        @JvmField
        public val ACTIVE: ProjectedDeviceState =
            ProjectedDeviceState(AidlProjectedDeviceState.ACTIVE)

        /** The virtual device that represents the Projected device was destroyed. */
        @JvmField
        public val DESTROYED: ProjectedDeviceState =
            ProjectedDeviceState(AidlProjectedDeviceState.DESTROYED)

        internal fun fromCode(code: Int): ProjectedDeviceState? =
            when (code) {
                AidlProjectedDeviceState.INACTIVE -> INACTIVE
                AidlProjectedDeviceState.ACTIVE -> ACTIVE
                AidlProjectedDeviceState.DESTROYED -> DESTROYED
                else -> null
            }
    }
}
