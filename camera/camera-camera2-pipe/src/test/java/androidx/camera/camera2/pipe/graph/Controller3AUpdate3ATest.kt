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
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.RequestNumber
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.core.Log
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
internal class Controller3AUpdate3ATest {
    private val graphTestContext = GraphTestContext()
    private val graphState3A = GraphState3A()
    private val graphProcessor = graphTestContext.graphProcessor
    private val fakeCaptureSequenceProcessor = graphTestContext.captureSequenceProcessor
    private val fakeGraphRequestProcessor = GraphRequestProcessor.from(fakeCaptureSequenceProcessor)
    private val listener3A = Listener3A()

    private val fakeMetadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val controller3A = Controller3A(graphProcessor, fakeMetadata, graphState3A, listener3A)

    // A vendor-defined flash mode that is not part of the standard Camera2 FLASH_MODE values.
    private val vendorFlashMode = FlashMode(0x10000)

    @After
    fun teardown() {
        graphTestContext.close()
        ShadowLog.clear()
    }

    @Test
    fun testUpdate3AFailsImmediatelyWithoutRepeatingRequest() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )
        val result = controller3A.update3A(afMode = AfMode.OFF)
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A2.current.afMode).isEqualTo(AfMode.OFF)
    }

    @Test
    fun testUpdate3AUpdatesState3A() {
        val result = controller3A.update3A(afMode = AfMode.OFF)
        assertThat(graphState3A.current.afMode!!.value)
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
        assertThat(result.isCompleted).isFalse()
    }

    @ExperimentalCoroutinesApi
    @Test
    fun testUpdate3ACancelsPreviousInProgressUpdate() {
        val result = controller3A.update3A(afMode = AfMode.OFF)
        // Invoking update3A before the previous one is complete will cancel the result of the
        // previous call.
        controller3A.update3A(afMode = AfMode.CONTINUOUS_PICTURE)
        assertThat(result.getCompletionExceptionOrNull())
            .isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun testAfModeUpdate() = runTest {
        val result = controller3A.update3A(afMode = AfMode.OFF)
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
                        mapOf(CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_OFF),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testAeModeUpdate() = runTest {
        val result = controller3A.update3A(aeMode = AeMode.ON_ALWAYS_FLASH)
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
                                CaptureResult.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testAwbModeUpdate() = runTest {
        val result = controller3A.update3A(awbMode = AwbMode.CLOUDY_DAYLIGHT)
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
                            CaptureResult.CONTROL_AWB_MODE to
                                CaptureResult.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testControlModeUpdate() = runTest {
        val result = controller3A.update3A(controlMode = ControlMode.OFF)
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
                        mapOf(CaptureResult.CONTROL_MODE to CaptureResult.CONTROL_MODE_OFF),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testFlashModeUpdate() = runTest {
        val result = controller3A.update3A(flashMode = FlashMode.SINGLE)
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
                        mapOf(CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_SINGLE),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testAfRegionsUpdate() = runTest {
        val result = controller3A.update3A(afRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))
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
                            CaptureResult.CONTROL_AF_REGIONS to
                                Array(1) { MeteringRectangle(1, 1, 99, 99, 2) }
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testAeRegionsUpdate() = runTest {
        val result = controller3A.update3A(aeRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))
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
                            CaptureResult.CONTROL_AE_REGIONS to
                                Array(1) { MeteringRectangle(1, 1, 99, 99, 2) }
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testAwbRegionsUpdate() = runTest {
        val result =
            controller3A.update3A(awbRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))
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
                            CaptureResult.CONTROL_AWB_REGIONS to
                                Array(1) { MeteringRectangle(1, 1, 99, 99, 2) }
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testRetainLocksTrue_3ALockedAndAfContinuous_retains3ALock() = runTest {
        val lockResult =
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                awbLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_LOCKED,
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        ),
                ),
            )
        }
        lockResult.await()
        fakeCaptureSequenceProcessor.nextEvent() // repeating request event
        fakeCaptureSequenceProcessor.nextEvent() // lock request event
        fakeCaptureSequenceProcessor.nextEvent()

        val result = controller3A.update3A(afMode = AfMode.CONTINUOUS_PICTURE, retainLocks = true)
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_LOCKED,
                            CaptureResult.CONTROL_AF_MODE to
                                CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                            CaptureResult.CONTROL_AF_TRIGGER to
                                CaptureResult.CONTROL_AF_TRIGGER_START,
                        ),
                ),
            )
        }
        val result3A = result.await()
        val event = fakeCaptureSequenceProcessor.nextEvent() // update3a request event

        assertThat(event.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(event.requiredParameters).containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)
        assertThat(event.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testRetainLocksTrue_3ALockedAndAfNotContinuous_doesNotRetainAfLockButRetainsAeAndAwbLock() =
        runTest {
            val lockResult =
                controller3A.lock3A(
                    aeLockBehavior = Lock3ABehavior.IMMEDIATE,
                    afLockBehavior = Lock3ABehavior.IMMEDIATE,
                    awbLockBehavior = Lock3ABehavior.IMMEDIATE,
                )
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
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_LOCKED,
                                CaptureResult.CONTROL_AWB_STATE to
                                    CaptureResult.CONTROL_AWB_STATE_LOCKED,
                                CaptureResult.CONTROL_AF_STATE to
                                    CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                            ),
                    ),
                )
            }
            lockResult.await()
            fakeCaptureSequenceProcessor.nextEvent() // repeating request event
            fakeCaptureSequenceProcessor.nextEvent() // lock request event
            fakeCaptureSequenceProcessor.nextEvent() // lock request event

            val result = controller3A.update3A(afMode = AfMode.OFF, retainLocks = true)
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
                                CaptureResult.CONTROL_AE_STATE to
                                    CaptureResult.CONTROL_AE_STATE_LOCKED,
                                CaptureResult.CONTROL_AWB_STATE to
                                    CaptureResult.CONTROL_AWB_STATE_LOCKED,
                                CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_OFF,
                            ),
                    ),
                )
            }
            val result3A = result.await()
            val event = fakeCaptureSequenceProcessor.nextEvent() // update3a request event

            assertThat(event.requiredParameters).containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
            assertThat(event.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AWB_LOCK, true)
            assertThat(event.requiredParameters)
                .doesNotContainEntry(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    CaptureRequest.CONTROL_AF_TRIGGER_START,
                )
            assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
            assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        }

    @Test
    fun testRetainLocksTrue_3AUnlockedWithContinuousAfMode_leaves3AUnlocked() = runTest {
        val lockResult = controller3A.unlock3A(ae = true, af = true, awb = true)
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
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_SEARCHING,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_INACTIVE,
                        ),
                ),
            )
        }
        lockResult.await()

        val result = controller3A.update3A(afMode = AfMode.CONTINUOUS_PICTURE, retainLocks = true)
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
                            CaptureResult.CONTROL_AF_MODE to
                                CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                        ),
                ),
            )
        }
        val result3A = result.await()

        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testRetainLocksFalse_3ALocked_doesNotRetainLocksFor3A() = runTest {
        val lockResult =
            controller3A.lock3A(
                aeLockBehavior = Lock3ABehavior.IMMEDIATE,
                afLockBehavior = Lock3ABehavior.IMMEDIATE,
                awbLockBehavior = Lock3ABehavior.IMMEDIATE,
            )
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
                            CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_LOCKED,
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                        ),
                ),
            )
        }
        lockResult.await()

        val result = controller3A.update3A(retainLocks = false)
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
                            CaptureResult.CONTROL_AE_STATE to
                                CaptureResult.CONTROL_AE_STATE_SEARCHING,
                            CaptureResult.CONTROL_AWB_STATE to
                                CaptureResult.CONTROL_AWB_STATE_SEARCHING,
                            CaptureResult.CONTROL_AF_STATE to
                                CaptureResult.CONTROL_AF_STATE_INACTIVE,
                        ),
                ),
            )
        }
        val result3A = result.await()

        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedAeMode() = runTest {
        graphState3A.update(aeMode = AeMode.ON)
        val result = controller3A.update3A(aeMode = AeMode.ON_EXTERNAL_FLASH)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedAfMode() = runTest {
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
        val result = controller.update3A(afMode = AfMode.CONTINUOUS_PICTURE)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.OFF)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedAwbMode() = runTest {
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
        val result = controller.update3A(awbMode = AwbMode.CLOUDY_DAYLIGHT)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.awbMode).isEqualTo(AwbMode.AUTO)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedFlashMode() = runTest {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.FLASH_INFO_AVAILABLE to false),
                ),
                graphState3A,
                listener3A,
            )
        graphState3A.update(flashMode = FlashMode.OFF)
        val result = controller.update3A(flashMode = FlashMode.TORCH)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.flashMode).isEqualTo(FlashMode.OFF)
    }

    @Test
    fun testUpdate3AAllowsAdditionalSupportedFlashModeWithoutFlashUnit() {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.FLASH_INFO_AVAILABLE to false),
                ),
                graphState3A,
                listener3A,
                CameraGraph.Flags(additionalSupportedFlashModes = setOf(FlashMode.TORCH)),
            )
        val result = controller.update3A(flashMode = FlashMode.TORCH)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.flashMode).isEqualTo(FlashMode.TORCH)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedVendorFlashMode() = runTest {
        graphState3A.update(flashMode = FlashMode.OFF)
        val result = controller3A.update3A(flashMode = vendorFlashMode)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.flashMode).isEqualTo(FlashMode.OFF)
    }

    @Test
    fun testUpdate3AAllowsAdditionalSupportedVendorFlashMode() {
        val controller =
            Controller3A(
                graphProcessor,
                fakeMetadata,
                graphState3A,
                listener3A,
                CameraGraph.Flags(additionalSupportedFlashModes = setOf(vendorFlashMode)),
            )
        val result = controller.update3A(flashMode = vendorFlashMode)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.flashMode).isEqualTo(vendorFlashMode)
    }

    @Test
    fun testUpdate3AIgnoresUnsupportedControlMode() = runTest {
        graphState3A.update(controlMode = ControlMode.AUTO)
        val result = controller3A.update3A(controlMode = ControlMode.USE_EXTENDED_SCENE_MODE)
        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.controlMode).isEqualTo(ControlMode.AUTO)
    }

    @Test
    fun testUpdate3ALogsWarningsForAllUnsupportedModes() = runTest {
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
                            CameraCharacteristics.FLASH_INFO_AVAILABLE to false,
                        ),
                ),
                graphState3A,
                listener3A,
            )
        ShadowLog.clear()

        val result =
            controller.update3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.CLOUDY_DAYLIGHT,
                flashMode = FlashMode.TORCH,
                controlMode = ControlMode.USE_EXTENDED_SCENE_MODE,
            )

        assertThat(result.isCompleted).isFalse()
        assertThat(graphState3A.current.aeMode).isNull()
        assertThat(graphState3A.current.afMode).isNull()
        assertThat(graphState3A.current.awbMode).isNull()
        assertThat(graphState3A.current.flashMode).isNull()
        assertThat(graphState3A.current.controlMode).isNull()
        val warnMessages =
            ShadowLog.getLogsForTag(Log.TAG).filter { it.type == AndroidLog.WARN }.map { it.msg }
        assertThat(warnMessages).hasSize(5)
        assertThat(warnMessages.any { it.contains("aeMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("afMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("awbMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("flashMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("controlMode") }).isTrue()
    }

    @Test
    fun testUpdate3ASanitizesUnsupportedModesPerFieldAndAppliesSupportedModes() = runTest {
        val controller =
            Controller3A(
                graphProcessor,
                FakeCameraMetadata.fromTemplate(
                    HighEndDeviceTemplate,
                    characteristicsOverrides =
                        mapOf(CameraCharacteristics.FLASH_INFO_AVAILABLE to false),
                ),
                graphState3A,
                listener3A,
                CameraGraph.Flags(additionalSupportedFlashModes = setOf(FlashMode.TORCH)),
            )
        graphState3A.update(aeMode = AeMode.ON)
        val aeRegions = listOf(MeteringRectangle(1, 2, 3, 4, 5))

        val result =
            controller.update3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.AUTO,
                flashMode = FlashMode.TORCH,
                aeRegions = aeRegions,
            )

        // Unsupported aeMode preserves prior value; supported modes and regions are applied.
        assertThat(graphState3A.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.AUTO)
        assertThat(graphState3A.current.flashMode).isEqualTo(FlashMode.TORCH)
        assertThat(graphState3A.current.aeRegions).isEqualTo(aeRegions)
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
                            CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                            CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_AUTO,
                            CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH,
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
    }

    @Test
    fun testUpdate3AWithNoRepeatingRequestSanitizesModesPerField() = runTest {
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        graphState3A2.update(aeMode = AeMode.ON)
        val controller =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )

        val result =
            controller.update3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.OFF,
            )

        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        assertThat(graphState3A2.current.aeMode).isEqualTo(AeMode.ON)
        assertThat(graphState3A2.current.afMode).isEqualTo(AfMode.OFF)
    }

    @Test
    fun testUpdate3ARetainLocksDoesNotSendAfTriggerForUnsupportedAfMode() = runTest {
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
        graphState3A.update(afMode = AfMode.OFF, afLock = true)

        controller.update3A(afMode = AfMode.CONTINUOUS_PICTURE, retainLocks = true)

        assertThat(graphState3A.current.afMode).isEqualTo(AfMode.OFF)
        // Verify no AF_TRIGGER_START was added to the repeating request.
        val repeatingEvent = fakeCaptureSequenceProcessor.nextEvent()
        assertThat(repeatingEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)
    }

    @Test
    fun testUpdate3A_defaultFrameLimitReached() = runTest {
        val result = controller3A.update3A(afMode = AfMode.OFF)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        // Frame 100 anchors frameNumberOfFirstUpdate; frame 160 is at diff == 60 (still within
        // default frameLimit = 60); frame 161 exceeds default frameLimit = 60.
        for (frame in 100L..160L) {
            listener3A.onPartialCaptureResult(
                requestMetadata,
                CameraFrameNumber(frame),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(frame),
                    resultMetadata =
                        mapOf(
                            CaptureResult.CONTROL_AF_MODE to
                                CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE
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
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(161L)
    }

    @Test
    fun testUpdate3A_customFrameLimitReached() = runTest {
        val result = controller3A.update3A(afMode = AfMode.OFF, frameLimit = 5)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        for (frame in 100L..105L) {
            listener3A.onPartialCaptureResult(
                requestMetadata,
                CameraFrameNumber(frame),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(frame),
                    resultMetadata =
                        mapOf(
                            CaptureResult.CONTROL_AF_MODE to
                                CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                        ),
                ),
            )
            assertThat(result.isCompleted).isFalse()
        }

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(106L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(106L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(106L)
    }

    @Test
    fun testUpdate3A_defaultTimeLimitReached() = runTest {
        val result = controller3A.update3A(afMode = AfMode.OFF)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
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
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                        CaptureResult.SENSOR_TIMESTAMP to 4_000_000_001L,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(101L)
    }

    @Test
    fun testUpdate3A_customTimeLimitReached() = runTest {
        val result = controller3A.update3A(afMode = AfMode.OFF, timeLimitNs = 500_000_000L)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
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
                        CaptureResult.CONTROL_AF_MODE to
                            CaptureResult.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                        CaptureResult.SENSOR_TIMESTAMP to 1_500_000_001L,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(101L)
    }
}
