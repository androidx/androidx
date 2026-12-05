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

package androidx.camera.camera2.pipe.compat

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL
import android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.os.Looper
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.InputRequest
import androidx.camera.camera2.pipe.MemoryEstimator
import androidx.camera.camera2.pipe.OutputStream
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.RequestTemplate
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StrictMode
import androidx.camera.camera2.pipe.graph.GraphRequestProcessor
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.media.ImageListener
import androidx.camera.camera2.pipe.media.ImageReaderImageSource
import androidx.camera.camera2.pipe.media.OutputImage
import androidx.camera.camera2.pipe.testing.FakeCameraDeviceWrapper
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceListener
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeImageReader
import androidx.camera.camera2.pipe.testing.FakeImageWriter
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.testing.RobolectricCameras
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@DoNotInstrument
@Config(maxSdk = 29)
internal class Camera2CaptureSequenceProcessorTest {

    private val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
    private val cameraId = RobolectricCameras.create {
        set(INFO_SUPPORTED_HARDWARE_LEVEL, INFO_SUPPORTED_HARDWARE_LEVEL_FULL)
    }
    private val testCamera = RobolectricCameras.open(cameraId)

    private val stream1Config = CameraStream.Config.create(Size(640, 480), StreamFormat.YUV_420_888)

    private val stream2Config =
        CameraStream.Config.create(Size(1024, 768), StreamFormat.RAW_PRIVATE)

    private val stream3Config =
        CameraStream.Config.create(
            Size(1024, 768),
            StreamFormat.PRIVATE,
            streamUseCase = OutputStream.StreamUseCase.PREVIEW,
        )

    private val stream4Config =
        CameraStream.Config.create(
            Size(1024, 768),
            StreamFormat.PRIVATE,
            streamUseCase = OutputStream.StreamUseCase.VIDEO_RECORD,
        )

    private val graphConfig =
        CameraGraph.Config(
            camera = testCamera.cameraId,
            streams = listOf(stream1Config, stream2Config),
        )

    private val highSpeedGraphConfig =
        CameraGraph.Config(
            camera = testCamera.cameraId,
            streams = listOf(stream3Config, stream4Config),
            sessionMode = CameraGraph.OperatingMode.HIGH_SPEED,
        )

    private val streamGraph =
        StreamGraphImpl(testCamera.metadata, graphConfig, mock(), mock(), MemoryEstimator.create())

    private val highSpeedStreamGraph =
        StreamGraphImpl(
            testCamera.metadata,
            highSpeedGraphConfig,
            mock(),
            mock(),
            MemoryEstimator.create(),
        )

    private val fakeSurfaces = FakeSurfaces()
    private val surface1 = fakeSurfaces.createFakeSurface(stream1Config.outputs.first().size)
    private val surface2 = fakeSurfaces.createFakeSurface(stream2Config.outputs.first().size)
    private val surface3 = fakeSurfaces.createFakeSurface(stream3Config.outputs.first().size)
    private val surface4 = fakeSurfaces.createFakeSurface(stream4Config.outputs.first().size)

    private val stream1 = streamGraph[stream1Config]!!
    private val stream2 = streamGraph[stream2Config]!!
    private val stream3 = highSpeedStreamGraph[stream3Config]!!
    private val stream4 = highSpeedStreamGraph[stream4Config]!!

    private val fakeCameraDevice = FakeCameraDeviceWrapper(testCamera)
    private val fakeCaptureSessionWrapper = fakeCameraDevice.createFakeCaptureSession(null)

    @After
    fun teardown() {
        mainLooper.idle()
        RobolectricCameras.clear()
        fakeSurfaces.close()
    }

