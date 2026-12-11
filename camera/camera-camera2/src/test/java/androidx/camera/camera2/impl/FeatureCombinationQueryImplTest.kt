/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.camera2.impl

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
import android.hardware.camera2.CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW
import android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
import android.hardware.camera2.CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE
import android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE
import android.hardware.camera2.params.DynamicRangeProfiles
import android.os.Build
import android.util.Range
import android.util.Size
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator.createCameraQuirks
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.featuregroup.impl.FeatureCombinationQuery.Companion.createSessionConfigBuilder
import androidx.camera.core.featuregroup.impl.UseCaseType
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.stabilization.StabilizationMode
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
// TODO: b/417839748 - Decide on the appropriate API level for CameraX feature combo API
@Config(minSdk = 35)
class FeatureCombinationQueryImplTest {
    private val cameraMetadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            characteristicsOverrides =
                buildMap {
                    if (Build.VERSION.SDK_INT >= 33) {
                        put(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                            intArrayOf(
                                REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE,
                                REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                                REQUEST_AVAILABLE_CAPABILITIES_RAW,
                                REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT,
                            ),
                        )
                        put(
                            CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES,
                            DynamicRangeProfiles(
                                longArrayOf(
                                    DynamicRangeProfiles.HLG10,
                                    DynamicRangeProfiles.HLG10,
                                    0L,
                                )
                            ),
                        )
                    }
                },
        )

    private val cameraPipe =
        CameraPipeSimulator.create(TestScope(), ApplicationProvider.getApplicationContext())

    private val featureCombinationQueryImpl =
        FeatureCombinationQueryImpl(cameraMetadata, cameraPipe, createCameraQuirks(cameraMetadata))

    private val useCaseTypes = UseCaseType.entries.filterNot { it == UseCaseType.UNDEFINED }

    private val createdSurfaces = mutableListOf<DeferrableSurface>()

    @After
    fun tearDown() {
        createdSurfaces.forEach { it.close() }
    }

    @Test
    fun isSupported_convertedGraphConfigMatchesSessionConfig_withDefaultOptions() {
        // Arrange: Create a merged session config from the default use cases for testing
        val sessionConfig = useCaseTypes.createSessionConfig()

        // Act
        featureCombinationQueryImpl.isSupported(sessionConfig)

        // Assert
        val isConfigSupportedHistory = cameraPipe.isConfigSupportedHistory
        assertThat(isConfigSupportedHistory.size).isEqualTo(1)
        isConfigSupportedHistory.first().verify()
    }

    @Test
    fun isSupported_convertedGraphConfigMatchesSessionConfig_withHighQualityFeatureOptions() {
        // Arrange: Create a merged session config from the default use cases for testing, try to
        // use as many feature options as possible based on API level
        val dynamicRange =
            if (Build.VERSION.SDK_INT >= 33) DynamicRange.HLG_10_BIT else DynamicRange.UNSPECIFIED

        val hasPreviewStabilization = Build.VERSION.SDK_INT >= 33

        val hasJpegR = Build.VERSION.SDK_INT >= 34

        val sessionConfig =
            useCaseTypes.createSessionConfig(
                dynamicRange = dynamicRange,
                fpsRange = FPS_60,
                hasPreviewStabilization = hasPreviewStabilization,
                hasJpegR = hasJpegR,
            )

        // Act
        featureCombinationQueryImpl.isSupported(sessionConfig)

        // Assert
        val isConfigSupportedHistory = cameraPipe.isConfigSupportedHistory
        assertThat(isConfigSupportedHistory.size).isEqualTo(1)
        isConfigSupportedHistory
            .first()
            .verify(
                dynamicRange = dynamicRange,
                fpsRange = FPS_60,
                hasPreviewStabilization = hasPreviewStabilization,
                hasJpegR = hasJpegR,
            )
    }

    private fun CameraGraph.Config.verify(
        dynamicRange: DynamicRange = DynamicRange.UNSPECIFIED,
        fpsRange: Range<Int>? = null,
        hasPreviewStabilization: Boolean = false,
        hasJpegR: Boolean = false,
    ) {
        verifyStreams(dynamicRange, hasJpegR)

        verifyFpsRange(fpsRange)
        verifyPreviewStabilization(hasPreviewStabilization)
    }

    private fun CameraGraph.Config.verifyStreams(dynamicRange: DynamicRange, hasJpegR: Boolean) {
        assertThat(streams.map { it.outputs.first().size })
            .containsExactlyElementsIn(useCaseTypes.map { it.getResolution() })

        assertThat(streams.map { it.outputs.first().format })
            .containsExactlyElementsIn(useCaseTypes.map { it.getStreamFormat(hasJpegR) })

        // TODO: Verify the output type, but CameraPipe doesn't seem to expose it (or
        //  LazyOutputConfig) right now

        verifyDynamicRange(dynamicRange, hasJpegR)
    }

    private fun CameraGraph.Config.verifyDynamicRange(
        dynamicRange: DynamicRange,
        hasJpegR: Boolean,
    ) {
        val expectedProfilesByFormat = useCaseTypes.map { useCaseType ->
            val expectedProfile =
                if (
                    dynamicRange == DynamicRange.HLG_10_BIT &&
                        useCaseType != UseCaseType.IMAGE_CAPTURE &&
                        useCaseType != UseCaseType.IMAGE_ANALYSIS
                ) {
                    OutputStream.DynamicRangeProfile.HLG10
                } else if (Build.VERSION.SDK_INT >= 33) {
                    OutputStream.DynamicRangeProfile.STANDARD
                } else {
                    null
                }
            useCaseType.getStreamFormat(hasJpegR) to expectedProfile
        }
        assertThat(
                streams.map {
                    val output = it.outputs.first()
                    output.format to output.dynamicRangeProfile
                }
            )
            .containsExactlyElementsIn(expectedProfilesByFormat)
    }

    @Test
    fun isSupported_directHlg10SessionConfigOnJpegrWithoutOverride_normalizesToStandard() {
        val surface =
            object : DeferrableSurface(SizeUtil.RESOLUTION_1440P_16_9, ImageFormat.JPEG_R) {
                override fun provideSurface() =
                    androidx.camera.core.impl.utils.futures.Futures.immediateFuture<
                        android.view.Surface?
                    >(
                        null
                    )
            }
        createdSurfaces.add(surface)
        val useCaseConfig = UseCaseType.IMAGE_CAPTURE.createUseCaseConfig(hasJpegR = true)
        val sessionConfig =
            SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
                .addSurface(surface, DynamicRange.HLG_10_BIT)
                .build()

        featureCombinationQueryImpl.isSupported(sessionConfig)

        val output = cameraPipe.isConfigSupportedHistory.single().streams.single().outputs.single()
        assertThat(output.format).isEqualTo(StreamFormat.JPEG_R)
        assertThat(output.dynamicRangeProfile).isEqualTo(OutputStream.DynamicRangeProfile.STANDARD)
    }

    private fun CameraGraph.Config.verifyFpsRange(fpsRange: Range<Int>?) {
        assertThat(sessionParameters[CONTROL_AE_TARGET_FPS_RANGE]).isEqualTo(fpsRange)
    }

    private fun CameraGraph.Config.verifyPreviewStabilization(hasPreviewStabilization: Boolean) {
        assertThat(sessionParameters[CONTROL_VIDEO_STABILIZATION_MODE])
            .isEqualTo(
                if (hasPreviewStabilization) {
                    CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION
                } else {
                    null
                }
            )
    }

    private fun List<UseCaseType>.createSessionConfig(
        dynamicRange: DynamicRange = DynamicRange.UNSPECIFIED,
        fpsRange: Range<Int> = StreamSpec.FRAME_RATE_RANGE_UNSPECIFIED,
        hasPreviewStabilization: Boolean = false,
        hasJpegR: Boolean = false,
    ): SessionConfig {
        return map {
            it.createUseCaseConfig(hasJpegR)
                .createSessionConfigBuilder(it.getResolution(), dynamicRange)
                .setExpectedFrameRateRange(fpsRange)
                .setPreviewStabilization(
                    if (hasPreviewStabilization) StabilizationMode.ON
                    else StabilizationMode.UNSPECIFIED
                )
                .build()
                .apply { createdSurfaces.addAll(this.surfaces) }
        }
            .merge()
    }

    private fun List<SessionConfig>.merge(): SessionConfig {
        val validatingBuilder = SessionConfig.ValidatingBuilder()
        forEach { validatingBuilder.add(it) }
        return validatingBuilder.build()
    }

    private fun UseCaseType.createUseCaseConfig(hasJpegR: Boolean): UseCaseConfig<*> {
        val captureType =
            when (this) {
                UseCaseType.PREVIEW -> CaptureType.PREVIEW
                UseCaseType.IMAGE_CAPTURE -> CaptureType.IMAGE_CAPTURE
                UseCaseType.VIDEO_CAPTURE -> CaptureType.VIDEO_CAPTURE
                UseCaseType.STREAM_SHARING -> CaptureType.STREAM_SHARING
                UseCaseType.IMAGE_ANALYSIS -> CaptureType.IMAGE_ANALYSIS
                UseCaseType.UNDEFINED -> CaptureType.PREVIEW
            }

        val inputType =
            when (this) {
                UseCaseType.PREVIEW -> ImageFormat.PRIVATE
                UseCaseType.IMAGE_CAPTURE -> if (hasJpegR) ImageFormat.JPEG_R else ImageFormat.JPEG
                UseCaseType.VIDEO_CAPTURE -> ImageFormat.PRIVATE
                UseCaseType.STREAM_SHARING -> ImageFormat.PRIVATE
                UseCaseType.IMAGE_ANALYSIS -> ImageFormat.YUV_420_888
                UseCaseType.UNDEFINED -> ImageFormat.PRIVATE
            }

        val builder =
            FakeUseCaseConfig.Builder(
                FakeUseCaseConfigFactory()
                    .getConfig(captureType, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY),
                captureType,
                inputType,
            )

        return builder.useCaseConfig
    }

    private fun UseCaseType.getResolution(): Size {
        return when (this) {
            UseCaseType.PREVIEW -> PREVIEW_RESOLUTION
            UseCaseType.IMAGE_CAPTURE -> IMAGE_CAPTURE_RESOLUTION
            UseCaseType.VIDEO_CAPTURE -> VIDEO_CAPTURE_RESOLUTION
            UseCaseType.IMAGE_ANALYSIS -> IMAGE_ANALYSIS_RESOLUTION
            UseCaseType.STREAM_SHARING -> STREAM_SHARING_RESOLUTION
            UseCaseType.UNDEFINED -> throw IllegalStateException()
        }
    }

    private fun UseCaseType.getStreamFormat(hasJpegR: Boolean): StreamFormat {
        return when (this) {
            UseCaseType.PREVIEW -> StreamFormat.PRIVATE
            UseCaseType.IMAGE_CAPTURE -> if (hasJpegR) StreamFormat.JPEG_R else StreamFormat.JPEG
            UseCaseType.VIDEO_CAPTURE -> StreamFormat.PRIVATE
            UseCaseType.IMAGE_ANALYSIS -> StreamFormat.YUV_420_888
            UseCaseType.STREAM_SHARING -> StreamFormat.PRIVATE
            UseCaseType.UNDEFINED -> throw IllegalStateException()
        }
    }

    private companion object {
        private val PREVIEW_RESOLUTION = SizeUtil.RESOLUTION_1080P
        private val IMAGE_CAPTURE_RESOLUTION = SizeUtil.RESOLUTION_1440P_16_9
        private val VIDEO_CAPTURE_RESOLUTION = SizeUtil.RESOLUTION_UHD
        private val IMAGE_ANALYSIS_RESOLUTION = SizeUtil.RESOLUTION_VGA
        private val STREAM_SHARING_RESOLUTION = SizeUtil.RESOLUTION_UHD

        private val FPS_60 = Range(60, 60)
    }
}
