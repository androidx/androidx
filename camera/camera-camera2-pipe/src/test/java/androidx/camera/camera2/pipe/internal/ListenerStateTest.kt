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

package androidx.camera.camera2.pipe.internal

import androidx.camera.camera2.pipe.CameraTimestamp
import androidx.camera.camera2.pipe.Frame
import androidx.camera.camera2.pipe.StreamId
import androidx.camera.common.CameraFrameNumber
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.ALL_SDKS])
class ListenerStateTest {
    private val fakeListener =
        object : Frame.Listener {
            val frameStartedCalled = atomic(0)
            val frameInfoAvailableCalled = atomic(0)
            val imageAvailableCalled = atomic(0)
            val frameCompletedCalled = atomic(0)
            val imageAvailableStreams = CopyOnWriteArrayList<StreamId>()
            val events = CopyOnWriteArrayList<String>()

            override fun onFrameStarted(
                frameNumber: CameraFrameNumber,
                frameTimestamp: CameraTimestamp,
            ) {
                events.add("started:enter")
                frameStartedCalled.incrementAndGet()
                events.add("started:exit")
            }

            override fun onFrameInfoAvailable() {
                events.add("frameInfo:enter")
                frameInfoAvailableCalled.incrementAndGet()
                events.add("frameInfo:exit")
            }

            override fun onImageAvailable(streamId: StreamId) {
                events.add("image(${streamId.value}):enter")
                imageAvailableStreams.add(streamId)
                events.add("image(${streamId.value}):exit")
            }

            override fun onImagesAvailable() {
                events.add("images:enter")
                imageAvailableCalled.incrementAndGet()
                events.add("images:exit")
            }

            override fun onFrameComplete() {
                events.add("complete:enter")
                frameCompletedCalled.incrementAndGet()
                events.add("complete:exit")
            }
        }

    private val testFrameNumber = CameraFrameNumber(100)
    private val testTimestamp = CameraTimestamp(123456789)
    private val testStreamId = StreamId(1)
    private val testStreamId2 = StreamId(2)
    private val testScope = TestScope()

    private lateinit var listenerState: ListenerState

    @Before
    fun setUp() {
        listenerState = ListenerState(fakeListener, testScope)
    }

    @Test
    fun invokeOnStarted_dispatchesAsynchronously() = testScope.runTest {
        listenerState.invokeOnStarted(testFrameNumber, testTimestamp)

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(0)

        advanceUntilIdle()
        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
    }

    @Test
    fun invokeOnStarted_callMultipleTimes_callsOnFrameStartedOnce() = testScope.runTest {
        listenerState.invokeOnStarted(testFrameNumber, testTimestamp)
        listenerState.invokeOnStarted(testFrameNumber, testTimestamp)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
    }

    @Test
    fun invokeOnImagesAvailable_callsOnImagesAvailableAndOnStarted() = testScope.runTest {
        listenerState.invokeOnImagesAvailable(testFrameNumber, testTimestamp)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(1)
    }

    @Test
    fun invokeOnImagesAvailable_onStartedAlreadyCalled_shouldNotTriggerOnStartedAgain() =
        testScope.runTest {
            listenerState.invokeOnStarted(testFrameNumber, testTimestamp)
            listenerState.invokeOnImagesAvailable(testFrameNumber, testTimestamp)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        }

    @Test
    fun invokeOnFrameInfoAvailable_callsOnFrameInfoAvailableAndOnStarted() = testScope.runTest {
        listenerState.invokeOnFrameInfoAvailable(testFrameNumber, testTimestamp)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(0)
    }

    @Test
    fun invokeOnFrameInfoAvailable_onStartedAlreadyCalled_doesNotInvokeOnStartedAgain() =
        testScope.runTest {
            listenerState.invokeOnStarted(testFrameNumber, testTimestamp)
            listenerState.invokeOnFrameInfoAvailable(testFrameNumber, testTimestamp)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        }

    @Test
    fun invokeOnFrameComplete_callsAllPrecedingCallbacks() = testScope.runTest {
        listenerState.invokeOnFrameComplete(testFrameNumber, testTimestamp)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(1)
        assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
    }

    @Test
    fun invokeOnFrameComplete_onImagesAlreadyCalled_allCallbacksGetCalledOnce() =
        testScope.runTest {
            listenerState.invokeOnImagesAvailable(testFrameNumber, testTimestamp)
            listenerState.invokeOnFrameComplete(testFrameNumber, testTimestamp)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
        }

