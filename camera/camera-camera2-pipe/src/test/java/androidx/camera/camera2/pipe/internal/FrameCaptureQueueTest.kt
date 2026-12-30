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
import androidx.camera.camera2.pipe.OutputId
import androidx.camera.camera2.pipe.OutputStatus
import androidx.camera.camera2.pipe.Request
import androidx.camera.camera2.pipe.StreamFormat
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.camera2.pipe.graph.StreamGraphImpl
import androidx.camera.camera2.pipe.media.OutputImage
import androidx.camera.camera2.pipe.testing.FakeImage
import androidx.camera.camera2.pipe.testing.FakeRequestMetadata
import androidx.camera.camera2.pipe.testing.FakeSurfaces
import androidx.camera.common.CameraFrameNumber
import androidx.camera.common.CameraId
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Tests for [FrameCaptureQueue] */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.NEWEST_SDK])
class FrameCaptureQueueTest {
    private val testScope = TestScope()
    private val imageStreams = listOf(StreamId(1), StreamId(2), StreamId(3))
    private val captureQueue = FrameCaptureQueue()
    private val fakeSurfaces = FakeSurfaces()

    private val request1 = Request(streams = imageStreams)
    private val request2 = Request(streams = imageStreams)
    private val request3 = Request(streams = imageStreams)

    private val frameNumber = CameraFrameNumber(101)
    private val frameTimestampNs = 1234L
    private val frameTimestamp = CameraTimestamp(frameTimestampNs)

    @After
    fun cleanup() {
        fakeSurfaces.close()
    }

    @Test
    fun outputFrameQueueHoldsDeferredFrames() {
        val frameCapture = captureQueue.enqueue(request1)
        assertThat(frameCapture.status).isEqualTo(OutputStatus.PENDING)
    }

    @Test
    fun outputFrameQueueCanRemoveDeferredFrames() {
        val deferred = captureQueue.enqueue(request1)

        val deferred1 = captureQueue.remove(request1)
        val deferred2 = captureQueue.remove(request1)
        assertThat(deferred1).isSameInstanceAs(deferred)
        assertThat(deferred2).isNull()
    }

    @Test
    fun outputFrameQueueHoldsMultipleDeferredFramesInOrder() {
        val deferred1 = captureQueue.enqueue(request1)
        val deferred2 = captureQueue.enqueue(request1)
        val deferred3 = captureQueue.enqueue(request1)

        assertThat(deferred1).isNotSameInstanceAs(deferred2)
        assertThat(deferred2).isNotSameInstanceAs(deferred3)

        val removedFrame1 = captureQueue.remove(request1)
        val removedFrame2 = captureQueue.remove(request1)
        val removedFrame3 = captureQueue.remove(request1)
        val removedFrame4 = captureQueue.remove(request1)

        assertThat(removedFrame1).isSameInstanceAs(deferred1)
        assertThat(removedFrame2).isSameInstanceAs(deferred2)
        assertThat(removedFrame3).isSameInstanceAs(deferred3)
        assertThat(removedFrame4).isNull()
    }

    @Test
    fun outputFrameQueueCanRemoveIntermixedRequests() {
        // Intermixed requests (2 request1's, 1 request2, 1 request3)
        val frame1 = captureQueue.enqueue(request1)
        val frame2 = captureQueue.enqueue(request2)
        val frame3 = captureQueue.enqueue(request1)
        val frame4 = captureQueue.enqueue(request3)

        // Remove request1's first
        val removedFrame1 = captureQueue.remove(request1)
        val removedFrame2 = captureQueue.remove(request1)
        val removedFrame3 = captureQueue.remove(request3)
        val removedFrame4 = captureQueue.remove(request2)

        assertThat(removedFrame1).isSameInstanceAs(frame1)
        assertThat(removedFrame2).isSameInstanceAs(frame3)
        assertThat(removedFrame3).isSameInstanceAs(frame4)
        assertThat(removedFrame4).isSameInstanceAs(frame2)
    }

    @Test
    fun closingOutputFrameRemovesItFromOutputFrameQueue() {
        val frame1 = captureQueue.enqueue(request1)
        val frame2 = captureQueue.enqueue(request1)
        val frame3 = captureQueue.enqueue(request1)

        frame2.close()

        val removedFrame1 = captureQueue.remove(request1)
        val removedFrame2 = captureQueue.remove(request1)
        val removedFrame3 = captureQueue.remove(request1)

        assertThat(removedFrame1).isSameInstanceAs(frame1)
        assertThat(removedFrame2).isSameInstanceAs(frame3)
        assertThat(removedFrame3).isNull()
    }

