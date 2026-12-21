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

@file:Suppress("DEPRECATION")

package androidx.camera.integration.core

import android.content.Context
import android.hardware.camera2.CameraDevice
import androidx.annotation.GuardedBy
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.integration.core.util.StressTestUtil
import androidx.camera.integration.core.util.StressTestUtil.STRESS_TEST_OPERATION_REPEAT_COUNT
import androidx.camera.integration.core.util.StressTestUtil.STRESS_TEST_REPEAT_COUNT
import androidx.camera.integration.core.util.StressTestUtil.createCameraSelectorById
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.testing.impl.CameraUtil
import androidx.camera.testing.impl.CameraUtil.PreTestCameraIdList
import androidx.camera.testing.impl.LabTestRule
import androidx.camera.testing.impl.StressTestRule
import androidx.camera.testing.impl.SurfaceTextureProvider
import androidx.camera.testing.impl.WakelockEmptyActivityRule
import androidx.camera.testing.impl.fakes.FakeLifecycleOwner
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.LargeTest
import androidx.testutils.RepeatRule
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@LargeTest
@RunWith(Parameterized::class)
class OpenCloseCameraStressTest(
    val implName: String,
    val cameraConfig: CameraXConfig,
    val cameraId: String,
) {
    @get:Rule(order = 0) val labTest: LabTestRule = LabTestRule()

    @get:Rule(order = 1) val repeatRule = RepeatRule()

    @get:Rule(order = 2) val wakelockEmptyActivityRule = WakelockEmptyActivityRule()

    @get:Rule(order = 3)
    val useCamera =
        CameraUtil.grantCameraPermissionAndPreTestAndPostTest(PreTestCameraIdList(cameraConfig))

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private lateinit var cameraProvider: ProcessCameraProvider
    private lateinit var camera: Camera
    private lateinit var cameraIdCameraSelector: CameraSelector
    private lateinit var preview: Preview
    private lateinit var imageCapture: ImageCapture
    private lateinit var lifecycleOwner: FakeLifecycleOwner
    private val cameraDeviceStateMonitor = CameraDeviceStateMonitor()

    @Before
    fun setUp(): Unit = runBlocking {
        // Configures the test target config
        ProcessCameraProvider.configureInstance(cameraConfig)
        cameraProvider = ProcessCameraProvider.getInstance(context)[10000, TimeUnit.MILLISECONDS]

        cameraIdCameraSelector = createCameraSelectorById(cameraId)

        camera =
            withContext(Dispatchers.Main) {
                lifecycleOwner = FakeLifecycleOwner()
                lifecycleOwner.startAndResume()
                cameraProvider.bindToLifecycle(lifecycleOwner, cameraIdCameraSelector)
            }

        preview = createPreviewWithDeviceStateMonitor(cameraDeviceStateMonitor)
        withContext(Dispatchers.Main) {
            preview.surfaceProvider = SurfaceTextureProvider.createSurfaceTextureProvider()
        }
        imageCapture = ImageCapture.Builder().build()
    }

    @After
    fun cleanUp() {
        if (::cameraProvider.isInitialized) {
            cameraProvider.shutdownAsync()[10000, TimeUnit.MILLISECONDS]
        }
    }

    companion object {
        @ClassRule @JvmField val stressTest = StressTestRule()

        private const val CAMERA_OPEN_TIMEOUT_MS = 3000L
        private const val CAMERA_CLOSE_TIMEOUT_MS = 5000L

        @JvmStatic
        @Parameterized.Parameters(name = "config = {0}, cameraId = {2}")
        fun data() = StressTestUtil.getAllCameraXConfigCameraIdCombinations()
    }

    @LabTestRule.LabTestOnly
    @Test
    @RepeatRule.Repeat(times = STRESS_TEST_REPEAT_COUNT)
    fun openCloseCameraStressTest_withPreviewImageCapture(): Unit = runBlocking {
        bindUseCase_unbindAll_toCheckCameraState_repeatedly(
            preview,
            imageCapture,
            cameraDeviceStateMonitor = cameraDeviceStateMonitor,
        )
    }

    @LabTestRule.LabTestOnly
    @Test
    @RepeatRule.Repeat(times = STRESS_TEST_REPEAT_COUNT)
    fun openCloseCameraStressTest_withPreviewImageCaptureImageAnalysis(): Unit = runBlocking {
        val imageAnalysis = ImageAnalysis.Builder().build()
        assumeTrue(camera.isUseCasesCombinationSupported(preview, imageCapture, imageAnalysis))
        bindUseCase_unbindAll_toCheckCameraState_repeatedly(
            preview,
            imageCapture,
            imageAnalysis = imageAnalysis,
            cameraDeviceStateMonitor = cameraDeviceStateMonitor,
        )
    }

    @LabTestRule.LabTestOnly
    @Test
    @RepeatRule.Repeat(times = STRESS_TEST_REPEAT_COUNT)
    fun openCloseCameraStressTest_withPreviewVideoCapture(): Unit = runBlocking {
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
        bindUseCase_unbindAll_toCheckCameraState_repeatedly(
            preview,
            videoCapture = videoCapture,
            cameraDeviceStateMonitor = cameraDeviceStateMonitor,
        )
    }

    @LabTestRule.LabTestOnly
    @Test
    @RepeatRule.Repeat(times = STRESS_TEST_REPEAT_COUNT)
    fun openCloseCameraStressTest_withPreviewVideoCaptureImageCapture(): Unit = runBlocking {
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
        assumeTrue(camera.isUseCasesCombinationSupported(preview, videoCapture, imageCapture))
        bindUseCase_unbindAll_toCheckCameraState_repeatedly(
            preview,
            videoCapture = videoCapture,
            imageCapture = imageCapture,
            cameraDeviceStateMonitor = cameraDeviceStateMonitor,
        )
    }

    @LabTestRule.LabTestOnly
    @Test
    @RepeatRule.Repeat(times = STRESS_TEST_REPEAT_COUNT)
    fun openCloseCameraStressTest_withPreviewVideoCaptureImageAnalysis(): Unit = runBlocking {
        val videoCapture = VideoCapture.withOutput(Recorder.Builder().build())
        val imageAnalysis = ImageAnalysis.Builder().build()
        assumeTrue(camera.isUseCasesCombinationSupported(preview, videoCapture, imageAnalysis))
        bindUseCase_unbindAll_toCheckCameraState_repeatedly(
            preview,
            videoCapture = videoCapture,
            imageAnalysis = imageAnalysis,
            cameraDeviceStateMonitor = cameraDeviceStateMonitor,
        )
    }

    /**
     * Repeatedly binds use cases, unbind all to check whether the camera can be opened and closed
     * successfully by monitoring the camera state events.
     *
     * <p>This function checks the nullabilities of the input ImageCapture, VideoCapture and
     * ImageAnalysis to determine whether the use cases will be bound together to run the test.
     */
    private fun bindUseCase_unbindAll_toCheckCameraState_repeatedly(
        preview: Preview,
        imageCapture: ImageCapture? = null,
        videoCapture: VideoCapture<Recorder>? = null,
        imageAnalysis: ImageAnalysis? = null,
        cameraDeviceStateMonitor: CameraDeviceStateMonitor,
        repeatCount: Int = STRESS_TEST_OPERATION_REPEAT_COUNT,
    ): Unit = runBlocking {
        for (i in 1..repeatCount) {
            cameraDeviceStateMonitor.reset()

            withContext(Dispatchers.Main) {
                // VideoCapture needs to be recreated everytime until b/212654991 is fixed
                var newVideoCapture: VideoCapture<Recorder>? = null
                videoCapture?.let {
                    newVideoCapture = VideoCapture.withOutput(Recorder.Builder().build())
                }

                // Act: binds use cases
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraIdCameraSelector,
                    *listOfNotNull(preview, imageCapture, newVideoCapture, imageAnalysis)
                        .toTypedArray(),
                )
            }

            // Assert: checks the CameraDevice opened event can be received
            cameraDeviceStateMonitor.awaitCameraOpenedAndAssert()

            // Act: unbinds all use cases
            withContext(Dispatchers.Main) { cameraProvider.unbindAll() }

            // Assert: checks the CameraDevice closed event can be received
            cameraDeviceStateMonitor.awaitCameraClosedAndAssert()
        }
    }

    private fun createPreviewWithDeviceStateMonitor(
        cameraDeviceStateMonitor: CameraDeviceStateMonitor
    ): Preview {
        val builder = Preview.Builder()
        Camera2Interop.Extender(builder).setDeviceStateCallback(cameraDeviceStateMonitor)
        return builder.build()
    }

    private class CameraDeviceStateMonitor : CameraDevice.StateCallback() {
        private val lock = Any()
        @GuardedBy("lock") private var openCameraLatch = CountDownLatch(1)
        @GuardedBy("lock") private var closeCameraLatch = CountDownLatch(1)
        @GuardedBy("lock") private var openedDevice: CameraDevice? = null

        override fun onOpened(camera: CameraDevice) {
            synchronized(lock) {
                openedDevice = camera
                if (closeCameraLatch.count == 0L) {
                    closeCameraLatch = CountDownLatch(1)
                }
                openCameraLatch.countDown()
            }
        }

        override fun onClosed(camera: CameraDevice) {
            synchronized(lock) {
                // Only count close events for the CameraDevice that actually opened in this
                // iteration; failed open attempts (e.g. ERROR_CAMERA_IN_USE retries) also deliver
                // onClosed() for the unopened device and must not satisfy closeCameraLatch early.
                if (camera === openedDevice) {
                    openedDevice = null
                    closeCameraLatch.countDown()
                }
            }
        }

        override fun onDisconnected(camera: CameraDevice) {
            // No op.
        }

        override fun onError(camera: CameraDevice, error: Int) {
            // No op.
        }

        fun reset() {
            synchronized(lock) {
                openCameraLatch = CountDownLatch(1)
                closeCameraLatch = CountDownLatch(1)
                openedDevice = null
            }
        }

        fun awaitCameraOpenedAndAssert() {
            val latch = synchronized(lock) { openCameraLatch }
            assertThat(latch.await(CAMERA_OPEN_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        }

        fun awaitCameraClosedAndAssert() {
            val latch = synchronized(lock) { closeCameraLatch }
            assertThat(latch.await(CAMERA_CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        }
    }
}
