/*
 * Copyright 2022 The Android Open Source Project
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

import android.graphics.Matrix as GraphicsMatrix
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.Matrix
import android.os.Looper
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector.LENS_FACING_FRONT
import androidx.camera.core.ColorSpace
import androidx.camera.core.DynamicRange
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.impl.DeferrableSurface
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.StreamSpec
import androidx.camera.core.impl.utils.TransformUtils.sizeToRect
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.processing.util.GLUtils
import androidx.camera.core.processing.util.OutputSurface
import androidx.camera.testing.fakes.FakeCamera
import androidx.camera.testing.fakes.FakeCameraInfoInternal
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.util.ReflectionHelpers

/** Unit tests for [SurfaceOutputImpl]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class SurfaceOutputImplTest {

    companion object {
        private const val TARGET = CameraEffect.PREVIEW
        private val OUTPUT_SIZE = Size(640, 480)
        private val INPUT_SIZE = Size(640, 480)
    }

    private lateinit var fakeSurface: Surface
    private lateinit var fakeSurfaceTexture: SurfaceTexture
    private val surfacesToCleanup = mutableListOf<SurfaceEdge>()
    private val surfaceOutputsToCleanup = mutableListOf<SurfaceOutputImpl>()

    @Before
    fun setUp() {
        fakeSurfaceTexture = SurfaceTexture(0)
        fakeSurface = Surface(fakeSurfaceTexture)
    }

    @After
    fun tearDown() {
        fakeSurfaceTexture.release()
        fakeSurface.release()
        surfacesToCleanup.forEach { it.close() }
        surfaceOutputsToCleanup.forEach { it.close() }
    }

    @Test
    fun closeSurface_closeFutureIsDone() {
        // Arrange.
        val surfaceOutImpl = createFakeSurfaceOutputImpl()
        // Act: close the SurfaceOutput.
        surfaceOutImpl.close()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert:
        assertThat(surfaceOutImpl.closeFuture.isDone).isTrue()
    }

    @Test
    fun requestClose_receivesOnCloseRequested() {
        // Arrange.
        val surfaceOutImpl = createFakeSurfaceOutputImpl()
        var hasRequestedClose = false
        surfaceOutImpl.getSurface(mainThreadExecutor()) { hasRequestedClose = true }
        // Act.
        surfaceOutImpl.requestClose()
        shadowOf(Looper.getMainLooper()).idle()
        // Assert.
        assertThat(hasRequestedClose).isTrue()
    }

    @Test
    fun updateMatrixWithFrontCamera_mirrored() {
        // Arrange.
        val cameraInfo = FakeCameraInfoInternal(180, LENS_FACING_FRONT)
        val camera = FakeCamera(null, cameraInfo)
        val surfaceOut = createFakeSurfaceOutputImpl(camera)
        val input = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        // Act.
        val result = FloatArray(16)
        surfaceOut.updateTransformMatrix(result, input)

        // Assert: the result contains the flipping for OpenGL.
        val expected = floatArrayOf(-1F, 0F, 0F, 0F, 0F, 1F, 0F, 0F, 0F, 0F, 1F, 0F, 1F, 0F, 0F, 1F)
        assertThat(result).usingTolerance(1E-4).containsExactly(expected)
    }

    @Test
    fun updateMatrixWithoutCameraTransform_noCameraTransform() {
        // Arrange.
        val surfaceOut = createFakeSurfaceOutputImpl(null)
        val input = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        // Act.
        val result = FloatArray(16)
        surfaceOut.updateTransformMatrix(result, input)

        // Assert: the result contains the flipping for OpenGL.
        val expected =
            floatArrayOf(-1F, 0F, 0F, 0F, 0F, -1F, 0F, 0F, 0F, 0F, 1F, 0F, 1F, 1F, 0F, 1F)
        assertThat(result).usingTolerance(1E-4).containsExactly(expected)
    }

    @Test
    fun updateMatrixOnNonIdentityTransform_transformAppliedOnTopOfInput() {
        // Arrange.
        val surfaceOut = createFakeSurfaceOutputImpl()
        val input =
            FloatArray(16).also {
                Matrix.setIdentityM(it, 0)
                Matrix.rotateM(it, 0, 180F, 0F, 0F, 1F)
            }

        // Act.
        val result = FloatArray(16)
        surfaceOut.updateTransformMatrix(result, input)

        // Assert: the result contains the flipping for OpenGL.
        val expected =
            floatArrayOf(1F, 0F, 0F, 0F, 0F, 1F, 0F, 0F, 0F, 0F, 1F, 0F, -1F, -1F, 0F, 1F)
        assertThat(result).usingTolerance(1E-4).containsExactly(expected)
    }

    @Test
    fun closedSurface_noLongerReceivesCloseRequest() {
        // Arrange.
        val surfaceOutImpl = createFakeSurfaceOutputImpl()
        var hasRequestedClose = false
        surfaceOutImpl.getSurface(mainThreadExecutor()) { hasRequestedClose = true }

        // Act.
        surfaceOutImpl.close()
        surfaceOutImpl.requestClose()
        shadowOf(Looper.getMainLooper()).idle()

        // Assert.
        assertThat(hasRequestedClose).isFalse()
    }

    @Test
    fun requestClose_whenExecutorRejected_closesSurfaceOutput() {
        // Arrange.
        val surfaceOutImpl = createFakeSurfaceOutputImpl()
        val rejectedExecutor = Executor { throw RejectedExecutionException() }
        surfaceOutImpl.getSurface(rejectedExecutor) {}

        // Act.
        surfaceOutImpl.requestClose()

        // Assert.
        assertThat(surfaceOutImpl.isClosed).isTrue()
    }

    @Test
    fun defaultColorSpace_isUnspecified() {
        val surfaceOutImpl = createFakeSurfaceOutputImpl()
        assertThat(surfaceOutImpl.colorSpace).isEqualTo(ColorSpace.UNSPECIFIED)
    }

    @Test
    fun explicitColorSpace_isReturned() {
        val surfaceOutImpl =
            SurfaceOutputImpl(
                    fakeSurface,
                    TARGET,
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    OUTPUT_SIZE,
                    ColorSpace.DISPLAY_P3,
                    SurfaceOutput.CameraInputInfo.of(
                        INPUT_SIZE,
                        sizeToRect(INPUT_SIZE),
                        FakeCamera(),
                        /*rotationDegrees=*/ 180,
                        /*mirroring=*/ false,
                    ),
                    null,
                    GraphicsMatrix(),
                )
                .apply { surfaceOutputsToCleanup.add(this) }

        assertThat(surfaceOutImpl.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
    }

    @Test
    fun surfaceEdge_propagatesStreamSpecColorSpaceToSurfaceOutput() {
        val surfaceEdge =
            SurfaceEdge(
                    TARGET,
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    StreamSpec.builder(OUTPUT_SIZE).setColorSpace(ColorSpace.DISPLAY_P3).build(),
                    GraphicsMatrix(),
                    /*hasCameraTransform=*/ true,
                    sizeToRect(OUTPUT_SIZE),
                    /*rotationDegrees=*/ 0,
                    /*targetRotation=*/ Surface.ROTATION_0,
                    /*mirroring=*/ false,
                )
                .apply { surfacesToCleanup.add(this) }
        val deferrableSurface =
            object : DeferrableSurface(OUTPUT_SIZE, INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE) {
                override fun provideSurface() = Futures.immediateFuture(fakeSurface)
            }
        try {
            surfaceEdge.setProvider(deferrableSurface)

            val future =
                surfaceEdge.createSurfaceOutputFuture(
                    INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                    SurfaceOutput.CameraInputInfo.of(
                        INPUT_SIZE,
                        sizeToRect(INPUT_SIZE),
                        FakeCamera(),
                        /*rotationDegrees=*/ 0,
                        /*mirroring=*/ false,
                    ),
                    null,
                )
            shadowOf(Looper.getMainLooper()).idle()

            val surfaceOutput =
                future.get().also { surfaceOutputsToCleanup.add(it as SurfaceOutputImpl) }
            assertThat(surfaceOutput.colorSpace).isEqualTo(ColorSpace.DISPLAY_P3)
        } finally {
            deferrableSurface.close()
        }
    }

    @Test
    fun glUtilsChooseSurfaceAttrib_selectsDisplayP3PassthroughWhenSupported() {
        val originalNoSurface = EGL14.EGL_NO_SURFACE
        try {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(
                    EGL14::class.java,
                    "EGL_NO_SURFACE",
                    ReflectionHelpers.callConstructor(
                        EGLSurface::class.java,
                        ReflectionHelpers.ClassParameter.from(Long::class.javaPrimitiveType, 0L),
                    ),
                )
            }
            val p3Attribs =
                GLUtils.chooseSurfaceAttrib(
                    "EGL_KHR_gl_colorspace EGL_EXT_gl_colorspace_display_p3_passthrough",
                    DynamicRange.SDR,
                    ColorSpace.DISPLAY_P3,
                )
            assertThat(p3Attribs).isEqualTo(GLUtils.DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS)

            val fallbackAttribs =
                GLUtils.chooseSurfaceAttrib(
                    "EGL_KHR_gl_colorspace",
                    DynamicRange.SDR,
                    ColorSpace.DISPLAY_P3,
                )
            assertThat(fallbackAttribs).isEqualTo(GLUtils.EMPTY_ATTRIBS)

            val srgbAttribs =
                GLUtils.chooseSurfaceAttrib(
                    "EGL_EXT_gl_colorspace_display_p3_passthrough",
                    DynamicRange.SDR,
                    ColorSpace.SRGB,
                )
            assertThat(srgbAttribs).isEqualTo(GLUtils.EMPTY_ATTRIBS)

            val hlgAttribs =
                GLUtils.chooseSurfaceAttrib(
                    "EGL_EXT_gl_colorspace_bt2020_hlg EGL_EXT_gl_colorspace_display_p3_passthrough",
                    DynamicRange.HLG_10_BIT,
                    ColorSpace.DISPLAY_P3,
                )
            assertThat(hlgAttribs).isEqualTo(GLUtils.HLG_SURFACE_ATTRIBS)

            val hdr10Attribs =
                GLUtils.chooseSurfaceAttrib(
                    "EGL_EXT_gl_colorspace_display_p3_passthrough",
                    DynamicRange.HDR10_10_BIT,
                    ColorSpace.DISPLAY_P3,
                )
            assertThat(hdr10Attribs).isEqualTo(GLUtils.EMPTY_ATTRIBS)
        } finally {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", null)
            }
        }
    }

    @Test
    fun openGlRenderer_registerOutputSurfaceWithNewColorSpace_invalidatesCachedSurface() {
        val originalNoSurface = EGL14.EGL_NO_SURFACE
        try {
            val stubEglSurface =
                originalNoSurface
                    ?: ReflectionHelpers.callConstructor(
                            EGLSurface::class.java,
                            ReflectionHelpers.ClassParameter.from(
                                Long::class.javaPrimitiveType,
                                0L,
                            ),
                        )
                        .also {
                            ReflectionHelpers.setStaticField(
                                EGL14::class.java,
                                "EGL_NO_SURFACE",
                                it,
                            )
                        }
            val removedSurfaces = mutableListOf<Surface>()
            val renderer =
                object : OpenGlRenderer() {
                    init {
                        mInitialized.set(true)
                        mGlThread = Thread.currentThread()
                    }

                    fun putCachedSurface(surface: Surface, outputSurface: OutputSurface) {
                        mOutputSurfaceMap[surface] = outputSurface
                    }

                    override fun removeOutputSurfaceInternal(
                        surface: Surface,
                        unregister: Boolean,
                    ) {
                        removedSurfaces.add(surface)
                        mOutputSurfaceMap[surface] = GLUtils.NO_OUTPUT_SURFACE
                    }
                }
            val cachedOutput = OutputSurface.of(stubEglSurface, 640, 480)
            renderer.registerOutputSurface(fakeSurface, ColorSpace.SRGB)
            renderer.putCachedSurface(fakeSurface, cachedOutput)

            // Re-registering with the same color space preserves the cached surface.
            renderer.registerOutputSurface(fakeSurface, ColorSpace.SRGB)
            assertThat(removedSurfaces).isEmpty()

            // Re-registering with a different color space invalidates the cached surface.
            renderer.registerOutputSurface(fakeSurface, ColorSpace.DISPLAY_P3)
            assertThat(removedSurfaces).containsExactly(fakeSurface)
        } finally {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", null)
            }
        }
    }

    @Test
    fun openGlRenderer_displayP3OutputSurface_createsWithP3PassthroughAttribs() {
        withStubEglNoSurface { stubEglSurface ->
            val renderer = RecordingOpenGlRenderer(stubEglSurface)
            renderer.registerOutputSurface(fakeSurface, ColorSpace.DISPLAY_P3)

            val outputSurface = renderer.createOutputSurface(fakeSurface)

            assertThat(outputSurface).isNotNull()
            assertThat(renderer.requestedAttribs)
                .containsExactly(GLUtils.DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS)
        }
    }

    @Test
    fun openGlRenderer_displayP3SurfaceCreationFails_retriesWithDefaultAttribs() {
        withStubEglNoSurface { stubEglSurface ->
            val renderer =
                RecordingOpenGlRenderer(
                    stubEglSurface,
                    failingAttribs = GLUtils.DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS,
                )
            renderer.registerOutputSurface(fakeSurface, ColorSpace.DISPLAY_P3)

            val outputSurface = renderer.createOutputSurface(fakeSurface)

            assertThat(outputSurface).isNotNull()
            assertThat(renderer.requestedAttribs)
                .containsExactly(
                    GLUtils.DISPLAY_P3_PASSTHROUGH_SURFACE_ATTRIBS,
                    GLUtils.EMPTY_ATTRIBS,
                )
                .inOrder()
        }
    }

    @Test
    fun openGlRenderer_unspecifiedOutputSurface_createsWithDefaultAttribs() {
        withStubEglNoSurface { stubEglSurface ->
            val renderer = RecordingOpenGlRenderer(stubEglSurface)
            renderer.registerOutputSurface(fakeSurface, ColorSpace.UNSPECIFIED)

            val outputSurface = renderer.createOutputSurface(fakeSurface)

            assertThat(outputSurface).isNotNull()
            assertThat(renderer.requestedAttribs).containsExactly(GLUtils.EMPTY_ATTRIBS)
        }
    }

    @Test
    fun openGlRenderer_encoderInputSurfaceWithDisplayP3_usesEmptyAttribs() {
        withStubEglNoSurface { stubEglSurface ->
            val renderer = RecordingOpenGlRenderer(stubEglSurface)
            renderer.registerOutputSurface(
                fakeSurface,
                /* isEncoderInputSurface= */ true,
                ColorSpace.DISPLAY_P3,
            )

            val outputSurface = renderer.createOutputSurface(fakeSurface)

            assertThat(outputSurface).isNotNull()
            assertThat(renderer.requestedAttribs).containsExactly(GLUtils.EMPTY_ATTRIBS)
        }
    }

    /**
     * An [OpenGlRenderer] that supports Display P3 passthrough and records the attributes used to
     * create EGL window surfaces instead of calling EGL.
     */
    private class RecordingOpenGlRenderer(
        private val eglSurface: EGLSurface,
        private val failingAttribs: IntArray? = null,
    ) : OpenGlRenderer() {
        val requestedAttribs = mutableListOf<IntArray>()

        init {
            mInitialized.set(true)
            mGlThread = Thread.currentThread()
            mEglExtensions = "EGL_KHR_gl_colorspace EGL_EXT_gl_colorspace_display_p3_passthrough"
        }

        fun createOutputSurface(surface: Surface): OutputSurface? =
            createOutputSurfaceInternal(surface)

        override fun createEglWindowSurface(surface: Surface, surfaceAttrib: IntArray): EGLSurface {
            requestedAttribs.add(surfaceAttrib)
            if (surfaceAttrib === failingAttribs) {
                throw IllegalStateException("eglCreateWindowSurface: EGL error: 0x3004")
            }
            return eglSurface
        }
    }

    private fun withStubEglNoSurface(block: (EGLSurface) -> Unit) {
        val originalNoSurface = EGL14.EGL_NO_SURFACE
        try {
            val stubEglSurface =
                originalNoSurface
                    ?: ReflectionHelpers.callConstructor(
                            EGLSurface::class.java,
                            ReflectionHelpers.ClassParameter.from(
                                Long::class.javaPrimitiveType,
                                0L,
                            ),
                        )
                        .also {
                            ReflectionHelpers.setStaticField(
                                EGL14::class.java,
                                "EGL_NO_SURFACE",
                                it,
                            )
                        }
            block(stubEglSurface)
        } finally {
            if (originalNoSurface == null) {
                ReflectionHelpers.setStaticField(EGL14::class.java, "EGL_NO_SURFACE", null)
            }
        }
    }

    private fun createFakeSurfaceOutputImpl(camera: FakeCamera? = FakeCamera()) =
        SurfaceOutputImpl(
                fakeSurface,
                TARGET,
                INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE,
                OUTPUT_SIZE,
                SurfaceOutput.CameraInputInfo.of(
                    INPUT_SIZE,
                    sizeToRect(INPUT_SIZE),
                    camera,
                    /*rotationDegrees=*/ 180,
                    /*mirroring=*/ false,
                ),
                null,
                android.graphics.Matrix(),
            )
            .apply { surfaceOutputsToCleanup.add(this) }
}