    @Test
    fun closingDeferredFrameCancelsResults() {
        val frame = captureQueue.enqueue(request1)
        frame.close()

        val frameFromQueue = captureQueue.remove(request1)
        assertThat(frameFromQueue).isNull()
    }

    @Test
    fun canEnqueueMultipleResults() {
        val frames = captureQueue.enqueue(listOf(request1, request1, request1))
        assertThat(frames.size).isEqualTo(3)

        val removedFrame1 = captureQueue.remove(request1)
        val removedFrame2 = captureQueue.remove(request1)
        val removedFrame3 = captureQueue.remove(request1)

        assertThat(removedFrame1).isSameInstanceAs(frames[0])
        assertThat(removedFrame2).isSameInstanceAs(frames[1])
        assertThat(removedFrame3).isSameInstanceAs(frames[2])
    }

    @Test
    fun addListener_beforeCompleteWith_attachesToFrameAndReceivesCallbacks() {
        val frameCapture = captureQueue.enqueue(request1)
        val testFrame = createTestFrame()
        val firstListener: Frame.Listener = mock()
        val secondListener: Frame.Listener = mock()

        try {
            frameCapture.addListener(firstListener)
            frameCapture.addListener(secondListener)
            frameCapture.completeWith(testFrame.frameImpl)
            testScope.advanceUntilIdle()

            assertThat(frameCapture.status).isEqualTo(OutputStatus.AVAILABLE)
            verify(firstListener).onFrameStarted(frameNumber, frameTimestamp)
            verify(secondListener).onFrameStarted(frameNumber, frameTimestamp)

            testFrame.frameState.frameInfoOutput.onOutputComplete(
                frameNumber,
                frameTimestamp,
                1L,
                frameNumber.value,
                OutputResult.failure(OutputStatus.UNAVAILABLE),
            )
            testScope.advanceUntilIdle()

            verify(firstListener).onFrameComplete()
            verify(secondListener).onFrameComplete()

            frameCapture.close()
            assertThat(frameCapture.status).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(testFrame.frameImpl.frameInfoStatus).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(testFrame.fakeImage.isClosed).isTrue()
        } finally {
            frameCapture.close()
            testFrame.frameImpl.close()
        }
    }

    @Test
    fun addListener_afterCompleteWith_attachesToFrameAndReceivesCallbacks() {
        val frameCapture = captureQueue.enqueue(request1)
        val testFrame = createTestFrame()
        val listener: Frame.Listener = mock()

        try {
            frameCapture.completeWith(testFrame.frameImpl)
            frameCapture.addListener(listener)
            testScope.advanceUntilIdle()

            verify(listener).onFrameStarted(frameNumber, frameTimestamp)
        } finally {
            frameCapture.close()
            testFrame.frameImpl.close()
        }
    }

    @Test
    fun addListener_afterCloseBeforeCompleteWith_invokesOnFrameCompleteAndClosesLateFrame() {
        val frameCapture = captureQueue.enqueue(request1)
        val testFrame = createTestFrame()
        val pendingListener: Frame.Listener = mock()
        val lateListener: Frame.Listener = mock()

        try {
            frameCapture.addListener(pendingListener)
            frameCapture.close()
            frameCapture.addListener(lateListener)

            verify(pendingListener).onFrameComplete()
            verifyNoMoreInteractions(pendingListener)
            verify(lateListener).onFrameComplete()
            verifyNoMoreInteractions(lateListener)

            frameCapture.completeWith(testFrame.frameImpl)
            assertThat(testFrame.frameImpl.frameInfoStatus).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(testFrame.fakeImage.isClosed).isTrue()
        } finally {
            testFrame.frameImpl.close()
        }
    }

    @Test
    fun addListener_afterCloseAfterCompleteWith_invokesOnFrameCompleteWithoutThrowing() {
        val frameCapture = captureQueue.enqueue(request1)
        val testFrame = createTestFrame()
        val listener: Frame.Listener = mock()

        try {
            frameCapture.completeWith(testFrame.frameImpl)
            frameCapture.close()

            assertThat(testFrame.frameImpl.frameInfoStatus).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(testFrame.fakeImage.isClosed).isTrue()

            frameCapture.addListener(listener)

            verify(listener).onFrameComplete()
            verifyNoMoreInteractions(listener)
        } finally {
            testFrame.frameImpl.close()
        }
    }

