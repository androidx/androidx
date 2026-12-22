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

package androidx.camera.integration.uiwidgets.rotations

import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Logger
import androidx.camera.integration.uiwidgets.R
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.AndroidUtil
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CoreAppTestUtil
import androidx.camera.testing.impl.RequireForegroundRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import androidx.testutils.withActivity
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.Closeable
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.AssumptionViolatedException
import org.junit.BeforeClass
import org.junit.Rule

/**
 * Base class for rotation image capture tests.
 *
 * The flow of the tests is:
 * - Launch the activity
 * - Wait fo the camera to be set up
 * - Rotate
 * - Wait a couple of frames
 * - Take a picture
 * - Wait for the image capture callback
 * - Verify the picture's rotation or resolution
 */
abstract class ImageCaptureBaseTest<A : CameraActivity> {

    @get:Rule(order = 0)
    val postTestCameraAvailability =
        CameraUtil.PostTestCameraAvailability(
            listOf(CameraSelector.LENS_FACING_BACK, CameraSelector.LENS_FACING_FRONT)
        )

    @get:Rule(order = 1)
    val requireForegroundRule = RequireForegroundRule {
        // TODO(b/147448711, b/539514196) Cuttlefish and API 24 emulators have issues handling
        //  rotation.
        assumeFalse(
            "Cuttlefish does not correctly handle rotating. Unable to test.",
            Build.MODEL.contains("Cuttlefish"),
        )
        assumeFalse(
            "API 24 emulators do not correctly handle image capture rotation. Unable to test.",
            AndroidUtil.isEmulator(24),
        )
        assumeFalse(
            "Known issue on this device. Please see b/199115443",
            Build.MODEL.contains("k61v1_basic_ref"),
        )

        CoreAppTestUtil.assumeCompatibleDevice()
    }

    @get:Rule(order = 2)
    val useCameraRule =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(
            testCameraRule,
            CameraUtil.PreTestCameraIdList(Camera2Config.defaultConfig()),
            /* postTestCameraAvailability= */ null,
        )

    @get:Rule(order = 3)
    val cameraActivityRules: GrantPermissionRule =
        GrantPermissionRule.grant(*CameraActivity.PERMISSIONS)

    protected lateinit var device: UiDevice

    protected fun setUp(lensFacing: Int) {
        assumeTrue(CameraUtil.hasCameraWithLensFacing(lensFacing))

        // Create pictures folder if it doesn't exist on the device. If this fails, abort test.
        assumeTrue("Failed to create pictures directory", createPicturesFolder())

        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

        requireForegroundRule.deferCleanup {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val cameraProvider = ProcessCameraProvider.getInstance(context)[10, TimeUnit.SECONDS]
            cameraProvider.shutdownAsync()[10, TimeUnit.SECONDS]
        }
    }

    protected fun tearDown(): Unit = runBlocking {
        // No-op for now.
    }

    @Suppress("DEPRECATION")
    private fun createPicturesFolder(): Boolean {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        if (folder.exists()) {
            return true
        }
        return folder.mkdir()
    }

