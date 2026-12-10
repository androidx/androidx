/*
 * Copyright 2020 The Android Open Source Project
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

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.PointF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.View
import android.widget.Checkable
import androidx.annotation.IdRes
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.impl.utils.Exif
import androidx.camera.core.impl.utils.executor.CameraXExecutors
import androidx.camera.core.impl.utils.futures.FutureCallback
import androidx.camera.core.impl.utils.futures.Futures
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.integration.view.util.takePictureOnDisk
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.AndroidUtil.isEmulator
import androidx.camera.testing.impl.CameraAvailabilityUtil.assumeDeviceHasFrontCamera
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.IgnoreVideoRecordingProblematicDeviceRule.Companion.skipVideoRecordingTestIfNotSupportedByEmulator
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.camera.testing.impl.useAndRelease
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController.TAP_TO_FOCUS_FAILED
import androidx.camera.view.CameraController.TAP_TO_FOCUS_FOCUSED
import androidx.camera.view.CameraController.TAP_TO_FOCUS_NOT_FOCUSED
import androidx.camera.view.CameraController.TAP_TO_FOCUS_NOT_STARTED
import androidx.camera.view.CameraController.TAP_TO_FOCUS_STARTED
import androidx.camera.view.PreviewView
import androidx.fragment.app.testing.FragmentScenario
import androidx.test.annotation.UiThreadTest
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject
import androidx.test.uiautomator.UiObjectNotFoundException
import androidx.test.uiautomator.UiSelector
import com.google.common.collect.ImmutableList
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert
import org.junit.Assume
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** Instrument tests for [CameraControllerFragment]. */
@LargeTest
@RunWith(Parameterized::class)
class CameraControllerFragmentTest(
    private val implName: String,
    private val cameraConfig: CameraXConfig,
) {
    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    @get:Rule(order = 1)
    val requireForegroundRule = RequireForegroundRule { CoreAppTestUtil.assumeCompatibleDevice() }

    @get:Rule(order = 2)
    val useCameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            testCameraRule,
            CameraUtil.PreTestCameraIdList(cameraConfig),
            /* postTestCameraAvailability= */ null,
        )

    @get:Rule(order = 3)
    val grantPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            android.Manifest.permission.RECORD_AUDIO,
        )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var fragment: CameraControllerFragment
    private lateinit var fragmentScenario: FragmentScenario<CameraControllerFragment>
    private lateinit var uiDevice: UiDevice

    @Before
    fun setup() {
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider =
            ProcessCameraProvider.getInstance(ApplicationProvider.getApplicationContext())[
                    10000, TimeUnit.MILLISECONDS]
        requireForegroundRule.deferCleanup {
            if (::cameraProvider.isInitialized) {
                cameraProvider.shutdownAsync()[10000, TimeUnit.MILLISECONDS]
            }
        }
        fragmentScenario = createFragmentScenario()
        fragment = fragmentScenario.getFragment()
        uiDevice = UiDevice.getInstance(instrumentation)
    }

    @After
    fun tearDown() {
        if (::fragmentScenario.isInitialized) {
            fragmentScenario.close()
        }
    }

    @Ignore("b/283308005")
    @Test
    fun controllerBound_canGetCameraControl() {
        fragment.assertPreviewIsStreaming()
        instrumentation.runOnMainSync {
            assertThat(fragment.cameraController.cameraControl).isNotNull()
        }
    }

    @Test
    fun onPreviewViewTapped_previewIsFocused() {
        assumeFalse("Ignore emulators", isEmulator())
        // Arrange: listens to LiveData updates.
        fragment.assertPreviewIsStreaming()
        val focused = Semaphore(0)
        var started = false
        var finalState = TAP_TO_FOCUS_NOT_STARTED
        instrumentation.runOnMainSync {
            fragment.cameraController.tapToFocusInfoState.observe(fragment) {
                // Make sure the LiveData receives STARTED first and then another update.
                if (it.focusState == TAP_TO_FOCUS_STARTED) {
                    started = true
                    return@observe
                }

                // The FOCUS_FAILED state can occur before FOCUS_STARTED if none of the provided
                // AF/AE/AWB MeteringPoints are supported by the device. In such cases, we can
                // consider the focus operation to be finished.
                if (started || it.focusState == TAP_TO_FOCUS_FAILED) {
                    finalState = it.focusState
                    focused.release()
                }
            }
        }

        // Disables auto-cancellation as that would reset the focus state and interfere with the
        // the test in timeout cases.
        fragment.cameraController.setTapToFocusAutoCancelDuration(0, TimeUnit.SECONDS)

        // Act: click PreviewView.
        val previewViewId = "androidx.camera.integration.view:id/preview_view"
        assumeObjectCanBeFound(UiSelector().resourceId(previewViewId)).click()

        // Assert: got a LiveData update
        assertThat(focused.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        assertThat(finalState)
            .isAnyOf(TAP_TO_FOCUS_FOCUSED, TAP_TO_FOCUS_FAILED, TAP_TO_FOCUS_NOT_FOCUSED)
    }

    @Test
    fun controllerBound_canGetCameraInfo() {
        fragment.assertPreviewIsStreaming()
        instrumentation.runOnMainSync {
            assertThat(fragment.cameraController.cameraInfo).isNotNull()
        }
    }

    @UiThreadTest
    @Test
    fun controllerNotBound_cameraInfoIsNull() {
        instrumentation.runOnMainSync {
            fragment.previewView.controller = null
            assertThat(fragment.cameraController.cameraInfo).isNull()
        }
    }

    @Test
    fun controllerHasCameraResult_sameAsUtilResult() {
        fragment.assertPreviewIsStreaming()
        instrumentation.runOnMainSync {
            assertThat(fragment.cameraController.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                .isEqualTo(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_BACK))
            assertThat(fragment.cameraController.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA))
                .isEqualTo(CameraUtil.hasCameraWithLensFacing(CameraSelector.LENS_FACING_FRONT))
        }
    }

    @Test
    fun fragmentLaunch_cameraInitializationCompletes() {
        val semaphore = Semaphore(0)
        Futures.addCallback(
            fragment.cameraController.initializationFuture,
            object : FutureCallback<Void> {
                override fun onSuccess(result: Void?) {
                    semaphore.release()
                }

                override fun onFailure(t: Throwable) {}
            },
            CameraXExecutors.directExecutor(),
        )
        assertThat(semaphore.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun fragmentLaunch_receiveAnalysisFrames() {
        fragment.assertAnalysisStreaming(true)
    }

    @Test
    fun imageAnalysisDisabled_isNotStreaming() {
        fragment.assertAnalysisStreaming(true)

        clickView(R.id.analysis_enabled)

        fragment.assertAnalysisStreaming(false)
    }

    @Test
    fun imageAnalysisDisabledAndEnabled_isStreaming() {
        fragment.assertAnalysisStreaming(true)

        clickView(R.id.analysis_enabled)
        clickView(R.id.analysis_enabled)

        fragment.assertAnalysisStreaming(true)
    }

    @Ignore
    @Test
    fun analyzerCleared_isNotStreaming() {
        fragment.assertAnalysisStreaming(true)

        instrumentation.runOnMainSync { fragment.cameraController.clearImageAnalysisAnalyzer() }

        fragment.assertAnalysisStreaming(false)
    }

    @Test
    fun canSetAnalysisImageDepth() {
        var currentDepth = 0

        // Act.
        instrumentation.runOnMainSync {
            currentDepth = fragment.cameraController.imageAnalysisImageQueueDepth
            fragment.cameraController.imageAnalysisImageQueueDepth = currentDepth + 1
        }
        fragment.assertAnalysisStreaming(true)

        // Assert.
        instrumentation.runOnMainSync {
            assertThat(fragment.cameraController.imageAnalysisImageQueueDepth)
                .isEqualTo(currentDepth + 1)
        }
    }

    @Test
    fun canSetAnalysisBackpressureStrategy() {
        // Act.
        instrumentation.runOnMainSync {
            fragment.cameraController.imageAnalysisBackpressureStrategy =
                ImageAnalysis.STRATEGY_BLOCK_PRODUCER
        }
        fragment.assertAnalysisStreaming(true)

        // Assert.
        instrumentation.runOnMainSync {
            assertThat(fragment.cameraController.imageAnalysisBackpressureStrategy)
                .isEqualTo(ImageAnalysis.STRATEGY_BLOCK_PRODUCER)
        }
    }

    @Test
    @Ignore
    fun capturedImage_sameAsPreviewSnapshot() {
        // TODO(b/147448711) Add back in once cuttlefish has correct user cropping functionality.
        Assume.assumeFalse(
            "Cuttlefish does not correctly handle crops. Unable to test.",
            Build.MODEL.contains("Cuttlefish"),
        )

        // Arrange.
        fragment.assertPreviewIsStreaming()
        // Scaled down images to 10x10 bitmap to normalize and reduce computation.
        val width = 10
        val height = 10

        // Act.
        // Get the capture bitmap and the preview bitmap.
        val captureTargetDegrees = rotationValueToRotationDegrees(fragment.sensorRotation)
        val captureResult = fragment.assertCanTakePicture()
        var captureBitmap = Bitmap.createScaledBitmap(captureResult.bitmap, width, height, true)

        val previewTargetDegrees =
            rotationValueToRotationDegrees(fragment.previewView.display.rotation)

        lateinit var previewBitmap: Bitmap
        instrumentation.runOnMainSync { previewBitmap = fragment.previewView.bitmap!! }
        previewBitmap = Bitmap.createScaledBitmap(previewBitmap, width, height, true)

        // Rotate capture bitmap to match preview orientation
        val captureToPreviewDegrees =
            captureTargetDegrees - previewTargetDegrees + captureResult.rotationDegrees
        val transformCapture = Matrix()
        transformCapture.postRotate(
            captureToPreviewDegrees.toFloat(),
            width.toFloat() / 2,
            height.toFloat() / 2,
        )
        if (captureResult.isFlippedHorizontally) {
            transformCapture.postScale(-1F, 1F, width / 2F, height / 2F)
        } else if (captureResult.isFlippedVertically) {
            transformCapture.postScale(1F, -1F, width / 2F, height / 2F)
        }
        captureBitmap =
            Bitmap.createBitmap(captureBitmap, 0, 0, width, height, transformCapture, true)

        // Assert.
        val captureLuminance = getLuminance(captureBitmap)
        val previewLuminance = getLuminance(previewBitmap)
        // Skip test if any of the picture is too dark. The phone is likely to be in a low light
        // environment (e.g. in a unlit test box). In that case the noise is too high to be
        // useful. The test will be skipped.
        assumeTrue(
            "Test skipped. Device most likely in low light environment.",
            captureLuminance > MIN_LUMINANCE && previewLuminance > MIN_LUMINANCE,
        )

        val captureMoment = getRgbMoments(captureBitmap)
        val previewMoment = getRgbMoments(previewBitmap)
        // For a 10x10 image, we allow an 1px error. The 2 bitmaps are different due to
        // dynamic range processing, especially in a high contrast environment. The error
        // tolerance is purposely high to avoid false positive.
        val errorTolerance = 1F
        for ((i, colorShift) in RGB_SHIFTS.withIndex()) {
            val errorMsg =
                "Color $i Capture\n" +
                    colorComponentToReadableString(captureBitmap, colorShift) +
                    "Preview\n" +
                    colorComponentToReadableString(previewBitmap, colorShift)
            assertWithMessage(errorMsg)
                .that(captureMoment[i].x)
                .isWithin(errorTolerance)
                .of(previewMoment[i].x)
            assertWithMessage(errorMsg)
                .that(captureMoment[i].y)
                .isWithin(errorTolerance)
                .of(previewMoment[i].y)
        }
    }

    @Test
    fun fragmentLaunched_canTakePicture() {
        fragment.assertPreviewIsStreaming()
        fragment.assertCanTakePicture()
    }

    @Test
    fun captureDisabled_cannotTakePicture() {
        // Arrange.
        clickView(R.id.capture_enabled)

        // Act and assert.
        val exception =
            Assert.assertThrows(IllegalStateException::class.java) {
                fragment.assertCanTakePicture()
            }
        assertThat(exception).hasMessageThat().isEqualTo("ImageCapture disabled.")
    }

    @Test
    fun captureDisabledAndEnabled_canTakePicture() {
        // Arrange.
        fragment.assertPreviewIsStreaming()

        // Act.
        clickView(R.id.capture_enabled)
        clickView(R.id.capture_enabled)
        fragment.assertPreviewIsStreaming()

        // Assert.
        fragment.assertCanTakePicture()
    }

    @Test
    fun previewViewRemoved_previewIsIdle() {
        clickView(R.id.remove_or_add)
        fragment.assertPreviewIsIdle()
    }

    @Test
    fun previewViewRemovedAndAdded_previewIsStreaming() {
        clickView(R.id.remove_or_add)
        clickView(R.id.remove_or_add)
        fragment.assertPreviewIsStreaming()
    }

    @Test
    fun cameraToggled_previewIsStreaming() {
        assumeDeviceHasFrontCamera()

        clickView(R.id.camera_toggle)
        fragment.assertPreviewIsStreaming()
    }

    @Test
    fun cameraToggled_canTakePicture() {
        assumeDeviceHasFrontCamera()

        clickView(R.id.camera_toggle)
        fragment.assertPreviewIsStreaming()
        fragment.assertCanTakePicture()
    }

    @Test
    fun fragmentLaunched_cannotRecordVideo() {
        skipVideoRecordingTestIfNotSupportedByEmulator()
        skipTestWithSurfaceProcessingOnCuttlefishApi30()

        // Arrange.
        fragment.assertPreviewIsStreaming()

        // Assert.
        val exception =
            Assert.assertThrows(IllegalStateException::class.java) {
                fragment.assertCanRecordVideo()
            }
        assertThat(exception).hasMessageThat().isEqualTo("VideoCapture disabled.")
    }

    @Test
    fun recordEnabled_canRecordVideo() {
        skipVideoRecordingTestIfNotSupportedByEmulator()
        skipTestWithSurfaceProcessingOnCuttlefishApi30()

        // Arrange.
        fragment.assertPreviewIsStreaming()

        // Act.
        invertAllUseCaseEnableStatusExceptPreview()
        fragment.assertPreviewIsStreaming()

        // Assert.
        fragment.assertCanRecordVideo()
    }

    @Test
    fun cameraToggled_canRecordVideo() {
        assumeDeviceHasFrontCamera()

        skipVideoRecordingTestIfNotSupportedByEmulator()
        skipTestWithSurfaceProcessingOnCuttlefishApi30()

        // Arrange.
        fragment.assertPreviewIsStreaming()

        // Act.
        invertAllUseCaseEnableStatusExceptPreview()
        fragment.assertPreviewIsStreaming()
        clickView(R.id.camera_toggle)
        fragment.assertPreviewIsStreaming()

        // Assert.
        fragment.assertCanRecordVideo()
    }

    @Test
    fun recordDisabledAndEnabledMultipleTimes_canRecordVideo() {
        skipVideoRecordingTestIfNotSupportedByEmulator()
        skipTestWithSurfaceProcessingOnCuttlefishApi30()

        // Arrange.
        val times = 10
        fragment.assertPreviewIsStreaming()

        // Act.
        invertAllUseCaseEnableStatusExceptPreview()
        repeat(times) {
            clickView(R.id.video_enabled)
            clickView(R.id.video_enabled)
        }
        fragment.assertPreviewIsStreaming()

        // Assert.
        fragment.assertCanRecordVideo()
    }

    // b/440374234
    @Test
    fun canForceReselectResolutionsWhenMaxResolutionIsSelectedForPreview() {
        skipVideoRecordingTestIfNotSupportedByEmulator()
        skipTestWithSurfaceProcessingOnCuttlefishApi30()

        // Act.
        invertAllUseCaseEnableStatusExceptPreview()
        instrumentation.runOnMainSync {
            // Sets ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY to Preview to make it select the
            // MAXIMUM resolution when possible
            fragment.setPreviewResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build()
            )
        }
        fragment.assertPreviewIsStreaming()

        // Toggles to the opposite camera
        instrumentation.runOnMainSync { fragment.toggleCamera() }

        // Disables VideoCapture
        clickView(R.id.video_enabled)

        // Enables ImageCapture
        clickView(R.id.capture_enabled)

        // Assert.
        // Both Preview and ImageCapture can work normally. Ensures that the ImageCapture can be
        // bound successfully even the MAXIMUM resolution was originally selected for the Preview.
        fragment.assertPreviewIsStreaming()
        fragment.assertCanTakePicture()
    }

    private fun invertAllUseCaseEnableStatusExceptPreview() {
        clickView(R.id.capture_enabled)
        clickView(R.id.analysis_enabled)
        clickView(R.id.video_enabled)
    }

    /**
     * Clicks the view directly on the main thread instead of using Espresso touch injection, which
     * can trigger TestStorageException/InjectEventSecurityException or miss clicks inside
     * ScrollView on some devices.
     */
    private fun clickView(@IdRes viewId: Int) {
        waitUntilViewReady(viewId)
        fragmentScenario.onFragment { targetFragment ->
            val view = targetFragment.requireView().findViewById<View>(viewId)
            assertWithMessage("View $viewId not found").that(view).isNotNull()
            if (!view!!.performClick() && view !is Checkable) {
                throw AssertionError("Failed to click view $viewId")
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun waitUntilViewReady(@IdRes viewId: Int) {
        val readyLatch = CountDownLatch(1)
        val mainHandler = Handler(Looper.getMainLooper())
        // View state is mutated on the main thread, so poll readiness there until the view can
        // accept a click.
        val readinessCheck =
            object : Runnable {
                override fun run() {
                    val view = fragment.view?.findViewById<View>(viewId)
                    if (isReadyToClick(view)) {
                        readyLatch.countDown()
                    } else {
                        mainHandler.postDelayed(this, VIEW_READY_CHECK_INTERVAL_MS)
                    }
                }
            }
        mainHandler.post(readinessCheck)
        val isReady =
            try {
                readyLatch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            } finally {
                instrumentation.runOnMainSync { mainHandler.removeCallbacks(readinessCheck) }
            }
        if (!isReady) {
            var viewState = ""
            instrumentation.runOnMainSync {
                viewState = describeClickReadiness(fragment.view?.findViewById(viewId))
            }
            assertWithMessage("View $viewId not ready within $TIMEOUT_SECONDS seconds: $viewState")
                .fail()
        }
    }

    private fun isReadyToClick(view: View?): Boolean =
        view != null &&
            view.isAttachedToWindow &&
            view.visibility == View.VISIBLE &&
            view.isEnabled &&
            (view.hasOnClickListeners() || view is Checkable)

    private fun describeClickReadiness(view: View?): String =
        if (view == null) {
            "view not found"
        } else {
            "isAttachedToWindow=${view.isAttachedToWindow}, visibility=${view.visibility}, " +
                "isEnabled=${view.isEnabled}, hasOnClickListeners=${view.hasOnClickListeners()}, " +
                "isCheckable=${view is Checkable}"
        }

    private fun skipTestWithSurfaceProcessingOnCuttlefishApi30() {
        // Skip test for b/253211491
        Assume.assumeFalse(
            "Skip tests for Cuttlefish API 30 eglCreateWindowSurface issue",
            Build.MODEL.contains("Cuttlefish") && Build.VERSION.SDK_INT == 30,
        )
    }

    /** Calculates the 1st order moment (center of mass) of the R, G and B of the bitmap. */
    private fun getLuminance(bitmap: Bitmap): Float {
        var totals = 0F
        for (colorShift in RGB_SHIFTS) {
            for (x in 0 until bitmap.width) {
                for (y in 0 until bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    val colorComponent = color shr colorShift and COLOR_MASK
                    totals += colorComponent
                }
            }
        }
        return totals / bitmap.width / bitmap.height / RGB_SHIFTS.size
    }

    /** Calculates the 1st order moment (center of mass) of the R, G and B of the bitmap. */
    private fun getRgbMoments(bitmap: Bitmap): Array<PointF> {
        val rgbMoments = arrayOf(PointF(0F, 0F), PointF(0F, 0F), PointF(0F, 0F))
        val totals = arrayOf(0F, 0F, 0F)
        for ((i, colorShift) in RGB_SHIFTS.withIndex()) {
            for (x in 0 until bitmap.width) {
                for (y in 0 until bitmap.height) {
                    val color = bitmap.getPixel(x, y)
                    val colorComponent = color shr colorShift and COLOR_MASK
                    rgbMoments[i].x += colorComponent * x
                    rgbMoments[i].y += colorComponent * y
                    totals[i] += colorComponent.toFloat()
                }
            }
            if (totals[i] == 0F) {
                // Check for divide by 0 error.
                rgbMoments[i].x = 0F
                rgbMoments[i].y = 0F
            } else {
                rgbMoments[i].x /= totals[i]
                rgbMoments[i].y /= totals[i]
            }
        }
        return rgbMoments
    }

    /**
     * Converts the R, G or B component of the bitmap to a readable string table with fixed column
     * width.
     *
     * <p> Example:
     * <pre>
     * 255 255 200
     * 200 10  100
     * 0   1   10
     * </pre>
     *
     * @param colorShift: color component in the format of right shift on Int color.
     */
    private fun colorComponentToReadableString(bitmap1: Bitmap, colorShift: Int): String {
        var result = ""
        for (x in 0 until bitmap1.width) {
            for (y in 0 until bitmap1.height) {
                var color = (bitmap1.getPixel(x, y) shr colorShift and 0xFF).toString()
                // 10x10 table Each column is a fixed size of 4.
                color += " ".repeat((3 - color.length))
                result += "$color "
            }
            result += "\n"
        }
        return result
    }

    private fun rotationValueToRotationDegrees(rotationValue: Int): Int {
        return when (rotationValue) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> throw IllegalStateException("Unexpected rotation value $rotationValue")
        }
    }

    /**
     * Takes a picture and assert the URI exists.
     *
     * <p> Also cleans up the saved picture afterwards.
     */
    private fun CameraControllerFragment.assertCanTakePicture(): CaptureResult {
        val imageCallbackSemaphore = Semaphore(0)
        var error: Exception? = null
        var uri: Uri? = null
        instrumentation.runOnMainSync {
            this.cameraController.takePictureOnDisk(
                requireContext(),
                executorService,
                toastMessenger = this::toast,
                onImageSaved = { outputFileResults ->
                    uri = outputFileResults.savedUri
                    imageCallbackSemaphore.release()
                },
                onError = { exception ->
                    error = exception
                    imageCallbackSemaphore.release()
                },
            )
        }
        assertThat(imageCallbackSemaphore.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
        assertWithMessage("ImageCapture error: $error").that(error).isNull()
        assertThat(uri).isNotNull()
        val contentResolver: ContentResolver = this.activity!!.contentResolver

        // Read bitmap and exif rotation to return.
        val bitmap = contentResolver.openInputStream(uri!!)!!.use { BitmapFactory.decodeStream(it) }
        val rotationAndFlip =
            contentResolver.openInputStream(uri!!)!!.use {
                val exif = Exif.createFromInputStream(it)
                Triple(exif.rotation, exif.isFlippedHorizontally, exif.isFlippedVertically)
            }

        // Delete the saved picture. Assert 1 row was deleted.
        assertThat(this.activity!!.contentResolver.delete(uri!!, null, null)).isEqualTo(1)
        return CaptureResult(
            bitmap,
            rotationAndFlip.first,
            rotationAndFlip.second,
            rotationAndFlip.third,
        )
    }

    /**
     * Records a video and assert the URI exists.
     *
     * <p> Also cleans up the saved video afterwards.
     */
    private fun CameraControllerFragment.assertCanRecordVideo() {
        // Arrange.
        val videoSavedSemaphore = Semaphore(0)
        val videoRecordingSemaphore = Semaphore(0)
        val finalizeRef = AtomicReference<VideoRecordEvent.Finalize?>(null)
        val statusCount = AtomicInteger(0)

        // Act.
        instrumentation.runOnMainSync {
            this.startRecording {
                when (it) {
                    is VideoRecordEvent.Finalize -> {
                        finalizeRef.set(it)
                        // Unblock status wait immediately if recording terminates early.
                        videoRecordingSemaphore.release(RECORDING_COUNT)
                        videoSavedSemaphore.release()
                    }
                    is VideoRecordEvent.Status -> {
                        statusCount.incrementAndGet()
                        videoRecordingSemaphore.release()
                    }
                    is VideoRecordEvent.Start,
                    is VideoRecordEvent.Pause,
                    is VideoRecordEvent.Resume -> {
                        // no op for this test, skip these event now.
                    }
                    else -> {
                        throw IllegalStateException("Unexpected VideoRecordEvent: $it")
                    }
                }
            }
        }

        var stopRequested = false
        try {
            // Wait for status events to proceed recording for a while (or early Finalize).
            val acquiredStatus =
                videoRecordingSemaphore.tryAcquire(
                    RECORDING_COUNT,
                    TIMEOUT_SECONDS,
                    TimeUnit.SECONDS,
                )
            finalizeRef.get()?.let { earlyFinalize ->
                assertWithMessage(
                        "Video recording finalized early with error=${earlyFinalize.error}, " +
                            "cause=${earlyFinalize.cause} (statusCount=${statusCount.get()})"
                    )
                    .that(earlyFinalize.hasError())
                    .isFalse()
            }
            assertWithMessage(
                    "Timed out waiting for $RECORDING_COUNT VideoRecordEvent.Status updates " +
                        "(statusCount=${statusCount.get()}, earlyFinalize=${finalizeRef.get()})"
                )
                .that(acquiredStatus && statusCount.get() >= RECORDING_COUNT)
                .isTrue()

            stopRequested = true
            instrumentation.runOnMainSync { this.stopRecording() }

            // Wait for finalize event to saved file.
            assertWithMessage("Timed out waiting for VideoRecordEvent.Finalize")
                .that(videoSavedSemaphore.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isTrue()
            val finalize = requireNotNull(finalizeRef.get())
            assertWithMessage(
                    "Video recording finalized with error=${finalize.error}, " +
                        "cause=${finalize.cause}"
                )
                .that(finalize.hasError())
                .isFalse()

            // Verify.
            val uri = finalize.outputResults.outputUri
            assertThat(uri).isNotEqualTo(Uri.EMPTY)
            checkFileVideo(uri)
        } finally {
            if (!stopRequested && finalizeRef.get() == null) {
                instrumentation.runOnMainSync { this.stopRecording() }
                videoSavedSemaphore.tryAcquire(5, TimeUnit.SECONDS)
            }
            finalizeRef
                .get()
                ?.outputResults
                ?.outputUri
                ?.takeIf { it != Uri.EMPTY }
                ?.let { uri ->
                    runCatching {
                        if (uri.scheme == ContentResolver.SCHEME_FILE) {
                            uri.path?.let { File(it).delete() }
                        } else {
                            ApplicationProvider.getApplicationContext<Context>()
                                .contentResolver
                                .delete(uri, null, null)
                        }
                    }
                }
        }
    }

    private fun checkFileVideo(uri: Uri) {
        MediaMetadataRetriever().useAndRelease { mediaRetriever ->
            mediaRetriever.setDataSource(ApplicationProvider.getApplicationContext(), uri)
            val hasVideo =
                mediaRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
            assertThat(hasVideo).isEqualTo("yes")
        }
    }

    private fun createFragmentScenario(): FragmentScenario<CameraControllerFragment> {
        return FragmentScenario.launchInContainer(
            CameraControllerFragment::class.java,
            null,
            R.style.AppTheme,
            null,
        )
    }

    private fun FragmentScenario<CameraControllerFragment>.getFragment(): CameraControllerFragment {
        var fragment: CameraControllerFragment? = null
        this.onFragment { newValue: CameraControllerFragment -> fragment = newValue }
        return fragment!!
    }

    private fun CameraControllerFragment.assertPreviewIsStreaming() {
        assertPreviewState(PreviewView.StreamState.STREAMING)
    }

    private fun CameraControllerFragment.assertPreviewIsIdle() {
        assertPreviewState(PreviewView.StreamState.IDLE)
    }

    private fun CameraControllerFragment.assertPreviewState(state: PreviewView.StreamState) {
        val previewStreaming = Semaphore(0)
        instrumentation.runOnMainSync {
            previewView.previewStreamState.observe(this) {
                if (it == state) {
                    previewStreaming.release()
                }
            }
        }
        assertThat(previewStreaming.tryAcquire(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
    }

    private fun CameraControllerFragment.assertAnalysisStreaming(streaming: Boolean) {
        val analysisStreaming = Semaphore(0)
        instrumentation.runOnMainSync { setWrappedAnalyzer { analysisStreaming.release() } }
        // Wait for 2 analysis frames. It's necessary because even after the analyzer is removed on
        // the main thread, there could already be a frame posted on user call back thread. For the
        // default non-blocking mode, the max number of frame posted on user thread at the same
        // time is 1. So we wait for one additional frame to make sure the analyzer has stopped.
        assertThat(analysisStreaming.tryAcquire(2, TIMEOUT_SECONDS, TimeUnit.SECONDS))
            .isEqualTo(streaming)
    }

    private fun assumeObjectCanBeFound(uiSelector: UiSelector): UiObject {
        return try {
            uiDevice.findObject(uiSelector)
        } catch (e: UiObjectNotFoundException) {
            throw AssumptionViolatedException("Ui object can't be found.")
        }
    }

    /** Return value of [CameraControllerFragment.assertCanTakePicture]. */
    private data class CaptureResult(
        val bitmap: Bitmap,
        val rotationDegrees: Int,
        val isFlippedHorizontally: Boolean,
        val isFlippedVertically: Boolean,
    )

    companion object {
        // The right shift needed to get color component from a Int color, in the order of R, G
        // and B.
        private val RGB_SHIFTS = ImmutableList.of(/*R*/ 16, /*G*/ 8, /*B*/ 0)
        private const val COLOR_MASK = 0xFF

        // The minimum luminance for comparing pictures. Arbitrarily chosen.
        private const val MIN_LUMINANCE = 50F

        @JvmField val testCameraRule = CameraUtil.PreTestCamera()

        // In fragment tests, waiting for preview streaming involves the entire end-to-end flow:
        // fragment launch, window transition, view layout traversal, auto-attachment of
        // PreviewView to CameraController, Camera HAL opening, and first frame streaming.
        // On low-end devices (e.g. Redmi 8), this composite flow requires additional headroom
        // beyond camera open alone.
        const val TIMEOUT_SECONDS = 15L
        const val RECORDING_COUNT = 5
        private const val VIEW_READY_CHECK_INTERVAL_MS = 50L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun data() = listOf(arrayOf(Camera2Config::class.simpleName, Camera2Config.defaultConfig()))
    }
}
