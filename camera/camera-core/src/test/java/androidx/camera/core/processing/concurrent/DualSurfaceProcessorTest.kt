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

package androidx.camera.core.processing.concurrent

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.ColorSpace
import androidx.camera.core.CompositionSettings
import androidx.camera.core.DynamicRange
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.processing.ShaderProvider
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

/** Unit tests for [DualSurfaceProcessor]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class DualSurfaceProcessorTest {

    @Test
    fun onOutputSurface_forwardsColorSpaceToGlRenderer() {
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
            val registeredLatch = CountDownLatch(1)
            var recordedIsEncoderInputSurface: Boolean? = null
            var recordedColorSpace: ColorSpace? = null
            val fakeRenderer =
                object :
                    DualOpenGlRenderer(CompositionSettings.DEFAULT, CompositionSettings.DEFAULT) {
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

            val processor = DualSurfaceProcessor(DynamicRange.SDR, emptyMap(), fakeRenderer)
            val surfaceTexture = SurfaceTexture(0)
            val outputSurface = Surface(surfaceTexture)
            try {
                processor.onOutputSurface(
                    object : SurfaceOutput {
                        override fun getSurface(
                            executor: Executor,
                            listener: Consumer<SurfaceOutput.Event>,
                        ): Surface = outputSurface

                        override fun getTargets(): Int = CameraEffect.PREVIEW

                        override fun getSize(): Size = Size(640, 480)

                        override fun getFormat(): Int = INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE

                        override fun getColorSpace(): ColorSpace = ColorSpace.DISPLAY_P3

                        override fun close() {}

                        override fun updateTransformMatrix(
                            updated: FloatArray,
                            original: FloatArray,
                        ) {}
                    }
                )
                assertThat(registeredLatch.await(5, TimeUnit.SECONDS)).isTrue()
                assertThat(recordedIsEncoderInputSurface).isFalse()
                assertThat(recordedColorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
            } finally {
                processor.release()
                outputSurface.release()
                surfaceTexture.release()
            }
        } finally {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", null)
            }
        }
    }
}
