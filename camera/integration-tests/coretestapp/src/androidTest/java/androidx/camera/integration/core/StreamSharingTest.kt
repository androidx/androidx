/*
 * Copyright 2024 The Android Open Source Project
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

import android.content.Context
import android.graphics.SurfaceTexture
import android.util.Size
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect.IMAGE_CAPTURE
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.impl.CameraInfoInternal
import androidx.camera.core.impl.ImageFormatConstants.INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
import androidx.camera.core.impl.SessionConfig
import androidx.camera.core.impl.utils.executor.CameraXExecutors.mainThreadExecutor
import androidx.camera.core.internal.CameraUseCaseAdapter
import androidx.camera.core.processing.util.GlSurfaceLimits
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.streamsharing.StreamSharing
import androidx.camera.lifecycle.LifecycleCamera
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.IgnoreVideoRecordingProblematicDeviceRule
import androidx.camera.testing.impl.StreamSharingForceEnabledEffect
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.SurfaceTextureProvider.SurfaceTextureCallback
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.util.Consumer
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.testutils.fail
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
class StreamSharingTest(private val implName: String, private val cameraConfig: CameraXConfig) {
    @get:Rule
    val cameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    @get:Rule
    val temporaryFolder =
        TemporaryFolder(ApplicationProvider.getApplicationContext<Context>().cacheDir)

    @get:Rule val skipRule: TestRule = IgnoreVideoRecordingProblematicDeviceRule()

    companion object {
        private const val VIDEO_TIMEOUT_SEC = 10L
        private const val TAG = "StreamSharingTest"

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))
    }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var cameraProvider: ProcessCameraProvider
    private var surfaceFutureSemaphore: Semaphore = Semaphore(0)
    private lateinit var defaultCameraSelector: CameraSelector

    @Before
    fun setUp() {
        defaultCameraSelector = CameraUtil.assumeFirstAvailableCameraSelector()
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
    }

    @After
    fun tearDown() {
        if (::cameraProvider.isInitialized) {
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    @Test
    fun previewAndRecordingCanProceedAfterSessionError() {
        val recorder = Recorder.Builder().build()
        val videoCapture = VideoCapture.withOutput(recorder)
        val preview = Preview.Builder().build()
        val imageAnalysis = ImageAnalysis.Builder().build()
        val imageCapture = ImageCapture.Builder().build()
        val useCases = arrayOf(videoCapture, preview, imageAnalysis, imageCapture)

        instrumentation.runOnMainSync {
            // Sets surface provider to preview
            preview.surfaceProvider = getSurfaceProvider()
        }

        // Checks whether the back camera can support four UseCases combination
        val cameraUseCaseAdapter =
            checkStreamSharingSupportAndRetrieveCameraUseCaseAdapter(
                defaultCameraSelector,
                useCases,
            )
        assumeTrue(cameraUseCaseAdapter != null)

        // Checks whether stream sharing is actually enabled
        var streamSharing = retrieveStreamSharing(cameraUseCaseAdapter!!.cameraUseCases)
        assumeTrue(streamSharing != null)

        // Verifies preview and recording before triggering onError event
        verifyPreviewImageReceivedAndRecording(videoCapture)

        // Retrieves the initial session config
        var sessionConfig = streamSharing!!.sessionConfig

        // Verifies preview and recording after triggering onError event
        triggerErrorAndVerifyPreviewImageReceivedAndRecording(sessionConfig, videoCapture)

        val frontCameraUseCaseAdapter =
            if (CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT)) {
                checkStreamSharingSupportAndRetrieveCameraUseCaseAdapter(
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    useCases,
                )
            } else {
                null
            }

        // Rebinds to different camera
        frontCameraUseCaseAdapter?.let {
            // Checks whether stream sharing is actually enabled
            streamSharing = retrieveStreamSharing(it.cameraUseCases)
            assumeTrue(streamSharing != null)

            // Verifies preview and recording after triggering onError event to the closed error
            // listener
            triggerErrorAndVerifyPreviewImageReceivedAndRecording(sessionConfig, videoCapture)
        }

        // Update the session config
        sessionConfig = streamSharing!!.sessionConfig

        // Verifies preview and recording after triggering onError event to the new active error
        // listener
        triggerErrorAndVerifyPreviewImageReceivedAndRecording(sessionConfig, videoCapture)
    }

    @Test
    fun bindPreviewImageCaptureAnd16x9VideoCapture_canRecord16x9Video() {
        val lifecycleOwner = FakeLifecycleOwner()
        lateinit var camera: Camera
        instrumentation.runOnMainSync {
            lifecycleOwner.startAndResume()
            camera = cameraProvider.bindToLifecycle(lifecycleOwner, defaultCameraSelector)
        }
        val videoCapabilities = Recorder.getVideoCapabilities(camera.cameraInfo)
        assumeTrue(
            "Device does not support SDR video recording",
            videoCapabilities
                .getSupportedQualities(androidx.camera.core.DynamicRange.SDR)
                .isNotEmpty(),
        )

        val recorder = Recorder.Builder().setAspectRatio(AspectRatio.RATIO_16_9).build()
        val videoCapture = VideoCapture.withOutput(recorder)
        val preview = Preview.Builder().build()
        val imageCapture = ImageCapture.Builder().build()

        instrumentation.runOnMainSync {
            cameraProvider.unbindAll()
            preview.surfaceProvider =
                SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()
            cameraProvider.bindToLifecycle(
                lifecycleOwner,
                defaultCameraSelector,
                preview,
                imageCapture,
                videoCapture,
            )
        }

        val resolutionInfo = requireNotNull(videoCapture.resolutionInfo)
        val cropRect = resolutionInfo.cropRect
        val longEdge = maxOf(cropRect.width(), cropRect.height()).toFloat()
        val shortEdge = minOf(cropRect.width(), cropRect.height()).toFloat()
        // Allow modest tolerance around 16:9 (1.778) for encoder alignment adjustments (e.g.
        // 640x352)
        // while strictly rejecting uncropped 4:3 (1.333).
        assertThat(longEdge / shortEdge).isWithin(0.1f).of(16f / 9f)

        val finalizeError = startAndVerifyVideoRecording(videoCapture)
        assertThat(finalizeError).isEqualTo(VideoRecordEvent.Finalize.ERROR_NONE)
    }

    @Test
    fun streamSharingWithHighestResolutionImageCapture_selectsResolutionWithinGlLimits() {
        val cameraInfo = cameraProvider.getCameraInfo(defaultCameraSelector)
        val hasVideoCapabilities =
            Recorder.getVideoCapabilities(cameraInfo)
                .getSupportedQualities(DynamicRange.SDR)
                .isNotEmpty()
        val videoCapture =
            if (hasVideoCapabilities) {
                VideoCapture.withOutput(Recorder.Builder().build())
            } else {
                null
            }
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()
        verifyStreamSharingWithinGlLimits(
            imageCaptureResolutionSelector = resolutionSelector,
            videoCapture = videoCapture,
            includeHighResPrivSizes = false,
        )
    }

    @Test
    fun streamSharingWithHighResImageCapture_selectsResolutionWithinGlLimits() {
        val cameraInfoInternal =
            cameraProvider.getCameraInfo(defaultCameraSelector) as CameraInfoInternal
        assumeTrue(
            cameraInfoInternal
                .getSupportedHighResolutions(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE)
                .isNotEmpty()
        )
        val resolutionSelector =
            ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .setAllowedResolutionMode(
                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                )
                .build()
        verifyStreamSharingWithinGlLimits(
            imageCaptureResolutionSelector = resolutionSelector,
            videoCapture = null,
            includeHighResPrivSizes = true,
        )
    }

    private fun verifyStreamSharingWithinGlLimits(
        imageCaptureResolutionSelector: ResolutionSelector,
        videoCapture: VideoCapture<Recorder>?,
        includeHighResPrivSizes: Boolean,
    ) {
        val preview = Preview.Builder().build()
        val imageCapture =
            ImageCapture.Builder().setResolutionSelector(imageCaptureResolutionSelector).build()
        val useCaseGroupBuilder =
            UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imageCapture)
                .addEffect(StreamSharingForceEnabledEffect(IMAGE_CAPTURE))
        videoCapture?.let { useCaseGroupBuilder.addUseCase(it) }
        val useCaseGroup = useCaseGroupBuilder.build()

        lateinit var camera: Camera
        instrumentation.runOnMainSync {
            preview.surfaceProvider = getSurfaceProvider()
            val lifecycleOwner = FakeLifecycleOwner().apply { startAndResume() }
            camera =
                cameraProvider.bindToLifecycle(lifecycleOwner, defaultCameraSelector, useCaseGroup)
        }

        val cameraUseCaseAdapter = (camera as LifecycleCamera).cameraUseCaseAdapter
        val streamSharing =
            requireNotNull(retrieveStreamSharing(cameraUseCaseAdapter.cameraUseCases))

        val maxGlDim = GlSurfaceLimits.getMaxSurfaceDimension()
        assertThat(maxGlDim).isGreaterThan(0)
        val cameraInfoInternal = camera.cameraInfo as CameraInfoInternal
        val supportedPrivSizes =
            cameraInfoInternal.getSupportedResolutions(INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE) +
                if (includeHighResPrivSizes) {
                    cameraInfoInternal.getSupportedHighResolutions(
                        INTERNAL_DEFINED_IMAGE_FORMAT_PRIVATE
                    )
                } else {
                    emptyList()
                }
        if (supportedPrivSizes.any { GlSurfaceLimits.isSizeSupported(it, maxGlDim) }) {
            val boundResolution = requireNotNull(streamSharing.attachedSurfaceResolution)
            assertWithMessage("boundResolution=$boundResolution, maxGlDim=$maxGlDim")
                .that(GlSurfaceLimits.isSizeSupported(boundResolution, maxGlDim))
                .isTrue()
        }

        // Verify preview streams frames, still capture succeeds, and video records cleanly.
        verifyPreviewStreaming()
        verifyImageCaptureSucceeds(imageCapture)
        videoCapture?.let {
            assertThat(startAndVerifyVideoRecording(it))
                .isEqualTo(VideoRecordEvent.Finalize.ERROR_NONE)
        }
    }

    private fun verifyImageCaptureSucceeds(imageCapture: ImageCapture) {
        val latch = CountDownLatch(1)
        var capturedError: Throwable? = null
        imageCapture.takePicture(
            mainThreadExecutor(),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    image.use {}
                    latch.countDown()
                }

                override fun onError(exception: ImageCaptureException) {
                    capturedError = exception
                    latch.countDown()
                }
            },
        )
        assertThat(latch.await(VIDEO_TIMEOUT_SEC, TimeUnit.SECONDS)).isTrue()
        assertThat(capturedError).isNull()
    }

    private fun checkStreamSharingSupportAndRetrieveCameraUseCaseAdapter(
        cameraSelector: CameraSelector,
        useCases: Array<UseCase>,
    ): CameraUseCaseAdapter? {
        lateinit var lifecycleOwner: FakeLifecycleOwner
        lateinit var camera: Camera

        instrumentation.runOnMainSync {
            lifecycleOwner = FakeLifecycleOwner().apply { startAndResume() }
            camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector)
        }

        // Checks whether the camera can support the UseCases combination only when stream sharing
        // is enabled
        if (
            camera.isUseCasesCombinationSupported(false, *useCases) ||
                !camera.isUseCasesCombinationSupported(true, *useCases)
        ) {
            return null
        }

        instrumentation.runOnMainSync {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, *useCases)
        }

        return (camera as LifecycleCamera).cameraUseCaseAdapter
    }

    private fun getSurfaceProvider(): Preview.SurfaceProvider {
        return SurfaceTextureProvider.createSurfaceTextureProvider(
            object : SurfaceTextureCallback {
                override fun onSurfaceTextureReady(
                    surfaceTexture: SurfaceTexture,
                    resolution: Size,
                ) {
                    // Note that the onSurfaceTextureReady will only be received once since
                    // surfaceTexture.updateTexImage() isn't invoked here. Therefore,
                    // surfaceFutureSemaphore will also only be released once. This is to simplify
                    // the preview related test. Otherwise, the test need to make sure that the
                    // previous preview stream has been stopped and then renew the semaphore to
                    // monitor the new preview stream is started successfully.
                    surfaceTexture.setOnFrameAvailableListener { surfaceFutureSemaphore.release() }
                }

                override fun onSafeToRelease(surfaceTexture: SurfaceTexture) {
                    surfaceTexture.release()
                }
            }
        )
    }

    private fun retrieveStreamSharing(useCases: Iterable<UseCase>): StreamSharing? =
        useCases.filterIsInstance<StreamSharing>().firstOrNull()

    private fun verifyPreviewImageReceivedAndRecording(videoCapture: VideoCapture<Recorder>) {
        // Verify. preview image can be received
        verifyPreviewStreaming()
        // Verify. recording can work successfully
        startAndVerifyVideoRecording(videoCapture)
    }

    private fun triggerErrorAndVerifyPreviewImageReceivedAndRecording(
        sessionConfig: SessionConfig,
        videoCapture: VideoCapture<Recorder>,
    ) {
        // This should be reset before onError is invoked to make sure that the semaphore can be
        // successfully released by the onSurfaceTextureReady + onFrameAvailable events
        surfaceFutureSemaphore = Semaphore(0)

        instrumentation.runOnMainSync {
            sessionConfig.errorListener!!.onError(
                sessionConfig,
                SessionConfig.SessionError.SESSION_ERROR_UNKNOWN,
            )
        }

        // Verify. preview image can be received
        verifyPreviewStreaming()
        // Verify. recording can work successfully
        startAndVerifyVideoRecording(videoCapture)
    }

    private fun verifyPreviewStreaming() {
        assertThat(surfaceFutureSemaphore.tryAcquire(10, TimeUnit.SECONDS)).isTrue()
    }

    private fun startAndVerifyVideoRecording(videoCapture: VideoCapture<Recorder>): Int {
        val latchForVideoSaved = CountDownLatch(1)
        val latchForVideoRecording = CountDownLatch(5)
        var finalizeError = VideoRecordEvent.Finalize.ERROR_UNKNOWN
        val videoRecordEventListener =
            Consumer<VideoRecordEvent> {
                when (it) {
                    is VideoRecordEvent.Finalize -> {
                        finalizeError = it.error
                        latchForVideoSaved.countDown()
                    }
                    is VideoRecordEvent.Status -> {
                        latchForVideoRecording.countDown()
                    }
                }
            }
        val fileOutputOptions = FileOutputOptions.Builder(temporaryFolder.newFile()).build()
        val recording =
            videoCapture.output
                .prepareRecording(context, fileOutputOptions)
                .start(mainThreadExecutor(), videoRecordEventListener)

        try {
            // Wait for status event to proceed recording for a while.
            assertThat(latchForVideoRecording.await(VIDEO_TIMEOUT_SEC, TimeUnit.SECONDS)).isTrue()
        } catch (ex: Exception) {
            fail("Recording has started, but timed out for Status update.")
        } finally {
            recording.stop()
        }

        try {
            // Wait for finalize event to saved file.
            assertThat(latchForVideoSaved.await(VIDEO_TIMEOUT_SEC, TimeUnit.SECONDS)).isTrue()
        } catch (ex: Exception) {
            fail("Recording has stopped, but timed out for Finalize event.")
        }
        return finalizeError
    }
}
