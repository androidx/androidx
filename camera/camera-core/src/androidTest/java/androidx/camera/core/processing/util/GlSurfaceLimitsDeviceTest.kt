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

package androidx.camera.core.processing.util

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import androidx.camera.core.DynamicRange
import androidx.camera.core.processing.OpenGlRenderer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.Executors
import java.util.concurrent.Phaser
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real-device EGL/OpenGL ES instrumented tests for [GlSurfaceLimits]. */
@MediumTest
@RunWith(AndroidJUnit4::class)
class GlSurfaceLimitsDeviceTest {

    @Before
    fun setUp() {
        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
    }

    @After
    fun tearDown() {
        try {
            awaitQueryThreadsExited()
        } finally {
            GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
        }
    }

    @Test
    fun getMaxSurfaceDimension_isolatedQuery_matchesOpenGlRendererAndLeavesNoCallerContext() {
        // Query from a thread without a current EGL context.
        assertThat(EGL14.eglGetCurrentContext()).isEqualTo(EGL14.EGL_NO_CONTEXT)
        val isolatedLimit = GlSurfaceLimits.getMaxSurfaceDimension()
        assertThat(isolatedLimit).isGreaterThan(0)
        assertThat(EGL14.eglGetCurrentContext()).isEqualTo(EGL14.EGL_NO_CONTEXT)

        // Reset cache and verify OpenGlRenderer.init() warms the cache to the exact same limit
        // without leaving any GL error on the renderer context.
        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
        val glThread = HandlerThread("GlSurfaceLimitsDeviceTest-renderer").apply { start() }
        try {
            val glHandler = Handler(glThread.looper)
            runBlocking(glHandler.asCoroutineDispatcher()) {
                val renderer = OpenGlRenderer()
                renderer.init(DynamicRange.SDR)
                try {
                    assertThat(GLES20.glGetError()).isEqualTo(GLES20.GL_NO_ERROR)
                    // Empty candidate list bypasses probing so this fails unless
                    // OpenGlRenderer.init() warmed the cache.
                    assertThat(GlSurfaceLimits.getMaxSurfaceDimensionForSizes(emptyList()))
                        .isEqualTo(isolatedLimit)
                } finally {
                    renderer.release()
                }
            }
        } finally {
            glThread.quitSafely()
            glThread.join(TIMEOUT_MS)
        }
    }

