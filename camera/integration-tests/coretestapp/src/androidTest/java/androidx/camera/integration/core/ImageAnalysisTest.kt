/*
 * Copyright (C) 2021 The Android Open Source Project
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
package androidx.camera.integration.core

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.DoNotInline
import androidx.annotation.GuardedBy
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ExperimentalUseCaseApi
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.BackpressureStrategy
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.ImageOutputConfig
import androidx.camera.core.impl.ImageOutputConfig.OPTION_RESOLUTION_SELECTOR
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.Threads.runOnMainSync
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.internal.utils.SizeUtil
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionFilter
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.integration.core.util.CameraInfoUtil
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.LabTestRule
import androidx.camera.testing.impl.LabTestUtil
import androidx.camera.testing.impl.NativeHardwareBufferConverter
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeImageReaderProxy
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import androidx.testutils.assertThrows
import com.google.android.gms.tasks.Tasks
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
internal class ImageAnalysisTest(
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {

    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    @get:Rule
    val storageRule: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.WRITE_EXTERNAL_STORAGE)

    @get:Rule val labTest: LabTestRule = LabTestRule()

    @get:Rule val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    companion object {
        private const val TAG = "ImageAnalysisTest"
        private val DEFAULT_RESOLUTION = Size(640, 480)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))
    }

    private val analysisResultLock = Any()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @GuardedBy("analysisResultLock") private val analysisResults = mutableSetOf<ImageProperties>()
    private val analyzer = ImageAnalysis.Analyzer { image ->
        synchronized(analysisResultLock) { analysisResults.add(ImageProperties(image)) }
        analysisResultsSemaphore.release()
        image.close()
    }
    private lateinit var analysisResultsSemaphore: Semaphore
    private lateinit var handlerThread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var fakeLifecycleOwner: FakeLifecycleOwner
    private lateinit var cameraSelector: CameraSelector
    private val executorsToShutdown = mutableListOf<ExecutorService>()

    @Before
    fun setUp(): Unit = runBlocking {
        cameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()
        ProcessCameraProvider.configureInstance(cameraConfig)

        cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
        handlerThread = HandlerThread("AnalysisThread")
        handlerThread.start()
        handler = Handler(handlerThread.looper)
        analysisResultsSemaphore = Semaphore(0)

        withContext(Dispatchers.Main) {
            fakeLifecycleOwner = FakeLifecycleOwner()
            fakeLifecycleOwner.startAndResume()
        }
    }

    @After
    fun tearDown(): Unit = runBlocking {
        if (::cameraProvider.isInitialized) {
            val shutdownFuture = withContext(Dispatchers.Main) { cameraProvider.shutdownAsync() }
            shutdownFuture[10, TimeUnit.SECONDS]
            runOnMainSync {}
        }

        if (::handler.isInitialized) {
            handlerThread.quitSafely()
        }

        executorsToShutdown.asReversed().forEach { executor ->
            executor.shutdown()
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow()
                executor.awaitTermination(5, TimeUnit.SECONDS)
            }
        }
        executorsToShutdown.clear()
    }

    @Test
    fun canSetOutputImageFormatToPrivate() {
        assumeTrue(isHardwareBufferSupportedOnDevice())

        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()
        assertThat(imageAnalysis.outputImageFormat)
            .isEqualTo(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
    }

    @Test
    fun throwException_whenBindWithPrivateFormatOnUnsupportedDevice() {
        assumeTrue(!isHardwareBufferSupportedOnDevice())

        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()

        runOnMainSync {
            assertThrows<IllegalArgumentException> {
                cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
            }
        }
    }

    @Test
    fun exceedMaxImagesWithoutClosing_doNotCrash() = runBlocking {
        // Arrange.
        val queueDepth = 3
        val semaphore = Semaphore(0)
        val useCase =
            ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_BLOCK_PRODUCER)
                .setImageQueueDepth(queueDepth)
                .build()
        val imageProxyList = mutableListOf<ImageProxy>()
        useCase.setAnalyzer(
            CameraXExecutors.newHandlerExecutor(handler),
            { image ->
                imageProxyList.add(image)
                semaphore.release()
            },
        )

        // Act.
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }

        // Assert: waiting for images does not crash.
        assertThat(semaphore.tryAcquire(queueDepth + 1, 1, TimeUnit.SECONDS)).isFalse()

        // Clean it up.
        useCase.clearAnalyzer()
        for (image in imageProxyList) {
            image.close()
        }
    }

    @Test
    fun analyzesImages_withKEEP_ONLY_LATEST_whenCameraIsOpen() {
        analyzerAnalyzesImagesWithStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
    }

    @Test
    fun analyzesImages_withBLOCK_PRODUCER_whenCameraIsOpen() {
        analyzerAnalyzesImagesWithStrategy(ImageAnalysis.STRATEGY_BLOCK_PRODUCER)
    }

    private fun analyzerAnalyzesImagesWithStrategy(@BackpressureStrategy strategy: Int) =
        runBlocking {
            val useCase = ImageAnalysis.Builder().setBackpressureStrategy(strategy).build()
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
            }
            useCase.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
            analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)
            synchronized(analysisResultLock) { assertThat(analysisResults).isNotEmpty() }
        }

    @LabTestRule.LabTestOnly
    // TODO(b/221321202): flaky on AndroidX test, @LabTestOnly should be removed after resolved.
    @Test
    fun analyzerDoesNotAnalyzeImages_whenCameraIsNotOpen() = runBlocking {
        val useCase = ImageAnalysis.Builder().build()
        // Bind but do not start lifecycle
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
            cameraProvider.unbindAll()
        }
        useCase.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        // Keep the lifecycle in an inactive state.
        // Wait a little while for frames to be analyzed.
        analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)

        // No frames should have been analyzed.
        synchronized(analysisResultLock) { assertThat(analysisResults).isEmpty() }
    }

    @Test
    fun canObtainDefaultBackpressureStrategy() {
        val imageAnalysis = ImageAnalysis.Builder().build()
        assertThat(imageAnalysis.backpressureStrategy)
            .isEqualTo(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
    }

    @Test
    @ExperimentalUseCaseApi
    fun canObtainBackgroundExecutor() {
        val ioExecutor = CameraXExecutors.ioExecutor()
        val imageAnalysis = ImageAnalysis.Builder().setBackgroundExecutor(ioExecutor).build()
        val imageAnalysis2 = ImageAnalysis.Builder().build()

        // check return when provided an Executor
        assertThat(imageAnalysis.backgroundExecutor).isSameInstanceAs(ioExecutor)

        // check default return
        assertThat(imageAnalysis2.backgroundExecutor).isNull()
    }

    @Test
    fun canObtainDefaultImageQueueDepth() {
        val imageAnalysis = ImageAnalysis.Builder().build()

        // Should not be less than 1
        assertThat(imageAnalysis.imageQueueDepth).isAtLeast(1)
    }

    @Test
    fun defaultAspectRatioWillBeSet_whenTargetResolutionIsNotSet() = runBlocking {
        val useCase = ImageAnalysis.Builder().build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        val config = useCase.currentConfig as ImageOutputConfig
        assertThat(config.targetAspectRatio).isEqualTo(AspectRatio.RATIO_4_3)
    }

    @Suppress("DEPRECATION") // test for legacy resolution API
    @Test
    fun defaultAspectRatioWillBeSet_whenRatioDefaultIsSet() = runBlocking {
        val useCase =
            ImageAnalysis.Builder().setTargetAspectRatio(AspectRatio.RATIO_DEFAULT).build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        val config = useCase.currentConfig as ImageOutputConfig
        assertThat(config.targetAspectRatio).isEqualTo(AspectRatio.RATIO_4_3)
    }

    @Suppress("DEPRECATION") // legacy resolution API
    @Test
    fun defaultAspectRatioWontBeSet_whenTargetResolutionIsSet() = runBlocking {
        val useCase = ImageAnalysis.Builder().setTargetResolution(DEFAULT_RESOLUTION).build()
        assertThat(
                useCase.currentConfig.containsOption(ImageOutputConfig.OPTION_TARGET_ASPECT_RATIO)
            )
            .isFalse()

        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        assertThat(
                useCase.currentConfig.containsOption(ImageOutputConfig.OPTION_TARGET_ASPECT_RATIO)
            )
            .isFalse()
    }

    @Test
    fun viewPort_OverwriteCropRect(): Unit = runBlocking {
        // Arrange.
        val rotation =
            if (CameraUtil.getSensorOrientation(cameraSelector.lensFacing!!)!! % 180 != 0)
                Surface.ROTATION_90
            else Surface.ROTATION_0
        val imageProxyDeferred = CompletableDeferred<ImageProxy>()
        val imageAnalysis =
            ImageAnalysis.Builder().setTargetRotation(rotation).build().apply {
                setAnalyzer(CameraXExecutors.newHandlerExecutor(handler)) { image ->
                    imageProxyDeferred.complete(image)
                    image.close()
                }
            }
        val viewPort = ViewPort.Builder(Rational(2, 1), imageAnalysis.targetRotation).build()

        // Act.
        withContext(Dispatchers.Main) {
            val useCaseGroup =
                UseCaseGroup.Builder().setViewPort(viewPort).addUseCase(imageAnalysis).build()
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCaseGroup)
        }
        val imageProxy = withTimeoutOrNull(5000) { imageProxyDeferred.await() }

        // Assert.
        val aspectRatioThreshold = 0.01
        assertThat(Rational(imageProxy!!.cropRect.width(), imageProxy.cropRect.height()).toDouble())
            .isWithin(aspectRatioThreshold)
            .of(viewPort.aspectRatio.toDouble())
    }

    @Test
    fun targetRotationCanBeUpdatedAfterUseCaseIsCreated() {
        val imageAnalysis = ImageAnalysis.Builder().setTargetRotation(Surface.ROTATION_0).build()
        imageAnalysis.targetRotation = Surface.ROTATION_90
        assertThat(imageAnalysis.targetRotation).isEqualTo(Surface.ROTATION_90)
    }

    @Suppress("DEPRECATION") // test for legacy resolution API
    @Test
    fun targetResolutionIsUpdatedAfterTargetRotationIsUpdated() = runBlocking {
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setTargetResolution(DEFAULT_RESOLUTION)
                .setTargetRotation(Surface.ROTATION_0)
                .build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }

        // Updates target rotation from ROTATION_0 to ROTATION_90.
        imageAnalysis.targetRotation = Surface.ROTATION_90
        val newConfig = imageAnalysis.currentConfig as ImageOutputConfig
        val expectedTargetResolution = Size(DEFAULT_RESOLUTION.height, DEFAULT_RESOLUTION.width)

        // Expected targetResolution will be reversed from original target resolution.
        assertThat(newConfig.targetResolution == expectedTargetResolution).isTrue()
    }

    @Test
    fun useCaseConfigCanBeReset_afterUnbind() = runBlocking {
        val useCase = ImageAnalysis.Builder().build()
        val initialConfig = useCase.currentConfig

        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
            cameraProvider.unbind(useCase)
        }
        val configAfterUnbinding = useCase.currentConfig
        assertThat(initialConfig == configAfterUnbinding).isTrue()
    }

    @Test
    fun targetRotationIsRetained_whenUseCaseIsReused() = runBlocking {
        // Generally, the device can't be rotated to Surface.ROTATION_180. Therefore,
        // use it to do the test.
        withContext(Dispatchers.Main) {
            val useCase = ImageAnalysis.Builder().build()

            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
            useCase.targetRotation = Surface.ROTATION_180

            // Check the target rotation is kept when the use case is unbound.
            cameraProvider.unbind(useCase)
            assertThat(useCase.targetRotation).isEqualTo(Surface.ROTATION_180)

            // Check the target rotation is kept when the use case is rebound to the
            // lifecycle.
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
            assertThat(useCase.targetRotation).isEqualTo(Surface.ROTATION_180)
        }
    }

    @Test
    @Throws(InterruptedException::class)
    fun useCaseCanBeReusedInSameCamera() = runBlocking {
        val useCase = ImageAnalysis.Builder().build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        useCase.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
        withContext(Dispatchers.Main) { cameraProvider.unbind(useCase) }
        analysisResultsSemaphore = Semaphore(/* permits= */ 0)
        // Rebind the use case to the same camera.
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    @Throws(InterruptedException::class)
    fun useCaseCanBeReusedInDifferentCamera() = runBlocking {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT))
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_BACK))

        val useCase = ImageAnalysis.Builder().build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(
                fakeLifecycleOwner,
                CameraSelector.DEFAULT_FRONT_CAMERA,
                useCase,
            )
        }
        useCase.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
        withContext(Dispatchers.Main) { cameraProvider.unbind(useCase) }
        analysisResultsSemaphore = Semaphore(/* permits= */ 0)
        // Rebind the use case to different camera.
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(
                fakeLifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                useCase,
            )
        }
        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun analyzerAnalyzesImages_afterFrontToBackCameraSwitchWithUnbindAll() = runBlocking {
        // Regression test for b/538140458:
        // 1. Bind ImageAnalysis using DEFAULT_FRONT_CAMERA.
        // 2. Wait until the analyzer receives an ImageProxy.
        // 3. Close the image.
        // 4. Call unbindAll().
        // 5. Bind the back camera using DEFAULT_BACK_CAMERA.
        // 6. Verify that an ImageProxy arrives within 5 seconds.
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT))
        assumeTrue(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_BACK))

        val analysisExecutor = CameraXExecutors.newHandlerExecutor(handler)
        val currentLatchRef = AtomicReference<CountDownLatch?>()
        val reusedUseCase =
            ImageAnalysis.Builder().build().apply {
                setAnalyzer(analysisExecutor) { image ->
                    image.close()
                    currentLatchRef.get()?.countDown()
                }
            }

        for (iteration in 1..5) {
            val reuseUseCase = iteration % 2 == 1
            val frontLatch = CountDownLatch(1)
            handler.post { currentLatchRef.set(frontLatch) }
            val frontUseCase =
                if (reuseUseCase) {
                    reusedUseCase
                } else {
                    ImageAnalysis.Builder().build().apply {
                        setAnalyzer(analysisExecutor) { image ->
                            image.close()
                            frontLatch.countDown()
                        }
                    }
                }

            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(
                    fakeLifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    frontUseCase,
                )
            }

            assertWithMessage("Front camera did not deliver ImageProxy on iteration $iteration")
                .that(frontLatch.await(5, TimeUnit.SECONDS))
                .isTrue()

            val backLatch = CountDownLatch(1)
            val backUseCase =
                if (reuseUseCase) {
                    reusedUseCase
                } else {
                    ImageAnalysis.Builder().build().apply {
                        setAnalyzer(analysisExecutor) { image ->
                            image.close()
                            backLatch.countDown()
                        }
                    }
                }

            withContext(Dispatchers.Main) {
                cameraProvider.unbindAll()
                handler.post { currentLatchRef.set(backLatch) }
                cameraProvider.bindToLifecycle(
                    fakeLifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    backUseCase,
                )
            }

            assertWithMessage(
                    "Back camera did not deliver ImageProxy within 5s on iteration $iteration " +
                        "(reuseUseCase=$reuseUseCase)"
                )
                .that(backLatch.await(5, TimeUnit.SECONDS))
                .isTrue()

            withContext(Dispatchers.Main) {
                cameraProvider.unbindAll()
                handler.post { currentLatchRef.set(null) }
            }
        }
    }

    @Test
    fun returnValidTargetRotation_afterUseCaseIsCreated() {
        val imageCapture = ImageCapture.Builder().build()
        assertThat(imageCapture.targetRotation).isNotEqualTo(ImageOutputConfig.INVALID_ROTATION)
    }

    @Test
    fun returnCorrectTargetRotation_afterUseCaseIsAttached() = runBlocking {
        val imageAnalysis = ImageAnalysis.Builder().setTargetRotation(Surface.ROTATION_180).build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }
        assertThat(imageAnalysis.targetRotation).isEqualTo(Surface.ROTATION_180)
    }

    @Test
    fun analyzerAnalyzesImages_withHighResolutionEnabled() = runBlocking {
        val cameraInfo =
            withContext(Dispatchers.Main) {
                cameraProvider
                    .bindToLifecycle(fakeLifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA)
                    .cameraInfo
            }
        val maxHighResolutionOutputSize =
            CameraInfoUtil.getMaxHighResolutionOutputSize(cameraInfo, ImageFormat.YUV_420_888)
        // Only runs the test when the device has high resolution output sizes
        assumeTrue(maxHighResolutionOutputSize != null)

        val resolutionSelector =
            ResolutionSelector.Builder()
                .setAllowedResolutionMode(PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                .setResolutionFilter { _, _ -> listOf(maxHighResolutionOutputSize) }
                .build()

        val imageAnalysis =
            ImageAnalysis.Builder().setResolutionSelector(resolutionSelector).build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }
        assertThat(imageAnalysis.resolutionInfo!!.resolution).isEqualTo(maxHighResolutionOutputSize)
        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)
        synchronized(analysisResultLock) {
            assertThat(analysisResults).isNotEmpty()
            assertThat(analysisResults.elementAt(0).resolution)
                .isEqualTo(maxHighResolutionOutputSize)
        }
    }

    @Test
    fun resolutionSelectorConfigCorrectlyMerged_afterBindToLifecycle() = runBlocking {
        val resolutionFilter = ResolutionFilter { supportedSizes, _ -> supportedSizes }
        val useCase =
            ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionFilter(resolutionFilter)
                        .setAllowedResolutionMode(PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                        .build()
                )
                .build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, useCase)
        }
        val resolutionSelector = useCase.currentConfig.retrieveOption(OPTION_RESOLUTION_SELECTOR)
        // The default 4:3 AspectRatioStrategy is kept
        assertThat(resolutionSelector!!.aspectRatioStrategy)
            .isEqualTo(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        // The default ResolutionStrategy with VGA bound size is kept
        assertThat(resolutionSelector.resolutionStrategy!!.boundSize)
            .isEqualTo(SizeUtil.RESOLUTION_VGA)
        assertThat(resolutionSelector.resolutionStrategy!!.fallbackRule)
            .isEqualTo(ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        // The set resolutionFilter is kept
        assertThat(resolutionSelector.resolutionFilter).isEqualTo(resolutionFilter)
        // The set allowedResolutionMode is kept
        assertThat(resolutionSelector.allowedResolutionMode)
            .isEqualTo(PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
    }

    @Test
    fun analyzerAnalyzesImages_whenSessionErrorListenerReceivesError() = runBlocking {
        val cameraSelectors = CameraUtil.getAvailableCameraSelectors()
        assumeTrue("No enough cameras to test.", cameraSelectors.size >= 2)

        val imageAnalysis = ImageAnalysis.Builder().build()
        withContext(Dispatchers.Main) {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelectors[0], imageAnalysis)
        }

        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        // Retrieves the initial session config
        val initialSessionConfig = imageAnalysis.sessionConfig

        // Checks that image can be received successfully when onError is received.
        triggerOnErrorAndVerifyNewImageReceived(initialSessionConfig)

        withContext(Dispatchers.Main) {
            cameraProvider.unbind(imageAnalysis)
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelectors[1], imageAnalysis)
        }

        // Checks that image can be received successfully when onError is received by the old
        // error listener.
        triggerOnErrorAndVerifyNewImageReceived(initialSessionConfig)

        // Checks that image can be received successfully when onError is received by the new
        // error listener.
        triggerOnErrorAndVerifyNewImageReceived(imageAnalysis.sessionConfig)
    }

    @Test
    fun analyzerAnalyzesYUVImages_withRotationEnabledAndReusedToHaveDifferentSize() {
        analyzerAnalyzesImages_withRotationEnabledAndReusedToHaveDifferentSize(
            ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888
        )
    }

    @Test
    fun analyzerAnalyzesYUVNV21Images_withRotationEnabledAndReusedToHaveDifferentSize() {
        analyzerAnalyzesImages_withRotationEnabledAndReusedToHaveDifferentSize(
            ImageAnalysis.OUTPUT_IMAGE_FORMAT_NV21
        )
    }

    @Test
    fun analyzerAnalyzesRGBAImages_withRotationEnabledAndReusedToHaveDifferentSize() {
        analyzerAnalyzesImages_withRotationEnabledAndReusedToHaveDifferentSize(
            ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
        )
    }

    @Test
    fun bind_previewImageCaptureImageAnalysis_withPrivateFormat_onLegacyDevice_throwsException() {
        // LEGACY devices' guaranteed supported configurations table doesn't include PRIV + PRIV +
        // JPEG, so we expect an IllegalArgumentException if someone tries to bind this
        // combination.
        assumeTrue(isLegacyLevelDevice() && isHardwareBufferSupportedOnDevice())

        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()

        runOnMainSync {
            assertThrows<IllegalArgumentException> {
                cameraProvider.bindToLifecycle(
                    fakeLifecycleOwner,
                    cameraSelector,
                    preview,
                    imageCapture,
                    imageAnalysis,
                )
            }
        }
    }

    @Test
    fun bind_previewImageCaptureImageAnalysis_withPrivateFormat_onLimitedDevice_receivesImages() {
        assumeTrue(!isLegacyLevelDevice() && isHardwareBufferSupportedOnDevice())

        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()

        runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(
                fakeLifecycleOwner,
                cameraSelector,
                preview,
                imageCapture,
                imageAnalysis,
            )
        }

        setAnalyzerAndVerifyNewImageReceivedWithCorrectFormat(imageAnalysis, ImageFormat.PRIVATE)
    }

    @Test
    fun bind_previewVideoImageCaptureImageAnalysis_withPrivateFormat_onLimitedDevice_receivesImages() =
        runBlocking {
            assumeTrue(!isLegacyLevelDevice() && isHardwareBufferSupportedOnDevice())

            val preview = Preview.Builder().build()
            val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
            val imageCapture = ImageCapture.Builder().build()
            val imageAnalysis =
                ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                    .build()

            withContext(Dispatchers.Main) {
                preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
                cameraProvider.bindToLifecycle(
                    fakeLifecycleOwner,
                    cameraSelector,
                    preview,
                    videoCapture,
                    imageCapture,
                    imageAnalysis,
                )
            }

            setAnalyzerAndVerifyNewImageReceivedWithCorrectFormat(
                imageAnalysis,
                ImageFormat.PRIVATE,
            )
        }

    @Test
    fun imageAnalysisCapabilities_reportsPrivateSupportCorrectly() {
        val cameraInfo = cameraSelector.filter(cameraProvider.availableCameraInfos).first()
        val capabilities = ImageAnalysis.getImageAnalysisCapabilities(cameraInfo)
        val isSupported =
            capabilities.isOutputFormatSupported(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)

        if (Build.VERSION.SDK_INT < 29) {
            assertThat(isSupported).isFalse()
        } else {
            val supportedFormats = (cameraInfo as CameraInfoInternal).supportedOutputFormats
            assertThat(isSupported).isEqualTo(supportedFormats.contains(ImageFormat.PRIVATE))
        }
    }

    @Test
    fun imageProxyPlanesAreEmpty_whenPrivateFormatIsUsed() {
        assumeTrue(isHardwareBufferSupportedOnDevice())

        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()

        analysisResultsSemaphore = Semaphore(0)
        val planesEmpty = AtomicBoolean(false)
        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler)) { image ->
            planesEmpty.set(image.planes.isEmpty())
            image.close()
            analysisResultsSemaphore.release()
        }

        runOnMainSync {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }

        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
        assertThat(planesEmpty.get()).isTrue()
    }

    @Test
    fun imageReaderHasCorrectUsage_whenPrivateFormatIsUsed() {
        assumeTrue(isHardwareBufferSupportedOnDevice())

        val imageReaderUsage = AtomicLong(-1L)
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .setImageReaderProxyProvider { width, height, format, queueDepth, usage ->
                    imageReaderUsage.set(usage)
                    FakeImageReaderProxy.newInstance(width, height, format, queueDepth, usage)
                }
                .build()

        runOnMainSync {
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }

        assertThat(imageReaderUsage.get())
            .isEqualTo(android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
    }

    private fun isLegacyLevelDevice(): Boolean =
        cameraSelector.filter(cameraProvider.availableCameraInfos).first().let {
            it.implementationType == CameraInfo.IMPLEMENTATION_TYPE_CAMERA2_LEGACY
        }

    private fun isHardwareBufferSupportedOnDevice(): Boolean =
        cameraSelector.filter(cameraProvider.availableCameraInfos).first().let {
            return ImageAnalysis.getImageAnalysisCapabilities(it)
                .isOutputFormatSupported(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
        }

    private fun setAnalyzerAndVerifyNewImageReceivedWithCorrectFormat(
        imageAnalysis: ImageAnalysis,
        expectedFormat: Int,
    ) {
        analysisResultsSemaphore = Semaphore(0)
        synchronized(analysisResultLock) { analysisResults.clear() }
        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
        synchronized(analysisResultLock) {
            assertThat(analysisResults).isNotEmpty()
            assertThat(analysisResults.last().format).isEqualTo(expectedFormat)
        }
    }

    @RequiresApi(23)
    private fun analyzerAnalyzesImages_withRotationEnabledAndReusedToHaveDifferentSize(
        outputImageFormat: Int
    ) {
        var camera: Camera? = null
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()

        val imageAnalysis =
            ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setOutputImageFormat(outputImageFormat)
                .setOutputImageRotationEnabled(true)
                .build()
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()

        // Binds three UseCase to make imageAnalysis have a PREVIEW size resolution
        runOnMainSync {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
            camera =
                cameraProvider.bindToLifecycle(
                    fakeLifecycleOwner,
                    cameraSelector,
                    preview,
                    imageCapture,
                    imageAnalysis,
                )
        }

        val expectedOutputResolution1 = getRotatedResolution(camera!!, imageAnalysis)
        setAnalyzerAndVerifyNewImageReceivedWithCorrectResolution(
            imageAnalysis,
            expectedOutputResolution1,
        )

        // Unbinds all and rebind the imageAnalysis only to make imageAnalysis have a MAXIMUM size
        // resolution
        runOnMainSync {
            // Clears analyzer and analysisResults first to make sure the old resolution frame data
            // will not be kept to cause test failure
            imageAnalysis.clearAnalyzer()
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
        }

        val expectedOutputResolution2 = getRotatedResolution(camera!!, imageAnalysis)
        assumeTrue(expectedOutputResolution2 != expectedOutputResolution1)
        setAnalyzerAndVerifyNewImageReceivedWithCorrectResolution(
            imageAnalysis,
            expectedOutputResolution2,
        )
    }

    private fun getRotatedResolution(camera: Camera, imageAnalysis: ImageAnalysis): Size {
        val resolution = imageAnalysis.resolutionInfo!!.resolution
        val rotationDegrees =
            camera.cameraInfo.getSensorRotationDegrees(imageAnalysis.targetRotation)
        return if (rotationDegrees % 180 == 0) {
            resolution
        } else {
            Size(resolution.height, resolution.width)
        }
    }

    private fun setAnalyzerAndVerifyNewImageReceivedWithCorrectResolution(
        imageAnalysis: ImageAnalysis,
        expectedResolution: Size,
    ) {
        analysisResultsSemaphore = Semaphore(0)
        synchronized(analysisResultLock) { analysisResults.clear() }
        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler), analyzer)
        analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)
        synchronized(analysisResultLock) {
            assertThat(analysisResults).isNotEmpty()
            assertThat(analysisResults.last().resolution).isEqualTo(expectedResolution)
        }
    }

    private fun triggerOnErrorAndVerifyNewImageReceived(sessionConfig: SessionConfig) {
        // Forces invoke the onError callback
        runOnMainSync {
            sessionConfig.errorListener!!.onError(
                sessionConfig,
                SessionConfig.SessionError.SESSION_ERROR_UNKNOWN,
            )
        }
        // Resets the semaphore
        analysisResultsSemaphore = Semaphore(0)
        analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)

        // Verifies image can be received
        synchronized(analysisResultLock) { assertThat(analysisResults).isNotEmpty() }
    }

    private data class ImageProperties(
        val resolution: Size,
        val format: Int,
        val timestamp: Long,
        val rotationDegrees: Int,
    ) {

        constructor(
            image: ImageProxy
        ) : this(
            Size(image.width, image.height),
            image.format,
            image.imageInfo.timestamp,
            image.imageInfo.rotationDegrees,
        )
    }

    @LabTestRule.LabTestFrontCamera
    @Test
    fun verifyHardwareBufferContentWithMLKit_onLabDevice_frontCamera() = runBlocking {
        verifyHardwareBufferContentWithMLKit(CameraSelector.DEFAULT_FRONT_CAMERA)
    }

    @LabTestRule.LabTestRearCamera
    @Test
    fun verifyHardwareBufferContentWithMLKit_onLabDevice_rearCamera() = runBlocking {
        verifyHardwareBufferContentWithMLKit(CameraSelector.DEFAULT_BACK_CAMERA)
    }

    private suspend fun verifyHardwareBufferContentWithMLKit(cameraSelector: CameraSelector) {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(cameraSelector.lensFacing!!))
        assumeTrue(!isLegacyLevelDevice() && isHardwareBufferSupportedOnDevice())

        val barcodeScanner =
            BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            )
        val imageAnalysis =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_PRIVATE)
                .build()

        val framesToSkip = 10
        val frameCounter = AtomicInteger(0)
        val scannedFrameCount = AtomicInteger(0)
        val convertFailureCount = AtomicInteger(0)
        val savedSample = AtomicBoolean(false)
        val isTearingDown = AtomicBoolean(false)
        val sampleBitmapToSave = AtomicReference<Pair<Bitmap, String>?>()
        val latchForBarcodeDetect = CountDownLatch(1)

        imageAnalysis.setAnalyzer(CameraXExecutors.newHandlerExecutor(handler)) { image ->
            val rotation = image.imageInfo.rotationDegrees
            val bitmap =
                image.use {
                    if (
                        Build.VERSION.SDK_INT >= 28 &&
                            frameCounter.incrementAndGet() > framesToSkip &&
                            latchForBarcodeDetect.count > 0L
                    ) {
                        val hwBuffer = Api28Impl.getHardwareBuffer(image)
                        if (hwBuffer == null) {
                            convertFailureCount.incrementAndGet()
                            null
                        } else {
                            hwBuffer.use { buffer ->
                                val width = buffer.width
                                val height = buffer.height
                                val rgbaArray = ByteArray(width * height * 4)
                                if (
                                    !NativeHardwareBufferConverter.convertToRgba(buffer, rgbaArray)
                                ) {
                                    convertFailureCount.incrementAndGet()
                                    null
                                } else {
                                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                        .apply { copyPixelsFromBuffer(ByteBuffer.wrap(rgbaArray)) }
                                }
                            }
                        }
                    } else {
                        null
                    }
                } ?: return@setAnalyzer

            var scanTimedOut = false
            try {
                // Capture an in-memory copy and defer disk/MediaStore export to finally so slow
                // MediaProvider IPC never blocks MLKit scanning on the analysis HandlerThread.
                if (
                    LabTestUtil.isLabEnvironment() &&
                        !isTearingDown.get() &&
                        savedSample.compareAndSet(false, true)
                ) {
                    val sampleName =
                        "ImageAnalysisTest_verifyHardwareBufferContent" +
                            "WithMLKit_lens${cameraSelector.lensFacing}" +
                            "_${bitmap.width}x${bitmap.height}" +
                            "_rot${rotation}" +
                            "_${System.currentTimeMillis()}"
                    bitmap.copy(Bitmap.Config.ARGB_8888, false)?.let { sampleCopy ->
                        sampleBitmapToSave.set(sampleCopy to sampleName)
                        if (isTearingDown.get()) {
                            sampleBitmapToSave.getAndSet(null)?.first?.recycle()
                        }
                    }
                }
                scannedFrameCount.incrementAndGet()
                val barcodes =
                    Tasks.await(
                        barcodeScanner.process(InputImage.fromBitmap(bitmap, rotation)),
                        5,
                        TimeUnit.SECONDS,
                    )
                if (barcodes.any { it.displayValue == "Hi, CamX!" }) {
                    Log.d(TAG, "Decoded QR on frame ${frameCounter.get()}")
                    latchForBarcodeDetect.countDown()
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: ExecutionException) {
                // Keep scanning subsequent frames if MLKit fails on an individual frame.
            } catch (_: TimeoutException) {
                // Keep scanning subsequent frames if a single MLKit invocation times out;
                // let GC reclaim bitmap since MLKit may still be reading it.
                scanTimedOut = true
            } finally {
                if (!scanTimedOut) {
                    bitmap.recycle()
                }
            }
        }

        try {
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
            }

            val detected = latchForBarcodeDetect.await(15_000, TimeUnit.MILLISECONDS)
            assertWithMessage(
                    "Failed to decode QR code within 15s (totalFrames=${frameCounter.get()}, " +
                        "scannedFrames=${scannedFrameCount.get()}, " +
                        "convertFailures=${convertFailureCount.get()})"
                )
                .that(detected)
                .isTrue()
        } finally {
            try {
                imageAnalysis.clearAnalyzer()
                withContext(NonCancellable + Dispatchers.Main) {
                    cameraProvider.unbind(imageAnalysis)
                }
                val handlerIdleLatch = CountDownLatch(1)
                if (handler.post { handlerIdleLatch.countDown() }) {
                    handlerIdleLatch.await(6, TimeUnit.SECONDS)
                }
                barcodeScanner.close()
            } finally {
                isTearingDown.set(true)
                sampleBitmapToSave.getAndSet(null)?.let { (sampleBitmap, sampleName) ->
                    try {
                        LabTestUtil.saveTestBitmap(sampleBitmap, sampleName)
                    } finally {
                        sampleBitmap.recycle()
                    }
                }
            }
        }
    }

    @Test
    fun rgbaKeepOnlyLatest_doesNotExceedMaxImages_whenExecutorSilentlyDropsTasks(): Unit =
        runBlocking {
            val uncaughtRef = AtomicReference<Throwable?>()
            val crashLatch = CountDownLatch(1)
            val bgExecutor = newRecordingBgExecutor("ImageAnalysisDropBg", uncaughtRef, crashLatch)
            val captureCompletedSemaphore = Semaphore(0)
            val dropTasks = AtomicBoolean(true)
            val imageAnalysis =
                buildRgbaKeepOnlyLatestAnalysis(bgExecutor, captureCompletedSemaphore)
            val handlerExecutor = CameraXExecutors.newHandlerExecutor(handler)
            val conditionalExecutor = Executor { command ->
                if (!dropTasks.get()) {
                    handlerExecutor.execute(command)
                }
            }

            imageAnalysis.setAnalyzer(conditionalExecutor, analyzer)
            withBoundImageAnalysis(imageAnalysis, captureCompletedSemaphore) {
                repeat(10) {
                    captureCompletedSemaphore.drainPermits()
                    captureCompletedSemaphore.tryAcquire(3, 5, TimeUnit.SECONDS)
                    runGcAndFinalization()
                    bgExecutor.submit {}.get(5, TimeUnit.SECONDS)
                    if (uncaughtRef.get() != null) {
                        return@repeat
                    }
                }

                uncaughtRef.get()?.let { throw AssertionError("Background executor crashed", it) }

                dropTasks.set(false)
                runGcAndFinalization()
                assertThat(analysisResultsSemaphore.tryAcquire(5, TimeUnit.SECONDS)).isTrue()
                assertRgbaDeliveredAndNoBgCrash(uncaughtRef)
                assertThat(crashLatch.await(50, TimeUnit.MILLISECONDS)).isFalse()
                uncaughtRef.get()?.let { throw AssertionError("Background executor crashed", it) }
            }
        }

    @Test
    fun rgbaKeepOnlyLatest_doesNotExceedMaxImages_whenAnalyzerThrowsException(): Unit =
        runBlocking {
            val uncaughtRef = AtomicReference<Throwable?>()
            val bgExecutor = newRecordingBgExecutor("ImageAnalysisThrowBg", uncaughtRef)
            val userExecutor = Executors.newFixedThreadPool(5).also { executorsToShutdown.add(it) }
            val captureCompletedSemaphore = Semaphore(0)
            val invocations = AtomicInteger(0)
            val inFlightCount = AtomicInteger(0)
            val maxInFlightCount = AtomicInteger(0)
            val imageAnalysis =
                buildRgbaKeepOnlyLatestAnalysis(bgExecutor, captureCompletedSemaphore)

            imageAnalysis.setAnalyzer(userExecutor) { image ->
                updateMax(maxInFlightCount, inFlightCount.incrementAndGet())
                try {
                    val count = invocations.incrementAndGet()
                    if (count <= 8 && count % 2 == 1) {
                        captureCompletedSemaphore.drainPermits()
                        captureCompletedSemaphore.tryAcquire(2, 5, TimeUnit.SECONDS)
                        throw RuntimeException("Simulated analyzer failure #$count")
                    }
                    if (count <= 8 && count % 2 == 0) {
                        captureCompletedSemaphore.drainPermits()
                        captureCompletedSemaphore.tryAcquire(6, 5, TimeUnit.SECONDS)
                    }
                    synchronized(analysisResultLock) { analysisResults.add(ImageProperties(image)) }
                } finally {
                    // Decrement before image.close() since closing the ImageProxy releases
                    // STRATEGY_KEEP_ONLY_LATEST to dispatch the next cached frame onto
                    // userExecutor immediately.
                    inFlightCount.decrementAndGet()
                }
                image.close()
                analysisResultsSemaphore.release()
            }

            withBoundImageAnalysis(imageAnalysis, captureCompletedSemaphore) {
                assertThat(analysisResultsSemaphore.tryAcquire(5, 30, TimeUnit.SECONDS)).isTrue()
                assertRgbaDeliveredAndNoBgCrash(uncaughtRef)
                assertThat(maxInFlightCount.get()).isEqualTo(1)
            }
        }

    private fun newRecordingBgExecutor(
        threadName: String,
        uncaughtRef: AtomicReference<Throwable?>,
        crashLatch: CountDownLatch? = null,
    ): ExecutorService =
        Executors.newSingleThreadExecutor(
                ThreadFactory { runnable ->
                    Thread(runnable, threadName).apply {
                        uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, throwable ->
                            uncaughtRef.compareAndSet(null, throwable)
                            crashLatch?.countDown()
                        }
                    }
                }
            )
            .also { executorsToShutdown.add(it) }

    @OptIn(ExperimentalCamera2Interop::class)
    @Suppress("DEPRECATION")
    private fun buildRgbaKeepOnlyLatestAnalysis(
        bgExecutor: ExecutorService,
        captureCompletedSemaphore: Semaphore,
    ): ImageAnalysis {
        val builder =
            ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setBackgroundExecutor(bgExecutor)
        Camera2Interop.Extender(builder)
            .setSessionCaptureCallback(
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult,
                    ) {
                        captureCompletedSemaphore.release()
                    }
                }
            )
        return builder.build()
    }

    private suspend fun withBoundImageAnalysis(
        imageAnalysis: ImageAnalysis,
        captureCompletedSemaphore: Semaphore,
        block: suspend () -> Unit,
    ) {
        try {
            withContext(Dispatchers.Main) {
                cameraProvider.bindToLifecycle(fakeLifecycleOwner, cameraSelector, imageAnalysis)
            }
            block()
        } finally {
            captureCompletedSemaphore.release(100)
            withContext(Dispatchers.Main) {
                imageAnalysis.clearAnalyzer()
                cameraProvider.unbindAll()
            }
        }
    }

    private fun assertRgbaDeliveredAndNoBgCrash(uncaughtRef: AtomicReference<Throwable?>) {
        uncaughtRef.get()?.let { throw AssertionError("Background executor crashed", it) }
        synchronized(analysisResultLock) {
            assertThat(analysisResults).isNotEmpty()
            assertThat(analysisResults.last().format).isEqualTo(PixelFormat.RGBA_8888)
        }
    }

    private fun updateMax(maxValue: AtomicInteger, currentValue: Int) {
        while (true) {
            val prevMax = maxValue.get()
            if (currentValue <= prevMax || maxValue.compareAndSet(prevMax, currentValue)) {
                break
            }
        }
    }

    // Best-effort GC trigger needed to collect dropped CallbackToFutureAdapter.Completer instances.
    private fun runGcAndFinalization() {
        val finalizedLatch = CountDownLatch(1)
        createUnreachableFinalizer(finalizedLatch)
        Runtime.getRuntime().gc()
        System.runFinalization()
        finalizedLatch.await(200, TimeUnit.MILLISECONDS)
    }

    private fun createUnreachableFinalizer(latch: CountDownLatch) {
        val _ =
            object {
                @Suppress("unused")
                protected fun finalize() {
                    latch.countDown()
                }
            }
    }

    @RequiresApi(28)
    private object Api28Impl {
        @DoNotInline
        fun getHardwareBuffer(image: ImageProxy): HardwareBuffer? {
            return image.hardwareBuffer
        }
    }
}
