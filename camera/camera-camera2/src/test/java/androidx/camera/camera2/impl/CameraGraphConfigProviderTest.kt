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

package androidx.camera.camera2.impl

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.params.DynamicRangeProfiles
import android.os.Build
import android.view.Surface
import androidx.camera.camera2.adapter.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.adapter.SurfaceConfigOptions
import androidx.camera.camera2.adapter.ZslControlNoOpImpl
import androidx.camera.camera2.compat.workaround.NoOpTemplateParamsOverride
import androidx.camera.camera2.config.CameraConfig
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.testing.FakeCameraInfoAdapterCreator.createCameraQuirks
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCapture
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.testing.impl.fakes.FakeUseCaseConfig
import androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class CameraGraphConfigProviderTest {
    private val cameraMetadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            characteristicsOverrides =
                buildMap {
                    if (Build.VERSION.SDK_INT >= 33) {
                        put(
                            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES,
                            intArrayOf(
                                CameraCharacteristics
                                    .REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE,
                                CameraCharacteristics
                                    .REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT,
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

    private val configProvider =
        CameraGraphConfigProvider(
            callbackMap = CameraCallbackMap(),
            requestListener = ComboRequestListener(),
            cameraConfig = CameraConfig(cameraMetadata.camera),
            cameraQuirks = createCameraQuirks(cameraMetadata),
            zslControl = ZslControlNoOpImpl(),
            templateParamsOverride = NoOpTemplateParamsOverride,
            cameraMetadata = cameraMetadata,
        )

    private val createdSurfaces = mutableListOf<DeferrableSurface>()

    @After
    fun tearDown() {
        createdSurfaces.forEach { it.close() }
    }

    @Test
    fun create_normalizesNonTenBitSurfaceFormatsToStandardDynamicRangeProfile() {
        val hlg10Formats =
            listOf(
                ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                ImageFormat.UNKNOWN,
                ImageFormat.YCBCR_P010,
            )
        val sdrFormats =
            listOf(
                ImageFormat.JPEG_R,
                ImageFormat.JPEG,
                ImageFormat.YUV_420_888,
                ImageFormat.RAW_SENSOR,
            )
        val useCaseConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_CAPTURE,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG_R,
                )
                .useCaseConfig

        val sessionBuilder =
            SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
        (hlg10Formats + sdrFormats).forEach { format ->
            val surface = createSurface(format)
            sessionBuilder.addSurface(surface, DynamicRange.HLG_10_BIT)
        }

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionBuilder.build(),
                setOutputType = true,
            )

        val expectedHlg10 =
            if (Build.VERSION.SDK_INT >= 33) OutputStream.DynamicRangeProfile.HLG10 else null
        val expectedStandard =
            if (Build.VERSION.SDK_INT >= 33) OutputStream.DynamicRangeProfile.STANDARD else null
        val actualByFormat =
            graphConfigBundle.graphConfig.streams.map {
                val output = it.outputs.single()
                output.format to output.dynamicRangeProfile
            }
        assertThat(actualByFormat)
            .containsExactly(
                StreamFormat.PRIVATE to expectedHlg10,
                StreamFormat(ImageFormat.UNKNOWN) to expectedHlg10,
                StreamFormat(ImageFormat.YCBCR_P010) to expectedHlg10,
                StreamFormat.JPEG_R to expectedStandard,
                StreamFormat.JPEG to expectedStandard,
                StreamFormat.YUV_420_888 to expectedStandard,
                StreamFormat.RAW_SENSOR to expectedStandard,
            )
    }

    @Test
    fun create_customDynamicRangeProfileOverride_preservedOverFormatNormalization() {
        val surface = createSurface(ImageFormat.JPEG_R)
        val useCaseConfig =
            FakeUseCaseConfig.Builder(
                    FakeUseCaseConfigFactory()
                        .getConfig(
                            CaptureType.IMAGE_CAPTURE,
                            ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                        ),
                    CaptureType.IMAGE_CAPTURE,
                    ImageFormat.JPEG_R,
                )
                .useCaseConfig
        val sessionConfig =
            SessionConfig.Builder.createFrom(useCaseConfig, SizeUtil.RESOLUTION_1440P_16_9)
                .addSurface(surface, DynamicRange.HLG_10_BIT)
                .build()

        val graphConfigBundle =
            configProvider.create(
                operatingMode = CameraGraph.OperatingMode.NORMAL,
                sessionConfig = sessionConfig,
                setOutputType = true,
                surfaceConfigOptionsMap =
                    mapOf(
                        surface to
                            SurfaceConfigOptions(dynamicRangeProfile = DynamicRangeProfiles.HLG10)
                    ),
            )

        val output = graphConfigBundle.graphConfig.streams.single().outputs.single()
        assertThat(output.format).isEqualTo(StreamFormat.JPEG_R)
        assertThat(output.dynamicRangeProfile)
            .isEqualTo(OutputStream.DynamicRangeProfile(DynamicRangeProfiles.HLG10))
    }

    private fun createSurface(format: Int): DeferrableSurface {
        return object : DeferrableSurface(SizeUtil.RESOLUTION_1440P_16_9, format) {
                override fun provideSurface(): ListenableFuture<Surface?> =
                    Futures.immediateFuture(null)
            }
            .also { createdSurfaces.add(it) }
    }
}