    @Test
    fun getMaxSurfaceDimension_withActiveEglContext_preservesContextMatchesGlesAndNoGlError() {
        // Ensure the process-lifetime default display pin is held before the test's own
        // eglInitialize/eglTerminate pair runs so refs never drop 1 -> 0 in headless processes.
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isGreaterThan(0)
        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()

        val glThread = HandlerThread("GlSurfaceLimitsDeviceTest-ctx").apply { start() }
        try {
            val glHandler = Handler(glThread.looper)
            runBlocking(glHandler.asCoroutineDispatcher()) {
                val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                assertThat(EGL14.eglInitialize(display, version, 0, version, 1)).isTrue()
                var context: EGLContext = EGL14.EGL_NO_CONTEXT
                var surface: EGLSurface = EGL14.EGL_NO_SURFACE
                try {
                    val configAttribs =
                        intArrayOf(
                            EGL14.EGL_RENDERABLE_TYPE,
                            EGL14.EGL_OPENGL_ES2_BIT,
                            EGL14.EGL_SURFACE_TYPE,
                            EGL14.EGL_PBUFFER_BIT,
                            EGL14.EGL_NONE,
                        )
                    val configs = arrayOfNulls<EGLConfig>(1)
                    val numConfigs = IntArray(1)
                    assertThat(
                            EGL14.eglChooseConfig(
                                display,
                                configAttribs,
                                0,
                                configs,
                                0,
                                1,
                                numConfigs,
                                0,
                            )
                        )
                        .isTrue()
                    assertThat(numConfigs[0]).isGreaterThan(0)
                    val eglConfig = requireNotNull(configs[0])
                    val contextAttribs =
                        intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
                    context =
                        EGL14.eglCreateContext(
                            display,
                            eglConfig,
                            EGL14.EGL_NO_CONTEXT,
                            contextAttribs,
                            0,
                        )
                    val surfaceAttribs =
                        intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE)
                    surface = EGL14.eglCreatePbufferSurface(display, eglConfig, surfaceAttribs, 0)
                    assertThat(EGL14.eglMakeCurrent(display, surface, surface, context)).isTrue()

                    // Clear any pre-existing GL error before querying.
                    GLES20.glGetError()

                    val queriedLimit = GlSurfaceLimits.getMaxSurfaceDimension()
                    assertThat(GLES20.glGetError()).isEqualTo(GLES20.GL_NO_ERROR)
                    assertThat(EGL14.eglGetCurrentContext()).isEqualTo(context)
                    assertThat(EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)).isEqualTo(surface)
                    assertThat(EGL14.eglGetCurrentSurface(EGL14.EGL_READ)).isEqualTo(surface)

                    val maxTex = IntArray(1)
                    val maxRb = IntArray(1)
                    val maxVp = IntArray(2)
                    GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTex, 0)
                    GLES20.glGetIntegerv(GLES20.GL_MAX_RENDERBUFFER_SIZE, maxRb, 0)
                    GLES20.glGetIntegerv(GLES20.GL_MAX_VIEWPORT_DIMS, maxVp, 0)
                    val expected =
                        listOf(maxTex[0], maxRb[0], maxVp[0], maxVp[1]).filter { it > 0 }.min()
                    assertThat(queriedLimit).isEqualTo(expected)
                } finally {
                    EGL14.eglMakeCurrent(
                        display,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT,
                    )
                    if (surface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(display, surface)
                    }
                    if (context != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(display, context)
                    }
                    EGL14.eglTerminate(display)
                    EGL14.eglReleaseThread()
                }
            }
        } finally {
            glThread.quitSafely()
            glThread.join(TIMEOUT_MS)
        }
    }

    @Test
    fun getMaxSurfaceDimensionForSizes_skipsProbeForSmallSizesAndQueriesForLargeSizes() {
        // Small candidates do not populate the cache when unqueried.
        assertThat(
                GlSurfaceLimits.getMaxSurfaceDimensionForSizes(
                    listOf(Size(1920, 1440), Size(1920, 1080), Size(1280, 720))
                )
            )
            .isEqualTo(GlSurfaceLimits.MAX_SURFACE_DIMENSION_UNKNOWN)

        // Large candidates trigger the real EGL query and populate the cache.
        val resolved =
            GlSurfaceLimits.getMaxSurfaceDimensionForSizes(
                listOf(Size(4160, 3120), Size(1920, 1080))
            )
        assertThat(resolved).isGreaterThan(0)

        // Once cached, even small candidate lists immediately receive the cached limit.
        assertThat(GlSurfaceLimits.getMaxSurfaceDimensionForSizes(listOf(Size(1920, 1080))))
            .isEqualTo(resolved)
    }

    @Test
    fun getMaxSurfaceDimension_concurrentQueriesWithOpenGlRenderer_succeeds() {
        val expectedLimit = GlSurfaceLimits.getMaxSurfaceDimension()
        assertThat(expectedLimit).isGreaterThan(0)

        val workerCount = 4
        val rounds = 6
        val phaser = Phaser(workerCount)
        val firstFailure = AtomicReference<Throwable?>()
        val executor = Executors.newFixedThreadPool(workerCount)
        try {
            val futures =
                (0 until workerCount).map { workerIndex ->
                    executor.submit {
                        for (round in 0 until rounds) {
                            if (firstFailure.get() != null) return@submit
                            try {
                                // Phase 1: wait for all workers to finish the prior round before
                                // resetting the shared cache.
                                if (
                                    phaser.awaitAdvanceInterruptibly(
                                        phaser.arrive(),
                                        TIMEOUT_MS,
                                        TimeUnit.MILLISECONDS,
                                    ) < 0
                                ) {
                                    return@submit
                                }
                                if (workerIndex == 0) {
                                    awaitQueryThreadsExited()
                                    GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
                                }
                                // Phase 2: release all workers concurrently after cache reset.
                                if (
                                    phaser.awaitAdvanceInterruptibly(
                                        phaser.arrive(),
                                        TIMEOUT_MS,
                                        TimeUnit.MILLISECONDS,
                                    ) < 0
                                ) {
                                    return@submit
                                }
                                if (workerIndex == 0) {
                                    val renderer = OpenGlRenderer()
                                    renderer.init(DynamicRange.SDR)
                                    try {
                                        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
                                            .isEqualTo(expectedLimit)
                                    } finally {
                                        renderer.release()
                                    }
                                } else {
                                    val dim = GlSurfaceLimits.getMaxSurfaceDimension()
                                    assertThat(dim).isEqualTo(expectedLimit)
                                }
                            } catch (t: Throwable) {
                                firstFailure.compareAndSet(null, t)
                                phaser.forceTermination()
                                return@submit
                            }
                        }
                    }
                }
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
            assertWithMessage("Unexpected concurrent EGL query failure: ${firstFailure.get()}")
                .that(firstFailure.get())
                .isNull()
        } finally {
            phaser.forceTermination()
            executor.shutdownNow()
            executor.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    private fun awaitQueryThreadsExited() {
        Thread.getAllStackTraces()
            .keys
            .filter { it.name == "CameraX-gl_query" }
            .forEach {
                it.join(TIMEOUT_MS)
                assertWithMessage("CameraX-gl_query thread did not exit within ${TIMEOUT_MS}ms")
                    .that(it.isAlive)
                    .isFalse()
            }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
