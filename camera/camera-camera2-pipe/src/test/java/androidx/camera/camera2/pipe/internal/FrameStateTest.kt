/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.camera.camera2.pipe.internal

import android.util.Size
import androidx.camera.camera2.pipe.CameraStream
import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.FrameInfo
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.media.OutputImage
import androidx.camera.camera2.pipe.testing.FakeFrameInfo
import androidx.camera.camera2.pipe.testing.FakeFrameMetadata
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class FrameStateTest {

    private val stream1Id = StreamId(1)
    private val stream2Id = StreamId(2)
    private val stream3Id = StreamId(3)

    private val output1Id = OutputId(1)
    private val output2Id = OutputId(2)
    private val output3Id = OutputId(3)
    private val output4Id = OutputId(4)
    private val output5Id = OutputId(5)

    private val cameraId = CameraId("0")
    private val outputStream1 =
        StreamGraphImpl.OutputStreamImpl(
            output1Id,
            Size(640, 480),
            StreamFormat.YUV_420_888,
            cameraId,
        )
    private val outputStream2 =
        StreamGraphImpl.OutputStreamImpl(
            output2Id,
            Size(640, 480),
            StreamFormat.YUV_420_888,
            cameraId,
        )
    private val outputStream3 =
        StreamGraphImpl.OutputStreamImpl(output3Id, Size(640, 480), StreamFormat.RAW10, cameraId)
    private val outputStream4 =
        StreamGraphImpl.OutputStreamImpl(output4Id, Size(720, 480), StreamFormat.RAW10, cameraId)
    private val outputStream5 =
        StreamGraphImpl.OutputStreamImpl(output5Id, Size(1600, 900), StreamFormat.RAW10, cameraId)
    private val stream1 =
        CameraStream(stream1Id, listOf(outputStream1)).apply { outputStream1.stream = this }
    private val stream2 =
        CameraStream(stream2Id, listOf(outputStream2)).apply { outputStream2.stream = this }
    private val stream3 =
        CameraStream(stream3Id, listOf(outputStream3, outputStream4, outputStream5)).apply {
            outputStream3.stream = this
            outputStream4.stream = this
            outputStream5.stream = this
        }

    private val frameNumber = CameraFrameNumber(420)
    private val frameTimestampNs = 1234L
    private val frameTimestamp = CameraTimestamp(frameTimestampNs)

    private val imageStreams = setOf(stream1, stream2, stream3)
    private val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, frameTimestampNs)
    private val outputImage = OutputImage.from(stream1Id, output1Id, fakeImage)
    private val fakeSurfaces = FakeSurfaces()
    private val stream1Surface = fakeSurfaces.createFakeSurface()
    private val stream2Surface = fakeSurfaces.createFakeSurface()
    private val stream3Surface = fakeSurfaces.createFakeSurface()

    private val fakeRequestMetadata =
        FakeRequestMetadata(
            streams =
                mapOf(
                    stream1Id to stream1Surface,
                    stream2Id to stream2Surface,
                    stream3Id to stream3Surface,
                )
        )
    private val fakeFrameMetadata =
        FakeFrameMetadata(frameNumber = CameraFrameNumber(frameNumber.value))
    private val fakeFrameInfo =
        FakeFrameInfo(metadata = fakeFrameMetadata, requestMetadata = fakeRequestMetadata)

    private val fakeListener =
        object : Frame.Listener {
            val frameStartedCalled = atomic(0)
            val frameInfoAvailableCalled = atomic(0)
            val imagesAvailableCalled = atomic(0)
            val frameCompletedCalled = atomic(0)

            override fun onFrameStarted(
                frameNumber: CameraFrameNumber,
                frameTimestamp: CameraTimestamp,
            ) {
                frameStartedCalled.incrementAndGet()
            }

            override fun onFrameInfoAvailable() {
                frameInfoAvailableCalled.incrementAndGet()
            }

            override fun onImageAvailable(streamId: StreamId) {}

            override fun onImagesAvailable() {
                imagesAvailableCalled.incrementAndGet()
            }

            override fun onFrameComplete() {
                frameCompletedCalled.incrementAndGet()
            }
        }

    private val testScope = TestScope()

    private val frameState = createFrameState(listenerScope = testScope)

    private val imageResult1 = frameState.imageOutputs.first { it.streamId == stream1Id }

    private fun createFrameState(
        listenerScope: CoroutineScope,
        streams: Set<CameraStream> = imageStreams,
    ): FrameState =
        FrameState(
            requestMetadata = fakeRequestMetadata,
            frameNumber = frameNumber,
            frameTimestamp = frameTimestamp,
            imageStreams = streams,
            concurrentImageStreams = setOf(),
            listenerScope = listenerScope,
        )

    @After
    fun cleanup() {
        fakeSurfaces.close()
    }

    @Test
    fun streamResultsAreNotStartedByDefault() {
        assertThat(imageResult1.status).isEqualTo(OutputStatus.PENDING)
    }

    @Test
    fun streamResultKeepsCountBeforeCancelling() {
        imageResult1.increment() // 2
        imageResult1.increment() // 3
        imageResult1.decrement() // 2
        imageResult1.increment() // 3
        imageResult1.decrement() // 2
        imageResult1.decrement() // 1

        assertThat(imageResult1.status).isEqualTo(OutputStatus.PENDING)

        imageResult1.decrement() // 0 -> Close/Cancel

        assertThat(imageResult1.status).isEqualTo(OutputStatus.UNAVAILABLE)
    }

    @Test
    fun streamResultClosesOutputAfterCountReachesZero() {
        imageResult1.onOutputComplete(
            frameNumber,
            frameTimestamp,
            64L,
            frameTimestampNs,
            OutputResult.from(outputImage),
        )

        assertThat(fakeImage.isClosed).isFalse()
        assertThat(imageResult1.status).isEqualTo(OutputStatus.AVAILABLE)

        imageResult1.decrement() // 0 -> Close/Cancel

        assertThat(fakeImage.isClosed).isTrue()
        assertThat(imageResult1.status).isEqualTo(OutputStatus.UNAVAILABLE)

        val result = imageResult1.outputOrNull()
        assertThat(result).isNull()
    }

    @Test
    fun streamResultAfterCountReachesZeroIsClosed() {
        imageResult1.decrement() // 0 -> Close/Cancel

        imageResult1.onOutputComplete(
            frameNumber,
            frameTimestamp,
            64L,
            frameTimestampNs,
            OutputResult.from(outputImage),
        )

        assertThat(fakeImage.isClosed).isTrue()
        assertThat(imageResult1.outputOrNull()).isNull()
    }

    @Test
    fun acquiringAnImageAndThenClosingResultDoesNotCloseImage() {
        imageResult1.onOutputComplete(
            frameNumber,
            frameTimestamp,
            64L,
            frameTimestampNs,
            OutputResult.from(outputImage),
        )
        val imageCopy1 = imageResult1.outputOrNull()
        val imageCopy2 = imageResult1.outputOrNull()

        assertThat(imageCopy1).isNotNull()
        assertThat(imageCopy2).isNotNull()
        assertThat(fakeImage.isClosed).isFalse()

        imageResult1.decrement() // 0 -> Close/Cancel

        assertThat(fakeImage.isClosed).isFalse()

        imageCopy2!!.close()
        assertThat(fakeImage.isClosed).isFalse()

        imageCopy1!!.close() // All references are released, closing the underlying image.
        assertThat(fakeImage.isClosed).isTrue()
    }

    @Test
    fun frameInfoResultCanBeCompleted() {
        frameState.frameInfoOutput.onOutputComplete(
            frameNumber,
            frameTimestamp,
            10,
            frameNumber.value,
            OutputResult.from(fakeFrameInfo),
        )

        assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameState.frameInfoOutput.outputOrNull()).isSameInstanceAs(fakeFrameInfo)
    }

    @Test
    fun frameInfoResultCanBeCompletedWithAResultWithADifferentFrameNumber() {
        frameState.frameInfoOutput.onOutputComplete(
            CameraFrameNumber(1),
            frameTimestamp,
            10,
            1,
            OutputResult.from(fakeFrameInfo),
        )

        assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.AVAILABLE)
        assertThat(frameState.frameInfoOutput.outputOrNull()).isSameInstanceAs(fakeFrameInfo)
    }

    @Test
    fun frameInfoResultAfterCanceledIsNull() {
        frameState.frameInfoOutput.decrement()
        frameState.frameInfoOutput.onOutputComplete(
            frameNumber,
            frameTimestamp,
            10,
            frameNumber.value,
            OutputResult.from(fakeFrameInfo),
        )

        assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.UNAVAILABLE)
        assertThat(frameState.frameInfoOutput.outputOrNull()).isNull()
    }

    @Test
    fun addListener_invokesOnStarted_whenStateIsStarted() = testScope.runTest {
        // FrameState's initial state is STARTED
        frameState.addListener(fakeListener)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(0)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(0)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
    }

    @Test
    fun addListener_stateIsFrameInfoAvailable_invokesStartAndFrameInfoComplete() =
        testScope.runTest {
            frameState.onFrameInfoComplete()

            frameState.addListener(fakeListener)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(0)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
        }

    @Test
    fun addListener_stateIsImagesAvailable_invokesStartAndImagesAvailable() = testScope.runTest {
        // All stream result completed
        frameState.onStreamResultComplete(stream1Id)
        frameState.onStreamResultComplete(stream2Id)
        frameState.onStreamResultComplete(stream3Id)

        frameState.addListener(fakeListener)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(0)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
    }

    @Test
    fun addListener_stateIsFrameComplete_invokesAllCallbacks() = testScope.runTest {
        frameState.onStreamResultComplete(stream1Id)
        frameState.onStreamResultComplete(stream2Id)
        frameState.onStreamResultComplete(stream3Id)
        frameState.onFrameInfoComplete()

        frameState.addListener(fakeListener)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
    }

    @Test
    fun onFrameInfoComplete_invokesOnFrameInfoAvailable() = testScope.runTest {
        frameState.addListener(fakeListener)

        frameState.onFrameInfoComplete()
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(0)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
    }

    @Test
    fun onStreamResultComplete_doesNotHaveStreamResultForAllStreams_doesNotInvokesOnImagesAvailable() =
        testScope.runTest {
            frameState.addListener(fakeListener)

            frameState.onStreamResultComplete(stream1Id)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(0)
            assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(0)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
        }

    @Test
    fun onStreamResultComplete_invokesOnImagesAvailable_afterAllStreamsComplete() =
        testScope.runTest {
            frameState.addListener(fakeListener)

            frameState.onStreamResultComplete(stream1Id)
            frameState.onStreamResultComplete(stream2Id)
            frameState.onStreamResultComplete(stream3Id)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(0)
            assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)
        }

    @Test
    fun frameState_transitionsToComplete_allCallbacksAreTriggered() = testScope.runTest {
        frameState.addListener(fakeListener)

        frameState.onFrameInfoComplete()
        frameState.onStreamResultComplete(stream1Id)
        frameState.onStreamResultComplete(stream2Id)
        frameState.onStreamResultComplete(stream3Id)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
    }

    @Test
    fun concurrentFrameStateChangeAndNewListenerAdded_ensureCallbacksCalledOnce() = runBlocking {
        val workerExecutor = Executors.newFixedThreadPool(5)
        val callbackExecutor = Executors.newFixedThreadPool(2)
        val callbackScope =
            CoroutineScope(SupervisorJob() + callbackExecutor.asCoroutineDispatcher())
        val concurrentFrameState = createFrameState(listenerScope = callbackScope)
        try {
            val futures =
                listOf(
                    workerExecutor.submit { concurrentFrameState.onFrameInfoComplete() },
                    workerExecutor.submit {
                        concurrentFrameState.onStreamResultComplete(stream1Id)
                    },
                    workerExecutor.submit { concurrentFrameState.addListener(fakeListener) },
                    workerExecutor.submit {
                        concurrentFrameState.onStreamResultComplete(stream2Id)
                    },
                    workerExecutor.submit {
                        concurrentFrameState.onStreamResultComplete(stream3Id)
                    },
                )
            for (future in futures) {
                future.get(5, TimeUnit.SECONDS)
            }
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
        } finally {
            callbackScope.cancel()
            workerExecutor.shutdownNow()
            callbackExecutor.shutdownNow()
        }
    }

    @Test
    fun frameState_transitionsToComplete_whenNoStreamOutputsExpected() = testScope.runTest {
        // Create a FrameState with no internal image streams (e.g., only external streams like
        // a Viewfinder)
        val emptyImageStreamsFrameState =
            createFrameState(listenerScope = testScope, streams = emptySet())

        emptyImageStreamsFrameState.addListener(fakeListener)
        advanceUntilIdle()

        // Since there are no image outputs expected, the state should initialize to
        // STREAM_RESULTS_COMPLETE. Therefore, adding the listener should trigger onStarted and
        // onImagesAvailable.
        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(0)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(0)

        // When the camera metadata (FrameInfo) arrives, the frame should transition to COMPLETE.
        emptyImageStreamsFrameState.onFrameInfoComplete()
        advanceUntilIdle()

        // All callbacks should now be triggered exactly once.
        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.imagesAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
    }

    @Test
    fun concurrentOnFrameInfoCompleteAndOnStreamResultComplete_waitsForFrameInfoBeforeComplete() =
        runBlocking {
            val events = CopyOnWriteArrayList<String>()
            val startedFinished = CountDownLatch(1)
            val enteredFrameInfo = CountDownLatch(1)
            val allowFrameInfoFinish = CountDownLatch(1)
            val callbackExecutor = Executors.newFixedThreadPool(2)
            val callbackScope =
                CoroutineScope(SupervisorJob() + callbackExecutor.asCoroutineDispatcher())
            val concurrentFrameState = createFrameState(listenerScope = callbackScope)

            try {
                concurrentFrameState.addListener(
                    object : Frame.Listener {
                        override fun onFrameStarted(
                            frameNumber: CameraFrameNumber,
                            frameTimestamp: CameraTimestamp,
                        ) {
                            events.add("started:enter")
                            events.add("started:exit")
                            startedFinished.countDown()
                        }

                        override fun onFrameInfoAvailable() {
                            events.add("frameInfo:enter")
                            enteredFrameInfo.countDown()
                            check(allowFrameInfoFinish.await(5, TimeUnit.SECONDS))
                            events.add("frameInfo:exit")
                        }

                        override fun onImagesAvailable() {
                            events.add("images:enter")
                            events.add("images:exit")
                        }

                        override fun onFrameComplete() {
                            events.add("complete:enter")
                            events.add("complete:exit")
                        }
                    }
                )
                assertThat(startedFinished.await(5, TimeUnit.SECONDS)).isTrue()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

                concurrentFrameState.onStreamResultComplete(stream1Id)
                concurrentFrameState.onStreamResultComplete(stream2Id)

                concurrentFrameState.onFrameInfoComplete()
                assertThat(enteredFrameInfo.await(5, TimeUnit.SECONDS)).isTrue()

                // Completing the remaining stream returns without blocking the caller while
                // coalescing onImagesAvailable and onFrameComplete onto the active drain coroutine.
                concurrentFrameState.onStreamResultComplete(stream3Id)
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(events).doesNotContain("complete:enter")

                allowFrameInfoFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowFrameInfoFinish.countDown()
                callbackScope.cancel()
                callbackExecutor.shutdownNow()
            }

            assertThat(events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "frameInfo:enter",
                    "frameInfo:exit",
                    "images:enter",
                    "images:exit",
                    "complete:enter",
                    "complete:exit",
                )
                .inOrder()
        }

    @Test
    fun concurrentOnStreamResultCompleteAndOnFrameInfoComplete_waitsForImagesBeforeComplete() =
        runBlocking {
            val events = CopyOnWriteArrayList<String>()
            val startedFinished = CountDownLatch(1)
            val enteredImages = CountDownLatch(1)
            val allowImagesFinish = CountDownLatch(1)
            val callbackExecutor = Executors.newFixedThreadPool(2)
            val callbackScope =
                CoroutineScope(SupervisorJob() + callbackExecutor.asCoroutineDispatcher())
            val concurrentFrameState = createFrameState(listenerScope = callbackScope)

            try {
                concurrentFrameState.addListener(
                    object : Frame.Listener {
                        override fun onFrameStarted(
                            frameNumber: CameraFrameNumber,
                            frameTimestamp: CameraTimestamp,
                        ) {
                            events.add("started:enter")
                            events.add("started:exit")
                            startedFinished.countDown()
                        }

                        override fun onFrameInfoAvailable() {
                            events.add("frameInfo:enter")
                            events.add("frameInfo:exit")
                        }

                        override fun onImagesAvailable() {
                            events.add("images:enter")
                            enteredImages.countDown()
                            check(allowImagesFinish.await(5, TimeUnit.SECONDS))
                            events.add("images:exit")
                        }

                        override fun onFrameComplete() {
                            events.add("complete:enter")
                            events.add("complete:exit")
                        }
                    }
                )
                assertThat(startedFinished.await(5, TimeUnit.SECONDS)).isTrue()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

                concurrentFrameState.onStreamResultComplete(stream1Id)
                concurrentFrameState.onStreamResultComplete(stream2Id)

                concurrentFrameState.onStreamResultComplete(stream3Id)
                assertThat(enteredImages.await(5, TimeUnit.SECONDS)).isTrue()

                concurrentFrameState.onFrameInfoComplete()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(events).doesNotContain("complete:enter")

                allowImagesFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowImagesFinish.countDown()
                callbackScope.cancel()
                callbackExecutor.shutdownNow()
            }

            assertThat(events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "images:enter",
                    "images:exit",
                    "frameInfo:enter",
                    "frameInfo:exit",
                    "complete:enter",
                    "complete:exit",
                )
                .inOrder()
        }

    @Test
    fun addListener_keepsFrameInfoOutputAliveAfterEarlyDecrement() = testScope.runTest {
        var observedFrameInfo: FrameInfo? = null
        val listener = mock<Frame.Listener>()
        doAnswer { observedFrameInfo = frameState.frameInfoOutput.outputOrNull() }
            .whenever(listener)
            .onFrameInfoAvailable()

        frameState.addListener(listener)

        // Release the initial frame references before FrameInfo arrives.
        frameState.frameInfoOutput.decrement()
        imageResult1.decrement()

        // Image output is cancelled immediately, while FrameInfoOutput stays pending for listeners.
        assertThat(imageResult1.status).isEqualTo(OutputStatus.UNAVAILABLE)
        assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.PENDING)

        frameState.onStreamResultComplete(stream1Id)
        frameState.onStreamResultComplete(stream2Id)
        frameState.onStreamResultComplete(stream3Id)

        frameState.frameInfoOutput.onOutputComplete(
            frameNumber,
            frameTimestamp,
            10,
            frameNumber.value,
            OutputResult.from(fakeFrameInfo),
        )
        advanceUntilIdle()

        val order = inOrder(listener)
        order.verify(listener).onFrameStarted(frameNumber, frameTimestamp)
        order.verify(listener).onImagesAvailable()
        order.verify(listener).onFrameInfoAvailable()
        order.verify(listener).onFrameComplete()
        order.verifyNoMoreInteractions()

        assertThat(observedFrameInfo).isSameInstanceAs(fakeFrameInfo)

        // Listener hold is released cleanly on completion (count drops to 0), while FrameInfo
        // remains readable from the completed result.
        assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.UNAVAILABLE)
        assertThat(frameState.frameInfoOutput.increment()).isFalse()
        assertThat(frameState.frameInfoOutput.outputOrNull()).isSameInstanceAs(fakeFrameInfo)
    }

    @Test
    fun addListener_multipleListeners_releasesFrameInfoOutputOnceAfterCompletion() =
        testScope.runTest {
            var observedFrameInfo1: FrameInfo? = null
            var observedFrameInfo2: FrameInfo? = null
            val listener1 = mock<Frame.Listener>()
            val listener2 = mock<Frame.Listener>()
            doAnswer { observedFrameInfo1 = frameState.frameInfoOutput.outputOrNull() }
                .whenever(listener1)
                .onFrameInfoAvailable()
            doAnswer { observedFrameInfo2 = frameState.frameInfoOutput.outputOrNull() }
                .whenever(listener2)
                .onFrameInfoAvailable()

            frameState.addListener(listener1)
            frameState.addListener(listener2)

            frameState.frameInfoOutput.decrement()
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.PENDING)

            frameState.frameInfoOutput.onOutputComplete(
                frameNumber,
                frameTimestamp,
                10,
                frameNumber.value,
                OutputResult.from(fakeFrameInfo),
            )
            advanceUntilIdle()

            verify(listener1).onFrameInfoAvailable()
            verify(listener2).onFrameInfoAvailable()
            assertThat(observedFrameInfo1).isSameInstanceAs(fakeFrameInfo)
            assertThat(observedFrameInfo2).isSameInstanceAs(fakeFrameInfo)
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(frameState.frameInfoOutput.increment()).isFalse()
        }

    @Test
    fun addListener_whenFrameInfoFails_releasesFrameInfoOutputAndNotifiesComplete() =
        testScope.runTest {
            var observedFrameInfo: FrameInfo? = fakeFrameInfo
            val listener = mock<Frame.Listener>()
            doAnswer { observedFrameInfo = frameState.frameInfoOutput.outputOrNull() }
                .whenever(listener)
                .onFrameInfoAvailable()

            frameState.addListener(listener)
            frameState.onStreamResultComplete(stream1Id)
            frameState.onStreamResultComplete(stream2Id)
            frameState.onStreamResultComplete(stream3Id)

            frameState.frameInfoOutput.decrement()
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.PENDING)

            frameState.frameInfoOutput.onOutputComplete(
                frameNumber,
                frameTimestamp,
                10,
                frameNumber.value,
                OutputResult.failure(OutputStatus.ERROR_OUTPUT_FAILED),
            )
            advanceUntilIdle()

            val order = inOrder(listener)
            order.verify(listener).onFrameStarted(frameNumber, frameTimestamp)
            order.verify(listener).onImagesAvailable()
            order.verify(listener).onFrameInfoAvailable()
            order.verify(listener).onFrameComplete()
            order.verifyNoMoreInteractions()

            assertThat(observedFrameInfo).isNull()
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(frameState.frameInfoOutput.increment()).isFalse()
        }

    @Test
    fun addListener_whenFrameInfoAborted_releasesFrameInfoOutputAndNotifiesComplete() =
        testScope.runTest {
            var observedFrameInfo: FrameInfo? = fakeFrameInfo
            val listener = mock<Frame.Listener>()
            doAnswer { observedFrameInfo = frameState.frameInfoOutput.outputOrNull() }
                .whenever(listener)
                .onFrameInfoAvailable()

            frameState.addListener(listener)
            frameState.onStreamResultComplete(stream1Id)
            frameState.onStreamResultComplete(stream2Id)
            frameState.onStreamResultComplete(stream3Id)

            frameState.frameInfoOutput.decrement()
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.PENDING)

            frameState.frameInfoOutput.onOutputComplete(
                frameNumber,
                frameTimestamp,
                10,
                frameNumber.value,
                OutputResult.failure(OutputStatus.ERROR_OUTPUT_ABORTED),
            )
            advanceUntilIdle()

            val order = inOrder(listener)
            order.verify(listener).onFrameStarted(frameNumber, frameTimestamp)
            order.verify(listener).onImagesAvailable()
            order.verify(listener).onFrameInfoAvailable()
            order.verify(listener).onFrameComplete()
            order.verifyNoMoreInteractions()

            assertThat(observedFrameInfo).isNull()
            assertThat(frameState.frameInfoOutput.status).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(frameState.frameInfoOutput.increment()).isFalse()
        }

    @Test
    fun concurrentAddListenerCloseAndFrameInfoComplete_releasesFrameInfoOutputCleanly() =
        runBlocking {
            val executor = Executors.newFixedThreadPool(4)
            val dispatcher = executor.asCoroutineDispatcher()
            try {
                repeat(20) {
                    val callbackScope = CoroutineScope(SupervisorJob() + dispatcher)
                    try {
                        val concurrentFrameState =
                            FrameState(
                                requestMetadata = fakeRequestMetadata,
                                frameNumber = frameNumber,
                                frameTimestamp = frameTimestamp,
                                imageStreams = emptySet(),
                                concurrentImageStreams = emptySet(),
                                listenerScope = callbackScope,
                            )
                        val listener1 = mock<Frame.Listener>()
                        val listener2 = mock<Frame.Listener>()

                        val jobs =
                            listOf(
                                launch(dispatcher) { concurrentFrameState.addListener(listener1) },
                                launch(dispatcher) { concurrentFrameState.addListener(listener2) },
                                launch(dispatcher) {
                                    concurrentFrameState.frameInfoOutput.decrement()
                                },
                                launch(dispatcher) {
                                    concurrentFrameState.frameInfoOutput.onOutputComplete(
                                        frameNumber,
                                        frameTimestamp,
                                        10,
                                        frameNumber.value,
                                        OutputResult.from(fakeFrameInfo),
                                    )
                                },
                            )
                        jobs.joinAll()
                        callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

                        assertThat(concurrentFrameState.frameInfoOutput.status)
                            .isEqualTo(OutputStatus.UNAVAILABLE)
                        assertThat(concurrentFrameState.frameInfoOutput.increment()).isFalse()
                        verify(listener1).onFrameComplete()
                        verify(listener2).onFrameComplete()
                    } finally {
                        callbackScope.cancel()
                    }
                }
            } finally {
                executor.shutdown()
            }
        }
}
