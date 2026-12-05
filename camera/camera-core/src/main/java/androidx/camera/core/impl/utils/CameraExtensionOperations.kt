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

package androidx.camera.core.impl.utils

import androidx.annotation.RestrictTo
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.impl.AdapterCameraInfo
import androidx.camera.core.impl.CameraExtensionCapabilities

/**
 * Utility methods for checking supported camera operations and filtering actions against
 * [CameraExtensionCapabilities].
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object CameraExtensionOperations {

    /**
     * Returns whether all [operations] are supported by [capabilities], or `true` when
     * [capabilities] is `null` (no extension restrictions).
     */
    @JvmStatic
    public fun isOperationSupported(
        capabilities: CameraExtensionCapabilities?,
        @AdapterCameraInfo.CameraOperation vararg operations: Int,
    ): Boolean {
        if (capabilities == null) {
            return true
        }
        return capabilities.getSupportedCameraOperations().containsAll(operations.toList())
    }

    /**
     * Returns a modified [FocusMeteringAction] that filters out unsupported AF/AE/AWB regions, or
     * `null` if none of the AF/AE/AWB regions are supported after filtering.
     */
    @JvmStatic
    public fun getModifiedFocusMeteringAction(
        capabilities: CameraExtensionCapabilities?,
        action: FocusMeteringAction,
    ): FocusMeteringAction? {
        if (capabilities == null) {
            return action
        }
        var shouldModify = false
        val builder = FocusMeteringAction.Builder(action)
        if (
            action.meteringPointsAf.isNotEmpty() &&
                !isOperationSupported(
                    capabilities,
                    AdapterCameraInfo.CAMERA_OPERATION_AUTO_FOCUS,
                    AdapterCameraInfo.CAMERA_OPERATION_AF_REGION,
                )
        ) {
            shouldModify = true
            builder.removePoints(FocusMeteringAction.FLAG_AF)
        }

        if (
            action.meteringPointsAe.isNotEmpty() &&
                !isOperationSupported(capabilities, AdapterCameraInfo.CAMERA_OPERATION_AE_REGION)
        ) {
            shouldModify = true
            builder.removePoints(FocusMeteringAction.FLAG_AE)
        }

        if (
            action.meteringPointsAwb.isNotEmpty() &&
                !isOperationSupported(capabilities, AdapterCameraInfo.CAMERA_OPERATION_AWB_REGION)
        ) {
            shouldModify = true
            builder.removePoints(FocusMeteringAction.FLAG_AWB)
        }

        if (!shouldModify) {
            return action
        }

        val modified = builder.build()
        if (
            modified.meteringPointsAf.isEmpty() &&
                modified.meteringPointsAe.isEmpty() &&
                modified.meteringPointsAwb.isEmpty()
        ) {
            return null
        }
        return modified
    }
}
