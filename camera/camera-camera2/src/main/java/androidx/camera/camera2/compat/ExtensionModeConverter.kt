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

package androidx.camera.camera2.compat

import android.hardware.camera2.CameraExtensionCharacteristics
import androidx.annotation.RequiresApi
import androidx.camera.core.impl.CameraExtensionMode

/**
 * Converts between CameraX [CameraExtensionMode] values and Android Camera2
 * [CameraExtensionCharacteristics] extension mode constants.
 */
@RequiresApi(31)
internal object ExtensionModeConverter {
    // CameraExtensionCharacteristics.EXTENSION_EYES_FREE_VIDEOGRAPHY was added in API 35 with
    // integer value 5, which collides numerically with CameraExtensionMode.AUTO (5).
    private const val CAMERA2_EXTENSION_EYES_FREE_VIDEOGRAPHY = 5

    /**
     * Converts a CameraX [CameraExtensionMode] value to the corresponding Camera2
     * [CameraExtensionCharacteristics] extension mode.
     *
     * Unknown or vendor-defined hidden modes outside standard constants pass through unchanged.
     *
     * @throws IllegalArgumentException if [cameraXMode] is [CameraExtensionMode.NONE] (which shares
     *   value `0` with `CameraExtensionCharacteristics.EXTENSION_AUTOMATIC`).
     */
    fun toCamera2Mode(cameraXMode: Int): Int {
        require(cameraXMode != CameraExtensionMode.NONE) {
            "CameraExtensionMode.NONE cannot be converted to a Camera2 extension mode."
        }
        return when (cameraXMode) {
            CameraExtensionMode.BOKEH -> CameraExtensionCharacteristics.EXTENSION_BOKEH
            CameraExtensionMode.HDR -> CameraExtensionCharacteristics.EXTENSION_HDR
            CameraExtensionMode.NIGHT -> CameraExtensionCharacteristics.EXTENSION_NIGHT
            CameraExtensionMode.FACE_RETOUCH ->
                CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH
            CameraExtensionMode.AUTO -> CameraExtensionCharacteristics.EXTENSION_AUTOMATIC
            else -> cameraXMode
        }
    }

    /**
     * Converts a Camera2 [CameraExtensionCharacteristics] extension mode to the corresponding
     * CameraX [CameraExtensionMode] value, or returns `null` for Camera2 modes that have no CameraX
     * equivalent (such as `EXTENSION_EYES_FREE_VIDEOGRAPHY` = 5).
     *
     * Unknown or vendor-defined hidden modes outside `0..5` pass through unchanged.
     */
    fun fromCamera2Mode(camera2Mode: Int): Int? =
        when (camera2Mode) {
            CameraExtensionCharacteristics.EXTENSION_BOKEH -> CameraExtensionMode.BOKEH
            CameraExtensionCharacteristics.EXTENSION_HDR -> CameraExtensionMode.HDR
            CameraExtensionCharacteristics.EXTENSION_NIGHT -> CameraExtensionMode.NIGHT
            CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH ->
                CameraExtensionMode.FACE_RETOUCH
            CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> CameraExtensionMode.AUTO
            CAMERA2_EXTENSION_EYES_FREE_VIDEOGRAPHY -> null
            else -> camera2Mode
        }
}
