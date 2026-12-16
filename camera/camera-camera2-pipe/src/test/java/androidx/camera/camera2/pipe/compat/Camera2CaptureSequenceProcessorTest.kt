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
import android.os.Build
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
import androidx.camera.camera2.pipe.testing.FakeCaptureSessionWrapper
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeImageReader
import androidx.camera.camera2.pipe.testing.FakeImageWriter
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.FakeThreads
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.camera2.pipe.testing.RobolectricCameras
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import androidx.testutils.assertThrows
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
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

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

    private val physicalCameraId5 = CameraId("5")
    private val physicalCameraId6 = CameraId("6")
    private val physicalStream5Config =
        CameraStream.Config.create(
            Size(1024, 768),
            StreamFormat.RAW_PRIVATE,
            camera = physicalCameraId5,
        )
    private val physicalStream6Config =
        CameraStream.Config.create(
            Size(1024, 768),
            StreamFormat.RAW_PRIVATE,
            camera = physicalCameraId6,
        )
    private val multiCameraGraphConfig =
        CameraGraph.Config(
            camera = testCamera.cameraId,
            streams = listOf(stream1Config, physicalStream5Config, physicalStream6Config),
        )
    private val multiCameraStreamGraph =
        StreamGraphImpl(
            testCamera.metadata,
            multiCameraGraphConfig,
            mock(),
            mock(),
            MemoryEstimator.create(),
        )
    private val logicalStream = multiCameraStreamGraph[stream1Config]!!
    private val physicalStream5 = multiCameraStreamGraph[physicalStream5Config]!!
    private val physicalStream6 = multiCameraStreamGraph[physicalStream6Config]!!
    private val physicalSurface5 =
        fakeSurfaces.createFakeSurface(physicalStream5Config.outputs.first().size)
    private val physicalSurface6 =
        fakeSurfaces.createFakeSurface(physicalStream6Config.outputs.first().size)
    private val testMetadataKey = Metadata.Key.create("test.physical.key", String::class.java)
    private val testMetadataKey2 =
        Metadata.Key.create("test.physical.key2", Int::class.javaObjectType)

    @After
    fun teardown() {
        TestShadowCaptureRequestBuilder.reset()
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
            assertThat(imageSource.nonEvictableImages.value).isEqualTo(0)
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

    @Test
    fun buildWithoutPhysicalParameters_usesSingleArgCreateCaptureRequest() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).isEmpty()
        assertThat(sequence!!.captureMetadataList[0].physicalParameters).isEmpty()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_mergesFourLayersWithPrecedenceAnd3AGuard() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.EDGE_MODE to
                                                CaptureRequest.EDGE_MODE_HIGH_QUALITY,
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                                            testMetadataKey to "request-value",
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.COLOR_CORRECTION_MODE to
                                    CaptureRequest.COLOR_CORRECTION_MODE_FAST,
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_OFF,
                                CaptureRequest.CONTROL_AE_MODE to CaptureRequest.CONTROL_AE_MODE_ON,
                                testMetadataKey to "default-value",
                                testMetadataKey2 to 1,
                            )
                    ),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.COLOR_CORRECTION_MODE to
                                    CaptureRequest.COLOR_CORRECTION_MODE_HIGH_QUALITY,
                                CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST,
                                testMetadataKey2 to 2,
                            )
                    ),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                                // Should NOT overwrite CONTROL_AE_MODE set in defaultPhysical.
                                CaptureRequest.CONTROL_AE_MODE to
                                    CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH,
                                // Should apply CONTROL_AWB_MODE since not set in lower layers.
                                CaptureRequest.CONTROL_AWB_MODE to
                                    CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
                                testMetadataKey2 to 3,
                            )
                    ),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).containsExactly(physicalCameraId5)

        val requestMetadata = sequence!!.captureMetadataList[0]
        // graph overrides default
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.COLOR_CORRECTION_MODE])
            .isEqualTo(CaptureRequest.COLOR_CORRECTION_MODE_HIGH_QUALITY)
        // request overrides default and graph
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.EDGE_MODE])
            .isEqualTo(CaptureRequest.EDGE_MODE_HIGH_QUALITY)
        // required overrides request for non-3A keys
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE])
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        // REQUEST_3A_KEYS guard protects lower-layer 3A key
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.CONTROL_AE_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AE_MODE_ON)
        // required applies 3A key when not set in lower layers
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.CONTROL_AWB_MODE])
            .isEqualTo(CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT)
        // Metadata.Key entries follow same precedence
        assertThat(requestMetadata[physicalCameraId5, testMetadataKey]).isEqualTo("request-value")
        assertThat(requestMetadata[physicalCameraId5, testMetadataKey2]).isEqualTo(3)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_logicalAndPhysicalCoexistOnSameKey() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            parameters =
                                mapOf(
                                    CaptureRequest.NOISE_REDUCTION_MODE to
                                        CaptureRequest.NOISE_REDUCTION_MODE_FAST
                                ),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).containsExactly(physicalCameraId5)
        val requestMetadata = sequence!!.captureMetadataList[0]
        assertThat(requestMetadata[CaptureRequest.NOISE_REDUCTION_MODE])
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE])
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_skipsUntargetedGraphPhysicalCameras() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(streams = listOf(logicalStream.id, physicalStream5.id)),
                        Request(streams = listOf(logicalStream.id)),
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                            ),
                        physicalCameraId6 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                            ),
                    ),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters =
                    mapOf(physicalCameraId6 to mapOf(testMetadataKey to "cam6-graph")),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCameraId6 to
                            mapOf(CaptureRequest.EDGE_MODE to CaptureRequest.EDGE_MODE_FAST)
                    ),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        // First request targets logicalStream + physicalStream5 only.
        val firstMetadata = sequence!!.captureMetadataList[0]
        assertThat(firstMetadata.physicalParameters.keys).containsExactly(physicalCameraId5)
        assertThat(firstMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE])
            .isEqualTo(CaptureRequest.NOISE_REDUCTION_MODE_FAST)
        assertThat(firstMetadata[physicalCameraId6, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()

        // Second request targets logicalStream only -> no physical cameras applied.
        val secondMetadata = sequence.captureMetadataList[1]
        assertThat(secondMetadata.physicalParameters).isEmpty()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).isEmpty()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_rejectsUntargetedExplicitRequestPhysicalCamera() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId6 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_FAST
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_rejectsLogicalCameraId() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))
        val invalidMap =
            mapOf(
                testCamera.cameraId to
                    mapOf<Any, Any?>(
                        CaptureRequest.NOISE_REDUCTION_MODE to
                            CaptureRequest.NOISE_REDUCTION_MODE_FAST
                    )
            )

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = invalidMap,
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = invalidMap,
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = invalidMap,
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters = invalidMap,
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_rejectsUnconfiguredPhysicalCameraId() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))
        val unconfiguredCamera = CameraId("99")
        val invalidMap =
            mapOf(
                unconfiguredCamera to
                    mapOf<Any, Any?>(
                        CaptureRequest.NOISE_REDUCTION_MODE to
                            CaptureRequest.NOISE_REDUCTION_MODE_FAST
                    )
            )

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = invalidMap,
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters = invalidMap,
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_rejectsUnsupportedInnerKeyType() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))
        val invalidKeyMap = mapOf(physicalCameraId5 to mapOf<Any, Any?>("invalid_key" to 123))

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = invalidKeyMap,
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }

        assertThrows<IllegalArgumentException> {
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters = invalidKeyMap,
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )
        }
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_metadataOnlyDoesNotUseMultiCameraBuilder() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(physicalCameraId5 to mapOf(testMetadataKey to "meta-only")),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).isEmpty()
        val requestMetadata = sequence!!.captureMetadataList[0]
        assertThat(requestMetadata[physicalCameraId5, testMetadataKey]).isEqualTo("meta-only")
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_explicitNullClearsLowerPrecedenceAndProtects3A() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to null,
                                            CaptureRequest.CONTROL_AE_MODE to null,
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.NOISE_REDUCTION_MODE to
                                    CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                                CaptureRequest.CONTROL_AE_MODE to CaptureRequest.CONTROL_AE_MODE_ON,
                            )
                    ),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters =
                    mapOf(
                        physicalCameraId5 to
                            mapOf(
                                CaptureRequest.CONTROL_AE_MODE to
                                    CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                            )
                    ),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).containsExactly(physicalCameraId5)
        val requestMetadata = sequence!!.captureMetadataList[0]
        assertThat(requestMetadata.physicalParameters[physicalCameraId5])
            .containsKey(CaptureRequest.NOISE_REDUCTION_MODE)
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()
        assertThat(requestMetadata.physicalParameters[physicalCameraId5])
            .containsKey(CaptureRequest.CONTROL_AE_MODE)
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.CONTROL_AE_MODE]).isNull()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_reprocessingRequest_ignoresCaptureKeysAndKeepsMetadata() =
        runTest {
            val fakeImageWriter = FakeImageWriter()
            val processor =
                createMultiCameraProcessor(
                    FakeThreads.fromTestScope(this),
                    imageWriter = fakeImageWriter,
                )
            val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 4_000L)
            val inputFrameInfo =
                AndroidFrameInfo(
                    mock<TotalCaptureResult>(),
                    testCamera.cameraId,
                    FakeRequestMetadata(),
                )
            val reprocessingRequest =
                Request(
                    streams = listOf(logicalStream.id, physicalStream5.id),
                    physicalParameters =
                        mapOf(
                            physicalCameraId5 to
                                mapOf(
                                    CaptureRequest.NOISE_REDUCTION_MODE to
                                        CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                                    testMetadataKey to "reprocess-meta",
                                )
                        ),
                    inputRequest = InputRequest(inputImage, inputFrameInfo),
                )

            val sequence =
                processor.build(
                    isRepeating = false,
                    requests = listOf(reprocessingRequest),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )

            assertThat(sequence).isNotNull()
            assertThat(fakeCameraDevice.lastPhysicalCameraIds).isEmpty()
            val requestMetadata = sequence!!.captureMetadataList[0]
            assertThat(requestMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE])
                .isNull()
            assertThat(requestMetadata[physicalCameraId5, testMetadataKey])
                .isEqualTo("reprocess-meta")
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun buildWithPhysicalParameters_preApi28_ignoresCaptureKeysAndKeepsMetadata() = runTest {
        val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                                            testMetadataKey to "pre-p-meta",
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        assertThat(fakeCameraDevice.lastPhysicalCameraIds).isEmpty()
        val requestMetadata = sequence!!.captureMetadataList[0]
        assertThat(requestMetadata[physicalCameraId5, CaptureRequest.NOISE_REDUCTION_MODE]).isNull()
        assertThat(requestMetadata[physicalCameraId5, testMetadataKey]).isEqualTo("pre-p-meta")
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P], shadows = [TestShadowCaptureRequestBuilder::class])
    fun buildWithPhysicalParameters_writesLogicalBeforePhysicalAndSkipsMetadataKeys() = runTest {
        TestShadowCaptureRequestBuilder.reset()
        val mockDevice: CameraDeviceWrapper = mock()
        whenever(mockDevice.cameraId).thenReturn(testCamera.cameraId)
        val realBuilder = fakeCameraDevice.fakeCamera.cameraDevice.createCaptureRequest(1)
        whenever(mockDevice.createCaptureRequest(RequestTemplate(1), setOf(physicalCameraId5)))
            .thenReturn(realBuilder)
        val mockSession = FakeCaptureSessionWrapper(mockDevice)
        val processor =
            createMultiCameraProcessor(FakeThreads.fromTestScope(this), session = mockSession)

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            parameters =
                                mapOf(
                                    CaptureRequest.NOISE_REDUCTION_MODE to
                                        CaptureRequest.NOISE_REDUCTION_MODE_FAST
                                ),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                                            CaptureRequest.COLOR_CORRECTION_MODE to null,
                                            testMetadataKey to "meta-value",
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNotNull()
        verify(mockDevice).createCaptureRequest(RequestTemplate(1), setOf(physicalCameraId5))
        assertThat(TestShadowCaptureRequestBuilder.recordedCalls)
            .containsExactly(
                TestShadowCaptureRequestBuilder.RecordedCall.Logical(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST,
                ),
                TestShadowCaptureRequestBuilder.RecordedCall.Physical(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                    "5",
                ),
                TestShadowCaptureRequestBuilder.RecordedCall.Physical(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    null,
                    "5",
                ),
            )
            .inOrder()

        val requestMetadata = sequence!!.captureMetadataList[0]
        assertThat(requestMetadata.physicalParameters[physicalCameraId5])
            .containsEntry(testMetadataKey, "meta-value")
        assertThat(requestMetadata[physicalCameraId5, testMetadataKey]).isEqualTo("meta-value")
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P], shadows = [TestShadowCaptureRequestBuilder::class])
    fun buildWithPhysicalParameters_catchesIllegalArgumentExceptionFromSetPhysicalCameraKey() =
        runTest {
            TestShadowCaptureRequestBuilder.reset()
            TestShadowCaptureRequestBuilder.keyToThrow = CaptureRequest.EDGE_MODE
            val mockDevice: CameraDeviceWrapper = mock()
            whenever(mockDevice.cameraId).thenReturn(testCamera.cameraId)
            val realBuilder = fakeCameraDevice.fakeCamera.cameraDevice.createCaptureRequest(1)
            whenever(mockDevice.createCaptureRequest(RequestTemplate(1), setOf(physicalCameraId5)))
                .thenReturn(realBuilder)
            val mockSession = FakeCaptureSessionWrapper(mockDevice)
            val processor =
                createMultiCameraProcessor(FakeThreads.fromTestScope(this), session = mockSession)

            val sequence =
                processor.build(
                    isRepeating = false,
                    requests =
                        listOf(
                            Request(
                                streams = listOf(logicalStream.id, physicalStream5.id),
                                physicalParameters =
                                    mapOf(
                                        physicalCameraId5 to
                                            mapOf(
                                                CaptureRequest.EDGE_MODE to
                                                    CaptureRequest.EDGE_MODE_FAST,
                                                CaptureRequest.NOISE_REDUCTION_MODE to
                                                    CaptureRequest
                                                        .NOISE_REDUCTION_MODE_HIGH_QUALITY,
                                            )
                                    ),
                            )
                        ),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )

            assertThat(sequence).isNotNull()
            assertThat(sequence!!.captureMetadataList).hasSize(1)
            assertThat(TestShadowCaptureRequestBuilder.recordedCalls)
                .containsExactly(
                    TestShadowCaptureRequestBuilder.RecordedCall.Physical(
                        CaptureRequest.EDGE_MODE,
                        CaptureRequest.EDGE_MODE_FAST,
                        "5",
                    ),
                    TestShadowCaptureRequestBuilder.RecordedCall.Physical(
                        CaptureRequest.NOISE_REDUCTION_MODE,
                        CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                        "5",
                    ),
                )
                .inOrder()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_rejectsEmptyInnerMapForUnconfiguredPhysicalCameraId() =
        runTest {
            val processor = createMultiCameraProcessor(FakeThreads.fromTestScope(this))
            val unconfiguredEmptyMap = mapOf(CameraId("99") to emptyMap<Any, Any?>())

            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = unconfiguredEmptyMap,
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )
            }

            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = unconfiguredEmptyMap,
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )
            }

            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests = listOf(Request(listOf(logicalStream.id, physicalStream5.id))),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = unconfiguredEmptyMap,
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )
            }

            assertThrows<IllegalArgumentException> {
                processor.build(
                    isRepeating = false,
                    requests =
                        listOf(
                            Request(
                                streams = listOf(logicalStream.id, physicalStream5.id),
                                physicalParameters = unconfiguredEmptyMap,
                            )
                        ),
                    defaultParameters = emptyMap<Any, Any?>(),
                    defaultPhysicalParameters = emptyMap(),
                    graphParameters = emptyMap<Any, Any?>(),
                    graphPhysicalParameters = emptyMap(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    requiredPhysicalParameters = emptyMap(),
                    sequenceListener = FakeCaptureSequenceListener(),
                    listeners = emptyList(),
                )
            }
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.P])
    fun buildWithPhysicalParameters_whenCreateCaptureRequestReturnsNull_returnsNull() = runTest {
        val mockDevice: CameraDeviceWrapper = mock()
        whenever(mockDevice.cameraId).thenReturn(testCamera.cameraId)
        whenever(mockDevice.createCaptureRequest(RequestTemplate(1), setOf(physicalCameraId5)))
            .thenReturn(null)
        val mockSession = FakeCaptureSessionWrapper(mockDevice)
        val processor =
            createMultiCameraProcessor(FakeThreads.fromTestScope(this), session = mockSession)

        val sequence =
            processor.build(
                isRepeating = false,
                requests =
                    listOf(
                        Request(
                            streams = listOf(logicalStream.id, physicalStream5.id),
                            physicalParameters =
                                mapOf(
                                    physicalCameraId5 to
                                        mapOf(
                                            CaptureRequest.NOISE_REDUCTION_MODE to
                                                CaptureRequest.NOISE_REDUCTION_MODE_FAST
                                        )
                                ),
                        )
                    ),
                defaultParameters = emptyMap<Any, Any?>(),
                defaultPhysicalParameters = emptyMap(),
                graphParameters = emptyMap<Any, Any?>(),
                graphPhysicalParameters = emptyMap(),
                requiredParameters = emptyMap<Any, Any?>(),
                requiredPhysicalParameters = emptyMap(),
                sequenceListener = FakeCaptureSequenceListener(),
                listeners = emptyList(),
            )

        assertThat(sequence).isNull()
        verify(mockDevice).createCaptureRequest(RequestTemplate(1), setOf(physicalCameraId5))
    }

    private fun createMultiCameraProcessor(
        threads: androidx.camera.camera2.pipe.core.Threads,
        imageWriter: FakeImageWriter? = null,
        session: FakeCaptureSessionWrapper = fakeCaptureSessionWrapper,
    ): Camera2CaptureSequenceProcessor =
        Camera2CaptureSequenceProcessor(
            session,
            threads,
            RequestTemplate(1),
            mapOf(
                logicalStream.id to surface1,
                physicalStream5.id to physicalSurface5,
                physicalStream6.id to physicalSurface6,
            ),
            mapOf(
                logicalStream.outputs.single().id to surface1,
                physicalStream5.outputs.single().id to physicalSurface5,
                physicalStream6.outputs.single().id to physicalSurface6,
            ),
            multiCameraStreamGraph,
            StrictMode(true),
            imageWriter = imageWriter,
        )
}

