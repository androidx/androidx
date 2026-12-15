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

package androidx.camera.camera2.pipe.framegraph

import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.util.Size
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.AfMode
import androidx.camera.camera2.pipe.AwbMode
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.ControlMode
import androidx.camera.camera2.pipe.FlashMode
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.FrameBuffer
import androidx.camera.camera2.pipe.FrameBuffers.tryPeekFirst
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.FrameGraph.Companion.captureWith
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.FrameReference.Companion.acquire
import androidx.camera.camera2.pipe.GraphState.GraphStateStarting
import androidx.camera.camera2.pipe.GraphState.GraphStateStopped
import androidx.camera.camera2.pipe.GraphState.GraphStateStopping
import androidx.camera.camera2.pipe.InputRequest
import androidx.camera.camera2.pipe.InputStream
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.Result3A
import androidx.camera.camera2.pipe.State3A
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.TagBundle
import androidx.camera.camera2.pipe.tagsOf
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator.FrameSimulator
import androidx.camera.camera2.pipe.testing.CameraPipeSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isAbort
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isCapture
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRepeating
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isStopRepeating
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requests
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeMetadata.Companion.TEST_KEY
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FrameGraphSimulator
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@org.robolectric.annotation.Config(sdk = [org.robolectric.annotation.Config.TARGET_SDK])
class FrameGraphImplTest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context
    private val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val streamConfig1 =
        CameraStream.Config.create(
            Size(640, 480),
            StreamFormat.YUV_420_888,
            imageSourceConfig = androidx.camera.camera2.pipe.ImageSourceConfig(capacity = 10),
        )
    private val streamConfig2 = CameraStream.Config.create(Size(1080, 720), StreamFormat.PRIVATE)

    private val streamConfig3 =
        CameraStream.Config.create(
            Size(640, 480),
            StreamFormat.RAW10,
            imageSourceConfig = androidx.camera.camera2.pipe.ImageSourceConfig(capacity = 2),
        )

    private val graphConfig =
        CameraGraph.Config(
            camera = metadata.camera,
            streams = listOf(streamConfig1, streamConfig2, streamConfig3),
        )

    private val cameraPipeSimulator =
        CameraPipeSimulator.create(testScope, context, listOf(metadata))
    private val frameGraph: FrameGraphSimulator =
        cameraPipeSimulator.createFrameGraph(FrameGraph.Config(graphConfig))

    private fun initialize(scope: TestScope) {
        frameGraph.start()
        frameGraph.initializeSurfaces()
        frameGraph.simulateCameraStarted()
        scope.advanceUntilIdle()
    }

    @Test
    fun startFrameGraph_CameraGraphStarts() = testScope.runTest {
        assertThat(frameGraph.graphState.value).isEqualTo(GraphStateStopped)
        frameGraph.start()
        assertThat(frameGraph.graphState.value).isEqualTo(GraphStateStarting)
    }

    @Test
    fun stopFrameGraph_CameraGraphStops() = testScope.runTest {
        frameGraph.start()
        assertThat(frameGraph.graphState.value).isEqualTo(GraphStateStarting)

        frameGraph.stop()

        assertThat(frameGraph.graphState.value).isEqualTo(GraphStateStopping)
    }

    @Test
    fun setIsForeground_propagatesToCameraGraph() = testScope.runTest {
        val cameraGraph = checkNotNull(frameGraph.unwrapAs(CameraGraph::class.java))
        val cameraController = cameraPipeSimulator.fakeCameraBackend.cameraControllers.single()
        assertThat(frameGraph.isForeground).isTrue()
        assertThat(cameraGraph.isForeground).isTrue()
        assertThat(cameraController.isForeground).isTrue()

        frameGraph.isForeground = false

        assertThat(frameGraph.isForeground).isFalse()
        assertThat(cameraGraph.isForeground).isFalse()
        assertThat(cameraController.isForeground).isFalse()

        frameGraph.isForeground = true

        assertThat(frameGraph.isForeground).isTrue()
        assertThat(cameraGraph.isForeground).isTrue()
        assertThat(cameraController.isForeground).isTrue()
    }

    @Test
    fun captureWithSingleStream_repeatingRequestUpdates() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id

        frameGraph.captureWith(setOf(stream))

        val frame = frameGraph.simulateNextFrame()
        assertThat(frame.request.streams).isEqualTo(listOf(stream))
    }

    @Test
    fun captureWithMultipleStreams_repeatingRequestUpdates() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id

        frameGraph.captureWith(setOf(stream1, stream2))

        val frame = frameGraph.simulateNextFrame()
        assertThat(frame.request.streams).isEqualTo(listOf(stream1, stream2))
    }

    @Test
    fun captureWithMultipleStreamsAndParameters_repeatingRequestUpdates() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id

        frameGraph.captureWith(
            setOf(stream1, stream2),
            mapOf(CAPTURE_REQUEST_KEY to 2, TEST_NULLABLE_KEY to null, TEST_KEY to 5),
        )

        val frame = frameGraph.simulateNextFrame()
        assertThat(frame.request.streams).isEqualTo(listOf(stream1, stream2))
        val parameters: Map<CaptureRequest.Key<*>, Any?> =
            mapOf(CAPTURE_REQUEST_KEY to 2, TEST_NULLABLE_KEY to null)
        assertThat(frame.request.parameters).isEqualTo(parameters)
        val extras: Map<Metadata.Key<*>, Any?> = mapOf(TEST_KEY to 5)
        assertThat(frame.request.extras).isEqualTo(extras)
    }

    @Test
    fun captureWithConflictingParameters_throwException() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id
        frameGraph.captureWith(setOf(stream1, stream2), mapOf(CAPTURE_REQUEST_KEY to 2))

        assertThrows<IllegalStateException> {
            frameGraph.captureWith(setOf(stream1, stream2), mapOf(CAPTURE_REQUEST_KEY to 3))
        }
    }

    @Test
    fun captureWithNullParameter_propagatesNullToRequest() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id

        val buffer1 = frameGraph.captureWith(setOf(stream), mapOf(TEST_NULLABLE_KEY to 42))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .containsEntry(TEST_NULLABLE_KEY, 42)
        buffer1.close()

        val buffer2 = frameGraph.captureWith(setOf(stream), mapOf(TEST_NULLABLE_KEY to null))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .containsEntry(TEST_NULLABLE_KEY, null)

        buffer2.close()
    }

    @Test
    fun captureWithNullParameter_nullToNonNullToNull() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id

        val buffer1 = frameGraph.captureWith(setOf(stream), mapOf(TEST_NULLABLE_KEY to null))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .containsEntry(TEST_NULLABLE_KEY, null)
        buffer1.close()
        advanceUntilIdle()

        val buffer2 = frameGraph.captureWith(setOf(stream), mapOf(TEST_NULLABLE_KEY to 42))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .containsEntry(TEST_NULLABLE_KEY, 42)
        buffer2.close()
        advanceUntilIdle()

        val buffer3 = frameGraph.captureWith(setOf(stream), mapOf(TEST_NULLABLE_KEY to null))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .containsEntry(TEST_NULLABLE_KEY, null)
        buffer3.close()
    }

    @Test
    fun detachAllStream_stopRepeating() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id

        val buffer =
            frameGraph.captureWith(setOf(stream1, stream2), mapOf(CAPTURE_REQUEST_KEY to 2))
        assertThat(frameGraph.simulateNextFrame().request.streams)
            .isEqualTo(listOf(stream1, stream2))

        buffer.close()
        assertThrows<IllegalStateException> { frameGraph.simulateNextFrame() }
    }

    @Test
    fun testAcquireSession() = testScope.runTest {
        val session = frameGraph.acquireSession()
        assertThat(session).isNotNull()
    }

    @Test
    fun testAcquireSessionOrNull() = testScope.runTest {
        val session = frameGraph.acquireSessionOrNull()
        assertThat(session).isNotNull()
    }

    @Test
    fun testAcquireSessionOrNullAfterAcquireSession() = testScope.runTest {
        val session = frameGraph.acquireSession()
        assertThat(session).isNotNull()

        // Since a session is already active, an attempt to acquire another session will fail.
        val session1 = frameGraph.acquireSessionOrNull()
        assertThat(session1).isNull()

        // Closing an active session should allow a new session instance to be created.
        session.close()
        advanceUntilIdle()

        val session2 = frameGraph.acquireSessionOrNull()
        assertThat(session2).isNotNull()
    }

    @Test
    fun testUseSessionClosesAndDoesNotBlock() = testScope.runTest {
        initialize(this)
        val events = mutableListOf<Int>()
        frameGraph.useSession { events += 1 }
        frameGraph.useSession { events += 2 }

        assertThat(events).containsExactly(1, 2).inOrder()
    }

    @Test
    fun testUseSessionInClosesAndDoesNotBlock() = testScope.runTest {
        initialize(this)
        val events = mutableListOf<Int>()
        val scope = CoroutineScope(Job())
        val job1 = frameGraph.useSessionIn(this) { events += 1 }
        val job2 = frameGraph.useSessionIn(scope) { events += 2 }
        job1.await()
        job2.await()

        assertThat(events.size).isEqualTo(2)
    }

    @Test
    fun useSession_invalidatesSessionAfterClosure_revertsCaptureStreams() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id
        val initialStreams = listOf(stream1)
        val repeatingRequestStreams = listOf(stream2)

        frameGraph.captureWith(initialStreams.toSet())

        assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
        frameGraph.useSession {
            it.startRepeating(Request(streams = repeatingRequestStreams))
            assertThat(frameGraph.simulateNextFrame().request.streams)
                .isEqualTo(repeatingRequestStreams)
        }

        assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
    }

    @Test
    fun useSession_invalidatesSessionAfterClosure_revertsParameters() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val repeatingRequestParameters =
            mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.SCALER_CROP_REGION to Rect())

        frameGraph.start()
        frameGraph.captureWith(streamIds = setOf(stream))
        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .isEqualTo(emptyMap<CaptureRequest.Key<*>, Any>())

        frameGraph.useSession {
            it.startRepeating(
                Request(streams = listOf(stream), parameters = repeatingRequestParameters)
            )
            assertThat(frameGraph.simulateNextFrame().request.parameters)
                .isEqualTo(repeatingRequestParameters)
        }

        assertThat(frameGraph.simulateNextFrame().request.parameters)
            .isEqualTo(emptyMap<CaptureRequest.Key<*>, Any>())
    }

    @Test
    fun useSession_invalidatesSessionAfterClosure_revertsBothStreamsAndParameters() =
        testScope.runTest {
            initialize(this)
            val stream1 = frameGraph.streams[streamConfig1]!!.id
            val stream2 = frameGraph.streams[streamConfig2]!!.id
            val initialStreams = listOf(stream1)
            val repeatingRequestStreams = listOf(stream2)
            val initialParameters = emptyMap<CaptureRequest.Key<*>, Any>()
            val repeatingRequestParameters =
                mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.SCALER_CROP_REGION to Rect())

            frameGraph.captureWith(initialStreams.toSet(), initialParameters.toMap())
            assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
            assertThat(frameGraph.simulateNextFrame().request.parameters)
                .isEqualTo(initialParameters)
            frameGraph.useSession {
                it.startRepeating(
                    Request(
                        streams = repeatingRequestStreams,
                        parameters = repeatingRequestParameters,
                    )
                )
                assertThat(frameGraph.simulateNextFrame().request.streams)
                    .isEqualTo(repeatingRequestStreams)
                assertThat(frameGraph.simulateNextFrame().request.parameters)
                    .isEqualTo(repeatingRequestParameters)
            }

            assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
            assertThat(frameGraph.simulateNextFrame().request.parameters)
                .isEqualTo(initialParameters)
        }

    @Test
    fun useSession_invalidatesSessionAfterClosure_restores3A() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val initialStreams = listOf(stream1)
        val initialParameters = emptyMap<CaptureRequest.Key<*>, Any>()
        val frameGraph3AParameters =
            mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.CONTROL_AE_LOCK to true)

        frameGraph.captureWith(initialStreams.toSet(), initialParameters.toMap())
        advanceUntilIdle()

        frameGraph.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
        frameGraph.simulateNextFrame()
        assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
            .isEqualTo(frameGraph3AParameters)

        frameGraph.useSession {
            it.unlock3A(ae = true)
            assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
                .isEqualTo(
                    mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.CONTROL_AE_LOCK to false)
                )
        }

        assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
            .isEqualTo(frameGraph3AParameters)
    }

    @Test
    fun useSession_lock3AConvergeTimeout_returnsEarlyWithoutLockingByDefault() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream1))
        advanceUntilIdle()
        frameGraph.simulateNextFrame()

        val session = frameGraph.acquireSession()
        try {
            val sessionLockResult = async {
                session
                    .lock3A(
                        aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                        afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                        frameLimit = 2,
                    )
                    .await()
            }
            advanceUntilIdle()

            // Initial repeating request submitted by lock3A for current 3A state update.
            frameGraph.simulateNextFrame()

            // AF_TRIGGER_CANCEL single capture to start a new scan.
            val cancelFrame = frameGraph.simulateNextFrame()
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

            // Drive unconverged frames past frameLimit = 2 (cancelFrame is frame 0 for the
            // convergence listener, so 3 more frames give delta = 3 > 2).
            repeat(3) {
                val frame = frameGraph.simulateNextFrame()
                assertThat(frame.requestSequence.requiredParameters)
                    .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
                frame.simulateTotalCaptureResult(
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                    )
                )
            }
            advanceUntilIdle()

            val result3A = sessionLockResult.await()
            assertThat(result3A.status).isEqualTo(Result3A.Status.FRAME_LIMIT_REACHED)

            // Confirm no locking request was submitted while session is still active.
            val postTimeoutFrame = frameGraph.simulateNextFrame()
            assertThat(postTimeoutFrame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
            assertThat(postTimeoutFrame.requestSequence.requiredParameters)
                .doesNotContainKey(CaptureRequest.CONTROL_AF_TRIGGER)
        } finally {
            session.close()
            buffer.close()
        }
    }

    @Test
    fun useSession_lock3AConvergeTimeout_locksAndResetsOnClose() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream1))
        advanceUntilIdle()
        frameGraph.simulateNextFrame()

        val sessionLockResult = async {
            frameGraph.useSession { session ->
                session
                    .lock3A(
                        aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                        afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                        frameLimit = 2,
                        lockOnConvergeTimeout = true,
                    )
                    .await()
            }
        }
        advanceUntilIdle()

        // Initial repeating request submitted by lock3A for current 3A state update.
        frameGraph.simulateNextFrame()

        // AF_TRIGGER_CANCEL single capture to start a new scan.
        val cancelFrame = frameGraph.simulateNextFrame()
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

        // Drive unconverged frames past frameLimit = 2 (cancelFrame is frame 0 for the convergence
        // listener, so 3 more frames give delta = 3 > 2).
        repeat(3) {
            val frame = frameGraph.simulateNextFrame()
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

        // Still in session awaiting lock phase after convergence timed out.
        assertThat(sessionLockResult.isCompleted).isFalse()

        // lock3ANow submits a repeating request locking AE, followed by a single capture with
        // AF_TRIGGER_START.
        val lockRepeatingFrame = frameGraph.simulateNextFrame()
        assertThat(lockRepeatingFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

        val lockTriggerFrame = frameGraph.simulateNextFrame()
        assertThat(lockTriggerFrame.requestSequence.requiredParameters)
            .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
        assertThat(lockTriggerFrame.requestSequence.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START,
            )
        lockTriggerFrame.simulateTotalCaptureResult(
            mapOf(
                CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
            )
        )
        advanceUntilIdle()

        val result3A = sessionLockResult.await()
        assertThat(result3A.status).isEqualTo(Result3A.Status.OK)

        // Closing FrameGraph.Session invokes reset3A (restoring repeating state without AE lock
        // and triggering AF_TRIGGER_CANCEL) and flushes FrameGraphBuffers.
        val resetRepeatingFrame = frameGraph.simulateNextFrame()
        assertThat(resetRepeatingFrame.requestSequence.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AE_LOCK)

        val resetAfFrame = frameGraph.simulateNextFrame()
        assertThat(resetAfFrame.requestSequence.requiredParameters)
            .containsEntry(
                CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_CANCEL,
            )
        assertThat(resetAfFrame.requestSequence.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AE_LOCK)

        val postResetRepeatingFrame = frameGraph.simulateNextFrame()
        assertThat(postResetRepeatingFrame.requestSequence.requiredParameters)
            .doesNotContainKey(CaptureRequest.CONTROL_AE_LOCK)
        buffer.close()
    }

    @Test
    fun lock3A_convergeTimeoutWithLockOnConvergeTimeout_proceedsToLock() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream1))
        try {
            advanceUntilIdle()
            frameGraph.simulateNextFrame()

            val result3ADeferred =
                frameGraph.lock3A(
                    aeLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                    afLockBehavior = Lock3ABehavior.AFTER_NEW_SCAN,
                    frameLimit = 2,
                    lockOnConvergeTimeout = true,
                )
            advanceUntilIdle()

            // Initial repeating request submitted by lock3A for current 3A state update.
            frameGraph.simulateNextFrame()

            // AF_TRIGGER_CANCEL single capture to start a new scan.
            val cancelFrame = frameGraph.simulateNextFrame()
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

            // Drive unconverged frames past frameLimit = 2.
            repeat(3) {
                val frame = frameGraph.simulateNextFrame()
                assertThat(frame.requestSequence.requiredParameters)
                    .containsEntry(CaptureRequest.CONTROL_AE_LOCK, false)
                frame.simulateTotalCaptureResult(
                    mapOf(
                        CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_SEARCHING,
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
                    )
                )
            }
            advanceUntilIdle()

            assertThat(result3ADeferred.isCompleted).isFalse()

            val lockRepeatingFrame = frameGraph.simulateNextFrame()
            assertThat(lockRepeatingFrame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)

            val lockTriggerFrame = frameGraph.simulateNextFrame()
            assertThat(lockTriggerFrame.requestSequence.requiredParameters)
                .containsEntry(CaptureRequest.CONTROL_AE_LOCK, true)
            assertThat(lockTriggerFrame.requestSequence.requiredParameters)
                .containsEntry(
                    CaptureRequest.CONTROL_AF_TRIGGER,
                    CaptureRequest.CONTROL_AF_TRIGGER_START,
                )
            lockTriggerFrame.simulateTotalCaptureResult(
                mapOf(
                    CaptureResult.CONTROL_AE_STATE to CaptureResult.CONTROL_AE_STATE_LOCKED,
                    CaptureResult.CONTROL_AF_STATE to CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
                )
            )
            advanceUntilIdle()

            val result3A = result3ADeferred.await()
            assertThat(result3A.status).isEqualTo(Result3A.Status.OK)
        } finally {
            buffer.close()
        }
    }

    @Test
    fun useSession_invalidatesSessionAfterClosure_revertsStreamsAndParametersAnd3A() =
        testScope.runTest {
            initialize(this)
            val stream1 = frameGraph.streams[streamConfig1]!!.id
            val stream2 = frameGraph.streams[streamConfig2]!!.id
            val initialStreams = listOf(stream1)
            val repeatingRequestStreams = listOf(stream2)
            val initialParameters = emptyMap<CaptureRequest.Key<*>, Any>()
            val repeatingRequestParameters =
                mapOf<CaptureRequest.Key<*>, Any>(CaptureRequest.SCALER_CROP_REGION to Rect())
            val frameGraph3AParameters =
                mapOf<CaptureRequest.Key<*>, Any>(
                    CaptureRequest.CONTROL_AF_MODE to AfMode.AUTO.value
                )

            frameGraph.captureWith(initialStreams.toSet(), initialParameters.toMap())
            assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
            assertThat(frameGraph.simulateNextFrame().request.parameters)
                .isEqualTo(initialParameters)

            frameGraph.update3A(afMode = AfMode.AUTO)
            assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
                .isEqualTo(frameGraph3AParameters)

            frameGraph.useSession {
                it.startRepeating(
                    Request(
                        streams = repeatingRequestStreams,
                        parameters = repeatingRequestParameters,
                    )
                )
                assertThat(frameGraph.simulateNextFrame().request.streams)
                    .isEqualTo(repeatingRequestStreams)
                assertThat(frameGraph.simulateNextFrame().request.parameters)
                    .isEqualTo(repeatingRequestParameters)

                it.update3A(afMode = AfMode.MACRO)
                assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
                    .isEqualTo(
                        mapOf<CaptureRequest.Key<*>, Any>(
                            CaptureRequest.CONTROL_AF_MODE to AfMode.MACRO.value
                        )
                    )
            }

            // Simulate a few requests to invalidate the FrameBuffer(s) when session closes.
            frameGraph.simulateNextFrame()

            assertThat(frameGraph.simulateNextFrame().request.streams).isEqualTo(initialStreams)
            assertThat(frameGraph.simulateNextFrame().request.parameters)
                .isEqualTo(initialParameters)
            assertThat(frameGraph.simulateNextFrame().requestSequence.requiredParameters)
                .isEqualTo(frameGraph3AParameters)
        }

    @Test
    fun capture_returnsPendingFrameCaptureImmediately() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))

        assertThat(frameCapture).isNotNull()
        assertThat(frameCapture.status).isEqualTo(OutputStatus.PENDING)
    }

    @Test
    fun capture_waitsForActiveSessionLock() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val session = frameGraph.acquireSession()

        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))
        advanceUntilIdle()

        assertThat(frameCapture.status).isEqualTo(OutputStatus.PENDING)

        session.close()

        val frame = frameGraph.simulateNextFrame()
        assertThat(frame.request.streams).isEqualTo(listOf(streamId))
        assertThat(frameCapture.status).isEqualTo(OutputStatus.AVAILABLE)
    }

    @Test
    fun captureBurst_linksAllCaptures() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id
        val requests =
            listOf(Request(streams = listOf(streamId)), Request(streams = listOf(streamId)))

        val session = frameGraph.acquireSession()
        val frameCaptures = frameGraph.capture(requests)

        assertThat(frameCaptures).hasSize(2)
        frameCaptures.forEach { assertThat(it.status).isEqualTo(OutputStatus.PENDING) }

        session.close()

        frameGraph.simulateNextFrame()
        frameGraph.simulateNextFrame()

        frameCaptures.forEach { assertThat(it.status).isEqualTo(OutputStatus.AVAILABLE) }
    }

    @Test
    fun capture_whenClosed_isAborted() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        frameGraph.close()
        advanceUntilIdle()

        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))
        advanceUntilIdle()

        assertThat(frameCapture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
    }

    @Test
    fun capture_handlesCancellationDuringLockContention() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val session = frameGraph.acquireSession()
        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))

        frameGraph.close()
        advanceUntilIdle()

        assertThat(frameCapture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)

        session.close()
        advanceUntilIdle()
    }

    @Test
    fun capture_statusReportsCorrectTerminalState() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val session = frameGraph.acquireSession()
        val captureToAbort = frameGraph.capture(Request(streams = listOf(streamId)))

        frameGraph.close()
        advanceUntilIdle()

        assertThat(captureToAbort.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
        session.close()
    }

    @Test
    fun capture_awaitFrameReturnsNullIfAborted() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val session = frameGraph.acquireSession()
        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))

        frameGraph.close()
        advanceUntilIdle()

        val result = frameCapture.awaitFrame()
        assertThat(result).isNull()

        session.close()
    }

    @Test
    fun capture_withoutManagedStreamsCompletesWithFrameInfo() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig2]!!.id

        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))

        val imagesAvailable = atomic(false)
        val completed = atomic(false)
        val listener =
            object : Frame.Listener {
                override fun onFrameStarted(
                    frameNumber: CameraFrameNumber,
                    frameTimestamp: CameraTimestamp,
                ) {}

                override fun onFrameInfoAvailable() {}

                override fun onImagesAvailable() {
                    imagesAvailable.value = true
                }

                override fun onFrameComplete() {
                    completed.value = true
                }
            }

        val simulatedFrame = frameGraph.simulateNextFrame()
        simulatedFrame.simulateComplete(emptyMap())
        advanceUntilIdle()

        val frame = frameCapture.getFrame()
        advanceUntilIdle()
        checkNotNull(frame)

        frame.addListener(listener)
        advanceUntilIdle()

        frame.awaitFrameInfo()
        advanceUntilIdle()

        assertThat(imagesAvailable.value).isTrue()
        assertThat(completed.value).isTrue()

        assertThat(frame.imageStatus(streamId)).isEqualTo(OutputStatus.UNAVAILABLE)
    }

    @Test
    fun close_withPendingFrameListener_invokesOnFrameComplete() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id
        val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))

        val frameStarted = atomic(false)
        val frameInfoAvailable = atomic(false)
        val imagesAvailable = atomic(false)
        val completed = atomic(false)
        val listener =
            object : Frame.Listener {
                override fun onFrameStarted(
                    frameNumber: CameraFrameNumber,
                    frameTimestamp: CameraTimestamp,
                ) {
                    frameStarted.value = true
                }

                override fun onFrameInfoAvailable() {
                    frameInfoAvailable.value = true
                }

                override fun onImagesAvailable() {
                    imagesAvailable.value = true
                }

                override fun onFrameComplete() {
                    completed.value = true
                }
            }

        frameGraph.simulateNextFrame()
        advanceUntilIdle()

        val frame = checkNotNull(frameCapture.getFrame())
        frame.addListener(listener)
        advanceUntilIdle()
        assertThat(frameStarted.value).isTrue()
        assertThat(completed.value).isFalse()

        // Closing the graph cancels graphScope right after frameDistributor.close(); pending
        // listener callbacks must still complete via cameraPipeScope.
        frameGraph.close()
        advanceUntilIdle()

        assertThat(frameInfoAvailable.value).isTrue()
        assertThat(imagesAvailable.value).isTrue()
        assertThat(completed.value).isTrue()

        frame.close()
        frameCapture.close()
    }

    @Test
    fun capture_orderingIsPreservedUnderLockContention() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val requestA = Request(streams = listOf(streamId))
        val requestB = Request(streams = listOf(streamId))

        val session = frameGraph.acquireSession()

        val frameGraphCapture = frameGraph.capture(requestA)
        advanceUntilIdle()

        val sessionCapture = session.capture(requestB)
        advanceUntilIdle()

        assertThat(frameGraphCapture.status).isEqualTo(OutputStatus.PENDING)

        session.close()

        val firstSimulatedFrame = frameGraph.simulateNextFrame()
        val secondSimulatedFrame = frameGraph.simulateNextFrame()

        val frameB = sessionCapture.getFrame()
        assertThat(frameB).isNotNull()
        assertThat(sessionCapture.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameB!!.frameNumber).isEqualTo(firstSimulatedFrame.frameNumber)

        val frameA = frameGraphCapture.getFrame()
        assertThat(frameA).isNotNull()
        assertThat(frameGraphCapture.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameA!!.frameNumber).isEqualTo(secondSimulatedFrame.frameNumber)

        assertThat(frameB.frameNumber.value).isLessThan(frameA.frameNumber.value)
    }

    @Test
    fun capture_identicalRequestOrderingUnderLockContention() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val sharedRequest = Request(streams = listOf(streamId))

        val session = frameGraph.acquireSession()

        val frameGraphCapture = frameGraph.capture(sharedRequest)
        advanceUntilIdle()

        val sessionCapture = session.capture(sharedRequest)
        advanceUntilIdle()

        assertThat(frameGraphCapture.status).isEqualTo(OutputStatus.PENDING)

        session.close()

        val firstSimulatedFrame = frameGraph.simulateNextFrame()
        val secondSimulatedFrame = frameGraph.simulateNextFrame()

        val frameFromSession = sessionCapture.getFrame()
        assertThat(frameFromSession).isNotNull()
        assertThat(sessionCapture.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameFromSession!!.frameNumber).isEqualTo(firstSimulatedFrame.frameNumber)

        val frameFromFG = frameGraphCapture.getFrame()
        assertThat(frameFromFG).isNotNull()
        assertThat(frameGraphCapture.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameFromFG!!.frameNumber).isEqualTo(secondSimulatedFrame.frameNumber)

        assertThat(frameFromSession.frameNumber.value).isLessThan(frameFromFG.frameNumber.value)
    }

    @Test
    fun capture_multipleIndividualCalls_areBatchedUnderContention() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig1]!!.id

        val session = frameGraph.acquireSession()

        val capture1 = frameGraph.capture(Request(streams = listOf(streamId)))
        val capture2 = frameGraph.capture(Request(streams = listOf(streamId)))
        val capture3 = frameGraph.capture(Request(streams = listOf(streamId)))

        advanceUntilIdle()

        assertThat(capture1.status).isEqualTo(OutputStatus.PENDING)
        assertThat(capture2.status).isEqualTo(OutputStatus.PENDING)
        assertThat(capture3.status).isEqualTo(OutputStatus.PENDING)

        session.close()

        frameGraph.simulateNextFrame()
        frameGraph.simulateNextFrame()
        frameGraph.simulateNextFrame()

        assertThat(capture1.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(capture2.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(capture3.status).isEqualTo(OutputStatus.AVAILABLE)
    }

    @Test
    fun drain_clearsBuffers() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id
        val buffer1 = frameGraph.captureWith(setOf(stream1), capacity = 10)
        val buffer2 = frameGraph.captureWith(setOf(stream2), capacity = 10)
        repeat(5) { frameGraph.simulateNextFrame() }
        assertThat(buffer1.size.value).isEqualTo(5)
        assertThat(buffer2.size.value).isEqualTo(5)

        frameGraph.drain(stream1)
        advanceUntilIdle()

        assertThat(buffer1.size.value).isEqualTo(0)
        assertThat(buffer2.size.value).isEqualTo(5)

        frameGraph.drain(stream2)
        advanceUntilIdle()

        assertThat(buffer1.size.value).isEqualTo(0)
        assertThat(buffer2.size.value).isEqualTo(0)
    }

    @Test
    fun drain_flushesImageSource() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val imageSource = cameraPipeSimulator.fakeImageSources[stream]
        assertThat(imageSource).isNotNull()
        assertThat(imageSource!!.isFlushed).isFalse()

        frameGraph.drain(stream)
        advanceUntilIdle()

        assertThat(imageSource.isFlushed).isTrue()

        frameGraph.simulateImage(stream, 100)
        assertThat(imageSource.isFlushed).isFalse()

        frameGraph.drain(stream)
        advanceUntilIdle()

        assertThat(imageSource.isFlushed).isTrue()
    }

    @Test
    fun capture_withStreamSmallCapacity_doesNotDropImages() = testScope.runTest {
        initialize(this)
        val streamId = frameGraph.streams[streamConfig3]!!.id

        // Request a buffer to hold our 2 images
        val buffer = frameGraph.captureWith(setOf(streamId), capacity = 2)

        // Simulate the first frame and its image
        val frame1 = frameGraph.simulateNextFrame()
        frame1.simulateImage(streamId)

        // Simulate the second frame and its image
        val frame2 = frameGraph.simulateNextFrame()
        frame2.simulateImage(streamId)
        advanceUntilIdle()

        val firstFrame = buffer.peekFirstReference()?.acquire()
        val firstImage = firstFrame?.getImage(streamId)
        assertThat(firstImage).isNotNull()

        val lastFrame = buffer.peekLastReference()?.acquire()
        val lastImage = lastFrame?.getImage(streamId)
        assertThat(lastImage).isNotNull()

        firstImage?.close()
        lastImage?.close()
        buffer.close()
    }

    @Test
    fun multiple_captureWith_doesNotExhaustUnrelatedStream() = testScope.runTest {
        initialize(this)

        val streamId1 = frameGraph.streams[streamConfig1]!!.id
        val streamId3 = frameGraph.streams[streamConfig3]!!.id

        val buffer1 = frameGraph.captureWith(setOf(streamId1), capacity = 10)
        val buffer3 = frameGraph.captureWith(setOf(streamId3), capacity = 2)

        // Buffer1 has size=10, and it contains stream1 which has size 10. Buffer3 has size=2,
        // and it contains stream3, which has size=2.
        //
        // We simulate 8 frames.
        // If each frame in buffer1 accidentally holds reference to images from stream3, then
        // the first two images from stream3 will not be released until the first two Frames
        // from buffer1 are evicted. It will lead to new images being dropped from stream3.
        //
        // If that's not the case then this loop should run without any error.
        repeat(8) {
            val simulatedFrame = frameGraph.simulateNextFrame()
            simulatedFrame.simulateImages()
            advanceUntilIdle()

            val frame = buffer3.tryPeekFirst()!!
            advanceUntilIdle()
            val image = frame.getImage(streamId3)!!

            image.close()
            frame.close()
        }

        buffer1.close()
        buffer3.close()
    }

    @Test
    fun capture_withSubsetOfStreams_onlyBuffersMatchingFrameBuffers() = testScope.runTest {
        initialize(this)
        val stream1 = frameGraph.streams[streamConfig1]!!.id
        val stream2 = frameGraph.streams[streamConfig2]!!.id

        val buffer1 = frameGraph.captureWith(setOf(stream1), capacity = 2)
        val buffer2 = frameGraph.captureWith(setOf(stream2), capacity = 2)

        val f1 = frameGraph.simulateNextFrame()
        val f2 = frameGraph.simulateNextFrame()
        advanceUntilIdle()

        assertThat(buffer1.peekAllReferences().map { it.frameNumber })
            .containsExactly(f1.frameNumber, f2.frameNumber)
            .inOrder()
        assertThat(buffer2.peekAllReferences().map { it.frameNumber })
            .containsExactly(f1.frameNumber, f2.frameNumber)
            .inOrder()

        // Submit a single capture requesting only stream2.
        val capture = frameGraph.capture(Request(streams = listOf(stream2)))
        val f3 = frameGraph.simulateNextFrame()
        advanceUntilIdle()

        // buffer1 (stream1) should ignore f3 and preserve [f1, f2].
        assertThat(buffer1.peekAllReferences().map { it.frameNumber })
            .containsExactly(f1.frameNumber, f2.frameNumber)
            .inOrder()
        // buffer2 (stream2) should buffer f3 and evict f1 -> [f2, f3].
        assertThat(buffer2.peekAllReferences().map { it.frameNumber })
            .containsExactly(f2.frameNumber, f3.frameNumber)
            .inOrder()

        capture.close()
        buffer1.close()
        buffer2.close()
    }

    @Test
    fun captureWith_tagSets_sessionCaptureOnlyReachesMatchingBuffers() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val bufferA =
            frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("a")), capacity = 10)
        val bufferB =
            frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("b")), capacity = 10)
        val untaggedBuffer = frameGraph.captureWith(setOf(stream), capacity = 10)
        advanceUntilIdle()

        // A capture tagged for "a" is only added to bufferA and to the buffer without tags.
        val captureRequest =
            Request(streams = listOf(stream), extras = mapOf(TAG_KEY to tagsOf("a")))
        val capture = frameGraph.useSession { session -> session.capture(captureRequest) }
        val frames = simulateFramesUntil(captureRequest)
        val capturedFrame = frames.last()
        advanceUntilIdle()

        assertThat(capture.getFrame()!!.frameNumber).isEqualTo(capturedFrame.frameNumber)
        assertThat(bufferA.frameNumbers()).contains(capturedFrame.frameNumber)
        assertThat(bufferB.frameNumbers()).doesNotContain(capturedFrame.frameNumber)
        assertThat(untaggedBuffer.frameNumbers()).contains(capturedFrame.frameNumber)

        // The repeating request carries the union of the tag bundles, so its frames reach every
        // buffer.
        val repeatingFrame = frameGraph.simulateNextFrame()
        advanceUntilIdle()
        assertThat(repeatingFrame.request[TAG_KEY]).containsExactly("a", "b")
        assertThat(bufferA.frameNumbers()).contains(repeatingFrame.frameNumber)
        assertThat(bufferB.frameNumbers()).contains(repeatingFrame.frameNumber)
        assertThat(untaggedBuffer.frameNumbers()).contains(repeatingFrame.frameNumber)

        capture.close()
        bufferA.close()
        bufferB.close()
        untaggedBuffer.close()
    }

    @Test
    fun captureWith_tagSets_untaggedSessionCaptureOnlyReachesUntaggedBuffers() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val bufferA =
            frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("a")), capacity = 10)
        val bufferB =
            frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("b")), capacity = 10)
        val untaggedBuffer = frameGraph.captureWith(setOf(stream), capacity = 10)
        advanceUntilIdle()

        val captureRequest = Request(streams = listOf(stream))
        val capture = frameGraph.useSession { session -> session.capture(captureRequest) }
        val capturedFrame = simulateFramesUntil(captureRequest).last()
        advanceUntilIdle()

        // A request that does not carry the tag key is not added to the tagged buffers.
        assertThat(capture.getFrame()!!.frameNumber).isEqualTo(capturedFrame.frameNumber)
        assertThat(bufferA.frameNumbers()).doesNotContain(capturedFrame.frameNumber)
        assertThat(bufferB.frameNumbers()).doesNotContain(capturedFrame.frameNumber)
        assertThat(untaggedBuffer.frameNumbers()).contains(capturedFrame.frameNumber)

        capture.close()
        bufferA.close()
        bufferB.close()
        untaggedBuffer.close()
    }

    @Test
    fun captureWith_parameters_sessionCaptureWithDifferentValueSkipsBuffer() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer =
            frameGraph.captureWith(setOf(stream), mapOf(CAPTURE_REQUEST_KEY to 1), capacity = 10)
        val bufferWithoutParameters = frameGraph.captureWith(setOf(stream), capacity = 10)

        val repeatingFrame = frameGraph.simulateNextFrame()
        advanceUntilIdle()
        assertThat(repeatingFrame.request[CAPTURE_REQUEST_KEY]).isEqualTo(1)
        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(bufferWithoutParameters.size.value).isEqualTo(1)

        // A capture with a different value for a buffer parameter is not added to that buffer.
        val capture = frameGraph.useSession { session ->
            session.capture(
                Request(streams = listOf(stream), parameters = mapOf(CAPTURE_REQUEST_KEY to 2))
            )
        }
        val capturedFrame = frameGraph.simulateNextFrame()
        advanceUntilIdle()

        assertThat(capture.getFrame()!!.frameNumber).isEqualTo(capturedFrame.frameNumber)
        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(repeatingFrame.frameNumber)
        assertThat(bufferWithoutParameters.size.value).isEqualTo(2)

        capture.close()
        buffer.close()
        bufferWithoutParameters.close()
    }

    @Test
    fun captureWith_newParameterValueWhileSessionIsHeld_receivesFramesAfterSessionCloses() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer1 =
                frameGraph.captureWith(
                    setOf(stream),
                    mapOf(CAPTURE_REQUEST_KEY to 1),
                    capacity = 10,
                )
            val firstFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()
            assertThat(firstFrame.request[CAPTURE_REQUEST_KEY]).isEqualTo(1)
            assertThat(buffer1.size.value).isEqualTo(1)

            // While a session is held, the FrameGraph cannot send a new repeating request. The
            // repeating request that is already running still carries value 1, so its frames are
            // not added to a buffer that is attached with value 2.
            val session = frameGraph.acquireSession()
            buffer1.close()
            val buffer2 =
                frameGraph.captureWith(
                    setOf(stream),
                    mapOf(CAPTURE_REQUEST_KEY to 2),
                    capacity = 10,
                )
            advanceUntilIdle()
            val secondFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            assertThat(secondFrame.request).isSameInstanceAs(firstFrame.request)
            assertThat(buffer2.size.value).isEqualTo(0)

            // Once the session is closed, the repeating request carries value 2 and its frames are
            // added to buffer2.
            session.close()
            advanceUntilIdle()
            val thirdFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            assertThat(thirdFrame.request[CAPTURE_REQUEST_KEY]).isEqualTo(2)
            assertThat(buffer2.size.value).isEqualTo(1)
            buffer2.close()
        }

    @Test
    fun captureWith_tagSetAttachedWhileSessionIsHeld_receivesRepeatingFramesAfterSessionCloses() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val bufferA =
                frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("a")), capacity = 10)
            val firstFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()
            assertThat(bufferA.size.value).isEqualTo(1)

            // While a session is held, the FrameGraph cannot send a new repeating request. The
            // repeating request that is already running only carries the tag bundle of bufferA, so
            // its frames are not added to a buffer that is attached with a different tag bundle.
            val session = frameGraph.acquireSession()
            val bufferB =
                frameGraph.captureWith(setOf(stream), mapOf(TAG_KEY to tagsOf("b")), capacity = 10)
            advanceUntilIdle()
            val secondFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            assertThat(secondFrame.request).isSameInstanceAs(firstFrame.request)
            assertThat(bufferA.size.value).isEqualTo(2)
            assertThat(bufferB.size.value).isEqualTo(0)

            // Once the session is closed, the repeating request carries both tag bundles and its
            // frames are added to both buffers.
            session.close()
            advanceUntilIdle()
            val thirdFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            assertThat(thirdFrame.request[TAG_KEY]).containsExactly("a", "b")
            assertThat(bufferA.size.value).isEqualTo(3)
            assertThat(bufferB.size.value).isEqualTo(1)
            bufferA.close()
            bufferB.close()
        }

    @Test
    fun useSession_withoutModifyingRepeatingRequest_doesNotResubmitRepeatingRequestOnClose() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
            advanceUntilIdle()
            val processor =
                checkNotNull(
                    cameraPipeSimulator.fakeCameraBackend.cameraControllers
                        .single()
                        .currentCaptureSequenceProcessor
                )
            processor.clearEvents()

            val capture = frameGraph.useSession { session ->
                session.capture(Request(streams = listOf(stream)))
            }
            advanceUntilIdle()

            val repeatingSubmits =
                processor.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().filter {
                    it.captureSequence.repeating
                }
            assertThat(repeatingSubmits).isEmpty()

            capture.close()
            buffer.close()
        }

    @Test
    fun useSession_afterAbort_restoresRepeatingRequestOnClose() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        advanceUntilIdle()

        frameGraph.useSession { session -> session.abort() }
        advanceUntilIdle()

        val frame = frameGraph.simulateNextFrame()
        assertThat(frame.request.streams).containsExactly(stream)
        buffer.close()
    }

    @Test
    fun useSession_afterStopRepeatingWithAfLocked_restoresRepeatingAndUnlocksAf() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
            frameGraph.simulateNextFrame()
            val processor =
                checkNotNull(
                    cameraPipeSimulator.fakeCameraBackend.cameraControllers
                        .single()
                        .currentCaptureSequenceProcessor
                )

            frameGraph.useSession { session ->
                session.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
                advanceUntilIdle()
                processor.clearEvents()

                session.stopRepeating()
            }
            advanceUntilIdle()

            val stopIndex = processor.events.indexOfFirst { it.isStopRepeating }
            val repeatingIndex = processor.events.indexOfFirst { it.isRepeating }
            val cancelTriggerIndex =
                processor.events.indexOfFirst {
                    it.isCapture &&
                        it.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                            CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
                }
            assertThat(stopIndex).isAtLeast(0)
            assertThat(repeatingIndex).isGreaterThan(stopIndex)
            assertThat(processor.events[repeatingIndex].requests.single().streams)
                .containsExactly(stream)
            assertThat(cancelTriggerIndex).isGreaterThan(repeatingIndex)

            val nextSession = frameGraph.acquireSessionOrNull()
            assertThat(nextSession).isNotNull()
            nextSession!!.close()
            buffer.close()
        }

    @Test
    fun useSession_afterStopRepeatingWithAfUnlocked_restoresRepeatingRelocksAfAndReleasesSession() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
            frameGraph.simulateNextFrame()

            frameGraph.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            frameGraph
                .simulateNextFrame()
                .simulateTotalCaptureResult(
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    )
                )
            advanceUntilIdle()

            val processor =
                checkNotNull(
                    cameraPipeSimulator.fakeCameraBackend.cameraControllers
                        .single()
                        .currentCaptureSequenceProcessor
                )

            frameGraph.useSession { session ->
                session.unlock3A(af = true)
                advanceUntilIdle()
                processor.clearEvents()

                session.stopRepeating()
                assertThat(session.repeatingRequest).isNull()
            }
            advanceUntilIdle()

            val stopIndex = processor.events.indexOfFirst { it.isStopRepeating }
            val repeatingIndex = processor.events.indexOfFirst { it.isRepeating }
            val lockTriggerIndex =
                processor.events.indexOfFirst {
                    it.isCapture &&
                        it.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                            CaptureRequest.CONTROL_AF_TRIGGER_START
                }
            assertThat(stopIndex).isAtLeast(0)
            assertThat(repeatingIndex).isGreaterThan(stopIndex)
            assertThat(processor.events[repeatingIndex].requests.single().streams)
                .containsExactly(stream)
            assertThat(lockTriggerIndex).isGreaterThan(repeatingIndex)

            val nextSession = frameGraph.acquireSessionOrNull()
            assertThat(nextSession).isNotNull()
            nextSession!!.close()
            buffer.close()
        }

    @Test
    fun useSession_afterStopRepeatingAndDetachingAllBuffersWithAfUnlocked_releasesSession() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
            frameGraph.simulateNextFrame()

            frameGraph.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            frameGraph
                .simulateNextFrame()
                .simulateTotalCaptureResult(
                    mapOf(
                        CaptureResult.CONTROL_AF_STATE to
                            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    )
                )
            advanceUntilIdle()

            // Detaching the last FrameBuffer while holding the session leaves no repeating request
            // after flush(); closing the session must not throw or leak the session lock.
            frameGraph.useSession { session ->
                session.unlock3A(af = true)
                buffer.close()
                session.stopRepeating()
            }
            advanceUntilIdle()

            val nextSession = frameGraph.acquireSessionOrNull()
            assertThat(nextSession).isNotNull()
            nextSession!!.close()
        }

    @Test
    fun useSession_afterAbort_clearsRepeatingCancels3AAndRestoresAfOnClose() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        frameGraph.simulateNextFrame()
        val processor =
            checkNotNull(
                cameraPipeSimulator.fakeCameraBackend.cameraControllers
                    .single()
                    .currentCaptureSequenceProcessor
            )

        frameGraph.useSession { session ->
            val pendingLock = session.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            advanceUntilIdle()
            assertThat(pendingLock.isCompleted).isFalse()
            processor.clearEvents()

            session.abort()

            assertThat(session.repeatingRequest).isNull()
            assertThat(pendingLock.isCompleted).isTrue()
            assertThat(pendingLock.await().status).isEqualTo(Result3A.Status.SUBMIT_CANCELLED)

            val postAbortLock = session.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE).await()
            assertThat(postAbortLock.status).isEqualTo(Result3A.Status.SUBMIT_FAILED)
        }
        advanceUntilIdle()

        val abortIndex = processor.events.indexOfFirst { it.isAbort }
        val repeatingIndex = processor.events.indexOfFirst { it.isRepeating }
        val cancelTriggerIndex =
            processor.events.indexOfFirst {
                it.isCapture &&
                    it.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                        CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
            }
        assertThat(abortIndex).isAtLeast(0)
        assertThat(repeatingIndex).isGreaterThan(abortIndex)
        assertThat(processor.events[repeatingIndex].requests.single().streams)
            .containsExactly(stream)
        assertThat(cancelTriggerIndex).isGreaterThan(repeatingIndex)

        val nextSession = frameGraph.acquireSessionOrNull()
        assertThat(nextSession).isNotNull()
        nextSession!!.close()
        buffer.close()
    }

    @Test
    fun captureReprocessingRequest_succeeds_closesInputImageOnce() = testScope.runTest {
        val reprocGraphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = listOf(streamConfig1, streamConfig2),
                input = listOf(InputStream.Config(streamConfig1, 2, StreamFormat.YUV_420_888)),
            )
        val reprocFrameGraph =
            cameraPipeSimulator.createFrameGraph(FrameGraph.Config(reprocGraphConfig))
        try {
            reprocFrameGraph.start()
            reprocFrameGraph.initializeSurfaces()
            reprocFrameGraph.simulateCameraStarted()
            advanceUntilIdle()

            val stream = reprocFrameGraph.streams[streamConfig2]!!.id
            val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
            val request =
                Request(
                    streams = listOf(stream),
                    inputRequest = InputRequest(fakeImage, FakeFrameInfo()),
                )

            val capture = reprocFrameGraph.capture(request)
            val frame = reprocFrameGraph.simulateNextFrame()
            frame.simulateComplete(emptyMap())
            advanceUntilIdle()

            assertThat(frame.request).isSameInstanceAs(request)
            assertThat(fakeImage.isClosed).isTrue()
            assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
            capture.close()
        } finally {
            reprocFrameGraph.close()
        }
    }

    @Test
    fun captureReprocessingRequest_closedBeforeFlush_closesInputImageOnce() = testScope.runTest {
        val reprocGraphConfig =
            CameraGraph.Config(
                camera = metadata.camera,
                streams = listOf(streamConfig1, streamConfig2),
                input = listOf(InputStream.Config(streamConfig1, 2, StreamFormat.YUV_420_888)),
            )
        val reprocFrameGraph =
            cameraPipeSimulator.createFrameGraph(FrameGraph.Config(reprocGraphConfig))
        val stream = reprocFrameGraph.streams[streamConfig2]!!.id
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val request =
            Request(
                streams = listOf(stream),
                inputRequest = InputRequest(fakeImage, FakeFrameInfo()),
            )

        // Hold the session lock so FrameGraph.capture buffers the request without flushing.
        val session = reprocFrameGraph.acquireSession()
        val capture = reprocFrameGraph.capture(request)
        assertThat(fakeImage.isClosed).isFalse()

        reprocFrameGraph.close()
        session.close()
        advanceUntilIdle()

        assertThat(capture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
        assertThat(fakeImage.isClosed).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        capture.close()
    }

    @Test
    fun captureReprocessingRequest_afterClose_closesInputImageOnce() = testScope.runTest {
        val stream = frameGraph.streams[streamConfig1]!!.id
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val request =
            Request(
                streams = listOf(stream),
                inputRequest = InputRequest(fakeImage, FakeFrameInfo()),
            )

        frameGraph.close()
        val capture = frameGraph.capture(request)

        assertThat(capture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
        assertThat(fakeImage.isClosed).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        capture.close()
    }

    @Test
    fun captureReprocessingRequest_onClosedSession_throwsAndDoesNotCloseInputImage() =
        testScope.runTest {
            val stream = frameGraph.streams[streamConfig1]!!.id
            val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
            val request =
                Request(
                    streams = listOf(stream),
                    inputRequest = InputRequest(fakeImage, FakeFrameInfo()),
                )

            val session = frameGraph.acquireSession()
            session.close()

            assertThrows<IllegalStateException> { session.capture(request) }
            assertThat(fakeImage.isClosed).isFalse()
        }

    @Test
    fun captureReprocessingRequest_whenBuildFails_abortsFrameCaptureWithoutHanging() =
        testScope.runTest {
            val reprocessingGraphConfig =
                CameraGraph.Config(
                    camera = metadata.camera,
                    streams = listOf(streamConfig1),
                    input =
                        listOf(
                            InputStream.Config(
                                stream = streamConfig1,
                                maxImages = 2,
                                streamFormat = StreamFormat.YUV_420_888,
                            )
                        ),
                )
            val localCameraPipeSimulator =
                CameraPipeSimulator.create(testScope, context, listOf(metadata))
            val reprocessingFrameGraph =
                localCameraPipeSimulator.createFrameGraph(
                    FrameGraph.Config(reprocessingGraphConfig)
                )
            try {
                reprocessingFrameGraph.start()
                reprocessingFrameGraph.initializeSurfaces()
                reprocessingFrameGraph.simulateCameraStarted()
                advanceUntilIdle()

                val processor =
                    checkNotNull(
                        localCameraPipeSimulator.fakeCameraBackend.cameraControllers
                            .single()
                            .currentCaptureSequenceProcessor
                    )
                processor.rejectBuild = true

                val outputStream = reprocessingFrameGraph.streams[streamConfig1]!!.id
                val inputImage =
                    FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 1_000L)
                val requestListener = FakeRequestListener()
                val frameListener: Frame.Listener = mock()
                val reprocessingRequest =
                    Request(
                        streams = listOf(outputStream),
                        listeners = listOf(requestListener),
                        inputRequest = InputRequest(inputImage, FakeFrameInfo()),
                    )

                val frameCapture = reprocessingFrameGraph.useSession { session ->
                    session.capture(reprocessingRequest).also { it.addListener(frameListener) }
                }
                advanceUntilIdle()

                assertThat(inputImage.isClosed).isTrue()
                assertThat(frameCapture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
                assertThat(frameCapture.awaitFrame()).isNull()
                verify(frameListener).onFrameComplete()
                assertThat(requestListener.onAbortedFlow.replayCache.map { it.request })
                    .containsExactly(reprocessingRequest)

                frameCapture.close()
            } finally {
                reprocessingFrameGraph.close()
                localCameraPipeSimulator.close()
            }
        }

    @Test
    fun state3A_reflectsUpdatesLocksUnlocksAndIsolatesCallerLists() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        advanceUntilIdle()

        assertThat(frameGraph.state3A).isEqualTo(State3A())

        val region = MeteringRectangle(10, 20, 100, 100, 1)
        val callerRegions = mutableListOf(region)
        frameGraph.update3A(
            aeMode = AeMode.ON,
            afMode = AfMode.CONTINUOUS_PICTURE,
            awbMode = AwbMode.AUTO,
            controlMode = ControlMode.AUTO,
            flashMode = FlashMode.TORCH,
            aeRegions = callerRegions,
            afRegions = callerRegions,
            awbRegions = callerRegions,
        )
        advanceUntilIdle()
        callerRegions.clear()

        assertThat(frameGraph.state3A)
            .isEqualTo(
                State3A(
                    aeMode = AeMode.ON,
                    afMode = AfMode.CONTINUOUS_PICTURE,
                    awbMode = AwbMode.AUTO,
                    controlMode = ControlMode.AUTO,
                    flashMode = FlashMode.TORCH,
                    aeRegions = listOf(region),
                    afRegions = listOf(region),
                    awbRegions = listOf(region),
                )
            )

        frameGraph.lock3A(
            aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            afLockBehavior = Lock3ABehavior.IMMEDIATE,
            awbLockBehavior = Lock3ABehavior.IMMEDIATE,
        )
        advanceUntilIdle()
        assertThat(frameGraph.state3A.aeLock).isTrue()
        assertThat(frameGraph.state3A.afLock).isTrue()
        assertThat(frameGraph.state3A.awbLock).isTrue()

        frameGraph.unlock3A(ae = true, af = true, awb = true)
        advanceUntilIdle()
        assertThat(frameGraph.state3A.aeLock).isFalse()
        assertThat(frameGraph.state3A.afLock).isFalse()
        assertThat(frameGraph.state3A.awbLock).isFalse()

        val session = frameGraph.acquireSession()
        assertThat(session.state3A).isEqualTo(frameGraph.state3A)
        session.close()
        assertThrows<IllegalStateException> { session.state3A }

        buffer.close()
    }

    @Test
    fun sessionClose_defaultReset3AOnClose_revertsSessionLocksAndUpdates() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        frameGraph.simulateNextFrame()

        frameGraph.update3A(aeMode = AeMode.ON_AUTO_FLASH, afMode = AfMode.CONTINUOUS_PICTURE)
        frameGraph.simulateNextFrame()

        val session = frameGraph.acquireSession()
        assertThat(session.reset3AOnClose).isTrue()
        session.update3A(aeMode = AeMode.ON, flashMode = FlashMode.TORCH)
        session.lock3A(
            aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            afLockBehavior = Lock3ABehavior.IMMEDIATE,
            awbLockBehavior = Lock3ABehavior.IMMEDIATE,
        )
        // Drain the repeating + one-shot AF trigger frames submitted during the session.
        frameGraph.simulateNextFrame()
        frameGraph.simulateNextFrame()

        val processor =
            checkNotNull(
                cameraPipeSimulator.fakeCameraBackend.cameraControllers
                    .single()
                    .currentCaptureSequenceProcessor
            )
        processor.clearEvents()

        session.close()
        advanceUntilIdle()

        val afCancelSubmits =
            processor.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().filter {
                it.captureSequence.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                    CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
            }
        assertThat(afCancelSubmits).isNotEmpty()
        // Advance past the queued one-shot AF cancel trigger to inspect the active repeating frame.
        val repeatingParams = generateSequence {
            frameGraph.simulateNextFrame()
        }
            .first { it.requestSequence.repeating }
            .requestSequence
            .requiredParameters
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(AeMode.ON_AUTO_FLASH.value)
        assertThat(repeatingParams[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(AfMode.CONTINUOUS_PICTURE.value)
        assertThat(repeatingParams[CaptureRequest.FLASH_MODE]).isNull()
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_LOCK]).isNull()
        assertThat(repeatingParams[CaptureRequest.CONTROL_AWB_LOCK]).isNull()

        buffer.close()
    }

    @Test
    fun sessionClose_reset3AOnCloseFalse_preserves3ALocksAndState() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        frameGraph.simulateNextFrame()

        frameGraph.update3A(aeMode = AeMode.ON_AUTO_FLASH, afMode = AfMode.CONTINUOUS_PICTURE)
        frameGraph.simulateNextFrame()

        val meteringRegion = MeteringRectangle(10, 10, 100, 100, 1)
        val session = frameGraph.acquireSession()
        session.update3A(
            aeMode = AeMode.ON,
            flashMode = FlashMode.TORCH,
            aeRegions = listOf(meteringRegion),
        )
        session.lock3A(
            aeLockBehavior = Lock3ABehavior.IMMEDIATE,
            afLockBehavior = Lock3ABehavior.IMMEDIATE,
            awbLockBehavior = Lock3ABehavior.IMMEDIATE,
        )
        session.reset3AOnClose = false
        assertThat(session.reset3AOnClose).isFalse()

        // Drain the repeating + one-shot AF trigger frames submitted during the session.
        frameGraph.simulateNextFrame()
        frameGraph.simulateNextFrame()

        val processor =
            checkNotNull(
                cameraPipeSimulator.fakeCameraBackend.cameraControllers
                    .single()
                    .currentCaptureSequenceProcessor
            )
        processor.clearEvents()

        session.close()
        advanceUntilIdle()

        // Closing with reset3AOnClose = false must not revert 3A state or submit AF cancel.
        assertThat(processor.events).isEmpty()

        val repeatingFrame = frameGraph.simulateNextFrame()
        assertThat(repeatingFrame.requestSequence.repeating).isTrue()
        val repeatingParams = repeatingFrame.requestSequence.requiredParameters
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_MODE]).isEqualTo(AeMode.ON.value)
        assertThat(repeatingParams[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(AfMode.CONTINUOUS_PICTURE.value)
        assertThat(repeatingParams[CaptureRequest.FLASH_MODE]).isEqualTo(FlashMode.TORCH.value)
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_REGIONS])
            .isEqualTo(arrayOf(meteringRegion))
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_LOCK]).isEqualTo(true)
        assertThat(repeatingParams[CaptureRequest.CONTROL_AWB_LOCK]).isEqualTo(true)

        buffer.close()
    }

    @Test
    fun useSession_reset3AOnCloseFalse_preserves3AAndSubsequentSessionKeepsBaseline() =
        testScope.runTest {
            initialize(this)
            val stream = frameGraph.streams[streamConfig1]!!.id
            val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
            frameGraph.simulateNextFrame()

            frameGraph.useSession { session ->
                session.update3A(aeMode = AeMode.ON, flashMode = FlashMode.TORCH)
                session.lock3A(
                    aeLockBehavior = Lock3ABehavior.IMMEDIATE,
                    afLockBehavior = Lock3ABehavior.IMMEDIATE,
                )
                session.reset3AOnClose = false
            }
            // Drain the repeating + one-shot AF trigger frames submitted during the session.
            frameGraph.simulateNextFrame()
            frameGraph.simulateNextFrame()

            val processor =
                checkNotNull(
                    cameraPipeSimulator.fakeCameraBackend.cameraControllers
                        .single()
                        .currentCaptureSequenceProcessor
                )
            processor.clearEvents()

            // A subsequent default session snapshots the preserved state as its baseline and does
            // not revert it when closing.
            frameGraph.useSession { session -> assertThat(session.reset3AOnClose).isTrue() }
            advanceUntilIdle()

            val repeatingFrame = generateSequence {
                frameGraph.simulateNextFrame()
            }
                .first { it.requestSequence.repeating }
            val repeatingParams = repeatingFrame.requestSequence.requiredParameters
            assertThat(repeatingParams[CaptureRequest.CONTROL_AE_MODE]).isEqualTo(AeMode.ON.value)
            assertThat(repeatingParams[CaptureRequest.FLASH_MODE]).isEqualTo(FlashMode.TORCH.value)
            assertThat(repeatingParams[CaptureRequest.CONTROL_AE_LOCK]).isEqualTo(true)
            val afCancelSubmits =
                processor.events.filterIsInstance<FakeCaptureSequenceProcessor.Submit>().filter {
                    it.captureSequence.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                        CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
                }
            assertThat(afCancelSubmits).isEmpty()

            buffer.close()
        }

    @Test
    fun useSession_exceptionBeforeDisablingReset3AOnClose_reverts3A() = testScope.runTest {
        initialize(this)
        val stream = frameGraph.streams[streamConfig1]!!.id
        val buffer = frameGraph.captureWith(setOf(stream), capacity = 2)
        frameGraph.simulateNextFrame()

        frameGraph.update3A(aeMode = AeMode.ON_AUTO_FLASH)
        frameGraph.simulateNextFrame()

        assertThrows<RuntimeException> {
            frameGraph.useSession { session ->
                session.update3A(aeMode = AeMode.ON, flashMode = FlashMode.TORCH)
                session.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
                throw RuntimeException()
            }
        }
        advanceUntilIdle()

        val repeatingParams = generateSequence {
            frameGraph.simulateNextFrame()
        }
            .first { it.requestSequence.repeating }
            .requestSequence
            .requiredParameters
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(AeMode.ON_AUTO_FLASH.value)
        assertThat(repeatingParams[CaptureRequest.FLASH_MODE]).isNull()
        assertThat(repeatingParams[CaptureRequest.CONTROL_AE_LOCK]).isNull()

        buffer.close()
    }

    @Test
    fun session_setReset3AOnCloseAfterClose_throwsIllegalStateException() = testScope.runTest {
        val session = frameGraph.acquireSession()
        session.close()

        assertThrows<IllegalStateException> { session.reset3AOnClose = false }
    }

    @Test
    fun sessionClose_reset3AOnCloseFalse_stillFlushesBufferChangesWithPreserved3A() =
        testScope.runTest {
            initialize(this)
            val stream1 = frameGraph.streams[streamConfig1]!!.id
            val stream2 = frameGraph.streams[streamConfig2]!!.id
            val buffer1 = frameGraph.captureWith(setOf(stream1), capacity = 2)
            frameGraph.simulateNextFrame()

            val session = frameGraph.acquireSession()
            session.update3A(aeMode = AeMode.ON, flashMode = FlashMode.TORCH)
            session.lock3A(aeLockBehavior = Lock3ABehavior.IMMEDIATE)
            frameGraph.simulateNextFrame()

            val buffer2 = frameGraph.captureWith(setOf(stream2), capacity = 2)
            session.reset3AOnClose = false
            session.close()
            advanceUntilIdle()

            val frame = frameGraph.simulateNextFrame()
            assertThat(frame.request.streams).containsExactly(stream1, stream2)
            assertThat(frame.requestSequence.requiredParameters[CaptureRequest.CONTROL_AE_MODE])
                .isEqualTo(AeMode.ON.value)
            assertThat(frame.requestSequence.requiredParameters[CaptureRequest.FLASH_MODE])
                .isEqualTo(FlashMode.TORCH.value)
            assertThat(frame.requestSequence.requiredParameters[CaptureRequest.CONTROL_AE_LOCK])
                .isEqualTo(true)

            buffer1.close()
            buffer2.close()
        }

    @Test
    fun capture_closingFrameEarlyWithListener_releasesImageAndDeliversFrameInfo() =
        testScope.runTest {
            initialize(this)
            val streamId = frameGraph.streams[streamConfig1]!!.id

            val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))
            var frame: Frame? = null
            var observedFrameInfo: FrameInfo? = null
            val listener = mock<Frame.Listener>()
            doAnswer { observedFrameInfo = frame?.getFrameInfo() }
                .whenever(listener)
                .onFrameInfoAvailable()
            frameCapture.addListener(listener)

            val simulatedFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            frame = checkNotNull(frameCapture.getFrame())
            simulatedFrame.simulateImage(streamId)
            advanceUntilIdle()

            // Close both FrameCapture and Frame before FrameInfo arrives.
            frameCapture.close()
            frame.close()
            advanceUntilIdle()

            // The image must be released immediately on Frame.close().
            cameraPipeSimulator.checkImagesClosed()

            // Deliver FrameInfo after close; the registered listener still receives valid metadata.
            simulatedFrame.simulateComplete(
                resultMetadata = mapOf(CaptureResult.SENSOR_EXPOSURE_TIME to 12_345L)
            )
            advanceUntilIdle()

            val order = inOrder(listener)
            order.verify(listener).onFrameStarted(frame.frameNumber, frame.frameTimestamp)
            order.verify(listener).onImagesAvailable()
            order.verify(listener).onFrameInfoAvailable()
            order.verify(listener).onFrameComplete()

            assertThat(observedFrameInfo).isNotNull()
            assertThat(observedFrameInfo!!.metadata[CaptureResult.SENSOR_EXPOSURE_TIME])
                .isEqualTo(12_345L)
            assertThat(frame.getFrameInfo()).isSameInstanceAs(observedFrameInfo)

            frameGraph.close()
            cameraPipeSimulator.close()
            cameraPipeSimulator.checkCameraGraphsClosed()
            cameraPipeSimulator.checkImagesClosed()
            cameraPipeSimulator.checkImageReadersClosed()
        }

    @Test
    fun capture_closingFrameEarlyWithListenerAndClosingGraph_notifiesCompleteWithoutLeaks() =
        testScope.runTest {
            initialize(this)
            val streamId = frameGraph.streams[streamConfig1]!!.id

            val frameCapture = frameGraph.capture(Request(streams = listOf(streamId)))
            var frame: Frame? = null
            var observedFrameInfo: FrameInfo? = null
            val listener = mock<Frame.Listener>()
            doAnswer { observedFrameInfo = frame?.getFrameInfo() }
                .whenever(listener)
                .onFrameInfoAvailable()
            frameCapture.addListener(listener)

            val simulatedFrame = frameGraph.simulateNextFrame()
            advanceUntilIdle()

            frame = checkNotNull(frameCapture.getFrame())
            simulatedFrame.simulateImage(streamId)
            advanceUntilIdle()

            // Close FrameCapture and Frame early, then close the graph before FrameInfo arrives.
            frameCapture.close()
            frame.close()
            advanceUntilIdle()
            cameraPipeSimulator.checkImagesClosed()

            frameGraph.close()
            advanceUntilIdle()

            val order = inOrder(listener)
            order.verify(listener).onFrameStarted(frame.frameNumber, frame.frameTimestamp)
            order.verify(listener).onImagesAvailable()
            order.verify(listener).onFrameInfoAvailable()
            order.verify(listener).onFrameComplete()

            assertThat(observedFrameInfo).isNull()

            cameraPipeSimulator.close()
            cameraPipeSimulator.checkCameraGraphsClosed()
            cameraPipeSimulator.checkImagesClosed()
            cameraPipeSimulator.checkImageReadersClosed()
        }

    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun captureWith_physicalParameters_multiAndSingleStreamHelpersPropagateAndRevertOnSessionClose() =
        testScope.runTest {
            val logicalStreamConfig =
                CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
            val cam5StreamConfig =
                CameraStream.Config.create(
                    size = Size(4032, 3024),
                    format = StreamFormat.RAW10,
                    camera = PHYSICAL_CAMERA_5,
                )
            val multiGraphConfig =
                CameraGraph.Config(
                    camera = metadata.camera,
                    streams = listOf(logicalStreamConfig, cam5StreamConfig),
                )
            val multiPipe = CameraPipeSimulator.create(testScope, context, listOf(metadata))
            val multiFrameGraph = multiPipe.createFrameGraph(FrameGraph.Config(multiGraphConfig))
            multiFrameGraph.start()
            multiFrameGraph.initializeSurfaces()
            multiFrameGraph.simulateCameraStarted()
            advanceUntilIdle()

            val logicalStreamId = multiFrameGraph.streams[logicalStreamConfig]!!.id
            val cam5StreamId = multiFrameGraph.streams[cam5StreamConfig]!!.id

            // Positional 3-arg captureWith remains source-compatible.
            val logicalBuffer =
                multiFrameGraph.captureWith(
                    setOf(logicalStreamId),
                    mapOf(
                        CaptureRequest.SENSOR_PIXEL_MODE to CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT
                    ),
                    2,
                )
            // Single-stream companion helper with physicalParameters.
            val cam5Buffer =
                multiFrameGraph.captureWith(
                    streamId = cam5StreamId,
                    physicalParameters =
                        mapOf(
                            PHYSICAL_CAMERA_5 to
                                mapOf(
                                    CaptureRequest.SENSOR_PIXEL_MODE to
                                        CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION,
                                    TEST_KEY to 11,
                                )
                        ),
                )
            advanceUntilIdle()

            val frame = multiFrameGraph.simulateNextFrame()
            assertThat(frame.request[CaptureRequest.SENSOR_PIXEL_MODE])
                .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_DEFAULT)
            assertThat(frame.request[PHYSICAL_CAMERA_5, CaptureRequest.SENSOR_PIXEL_MODE])
                .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
            assertThat(frame.request[PHYSICAL_CAMERA_5, TEST_KEY]).isEqualTo(11)

            // Overriding repeating request inside useSession reverts back to physical parameters on
            // session close.
            multiFrameGraph.useSession { session ->
                session.startRepeating(Request(streams = listOf(logicalStreamId)))
                val sessionFrame = multiFrameGraph.simulateNextFrame()
                assertThat(sessionFrame.request.physicalParameters).isEmpty()
            }
            advanceUntilIdle()

            val restoredFrame = multiFrameGraph.simulateNextFrame()
            assertThat(restoredFrame.request[PHYSICAL_CAMERA_5, CaptureRequest.SENSOR_PIXEL_MODE])
                .isEqualTo(CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
            assertThat(restoredFrame.request[PHYSICAL_CAMERA_5, TEST_KEY]).isEqualTo(11)

            cam5Buffer.close()
            logicalBuffer.close()
            multiFrameGraph.close()
            multiPipe.close()
        }

    /** Simulates frames until a frame of [request] is produced, and returns all of them. */
    private fun simulateFramesUntil(request: Request): List<FrameSimulator> = buildList {
        repeat(MAX_FRAMES_TO_SIMULATE) {
            val frame = frameGraph.simulateNextFrame()
            add(frame)
            if (frame.request === request) return@buildList
        }
        error("No frame was produced for $request")
    }

    private fun FrameBuffer.frameNumbers(): List<CameraFrameNumber> =
        peekAllReferences().map { it.frameNumber }

    companion object {
        private val CAPTURE_REQUEST_KEY = CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION
        private val TEST_NULLABLE_KEY = CaptureRequest.BLACK_LEVEL_LOCK
        private val TAG_KEY: Metadata.Key<TagBundle<String>> = Metadata.Key("test.frameGraph.tags")
        private val PHYSICAL_CAMERA_5 = CameraId("5")
        private const val MAX_FRAMES_TO_SIMULATE = 10
    }
}
