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

package androidx.camera.video.internal.compat.quirk

import android.annotation.SuppressLint
import android.os.Build
import android.util.Size
import androidx.camera.core.impl.Quirk
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_BT709
import androidx.camera.video.internal.encoder.VideoEncoderDataSpace.ENCODER_DATA_SPACE_UNSPECIFIED
import java.util.Locale

/**
 * QuirkSummary
 * - Bug Id: 575331404
 * - Description: Quirk indicates that on affected devices, when recording SDR video directly from
 *   the camera to the video encoder (without OpenGL processing) and leaving the encoder data space
 *   unspecified, `MediaCodec` assigns `HAL_DATASPACE_BT2020_ITU` as the input surface's default
 *   data space at UHD resolutions, and the Camera HAL fails to override it on queued buffers. As a
 *   result, the encoder/muxer tags 8-bit SDR video with `MediaFormat.COLOR_STANDARD_BT2020`, which
 *   causes reddish color distortion during playback. The workaround explicitly configures
 *   [ENCODER_DATA_SPACE_BT709] for UHD resolutions on the direct path while leaving non-UHD
 *   resolutions and already-specified (e.g. HDR) data spaces unchanged.
 * - Device(s): Motorola Edge 30, Xiaomi Redmi Note 8, Xiaomi Redmi Note 10 (M2101K7AG), POCO X3 Pro
 *   (M2102J20SG)
 */
@SuppressLint("CameraXQuirksClassDetector")
public object CameraHalNotSetDataSpaceQuirk : Quirk {

    // Mirrors Android frameworks/av ColorUtils::setDefaultCodecColorAspectsIfNeeded() threshold
    // where MediaCodec defaults unspecified video encoder color aspects to BT.2020.
    private const val UHD_DIMENSION_THRESHOLD = 3840
    private const val UHD_AREA_THRESHOLD = 3840L * 1634L

    private val XIAOMI_AFFECTED_MODELS =
        setOf(
            "redmi note 8",
            "m2101k7ag", // Redmi Note 10 (sunny_global)
            "m2102j20sg", // POCO X3 Pro (vayu_eea)
        )

    @JvmStatic public fun load(): Boolean = isMotorolaEdge30 || isAffectedXiaomiDevice

    /**
     * Returns the suggested [VideoEncoderDataSpace] for an unspecified direct-path SDR encoder
     * configuration at the given [resolution].
     */
    public fun getSuggestedDataSpace(resolution: Size): VideoEncoderDataSpace =
        if (isUhdResolution(resolution)) {
            ENCODER_DATA_SPACE_BT709
        } else {
            ENCODER_DATA_SPACE_UNSPECIFIED
        }

    private fun isUhdResolution(resolution: Size): Boolean {
        val width = resolution.width
        val height = resolution.height
        if (width <= 0 || height <= 0) {
            return false
        }
        return width >= UHD_DIMENSION_THRESHOLD ||
            height >= UHD_DIMENSION_THRESHOLD ||
            width.toLong() * height.toLong() >= UHD_AREA_THRESHOLD
    }

    private val isMotorolaEdge30: Boolean
        get() =
            "motorola".equals(Build.BRAND, ignoreCase = true) &&
                "motorola edge 30".equals(Build.MODEL, ignoreCase = true)

    private val isAffectedXiaomiDevice: Boolean
        get() =
            ("xiaomi".equals(Build.MANUFACTURER, ignoreCase = true) ||
                "xiaomi".equals(Build.BRAND, ignoreCase = true) ||
                "redmi".equals(Build.BRAND, ignoreCase = true) ||
                "poco".equals(Build.BRAND, ignoreCase = true)) &&
                Build.MODEL.lowercase(Locale.US) in XIAOMI_AFFECTED_MODELS
}
