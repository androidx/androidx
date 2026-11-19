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

package androidx.camera.effects.opengl

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.view.Surface
import androidx.camera.core.ColorSpace
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Unit tests for [GlContext] Display P3 support. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS], shadows = [GlContextTest.ShadowTrackingEgl14::class])
class GlContextTest {

    @Before
    fun setUp() {
        ShadowTrackingEgl14.reset()
    }

    @Test
    fun glRendererInit_whenEglGetDisplayReturnsNoDisplay_doesNotTerminateDisplay() {
        ShadowTrackingEgl14.returnNoDisplay = true

        val thrown = assertThrows(IllegalStateException::class.java) { GlRenderer(0).init() }

        assertThat(thrown).hasMessageThat().contains("Unable to get EGL14 display")
        assertThat(ShadowTrackingEgl14.initializeCount).isEqualTo(0)
        assertThat(ShadowTrackingEgl14.terminateCount).isEqualTo(0)
    }

    @Test
    fun glRendererInit_whenEglInitializeFails_doesNotTerminateDisplay() {
        ShadowTrackingEgl14.initializeResult = false

        val thrown = assertThrows(IllegalStateException::class.java) { GlRenderer(0).init() }

        assertThat(thrown).hasMessageThat().contains("Unable to initialize EGL14")
        assertThat(ShadowTrackingEgl14.initializeCount).isEqualTo(1)
        assertThat(ShadowTrackingEgl14.terminateCount).isEqualTo(0)
    }

    @Test
    fun glRendererInit_whenEglChooseConfigFails_terminatesDisplayExactlyOnce() {
        ShadowTrackingEgl14.chooseConfigResult = false

        val thrown = assertThrows(IllegalStateException::class.java) { GlRenderer(0).init() }

        assertThat(thrown).hasMessageThat().contains("Unable to find a suitable EGLConfig")
        assertThat(ShadowTrackingEgl14.initializeCount).isEqualTo(1)
        assertThat(ShadowTrackingEgl14.terminateCount).isEqualTo(1)
    }

    @Test
    fun glContext_registerSurfaceWithNewColorSpace_recreatesWindowSurface() {
        ShadowTrackingEgl14.eglExtensions = "EGL_EXT_gl_colorspace_display_p3_passthrough"
        val glContext = GlContext()
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        try {
            glContext.init()
            glContext.registerSurface(surface, ColorSpace.SRGB)
            glContext.drawAndSwap(surface, 1000L)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs).hasSize(1)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs[0])
                .isEqualTo(intArrayOf(EGL14.EGL_NONE))

