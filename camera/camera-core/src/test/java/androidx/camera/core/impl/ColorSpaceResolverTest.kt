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

import android.graphics.ImageFormat
import android.util.Size
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class ColorSpaceResolverTest {

    @Test
    fun getAllowedFullySpecifiedDynamicRanges_returnsExpectedMatrix() {
        assertThat(ColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(ColorSpace.UNSPECIFIED))
            .isNull()
        assertThat(ColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(ColorSpace.SRGB))
            .containsExactly(DynamicRange.SDR)
        assertThat(ColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(ColorSpace.DISPLAY_P3))
            .containsExactly(DynamicRange.SDR)
        assertThat(ColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(ColorSpace.BT2020_HLG))
            .containsExactly(DynamicRange.HLG_10_BIT)
        assertThat(ColorSpaceResolver.getAllowedFullySpecifiedDynamicRanges(ColorSpace.BT2020_PQ))
            .containsExactly(DynamicRange.HDR10_10_BIT, DynamicRange.HDR10_PLUS_10_BIT)
    }

    @Test
    fun validateDynamicRangeCompatibility_enforcesCompatibilityMatrix() {
        val sdrPreview = Preview.Builder().setDynamicRange(DynamicRange.SDR).build().currentConfig
        val unspecifiedPreview = Preview.Builder().build().currentConfig
        val hlgPreview =
            Preview.Builder().setDynamicRange(DynamicRange.HLG_10_BIT).build().currentConfig
        val hdr10Preview =
            Preview.Builder().setDynamicRange(DynamicRange.HDR10_10_BIT).build().currentConfig
        val imageCapture = ImageCapture.Builder().build()
        val sdrImageCapture =
            imageCapture.mergeConfigs(
                FakeCameraInfoInternal(),
                null,
                imageCapture.getDefaultConfig(true, FakeUseCaseConfigFactory()),
            )

        // SDR color spaces + SDR / UNSPECIFIED -> allowed
        ColorSpaceResolver.validateDynamicRangeCompatibility(ColorSpace.SRGB, listOf(sdrPreview))
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.DISPLAY_P3,
            listOf(sdrPreview),
        )
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.DISPLAY_P3,
            listOf(unspecifiedPreview),
        )

        // SDR color spaces + 10-bit HDR -> rejected
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.SRGB,
                listOf(hlgPreview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.DISPLAY_P3,
                listOf(hlgPreview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.DISPLAY_P3,
                listOf(hdr10Preview),
            )
        }

        // BT2020_HLG: allowed with HLG_10_BIT or UNSPECIFIED, rejected with SDR (including
        // co-bound SDR ImageCapture) or HDR10_10_BIT
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.BT2020_HLG,
            listOf(hlgPreview),
        )
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.BT2020_HLG,
            listOf(unspecifiedPreview),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(hlgPreview, sdrImageCapture),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(sdrPreview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(hdr10Preview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(sdrImageCapture),
            )
        }

        // BT2020_PQ: allowed with HDR10_10_BIT or UNSPECIFIED, rejected with SDR or HLG_10_BIT
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.BT2020_PQ,
            listOf(hdr10Preview),
        )
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.BT2020_PQ,
            listOf(unspecifiedPreview),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_PQ,
                listOf(sdrPreview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_PQ,
                listOf(hlgPreview),
            )
        }
    }

    @Test
    fun validateDynamicRangeCompatibility_validatesExistingSurfacesForSdrAndHdr() {
        val sdrPreview = Preview.Builder().setDynamicRange(DynamicRange.SDR).build().currentConfig
        val hlgPreview =
            Preview.Builder().setDynamicRange(DynamicRange.HLG_10_BIT).build().currentConfig

        val attachedSdrPreview = createAttachedSurface(DynamicRange.SDR, CaptureType.PREVIEW)
        val attachedSdrImageCapture =
            createAttachedSurface(DynamicRange.SDR, CaptureType.IMAGE_CAPTURE)
        val attachedHlgPreview = createAttachedSurface(DynamicRange.HLG_10_BIT, CaptureType.PREVIEW)
        val attachedHdr10Preview =
            createAttachedSurface(DynamicRange.HDR10_10_BIT, CaptureType.PREVIEW)

        // SDR color space rejects incompatible attached HDR surface
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.DISPLAY_P3,
            listOf(sdrPreview),
            listOf(attachedSdrPreview),
        )
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.DISPLAY_P3,
                listOf(sdrPreview),
                listOf(attachedHlgPreview),
            )
        }

        // HDR color space allows attached HLG Preview + no new configs
        ColorSpaceResolver.validateDynamicRangeCompatibility(
            ColorSpace.BT2020_HLG,
            emptyList(),
            listOf(attachedHlgPreview),
        )

        // HDR color space rejects incompatible attached SDR ImageCapture, HDR10, or SDR Preview
        // even when a new HLG stream is added
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(hlgPreview),
                listOf(attachedSdrImageCapture),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(hlgPreview),
                listOf(attachedHdr10Preview),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                listOf(hlgPreview),
                listOf(attachedSdrPreview),
            )
        }
        // HDR color space rejects standalone attached SDR ImageCapture
        assertThrows(IllegalArgumentException::class.java) {
            ColorSpaceResolver.validateDynamicRangeCompatibility(
                ColorSpace.BT2020_HLG,
                emptyList(),
                listOf(attachedSdrImageCapture),
            )
        }
    }

    private fun createAttachedSurface(
        dynamicRange: DynamicRange,
        captureType: CaptureType,
    ): AttachedSurfaceInfo =
        AttachedSurfaceInfo.create(
            SurfaceConfig.create(SurfaceConfig.ConfigType.PRIV, SurfaceConfig.ConfigSize.PREVIEW),
            ImageFormat.PRIVATE,
            Size(640, 480),
            dynamicRange,
            listOf(captureType),
            /* implementationOptions= */ null,
            SessionConfig.SESSION_TYPE_REGULAR,
            StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
            /* isStrictFrameRateRequired= */ false,
            /* customMaxFrameRate= */ 0,
            ColorSpace.UNSPECIFIED,
        )
}
