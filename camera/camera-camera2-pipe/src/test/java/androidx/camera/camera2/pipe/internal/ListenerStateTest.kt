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
    private val testFrameNumber = CameraFrameNumber(100)
    private val testTimestamp = CameraTimestamp(123456789)
    private val testStreamId = StreamId(1)
    private val testStreamId2 = StreamId(2)
    private val testScope = TestScope()

    private lateinit var recordingListener: RecordingFrameListener

    @Before
    fun setUp() {
        recordingListener = RecordingFrameListener()
    }

    @Test
    fun invokeOnStarted_dispatchesAsynchronously() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnStarted()

        assertThat(recordingListener.frameStartedCount).isEqualTo(0)

        advanceUntilIdle()
        assertThat(recordingListener.frameStartedCount).isEqualTo(1)
        assertThat(recordingListener.receivedFrameNumber).isEqualTo(testFrameNumber)
        assertThat(recordingListener.receivedFrameTimestamp).isEqualTo(testTimestamp)
    }

    @Test
    fun invokeOnStarted_callMultipleTimes_callsOnFrameStartedOnceWithFrameMetadata() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnStarted()
            listenerState.invokeOnStarted()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.receivedFrameNumber).isEqualTo(testFrameNumber)
            assertThat(recordingListener.receivedFrameTimestamp).isEqualTo(testTimestamp)
            assertThat(recordingListener.events)
                .containsExactly("started:enter", "started:exit")
                .inOrder()
        }

    @Test
    fun invokeOnImagesAvailable_callsOnStartedBeforeOnImagesAvailable() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnImagesAvailable()
        listenerState.invokeOnImagesAvailable()
        advanceUntilIdle()

        assertThat(recordingListener.frameStartedCount).isEqualTo(1)
        assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
        assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(0)
        assertThat(recordingListener.frameCompleteCount).isEqualTo(0)
        assertThat(recordingListener.events)
            .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
            .inOrder()
    }

    @Test
    fun invokeOnImagesAvailable_onStartedAlreadyCalled_doesNotInvokeOnStartedAgain() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnStarted()
            listenerState.invokeOnImagesAvailable()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
            assertThat(recordingListener.events)
                .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
                .inOrder()
        }

    @Test
    fun invokeOnFrameInfoAvailable_callsOnStartedBeforeOnFrameInfoAvailable() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnFrameInfoAvailable()
        listenerState.invokeOnFrameInfoAvailable()
        advanceUntilIdle()

        assertThat(recordingListener.frameStartedCount).isEqualTo(1)
        assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
        assertThat(recordingListener.imagesAvailableCount).isEqualTo(0)
        assertThat(recordingListener.frameCompleteCount).isEqualTo(0)
        assertThat(recordingListener.events)
            .containsExactly("started:enter", "started:exit", "frameInfo:enter", "frameInfo:exit")
            .inOrder()
    }

    @Test
    fun invokeOnFrameInfoAvailable_onStartedAlreadyCalled_doesNotInvokeOnStartedAgain() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnStarted()
            listenerState.invokeOnFrameInfoAvailable()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
            assertThat(recordingListener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "frameInfo:enter",
                    "frameInfo:exit",
                )
                .inOrder()
        }

    @Test
    fun invokeOnFrameComplete_callsAllPrecedingCallbacksOnceInOrder() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnFrameComplete()
        listenerState.invokeOnFrameComplete()
        advanceUntilIdle()

        assertThat(recordingListener.frameStartedCount).isEqualTo(1)
        assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
        assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
        assertThat(recordingListener.frameCompleteCount).isEqualTo(1)
        assertThat(recordingListener.overlapDetected).isFalse()
        assertThat(recordingListener.events)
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
    fun sequentialDrainCycles_preservesStateAcrossCyclesWithoutRepeatingCallbacks() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)

            listenerState.invokeOnStarted()
            advanceUntilIdle()
            listenerState.invokeOnImageAvailable(testStreamId)
            advanceUntilIdle()
            listenerState.invokeOnFrameInfoAvailable()
            advanceUntilIdle()
            listenerState.invokeOnImagesAvailable()
            advanceUntilIdle()
            listenerState.invokeOnImageAvailable(testStreamId2)
            advanceUntilIdle()
            listenerState.invokeOnFrameComplete()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.imageAvailableStreams).containsExactly(testStreamId)
            assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
            assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
            assertThat(recordingListener.frameCompleteCount).isEqualTo(1)
            assertThat(recordingListener.overlapDetected).isFalse()
            assertThat(recordingListener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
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
    fun invokeOnFrameComplete_onImagesAlreadyCalled_allCallbacksCalledOnceInOrder() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnImagesAvailable()
            listenerState.invokeOnFrameComplete()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
            assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
            assertThat(recordingListener.frameCompleteCount).isEqualTo(1)
            assertThat(recordingListener.events)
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
    fun invokeOnFrameComplete_onFrameInfoAlreadyCalled_allCallbacksCalledOnceInOrder() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnFrameInfoAvailable()
            listenerState.invokeOnFrameComplete()
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.frameInfoAvailableCount).isEqualTo(1)
            assertThat(recordingListener.imagesAvailableCount).isEqualTo(1)
            assertThat(recordingListener.frameCompleteCount).isEqualTo(1)
            assertThat(recordingListener.events)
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
    fun invokeOnImageAvailable_callsOnStartedBeforeOnImageAvailable() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnImageAvailable(testStreamId)
        advanceUntilIdle()

        assertThat(recordingListener.frameStartedCount).isEqualTo(1)
        assertThat(recordingListener.imageAvailableStreams).containsExactly(testStreamId)
        assertThat(recordingListener.events)
            .containsExactly(
                "started:enter",
                "started:exit",
                "image(${testStreamId.value}):enter",
                "image(${testStreamId.value}):exit",
            )
            .inOrder()
    }

    @Test
    fun invokeOnImageAvailable_onStartedAlreadyCalled_preservesStreamOrderWithoutRepeatingStart() =
        testScope.runTest {
            val listenerState =
                ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
            listenerState.invokeOnStarted()
            listenerState.invokeOnImageAvailable(testStreamId)
            listenerState.invokeOnImageAvailable(testStreamId2)
            advanceUntilIdle()

            assertThat(recordingListener.frameStartedCount).isEqualTo(1)
            assertThat(recordingListener.imageAvailableStreams)
                .containsExactly(testStreamId, testStreamId2)
                .inOrder()
            assertThat(recordingListener.events)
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
    fun invokeOnImageAvailable_afterOnImagesAvailable_isIgnored() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnImagesAvailable()
        listenerState.invokeOnImageAvailable(testStreamId)
        advanceUntilIdle()

        assertThat(recordingListener.imageAvailableStreams).isEmpty()
        assertThat(recordingListener.events)
            .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
            .inOrder()
    }

    @Test
    fun invokeOnImageAvailable_afterOnFrameComplete_isIgnored() = testScope.runTest {
        val listenerState =
            ListenerState(recordingListener, testFrameNumber, testTimestamp, testScope)
        listenerState.invokeOnFrameComplete()
        listenerState.invokeOnImageAvailable(testStreamId)
        advanceUntilIdle()

        assertThat(recordingListener.imageAvailableStreams).isEmpty()
        assertThat(recordingListener.events)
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
    fun invokeOnFrameComplete_whileOnFrameStartedInProgress_returnsWithoutBlockingAndRunsAfter() =
        withCallbackScope { callbackScope ->
            val enteredStarted = CountDownLatch(1)
            val allowStartedFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnStarted()
                assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

                // Returns immediately without blocking while coalescing onto the active drain
                // coroutine.
                barrierState.invokeOnFrameComplete()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("complete:enter")
                assertThat(listener.overlapDetected).isFalse()

                allowStartedFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowStartedFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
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
    fun invokeOnFrameComplete_whileOnFrameInfoInProgress_returnsWithoutBlockingAndRunsAfter() =
        withCallbackScope { callbackScope ->
            val enteredFrameInfo = CountDownLatch(1)
            val allowFrameInfoFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onFrameInfoHook = {
                        enteredFrameInfo.countDown()
                        check(allowFrameInfoFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnFrameInfoAvailable()
                assertThat(enteredFrameInfo.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnFrameComplete()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("complete:enter")
                assertThat(listener.overlapDetected).isFalse()

                allowFrameInfoFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowFrameInfoFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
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
    fun invokeOnFrameComplete_whileOnImagesInProgress_returnsWithoutBlockingAndRunsAfter() =
        withCallbackScope { callbackScope ->
            val enteredImages = CountDownLatch(1)
            val allowImagesFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onImagesHook = {
                        enteredImages.countDown()
                        check(allowImagesFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnImagesAvailable()
                assertThat(enteredImages.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnFrameComplete()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("complete:enter")
                assertThat(listener.overlapDetected).isFalse()

                allowImagesFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowImagesFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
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
    fun invokeOnFrameInfoAvailable_whileOnFrameStartedInProgress_waitsForStartedToReturn() =
        withCallbackScope { callbackScope ->
            val enteredStarted = CountDownLatch(1)
            val allowStartedFinish = CountDownLatch(1)
            val frameInfoFinished = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                    },
                    onCallbackExited = { eventName ->
                        if (eventName == "frameInfo") {
                            frameInfoFinished.countDown()
                        }
                    },
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnStarted()
                assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnFrameInfoAvailable()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("frameInfo:enter")

                allowStartedFinish.countDown()
                assertThat(frameInfoFinished.await(5, TimeUnit.SECONDS)).isTrue()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(0)
            } finally {
                allowStartedFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "frameInfo:enter",
                    "frameInfo:exit",
                )
                .inOrder()
        }

    @Test
    fun invokeOnImagesAvailable_whileOnFrameStartedInProgress_waitsForStartedToReturn() =
        withCallbackScope { callbackScope ->
            val enteredStarted = CountDownLatch(1)
            val allowStartedFinish = CountDownLatch(1)
            val imagesFinished = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                    },
                    onCallbackExited = { eventName ->
                        if (eventName == "images") {
                            imagesFinished.countDown()
                        }
                    },
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnStarted()
                assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnImagesAvailable()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("images:enter")

                allowStartedFinish.countDown()
                assertThat(imagesFinished.await(5, TimeUnit.SECONDS)).isTrue()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(0)
            } finally {
                allowStartedFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
                .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
                .inOrder()
        }

    @Test
    fun invokeOnImageAvailable_whileOnFrameStartedInProgress_runsAfterStartedAndBeforeImages() =
        withCallbackScope { callbackScope ->
            val enteredStarted = CountDownLatch(1)
            val allowStartedFinish = CountDownLatch(1)
            val imagesFinished = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        enteredStarted.countDown()
                        check(allowStartedFinish.await(5, TimeUnit.SECONDS))
                    },
                    onCallbackExited = { eventName ->
                        if (eventName == "images") {
                            imagesFinished.countDown()
                        }
                    },
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnStarted()
                assertThat(enteredStarted.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnImageAvailable(testStreamId)
                barrierState.invokeOnImagesAvailable()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("image(${testStreamId.value}):enter")
                assertThat(listener.events).doesNotContain("images:enter")

                allowStartedFinish.countDown()
                assertThat(imagesFinished.await(5, TimeUnit.SECONDS)).isTrue()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(0)
            } finally {
                allowStartedFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
                    "images:enter",
                    "images:exit",
                )
                .inOrder()
        }

    @Test
    fun invokeOnImageAvailable_whileOnFrameInfoInProgress_runsBeforeSubsequentImagesAndComplete() =
        withCallbackScope { callbackScope ->
            val enteredFrameInfo = CountDownLatch(1)
            val allowFrameInfoFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onFrameInfoHook = {
                        enteredFrameInfo.countDown()
                        check(allowFrameInfoFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnFrameInfoAvailable()
                assertThat(enteredFrameInfo.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnImageAvailable(testStreamId)
                barrierState.invokeOnFrameComplete()
                assertThat(callbackScope.coroutineContext[Job]!!.children.count { it.isActive })
                    .isEqualTo(1)
                assertThat(listener.events).doesNotContain("image(${testStreamId.value}):enter")

                allowFrameInfoFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowFrameInfoFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "frameInfo:enter",
                    "frameInfo:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
                    "images:enter",
                    "images:exit",
                    "complete:enter",
                    "complete:exit",
                )
                .inOrder()
        }

    @Test
    fun invokeOnImageAvailable_whileOnFrameCompleteInProgress_isIgnored() =
        withCallbackScope { callbackScope ->
            val enteredFrameInfo = CountDownLatch(1)
            val allowFrameInfoFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onFrameInfoHook = {
                        enteredFrameInfo.countDown()
                        check(allowFrameInfoFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnFrameComplete()
                assertThat(enteredFrameInfo.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnImageAvailable(testStreamId)

                allowFrameInfoFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowFrameInfoFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.imageAvailableStreams).isEmpty()
            assertThat(listener.events)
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
    fun invokeOnImageAvailable_whileOnImagesInProgress_doesNotFireAfterOnImagesAvailable() =
        withCallbackScope { callbackScope ->
            val enteredImages = CountDownLatch(1)
            val allowImagesFinish = CountDownLatch(1)
            val listener =
                RecordingFrameListener(
                    onImagesHook = {
                        enteredImages.countDown()
                        check(allowImagesFinish.await(5, TimeUnit.SECONDS))
                    }
                )
            val barrierState =
                ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)

            try {
                barrierState.invokeOnImagesAvailable()
                assertThat(enteredImages.await(5, TimeUnit.SECONDS)).isTrue()

                barrierState.invokeOnImageAvailable(testStreamId)
                barrierState.invokeOnFrameComplete()

                allowImagesFinish.countDown()
                callbackScope.coroutineContext[Job]!!.children.toList().joinAll()
            } finally {
                allowImagesFinish.countDown()
            }

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.imageAvailableStreams).isEmpty()
            assertThat(listener.events)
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
    fun sameThreadReentrancy_invokeOnFrameCompleteInsideOnStarted_runsAfterOnStartedReturns() =
        testScope.runTest {
            lateinit var reentrantState: ListenerState
            val listener =
                RecordingFrameListener(onStartedHook = { reentrantState.invokeOnFrameComplete() })
            reentrantState = ListenerState(listener, testFrameNumber, testTimestamp, testScope)

            reentrantState.invokeOnStarted()
            advanceUntilIdle()

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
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
    fun sameThreadReentrancy_invokeImageThenImagesInsideOnStarted_deliversImageBeforeImages() =
        testScope.runTest {
            lateinit var reentrantState: ListenerState
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        reentrantState.invokeOnImageAvailable(testStreamId)
                        reentrantState.invokeOnImagesAvailable()
                    }
                )
            reentrantState = ListenerState(listener, testFrameNumber, testTimestamp, testScope)

            reentrantState.invokeOnStarted()
            advanceUntilIdle()

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
                    "images:enter",
                    "images:exit",
                )
                .inOrder()
        }

    @Test
    fun sameThreadReentrancy_invokeImagesThenImageInsideOnStarted_dropsLateImage() =
        testScope.runTest {
            lateinit var reentrantState: ListenerState
            val listener =
                RecordingFrameListener(
                    onStartedHook = {
                        reentrantState.invokeOnImagesAvailable()
                        reentrantState.invokeOnImageAvailable(testStreamId)
                    }
                )
            reentrantState = ListenerState(listener, testFrameNumber, testTimestamp, testScope)

            reentrantState.invokeOnStarted()
            advanceUntilIdle()

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.imageAvailableStreams).isEmpty()
            assertThat(listener.events)
                .containsExactly("started:enter", "started:exit", "images:enter", "images:exit")
                .inOrder()
        }

    @Test
    fun sameThreadReentrancy_invokeImageAndCompleteInsideOnImage_preservesStrictOrder() =
        testScope.runTest {
            lateinit var reentrantState: ListenerState
            val listener =
                RecordingFrameListener(
                    onImageHook = { streamId ->
                        if (streamId == testStreamId) {
                            reentrantState.invokeOnImageAvailable(testStreamId2)
                            reentrantState.invokeOnFrameComplete()
                        }
                    }
                )
            reentrantState = ListenerState(listener, testFrameNumber, testTimestamp, testScope)

            reentrantState.invokeOnImageAvailable(testStreamId)
            advanceUntilIdle()

            assertThat(listener.overlapDetected).isFalse()
            assertThat(listener.imageAvailableStreams)
                .containsExactly(testStreamId, testStreamId2)
                .inOrder()
            assertThat(listener.events)
                .containsExactly(
                    "started:enter",
                    "started:exit",
                    "image(${testStreamId.value}):enter",
                    "image(${testStreamId.value}):exit",
                    "image(${testStreamId2.value}):enter",
                    "image(${testStreamId2.value}):exit",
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
    fun concurrentStress_preservesStrictOrderingNonOverlapAndAtMostOnce() =
        withCallbackScope(threadCount = 4) { callbackScope ->
            val workerCount = 8
            val workerExecutor = Executors.newFixedThreadPool(workerCount)
            try {
                repeat(50) { iteration ->
                    val listener = RecordingFrameListener()
                    val concurrentState =
                        ListenerState(listener, testFrameNumber, testTimestamp, callbackScope)
                    val readyLatch = CountDownLatch(workerCount)
                    val startGate = CountDownLatch(1)

                    val actions =
                        listOf<() -> Unit>(
                            { concurrentState.invokeOnStarted() },
                            { concurrentState.invokeOnStarted() },
                            { concurrentState.invokeOnImageAvailable(testStreamId) },
                            { concurrentState.invokeOnImageAvailable(testStreamId2) },
                            { concurrentState.invokeOnFrameInfoAvailable() },
                            { concurrentState.invokeOnImagesAvailable() },
                            { concurrentState.invokeOnFrameComplete() },
                            { concurrentState.invokeOnFrameComplete() },
                        )

                    // Rotate task submission order across iterations to exercise different
                    // schedules.
                    val futures =
                        List(workerCount) { index ->
                            val action = actions[(index + iteration) % workerCount]
                            workerExecutor.submit {
                                readyLatch.countDown()
                                check(startGate.await(5, TimeUnit.SECONDS))
                                action()
                            }
                        }

                    assertThat(readyLatch.await(5, TimeUnit.SECONDS)).isTrue()
                    startGate.countDown()
                    for (future in futures) {
                        future.get(5, TimeUnit.SECONDS)
                    }
                    callbackScope.coroutineContext[Job]!!.children.toList().joinAll()

                    assertThat(listener.overlapDetected).isFalse()
                    assertThat(listener.frameStartedCount).isEqualTo(1)
                    assertThat(listener.frameInfoAvailableCount).isEqualTo(1)
                    assertThat(listener.imagesAvailableCount).isEqualTo(1)
                    assertThat(listener.frameCompleteCount).isEqualTo(1)

                    val events = listener.events
                    assertThat(events.size % 2).isEqualTo(0)
                    for (index in events.indices step 2) {
                        val enterEvent = events[index]
                        val exitEvent = events[index + 1]
                        assertThat(enterEvent).endsWith(":enter")
                        assertThat(exitEvent).isEqualTo(enterEvent.removeSuffix(":enter") + ":exit")
                    }

                    assertThat(events.first()).isEqualTo("started:enter")
                    assertThat(events.last()).isEqualTo("complete:exit")

                    val startedExitIndex = events.indexOf("started:exit")
                    val frameInfoExitIndex = events.indexOf("frameInfo:exit")
                    val imagesEnterIndex = events.indexOf("images:enter")
                    val imagesExitIndex = events.indexOf("images:exit")
                    val completeEnterIndex = events.indexOf("complete:enter")

                    assertThat(frameInfoExitIndex).isLessThan(completeEnterIndex)
                    assertThat(imagesExitIndex).isLessThan(completeEnterIndex)

                    for (index in events.indices) {
                        if (
                            events[index].startsWith("image(") && events[index].endsWith(":enter")
                        ) {
                            assertThat(index).isGreaterThan(startedExitIndex)
                            assertThat(index).isLessThan(imagesEnterIndex)
                            assertThat(index).isLessThan(completeEnterIndex)
                        }
                    }
                }
            } finally {
                workerExecutor.shutdownNow()
            }
        }

    /** Runs [block] with a dedicated multi-threaded [CoroutineScope], cleaning up afterward. */
    private fun withCallbackScope(
        threadCount: Int = 2,
        block: suspend (CoroutineScope) -> Unit,
    ): Unit = runBlocking {
        val callbackExecutor = Executors.newFixedThreadPool(threadCount)
        val callbackScope =
            CoroutineScope(SupervisorJob() + callbackExecutor.asCoroutineDispatcher())
        try {
            block(callbackScope)
        } finally {
            callbackScope.cancel()
            callbackExecutor.shutdownNow()
        }
    }

    /**
     * Stateful [Frame.Listener] test helper that tracks enter/exit ordering, detects concurrent
     * overlapping execution across threads, and supports test hooks for barriers and re-entrancy.
     */
    private class RecordingFrameListener(
        private val onStartedHook: () -> Unit = {},
        private val onFrameInfoHook: () -> Unit = {},
        private val onImageHook: (StreamId) -> Unit = {},
        private val onImagesHook: () -> Unit = {},
        private val onCompleteHook: () -> Unit = {},
        private val onCallbackExited: (String) -> Unit = {},
    ) : Frame.Listener {
        /** Number of callbacks currently executing concurrently across all threads. */
        private val activeCallbacks = atomic(0)

        /** Backing flag for [overlapDetected]. */
        private val _overlapDetected = atomic(false)

        /** Backing counter for [frameStartedCount]. */
        private val _frameStartedCount = atomic(0)

        /** Backing counter for [frameInfoAvailableCount]. */
        private val _frameInfoAvailableCount = atomic(0)

        /** Backing counter for [imagesAvailableCount]. */
        private val _imagesAvailableCount = atomic(0)

        /** Backing counter for [frameCompleteCount]. */
        private val _frameCompleteCount = atomic(0)

        /** Backing reference for [receivedFrameNumber]. */
        private val _receivedFrameNumber = atomic<CameraFrameNumber?>(null)

        /** Backing reference for [receivedFrameTimestamp]. */
        private val _receivedFrameTimestamp = atomic<CameraTimestamp?>(null)

        /** Backing list for [imageAvailableStreams]. */
        private val _imageAvailableStreams = CopyOnWriteArrayList<StreamId>()

        /** Backing list for [events]. */
        private val _events = CopyOnWriteArrayList<String>()

        /** Whether two callbacks were ever observed executing concurrently. */
        val overlapDetected: Boolean
            get() = _overlapDetected.value

        /** Number of times [onFrameStarted] was invoked. */
        val frameStartedCount: Int
            get() = _frameStartedCount.value

        /** Number of times [onFrameInfoAvailable] was invoked. */
        val frameInfoAvailableCount: Int
            get() = _frameInfoAvailableCount.value

        /** Number of times [onImagesAvailable] was invoked. */
        val imagesAvailableCount: Int
            get() = _imagesAvailableCount.value

        /** Number of times [onFrameComplete] was invoked. */
        val frameCompleteCount: Int
            get() = _frameCompleteCount.value

        /** Most recent [CameraFrameNumber] delivered to [onFrameStarted]. */
        val receivedFrameNumber: CameraFrameNumber?
            get() = _receivedFrameNumber.value

        /** Most recent [CameraTimestamp] delivered to [onFrameStarted]. */
        val receivedFrameTimestamp: CameraTimestamp?
            get() = _receivedFrameTimestamp.value

        /** Ordered list of [StreamId]s delivered to [onImageAvailable]. */
        val imageAvailableStreams: List<StreamId>
            get() = _imageAvailableStreams.toList()

        /** Ordered enter/exit trace of all callback invocations. */
        val events: List<String>
            get() = _events.toList()

        override fun onFrameStarted(
            frameNumber: CameraFrameNumber,
            frameTimestamp: CameraTimestamp,
        ) {
            recordCallback("started") {
                _receivedFrameNumber.value = frameNumber
                _receivedFrameTimestamp.value = frameTimestamp
                _frameStartedCount.incrementAndGet()
                onStartedHook()
            }
        }

        override fun onFrameInfoAvailable() {
            recordCallback("frameInfo") {
                _frameInfoAvailableCount.incrementAndGet()
                onFrameInfoHook()
            }
        }

        override fun onImageAvailable(streamId: StreamId) {
            recordCallback("image(${streamId.value})") {
                _imageAvailableStreams.add(streamId)
                onImageHook(streamId)
            }
        }

        override fun onImagesAvailable() {
            recordCallback("images") {
                _imagesAvailableCount.incrementAndGet()
                onImagesHook()
            }
        }

        override fun onFrameComplete() {
            recordCallback("complete") {
                _frameCompleteCount.incrementAndGet()
                onCompleteHook()
            }
        }

        private inline fun recordCallback(name: String, block: () -> Unit) {
            if (activeCallbacks.incrementAndGet() > 1) {
                _overlapDetected.value = true
            }
            _events.add("$name:enter")
            try {
                block()
            } finally {
                _events.add("$name:exit")
                activeCallbacks.decrementAndGet()
                onCallbackExited(name)
            }
        }
    }
}
