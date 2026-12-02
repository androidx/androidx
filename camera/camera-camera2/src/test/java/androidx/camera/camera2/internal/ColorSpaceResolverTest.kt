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

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT
import android.hardware.camera2.params.DynamicRangeProfiles
import android.os.Build
import android.util.Size
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.CameraColorSpace
import androidx.camera.camera2.pipe.CameraColorSpaceProfiles
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.impl.AttachedSurfaceInfo
import androidx.camera.core.impl.ImageInputConfig
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.SurfaceConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class ColorSpaceResolverTest {

    @Test
    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun getSupportedColorSpaces_belowApi34_returnsSrgbForSdrAndEmptyForHdr() {
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.SRGB,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                    )
            )
        val metadata = createColorSpaceMetadata(profiles)
        val supportedDrs = setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)

        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(metadata, supportedDrs, DynamicRange.SDR)
            )
            .containsExactly(ColorSpace.SRGB)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.UNSPECIFIED,
                )
            )
            .containsExactly(ColorSpace.SRGB)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.HLG_10_BIT,
                )
            )
            .isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSupportedColorSpaces_api34WithoutColorSpaceProfilesCapability_returnsSrgbBaseline() {
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                    )
            )
        val metadata =
            FakeCameraMetadata(
                metadata = mapOf(CameraMetadata.CAMERA_AVAILABLE_COLOR_SPACE_PROFILES to profiles)
            )
        val supportedDrs = setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT)

        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(metadata, supportedDrs, DynamicRange.SDR)
            )
            .containsExactly(ColorSpace.SRGB)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.HLG_10_BIT,
                )
            )
            .isEmpty()
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSupportedColorSpaces_api34WithProfiles_filtersByDynamicRangeAndMatrix() {
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.SRGB,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        // Even if a buggy HAL advertises BT2020_HLG for STANDARD or Dolby Vision,
                        // the compatibility matrix filters them out.
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.PRIVATE,
                            setOf(
                                OutputStream.DynamicRangeProfile.STANDARD,
                                OutputStream.DynamicRangeProfile.HLG10,
                                OutputStream.DynamicRangeProfile.DOLBY_VISION_10B_HDR_OEM,
                            ),
                        ),
                    )
            )
        val metadata = createColorSpaceMetadata(profiles)
        val supportedDrs =
            setOf(DynamicRange.SDR, DynamicRange.HLG_10_BIT, DynamicRange.DOLBY_VISION_10_BIT)

        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(metadata, supportedDrs, DynamicRange.SDR)
            )
            .containsExactly(ColorSpace.SRGB, ColorSpace.DISPLAY_P3)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.HLG_10_BIT,
                )
            )
            .containsExactly(ColorSpace.BT2020_HLG)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.HDR_UNSPECIFIED_10_BIT,
                )
            )
            .containsExactly(ColorSpace.BT2020_HLG)
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.DOLBY_VISION_10_BIT,
                )
            )
            .isEmpty()
        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(
                    metadata,
                    supportedDrs,
                    DynamicRange.UNSPECIFIED,
                )
            )
            .containsExactly(ColorSpace.SRGB, ColorSpace.DISPLAY_P3, ColorSpace.BT2020_HLG)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun getSupportedColorSpaces_api34WithProfiles_excludesNonPrivateOnlyColorSpaces() {
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.SRGB,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        // Advertised only for JPEG, not PRIVATE.
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                    )
            )
        val metadata = createColorSpaceMetadata(profiles)
        val supportedDrs = setOf(DynamicRange.SDR)

        assertThat(
                ColorSpaceResolver.getSupportedColorSpaces(metadata, supportedDrs, DynamicRange.SDR)
            )
            .containsExactly(ColorSpace.SRGB)
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun validateColorSpaceSupport_checksFormatsMeteringRepeatingRawAndDrProfiles() {
        val profilesWithoutRawOrYuv =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG_R,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                    )
            )
        val resolver = ColorSpaceResolver(createColorSpaceMetadata(profilesWithoutRawOrYuv))

        val previewConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, ImageFormat.PRIVATE).useCaseConfig
        val jpegConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG).useCaseConfig
        val jpegRConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG_R).useCaseConfig
        val rawConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.RAW_SENSOR)
                .useCaseConfig
        val rawJpegConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.RAW_SENSOR)
                .apply {
                    mutableConfig.insertOption(
                        ImageInputConfig.OPTION_SECONDARY_INPUT_FORMAT,
                        ImageFormat.JPEG,
                    )
                }
                .useCaseConfig
        val yuvAnalysisConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_ANALYSIS, ImageFormat.YUV_420_888)
                .useCaseConfig

        // PRIVATE + JPEG_R succeeds when both list STANDARD dynamic range profile
        resolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            emptyList(),
            listOf(previewConfig, jpegRConfig),
            mapOf(previewConfig to DynamicRange.SDR, jpegRConfig to DynamicRange.SDR),
        )

        // RAW_SENSOR fails when absent from profiles (no RAW exemption)
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig, rawConfig),
                mapOf(previewConfig to DynamicRange.SDR, rawConfig to DynamicRange.SDR),
            )
        }

        // Multi-format RAW_SENSOR + JPEG fails when RAW_SENSOR is missing from profiles
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig, rawJpegConfig),
                mapOf(previewConfig to DynamicRange.SDR, rawJpegConfig to DynamicRange.SDR),
            )
        }

        // RAW_SENSOR and multi-format RAW_SENSOR + JPEG succeed when RAW_SENSOR is listed
        val profilesWithRaw =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.RAW_SENSOR,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                    )
            )
        val rawSupportedResolver = ColorSpaceResolver(createColorSpaceMetadata(profilesWithRaw))
        rawSupportedResolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            emptyList(),
            listOf(previewConfig, rawConfig),
            mapOf(previewConfig to DynamicRange.SDR, rawConfig to DynamicRange.SDR),
        )
        rawSupportedResolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            emptyList(),
            listOf(previewConfig, rawJpegConfig),
            mapOf(previewConfig to DynamicRange.SDR, rawJpegConfig to DynamicRange.SDR),
        )

        // Adding YUV_420_888 fails when YUV_420_888 does not support DISPLAY_P3
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig, yuvAnalysisConfig),
                mapOf(previewConfig to DynamicRange.SDR, yuvAnalysisConfig to DynamicRange.SDR),
            )
        }

        // Dynamic range mismatch on JPEG / JPEG_R is rejected (no BLOB DR exemption)
        val hdrOnlyJpegProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.JPEG_R,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                    )
            )
        val hdrJpegResolver = ColorSpaceResolver(createColorSpaceMetadata(hdrOnlyJpegProfiles))
        assertThrows(IllegalArgumentException::class.java) {
            hdrJpegResolver.validateColorSpaceSupport(
                ColorSpace.BT2020_HLG,
                emptyList(),
                listOf(previewConfig, jpegConfig),
                mapOf(previewConfig to DynamicRange.HLG_10_BIT, jpegConfig to DynamicRange.SDR),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            hdrJpegResolver.validateColorSpaceSupport(
                ColorSpace.BT2020_HLG,
                emptyList(),
                listOf(previewConfig, jpegRConfig),
                mapOf(
                    previewConfig to DynamicRange.HLG_10_BIT,
                    jpegRConfig to DynamicRange.HLG_10_BIT,
                ),
            )
        }

        // Standalone JPEG ImageCapture fails when PRIVATE is missing and repeating stream is forced
        val jpegOnlyProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        )
                    )
            )
        val forcedRepeatingResolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(jpegOnlyProfiles),
                isRepeatingStreamForced = true,
            )
        assertThrows(IllegalArgumentException::class.java) {
            forcedRepeatingResolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(jpegConfig),
                mapOf(jpegConfig to DynamicRange.SDR),
            )
        }

        // Succeeds when repeating stream is NOT forced
        val nonForcedResolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(jpegOnlyProfiles),
                isRepeatingStreamForced = false,
            )
        nonForcedResolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            emptyList(),
            listOf(jpegConfig),
            mapOf(jpegConfig to DynamicRange.SDR),
        )

        // Standalone ImageAnalysis (YUV_420_888) is a repeating stream, so PRIVATE is not required
        val yuvOnlyProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.YUV_420_888,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        )
                    )
            )
        val yuvForcedResolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(yuvOnlyProfiles),
                isRepeatingStreamForced = true,
            )
        yuvForcedResolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            emptyList(),
            listOf(yuvAnalysisConfig),
            mapOf(yuvAnalysisConfig to DynamicRange.SDR),
        )

        // Fails when PRIVATE is listed for DISPLAY_P3 without STANDARD dynamic range profile
        val privateWithoutStandardProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                    )
            )
        val missingStandardResolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(privateWithoutStandardProfiles),
                isRepeatingStreamForced = true,
            )
        assertThrows(IllegalArgumentException::class.java) {
            missingStandardResolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(jpegConfig),
                mapOf(jpegConfig to DynamicRange.SDR),
            )
        }

        // Standalone HDR ImageCapture (JPEG_R + HLG_10_BIT) succeeds under BT2020_HLG when
        // both JPEG_R and PRIVATE support HLG10 and repeating stream is forced
        val hdrMeteringProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.JPEG_R,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                        ProfileEntry(
                            CameraColorSpace.BT2020_HLG,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.HLG10),
                        ),
                    )
            )
        val hdrJpegRConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG_R).useCaseConfig
        val hdrForcedResolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(hdrMeteringProfiles),
                isRepeatingStreamForced = true,
            )
        hdrForcedResolver.validateColorSpaceSupport(
            ColorSpace.BT2020_HLG,
            emptyList(),
            listOf(hdrJpegRConfig),
            mapOf(hdrJpegRConfig to DynamicRange.HLG_10_BIT),
        )
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun validateColorSpaceSupport_validatesAttachedSurfacesAndRecognizesAttachedRepeatingStream() {
        val yuvAndJpegProfiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.YUV_420_888,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.JPEG,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        ),
                    )
            )
        val resolver =
            ColorSpaceResolver(
                createColorSpaceMetadata(yuvAndJpegProfiles),
                isRepeatingStreamForced = true,
            )
        val jpegConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG).useCaseConfig
        val attachedAnalysis =
            createAttachedSurfaceInfo(
                imageFormat = ImageFormat.YUV_420_888,
                dynamicRange = DynamicRange.SDR,
                captureTypes = listOf(CaptureType.IMAGE_ANALYSIS),
                colorSpace = ColorSpace.DISPLAY_P3,
            )

        // Attached repeating IMAGE_ANALYSIS satisfies repeating-stream requirement without PRIVATE
        resolver.validateColorSpaceSupport(
            ColorSpace.DISPLAY_P3,
            listOf(attachedAnalysis),
            listOf(jpegConfig),
            mapOf(jpegConfig to DynamicRange.SDR),
        )

        // Unsupported attached surface format (PRIVATE absent from profiles) is rejected
        val attachedUnsupportedPreview =
            createAttachedSurfaceInfo(
                imageFormat = ImageFormat.PRIVATE,
                dynamicRange = DynamicRange.SDR,
                captureTypes = listOf(CaptureType.PREVIEW),
                colorSpace = ColorSpace.DISPLAY_P3,
            )
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                listOf(attachedUnsupportedPreview),
                listOf(jpegConfig),
                mapOf(jpegConfig to DynamicRange.SDR),
            )
        }

        // Attached surface with mismatched dynamic range is rejected
        val attachedMismatchedDr =
            createAttachedSurfaceInfo(
                imageFormat = ImageFormat.YUV_420_888,
                dynamicRange = DynamicRange.HLG_10_BIT,
                captureTypes = listOf(CaptureType.IMAGE_ANALYSIS),
                colorSpace = ColorSpace.DISPLAY_P3,
            )
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                listOf(attachedMismatchedDr),
                emptyList(),
                emptyMap(),
            )
        }
    }

    @Test
    fun resolveSessionColorSpace_resolvesSingleAndRejectsConflicts() {
        val resolver = ColorSpaceResolver(FakeCameraMetadata())
        val unspecifiedConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, ImageFormat.PRIVATE).useCaseConfig
        val p3Config =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, ImageFormat.PRIVATE)
                .apply {
                    mutableConfig.insertOption(
                        androidx.camera.core.impl.UseCaseConfig.OPTION_COLOR_SPACE,
                        ColorSpace.DISPLAY_P3,
                    )
                }
                .useCaseConfig
        val srgbConfig =
            FakeUseCaseConfig.Builder(CaptureType.IMAGE_CAPTURE, ImageFormat.JPEG)
                .apply {
                    mutableConfig.insertOption(
                        androidx.camera.core.impl.UseCaseConfig.OPTION_COLOR_SPACE,
                        ColorSpace.SRGB,
                    )
                }
                .useCaseConfig
        val attachedP3Preview =
            createAttachedSurfaceInfo(
                imageFormat = ImageFormat.PRIVATE,
                dynamicRange = DynamicRange.SDR,
                captureTypes = listOf(CaptureType.PREVIEW),
                colorSpace = ColorSpace.DISPLAY_P3,
            )

        assertThat(resolver.resolveSessionColorSpace(emptyList(), listOf(unspecifiedConfig)))
            .isEqualTo(ColorSpace.UNSPECIFIED)
        assertThat(
                resolver.resolveSessionColorSpace(emptyList(), listOf(unspecifiedConfig, p3Config))
            )
            .isEqualTo(ColorSpace.DISPLAY_P3)
        assertThat(
                resolver.resolveSessionColorSpace(
                    listOf(attachedP3Preview),
                    listOf(unspecifiedConfig),
                )
            )
            .isEqualTo(ColorSpace.DISPLAY_P3)
        assertThat(resolver.resolveSessionColorSpace(listOf(attachedP3Preview), emptyList()))
            .isEqualTo(ColorSpace.DISPLAY_P3)
        assertThrows(IllegalArgumentException::class.java) {
            resolver.resolveSessionColorSpace(emptyList(), listOf(p3Config, srgbConfig))
        }
        assertThrows(IllegalArgumentException::class.java) {
            resolver.resolveSessionColorSpace(listOf(attachedP3Preview), listOf(srgbConfig))
        }
    }

    @Test
    @Config(maxSdk = Build.VERSION_CODES.TIRAMISU)
    fun validateColorSpaceSupport_belowApi34_allowsSrgbAndRejectsNonSrgb() {
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        )
                    )
            )
        val resolver = ColorSpaceResolver(createColorSpaceMetadata(profiles))
        val previewConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, ImageFormat.PRIVATE).useCaseConfig

        resolver.validateColorSpaceSupport(
            ColorSpace.UNSPECIFIED,
            emptyList(),
            listOf(previewConfig),
            mapOf(previewConfig to DynamicRange.SDR),
        )
        resolver.validateColorSpaceSupport(
            ColorSpace.SRGB,
            emptyList(),
            listOf(previewConfig),
            mapOf(previewConfig to DynamicRange.SDR),
        )
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig),
                mapOf(previewConfig to DynamicRange.SDR),
            )
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun validateColorSpaceSupport_api34EdgeCases_enforcesCapabilityDrProfileAndOrdinal() {
        val previewConfig =
            FakeUseCaseConfig.Builder(CaptureType.PREVIEW, ImageFormat.PRIVATE).useCaseConfig
        val profiles =
            TestCameraColorSpaceProfiles(
                entries =
                    listOf(
                        ProfileEntry(
                            CameraColorSpace.DISPLAY_P3,
                            StreamFormat.PRIVATE,
                            setOf(OutputStream.DynamicRangeProfile.STANDARD),
                        )
                    )
            )

        // Missing COLOR_SPACE_PROFILES capability: populated profiles map is ignored
        val noCapabilityResolver =
            ColorSpaceResolver(
                FakeCameraMetadata(
                    metadata =
                        mapOf(CameraMetadata.CAMERA_AVAILABLE_COLOR_SPACE_PROFILES to profiles)
                )
            )
        noCapabilityResolver.validateColorSpaceSupport(
            ColorSpace.SRGB,
            emptyList(),
            listOf(previewConfig),
            mapOf(previewConfig to DynamicRange.SDR),
        )
        assertThrows(IllegalArgumentException::class.java) {
            noCapabilityResolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig),
                mapOf(previewConfig to DynamicRange.SDR),
            )
        }

        val resolver = ColorSpaceResolver(createColorSpaceMetadata(profiles))

        // Returned supported color space set is unmodifiable
        val supported =
            ColorSpaceResolver.getSupportedColorSpaces(
                createColorSpaceMetadata(profiles),
                setOf(DynamicRange.SDR),
                DynamicRange.SDR,
            )
        assertThat(supported).containsExactly(ColorSpace.DISPLAY_P3)
        assertThrows(UnsupportedOperationException::class.java) {
            @Suppress("UNCHECKED_CAST") (supported as MutableSet<ColorSpace>).add(ColorSpace.SRGB)
        }

        // Dynamic range profile mismatch rejected
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.DISPLAY_P3,
                emptyList(),
                listOf(previewConfig),
                mapOf(previewConfig to DynamicRange.HLG_10_BIT),
            )
        }

        // Unknown ordinal rejected
        assertThrows(IllegalArgumentException::class.java) {
            resolver.validateColorSpaceSupport(
                ColorSpace.fromNamedOrdinal(999),
                emptyList(),
                listOf(previewConfig),
                mapOf(previewConfig to DynamicRange.SDR),
            )
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun dynamicRangeResolver_sessionColorSpace_constrainsUnspecifiedAndRejectsIncompatibleSdr() {
        val dynamicRangeProfiles =
            DynamicRangeProfiles(
                longArrayOf(
                    DynamicRangeProfiles.HLG10,
                    DynamicRangeProfiles.STANDARD or DynamicRangeProfiles.HLG10,
                    0L,
                )
            )
        val metadata =
            FakeCameraMetadata(
                characteristics =
                    mapOf(
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                            intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT),
                        CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES to
                            dynamicRangeProfiles,
                    )
            )
        val drResolver = DynamicRangeResolver(metadata)

        val preview = Preview.Builder().build()
        val mergedPreview =
            preview.mergeConfigs(
                FakeCameraInfoInternal(),
                null,
                preview.getDefaultConfig(true, FakeUseCaseConfigFactory()),
            )
        val imageCapture = ImageCapture.Builder().build()
        val mergedImageCapture =
            imageCapture.mergeConfigs(
                FakeCameraInfoInternal(),
                null,
                imageCapture.getDefaultConfig(true, FakeUseCaseConfigFactory()),
            )

        // BT2020_HLG resolves UNSPECIFIED preview to HLG_10_BIT
        val resolvedHlg =
            drResolver.resolveAndValidateDynamicRanges(
                emptyList(),
                listOf(mergedPreview),
                listOf(0),
                ColorSpace.BT2020_HLG,
            )
        assertThat(resolvedHlg[mergedPreview]).isEqualTo(DynamicRange.HLG_10_BIT)

        // BT2020_HLG rejects co-bound SDR ImageCapture (no SDR exemption)
        assertThrows(IllegalArgumentException::class.java) {
            drResolver.resolveAndValidateDynamicRanges(
                emptyList(),
                listOf(mergedPreview, mergedImageCapture),
                listOf(0, 1),
                ColorSpace.BT2020_HLG,
            )
        }

        // DISPLAY_P3 constrains UNSPECIFIED preview to SDR
        val resolvedP3 =
            drResolver.resolveAndValidateDynamicRanges(
                emptyList(),
                listOf(mergedPreview),
                listOf(0),
                ColorSpace.DISPLAY_P3,
            )
        assertThat(resolvedP3[mergedPreview]).isEqualTo(DynamicRange.SDR)
    }

    private fun createAttachedSurfaceInfo(
        imageFormat: Int,
        dynamicRange: DynamicRange,
        captureTypes: List<CaptureType>,
        colorSpace: ColorSpace,
    ): AttachedSurfaceInfo =
        AttachedSurfaceInfo.create(
            SurfaceConfig.create(SurfaceConfig.ConfigType.PRIV, SurfaceConfig.ConfigSize.PREVIEW),
            imageFormat,
            Size(640, 480),
            dynamicRange,
            captureTypes,
            null,
            SessionConfig.DEFAULT_SESSION_TYPE,
            StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
            false,
            0,
            colorSpace,
        )

    private fun createColorSpaceMetadata(profiles: CameraColorSpaceProfiles): FakeCameraMetadata =
        FakeCameraMetadata(
            characteristics =
                mapOf(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES to
                        intArrayOf(REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES)
                ),
            metadata = mapOf(CameraMetadata.CAMERA_AVAILABLE_COLOR_SPACE_PROFILES to profiles),
        )

    private data class ProfileEntry(
        val colorSpace: CameraColorSpace,
        val format: StreamFormat,
        val dynamicRangeProfiles: Set<OutputStream.DynamicRangeProfile>,
    )

    private class TestCameraColorSpaceProfiles(private val entries: List<ProfileEntry>) :
        CameraColorSpaceProfiles {
        override fun getSupportedColorSpaces(imageFormat: StreamFormat): Set<CameraColorSpace> =
            entries.filter { it.format == imageFormat }.map { it.colorSpace }.toSet()

        override fun getSupportedImageFormatsForColorSpace(
            cameraColorSpace: CameraColorSpace
        ): Set<StreamFormat> =
            entries.filter { it.colorSpace == cameraColorSpace }.map { it.format }.toSet()

        override fun getSupportedDynamicRangeProfiles(
            cameraColorSpace: CameraColorSpace,
            imageFormat: StreamFormat,
        ): Set<OutputStream.DynamicRangeProfile> =
            entries
                .filter { it.colorSpace == cameraColorSpace && it.format == imageFormat }
                .flatMap { it.dynamicRangeProfiles }
                .toSet()

        override fun getSupportedColorSpacesForDynamicRange(
            imageFormat: StreamFormat,
            dynamicRangeProfile: OutputStream.DynamicRangeProfile,
        ): Set<CameraColorSpace> =
            entries
                .filter {
                    it.format == imageFormat && dynamicRangeProfile in it.dynamicRangeProfiles
                }
                .map { it.colorSpace }
                .toSet()

        override fun <T : Any> unwrapAs(type: Class<T>): T? = null
    }
}
