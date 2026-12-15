/*
 * Copyright 2026 The Android Open Source Project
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
import android.hardware.camera2.CaptureRequest
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.Lock3ABehavior
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.graph.CameraGraphSessionImpl
import androidx.camera.camera2.pipe.graph.Controller3A
import androidx.camera.camera2.pipe.graph.GraphRequestProcessor
import androidx.camera.camera2.pipe.graph.GraphState3A
import androidx.camera.camera2.pipe.graph.Listener3A
import androidx.camera.camera2.pipe.internal.CameraGraphParametersImpl
import androidx.camera.camera2.pipe.internal.CameraGraphRequestListenersImpl
import androidx.camera.camera2.pipe.internal.FrameCaptureQueue
import androidx.camera.camera2.pipe.internal.FrameGraphResourceTrimmer
import androidx.camera.camera2.pipe.internal.GraphSessionLock
import androidx.camera.camera2.pipe.internal.NoOpFrameGraphResourceTrimmer
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isCapture
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRepeating
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeGraphProcessor
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class FrameGraphSessionImplTest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context
    private val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val fakeSurfaces = FakeSurfaces()
    private val streamConfig = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)
    private val graphConfig =
        CameraGraph.Config(camera = metadata.camera, streams = listOf(streamConfig))
    private val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
    private val streamId = simulator.streams[streamConfig]!!.id

    private val captureSequenceProcessor =
        FakeCaptureSequenceProcessor(metadata.camera).also {
            it.surfaceMap = mapOf(streamId to fakeSurfaces.createFakeSurface())
        }
    private val graphListener3A = Listener3A()
    private val graphProcessor = FakeGraphProcessor(graphListener3A)
    private val graphState3A = GraphState3A()
    private val controller3A = Controller3A(graphProcessor, metadata, graphState3A, graphListener3A)
    private val frameCaptureQueue = FrameCaptureQueue()

    @Before
    fun setup() {
        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()
        graphProcessor.onGraphStarted(GraphRequestProcessor.from(captureSequenceProcessor))
        testScope.advanceUntilIdle()
    }

    @After
    fun tearDown() {
        frameCaptureQueue.close()
        simulator.close()
        fakeSurfaces.close()
    }

    @Test
    fun abort_notifiesResourceTrimmerWithNullRepeatingRequest() = testScope.runTest {
        val resourceTrimmer = mock<FrameGraphResourceTrimmer>()
        val frameGraphBuffers =
            FrameGraphBuffers(simulator, testScope, resourceTrimmer, FrameGraph.Config(graphConfig))
        val buffer = frameGraphBuffers.attach(setOf(streamId), emptyMap(), capacity = 1)
        advanceUntilIdle()

        val session =
            FrameGraphSessionImpl(
                simulator.acquireSession(),
                frameGraphBuffers,
                controller3A,
                frameCaptureQueue,
                resourceTrimmer,
            )

        session.abort()

        assertThat(session.repeatingRequest).isNull()
        verify(resourceTrimmer).onRepeatingRequestUpdated(null)

        session.close()
        buffer.close()
        advanceUntilIdle()

        val nextSession = simulator.acquireSessionOrNull()
        assertThat(nextSession).isNotNull()
        nextSession!!.close()
    }

    @Test
    fun close_afterStopRepeatingWithNoFrameBuffers_doesNotThrowAndReleasesSessionLock() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val frameGraphBuffers =
                FrameGraphBuffers(
                    simulator,
                    testScope,
                    NoOpFrameGraphResourceTrimmer,
                    FrameGraph.Config(graphConfig),
                )
            graphProcessor.repeatingRequest = Request(streams = listOf(streamId))
            controller3A.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            assertThat(graphState3A.current.afLock).isTrue()

            val cameraGraphSession =
                CameraGraphSessionImpl(
                    sessionLock.acquireToken(),
                    graphProcessor,
                    controller3A,
                    CameraGraphParametersImpl(sessionLock, graphProcessor, testScope, graphConfig),
                    CameraGraphRequestListenersImpl(sessionLock, graphProcessor, testScope),
                )
            val session =
                FrameGraphSessionImpl(
                    cameraGraphSession,
                    frameGraphBuffers,
                    controller3A,
                    frameCaptureQueue,
                    NoOpFrameGraphResourceTrimmer,
                )

            session.unlock3A(af = true)
            session.stopRepeating()
            assertThat(graphProcessor.repeatingRequest).isNull()

            // No FrameBuffers are attached so flush keeps repeatingRequest null; reset3A must skip
            // AF triggers cleanly without throwing and release the session lock.
            session.close()

            assertThat(graphState3A.current.afLock).isTrue()
            val nextToken = sessionLock.tryAcquireToken()
            assertThat(nextToken).isNotNull()
            nextToken!!.release()
        }

    @Test
    fun close_afterAbortWithNoFrameBuffers_doesNotThrowAndReleasesSessionLock() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val resourceTrimmer = mock<FrameGraphResourceTrimmer>()
            val frameGraphBuffers =
                FrameGraphBuffers(
                    simulator,
                    testScope,
                    resourceTrimmer,
                    FrameGraph.Config(graphConfig),
                )
            graphProcessor.repeatingRequest = Request(streams = listOf(streamId))
            controller3A.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            assertThat(graphState3A.current.afLock).isTrue()

            val cameraGraphSession =
                CameraGraphSessionImpl(
                    sessionLock.acquireToken(),
                    graphProcessor,
                    controller3A,
                    CameraGraphParametersImpl(sessionLock, graphProcessor, testScope, graphConfig),
                    CameraGraphRequestListenersImpl(sessionLock, graphProcessor, testScope),
                )
            val session =
                FrameGraphSessionImpl(
                    cameraGraphSession,
                    frameGraphBuffers,
                    controller3A,
                    frameCaptureQueue,
                    resourceTrimmer,
                )

            session.unlock3A(af = true)
            session.abort()
            assertThat(graphProcessor.repeatingRequest).isNull()
            verify(resourceTrimmer).onRepeatingRequestUpdated(null)

            // No FrameBuffers are attached so flush keeps repeatingRequest null; reset3A must skip
            // AF triggers cleanly without throwing and release the session lock.
            session.close()

            assertThat(graphState3A.current.afLock).isTrue()
            val nextToken = sessionLock.tryAcquireToken()
            assertThat(nextToken).isNotNull()
            nextToken!!.release()
        }

    @Test
    fun close_afterStopRepeatingWithAttachedBuffer_flushesBeforeReset3AAndUnlocksAf() =
        testScope.runTest {
            val sessionLock = GraphSessionLock()
            val frameGraphBuffers =
                FrameGraphBuffers(
                    simulator,
                    testScope,
                    NoOpFrameGraphResourceTrimmer,
                    FrameGraph.Config(graphConfig),
                )
            val buffer = frameGraphBuffers.attach(setOf(streamId), emptyMap(), capacity = 1)
            advanceUntilIdle()
            graphProcessor.repeatingRequest = Request(streams = listOf(streamId))

            val cameraGraphSession =
                CameraGraphSessionImpl(
                    sessionLock.acquireToken(),
                    graphProcessor,
                    controller3A,
                    CameraGraphParametersImpl(sessionLock, graphProcessor, testScope, graphConfig),
                    CameraGraphRequestListenersImpl(sessionLock, graphProcessor, testScope),
                )
            val session =
                FrameGraphSessionImpl(
                    cameraGraphSession,
                    frameGraphBuffers,
                    controller3A,
                    frameCaptureQueue,
                    NoOpFrameGraphResourceTrimmer,
                )

            session.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)
            session.stopRepeating()
            assertThat(graphProcessor.repeatingRequest).isNull()
            captureSequenceProcessor.clearEvents()

            session.close()

            assertThat(graphProcessor.repeatingRequest).isNotNull()
            val repeatingIndex = captureSequenceProcessor.events.indexOfFirst { it.isRepeating }
            val triggerIndex =
                captureSequenceProcessor.events.indexOfFirst {
                    it.isCapture &&
                        it.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                            CaptureRequest.CONTROL_AF_TRIGGER_CANCEL
                }
            assertThat(repeatingIndex).isAtLeast(0)
            assertThat(triggerIndex).isGreaterThan(repeatingIndex)
            val nextToken = sessionLock.tryAcquireToken()
            assertThat(nextToken).isNotNull()
            nextToken!!.release()
            buffer.close()
        }

    @Test
    fun close_afterAbortWithAttachedBuffer_flushesBeforeReset3AAndRelocksAf() = testScope.runTest {
        val sessionLock = GraphSessionLock()
        val resourceTrimmer = mock<FrameGraphResourceTrimmer>()
        val frameGraphBuffers =
            FrameGraphBuffers(simulator, testScope, resourceTrimmer, FrameGraph.Config(graphConfig))
        val buffer = frameGraphBuffers.attach(setOf(streamId), emptyMap(), capacity = 1)
        advanceUntilIdle()
        graphProcessor.repeatingRequest = Request(streams = listOf(streamId))
        controller3A.lock3A(afLockBehavior = Lock3ABehavior.IMMEDIATE)

        val cameraGraphSession =
            CameraGraphSessionImpl(
                sessionLock.acquireToken(),
                graphProcessor,
                controller3A,
                CameraGraphParametersImpl(sessionLock, graphProcessor, testScope, graphConfig),
                CameraGraphRequestListenersImpl(sessionLock, graphProcessor, testScope),
            )
        val session =
            FrameGraphSessionImpl(
                cameraGraphSession,
                frameGraphBuffers,
                controller3A,
                frameCaptureQueue,
                resourceTrimmer,
            )

        session.unlock3A(af = true)
        session.abort()
        assertThat(graphProcessor.repeatingRequest).isNull()
        verify(resourceTrimmer).onRepeatingRequestUpdated(null)
        clearInvocations(resourceTrimmer)
        captureSequenceProcessor.clearEvents()

        session.close()

        val restoredRequest = checkNotNull(graphProcessor.repeatingRequest)
        val repeatingIndex = captureSequenceProcessor.events.indexOfFirst { it.isRepeating }
        val triggerIndex =
            captureSequenceProcessor.events.indexOfFirst {
                it.isCapture &&
                    it.requiredParameters[CaptureRequest.CONTROL_AF_TRIGGER] ==
                        CaptureRequest.CONTROL_AF_TRIGGER_START
            }
        assertThat(repeatingIndex).isAtLeast(0)
        assertThat(triggerIndex).isGreaterThan(repeatingIndex)
        verify(resourceTrimmer).onRepeatingRequestUpdated(restoredRequest)

        val nextToken = sessionLock.tryAcquireToken()
        assertThat(nextToken).isNotNull()
        nextToken!!.release()
        buffer.close()
    }
}
