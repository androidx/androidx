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

import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.featuregroup.GroupableFeature
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.internal.compat.quirk.DeviceQuirks
import androidx.camera.core.internal.compat.quirk.HdrRepeatingRequestFailureQuirk
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class HdrVideoAspectRatioWorkaroundTest {

    private val preview = Preview.Builder().build()
    private val imageAnalysis = ImageAnalysis.Builder().build()
    private val imageCapture = ImageCapture.Builder().build()

    @Test
    fun quirkLoaded_onSamsungDevice() {
        listOf("samsung", "SAMSUNG").forEach { brand ->
            setBrand(brand)

            assertThat(isQuirkLoaded()).isTrue()
        }
    }

    @Test
    fun quirkLoaded_onSamsungManufacturerWithOtherBrand() {
        ShadowBuild.setBrand("other")
        ShadowBuild.setManufacturer("samsung")

        assertThat(isQuirkLoaded()).isTrue()
    }

    @Test
    fun quirkNotLoaded_onOtherDevice() {
        setBrand("google")

        assertThat(isQuirkLoaded()).isFalse()
    }

    @Test
    fun getDefaultPreviewAspectRatio_withHdrVideoCapture_returns16x9() {
        setBrand("samsung")

        listOf(
                DynamicRange.HLG_10_BIT,
                DynamicRange.HDR_UNSPECIFIED_10_BIT,
                DynamicRange.HDR10_10_BIT,
                DynamicRange.HDR10_PLUS_10_BIT,
                DynamicRange.DOLBY_VISION_10_BIT,
            )
            .forEach {
                assertThat(getDefaultPreviewAspectRatio(preview, videoCapture(it)))
                    .isEqualTo(AspectRatio.RATIO_16_9)
            }
    }

    @Test
    fun getDefaultPreviewAspectRatio_withHdrFeatureGroup_returns16x9() {
        setBrand("samsung")
        val video =
            videoCapture(DynamicRange.UNSPECIFIED).apply {
                setFeatureGroup(setOf(GroupableFeature.HDR_HLG10))
            }

        assertThat(getDefaultPreviewAspectRatio(preview, video)).isEqualTo(AspectRatio.RATIO_16_9)
    }

    @Test
    fun getDefaultPreviewAspectRatio_withSdrFeatureGroup_returnsDefault() {
        setBrand("samsung")
        val video =
            videoCapture(DynamicRange.HLG_10_BIT).apply {
                setFeatureGroup(setOf(GroupableFeature.FPS_60))
            }

        assertThat(getDefaultPreviewAspectRatio(preview, video))
            .isEqualTo(AspectRatio.RATIO_DEFAULT)
    }

    @Test
    fun getDefaultPreviewAspectRatio_withSdrVideoCapture_returnsDefault() {
        setBrand("samsung")

        assertThat(getDefaultPreviewAspectRatio(preview, videoCapture(DynamicRange.SDR)))
            .isEqualTo(AspectRatio.RATIO_DEFAULT)
    }

    @Test
    fun getDefaultPreviewAspectRatio_withNon10BitHdrVideoCapture_returnsDefault() {
        setBrand("samsung")

        listOf(
                DynamicRange.SDR_SMPTE_2094_50,
                DynamicRange.DOLBY_VISION_8_BIT,
                DynamicRange.UNSPECIFIED,
            )
            .forEach {
                assertThat(getDefaultPreviewAspectRatio(preview, videoCapture(it)))
                    .isEqualTo(AspectRatio.RATIO_DEFAULT)
            }
    }

    @Test
    fun getDefaultPreviewAspectRatio_withoutVideoCapture_returnsDefault() {
        setBrand("samsung")

        assertThat(getDefaultPreviewAspectRatio(preview, ImageCapture.Builder().build()))
            .isEqualTo(AspectRatio.RATIO_DEFAULT)
    }

    @Test
    fun getDefaultPreviewAspectRatio_onOtherDevice_returnsDefault() {
        setBrand("google")

        assertThat(getDefaultPreviewAspectRatio(preview, videoCapture(DynamicRange.HLG_10_BIT)))
            .isEqualTo(AspectRatio.RATIO_DEFAULT)
    }

    @Test
    fun forceSurfaceProcessing_hdrVideoWithDifferentAspectRatioPreview() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isTrue()
    }

    @Test
    fun forceSurfaceProcessing_otherHdrVideoWithDifferentAspectRatioPreview() {
        setBrand("samsung")

        listOf(
                DynamicRange.HDR10_10_BIT,
                DynamicRange.HDR10_PLUS_10_BIT,
                DynamicRange.DOLBY_VISION_10_BIT,
            )
            .forEach { dynamicRange ->
                val video = videoCapture(dynamicRange)
                assertThat(
                        shouldForceEnableSurfaceProcessing(
                            video,
                            preview to streamSpec(SIZE_4_3),
                            video to streamSpec(SIZE_16_9, dynamicRange),
                        )
                    )
                    .isTrue()
            }
    }

    @Test
    fun forceSurfaceProcessing_hdrVideoWithDifferentAspectRatioImageAnalysis() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                    imageAnalysis to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isTrue()
    }

    @Test
    fun notForceSurfaceProcessing_hdrVideoWithSameAspectRatioImageAnalysis() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                    imageAnalysis to streamSpec(SIZE_16_9),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_hdrVideoWithDifferentAspectRatioImageCapture() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                    imageCapture to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_hdrVideoWithoutPreview() {
        setBrand("samsung")
        // The metering repeating stream uses the aspect ratio of the video instead.
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_hdrVideoWithSameAspectRatioPreview() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        // 1280x720 and 1920x1088 are both regarded as 16:9, in either order.
        listOf(Size(1280, 720) to Size(1920, 1088), Size(1920, 1088) to Size(1280, 720)).forEach {
            (previewSize, videoSize) ->
            assertThat(
                    shouldForceEnableSurfaceProcessing(
                        video,
                        preview to streamSpec(previewSize),
                        video to streamSpec(videoSize, DynamicRange.HLG_10_BIT),
                    )
                )
                .isFalse()
        }
    }

    @Test
    fun notForceSurfaceProcessing_sdrVideoWithDifferentAspectRatioPreview() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.SDR)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.SDR),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_non10BitHdrVideoWithDifferentAspectRatioPreview() {
        setBrand("samsung")

        listOf(DynamicRange.SDR_SMPTE_2094_50, DynamicRange.DOLBY_VISION_8_BIT).forEach {
            dynamicRange ->
            val video = videoCapture(dynamicRange)
            assertThat(
                    shouldForceEnableSurfaceProcessing(
                        video,
                        preview to streamSpec(SIZE_4_3),
                        video to streamSpec(SIZE_16_9, dynamicRange),
                    )
                )
                .isFalse()
        }
    }

    @Test
    fun notForceSurfaceProcessing_highSpeedSession() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_4_3),
                    video to
                        StreamSpec.builder(SIZE_16_9)
                            .setDynamicRange(DynamicRange.HLG_10_BIT)
                            .setSessionType(SessionConfig.SESSION_TYPE_HIGH_SPEED)
                            .build(),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_forPreview() {
        setBrand("samsung")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    preview,
                    preview to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isFalse()
    }

    @Test
    fun notForceSurfaceProcessing_onOtherDevice() {
        setBrand("google")
        val video = videoCapture(DynamicRange.HLG_10_BIT)

        assertThat(
                shouldForceEnableSurfaceProcessing(
                    video,
                    preview to streamSpec(SIZE_4_3),
                    video to streamSpec(SIZE_16_9, DynamicRange.HLG_10_BIT),
                )
            )
            .isFalse()
    }

    @Test
    fun applySurfaceProcessing_forceEnablesSurfaceProcessing() {
        val config = MutableOptionsBundle.create()

        HdrVideoAspectRatioWorkaround.applySurfaceProcessingToVideoDefaultConfig(config)

        assertThat(config.retrieveOption(UseCaseConfig.OPTION_FORCE_ENABLE_SURFACE_PROCESSING))
            .isTrue()
    }

    private fun setBrand(brand: String) {
        ShadowBuild.setBrand(brand)
        ShadowBuild.setManufacturer(brand)
    }

    private fun isQuirkLoaded() =
        DeviceQuirks.get(HdrRepeatingRequestFailureQuirk::class.java) != null

    private fun getDefaultPreviewAspectRatio(vararg useCases: UseCase): Int =
        HdrVideoAspectRatioWorkaround.getDefaultPreviewAspectRatio(useCases.toList())

    private fun shouldForceEnableSurfaceProcessing(
        useCase: UseCase,
        vararg streamSpecs: Pair<UseCase, StreamSpec>,
    ): Boolean =
        HdrVideoAspectRatioWorkaround.shouldForceEnableSurfaceProcessing(
            useCase,
            streamSpecs.toMap(),
        )

    private fun videoCapture(dynamicRange: DynamicRange): UseCase =
        FakeUseCaseConfig.Builder()
            .setCaptureType(CaptureType.VIDEO_CAPTURE)
            .setDynamicRange(dynamicRange)
            .build()

    private fun streamSpec(
        resolution: Size,
        dynamicRange: DynamicRange = DynamicRange.SDR,
    ): StreamSpec = StreamSpec.builder(resolution).setDynamicRange(dynamicRange).build()

    private companion object {
        val SIZE_4_3 = Size(1440, 1080)
        val SIZE_16_9 = Size(1920, 1080)
    }
}