    @Test
    fun completeWithFailure_notifiesPendingAndLateListenersAndClosesLateFrame() {
        val frameCapture = captureQueue.enqueue(request1)
        val testFrame = createTestFrame()
        val pendingListener: Frame.Listener = mock()
        val lateListener: Frame.Listener = mock()

        try {
            frameCapture.addListener(pendingListener)
            frameCapture.completeWithFailure(OutputStatus.ERROR_OUTPUT_ABORTED)
            frameCapture.addListener(lateListener)

            assertThat(frameCapture.status).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
            verify(pendingListener).onFrameComplete()
            verifyNoMoreInteractions(pendingListener)
            verify(lateListener).onFrameComplete()
            verifyNoMoreInteractions(lateListener)

            frameCapture.completeWith(testFrame.frameImpl)
            assertThat(testFrame.frameImpl.frameInfoStatus).isEqualTo(OutputStatus.UNAVAILABLE)
            assertThat(testFrame.fakeImage.isClosed).isTrue()
        } finally {
            frameCapture.close()
            testFrame.frameImpl.close()
        }
    }

    @Test
    fun close_invokesPendingListenerOnFrameCompleteWithoutHoldingLock() {
        val frameCapture = captureQueue.enqueue(request1)
        val observedStatus = atomic<OutputStatus?>(null)
        val callbackInvoked = atomic(false)
        val workerCompleted = CountDownLatch(1)
        val reentrantListener: Frame.Listener = mock()

        frameCapture.addListener(
            object : Frame.Listener {
                override fun onFrameStarted(
                    frameNumber: CameraFrameNumber,
                    frameTimestamp: CameraTimestamp,
                ) {}

                override fun onFrameInfoAvailable() {}

                override fun onImagesAvailable() {}

                override fun onFrameComplete() {
                    callbackInvoked.value = true
                    val thread = Thread {
                        observedStatus.value = frameCapture.status
                        frameCapture.close()
                        frameCapture.addListener(reentrantListener)
                        workerCompleted.countDown()
                    }
                    thread.start()
                    assertThat(workerCompleted.await(5, TimeUnit.SECONDS)).isTrue()
                    thread.join(5_000)
                }
            }
        )

        frameCapture.close()

        assertThat(callbackInvoked.value).isTrue()
        assertThat(observedStatus.value).isEqualTo(OutputStatus.UNAVAILABLE)
        verify(reentrantListener).onFrameComplete()
    }

    @Test
    fun completeWithFailure_invokesPendingListenerOnFrameCompleteWithoutHoldingLock() {
        val frameCapture = captureQueue.enqueue(request1)
        val observedStatus = atomic<OutputStatus?>(null)
        val callbackInvoked = atomic(false)
        val workerCompleted = CountDownLatch(1)
        val reentrantListener: Frame.Listener = mock()

        frameCapture.addListener(
            object : Frame.Listener {
                override fun onFrameStarted(
                    frameNumber: CameraFrameNumber,
                    frameTimestamp: CameraTimestamp,
                ) {}

                override fun onFrameInfoAvailable() {}

                override fun onImagesAvailable() {}

                override fun onFrameComplete() {
                    callbackInvoked.value = true
                    val thread = Thread {
                        observedStatus.value = frameCapture.status
                        frameCapture.close()
                        frameCapture.addListener(reentrantListener)
                        workerCompleted.countDown()
                    }
                    thread.start()
                    assertThat(workerCompleted.await(5, TimeUnit.SECONDS)).isTrue()
                    thread.join(5_000)
                }
            }
        )

        frameCapture.completeWithFailure(OutputStatus.ERROR_OUTPUT_ABORTED)

        assertThat(callbackInvoked.value).isTrue()
        assertThat(observedStatus.value).isEqualTo(OutputStatus.ERROR_OUTPUT_ABORTED)
        assertThat(frameCapture.status).isEqualTo(OutputStatus.UNAVAILABLE)
        verify(reentrantListener).onFrameComplete()
    }

