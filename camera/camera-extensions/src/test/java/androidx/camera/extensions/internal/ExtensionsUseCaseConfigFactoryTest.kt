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

package androidx.camera.extensions.internal

import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.os.Build
import android.util.Pair
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.core.impl.CameraExtensionCapabilities
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.UseCaseConfigFactory.CaptureType
import androidx.camera.testing.impl.fakes.FakeCameraExtensionCapabilities
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(minSdk = Build.VERSION_CODES.TIRAMISU)
class ExtensionsUseCaseConfigFactoryTest {

    @Test
    fun getConfig_preview_setsSupportedResolutionsHighResAndZslDisabled() {
        val previewSize = Size(1280, 720)
        val yuvSize = Size(640, 480)
        val capabilities =
            FakeCameraExtensionCapabilities(
                outputSizesClass = mapOf(SurfaceTexture::class.java to setOf(previewSize)),
                outputSizesFormat = mapOf(ImageFormat.YUV_420_888 to setOf(yuvSize)),
            )

        val config =
            ExtensionsUseCaseConfigFactory(capabilities)
                .getConfig(CaptureType.PREVIEW, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)!!

        assertThat(config.retrieveOption(UseCaseConfig.OPTION_ZSL_DISABLED)).isTrue()
        assertThat(config.retrieveOption(UseCaseConfig.OPTION_HIGH_RESOLUTION_DISABLED)).isTrue()
        val resolutions: List<Pair<Int, Array<Size>>> =
            config.retrieveOption(ImageOutputConfig.OPTION_SUPPORTED_RESOLUTIONS)!!
        assertThat(resolutions.map { it.first })
            .containsExactly(ImageFormat.PRIVATE, ImageFormat.YUV_420_888)
            .inOrder()
        assertThat(resolutions[0].second.toList()).containsExactly(previewSize)
        assertThat(resolutions[1].second.toList()).containsExactly(yuvSize)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun getConfig_imageCaptureOnApi34_doesNotQueryJpegR() {
        val jpegSize = Size(1920, 1080)
        val queriedFormats = mutableListOf<Int>()
        val base =
            FakeCameraExtensionCapabilities(
                outputSizesFormat =
                    mapOf(
                        ImageFormat.JPEG to setOf(jpegSize),
                        ImageFormat.JPEG_R to setOf(Size(800, 600)),
                    )
            )
        val recordingCapabilities =
            object : CameraExtensionCapabilities by base {
                override fun getOutputSizes(format: Int): Set<Size> {
                    queriedFormats.add(format)
                    if (format == ImageFormat.JPEG_R) {
                        throw IllegalArgumentException("Unsupported format on API 34")
                    }
                    return base.getOutputSizes(format)
                }
            }

        val config =
            ExtensionsUseCaseConfigFactory(recordingCapabilities)
                .getConfig(CaptureType.IMAGE_CAPTURE, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)!!

        assertThat(queriedFormats).containsExactly(ImageFormat.JPEG, ImageFormat.YUV_420_888)
        assertThat(config.retrieveOption(UseCaseConfig.OPTION_ZSL_DISABLED)).isTrue()
        assertThat(config.retrieveOption(UseCaseConfig.OPTION_HIGH_RESOLUTION_DISABLED)).isTrue()
        val resolutions = config.retrieveOption(ImageOutputConfig.OPTION_SUPPORTED_RESOLUTIONS)!!
        assertThat(resolutions).hasSize(1)
        assertThat(resolutions[0].first).isEqualTo(ImageFormat.JPEG)
        assertThat(resolutions[0].second.toList()).containsExactly(jpegSize)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun getConfig_imageCaptureOnApi35Plus_includesJpegRAndSkipsThrowingFormat() {
        val jpegSize = Size(1920, 1080)
        val jpegRSize = Size(1600, 1200)
        val base =
            FakeCameraExtensionCapabilities(
                outputSizesFormat =
                    mapOf(
                        ImageFormat.JPEG to setOf(jpegSize),
                        ImageFormat.JPEG_R to setOf(jpegRSize),
                    )
            )
        val capabilities =
            object : CameraExtensionCapabilities by base {
                override fun getOutputSizes(format: Int): Set<Size> {
                    if (format == ImageFormat.YUV_420_888) {
                        throw IllegalArgumentException("YUV not supported")
                    }
                    return base.getOutputSizes(format)
                }
            }

        val config =
            ExtensionsUseCaseConfigFactory(capabilities)
                .getConfig(CaptureType.IMAGE_CAPTURE, ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)!!

        val resolutions = config.retrieveOption(ImageOutputConfig.OPTION_SUPPORTED_RESOLUTIONS)!!
        assertThat(resolutions.map { it.first })
            .containsExactly(ImageFormat.JPEG, ImageFormat.JPEG_R)
            .inOrder()
        assertThat(resolutions[0].second.toList()).containsExactly(jpegSize)
        assertThat(resolutions[1].second.toList()).containsExactly(jpegRSize)
    }

    @Test
    fun getConfig_unsupportedOrOtherCaptureTypes() {
        val factory = ExtensionsUseCaseConfigFactory(FakeCameraExtensionCapabilities())

        assertThrows(IllegalArgumentException::class.java) {
            factory.getConfig(
                CaptureType.IMAGE_ANALYSIS,
                ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            factory.getConfig(CaptureType.VIDEO_CAPTURE, ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        }
        assertThat(
                factory.getConfig(
                    CaptureType.STREAM_SHARING,
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY,
                )
            )
            .isNull()
    }
}