    @Test
    fun invokeOnFrameComplete_onFrameInfoAlreadyCalled_allCallbacksGetCalledOnce() =
        testScope.runTest {
            listenerState.invokeOnFrameInfoAvailable(testFrameNumber, testTimestamp)
            listenerState.invokeOnFrameComplete(testFrameNumber, testTimestamp)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)
        }

    @Test
    fun concurrentInvokes_ensureCallbacksCalledOnceAndInOrder() = runBlocking {
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val concurrentListenerState = ListenerState(fakeListener, callbackScope)
        try {
            val numCoroutines = 100

            val jobs =
                List(numCoroutines) {
                    launch(Dispatchers.Default) {
                        when (it % 4) {
                            0 ->
                                concurrentListenerState.invokeOnStarted(
                                    testFrameNumber,
                                    testTimestamp,
                                )
                            1 ->
                                concurrentListenerState.invokeOnImagesAvailable(
                                    testFrameNumber,
                                    testTimestamp,
                                )
                            2 ->
                                concurrentListenerState.invokeOnFrameInfoAvailable(
                                    testFrameNumber,
                                    testTimestamp,
                                )
                            3 ->
                                concurrentListenerState.invokeOnFrameComplete(
                                    testFrameNumber,
                                    testTimestamp,
                                )
                        }
                    }
                }
            jobs.joinAll()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameInfoAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.imageAvailableCalled.value).isEqualTo(1)
            assertThat(fakeListener.frameCompletedCalled.value).isEqualTo(1)

            val events = fakeListener.events.toList()
            assertThat(events).hasSize(8)
            assertThat(events.subList(0, 2))
                .containsExactly("started:enter", "started:exit")
                .inOrder()
            assertThat(events.subList(6, 8))
                .containsExactly("complete:enter", "complete:exit")
                .inOrder()
            val middleEvents = events.subList(2, 6)
            assertThat(middleEvents)
                .isAnyOf(
                    listOf("frameInfo:enter", "frameInfo:exit", "images:enter", "images:exit"),
                    listOf("images:enter", "images:exit", "frameInfo:enter", "frameInfo:exit"),
                )
        } finally {
            callbackScope.cancel()
        }
    }

    @Test
    fun invokeOnFrameComplete_waitsForInProgressOnFrameInfoAvailable() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val enteredFrameInfo = CountDownLatch(1)
        val allowFrameInfoFinish = CountDownLatch(1)
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val barrierState =
            ListenerState(
                object : Frame.Listener {
                    override fun onFrameStarted(
                        frameNumber: CameraFrameNumber,
                        frameTimestamp: CameraTimestamp,
                    ) {
                        events.add("started:enter")
                        events.add("started:exit")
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
                },
                callbackScope,
            )

        try {
            barrierState.invokeOnFrameInfoAvailable(testFrameNumber, testTimestamp)
            assertThat(enteredFrameInfo.await(5, TimeUnit.SECONDS)).isTrue()

            // Invoking onFrameComplete returns without blocking the caller while queuing behind
            // the in-progress onFrameInfoAvailable callback.
            barrierState.invokeOnFrameComplete(testFrameNumber, testTimestamp)
            assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                .isEqualTo(2)
            assertThat(events).doesNotContain("complete:enter")

            allowFrameInfoFinish.countDown()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
        } finally {
            allowFrameInfoFinish.countDown()
            callbackScope.cancel()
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
    fun invokeOnFrameComplete_waitsForInProgressOnImagesAvailable() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val enteredImages = CountDownLatch(1)
        val allowImagesFinish = CountDownLatch(1)
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val barrierState =
            ListenerState(
                object : Frame.Listener {
                    override fun onFrameStarted(
                        frameNumber: CameraFrameNumber,
                        frameTimestamp: CameraTimestamp,
                    ) {
                        events.add("started:enter")
                        events.add("started:exit")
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
                },
                callbackScope,
            )

        try {
            barrierState.invokeOnImagesAvailable(testFrameNumber, testTimestamp)
            assertThat(enteredImages.await(5, TimeUnit.SECONDS)).isTrue()

            barrierState.invokeOnFrameComplete(testFrameNumber, testTimestamp)
            assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                .isEqualTo(2)
            assertThat(events).doesNotContain("complete:enter")

            allowImagesFinish.countDown()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
        } finally {
            allowImagesFinish.countDown()
            callbackScope.cancel()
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
    fun invokeOnFrameInfoAvailable_waitsForInProgressOnFrameStarted() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val enteredStarted = CountDownLatch(1)
        val allowStartedFinish = CountDownLatch(1)
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val barrierState =
            ListenerState(
                object : Frame.Listener {
                    override fun onFrameStarted(
                        frameNumber: CameraFrameNumber,
                        frameTimestamp: CameraTimestamp,
                    ) {
                        events.add("started:enter")
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                        events.add("started:exit")
                    }

                    override fun onFrameInfoAvailable() {
                        events.add("frameInfo:enter")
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
                },
                callbackScope,
            )

        try {
            barrierState.invokeOnStarted(testFrameNumber, testTimestamp)
            assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

            barrierState.invokeOnFrameInfoAvailable(testFrameNumber, testTimestamp)
            assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                .isEqualTo(2)
            assertThat(events).doesNotContain("frameInfo:enter")

            allowStartedFinish.countDown()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
        } finally {
            allowStartedFinish.countDown()
            callbackScope.cancel()
        }

        assertThat(events)
            .containsExactly("started:enter", "started:exit", "frameInfo:enter", "frameInfo:exit")
            .inOrder()
    }

    @Test
    fun invokeOnImagesAvailable_waitsForInProgressOnFrameStarted() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val enteredStarted = CountDownLatch(1)
        val allowStartedFinish = CountDownLatch(1)
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val barrierState =
            ListenerState(
                object : Frame.Listener {
                    override fun onFrameStarted(
                        frameNumber: CameraFrameNumber,
                        frameTimestamp: CameraTimestamp,
                    ) {
                        events.add("started:enter")
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                        events.add("started:exit")
                    }

                    override fun onFrameInfoAvailable() {
                        events.add("frameInfo:enter")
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
                },
                callbackScope,
            )

        try {
            barrierState.invokeOnStarted(testFrameNumber, testTimestamp)
            assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

            barrierState.invokeOnImagesAvailable(testFrameNumber, testTimestamp)
            assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                .isEqualTo(2)
            assertThat(events).doesNotContain("images:enter")

            allowStartedFinish.countDown()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
        } finally {
            allowStartedFinish.countDown()
            callbackScope.cancel()
        }

        assertThat(events)
            .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
            .inOrder()
    }

    @Test
    fun invokeOnImageAvailable_callsOnStartedBeforeOnImageAvailable() = testScope.runTest {
        listenerState.invokeOnImageAvailable(testFrameNumber, testTimestamp, testStreamId)
        advanceUntilIdle()

        assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
        assertThat(fakeListener.imageAvailableStreams).containsExactly(testStreamId)
        assertThat(fakeListener.events)
            .containsExactly(
                "started:enter",
                "started:exit",
                "image(${testStreamId.value}):enter",
                "image(${testStreamId.value}):exit",
            )
            .inOrder()
    }

    @Test
    fun invokeOnImageAvailable_onStartedAlreadyCalled_doesNotInvokeOnStartedAgain() =
        testScope.runTest {
            listenerState.invokeOnStarted(testFrameNumber, testTimestamp)
            listenerState.invokeOnImageAvailable(testFrameNumber, testTimestamp, testStreamId)
            listenerState.invokeOnImageAvailable(testFrameNumber, testTimestamp, testStreamId2)
            advanceUntilIdle()

            assertThat(fakeListener.frameStartedCalled.value).isEqualTo(1)
            assertThat(fakeListener.imageAvailableStreams)
                .containsExactly(testStreamId, testStreamId2)
                .inOrder()
            assertThat(fakeListener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
                    "image(${testStreamId2.value}):enter",
                    "image(${testStreamId2.value}):exit",
                )
                .inOrder()
        }

    @Test
    fun invokeOnImageAvailable_waitsForInProgressOnFrameStarted() = runBlocking {
        val events = CopyOnWriteArrayList<String>()
        val enteredStarted = CountDownLatch(1)
        val allowStartedFinish = CountDownLatch(1)
        val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val barrierState =
            ListenerState(
                object : Frame.Listener {
                    override fun onFrameStarted(
                        frameNumber: CameraFrameNumber,
                        frameTimestamp: CameraTimestamp,
                    ) {
                        events.add("started:enter")
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                        events.add("started:exit")
                    }

                    override fun onFrameInfoAvailable() {
                        events.add("frameInfo:enter")
                        events.add("frameInfo:exit")
                    }

                    override fun onImageAvailable(streamId: StreamId) {
                        events.add("image(${streamId.value}):enter")
                        events.add("image(${streamId.value}):exit")
                    }

                    override fun onImagesAvailable() {
                        events.add("images:enter")
                        events.add("images:exit")
                    }

                    override fun onFrameComplete() {
                        events.add("complete:enter")
                        events.add("complete:exit")
                    }
                },
                callbackScope,
            )

        try {
            barrierState.invokeOnStarted(testFrameNumber, testTimestamp)
            assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

            barrierState.invokeOnImageAvailable(testFrameNumber, testTimestamp, testStreamId)
            assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                .isEqualTo(2)
            assertThat(events).doesNotContain("image(${testStreamId.value}):enter")

            allowStartedFinish.countDown()
            callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
        } finally {
            allowStartedFinish.countDown()
            callbackScope.cancel()
        }

        assertThat(events)
            .containsExactly(
                "started:enter",
                "started:exit",
                "image(${testStreamId.value}):enter",
                "image(${testStreamId.value}):exit",
            )
            .inOrder()
    }
}
