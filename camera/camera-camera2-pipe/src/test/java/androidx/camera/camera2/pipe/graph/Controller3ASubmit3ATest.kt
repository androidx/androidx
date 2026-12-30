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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
internal class Controller3ASubmit3ATest {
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
        ShadowLog.clear()
    }

    @Test
    fun testSubmit3AFailsImmediatelyWithoutRepeatingRequest() = runTest {
        ShadowLog.clear()
        val graphProcessor2 = FakeGraphProcessor()
        val graphState3A2 = GraphState3A()
        val controller3A =
            Controller3A(
                graphProcessor2,
                FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate),
                graphState3A2,
                listener3A,
            )
        val result = controller3A.submit3A(afMode = AfMode.OFF)
        assertThat(result.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        val warnLogs = ShadowLog.getLogsForTag(Log.TAG).filter { it.type == AndroidLog.WARN }
        assertThat(warnLogs).hasSize(1)
    }

    @Test
    fun testSubmit3ADoesNotUpdateState3A() = runTest {
        val result = controller3A.submit3A(afMode = AfMode.OFF)
        assertThat(graphState3A.current.afMode?.value)
            .isNotEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
        assertThat(result.isCompleted).isFalse()
    }

    @Test
    fun testAfModeSubmit() = runTest {
        val result = controller3A.submit3A(afMode = AfMode.OFF)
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
    fun testAeModeSubmit() = runTest {
        val result = controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH)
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
    fun testAwbModeSubmit() = runTest {
        val result = controller3A.submit3A(awbMode = AwbMode.CLOUDY_DAYLIGHT)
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
    fun testAfRegionsSubmit() = runTest {
        val result = controller3A.submit3A(afRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))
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
    fun testAeRegionsSubmit() = runTest {
        val result = controller3A.submit3A(aeRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))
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
    fun testAwbRegionsSubmit() = runTest {
        val result =
            controller3A.submit3A(awbRegions = listOf(MeteringRectangle(1, 1, 100, 100, 2)))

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
    fun testWithGraphProcessorFailure() = runTest {
        // There are different conditions that can lead to the request processor not being able
        // to successfully submit the desired request. For this test we are closing the processor.
        graphProcessor.close()
        advanceUntilIdle()

        // Since the request processor is closed the submit3A method call will fail.
        val deferred = controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH)
        assertThat(deferred.isCompleted).isTrue()
        val result = deferred.await()
        assertThat(result.frameMetadata).isNull()
        assertThat(result.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
    }

    @Test
    fun testSubmit3AIgnoresUnsupportedAeMode() = runTest {
        val result = controller3A.submit3A(aeMode = AeMode.ON_EXTERNAL_FLASH)
        assertThat(result.isCompleted).isFalse()
        val captureEvent = graphTestContext.captureSequenceProcessor.nextEvent()
        assertThat(captureEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AE_MODE)
    }

    @Test
    fun testSubmit3AIgnoresUnsupportedAfMode() = runTest {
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
        val result = controller.submit3A(afMode = AfMode.CONTINUOUS_PICTURE)
        assertThat(result.isCompleted).isFalse()
        val captureEvent = graphTestContext.captureSequenceProcessor.nextEvent()
        assertThat(captureEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AF_MODE)
    }

    @Test
    fun testSubmit3AIgnoresUnsupportedAwbMode() = runTest {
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
        val result = controller.submit3A(awbMode = AwbMode.CLOUDY_DAYLIGHT)
        assertThat(result.isCompleted).isFalse()
        val captureEvent = graphTestContext.captureSequenceProcessor.nextEvent()
        assertThat(captureEvent.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AWB_MODE)
    }

    @Test
    fun testSubmit3ALogsWarningsForAllUnsupportedModes() = runTest {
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
            controller.submit3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.CONTINUOUS_PICTURE,
                awbMode = AwbMode.CLOUDY_DAYLIGHT,
            )

        assertThat(result.isCompleted).isFalse()
        val captureEvent = graphTestContext.captureSequenceProcessor.nextEvent()
        val params = captureEvent.requiredParameters
        assertThat(params).doesNotContainKey(CaptureRequest.CONTROL_AE_MODE)
        assertThat(params).doesNotContainKey(CaptureRequest.CONTROL_AF_MODE)
        assertThat(params).doesNotContainKey(CaptureRequest.CONTROL_AWB_MODE)
        val warnMessages =
            ShadowLog.getLogsForTag(Log.TAG).filter { it.type == AndroidLog.WARN }.map { it.msg }
        assertThat(warnMessages).hasSize(3)
        assertThat(warnMessages.any { it.contains("aeMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("afMode") }).isTrue()
        assertThat(warnMessages.any { it.contains("awbMode") }).isTrue()
    }

    @Test
    fun testSubmit3ASanitizesUnsupportedModesPerFieldAndAppliesSupportedModes() = runTest {
        val aeRegions = listOf(MeteringRectangle(1, 2, 3, 4, 5))
        val result =
            controller3A.submit3A(
                aeMode = AeMode.ON_EXTERNAL_FLASH,
                afMode = AfMode.OFF,
                awbMode = AwbMode.AUTO,
                aeRegions = aeRegions,
            )
        assertThat(result.isCompleted).isFalse()
        val captureEvent = graphTestContext.captureSequenceProcessor.nextEvent()
        val params = captureEvent.requiredParameters
        assertThat(params).doesNotContainKey(CaptureRequest.CONTROL_AE_MODE)
        assertThat(params[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_OFF)
        assertThat(params[CaptureRequest.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_AUTO)
        assertThat(params[CaptureRequest.CONTROL_AE_REGIONS]).isEqualTo(aeRegions.toTypedArray())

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
                            CaptureResult.CONTROL_AF_MODE to CaptureResult.CONTROL_AF_MODE_OFF,
                            CaptureResult.CONTROL_AWB_MODE to CaptureResult.CONTROL_AWB_MODE_AUTO,
                        ),
                ),
            )
        }
        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata!!.frameNumber.value).isEqualTo(101L)
    }

    @Test
    fun testSubmit3A_defaultFrameLimitReached() = runTest {
        val result = controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        for (frame in 100L..160L) {
            listener3A.onPartialCaptureResult(
                requestMetadata,
                CameraFrameNumber(frame),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(frame),
                    resultMetadata =
                        mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON),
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
                    mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(161L)
    }

    @Test
    fun testSubmit3A_customFrameLimitReached() = runTest {
        val result = controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH, frameLimit = 5)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        for (frame in 100L..105L) {
            listener3A.onPartialCaptureResult(
                requestMetadata,
                CameraFrameNumber(frame),
                FakeFrameMetadata(
                    frameNumber = CameraFrameNumber(frame),
                    resultMetadata =
                        mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON),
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
                    mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(106L)
    }

    @Test
    fun testSubmit3A_defaultTimeLimitReached() = runTest {
        val result = controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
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
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                        CaptureResult.SENSOR_TIMESTAMP to 4_000_000_001L,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(101L)
    }

    @Test
    fun testSubmit3A_customTimeLimitReached() = runTest {
        val result =
            controller3A.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH, timeLimitNs = 500_000_000L)
        val requestMetadata = FakeRequestMetadata(requestNumber = RequestNumber(1))
        listener3A.onRequestSequenceCreated(requestMetadata)

        listener3A.onPartialCaptureResult(
            requestMetadata,
            CameraFrameNumber(100L),
            FakeFrameMetadata(
                frameNumber = CameraFrameNumber(100L),
                resultMetadata =
                    mapOf(
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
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
                        CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
                        CaptureResult.SENSOR_TIMESTAMP to 1_500_000_001L,
                    ),
            ),
        )

        val result3A = result.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(requireNotNull(result3A.frameMetadata).frameNumber.value).isEqualTo(101L)
    }
}
