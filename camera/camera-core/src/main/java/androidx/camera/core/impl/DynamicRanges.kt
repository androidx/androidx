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
package androidx.camera.core.impl

import android.graphics.ImageFormat
import android.os.Build
import androidx.camera.core.DynamicRange
import androidx.core.util.Preconditions

/** Utility methods for handling dynamic range. */
public object DynamicRanges {

    /**
     * Resolves the surface-level [DynamicRange] to configure on a Camera2 `OutputConfiguration` for
     * the given [imageFormat].
     *
     * Android CTS (`FeatureCombinationTest`, `StillCaptureTest`), `OutputConfiguration`, and VINTF
     * `Stream.aidl` specify non-`STANDARD` 10-bit dynamic range profiles on `ImageFormat.PRIVATE`
     * ([ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE]) and [ImageFormat.YCBCR_P010]
     * (API 31+) surfaces. Unspecified surface formats ([ImageFormat.UNKNOWN]) also pass through
     * unchanged so callers wrapping untyped surfaces preserve their configured [DynamicRange].
     * Explicit non-10-bit formats such as [ImageFormat.JPEG], [ImageFormat.JPEG_R],
     * [ImageFormat.RAW_SENSOR], and [ImageFormat.YUV_420_888] resolve to [DynamicRange.SDR]
     * (`DynamicRangeProfiles.STANDARD`), even when co-existing in a 10-bit session whose
     * [StreamSpec] retains a 10-bit [DynamicRange].
     */
    @JvmStatic
    public fun resolveSurfaceDynamicRange(
        imageFormat: Int,
        dynamicRange: DynamicRange,
    ): DynamicRange {
        val isTenBitCompatibleOrUnspecifiedFormat =
            imageFormat == ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE ||
                imageFormat == ImageFormat.UNKNOWN ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    imageFormat == ImageFormat.YCBCR_P010)
        return if (isTenBitCompatibleOrUnspecifiedFormat) dynamicRange else DynamicRange.SDR
    }

    /**
     * Returns `true` if the test dynamic range can resolve to the fully specified dynamic range
     * set.
     *
     * A range can resolve if test fields are unspecified and appropriately match the fields of the
     * fully specified dynamic range, or the test fields exactly match the fields of the fully
     * specified dynamic range.
     */
    @JvmStatic
    public fun canResolve(
        dynamicRangeToTest: DynamicRange,
        fullySpecifiedDynamicRanges: Set<DynamicRange>,
    ): Boolean {
        return if (dynamicRangeToTest.isFullySpecified) {
            fullySpecifiedDynamicRanges.contains(dynamicRangeToTest)
        } else {
            fullySpecifiedDynamicRanges.firstOrNull { fullySpecifiedDynamicRange ->
                canResolveUnderSpecifiedTo(dynamicRangeToTest, fullySpecifiedDynamicRange)
            } != null
        }
    }

    /**
     * Returns a set of all possible matches from a set of dynamic ranges that may contain
     * under-specified dynamic ranges to a set that contains only fully-specified dynamic ranges.
     *
     * A dynamic range can resolve if test fields are unspecified and appropriately match the fields
     * of the fully specified dynamic range, or the test fields exactly match the fields of the
     * fully specified dynamic range.
     */
    @JvmStatic
    public fun findAllPossibleMatches(
        dynamicRangesToTest: Set<DynamicRange>,
        fullySpecifiedDynamicRanges: Set<DynamicRange>,
    ): Set<DynamicRange> {
        if (dynamicRangesToTest.isEmpty()) {
            throw IllegalArgumentException(
                "Candidate dynamic range set must contain at least 1 candidate dynamic range."
            )
        }
        return buildSet {
            dynamicRangesToTest.forEach {
                if (it.isFullySpecified) {
                    // Add matching fully-specified dynamic ranges directly
                    if (fullySpecifiedDynamicRanges.contains(it)) {
                        add(it)
                    }
                } else {
                    // Iterate through fully-specified dynamic ranges to find which could be used
                    // by the corresponding under-specified dynamic ranges
                    fullySpecifiedDynamicRanges.forEach { fullySpecifiedDynamicRange ->
                        if (canResolveUnderSpecifiedTo(it, fullySpecifiedDynamicRange)) {
                            add(fullySpecifiedDynamicRange)
                        }
                    }
                }
            }
        }
    }

    private fun canResolveUnderSpecifiedTo(
        underSpecifiedDynamicRange: DynamicRange,
        fullySpecifiedDynamicRange: DynamicRange,
    ): Boolean {
        return canMatchBitDepth(underSpecifiedDynamicRange, fullySpecifiedDynamicRange) &&
            canMatchEncoding(underSpecifiedDynamicRange, fullySpecifiedDynamicRange)
    }

    private fun canMatchBitDepth(
        dynamicRangeToTest: DynamicRange,
        fullySpecifiedDynamicRange: DynamicRange,
    ): Boolean {
        Preconditions.checkState(
            fullySpecifiedDynamicRange.isFullySpecified,
            "Fully specified " + "range is not actually fully specified.",
        )
        return if (dynamicRangeToTest.bitDepth == DynamicRange.BIT_DEPTH_UNSPECIFIED) {
            true
        } else {
            dynamicRangeToTest.bitDepth == fullySpecifiedDynamicRange.bitDepth
        }
    }

    private fun canMatchEncoding(
        dynamicRangeToTest: DynamicRange,
        fullySpecifiedDynamicRange: DynamicRange,
    ): Boolean {
        Preconditions.checkState(
            fullySpecifiedDynamicRange.isFullySpecified,
            "Fully specified " + "range is not actually fully specified.",
        )
        val encodingToTest = dynamicRangeToTest.encoding
        if (encodingToTest == DynamicRange.ENCODING_UNSPECIFIED) {
            return true
        }
        val fullySpecifiedEncoding = fullySpecifiedDynamicRange.encoding
        return if (
            encodingToTest == DynamicRange.ENCODING_HDR_UNSPECIFIED &&
                fullySpecifiedEncoding != DynamicRange.ENCODING_SDR &&
                fullySpecifiedEncoding != DynamicRange.ENCODING_SDR_SMPTE_2094_50
        ) {
            true
        } else {
            encodingToTest == fullySpecifiedEncoding
        }
    }
}