    /**
     * Pre-warms and holds an unstable [ContentProviderClient] for [MediaStore] so the provider
     * process stays published and pinned above cached LMK importance across camera bring-up and
     * capture (b/583413692; library-side error mapping is covered separately in b/583425305).
     */
    protected fun acquireWarmMediaProviderClient(): ContentProviderClient {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        repeat(2) { attempt ->
            val client = resolver.acquireUnstableContentProviderClient(MediaStore.AUTHORITY)
            if (client == null) {
                Logger.w(LOG_TAG, "MediaProvider not published (attempt ${attempt + 1})")
                return@repeat
            }
            try {
                val cursor =
                    client.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.MediaColumns._ID),
                        "${MediaStore.MediaColumns._ID} = -1",
                        null,
                        null,
                    )
                if (cursor != null) {
                    cursor.close()
                    return client
                }
                Logger.w(
                    LOG_TAG,
                    "MediaProvider warm-up query returned null cursor (attempt ${attempt + 1})",
                )
                client.close()
            } catch (e: Exception) {
                Logger.w(
                    LOG_TAG,
                    "MediaProvider warm-up query failed (attempt ${attempt + 1})",
                    e,
                )
                client.close()
            }
        }
        throw AssumptionViolatedException(
            "MediaProvider failed to publish before camera launch (b/583413692)"
        )
    }

    protected inline fun <reified A : CameraActivity> verifyRotation(
        lensFacing: Int,
        captureMode: Int,
        rotate: ActivityScenario<A>.() -> Unit,
    ) {
        val mediaProviderClient =
            if (captureMode == CameraActivity.IMAGE_CAPTURE_MODE_MEDIA_STORE) {
                acquireWarmMediaProviderClient()
            } else {
                null
            }
        try {
            val activityScenario: ActivityScenario<A> = launchActivity(lensFacing, captureMode)
            activityScenario.useAndCatchFinallyException { scenario ->

                // Wait until the camera is set up and analysis starts receiving frames
                scenario.waitOnCameraFrames()

                // Rotate
                rotate(scenario)

                // Reset received camera frames count
                scenario.resetFramesCount()

                // Wait a couple of frames after rotation
                scenario.waitOnCameraFrames()

                // Take picture
                scenario.onActivity {
                    val view = it.findViewById<View>(R.id.previewView)
                    view.performClick()
                }

                // Wait until a picture is taken and the capture callback is invoked
                val captureDone = scenario.withActivity { mCaptureDone }
                assertThat(captureDone.tryAcquire(TIMEOUT, TimeUnit.SECONDS)).isTrue()

                try {
                    var captureError: ImageCaptureException? = null
                    scenario.onActivity { captureError = it.mCaptureError }
                    assertWithMessage(
                            "Image capture failed (captureMode=$captureMode, " +
                                "errorCode=${captureError?.imageCaptureError}, " +
                                "cause=${captureError?.cause})"
                        )
                        .that(captureError)
                        .isNull()

                    // If the camera HAL doesn't rotate the image, the captured image should contain
                    // a rotation that's equal to the sensor rotation relative to target rotation
                    val (sensorToTargetRotation, imageRotationDegrees) =
                        scenario.withActivity {
                            Pair(
                                getSensorRotationRelativeToCaptureTargetRotation(),
                                mCaptureResult?.getRotation(),
                            )
                        }
                    val areRotationsEqual = sensorToTargetRotation == imageRotationDegrees

                    // If the camera HAL did rotate the image, verifying the image's rotation isn't
                    // possible, so we make sure the image has the correct orientation/resolution.
                    val (expectedResolution, imageSize) =
                        scenario.withActivity {
                            Pair(getCaptureResolution(), mCaptureResult?.getResolution())
                        }
                    val areResolutionsEqual = expectedResolution == imageSize

                    assertWithMessage(
                            "The captured image rotation degrees [$imageRotationDegrees] was " +
                                "expected to be equal to [$sensorToTargetRotation], or the " +
                                "captured image's resolution [$imageSize] was expected to be " +
                                "equal to [$expectedResolution]"
                        )
                        .that(areRotationsEqual || areResolutionsEqual)
                        .isTrue()

                    assertWithMessage(
                            "The captured image's resolution " +
                                "[$imageSize] was expected to be equal to [$expectedResolution]"
                        )
                        .that(expectedResolution.height * expectedResolution.width)
                        .isEqualTo(imageSize!!.height * imageSize.width)
                } finally {
                    // Delete captured image
                    runCatching { scenario.withActivity { mCaptureResult?.delete() ?: Unit } }
                        .onFailure { Logger.w(LOG_TAG, "Failed to delete captured image", it) }
                }
            }
        } finally {
            mediaProviderClient?.close()
        }
    }

    protected inline fun <reified A : CameraActivity> launchActivity(
        lensFacing: Int,
        captureMode: Int,
    ): ActivityScenario<A> {
        val intent =
            Intent(ApplicationProvider.getApplicationContext(), A::class.java).apply {
                putExtra(CameraActivity.KEY_LENS_FACING, lensFacing)
                putExtra(CameraActivity.KEY_IMAGE_CAPTURE_MODE, captureMode)
            }
        return ActivityScenario.launch<A>(intent)
    }

    protected inline fun <reified A : CameraActivity> ActivityScenario<A>.waitOnCameraFrames() {
        val analysisRunning = withActivity { mAnalysisRunning }
        Logger.w(
            LOG_TAG,
            "Starting to wait for image analysis frames on thread [${Thread.currentThread().name}]",
        )
        assertWithMessage("Timed out waiting on image analysis frames on $analysisRunning")
            .that(analysisRunning.tryAcquire(IMAGES_COUNT, TIMEOUT, TimeUnit.SECONDS))
            .isTrue()
        Logger.w(
            LOG_TAG,
            "No longer waiting for image analysis frames on thread [${Thread.currentThread().name}]",
        )
    }

    protected inline fun <reified A : CameraActivity> ActivityScenario<A>.resetFramesCount() {
        withActivity { mAnalysisRunning.drainPermits() }
    }

    /**
     * This function is similar to [kotlin.io.use] with additional handling for a known issue in
     * older Android frameworks (bug b/316566763). This issue can cause the close() method of an
     * ActivityScenario to throw an exception.
     *
     * Since the closing steps are already at the end of your test and device upgrades are
     * unavailable, this function uses a try-catch block to suppress the exception and reduce test
     * noise.
     */
    inline fun <T : Closeable?, R> T.useAndCatchFinallyException(block: (T) -> R): R {
        try {
            return block(this)
        } finally {
            when {
                this == null -> {}
                else ->
                    try {
                        close()
                    } catch (e: Throwable) {
                        Logger.w(LOG_TAG, "Exception in close()", e)
                    }
            }
        }
    }

    companion object {
        const val LOG_TAG = "ImageCaptureBaseTest"
        protected const val IMAGES_COUNT = 30
        protected const val TIMEOUT = 20L
        @JvmStatic
        protected val captureModes =
            arrayOf(
                CameraActivity.IMAGE_CAPTURE_MODE_IN_MEMORY,
                CameraActivity.IMAGE_CAPTURE_MODE_FILE,
                CameraActivity.IMAGE_CAPTURE_MODE_OUTPUT_STREAM,
                CameraActivity.IMAGE_CAPTURE_MODE_MEDIA_STORE,
            )

        @JvmStatic
        protected val lensFacingList =
            arrayOf(
                CameraSelector.LENS_FACING_BACK,
                CameraSelector.LENS_FACING_FRONT,
                CameraSelector.LENS_FACING_EXTERNAL,
            )

        @JvmStatic lateinit var testCameraRule: CameraUtil.PreTestCamera

        @BeforeClass
        @JvmStatic
        fun classSetup() {
            testCameraRule = CameraUtil.PreTestCamera()
        }
    }
}
