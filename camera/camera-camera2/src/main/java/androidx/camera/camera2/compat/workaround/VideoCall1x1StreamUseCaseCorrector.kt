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

package androidx.camera.camera2.compat.workaround

import android.graphics.ImageFormat
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.util.Size
import androidx.camera.camera2.adapter.SurfaceConfigOptions
import androidx.camera.camera2.compat.quirk.CameraQuirks
import androidx.camera.camera2.compat.quirk.VideoCall1x1StreamUseCaseQuirk
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.SessionConfig

/**
 * Falls back all stream use cases in a capture session to `DEFAULT` when a `1080x1080` non-still
 * stream is configured with [CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL] on
 * cameras affected by [VideoCall1x1StreamUseCaseQuirk].
 *
 * CameraX requires either all streams in a session to carry non-`DEFAULT` stream use cases or none
 * (see [androidx.camera.camera2.internal.StreamUseCaseUtil]), so this workaround clears stream use
 * cases across the entire session whenever any output stream triggers the hardware defect.
 *
 * @see VideoCall1x1StreamUseCaseQuirk
 */
public class VideoCall1x1StreamUseCaseCorrector(private val cameraQuirks: CameraQuirks) {

    /**
     * Returns `true` if the session must fall back to `DEFAULT` stream use cases for all streams.
     */
    public fun shouldFallbackToDefault(
        sessionConfig: SessionConfig?,
        surfaceConfigOptionsMap: Map<DeferrableSurface, SurfaceConfigOptions>,
    ): Boolean {
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                sessionConfig == null ||
                !cameraQuirks.quirks.contains(VideoCall1x1StreamUseCaseQuirk::class.java)
        ) {
            return false
        }
        return sessionConfig.outputConfigs.any { outputConfig ->
            val surface = outputConfig.surface
            surface.prescribedSize == PROBLEMATIC_1X1_SIZE &&
                isNonStillFormat(surface.prescribedStreamFormat) &&
                surfaceConfigOptionsMap[surface]?.streamUseCase ==
                    CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_CALL.toLong()
        }
    }

    private fun isNonStillFormat(format: Int): Boolean =
        format == ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE ||
            format == ImageFormat.YUV_420_888

    private companion object {
        private val PROBLEMATIC_1X1_SIZE = Size(1080, 1080)
    }
}
