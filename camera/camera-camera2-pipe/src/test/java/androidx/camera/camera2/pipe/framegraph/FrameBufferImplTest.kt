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
import android.hardware.camera2.CaptureRequest
import android.util.Size
import androidx.camera.camera2.pipe.CameraGraph
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.FrameBuffers.tryPeekAll
import androidx.camera.camera2.pipe.FrameBuffers.tryPeekFirst
import androidx.camera.camera2.pipe.FrameBuffers.tryPeekLast
import androidx.camera.camera2.pipe.FrameGraph
import androidx.camera.camera2.pipe.FrameReference
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.TagBundle
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.internal.FrameImpl
import androidx.camera.camera2.pipe.internal.FrameState
import androidx.camera.camera2.pipe.internal.NoOpFrameGraphResourceTrimmer
import androidx.camera.camera2.pipe.internal.OutputResult
import androidx.camera.camera2.pipe.media.OutputImage
import androidx.camera.camera2.pipe.tagsOf
import androidx.camera.camera2.pipe.testing.CameraGraphSimulator
import androidx.camera.camera2.pipe.testing.FakeCameraMetadata
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.camera2.pipe.testing.HighEndDeviceTemplate
import androidx.camera.camera2.pipe.testing.RobolectricCameraPipeTestRunner
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import androidx.camera.common.Metadata
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Suppress("DEPRECATION")
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricCameraPipeTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class FrameBufferImplTest {
    private val testScope = TestScope()
    private val context = ApplicationProvider.getApplicationContext() as Context
    private val fakeSurfaces = FakeSurfaces()
    private val metadata = FakeCameraMetadata.fromTemplate(HighEndDeviceTemplate)
    private val stream1Config = CameraStream.Config.create(Size(200, 100), StreamFormat.YUV_420_888)
    private val stream2Config = CameraStream.Config.create(Size(200, 100), StreamFormat.YUV_420_888)
    private val graphConfig =
        CameraGraph.Config(camera = metadata.camera, streams = listOf(stream1Config, stream2Config))
    private val simulator = CameraGraphSimulator.create(testScope, context, metadata, graphConfig)
    private val frameGraphBuffers =
        FrameGraphBuffers(
            simulator,
            testScope,
            NoOpFrameGraphResourceTrimmer,
            FrameGraph.Config(graphConfig),
        )
    private val stream1Id: StreamId = StreamId(1)
    private val stream2Id: StreamId = StreamId(2)
    private val defaultStreams = setOf(stream1Id, stream2Id)
    private val defaultParameters = mapOf<Any, Any?>("paramKey" to "paramValue")
    private val defaultCapacity = 3
    private val frameInfoDoneFilter: (FrameReference) -> Boolean = {
        it.frameInfoStatus == OutputStatus.AVAILABLE
    }
    private lateinit var frameBuffer: FrameBufferImpl

    private fun createFrameBuffer(
        streams: Set<StreamId> = defaultStreams,
        parameters: Map<Any, Any?> = defaultParameters,
        physicalParameters: Map<CameraId, Map<Any, Any?>> = emptyMap(),
        capacity: Int = defaultCapacity,
    ): FrameBufferImpl {
        return FrameBufferImpl(frameGraphBuffers, streams, parameters, physicalParameters, capacity)
    }

    @Before
    fun setup() {
        frameBuffer = createFrameBuffer()
    }

    private fun createTestFrame(
        frameNumberValue: Long,
        streams: Set<StreamId> = defaultStreams,
        parameters: Map<CaptureRequest.Key<*>, Any?> = emptyMap(),
        extras: Map<Metadata.Key<*>, Any?> = emptyMap(),
        repeating: Boolean = false,
        physicalParameters: Map<CameraId, Map<Any, Any?>> = emptyMap(),
    ): Frame {
        val frameNumber = CameraFrameNumber(frameNumberValue)
        val frameTimestamp = CameraTimestamp(101L)
        val cameraId = CameraId("0")
        val output1 =
            StreamGraphImpl.OutputStreamImpl(
                OutputId(1),
                Size(200, 100),
                StreamFormat.YUV_420_888,
                cameraId,
            )
        val output2 =
            StreamGraphImpl.OutputStreamImpl(
                OutputId(1),
                Size(200, 100),
                StreamFormat.YUV_420_888,
                cameraId,
            )
        val stream1 = CameraStream(stream1Id, listOf(output1)).apply { output1.stream = this }
        val stream2 = CameraStream(stream2Id, listOf(output2)).apply { output2.stream = this }
        val allStreams = mapOf(stream1Id to stream1, stream2Id to stream2)
        val activeImageStreams = streams.mapNotNull { allStreams[it] }.toSet()
        val streamToSurfaces = streams.associateWith {
            fakeSurfaces.createFakeSurface(Size(200, 100))
        }
        val frameState =
            FrameState(
                requestMetadata =
                    FakeRequestMetadata.from(
                        request =
                            Request(
                                streams = streams.toList(),
                                parameters = parameters,
                                extras = extras,
                                physicalParameters = physicalParameters,
                            ),
                        streamToSurfaces = streamToSurfaces,
                        repeating = repeating,
                    ),
                frameNumber = frameNumber,
                frameTimestamp = frameTimestamp,
                imageStreams = activeImageStreams,
                concurrentImageStreams = emptySet(),
                listenerScope = testScope,
            )

        val frame = FrameImpl(frameState)

        frameState.imageOutputs
            .firstOrNull { it.streamId == stream1Id }
            ?.onOutputComplete(
                frameNumber,
                frameTimestamp,
                42,
                frameTimestamp.value,
                OutputResult.from(
                    OutputImage.from(
                        stream1Id,
                        OutputId(10),
                        FakeImage(200, 100, StreamFormat.YUV_420_888.value, frameTimestamp.value),
                    )
                ),
            )
        frameState.imageOutputs
            .firstOrNull { it.streamId == stream2Id }
            ?.onOutputComplete(
                frameNumber,
                frameTimestamp,
                42,
                frameTimestamp.value,
                OutputResult.from(
                    OutputImage.from(
                        stream2Id,
                        OutputId(12),
                        FakeImage(200, 100, StreamFormat.YUV_420_888.value, frameTimestamp.value),
                    )
                ),
            )
        frameState.frameInfoOutput.onOutputComplete(
            frameNumber,
            frameTimestamp,
            42,
            frameNumber.value,
            OutputResult.from(
                FakeFrameInfo(metadata = FakeFrameMetadata(frameNumber = frameNumber))
            ),
        )

        return frame
    }

    @Test
    fun initialization_propertiesCorrectlySet() {
        assertThat(frameBuffer.streams).isEqualTo(defaultStreams)
        assertThat(frameBuffer.parameters).isEqualTo(defaultParameters)
        assertThat(frameBuffer.capacity).isEqualTo(defaultCapacity)
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun initialization_zeroCapacity_initializeSuccessfully() {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.capacity).isEqualTo(0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun initialization_negativeCapacity_throwsException() {
        createFrameBuffer(capacity = -1)
    }

    @Test
    fun onFrameStarted_addsFrame_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(frameBuffer.peekFirstReference()!!.frameNumber).isEqualTo(frameRef1.frameNumber)
    }

    @Test
    fun onFrameStarted_whenBufferIsClosed_doesNothing() = testScope.runTest {
        frameBuffer.close()
        advanceUntilIdle()

        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(frameBuffer.peekFirstReference()).isNull()
    }

    @Test
    fun onFrameStarted_whenFrameIsNotAcquired_addsAValidEntry() {
        testScope.runTest {
            val frameReference = createTestFrame(1)
            frameReference.close()

            frameBuffer.onFrameStarted(frameReference)

            val peeked = frameBuffer.peekFirstReference()
            val peekedFrame = frameBuffer.tryPeekFirst()
            assertThat(peeked!!.frameNumber.value).isEqualTo(1)
            assertThat(peekedFrame).isNull()
        }
    }

    @Test
    fun onFrameStarted_zeroCapacity_doesNotBufferFrame() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)
        val frameReference = createTestFrame(1)

        // Simulate onFrameStarted being called.
        frameBuffer.onFrameStarted(frameReference)
        advanceUntilIdle()

        // Assert that the buffer size remains 0.
        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(frameBuffer.peekFirstReference()).isNull()
        assertThat(frameBuffer.peekAllReferences()).isEmpty()
    }

    @Test
    fun onFrameStarted_whenFrameDoesNotContainAllBufferStreams_ignoresFrame() = testScope.runTest {
        val partialFrameRef = createTestFrame(1, streams = setOf(stream1Id))

        frameBuffer.onFrameStarted(partialFrameRef)
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(frameBuffer.peekFirstReference()).isNull()
        assertThat(frameBuffer.peekAllReferences()).isEmpty()
        partialFrameRef.close()
    }

    @Test
    fun onFrameStarted_zeroCapacity_whenFrameDoesNotContainAllBufferStreams_doesNotEmitToFlow() =
        testScope.runTest {
            val frameBuffer = createFrameBuffer(capacity = 0)
            val partialFrameRef = createTestFrame(1, streams = setOf(stream1Id))
            val matchingFrameRef = createTestFrame(2, streams = setOf(stream1Id, stream2Id))
            val ready = CompletableDeferred<Unit>()
            val resultsChannel = Channel<FrameReference>(Channel.UNLIMITED)

            val job = backgroundScope.launch {
                frameBuffer.frameFlow
                    .onStart { ready.complete(Unit) }
                    .collect { frame -> resultsChannel.send(frame) }
            }

            ready.await()
            frameBuffer.onFrameStarted(partialFrameRef)
            frameBuffer.onFrameStarted(matchingFrameRef)
            advanceUntilIdle()

            assertThat(resultsChannel.receive().frameNumber).isEqualTo(matchingFrameRef.frameNumber)
            assertThat(resultsChannel.tryReceive().isSuccess).isFalse()
            partialFrameRef.close()
            matchingFrameRef.close()
            job.cancel()
        }

    @Test
    fun onFrameStarted_whenFrameContainsSupersetOfBufferStreams_addsFrame() = testScope.runTest {
        val singleStreamBuffer = createFrameBuffer(streams = setOf(stream1Id))
        val supersetFrameRef = createTestFrame(1, streams = setOf(stream1Id, stream2Id))

        singleStreamBuffer.onFrameStarted(supersetFrameRef)
        advanceUntilIdle()

        assertThat(singleStreamBuffer.size.value).isEqualTo(1)
        assertThat(singleStreamBuffer.peekFirstReference()!!.frameNumber)
            .isEqualTo(supersetFrameRef.frameNumber)
        supersetFrameRef.close()
        singleStreamBuffer.close()
    }

    @Test
    fun removeFirst_withoutPredicate_removesFirstReferenceAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val frame = frameBuffer.removeFirst(predicate = null)
        assertThat(frameBuffer.size.value).isEqualTo(1)

        assertThat(frame!!.isClosed()).isFalse()
        assertThat(frame.frameNumber).isEqualTo(frameRef1.frameNumber)
        frame.close()
    }

    @Test
    fun removeFirst_withPredicate_removesFirstMatchingFrame_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameIdFilter: (FrameReference) -> Boolean = {
            it.frameId.value == frameRef2.frameId.value
        }
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val removed = frameBuffer.removeFirst(frameIdFilter)

        assertThat(removed!!.frameNumber).isEqualTo(frameRef2.frameNumber)
        assertThat(frameBuffer.size.value).isEqualTo(1)

        removed.close()
    }

    @Test
    fun removeFirst_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.removeFirst(predicate = null)).isNull()
        assertThat(frameBuffer.removeFirst(frameInfoDoneFilter)).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun removeFirst_zeroCapacityBuffer_returnsNull() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.removeFirst(predicate = null)).isNull()
        assertThat(frameBuffer.removeFirst(frameInfoDoneFilter)).isNull()
    }

    @Test
    fun removeFirst_noMatches_returnsNull() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.removeFirst(undefinedFrameIdFilter)).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun removeFirst_whenBufferIsClosed_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.removeFirst(predicate = null)).isNull()
        assertThat(frameBuffer.removeFirst(frameInfoDoneFilter)).isNull()
    }

    @Test
    fun removeLast_withoutPredicate_removesLastReferenceAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val frame = frameBuffer.removeLast(predicate = null)
        assertThat(frameBuffer.size.value).isEqualTo(1)

        assertThat(frame!!.isClosed()).isFalse()
        assertThat(frame.frameNumber).isEqualTo(frameRef2.frameNumber)
        frame.close()
    }

    @Test
    fun removeLast_withPredicate_removesLastMatchingFrame_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameIdFilter: (FrameReference) -> Boolean = {
            it.frameId.value == frameRef1.frameId.value
        }
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val removed = frameBuffer.removeLast(frameIdFilter)

        assertThat(removed!!.frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(frameBuffer.size.value).isEqualTo(1)

        removed.close()
    }

    @Test
    fun removeLast_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.removeLast(predicate = null)).isNull()
        assertThat(frameBuffer.removeLast(frameInfoDoneFilter)).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun removeLast_zeroCapacityBuffer_returnsNull() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.removeLast(predicate = null)).isNull()
        assertThat(frameBuffer.removeLast(frameInfoDoneFilter)).isNull()
    }

    @Test
    fun removeLast_noMatches_returnsNull() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.removeLast(undefinedFrameIdFilter)).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun removeLast_whenBufferIsClosed_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.removeLast(predicate = null)).isNull()
        assertThat(frameBuffer.removeLast(frameInfoDoneFilter)).isNull()
    }

    @Test
    fun removeAll_withoutPredicate_removesAllReferencesAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val frames = frameBuffer.removeAll(predicate = null)
        assertThat(frameBuffer.size.value).isEqualTo(0)

        assertThat(frames.map { it.frameNumber })
            .containsExactly(frameRef1.frameNumber, frameRef2.frameNumber)
            .inOrder()
        assertThat(frames[0].isClosed()).isFalse()
        assertThat(frames[1].isClosed()).isFalse()
        assertThat((frames[0] as FrameImpl).isExternal).isTrue()
        assertThat((frames[1] as FrameImpl).isExternal).isTrue()
        frames.forEach { it.close() }
    }

    @Test
    fun removeAll_withPredicate_removesAllMatchingFrames_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val removed = frameBuffer.removeAll(frameInfoDoneFilter)

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(removed.size).isEqualTo(2)
        removed.forEach { assertThat((it as FrameImpl).isExternal).isTrue() }

        removed.forEach { it.close() }
    }

    @Test
    fun removeAll_emptyBuffer_returnsEmptyList() = testScope.runTest {
        assertThat(frameBuffer.removeAll(predicate = null)).isEmpty()
        assertThat(frameBuffer.removeAll(frameInfoDoneFilter)).isEmpty()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun removeAll_zeroCapacityBuffer_returnsEmptyList() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.removeAll(predicate = null)).isEmpty()
        assertThat(frameBuffer.removeAll(frameInfoDoneFilter)).isEmpty()
    }

    @Test
    fun removeAll_noMatches_returnsEmptyList() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.removeAll(undefinedFrameIdFilter)).isEmpty()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun removeAll_whenBufferIsClosed_returnsEmptyList() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.removeAll(predicate = null)).isEmpty()
        assertThat(frameBuffer.removeAll(frameInfoDoneFilter)).isEmpty()
    }

    @Test
    fun releaseFirst_withoutPredicate_removesFirstReferenceAndCloses() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val firstPeeked = frameBuffer.peekFirstReference()!!
        val released = frameBuffer.releaseFirst(predicate = null)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(firstPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseFirst_withPredicate_removesFirstMatchingFrame_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameIdFilter: (FrameReference) -> Boolean = {
            it.frameId.value == frameRef2.frameId.value
        }
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val lastPeeked = frameBuffer.peekLastReference()!!
        val released = frameBuffer.releaseFirst(frameIdFilter)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(lastPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseFirst_emptyBuffer_returnsFalse() = testScope.runTest {
        assertThat(frameBuffer.releaseFirst(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseFirst(frameInfoDoneFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun releaseFirst_zeroCapacityBuffer_returnsFalse() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.releaseFirst(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseFirst(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun releaseFirst_noMatches_returnsFalse() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.releaseFirst(undefinedFrameIdFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun releaseFirst_whenBufferIsClosed_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.releaseFirst(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseFirst(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun release_withFrameReference_removesMatchingFrameAndCloses_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val lastPeeked = frameBuffer.peekLastReference()!!
        val released = frameBuffer.release(lastPeeked)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(lastPeeked.tryAcquire()).isNull()
    }

    @Test
    fun release_withFrameReference_emptyBuffer_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        assertThat(frameBuffer.release(frameRef1)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun release_withFrameReference_zeroCapacityBuffer_returnsFalse() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)
        val frameRef1 = createTestFrame(1)

        assertThat(frameBuffer.release(frameRef1)).isFalse()
    }

    @Test
    fun release_withFrameReference_noMatches_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.release(frameRef2)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun release_withFrameReference_whenBufferIsClosed_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.release(frameRef1)).isFalse()
    }

    @Test
    fun releaseLast_withoutPredicate_removesLastReferenceAndCloses() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val lastPeeked = frameBuffer.peekLastReference()!!
        val released = frameBuffer.releaseLast(predicate = null)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(lastPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseLast_withPredicate_removesLastMatchingFrame_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameIdFilter: (FrameReference) -> Boolean = {
            it.frameId.value == frameRef1.frameId.value
        }
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameRef1.close()
        frameRef2.close()
        advanceUntilIdle()

        val firstPeeked = frameBuffer.peekFirstReference()!!
        val released = frameBuffer.releaseLast(frameIdFilter)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(firstPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseLast_emptyBuffer_returnsFalse() = testScope.runTest {
        assertThat(frameBuffer.releaseLast(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseLast(frameInfoDoneFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun releaseLast_zeroCapacityBuffer_returnsFalse() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.releaseLast(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseLast(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun releaseLast_noMatches_returnsFalse() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.releaseLast(undefinedFrameIdFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun releaseLast_whenBufferIsClosed_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.releaseLast(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseLast(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun releaseAll_withoutPredicate_removesAllReferencesAndCloses() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val firstPeeked = frameBuffer.peekFirstReference()!!
        val lastPeeked = frameBuffer.peekLastReference()!!

        val released = frameBuffer.releaseAll(predicate = null)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(firstPeeked.tryAcquire()).isNull()
        assertThat(lastPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseAll_withPredicate_removesAllMatchingFrames_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val firstPeeked = frameBuffer.peekFirstReference()!!
        val lastPeeked = frameBuffer.peekLastReference()!!

        val released = frameBuffer.releaseAll(frameInfoDoneFilter)
        assertThat(released).isTrue()
        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(firstPeeked.tryAcquire()).isNull()
        assertThat(lastPeeked.tryAcquire()).isNull()
    }

    @Test
    fun releaseAll_emptyBuffer_returnsFalse() = testScope.runTest {
        assertThat(frameBuffer.releaseAll(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseAll(frameInfoDoneFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun releaseAll_zeroCapacityBuffer_returnsFalse() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.releaseAll(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseAll(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun releaseAll_noMatches_returnsFalse() = testScope.runTest {
        val undefinedFrameIdFilter: (FrameReference) -> Boolean = { it.frameId.value == -1L }
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()

        assertThat(frameBuffer.releaseAll(undefinedFrameIdFilter)).isFalse()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun releaseAll_whenBufferIsClosed_returnsFalse() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.releaseAll(predicate = null)).isFalse()
        assertThat(frameBuffer.releaseAll(frameInfoDoneFilter)).isFalse()
    }

    @Test
    fun peekFirstReference_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.peekFirstReference()).isNull()
    }

    @Test
    fun peekFirstReference_zeroCapacityBuffer_returnsNull() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.peekFirstReference()).isNull()
    }

    @Test
    fun peekFirstReference_returnsFrame_doesNotChangeSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        val peeked = frameBuffer.peekFirstReference()
        assertThat(peeked!!.frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun peekFirstReference_whenClosed_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.peekFirstReference()).isNull()
    }

    @Test
    fun peekFirstReference_withPredicate_returnsFirstMatchingFrame_doesNotChangeSize() =
        testScope.runTest {
            val frameRef1 = createTestFrame(1)
            val frameRef2 = createTestFrame(2)
            frameBuffer.onFrameStarted(frameRef1)
            frameBuffer.onFrameStarted(frameRef2)
            advanceUntilIdle()

            val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 2L }
            val peeked = frameBuffer.peekFirstReference(filter)
            assertThat(peeked!!.frameNumber).isEqualTo(frameRef2.frameNumber)
            assertThat(frameBuffer.size.value).isEqualTo(2)
        }

    @Test
    fun peekFirstReference_withPredicate_noMatches_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == -1L }
        val peeked = frameBuffer.peekFirstReference(filter)
        assertThat(peeked).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun peekLastReference_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.peekLastReference()).isNull()
    }

    @Test
    fun peekLastReference_zeroCapacityBuffer_returnsNull() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.peekLastReference()).isNull()
    }

    @Test
    fun peekLastReference_returnsFrame_doesNotChangeSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        advanceUntilIdle()

        val peeked = frameBuffer.peekLastReference()
        assertThat(peeked!!.frameNumber).isEqualTo(frameRef2.frameNumber)
        assertThat(frameBuffer.size.value).isEqualTo(2)
    }

    @Test
    fun peekLastReference_whenClosed_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.peekLastReference()).isNull()
    }

    @Test
    fun peekLastReference_withPredicate_returnsLastMatchingFrame_doesNotChangeSize() =
        testScope.runTest {
            val frameRef1 = createTestFrame(1)
            val frameRef2 = createTestFrame(2)
            frameBuffer.onFrameStarted(frameRef1)
            frameBuffer.onFrameStarted(frameRef2)
            advanceUntilIdle()

            val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 1L }
            val peeked = frameBuffer.peekLastReference(filter)
            assertThat(peeked!!.frameNumber).isEqualTo(frameRef1.frameNumber)
            assertThat(frameBuffer.size.value).isEqualTo(2)
        }

    @Test
    fun peekLastReference_withPredicate_noMatches_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == -1L }
        val peeked = frameBuffer.peekLastReference(filter)
        assertThat(peeked).isNull()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun peekAllReferences_emptyBuffer_returnsEmptyList() = testScope.runTest {
        assertThat(frameBuffer.peekAllReferences()).isEmpty()
    }

    @Test
    fun peekAllReference_zeroCapacityBuffer_returnsEmptyList() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)

        assertThat(frameBuffer.peekAllReferences()).isEmpty()
    }

    @Test
    fun peekAllReferences_returnsAllFramesInOrder_doesNotChangeSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        advanceUntilIdle()

        val peeked = frameBuffer.peekAllReferences()
        assertThat(peeked.map { it.frameNumber })
            .containsExactly(frameRef1.frameNumber, frameRef2.frameNumber)
            .inOrder()
        assertThat(frameBuffer.size.value).isEqualTo(2)
    }

    @Test
    fun peekAllReferences_whenClosed_returnsEmptyList() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.peekAllReferences()).isEmpty()
    }

    @Test
    fun peekAllReferences_withPredicate_returnsMatchingFrames_doesNotChangeSize() =
        testScope.runTest {
            val frameRef1 = createTestFrame(1)
            val frameRef2 = createTestFrame(2)
            val frameRef3 = createTestFrame(3)
            frameBuffer.onFrameStarted(frameRef1)
            frameBuffer.onFrameStarted(frameRef2)
            frameBuffer.onFrameStarted(frameRef3)
            advanceUntilIdle()

            val filter: (FrameReference) -> Boolean = { it.frameNumber.value % 2 == 1L }
            val peeked = frameBuffer.peekAllReferences(filter)
            assertThat(peeked.map { it.frameNumber })
                .containsExactly(frameRef1.frameNumber, frameRef3.frameNumber)
                .inOrder()
            assertThat(frameBuffer.size.value).isEqualTo(3)
        }

    @Test
    fun peekAllReferences_withPredicate_noMatches_returnsEmptyList() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == -1L }
        val peeked = frameBuffer.peekAllReferences(filter)
        assertThat(peeked).isEmpty()
        assertThat(frameBuffer.size.value).isEqualTo(1)
    }

    @Test
    fun onFrameAvailable_zeroCapacity_flowEmitted() = testScope.runTest {
        val frameBuffer = createFrameBuffer(capacity = 0)
        val frameRef1 = createTestFrame(1)
        val ready = CompletableDeferred<Unit>()
        val resultsChannel = Channel<FrameReference>(Channel.UNLIMITED)

        val job = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready.complete(Unit) }
                .collect { frame -> resultsChannel.send(frame) }
        }

        ready.await()
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()

        val receivedFrame = resultsChannel.receive()
        assertThat(receivedFrame.frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(frameBuffer.peekFirstReference()).isNull()
        job.cancel()
    }

    @Test
    fun onFrameAvailable_flowEmitted() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val ready = CompletableDeferred<Unit>()
        val resultsChannel = Channel<FrameReference>(Channel.UNLIMITED)

        val job = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready.complete(Unit) }
                .collect { frame -> resultsChannel.send(frame) }
        }

        ready.await()
        frameBuffer.onFrameStarted(frameRef1)

        val receivedFrame = resultsChannel.receive()
        assertThat(receivedFrame.frameNumber).isEqualTo(frameRef1.frameNumber)
        job.cancel()
    }

    @Test
    fun onFrameAvailableCalls_multipleCalls_multipleEmitted() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val ready = CompletableDeferred<Unit>()
        val resultsChannel = Channel<FrameReference>(Channel.UNLIMITED)
        val job = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready.complete(Unit) }
                .collect { frame -> resultsChannel.send(frame) }
        }

        ready.await()
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)

        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef2.frameNumber)
        job.cancel()
    }

    @Test
    fun onFrameAvailable_exceedsExtraCapacity_oldestDropped() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameRef3 = createTestFrame(3)
        val frameRef4 = createTestFrame(4)
        val frameRef5 = createTestFrame(5)
        val ready = CompletableDeferred<Unit>()
        val resultsChannel = Channel<FrameReference>(Channel.UNLIMITED)
        val job = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready.complete(Unit) }
                .collect { frame -> resultsChannel.send(frame) }
        }

        ready.await()
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameBuffer.onFrameStarted(frameRef3)
        frameBuffer.onFrameStarted(frameRef4)
        frameBuffer.onFrameStarted(frameRef5)

        // frameRef1 will drop because the extraBufferCapacity of the flow is 4
        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef2.frameNumber)
        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef3.frameNumber)
        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef4.frameNumber)
        assertThat(resultsChannel.receive().frameNumber).isEqualTo(frameRef5.frameNumber)
        job.cancel()
    }

    @Test
    fun onFrameAvailable_multipleConsumers_allReceiveFrames() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val ready1 = CompletableDeferred<Unit>()
        val ready2 = CompletableDeferred<Unit>()
        val resultsChannel1 = Channel<FrameReference>(Channel.UNLIMITED)
        val resultsChannel2 = Channel<FrameReference>(Channel.UNLIMITED)
        val job1 = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready1.complete(Unit) }
                .collect { frame -> resultsChannel1.send(frame) }
        }
        val job2 = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready2.complete(Unit) }
                .collect { frame -> resultsChannel2.send(frame) }
        }

        ready1.await()
        ready2.await()
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)

        assertThat(resultsChannel1.receive().frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(resultsChannel1.receive().frameNumber).isEqualTo(frameRef2.frameNumber)
        assertThat(resultsChannel2.receive().frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(resultsChannel2.receive().frameNumber).isEqualTo(frameRef2.frameNumber)
        job1.cancel()
        job2.cancel()
    }

    @Test
    fun onFrameAvailable_slowAndFastConsumers_fastConsumerDoesNotDropFrames() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameRef3 = createTestFrame(3)
        val ready1 = CompletableDeferred<Unit>()
        val ready2 = CompletableDeferred<Unit>()
        val resultsChannel1 = Channel<FrameReference>(capacity = 1)
        val resultsChannel2 = Channel<FrameReference>(Channel.UNLIMITED)
        val job1 = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready1.complete(Unit) }
                .collect { frame -> resultsChannel1.send(frame) }
        }
        val job2 = backgroundScope.launch {
            frameBuffer.frameFlow
                .onStart { ready2.complete(Unit) }
                .collect { frame -> resultsChannel2.send(frame) }
        }

        ready1.await()
        ready2.await()
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        frameBuffer.onFrameStarted(frameRef3)

        // Channel 1 is full, so the next frame will be dropped for this consumer.
        assertThat(resultsChannel1.receive().frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(resultsChannel2.receive().frameNumber).isEqualTo(frameRef1.frameNumber)
        assertThat(resultsChannel2.receive().frameNumber).isEqualTo(frameRef2.frameNumber)
        assertThat(resultsChannel2.receive().frameNumber).isEqualTo(frameRef3.frameNumber)
        job1.cancel()
        job2.cancel()
    }

    @Test
    fun close_clearsQueue_updatesSize() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frameRef1)
        advanceUntilIdle()
        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(frameBuffer.peekFirstReference()).isNull()
    }

    @Test
    fun peekFirst_peeksFirstReferenceAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()

        val frame = frameBuffer.tryPeekFirst()
        frameBuffer.close()

        assertThat(frame!!.isClosed()).isFalse()
        assertThat(frame.frameNumber).isEqualTo(frameRef1.frameNumber)
    }

    @Test
    fun peekFirst_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.tryPeekFirst()).isNull()
    }

    @Test
    fun peekLast_peeksLastReferenceAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()

        val frame = frameBuffer.tryPeekLast()
        frameBuffer.close()

        assertThat(frame!!.isClosed()).isFalse()
        assertThat(frame.frameNumber).isEqualTo(frameRef1.frameNumber)
    }

    @Test
    fun peekAll_peeksAllReferencesAndAcquires() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val frames = frameBuffer.tryPeekAll()
        frameBuffer.close()

        assertThat(frames.map { it.frameNumber })
            .containsExactly(frameRef1.frameNumber, frameRef2.frameNumber)
            .inOrder()
        assertThat(frames[0].isClosed()).isFalse()
        assertThat(frames[1].isClosed()).isFalse()

        for (frame in frames) {
            frame.close()
        }
    }

    @Test
    fun peekFirst_withPredicate_returnsFirstMatchingFrame() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 2L }
        val frame = frameBuffer.tryPeekFirst(filter)
        frameBuffer.close()

        assertThat(frame).isNotNull()
        assertThat(frame?.isClosed()).isFalse()
        assertThat(frame?.frameNumber).isEqualTo(frameRef2.frameNumber)

        frame?.close()
    }

    @Test
    fun peekFirst_withPredicate_noMatches_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 2L }
        val frame = frameBuffer.tryPeekFirst(filter)
        frameBuffer.close()

        assertThat(frame).isNull()
    }

    @Test
    fun peekLast_emptyBuffer_returnsNull() = testScope.runTest {
        assertThat(frameBuffer.tryPeekLast()).isNull()
    }

    @Test
    fun peekLast_withPredicate_returnsLastMatchingFrame() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 1L }
        val frame = frameBuffer.tryPeekLast(filter)
        frameBuffer.close()

        assertThat(frame).isNotNull()
        assertThat(frame?.isClosed()).isFalse()
        assertThat(frame?.frameNumber).isEqualTo(frameRef1.frameNumber)

        frame?.close()
    }

    @Test
    fun peekLast_withPredicate_noMatches_returnsNull() = testScope.runTest {
        val frameRef1 = createTestFrame(1)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 2L }
        val frame = frameBuffer.tryPeekLast(filter)
        frameBuffer.close()

        assertThat(frame).isNull()
    }

    @Test
    fun peekAll_emptyBuffer_returnsEmptyList() = testScope.runTest {
        assertThat(frameBuffer.tryPeekAll()).isEmpty()
    }

    @Test
    fun peekAll_withPredicate_returnsAllMatchingFrames() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        val frameRef3 = createTestFrame(3)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        frameBuffer.onFrameStarted(frameRef2)
        frameRef2.close()
        frameBuffer.onFrameStarted(frameRef3)
        frameRef3.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value % 2 == 1L }
        val frames = frameBuffer.tryPeekAll(filter)
        frameBuffer.close()

        assertThat(frames.map { it.frameNumber })
            .containsExactly(frameRef1.frameNumber, frameRef3.frameNumber)
            .inOrder()
        assertThat(frames[0].isClosed()).isFalse()
        assertThat(frames[1].isClosed()).isFalse()

        for (frame in frames) {
            frame.close()
        }
    }

    @Test
    fun peekAll_withPredicate_noMatches_returnsEmptyList() = testScope.runTest {
        val frameRef1 = createTestFrame(1)

        frameBuffer.onFrameStarted(frameRef1)
        frameRef1.close()
        advanceUntilIdle()

        val filter: (FrameReference) -> Boolean = { it.frameNumber.value == 2L }
        val frames = frameBuffer.tryPeekAll(filter)
        frameBuffer.close()

        assertThat(frames).isEmpty()
    }

    @Test
    fun onFrameStarted_acquiresFrameAndAddsItToQueue() = testScope.runTest {
        val frame1 = createTestFrame(1L)

        frameBuffer.onFrameStarted(frame1)
        frame1.close()
        advanceUntilIdle()

        val frameInQueue = frameBuffer.peekFirstReference()!!
        val frame = frameInQueue.tryAcquire()!!
        assertThat(frameBuffer.size.value).isEqualTo(1)
        assertThat(frameInQueue).isNotSameInstanceAs(frame1)
        assertThat(frameInQueue.frameNumber).isEqualTo(frame1.frameNumber)
        assertThat(frame.isClosed()).isFalse()
    }

    @Test
    fun onFrameStarted_exceedsCapacity_closesEvictedFrame() = testScope.runTest {
        val buffer = createFrameBuffer(capacity = 2)
        val frame1 = createTestFrame(1L)
        val frame2 = createTestFrame(2L)
        val frame3 = createTestFrame(3L)

        buffer.onFrameStarted(frame1)
        frame1.close()
        buffer.onFrameStarted(frame2)
        frame2.close()
        advanceUntilIdle()

        val peekedFrame1 = buffer.peekFirstReference()

        buffer.onFrameStarted(frame3)
        frame2.close()
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(2)
        assertThat(peekedFrame1!!.tryAcquire()).isNull()
        val remainingFrames = buffer.peekAllReferences()
        assertThat(remainingFrames.map { it.frameNumber })
            .containsExactly(frame2.frameNumber, frame3.frameNumber)
            .inOrder()
    }

    @Test
    fun close_closesAllHeldFrames() = testScope.runTest {
        val frame1 = createTestFrame(1L)
        val frame2 = createTestFrame(2L)
        frameBuffer.onFrameStarted(frame1)
        frame1.close()
        frameBuffer.onFrameStarted(frame2)
        frame2.close()
        advanceUntilIdle()

        val firstPeekedFrame = frameBuffer.peekFirstReference()!!
        val lastPeekedFrame = frameBuffer.peekLastReference()!!

        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(firstPeekedFrame.tryAcquire()).isNull()
        assertThat(lastPeekedFrame.tryAcquire()).isNull()
    }

    @Test
    fun close_keepsAcquiredFrameOpen() = testScope.runTest {
        val frame1 = createTestFrame(1L)
        val frame2 = createTestFrame(2L)
        frameBuffer.onFrameStarted(frame1)
        frame1.close()
        frameBuffer.onFrameStarted(frame2)
        frame2.close()
        advanceUntilIdle()

        val peekedFrame = frameBuffer.peekFirstReference()!!
        val acquiredFrame = peekedFrame.tryAcquire()!!

        frameBuffer.close()
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(0)
        assertThat(acquiredFrame.isClosed()).isFalse()
    }

    @Test
    fun setCapacity_increaseCapacity_doesNotEvictFrames() = testScope.runTest {
        val frame1 = createTestFrame(1)
        val frame2 = createTestFrame(2)
        val frame3 = createTestFrame(3)
        frameBuffer.onFrameStarted(frame1)
        frameBuffer.onFrameStarted(frame2)
        frameBuffer.onFrameStarted(frame3)
        val newCapacity = 4

        frameBuffer.capacity = newCapacity

        assertThat(frameBuffer.size.value).isEqualTo(defaultCapacity)
        assertThat(frameBuffer.capacity).isEqualTo(newCapacity)
        assertThat(frameBuffer.peekFirstReference()?.frameNumber?.value).isEqualTo(1L)

        frame1.close()
        frame2.close()
        frame3.close()
    }

    @Test
    fun setCapacity_sameCapacity_doesNothing() = testScope.runTest {
        val frame1 = createTestFrame(1)
        val frame2 = createTestFrame(2)
        val frame3 = createTestFrame(3)
        frameBuffer.onFrameStarted(frame1)
        frameBuffer.onFrameStarted(frame2)
        frameBuffer.onFrameStarted(frame3)

        frameBuffer.capacity = defaultCapacity

        assertThat(frameBuffer.size.value).isEqualTo(defaultCapacity)
        assertThat(frameBuffer.capacity).isEqualTo(defaultCapacity)

        frame1.close()
        frame2.close()
        frame3.close()
    }

    @Test
    fun setCapacity_decreaseCapacity_evictsOldestFrames() = testScope.runTest {
        val frame1 = createTestFrame(1)
        val frame2 = createTestFrame(2)
        val frame3 = createTestFrame(3)
        frameBuffer.onFrameStarted(frame1)
        frameBuffer.onFrameStarted(frame2)
        frameBuffer.onFrameStarted(frame3)
        advanceUntilIdle()
        val newCapacity = 2

        frameBuffer.capacity = newCapacity
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(newCapacity)
        assertThat(frameBuffer.capacity).isEqualTo(newCapacity)
        assertThat(frameBuffer.peekFirstReference()?.frameNumber?.value).isEqualTo(2L)

        frame1.close()
        frame2.close()
        frame3.close()
    }

    @Test
    fun setCapacity_afterClose_doesNothing() = testScope.runTest {
        val frame1 = createTestFrame(1)
        frameBuffer.onFrameStarted(frame1)
        frameBuffer.close()
        advanceUntilIdle()
        val newCapacity = 5

        frameBuffer.capacity = newCapacity

        assertThat(frameBuffer.capacity).isEqualTo(defaultCapacity)

        frame1.close()
    }

    @Test
    fun trimAll_FramesRemovedFromFrameBuffer() = testScope.runTest {
        val frameRef1 = createTestFrame(1)
        val frameRef2 = createTestFrame(2)
        frameBuffer.onFrameStarted(frameRef1)
        frameBuffer.onFrameStarted(frameRef2)
        advanceUntilIdle()

        frameBuffer.trimAll()

        assertThat(frameBuffer.size.value).isEqualTo(0)
    }

    @Test
    fun onFrameStarted_requestTaggedForBuffer_addsFrame() = testScope.runTest {
        val taggedBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a")))

        val frame = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("a")))
        taggedBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(1)
        assertThat(taggedBuffer.peekFirstReference()!!.frameNumber).isEqualTo(frame.frameNumber)
        taggedBuffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestMissingOneTagOfBuffer_ignoresFrame() = testScope.runTest {
        val taggedBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a", "b")))

        // The request does not carry "a", so it does not carry every tag of the buffer.
        val frame = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("b", "c")))
        taggedBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(0)
        taggedBuffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithEveryTagOfBuffer_addsFrame() = testScope.runTest {
        val taggedBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a", "b")))

        val frame = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("a", "b", "c")))
        taggedBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(1)
        taggedBuffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestTaggedForOtherBuffer_ignoresFrame() = testScope.runTest {
        val taggedBuffer =
            createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a")), capacity = 1)
        val frame1 = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("a")))
        taggedBuffer.onFrameStarted(frame1)
        val emittedFrameNumbers = mutableListOf<CameraFrameNumber>()
        val collectJob = launch {
            taggedBuffer.frameFlow.collect { emittedFrameNumbers.add(it.frameNumber) }
        }
        advanceUntilIdle()

        // The buffer is full. A frame tagged for another buffer must not be emitted, and must not
        // evict the frame that is already in the buffer.
        val frame2 = createTestFrame(2, extras = mapOf(TAG_KEY to tagsOf("b")))
        taggedBuffer.onFrameStarted(frame2)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(1)
        assertThat(taggedBuffer.peekFirstReference()!!.frameNumber).isEqualTo(frame1.frameNumber)
        assertThat(emittedFrameNumbers).isEmpty()
        collectJob.cancel()
        taggedBuffer.close()
        frame1.close()
        frame2.close()
    }

    @Test
    fun onFrameStarted_repeatingRequestTaggedForOtherBuffer_ignoresFrame() = testScope.runTest {
        val taggedBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a")))

        // Repeating requests are matched the same way as non-repeating requests.
        val frame = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("b")), repeating = true)
        taggedBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(0)
        taggedBuffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_untaggedRequest_ignoresFrameInTaggedBuffer() = testScope.runTest {
        val taggedBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf("a")))

        val frame = createTestFrame(1)
        taggedBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(taggedBuffer.size.value).isEqualTo(0)
        taggedBuffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_bufferWithoutTags_addsTaggedFrame() = testScope.runTest {
        val frame = createTestFrame(1, extras = mapOf(TAG_KEY to tagsOf("a")))
        frameBuffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(frameBuffer.size.value).isEqualTo(1)
        frame.close()
    }

    @Test
    fun onFrameStarted_bufferWithEmptyTagBundle_addsFramesThatCarryTheKey() = testScope.runTest {
        val emptyTagBuffer = createFrameBuffer(parameters = mapOf(TAG_KEY to tagsOf<String>()))

        // An empty tag bundle has no tags that the request must carry, so every frame that carries
        // the key is added. A frame that does not carry the key is not added.
        val untaggedFrame = createTestFrame(1)
        emptyTagBuffer.onFrameStarted(untaggedFrame)
        val taggedFrame = createTestFrame(2, extras = mapOf(TAG_KEY to tagsOf("a")))
        emptyTagBuffer.onFrameStarted(taggedFrame)
        val emptyTaggedFrame = createTestFrame(3, extras = mapOf(TAG_KEY to tagsOf<String>()))
        emptyTagBuffer.onFrameStarted(emptyTaggedFrame)
        advanceUntilIdle()

        assertThat(emptyTagBuffer.size.value).isEqualTo(2)
        assertThat(emptyTagBuffer.peekAllReferences().map { it.frameNumber })
            .containsExactly(taggedFrame.frameNumber, emptyTaggedFrame.frameNumber)
        emptyTagBuffer.close()
        untaggedFrame.close()
        taggedFrame.close()
        emptyTaggedFrame.close()
    }

    @Test
    fun onFrameStarted_requestWithSameParameterValue_addsFrame() = testScope.runTest {
        val buffer = createFrameBuffer(parameters = mapOf(CAPTURE_REQUEST_KEY to 1))

        val frame = createTestFrame(1, parameters = mapOf(CAPTURE_REQUEST_KEY to 1))
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithDifferentParameterValue_ignoresFrame() = testScope.runTest {
        val buffer = createFrameBuffer(parameters = mapOf(CAPTURE_REQUEST_KEY to 1), capacity = 1)
        val frame1 = createTestFrame(1, parameters = mapOf(CAPTURE_REQUEST_KEY to 1))
        buffer.onFrameStarted(frame1)
        advanceUntilIdle()

        // The buffer is full. A frame with a different value must not evict the frame that is
        // already in the buffer.
        val frame2 = createTestFrame(2, parameters = mapOf(CAPTURE_REQUEST_KEY to 2))
        buffer.onFrameStarted(frame2)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(frame1.frameNumber)
        buffer.close()
        frame1.close()
        frame2.close()
    }

    @Test
    fun onFrameStarted_repeatingRequestWithDifferentParameterValue_ignoresFrame() =
        testScope.runTest {
            val buffer = createFrameBuffer(parameters = mapOf(CAPTURE_REQUEST_KEY to 1))

            val frame =
                createTestFrame(1, parameters = mapOf(CAPTURE_REQUEST_KEY to 2), repeating = true)
            buffer.onFrameStarted(frame)
            advanceUntilIdle()

            assertThat(buffer.size.value).isEqualTo(0)
            buffer.close()
            frame.close()
        }

    @Test
    fun onFrameStarted_requestWithoutParameter_ignoresFrame() = testScope.runTest {
        val buffer =
            createFrameBuffer(parameters = mapOf(CAPTURE_REQUEST_KEY to 1, METADATA_KEY to "value"))

        // The request does not carry the parameters of the buffer, so it does not match.
        val frame = createTestFrame(1, parameters = mapOf(OTHER_CAPTURE_REQUEST_KEY to 3))
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(0)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithNullParameterValue_ignoresFrame() = testScope.runTest {
        val buffer = createFrameBuffer(parameters = mapOf(CAPTURE_REQUEST_KEY to 1))

        val frame = createTestFrame(1, parameters = mapOf(CAPTURE_REQUEST_KEY to null))
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(0)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithDifferentMetadataValue_ignoresFrame() = testScope.runTest {
        val buffer = createFrameBuffer(parameters = mapOf(METADATA_KEY to "value"))

        val matchingFrame = createTestFrame(1, extras = mapOf(METADATA_KEY to "value"))
        buffer.onFrameStarted(matchingFrame)
        val otherFrame = createTestFrame(2, extras = mapOf(METADATA_KEY to "other"))
        buffer.onFrameStarted(otherFrame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(matchingFrame.frameNumber)
        buffer.close()
        matchingFrame.close()
        otherFrame.close()
    }

    @Test
    fun onFrameStarted_requestWithEqualArrayParameter_addsFrame() = testScope.runTest {
        val buffer =
            createFrameBuffer(parameters = mapOf(ARRAY_CAPTURE_REQUEST_KEY to intArrayOf(1, 2)))

        val frame =
            createTestFrame(1, parameters = mapOf(ARRAY_CAPTURE_REQUEST_KEY to intArrayOf(1, 2)))
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithMatchingTagAndDifferentParameter_ignoresFrame() =
        testScope.runTest {
            val buffer =
                createFrameBuffer(
                    parameters = mapOf(TAG_KEY to tagsOf("a"), CAPTURE_REQUEST_KEY to 1)
                )

            val frame =
                createTestFrame(
                    1,
                    parameters = mapOf(CAPTURE_REQUEST_KEY to 2),
                    extras = mapOf(TAG_KEY to tagsOf("a")),
                )
            buffer.onFrameStarted(frame)
            advanceUntilIdle()

            assertThat(buffer.size.value).isEqualTo(0)
            buffer.close()
            frame.close()
        }

    @Test
    fun initialization_physicalParametersDefaultsEmptyAndCanBeSet() {
        assertThat(frameBuffer.physicalParameters).isEmpty()

        val physicalParams = mapOf(PHYSICAL_CAMERA_5 to mapOf<Any, Any?>(CAPTURE_REQUEST_KEY to 1))
        val physicalBuffer = createFrameBuffer(physicalParameters = physicalParams)

        assertThat(physicalBuffer.physicalParameters).isEqualTo(physicalParams)
        physicalBuffer.close()
    }

    @Test
    fun onFrameStarted_requestWithMatchingPhysicalParameters_addsFrame() = testScope.runTest {
        val buffer =
            createFrameBuffer(
                parameters = emptyMap(),
                physicalParameters =
                    mapOf(
                        PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1, METADATA_KEY to "cam5")
                    ),
            )

        val frame =
            createTestFrame(
                1,
                physicalParameters =
                    mapOf(
                        PHYSICAL_CAMERA_5 to
                            mapOf(
                                CAPTURE_REQUEST_KEY to 1,
                                METADATA_KEY to "cam5",
                                OTHER_CAPTURE_REQUEST_KEY to 99,
                            )
                    ),
            )
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(frame.frameNumber)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_requestWithDifferentPhysicalParameterValue_ignoresFrameAndDoesNotEvict() =
        testScope.runTest {
            val buffer =
                createFrameBuffer(
                    parameters = emptyMap(),
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1)),
                    capacity = 1,
                )
            val matchingFrame =
                createTestFrame(
                    1,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1)),
                )
            buffer.onFrameStarted(matchingFrame)
            advanceUntilIdle()

            val mismatchedFrame =
                createTestFrame(
                    2,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 2)),
                )
            buffer.onFrameStarted(mismatchedFrame)
            advanceUntilIdle()

            assertThat(buffer.size.value).isEqualTo(1)
            assertThat(buffer.peekFirstReference()!!.frameNumber)
                .isEqualTo(matchingFrame.frameNumber)
            buffer.close()
            matchingFrame.close()
            mismatchedFrame.close()
        }

    @Test
    fun onFrameStarted_requestMissingPhysicalCamera_ignoresFrame() = testScope.runTest {
        val buffer =
            createFrameBuffer(
                parameters = emptyMap(),
                physicalParameters = mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1)),
            )

        val frame =
            createTestFrame(
                1,
                physicalParameters = mapOf(PHYSICAL_CAMERA_6 to mapOf(CAPTURE_REQUEST_KEY to 1)),
            )
        buffer.onFrameStarted(frame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(0)
        buffer.close()
        frame.close()
    }

    @Test
    fun onFrameStarted_bufferWithExplicitNullPhysicalParameter_distinguishesMissingKeyFromNull() =
        testScope.runTest {
            val buffer =
                createFrameBuffer(
                    parameters = emptyMap(),
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to null)),
                )

            val missingKeyFrame =
                createTestFrame(
                    1,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(OTHER_CAPTURE_REQUEST_KEY to 3)),
                )
            buffer.onFrameStarted(missingKeyFrame)

            val nonNullValueFrame =
                createTestFrame(
                    2,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1)),
                )
            buffer.onFrameStarted(nonNullValueFrame)

            val explicitNullFrame =
                createTestFrame(
                    3,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to null)),
                )
            buffer.onFrameStarted(explicitNullFrame)
            advanceUntilIdle()

            assertThat(buffer.size.value).isEqualTo(1)
            assertThat(buffer.peekFirstReference()!!.frameNumber)
                .isEqualTo(explicitNullFrame.frameNumber)
            buffer.close()
            missingKeyFrame.close()
            nonNullValueFrame.close()
            explicitNullFrame.close()
        }

    @Test
    fun onFrameStarted_requestWithEqualArrayPhysicalParameter_usesDeepEquals() = testScope.runTest {
        val buffer =
            createFrameBuffer(
                parameters = emptyMap(),
                physicalParameters =
                    mapOf(
                        PHYSICAL_CAMERA_5 to mapOf(ARRAY_CAPTURE_REQUEST_KEY to intArrayOf(1, 2))
                    ),
            )

        val mismatchedFrame =
            createTestFrame(
                1,
                physicalParameters =
                    mapOf(
                        PHYSICAL_CAMERA_5 to mapOf(ARRAY_CAPTURE_REQUEST_KEY to intArrayOf(1, 3))
                    ),
            )
        buffer.onFrameStarted(mismatchedFrame)

        val matchingFrame =
            createTestFrame(
                2,
                physicalParameters =
                    mapOf(
                        PHYSICAL_CAMERA_5 to mapOf(ARRAY_CAPTURE_REQUEST_KEY to intArrayOf(1, 2))
                    ),
            )
        buffer.onFrameStarted(matchingFrame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(matchingFrame.frameNumber)
        buffer.close()
        mismatchedFrame.close()
        matchingFrame.close()
    }

    @Test
    fun onFrameStarted_bufferWithEmptyPhysicalParameters_matchesFramesWithOrWithoutPhysicalParams() =
        testScope.runTest {
            val buffer = createFrameBuffer(parameters = emptyMap(), physicalParameters = emptyMap())

            val plainFrame = createTestFrame(1)
            val physicalFrame =
                createTestFrame(
                    2,
                    physicalParameters =
                        mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 1)),
                )
            buffer.onFrameStarted(plainFrame)
            buffer.onFrameStarted(physicalFrame)
            advanceUntilIdle()

            assertThat(buffer.size.value).isEqualTo(2)
            buffer.close()
            plainFrame.close()
            physicalFrame.close()
        }

    @Test
    fun onFrameStarted_logicalAndPhysicalParameters_bothMustMatch() = testScope.runTest {
        val buffer =
            createFrameBuffer(
                parameters = mapOf(CAPTURE_REQUEST_KEY to 1),
                physicalParameters = mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 2)),
            )

        val logicalMismatchFrame =
            createTestFrame(
                1,
                parameters = mapOf(CAPTURE_REQUEST_KEY to 9),
                physicalParameters = mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 2)),
            )
        val physicalMismatchFrame =
            createTestFrame(
                2,
                parameters = mapOf(CAPTURE_REQUEST_KEY to 1),
                physicalParameters = mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 9)),
            )
        val matchingFrame =
            createTestFrame(
                3,
                parameters = mapOf(CAPTURE_REQUEST_KEY to 1),
                physicalParameters = mapOf(PHYSICAL_CAMERA_5 to mapOf(CAPTURE_REQUEST_KEY to 2)),
            )
        buffer.onFrameStarted(logicalMismatchFrame)
        buffer.onFrameStarted(physicalMismatchFrame)
        buffer.onFrameStarted(matchingFrame)
        advanceUntilIdle()

        assertThat(buffer.size.value).isEqualTo(1)
        assertThat(buffer.peekFirstReference()!!.frameNumber).isEqualTo(matchingFrame.frameNumber)
        buffer.close()
        logicalMismatchFrame.close()
        physicalMismatchFrame.close()
        matchingFrame.close()
    }

    @After
    fun cleanup() {
        fakeSurfaces.close()
    }

    private fun Frame.isClosed(): Boolean {
        return !(this.frameInfoStatus == OutputStatus.AVAILABLE &&
            this.imageStatus(stream1Id) == OutputStatus.AVAILABLE &&
            this.imageStatus(stream2Id) == OutputStatus.AVAILABLE &&
            this.getImage(stream1Id) != null &&
            this.getImage(stream2Id) != null)
    }

    private companion object {
        val TAG_KEY: Metadata.Key<TagBundle<String>> = Metadata.Key("test.frameBuffer.tags")
        val METADATA_KEY: Metadata.Key<String> = Metadata.Key("test.frameBuffer.value")
        val CAPTURE_REQUEST_KEY: CaptureRequest.Key<Int> =
            CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION
        val OTHER_CAPTURE_REQUEST_KEY: CaptureRequest.Key<Int> = CaptureRequest.SENSOR_SENSITIVITY
        val ARRAY_CAPTURE_REQUEST_KEY: CaptureRequest.Key<IntArray> =
            CaptureRequest.SENSOR_TEST_PATTERN_DATA
        val PHYSICAL_CAMERA_5 = CameraId("5")
        val PHYSICAL_CAMERA_6 = CameraId("6")
    }
}
