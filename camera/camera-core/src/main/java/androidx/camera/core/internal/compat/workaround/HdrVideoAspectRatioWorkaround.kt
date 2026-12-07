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
import androidx.camera.core.AspectRatio
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.impl.feature.DynamicRangeFeature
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
 * Two steps are taken:
 * - Before resolutions are selected, a Preview without app resolution settings prefers 16:9
 *   resolutions when it is bound with an HDR VideoCapture, so that it usually has the same aspect
 *   ratio as the video.
 * - After resolutions are selected, surface processing is force enabled for the HDR VideoCapture if
 *   it's bound with a Preview or ImageAnalysis of a different aspect ratio. The camera then outputs
 *   to a SurfaceTexture instead of the encoder surface. Without a Preview, the metering repeating
 *   stream added by the camera implementation uses the aspect ratio of the video instead.
 *
 * @see HdrRepeatingRequestFailureQuirk
 */
public object HdrVideoAspectRatioWorkaround {
    /** Returns whether [HdrRepeatingRequestFailureQuirk] is enabled on this device. */
    @JvmStatic
    public fun isQuirkEnabled(): Boolean =
        DeviceQuirks.get(HdrRepeatingRequestFailureQuirk::class.java) != null

    /**
     * Returns the preferred default aspect ratio for a Preview bound together with [useCases].
     *
     * Returns [AspectRatio.RATIO_16_9] when the quirk is enabled and [useCases] contain a
     * VideoCapture that requests a 10-bit HDR dynamic range, or [AspectRatio.RATIO_DEFAULT]
     * otherwise.
     */
    @JvmStatic
    @AspectRatio.Ratio
    public fun getDefaultPreviewAspectRatio(useCases: Collection<UseCase>): Int =
        if (
            isQuirkEnabled() &&
                useCases.any { it.isVideoCapture() && it.getRequestedDynamicRange().isHdr10Bit() }
        ) {
            AspectRatio.RATIO_16_9
        } else {
            AspectRatio.RATIO_DEFAULT
        }

    /**
     * Returns whether surface processing should be force enabled for [useCase].
     *
     * Returns `true` when [useCase] is a 10-bit HDR VideoCapture and [streamSpecs] contains a
     * Preview or ImageAnalysis with a different aspect ratio from the video. [streamSpecs] should
     * contain the use cases bound to the camera. When VideoCapture is a child of a StreamSharing,
     * the camera outputs to the StreamSharing's SurfaceTexture, so it's not affected.
     */
    @JvmStatic
    public fun shouldForceEnableSurfaceProcessing(
        useCase: UseCase,
        streamSpecs: Map<UseCase, StreamSpec>,
    ): Boolean {
        if (!isQuirkEnabled() || !useCase.isVideoCapture()) return false
        val videoStreamSpec = streamSpecs[useCase] ?: return false
        // Surface processing isn't supported by high speed sessions.
        if (videoStreamSpec.sessionType == SESSION_TYPE_HIGH_SPEED) return false
        if (!videoStreamSpec.dynamicRange.isHdr10Bit()) return false

        return streamSpecs.any { (otherUseCase, otherStreamSpec) ->
            (otherUseCase is Preview || otherUseCase is ImageAnalysis) &&
                !hasSameAspectRatio(otherStreamSpec.resolution, videoStreamSpec.resolution)
        }
    }

    /** Force enables surface processing in the VideoCapture camera default [config]. */
    @JvmStatic
    public fun applySurfaceProcessingToVideoDefaultConfig(config: MutableConfig) {
        config.insertOption(OPTION_FORCE_ENABLE_SURFACE_PROCESSING, true)
    }

    /**
     * Returns whether [size1] and [size2] have the same aspect ratio, allowing mod 16 differences
     * in either size.
     */
    @JvmStatic
    public fun hasSameAspectRatio(size1: Size, size2: Size): Boolean =
        size1.matchesAspectRatioOf(size2) || size2.matchesAspectRatioOf(size1)

    private fun Size.matchesAspectRatioOf(other: Size): Boolean =
        other.width > 0 &&
            other.height > 0 &&
            hasMatchingAspectRatio(this, Rational(other.width, other.height))

    // The dynamic range set by a feature group is only merged into the config later in the
    // binding flow, so it's checked first.
    private fun UseCase.getRequestedDynamicRange(): DynamicRange {
        val featureGroup = featureGroup ?: return currentConfig.dynamicRange
        return featureGroup.filterIsInstance<DynamicRangeFeature>().firstOrNull()?.dynamicRange
            ?: DynamicRangeFeature.DEFAULT_DYNAMIC_RANGE
    }

    // Unlike DynamicRange.is10BitHdr(), it doesn't require a fully specified dynamic range, so
    // that HDR_UNSPECIFIED_10_BIT is included.
    private fun DynamicRange.isHdr10Bit(): Boolean =
        bitDepth == DynamicRange.BIT_DEPTH_10_BIT &&
            encoding != DynamicRange.ENCODING_SDR &&
            encoding != DynamicRange.ENCODING_SDR_SMPTE_2094_50
}
