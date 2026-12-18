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
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.util.Size
import androidx.camera.core.processing.util.GlSurfaceLimits.MAX_SURFACE_DIMENSION_UNKNOWN
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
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

/** Unit tests for [GlSurfaceLimits]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.ALL_SDKS])
class GlSurfaceLimitsTest {

    @Before
    fun setUp() {
        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
        GlSurfaceLimits.resetDefaultDisplayPinForTesting()
        ShadowEgl14.reset()
        ShadowGles20.reset()
    }

    @After
    fun tearDown() {
        // Release any blocked shadow latch and clear any leftover interrupt flag before cleanup.
        ShadowEgl14.unblockInitialize()
        Thread.interrupted()
        try {
            awaitQueryThreadsExited()
        } finally {
            GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
            GlSurfaceLimits.resetDefaultDisplayPinForTesting()
            ShadowEgl14.reset()
            ShadowGles20.reset()
        }
    }

    @Test
    fun getMaxSurfaceDimension_inRobolectricWithoutEgl_returnsUnknownWithoutThrowing() {
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
    }

    @Test
    fun isSizeSupported_checksWidthAndHeightSymmetrically() {
        assertThat(GlSurfaceLimits.isSizeSupported(Size(4096, 4096), 4096)).isTrue()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(4096, 3072), 4096)).isTrue()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(3072, 4096), 4096)).isTrue()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(4160, 3120), 4096)).isFalse()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(3120, 4160), 4096)).isFalse()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(4160, 4160), 4096)).isFalse()
    }

    @Test
    fun isSizeSupported_whenLimitUnknownOrNegative_alwaysReturnsTrue() {
        assertThat(GlSurfaceLimits.isSizeSupported(Size(8192, 6144), MAX_SURFACE_DIMENSION_UNKNOWN))
            .isTrue()
        assertThat(GlSurfaceLimits.isSizeSupported(Size(8192, 6144), -1)).isTrue()
    }

    @Test
    fun setAndResetMaxSurfaceDimensionForTesting_updatesCache() {
        GlSurfaceLimits.setMaxSurfaceDimensionForTesting(4096)
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)

        GlSurfaceLimits.setMaxSurfaceDimensionForTesting(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)

        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimensionForSizes_smallCandidates_skipsEglProbeWhenUnqueried() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimensionForSizes(emptyList()))
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(
                GlSurfaceLimits.getMaxSurfaceDimensionForSizes(
                    listOf(Size(2048, 1536), Size(1920, 1080), Size(1280, 720))
                )
            )
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(ShadowEgl14.calls).isEmpty()

        // Any candidate whose width or height exceeds 2048px triggers the real EGL probe.
        assertThat(
                GlSurfaceLimits.getMaxSurfaceDimensionForSizes(
                    listOf(Size(1536, 2049), Size(1920, 1080))
                )
            )
            .isEqualTo(4096)
        assertThat(ShadowEgl14.calls).isNotEmpty()
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimensionForSizes_returnsCachedLimitEvenForSmallCandidates() {
        GlSurfaceLimits.setMaxSurfaceDimensionForTesting(64)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimensionForSizes(listOf(Size(1920, 1080))))
            .isEqualTo(64)
        assertThat(ShadowEgl14.calls).isEmpty()
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_withCurrentContext_returnsMinimumPositiveLimitWithoutSpawningThread() {
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.currentContextClientVersion = 2
        ShadowGles20.maxTextureSize = 8192
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(16384, 8192)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowEgl14.calls).isEmpty()
        assertThat(ShadowGles20.queryThreadNames).containsExactly(Thread.currentThread().name)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_withEs1CurrentContext_fallsBackToIsolatedEs2Query() {
        configureValidIsolatedEgl()
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.currentContextClientVersion = 1
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowGles20.queryThreadNames).containsExactly("CameraX-gl_query")
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenEglQueryContextFails_drainsEglErrorAndFallsBackToIsolatedQuery() {
        configureValidIsolatedEgl()
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.queryContextSucceeds = false
        ShadowEgl14.eglError = EGL14.EGL_BAD_CONTEXT
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowEgl14.eglGetErrorThreads).containsExactly(Thread.currentThread().name)
        assertThat(ShadowEgl14.eglError).isEqualTo(EGL14.EGL_SUCCESS)
        assertThat(ShadowGles20.queryThreadNames).containsExactly("CameraX-gl_query")
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenCurrentContextReturnsZero_fallsBackToIsolatedQuery() {
        configureValidIsolatedEgl()
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.currentContextClientVersion = 2
        // Return 0 on the caller's thread, 4096 on the isolated query thread.
        ShadowGles20.returnZeroOnThreadName = Thread.currentThread().name
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowGles20.queryThreadNames)
            .containsExactly(Thread.currentThread().name, "CameraX-gl_query")
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_usesSmallestOfViewportWidthAndHeight() {
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowGles20.maxTextureSize = 8192
        ShadowGles20.maxRenderbufferSize = 8192
        ShadowGles20.maxViewportDims = intArrayOf(8192, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenAllGlLimitsNonPositive_returnsUnknown() {
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowGles20.maxTextureSize = 0
        ShadowGles20.maxRenderbufferSize = -1
        ShadowGles20.maxViewportDims = intArrayOf(0, 0)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_withoutCurrentContext_pinsDisplayAndTerminatesBeforeReleaseThread() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowGles20.queryThreadNames).containsExactly("CameraX-gl_query")
        assertThat(ShadowEgl14.getDisplayThreads).containsExactly("CameraX-gl_query")
        assertThat(ShadowEgl14.calls)
            .containsExactly(
                "eglInitialize", // process-lifetime display pin
                "eglInitialize", // balanced per-query init
                "eglChooseConfig",
                "eglCreateContext",
                "eglCreatePbufferSurface",
                "eglMakeCurrent(bound)",
                "eglMakeCurrent(unbind)",
                "eglDestroySurface",
                "eglDestroyContext",
                "eglTerminate",
                "eglReleaseThread",
            )
            .inOrder()
        // Net display refcount stays >= 1 so libEGL never drops refs 1 -> 0.
        assertThat(ShadowEgl14.displayRefs.get()).isEqualTo(1)

        // Second call hits the volatile cache without re-querying EGL.
        ShadowEgl14.calls.clear()
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowEgl14.calls).isEmpty()

        // Subsequent isolated query after cache reset reuses the pin without re-pinning.
        GlSurfaceLimits.resetMaxSurfaceDimensionCacheForTesting()
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowEgl14.displayRefs.get()).isEqualTo(1)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenEglInitializeFails_doesNotCallEglTerminate() {
        ShadowEgl14.currentContext = EGL14.EGL_NO_CONTEXT
        ShadowEgl14.defaultDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.initializeSucceeds = false

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(ShadowEgl14.calls).containsExactly("eglInitialize")
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenPbufferSurfaceCreationFails_destroysContextWithoutDestroyingSurface() {
        ShadowEgl14.currentContext = EGL14.EGL_NO_CONTEXT
        ShadowEgl14.defaultDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.chooseConfigResult = createHandle(EGLConfig::class.java, 2L)
        ShadowEgl14.createdContext = createHandle(EGLContext::class.java, 3L)
        ShadowEgl14.createdSurface = EGL14.EGL_NO_SURFACE

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(ShadowEgl14.calls)
            .containsExactly(
                "eglInitialize",
                "eglInitialize",
                "eglChooseConfig",
                "eglCreateContext",
                "eglCreatePbufferSurface",
                "eglMakeCurrent(unbind)",
                "eglDestroyContext",
                "eglTerminate",
                "eglReleaseThread",
            )
            .inOrder()
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenCallerPreInterrupted_preservesInterruptAndAllowsRetry() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        Thread.currentThread().interrupt()
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
            .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
        assertThat(Thread.interrupted()).isTrue()

        // Because interruption did not cache UNKNOWN, a subsequent call succeeds.
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenInterruptedMidJoin_singleFlightWorkerStillPopulatesCache() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        val workerEntered = CountDownLatch(1)
        val allowWorkerProceed = CountDownLatch(1)
        ShadowEgl14.onInitializeEntered = workerEntered
        ShadowEgl14.initializeBlockLatch = allowWorkerProceed

        val caller1Result = AtomicInteger(-99)
        val caller1InterruptedAfter = AtomicBoolean(false)
        val caller1 =
            Thread(
                {
                    caller1Result.set(GlSurfaceLimits.getMaxSurfaceDimension())
                    caller1InterruptedAfter.set(Thread.interrupted())
                },
                "caller-1",
            )
        var caller2: Thread? = null
        try {
            caller1.start()

            // Wait until the single-flight worker is inside eglInitialize, then interrupt caller-1.
            assertThat(workerEntered.await(5, TimeUnit.SECONDS)).isTrue()
            caller1.interrupt()
            caller1.join(5_000L)
            assertThat(caller1Result.get()).isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
            assertThat(caller1InterruptedAfter.get()).isTrue()

            // A second concurrent caller joins the same in-flight worker (no duplicate thread).
            val caller2Result = AtomicInteger(-99)
            caller2 =
                Thread({ caller2Result.set(GlSurfaceLimits.getMaxSurfaceDimension()) }, "caller-2")
            caller2.start()

            // Wait until caller-2 is parked waiting on the in-flight query before unblocking the
            // worker so the concurrent join path is deterministically exercised.
            val waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (
                caller2.state != Thread.State.TIMED_WAITING &&
                    caller2.isAlive &&
                    System.nanoTime() < waitDeadline
            ) {
                Thread.yield()
            }
            assertThat(caller2.state).isEqualTo(Thread.State.TIMED_WAITING)

            // Let the single-flight worker finish; both caller-2 and subsequent calls receive 4096.
            allowWorkerProceed.countDown()
            caller2.join(5_000L)
            awaitQueryThreadsExited()

            assertThat(caller2Result.get()).isEqualTo(4096)
            assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
            assertThat(ShadowEgl14.initializeThreads).hasSize(1)
        } finally {
            allowWorkerProceed.countDown()
            caller1.join(5_000L)
            caller2?.join(5_000L)
        }
    }

    @Test
    @Config(sdk = [Config.TARGET_SDK], shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun getMaxSurfaceDimension_whenQueryTimesOut_returnsUnknownFastOnRetryAndPublishesLater() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        val allowWorkerProceed = CountDownLatch(1)
        ShadowEgl14.initializeBlockLatch = allowWorkerProceed

        try {
            // Bounded wait times out rather than blocking indefinitely.
            assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
                .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)

            // Subsequent calls while the same worker is still hung return immediately against the
            // expired shared deadline instead of stacking another 2s wait or spawning a new worker.
            val secondCallStartNs = System.nanoTime()
            assertThat(GlSurfaceLimits.getMaxSurfaceDimension())
                .isEqualTo(MAX_SURFACE_DIMENSION_UNKNOWN)
            val secondCallMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - secondCallStartNs)
            assertThat(secondCallMs).isLessThan(500L)
            assertThat(ShadowEgl14.initializeThreads).hasSize(1)
        } finally {
            allowWorkerProceed.countDown()
        }

        awaitQueryThreadsExited()
        // Worker still published its positive result into the cache after caller timed out.
        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun cacheMaxSurfaceDimensionFromCurrentContext_wakesInFlightWaiterAndPreservesCachedLimit() {
        configureValidIsolatedEgl()
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        val workerEntered = CountDownLatch(1)
        val allowWorkerProceed = CountDownLatch(1)
        ShadowEgl14.onInitializeEntered = workerEntered
        ShadowEgl14.initializeBlockLatch = allowWorkerProceed

        val waiterResult = AtomicInteger(-99)
        val waiter =
            Thread({ waiterResult.set(GlSurfaceLimits.getMaxSurfaceDimension()) }, "waiter")
        try {
            waiter.start()
            assertThat(workerEntered.await(5, TimeUnit.SECONDS)).isTrue()

            // Warm cache from a current context (simulating OpenGlRenderer.init()) while the
            // isolated worker is still blocked; waiter should wake immediately with 8192.
            ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
            ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
            ShadowGles20.maxTextureSize = 8192
            ShadowGles20.maxRenderbufferSize = 8192
            ShadowGles20.maxViewportDims = intArrayOf(8192, 8192)
            GlSurfaceLimits.cacheMaxSurfaceDimensionFromCurrentContext()

            waiter.join(1_000L)
            assertThat(waiter.isAlive).isFalse()
            assertThat(waiterResult.get()).isEqualTo(8192)

            // Even if the blocked isolated worker finishes later with a different limit, it must
            // not overwrite the already-cached positive value.
            ShadowGles20.maxTextureSize = 4096
            ShadowGles20.maxRenderbufferSize = 4096
            ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)
            allowWorkerProceed.countDown()
            awaitQueryThreadsExited()
            assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(8192)
        } finally {
            allowWorkerProceed.countDown()
            waiter.join(5_000L)
        }
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun cacheMaxSurfaceDimensionFromCurrentContext_warmsCacheAndUpgradesUnknown() {
        ShadowEgl14.currentContext = createHandle(EGLContext::class.java, 10L)
        ShadowEgl14.currentDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 8192
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        // Start from cached UNKNOWN (0) and verify current-context warm-up upgrades it to 4096.
        GlSurfaceLimits.setMaxSurfaceDimensionForTesting(MAX_SURFACE_DIMENSION_UNKNOWN)
        GlSurfaceLimits.cacheMaxSurfaceDimensionFromCurrentContext()

        assertThat(GlSurfaceLimits.getMaxSurfaceDimension()).isEqualTo(4096)
        assertThat(ShadowEgl14.calls).isEmpty()
    }

    @Test
    @Config(shadows = [ShadowEgl14::class, ShadowGles20::class])
    fun cacheMaxSurfaceDimensionFromCurrentContext_withoutCurrentContext_isNoOp() {
        ShadowEgl14.currentContext = EGL14.EGL_NO_CONTEXT
        ShadowGles20.maxTextureSize = 4096
        ShadowGles20.maxRenderbufferSize = 4096
        ShadowGles20.maxViewportDims = intArrayOf(4096, 4096)

        GlSurfaceLimits.cacheMaxSurfaceDimensionFromCurrentContext()

        assertThat(ShadowGles20.queryThreadNames).isEmpty()
        assertThat(ShadowEgl14.calls).isEmpty()
    }

    private fun configureValidIsolatedEgl() {
        ShadowEgl14.currentContext = EGL14.EGL_NO_CONTEXT
        ShadowEgl14.defaultDisplay = createHandle(EGLDisplay::class.java, 1L)
        ShadowEgl14.chooseConfigResult = createHandle(EGLConfig::class.java, 2L)
        ShadowEgl14.createdContext = createHandle(EGLContext::class.java, 3L)
        ShadowEgl14.createdSurface = createHandle(EGLSurface::class.java, 4L)
    }

    private fun awaitQueryThreadsExited() {
        val queryThreads = Thread.getAllStackTraces().keys.filter { it.name == "CameraX-gl_query" }
        queryThreads.forEach {
            it.join(5_000L)
            assertWithMessage("CameraX-gl_query thread did not exit within 5000ms")
                .that(it.isAlive)
                .isFalse()
        }
    }

    private fun <T> createHandle(clazz: Class<T>, handle: Long): T {
        return ReflectionHelpers.callConstructor(
            clazz,
            ClassParameter.from(Long::class.javaPrimitiveType, handle),
        )
    }

    @Implements(EGL14::class)
    class ShadowEgl14 {
        companion object {
            @Volatile var currentContext: EGLContext? = EGL14.EGL_NO_CONTEXT
            @Volatile var currentDisplay: EGLDisplay? = EGL14.EGL_NO_DISPLAY
            @Volatile var currentContextClientVersion: Int = 2
            @Volatile var queryContextSucceeds: Boolean = true
            @Volatile var eglError: Int = EGL14.EGL_SUCCESS
            @Volatile var defaultDisplay: EGLDisplay? = EGL14.EGL_NO_DISPLAY
            @Volatile var initializeSucceeds: Boolean = true
            @Volatile var chooseConfigResult: EGLConfig? = null
            @Volatile var createdContext: EGLContext? = EGL14.EGL_NO_CONTEXT
            @Volatile var createdSurface: EGLSurface? = EGL14.EGL_NO_SURFACE
            @Volatile var onInitializeEntered: CountDownLatch? = null
            @Volatile var initializeBlockLatch: CountDownLatch? = null
            val displayRefs = AtomicInteger(0)
            val eglGetErrorThreads: MutableList<String> =
                Collections.synchronizedList(mutableListOf())
            val getDisplayThreads: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
            val initializeThreads: MutableSet<Thread> = Collections.synchronizedSet(mutableSetOf())
            val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

            fun unblockInitialize() {
                initializeBlockLatch?.countDown()
            }

            fun reset() {
                currentContext = EGL14.EGL_NO_CONTEXT
                currentDisplay = EGL14.EGL_NO_DISPLAY
                currentContextClientVersion = 2
                queryContextSucceeds = true
                eglError = EGL14.EGL_SUCCESS
                defaultDisplay = EGL14.EGL_NO_DISPLAY
                initializeSucceeds = true
                chooseConfigResult = null
                createdContext = EGL14.EGL_NO_CONTEXT
                createdSurface = EGL14.EGL_NO_SURFACE
                onInitializeEntered = null
                initializeBlockLatch = null
                displayRefs.set(0)
                eglGetErrorThreads.clear()
                getDisplayThreads.clear()
                initializeThreads.clear()
                calls.clear()
            }

            @JvmStatic @Implementation fun eglGetCurrentContext(): EGLContext? = currentContext

            @JvmStatic @Implementation fun eglGetCurrentDisplay(): EGLDisplay? = currentDisplay

            @JvmStatic
            @Implementation
            fun eglGetError(): Int {
                eglGetErrorThreads.add(Thread.currentThread().name)
                val err = eglError
                eglError = EGL14.EGL_SUCCESS
                return err
            }

            @JvmStatic
            @Implementation
            fun eglQueryContext(
                dpy: EGLDisplay?,
                ctx: EGLContext?,
                attribute: Int,
                value: IntArray?,
                offset: Int,
            ): Boolean {
                if (!queryContextSucceeds) {
                    return false
                }
                if (attribute == EGL14.EGL_CONTEXT_CLIENT_VERSION && value != null) {
                    value[offset] = currentContextClientVersion
                    return true
                }
                return false
            }

            @JvmStatic
            @Implementation
            fun eglGetDisplay(displayId: Int): EGLDisplay? {
                getDisplayThreads.add(Thread.currentThread().name)
                return defaultDisplay
            }

            @JvmStatic
            @Implementation
            fun eglInitialize(
                dpy: EGLDisplay?,
                major: IntArray?,
                majorOffset: Int,
                minor: IntArray?,
                minorOffset: Int,
            ): Boolean {
                initializeThreads.add(Thread.currentThread())
                onInitializeEntered?.countDown()
                initializeBlockLatch?.await(10, TimeUnit.SECONDS)
                calls.add("eglInitialize")
                if (!initializeSucceeds) {
                    return false
                }
                displayRefs.incrementAndGet()
                if (major != null) major[majorOffset] = 1
                if (minor != null) minor[minorOffset] = 4
                return true
            }

            @JvmStatic
            @Implementation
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
                calls.add("eglChooseConfig")
                val cfg = chooseConfigResult ?: return false
                if (configs != null && configs.size > configsOffset) {
                    configs[configsOffset] = cfg
                }
                if (numConfig != null && numConfig.size > numConfigOffset) {
                    numConfig[numConfigOffset] = 1
                }
                return true
            }

            @JvmStatic
            @Implementation
            fun eglCreateContext(
                dpy: EGLDisplay?,
                config: EGLConfig?,
                shareContext: EGLContext?,
                attribList: IntArray?,
                offset: Int,
            ): EGLContext? {
                calls.add("eglCreateContext")
                return createdContext
            }

            @JvmStatic
            @Implementation
            fun eglCreatePbufferSurface(
                dpy: EGLDisplay?,
                config: EGLConfig?,
                attribList: IntArray?,
                offset: Int,
            ): EGLSurface? {
                calls.add("eglCreatePbufferSurface")
                return createdSurface
            }

            @JvmStatic
            @Implementation
            fun eglMakeCurrent(
                dpy: EGLDisplay?,
                draw: EGLSurface?,
                read: EGLSurface?,
                ctx: EGLContext?,
            ): Boolean {
                val label =
                    if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
                        "eglMakeCurrent(unbind)"
                    } else {
                        "eglMakeCurrent(bound)"
                    }
                calls.add(label)
                return true
            }

            @JvmStatic
            @Implementation
            fun eglDestroySurface(dpy: EGLDisplay?, surface: EGLSurface?): Boolean {
                calls.add("eglDestroySurface")
                return true
            }

            @JvmStatic
            @Implementation
            fun eglDestroyContext(dpy: EGLDisplay?, ctx: EGLContext?): Boolean {
                calls.add("eglDestroyContext")
                return true
            }

            @JvmStatic
            @Implementation
            fun eglReleaseThread(): Boolean {
                calls.add("eglReleaseThread")
                return true
            }

            @JvmStatic
            @Implementation
            fun eglTerminate(dpy: EGLDisplay?): Boolean {
                calls.add("eglTerminate")
                displayRefs.decrementAndGet()
                return true
            }
        }
    }

    @Implements(GLES20::class)
    class ShadowGles20 {
        companion object {
            @Volatile var maxTextureSize: Int = 0
            @Volatile var maxRenderbufferSize: Int = 0
            @Volatile var maxViewportDims: IntArray = intArrayOf(0, 0)
            @Volatile var returnZeroOnThreadName: String? = null
            val queryThreadNames: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

            fun reset() {
                maxTextureSize = 0
                maxRenderbufferSize = 0
                maxViewportDims = intArrayOf(0, 0)
                returnZeroOnThreadName = null
                queryThreadNames.clear()
            }

            @JvmStatic
            @Implementation
            fun glGetIntegerv(pname: Int, params: IntArray, offset: Int) {
                val threadName = Thread.currentThread().name
                queryThreadNames.add(threadName)
                if (threadName == returnZeroOnThreadName) {
                    params[offset] = 0
                    if (pname == GLES20.GL_MAX_VIEWPORT_DIMS) {
                        params[offset + 1] = 0
                    }
                    return
                }
                when (pname) {
                    GLES20.GL_MAX_TEXTURE_SIZE -> params[offset] = maxTextureSize
                    GLES20.GL_MAX_RENDERBUFFER_SIZE -> params[offset] = maxRenderbufferSize
                    GLES20.GL_MAX_VIEWPORT_DIMS -> {
                        params[offset] = maxViewportDims[0]
                        params[offset + 1] = maxViewportDims[1]
                    }
                }
            }
        }
    }
}