            // Re-registering with DISPLAY_P3 invalidates the cached surface and recreates with P3.
            glContext.registerSurface(surface, ColorSpace.DISPLAY_P3)
            glContext.drawAndSwap(surface, 2000L)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs).hasSize(2)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs[1])
                .isEqualTo(intArrayOf(0x309D, 0x3490, EGL14.EGL_NONE))
        } finally {
            glContext.release()
            surface.release()
            surfaceTexture.release()
        }
    }

    @Test
    fun glContext_withDisplayP3AndPassthroughExtension_createsDisplayP3WindowSurface() {
        ShadowTrackingEgl14.eglExtensions =
            "EGL_KHR_gl_colorspace EGL_EXT_gl_colorspace_display_p3_passthrough"
        val glContext = GlContext()
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        try {
            glContext.init()
            glContext.registerSurface(surface, ColorSpace.DISPLAY_P3)
            glContext.drawAndSwap(surface, 1000L)

            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs).hasSize(1)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs[0])
                .isEqualTo(intArrayOf(0x309D, 0x3490, EGL14.EGL_NONE))
        } finally {
            glContext.release()
            surface.release()
            surfaceTexture.release()
        }
    }

    @Test
    fun glContext_whenDisplayP3WindowSurfaceFails_fallsBackToDefaultAttribs() {
        ShadowTrackingEgl14.eglExtensions = "EGL_EXT_gl_colorspace_display_p3_passthrough"
        ShadowTrackingEgl14.failP3WindowSurface = true
        val glContext = GlContext()
        val surfaceTexture = SurfaceTexture(0)
        val surface = Surface(surfaceTexture)
        try {
            glContext.init()
            glContext.registerSurface(surface, ColorSpace.DISPLAY_P3)
            glContext.drawAndSwap(surface, 1000L)

            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs).hasSize(2)
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs[0])
                .isEqualTo(intArrayOf(0x309D, 0x3490, EGL14.EGL_NONE))
            assertThat(ShadowTrackingEgl14.windowSurfaceAttribs[1])
                .isEqualTo(intArrayOf(EGL14.EGL_NONE))
        } finally {
            glContext.release()
            surface.release()
            surfaceTexture.release()
        }
    }

    @Implements(EGL14::class)
    class ShadowTrackingEgl14 {
        companion object {
            // Use a non-zero handle: a zero handle equals EGL14.EGL_NO_DISPLAY.
            private val fakeDisplay: EGLDisplay =
                ReflectionHelpers.callConstructor(
                    EGLDisplay::class.java,
                    ClassParameter.from(Long::class.javaPrimitiveType, 1L),
                )
            private val fakeConfig: EGLConfig =
                ReflectionHelpers.callConstructor(
                    EGLConfig::class.java,
                    ClassParameter.from(Long::class.javaPrimitiveType, 2L),
                )
            private val fakeContext: EGLContext =
                ReflectionHelpers.callConstructor(
                    EGLContext::class.java,
                    ClassParameter.from(Long::class.javaPrimitiveType, 3L),
                )
            private val fakeSurface: EGLSurface =
                ReflectionHelpers.callConstructor(
                    EGLSurface::class.java,
                    ClassParameter.from(Long::class.javaPrimitiveType, 4L),
                )

            var returnNoDisplay: Boolean = false
            var initializeResult: Boolean = true
            var chooseConfigResult: Boolean = true
            var eglExtensions: String = ""
            var failP3WindowSurface: Boolean = false
            var nextError: Int = EGL14.EGL_SUCCESS
            var initializeCount: Int = 0
            var terminateCount: Int = 0
            val windowSurfaceAttribs = mutableListOf<IntArray>()

            fun reset() {
                returnNoDisplay = false
                initializeResult = true
                chooseConfigResult = true
                eglExtensions = ""
                failP3WindowSurface = false
                nextError = EGL14.EGL_SUCCESS
                initializeCount = 0
                terminateCount = 0
                windowSurfaceAttribs.clear()
            }

            @Implementation
            @JvmStatic
            fun eglGetDisplay(displayId: Int): EGLDisplay? =
                if (returnNoDisplay) EGL14.EGL_NO_DISPLAY else fakeDisplay

            @Implementation
            @JvmStatic
            fun eglInitialize(
                dpy: EGLDisplay?,
                major: IntArray?,
                majorOffset: Int,
                minor: IntArray?,
                minorOffset: Int,
            ): Boolean {
                initializeCount++
                return initializeResult
            }

            @Implementation
            @JvmStatic
            fun eglChooseConfig(
                dpy: EGLDisplay?,
                attribList: IntArray?,
                attribListOffset: Int,
                configs: Array<EGLConfig?>?,
                configsOffset: Int,
                configSize: Int,
                numConfig: IntArray?,
                numConfigOffset: Int,
            ): Boolean {
                if (chooseConfigResult && configs != null && configs.size > configsOffset) {
                    configs[configsOffset] = fakeConfig
                }
                if (chooseConfigResult && numConfig != null && numConfig.size > numConfigOffset) {
                    numConfig[numConfigOffset] = 1
                }
                return chooseConfigResult
            }

            @Implementation
            @JvmStatic
            fun eglCreateContext(
                dpy: EGLDisplay?,
                config: EGLConfig?,
                shareContext: EGLContext?,
                attribList: IntArray?,
                offset: Int,
            ): EGLContext = fakeContext

            @Implementation
            @JvmStatic
            fun eglQueryContext(
                dpy: EGLDisplay?,
                ctx: EGLContext?,
                attribute: Int,
                value: IntArray?,
                offset: Int,
            ): Boolean {
                if (value != null && value.size > offset) {
                    value[offset] = 2
                }
                return true
            }

            @Implementation
            @JvmStatic
            fun eglCreatePbufferSurface(
                dpy: EGLDisplay?,
                config: EGLConfig?,
                attribList: IntArray?,
                offset: Int,
            ): EGLSurface = fakeSurface

            @Implementation
            @JvmStatic
            fun eglCreateWindowSurface(
                dpy: EGLDisplay?,
                config: EGLConfig?,
                win: Any?,
                attribList: IntArray?,
                offset: Int,
            ): EGLSurface? {
                val copy = attribList?.clone() ?: intArrayOf()
                windowSurfaceAttribs.add(copy)
                if (failP3WindowSurface && copy.contains(0x3490)) {
                    nextError = EGL14.EGL_BAD_ATTRIBUTE
                    return EGL14.EGL_NO_SURFACE
                }
                return fakeSurface
            }

            @Implementation
            @JvmStatic
            fun eglQuerySurface(
                dpy: EGLDisplay?,
                surface: EGLSurface?,
                attribute: Int,
                value: IntArray?,
                offset: Int,
            ): Boolean {
                if (value != null && value.size > offset) {
                    value[offset] = 64
                }
                return true
            }

            @Implementation
            @JvmStatic
            fun eglQueryString(dpy: EGLDisplay?, name: Int): String = eglExtensions

            @Implementation
            @JvmStatic
            fun eglGetError(): Int {
                val err = nextError
                nextError = EGL14.EGL_SUCCESS
                return err
            }

            @Implementation
            @JvmStatic
            fun eglMakeCurrent(
                dpy: EGLDisplay?,
                draw: EGLSurface?,
                read: EGLSurface?,
                ctx: EGLContext?,
            ): Boolean = true

            @Implementation
            @JvmStatic
            fun eglSwapBuffers(dpy: EGLDisplay?, surface: EGLSurface?): Boolean = true

            @Implementation
            @JvmStatic
            fun eglDestroySurface(dpy: EGLDisplay?, surface: EGLSurface?): Boolean = true

            @Implementation
            @JvmStatic
            fun eglDestroyContext(dpy: EGLDisplay?, ctx: EGLContext?): Boolean = true

            @Implementation
            @JvmStatic
            fun eglTerminate(dpy: EGLDisplay?): Boolean {
                terminateCount++
                return true
            }

            @Implementation @JvmStatic fun eglReleaseThread(): Boolean = true
        }
    }
}
