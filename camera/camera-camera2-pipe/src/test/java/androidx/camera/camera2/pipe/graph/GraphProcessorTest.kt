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

import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureRequest.CONTROL_AE_LOCK
import android.util.Size
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraGraphId
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.CaptureSequenceProcessor
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.Frame.Companion.isFrameInfoAvailable
import androidx.camera.camera2.pipe.Frame.Companion.isImageAvailable
import androidx.camera.camera2.pipe.GraphState
import androidx.camera.camera2.pipe.GraphState.GraphStateError
import androidx.camera.camera2.pipe.GraphState.GraphStateStopped
import androidx.camera.camera2.pipe.GraphStateListener
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.compat.Camera2Quirks
import androidx.camera.camera2.pipe.internal.FrameCaptureQueue
import androidx.camera.camera2.pipe.internal.FrameDistributor
import androidx.camera.camera2.pipe.testing.FakeCamera2MetadataProvider
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeCaptureSequence
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isCapture
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isClose
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRejected
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.isRepeating
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requests
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor.Companion.requiredParameters
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeGraphConfigs
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.ImageSimulator
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
internal class GraphProcessorTest {
    private val testScope = TestScope()
    private val fakeThreads = FakeThreads.fromTestScope(testScope)

    private val globalListener = FakeRequestListener()
    private val graphListener3A = Listener3A()
    private val streamId = StreamId(0)
    private val fakeSurfaces = FakeSurfaces()
    private val surfaceMap = mapOf(streamId to fakeSurfaces.createFakeSurface())
    private val fakeGraphStateListener = FakeGraphStateListener()

    private val csp1 = FakeCaptureSequenceProcessor().also { it.surfaceMap = surfaceMap }
    private val csp2 = FakeCaptureSequenceProcessor().also { it.surfaceMap = surfaceMap }

    private val grp1 = GraphRequestProcessor.from(csp1)
    private val grp2 = GraphRequestProcessor.from(csp2)

    private val requestListener1 = FakeRequestListener()
    private val request1 = Request(listOf(StreamId(0)), listeners = listOf(requestListener1))

    private val requestListener2 = FakeRequestListener()
    private val request2 = Request(listOf(StreamId(0)), listeners = listOf(requestListener2))

    private val cameraMetadata =
        FakeCameraMetadata.fromTemplate(template = HighEndDeviceTemplate, cameraId = CameraId("0"))

    private val imageStreamConfig =
        CameraStream.Config.create(
            Size(640, 480),
            StreamFormat.YUV_420_888,
            imageSourceConfig = ImageSourceConfig(5),
        )
    private val imageSimulator = ImageSimulator(listOf(imageStreamConfig), cameraMetadata)
    private val imageStreamId = imageSimulator.streamGraph[imageStreamConfig]!!.id
    private val frameCaptureQueue = FrameCaptureQueue()
    private val frameDistributor =
        FrameDistributor(imageSimulator.streamGraph, frameCaptureQueue, true, 0L, testScope)

    private val graphProcessor =
        GraphProcessorImpl(
            fakeThreads,
            CameraGraphId.nextId(),
            FakeGraphConfigs.graphConfig.copy(graphStateListeners = listOf(fakeGraphStateListener)),
            graphListener3A,
            arrayListOf(globalListener),
            Camera2Quirks(
                metadataProvider =
                    FakeCamera2MetadataProvider(mapOf(cameraMetadata.camera to cameraMetadata)),
                strictMode = StrictMode(false),
            ),
            frameDistributor,
        )

    @After
    fun teardown() {
        frameDistributor.close()
        frameCaptureQueue.close()
        imageSimulator.checkImagesClosed()
        imageSimulator.close()
        fakeSurfaces.close()
    }

    @Test
    fun graphProcessorSubmitsRequests() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.submit(request1)
        advanceUntilIdle()

        // Make sure the requests get submitted to the request processor
        assertThat(csp1.events.size).isEqualTo(1)

