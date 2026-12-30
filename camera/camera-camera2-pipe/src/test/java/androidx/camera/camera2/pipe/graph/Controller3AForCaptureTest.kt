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

@file:OptIn(ExperimentalCoroutinesApi::class)

package androidx.camera.camera2.pipe.graph

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.RequestNumber
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class Controller3AForCaptureTest {
    private val graphTestContext = GraphTestContext()
    private val graphState3A = GraphState3A()
    private val graphProcessor = graphTestContext.graphProcessor
    private val captureSequenceProcessor = graphTestContext.captureSequenceProcessor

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
    fun testLock3AForCaptureFailsImmediatelyWithoutRepeatingRequest() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )
        val result = controller3A.lock3AForCapture()
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
    }

    @Test
    fun testLock3AForCapture_when3aModesOn() = runTest {
        val result = controller3A.lock3AForCapture()
        assertThat(result.isCompleted).isFalse()

        val on3aModesResultMetadata =
            mapOf(
                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
            )

        // Since requirement is to trigger both AF and AE precapture metering. The result of
        // lock3AForCapture call will complete once AE and AF have reached their desired states. In
        // this response i.e cameraResponse1, AF is still scanning so the result won't be complete.
        val cameraResponse = async {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        )
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // One we are notified that the AE and AF are in the desired states, the result of
        // lock3AForCapture call will complete.
        launch {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        )
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AF and AE precapture metering.
        assertCorrectCaptureSequenceInLock3AForCapture()
    }

    @Test
    fun testLock3AForCapture_whenWaitingForAwb() = runTest {
        val result = controller3A.lock3AForCapture(waitForAwb = true)
        assertThat(result.isCompleted).isFalse()

        val on3aModesResultMetadata =
            mapOf(
                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
            )

        // AF/AE completed, but AWB still ongoing so result will be incomplete
        val cameraResponse = async {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                        )
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // One we are notified that the AE and AF are in the desired states, the result of
        // lock3AForCapture call will complete.
        launch {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                        )
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AF and AE precapture metering.
        assertCorrectCaptureSequenceInLock3AForCapture()
    }

    @Test
    fun testLock3AForCapture_when3aModesAreOff() = runTest {
        val result = controller3A.lock3AForCapture()
        assertThat(result.isCompleted).isFalse()

        val off3aModesResultMetadata =
            mapOf(
                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_OFF,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_OFF,
                CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_OFF,
            )

        // Since the 3A modes are off, the result of lock3AForCapture call will complete without
        // waiting to be converged.
        launch {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    off3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        )
            )
        }

        val result3A = result.await()
        assertThat(result.isCompleted).isTrue()

        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AF and AE precapture metering.
        assertCorrectCaptureSequenceInLock3AForCapture()
    }

    @Test
    fun testLock3AForCapture_withPartialResult_whenAFModeIsMissing() = runTest {
        // Arrange
        val result = controller3A.lock3AForCapture()
        assertThat(result.isCompleted).isFalse()

        // Act
        // Simulate a partial result where AF mode is missing
        val cameraResponse = async {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                        CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                    )
            )
        }

        // Assert: the result of lock3AForCapture call will not complete when a partial result
        // without AF mode
        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()
    }

    @Test
    fun testLock3AForCapture_withPartialResult_when3AAreConverged() = runTest {
        // Arrange
        val result = controller3A.lock3AForCapture()
        assertThat(result.isCompleted).isFalse()

        // Act
        // Simulate a partial result with all required modes and converged states
        listener3A.sendPartialCaptureResult(
            resultMetadata =
                mapOf(
                    CaptureResult.CONTROL_AF_MODE to
                        CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                    CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                )
        )

        // Assert
        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AF and AE precapture metering.
        assertCorrectCaptureSequenceInLock3AForCapture()
    }

    @Test
    fun testLock3AForCapture_withoutAfTrigger_whenAfModeContinuousPicture() = runTest {
        val result = controller3A.lock3AForCapture(triggerAf = false)
        assertThat(result.isCompleted).isFalse()

        val on3aModesResultMetadata =
            mapOf(
                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
            )

        // In this response, AF is still scanning so the result won't be complete.
        val cameraResponse = async {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN
                        )
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // One we are notified that AF and AE are in the desired states, the result will complete.
        launch {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        )
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AE precapture metering, but not AF.
        assertCorrectCaptureSequenceInLock3AForCapture(false)
    }

    @Test
    fun testLock3AForCapture_withoutAfTrigger_whenAfModeAuto() = runTest {
        val result = controller3A.lock3AForCapture(triggerAf = false)
        assertThat(result.isCompleted).isFalse()

        val on3aModesResultMetadata =
            mapOf(
                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_AUTO,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
            )

        // In this response, AF is still scanning so the result won't be complete.
        val cameraResponse = async {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_INACTIVE,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        )
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // Since AF mode is AUTO and AF is not triggered, the result will complete without AF
        // convergence.
        launch {
            listener3A.sendPartialCaptureResult(
                resultMetadata =
                    on3aModesResultMetadata +
                        mapOf(
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_INACTIVE,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        )
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by lock3AForCapture call.
        // There should be a request to trigger AE precapture metering, but not AF.
        assertCorrectCaptureSequenceInLock3AForCapture(false)
    }

    @Test
    fun testCustomizedExitCondition_lock3AForCaptureWithoutAeState() = runTest {
        // Arrange, prepare customized locked conditions which allow an empty AE/AF state.
        val lockCondition: (FrameMetadata) -> Boolean = lockCondition@{ frameMetadata ->
            val aeUnlocked =
                frameMetadata[CaptureResult.CONTROL_AE_STATE]?.let {
                    listOf(
                            CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED,
                            CaptureResult.CONTROL_AE_STATE_LOCKED,
                        )
                        .contains(it)
                } ?: true

            val afUnlocked =
                frameMetadata[CaptureResult.CONTROL_AF_STATE]?.let {
                    listOf(
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
                        )
                        .contains(it)
                } ?: true

            return@lockCondition aeUnlocked && afUnlocked
        }
        val result = controller3A.lock3AForCapture(lockedCondition = lockCondition)
        assertThat(result.isCompleted).isFalse()

        // Simulate repeatedly invoke the scanning state.
        val repeatingJob = async {
            var frameNumber = 100L
            while (frameNumber < 110L) {
                listener3A.onRequestSequenceCreated(
                    FakeRequestMetadata(requestNumber = RequestNumber(1))
                )
                listener3A.onPartialCaptureResult(
                    FakeRequestMetadata(requestNumber = RequestNumber(1)),
                    CameraFrameNumber(frameNumber),
                    FakeFrameMetadata(
                        frameNumber = CameraFrameNumber(frameNumber++),
                        resultMetadata =
                            mapOf(
                                CaptureResult.CONTROL_AF_STATE to
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }
        repeatingJob.await()
        assertThat(result.isCompleted).isFalse()

        // Act, simulate the locked result without AE state.
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(120L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(120L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    ),
            ),
        )

        // Assert, task should be completed with Status.Ok
        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testUnlock3APostCapture() {
        testUnlock3APostCapture(cancelAf = true)
    }

    @Test
    fun testUnlock3APostCapture_whenAfNotTriggered() {
        testUnlock3APostCapture(cancelAf = false)
    }

    private fun testUnlock3APostCapture(cancelAf: Boolean) = runTest {
        val result = controller3A.unlock3APostCapture(cancelAf)
        assertThat(result.isCompleted).isFalse()

        // In this response i.e cameraResponse1, AF is still scanning so the result won't be
        // complete if AF cancellation is required.
        val cameraResponse = async {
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
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        ),
                ),
            )
        }

        cameraResponse.await()
        if (cancelAf) {
            assertThat(result.isCompleted).isFalse()
        } else {
            assertThat(result.isCompleted).isTrue()
        }

        // Once we are notified that the AF is in unlocked state, the result of unlock3APostCapture
        // call will complete. For AE we don't need to to check for a specific state, receiving the
        // capture result corresponding to the submitted request suffices.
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
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // We now check if the correct sequence of requests were submitted by unlock3APostCapture
        // call. There should be a request to cancel AF and AE precapture metering
        val event1 = captureSequenceProcessor.nextEvent()
        if (cancelAf) {
            assertThat(event1.requiredParameters)
                .containsEntry(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
                )
        }
        assertThat(event1.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_CANCEL,
            )
    }

    private fun assertCorrectCaptureSequenceInLock3AForCapture(isAfTriggered: Boolean = true) {
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER]).apply {
            if (isAfTriggered) {
                isEqualTo(CaptureRequest.CONTROL_AF_TRIGGER_START)
            } else {
                isNotEqualTo(CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            }
        }
        assertThat(event1.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START,
            )
    }

    companion object {
        // The time duration in milliseconds between two frame results.
        private val FRAME_RATE = 33.milliseconds
    }
}

private fun Listener3A.sendPartialCaptureResult(
    requestNumber: Long = 1L,
    frameNumber: Long = 101L,
    resultMetadata: Map<CaptureResult.Key<*>, Any?>,
) {
    onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(requestNumber)))
    onPartialCaptureResult(
        FakeRequestMetadata(requestNumber = RequestNumber(requestNumber)),
        CameraFrameNumber(frameNumber),
        FakeFrameMetadata(frameNumber = CameraFrameNumber(101L), resultMetadata = resultMetadata),
    )
}
