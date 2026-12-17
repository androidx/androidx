/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.authoring.internal

import android.graphics.Matrix
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import androidx.ink.authoring.ExperimentalInkLatencyDataApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.latency.LatencyData
import androidx.ink.authoring.latency.latencyDataEqual
import androidx.ink.brush.ExperimentalInkBarrelTwistApi
import androidx.ink.brush.InputToolType
import androidx.ink.geometry.ImmutableBox
import androidx.ink.geometry.MutableBox
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.test.annotation.UiThreadTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.fail
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unit tests for [InProgressStrokesManager].
 *
 * In production, there are two threads: the UI thread and the render thread. Client calls to
 * [InProgressStrokesManager] happen on the UI thread. The manager interacts through the lower-level
 * rendering system via the [InProgressStrokesRenderHelper], which makes callbacks into the manager
 * on the render thread.
 *
 * In contrast, in these tests we have just one thread: the one that each test runs in. So the test
 * setup functions configure the manager and the render helper to work on that single thread, either
 * by running async requests synchronously, or by queueing those async requests for the test code to
 * run at a specific time of the test.
 */
@OptIn(ExperimentalInkLatencyDataApi::class, ExperimentalInkBarrelTwistApi::class)
@RunWith(AndroidJUnit4::class)
@SmallTest
@UiThreadTest
@SdkSuppress(
    minSdkVersion = Build.VERSION_CODES.N, // Mockito expects Java Stream
    maxSdkVersion = Build.VERSION_CODES.TIRAMISU, // Mockito crash on Jetpack API 34 emulator
)
internal class InProgressStrokesManagerTest {

    /**
     * Returns an [InProgressStrokesManager] instance that runs callbacks synchronously on the
     * test's single thread.
     */
    private fun makeSyncManagerAndHelper(
        latencyDataRecorder: LatencyDataRecorder,
        clock: FakeClock,
        inProgressStrokePool: FakeInProgressStrokePool = FakeInProgressStrokePool(),
        contentsPreservedBetweenDraws: Boolean = true,
    ): Pair<
        InProgressStrokesManager<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        FakeRenderHelper,
    > {
        val renderHelper =
            FakeRenderHelper(
                clock,
                synchronous = true,
                contentsPreservedBetweenDraws = contentsPreservedBetweenDraws,
            )
        val manager =
            InProgressStrokesManager(
                renderHelper,
                FakeShapeWorkflow(),
                // In production, the manager calls postOnAnimation/postToUiThread from the render
                // thread to
                // run callbacks on the UI thread. However, in these tests, the caller of these will
                // be in
                // the
                // single test thread, and we will just run each callback synchronously.
                postOnAnimation = renderHelper::runSyncOnUiThread,
                postToUiThread = renderHelper::runSyncOnUiThread,
                latencyDataCallback = { data: LatencyData -> latencyDataRecorder.record(data) },
                getSystemElapsedTimeNanos = { clock.getNextTime() },
                inProgressStrokePool = inProgressStrokePool,
            )
        renderHelper.callback = manager
        return Pair(manager, renderHelper)
    }

    /**
     * Creates the [InProgressStrokesManager] under test in a way that can simulate its
     * multi-threaded implementation in a single-threaded test. More complex test scenarios will
     * require this approach.
     *
     * @return
     *     1. The [InProgressStrokesManager].
     *     2. The [AsyncRenderHelper], which can be used to run the render thread to idle.
     *     3. A function to run the UI thread to the next frame.
     */
    private fun makeAsyncManagerAndHelper(
        latencyDataRecorder: LatencyDataRecorder,
        clock: FakeClock,
        inProgressStrokePool: FakeInProgressStrokePool = FakeInProgressStrokePool(),
        canSynchronouslyWaitForFlush: Boolean = true,
    ): Triple<
        InProgressStrokesManager<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        FakeRenderHelper,
        () -> Unit,
    > {
        val renderHelper =
            FakeRenderHelper(clock, canSynchronouslyWaitForFlush = canSynchronouslyWaitForFlush)
        val uiThreadRunnables = mutableListOf<Runnable>()
        val onAnimationRunnables = mutableListOf<Runnable>()
        val runUiThreadToNextFrame: () -> Unit = {
            // Run through next onAnimation.
            if (uiThreadRunnables.isNotEmpty() || onAnimationRunnables.isNotEmpty()) {
                // uiThreadRunnables executing may add more to the list, or to onAnimationRunnables.
                while (uiThreadRunnables.isNotEmpty()) {
                    uiThreadRunnables.removeAt(0).run()
                }
                // Only run the onAnimationRunnables that are currently present, as a newly posted
                // runnable
                // would run at the next onAnimation.
                if (onAnimationRunnables.isNotEmpty()) {
                    val onAnimation = onAnimationRunnables.toList()
                    onAnimationRunnables.clear()
                    onAnimation.forEach(Runnable::run)
                }
            }
        }
        val manager =
            InProgressStrokesManager(
                renderHelper,
                FakeShapeWorkflow(),
                // In production, the manager calls postOnAnimation/postToUiThread from the render
                // thread to
                // run callbacks on the UI thread. However, in these tests, there is only a single
                // test
                // thread, so save the callbacks to run later to simulate the UI thread being
                // scheduled.
                postOnAnimation = { onAnimationRunnables.add(it) },
                postToUiThread = { uiThreadRunnables.add(it) },
                latencyDataCallback = { data: LatencyData -> latencyDataRecorder.record(data) },
                getSystemElapsedTimeNanos = { clock.getNextTime() },
                inProgressStrokePool = inProgressStrokePool,
            )
        renderHelper.callback = manager
        return Triple(manager, renderHelper, runUiThreadToNextFrame)
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForPenDown() {
        val latencyDataRecorder = LatencyDataRecorder()
        // Arbitrary start time; there are no checks for consistency between MotionEvents and the
        // clock.
        val clock = FakeClock(777_000_000L)
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms. Note that LatencyData results will show this as
        // 321_000_000ns.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.START
                        eventAction = LatencyData.EventAction.DOWN
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 321_000_000
                        // The clock ticked once to record this time.
                        strokesViewGetsAction = 777_000_001
                        // And twice more for this one.
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        // And once more for this one.
                        estimatedPixelPresentationTime = 777_000_004
                    }
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForMove() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // We already checked the reported LatencyData in a previous test. The clock ticked once.
        latencyDataRecorder.recordedData.clear()
        // Reset the fake clock, since we only care about latency reports from here onward. The
        // specific
        // time doesn't matter; there are no checks for consistency between MotionEvents and the
        // clock.
        clock.timeNanos = 777_000_000L

        // Now move the pen at t=325ms and t=329ms.
        val moveEvent1 = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        val moveEvent2 = MotionEvent.obtain(321, 329, MotionEvent.ACTION_MOVE, 12f, 22f, 0)

        manager.addToStroke(moveEvent1, moveEvent1.getPointerId(0), inProgressStrokeId, null)
        manager.addToStroke(moveEvent2, moveEvent2.getPointerId(0), inProgressStrokeId, null)

        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 325_000_000
                        // The clock ticked once to record this time.
                        strokesViewGetsAction = 777_000_001
                        // And twice for this one - once on the UI thread and once on the render
                        // thread.
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        // And once more for this one.
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 329_000_000
                        // The clock ticked again to get this time.
                        strokesViewGetsAction = 777_000_005
                        // And twice for this one - once on the UI thread and once on the render
                        // thread.
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_007
                        // And once more for this one.
                        estimatedPixelPresentationTime = 777_000_008
                    },
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForBatchedMove() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // We already checked the reported LatencyData in a previous test. The clock ticked once.
        latencyDataRecorder.recordedData.clear()
        // Reset the fake clock, since we only care about latency reports from here onward. The
        // specific
        // time doesn't matter; there are no checks for consistency between MotionEvents and the
        // clock.
        clock.timeNanos = 777_000_000L

