/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.core.processing

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.DataSpace
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.processing.util.GLUtils.InputFormat
import androidx.camera.core.processing.util.GraphicDeviceInfo
import androidx.core.util.Consumer
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.util.ReflectionHelpers

/** Unit tests for [DefaultSurfaceProcessor]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class DefaultSurfaceProcessorTest {

    @Test
    fun setFactorySupplier_factoryProvidesInstance() {
        // Arrange: create a no-op processor and set it on the factory.
        val noOpProcessor =
            object : SurfaceProcessorInternal {
                override fun onInputSurface(request: SurfaceRequest) {}

                override fun onOutputSurface(surfaceOutput: SurfaceOutput) {}

                override fun release() {}
            }
        DefaultSurfaceProcessor.Factory.setSupplier { noOpProcessor }
        // Assert: new instance returns the no-op processor.
        assertThat(DefaultSurfaceProcessor.Factory.newInstance(DynamicRange.SDR))
            .isSameInstanceAs(noOpProcessor)
    }

    @Config(minSdk = 33)
    @Test
    fun isFullRangeDataSpace_fullRangeDataSpace_returnsTrue() {
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(DataSpace.DATASPACE_BT2020_HLG))
            .isTrue()
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(DataSpace.DATASPACE_BT2020_PQ))
            .isTrue()
    }

    @Config(minSdk = 33)
    @Test
    fun isFullRangeDataSpace_limitedRangeDataSpace_returnsFalse() {
        val bt2020ItuHlg =
            DataSpace.pack(
                DataSpace.STANDARD_BT2020,
                DataSpace.TRANSFER_HLG,
                DataSpace.RANGE_LIMITED,
            )
        val bt2020ItuPq =
            DataSpace.pack(
                DataSpace.STANDARD_BT2020,
                DataSpace.TRANSFER_ST2084,
                DataSpace.RANGE_LIMITED,
            )
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(bt2020ItuHlg)).isFalse()
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(bt2020ItuPq)).isFalse()
    }

    @Config(minSdk = 33)
    @Test
    fun isFullRangeDataSpace_unknownDataSpace_returnsFalse() {
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(DataSpace.DATASPACE_UNKNOWN))
            .isFalse()
    }

    @Config(minSdk = 33)
    @Test
    fun isFullRangeDataSpace_unspecifiedRange_returnsFalse() {
        val bt2020HlgWithoutRange =
            DataSpace.pack(
                DataSpace.STANDARD_BT2020,
                DataSpace.TRANSFER_HLG,
                DataSpace.RANGE_UNSPECIFIED,
            )
        assertThat(DefaultSurfaceProcessor.isFullRangeDataSpace(bt2020HlgWithoutRange)).isFalse()
    }

    @Config(sdk = [Config.TARGET_SDK])
    @Test
    fun onOutputSurface_forwardsColorSpaceToGlRenderer() = withStubEglNoSurface {
        val registeredLatch = CountDownLatch(1)
        var recordedIsEncoderInputSurface: Boolean? = null
        var recordedColorSpace: ColorSpace? = null
        val fakeRenderer =
            object : OpenGlRenderer() {
                override fun init(
                    dynamicRange: DynamicRange,
                    shaderOverrides: Map<InputFormat, ShaderProvider>,
                ): GraphicDeviceInfo = GraphicDeviceInfo.builder().build()

                override fun registerOutputSurface(
                    surface: Surface,
                    isEncoderInputSurface: Boolean,
                    colorSpace: ColorSpace,
                ) {
                    recordedIsEncoderInputSurface = isEncoderInputSurface
                    recordedColorSpace = colorSpace
                    registeredLatch.countDown()
                }

                override fun unregisterOutputSurface(surface: Surface) {}

                override fun release() {}
            }

        val processor = DefaultSurfaceProcessor(DynamicRange.SDR, emptyMap(), fakeRenderer)
        val surfaceTexture = SurfaceTexture(0)
        val outputSurface = Surface(surfaceTexture)
        try {
            processor.onOutputSurface(
                createFakeSurfaceOutput(
                    outputSurface,
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    ColorSpace.DISPLAY_P3,
                )
            )
            assertThat(registeredLatch.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(recordedIsEncoderInputSurface).isFalse()
            assertThat(recordedColorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        } finally {
            processor.release()
            outputSurface.release()
            surfaceTexture.release()
        }
    }

    @Config(sdk = [Config.TARGET_SDK])
    @Test
    fun onOutputSurface_videoCaptureForwardsEncoderInputFlagAndColorSpaceToGlRenderer() =
        withStubEglNoSurface {
            val registeredLatch = CountDownLatch(1)
            var recordedIsEncoderInputSurface: Boolean? = null
            var recordedColorSpace: ColorSpace? = null
            val fakeRenderer =
                object : OpenGlRenderer() {
                    override fun init(
                        dynamicRange: DynamicRange,
                        shaderOverrides: Map<InputFormat, ShaderProvider>,
                    ): GraphicDeviceInfo = GraphicDeviceInfo.builder().build()

                    override fun registerOutputSurface(
                        surface: Surface,
                        isEncoderInputSurface: Boolean,
                        colorSpace: ColorSpace,
                    ) {
                        recordedIsEncoderInputSurface = isEncoderInputSurface
                        recordedColorSpace = colorSpace
                        registeredLatch.countDown()
                    }

                    override fun unregisterOutputSurface(surface: Surface) {}

                    override fun release() {}
                }

            val processor = DefaultSurfaceProcessor(DynamicRange.SDR, emptyMap(), fakeRenderer)
            val surfaceTexture = SurfaceTexture(0)
            val outputSurface = Surface(surfaceTexture)
            try {
                processor.onOutputSurface(
                    createFakeSurfaceOutput(
                        outputSurface,
                        INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                        ColorSpace.DISPLAY_P3,
                        targets = CameraEffect.VIDEO_CAPTURE,
                    )
                )
                assertThat(registeredLatch.await(5, TimeUnit.SECONDS)).isTrue()
                assertThat(recordedIsEncoderInputSurface).isTrue()
                assertThat(recordedColorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
            } finally {
                processor.release()
                outputSurface.release()
                surfaceTexture.release()
            }
        }

    @Config(sdk = [Config.TARGET_SDK])
    @Test
    fun onFrameAvailable_snapshotForwardsJpegOutputColorSpaceToGlRenderer() = withStubEglNoSurface {
        val registeredLatch = CountDownLatch(1)
        val snapshotLatch = CountDownLatch(1)
        var recordedSnapshotColorSpace: ColorSpace? = null
        val fakeRenderer =
            object : OpenGlRenderer() {
                override fun init(
                    dynamicRange: DynamicRange,
                    shaderOverrides: Map<InputFormat, ShaderProvider>,
                ): GraphicDeviceInfo = GraphicDeviceInfo.builder().build()

                override fun registerOutputSurface(
                    surface: Surface,
                    isEncoderInputSurface: Boolean,
                    colorSpace: ColorSpace,
                ) {
                    registeredLatch.countDown()
                }

                override fun unregisterOutputSurface(surface: Surface) {}

                override fun snapshot(
                    size: Size,
                    textureTransform: FloatArray,
                    colorSpace: ColorSpace,
                ): Bitmap {
                    recordedSnapshotColorSpace = colorSpace
                    snapshotLatch.countDown()
                    // Abort before JNI writeJpegBytesToSurface in Robolectric.
                    throw RuntimeException("stop after capturing ColorSpace")
                }

                override fun release() {}
            }

        val processor = DefaultSurfaceProcessor(DynamicRange.SDR, emptyMap(), fakeRenderer)
        val outputTexture = SurfaceTexture(0)
        val jpegSurface = Surface(outputTexture)
        val inputTexture = SurfaceTexture(1)
        try {
            processor.onOutputSurface(
                createFakeSurfaceOutput(jpegSurface, ImageFormat.JPEG, ColorSpace.DISPLAY_P3)
            )
            assertThat(registeredLatch.await(5, TimeUnit.SECONDS)).isTrue()

            processor.snapshot(/* jpegQuality= */ 90, /* rotationDegrees= */ 0)
            processor.mGlHandler.post { processor.onFrameAvailable(inputTexture) }

            assertThat(snapshotLatch.await(5, TimeUnit.SECONDS)).isTrue()
            assertThat(recordedSnapshotColorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        } finally {
            processor.release()
            jpegSurface.release()
            outputTexture.release()
            inputTexture.release()
        }
    }

    private fun withStubEglNoSurface(block: () -> Unit) {
        val originalNoSurface = EGL14.EGL_NO_SURFACE
        try {
            if (originalNoSurface == null) {
                val stub =
                    ReflectionHelpers.callConstructor(
                        EGLSurface::class.java,
                        ReflectionHelpers.ClassParameter.from(Long::class.javaPrimitiveType, 0L),
                    )
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", stub)
            }
            block()
        } finally {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", null)
            }
        }
    }

    private fun createFakeSurfaceOutput(
        surface: Surface,
        format: Int,
        colorSpace: ColorSpace,
        targets: Int = CameraEffect.PREVIEW,
    ): SurfaceOutput =
        object : SurfaceOutput {
            override fun getSurface(
                executor: Executor,
                listener: Consumer<SurfaceOutput.Event>,
            ): Surface = surface

            override fun getTargets(): Int = targets

            override fun getSize(): Size = Size(640, 480)

            override fun getFormat(): Int = format

            override fun getColorSpace(): ColorSpace = colorSpace

            override fun close() {}

            override fun updateTransformMatrix(updated: FloatArray, original: FloatArray) {}
        }
}
