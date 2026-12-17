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

package androidx.camera.core

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.os.Build
import android.os.Looper.getMainLooper
import android.util.Size
import androidx.camera.core.imagecapture.Image2Bitmap
import androidx.camera.core.imagecapture.JpegImage2Result
import androidx.camera.core.impl.ImageAnalysisConfig
import androidx.camera.core.impl.ImageCaptureConfig
import androidx.camera.core.impl.MutableOptionsBundle
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.UseCaseConfig
import androidx.camera.core.impl.utils.Exif
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.core.internal.CameraCaptureResultImageInfo
import androidx.camera.core.internal.utils.ImageUtil
import androidx.camera.core.processing.Packet
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraCaptureResult
import androidx.camera.testing.impl.TestImageUtil
import androidx.camera.testing.impl.fakes.FakeImageInfo
import androidx.camera.testing.impl.fakes.FakeImageProxy
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicReference
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class DisplayP3PipelineTest {

    @Test
    fun imageCapture_sessionConfigPropagatesDisplayP3FromStreamSpec() {
        val fakeCamera = androidx.camera.testing.fakes.FakeCamera()
        val imageCapture =
            ImageCapture.Builder()
                .setSessionOptionUnpacker { _, _, _ -> }
                .setCaptureOptionUnpacker { _, _ -> }
                .build()
        val config =
            imageCapture.getDefaultConfig(
                true,
                androidx.camera.testing.impl.fakes.FakeUseCaseConfigFactory(),
            )
        imageCapture.bindToCamera(fakeCamera, null, null, config)
        try {
            imageCapture.updateSuggestedStreamSpec(
                androidx.camera.core.impl.StreamSpec.builder(android.util.Size(640, 480))
                    .setColorSpace(ColorSpace.DISPLAY_P3)
                    .build(),
                null,
            )
            assertThat(imageCapture.sessionConfig.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
            assertThat(requireNotNull(imageCapture.imagePipeline).colorSpace)
                .isEqualTo(ColorSpace.DISPLAY_P3)
        } finally {
            imageCapture.unbindFromCamera(fakeCamera)
            shadowOf(getMainLooper()).idle()
        }
    }

    @Test
    fun imageCapture_disablesSoftwareJpegForDisplayP3AndAllowsForSrgb() {
        val imageCapture = ImageCapture.Builder().build()

        val srgbConfig =
            MutableOptionsBundle.create().apply {
                insertOption(ImageCaptureConfig.OPTION_USE_SOFTWARE_JPEG_ENCODER, true)
                insertOption(UseCaseConfig.OPTION_COLOR_SPACE, ColorSpace.SRGB)
            }
        assertThat(imageCapture.enforceSoftwareJpegConstraints(srgbConfig)).isTrue()

        val unspecifiedConfig =
            MutableOptionsBundle.create().apply {
                insertOption(ImageCaptureConfig.OPTION_USE_SOFTWARE_JPEG_ENCODER, true)
            }
        assertThat(imageCapture.enforceSoftwareJpegConstraints(unspecifiedConfig)).isTrue()

        val p3Config =
            MutableOptionsBundle.create().apply {
                insertOption(ImageCaptureConfig.OPTION_USE_SOFTWARE_JPEG_ENCODER, true)
                insertOption(UseCaseConfig.OPTION_COLOR_SPACE, ColorSpace.DISPLAY_P3)
            }
        assertThat(imageCapture.enforceSoftwareJpegConstraints(p3Config)).isFalse()
        assertThat(
                p3Config.retrieveOption(ImageCaptureConfig.OPTION_USE_SOFTWARE_JPEG_ENCODER, true)
            )
            .isFalse()
    }

    @Test
    fun imageInfoAndJpegImage2Result_preserveDisplayP3AndKeepUnspecified() {
        // When CameraX doesn't know the color space (the HAL picks it), report UNSPECIFIED
        // rather than claiming SRGB.
        val defaultImmutable =
            ImmutableImageInfo.create(
                TagBundle.emptyBundle(),
                100L,
                0,
                Matrix(),
                FlashState.UNKNOWN,
                ColorSpace.UNSPECIFIED,
            )
        assertThat(defaultImmutable.colorSpace).isEqualTo(ColorSpace.UNSPECIFIED)
        assertThat(
                ImmutableImageInfo.create(
                        TagBundle.emptyBundle(),
                        100L,
                        0,
                        Matrix(),
                        FlashState.UNKNOWN,
                    )
                    .colorSpace
            )
            .isEqualTo(ColorSpace.UNSPECIFIED)
        assertThat(CameraCaptureResultImageInfo(FakeCameraCaptureResult()).colorSpace)
            .isEqualTo(ColorSpace.UNSPECIFIED)

        val p3CaptureResultInfo =
            CameraCaptureResultImageInfo(FakeCameraCaptureResult(), ColorSpace.DISPLAY_P3)
        assertThat(p3CaptureResultInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)

        val jpegBytes = TestImageUtil.createJpegBytes(64, 48)
        val exif = Exif.createFromInputStream(ByteArrayInputStream(jpegBytes))
        val inputProxy =
            FakeImageProxy(p3CaptureResultInfo).apply {
                width = 64
                height = 48
            }
        val packet =
            Packet.of(
                inputProxy,
                exif,
                Rect(0, 0, 64, 48),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        JpegImage2Result(ColorSpace.DISPLAY_P3).apply(packet).use { resultProxy ->
            assertThat(resultProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        }

        val defaultInputProxy =
            FakeImageProxy(p3CaptureResultInfo).apply {
                width = 64
                height = 48
            }
        val defaultPacket =
            Packet.of(
                defaultInputProxy,
                exif,
                Rect(0, 0, 64, 48),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        JpegImage2Result().apply(defaultPacket).use { resultProxy ->
            assertThat(resultProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        }

        val unspecifiedInputProxy =
            FakeImageProxy(CameraCaptureResultImageInfo(FakeCameraCaptureResult())).apply {
                width = 64
                height = 48
            }
        val unspecifiedPacket =
            Packet.of(
                unspecifiedInputProxy,
                exif,
                Rect(0, 0, 64, 48),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        JpegImage2Result(ColorSpace.DISPLAY_P3).apply(unspecifiedPacket).use { resultProxy ->
            assertThat(resultProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        }

        val explicitSrgbProxy =
            FakeImageProxy(CameraCaptureResultImageInfo(FakeCameraCaptureResult(), ColorSpace.SRGB))
                .apply {
                    width = 64
                    height = 48
                }
        val explicitSrgbPacket =
            Packet.of(
                explicitSrgbProxy,
                exif,
                Rect(0, 0, 64, 48),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        JpegImage2Result(ColorSpace.DISPLAY_P3).apply(explicitSrgbPacket).use { resultProxy ->
            assertThat(resultProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.SRGB)
        }
    }

    @Test
    fun jpegImage2Result_rawSensorRemainsUnspecifiedEvenWhenSessionIsDisplayP3() {
        val rawProxy =
            FakeImageProxy(CameraCaptureResultImageInfo(FakeCameraCaptureResult())).apply {
                format = ImageFormat.RAW_SENSOR
                width = 64
                height = 48
            }
        val packet =
            Packet.of(
                rawProxy,
                null,
                Rect(0, 0, 64, 48),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        JpegImage2Result(ColorSpace.DISPLAY_P3).apply(packet).use { resultProxy ->
            assertThat(resultProxy.imageInfo.colorSpace).isEqualTo(ColorSpace.UNSPECIFIED)
        }
    }

    @Test
    fun metadataImageReader_propagatesConfiguredColorSpaceToMatchedImageProxy() {
        val fakeUnderlyingReader = FakeImageReaderProxy(2)
        val metadataReader = MetadataImageReader(fakeUnderlyingReader)
        try {
            metadataReader.setColorSpace(ColorSpace.DISPLAY_P3)
            metadataReader.setOnImageAvailableListener({}, directExecutor())

            val captureResult = FakeCameraCaptureResult().apply { timestamp = 12345L }
            metadataReader.cameraCaptureCallback.onCaptureCompleted(0, captureResult)
            fakeUnderlyingReader.triggerImageAvailable(TagBundle.emptyBundle(), 12345L)

            val acquired = requireNotNull(metadataReader.acquireNextImage())
            acquired.use { image ->
                assertThat(image.imageInfo.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
            }
        } finally {
            metadataReader.close()
        }
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun imageProxyToBitmap_withDisplayP3_relabelsUntaggedJpegWithoutConversion() {
        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)

        val directBitmap = ImageUtil.createArgb8888BitmapWithColorSpace(8, 8, ColorSpace.DISPLAY_P3)
        try {
            assertThat(directBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            directBitmap.recycle()
        }

        val adobeRgb = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.ADOBE_RGB)
        val nonSrgbBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888, true, adobeRgb)
        try {
            ImageUtil.ensureBitmapColorSpace(nonSrgbBitmap, ColorSpace.DISPLAY_P3)
            assertThat(nonSrgbBitmap.colorSpace).isEqualTo(adobeRgb)
        } finally {
            nonSrgbBitmap.recycle()
        }

        val srgbBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        srgbBitmap.eraseColor(Color.RED)
        try {
            ImageUtil.ensureBitmapColorSpace(srgbBitmap, ColorSpace.DISPLAY_P3)
            assertThat(srgbBitmap.colorSpace).isEqualTo(expectedP3)
            assertThat(srgbBitmap.getPixel(2, 2)).isEqualTo(Color.RED)
        } finally {
            srgbBitmap.recycle()
        }

        val jpegBytes = TestImageUtil.createJpegBytes(16, 16)
        val jpegProxy =
            TestImageUtil.createJpegFakeImageProxy(
                ImmutableImageInfo.create(
                    TagBundle.emptyBundle(),
                    100L,
                    0,
                    Matrix(),
                    FlashState.UNKNOWN,
                    ColorSpace.DISPLAY_P3,
                ),
                jpegBytes,
            )
        val decodedBitmap: Bitmap = jpegProxy.use { it.toBitmap() }
        try {
            assertThat(decodedBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            decodedBitmap.recycle()
        }
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    fun image2Bitmap_preservesDisplayP3OnJpegPostview() {
        val expectedP3 =
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.DISPLAY_P3)
        val jpegBytes = TestImageUtil.createJpegBytes(16, 16)
        val exif = Exif.createFromInputStream(ByteArrayInputStream(jpegBytes))
        val jpegProxy =
            TestImageUtil.createJpegFakeImageProxy(
                ImmutableImageInfo.create(
                    TagBundle.emptyBundle(),
                    100L,
                    0,
                    Matrix(),
                    FlashState.UNKNOWN,
                    ColorSpace.UNSPECIFIED,
                ),
                jpegBytes,
            )
        val packet =
            Packet.of(
                jpegProxy,
                exif,
                Rect(0, 0, 16, 16),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        val postviewBitmap = Image2Bitmap(ColorSpace.DISPLAY_P3).apply(packet)
        try {
            assertThat(postviewBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            postviewBitmap.recycle()
        }

        val p3JpegProxy =
            TestImageUtil.createJpegFakeImageProxy(
                ImmutableImageInfo.create(
                    TagBundle.emptyBundle(),
                    100L,
                    0,
                    Matrix(),
                    FlashState.UNKNOWN,
                    ColorSpace.DISPLAY_P3,
                ),
                jpegBytes,
            )
        val p3Packet =
            Packet.of(
                p3JpegProxy,
                exif,
                Rect(0, 0, 16, 16),
                0,
                Matrix(),
                FakeCameraCaptureResult(),
            )
        val defaultBitmap = Image2Bitmap().apply(p3Packet)
        try {
            assertThat(defaultBitmap.colorSpace).isEqualTo(expectedP3)
        } finally {
            defaultBitmap.recycle()
        }
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    fun imageUtil_doesNotTag8BitBitmapsWithHdrColorSpaces() {
        val expectedSrgb = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
        for (hdrColorSpace in listOf(ColorSpace.BT2020_HLG, ColorSpace.BT2020_PQ)) {
            val created = ImageUtil.createArgb8888BitmapWithColorSpace(4, 4, hdrColorSpace)
            try {
                assertThat(created.colorSpace).isEqualTo(expectedSrgb)
                ImageUtil.ensureBitmapColorSpace(created, hdrColorSpace)
                assertThat(created.colorSpace).isEqualTo(expectedSrgb)
            } finally {
                created.recycle()
            }
        }
    }

    @Test
    fun imageAnalysisAnalyzer_propagatesSessionColorSpaceToAnalyzedImageProxy() {
        val analyzer = ImageAnalysisBlockingAnalyzer()
        analyzer.setColorSpace(ColorSpace.DISPLAY_P3)
        val analyzedColorSpace = AtomicReference<ColorSpace>()
        analyzer.setAnalyzer(directExecutor()) { image ->
            analyzedColorSpace.set(image.imageInfo.colorSpace)
            image.close()
        }

        val rawFrame =
            FakeImageProxy(FakeImageInfo()).apply {
                width = 16
                height = 16
            }
        analyzer.onValidImageAvailable(rawFrame)

        assertThat(analyzedColorSpace.get()).isEqualTo(ColorSpace.DISPLAY_P3)
    }

    @Test
    fun imageAnalysisCreatePipeline_propagatesColorSpaceToSessionConfigAndAnalyzer() {
        val fakeCamera = FakeCamera()
        val fakeReader = FakeImageReaderProxy(2)
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setBackgroundExecutor(directExecutor())
                .setImageReaderProxyProvider { _, _, _, _, _ -> fakeReader }
                .setSessionOptionUnpacker { _, _, _ -> }
                .build()
        val analyzedColorSpace = AtomicReference<ColorSpace>()
        imageAnalysis.setAnalyzer(directExecutor()) { image ->
            analyzedColorSpace.set(image.imageInfo.colorSpace)
            image.close()
        }
        imageAnalysis.bindToCamera(fakeCamera, null, null, null)

        val streamSpec =
            StreamSpec.builder(Size(16, 16)).setColorSpace(ColorSpace.DISPLAY_P3).build()
        try {
            val sessionConfig =
                imageAnalysis
                    .createPipeline(
                        "0",
                        imageAnalysis.currentConfig as ImageAnalysisConfig,
                        streamSpec,
                    )
                    .build()
            assertThat(sessionConfig.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)

            fakeReader.triggerImageAvailable(TagBundle.emptyBundle(), 100L)
            shadowOf(getMainLooper()).idle()

            assertThat(analyzedColorSpace.get()).isEqualTo(ColorSpace.DISPLAY_P3)
        } finally {
            imageAnalysis.clearPipeline()
            imageAnalysis.unbindFromCamera(fakeCamera)
            fakeReader.close()
        }
    }
}