        // Now move the pen at t=325ms and t=329ms. The two events got batched together.
        val moveEvent = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        moveEvent.addBatch(329, 14f, 24f, 1f, 1f, 0)

        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), inProgressStrokeId, null)

        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    // Since both MOVE events were sent in one call, they were processed together.
                    // So there
                    // was just one clock tick to get the draw call finish time, and one other for
                    // the
                    // estimated pixel presentation time.
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 325_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 329_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForPredictedMove() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // We already checked the reported LatencyData in a previous test.
        latencyDataRecorder.recordedData.clear()
        // Reset the fake clock, since we only care about latency reports from here onward. The
        // specific
        // time doesn't matter; there are no checks for consistency between MotionEvents and the
        // clock.
        clock.timeNanos = 777_000_000L

        // Now move the pen at t=325ms. The platform predicted events for t=329ms and t=333ms.
        val realMoveEvent = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        val predictedMoveEvent = MotionEvent.obtain(321, 329, MotionEvent.ACTION_MOVE, 16f, 26f, 0)
        predictedMoveEvent.addBatch(333, 18f, 28f, 1f, 1f, 0)

        manager.addToStroke(
            realMoveEvent,
            realMoveEvent.getPointerId(0),
            inProgressStrokeId,
            predictedMoveEvent,
        )

        // Now we should have latency data for all three input events.
        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    // Since all MOVE events (one real, two predicted) were sent in one call, they
                    // were
                    // processed together. So there was just one clock tick to get the draw call
                    // finish time,
                    // and one other for the estimated pixel presentation time.
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 325_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 329_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 333_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForBatchedAndPredictedMove() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // We already checked the reported LatencyData in a previous test.
        latencyDataRecorder.recordedData.clear()
        // Reset the fake clock, since we only care about latency reports from here onward. The
        // specific
        // time doesn't matter; there are no checks for consistency between MotionEvents and the
        // clock.
        clock.timeNanos = 777_000_000L

        // Now move the pen at t=325ms and t=329ms. The two events got batched together. The
        // platform
        // also predicted events for t=333ms and t=327ms.
        val realMoveEvent = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        realMoveEvent.addBatch(329, 14f, 24f, 1f, 1f, 0)
        val predictedMoveEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_MOVE, 16f, 26f, 0)
        predictedMoveEvent.addBatch(337, 18f, 28f, 1f, 1f, 0)

        manager.addToStroke(
            realMoveEvent,
            realMoveEvent.getPointerId(0),
            inProgressStrokeId,
            predictedMoveEvent,
        )

        // Now we should have latency data for all three input events.
        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    // Since all MOVE events (two real, two predicted) were sent in one call, they
                    // were
                    // processed together. So there were just two clock ticks to get the draw call
                    // finish
                    // time, and one other for the estimated pixel presentation time.
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 325_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 329_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 333_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 337_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForAllPredictedInputsEvenWhenOverwrittenByRealInputs() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        // We already checked the reported LatencyData in a previous test.
        latencyDataRecorder.recordedData.clear()
        // Reset the fake clock, since we only care about latency reports from here onward. The
        // specific
        // time doesn't matter; there are no checks for consistency between MotionEvents and the
        // clock.
        clock.timeNanos = 777_000_000L

        // Now move the pen. There are three real inputs: two in one batch and then another. There
        // are
        // also predicted inputs along with both batches of real inputs.
        val realMoveEvent1 = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        realMoveEvent1.addBatch(329, 14f, 24f, 1f, 1f, 0)
        val predictedMoveEvent1 = MotionEvent.obtain(321, 333, MotionEvent.ACTION_MOVE, 16f, 26f, 0)
        predictedMoveEvent1.addBatch(337, 18f, 28f, 1f, 1f, 0)
        // The prediction was correct: the next real input exactly matches the last prediction.
        val realMoveEvent2 = MotionEvent.obtain(321, 337, MotionEvent.ACTION_MOVE, 18f, 28f, 0)
        val predictedMoveEvent2 = MotionEvent.obtain(321, 341, MotionEvent.ACTION_MOVE, 20f, 30f, 0)

        manager.addToStroke(
            realMoveEvent1,
            realMoveEvent1.getPointerId(0),
            inProgressStrokeId,
            predictedMoveEvent1,
        )
        manager.addToStroke(
            realMoveEvent2,
            realMoveEvent2.getPointerId(0),
            inProgressStrokeId,
            predictedMoveEvent2,
        )

        // Now we should have latency data for all the input events, even the old predictions that
        // were
        // superseded (in rendering) by the newest real input.
        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    // The first addToStroke (two real inputs and two predicted) led to two clock
                    // ticks: one
                    // for the draw call finish time and one for the estimated pixel presentation
                    // time.
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 325_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 329_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 0
                        osDetectsEvent = 333_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 2
                        batchIndex = 1
                        osDetectsEvent = 337_000_000
                        strokesViewGetsAction = 777_000_001
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_003
                        estimatedPixelPresentationTime = 777_000_004
                    },
                    // The second addToStroke (one real input and one predicted) led to two more
                    // clock ticks.
                    // The fact that the real input is the same as the last prediction doesn't
                    // matter at all
                    // for latency reporting.
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.ADD
                        eventAction = LatencyData.EventAction.MOVE
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 337_000_000
                        strokesViewGetsAction = 777_000_005
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_007
                        estimatedPixelPresentationTime = 777_000_008
                    },
                    LatencyData().apply {
                        strokeId = inProgressStrokeId
                        strokeAction = LatencyData.StrokeAction.PREDICTED_ADD
                        eventAction = LatencyData.EventAction.PREDICTED_MOVE
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 341_000_000
                        strokesViewGetsAction = 777_000_005
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 777_000_007
                        estimatedPixelPresentationTime = 777_000_008
                    },
                )
            )
    }

    @Test
    fun latencyDataCallback_getsLatencyDataForPenUp() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        // Set the pen down at t=321ms.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        // Now move the pen at t=325ms and t=329ms.
        val moveEvent1 = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        val moveEvent2 = MotionEvent.obtain(321, 329, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        manager.addToStroke(moveEvent1, moveEvent1.getPointerId(0), inProgressStrokeId, null)
        manager.addToStroke(moveEvent2, moveEvent2.getPointerId(0), inProgressStrokeId, null)

        // We already checked the reported LatencyData in a previous test.
        latencyDataRecorder.recordedData.clear()

        clock.timeNanos = 334_000_000
        // Finally, lift up the pen at t=333ms.
        val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)

        manager.finishStroke(upEvent, upEvent.getPointerId(0), inProgressStrokeId)

        assertThat(latencyDataRecorder.recordedData)
            .comparingElementsUsing(latencyDataEqual)
            .containsExactlyElementsIn(
                listOf(
                    LatencyData().apply {
                        eventAction = LatencyData.EventAction.UP
                        strokeAction = LatencyData.StrokeAction.FINISH
                        strokeId = inProgressStrokeId
                        batchSize = 1
                        batchIndex = 0
                        osDetectsEvent = 333_000_000
                        // The clock ticked once to get this time.
                        strokesViewGetsAction = 334_000_001
                        // Four more for this one (during finishStroke, onDraw,
                        // claimStrokesToHandOff, and
                        // setCustomLatencyDataField)
                        canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = 334_000_005
                        // And once more to get the estimated time.
                        estimatedPixelPresentationTime = 334_000_006
                    }
                )
            )
    }

    @Test
    fun startStroke_whenContentRetained_shouldDrawWithFiniteModifiedRegion() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, renderHelper) =
            makeSyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                contentsPreservedBetweenDraws = true,
            )

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        @Suppress("UNUSED_VARIABLE")
        val unused =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        assertThat(renderHelper.lastModifiedRegion?.width).isFinite()
        assertThat(renderHelper.lastModifiedRegion?.height).isFinite()
        assertThat(renderHelper.drawCount).isEqualTo(1)
        assertThat(renderHelper.afterDrawCount).isEqualTo(1)
    }

    @Test
    fun startStroke_whenContentNotRetained_shouldDrawWithNullModifiedRegion() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, renderHelper) =
            makeSyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                contentsPreservedBetweenDraws = false,
            )

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        @Suppress("UNUSED_VARIABLE")
        val unused =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        assertThat(renderHelper.prepareToDrawCount).isEqualTo(1)
        assertThat(renderHelper.lastModifiedRegion).isNull()
        assertThat(renderHelper.drawCount).isEqualTo(1)
        assertThat(renderHelper.afterDrawCount).isEqualTo(1)
    }

    @Test
    fun addToStroke_whenInSameLocationAndContentNotRetained_shouldRedrawWithNullModifiedRegion() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, renderHelper) =
            makeSyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                contentsPreservedBetweenDraws = false,
            )
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // The specifics of this are validated in a test focused on startStroke.
        assertThat(renderHelper.prepareToDrawCount).isEqualTo(1)
        assertThat(renderHelper.drawCount).isEqualTo(1)
        assertThat(renderHelper.afterDrawCount).isEqualTo(1)

        val moveEvent = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), inProgressStrokeId, null)

        // Each being called a second time - the first time was from startStroke.
        assertThat(renderHelper.prepareToDrawCount).isEqualTo(2)
        assertThat(renderHelper.lastModifiedRegion).isNull()
        assertThat(renderHelper.drawCount).isEqualTo(2)
        assertThat(renderHelper.afterDrawCount).isEqualTo(2)
    }

    @Test
    fun onHandoff_shouldCallRenderHelperStartCohort() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val (manager, renderHelper) = makeSyncManagerAndHelper(latencyDataRecorder, clock)

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), inProgressStrokeId)
        // Unpause input processing to finish handoff.
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(renderHelper.startCohortCount).isEqualTo(1)
    }

    @Test
    fun startStroke_shouldObtainInProgressStroke() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _) =
            makeSyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        @Suppress("UNUSED_VARIABLE")
        val unused =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        assertThat(inProgressStrokePool.obtainCount).isEqualTo(1)
        assertThat(inProgressStrokePool.recycleCount).isEqualTo(0)
    }

    @Test
    fun onHandoff_shouldRecycleInProgressStroke() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _) =
            makeSyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), inProgressStrokeId)
        // Unpause input processing to finish handoff.
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(inProgressStrokePool.obtainCount).isEqualTo(1)
        assertThat(inProgressStrokePool.recycleCount).isEqualTo(1)
    }

    @Test
    fun finishStroke_shouldCallStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                12f,
                22f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun onAllStrokesFinished_getsFinishedStrokeWithAllInputs_motionEventApi() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val moveEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_MOVE,
                30f,
                40f,
                0,
            )
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                50f,
                60f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        val finishedStrokeId = finishedStrokes[0].strokeId
        assertThat(finishedStrokeId).isEqualTo(strokeId)
        val stroke = finishedStrokes[0].stroke
        assertThat(stroke.size).isEqualTo(3)
        assertThat(stroke[0])
            .isEqualTo(
                StrokeInput.create(
                    x = 10f,
                    y = 20f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 0,
                )
            )
        assertThat(stroke[1])
            .isEqualTo(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 1000,
                )
            )
        assertThat(stroke[2])
            .isEqualTo(
                StrokeInput.create(
                    x = 50f,
                    y = 60f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 2000,
                )
            )
        // The MotionEvent API records latency data at each step.
        assertThat(latencyDataRecorder.recordedData).hasSize(3)
    }

    @Test
    fun onAllStrokesFinished_stylusWithZeroInitialBarrelTwist_omitsBarrelTwistForEntireStroke() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downTime = clock.getNextMillisTime()
        val downEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = downTime,
                action = MotionEvent.ACTION_DOWN,
                x = 10f,
                y = 20f,
                axisRz = 0f,
            )
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val moveEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = clock.getNextMillisTime(),
                action = MotionEvent.ACTION_MOVE,
                x = 30f,
                y = 40f,
                axisRz = -0.25f,
            )
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val upEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = clock.getNextMillisTime(),
                action = MotionEvent.ACTION_UP,
                x = 50f,
                y = 60f,
                axisRz = -0.5f,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        val stroke = finishedStrokes[0].stroke
        assertThat(stroke.size).isEqualTo(3)
        assertThat(stroke.hasBarrelTwist()).isFalse()
        assertThat(stroke[0].hasBarrelTwist()).isFalse()
        assertThat(stroke[1].hasBarrelTwist()).isFalse()
        assertThat(stroke[2].hasBarrelTwist()).isFalse()
    }

    @Test
    fun onAllStrokesFinished_stylusWithNonZeroInitialBarrelTwist_populatesBarrelTwistForEntireStroke() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downTime = clock.getNextMillisTime()
        val downEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = downTime,
                action = MotionEvent.ACTION_DOWN,
                x = 10f,
                y = 20f,
                axisRz = -0.5f,
            )
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val moveEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = clock.getNextMillisTime(),
                action = MotionEvent.ACTION_MOVE,
                x = 30f,
                y = 40f,
                axisRz = 0f,
            )
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val upEvent =
            obtainStylusMotionEventWithAxisRz(
                downTime = downTime,
                eventTime = clock.getNextMillisTime(),
                action = MotionEvent.ACTION_UP,
                x = 50f,
                y = 60f,
                axisRz = 0f,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        val stroke = finishedStrokes[0].stroke
        assertThat(stroke.size).isEqualTo(3)
        assertThat(stroke.hasBarrelTwist()).isTrue()
        assertThat(stroke[0].getBarrelTwistRadians()).isWithin(0.001f).of(0.5f * Math.PI.toFloat())
        assertThat(stroke[1].getBarrelTwistRadians()).isWithin(0.001f).of(0f)
        assertThat(stroke[2].getBarrelTwistRadians()).isWithin(0.001f).of(0f)
    }

    @Test
    fun onAllStrokesFinished_getsFinishedStrokeWithAllInputs_strokeInputApi() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0,
            )
        val strokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val moveInputs =
            MutableStrokeInputBatch()
                .apply {
                    add(
                        StrokeInput.create(
                            x = 30f,
                            y = 40f,
                            toolType = InputToolType.TOUCH,
                            elapsedTimeMillis = 1000,
                        )
                    )
                }
                .toImmutable()
        manager.addToStroke(moveInputs, strokeId, ImmutableStrokeInputBatch.EMPTY)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val upInput =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 2000,
            )
        manager.finishStroke(upInput, strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        val finishedStrokeId = finishedStrokes[0].strokeId
        assertThat(finishedStrokeId).isEqualTo(strokeId)
        val stroke = finishedStrokes[0].stroke
        assertThat(stroke.size).isEqualTo(3)
        assertThat(stroke[0])
            .isEqualTo(
                StrokeInput.create(
                    x = 10f,
                    y = 20f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 0,
                )
            )
        assertThat(stroke[1])
            .isEqualTo(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 1000,
                )
            )
        assertThat(stroke[2])
            .isEqualTo(
                StrokeInput.create(
                    x = 50f,
                    y = 60f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 2000,
                )
            )
        // The StrokeInput[Batch] API doesn't record latency data.
        assertThat(latencyDataRecorder.recordedData).isEmpty()
    }

    // Regression test for b/432020165.
    @Test
    fun onAllStrokesFinished_maintainsZOrdering() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokeIds = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokeIds) { it.strokeId } }

        // Start two strokes.
        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0,
            )
        val firstStrokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val secondStrokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)

        // Finish the second stroke before finishing the first.
        val upInput =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 2000,
            )
        manager.finishStroke(upInput, secondStrokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        manager.finishStroke(upInput, firstStrokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Even though the second stroke finished before the first stroke, their original z-order
        // should
        // be maintained in the finished cohort.
        assertThat(finishedStrokeIds).containsExactly(firstStrokeId, secondStrokeId).inOrder()
    }

    @Test
    fun startStroke_withNonInvertibleStrokeToWorldTransform_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                manager.startStroke(
                    downEvent,
                    pointerId = downEvent.getPointerId(0),
                    motionEventToWorldTransform = Matrix(),
                    strokeToWorldTransform = Matrix().apply { setScale(0f, 0f) },
                    shapeSpec = FakeShapeSpec(),
                    strokeUnitLengthCm = 0f,
                )
            }
        assertThat(error).hasMessageThat().contains("strokeToWorldTransform must be invertible")
    }

    @Test
    fun startStroke_withInvalidPointerId_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                manager.startStroke(
                    downEvent,
                    pointerId = 10,
                    motionEventToWorldTransform = Matrix(),
                    strokeToWorldTransform = Matrix(),
                    shapeSpec = FakeShapeSpec(),
                    strokeUnitLengthCm = 1f,
                )
            }
        assertThat(error).hasMessageThat().contains("Pointer id 10 is not present in event.")
    }

    @Test
    fun addToStroke_withInvalidPointerId_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)

        val strokeId =
            manager.startStroke(
                downEvent,
                pointerId = downEvent.getPointerId(0),
                motionEventToWorldTransform = Matrix(),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 1f,
            )
        val moveEvent =
            MotionEvent.obtain(downTime, downTime + 1000L, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                manager.addToStroke(
                    moveEvent,
                    pointerId = 10,
                    strokeId = strokeId,
                    prediction = null,
                )
            }
        assertThat(error).hasMessageThat().contains("Pointer id 10 is not present in event.")
    }

    @Test
    fun addToStroke_withMissingStrokeId_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val moveEvent =
            MotionEvent.obtain(downTime, downTime + 1000L, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        val error =
            assertThrows(IllegalStateException::class.java) {
                manager.addToStroke(
                    moveEvent,
                    pointerId = moveEvent.getPointerId(0),
                    strokeId = InProgressStrokeId(),
                    prediction = null,
                )
            }
        assertThat(error).hasMessageThat().startsWith("Stroke with ID")
    }

    @Test
    fun addToStroke_withMissingStrokeId_strokeInputBatchApi_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val error =
            assertThrows(IllegalStateException::class.java) {
                manager.addToStroke(
                    ImmutableStrokeInputBatch.EMPTY,
                    InProgressStrokeId(),
                    ImmutableStrokeInputBatch.EMPTY,
                )
            }
        assertThat(error).hasMessageThat().startsWith("Stroke with ID")
    }

    @Test
    fun finishStroke_withMissingStrokeId_isIgnored() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val moveEvent =
            MotionEvent.obtain(downTime, downTime + 1000L, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        // No error is thrown.
        manager.finishStroke(
            moveEvent,
            pointerId = moveEvent.getPointerId(0),
            strokeId = InProgressStrokeId(),
        )
    }

    @Test
    fun finishStroke_withMissingStrokeId_strokeInputBatchApi_isIgnored() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.finishStroke(StrokeInput(), InProgressStrokeId())
    }

    @Test
    fun finishStroke_withInvalidPointerId_throwsException() {
        val clock = FakeClock()
        val (manager, _, _) = makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val downTime = clock.getNextMillisTime()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)

        val strokeId =
            manager.startStroke(
                downEvent,
                pointerId = downEvent.getPointerId(0),
                motionEventToWorldTransform = Matrix(),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 1f,
            )
        val upEvent =
            MotionEvent.obtain(downTime, downTime + 1000L, MotionEvent.ACTION_UP, 10f, 20f, 0)
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                manager.finishStroke(upEvent, pointerId = 10, strokeId = strokeId)
            }
        assertThat(error).hasMessageThat().contains("Pointer id 10 is not present in event.")
    }

    @Test
    fun startStroke_shouldCombineTransformsCorrectly() {
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToWorldTransform = Matrix().apply { setScale(2f, 2f) }
        val strokeToWorldTransform = Matrix().apply { setTranslate(1f, 3f) }

        // Create a stroke at (10, 20) in MotionEvent space.
        val downTime = clock.getNextMillisTime()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform,
                strokeToWorldTransform,
                FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                10f,
                20f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        assertThat(finishedStrokes[0].stroke).isNotNull()

        // Given the above transforms, the stroke should be at (20, 40) in world space, and at (19,
        // 37)
        // in stroke space.
        val stroke = checkNotNull(finishedStrokes[0].stroke)
        assertThat(stroke.get(0).x).isEqualTo(19f)
        assertThat(stroke.get(0).y).isEqualTo(37f)

        assertThat(finishedStrokes[0].strokeToViewTransform)
            .isEqualTo(
                Matrix().apply {
                    setTranslate(1f, 3f)
                    postScale(0.5f, 0.5f)
                }
            )
    }

    @Test
    fun finishStroke_whenHandoffsPaused_shouldNotCallStrokesFinishedListenerUntilUnpaused() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        manager.pauseStrokeCohortHandoffs()
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                12f,
                22f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        manager.resumeStrokeCohortHandoffs()
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun finishStroke_withTimeSinceBrushBehavior_doesNotHandOffUntilBehaviorFinishes() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val deferredCompletionShapeSpec = FakeShapeSpec(completionAfterFinishDurationMillis = 250)

        // Start a new stroke with the above brush.
        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                deferredCompletionShapeSpec,
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Finish inputs for the stroke. Because the stroke has a time-since behavior that hasn't
        // yet
        // completed, the stroke should not be dry yet.
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                12f,
                22f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // The time-since behavior takes 250ms to complete, so after 150ms, it should still not be
        // done
        // yet.
        clock.advanceByMillis(150)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // After a second 150ms, the 250ms behavior should be complete and the stroke should now be
        // finished drying.
        clock.advanceByMillis(150)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun cancelStroke_shouldNotCallStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, _) = makeSyncManagerAndHelper(latencyDataRecorder, clock)
        manager.addListener { _ -> fail("Should never be called") }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val moveEvent = MotionEvent.obtain(321, 325, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), inProgressStrokeId, null)
        val cancelEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_CANCEL, 12f, 22f, 0)
        manager.cancelStroke(inProgressStrokeId, cancelEvent)
    }

    @Test
    fun cancelStroke_whenFinishedStrokesButNoneStillInProgress_shouldCallStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock()
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock)
        val finishedStrokeIds = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokeIds) { it.strokeId } }

        // Start two strokes.
        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0,
            )
        val firstStrokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)
        val secondStrokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)

        // Finish the first stroke before canceling the second.
        val upInput =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 2000,
            )
        manager.finishStroke(upInput, firstStrokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        clock.advanceByMillis(1000)

        // Before the second stroke is canceled, there is still a stroke in progress, so the
        // finished
        // first stroke shouldn't be handed off yet.
        assertThat(finishedStrokeIds).isEmpty()
        manager.cancelStroke(secondStrokeId, event = null)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Only the first stroke finished successfully, but once the second stroke was canceled the
        // handoff callback should have been made.
        assertThat(finishedStrokeIds).containsExactly(firstStrokeId).inOrder()
    }

    @Test
    fun flush_supported_whenNoStrokesInProgress_returnsWithoutCallingStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _, _) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        manager.addListener { _ -> fail("Expected no callbacks to this function.") }

        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = false)).isTrue()
    }

    @Test
    fun flush_unsupported_whenNoStrokesInProgress_returnsWithoutCallingStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _, _) =
            makeAsyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                inProgressStrokePool,
                canSynchronouslyWaitForFlush = false,
            )

        manager.addListener { _ -> fail("Expected no callbacks to this function.") }

        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = false)).isTrue()
    }

    @Test
    fun flush_supported_whenUnfinishedStrokesFinished_shouldHandOff() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, renderHelper, _) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId1 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // Strokes made with this brush would normally take 10 seconds after the last input to
        // finish,
        // but flush accelerates that process to skip these kinds of behaviors right to their end.
        val deferredCompletionShapeSpec = FakeShapeSpec(completionAfterFinishDurationMillis = 10000)
        val inProgressStrokeId2 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                deferredCompletionShapeSpec,
                0f,
            )

        runRenderThreadToIdleAfterFlushStarts(manager, renderHelper)
        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = false)).isTrue()

        assertThat(finishedStrokes).containsExactly(inProgressStrokeId1, inProgressStrokeId2)
    }

    @Test
    fun flush_whenUnfinishedStrokesCanceled_shouldCancelAllAndNotCallStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, renderHelper, _) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        @Suppress("UNUSED_VARIABLE")
        val unused1 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        @Suppress("UNUSED_VARIABLE")
        val unused2 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        runRenderThreadToIdleAfterFlushStarts(manager, renderHelper)
        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = true)).isTrue()

        assertThat(finishedStrokes).isEmpty()
    }

    @Test
    fun flush_unsupported_shouldStillFinishAllStrokesIfCancelNotRequested() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _, _) =
            makeAsyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                inProgressStrokePool,
                canSynchronouslyWaitForFlush = false,
            )

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        // Strokes made with this brush would normally take 10 seconds after the last input to
        // finish,
        // and this implementation says it can't complete synchronously, so flush won't bother to
        // wait for it.
        val deferredCompletionShapeSpec = FakeShapeSpec(completionAfterFinishDurationMillis = 10000)
        @Suppress("UNUSED_VARIABLE")
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                deferredCompletionShapeSpec,
                0f,
            )

        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = false))
            .isFalse()
        assertThat(finishedStrokes).containsExactly()
        assertThat(manager.hasUnfinishedStrokes()).isFalse()
    }

    @Test
    fun flush_unsupported_shouldStillCancelAllStrokesIfCancelRequested() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _, _) =
            makeAsyncManagerAndHelper(
                latencyDataRecorder,
                clock,
                inProgressStrokePool,
                canSynchronouslyWaitForFlush = false,
            )

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        // Strokes made with this brush would normally take 10 seconds after the last input to
        // finish,
        // and this implementation says it can't complete synchronously, so flush won't bother to
        // wait for it.
        val deferredCompletionShapeSpec = FakeShapeSpec(completionAfterFinishDurationMillis = 10000)
        @Suppress("UNUSED_VARIABLE")
        val inProgressStrokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                deferredCompletionShapeSpec,
                0f,
            )

        // Canceled strokes don't block handoff even if the cancel hasn't been processed on the
        // render
        // thread yet, so flush can complete even without waiting for anything to happen on the
        // render
        // thread.
        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = true)).isTrue()
        assertThat(finishedStrokes).isEmpty()
        assertThat(manager.hasUnfinishedStrokes()).isFalse()
    }

    @Test
    fun flush_whenAllStrokesAreCanceled_shouldNotAwaitHandoffsUnpause() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, _) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)
        manager.pauseStrokeCohortHandoffs()

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        @Suppress("UNUSED_VARIABLE")
        val unused =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        // Despite the lack of handoff unpause, no handoff is needed, so flush still completes.
        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = true)).isTrue()

        assertThat(finishedStrokes).isEmpty()
    }

    @Test
    fun flush_whenFinishedStrokesAreDebouncedAndPaused_shouldCallStrokesFinishedListener() {
        val latencyDataRecorder = LatencyDataRecorder()
        val clock = FakeClock(334_000_000)
        val inProgressStrokePool = FakeInProgressStrokePool()
        val (manager, renderHelper, _) =
            makeAsyncManagerAndHelper(latencyDataRecorder, clock, inProgressStrokePool)

        manager.setHandoffDebounceDurationMs(5000)
        manager.pauseStrokeCohortHandoffs()

        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val inProgressStrokeId1 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val inProgressStrokeId2 =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val upEvent = MotionEvent.obtain(321, 333, MotionEvent.ACTION_UP, 12f, 22f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), inProgressStrokeId1)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), inProgressStrokeId2)

        // These strokes aren't still in progress, they just haven't been handed off yet, so they
        // shouldn't be canceled. It does need to wait for handoffs to be unpaused to attempt
        // another
        // handoff, though.
        val resumed = AtomicBoolean(false)
        renderHelper.executeOnRenderThread {
            assertThat(manager.countDownWhenFlushInProgressTestLatch?.await(1, TimeUnit.SECONDS))
                .isTrue()
            resumed.set(true)
            manager.resumeStrokeCohortHandoffs()
        }
        runRenderThreadToIdleAfterFlushStarts(manager, renderHelper)
        // Still waiting on resume before flush.
        assertThat(resumed.get()).isFalse()
        // Flush works when unpause happens during flush.
        assertThat(manager.flush(1000, TimeUnit.MILLISECONDS, cancelAllInProgress = true)).isTrue()
        assertThat(resumed.get()).isTrue()
        assertThat(finishedStrokes).containsExactly(inProgressStrokeId1, inProgressStrokeId2)
    }

    @Test
    fun startAddAndFinishStroke_withPaintAnimation_shouldSendAnimationProgressToRenderer() {
        val clock = FakeClock(321_000_000) // Clock's start time has to match the DOWN event time.
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)

        // Start a shape that requires updates even after completion.
        val event = MotionEvent.obtain(321, 321, MotionEvent.ACTION_DOWN, 14f, 23f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(updatesAfterCompletion = true),
                0f,
            )

        // Let it render. The exact animation progress timestamp should have been sent to the
        // renderer.
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(321)

        // Update the animation progress and extend the stroke.
        clock.advanceByMillis(17)
        runUiThreadToEndOfFrame()
        val moveEvent = MotionEvent.obtain(338, 338, MotionEvent.ACTION_MOVE, 34f, 63f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)

        // Let it render again. The renderer should've been called with the new animation progress.
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(338)

        // Update the animation progress and finish the stroke.
        clock.advanceByMillis(28)
        runUiThreadToEndOfFrame()
        val upEvent = MotionEvent.obtain(366, 355, MotionEvent.ACTION_UP, 54f, 93f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)

        // One more render. Renderer again should see the latest progress value.
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(366)
    }

    @Test
    fun finishStroke_withPaintAnimation_shouldCallStrokesFinishedListener() {
        val clock = FakeClock(321_000_000)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        // Start a shape that requires updates even after completion.
        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(updatesAfterCompletion = true),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Finish the stroke.
        val upEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_UP,
                12f,
                22f,
                0,
            )
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // The stroke should be handed off.
        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun cancelStroke_withPaintAnimation_soonStopsDrawing() {
        val clock = FakeClock(321_000_000)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.addListener { _ -> fail("Should never be called") }

        // Start a shape that requires updates even after completion.
        val downTime = clock.getNextMillisTime()
        val event = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                event,
                event.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(updatesAfterCompletion = true),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Add to the stroke.
        val moveEvent =
            MotionEvent.obtain(
                downTime,
                clock.getNextMillisTime(),
                MotionEvent.ACTION_MOVE,
                12f,
                22f,
                0,
            )
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Cancel the stroke.
        val cancelAction = MotionEvent.ACTION_CANCEL
        val cancelEvent =
            MotionEvent.obtain(downTime, clock.getNextMillisTime(), cancelAction, 14f, 24f, 0)
        manager.cancelStroke(strokeId, cancelEvent)
        renderHelper.runRenderThreadToIdle()

        val numDraws = renderHelper.drawCount

        // Render again. The stroke was canceled, so there should be no new draws.
        runUiThreadToEndOfFrame()
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(renderHelper.drawCount).isEqualTo(numDraws)
    }

    // Regression test for b/552666754.
    @Test
    fun startAddAndFinishStroke_whenSystemClockBehindMotionEventTime_updatesWithNonNegativeMonotonicDurations() {
        // Clock starts at 300ms while MotionEvent.eventTime is 313ms (13ms ahead).
        val clock = FakeClock(300_000_000L) // clock = 300ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(313L, 313L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(300L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Advance clock to 305ms (still behind 313ms) and add input. Shape duration advances
        // immediately from the anchored start time instead of stalling at 0ms.
        clock.advanceByMillis(5L) // clock = 305ms
        val moveEvent = MotionEvent.obtain(313L, 318L, MotionEvent.ACTION_MOVE, 30f, 40f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(5L)

        // Advance clock to 325ms (now past 313ms) and finish stroke.
        clock.advanceByMillis(20L) // clock = 325ms
        val upEvent = MotionEvent.obtain(313L, 325L, MotionEvent.ACTION_UP, 50f, 60f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(25L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(1)
        val completedInputs = finishedStrokes[0].stroke
        assertThat(completedInputs.size).isEqualTo(3)
        // Intra-stroke input timestamps remain relative to downEvent.eventTime (313ms).
        assertThat(completedInputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(completedInputs[1].elapsedTimeMillis).isEqualTo(5L)
        assertThat(completedInputs[2].elapsedTimeMillis).isEqualTo(12L)
    }

    // Regression test for b/552666754.
    @Test
    fun finishStroke_whileSystemClockStillBehindMotionEventTime_updatesWithNonNegativeDuration() {
        val clock = FakeClock(300_000_000L) // clock = 300ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(313L, 313L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(300L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Finish while clock is at 304ms, still behind downEvent.eventTime (313ms) and
        // upEvent.eventTime (317ms). With 0ms debounce, handoff completes immediately without
        // waiting
        // for the system clock to reach upEvent.eventTime.
        clock.advanceByMillis(4L) // clock = 304ms
        val upEvent = MotionEvent.obtain(313L, 317L, MotionEvent.ACTION_UP, 20f, 30f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(4L)
        assertThat(finishedStrokes).hasSize(1)
        val completedInputs = finishedStrokes[0].stroke
        assertThat(completedInputs.size).isEqualTo(2)
        assertThat(completedInputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(completedInputs[1].elapsedTimeMillis).isEqualTo(4L)
    }

    @Test
    fun startAddAndFinishStroke_withSyntheticMotionEventsStartingAtZero_anchorsShapeTimeToSystemClock() {
        // System clock is at 5_000_000ms of uptime while synthetic MotionEvents start at 0ms.
        val clock = FakeClock(5_000_000_000_000L) // clock = 5_000_000ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent1 = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId1 =
            manager.startStroke(
                downEvent1,
                downEvent1.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(5_000_000L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        clock.advanceByMillis(12L) // clock = 5_000_012ms
        val moveEvent1 = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_MOVE, 30f, 40f, 0)
        manager.addToStroke(moveEvent1, moveEvent1.getPointerId(0), strokeId1, null)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(12L)

        clock.advanceByMillis(10L) // clock = 5_000_022ms
        val upEvent1 = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 50f, 60f, 0)
        manager.finishStroke(upEvent1, upEvent1.getPointerId(0), strokeId1)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(22L)
        manager.onStrokeCohortHandoffToHwuiComplete()

        // Start a second synthetic stroke also using a 0-based epoch (e.g., eventTime = 1000L).
        clock.advanceByMillis(100L) // clock = 5_000_122ms
        val downEvent2 = MotionEvent.obtain(1000L, 1000L, MotionEvent.ACTION_DOWN, 70f, 80f, 0)
        val strokeId2 =
            manager.startStroke(
                downEvent2,
                downEvent2.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(5_000_122L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        clock.advanceByMillis(15L) // clock = 5_000_137ms
        val upEvent2 = MotionEvent.obtain(1000L, 1015L, MotionEvent.ACTION_UP, 90f, 100f, 0)
        manager.finishStroke(upEvent2, upEvent2.getPointerId(0), strokeId2)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(15L)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(2)
        val stroke1Inputs = finishedStrokes[0].stroke
        assertThat(stroke1Inputs.size).isEqualTo(3)
        assertThat(stroke1Inputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(stroke1Inputs[1].elapsedTimeMillis).isEqualTo(10L)
        assertThat(stroke1Inputs[2].elapsedTimeMillis).isEqualTo(20L)
        val stroke2Inputs = finishedStrokes[1].stroke
        assertThat(stroke2Inputs.size).isEqualTo(2)
        assertThat(stroke2Inputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(stroke2Inputs[1].elapsedTimeMillis).isEqualTo(15L)
    }

    @Test
    fun addToStroke_withPredictionWhenSystemClockBehindMotionEventTime_keepsPredictionInEventTimeBase() {
        val clock = FakeClock(300_000_000L) // clock = 300ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)

        val downEvent = MotionEvent.obtain(313L, 313L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(300L)

        clock.advanceByMillis(5L) // clock = 305ms
        val moveEvent = MotionEvent.obtain(313L, 318L, MotionEvent.ACTION_MOVE, 30f, 40f, 0)
        val predictedEvent = MotionEvent.obtain(313L, 326L, MotionEvent.ACTION_MOVE, 45f, 55f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, predictedEvent)

        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(5L)
        val predictedInputs = renderHelper.lastEnqueuedPredictedInputs
        assertThat(predictedInputs.size).isEqualTo(1)
        // Predicted input timestamp stays relative to downEvent.eventTime (326 - 313 = 13ms).
        assertThat(predictedInputs[0].elapsedTimeMillis).isEqualTo(13L)
    }

    @Test
    fun startStroke_whenSubsequentMotionEventHasEarlierTimestamp_keepsShapeStartMonotonic() {
        val clock = FakeClock(500_000_000L) // clock = 500ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent1 = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId1 =
            manager.startStroke(
                downEvent1,
                downEvent1.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(500L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Advance system clock to 510ms, then start a second stroke whose MotionEvent.eventTime
        // (480ms)
        // precedes the first stroke's start time (e.g., from another input device or synthetic
        // event).
        clock.advanceByMillis(10L) // clock = 510ms
        val downEvent2 = MotionEvent.obtain(480L, 480L, MotionEvent.ACTION_DOWN, 100f, 120f, 0)
        val strokeId2 =
            manager.startStroke(
                downEvent2,
                downEvent2.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(510L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        clock.advanceByMillis(10L) // clock = 520ms
        val moveEvent2 = MotionEvent.obtain(480L, 490L, MotionEvent.ACTION_MOVE, 110f, 130f, 0)
        manager.addToStroke(moveEvent2, moveEvent2.getPointerId(0), strokeId2, null)
        val upEvent1 = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 20f, 30f, 0)
        manager.finishStroke(upEvent1, upEvent1.getPointerId(0), strokeId1)
        val upEvent2 = MotionEvent.obtain(480L, 500L, MotionEvent.ACTION_UP, 120f, 140f, 0)
        manager.finishStroke(upEvent2, upEvent2.getPointerId(0), strokeId2)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(10L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(2)
        val stroke2Inputs = finishedStrokes[1].stroke
        assertThat(stroke2Inputs.size).isEqualTo(3)
        // Stroke 2 inputs remain relative to downEvent2.eventTime (480ms).
        assertThat(stroke2Inputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(stroke2Inputs[1].elapsedTimeMillis).isEqualTo(10L)
        assertThat(stroke2Inputs[2].elapsedTimeMillis).isEqualTo(20L)
    }

    @Test
    fun startStroke_withStrokeInputAfterSkewedMotionEvent_keepsShapeStartMonotonic() {
        val clock = FakeClock(300_000_000L) // clock = 300ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(313L, 313L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId1 =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(300L)

        // Advance system clock to 305ms (still behind 313ms) and start a StrokeInput-based stroke.
        clock.advanceByMillis(5L) // clock = 305ms
        val downInput =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val strokeId2 = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(305L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        clock.advanceByMillis(20L) // clock = 325ms
        val upEvent = MotionEvent.obtain(313L, 325L, MotionEvent.ACTION_UP, 20f, 30f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId1)
        val upInput =
            StrokeInput.create(
                x = 60f,
                y = 70f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 20L,
            )
        manager.finishStroke(upInput, strokeId2)
        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(2)
    }

    @Test
    fun startStroke_whenSystemClockMovesBackwardBetweenStrokes_anchorsNewStrokeToCurrentSystemClock() {
        val clock = FakeClock(500_000_000L) // clock = 500ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent1 = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId1 =
            manager.startStroke(
                downEvent1,
                downEvent1.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(500L)
        val upEvent1 = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_UP, 15f, 25f, 0)
        manager.finishStroke(upEvent1, upEvent1.getPointerId(0), strokeId1)
        manager.onStrokeCohortHandoffToHwuiComplete()

        // Simulate the system clock stepping backward before the next stroke starts.
        clock.timeNanos = 490_000_000L // clock = 490ms
        val downEvent2 = MotionEvent.obtain(490L, 490L, MotionEvent.ACTION_DOWN, 30f, 40f, 0)
        val strokeId2 =
            manager.startStroke(
                downEvent2,
                downEvent2.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(490L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(490L)

        clock.timeNanos = 515_000_000L // clock = 515ms
        val upEvent2 = MotionEvent.obtain(490L, 515L, MotionEvent.ACTION_UP, 50f, 60f, 0)
        manager.finishStroke(upEvent2, upEvent2.getPointerId(0), strokeId2)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(25L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(515L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(2)
        val stroke2Inputs = finishedStrokes[1].stroke
        assertThat(stroke2Inputs.size).isEqualTo(2)
        assertThat(stroke2Inputs[0].elapsedTimeMillis).isEqualTo(0L)
        assertThat(stroke2Inputs[1].elapsedTimeMillis).isEqualTo(25L)
    }

    // Regression test for b/552666754.
    @Test
    fun updateShape_whenSystemClockMovesBackwardBetweenDraws_keepsShapeDurationMonotonic() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(500L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Advance clock forward by 10ms (to 510ms -> shapeDurationMillis = 10ms).
        clock.timeNanos = 510_000_000L
        val moveEvent1 = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_MOVE, 20f, 30f, 0)
        manager.addToStroke(moveEvent1, moveEvent1.getPointerId(0), strokeId, null)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(10L)

        // Simulate clock stepping backward by 5ms (to 505ms, which would yield 5ms < 10ms).
        clock.timeNanos = 505_000_000L
        val moveEvent2 = MotionEvent.obtain(500L, 515L, MotionEvent.ACTION_MOVE, 30f, 40f, 0)
        manager.addToStroke(moveEvent2, moveEvent2.getPointerId(0), strokeId, null)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(10L)

        // Advance clock forward to 520ms (20ms elapsed since start) and finish.
        clock.timeNanos = 520_000_000L
        val upEvent = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 50f, 60f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(20L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(1)
    }

    @Test
    fun startAddAndFinishStroke_withNonZeroInitialStrokeInputElapsedTime_alignsShapeDurationToInputTime() {
        val clock = FakeClock(500_000_000L) // clock = 500ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 50L,
            )
        val strokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(450L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(50L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(500L)

        clock.advanceByMillis(20L) // clock = 520ms
        val moveInput =
            StrokeInput.create(
                x = 30f,
                y = 40f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 70L,
            )
        val moveInputs = MutableStrokeInputBatch().apply { add(moveInput) }.toImmutable()
        manager.addToStroke(moveInputs, strokeId, ImmutableStrokeInputBatch.EMPTY)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(70L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(520L)

        clock.advanceByMillis(30L) // clock = 550ms
        val upInput =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 100L,
            )
        manager.finishStroke(upInput, strokeId)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(100L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(550L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(1)
        val completedInputs = finishedStrokes[0].stroke
        assertThat(completedInputs.size).isEqualTo(3)
        assertThat(completedInputs[0].elapsedTimeMillis).isEqualTo(50L)
        assertThat(completedInputs[1].elapsedTimeMillis).isEqualTo(70L)
        assertThat(completedInputs[2].elapsedTimeMillis).isEqualTo(100L)
    }

    @Test
    fun startStroke_withNonZeroStrokeInputElapsedTimeExceedingGapSincePreviousStroke_offsetsStartBeforePreviousStroke() {
        val clock = FakeClock(500_000_000L) // clock = 500ms
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downInput1 =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val strokeId1 = manager.startStroke(downInput1, FakeShapeSpec(), Matrix())
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(500L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Advance clock by 10ms (to 510ms), then start a second stroke whose initial
        // elapsedTimeMillis
        // (50ms) places its T=0 start time at 460ms < 500ms.
        clock.advanceByMillis(10L) // clock = 510ms
        val downInput2 =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 50L,
            )
        val strokeId2 = manager.startStroke(downInput2, FakeShapeSpec(), Matrix())
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(460L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(50L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(510L)

        clock.advanceByMillis(20L) // clock = 530ms
        val upInput1 =
            StrokeInput.create(
                x = 20f,
                y = 30f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 30L,
            )
        manager.finishStroke(upInput1, strokeId1)
        val upInput2 =
            StrokeInput.create(
                x = 60f,
                y = 70f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 70L,
            )
        manager.finishStroke(upInput2, strokeId2)
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(460L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(70L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(530L)

        manager.onStrokeCohortHandoffToHwuiComplete()
        assertThat(finishedStrokes).hasSize(2)
        val stroke2Inputs = finishedStrokes[1].stroke
        assertThat(stroke2Inputs.size).isEqualTo(2)
        assertThat(stroke2Inputs[0].elapsedTimeMillis).isEqualTo(50L)
        assertThat(stroke2Inputs[1].elapsedTimeMillis).isEqualTo(70L)
    }

    @Test
    fun startStroke_onRecycledShapeWithLargeInitialElapsedTime_allowsDecreasingAndNegativeStartTime() {
        val clock = FakeClock(20_000_000L) // clock = 20ms
        val pool = FakeInProgressStrokePool()
        val (manager, renderHelper) =
            makeSyncManagerAndHelper(LatencyDataRecorder(), clock, inProgressStrokePool = pool)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downInput1 =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val strokeId1 = manager.startStroke(downInput1, FakeShapeSpec(), Matrix())
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(20L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        clock.advanceByMillis(5L) // clock = 25ms
        val upInput1 =
            StrokeInput.create(
                x = 15f,
                y = 25f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 5L,
            )
        manager.finishStroke(upInput1, strokeId1)
        assertThat(pool.obtainCount).isEqualTo(1)
        assertThat(pool.recycleCount).isEqualTo(1)

        // Start a second stroke at 30ms with elapsedTimeMillis = 50ms, reusing the pooled shape
        // instance with a negative start time (-20ms < 20ms).
        clock.advanceByMillis(5L) // clock = 30ms
        val downInput2 =
            StrokeInput.create(
                x = 50f,
                y = 60f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 50L,
            )
        val strokeId2 = manager.startStroke(downInput2, FakeShapeSpec(), Matrix())
        assertThat(pool.obtainCount).isEqualTo(2)
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(-20L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(50L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(30L)

        clock.advanceByMillis(15L) // clock = 45ms
        val upInput2 =
            StrokeInput.create(
                x = 60f,
                y = 70f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 65L,
            )
        manager.finishStroke(upInput2, strokeId2)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(65L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(45L)
        assertThat(finishedStrokes).hasSize(2)
    }

    @Test
    fun finishStroke_withDebounceAndMotionEventAheadOfSystemClock_debouncesUsingSystemClock() {
        val clock = FakeClock(300_000_000L) // clock = 300ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.setHandoffDebounceDurationMs(50L)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(320L, 320L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Finish at clock = 310ms while upEvent.eventTime is 330ms (20ms ahead of system clock).
        clock.advanceByMillis(10L) // clock = 310ms
        val upEvent = MotionEvent.obtain(320L, 330L, MotionEvent.ACTION_UP, 20f, 30f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // Just before 50ms of system time have elapsed since finish (359ms < 310ms + 50ms): still
        // held.
        clock.advanceByMillis(49L) // clock = 359ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // At 360ms (50ms after system finish time, still before upEvent.eventTime + 50ms = 380ms):
        // debounce expires and handoff runs.
        clock.advanceByMillis(1L) // clock = 360ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(1)
    }

    @Test
    fun finishStroke_withDebounceAndSyntheticMotionEventStartingAtZero_respectsDebounceDuration() {
        val clock = FakeClock(5_000_000_000_000L) // clock = 5_000_000ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.setHandoffDebounceDurationMs(50L)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Finish at clock = 5_000_020ms with 0-based upEvent.eventTime = 20ms. Debounce must not be
        // bypassed by comparing system uptime against upEvent.eventTime + 50ms.
        clock.advanceByMillis(20L) // clock = 5_000_020ms
        val upEvent = MotionEvent.obtain(0L, 20L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        clock.advanceByMillis(49L) // clock = 5_000_069ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        clock.advanceByMillis(1L) // clock = 5_000_070ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(1)
    }

    @Test
    fun finishStroke_withDebounceInMixedCohort_debouncesFromLatestSystemFinishTime() {
        val clock = FakeClock(5_000_000_000_000L) // clock = 5_000_000ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.setHandoffDebounceDurationMs(50L)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val strokeInputId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        val downEvent = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 50f, 60f, 0)
        val motionEventId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        // Finish the StrokeInput stroke at 5_000_010ms, then finish the synthetic 0-based
        // MotionEvent
        // stroke at 5_000_025ms. Cohort debounce must run until 5_000_075ms.
        clock.advanceByMillis(10L) // clock = 5_000_010ms
        val upInput =
            StrokeInput.create(
                x = 20f,
                y = 30f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 10L,
            )
        manager.finishStroke(upInput, strokeInputId)

        clock.advanceByMillis(15L) // clock = 5_000_025ms
        val upEvent = MotionEvent.obtain(0L, 25L, MotionEvent.ACTION_UP, 70f, 80f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), motionEventId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        clock.advanceByMillis(49L) // clock = 5_000_074ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        clock.advanceByMillis(1L) // clock = 5_000_075ms
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(2)
    }

    @Test
    fun onDraw_usesRenderHelperDrawTimeInsteadOfSystemClock() {
        val clock = FakeClock(102_000_000L) // input arrives at 102ms during frame 100ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        // Stroke starts at 102ms and is drawn with a frame timestamp of 100ms (while wall clock is
        // 108ms); duration clamps to 0ms rather than going negative or using 108ms.
        val downEvent = MotionEvent.obtain(102L, 102L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        clock.timeNanos = 108_000_000L
        renderHelper.nextDrawTimeNanos = 100_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastStartSystemElapsedTimeMillis).isEqualTo(102L)
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Next input is drawn with frame timestamp 116ms (while wall clock is 123ms).
        clock.timeNanos = 114_000_000L
        val moveEvent = MotionEvent.obtain(102L, 114L, MotionEvent.ACTION_MOVE, 20f, 30f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        clock.timeNanos = 123_000_000L
        renderHelper.nextDrawTimeNanos = 116_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(14L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(116L)

        // Finish input is drawn with frame timestamp 132ms (while wall clock is 139ms).
        clock.timeNanos = 130_000_000L
        val upEvent = MotionEvent.obtain(102L, 130L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        clock.timeNanos = 139_000_000L
        renderHelper.nextDrawTimeNanos = 132_000_000L
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(30L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(132L)
        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun onDraw_withTimeSinceBrushBehavior_driesAccordingToRenderHelperDrawTime() {
        val clock = FakeClock(100_000_000L) // system clock = 100ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<InProgressStrokeId>()
        manager.addListener { strokes -> strokes.mapTo(finishedStrokes) { it.strokeId } }

        val downEvent = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(completionAfterFinishDurationMillis = 100L),
                0f,
            )
        val upEvent = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_UP, 20f, 30f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.nextDrawTimeNanos = 100_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(finishedStrokes).isEmpty()

        // Draw time is 199ms (99ms after finish < 100ms), even though system clock has advanced to
        // 220ms. Drying must follow the render helper's draw time and not complete yet.
        runUiThreadToEndOfFrame()
        clock.timeNanos = 220_000_000L
        renderHelper.nextDrawTimeNanos = 199_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(finishedStrokes).isEmpty()

        // Next draw at 200ms completes the 100ms drying behavior and hands off on the following
        // frame.
        runUiThreadToEndOfFrame()
        clock.timeNanos = 225_000_000L
        renderHelper.nextDrawTimeNanos = 200_000_000L
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).containsExactly(strokeId)
    }

    @Test
    fun onDraw_whenRenderHelperDrawTimeStepsBackward_keepsShapeDurationMonotonic() {
        val clock = FakeClock(100_000_000L) // system clock = 100ms
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)

        val downEvent = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(updatesAfterCompletion = true),
                0f,
            )
        renderHelper.nextDrawTimeNanos = 100_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(0L)

        // Draw at 120ms advances duration to 20ms.
        val moveEvent = MotionEvent.obtain(100L, 118L, MotionEvent.ACTION_MOVE, 25f, 35f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        renderHelper.nextDrawTimeNanos = 120_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(20L)

        // Subsequent draw with earlier timestamp 116ms stays monotonic at 20ms.
        runUiThreadToEndOfFrame()
        renderHelper.nextDrawTimeNanos = 116_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(20L)

        // Following draw at 132ms advances duration to 32ms.
        runUiThreadToEndOfFrame()
        renderHelper.nextDrawTimeNanos = 132_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastUpdateShapeDurationMillis).isEqualTo(32L)
        assertThat(renderHelper.lastUpdateSystemElapsedTimeMillis).isEqualTo(132L)
    }

    @Test
    fun startAddAndFinishStroke_acrossSeparateDraws_updatesShapeOncePerDraw() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        assertThat(renderHelper.lastUpdateCount).isEqualTo(1)

        clock.advanceByMillis(10L)
        val moveEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_MOVE, 20f, 30f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        assertThat(renderHelper.lastUpdateCount).isEqualTo(2)

        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        assertThat(renderHelper.lastUpdateCount).isEqualTo(3)

        assertThat(finishedStrokes).hasSize(1)
        assertThat(finishedStrokes[0].stroke.size).isEqualTo(3)
    }

    @Test
    fun startAddAndFinishStroke_inSingleDraw_updatesShapeOnce() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val moveEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_MOVE, 20f, 30f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, null)
        val upEvent = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)

        // Drain all three queued actions in a single onDraw call.
        assertThat(renderHelper.runNextRenderThreadRunnable()).isTrue()
        assertThat(renderHelper.lastUpdateCount).isEqualTo(1)

        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(1)
        assertThat(finishedStrokes[0].stroke.size).isEqualTo(3)
    }

    @Test
    fun cancelStroke_inSameDrawAsStart_neverCallsUpdate() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val cancelEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_CANCEL, 10f, 20f, 0)
        manager.cancelStroke(strokeId, cancelEvent)

        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(renderHelper.drawCount).isEqualTo(0)
        assertThat(finishedStrokes).isEmpty()
    }

    @Test
    fun finishStroke_multiStrokeDryingCohort_preservesPerStrokeTransforms() {
        val clock = FakeClock(100_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val transform1 = Matrix().apply { setTranslate(10f, 20f) }
        val transform2 = Matrix().apply { setScale(2f, 3f) }
        val downInput1 =
            StrokeInput.create(
                x = 1f,
                y = 2f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val downInput2 =
            StrokeInput.create(
                x = 3f,
                y = 4f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val strokeId1 =
            manager.startStroke(
                downInput1,
                FakeShapeSpec(completionAfterFinishDurationMillis = 100L),
                transform1,
            )
        val strokeId2 =
            manager.startStroke(
                downInput2,
                FakeShapeSpec(completionAfterFinishDurationMillis = 100L),
                transform2,
            )
        val upInput1 =
            StrokeInput.create(
                x = 5f,
                y = 6f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 10L,
            )
        val upInput2 =
            StrokeInput.create(
                x = 7f,
                y = 8f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 10L,
            )
        manager.finishStroke(upInput1, strokeId1)
        manager.finishStroke(upInput2, strokeId2)
        renderHelper.nextDrawTimeNanos = 100_000_000L
        renderHelper.runRenderThreadToIdle()
        assertThat(finishedStrokes).isEmpty()

        runUiThreadToEndOfFrame()
        renderHelper.nextDrawTimeNanos = 200_000_000L
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(2)
        assertThat(finishedStrokes[0].strokeId).isEqualTo(strokeId1)
        assertThat(finishedStrokes[0].strokeToViewTransform).isEqualTo(transform1)
        assertThat(finishedStrokes[1].strokeId).isEqualTo(strokeId2)
        assertThat(finishedStrokes[1].strokeToViewTransform).isEqualTo(transform2)
    }

    @Test
    fun startAndFinishStroke_withReusedCallerStrokeInput_copiesBeforeQueueing() {
        val clock = FakeClock(100_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val reusableInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                elapsedTimeMillis = 0L,
                toolType = InputToolType.STYLUS,
                strokeUnitLengthCm = 0.5f,
                pressure = 0.4f,
                tiltRadians = 0.2f,
                orientationRadians = 1.0f,
                barrelTwistRadians = 0.3f,
            )
        val strokeId = manager.startStroke(reusableInput, FakeShapeSpec(), Matrix())

        // Caller immediately mutates and reuses the same StrokeInput before the render thread runs.
        reusableInput.update(
            x = 30f,
            y = 40f,
            elapsedTimeMillis = 25L,
            toolType = InputToolType.STYLUS,
            strokeUnitLengthCm = 0.5f,
            pressure = 0.8f,
            tiltRadians = 0.3f,
            orientationRadians = 1.5f,
            barrelTwistRadians = 0.6f,
        )
        manager.finishStroke(reusableInput, strokeId)

        // Caller mutates the same instance again after finishStroke.
        reusableInput.update(
            x = 999f,
            y = 888f,
            elapsedTimeMillis = 123L,
            toolType = InputToolType.TOUCH,
        )

        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()

        assertThat(finishedStrokes).hasSize(1)
        val completedInputs = finishedStrokes[0].stroke
        assertThat(completedInputs.size).isEqualTo(2)
        assertThat(completedInputs[0])
            .isEqualTo(
                StrokeInput.create(
                    x = 10f,
                    y = 20f,
                    elapsedTimeMillis = 0L,
                    toolType = InputToolType.STYLUS,
                    strokeUnitLengthCm = 0.5f,
                    pressure = 0.4f,
                    tiltRadians = 0.2f,
                    orientationRadians = 1.0f,
                    barrelTwistRadians = 0.3f,
                )
            )
        assertThat(completedInputs[1])
            .isEqualTo(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    elapsedTimeMillis = 25L,
                    toolType = InputToolType.STYLUS,
                    strokeUnitLengthCm = 0.5f,
                    pressure = 0.8f,
                    tiltRadians = 0.3f,
                    orientationRadians = 1.5f,
                    barrelTwistRadians = 0.6f,
                )
            )
    }

    @Test
    fun startAndFinishStroke_withStrokeInput_doesNotRecycleCallerInstancesIntoPool() {
        val clock = FakeClock(100_000_000L)
        val (manager, _) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)

        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val upInput =
            StrokeInput.create(
                x = 30f,
                y = 40f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 15L,
            )
        val strokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        manager.finishStroke(upInput, strokeId)

        // Drain past StrokeInputPool's default 15 pre-allocated entries with MotionEvent strokes so
        // any caller instance accidentally recycled into the pool would be overwritten.
        for (i in 0 until 20) {
            val baseTime = 1000L + i * 100L
            val downEvent =
                MotionEvent.obtain(
                    baseTime,
                    baseTime,
                    MotionEvent.ACTION_DOWN,
                    500f + i,
                    600f + i,
                    0,
                )
            val motionStrokeId =
                manager.startStroke(
                    downEvent,
                    downEvent.getPointerId(0),
                    Matrix(),
                    Matrix(),
                    FakeShapeSpec(),
                    0f,
                )
            val upEvent =
                MotionEvent.obtain(
                    baseTime,
                    baseTime + 10L,
                    MotionEvent.ACTION_UP,
                    700f + i,
                    800f + i,
                    0,
                )
            manager.finishStroke(upEvent, upEvent.getPointerId(0), motionStrokeId)
            downEvent.recycle()
            upEvent.recycle()
        }

        assertThat(downInput)
            .isEqualTo(
                StrokeInput.create(
                    x = 10f,
                    y = 20f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 0L,
                )
            )
        assertThat(upInput)
            .isEqualTo(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    toolType = InputToolType.TOUCH,
                    elapsedTimeMillis = 15L,
                )
            )
    }

    @Test
    fun handOffAllLatencyData_whenEmpty_doesNotPostToUiThread() {
        val clock = FakeClock(100_000_000L)
        val renderHelper = FakeRenderHelper(clock, synchronous = false)
        var postToUiThreadCount = 0
        val manager =
            InProgressStrokesManager(
                renderHelper,
                FakeShapeWorkflow(),
                postOnAnimation = {},
                postToUiThread = { postToUiThreadCount++ },
                getSystemElapsedTimeNanos = { clock.getNextTime() },
            )
        renderHelper.callback = manager

        val downInput =
            StrokeInput.create(
                x = 10f,
                y = 20f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 0L,
            )
        val upInput =
            StrokeInput.create(
                x = 30f,
                y = 40f,
                toolType = InputToolType.TOUCH,
                elapsedTimeMillis = 10L,
            )
        val strokeId = manager.startStroke(downInput, FakeShapeSpec(), Matrix())
        manager.finishStroke(upInput, strokeId)
        renderHelper.runRenderThreadToIdle()

        assertThat(postToUiThreadCount).isEqualTo(0)
    }

    @Test
    fun viewToWorldTransform_defaultsToIdentity_andUsesDefensiveCopies() {
        val (manager, _) = makeSyncManagerAndHelper(LatencyDataRecorder(), FakeClock())

        assertThat(manager.viewToWorldTransform).isEqualTo(Matrix())

        // Mutating the matrix returned by the getter must not affect the manager's stored matrix.
        val returned = manager.viewToWorldTransform
        returned.setTranslate(10f, 20f)
        assertThat(manager.viewToWorldTransform).isEqualTo(Matrix())

        // Mutating the matrix passed to the setter after setting must not affect the manager.
        val input = Matrix().apply { setTranslate(30f, 40f) }
        manager.viewToWorldTransform = input
        input.setTranslate(999f, 999f)
        assertThat(manager.viewToWorldTransform)
            .isEqualTo(Matrix().apply { setTranslate(30f, 40f) })
    }

    @Test
    fun viewToWorldTransform_whenEmpty_doesNotRequestDrawAndSyncsBeforeNextStartStroke() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val initialWorldToView =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(50f, 75f)
            }
        val initialViewToWorld = invertMatrix(initialWorldToView)

        // Changing viewToWorldTransform while the front buffer is empty must not wake the render
        // thread.
        manager.viewToWorldTransform = initialViewToWorld
        assertThat(renderHelper.requestDrawCount).isEqualTo(0)

        // Setting an equal transform is a no-op.
        manager.viewToWorldTransform = Matrix(initialViewToWorld)
        assertThat(renderHelper.requestDrawCount).isEqualTo(0)

        // Starting a stroke at initialViewToWorld renders at initialWorldToView without
        // double-transforming.
        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 100f, 150f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = initialViewToWorld,
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )
        assertThat(strokeId).isNotNull()
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], initialWorldToView)
        assertThat(renderHelper.lastModifiedRegion).isNotNull()

        // Updating viewToWorldTransform while that stroke is active triggers an unclipped full-view
        // redraw (null modified region) at the updated world-to-view transform.
        val updatedWorldToView =
            Matrix().apply {
                setScale(3f, 3f)
                postTranslate(-20f, 40f)
            }
        manager.viewToWorldTransform = invertMatrix(updatedWorldToView)
        assertThat(renderHelper.lastModifiedRegion).isNull()
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], updatedWorldToView)
    }

    @Test
    fun viewToWorldTransform_changedWhileStrokeInProgress_triggersFullRedrawAndRemapsInputs() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = Matrix(),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).containsExactly(Matrix())
        assertThat(renderHelper.lastModifiedRegion).isNotNull()

        // Pan rendered content by (+100, +50) and scale by 2x while the stroke is in progress.
        val worldToView =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(100f, 50f)
            }
        manager.viewToWorldTransform = invertMatrix(worldToView)
        assertThat(renderHelper.lastModifiedRegion).isNull()
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], worldToView)

        // A stationary pointer at (10, 20) in screen coordinates now maps to viewToWorld(10, 20) =
        // ((10 - 100) / 2, (20 - 50) / 2) = (-45, -15) in stroke coordinates. Prediction is
        // remapped
        // through the same transform: (12, 22) -> (-44, -14).
        clock.advanceByMillis(10L)
        val moveEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_MOVE, 10f, 20f, 0)
        val predictedEvent = MotionEvent.obtain(500L, 518L, MotionEvent.ACTION_MOVE, 12f, 22f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, predictedEvent)
        // Subsequent incremental draw without another transform change returns to clipped drawing.
        assertThat(renderHelper.lastModifiedRegion).isNotNull()
        assertThat(renderHelper.lastEnqueuedPredictedInputs.size).isEqualTo(1)
        assertThat(renderHelper.lastEnqueuedPredictedInputs[0].x).isWithin(1e-4f).of(-44f)
        assertThat(renderHelper.lastEnqueuedPredictedInputs[0].y).isWithin(1e-4f).of(-14f)

        // Finish at the same stationary screen position.
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 10f, 20f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val completedInputs = finishedStrokes[0].stroke
        assertThat(completedInputs.size).isEqualTo(3)
        assertThat(completedInputs[0].x).isWithin(1e-4f).of(10f)
        assertThat(completedInputs[0].y).isWithin(1e-4f).of(20f)
        assertThat(completedInputs[1].x).isWithin(1e-4f).of(-45f)
        assertThat(completedInputs[1].y).isWithin(1e-4f).of(-15f)
        assertThat(completedInputs[2].x).isWithin(1e-4f).of(-45f)
        assertThat(completedInputs[2].y).isWithin(1e-4f).of(-15f)

        val effectiveFinishedTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToView, effectiveFinishedTransform)
        assertMatrixCloseTo(effectiveFinishedTransform, worldToView)
    }

    @Test
    fun viewToWorldTransform_changedWhileStrokeInProgress_withNonIdentityMotionEventToViewTransform() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToView = Matrix().apply { setTranslate(30f, 40f) }
        manager.motionEventToViewTransform = motionEventToView

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = Matrix(),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )

        val worldToView =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(100f, 200f)
            }
        manager.viewToWorldTransform = invertMatrix(worldToView)

        val expectedRenderTransform = Matrix(motionEventToView).apply { postConcat(worldToView) }
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], expectedRenderTransform)

        // Keep the pointer stationary at MotionEvent (10, 20) -> view (40, 60).
        // The new stroke coordinate must map back to view (40, 60) under expectedRenderTransform.
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_UP, 10f, 20f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val upInput = finishedStrokes[0].stroke[1]
        val renderedPoint = floatArrayOf(upInput.x, upInput.y)
        expectedRenderTransform.mapPoints(renderedPoint)
        assertThat(renderedPoint[0]).isWithin(1e-3f).of(40f)
        assertThat(renderedPoint[1]).isWithin(1e-3f).of(60f)
    }

    @Test
    fun viewToWorldAndMotionEventToView_bothChangedMidStroke_doesNotDoubleApply() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToView0 = Matrix().apply { setTranslate(30f, 40f) }
        val worldToMotionEvent =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(5f, 10f)
            }
        val motionEventToWorld = invertMatrix(worldToMotionEvent)
        val worldToView0 = Matrix(worldToMotionEvent).apply { postConcat(motionEventToView0) }
        manager.motionEventToViewTransform = motionEventToView0
        manager.viewToWorldTransform = invertMatrix(worldToView0)

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 15f, 30f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = motionEventToWorld,
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )

        // Simulate a layout shift moving the touch-receiving view relative to InProgressStrokesView
        // while updating viewToWorldTransform to match (as in DocumentActivity's layout listener).
        val motionEventToView1 = Matrix().apply { setTranslate(80f, 100f) }
        val worldToView1 = Matrix(worldToMotionEvent).apply { postConcat(motionEventToView1) }
        manager.motionEventToViewTransform = motionEventToView1
        manager.viewToWorldTransform = invertMatrix(worldToView1)

        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], worldToView1)

        // MotionEvent (25, 50) maps to stroke/world (10, 20) under worldToMotionEvent^-1.
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_UP, 25f, 50f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val upInput = finishedStrokes[0].stroke[1]
        assertThat(upInput.x).isWithin(1e-3f).of(10f)
        assertThat(upInput.y).isWithin(1e-3f).of(20f)

        val effectiveFinishedTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToView1, effectiveFinishedTransform)
        assertMatrixCloseTo(effectiveFinishedTransform, worldToView1)

        val worldToView2 = Matrix().apply { setTranslate(12f, -34f) }
        finishedStrokes[0].fillStrokeToViewTransform(worldToView2, effectiveFinishedTransform)
        assertMatrixCloseTo(effectiveFinishedTransform, worldToView2)
    }

    @Test
    fun motionEventToViewChangedMidStroke_withoutViewToWorldTransform_appliesNewTransformWetAndDried() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToView0 = Matrix().apply { setTranslate(10f, 20f) }
        manager.motionEventToViewTransform = motionEventToView0

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 15f, 30f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = Matrix(),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )

        val motionEventToView1 = Matrix().apply { setTranslate(80f, 100f) }
        manager.motionEventToViewTransform = motionEventToView1

        // Add a point so wet draw runs with the updated motionEventToViewTransform.
        clock.advanceByMillis(10L)
        val moveEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_MOVE, 25f, 50f, 0)
        manager.addToStroke(moveEvent, moveEvent.getPointerId(0), strokeId, prediction = null)
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], motionEventToView1)

        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 35f, 60f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val upInput = finishedStrokes[0].stroke[2]
        assertThat(upInput.x).isWithin(1e-3f).of(35f)
        assertThat(upInput.y).isWithin(1e-3f).of(60f)

        val effectiveFinishedTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(Matrix(), effectiveFinishedTransform)
        assertMatrixCloseTo(effectiveFinishedTransform, motionEventToView1)
    }

    @Test
    fun viewToWorldAndMotionEventToView_returnedToStartViewToWorld_staysAnchoredToStartTransform() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToView0 = Matrix().apply { setTranslate(10f, 20f) }
        val worldToMotionEvent0 = Matrix().apply { setTranslate(5f, 10f) }
        val worldToView0 = Matrix(worldToMotionEvent0).apply { postConcat(motionEventToView0) }
        val viewToWorld0 = invertMatrix(worldToView0)
        manager.motionEventToViewTransform = motionEventToView0
        manager.viewToWorldTransform = viewToWorld0

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 15f, 30f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                motionEventToWorldTransform = invertMatrix(worldToMotionEvent0),
                strokeToWorldTransform = Matrix(),
                shapeSpec = FakeShapeSpec(),
                strokeUnitLengthCm = 0f,
            )

        // Layout shifts motionEventToView0 -> motionEventToView1 (+70, +80) while updating
        // viewToWorldTransform, then the camera pans back so viewToWorldTransform == viewToWorld0.
        val motionEventToView1 = Matrix().apply { setTranslate(80f, 100f) }
        val worldToView1 = Matrix(worldToMotionEvent0).apply { postConcat(motionEventToView1) }
        manager.motionEventToViewTransform = motionEventToView1
        manager.viewToWorldTransform = invertMatrix(worldToView1)
        manager.viewToWorldTransform = viewToWorld0

        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], worldToView0)

        // Under motionEventToView1 (+80, +100) and worldToView0 (+15, +30), world (10, 20) sits at
        // view (25, 50), which is MotionEvent (-55, -50).
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_UP, -55f, -50f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val upInput = finishedStrokes[0].stroke[1]
        assertThat(upInput.x).isWithin(1e-3f).of(10f)
        assertThat(upInput.y).isWithin(1e-3f).of(20f)

        val effectiveFinishedTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToView0, effectiveFinishedTransform)
        assertMatrixCloseTo(effectiveFinishedTransform, worldToView0)
    }

    @Test
    fun viewToWorldTransform_multipleStrokesStartedAtDifferentTransforms_allRenderAtCurrentTransform() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val worldToView0 = Matrix().apply { setTranslate(10f, 20f) }
        val viewToWorld0 = invertMatrix(worldToView0)
        manager.viewToWorldTransform = viewToWorld0
        val down1 = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 100f, 100f, 0)
        val strokeId1 =
            manager.startStroke(
                down1,
                down1.getPointerId(0),
                viewToWorld0,
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        // Move camera while stroke 1 is active, then start stroke 2 at the new camera transform.
        val worldToView1 =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(50f, -10f)
            }
        val viewToWorld1 = invertMatrix(worldToView1)
        manager.viewToWorldTransform = viewToWorld1
        clock.advanceByMillis(10L)
        val down2 = MotionEvent.obtain(510L, 510L, MotionEvent.ACTION_DOWN, 200f, 200f, 0)
        val strokeId2 =
            manager.startStroke(
                down2,
                down2.getPointerId(0),
                viewToWorld1,
                Matrix(),
                FakeShapeSpec(),
                0f,
            )

        // Move camera again while both strokes are in progress.
        val worldToView2 =
            Matrix().apply {
                setScale(3f, 3f)
                postTranslate(-20f, 40f)
            }
        manager.viewToWorldTransform = invertMatrix(worldToView2)

        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(2)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], worldToView2)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[1], worldToView2)

        clock.advanceByMillis(10L)
        val up1 = MotionEvent.obtain(500L, 520L, MotionEvent.ACTION_UP, 100f, 100f, 0)
        val up2 = MotionEvent.obtain(510L, 520L, MotionEvent.ACTION_UP, 200f, 200f, 0)
        manager.finishStroke(up1, up1.getPointerId(0), strokeId1)
        manager.finishStroke(up2, up2.getPointerId(0), strokeId2)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(2)
        val worldToView3 = Matrix().apply { setTranslate(300f, -150f) }
        val outTransform = Matrix()
        for (finished in finishedStrokes) {
            finished.fillStrokeToViewTransform(worldToView2, outTransform)
            assertMatrixCloseTo(outTransform, worldToView2)
            finished.fillStrokeToViewTransform(worldToView3, outTransform)
            assertMatrixCloseTo(outTransform, worldToView3)
        }
    }

    @Test
    fun viewToWorldTransform_withStrokeInputApi_transformsWetAndFinishedStroke() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper) = makeSyncManagerAndHelper(LatencyDataRecorder(), clock)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val baseTransform = Matrix().apply { setTranslate(5f, 10f) }
        val downInput =
            StrokeInput.create(
                x = 1f,
                y = 2f,
                toolType = InputToolType.STYLUS,
                elapsedTimeMillis = 0L,
            )
        val strokeId = manager.startStroke(downInput, FakeShapeSpec(), baseTransform)

        val worldToView =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(20f, 30f)
            }
        manager.viewToWorldTransform = invertMatrix(worldToView)

        val expectedTransform = Matrix(baseTransform).apply { postConcat(worldToView) }
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], expectedTransform)

        val upInput =
            StrokeInput.create(
                x = 3f,
                y = 4f,
                toolType = InputToolType.STYLUS,
                elapsedTimeMillis = 10L,
            )
        manager.finishStroke(upInput, strokeId)
        manager.onStrokeCohortHandoffToHwuiComplete()

        assertThat(finishedStrokes).hasSize(1)
        val outTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToView, outTransform)
        assertMatrixCloseTo(outTransform, expectedTransform)
    }

    @Test
    fun motionEventToViewChangedMidStroke_thenViewToWorldFirstSetDuringDebounce_matchesFinishedStroke() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.setHandoffDebounceDurationMs(50L)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val motionEventToView0 = Matrix().apply { setTranslate(10f, 20f) }
        manager.motionEventToViewTransform = motionEventToView0

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        val motionEventToView1 = Matrix().apply { setTranslate(80f, 100f) }
        manager.motionEventToViewTransform = motionEventToView1
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // First-ever setViewToWorldTransform during debounce should keep front-buffer rendering
        // aligned with the FinishedStroke frozen when the stroke dried under motionEventToView1.
        val worldToViewDuringDebounce = Matrix().apply { setTranslate(75f, -25f) }
        val expected = Matrix(motionEventToView1).apply { postConcat(worldToViewDuringDebounce) }
        manager.viewToWorldTransform = invertMatrix(worldToViewDuringDebounce)
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(renderHelper.lastDrawStrokeToViewTransforms[0], expected)

        clock.advanceByMillis(50L)
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(1)
        val outTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToViewDuringDebounce, outTransform)
        assertMatrixCloseTo(outTransform, expected)
    }

    @Test
    fun viewToWorldTransform_changedWhileStrokeDebouncing_updatesWetLayerAndFinishedStroke() {
        val clock = FakeClock(500_000_000L)
        val (manager, renderHelper, runUiThreadToEndOfFrame) =
            makeAsyncManagerAndHelper(LatencyDataRecorder(), clock)
        manager.setHandoffDebounceDurationMs(50L)
        val finishedStrokes = mutableListOf<FinishedStroke<ImmutableStrokeInputBatch>>()
        manager.addListener { strokes -> finishedStrokes.addAll(strokes) }

        val downEvent = MotionEvent.obtain(500L, 500L, MotionEvent.ACTION_DOWN, 10f, 20f, 0)
        val strokeId =
            manager.startStroke(
                downEvent,
                downEvent.getPointerId(0),
                Matrix(),
                Matrix(),
                FakeShapeSpec(),
                0f,
            )
        clock.advanceByMillis(10L)
        val upEvent = MotionEvent.obtain(500L, 510L, MotionEvent.ACTION_UP, 30f, 40f, 0)
        manager.finishStroke(upEvent, upEvent.getPointerId(0), strokeId)
        renderHelper.runRenderThreadToIdle()
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).isEmpty()

        // While the finished stroke is waiting for handoff debounce, update viewToWorldTransform.
        val worldToViewDuringDebounce = Matrix().apply { setTranslate(75f, -25f) }
        manager.viewToWorldTransform = invertMatrix(worldToViewDuringDebounce)
        renderHelper.runRenderThreadToIdle()
        assertThat(renderHelper.lastModifiedRegion).isNull()
        assertThat(renderHelper.lastDrawStrokeToViewTransforms).hasSize(1)
        assertMatrixCloseTo(
            renderHelper.lastDrawStrokeToViewTransforms[0],
            worldToViewDuringDebounce,
        )

        // Complete debounce so handoff runs, then verify FinishedStroke resolves to both the
        // transform at handoff and any subsequent transform.
        clock.advanceByMillis(50L)
        runUiThreadToEndOfFrame()
        assertThat(finishedStrokes).hasSize(1)
        val outTransform = Matrix()
        finishedStrokes[0].fillStrokeToViewTransform(worldToViewDuringDebounce, outTransform)
        assertMatrixCloseTo(outTransform, worldToViewDuringDebounce)

        val worldToViewAfterHandoff = Matrix().apply { setScale(4f, 4f) }
        finishedStrokes[0].fillStrokeToViewTransform(worldToViewAfterHandoff, outTransform)
        assertMatrixCloseTo(outTransform, worldToViewAfterHandoff)
    }

    private fun invertMatrix(matrix: Matrix): Matrix =
        Matrix().also { assertThat(matrix.invert(it)).isTrue() }

    private fun assertMatrixCloseTo(actual: Matrix, expected: Matrix) {
        val actualValues = FloatArray(9)
        actual.getValues(actualValues)
        val expectedValues = FloatArray(9)
        expected.getValues(expectedValues)
        for (i in actualValues.indices) {
            assertThat(actualValues[i]).isWithin(1e-4f).of(expectedValues[i])
        }
    }

    @Test
    fun fakeRenderHelper_executeOnRenderThread_executesCallbackOnFakeRenderThread() {
        val clock = FakeClock()
        val renderHelper = FakeRenderHelper(clock)
        var executed = false
        val callback = Runnable {
            renderHelper.assertOnRenderThread()
            executed = true
        }

        renderHelper.executeOnRenderThread(callback)
        assertThat(executed).isFalse()
        assertThat(renderHelper.runRenderThreadToIdle()).isTrue()
        assertThat(executed).isTrue()
    }

    @Test
    fun fakeRenderHelper_sync_executeOnRenderThread_executesImmediately() {
        val clock = FakeClock()
        val renderHelper = FakeRenderHelper(clock, synchronous = true)
        var executed = false
        val callback = Runnable {
            renderHelper.assertOnRenderThread()
            executed = true
        }

        renderHelper.executeOnRenderThread(callback)
        assertThat(executed).isTrue()
    }

    private fun runRenderThreadToIdleAfterFlushStarts(
        manager: InProgressStrokesManager<*, *, *>,
        renderHelper: FakeRenderHelper,
    ) {
        val flushInProgress = CountDownLatch(1)
        manager.countDownWhenFlushInProgressTestLatch = flushInProgress
        val backgroundExecutor = Executors.newSingleThreadExecutor()
        backgroundExecutor.execute {
            assertThat(flushInProgress.await(10, TimeUnit.SECONDS)).isTrue()
            renderHelper.runRenderThreadToIdle()
        }
    }

    private fun obtainStylusMotionEventWithAxisRz(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        axisRz: Float,
    ): MotionEvent =
        MotionEvent.obtain(
            /* downTime = */ downTime,
            /* eventTime = */ eventTime,
            /* action = */ action,
            /* pointerCount = */ 1,
            /* pointerProperties = */ arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_STYLUS
                }
            ),
            /* pointerCoords = */ arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    setAxisValue(MotionEvent.AXIS_RZ, axisRz)
                }
            ),
            /* metaState = */ 0,
            /* buttonState = */ 0,
            /* xPrecision = */ 1f,
            /* yPrecision = */ 1f,
            /* deviceId = */ 0,
            /* edgeFlags = */ 0,
            /* source = */ InputDevice.SOURCE_STYLUS,
            /* flags = */ 0,
        )
}

