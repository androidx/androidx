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

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES
import android.os.Build
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.CameraColorSpace
import androidx.camera.camera2.pipe.CameraColorSpaceProfiles
import androidx.camera.camera2.pipe.CameraMetadata
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import com.google.common.truth.Truth.assertThat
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
