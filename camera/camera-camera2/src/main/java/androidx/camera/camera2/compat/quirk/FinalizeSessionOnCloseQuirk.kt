/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.camera2.compat.quirk

import android.annotation.SuppressLint
import android.os.Build
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.isHardwareLevelLegacy
import androidx.camera.core.impl.Quirk

/**
 * A quirk that finalizes [androidx.camera.camera2.pipe.compat.CaptureSessionState] immediately when
 * the CameraGraph is stopped or closed on non-LEGACY OPPO, OnePlus and Realme "CPH" devices.
 *
 * QuirkSummary
 * - Bug Id: 277310425, 583056401
 * - Description: During shutdown on CPH devices, the app can experience ANRs if the previous
 *   capture session is not finalized promptly to release Surfaces. This quirk is not applied to
 *   LEGACY Camera2 devices (such as CPH1803), since finalizing immediately releases output Surfaces
 *   while CameraDeviceGLThread is still rendering frames before the LEGACY device-close sequence
 *   (b/130759707) completes, causing EINVAL (-22) errors. CameraGraphConfigProvider additionally
 *   keeps CameraPipe's default (OFF) ordering on LEGACY hardware even if this quirk is forced.
 * - Device(s): OPPO, OnePlus and Realme devices with Build.MODEL starting with "cph" on non-LEGACY
 *   Camera2 hardware levels.
 */
@SuppressLint("CameraXQuirksClassDetector")
public class FinalizeSessionOnCloseQuirk : Quirk {
    public companion object {
        @JvmStatic
        public fun isEnabled(cameraMetadata: CameraMetadata): Boolean =
            !cameraMetadata.isHardwareLevelLegacy &&
                (Device.isOppoDevice() || Device.isOnePlusDevice() || Device.isRealmeDevice()) &&
                Build.MODEL.startsWith("cph", ignoreCase = true)
    }
}
