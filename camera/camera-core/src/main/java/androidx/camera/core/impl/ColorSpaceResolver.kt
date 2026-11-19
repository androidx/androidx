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

package androidx.camera.core.impl

import androidx.annotation.RestrictTo
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType

/**
 * Resolves and validates [ColorSpace] compatibility with [DynamicRange]s across attached surfaces
 * and new [UseCaseConfig]s.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public object ColorSpaceResolver {

    /**
     * Returns the set of fully-specified [DynamicRange]s compatible with [colorSpace], or `null` if
     * [colorSpace] is [ColorSpace.UNSPECIFIED] (no color space constraint).
     */
    @JvmStatic
    public fun getAllowedFullySpecifiedDynamicRanges(colorSpace: ColorSpace): Set<DynamicRange>? =
        when (colorSpace) {
            ColorSpace.UNSPECIFIED -> null
            ColorSpace.BT2020_HLG -> setOf(DynamicRange.HLG_10_BIT)
            ColorSpace.BT2020_PQ -> setOf(DynamicRange.HDR10_10_BIT, DynamicRange.HDR10_PLUS_10_BIT)
            else -> setOf(DynamicRange.SDR)
        }

    /**
     * Validates that the merged [useCaseConfigs] and [existingSurfaces] are compatible with
     * [colorSpace] under the CameraX ColorSpace x DynamicRange Compatibility Matrix.
     *
     * @throws IllegalArgumentException if any stream's dynamic range is incompatible with
     *   [colorSpace], or if an HDR color space has no compatible HDR stream.
     */
    @JvmStatic
    @JvmOverloads
    public fun validateDynamicRangeCompatibility(
        colorSpace: ColorSpace,
        useCaseConfigs: Collection<UseCaseConfig<*>>,
        existingSurfaces: Collection<AttachedSurfaceInfo> = emptyList(),
    ) {
        val allowedDynamicRanges = getAllowedFullySpecifiedDynamicRanges(colorSpace) ?: return
        if (useCaseConfigs.isEmpty() && existingSurfaces.isEmpty()) return

        val isSdrOnlyColorSpace = allowedDynamicRanges == setOf(DynamicRange.SDR)
        if (isSdrOnlyColorSpace) {
            for (surface in existingSurfaces) {
                require(DynamicRanges.canResolve(surface.dynamicRange, allowedDynamicRanges)) {
                    "Color space $colorSpace is incompatible with attached dynamic range " +
                        "${surface.dynamicRange}."
                }
            }
            for (config in useCaseConfigs) {
                require(DynamicRanges.canResolve(config.dynamicRange, allowedDynamicRanges)) {
                    "Color space $colorSpace is incompatible with dynamic range " +
                        "${config.dynamicRange} on ${config.getTargetName(config.toString())}."
                }
            }
            return
        }

        // HDR color space (e.g. BT2020_HLG or BT2020_PQ): every non-ImageCapture stream must
        // resolve to the required HDR encoding, and at least one stream in the session must
        // resolve to that HDR encoding.
        var hasCompatibleHdrStream = false
        for (surface in existingSurfaces) {
            val isSdrStillCapture =
                surface.captureTypes == listOf(CaptureType.IMAGE_CAPTURE) &&
                    surface.dynamicRange == DynamicRange.SDR
            if (!isSdrStillCapture) {
                require(DynamicRanges.canResolve(surface.dynamicRange, allowedDynamicRanges)) {
                    "Color space $colorSpace is incompatible with attached dynamic range " +
                        "${surface.dynamicRange}."
                }
                hasCompatibleHdrStream = true
            }
        }
        for (config in useCaseConfigs) {
            val captureType =
                if (config.containsOption(UseCaseConfig.OPTION_CAPTURE_TYPE)) {
                    config.captureType
                } else {
                    null
                }
            val isSdrStillCapture =
                captureType == CaptureType.IMAGE_CAPTURE && config.dynamicRange == DynamicRange.SDR
            if (!isSdrStillCapture) {
                require(DynamicRanges.canResolve(config.dynamicRange, allowedDynamicRanges)) {
                    "Color space $colorSpace is incompatible with dynamic range " +
                        "${config.dynamicRange} on ${config.getTargetName(config.toString())}."
                }
                hasCompatibleHdrStream = true
            }
        }
        require(hasCompatibleHdrStream) {
            "Color space $colorSpace requires a compatible HDR stream ($allowedDynamicRanges)."
        }
    }
}
