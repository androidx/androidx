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

package androidx.camera.integration.view

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Handler
import android.os.HandlerThread
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraEffect
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.effects.OverlayEffect
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.AndroidUtil
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.camera.testing.impl.SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil.setCameraCaptureSessionCallback
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** End-to-end instrumentation tests for [OverlayEffect] binding and frame delivery. */
@LargeTest
@RunWith(Parameterized::class)
class OverlayEffectDeviceTest(
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {
    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(listOf(CameraSelector.LENS_FACING_BACK))

    @get:Rule(order = 1)
    val requireForegroundRule = RequireForegroundRule {
        assumeFalse("Test fails on API 24 emulator (b/539514196)", AndroidUtil.isEmulator(24))
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_BACK))
    }

    @get:Rule(order = 2)
    val useCameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            CameraControllerFragmentTest.testCameraRule,
            CameraUtil.PreTestCameraIdList(cameraConfig),
            /* postTestCameraAvailability= */ null,
        )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var lifecycleOwner: FakeLifecycleOwner
    private lateinit var glThread: HandlerThread
    private lateinit var glHandler: Handler

    @Before
    fun setUp() {
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider =
            ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())[
                    10_000, TimeUnit.MILLISECONDS]
        requireForegroundRule.deferCleanup {
            try {
                if (::cameraProvider.isInitialized) {
                    cameraProvider.shutdownAsync()[10_000, TimeUnit.MILLISECONDS]
                }
            } finally {
                if (::glThread.isInitialized) {
                    glThread.quitSafely()
                    glThread.join(10_000L)
                }
            }
        }
        assumeTrue(cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
        glThread = HandlerThread("OverlayEffectDeviceTest").apply { start() }
        glHandler = Handler(glThread.looper)
        instrumentation.runOnMainSync {
            lifecycleOwner = FakeLifecycleOwner().apply { startAndResume() }
        }
    }

    @After
    fun tearDown() {
        try {
            if (::cameraProvider.isInitialized) {
                instrumentation.runOnMainSync { cameraProvider.unbindAll() }
            }
        } finally {
            if (::lifecycleOwner.isInitialized) {
                instrumentation.runOnMainSync {
                    lifecycleOwner.pauseAndStop()
                    lifecycleOwner.destroy()
                }
            }
        }
    }

    @Test
    fun bindWithBlockedMainThread_overlayEffectContinuesDrawing() {
        val effectErrors = CopyOnWriteArrayList<Throwable>()
        val overlayEffect =
            OverlayEffect(
                CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE or CameraEffect.IMAGE_CAPTURE,
                /* queueDepth= */ 0,
                glHandler,
            ) { error ->
                effectErrors.add(error)
            }
        try {
            val effectDrawCount = AtomicInteger(0)
            val effectDrawLatchRef = AtomicReference<CountDownLatch?>()
            overlayEffect.setOnDrawListener {
                effectDrawCount.incrementAndGet()
                effectDrawLatchRef.get()?.countDown()
                true
            }

            fun bindEffect(
                blockMainUntilFrames: Int,
                drawLatch: CountDownLatch,
                previewLatch: CountDownLatch?,
                cycleCameraFrames: AtomicInteger,
            ): Boolean {
                var reachedWhileBlocked = false
                val blockingLatch =
                    if (blockMainUntilFrames > 0) CountDownLatch(blockMainUntilFrames) else null
                val cycleCallback =
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            result: TotalCaptureResult,
                        ) {
                            cycleCameraFrames.incrementAndGet()
                            blockingLatch?.countDown()
                        }
                    }
                instrumentation.runOnMainSync {
                    effectDrawLatchRef.set(null)
                    cameraProvider.unbindAll()
                    val preview =
                        Preview.Builder()
                            .apply {
                                setCameraCaptureSessionCallback(implName, this, cycleCallback)
                            }
                            .build()
                            .apply {
                                surfaceProvider = createAutoDrainingSurfaceTextureProvider {
                                    previewLatch?.countDown()
                                }
                            }
                    val imageCapture = ImageCapture.Builder().build()
                    val group =
                        UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addUseCase(imageCapture)
                            .addEffect(overlayEffect)
                            .build()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        group,
                    )
                    // Simulate busy main thread while camera session starts so the first camera
                    // frames arrive on glHandler before SurfaceOutput reaches onOutputSurface().
                    reachedWhileBlocked =
                        blockingLatch?.await(BLOCKING_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                            ?: false
                    effectDrawLatchRef.set(drawLatch)
                }
                return reachedWhileBlocked
            }

            // Initial plain bind establishes camera streaming and overlay draws.
            val initialDrawLatch = CountDownLatch(REQUIRED_FRAMES_PER_CYCLE)
            bindEffect(
                blockMainUntilFrames = 0,
                drawLatch = initialDrawLatch,
                previewLatch = null,
                cycleCameraFrames = AtomicInteger(0),
            )
            assertWithMessage("Initial bind did not produce overlay draws")
                .that(initialDrawLatch.await(DRAW_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                .isTrue()
            effectDrawLatchRef.set(null)

            // Repeatedly rebind while holding the main thread until camera frames start arriving.
            var blockedCyclesWithFrames = 0
            for (cycle in 1..BLOCKING_REBIND_CYCLES) {
                val drawLatch = CountDownLatch(REQUIRED_FRAMES_PER_CYCLE)
                val previewLatch = CountDownLatch(REQUIRED_FRAMES_PER_CYCLE)
                val cycleCameraFrames = AtomicInteger(0)
                val startDraws = effectDrawCount.get()

                if (
                    bindEffect(
                        blockMainUntilFrames = REQUIRED_FRAMES_PER_CYCLE,
                        drawLatch = drawLatch,
                        previewLatch = previewLatch,
                        cycleCameraFrames = cycleCameraFrames,
                    )
                ) {
                    blockedCyclesWithFrames++
                }

                val drew = drawLatch.await(DRAW_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                assertWithMessage(
                        "OverlayEffect stalled after blocking bind cycle $cycle " +
                            "(cameraFrames=${cycleCameraFrames.get()}, " +
                            "effectDraws=${effectDrawCount.get() - startDraws})"
                    )
                    .that(drew)
                    .isTrue()
                assertWithMessage("Preview output stalled after blocking bind cycle $cycle")
                    .that(previewLatch.await(DRAW_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS))
                    .isTrue()
                effectDrawLatchRef.set(null)
            }

            assertWithMessage(
                    "No blocking rebind cycle received camera frames while main thread was held"
                )
                .that(blockedCyclesWithFrames)
                .isGreaterThan(0)
            assertWithMessage("Unexpected OverlayEffect errors").that(effectErrors).isEmpty()
        } finally {
            try {
                instrumentation.runOnMainSync { cameraProvider.unbindAll() }
            } finally {
                overlayEffect.close()
            }
        }
    }

    companion object {
        private const val BLOCKING_REBIND_CYCLES = 8
        private const val REQUIRED_FRAMES_PER_CYCLE = 3
        private const val BLOCKING_WAIT_TIMEOUT_MS = 2_000L
        private const val DRAW_WAIT_TIMEOUT_MS = 5_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))
    }
}
