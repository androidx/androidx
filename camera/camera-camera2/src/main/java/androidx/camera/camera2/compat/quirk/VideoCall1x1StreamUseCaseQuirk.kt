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

package androidx.camera.camera2.compat.quirk

import android.annotation.SuppressLint
import android.hardware.camera2.CameraCharacteristics
import android.os.Build
import androidx.camera.camera2.compat.quirk.Device.isGoogleDevice
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.core.impl.Quirk
import java.util.Locale

/**
 * QuirkSummary
 * - Bug Id: b/590571275
 * - Description: On affected Google Pixel models (`panther`, `shiba`, `tokay`, `caiman`, `komodo`,
 *   `frankel`, `mustang`, `grizzly`), configuring a `1080x1080` (`1:1`) non-still (`PRIV` or `YUV`)
 *   stream with `SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL` (`5`) on the logical front camera
 *   (`FrontMultiFov`) causes the camera HAL (`liblyric_hwl.so`) to abort the camera provider
 *   process (`SIGABRT` — `MultisensorController::AcquireProcessingContext` virtual-output size
 *   mismatch on `panther`, and `top_graph_for_camera_FrontMultiFov` `TuningNode` `INVALID_ARGUMENT:
 *   The crop limits are infeasible` on `shiba`, `tokay`, `caiman`, `komodo`, `frankel`, `mustang`,
 *   `grizzly`), even though both `1080x1080` and `SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL` are
 *   advertised as supported. Other Pixel models with `FrontMultiFov` (`cheetah`, `felix`, `comet`,
 *   `rango`) and single-FOV front cameras (`oriole`, `raven`, `lynx`, `tangorpro`, `akita`, `tegu`,
 *   `stallion`) stream `1080x1080` + `VIDEO_CALL` without crashing, so scoping is keyed to
 *   empirically verified `Build.DEVICE` codenames (`husky` and `blazer` were unavailable in the lab
 *   catalog at verification time). Falling back the capture session's stream use cases to `DEFAULT`
 *   when a `1080x1080` non-still `VIDEO_CALL` stream is present avoids the HAL crash while
 *   preserving `1080x1080` `1:1` preview and `VIDEO_CALL` on `4:3`/`16:9` resolutions.
 * - Device(s): Google Pixel 7 (`panther`), Pixel 8 (`shiba`), Pixel 9 (`tokay`), Pixel 9 Pro
 *   (`caiman`), Pixel 9 Pro XL (`komodo`), Pixel 10 (`frankel`), Pixel 10 Pro XL (`mustang`), Pixel
 *   11 Pro (`grizzly`) front camera
 *
 * @see androidx.camera.camera2.compat.workaround.VideoCall1x1StreamUseCaseCorrector
 */
@SuppressLint("CameraXQuirksClassDetector")
public class VideoCall1x1StreamUseCaseQuirk : Quirk {
    public companion object {
        private val AFFECTED_PIXEL_DEVICES =
            setOf(
                "panther", // Pixel 7
                "shiba", // Pixel 8
                "tokay", // Pixel 9
                "caiman", // Pixel 9 Pro
                "komodo", // Pixel 9 Pro XL
                "frankel", // Pixel 10
                "mustang", // Pixel 10 Pro XL
                "grizzly", // Pixel 11 Pro
            )

        public fun isEnabled(cameraMetadata: CameraMetadata): Boolean =
            isAffectedPixelDevice() &&
                cameraMetadata[CameraCharacteristics.LENS_FACING] ==
                    CameraCharacteristics.LENS_FACING_FRONT

        private fun isAffectedPixelDevice(): Boolean =
            isGoogleDevice() && AFFECTED_PIXEL_DEVICES.contains(Build.DEVICE.lowercase(Locale.US))
    }
}
