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
import android.util.Size
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.Converge3ABehavior
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.test.core.app.ApplicationProvider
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

        val frame = cameraGraph.simulateNextFrame()
        frame.simulateTotalCaptureResult(
            mapOf(CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_OFF)
        )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()
    }

    @Test
    fun lock3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.lock3A(afLockBehavior = Lock3ABehavior.AFTER_CURRENT_SCAN)

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                )
            )

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                )
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()
    }

    @Test
    fun setTorchOn_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred = cameraGraph.setTorchOn()

        val frame = cameraGraph.simulateNextFrame()
        frame.simulateTotalCaptureResult(
            mapOf(
                CaptureResult.FLASH_MODE to CaptureResult.FLASH_MODE_TORCH,
                CaptureResult.CONTROL_AE_MODE to CaptureResult.CONTROL_AE_MODE_ON,
            )
        )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()
    }

    @Test
    fun unlock3A_completesWithStatusOK() = testScope.runTest {
        val unlockResultDeferred = cameraGraph.unlock3A(ae = true)

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING)
            )
        advanceUntilIdle()

        assertThat(unlockResultDeferred.await().status).isEqualTo(Result3A.Status.OK)
        assertThat(unlockResultDeferred.await().frameMetadata).isNotNull()
    }

    @Test
    fun converge3A_completesWithStatusOK() = testScope.runTest {
        val result3ADeferred =
            cameraGraph.converge3A(afBehavior = Converge3ABehavior.AFTER_CURRENT_SCAN)

        cameraGraph
            .simulateNextFrame()
            .simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                )
            )
        advanceUntilIdle()

        val result3A = result3ADeferred.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        assertThat(result3A.frameMetadata).isNotNull()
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
}