        assertThat(csp1.events[0].isCapture).isTrue()
        assertThat(csp1.events[0].requiredParameters)
            .containsEntry(CaptureRequest.JPEG_THUMBNAIL_QUALITY, 42)
    }

    @Test
    fun graphProcessorResetsFrameDistributorOnNewSessionAndSkipsDuplicateStart() =
        testScope.runTest {
            val frameZero = CameraFrameNumber(0)
            val imageRequest = Request(streams = listOf(imageStreamId))
            val imageRequestMetadata =
                FakeRequestMetadata.from(
                    imageRequest,
                    imageSimulator.streamToSurfaceMap,
                    repeating = false,
                )

            val session1Capture = frameCaptureQueue.enqueue(imageRequest)
            val session2Capture = frameCaptureQueue.enqueue(imageRequest)
            val session3Capture = frameCaptureQueue.enqueue(imageRequest)
            var session1Frame: Frame? = null
            var session2Frame: Frame? = null
            var session3Frame: Frame? = null
            try {
                graphProcessor.onGraphStarted(grp1)
                frameDistributor.onStarted(imageRequestMetadata, frameZero, CameraTimestamp(1_000L))
                session1Frame = checkNotNull(session1Capture.getFrame())
                assertThat(session1Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
                assertThat(session1Frame.imageStatus(imageStreamId)).isEqualTo(OutputStatus.PENDING)

                // Duplicate start with the same processor must not reset the active session.
                graphProcessor.onGraphStarted(grp1)
                assertThat(session1Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
                assertThat(session1Frame.imageStatus(imageStreamId)).isEqualTo(OutputStatus.PENDING)

                // Stopping alone must not reset pending outputs.
                graphProcessor.onGraphStopping()
                graphProcessor.onGraphStopped(grp1)
                assertThat(session1Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
                assertThat(session1Frame.imageStatus(imageStreamId)).isEqualTo(OutputStatus.PENDING)

                // Starting a new capture session resets FrameDistributor and aborts prior outputs.
                graphProcessor.onGraphStarted(grp2)
                assertThat(session1Frame.frameInfoStatus)
                    .isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
                assertThat(session1Frame.imageStatus(imageStreamId))
                    .isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)

                // Session 2 can start frame 0 cleanly.
                frameDistributor.onStarted(imageRequestMetadata, frameZero, CameraTimestamp(5_000L))
                session2Frame = checkNotNull(session2Capture.getFrame())
                assertThat(session2Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
                assertThat(session2Frame.imageStatus(imageStreamId)).isEqualTo(OutputStatus.PENDING)

                // Direct transition from grp2 to grp3 without onGraphStopped also resets.
                val csp3 = FakeCaptureSequenceProcessor().also { it.surfaceMap = surfaceMap }
                val grp3 = GraphRequestProcessor.from(csp3)
                graphProcessor.onGraphStarted(grp3)
                assertThat(session2Frame.frameInfoStatus)
                    .isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
                assertThat(session2Frame.imageStatus(imageStreamId))
                    .isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)

                // Session 3 frame 0 receives both metadata and image without collision.
                val session3Timestamp = CameraTimestamp(9_000L)
                frameDistributor.onStarted(imageRequestMetadata, frameZero, session3Timestamp)
                session3Frame = checkNotNull(session3Capture.getFrame())
                val session3FrameInfo =
                    FakeFrameInfo(
                        metadata =
                            FakeFrameMetadata(
                                camera = cameraMetadata.camera,
                                frameNumber = frameZero,
                            ),
                        requestMetadata = imageRequestMetadata,
                    )
                frameDistributor.onComplete(imageRequestMetadata, frameZero, session3FrameInfo)
                imageSimulator.simulateImage(imageStreamId, session3Timestamp.value)

                assertThat(session3Frame.isFrameInfoAvailable).isTrue()
                assertThat(session3Frame.getFrameInfo()).isSameInstanceAs(session3FrameInfo)
                assertThat(session3Frame.isImageAvailable(imageStreamId)).isTrue()
                val image = checkNotNull(session3Frame.getImage(imageStreamId))
                assertThat(image.timestamp).isEqualTo(session3Timestamp.value)
                image.close()
            } finally {
                session1Frame?.close()
                session2Frame?.close()
                session3Frame?.close()
                session1Capture.close()
                session2Capture.close()
                session3Capture.close()
            }
        }

    @Test
    fun graphProcessorResetsFrameDistributorBeforeSubmittingNewSessionRequests() {
        val unconfinedDispatcher = UnconfinedTestDispatcher()
        val unconfinedScope = TestScope(unconfinedDispatcher)
        val unconfinedThreads = FakeThreads.fromDispatcher(unconfinedDispatcher)

        val localImageSimulator = ImageSimulator(listOf(imageStreamConfig), cameraMetadata)
        val localStreamId = localImageSimulator.streamGraph[imageStreamConfig]!!.id
        val localFrameCaptureQueue = FrameCaptureQueue()
        val localFrameDistributor =
            FrameDistributor(
                localImageSimulator.streamGraph,
                localFrameCaptureQueue,
                isCameraTimebaseRealtime = true,
                realtimeToMonotonicOffsetNs = 0L,
                listenerScope = unconfinedScope,
            )
        val processor =
            GraphProcessorImpl(
                unconfinedThreads,
                CameraGraphId.nextId(),
                FakeGraphConfigs.graphConfig,
                Listener3A(),
                listOf(globalListener, localFrameDistributor),
                Camera2Quirks(
                    metadataProvider =
                        FakeCamera2MetadataProvider(mapOf(cameraMetadata.camera to cameraMetadata)),
                    strictMode = StrictMode(false),
                ),
                localFrameDistributor,
            )

        val frameZero = CameraFrameNumber(0)
        val session1Request = Request(streams = listOf(localStreamId))
        val session2Request = Request(streams = listOf(localStreamId))
        val session1RequestMetadata =
            FakeRequestMetadata.from(
                session1Request,
                localImageSimulator.streamToSurfaceMap,
                repeating = false,
            )
        val session1Capture = localFrameCaptureQueue.enqueue(session1Request)
        val session2Capture = localFrameCaptureQueue.enqueue(session2Request)
        var session1Frame: Frame? = null
        var session2Frame: Frame? = null
        try {
            val session1Csp =
                FakeCaptureSequenceProcessor().also {
                    it.surfaceMap = localImageSimulator.streamToSurfaceMap
                }
            val session1Grp = GraphRequestProcessor.from(session1Csp)
            processor.onGraphStarted(session1Grp)

            localFrameDistributor.onStarted(
                session1RequestMetadata,
                frameZero,
                CameraTimestamp(1_000L),
            )
            session1Frame = checkNotNull(session1Capture.getFrame())
            assertThat(session1Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
            assertThat(session1Frame.imageStatus(localStreamId)).isEqualTo(OutputStatus.PENDING)

            // Queue a capture request while stopped so onGraphStarted(session2Grp) submits it
            // immediately on the unconfined dispatcher.
            processor.onGraphStopping()
            processor.onGraphStopped(session1Grp)
            processor.submit(session2Request)

            val session2Timestamp = CameraTimestamp(5_000L)
            var frameInfoStatusAtSubmit: OutputStatus? = null
            var imageStatusAtSubmit: OutputStatus? = null
            val session2Delegate =
                FakeCaptureSequenceProcessor().also {
                    it.surfaceMap = localImageSimulator.streamToSurfaceMap
                }
            val session2Csp =
                object :
                    CaptureSequenceProcessor<Request, FakeCaptureSequence> by session2Delegate {
                    override fun submit(captureSequence: FakeCaptureSequence): Int? {
                        frameInfoStatusAtSubmit = session1Frame.frameInfoStatus
                        imageStatusAtSubmit = session1Frame.imageStatus(localStreamId)
                        val sequenceId = session2Delegate.submit(captureSequence)
                        localFrameDistributor.onStarted(
                            captureSequence.captureMetadataList.first(),
                            frameZero,
                            session2Timestamp,
                        )
                        return sequenceId
                    }
                }
            val session2Grp = GraphRequestProcessor.from(session2Csp)

            processor.onGraphStarted(session2Grp)

            // Prior session outputs must already be aborted before session 2's request is
            // submitted.
            assertThat(frameInfoStatusAtSubmit).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
            assertThat(imageStatusAtSubmit).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)

            // Session 2's frame 0 (started during submit) must remain active and complete cleanly.
            session2Frame = checkNotNull(session2Capture.getFrame())
            assertThat(session2Frame.frameInfoStatus).isEqualTo(OutputStatus.PENDING)
            assertThat(session2Frame.imageStatus(localStreamId)).isEqualTo(OutputStatus.PENDING)

            val session2RequestMetadata =
                (session2Delegate.events.first() as FakeCaptureSequenceProcessor.Submit)
                    .captureSequence
                    .captureMetadataList
                    .first()
            val session2FrameInfo =
                FakeFrameInfo(
                    metadata =
                        FakeFrameMetadata(camera = cameraMetadata.camera, frameNumber = frameZero),
                    requestMetadata = session2RequestMetadata,
                )
            localFrameDistributor.onComplete(session2RequestMetadata, frameZero, session2FrameInfo)
            localImageSimulator.simulateImage(localStreamId, session2Timestamp.value)

            assertThat(session2Frame.isFrameInfoAvailable).isTrue()
            assertThat(session2Frame.getFrameInfo()).isSameInstanceAs(session2FrameInfo)
            assertThat(session2Frame.isImageAvailable(localStreamId)).isTrue()
            val image = checkNotNull(session2Frame.getImage(localStreamId))
            assertThat(image.timestamp).isEqualTo(session2Timestamp.value)
            image.close()
        } finally {
            session1Frame?.close()
            session2Frame?.close()
            session1Capture.close()
            session2Capture.close()
            processor.close()
            localFrameDistributor.close()
            localFrameCaptureQueue.close()
            localImageSimulator.checkImagesClosed()
            localImageSimulator.close()
        }
    }

    @Test
    fun graphProcessorSubmitsRequestsToMostRecentProcessor() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.onGraphStarted(grp2)
        graphProcessor.submit(request1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isClose).isTrue()

        assertThat(csp2.events.size).isEqualTo(1)
        assertThat(csp2.events[0].isCapture).isTrue()
        assertThat(csp2.events[0].requests).containsExactly(request1)
    }

    @Test
    fun graphProcessorSubmitsQueuedRequests() = testScope.runTest {
        graphProcessor.submit(request1)
        graphProcessor.submit(request2)

        // Request1 and 2 should be queued and will be submitted even when the request
        // processor is set after the requests are submitted.
        graphProcessor.onGraphStarted(grp1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(2)
        assertThat(csp1.events[0].isCapture).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        assertThat(csp1.events[1].isCapture).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request2)
    }

    @Test
    fun graphProcessorSubmitsBurstsOfRequestsTogetherWithExtras() = testScope.runTest {
        graphProcessor.submit(listOf(request1, request2))
        graphProcessor.onGraphStarted(grp1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isCapture).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1, request2).inOrder()
    }

    @Test
    fun graphProcessorDoesNotForgetRejectedRequests() = testScope.runTest {
        csp1.rejectSubmit = true
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.submit(request1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRejected).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        graphProcessor.submit(request2)
        advanceUntilIdle()
        assertThat(csp1.events.size).isEqualTo(2)
        assertThat(csp1.events[1].isRejected).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request1) // Re-attempt #1

        graphProcessor.onGraphStarted(grp2)
        advanceUntilIdle()

        // Assert that after a new request processor is set, it receives the queued up requests.
        assertThat(csp2.events.size).isEqualTo(2)
        assertThat(csp2.events[0].isCapture).isTrue()
        assertThat(csp2.events[0].requests).containsExactly(request1)
        assertThat(csp2.events[1].isCapture).isTrue()
        assertThat(csp2.events[1].requests).containsExactly(request2).inOrder()
    }

    @Test
    fun graphProcessorContinuesSubmittingRequestsWhenFirstRequestIsRejected() = testScope.runTest {

        // Note: setting the requestProcessor, and calling submit() can both trigger a call
        // to submit a request.
        csp1.rejectSubmit = true
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.submit(request1)
        advanceUntilIdle()

        // Check to make sure that submit is called at least once, and that request1 is rejected
        // from the request processor.
        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRejected).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        // Stop rejecting requests
        csp1.rejectSubmit = false

        graphProcessor.submit(request2)
        advanceUntilIdle()

        // Assert that immediately after we get a successfully submitted request, the
        //  next request is also submitted.
        assertThat(csp1.events.size).isEqualTo(3)
        assertThat(csp1.events[1].isCapture).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request1)
        assertThat(csp1.events[2].isCapture).isTrue()
        assertThat(csp1.events[2].requests).containsExactly(request2)
    }

    @Test
    fun graphProcessorSetsRepeatingRequest() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        graphProcessor.repeatingRequest = request2
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRepeating).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request2)
        assertThat(csp1.events[0].requiredParameters)
            .containsEntry(CaptureRequest.JPEG_THUMBNAIL_QUALITY, 42)
    }

    @Test
    fun graphProcessorDoesNotForgetRejectedRepeatingRequests() = testScope.runTest {
        csp1.rejectSubmit = true
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRejected).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        graphProcessor.repeatingRequest = request2
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(3)
        assertThat(csp1.events[1].isRejected).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request2)
        assertThat(csp1.events[2].isRejected).isTrue()
        assertThat(csp1.events[2].requests).containsExactly(request1) // fallback attempt

        csp1.rejectSubmit = false
        graphProcessor.invalidate()
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(4)
        assertThat(csp1.events[3].isRepeating).isTrue()
        assertThat(csp1.events[3].requests).containsExactly(request2)
    }

    @Test
    fun graphProcessorTracksRepeatingRequest() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRepeating).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        graphProcessor.onGraphStarted(grp2)
        advanceUntilIdle()

        assertThat(csp2.events.size).isEqualTo(1)
        assertThat(csp2.events[0].isRepeating).isTrue()
        assertThat(csp2.events[0].requests).containsExactly(request1)
    }

    @Test
    fun graphProcessorTracksRejectedRepeatingRequests() = testScope.runTest {
        csp1.rejectSubmit = true
        graphProcessor.onGraphStarted(grp1)
        graphProcessor.repeatingRequest = request1
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(1)
        assertThat(csp1.events[0].isRejected).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)

        graphProcessor.onGraphStarted(grp2)
        advanceUntilIdle()

        assertThat(csp2.events.size).isEqualTo(1)
        assertThat(csp2.events[0].isRepeating).isTrue()
        assertThat(csp2.events[0].requests).containsExactly(request1)
    }

    @Test
    fun graphProcessorSubmitsRepeatingRequestAndQueuedRequests() = testScope.runTest {
        graphProcessor.repeatingRequest = request1
        graphProcessor.submit(request2)
        advanceUntilIdle()

        graphProcessor.onGraphStarted(grp1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(2)
        assertThat(csp1.events[0].isRepeating).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)
        assertThat(csp1.events[1].isCapture).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request2)
    }

    @Test
    fun graphProcessorAbortsQueuedRequests() = testScope.runTest {
        graphProcessor.repeatingRequest = request1
        graphProcessor.submit(request2)

        // Abort queued and in-flight requests.
        graphProcessor.abort()
        graphProcessor.onGraphStarted(grp1)

        val abortEvent1 = requestListener2.onAbortedFlow.first()
        val globalAbortEvent = globalListener.onAbortedFlow.first()

        assertThat(abortEvent1.request).isSameInstanceAs(request2)
        assertThat(globalAbortEvent.request).isSameInstanceAs(request2)
    }

    @Test
    fun closingGraphProcessorAbortsSubsequentRequests() = testScope.runTest {
        graphProcessor.close()
        advanceUntilIdle()

        // Abort queued and in-flight requests.
        // graphProcessor.onGraphStarted(graphRequestProcessor1)
        graphProcessor.repeatingRequest = request1
        graphProcessor.submit(request2)

        val abortEvent1 =
            withTimeoutOrNull(50.milliseconds) { requestListener1.onAbortedFlow.firstOrNull() }
        val abortEvent2 = requestListener2.onAbortedFlow.first()
        assertThat(abortEvent1).isNull()
        assertThat(abortEvent2.request).isSameInstanceAs(request2)
    }

    @Test
    fun graphProcessorResubmitsParametersAfterGraphStarts() = testScope.runTest {
        // Submit a repeating request first to make sure we have one in progress.
        graphProcessor.repeatingRequest = request1
        graphProcessor.trigger(mapOf<CaptureRequest.Key<*>, Any>(CONTROL_AE_LOCK to false))
        graphProcessor.onGraphStarted(grp1)
        advanceUntilIdle()

        assertThat(csp1.events.size).isEqualTo(2)
        assertThat(csp1.events[0].isRepeating).isTrue()
        assertThat(csp1.events[0].requests).containsExactly(request1)
        assertThat(csp1.events[1].isCapture).isTrue()
        assertThat(csp1.events[1].requests).containsExactly(request1)
        assertThat(csp1.events[1].requiredParameters).containsEntry(CONTROL_AE_LOCK, false)
    }

    @Test
    fun graphProcessorSubmitsLatestParametersWhenSubmittedTwiceBeforeGraphStarts() =
        testScope.runTest {

            // Submit a repeating request first to make sure we have one in progress.
            graphProcessor.repeatingRequest = request1
            graphProcessor.trigger(mapOf<CaptureRequest.Key<*>, Any>(CONTROL_AE_LOCK to false))
            graphProcessor.trigger(mapOf<CaptureRequest.Key<*>, Any>(CONTROL_AE_LOCK to true))
            advanceUntilIdle()

            graphProcessor.onGraphStarted(grp1)
            advanceUntilIdle()

            assertThat(csp1.events.size).isEqualTo(3)
            assertThat(csp1.events[0].isRepeating).isTrue()
            assertThat(csp1.events[0].requests).containsExactly(request1)

            assertThat(csp1.events[1].isCapture).isTrue()
            assertThat(csp1.events[1].requests).containsExactly(request1)
            assertThat(csp1.events[1].requiredParameters).containsEntry(CONTROL_AE_LOCK, false)

            assertThat(csp1.events[2].isCapture).isTrue()
            assertThat(csp1.events[2].requests).containsExactly(request1)
            assertThat(csp1.events[2].requiredParameters).containsEntry(CONTROL_AE_LOCK, true)
        }

    @Test
    fun tryTriggerShouldReturnFalseWhenNoRepeatingRequestIsQueued() = testScope.runTest {
        graphProcessor.onGraphStarted(grp1)
        advanceUntilIdle()

        assertThrows<IllegalStateException> {
            graphProcessor.trigger(mapOf<CaptureRequest.Key<*>, Any>(CONTROL_AE_LOCK to true))
        }
    }

    @Test
    fun graphProcessorChangesGraphStateOnError() = testScope.runTest {
        assertThat(graphProcessor.graphState.value).isEqualTo(GraphStateStopped)

        graphProcessor.onGraphStarted(grp1)
        graphProcessor.onGraphError(
            GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        )
        assertThat(graphProcessor.graphState.value).isInstanceOf(GraphStateError::class.java)
    }

    @Test
    fun graphProcessorDropsStaleErrors() = testScope.runTest {
        assertThat(graphProcessor.graphState.value).isEqualTo(GraphStateStopped)

        graphProcessor.onGraphError(
            GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        )
        assertThat(graphProcessor.graphState.value).isEqualTo(GraphStateStopped)

        graphProcessor.onGraphStarting()
        graphProcessor.onGraphStarted(grp1)

        // GraphProcessor should drop errors while the camera graph is stopping.
        graphProcessor.onGraphStopping()
        graphProcessor.onGraphError(
            GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        )
        assertThat(graphProcessor.graphState.value).isEqualTo(GraphStateStopped)

        // GraphProcessor should also drop errors while the camera graph is stopped.
        graphProcessor.onGraphStopped(grp1)
        graphProcessor.onGraphError(
            GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        )
        assertThat(graphProcessor.graphState.value).isEqualTo(GraphStateStopped)
    }

    @Test
    fun graphProcessorChangesGraphStateListenerOnError() = testScope.runTest {
        assertThat(fakeGraphStateListener.states).isEmpty()

        graphProcessor.onGraphStarted(grp1)
        assertThat(fakeGraphStateListener.states.last()).isEqualTo(GraphState.GraphStateStarted)

        val testError = GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        graphProcessor.onGraphError(testError)

        val lastState = fakeGraphStateListener.states.last()
        assertThat(lastState).isInstanceOf(GraphStateError::class.java)
        assertThat((lastState as GraphStateError).cameraError).isEqualTo(testError.cameraError)
    }

    @Test
    fun graphProcessorForwardsAllEvents() = testScope.runTest {
        // Initially, no states have been dispatched to the listener.
        assertThat(fakeGraphStateListener.states).isEmpty()

        // When an error is received, it should be forwarded immediately.
        val error1 = GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)
        graphProcessor.onGraphError(error1)
        assertThat(fakeGraphStateListener.states).containsExactly(error1)

        // After stopping, if another error is received, it should also be forwarded, as the
        // GraphProcessor is now stateless and just dispatches events.
        graphProcessor.onGraphStopping()
        graphProcessor.onGraphStopped(null)
        val error2 = GraphStateError(CameraError.ERROR_CAMERA_SERVICE, willAttemptRetry = false)
        graphProcessor.onGraphError(error2)

        assertThat(fakeGraphStateListener.states)
            .containsExactly(error1, GraphState.GraphStateStopping, GraphStateStopped, error2)
            .inOrder()
    }

    private class FakeGraphStateListener : GraphStateListener {
        val states = mutableListOf<GraphState>()

        override fun onGraphStarting() {
            states.add(GraphState.GraphStateStarting)
        }

        override fun onGraphStarted() {
            states.add(GraphState.GraphStateStarted)
        }

        override fun onGraphStopping() {
            states.add(GraphState.GraphStateStopping)
        }

        override fun onGraphStopped() {
            states.add(GraphStateStopped)
        }

        override fun onGraphError(graphStateError: GraphStateError) {
            states.add(graphStateError)
        }
    }
}
