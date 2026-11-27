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

package androidx.camera.core.internal.compat.workaround

import android.util.Rational
import android.util.Size
import androidx.camera.core.DynamicRange
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.impl.MutableConfig
import androidx.camera.core.impl.SessionConfig.SESSION_TYPE_HIGH_SPEED
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig.OPTION_FORCE_ENABLE_SURFACE_PROCESSING
import androidx.camera.core.impl.utils.AspectRatioUtil.hasMatchingAspectRatio
import androidx.camera.core.impl.utils.UseCaseUtil.isVideoCapture
import androidx.camera.core.internal.compat.quirk.DeviceQuirks
import androidx.camera.core.internal.compat.quirk.HdrRepeatingRequestFailureQuirk

/**
 * Workaround to avoid an HDR VideoCapture outputting to the encoder surface together with a
 * repeating stream of a different aspect ratio.
 *
 * After resolutions are selected, surface processing is force enabled for the HDR VideoCapture if
 * no Preview has the same aspect ratio as the video. The camera then outputs to a SurfaceTexture
 * instead of the encoder surface.
 *
 * @see HdrRepeatingRequestFailureQuirk
 */
public object HdrVideoAspectRatioWorkaround {
    private val isQuirkEnabled: Boolean
        get() = DeviceQuirks.get(HdrRepeatingRequestFailureQuirk::class.java) != null

    /**
     * Returns whether surface processing should be force enabled for [useCase].
     *
     * Returns `true` when [useCase] is a 10-bit HDR VideoCapture and no Preview in [streamSpecs]
     * has the same aspect ratio as the video. [streamSpecs] should contain the use cases bound to
     * the camera. When VideoCapture is a child of a StreamSharing, the camera outputs to the
     * StreamSharing's SurfaceTexture, so it's not affected.
     */
    @JvmStatic
    public fun shouldForceEnableSurfaceProcessing(
        useCase: UseCase,
        streamSpecs: Map<UseCase, StreamSpec>,
    ): Boolean {
        if (!isQuirkEnabled || !useCase.isVideoCapture()) return false
        val videoStreamSpec = streamSpecs[useCase] ?: return false
        // Surface processing isn't supported by high speed sessions.
        if (videoStreamSpec.sessionType == SESSION_TYPE_HIGH_SPEED) return false
        if (!videoStreamSpec.dynamicRange.isHdr10Bit()) return false

        return streamSpecs.none { (otherUseCase, otherStreamSpec) ->
            otherUseCase is Preview &&
                otherStreamSpec.resolution.hasSameAspectRatio(videoStreamSpec.resolution)
        }
    }

    /** Force enables surface processing in the VideoCapture camera default [config]. */
    @JvmStatic
    public fun applySurfaceProcessingToVideoDefaultConfig(config: MutableConfig) {
        config.insertOption(OPTION_FORCE_ENABLE_SURFACE_PROCESSING, true)
    }

    // AspectRatioUtil.hasMatchingAspectRatio() allows mod 16 differences of the first size only,
    // so it's checked in both directions.
    private fun Size.hasSameAspectRatio(other: Size): Boolean =
        matchesAspectRatioOf(other) || other.matchesAspectRatioOf(this)

    private fun Size.matchesAspectRatioOf(other: Size): Boolean =
        other.height > 0 && hasMatchingAspectRatio(this, Rational(other.width, other.height))

    // Unlike DynamicRange.is10BitHdr(), it doesn't require a fully specified dynamic range, so
    // that HDR_UNSPECIFIED_10_BIT is included.
    private fun DynamicRange.isHdr10Bit(): Boolean =
        bitDepth == DynamicRange.BIT_DEPTH_10_BIT &&
            encoding != DynamicRange.ENCODING_SDR &&
            encoding != DynamicRange.ENCODING_SDR_SMPTE_2094_50
}