private class FakeClock(var timeNanos: Long = 0L) {
    /** Increments `timeNanos` by 1 nanosecond and returns it. */
    fun getNextTime(): Long {
        timeNanos += 1L
        return timeNanos
    }

    fun getNextMillisTime() = getNextTime() / 1_000_000

    fun advanceByMillis(durationMillis: Long) {
        timeNanos += durationMillis * 1_000_000
    }
}

@OptIn(ExperimentalInkLatencyDataApi::class)
private class LatencyDataRecorder() {
    val recordedData = mutableListOf<LatencyData>()

    fun record(data: LatencyData) {
        val copy =
            LatencyData().apply {
                eventAction = data.eventAction
                strokeAction = data.strokeAction
                strokeId = data.strokeId
                batchSize = data.batchSize
                batchIndex = data.batchIndex
                osDetectsEvent = data.osDetectsEvent
                strokesViewGetsAction = data.strokesViewGetsAction
                strokesViewFinishesDrawCalls = data.strokesViewFinishesDrawCalls
                estimatedPixelPresentationTime = data.estimatedPixelPresentationTime
                canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls =
                    data.canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls
                hwuiInProgressStrokesRenderHelperData.finishesDrawCalls =
                    data.hwuiInProgressStrokesRenderHelperData.finishesDrawCalls
            }
        recordedData.add(copy)
    }
}

