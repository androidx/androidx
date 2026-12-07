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

package androidx.camera.camera2.pipe.graph

import android.util.Size
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.ImageSourceConfig
import androidx.camera.camera2.pipe.InputRequest
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.internal.FrameCaptureQueue
import androidx.camera.camera2.pipe.internal.FrameDistributor
import androidx.camera.camera2.pipe.testing.FakeCaptureSequenceProcessor
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeRequestListener
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.ImageSimulator
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoMoreInteractions
import org.robolectric.annotation.Config

@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
internal class GraphRequestProcessorTest {
    private val streamId = StreamId(1)
    private val fakeSurfaces = FakeSurfaces()
    private val captureSequenceProcessor =
        FakeCaptureSequenceProcessor().also {
            it.surfaceMap = mapOf(streamId to fakeSurfaces.createFakeSurface())
        }
    private val graphRequestProcessor = GraphRequestProcessor.from(captureSequenceProcessor)

    @After
    fun tearDown() {
        fakeSurfaces.close()
    }

    @Test
    fun submitReprocessingRequest_whenBuildReturnsNull_abortsGraphAndRequestListenersOnce() {
        captureSequenceProcessor.rejectBuild = true
        val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 1_000L)
        val graphListener = FakeRequestListener()
        val requestListener = FakeRequestListener()
        val request =
            Request(
                streams = listOf(streamId),
                listeners = listOf(requestListener),
                inputRequest = InputRequest(inputImage, FakeFrameInfo()),
            )

        val submitted =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = listOf(graphListener),
            )

        assertThat(submitted).isTrue()
        assertThat(inputImage.isClosed).isTrue()
        assertThat(graphListener.onAbortedFlow.replayCache.map { it.request })
            .containsExactly(request)
        assertThat(requestListener.onAbortedFlow.replayCache.map { it.request })
            .containsExactly(request)
    }

    @Test
    fun submitReprocessingBurst_whenBuildReturnsNull_abortsGraphListenersBeforeRequestListeners() {
        captureSequenceProcessor.rejectBuild = true
        val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 2_000L)
        val graphListener: Request.Listener = mock()
        val requestListener1: Request.Listener = mock()
        val requestListener2: Request.Listener = mock()
        val normalRequest =
            Request(streams = listOf(streamId), listeners = listOf(requestListener1))
        val reprocessingRequest =
            Request(
                streams = listOf(streamId),
                listeners = listOf(requestListener2),
                inputRequest = InputRequest(inputImage, FakeFrameInfo()),
            )

        val submitted =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(normalRequest, reprocessingRequest),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = listOf(graphListener),
            )

        assertThat(submitted).isTrue()
        assertThat(inputImage.isClosed).isTrue()
        inOrder(graphListener, requestListener1, requestListener2) {
            verify(graphListener).onAborted(normalRequest)
            verify(graphListener).onAborted(reprocessingRequest)
            verify(requestListener1).onAborted(normalRequest)
            verify(requestListener2).onAborted(reprocessingRequest)
        }
        verifyNoMoreInteractions(graphListener, requestListener1, requestListener2)
    }

    @Test
    fun submitReprocessingRequest_whenBuildReturnsNull_completesAndRemovesFrameCapture() {
        val streamConfig =
            CameraStream.Config.create(
                Size(640, 480),
                StreamFormat.YUV_420_888,
                imageSourceConfig = ImageSourceConfig(capacity = 5),
            )
        val imageSimulator = ImageSimulator(listOf(streamConfig))
        val frameCaptureQueue = FrameCaptureQueue()
        val frameDistributor =
            FrameDistributor(
                imageSimulator.streamGraph,
                frameCaptureQueue,
                isCameraTimebaseRealtime = true,
                realtimeToMonotonicOffsetNs = 0L,
                listenerScope = TestScope(),
            )
        try {
            captureSequenceProcessor.surfaceMap = imageSimulator.streamToSurfaceMap
            captureSequenceProcessor.rejectBuild = true
            val outputStreamId = imageSimulator.streamGraph[streamConfig]!!.id
            val inputImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, timestamp = 3_000L)
            val requestListener = FakeRequestListener()
            val request =
                Request(
                    streams = listOf(outputStreamId),
                    listeners = listOf(requestListener),
                    inputRequest = InputRequest(inputImage, FakeFrameInfo()),
                )
            val frameCapture = frameCaptureQueue.enqueue(request)

            val submitted =
                graphRequestProcessor.submit(
                    isRepeating = false,
                    requests = listOf(request),
                    defaultParameters = emptyMap<Any, Any?>(),
                    graphParameters = emptyMap<Any, Any?>(),
                    requiredParameters = emptyMap<Any, Any?>(),
                    listeners = listOf(frameDistributor),
                )

            assertThat(submitted).isTrue()
            assertThat(inputImage.isClosed).isTrue()
            assertThat(frameCaptureQueue.pendingRequests).isEmpty()
            assertThat(frameCapture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
            assertThat(frameCapture.getFrame()).isNull()
            assertThat(requestListener.onAbortedFlow.replayCache.map { it.request })
                .containsExactly(request)

            frameCapture.close()
        } finally {
            frameDistributor.close()
            imageSimulator.close()
        }
    }

    @Test
    fun submitNonReprocessingRequest_whenBuildReturnsNull_returnsFalseWithoutAbortingListeners() {
        captureSequenceProcessor.rejectBuild = true
        val graphListener = FakeRequestListener()
        val requestListener = FakeRequestListener()
        val request = Request(streams = listOf(streamId), listeners = listOf(requestListener))

        val submitted =
            graphRequestProcessor.submit(
                isRepeating = false,
                requests = listOf(request),
                defaultParameters = emptyMap<Any, Any?>(),
                graphParameters = emptyMap<Any, Any?>(),
                requiredParameters = emptyMap<Any, Any?>(),
                listeners = listOf(graphListener),
            )

        assertThat(submitted).isFalse()
        assertThat(graphListener.onAbortedFlow.replayCache).isEmpty()
        assertThat(requestListener.onAbortedFlow.replayCache).isEmpty()
    }
}