@Implements(CaptureRequest.Builder::class)
class TestShadowCaptureRequestBuilder {
    @RealObject private lateinit var realBuilder: CaptureRequest.Builder

    @Implementation
    protected fun <T> set(key: CaptureRequest.Key<T>, value: T?) {
        recordedCalls.add(RecordedCall.Logical(key, value))
        Shadow.directlyOn<Any?, CaptureRequest.Builder>(
            realBuilder,
            CaptureRequest.Builder::class.java,
            "set",
            ReflectionHelpers.ClassParameter.from(CaptureRequest.Key::class.java, key),
            ReflectionHelpers.ClassParameter.from(Any::class.java, value),
        )
    }

    @Implementation(minSdk = Build.VERSION_CODES.P)
    protected fun <T> setPhysicalCameraKey(
        key: CaptureRequest.Key<T>,
        value: T?,
        physicalCameraId: String,
    ): CaptureRequest.Builder {
        recordedCalls.add(RecordedCall.Physical(key, value, physicalCameraId))
        if (key == keyToThrow) {
            throw IllegalArgumentException("Unsupported physical key")
        }
        return Shadow.directlyOn(
            realBuilder,
            CaptureRequest.Builder::class.java,
            "setPhysicalCameraKey",
            ReflectionHelpers.ClassParameter.from(CaptureRequest.Key::class.java, key),
            ReflectionHelpers.ClassParameter.from(Any::class.java, value),
            ReflectionHelpers.ClassParameter.from(String::class.java, physicalCameraId),
        )
    }

    sealed interface RecordedCall {
        data class Logical(val key: CaptureRequest.Key<*>, val value: Any?) : RecordedCall

        data class Physical(
            val key: CaptureRequest.Key<*>,
            val value: Any?,
            val physicalCameraId: String,
        ) : RecordedCall
    }

    companion object {
        val recordedCalls: MutableList<RecordedCall> = mutableListOf()
        var keyToThrow: CaptureRequest.Key<*>? = null

        fun reset() {
            recordedCalls.clear()
            keyToThrow = null
        }
    }
}
