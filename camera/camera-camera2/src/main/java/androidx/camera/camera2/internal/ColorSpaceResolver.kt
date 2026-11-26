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

package androidx.camera.camera2.internal

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.availableColorSpaceProfiles
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsColorSpaceProfiles
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.impl.ColorSpaceResolver as CoreColorSpaceResolver
import androidx.camera.core.impl.DynamicRanges
import java.util.Collections

/**
 * Resolves and queries session-wide [ColorSpace] configurations against Camera2
 * `ColorSpaceProfiles` and stream formats/dynamic ranges.
 */
public class ColorSpaceResolver {
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Api34Impl {
        fun getSupportedColorSpaces(
            cameraMetadata: CameraMetadata,
            matchedDynamicRanges: Set<DynamicRange>,
        ): Set<ColorSpace> {
            val profiles =
                if (cameraMetadata.supportsColorSpaceProfiles) {
                    cameraMetadata.availableColorSpaceProfiles
                } else {
                    null
                }
            if (profiles == null) {
                return if (DynamicRange.SDR in matchedDynamicRanges) {
                    setOf(ColorSpace.SRGB)
                } else {
                    emptySet()
                }
            }

            val result = mutableSetOf<ColorSpace>()

            for (matchedDr in matchedDynamicRanges) {
                for (profileLong in DynamicRangeConversions.dynamicRangeToProfiles(matchedDr)) {
                    val cameraColorSpaces =
                        profiles.getSupportedColorSpacesForDynamicRange(
                            StreamFormat.PRIVATE,
                            OutputStream.DynamicRangeProfile(profileLong),
                        )
                    for (cameraColorSpace in cameraColorSpaces) {
                        val named = cameraColorSpace.toColorSpaceNamed() ?: continue
                        val cs = ColorSpace.fromNamed(named)
                        if (cs == ColorSpace.UNSPECIFIED) continue
                        val allowedDrs =
                            CoreColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(cs)
                        if (allowedDrs == null || matchedDr in allowedDrs) {
                            result.add(cs)
                        }
                    }
                }
            }
            return Collections.unmodifiableSet(result)
        }
    }

    public companion object {
        /**
         * Queries the set of [ColorSpace]s supported by [cameraMetadata] for [dynamicRange] on a
         * standard `PRIVATE` stream, intersected with the CameraX Compatibility Matrix.
         */
        @JvmStatic
        public fun getSupportedColorSpaces(
            cameraMetadata: CameraMetadata,
            supportedDynamicRanges: Set<DynamicRange>,
            dynamicRange: DynamicRange,
        ): Set<ColorSpace> {
            val matchedDynamicRanges =
                DynamicRanges.findAllPossibleMatches(setOf(dynamicRange), supportedDynamicRanges)
            if (matchedDynamicRanges.isEmpty()) {
                return emptySet()
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return if (DynamicRange.SDR in matchedDynamicRanges) {
                    setOf(ColorSpace.SRGB)
                } else {
                    emptySet()
                }
            }

            return Api34Impl.getSupportedColorSpaces(cameraMetadata, matchedDynamicRanges)
        }
    }
}