private class FakeInProgressStrokePool : InProgressStrokePool<FakeShapeSpec, FakeInProgressShape> {
    private val real = InProgressStrokePoolImpl(FakeShapeWorkflow())
    var obtainCount = 0
        private set

    var recycleCount = 0
        private set

    fun resetTestData() {
        obtainCount = 0
        recycleCount = 0
    }

    override fun obtain(shapeSpec: FakeShapeSpec): FakeInProgressShape {
        obtainCount++
        return real.obtain(shapeSpec)
    }

    override fun recycle(inProgressShape: FakeInProgressShape) {
        recycleCount++
        real.recycle(inProgressShape)
    }
}

/**
 * A fake for [InProgressStrokesRenderHelper] which simulates its typically multi-threaded nature in
 * a single-threaded test by providing hooks to run the queued "render thread" jobs.
 */
@OptIn(ExperimentalInkLatencyDataApi::class)
private class FakeRenderHelper(
    private val clock: FakeClock,
    override val contentsPreservedBetweenDraws: Boolean = true,
    override val supportsDebounce: Boolean = true,
    override val canSynchronouslyWaitForFlush: Boolean = true,
    val synchronous: Boolean = false,
) : InProgressStrokesRenderHelper<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>() {

    var requestDrawCount = 0
        private set

    val lastDrawStrokeToViewTransforms = mutableListOf<Matrix>()

    private val fakeThreadState by threadLocal {
        object {
            var onRenderThread = false
        }
    }

    private val renderThreadRunnables = ConcurrentLinkedQueue<Runnable>()

    var prepareToDrawCount = 0
        private set

    var drawCount = 0
        private set

    var afterDrawCount = 0
        private set

    var lastModifiedRegion: ImmutableBox? = null
        private set

    var lastStartSystemElapsedTimeMillis: Long? = null
        private set

    var lastUpdateSystemElapsedTimeMillis: Long? = null
        private set

    var lastUpdateShapeDurationMillis: Long? = null
        private set

    var lastUpdateCount: Int = 0
        private set

    var lastEnqueuedPredictedInputs: ImmutableStrokeInputBatch = ImmutableStrokeInputBatch.EMPTY
        private set

    var startCohortCount = 0
        private set

    var nextDrawTimeNanos: Long? = null

    private fun Runnable.runOnFakeRenderThread() {
        val oldOnRenderThread = fakeThreadState.onRenderThread
        fakeThreadState.onRenderThread = true
        try {
            run()
        } finally {
            fakeThreadState.onRenderThread = oldOnRenderThread
        }
    }

    fun runSyncOnUiThread(runnable: Runnable) {
        val oldOnRenderThread = fakeThreadState.onRenderThread
        fakeThreadState.onRenderThread = false
        runnable.run()
        fakeThreadState.onRenderThread = oldOnRenderThread
    }

    override fun executeOnRenderThread(runnable: Runnable) {
        check(!fakeThreadState.onRenderThread)
        if (synchronous) {
            runnable.runOnFakeRenderThread()
        } else {
            renderThreadRunnables.offer(runnable)
        }
    }

    private val drawRunnable = Runnable {
        callback.onDraw(nextDrawTimeNanos ?: clock.getNextTime())
        callback.onDrawComplete()
        callback.setCustomLatencyDataField { data: LatencyData, timeNanos: Long ->
            data.canvasFrontBufferStrokesRenderHelperData.finishesDrawCalls = timeNanos
        }
        callback.reportEstimatedPixelPresentationTime(clock.getNextTime())
        callback.handOffAllLatencyData()
    }

    fun runNextRenderThreadRunnable(): Boolean {
        val runnable = renderThreadRunnables.poll() ?: return false
        runnable.runOnFakeRenderThread()
        return true
    }

    fun runRenderThreadToIdle(): Boolean {
        var ranAny = false
        while (true) {
            renderThreadRunnables.poll()?.runOnFakeRenderThread() ?: break
            ranAny = true
        }
        return ranAny
    }

    override fun assertOnRenderThread() {
        check(fakeThreadState.onRenderThread)
    }

    override fun requestDraw() {
        requestDrawCount++
        executeOnRenderThread(drawRunnable)
    }

    override fun prepareToDrawInModifiedRegion(modifiedRegionInMainView: MutableBox?) {
        assertOnRenderThread()
        prepareToDrawCount++
        lastDrawStrokeToViewTransforms.clear()
        lastModifiedRegion = modifiedRegionInMainView?.toImmutable()
    }

    override fun drawInModifiedRegion(
        inProgressShape: FakeInProgressShape,
        strokeToMainViewTransform: Matrix,
    ) {
        assertOnRenderThread()
        drawCount++
        lastDrawStrokeToViewTransforms.add(Matrix(strokeToMainViewTransform))
        lastStartSystemElapsedTimeMillis = inProgressShape.startSystemElapsedTimeMillis
        lastUpdateSystemElapsedTimeMillis = inProgressShape.lastUpdateSystemElapsedTimeMillis
        lastUpdateShapeDurationMillis = inProgressShape.lastUpdateShapeDurationMillis
        lastUpdateCount = inProgressShape.updateCount
        lastEnqueuedPredictedInputs = inProgressShape.lastEnqueuedPredictedInputs
    }

    override fun afterDrawInModifiedRegion() {
        assertOnRenderThread()
        afterDrawCount++
    }

    override fun startCohort() {
        assertOnRenderThread()
        startCohortCount++
    }

    override fun requestStrokeCohortHandoffToHwui(
        cohort: List<FinishedStroke<ImmutableStrokeInputBatch>>
    ) {
        check(!fakeThreadState.onRenderThread)
        callback.onStrokeCohortHandoffToHwui(cohort)
        callback.onStrokeCohortHandoffToHwuiComplete()
    }
}
