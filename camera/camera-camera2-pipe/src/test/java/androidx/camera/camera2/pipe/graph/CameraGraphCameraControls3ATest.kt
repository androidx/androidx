/*
 * Copyright 2025 The Android Open Source Project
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

import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.util.Size
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.Converge3ABehavior
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.State3A
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeRequestFailure
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
class CameraGraphCameraControls3ATest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context
    private val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val streamConfig1 = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
    private val streamConfig2 = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
    private val graphConfig =
        CameraGraph.Config(camera = metadata.camera, streams = listOf(streamConfig1, streamConfig2))
    private val cameraPipeSimulator =
        CameraPipeSimulator.create(testScope, context, listOf(metadata))
    private val cameraGraph: CameraGraphSimulator =
        cameraPipeSimulator.createCameraGraph(graphConfig)

    @Before
    fun setup() {
        cameraGraph.start()
        cameraGraph.initializeSurfaces()
        cameraGraph.simulateCameraStarted()
        val stream1 = cameraGraph.streams[streamConfig1]!!.id
        cameraGraph.useSessionIn(testScope) {
            it.startRepeating(Request(streams = listOf(stream1)))
        }
        cameraGraph.simulateNextFrame()
    }

    @Test
    fun update3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred = cameraGraph.update3A(aeMode = AeMode.OFF)

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        val frameMetadata = checkNotNull(result3A.frameMetadata)
        assertThat(frameMetadata[CaptureResult.CONTROL_AE_MODE])
            .isEqualTo(CaptureResult.CONTROL_AE_MODE_OFF)
        assertThat(frameMetadata[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_INACTIVE)
    }

    @Test
    fun update3A_reachesFrameLimitWhenModeNeverMatches() = testScope.runTest {
        val result3ADeferred = cameraGraph.update3A(aeMode = AeMode.OFF, frameLimit = 3)

        // 4 frames (diffs 0, 1, 2, 3) do not exceed frameLimit = 3; 5th frame (diff 4 > 3) does.
        repeat(4) {
            cameraGraph
                .simulateNextFrame()
                .simulateTotalCaptureResult(
                    mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
                )
            advanceUntilIdle()
            assertThat(result3ADeferred.isCompleted).isFalse()
        }

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata).isNotNull()
        assertThat(result3A.frameInfo.isCompleted).isTrue()
    }

    @Test
    fun update3A_reachesTimeLimitWhenModeNeverMatches() = testScope.runTest {
        val result3ADeferred = cameraGraph.update3A(aeMode = AeMode.OFF, timeLimitNs = 500_000_000L)

        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 100_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()
        assertThat(result3ADeferred.isCompleted).isFalse()

        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 600_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata).isNotNull()
        assertThat(result3A.frameInfo.isCompleted).isTrue()
    }

    @Test
    fun submit3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred = cameraGraph.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH)

        val frame = cameraGraph.simulateNextFrame()
        frame.simulateTotalCaptureResult(
            mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
        )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()
    }

    @Test
    fun submit3A_reachesFrameLimitWhenModeNeverMatches() = testScope.runTest {
        val result3ADeferred = cameraGraph.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH, frameLimit = 3)

        // Frame 1 is the one-shot trigger frame (mismatched); frames 2..5 are repeating frames with
        // an older RequestNumber that still advance frameLimit until frame 5 (diff 4 > 3).
        repeat(4) {
            cameraGraph
                .simulateNextFrame()
                .simulateTotalCaptureResult(
                    mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
                )
            advanceUntilIdle()
            assertThat(result3ADeferred.isCompleted).isFalse()
        }

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata).isNotNull()
        assertThat(result3A.frameInfo.isCompleted).isTrue()
    }

    @Test
    fun submit3A_reachesTimeLimitWhenModeNeverMatches() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH, timeLimitNs = 500_000_000L)

        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 100_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()
        assertThat(result3ADeferred.isCompleted).isFalse()

        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 600_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata).isNotNull()
        assertThat(result3A.frameInfo.isCompleted).isTrue()
    }

    @Test
    fun submit3A_regionsOnlyWhenTriggerFrameFails_reachesFrameLimitWithoutFalseOk() =
        testScope.runTest {
            val result3ADeferred =
                cameraGraph.submit3A(
                    aeRegions = listOf(MeteringRectangle(1, 1, 100, 100, 1)),
                    frameLimit = 2,
                )

            // Trigger frame fails instead of completing.
            val failedTriggerFrame = cameraGraph.simulateNextFrame()
            failedTriggerFrame.simulateFailure(
                FakeRequestFailure(
                    requestMetadata =
                        requireNotNull(
                            failedTriggerFrame.requestSequence.requestMetadata[
                                    failedTriggerFrame.request]
                        ),
                    frameNumber = failedTriggerFrame.frameNumber,
                )
            )
            advanceUntilIdle()
            assertThat(result3ADeferred.isCompleted).isFalse()

            // Subsequent repeating frames (without the one-shot regions) must NOT trigger a false
            // OK, and instead time out once frameLimit = 2 is exceeded.
            repeat(2) {
                cameraGraph.simulateNextFrame().simulateTotalCaptureResult(emptyMap())
                advanceUntilIdle()
                assertThat(result3ADeferred.isCompleted).isFalse()
            }

            cameraGraph.simulateNextFrame().simulateTotalCaptureResult(emptyMap())
            advanceUntilIdle()

            val result3A = result3ADeferred.await()
            assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
            assertThat(result3A.frameMetadata).isNotNull()
            assertThat(result3A.frameInfo.isCompleted).isTrue()
        }

    @Test
    fun sessionUpdate3A_forwardsFrameLimit() = testScope.runTest {
        val updateDeferred = cameraGraph.useSession { session ->
            session.update3A(aeMode = AeMode.OFF, frameLimit = 2)
        }
        repeat(3) {
            cameraGraph
                .simulateNextFrame()
                .simulateTotalCaptureResult(
                    mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
                )
            advanceUntilIdle()
            assertThat(updateDeferred.isCompleted).isFalse()
        }
        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()
        assertThat(updateDeferred.await().status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
    }

    @Test
    fun sessionSubmit3A_forwardsTimeLimit() = testScope.runTest {
        val submitDeferred = cameraGraph.useSession { session ->
            session.submit3A(aeMode = AeMode.ON_ALWAYS_FLASH, timeLimitNs = 500_000_000L)
        }
        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 100_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()
        assertThat(submitDeferred.isCompleted).isFalse()

        cameraGraph
            .simulateNextFrame(advanceClockByNanos = 600_000_000L)
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON)
            )
        advanceUntilIdle()
        assertThat(submitDeferred.await().status).isEqualTo(Result3A.Status.TIME_LIMIT_REACHED)
    }

    @Test
    fun lock3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.lock3A(afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN)

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(checkNotNull(result3A.frameMetadata)[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED)
    }

    @Test
    fun lock3A_abortedTriggerFrame_doesNotLockAfOnNextRepeatingFrame() = testScope.runTest {
        val result3ADeferred = cameraGraph.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        cameraGraph.simulateNextFrame().simulateAbort()
        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        assertThat(result3ADeferred.isCompleted).isFalse()
    }

    @Test
    fun setTorchOn_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred = cameraGraph.setTorchOn()

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        val frameMetadata = checkNotNull(result3A.frameMetadata)
        assertThat(frameMetadata[CaptureResult.FLASH_MODE])
            .isEqualTo(CaptureResult.FLASH_MODE_TORCH)
        assertThat(frameMetadata[CaptureResult.CONTROL_AE_MODE])
            .isEqualTo(CaptureResult.CONTROL_AE_MODE_ON)
    }

    @Test
    fun unlock3A_completesWithStatusOK() = testScope.runTest {
        cameraGraph.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val unlockResultDeferred = cameraGraph.unlock3A(ae = true)

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val unlockResult = unlockResultDeferred.await()
        assertThat(unlockResult.status).isEqualTo(Result3A.Status.OK)
        assertThat(checkNotNull(unlockResult.frameMetadata)[CaptureResult.CONTROL_AE_STATE])
            .isEqualTo(CaptureResult.CONTROL_AE_STATE_CONVERGED)
    }

    @Test
    fun converge3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.converge3A(afBehavior = Converge3ABehavior.AFTER_CURRENT_SCAN)

        cameraGraph.simulateNextFrame().simulateTotalCaptureResult()
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(checkNotNull(result3A.frameMetadata)[CaptureResult.CONTROL_AF_STATE])
            .isEqualTo(CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED)
    }

    @Test
    fun lockThenConverge_happensInOrder() = testScope.runTest {
        cameraGraph.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
        cameraGraph.converge3A(aeBehavior = Converge3ABehavior.AFTER_NEW_SCAN)

        val lockParams = cameraGraph.simulateNextFrame().requestSequence.requiredParameters
        val convergeParams = cameraGraph.simulateNextFrame().requestSequence.requiredParameters
        assertThat(lockParams).containsExactly(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(convergeParams).containsExactly(CaptureRequest.CONTROL_AE_LOCK, false)
    }

    @Test
    fun lockThenUnlock_happensInOrder() = testScope.runTest {
        cameraGraph.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
        cameraGraph.unlock3A(ae = true)

        val lockParams = cameraGraph.simulateNextFrame().requestSequence.requiredParameters
        val unlockParams = cameraGraph.simulateNextFrame().requestSequence.requiredParameters
        assertThat(lockParams).containsExactly(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(unlockParams).containsExactly(CaptureRequest.CONTROL_AE_LOCK, false)
    }

    @Test
    fun lock3A_returnsFrameLimitReachedWithoutLockingByDefault() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 2,
            )
        advanceUntilIdle()

        // Initial repeating request submitted by lock3A for current 3A state update.
        cameraGraph.simulateNextFrame()

        // AF_TRIGGER_CANCEL single capture to start a new scan.
        val cancelFrame = cameraGraph.simulateNextFrame()
        assertThat(cancelFrame.requestSequence.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )
        cancelFrame.simulateTotalCaptureResult(
            mapOf(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            )
        )

        // Drive unconverged repeating frames until frameLimit (2) is exceeded (cancelFrame is
        // frame 0 for the convergence listener, so 3 more frames give delta = 3 > 2).
        repeat(3) {
            val frame = cameraGraph.simulateNextFrame()
            assertThat(frame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
            frame.simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                )
            )
        }
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)
        assertThat(result3A.frameMetadata).isNotNull()

        // Confirm no locking request was submitted after convergence timed out.
        val postTimeoutFrame = cameraGraph.simulateNextFrame()
        assertThat(postTimeoutFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
        assertThat(postTimeoutFrame.requestSequence.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)
    }

    @Test
    fun lock3A_proceedsToLockAfterConvergeFrameLimitReached() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.lock3A(
                aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                frameLimit = 2,
                lockOnConvergeTimeout = true,
            )
        advanceUntilIdle()

        // Initial repeating request submitted by lock3A for current 3A state update.
        cameraGraph.simulateNextFrame()

        // AF_TRIGGER_CANCEL single capture to start a new scan.
        val cancelFrame = cameraGraph.simulateNextFrame()
        assertThat(cancelFrame.requestSequence.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )
        cancelFrame.simulateTotalCaptureResult(
            mapOf(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            )
        )

        // Drive unconverged repeating frames until frameLimit (2) is exceeded (cancelFrame is
        // frame 0 for the convergence listener, so 3 more frames give delta = 3 > 2).
        repeat(3) {
            val frame = cameraGraph.simulateNextFrame()
            assertThat(frame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
            frame.simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                )
            )
        }
        advanceUntilIdle()

        // Convergence hit FRAME_LIMIT_REACHED, so lock3A should now proceed to lock AE and AF
        // without completing early.
        assertThat(result3ADeferred.isCompleted).isFalse()

        // lock3ANow submits a repeating request locking AE, followed by a single capture with
        // AF_TRIGGER_START.
        val lockRepeatingFrame = cameraGraph.simulateNextFrame()
        assertThat(lockRepeatingFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        val afTriggerFrame = cameraGraph.simulateNextFrame()
        assertThat(afTriggerFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(afTriggerFrame.requestSequence.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        afTriggerFrame.simulateTotalCaptureResult(
            mapOf(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
            )
        )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()

        // Subsequent repeating frame should retain CONTROL_AE_LOCK = true.
        val lockedRepeatingFrame = cameraGraph.simulateNextFrame()
        assertThat(lockedRepeatingFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
    }

    @Test
    fun lock3A_returnsSubmitCancelledWithoutLockingWhenCameraStoppedDuringConvergence() =
        testScope.runTest {
            val result3ADeferred =
                cameraGraph.lock3A(
                    aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                    afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                    frameLimit = 10,
                    lockOnConvergeTimeout = true,
                )
            advanceUntilIdle()

            // Initial repeating request, AF_TRIGGER_CANCEL, and one unconverged convergence frame.
            cameraGraph.simulateNextFrame()
            cameraGraph.simulateNextFrame()
            val convergeFrame = cameraGraph.simulateNextFrame()
            assertThat(convergeFrame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
            convergeFrame.simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                )
            )
            assertThat(result3ADeferred.isCompleted).isFalse()

            cameraGraph.simulateCameraStopped()
            advanceUntilIdle()

            val result3A = result3ADeferred.await()
            assertThat(result3A.status).isEqualTo(Result3A.Status.SUBMIT_CANCELLED)

            // Restart camera and confirm AE was never locked (still unlocked from convergence
            // step).
            cameraGraph.simulateCameraStarted()
            advanceUntilIdle()
            val frameAfterRestart = cameraGraph.simulateNextFrame()
            assertThat(frameAfterRestart.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
            assertThat(frameAfterRestart.requestSequence.requiredParameters)
                .doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)
        }

    @Test
    fun state3A_returnsDefaultInitiallyAndReflectsUpdateLockUnlock() = testScope.runTest {
        assertThat(cameraGraph.state3A).isEqualTo(State3A())

        val aeRegion = MeteringRectangle(10, 10, 100, 100, 1)
        val afRegion = MeteringRectangle(20, 20, 100, 100, 2)
        val awbRegion = MeteringRectangle(30, 30, 100, 100, 3)
        val callerAeRegions = mutableListOf(aeRegion)
        val callerAfRegions = mutableListOf(afRegion)
        val callerAwbRegions = mutableListOf(awbRegion)

        cameraGraph.update3A(
            aeMode = AeMode.ON,
            afMode = AfMode.CONTINUOUS_PICTURE,
            awbMode = AwbMode.AUTO,
            controlMode = ControlMode.AUTO,
            flashMode = FlashMode.TORCH,
            aeRegions = callerAeRegions,
            afRegions = callerAfRegions,
            awbRegions = callerAwbRegions,
        )
        advanceUntilIdle()

        // Mutating caller lists after update3A must not corrupt internal 3A state.
        callerAeRegions.clear()
        callerAfRegions.clear()
        callerAwbRegions.clear()

        val afterUpdate = cameraGraph.state3A
        assertThat(afterUpdate)
            .isEqualTo(
                State3A(
                    aeMode = AeMode.ON,
                    afMode = AfMode.CONTINUOUS_PICTURE,
                    awbMode = AwbMode.AUTO,
                    controlMode = ControlMode.AUTO,
                    flashMode = FlashMode.TORCH,
                    aeRegions = listOf(aeRegion),
                    afRegions = listOf(afRegion),
                    awbRegions = listOf(awbRegion),
                )
            )

        cameraGraph.lock3A(
            aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            afLockBehavior = Lock3ABehavior.IMMEDIATE,
            awbLockBehavior = Lock3ABehavior.IMMEDIATE,
        )
        advanceUntilIdle()

        val afterLock = cameraGraph.state3A
        assertThat(afterLock.aeLock).isTrue()
        assertThat(afterLock.afLock).isTrue()
        assertThat(afterLock.awbLock).isTrue()
        assertThat(afterLock.flashMode).isEqualTo(FlashMode.TORCH)

        cameraGraph.unlock3A(ae = true, af = true, awb = true)
        advanceUntilIdle()

        val afterUnlock = cameraGraph.state3A
        assertThat(afterUnlock.aeLock).isFalse()
        assertThat(afterUnlock.afLock).isFalse()
        assertThat(afterUnlock.awbLock).isFalse()
        // Previous snapshot must remain immutable.
        assertThat(afterLock.aeLock).isTrue()
        assertThat(afterLock.afLock).isTrue()
        assertThat(afterLock.awbLock).isTrue()
    }

    @Test
    fun sessionState3A_reflectsUpdatesAndThrowsAfterClose() = testScope.runTest {
        val session = cameraGraph.acquireSession()
        assertThat(session.state3A).isEqualTo(State3A())

        session.update3A(aeMode = AeMode.ON, flashMode = FlashMode.TORCH)
        session.lock3A(
            aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            afLockBehavior = Lock3ABehavior.IMMEDIATE,
        )

        assertThat(session.state3A)
            .isEqualTo(
                State3A(
                    aeMode = AeMode.ON,
                    flashMode = FlashMode.TORCH,
                    aeLock = true,
                    afLock = true,
                )
            )

        session.close()

        assertThrows<IllegalStateException> { session.state3A }
        assertThat(cameraGraph.state3A)
            .isEqualTo(
                State3A(
                    aeMode = AeMode.ON,
                    flashMode = FlashMode.TORCH,
                    aeLock = true,
                    afLock = true,
                )
            )
    }

    @Test
    fun closeGraph_completesPendingSession3AAsCancelledAndRejectsSubsequentSession3A() =
        testScope.runTest {
            val session = cameraGraph.acquireSession()
            val pendingUpdate = session.update3A(aeMode = AeMode.OFF)
            assertThat(pendingUpdate.isCompleted).isFalse()

            cameraGraph.close()
            advanceUntilIdle()

            assertThat(pendingUpdate.isCompleted).isTrue()
            assertThat(pendingUpdate.await().status).isEqualTo(Result3A.Status.SUBMIT_CANCELLED)

            // Post-close 3A calls on an already-acquired session must complete immediately instead
            // of waiting unboundedly for frames.
            val postCloseUpdate = session.update3A(aeMode = AeMode.ON)
            assertThat(postCloseUpdate.isCompleted).isTrue()
            assertThat(postCloseUpdate.await().status).isEqualTo(Result3A.Status.SUBMIT_FAILED)

            session.close()
        }
}