    @Test
    fun robolectricCanBuildCaptureRequest() {
        val requestBuilder = fakeCameraDevice.fakeCamera.cameraDevice.createCaptureRequest(1)
        // Parameters
        requestBuilder.set(
            CaptureRequest.CONTROL_AE_MODE,
            CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH,
        )
        requestBuilder.set(
            CaptureRequest.CONTROL_AF_MODE,
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
        )
        requestBuilder.set(
            CaptureRequest.CONTROL_AF_MODE,
            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO,
        )

        // Surfaces
        requestBuilder.addTarget(surface1)
        requestBuilder.addTarget(surface2)

        val request = requestBuilder.build()
        assertThat(request).isNotNull()

        assertThat(request[CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
        assertThat(request[CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
    }

    @Test
    fun requestIsCreatedAndSubmitted() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1, stream2.id to surface2),
                outputToSurfaceMap =
                    mapOf(
                        stream1.outputs.single().id to surface1,
                        stream2.outputs.single().id to surface2,
                    ),
                streamGraph,
                StrictMode(true),
            )

        val sequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(stream1.id, stream2.id))),
                defaultParameters =
                    mapOf<Any, Any?>(
                        CaptureRequest.CONTROL_AE_MODE to
                            CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                        CaptureRequest.CONTROL_AF_MODE to
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    ),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters =
                    mapOf<Any, Any?>(
                        CaptureRequest.CONTROL_AF_MODE to
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    ),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = listOf(),
            )

        val result = captureSequenceProcessor.submit(sequence!!)

        assertThat(result).isNotNull()
        assertThat(result).isGreaterThan(0)
        assertThat(fakeCaptureSessionWrapper.lastCapture).hasSize(1)
        assertThat(fakeCaptureSessionWrapper.lastRepeating).isNull()

        assertThat(fakeCaptureSessionWrapper.lastCapture!![0][CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
        assertThat(fakeCaptureSessionWrapper.lastCapture!![0][CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)

        // TODO: Add support for checking parameters when robolectric supports it.
    }

    @Test
    fun requestIsNotSubmittedWithPartialSurfaces() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
            )
        val captureSequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(stream1.id, stream2.id))),
                defaultParameters = mapOf<Any, Any?>(),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters = mapOf<Any, Any?>(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        assertThat(captureSequence).isNull()
    }

    @Test
    fun requestIsNotSubmittedWithEmptySurfaceList() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
            )

        // Key part is that only stream1 has a surface, but stream2 is requested.
        val captureSequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(stream2.id))),
                defaultParameters = mapOf<Any, Any?>(),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters = mapOf<Any, Any?>(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(captureSequence).isNull()
    }

    @Test
    fun requestMetaDataUnwrapsAsCameraCaptureSession() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
            )
        val captureSequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(stream1.id))),
                defaultParameters = mapOf<Any, Any?>(),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters = mapOf<Any, Any?>(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(captureSequence).isNotNull()
        assertThat(captureSequence!!.captureMetadataList).isNotEmpty()
        captureSequence.captureMetadataList[0].unwrapAs(CameraCaptureSession::class.java)

        assertThat(fakeCaptureSessionWrapper.unwrappedClasses.size).isEqualTo(1)
        assertThat(fakeCaptureSessionWrapper.unwrappedClasses[0])
            .isEqualTo(CameraCaptureSession::class.java)
    }

    @Test
    fun highSpeedRequestIsCreatedAndSubmitted() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream3.id to surface3, stream4.id to surface4),
                mapOf(
                    stream3.outputs.single().id to surface3,
                    stream4.outputs.single().id to surface4,
                ),
                highSpeedStreamGraph,
                StrictMode(true),
            )

        val sequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(stream3.id, stream4.id))),
                defaultParameters =
                    mapOf<Any, Any?>(
                        CaptureRequest.CONTROL_AE_MODE to
                            CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                        CaptureRequest.CONTROL_AF_MODE to
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    ),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters =
                    mapOf<Any, Any?>(
                        CaptureRequest.CONTROL_AF_MODE to
                            CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    ),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = listOf(),
            )

        val result = captureSequenceProcessor.submit(sequence!!)

        assertThat(result).isNotNull()
        assertThat(result).isGreaterThan(0)
        assertThat(fakeCaptureSessionWrapper.lastCapture).hasSize(1)
        assertThat(fakeCaptureSessionWrapper.lastRepeating).isNull()

        assertThat(fakeCaptureSessionWrapper.lastCapture!![0][CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH)
        assertThat(fakeCaptureSessionWrapper.lastCapture!![0][CaptureRequest.CONTROL_AF_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)

        // TODO: Add support for checking parameters when robolectric supports it.
    }

    @Test
    fun reprocessingRequest_succeeds_queuesImageAndClosesTrackedOutputImageOnce() = runTest {
        val fakeImageWriter = FakeImageWriter()
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val memoryEstimator = MemoryEstimator.create(100_000_000L)
        val fakeImageReader =
            FakeImageReader.create(
                format = StreamFormat.YUV_420_888,
                streamId = stream1.id,
                outputId = stream1.outputs.single().id,
                size = Size(640, 480),
                capacity = 6,
                usageFlags = null,
            )
        val imageSource =
            ImageReaderImageSource(
                imageReader = fakeImageReader,
                maxImages = 4,
                usageFlags = null,
                memoryEstimator = memoryEstimator,
            )
        try {
            var trackedImage: OutputImage? = null
            imageSource.imageListener = ImageListener { _, _, _, image ->
                trackedImage = image as OutputImage?
            }
            val underlyingImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
            fakeImageReader.simulateImage(underlyingImage, stream1.outputs.single().id)
            val inputImage = checkNotNull(trackedImage)

            val frameInfo =
                AndroidFrameInfo(
                    totalCaptureResult = mock<TotalCaptureResult>(),
                    camera = testCamera.cameraId,
                    requestMetadata = FakeRequestMetadata(),
                )
            val request =
                Request(
                    streams = listOf(stream1.id),
                    inputRequest = InputRequest(inputImage, frameInfo),
                )

            val submitted =
                graphRequestProcessor.submit(
                    isRepeating = false,
                    requests = listOf(request),
                    defaultParameters = emptyMap<Any, Any?>(),
                    graphParameters = emptyMap<Any, Any?>(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    listeners = emptyList(),
                )

            assertThat(submitted).isTrue()
            assertThat(fakeImageWriter.queuedImages).containsExactly(inputImage)
            assertThat(underlyingImage.numberOfTimesClosed).isEqualTo(1)
            assertThat(imageSource.openImages.value).isEqualTo(0)
            assertThat(imageSource.evictableImageCountFlow.value).isEqualTo(0)
            assertThat(memoryEstimator.memoryUsage.value).isEqualTo(0L)
            assertThat(memoryEstimator.evictableMemory.value).isEqualTo(0L)
        } finally {
            imageSource.close()
            fakeImageReader.close()
        }
    }

    @Test
    fun reprocessingRequest_whenQueueInputImageReturnsFalse_abortsAndClosesImageOnce() = runTest {
        val fakeImageWriter = FakeImageWriter(rejectQueueInputImage = true)
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val frameInfo =
            AndroidFrameInfo(
                totalCaptureResult = mock<TotalCaptureResult>(),
                camera = testCamera.cameraId,
                requestMetadata = FakeRequestMetadata(),
            )
        val requestListener = FakeRequestListener()
        val request =
            Request(
                streams = listOf(stream1.id),
                listeners = listOf(requestListener),
                inputRequest = InputRequest(fakeImage, frameInfo),
            )

        val handled =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = emptyList(),
            )

        assertThat(handled).isTrue()
        assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(1)
        assertThat(fakeImageWriter.queuedImages).isEmpty()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        assertThat(requestListener.onAbortedFlow.first().request).isSameInstanceAs(request)
    }

    @Test
    fun reprocessingRequest_whenBuildFailsBeforeQueue_abortsAndClosesImageOnce() = runTest {
        val fakeImageWriter = FakeImageWriter()
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val frameInfo =
            AndroidFrameInfo(
                totalCaptureResult = mock<TotalCaptureResult>(),
                camera = testCamera.cameraId,
                requestMetadata = FakeRequestMetadata(),
            )
        val requestListener = FakeRequestListener()
        // Request stream2 which has no surface mapped, causing build() to return null before queue.
        val request =
            Request(
                streams = listOf(stream2.id),
                listeners = listOf(requestListener),
                inputRequest = InputRequest(fakeImage, frameInfo),
            )

        val handled =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = emptyList(),
            )

        assertThat(handled).isTrue()
        assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(0)
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        assertThat(requestListener.onAbortedFlow.first().request).isSameInstanceAs(request)
    }

    @Test
    fun reprocessingRequest_whenNoImageWriterAvailable_abortsAndClosesImageOnce() = runTest {
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
            )
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val frameInfo =
            AndroidFrameInfo(
                totalCaptureResult = mock<TotalCaptureResult>(),
                camera = testCamera.cameraId,
                requestMetadata = FakeRequestMetadata(),
            )
        val requestListener = FakeRequestListener()
        val request =
            Request(
                streams = listOf(stream1.id),
                listeners = listOf(requestListener),
                inputRequest = InputRequest(fakeImage, frameInfo),
            )

        val handled =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = emptyList(),
            )

        assertThat(handled).isTrue()
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        assertThat(requestListener.onAbortedFlow.first().request).isSameInstanceAs(request)
    }

    @Test
    fun reprocessingRequest_whenDisconnectedBeforeQueue_abortsAndClosesImageOnce() = runTest {
        val fakeImageWriter = FakeImageWriter()
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        captureSequenceProcessor.disconnect()
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
        val frameInfo =
            AndroidFrameInfo(
                totalCaptureResult = mock<TotalCaptureResult>(),
                camera = testCamera.cameraId,
                requestMetadata = FakeRequestMetadata(),
            )
        val requestListener = FakeRequestListener()
        val request =
            Request(
                streams = listOf(stream1.id),
                listeners = listOf(requestListener),
                inputRequest = InputRequest(fakeImage, frameInfo),
            )

        val handled =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = emptyList(),
            )

        assertThat(handled).isTrue()
        assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(0)
        assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        assertThat(requestListener.onAbortedFlow.first().request).isSameInstanceAs(request)
    }

    @Test
    fun reprocessingBurst_whenSecondRequestFailsQueue_closesBothImagesExactlyOnce() = runTest {
        // Capacity 1 lets the first request queue while rejecting the second request.
        val fakeImageWriter = FakeImageWriter(maxImages = 1)
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
        val frameInfo =
            AndroidFrameInfo(
                totalCaptureResult = mock<TotalCaptureResult>(),
                camera = testCamera.cameraId,
                requestMetadata = FakeRequestMetadata(),
            )
        val image1 = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1000L)
        val image2 = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 2000L)
        val listener1 = FakeRequestListener()
        val listener2 = FakeRequestListener()
        val request1 =
            Request(
                streams = listOf(stream1.id),
                listeners = listOf(listener1),
                inputRequest = InputRequest(image1, frameInfo),
            )
        val request2 =
            Request(
                streams = listOf(stream1.id),
                listeners = listOf(listener2),
                inputRequest = InputRequest(image2, frameInfo),
            )

        val handled =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request1, request2),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = emptyList(),
            )

        assertThat(handled).isTrue()
        assertThat(fakeImageWriter.queuedImages).containsExactly(image1)
        assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(2)
        assertThat(image1.numberOfTimesClosed).isEqualTo(1)
        assertThat(image2.numberOfTimesClosed).isEqualTo(1)
        assertThat(listener1.onAbortedFlow.first().request).isSameInstanceAs(request1)
        assertThat(listener2.onAbortedFlow.first().request).isSameInstanceAs(request2)
    }

    @Test
    fun reprocessingRequest_resubmittingAlreadyRemovedInputRequest_doesNotRequeueOrDoubleClose() =
        runTest {
            val fakeImageWriter = FakeImageWriter()
            val captureSequenceProcessor =
                Camera2CaptureSequenceProcessor(
                    fakeCaptureSessionWrapper,
                    FakeThreads.fromTestScope(this),
                    RequestTemplate(1),
                    mapOf(stream1.id to surface1),
                    mapOf(stream1.outputs.single().id to surface1),
                    streamGraph,
                    StrictMode(true),
                    imageWriter = fakeImageWriter,
                )
            val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)
            val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, 1234L)
            val frameInfo =
                AndroidFrameInfo(
                    totalCaptureResult = mock<TotalCaptureResult>(),
                    camera = testCamera.cameraId,
                    requestMetadata = FakeRequestMetadata(),
                )
            val request =
                Request(
                    streams = listOf(stream1.id),
                    inputRequest = InputRequest(fakeImage, frameInfo),
                )

            assertThat(
                    graphRequestProcessor.submit(
                        isRepeating = false,
                        requests = listOf(request),
                        defaultParameters = emptyMap<Any, Any?>(),
                        graphParameters = emptyMap<Any, Any?>(),
                        requiredParameters = emptyMap<Any, Any?>(),
                        listeners = emptyList(),
                    )
                )
                .isTrue()
            assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(1)
            assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)

            // Submitting the same InputRequest again must not re-queue or double-close the image.
            assertThat(
                    graphRequestProcessor.submit(
                        isRepeating = false,
                        requests = listOf(request),
                        defaultParameters = emptyMap<Any, Any?>(),
                        graphParameters = emptyMap<Any, Any?>(),
                        requiredParameters = emptyMap<Any, Any?>(),
                        listeners = emptyList(),
                    )
                )
                .isTrue()
            assertThat(fakeImageWriter.queueAttemptCount).isEqualTo(1)
            assertThat(fakeImage.numberOfTimesClosed).isEqualTo(1)
        }

    @Test
    fun buildReprocessingRequestAfterDisconnect_returnsNullWithoutQueuingInputImage() = runTest {
        val fakeImageWriter = FakeImageWriter()
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 1_000L)
        val inputFrameInfo =
            AndroidFrameInfo(mock<TotalCaptureResult>(), testCamera.cameraId, FakeRequestMetadata())
        val reprocessingRequest =
            Request(
                streams = listOf(stream1.id),
                inputRequest = InputRequest(inputImage, inputFrameInfo),
            )

        captureSequenceProcessor.disconnect()

        assertThat(fakeImageWriter.isClosed).isTrue()
        val captureSequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(reprocessingRequest),
                defaultParameters = mapOf<Any, Any?>(),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters = mapOf<Any, Any?>(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(captureSequence).isNull()
        assertThat(fakeImageWriter.queuedImages).isEmpty()
    }

    @Test
    fun buildReprocessingRequest_whenQueueInputImageFails_returnsNull() = runTest {
        val fakeImageWriter = FakeImageWriter(rejectQueueInputImage = true)
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 2_000L)
        val inputFrameInfo =
            AndroidFrameInfo(mock<TotalCaptureResult>(), testCamera.cameraId, FakeRequestMetadata())
        val reprocessingRequest =
            Request(
                streams = listOf(stream1.id),
                inputRequest = InputRequest(inputImage, inputFrameInfo),
            )

        val captureSequence =
            captureSequenceProcessor.build(
                isRepeating = false,
                requests = listOf(reprocessingRequest),
                defaultParameters = mapOf<Any, Any?>(),
                graphParameters = mapOf<Any, Any?>(),
                requiredParameters = mapOf<Any, Any?>(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(captureSequence).isNull()
        assertThat(fakeImageWriter.queuedImages).isEmpty()
    }

    @Test
    fun buildReprocessingRequest_synchronizesQueueInputImageWithDisconnect() = runTest {
        val queueEnteredLatch = CountDownLatch(1)
        val releaseQueueLatch = CountDownLatch(1)
        val disconnectStartedLatch = CountDownLatch(1)
        val disconnectCompletedLatch = CountDownLatch(1)
        var writerClosedDuringQueue: Boolean? = null

        val fakeImageWriter =
            FakeImageWriter().apply {
                onQueueInputImage = {
                    queueEnteredLatch.countDown()
                    assertThat(releaseQueueLatch.await(5, TimeUnit.SECONDS)).isTrue()
                    writerClosedDuringQueue = isClosed
                }
            }
        val captureSequenceProcessor =
            Camera2CaptureSequenceProcessor(
                fakeCaptureSessionWrapper,
                FakeThreads.fromTestScope(this),
                RequestTemplate(1),
                mapOf(stream1.id to surface1),
                mapOf(stream1.outputs.single().id to surface1),
                streamGraph,
                StrictMode(true),
                imageWriter = fakeImageWriter,
            )
        val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 3_000L)
        val inputFrameInfo =
            AndroidFrameInfo(mock<TotalCaptureResult>(), testCamera.cameraId, FakeRequestMetadata())
        val reprocessingRequest =
            Request(
                streams = listOf(stream1.id),
                inputRequest = InputRequest(inputImage, inputFrameInfo),
            )

        val executor = Executors.newFixedThreadPool(2)
        try {
            val disconnectFuture = executor.submit {
                assertThat(queueEnteredLatch.await(5, TimeUnit.SECONDS)).isTrue()
                disconnectStartedLatch.countDown()
                captureSequenceProcessor.disconnect()
                disconnectCompletedLatch.countDown()
            }
            val buildFuture =
                executor.submit<Camera2CaptureSequence?> {
                    captureSequenceProcessor.build(
                        isRepeating = false,
                        requests = listOf(reprocessingRequest),
                        defaultParameters = mapOf<Any, Any?>(),
                        graphParameters = mapOf<Any, Any?>(),
                        requiredParameters = mapOf<Any, Any?>(),
                        sequenceListener = FakeCaptureSequenceListener(),
                        listeners = emptyList(),
                    )
                }

            assertThat(disconnectStartedLatch.await(5, TimeUnit.SECONDS)).isTrue()
            // disconnect() must remain blocked on lock until queueInputImage() finishes.
            assertThat(disconnectCompletedLatch.await(50, TimeUnit.MILLISECONDS)).isFalse()
            assertThat(fakeImageWriter.isClosed).isFalse()

            releaseQueueLatch.countDown()

            val captureSequence = buildFuture.get(5, TimeUnit.SECONDS)
            disconnectFuture.get(5, TimeUnit.SECONDS)

            assertThat(captureSequence).isNotNull()
            assertThat(writerClosedDuringQueue).isFalse()
            assertThat(fakeImageWriter.queuedImages).containsExactly(inputImage)
            assertThat(fakeImageWriter.isClosed).isTrue()
        } finally {
            releaseQueueLatch.countDown()
            executor.shutdownNow()
        }
    }
}
