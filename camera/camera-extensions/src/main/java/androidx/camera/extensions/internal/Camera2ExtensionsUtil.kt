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

package androidx.camera.extensions.internal

import android.hardware.camera2.CameraExtensionCharacteristics
import androidx.annotation.RequiresApi
import androidx.camera.extensions.ExtensionMode

/** Utility methods for converting between CameraX and Camera2 extension modes. */
public object Camera2ExtensionsUtil {
    /**
     * Returns the Camera2 extension mode corresponding to the input CameraX extension mode.
     *
     * Unknown or vendor-defined extension modes are allowed to pass through as-is.
     */
    @RequiresApi(31)
    public fun convertCameraXModeToCamera2Mode(cameraXMode: Int): Int =
        when (cameraXMode) {
            ExtensionMode.BOKEH -> CameraExtensionCharacteristics.EXTENSION_BOKEH
            ExtensionMode.HDR -> CameraExtensionCharacteristics.EXTENSION_HDR
            ExtensionMode.NIGHT -> CameraExtensionCharacteristics.EXTENSION_NIGHT
            ExtensionMode.FACE_RETOUCH -> CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH
            ExtensionMode.AUTO -> CameraExtensionCharacteristics.EXTENSION_AUTOMATIC
            else -> cameraXMode
        }

    private const val CAMERA2_EXTENSION_EYES_FREE_VIDEOGRAPHY = 5

    /**
     * Returns the CameraX extension mode corresponding to the input Camera2 extension mode.
     *
     * Unknown or vendor-defined extension modes are allowed to pass through as-is, while Camera2
     * modes without a CameraX [ExtensionMode] equivalent (such as eyes-free videography) return
     * `null`.
     */
    @RequiresApi(31)
    public fun convertCamera2ModeToCameraXMode(camera2Mode: Int): Int? =
        when (camera2Mode) {
            CameraExtensionCharacteristics.EXTENSION_BOKEH -> ExtensionMode.BOKEH
            CameraExtensionCharacteristics.EXTENSION_HDR -> ExtensionMode.HDR
            CameraExtensionCharacteristics.EXTENSION_NIGHT -> ExtensionMode.NIGHT
            CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH -> ExtensionMode.FACE_RETOUCH
            CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> ExtensionMode.AUTO
            CAMERA2_EXTENSION_EYES_FREE_VIDEOGRAPHY -> null
            else -> camera2Mode
        }
}
