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
import androidx.camera.camera2.pipe.CameraColorSpace
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.CameraMetadata.Companion.availableColorSpaceProfiles
import androidx.camera.camera2.pipe.CameraMetadata.Companion.supportsColorSpaceProfiles
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.ColorSpaceResolver as CoreColorSpaceResolver
import androidx.camera.core.impl.DynamicRanges
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import java.util.Collections

/**
 * Resolves and validates session-wide [ColorSpace] configurations against Camera2
 * `ColorSpaceProfiles` and stream formats/dynamic ranges.
 */
public class ColorSpaceResolver(
    private val cameraMetadata: CameraMetadata,
    private val isRepeatingStreamForced: Boolean = true,
) {

    /**
     * Resolves the single session-wide [ColorSpace] across [attachedSurfaces] and
     * [newUseCaseConfigs].
     *
     * @throws IllegalArgumentException if multiple conflicting non-[ColorSpace.UNSPECIFIED] color
     *   spaces are present.
     */
    public fun resolveSessionColorSpace(
        attachedSurfaces: List<AttachedSurfaceInfo>,
        newUseCaseConfigs: Collection<UseCaseConfig<*>>,
    ): ColorSpace {
        val colorSpaces = buildSet {
            for (surface in attachedSurfaces) {
                if (surface.colorSpace != ColorSpace.UNSPECIFIED) {
                    add(surface.colorSpace)
                }
            }
            for (config in newUseCaseConfigs) {
                val cs = config.getColorSpace(ColorSpace.UNSPECIFIED)
                if (cs != ColorSpace.UNSPECIFIED) {
                    add(cs)
                }
            }
        }
        require(colorSpaces.size <= 1) {
            "Conflicting session color spaces are not supported: $colorSpaces"
        }
        return colorSpaces.firstOrNull() ?: ColorSpace.UNSPECIFIED
    }

    /**
     * Validates that [sessionColorSpace] is supported by the camera's `ColorSpaceProfiles` across
     * every stream in [attachedSurfaces] and [newUseCaseConfigs] (plus the implicit `PRIVATE`
     * `MeteringRepeating` stream when no repeating stream is bound and [isRepeatingStreamForced] is
     * `true`).
     *
     * @throws IllegalArgumentException if [sessionColorSpace] is unsupported on the current API
     *   level, camera device, stream format, or resolved dynamic range.
     */
    public fun validateColorSpaceSupport(
        sessionColorSpace: ColorSpace,
        attachedSurfaces: List<AttachedSurfaceInfo>,
        newUseCaseConfigs: Collection<UseCaseConfig<*>>,
        resolvedDynamicRanges: Map<UseCaseConfig<*>, DynamicRange>,
    ) {
        if (sessionColorSpace == ColorSpace.UNSPECIFIED) {
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            require(sessionColorSpace == ColorSpace.SRGB) {
                "Color space $sessionColorSpace requires Android 14 (API 34) or higher."
            }
            return
        }

        Api34Impl.validateColorSpaceProfiles(
            cameraMetadata = cameraMetadata,
            sessionColorSpace = sessionColorSpace,
            attachedSurfaces = attachedSurfaces,
            newUseCaseConfigs = newUseCaseConfigs,
            resolvedDynamicRanges = resolvedDynamicRanges,
            isRepeatingStreamForced = isRepeatingStreamForced,
        )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Api34Impl {
        fun validateColorSpaceProfiles(
            cameraMetadata: CameraMetadata,
            sessionColorSpace: ColorSpace,
            attachedSurfaces: List<AttachedSurfaceInfo>,
            newUseCaseConfigs: Collection<UseCaseConfig<*>>,
            resolvedDynamicRanges: Map<UseCaseConfig<*>, DynamicRange>,
            isRepeatingStreamForced: Boolean,
        ) {
            val profiles =
                if (cameraMetadata.supportsColorSpaceProfiles) {
                    cameraMetadata.availableColorSpaceProfiles
                } else {
                    null
                }
            if (profiles == null) {
                require(sessionColorSpace == ColorSpace.SRGB) {
                    "Camera ${cameraMetadata.camera} does not advertise " +
                        "REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES for " +
                        "$sessionColorSpace."
                }
                return
            }

            val named =
                sessionColorSpace.toNamed()
                    ?: throw IllegalArgumentException("Unsupported ColorSpace: $sessionColorSpace")
            val cameraColorSpace =
                CameraColorSpace.fromColorSpaceNamed(named)
                    ?: throw IllegalArgumentException(
                        "Unsupported CameraColorSpace for $sessionColorSpace"
                    )

            val streamsToValidate = mutableListOf<Pair<Int, DynamicRange>>()
            for (surface in attachedSurfaces) {
                streamsToValidate.add(surface.imageFormat to surface.dynamicRange)
            }
            for (config in newUseCaseConfigs) {
                val dynamicRange = checkNotNull(resolvedDynamicRanges[config])
                for (format in config.inputFormats) {
                    streamsToValidate.add(format to dynamicRange)
                }
            }

            // When only non-repeating UseCases (e.g. standalone ImageCapture) are bound and
            // repeating stream is forced, UseCaseManager attaches MeteringRepeating (PRIVATE).
            // Validate PRIVATE upfront so both isSessionConfigSupported and bindToLifecycle reject
            // devices that advertise JPEG P3 without PRIVATE P3.
            if (
                isRepeatingStreamForced &&
                    streamsToValidate.isNotEmpty() &&
                    !hasRepeatingStream(attachedSurfaces, newUseCaseConfigs)
            ) {
                val supportedFormats =
                    profiles.getSupportedImageFormatsForColorSpace(cameraColorSpace)
                require(StreamFormat.PRIVATE in supportedFormats) {
                    "Color space $sessionColorSpace requires PRIVATE stream support for " +
                        "MeteringRepeating on camera ${cameraMetadata.camera}, but supported " +
                        "formats are $supportedFormats."
                }
                val meteringDynamicRange =
                    streamsToValidate.firstOrNull { it.second != DynamicRange.SDR }?.second
                        ?: DynamicRange.SDR
                val supportedPrivateDrProfiles =
                    profiles.getSupportedDynamicRangeProfiles(
                        cameraColorSpace,
                        StreamFormat.PRIVATE,
                    )
                val meteringCandidateProfiles =
                    DynamicRangeConversions.dynamicRangeToProfiles(meteringDynamicRange).map {
                        OutputStream.DynamicRangeProfile(it)
                    }
                require(meteringCandidateProfiles.any { it in supportedPrivateDrProfiles }) {
                    "Color space $sessionColorSpace requires PRIVATE $meteringDynamicRange " +
                        "dynamic range support for MeteringRepeating on camera " +
                        "${cameraMetadata.camera}, but supported profiles are " +
                        "$supportedPrivateDrProfiles."
                }
            }

            for ((format, dynamicRange) in streamsToValidate) {
                val streamFormat = StreamFormat(format)
                val supportedColorSpaces = profiles.getSupportedColorSpaces(streamFormat)
                require(cameraColorSpace in supportedColorSpaces) {
                    "Color space $sessionColorSpace is not supported for format " +
                        "0x${Integer.toHexString(format)} on camera ${cameraMetadata.camera}. " +
                        "Supported color spaces: $supportedColorSpaces."
                }

                val supportedDrProfiles =
                    profiles.getSupportedDynamicRangeProfiles(cameraColorSpace, streamFormat)
                val candidateProfiles =
                    DynamicRangeConversions.dynamicRangeToProfiles(dynamicRange).map {
                        OutputStream.DynamicRangeProfile(it)
                    }
                require(candidateProfiles.any { it in supportedDrProfiles }) {
                    "Color space $sessionColorSpace with dynamic range $dynamicRange is not " +
                        "supported for format 0x${Integer.toHexString(format)} on camera " +
                        "${cameraMetadata.camera}. Supported dynamic range profiles: " +
                        "$supportedDrProfiles."
                }
            }
        }

        private fun hasRepeatingStream(
            attachedSurfaces: List<AttachedSurfaceInfo>,
            newUseCaseConfigs: Collection<UseCaseConfig<*>>,
        ): Boolean {
            val hasAttachedRepeating = attachedSurfaces.any { surface ->
                surface.captureTypes.any { it != CaptureType.IMAGE_CAPTURE }
            }
            if (hasAttachedRepeating) return true

            return newUseCaseConfigs.any { config ->
                if (config.containsOption(UseCaseConfig.OPTION_CAPTURE_TYPE)) {
                    config.captureType != CaptureType.IMAGE_CAPTURE
                } else {
                    config.inputFormat == ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
                }
            }
        }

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