    @Test
    fun concurrentCompleteWithAddListenerAndClose_completesAllListenersAndClosesFrame() =
        runBlocking {
            val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val executor = Executors.newFixedThreadPool(3)
            try {
                repeat(50) {
                    val frameCapture = captureQueue.enqueue(request1)
                    val testFrame = createTestFrame(listenerScope = callbackScope)
                    val pendingListener: Frame.Listener = mock()
                    val concurrentListener: Frame.Listener = mock()
                    val readyLatch = CountDownLatch(3)
                    val startLatch = CountDownLatch(1)
                    val threadError = atomic<Throwable?>(null)

                    frameCapture.addListener(pendingListener)

                    try {
                        val futures =
                            listOf(
                                executor.submit {
                                    readyLatch.countDown()
                                    check(startLatch.await(5, TimeUnit.SECONDS))
                                    try {
                                        frameCapture.completeWith(testFrame.frameImpl)
                                    } catch (throwable: Throwable) {
                                        threadError.compareAndSet(null, throwable)
                                    }
                                },
                                executor.submit {
                                    readyLatch.countDown()
                                    check(startLatch.await(5, TimeUnit.SECONDS))
                                    try {
                                        frameCapture.addListener(concurrentListener)
                                    } catch (throwable: Throwable) {
                                        threadError.compareAndSet(null, throwable)
                                    }
                                },
                                executor.submit {
                                    readyLatch.countDown()
                                    check(startLatch.await(5, TimeUnit.SECONDS))
                                    try {
                                        frameCapture.close()
                                    } catch (throwable: Throwable) {
                                        threadError.compareAndSet(null, throwable)
                                    }
                                },
                            )

                        assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue()
                        startLatch.countDown()
                        for (future in futures) {
                            future.get(5, TimeUnit.SECONDS)
                        }

                        testFrame.frameState.frameInfoOutput.onOutputComplete(
                            frameNumber,
                            frameTimestamp,
                            1L,
                            frameNumber.value,
                            OutputResult.failure(OutputStatus.UNAVAILABLE),
                        )
                        callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

                        assertThat(threadError.value).isNull()
                        assertThat(frameCapture.status).isEqualTo(OutputStatus.UNAVAILABLE)
                        assertThat(testFrame.frameImpl.frameInfoStatus)
                            .isEqualTo(OutputStatus.UNAVAILABLE)
                        assertThat(testFrame.fakeImage.isClosed).isTrue()
                        verify(pendingListener).onFrameComplete()
                        verify(concurrentListener).onFrameComplete()
                    } finally {
                        startLatch.countDown()
                        frameCapture.close()
                        testFrame.frameImpl.close()
                    }
                }
            } finally {
                executor.shutdownNow()
                callbackScope.cancel()
            }
        }

    private fun createTestFrame(listenerScope: CoroutineScope = testScope): TestFrame {
        val streamId = StreamId(1)
        val outputId = OutputId(1)
        val cameraId = CameraId("0")
        val outputStream =
            StreamGraphImpl.OutputStreamImpl(
                outputId,
                Size(640, 480),
                StreamFormat.YUV_420_888,
                cameraId,
            )
        val cameraStream =
            CameraStream(streamId, listOf(outputStream)).apply { outputStream.stream = this }
        val surface = fakeSurfaces.createFakeSurface()
        val requestMetadata = FakeRequestMetadata(streams = mapOf(streamId to surface))
        val frameState =
            FrameState(
                requestMetadata = requestMetadata,
                frameNumber = frameNumber,
                frameTimestamp = frameTimestamp,
                imageStreams = setOf(cameraStream),
                concurrentImageStreams = emptySet(),
                listenerScope = listenerScope,
            )
        val fakeImage = FakeImage(640, 480, StreamFormat.YUV_420_888.value, frameTimestampNs)
        val outputImage = OutputImage.from(streamId, outputId, fakeImage)
        frameState.imageOutputs
            .first()
            .onOutputComplete(
                frameNumber,
                frameTimestamp,
                1L,
                frameTimestampNs,
                OutputResult.from(outputImage),
            )
        val frameImpl = FrameImpl(frameState)
        return TestFrame(frameState, frameImpl, fakeImage)
    }

    private data class TestFrame(
        val frameState: FrameState,
        val frameImpl: FrameImpl,
        val fakeImage: FakeImage,
    )
}
