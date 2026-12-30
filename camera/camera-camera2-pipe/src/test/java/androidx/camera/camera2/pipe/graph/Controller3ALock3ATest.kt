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
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.util.Log as AndroidLog
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.FrameMetadata
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestNumber
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.testing.EmulatorDeviceTemplate
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isCapture
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRepeating
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requests
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
internal class Controller3ALock3ATest {
    private val graphTestContext = GraphTestContext()
    private val graphState3A = GraphState3A()
    private val graphProcessor = graphTestContext.graphProcessor
    private val captureSequenceProcessor = graphTestContext.captureSequenceProcessor

    private val listener3A = Listener3A()
    private val fakeMetadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val controller3A = Controller3A(graphProcessor, fakeMetadata, graphState3A, listener3A)

    @After
    fun teardown() {
        graphTestContext.close()
        ShadowLog.clear()
    }

    @Test
    fun testLock3AFailsImmediatelyWithoutRepeatingRequest() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A = GraphState3A()
        val controller3A = Controller3A(graphProcessor2, fakeMetadata, graphState3A, listener3A)
        val result =
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                aeRegions = listOf(MeteringRectangle(0, 0, 100, 200, 10)),
            )
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A.current.aeRegions).isNotNull()
        assertThat(graphState3A.current.aeRegions)
            .containsExactly(MeteringRectangle(0, 0, 100, 200, 10))
    }

    @Test
    fun testAfImmediateAeImmediate() = runTest {
        val result =
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()

        // Since requirement of to lock both AE and AF immediately, the requests to lock AE and AF
        // are sent right away. The result of lock3A call will complete once AE and AF have reached
        // their desired states. In this response i.e cameraResponse1, AF is still scanning so the
        // result won't be complete.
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
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // Once we are notified that the AE and AF are in locked state, the result of lock3A call
        // will complete.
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
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // We not check if the correct sequence of requests were submitted by lock3A call. The
        // request should be a repeating request to lock AE.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // The second request should be a single request to lock AF.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event2.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
    }

    @Test
    fun testAfImmediateAeAfterCurrentScan() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())

        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                aeLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        // Launch a task to repeatedly invoke a given capture result.
        globalScope.launch {
            while (true) {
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
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        // Result of lock3A call shouldn't be complete yet since the AE and AF are not locked yet.
        assertThat(result.isCompleted).isFalse()

        // One repeating request to reset the current 3A parameters and start monitoring.
        captureSequenceProcessor.nextEvent()

        // Check the correctness of the requests submitted by lock3A.
        // One repeating request was sent to monitor the state of AE to get converged.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isRepeating).isTrue()

        // Once AE is converged, another repeating request is sent to lock AE.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // A single request to lock AF must have been used as well.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        globalScope.cancel()
    }

    @Test
    fun testAfImmediateAeAfterNewScan() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())

        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        globalScope.launch {
            while (true) {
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
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // For a new AE scan we first send a request to unlock AE just in case it was
        // previously or internally locked.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // There should be one more request to lock AE after new scan is done.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // And one request to lock AF.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        globalScope.cancel()
    }

    @Test
    fun testAfAfterCurrentScanAeImmediate() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())

        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        globalScope.launch {
            while (true) {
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // One repeating request to reset the current 3A parameters and start monitoring.
        captureSequenceProcessor.nextEvent()

        // There should be one request to monitor AF to finish its scan to be converged.
        captureSequenceProcessor.nextEvent()

        // One request to lock AE
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // And one request to lock AF.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        globalScope.cancel()
    }

    @Test
    fun testAfAfterNewScanScanAeImmediate() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())

        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        globalScope.launch {
            while (true) {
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // One request to cancel AF to start a new scan.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isCapture).isTrue()
        assertThat(event1.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )

        // There should be one request to monitor AF to finish its scan.
        captureSequenceProcessor.nextEvent()

        // There should be one request to monitor lock AE.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isRepeating).isTrue()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // And one request to lock AF.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.isCapture).isTrue()
        assertThat(event3.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        globalScope.cancel()
    }

    @Test
    fun testAfAfterCurrentScanAeAfterCurrentScan() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())

        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                aeLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        globalScope.launch {
            while (true) {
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // One repeating request to reset the current 3A parameters and start monitoring.
        captureSequenceProcessor.nextEvent()

        // There should be one request to monitor AF to finish its scan to be converged.
        val event = captureSequenceProcessor.nextEvent()
        assertThat(event.isRepeating).isTrue()

        // One request to lock AE (Repeating)
        val request2Event = captureSequenceProcessor.nextEvent()
        assertThat(request2Event.isRepeating).isTrue()
        assertThat(request2Event.requests.size).isEqualTo(1)
        assertThat(request2Event.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // And one request to lock AF.
        val request3Event = captureSequenceProcessor.nextEvent()
        assertThat(request3Event.isCapture).isTrue()
        assertThat(request3Event.requests.size).isEqualTo(1)
        assertThat(request3Event.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(request3Event.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        globalScope.cancel()
    }

    @Test
    fun testAfAfterNewScanScanAeAfterNewScan() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())
        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        globalScope.launch {
            while (true) {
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // Repeating request is running
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isCapture).isFalse()
        assertThat(event0.isRepeating).isTrue()

        // One request to cancel AF to start a new scan.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isCapture).isTrue()
        assertThat(event1.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )

        // There should be one request to unlock AE and monitor the current AF scan to finish.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)

        // There should be one request to monitor lock AE.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // And one request to lock AF.
        val event4 = captureSequenceProcessor.nextEvent()
        assertThat(event4.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event4.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        globalScope.cancel()
    }

    @Test
    fun testLock3AWithRegions() = runTest {
        val afMeteringRegion = MeteringRectangle(1, 1, 100, 100, 2)
        val aeMeteringRegion = MeteringRectangle(10, 15, 140, 140, 3)
        val result =
            controller3A.lock3A(
                aeRegions = listOf(aeMeteringRegion),
                afRegions = listOf(afMeteringRegion),
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()

        // Since requirement of to lock both AE and AF immediately, the requests to lock AE and AF
        // are sent right away. The result of lock3A call will complete once AE and AF have reached
        // their desired states. In this response i.e cameraResponse1, AF is still scanning so the
        // result won't be complete.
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
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

        // One we we are notified that the AE and AF are in locked state, the result of lock3A call
        // will complete.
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
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        val aeRegions = graphState3A.current.aeRegions!!
        assertThat(aeRegions.size).isEqualTo(1)
        assertThat(aeRegions[0]).isEqualTo(aeMeteringRegion)

        val afRegions = graphState3A.current.afRegions!!
        assertThat(afRegions.size).isEqualTo(1)
        assertThat(afRegions[0]).isEqualTo(afMeteringRegion)

        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // We not check if the correct sequence of requests were submitted by lock3A call. The
        // request should be a repeating request to lock AE.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // The second request should be a single request to lock AF.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
    }

    @Test
    fun testLock3AWithUnsupportedAutoFocusTrigger() = runTest {
        val fakeMetadata =
            FakeCameraMetadata.fromTemplate(
                template = EmulatorDeviceTemplate,
                characteristicsOverrides =
                    mapOf(
                        CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES to
                            intArrayOf(CaptureRequest.CONTROL_AF_MODE_OFF)
                    ),
            )
        val controller3A = Controller3A(graphProcessor, fakeMetadata, graphState3A, listener3A)
        val result = controller3A.lock3A(afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN).await()
        assertThat(result.status).isEqualTo(Result3A.Status.OK)
        assertThat(result.frameMetadata).isEqualTo(null)
    }

    @Test
    fun testCustomizedExitConditionForEmptyAeState_newScanLock3A() = runTest {
        // Arrange, set up exit conditions which allow 3A state to be empty.
        val convergeCondition: (FrameMetadata) -> Boolean = convergeCondition@{ frameMetadata ->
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
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED,
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
                        )
                        .contains(it)
                } ?: true

            val awbUnlocked =
                frameMetadata[CaptureResult.CONTROL_AWB_STATE]?.let {
                    listOf(
                            CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                            CaptureResult.CONTROL_AWB_STATE_LOCKED,
                        )
                        .contains(it)
                } ?: true

            return@convergeCondition aeUnlocked && afUnlocked && awbUnlocked
        }

        val lockCondition: (FrameMetadata) -> Boolean = lockCondition@{ frameMetadata ->
            val aeUnlocked =
                frameMetadata[CaptureResult.CONTROL_AE_STATE]?.let {
                    listOf(CaptureResult.CONTROL_AE_STATE_LOCKED).contains(it)
                } ?: true

            val afUnlocked =
                frameMetadata[CaptureResult.CONTROL_AF_STATE]?.let {
                    listOf(
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
                        )
                        .contains(it)
                } ?: true

            val awbUnlocked =
                frameMetadata[CaptureResult.CONTROL_AWB_STATE]?.let {
                    listOf(CaptureResult.CONTROL_AWB_STATE_LOCKED).contains(it)
                } ?: true

            return@lockCondition aeUnlocked && afUnlocked && awbUnlocked
        }

        // Act. lock3A with new scan
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                convergedCondition = convergeCondition,
                lockedCondition = lockCondition,
            )
        }

        // Simulate repeatedly invoke without AE state.
        val repeatingJob = async {
            var frameNumber = 101L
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AWB_STATE to
                                    CaptureResult.CONTROL_AWB_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }
        val deferredResult = lock3AAsyncTask.await()
        repeatingJob.await()
        assertThat(deferredResult.isCompleted).isFalse()

        // Simulate locked AF, AWB invoke without AE locked info.
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(120L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(120L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_LOCKED,
                    ),
            ),
        )

        // Assert. lock3A task should be completed.
        val result3A = deferredResult.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testLock3AWithModesAndImmediateAf() = runTest {
        val result =
            controller3A.lock3A(
                aeMode = AeMode.ON,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.AUTO,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                awbLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()

        // Verify that the graph state has been updated with the correct modes.
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.CONTINUOUS_PICTURE)
        assertThat(graphState3A.current.awbMode).isEqualTo(AwbMode.AUTO)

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
                                CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_LOCKED,
                        ),
                ),
            )
        }

        cameraResponse.await()
        assertThat(result.isCompleted).isFalse()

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
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // Event 0: The first repeating request submitted by lock3A. It should contain the modes
        // and also the AF trigger start because afLockBehavior is IMMEDIATE.
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event0.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        // Event 1: The repeating request submitted by lock3ANow to lock AE/AWB. It should contain
        // the modes and the locks, but not the AF trigger.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isRepeating).isTrue()
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)

        // Event 2: The single request submitted by lock3ANow to trigger AF. It should contain the
        // modes, the locks, and the AF trigger.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isCapture).isTrue()
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)
        assertThat(event2.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
    }

    @Test
    fun testLock3AWithModesAndAfterNewScan() = runTest {
        val globalScope = CoroutineScope(UnconfinedTestDispatcher())
        val lock3AAsyncTask = globalScope.async {
            controller3A.lock3A(
                aeMode = AeMode.ON,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.AUTO,
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
            )
        }
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Verify that the graph state has been updated with the correct modes.
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.CONTINUOUS_PICTURE)
        assertThat(graphState3A.current.awbMode).isEqualTo(AwbMode.AUTO)

        globalScope.launch {
            while (true) {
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
                                    CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_CONVERGED,
                            ),
                    ),
                )
                delay(FRAME_RATE)
            }
        }

        val result = lock3AAsyncTask.await()
        assertThat(result.isCompleted).isFalse()

        globalScope.launch {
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        ),
                ),
            )
        }

        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // Event 0: The first repeating request submitted by lock3A. It should contain the modes.
        // Since afLockBehavior is AFTER_NEW_SCAN, it should NOT contain the AF trigger start.
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event0.requiredParameters).doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)

        // Event 1: The single request to cancel AF to start a new scan. It should contain the modes
        // and the cancel trigger.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isCapture).isTrue()
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event1.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event1.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )

        // Event 2: The repeating request to unlock AE and monitor AF scan. It should contain the
        // modes and AE unlock (aeLock = false).
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isRepeating).isTrue()
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event2.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)

        // Event 3: The repeating request to lock AE. It should contain the modes and AE lock
        // (aeLock = true).
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.isRepeating).isTrue()
        assertThat(event3.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event3.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event3.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event3.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // Event 4: The single request to lock AF. It should contain the modes, AE lock, and AF
        // trigger
        // (afTrigger = start).
        val event4 = captureSequenceProcessor.nextEvent()
        assertThat(event4.isCapture).isTrue()
        assertThat(event4.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
        assertThat(event4.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, AfMode.CONTINUOUS_PICTURE.value)
        assertThat(event4.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_MODE, AwbMode.AUTO.value)
        assertThat(event4.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event4.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        globalScope.cancel()
    }

    @Test
    fun testLock3AIgnoresUnsupportedAeMode() = runTest {
        graphState3A.update(aeMode = AeMode.ON)
        val result =
            controller3A.lock3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.aeLock).isTrue()
    }

    @Test
    fun testLock3AIgnoresUnsupportedAfMode() = runTest {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AF_MODE_OFF)
                        ),
                ),
                graphState3A,
                listener3A,
            )
        graphState3A.update(afMode = AfMode.OFF)
        val result =
            controller.lock3A(
                afMode = AfMode.CONTINUOUS_PICTURE,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.OFF)
        assertThat(graphState3A.current.afLock).isTrue()
        val initialRepeatingEvent = captureSequenceProcessor.nextEvent()
        assertThat(initialRepeatingEvent.isRepeating).isTrue()
        assertThat(initialRepeatingEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)
    }

    @Test
    fun testLock3AIgnoresUnsupportedAwbMode() = runTest {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AWB_MODE_AUTO)
                        ),
                ),
                graphState3A,
                listener3A,
            )
        graphState3A.update(awbMode = AwbMode.AUTO)
        val result =
            controller.lock3A(
                awbMode = AwbMode.CLOUDY_DAYLIGHT,
                awbLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.awbMode).isEqualTo(AwbMode.AUTO)
        assertThat(graphState3A.current.awbLock).isTrue()
    }

    @Test
    fun testLock3AIgnoresUnsupportedAfTriggerStartAeMode() = runTest {
        graphState3A.update(aeMode = AeMode.ON)
        val result =
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                afTriggerStartAeMode = AeMode.ON_EXTERNAL_FLASH,
            )
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.afLock).isTrue()
        assertThat(captureSequenceProcessor.events).isNotEmpty()
        for (event in captureSequenceProcessor.events) {
            assertThat(event.requiredParameters[CaptureRequest.CONTROL_AE_MODE])
                .isNotEqualTo(AeMode.ON_EXTERNAL_FLASH.value)
        }
    }

    @Test
    fun testLock3ALogsWarningsForAllUnsupportedModes() = runTest {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(
                            CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AF_MODE_OFF),
                            CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES to
                                intArrayOf(CaptureRequest.CONTROL_AWB_MODE_AUTO),
                        ),
                ),
                graphState3A,
                listener3A,
            )
        ShadowLog.clear()

        val result =
            controller.lock3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.CLOUDY_DAYLIGHT,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                afTriggerStartAeMode = AeMode.ON_EXTERNAL_FLASH,
            )

        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isNull()
        assertThat(graphState3A.current.afMode).isNull()
        assertThat(graphState3A.current.awbMode).isNull()
        assertThat(graphState3A.current.afLock).isTrue()
        val warnMessages =
            ShadowLog.getLogsForTag(Log.TAG).filter { it.type == AndroidLog.WARN }.map { it.msg }
        assertThat(warnMessages).hasSize(4)
        assertThat(warnMessages.any { it.contains("aeMode:") }).isTrue()
        assertThat(warnMessages.any { it.contains("afMode:") }).isTrue()
        assertThat(warnMessages.any { it.contains("awbMode:") }).isTrue()
        assertThat(warnMessages.any { it.contains("aeMode for AF trigger start:") }).isTrue()
    }

    @Test
    fun testLock3ASanitizesUnsupportedModesPerFieldAndAppliesSupportedModes() = runTest {
        graphState3A.update(aeMode = AeMode.ON)
        val result =
            controller3A.lock3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.AUTO,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.AUTO)
        assertThat(graphState3A.current.aeLock).isTrue()
    }

    @Test
    fun testLock3AReturnsEarlyWithoutLockingWhenConvergeReachesFrameLimitByDefault() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 5,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial repeating request, Event 1: AF cancel, Event 2: AE/AWB unlock repeating.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        val cancelEvent = captureSequenceProcessor.nextEvent()
        assertThat(cancelEvent.isCapture).isTrue()
        assertThat(cancelEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )
        val unlockEvent = captureSequenceProcessor.nextEvent()
        assertThat(unlockEvent.isRepeating).isTrue()
        assertThat(unlockEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
        assertThat(unlockEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, false)
        val eventCountBeforeTimeout = captureSequenceProcessor.events.size

        // Deliver unconverged frames exceeding frameLimit (106 - 100 = 6 > 5).
        val unconvergedMetadata =
            mapOf<CaptureResult.Key<*>, Any?>(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_SEARCHING,
            )
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = unconvergedMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata = unconvergedMetadata,
            ),
        )

        val result3A = lock3AAsyncTask.await().await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(106L)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeTimeout)
        assertThat(graphState3A.current.aeLock).isFalse()
        assertThat(graphState3A.current.awbLock).isFalse()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testLock3AReturnsEarlyWithoutLockingWhenConvergeReachesTimeLimitByDefault() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                convergedTimeLimitNs = 1_000_000_000L,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial repeating request, Event 1: convergence monitoring repeating request.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        val eventCountBeforeTimeout = captureSequenceProcessor.events.size

        // Deliver unconverged frames exceeding convergedTimeLimitNs (diff > 1s).
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 1_000_000_000L,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                        CaptureResult.CONTROL_AWB_STATE to
                            CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    ),
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 2_000_000_001L,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                        CaptureResult.CONTROL_AWB_STATE to
                            CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    ),
            ),
        )

        val result3A = lock3AAsyncTask.await().await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(101L)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeTimeout)
        assertThat(graphState3A.current.aeLock).isNull()
        assertThat(graphState3A.current.awbLock).isNull()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testLock3AReturnsSubmitFailedWhenRepeatingRequestClearedAfterConverge() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 5,
            )
        }
        advanceUntilIdle()
        val eventCountBeforeConverge = captureSequenceProcessor.events.size

        // Complete convergence with Status.OK synchronously before lock3A resumes on
        // StandardTestDispatcher.
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED,
                    ),
            ),
        )

        // Simulate repeating request being cleared concurrently before lock3A resumes.
        graphProcessor.repeatingRequest = null

        val result3A = lock3AAsyncTask.await().await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeConverge)
        assertThat(graphState3A.current.aeLock).isFalse()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testLock3ACancelledDuringConvergenceRemovesListenerAndDoesNotLock() = runTest {
        var convergeConditionInvocations = 0
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                convergedCondition = {
                    convergeConditionInvocations++
                    false
                },
                frameLimit = 10,
            )
        }
        advanceUntilIdle()
        val eventCountBeforeCancel = captureSequenceProcessor.events.size

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(frameNumber = CameraFrameNumber(100L)),
        )
        assertThat(convergeConditionInvocations).isEqualTo(1)

        // Cancel the coroutine while awaiting convergence.
        lock3AAsyncTask.cancel()
        advanceUntilIdle()

        // Subsequent frames should not invoke the removed convergence listener, and no locks should
        // have been submitted.
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(frameNumber = CameraFrameNumber(101L)),
        )
        assertThat(convergeConditionInvocations).isEqualTo(1)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeCancel)
        assertThat(graphState3A.current.aeLock).isFalse()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testLock3AProceedsToLockWhenConvergeReachesFrameLimit() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 5,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial repeating request, Event 1: AF cancel, Event 2: AE/AWB unlock repeating.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        val cancelEvent = captureSequenceProcessor.nextEvent()
        assertThat(cancelEvent.isCapture).isTrue()
        assertThat(cancelEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )
        val unlockEvent = captureSequenceProcessor.nextEvent()
        assertThat(unlockEvent.isRepeating).isTrue()
        assertThat(unlockEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
        assertThat(unlockEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, false)

        // Deliver unconverged frames exceeding frameLimit (106 - 100 = 6 > 5).
        val unconvergedMetadata =
            mapOf<CaptureResult.Key<*>, Any?>(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_SEARCHING,
            )
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = unconvergedMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata = unconvergedMetadata,
            ),
        )

        // Convergence hit FRAME_LIMIT_REACHED; lock3A should proceed to lock3ANow instead of
        // completing early.
        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()
        assertThat(graphState3A.current.aeLock).isTrue()
        assertThat(graphState3A.current.awbLock).isTrue()
        assertThat(graphState3A.current.afLock).isTrue()

        val lockAeAwbEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAeAwbEvent.isRepeating).isTrue()
        assertThat(lockAeAwbEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(lockAeAwbEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)

        val lockAfEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAfEvent.isCapture).isTrue()
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        // Deliver locked states for the locking phase.
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(107L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(107L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_LOCKED,
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(107L)
    }

    @Test
    fun testLock3AProceedsToLockWhenConvergeReachesTimeLimit() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                convergedTimeLimitNs = 1_000_000_000L,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial repeating request, Event 1: convergence monitoring repeating request.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()

        // Deliver unconverged frames exceeding convergedTimeLimitNs (diff > 1s).
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 1_000_000_000L,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                        CaptureResult.CONTROL_AWB_STATE to
                            CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    ),
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 2_000_000_001L,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                        CaptureResult.CONTROL_AWB_STATE to
                            CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                    ),
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()
        assertThat(graphState3A.current.aeLock).isTrue()
        assertThat(graphState3A.current.awbLock).isTrue()
        assertThat(graphState3A.current.afLock).isTrue()

        val lockAeAwbEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAeAwbEvent.isRepeating).isTrue()
        assertThat(lockAeAwbEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(lockAeAwbEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)

        val lockAfEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAfEvent.isCapture).isTrue()
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(102L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(102L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 2_033_000_000L,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_LOCKED,
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(102L)
    }

    @Test
    fun testLock3AWhenConvergeAndLockBothReachFrameLimit() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 5,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()

        val searchingMetadata =
            mapOf<CaptureResult.Key<*>, Any?>(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN,
                CaptureResult.CONTROL_AWB_STATE to CaptureResult.CONTROL_AWB_STATE_SEARCHING,
            )
        // Exceed frameLimit during convergence (frames 100 -> 106).
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = searchingMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata = searchingMetadata,
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()
        assertThat(graphState3A.current.aeLock).isTrue()
        assertThat(graphState3A.current.awbLock).isTrue()
        assertThat(graphState3A.current.afLock).isTrue()

        // Exceed frameLimit again during locking phase (frames 107 -> 113).
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(107L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(107L),
                resultMetadata = searchingMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(113L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(113L),
                resultMetadata = searchingMetadata,
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(113L)
    }

    @Test
    fun testLock3AReturnsEarlyWithoutLockingWhenConvergeCancelled() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                awbLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()
        val eventCountBeforeCancel = captureSequenceProcessor.events.size

        // Simulate stopRepeating / graph stop cancelling the convergence listener.
        listener3A.onStopRepeating()

        val result3A = lock3AAsyncTask.await().await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.SUBMIT_CANCELLED)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeCancel)
        assertThat(graphState3A.current.aeLock).isFalse()
        assertThat(graphState3A.current.awbLock).isFalse()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testLock3AMixedBehaviorProceedsToLockAfterConvergeTimeout() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                awbLockBehavior = null,
                frameLimit = 5,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        // Drain initial repeating and AE unlock repeating events.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        val unlockEvent = captureSequenceProcessor.nextEvent()
        assertThat(unlockEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)

        // AE fails to converge within frameLimit.
        val unconvergedMetadata =
            mapOf<CaptureResult.Key<*>, Any?>(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            )
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = unconvergedMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata = unconvergedMetadata,
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()
        assertThat(graphState3A.current.aeLock).isTrue()
        assertThat(graphState3A.current.afLock).isTrue()
        assertThat(graphState3A.current.awbLock).isNull()

        val lockAeEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAeEvent.isRepeating).isTrue()
        assertThat(lockAeEvent.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(lockAeEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AWB_LOCK)

        val lockAfEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAfEvent.isCapture).isTrue()
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(107L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(107L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(107L)
    }

    @Test
    fun testLock3AAfOnlyProceedsToLockWhenCustomConvergedConditionTimesOut() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = null,
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                awbLockBehavior = null,
                convergedCondition = { false },
                convergedTimeLimitNs = 1_000_000_000L,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        // Drain initial repeating and convergence monitoring repeating requests.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = mapOf(CaptureResult.SENSOR_TIMESTAMP to 1_000_000_000L),
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata = mapOf(CaptureResult.SENSOR_TIMESTAMP to 2_000_000_001L),
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()
        assertThat(graphState3A.current.aeLock).isNull()
        assertThat(graphState3A.current.awbLock).isNull()
        assertThat(graphState3A.current.afLock).isTrue()

        // Repeating request for lock listener + single capture AF_TRIGGER_START.
        assertThat(captureSequenceProcessor.nextEvent().isRepeating).isTrue()
        val lockAfEvent = captureSequenceProcessor.nextEvent()
        assertThat(lockAfEvent.isCapture).isTrue()
        assertThat(lockAfEvent.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(102L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(102L),
                resultMetadata =
                    mapOf(
                        CaptureResult.SENSOR_TIMESTAMP to 2_033_000_000L,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata?.frameNumber?.value).isEqualTo(102L)
    }

    @Test
    fun testLock3AReturnsSubmitFailedWhenRepeatingRequestClearedAfterConvergeTimeout() = runTest {
        val lock3AAsyncTask = async {
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 5,
                lockOnConvergeTimeout = true,
            )
        }
        advanceUntilIdle()
        val eventCountBeforeTimeout = captureSequenceProcessor.events.size

        // Complete convergence with FRAME_LIMIT_REACHED synchronously before lock3A resumes on
        // StandardTestDispatcher.
        val unconvergedMetadata =
            mapOf<CaptureResult.Key<*>, Any?>(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            )
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata = unconvergedMetadata,
            ),
        )
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata = unconvergedMetadata,
            ),
        )

        // Simulate repeating request being cleared concurrently before lock3A resumes.
        graphProcessor.repeatingRequest = null

        val result3A = lock3AAsyncTask.await().await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(captureSequenceProcessor.events).hasSize(eventCountBeforeTimeout)
        assertThat(graphState3A.current.aeLock).isFalse()
        assertThat(graphState3A.current.afLock).isNull()
    }

    @Test
    fun testAfAfterNewScanAeImmediateInAutoModeSkipsCancelAndLocksImmediately() = runTest {
        graphState3A.update(afMode = AfMode.AUTO)

        val result =
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
        assertThat(result.isCompleted).isFalse()

        // Event 0: initial update3AParameters in lock3A.
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // Step (a) is skipped (no AF_TRIGGER_CANCEL and no passive convergence wait).
        // Event 1: repeating request from lock3ANow to lock AE.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isRepeating).isTrue()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // Event 2: single request from lock3ANow with AF_TRIGGER_START.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isCapture).isTrue()
        assertThat(event2.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
    }

    @Test
    fun testAfAfterNewScanInMacroModeSkipsCancelAndTriggersStart() = runTest {
        val result =
            controller3A.lock3A(
                afMode = AfMode.MACRO,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
            )
        assertThat(result.isCompleted).isFalse()

        // Event 0: repeating request setting afMode = MACRO.
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()
        assertThat(event0.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_MACRO)

        // Event 1: repeating request from lock3ANow.
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isRepeating).isTrue()

        // Event 2: single request with AF_TRIGGER_START (no AF_TRIGGER_CANCEL).
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isCapture).isTrue()
        assertThat(event2.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(102L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(102L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(102L)
    }

    @Test
    fun testAfAfterNewScanAeAfterNewScanInAutoModeWaitsOnlyForAeThenLocks() = runTest {
        graphState3A.update(afMode = AfMode.AUTO)

        val lock3AAsyncTask = async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial update3AParameters in lock3A.
        val event0 = captureSequenceProcessor.nextEvent()
        assertThat(event0.isRepeating).isTrue()

        // Event 1: repeating request to unlock AE (no AF_TRIGGER_CANCEL before it).
        val event1 = captureSequenceProcessor.nextEvent()
        assertThat(event1.isRepeating).isTrue()
        assertThat(event1.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)

        // AE converges while AF remains INACTIVE; step (a) should still complete and proceed to
        // lock3ANow.
        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_INACTIVE,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                    ),
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(lockDeferred.isCompleted).isFalse()

        // Event 2: repeating request from lock3ANow to lock AE.
        val event2 = captureSequenceProcessor.nextEvent()
        assertThat(event2.isRepeating).isTrue()
        assertThat(event2.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        // Event 3: single request from lock3ANow with AF_TRIGGER_START.
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.isCapture).isTrue()
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(102L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(102L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(102L)
    }

    @Test
    fun testAfAfterCurrentScanWithCustomConvergedConditionInAutoModeStillWaits() = runTest {
        graphState3A.update(afMode = AfMode.AUTO)
        var customConditionChecked = false

        val lock3AAsyncTask = async {
            controller3A.lock3A(
                afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN,
                convergedCondition = { frameMetadata ->
                    customConditionChecked = true
                    frameMetadata[CaptureResult.CONTROL_AE_STATE] ==
                        CaptureResult.CONTROL_AE_STATE_CONVERGED
                },
            )
        }
        advanceUntilIdle()
        assertThat(lock3AAsyncTask.isCompleted).isFalse()

        // Event 0: initial update3AParameters; Event 1: repeating request for step (a) wait.
        captureSequenceProcessor.nextEvent()
        captureSequenceProcessor.nextEvent()

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(1)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(101L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_INACTIVE,
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_CONVERGED,
                    ),
            ),
        )

        val lockDeferred = lock3AAsyncTask.await()
        assertThat(customConditionChecked).isTrue()

        // Event 2: repeating request from lock3ANow; Event 3: single request with AF_TRIGGER_START.
        captureSequenceProcessor.nextEvent()
        val event3 = captureSequenceProcessor.nextEvent()
        assertThat(event3.isCapture).isTrue()
        assertThat(event3.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )

        listener3A.onRequestSequenceCreated(FakeRequestMetadata(requestNumber = RequestNumber(2)))
        listener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(2)),
            CameraFrameNumber(102L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(102L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    ),
            ),
        )

        val result3A = lockDeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(102L)
    }

    @Test
    fun testLock3ANowTriggerFailureRemovesListener() = runTest {
        val fakeGraphProcessor =
            FakeGraphProcessor().apply {
                repeatingRequest = Request(streams = emptyList())
                rejectTrigger = true
            }
        val state3A = GraphState3A()
        val localListener3A = Listener3A()
        val localController3A =
            Controller3A(fakeGraphProcessor, fakeMetadata, state3A, localListener3A)

        var lockedConditionInvoked = false
        val result =
            localController3A
                .lock3A(
                    afLockBehavior = Lock3ABehavior.IMMEDIATE,
                    lockedCondition = {
                        lockedConditionInvoked = true
                        true
                    },
                )
                .await()

        assertThat(result.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(state3A.current.afLock).isNull()

        // Verify the listener was removed and is not invoked by subsequent frame results.
        localListener3A.onRequestSequenceCreated(
            FakeRequestMetadata(requestNumber = RequestNumber(1))
        )
        localListener3A.onPartialCaptureResult(
            FakeRequestMetadata(requestNumber = RequestNumber(1)),
            CameraFrameNumber(101L),
            FakeFrameMetadata(frameNumber = CameraFrameNumber(101L)),
        )
        assertThat(lockedConditionInvoked).isFalse()
    }

    @Test
    fun testLock3ANowTriggerFailureRestoresAfTriggerStartAeMode() = runTest {
        graphState3A.update(aeMode = AeMode.ON)
        graphProcessor.rejectTrigger = true

        val result =
            controller3A
                .lock3A(
                    afLockBehavior = Lock3ABehavior.IMMEDIATE,
                    afTriggerStartAeMode = AeMode.ON_ALWAYS_FLASH,
                )
                .await()

        assertThat(result.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A.current.afLock).isNull()
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(captureSequenceProcessor.events.last().requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_MODE, AeMode.ON.value)
    }

    companion object {
        // The time duration in milliseconds between two frame results.
        private val FRAME_RATE = 33.milliseconds
    }
}
