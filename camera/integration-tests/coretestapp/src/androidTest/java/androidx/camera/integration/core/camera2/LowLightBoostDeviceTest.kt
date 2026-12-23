/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.camera.integration.core.camera2

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON
import android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE
import android.hardware.camera2.CaptureRequest.FLASH_MODE_OFF
import android.hardware.camera2.CaptureRequest.FLASH_MODE_TORCH
import android.hardware.camera2.TotalCaptureResult
import android.util.Range
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.interop.camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.FlashState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.LowLightBoostState
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.integration.core.AeFlashConsistencyMonitor
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.LabTestRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.testing.impl.util.Camera2InteropUtil
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.lifecycle.Observer
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Test if low-light boost functionality can run well in real devices. */
@LargeTest
@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = 35)
class LowLightBoostDeviceTest(
    private val testName: String,
    private val cameraSelector: CameraSelector,
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {
    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    @get:Rule val labTestRule = LabTestRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var camera: Camera
    private val lifecycleOwner = FakeLifecycleOwner().also { it.startAndResume() }

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider = ProcessCameraProvider.awaitInstance(context)
        assumeTrue(cameraProvider.hasCamera(cameraSelector))
        withContext(Dispatchers.Main) {
            camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector)
        }
        assumeTrue(camera.cameraInfo.isLowLightBoostSupported)
    }

    @After
    fun tearDown() {
        if (::cameraProvider.isInitialized) {
            cameraProvider.shutdownAsync()[10000, TimeUnit.MILLISECONDS]
        }
    }

    @Test
    fun canReceiveCorrectLowLightBoostStates() {
        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]

        // Verifies that all received states are either INACTIVE or ACTIVE
        verifyLowLightBoostOnStatesReceived()

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(false)[1, TimeUnit.SECONDS]

        // Verifies that low-light boost state is OFF
        verifyLowLightBoostOffStateReceived()
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOnLowLightBoost_willTurnsOffTorch() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables torch
        camera.cameraControl.enableTorch(true)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)

        // Checks that torch will be turned off after turning low-light boost on
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.OFF)
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOnTorch_willTurnsOffLowLightBoost() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        // Checks that torch will be turned on and turns low-light boost off
        camera.cameraControl.enableTorch(true)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)
        verifyLowLightBoostOffStateReceived()

        // Checks that turning off torch does not restore low-light boost
        camera.cameraControl.enableTorch(false)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.OFF)
        assertThat(camera.cameraInfo.lowLightBoostState.value).isEqualTo(LowLightBoostState.OFF)
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOffTorch_whenLowLightBoostIsOn_wontChangeLowLightBoost() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        // Checks that turning off torch succeeds and does not disturb low-light boost
        camera.cameraControl.enableTorch(false)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.OFF)
        verifyLowLightBoostOnStatesReceived()
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOffLowLightBoost_whenTorchIsOn_wontChangeTorch() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables torch
        camera.cameraControl.enableTorch(true)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)

        // Checks that turning off low-light boost succeeds and does not disturb torch
        camera.cameraControl.enableLowLightBoostAsync(false)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)
        assertThat(camera.cameraInfo.lowLightBoostState.value).isEqualTo(LowLightBoostState.OFF)
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOnLowLightBoost_afterTorchTurnedOn_turnsOnLowLightBoostAndTurnsOffTorch() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // 1. Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        // 2. Turns on torch (turns off low-light boost)
        camera.cameraControl.enableTorch(true)[1, TimeUnit.SECONDS]
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)
        verifyLowLightBoostOffStateReceived()

        // 3. Turns on low-light boost again (turns off torch)
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()
        assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.OFF)
    }

    @Test
    fun turnsOnLowLightBoostThrowsException_whenFpsExceeds30() {
        // Finds a 30+ supported frame rate range
        var fpsRange30Plus: Range<Int>? = null
        camera.cameraInfo.supportedFrameRateRanges.forEach {
            if (it.upper > 30) {
                fpsRange30Plus = it
                return@forEach
            }
        }
        assumeTrue(fpsRange30Plus != null)

        val map =
            CameraUtil.getCameraCharacteristics(cameraSelector.lensFacing!!)!![
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!

        // Binds a Preview with a CameraFilter to select a resolution supporting 30+ FPS
        val preview =
            Preview.Builder()
                .setTargetFrameRate(fpsRange30Plus!!)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionFilter { outputSizes, _ ->
                            outputSizes.forEach {
                                val minFrameDuration =
                                    map.getOutputMinFrameDuration(SurfaceTexture::class.java, it)
                                if (floor(1_000_000_000.0 / minFrameDuration + 0.05).toInt() > 30) {
                                    return@setResolutionFilter listOf(it)
                                }
                            }
                            return@setResolutionFilter outputSizes
                        }
                        .build()
                )
                .build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            // Ensures that the expected frame rate range in stream spec is larger than 30
            assumeTrue(preview.attachedStreamSpec!!.expectedFrameRateRange.upper > 30)
        }

        // Checks that ExecutionException will be thrown after turning low-light boost on
        assertThrows<ExecutionException> {
            camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        }
    }

    @Test
    fun canTurnsOnLowLightBoost_when10BitDynamicRangeIsOn() {
        // Finds 10-bit supported dynamic ranges
        val candidate10BitDynamicRanges =
            setOf(
                DynamicRange.HLG_10_BIT,
                DynamicRange.HDR10_10_BIT,
                DynamicRange.DOLBY_VISION_10_BIT,
            )
        val supported10BitDynamicRange =
            camera.cameraInfo.querySupportedDynamicRanges(candidate10BitDynamicRanges).firstOrNull()
        assumeTrue(supported10BitDynamicRange != null)

        // Binds a Preview
        val preview = Preview.Builder().setDynamicRange(supported10BitDynamicRange!!).build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
            // Ensures that the dynamic range in stream spec is 10-bit
            assumeTrue(preview.attachedStreamSpec!!.dynamicRange == supported10BitDynamicRange)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOnLowLightBoost_flashCanStillFireWhenCapturingImage() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        // Binds Preview and ImageCapture
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().setFlashMode(ImageCapture.FLASH_MODE_ON).build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
        }

        // Checks that low-light boost is on
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        val observedOffState = AtomicBoolean(false)
        val observer =
            Observer<Int> { state ->
                if (state == LowLightBoostState.OFF) {
                    observedOffState.set(true)
                }
            }
        instrumentation.runOnMainSync {
            camera.cameraInfo.lowLightBoostState.observeForever(observer)
        }

        val capturedCountDownLatch = CountDownLatch(1)
        var error: Exception? = null
        var flashState: Int = FlashState.UNKNOWN

        try {
            imageCapture.takePicture(
                Dispatchers.Main.asExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        flashState = image.imageInfo.flashState
                        image.close()
                        capturedCountDownLatch.countDown()
                    }

                    override fun onError(exception: ImageCaptureException) {
                        error = exception
                        capturedCountDownLatch.countDown()
                    }
                },
            )

            // Checks the image is captured successfully with flash state FIRED
            assertThat(capturedCountDownLatch.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(error).isNull()
            assertThat(flashState).isEqualTo(FlashState.FIRED)

            // Checks that lowLightBoostState never flickered to OFF during the flash override
            assertThat(observedOffState.get()).isFalse()

            // Verifies that low-light boost remains on / restored after capture
            verifyLowLightBoostOnStatesReceived()
        } finally {
            instrumentation.runOnMainSync {
                camera.cameraInfo.lowLightBoostState.removeObserver(observer)
            }
        }
    }

    @Test
    @LabTestRule.LabTestRearCamera
    fun turnsOnLowLightBoost_torchAsFlashCanStillFireWhenCapturingImage() {
        assumeTrue(
            cameraSelector.lensFacing == CameraSelector.LENS_FACING_BACK &&
                camera.cameraInfo.hasFlashUnit()
        )

        val stillCaptureLatch = CountDownLatch(1)
        val capturedRequest = AtomicReference<CaptureRequest>()
        val preview = Preview.Builder().build()
        val imageCapture =
            ImageCapture.Builder()
                .setFlashMode(ImageCapture.FLASH_MODE_ON)
                .setFlashType(ImageCapture.FLASH_TYPE_USE_TORCH_AS_FLASH)
                .camera2Interop {
                    setStillCaptureCallback(
                        CameraXExecutors.directExecutor(),
                        object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureCompleted(
                                session: CameraCaptureSession,
                                request: CaptureRequest,
                                result: TotalCaptureResult,
                            ) {
                                capturedRequest.compareAndSet(null, request)
                                stillCaptureLatch.countDown()
                            }
                        },
                    )
                }
                .build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
        }

        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        val observedOffState = AtomicBoolean(false)
        val observer =
            Observer<Int> { state ->
                if (state == LowLightBoostState.OFF) {
                    observedOffState.set(true)
                }
            }
        instrumentation.runOnMainSync {
            camera.cameraInfo.lowLightBoostState.observeForever(observer)
        }

        val capturedCountDownLatch = CountDownLatch(1)
        var error: Exception? = null
        var flashState: Int = FlashState.UNKNOWN

        try {
            imageCapture.takePicture(
                Dispatchers.Main.asExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        image.use { flashState = it.imageInfo.flashState }
                        capturedCountDownLatch.countDown()
                    }

                    override fun onError(exception: ImageCaptureException) {
                        error = exception
                        capturedCountDownLatch.countDown()
                    }
                },
            )

            assertThat(capturedCountDownLatch.await(10, TimeUnit.SECONDS)).isTrue()
            assertThat(error).isNull()
            assertThat(flashState).isEqualTo(FlashState.FIRED)
            assertThat(stillCaptureLatch.await(10, TimeUnit.SECONDS)).isTrue()
            val stillRequest = requireNotNull(capturedRequest.get())
            assertThat(stillRequest[CONTROL_AE_MODE]).isEqualTo(CONTROL_AE_MODE_ON)
            assertThat(stillRequest[FLASH_MODE]).isEqualTo(FLASH_MODE_TORCH)
            assertThat(observedOffState.get()).isFalse()
            verifyLowLightBoostOnStatesReceived()
        } finally {
            instrumentation.runOnMainSync {
                camera.cameraInfo.lowLightBoostState.removeObserver(observer)
            }
        }
    }

    @Test
    fun keepLowLightBoostOn_afterBindUnbindAdditionalUseCase() {
        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        // Binds a ImageCapture
        val imageCapture = ImageCapture.Builder().build()
        instrumentation.runOnMainSync {
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, imageCapture)
        }
        verifyLowLightBoostOnStatesReceived()

        // Unbinds the ImageCapture
        instrumentation.runOnMainSync { cameraProvider.unbind(imageCapture) }
        verifyLowLightBoostOnStatesReceived()
    }

    @Test
    fun turnOffLowLightBoost_afterUnbindAll() {
        // Binds a Preview
        val preview = Preview.Builder().build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview)
        }

        // Enables low-light boost
        camera.cameraControl.enableLowLightBoostAsync(true)[1, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        instrumentation.runOnMainSync { cameraProvider.unbindAll() }

        // Verifies that low-light boost state is OFF
        verifyLowLightBoostOffStateReceived()
    }

    @Test
    fun switchBetweenLowLightBoostAndTorch_underFlashOn_neverSubmitsConflictingAeFlash() {
        assumeTrue(camera.cameraInfo.hasFlashUnit())

        val monitor = AeFlashConsistencyMonitor(timeoutMillis = 10_000L)
        val preview = Preview.Builder().build()
        val imageCapture =
            ImageCapture.Builder()
                .also { builder ->
                    Camera2InteropUtil.setCameraCaptureSessionCallback(
                        implName,
                        builder,
                        monitor.repeatingCallback,
                    )
                }
                .setFlashMode(ImageCapture.FLASH_MODE_ON)
                .build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
        }

        repeat(3) {
            camera.cameraControl.enableLowLightBoostAsync(true)[5, TimeUnit.SECONDS]
            verifyLowLightBoostOnStatesReceived()

            camera.cameraControl.enableTorch(true)[5, TimeUnit.SECONDS]
            assertThat(camera.cameraInfo.torchState.value).isEqualTo(TorchState.ON)
            verifyLowLightBoostOffStateReceived()
        }
        camera.cameraControl.enableTorch(false)[5, TimeUnit.SECONDS]
        monitor.awaitRepeatingMatchBlocking("torch OFF restoration", timeoutMs = 5_000L) { _, flash
            ->
            flash == FLASH_MODE_OFF
        }

        monitor.assertNoConflicts("LLB <-> Torch switch")
    }

    @Test
    fun lowLightBoostWithTorchAsFlashCapture_templateRecord_neverSubmitsConflictingAeFlash() {
        assumeTrue(camera.cameraInfo.hasFlashUnit())

        val monitor = AeFlashConsistencyMonitor(timeoutMillis = 10_000L)
        val preview = Preview.Builder().build()
        val imageCapture =
            ImageCapture.Builder()
                .also { builder ->
                    Camera2InteropUtil.setCameraCaptureSessionCallback(
                        implName,
                        builder,
                        monitor.repeatingCallback,
                    )
                }
                .setFlashMode(ImageCapture.FLASH_MODE_ON)
                .camera2Interop {
                    setStillCaptureCallback(
                        CameraXExecutors.directExecutor(),
                        monitor.createStillCallback(),
                    )
                }
                .build()
        val videoCapture = VideoCapture.Builder(Recorder.Builder().build()).build()
        instrumentation.runOnMainSync {
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageCapture,
                videoCapture,
            )
        }

        camera.cameraControl.enableLowLightBoostAsync(true)[5, TimeUnit.SECONDS]
        verifyLowLightBoostOnStatesReceived()

        repeat(2) { iteration ->
            val capturedLatch = CountDownLatch(1)
            var error: Exception? = null
            imageCapture.takePicture(
                Dispatchers.Main.asExecutor(),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        image.close()
                        capturedLatch.countDown()
                    }

                    override fun onError(exception: ImageCaptureException) {
                        error = exception
                        capturedLatch.countDown()
                    }
                },
            )
            assertThat(capturedLatch.await(15, TimeUnit.SECONDS)).isTrue()
            assertThat(error).isNull()
            // Wait for post-capture teardown to restore LLB + FLASH_MODE_OFF so every teardown
            // frame is inspected for conflicts.
            monitor.awaitRepeatingMatchBlocking("post-capture LLB restore #$iteration") { ae, flash
                ->
                ae == CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY &&
                    flash == FLASH_MODE_OFF
            }
            verifyLowLightBoostOnStatesReceived()
        }

        monitor.assertNoConflicts("LLB + TEMPLATE_RECORD capture")
    }

    private fun verifyLowLightBoostOnStatesReceived() =
        verifyLowLightBoostStateReceived(
            intArrayOf(LowLightBoostState.INACTIVE, LowLightBoostState.ACTIVE)
        )

    private fun verifyLowLightBoostOffStateReceived() =
        verifyLowLightBoostStateReceived(intArrayOf(LowLightBoostState.OFF))

    private fun verifyLowLightBoostStateReceived(acceptedStates: IntArray) {
        val stateReceivedCountDownLatch = CountDownLatch(1)

        instrumentation.runOnMainSync {
            camera.cameraInfo.lowLightBoostState.observe(lifecycleOwner) { state ->
                if (stateReceivedCountDownLatch.count > 0 && acceptedStates.contains(state)) {
                    stateReceivedCountDownLatch.countDown()
                }
            }
        }

        // Verifies that the expected states can be received
        assertThat(stateReceivedCountDownLatch.await(1, TimeUnit.SECONDS)).isTrue()
    }

    private fun waitForCameraClosed() {
        val cameraClosedCountDownLatch = CountDownLatch(1)
        instrumentation.runOnMainSync {
            camera.cameraInfo.cameraState.observeForever { state ->
                if (state.type == CameraState.Type.CLOSED) {
                    cameraClosedCountDownLatch.countDown()
                }
            }
        }

        // Waits for the CameraState to be CLOSED
        cameraClosedCountDownLatch.await(1, TimeUnit.SECONDS)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() =
            mutableListOf<Array<Any?>>().apply {
                CameraUtil.getAvailableCameraSelectors().forEach { selector ->
                    val lens = selector.lensFacing
                    add(
                        arrayOf(
                            "config=${Camera2Config::class.simpleName} lensFacing={$lens}",
                            selector,
                            Camera2Config::class.simpleName,
                            Camera2Config.defaultConfig(),
                        )
                    )
                }
            }
    }
}
