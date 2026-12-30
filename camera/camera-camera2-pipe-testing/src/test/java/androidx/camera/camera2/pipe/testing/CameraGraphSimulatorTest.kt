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

package androidx.camera.camera2.pipe.testing

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.util.Size
import androidx.camera.camera2.pipe.AeMode
import androidx.camera.camera2.pipe.CameraError
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.GraphState.GraphStateError
import androidx.camera.camera2.pipe.GraphState.GraphStateStarted
import androidx.camera.camera2.pipe.GraphState.GraphStateStarting
import androidx.camera.camera2.pipe.GraphState.GraphStateStopped
import androidx.camera.camera2.pipe.GraphState.GraphStateStopping
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.media.ImageReaderWrapper
import androidx.camera.common.CameraId
import androidx.camera.common.ImageWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class CameraGraphSimulatorTest {
    private val testScope = TestScope()
    private val metadata =
        FakeCameraMetadata.fromTemplate(
            template = HighEndDeviceTemplate,
            lensFacing = CameraCharacteristics.LENS_FACING_FRONT,
        )

    private val streamConfig = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)

    private val graphConfig =
        CameraGraph.Config(camera = metadata.camera, streams = listOf(streamConfig))

    private val context = ApplicationProvider.getApplicationContext() as Context
    private val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
    private val stream = checkNotNull(simulator.streams[streamConfig])
    private val fakeSurfaces = FakeSurfaces()

    @After
    fun tearDown() {
        simulator.close()
        fakeSurfaces.close()
    }

    @Test
    fun closingCameraGraphSimulatorShouldStopCameraGraph() = testScope.runTest {
        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()

        simulator.close()
        advanceUntilIdle()

        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopped)
    }

    @Test
    fun simulatorCanSimulateRepeatingFrames() = testScope.runTest {
        val stream = simulator.streams[streamConfig]!!
        val listener = FakeRequestListener()
        val request = Request(streams = listOf(stream.id), listeners = listOf(listener))
        simulator.acquireSession().use { it.startRepeating(request) }
        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()

        val frame = simulator.simulateNextFrame()

        assertThat(frame.request).isSameInstanceAs(request)
        assertThat(frame.frameNumber.value).isGreaterThan(0)
        assertThat(frame.timestampNanos).isGreaterThan(0)

        val startEvent = listener.onStartedFlow.first()
        assertThat(startEvent.frameNumber).isNotNull()
        assertThat(startEvent.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(startEvent.timestamp).isNotNull()
        assertThat(startEvent.timestamp.value).isGreaterThan(0)
        assertThat(startEvent.requestMetadata.repeating).isTrue()
        assertThat(startEvent.requestMetadata.request.streams).contains(stream.id)
        assertThat(startEvent.requestMetadata.template).isEqualTo(graphConfig.defaultTemplate)

        val totalCaptureResultEvent =
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(50.milliseconds) { listener.onTotalCaptureResultFlow.first() }
            }

        assertThat(totalCaptureResultEvent).isNull()

        // Launch the callbacks in a coroutine job to test the behavior of the simulator.
        val simulateCallbacks = launch {
            val resultMetadata = mutableMapOf<CaptureResult.Key<*>, Any>()
            // Simulate two partial capture results, and one total capture result.
            resultMetadata[CaptureResult.LENS_STATE] = CaptureResult.LENS_STATE_MOVING
            frame.simulatePartialCaptureResult(resultMetadata)
            delay(10.milliseconds)

            resultMetadata[CaptureResult.LENS_APERTURE] = 2.0f
            frame.simulatePartialCaptureResult(resultMetadata)
            delay(10.milliseconds)

            resultMetadata[CaptureResult.FLASH_STATE] = CaptureResult.FLASH_STATE_FIRED
            frame.simulateTotalCaptureResult(resultMetadata)
            delay(10.milliseconds)

            frame.simulateComplete(
                resultMetadata,
                extraMetadata = mapOf(CaptureResult.LENS_APERTURE to 4.0f),
            )
        }

        val partialEvent1 = listener.onPartialCaptureResultFlow.first()
        assertThat(partialEvent1.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(partialEvent1.frameMetadata.camera).isEqualTo(metadata.camera)
        assertThat(partialEvent1.frameMetadata[CaptureResult.LENS_STATE]).isEqualTo(1)
        assertThat(partialEvent1.frameMetadata[CaptureResult.LENS_APERTURE]).isNull()
        assertThat(partialEvent1.frameMetadata[CaptureResult.FLASH_STATE]).isNull()

        val partialEvent2 = listener.onPartialCaptureResultFlow.drop(1).first()
        assertThat(partialEvent2.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(partialEvent2.frameMetadata.camera).isEqualTo(metadata.camera)
        assertThat(partialEvent2.frameMetadata[CaptureResult.LENS_STATE]).isEqualTo(1)
        assertThat(partialEvent2.frameMetadata[CaptureResult.LENS_APERTURE]).isEqualTo(2.0f)
        assertThat(partialEvent2.frameMetadata[CaptureResult.FLASH_STATE]).isNull()

        val totalEvent = listener.onTotalCaptureResultFlow.first()
        assertThat(totalEvent.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(totalEvent.frameInfo.camera).isEqualTo(metadata.camera)
        assertThat(totalEvent.frameInfo.metadata[CaptureResult.LENS_STATE]).isEqualTo(1)
        assertThat(totalEvent.frameInfo.metadata[CaptureResult.LENS_APERTURE]).isEqualTo(2.0f)
        assertThat(totalEvent.frameInfo.metadata[CaptureResult.FLASH_STATE]).isEqualTo(3)

        val completedEvent = listener.onCompleteFlow.first()
        assertThat(completedEvent.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(completedEvent.frameInfo.camera).isEqualTo(metadata.camera)
        assertThat(completedEvent.frameInfo.metadata[CaptureResult.LENS_STATE]).isEqualTo(1)
        assertThat(completedEvent.frameInfo.metadata[CaptureResult.LENS_APERTURE]).isEqualTo(4.0f)
        assertThat(completedEvent.frameInfo.metadata[CaptureResult.FLASH_STATE]).isEqualTo(3)

        simulateCallbacks.join()
    }

    @Test
    fun simulatorAbortsRequests() = testScope.runTest {
        val stream = simulator.streams[streamConfig]!!
        val listener = FakeRequestListener()
        val request = Request(streams = listOf(stream.id), listeners = listOf(listener))

        simulator.acquireSession().use { it.submit(request = request) }
        simulator.close()

        val abortedEvent = listener.onAbortedFlow.first()
        assertThat(abortedEvent.request).isSameInstanceAs(request)
    }

    @Test
    fun simulatorCanIssueBufferLoss() = testScope.runTest {
        val stream = simulator.streams[streamConfig]!!
        val outputId = stream.outputs.single().id
        val listener = FakeRequestListener()
        val request = Request(streams = listOf(stream.id), listeners = listOf(listener))

        simulator.acquireSession().use { it.submit(request = request) }

        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()

        val frame = simulator.simulateNextFrame()
        assertThat(frame.request).isSameInstanceAs(request)

        frame.simulateBufferLoss(stream.id, outputId)
        val lossEvent = listener.onBufferLostFlow.first()
        assertThat(lossEvent.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(lossEvent.requestMetadata.request).isSameInstanceAs(request)
        assertThat(lossEvent.streamId).isEqualTo(stream.id)
        assertThat(lossEvent.outputId).isEqualTo(outputId)
    }

    @Test
    fun simulatorCanSimulateSequenceCompleted() = testScope.runTest {
        val stream = simulator.streams[streamConfig]!!
        val listener = FakeRequestListener()
        val request = Request(streams = listOf(stream.id), listeners = listOf(listener))

        simulator.acquireSession().use { it.submit(request = request) }

        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()

        val frame = simulator.simulateNextFrame()
        assertThat(frame.request).isSameInstanceAs(request)

        frame.requestSequence.invokeOnSequenceCompleted(frame.frameNumber)
        val sequenceCompletedEvent = listener.onRequestSequenceCompletedFlow.first()
        assertThat(sequenceCompletedEvent.frameNumber).isEqualTo(frame.frameNumber)
        assertThat(sequenceCompletedEvent.requestMetadata.request).isSameInstanceAs(request)
    }

    @Test
    fun simulatorCanIssueMultipleFrames() = testScope.runTest {
        val stream = simulator.streams[streamConfig]!!
        val listener = FakeRequestListener()
        val request = Request(streams = listOf(stream.id), listeners = listOf(listener))

        simulator.acquireSession().use { it.startRepeating(request = request) }
        simulator.start()
        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()

        val frame1 = simulator.simulateNextFrame()
        val frame2 = simulator.simulateNextFrame()
        val frame3 = simulator.simulateNextFrame()

        assertThat(frame1).isNotEqualTo(frame2)
        assertThat(frame2).isNotEqualTo(frame3)
        assertThat(frame1.request).isSameInstanceAs(request)
        assertThat(frame2.request).isSameInstanceAs(request)
        assertThat(frame3.request).isSameInstanceAs(request)

        val simulateCallbacks = launch {
            val resultMetadata = mutableMapOf<CaptureResult.Key<*>, Any>()
            resultMetadata[CaptureResult.LENS_STATE] = CaptureResult.LENS_STATE_MOVING
            frame1.simulateTotalCaptureResult(resultMetadata)
            frame1.simulateComplete(resultMetadata)

            delay(15.milliseconds)
            frame2.simulateTotalCaptureResult(resultMetadata)
            frame2.simulateComplete(resultMetadata)

            delay(15.milliseconds)
            resultMetadata[CaptureResult.LENS_STATE] = CaptureResult.LENS_STATE_STATIONARY
            frame3.simulateTotalCaptureResult(resultMetadata)
            frame3.simulateComplete(resultMetadata)
        }

        val startEvents = withTimeout(250.milliseconds) { listener.onStartedFlow.take(3).toList() }
        assertThat(startEvents).hasSize(3)

        val event1 = startEvents[0]
        val event2 = startEvents[1]
        val event3 = startEvents[2]

        // Frame numbers are not equal
        assertThat(event1.frameNumber).isNotEqualTo(event2.frameNumber)
        assertThat(event2.frameNumber).isNotEqualTo(event3.frameNumber)

        // Timestamps are in ascending order
        assertThat(event3.timestamp.value).isGreaterThan(event2.timestamp.value)
        assertThat(event2.timestamp.value).isGreaterThan(event1.timestamp.value)

        // Metadata references the same request.
        assertThat(event1.requestMetadata.repeating).isTrue()
        assertThat(event2.requestMetadata.repeating).isTrue()
        assertThat(event3.requestMetadata.repeating).isTrue()
        assertThat(event1.requestMetadata.request).isSameInstanceAs(request)
        assertThat(event2.requestMetadata.request).isSameInstanceAs(request)
        assertThat(event3.requestMetadata.request).isSameInstanceAs(request)

        val completeEvents =
            withTimeout(250.milliseconds) { listener.onCompleteFlow.take(3).toList() }
        assertThat(completeEvents).hasSize(3)

        val completeEvent1 = completeEvents[0]
        val completeEvent2 = completeEvents[1]
        val completeEvent3 = completeEvents[2]

        assertThat(completeEvent1.frameNumber).isEqualTo(event1.frameNumber)
        assertThat(completeEvent2.frameNumber).isEqualTo(event2.frameNumber)
        assertThat(completeEvent3.frameNumber).isEqualTo(event3.frameNumber)

        assertThat(completeEvent1.frameInfo.metadata[CaptureResult.LENS_STATE])
            .isEqualTo(CaptureResult.LENS_STATE_MOVING)
        assertThat(completeEvent2.frameInfo.metadata[CaptureResult.LENS_STATE])
            .isEqualTo(CaptureResult.LENS_STATE_MOVING)
        assertThat(completeEvent3.frameInfo.metadata[CaptureResult.LENS_STATE])
            .isEqualTo(CaptureResult.LENS_STATE_STATIONARY)

        simulateCallbacks.join()
    }

    @Test
    fun simulatorCanSimulateGraphState() = testScope.runTest {
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopped)

        simulator.start()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStarting)

        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStarted)

        simulator.stop()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopping)

        simulator.simulateCameraStopped()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopped)
    }

    @Test
    fun simulatorCanSimulateGraphError() = testScope.runTest {
        val error = GraphStateError(CameraError.ERROR_CAMERA_DEVICE, willAttemptRetry = true)

        simulator.simulateCameraError(error)
        // The CameraGraph is stopped at this point, so the errors should be ignored.
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopped)

        simulator.start()
        simulator.simulateCameraError(error)
        val graphState = simulator.graphState.value
        assertThat(graphState).isInstanceOf(GraphStateError::class.java)
        val graphStateError = graphState as GraphStateError
        assertThat(graphStateError.cameraError).isEqualTo(error.cameraError)
        assertThat(graphStateError.willAttemptRetry).isEqualTo(error.willAttemptRetry)

        simulator.initializeSurfaces()
        simulator.simulateCameraStarted()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStarted)

        simulator.stop()
        simulator.simulateCameraStopped()
        simulator.simulateCameraError(error)
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStopped)
    }

    @Test
    fun simulatorWithImageSourceStreamCanBeStartedDirectly() = testScope.runTest {
        val streamConfig =
            CameraStream.Config.create(
                Size(1280, 720),
                StreamFormat.YUV_420_888,
                imageSourceConfig = ImageSourceConfig(10),
            )
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)

        // With all streams being ImageSource streams, initializeSurfaces shouldn't be needed.
        simulator.simulateCameraStarted()
        assertThat(simulator.graphState.value).isEqualTo(GraphStateStarted)

        simulator.close()
    }

    @Test
    fun simulatorShouldThrowWhenSurfacesArentInitialized() = testScope.runTest {
        // No Surface initialization, and no Surfaces are set on the stream. Thus,
        // simulateCameraStarted() should throw.
        assertThrows<IllegalStateException> { simulator.simulateCameraStarted() }
    }

    @Test
    fun externalSurfacesCanBeSetOnSimulator() = testScope.runTest {
        val fakeSurface = fakeSurfaces.createFakeSurface()

        simulator.setSurface(stream.id, fakeSurface)
        // All Surfaces are set, no initializeSurfaces() call should be required.
        simulator.simulateCameraStarted()
    }

    @Test
    fun simulatorCanBeStartedWithFakeImageReadersExternalSurfaces() = testScope.runTest {
        val streamConfig = CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        simulator.setSurface(cameraStream.id, fakeImageReader.surface)
        simulator.simulateCameraStarted()

        simulator.close()
    }

    @Test
    fun simulatorCanSimulateImagesWithFakeImageReadersExternalSurfaces() = testScope.runTest {
        val streamConfig = CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        var lastStreamId: StreamId? = null
        var lastOutputId: OutputId? = null
        var lastImage: ImageWrapper? = null
        fakeImageReader.onImageListener =
            ImageReaderWrapper.OnImageListener { streamId, outputId, image ->
                lastStreamId = streamId
                lastOutputId = outputId
                lastImage = image
            }

        simulator.setSurface(cameraStream.id, fakeImageReader.surface)
        simulator.simulateCameraStarted()

        val request = Request(listOf(cameraStream.id))
        simulator.acquireSession().use { it.submit(request) }

        val frame = simulator.simulateNextFrame()
        frame.simulateImages()
        frame.simulateComplete(emptyMap())
        advanceUntilIdle()

        assertThat(lastStreamId).isEqualTo(cameraStream.id)
        assertThat(lastOutputId).isEqualTo(cameraStream.outputs.single().id)
        assertThat(lastImage).isNotNull()

        fakeImageReader.close()
        simulator.close()
    }

    @Test
    fun simulatorCanSimulateImagesOnMultiOutputStreams() = testScope.runTest {
        val physicalCameraIdFirst = CameraId("4")
        val physicalCameraIdSecond = CameraId("5")
        val physicalCameraIdThird = CameraId("6")
        val outputStreamConfigs =
            listOf(
                OutputStream.Config.create(
                    Size(1280, 720),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdFirst,
                ),
                OutputStream.Config.create(
                    Size(1920, 1080),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdSecond,
                ),
                OutputStream.Config.create(
                    Size(1600, 900),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdThird,
                ),
            )
        val streamConfig = CameraStream.Config.create(outputStreamConfigs)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        var lastStreamId: StreamId? = null
        var lastOutputId: OutputId? = null
        var lastImage: ImageWrapper? = null
        fakeImageReader.onImageListener =
            ImageReaderWrapper.OnImageListener { streamId, outputId, image ->
                lastStreamId = streamId
                lastOutputId = outputId
                lastImage = image
            }

        simulator.setSurface(cameraStream.id, fakeImageReader.surface)
        simulator.simulateCameraStarted()

        val request = Request(listOf(cameraStream.id))
        simulator.acquireSession().use { it.submit(request) }

        val frame = simulator.simulateNextFrame()
        // Select CameraId
        frame.simulateImages(physicalCameraIds = setOf(physicalCameraIdSecond))
        frame.simulateComplete(emptyMap())
        advanceUntilIdle()

        assertThat(lastStreamId!!).isEqualTo(cameraStream.id)
        assertThat(lastOutputId!!).isEqualTo(cameraStream.outputs[1].id)
        assertThat(simulator.streams[lastOutputId]!!.camera).isEqualTo(physicalCameraIdSecond)
        assertThat(lastImage).isNotNull()

        fakeImageReader.close()
        simulator.close()
    }

    @Test
    fun simulatorCanSimulateImagesWithoutGivenPhysicalCameraIds() = testScope.runTest {
        val physicalCameraIdFirst = CameraId("4")
        val physicalCameraIdSecond = CameraId("5")
        val physicalCameraIdThird = CameraId("6")
        val outputStreamConfigs =
            listOf(
                OutputStream.Config.create(
                    Size(1280, 720),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdFirst,
                ),
                OutputStream.Config.create(
                    Size(1920, 1080),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdSecond,
                ),
                OutputStream.Config.create(
                    Size(1600, 900),
                    StreamFormat.RAW_SENSOR,
                    physicalCameraIdThird,
                ),
            )
        val streamConfig = CameraStream.Config.create(outputStreamConfigs)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        var lastStreamId: StreamId? = null
        var lastOutputId: OutputId? = null
        var lastImage: ImageWrapper? = null
        fakeImageReader.onImageListener =
            ImageReaderWrapper.OnImageListener { streamId, outputId, image ->
                lastStreamId = streamId
                lastOutputId = outputId
                lastImage = image
            }

        simulator.setSurface(cameraStream.id, fakeImageReader.surface)
        simulator.simulateCameraStarted()

        val request = Request(listOf(cameraStream.id))
        simulator.acquireSession().use { it.submit(request) }

        val frame = simulator.simulateNextFrame()
        frame.simulateImages()
        frame.simulateComplete(emptyMap())
        advanceUntilIdle()

        assertThat(lastStreamId).isEqualTo(cameraStream.id)
        assertThat(lastOutputId).isEqualTo(cameraStream.outputs.first().id)
        assertThat(lastImage).isNotNull()

        fakeImageReader.close()
        simulator.close()
    }

    @Test
    fun simulatorCanSimulateAndCompleteNextFrame() = testScope.runTest {
        val streamConfig = CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        var lastStreamId: StreamId? = null
        var lastOutputId: OutputId? = null
        var lastImage: ImageWrapper? = null
        fakeImageReader.onImageListener =
            ImageReaderWrapper.OnImageListener { streamId, outputId, image ->
                lastStreamId = streamId
                lastOutputId = outputId
                lastImage = image
            }

        val listener = FakeRequestListener()
        simulator.setSurface(cameraStream.id, fakeImageReader.surface)
        simulator.simulateCameraStarted()

        val request =
            Request(
                streams = listOf(cameraStream.id),
                parameters = mapOf(CaptureRequest.LENS_APERTURE to 1.8f),
                listeners = listOf(listener),
            )
        simulator.acquireSession().use { it.submit(request) }

        val completedFrame = simulator.simulateAndCompleteNextFrame()
        advanceUntilIdle()

        assertThat(lastStreamId).isEqualTo(cameraStream.id)
        assertThat(lastOutputId).isEqualTo(cameraStream.outputs.single().id)
        assertThat(lastImage).isNotNull()

        val totalCaptureResultEvent = listener.onTotalCaptureResultFlow.first()
        assertThat(totalCaptureResultEvent.frameNumber).isEqualTo(completedFrame.frameNumber)
        assertThat(totalCaptureResultEvent.frameInfo.metadata[CaptureResult.LENS_APERTURE])
            .isEqualTo(1.8f)

        val completeEvent = listener.onCompleteFlow.first()
        assertThat(completeEvent.frameNumber).isEqualTo(completedFrame.frameNumber)
        assertThat(completeEvent.frameInfo.metadata[CaptureResult.LENS_APERTURE]).isEqualTo(1.8f)

        fakeImageReader.close()
        simulator.close()
    }

    @Test
    fun simulatorShouldThrowWhenDifferentExternalSurfaceIsSet() = testScope.runTest {
        val fakeSurface = fakeSurfaces.createFakeSurface(Size(1280, 720))

        val streamConfig = CameraStream.Config.create(Size(1280, 720), StreamFormat.YUV_420_888)
        val graphConfig = CameraGraph.Config(metadata.camera, listOf(streamConfig))
        val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
        val cameraStream = checkNotNull(simulator.streams[streamConfig])
        val fakeImageReader = simulator.fakeImageReaders.create(cameraStream, 5)

        // Since we already created a FakeImageReader with the stream, setting a different
        // Surface creates an ambiguous situation and is thus not allowed.
        assertThrows<IllegalStateException> {
            simulator.setSurface(cameraStream.id, fakeSurface)
        }

        fakeImageReader.close()
        simulator.close()
    }

    @Test
    fun simulateTotalAndComplete_propagatesParametersTimestampAndCallerOverrides() =
        testScope.runTest {
            val listener = FakeRequestListener()
            simulator.parameters[CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION] = 3
            val request =
                Request(
                    streams = listOf(stream.id),
                    parameters =
                        mapOf(
                            CaptureRequest.JPEG_QUALITY to 92.toByte(),
                            CaptureRequest.LENS_FOCAL_LENGTH to 4.5f,
                        ),
                    listeners = listOf(listener),
                )
            simulator.acquireSession().use { it.submit(request = request) }
            simulator.start()
            simulator.initializeSurfaces()
            simulator.simulateCameraStarted()

            val frame = simulator.simulateNextFrame()
            frame.simulateTotalCaptureResult()
            frame.simulateComplete(mapOf(CaptureResult.LENS_FOCAL_LENGTH to 5.0f))

            val totalMetadata = listener.onTotalCaptureResultFlow.first().frameInfo.metadata
            assertThat(totalMetadata[CaptureResult.SENSOR_TIMESTAMP])
                .isEqualTo(frame.timestampNanos)
            assertThat(totalMetadata[CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION]).isEqualTo(3)
            assertThat(totalMetadata[CaptureResult.JPEG_QUALITY]).isEqualTo(92.toByte())
            assertThat(totalMetadata[CaptureResult.LENS_FOCAL_LENGTH]).isEqualTo(4.5f)
            assertThat(totalMetadata.captureRequest[CaptureRequest.JPEG_QUALITY])
                .isEqualTo(92.toByte())
            val completeMetadata = listener.onCompleteFlow.first().frameInfo.metadata
            assertThat(completeMetadata[CaptureResult.SENSOR_TIMESTAMP])
                .isEqualTo(frame.timestampNanos)
            assertThat(completeMetadata[CaptureResult.LENS_FOCAL_LENGTH]).isEqualTo(5.0f)
        }

    @Test
    fun fakeCaptureSequenceCreate_3ARequiredParametersDoNotOverwriteRequestOrGraph3AParameters() {
        val request =
            Request(
                streams = listOf(stream.id),
                parameters =
                    mapOf(
                        CaptureRequest.CONTROL_AF_MODE to CaptureRequest.CONTROL_AF_MODE_MACRO,
                        CaptureRequest.JPEG_ORIENTATION to 90,
                    ),
            )

        val sequence =
            checkNotNull(
                FakeCaptureSequence.create(
                    cameraId = metadata.camera,
                    repeating = false,
                    requests = listOf(request),
                    surfaceMap = mapOf(stream.id to fakeSurfaces.createFakeSurface()),
                    graphParameters =
                        mapOf(CaptureRequest.CONTROL_AE_MODE to CaptureRequest.CONTROL_AE_MODE_OFF),
                    requiredParameters =
                        mapOf(
                            CaptureRequest.CONTROL_AF_MODE to
                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                            CaptureRequest.CONTROL_AE_MODE to CaptureRequest.CONTROL_AE_MODE_ON,
                            CaptureRequest.CONTROL_AWB_MODE to
                                CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
                            CaptureRequest.JPEG_ORIENTATION to 270,
                        ),
                )
            )

        val builtMetadata = sequence.captureMetadataList.single()
        assertThat(builtMetadata[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_MACRO)
        assertThat(builtMetadata[CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_OFF)
        assertThat(builtMetadata[CaptureRequest.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)
        assertThat(builtMetadata[CaptureRequest.JPEG_ORIENTATION]).isEqualTo(270)
    }

    @Test
    fun simulateTotalCaptureResult_populatesRequestTemplateDefaultsAndAppliesOverrides() =
        testScope.runTest {
            val listener = FakeRequestListener()
            simulator.parameters[CaptureRequest.JPEG_QUALITY] = 88.toByte()
            val request =
                Request(
                    streams = listOf(stream.id),
                    template = RequestTemplate(CameraDevice.TEMPLATE_RECORD),
                    parameters = mapOf(CaptureRequest.JPEG_ORIENTATION to 90),
                    listeners = listOf(listener),
                )
            simulator.acquireSession().use {
                it.update3A(aeMode = AeMode.OFF)
                it.submit(request = request)
            }
            simulator.start()
            simulator.initializeSurfaces()
            simulator.simulateCameraStarted()

            val frame = simulator.simulateNextFrame()
            frame.simulatePartialCaptureResult(mapOf(CaptureResult.SENSOR_EXPOSURE_TIME to 25L))
            frame.simulateTotalCaptureResult()

            val totalMetadata = listener.onTotalCaptureResultFlow.first().frameInfo.metadata
            assertThat(totalMetadata[CaptureResult.CONTROL_AF_MODE])
                .isEqualTo(CaptureResult.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            assertThat(totalMetadata[CaptureResult.CONTROL_CAPTURE_INTENT])
                .isEqualTo(CaptureResult.CONTROL_CAPTURE_INTENT_VIDEO_RECORD)
            assertThat(totalMetadata[CaptureResult.JPEG_QUALITY]).isEqualTo(88.toByte())
            assertThat(totalMetadata[CaptureResult.JPEG_ORIENTATION]).isEqualTo(90)
            assertThat(totalMetadata[CaptureResult.CONTROL_AE_MODE])
                .isEqualTo(CaptureResult.CONTROL_AE_MODE_OFF)
            assertThat(totalMetadata[CaptureResult.SENSOR_EXPOSURE_TIME]).isEqualTo(25L)
        }
}
