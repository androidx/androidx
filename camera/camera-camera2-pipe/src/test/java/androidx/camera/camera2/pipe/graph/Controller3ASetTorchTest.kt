/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.camera.camera2.pipe.graph

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
import android.hardware.camera2.CaptureResult
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.RequestNumber
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
internal class Controller3ASetTorchTest {
    private val graphTestContext = GraphTestContext()
    private val graphState3A = GraphState3A()
    private val graphProcessor = graphTestContext.graphProcessor
    private val listener3A = Listener3A()
    private val controller3A =
        Controller3A(
            graphProcessor,
            FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
            graphState3A,
            listener3A,
        )

    @After
    fun teardown() {
        graphTestContext.close()
    }

    @Test
    fun setTorchOn_withoutRepeatingRequest_failsImmediatelyWithNoGraphStateChange() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )
        val result = controller3A.setTorchOn()
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A2.current.flashMode).isEqualTo(FlashMode.TORCH)
    }

    @Test
    fun setTorchOff_withoutRepeatingRequest_failsImmediatelyWithNoGraphStateChange() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )
        val result = controller3A.setTorchOff()
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A2.current.flashMode).isEqualTo(FlashMode.OFF)
    }

    @Test
    fun setTorchOn_withoutFlashUnit_failsImmediatelyWithNoGraphStateChange() = runTest {
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.FLASH_INFO_AVAILABLE to false),
                ),
                graphState3A2,
                listener3A,
            )

        val result = controller3A.setTorchOn()

        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A2.current.aeMode).isNull()
        assertThat(graphState3A2.current.flashMode).isNull()
    }

    @Test
    fun setTorchOn_updatesGraphStateWithAeModeOnAndFlashModeTorch() = runTest {
        controller3A.setTorchOn()
        assertThat(graphState3A.current.aeMode!!.value).isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON)
        assertThat(graphState3A.current.flashMode!!.value)
            .isEqualTo(CaptureRequest.FLASH_MODE_TORCH)
    }

    @Test
    fun setTorchOn_noCaptureResultProvided_resultIncomplete() = runTest {
        val result = controller3A.setTorchOn()
        assertThat(result.isCompleted).isFalse()
    }

    @Test
    fun setTorchOn_captureResultProvidedWithAeOnAndFlashTorch_returnsOkResult() = runTest {
        val result = controller3A.setTorchOn()

        launch {
            listener3A.onRequestSequenceCreated(
                FakeRequestMetadata(requestNumber = RequestNumber(1))
            )
            listener3A.onPartialCaptureResult(
                FakeRequestMetadata(requestNumber = RequestNumber(1)),
                CameraFrameNumber(101L),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(101L),
                    resultMetadata =
                        mapOf(
                            CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                            CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun setTorchOn_captureResultProvidedWithOnlyFlashTorch_resultIncomplete() = runTest {
        val result = controller3A.setTorchOn()

        launch {
            listener3A.onRequestSequenceCreated(
                FakeRequestMetadata(requestNumber = RequestNumber(1))
            )
            listener3A.onPartialCaptureResult(
                FakeRequestMetadata(requestNumber = RequestNumber(1)),
                CameraFrameNumber(101L),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(101L),
                    resultMetadata =
                        mapOf(CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH),
                ),
            )
        }
            .join()

        assertThat(result.isCompleted).isFalse()
    }

    @Test
    fun setTorchOff_updatesGraphStateWithFlashModeOff() = runTest {
        controller3A.setTorchOff()
        assertThat(graphState3A.current.flashMode!!.value).isEqualTo(CaptureRequest.FLASH_MODE_OFF)
    }

    @Test
    fun setTorchOffWithoutAeMode_graphStateAeModeStaysNull() = runTest {
        controller3A.setTorchOff()
        assertThat(graphState3A.current.aeMode?.value).isNull() // null is default value here
    }

    @Test
    fun setTorchOffWithAutoFlashAeMode_graphStateAeModeUpdatedToAutoFlash() = runTest {
        controller3A.setTorchOff(aeMode = AeMode.ON_AUTO_FLASH)
        assertThat(graphState3A.current.aeMode?.value).isEqualTo(CONTROL_AE_MODE_ON_AUTO_FLASH)
    }

    @Test
    fun setTorchOff_noCaptureResultWithUpdatedStates_resultIncomplete() = runTest {
        val result = controller3A.setTorchOff()
        assertThat(result.isCompleted).isFalse()
    }

    @Test
    fun setTorchOffWithoutAeMode_captureResultProvidedWithFlashOff_returnsOkResult() = runTest {
        val result = controller3A.setTorchOff()

        launch {
            listener3A.onRequestSequenceCreated(
                FakeRequestMetadata(requestNumber = RequestNumber(1))
            )
            listener3A.onPartialCaptureResult(
                FakeRequestMetadata(requestNumber = RequestNumber(1)),
                CameraFrameNumber(101L),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(101L),
                    resultMetadata =
                        mapOf(CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_OFF),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun setTorchOffWithAutoFlashAe_captureResultProvidedWithOnlyFlashOff_resultIncomplete() =
        runTest {
            val result = controller3A.setTorchOff(aeMode = AeMode.ON_AUTO_FLASH)

            launch {
                listener3A.onRequestSequenceCreated(
                    FakeRequestMetadata(requestNumber = RequestNumber(1))
                )
                listener3A.onPartialCaptureResult(
                    FakeRequestMetadata(requestNumber = RequestNumber(1)),
                    CameraFrameNumber(101L),
                    FakeFrameMetadata(
                        frameNumber = CameraFrameNumber(101L),
                        resultMetadata =
                            mapOf(CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_OFF),
                    ),
                )
            }
                .join()

            assertThat(result.isCompleted).isFalse()
        }

    @Test
    fun setTorchOffWithAutoFlashAe_captureResultProvidedWithAutoAeAndFlashOff_returnsOkResult() =
        runTest {
            val result = controller3A.setTorchOff(aeMode = AeMode.ON_AUTO_FLASH)

            launch {
                listener3A.onRequestSequenceCreated(
                    FakeRequestMetadata(requestNumber = RequestNumber(1))
                )
                listener3A.onPartialCaptureResult(
                    FakeRequestMetadata(requestNumber = RequestNumber(1)),
                    CameraFrameNumber(101L),
                    FakeFrameMetadata(
                        frameNumber = CameraFrameNumber(101L),
                        resultMetadata =
                            mapOf(
                                CaptureResult.CONTROL_AE_MODE to
                                    CaptureResult.CONTROL_AE_MODE_ON_AUTO_FLASH,
                                CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_OFF,
                            ),
                    ),
                )
            }
            val result3A = result.await()
            assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
            assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        }

    @Test
    fun setTorchOn_graphStateAlreadyAeOffSoNoChangeNeeded_aeModeUnchangedButFlashChangedToTorch() =
        runTest {
            graphState3A.update(aeMode = AeMode.OFF)

            controller3A.setTorchOn()
            assertThat(graphState3A.current.aeMode!!.value)
                .isEqualTo(CaptureRequest.CONTROL_AE_MODE_OFF)
            assertThat(graphState3A.current.flashMode!!.value)
                .isEqualTo(CaptureRequest.FLASH_MODE_TORCH)
        }

    @Test
    fun setTorchOnWithGraphStateAlreadyAeOff_captureResultProvidedWithFlashTorch_returnsOkResult() =
        runTest {
            graphState3A.update(aeMode = AeMode.OFF)

            val result = controller3A.setTorchOn()

            launch {
                listener3A.onRequestSequenceCreated(
                    FakeRequestMetadata(requestNumber = RequestNumber(1))
                )
                listener3A.onPartialCaptureResult(
                    FakeRequestMetadata(requestNumber = RequestNumber(1)),
                    CameraFrameNumber(101L),
                    FakeFrameMetadata(
                        frameNumber = CameraFrameNumber(101L),
                        resultMetadata =
                            mapOf(CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH),
                    ),
                )
            }
            val result3A = result.await()
            assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
            assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        }

    @Test
    fun setTorchOn_whenFlashModeNeverMatches_reachesDefaultFrameLimit() = runTest {
        val result = controller3A.setTorchOn()
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        for (frame in 100L..160L) {
            listener3A.onPartialCaptureResult(
                requestMetadata,
                CameraFrameNumber(frame),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(frame),
                    resultMetadata =
                        mapOf(
                            CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                            CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_OFF,
                        ),
                ),
            )
            assertThat(result.isCompleted).isFalse()
        }

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(161L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(161L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                        CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_OFF,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(161L)
    }

    @Test
    fun setTorchOff_whenFlashModeNeverMatches_reachesDefaultTimeLimit() = runTest {
        val result = controller3A.setTorchOff()
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH,
                        CaptureResult.SENSOR_TIMESTAMP to 1_000_000_000L,
                    ),
            ),
        )
        assertThat(result.isCompleted).isFalse()

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH,
                        CaptureResult.SENSOR_TIMESTAMP to 4_000_000_001L,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(101L)
    }
}
