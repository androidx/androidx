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

package androidx.camera.camera2.pipe.compat

import android.util.Size
import android.view.Surface
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraGraph.Flags.FinalizeSessionOnCloseBehavior
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraSurfaceManager
import androidx.camera.camera2.pipe.CaptureSequenceProcessor
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamGraph
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.core.SystemTimeSource
import androidx.camera.camera2.pipe.graph.GraphListener
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequence
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeCaptureSessionFactory
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class CaptureSessionStateTest {
    private val fakeGraphListener: GraphListener = mock()
    private val fakeSurfaceListener: CameraSurfaceManager.SurfaceListener = mock()
    private val cameraSurfaceManager =
        CameraSurfaceManager().also { it.addListener(fakeSurfaceListener) }
    private val fakeCaptureSequenceProcessor = FakeCaptureSequenceProcessor()
    private val captureSequenceProcessorFactory =
        object : Camera2CaptureSequenceProcessorFactory {
            override fun create(
                session: CameraCaptureSessionWrapper,
                streamToSurfaceMap: Map<StreamId, Surface>,
                outputToSurfaceMap: Map<OutputId, Surface>,
            ): CaptureSequenceProcessor<Request, FakeCaptureSequence> = fakeCaptureSequenceProcessor
        }
    private val timeSource = SystemTimeSource()
    private val cameraGraphFlags =
        CameraGraph.Flags(
            finalizeSessionOnCloseBehavior = FinalizeSessionOnCloseBehavior.OFF,
            closeCaptureSessionOnDisconnect = false,
        )

    private val fakeSurfaces = FakeSurfaces()
    private val surface1: Surface = fakeSurfaces.createFakeSurface()
    private val surface2: Surface = fakeSurfaces.createFakeSurface()
    private val surface3: Surface = fakeSurfaces.createFakeSurface()

    private val cameraId = CameraId("1")
    private val streamConfig1 =
        CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888, cameraId)
    private val streamConfig2 =
        CameraStream.Config.create(Size(1280, 720), StreamFormat.JPEG, cameraId)
    private val streamConfig3 =
        CameraStream.Config.create(
            Size(1280, 720),
            StreamFormat.UNKNOWN,
            cameraId,
            OutputStream.OutputType.SURFACE_TEXTURE,
        )
    private val graphConfig =
        CameraGraph.Config(cameraId, listOf(streamConfig1, streamConfig2, streamConfig3))

    private val fakeCameraMetadata =
        FakeCameraMetadata.fromTemplate(template = HighEndDeviceTemplate, cameraId = cameraId)
    private val streamGraph: StreamGraph =
        StreamGraphImpl(fakeCameraMetadata, graphConfig, mock(), mock(), MemoryEstimator.create())

    private val stream1: StreamId = streamGraph[streamConfig1]!!.id
    private val stream2: StreamId = streamGraph[streamConfig2]!!.id
    private val stream3Deferred: StreamId = streamGraph[streamConfig3]!!.id

    private val captureSessionFactory =
        FakeCaptureSessionFactory(
            requiredStreams = setOf(stream1, stream2),
            deferrableStreams = setOf(stream3Deferred),
        )

    private val fakeCameraDevice: CameraDeviceWrapper = mock()
    private val fakeCaptureSession: CameraCaptureSessionWrapper = mock()

    @After
    fun teardown() {
        fakeSurfaces.close()
    }

    @Test
    fun shutdownBeforeCameraDoesNotAcceptCamera() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )
        // When disconnect is called first
        state.shutdown()

        // Setting a camera device has no effect
        state.cameraDevice = fakeCameraDevice

        // And a captureSession is never created
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
    }

    @Test
    fun shutdownBeforeCameraCallsSurfaceListener() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )

        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface2))

        // And a device is never set
        state.shutdown()

        // Then fakeSurfaceListener marks surfaces as inactive.
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface2))
    }

    @Test
    fun createCaptureSessionInvokesGraphStartedOnceAndGraphModifiedWhenDeferredSurfaceIsAvailable() =
        runTest {
            val fakeThreads = FakeThreads.fromTestScope(this)
            val state =
                CaptureSessionState(
                    fakeGraphListener,
                    captureSessionFactory,
                    captureSequenceProcessorFactory,
                    cameraSurfaceManager,
                    timeSource,
                    cameraGraphFlags,
                    concurrentSessionSequencer = null,
                    streamGraph,
                    StrictMode(true),
                    fakeThreads,
                    this,
                )

            // When surfaces are configured
            state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
            verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface1))
            verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface2))

            // And a device is set
            state.cameraDevice = fakeCameraDevice

            // Advance to make sure a capture session is created.
            advanceUntilIdle()

            // Feed a fake capture session
            state.onConfigured(fakeCaptureSession)

            // The graph should be started (making request processor is active)
            verify(fakeGraphListener, times(1)).onGraphStarted(any())

            // Now provide the deferred Surface.
            state.configureSurfaceMap(
                mapOf(stream1 to surface1, stream2 to surface2, stream3Deferred to surface3)
            )
            advanceUntilIdle()

            // The graph should be started only once.
            verify(fakeGraphListener, times(1)).onGraphStarted(any())

            // The graph should be modified (to retry any pending requests).
            verify(fakeGraphListener, times(1)).onGraphModified(any())
        }

    @Test
    fun shutdownAfterCaptureSessionDoesNotCallOnSurfaceInactive() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )

        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface2))

        // And a device is set
        state.cameraDevice = fakeCameraDevice

        // Advance to make sure a capture session is created.
        advanceUntilIdle()

        // And the state is then disconnected
        state.shutdown()

        // Then fakeSurfaceListener does not mark surfaces as inactive.
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
        verify(fakeSurfaceListener, never()).onSurfaceInactive(eq(surface1))
        verify(fakeSurfaceListener, never()).onSurfaceInactive(eq(surface2))
    }

    @Test
    fun onSessionFinalizeCallsSurfaceListener() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )
        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        // And session is finalized
        state.onSessionFinalized()

        // Then fakeSurfaceListener marks surfaces as inactive.
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface2))
    }

    @Test
    fun onConfigureFailedCallsSurfaceListener() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )
        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        // And configuration fails
        state.onConfigureFailed(fakeCaptureSession)

        // Then fakeSurfaceListener marks surfaces as inactive.
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphError(any())
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface2))
    }

    @Test
    fun onClosedCallsSurfaceListener() = runTest {
        val fakeThreads = FakeThreads.fromTestScope(this)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                cameraGraphFlags,
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(true),
                fakeThreads,
                this,
            )
        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        // And the capture session is closed
        state.onClosed(fakeCaptureSession)

        // Then fakeSurfaceListener marks surfaces as inactive.
        advanceUntilIdle()
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceInactive(eq(surface2))
    }

    @Test
    fun captureSessionStateClosesCaptureSessionWhenQuirkIsEnabled() = runTest {
        val fakeThreads = FakeThreads.fromDispatcher(Dispatchers.IO)
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                CameraGraph.Flags(closeCaptureSessionOnDisconnect = true),
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(false),
                fakeThreads,
                this,
            )

        // When surfaces are configured
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface1))
        verify(fakeSurfaceListener, times(1)).onSurfaceActive(eq(surface2))

        // And a device is set
        state.cameraDevice = fakeCameraDevice

        // Advance to make sure a capture session is created.
        advanceUntilIdle()

        // Feed a fake capture session
        state.onConfigured(fakeCaptureSession)

        // And the state is then disconnected
        state.shutdown()

        // Then make sure we close the capture session before notifying onGraphStopped.
        val inOrder = inOrder(fakeCaptureSession, fakeGraphListener)
        inOrder.verify(fakeCaptureSession, times(1)).close()
        inOrder.verify(fakeGraphListener, times(1)).onGraphStopped(any())
    }

    @Test
    fun captureSessionStateSkipsAwaitSessionWhenSessionCreationFails() = runTest {
        val fakeThreads = FakeThreads.fromDispatcher(Dispatchers.IO)
        var finalizeElapsed: Duration? = null

        // Create a fake capture session factory that fails session creation early.
        val fakeSessionFactory =
            object : CaptureSessionFactory {
                override fun create(
                    cameraDevice: CameraDeviceWrapper,
                    surfaces: Map<StreamId, Surface>,
                    captureSessionState: CaptureSessionState,
                ): CaptureSessionFactory.Result {
                    // When session configuration fails, the factory would invoke onSessionFinalized
                    // before returning the failed result.
                    finalizeElapsed = measureTime { captureSessionState.onSessionFinalized() }
                    return CaptureSessionFactory.Result.Failed
                }
            }
        val state =
            CaptureSessionState(
                fakeGraphListener,
                fakeSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                CameraGraph.Flags(closeCaptureSessionOnDisconnect = true),
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(false),
                fakeThreads,
                this,
            )

        // Simulate a sequence that would trigger capture session creation at the session factory.
        state.cameraDevice = fakeCameraDevice
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))

        // When CaptureSessionState is finalized and closing the capture session is needed,
        // disconnect() waits up to CAPTURE_SESSION_TIMEOUT for session creation. When creation
        // fails early, onSessionFinalized() signals the latch so disconnect() returns without
        // waiting for the timeout.
        advanceUntilIdle()
        assertThat(requireNotNull(finalizeElapsed)).isLessThan(CAPTURE_SESSION_TIMEOUT)
        verify(fakeGraphListener, times(1)).onGraphStopping()
        verify(fakeGraphListener, times(1)).onGraphStopped(null)
    }

    @Test
    fun onConfigureFailedBeforeConfiguredDoesNotWaitForItself() = runTest {
        val state = createStateWithAttemptedSession()

        // disconnect() waits for the session attempt to complete, which this very call signals.
        val elapsed = measureTime { state.onConfigureFailed(fakeCaptureSession) }

        assertThat(elapsed).isLessThan(CAPTURE_SESSION_TIMEOUT)
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
    }

    @Test
    fun onClosedBeforeConfiguredDoesNotWaitForItself() = runTest {
        val state = createStateWithAttemptedSession()

        val elapsed = measureTime { state.onClosed(fakeCaptureSession) }

        assertThat(elapsed).isLessThan(CAPTURE_SESSION_TIMEOUT)
        verify(fakeGraphListener, times(1)).onGraphStopped(isNull())
    }

    private fun TestScope.createStateWithAttemptedSession(): CaptureSessionState {
        val state =
            CaptureSessionState(
                fakeGraphListener,
                captureSessionFactory,
                captureSequenceProcessorFactory,
                cameraSurfaceManager,
                timeSource,
                CameraGraph.Flags(
                    closeCaptureSessionOnDisconnect = true,
                    abortCapturesOnStop = false,
                ),
                concurrentSessionSequencer = null,
                streamGraph,
                StrictMode(false),
                FakeThreads.fromDispatcher(Dispatchers.IO),
                this,
            )
        state.configureSurfaceMap(mapOf(stream1 to surface1, stream2 to surface2))
        state.cameraDevice = fakeCameraDevice
        advanceUntilIdle()
        return state
    }

    private companion object {
        /** Mirrors the capture session timeout in [CaptureSessionState]. */
        val CAPTURE_SESSION_TIMEOUT = 3.seconds
    }
}
