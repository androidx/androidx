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
import android.os.SystemClock
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.collection.emptyFloatList
import androidx.collection.floatListOf
import androidx.graphics.surface.SurfaceControlCompat
import androidx.ink.authoring.ExperimentalInkLatencyDataApi
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InkInProgressShape
import androidx.ink.authoring.internal.CanvasInProgressStrokesRenderHelperV33.Bounds
import androidx.ink.brush.Brush
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.StockBrushes
import androidx.ink.geometry.MutableBox
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import androidx.test.espresso.Espresso.onIdle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

/**
 * Logic test of [CanvasInProgressStrokesRenderHelperV33]. Runs on an emulator to avoid issues with
 * APIs like SurfaceControl and SurfaceControl.Transaction, which don't have Robolectric shadows or
 * other fakes. The interactions with those objects can't really be verified, so this test will
 * focus on its public API rather than system side effects - namely, calling functions and verifying
 * that the appropriate callbacks are executed. Although this is an emulator test, it does not do
 * any screenshot comparison. That is the role of [InProgressStrokesViewTest], which is a bit higher
 * level but covers the functionality of [CanvasInProgressStrokesRenderHelperV33] in a different way
 * than this test.
 */
@OptIn(ExperimentalInkLatencyDataApi::class, ExperimentalInkAnimationApi::class)
@RunWith(AndroidJUnit4::class)
@MediumTest
@SdkSuppress(
    maxSdkVersion = Build.VERSION_CODES.TIRAMISU,
    minSdkVersion = Build.VERSION_CODES.TIRAMISU,
)
class CanvasInProgressStrokesRenderHelperV33Test {

    @get:Rule
    val activityScenarioRule =
        ActivityScenarioRule(CanvasInProgressStrokesRenderHelperV33TestActivity::class.java)

    lateinit internal var mockCallback: InProgressStrokesRenderHelper.Callback<Stroke>
    lateinit internal var mockRenderer: CanvasStrokeRenderer

    @Before
    fun setUp() {
        activityScenarioRule.scenario.onActivity { activity ->
            mockCallback = activity.mockCallback
            mockRenderer = activity.mockRenderer
        }
        // Complete initialization and assert that initialization logic is run on both UI and render
        // threads.
        val ranAnyOnUiThread = AtomicBoolean(false)
        val ranAnyOnRenderThread = AtomicBoolean(false)
        val awaitResumeLatch = CountDownLatch(1)
        withActivity { activity ->
            activity.renderHelper.countDownAfterHandoffsResumedTestLatch = awaitResumeLatch
        }
        awaitLatchWhilePumpingFakeThreads(
            latch = awaitResumeLatch,
            onUiTaskRan = { ranAnyOnUiThread.set(true) },
            onRenderTaskRan = { ranAnyOnRenderThread.set(true) },
        )
        assertThat(ranAnyOnUiThread.get()).isTrue()
        assertThat(ranAnyOnRenderThread.get()).isTrue()
    }

    @Test
    fun init_shouldAddSurfaceView() {
        withActivity { activity ->
            assertThat(activity.mainView.childCount).isEqualTo(1)
            assertThat(activity.mainView.getChildAt(0)).isInstanceOf(SurfaceView::class.java)
        }
    }

    @Test
    fun requestDraw_whenNotInitialized_schedulesTaskOnRenderThread() {
        withActivity { activity ->
            activity.renderHelper.requestDraw()
            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()
        }
    }

    @Test
    fun requestDraw_runsCallbackOnDrawAndOnDrawComplete() {
        withActivity { activity ->
            activity.renderHelper.requestDraw()

            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()
            verify(mockCallback).onDraw(1_000_000_000L)
            verify(mockCallback).onDrawComplete()
        }
    }

    @Test
    fun requestDraw_whenCalledAgainBeforeDrawFinished_nextDrawIsQueuedAndBothHandOffLatencyData() {
        withActivity { activity ->
            // Run pending initialization tasks.
            activity.fakeThreads.runRenderThreadToIdle()

            // Two draw requests, with a render thread executions for each of their top level render
            // thread scheduled tasks.
            activity.renderHelper.requestDraw()
            activity.renderHelper.requestDraw()
            assertThat(activity.fakeThreads.runRenderThreadOnce()).isTrue()
            assertThat(activity.fakeThreads.runRenderThreadOnce()).isTrue()

            // onDraw and onDrawComplete executed just for the first draw request.
            verify(mockCallback, times(1)).onDraw(any())
            verify(mockCallback, times(1)).onDrawComplete()
            verify(mockCallback, never()).setCustomLatencyDataField(any())
            verify(mockCallback, never()).handOffAllLatencyData()
        }

        // The draw request may be async outside of our code's control, so wait for it to finish,
        // and run any render thread tasks that it enqueues.
        var ranAnyOnRenderThread = false
        for (i in 0 until 3) {
            onIdle()
            withActivity { activity ->
                if (activity.fakeThreads.runRenderThreadToIdle()) {
                    ranAnyOnRenderThread = true
                }
            }
            SystemClock.sleep(1000)
        }
        assertThat(ranAnyOnRenderThread).isTrue()

        // Now the second draw was able to execute onDraw and onDrawComplete.
        verify(mockCallback, times(2)).onDraw(any())
        verify(mockCallback, times(2)).onDrawComplete()
        verify(mockCallback, times(2)).setCustomLatencyDataField(any())
        verify(mockCallback, times(2)).handOffAllLatencyData()
    }

    @Test
    fun drawInModifiedRegion_callsRenderer() {
        withActivity { activity ->
            whenever(mockCallback.onDraw(any())).then {
                activity.renderHelper.prepareToDrawInModifiedRegion(MutableBox())
                activity.renderHelper.drawInModifiedRegion(InkInProgressShape(), Matrix())
                activity.renderHelper.afterDrawInModifiedRegion()
            }

            activity.renderHelper.requestDraw()
            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()

            verify(mockCallback, times(1)).onDraw(any())
            verify(mockRenderer, times(1))
                .draw(any(), any<InProgressStroke>(), any<Matrix>(), any<Long>())
            verify(mockCallback, times(1)).onDrawComplete()
        }
    }

    @Test
    fun requestStrokeCohortHandoffToHwui_shouldExecuteCallbackHandoffAndPauseHandoffs() {
        // Handoffs are paused during initialization and unpaused when the viewport is initialized,
        // to ensure that unpause happens if the preivous viewport was removed mid-handoff.
        verify(mockCallback).pauseStrokeCohortHandoffs()
        verify(mockCallback).resumeStrokeCohortHandoffs()
        clearInvocations(mockCallback)

        withActivity { activity ->
            val brush = Brush(family = StockBrushes.marker(), size = 10f, epsilon = 0.1f)
            val stroke = Stroke(brush, ImmutableStrokeInputBatch.EMPTY)
            val cohort = listOf(FinishedStroke(InProgressStrokeId(), stroke, Matrix()))
            // This kicks off the handoff process which goes back and forth between the render and
            // UI threads. resumeStrokeCohortHandoffs() is called at the end when the inactive
            // buffer is cleared and ready for the next handoff.
            activity.renderHelper.requestStrokeCohortHandoffToHwui(cohort)
            verify(mockCallback).pauseStrokeCohortHandoffs()
            verify(mockCallback).onStrokeCohortHandoffToHwui(cohort)
            verify(mockCallback).onStrokeCohortHandoffToHwuiComplete()
            assertThat(activity.fakeThreads.uiThreadDelayedTaskCount()).isEqualTo(0)
            assertThat(activity.fakeThreads.uiThreadReadyTaskCount()).isEqualTo(0)
        }

        // The next draw happens outside of our fake threads, so we need to wait for the transaction
        // to be committed, running any tasks enqueued on the fakes.
        awaitActivityCondition { activity ->
            // Not running the UI thread because handoff needs to be able to complete and
            // handoffs be unpaused while the UI thread is waiting during flush.
            activity.fakeThreads.runRenderThreadToIdle()
            activity.fakeThreads.renderThreadDelayedTaskCount() > 0
        }

        val resumeLatch = CountDownLatch(1)
        withActivity { activity ->
            // Delayed handoff to clear happens on the render thread.
            assertThat(activity.fakeThreads.uiThreadDelayedTaskCount()).isEqualTo(0)
            assertThat(activity.fakeThreads.uiThreadReadyTaskCount()).isEqualTo(0)
            assertThat(activity.fakeThreads.renderThreadDelayedTaskCount()).isEqualTo(1)
            assertThat(activity.fakeThreads.renderThreadReadyTaskCount()).isEqualTo(0)
            activity.renderHelper.countDownAfterHandoffsResumedTestLatch = resumeLatch
            activity.fakeThreads.clock.currentTimeMillis += 1000
            assertThat(activity.fakeThreads.renderThreadDelayedTaskCount()).isEqualTo(0)
            assertThat(activity.fakeThreads.renderThreadReadyTaskCount()).isEqualTo(1)
            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()
        }

        // Once again have to wait for the actual draw that does the clear, handoffs are unpaused in
        // a callback after the draw finishes.
        awaitActivityCondition { activity ->
            // Again, want to make sure this isn't dependent on doing anything on the UI thread, so
            // it can get all the way to `resumeStrokeCohortHandoffs` while the UI thread is
            // blocked.
            activity.fakeThreads.runRenderThreadToIdle()
            resumeLatch.count == 0L
        }

        // At the end of the process
        verify(mockCallback).resumeStrokeCohortHandoffs()
    }

    @Test
    fun requestStrokeCohortHandoffToHwui_afterViewDetached_deliversImmediatelyWithoutPausing() {
        clearInvocations(mockCallback)
        val firstCohort = createTestCohort()
        withActivity { activity ->
            activity.rootView.removeView(activity.mainView)
            activity.renderHelper.requestStrokeCohortHandoffToHwui(firstCohort)
        }
        verify(mockCallback).onStrokeCohortHandoffToHwui(firstCohort)
        verify(mockCallback).onStrokeCohortHandoffToHwuiComplete()
        verify(mockCallback, never()).pauseStrokeCohortHandoffs()

        // Re-attach the view, wait for the new viewport to finish initializing, and verify
        // subsequent draws and handoffs still succeed.
        val awaitResumeLatch = CountDownLatch(1)
        withActivity { activity ->
            activity.renderHelper.countDownAfterHandoffsResumedTestLatch = awaitResumeLatch
            activity.rootView.addView(activity.mainView)
        }
        awaitLatchWhilePumpingFakeThreads(awaitResumeLatch)

        clearInvocations(mockCallback)
        val secondCohort = createTestCohort()
        withActivity { activity ->
            activity.renderHelper.requestDraw()
            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()
            activity.renderHelper.requestStrokeCohortHandoffToHwui(secondCohort)
        }
        verify(mockCallback).onDraw(any())
        verify(mockCallback).onDrawComplete()
        verify(mockCallback).pauseStrokeCohortHandoffs()
        verify(mockCallback).onStrokeCohortHandoffToHwui(secondCohort)
        verify(mockCallback).onStrokeCohortHandoffToHwuiComplete()
    }

    @Test
    fun requestStrokeCohortHandoffToHwui_whenBuffersStateNotInitialized_deliversImmediately() {
        withActivity { activity ->
            activity.fakeThreads.runUiThreadToIdle()
            activity.fakeThreads.runRenderThreadToIdle()
            clearInvocations(mockCallback)
            activity.mainView.layoutParams =
                FrameLayout.LayoutParams(activity.mainView.width / 2, activity.mainView.height / 2)
        }
        awaitNewViewportInitializationQueued()
        verify(mockCallback).pauseStrokeCohortHandoffs()
        clearInvocations(mockCallback)

        val cohort = createTestCohort()
        withActivity { activity -> activity.renderHelper.requestStrokeCohortHandoffToHwui(cohort) }
        verify(mockCallback).onStrokeCohortHandoffToHwui(cohort)
        verify(mockCallback).onStrokeCohortHandoffToHwuiComplete()
        verify(mockCallback, never()).pauseStrokeCohortHandoffs()
    }

    @Test
    fun onViewDetachedFromWindow_duringInFlightHandoff_resumesPausedHandoffsOnce() {
        clearInvocations(mockCallback)
        val cohort = createTestCohort()
        withActivity { activity ->
            activity.renderHelper.requestStrokeCohortHandoffToHwui(cohort)
            verify(mockCallback).pauseStrokeCohortHandoffs()
            verify(mockCallback, never()).resumeStrokeCohortHandoffs()
        }

        // Wait for the hide transaction to commit and enqueue the delayed clear, without advancing
        // the fake clock so onInactiveBufferHidden() has not run yet.
        awaitActivityCondition { activity ->
            activity.fakeThreads.runRenderThreadToIdle()
            activity.fakeThreads.renderThreadDelayedTaskCount() > 0
        }
        verify(mockCallback, never()).resumeStrokeCohortHandoffs()

        withActivity { activity ->
            activity.rootView.removeView(activity.mainView)
            verify(mockCallback, times(1)).resumeStrokeCohortHandoffs()
        }

        for (i in 0 until 3) {
            onIdle()
            withActivity { activity ->
                activity.fakeThreads.clock.currentTimeMillis += 1000
                activity.fakeThreads.runRenderThreadToIdle()
                activity.fakeThreads.runUiThreadToIdle()
            }
            SystemClock.sleep(250)
        }
        verify(mockCallback, times(1)).resumeStrokeCohortHandoffs()
    }

    @Test
    fun onViewDetachedFromWindow_duringViewportInitialization_resumesPausedHandoffsOnce() {
        withActivity { activity ->
            activity.fakeThreads.runUiThreadToIdle()
            activity.fakeThreads.runRenderThreadToIdle()
            clearInvocations(mockCallback)
            activity.mainView.layoutParams =
                FrameLayout.LayoutParams(activity.mainView.width / 2, activity.mainView.height / 2)
        }
        awaitNewViewportInitializationQueued()
        verify(mockCallback).pauseStrokeCohortHandoffs()
        verify(mockCallback, never()).resumeStrokeCohortHandoffs()

        withActivity { activity ->
            activity.rootView.removeView(activity.mainView)
            verify(mockCallback, times(1)).resumeStrokeCohortHandoffs()
        }

        for (i in 0 until 3) {
            onIdle()
            withActivity { activity ->
                activity.fakeThreads.runRenderThreadToIdle()
                activity.fakeThreads.runUiThreadToIdle()
            }
            SystemClock.sleep(250)
        }
        verify(mockCallback, times(1)).resumeStrokeCohortHandoffs()
    }

    @Test
    fun onViewDetachedFromWindow_whenHandoffsNotPaused_doesNotCallResumeHandoffs() {
        clearInvocations(mockCallback)
        withActivity { activity -> activity.rootView.removeView(activity.mainView) }
        verify(mockCallback, never()).resumeStrokeCohortHandoffs()
    }

    @Test
    fun onViewDetachedFromWindow_shouldRemoveSurfaceView() {
        withActivity { activity ->
            assertThat(activity.mainView.childCount).isEqualTo(1)
            activity.rootView.removeView(activity.mainView)
            assertThat(activity.mainView.childCount).isEqualTo(0)
        }
    }

    @Test
    fun onViewAttachedToWindow_shouldAddSurfaceView() {
        withActivity { activity ->
            activity.rootView.removeView(activity.mainView)
            assertThat(activity.mainView.childCount).isEqualTo(0)
        }
    }

    @Test
    fun surfaceChanged_withNewBounds_reusesRenderThread() {
        withActivity { activity ->
            assertThat(activity.fakeThreads.renderThreadExecutorFactoryCallCount).isEqualTo(1)
            assertThat(activity.fakeThreads.renderThreadIsShutdown()).isFalse()
            activity.mainView.layoutParams =
                FrameLayout.LayoutParams(activity.mainView.width / 2, activity.mainView.height / 2)
        }

        onIdle()

        for (i in 0 until 3) {
            onIdle()
            withActivity { activity -> activity.fakeThreads.runRenderThreadToIdle() }
            SystemClock.sleep(250)
        }

        withActivity { activity ->
            assertThat(activity.fakeThreads.renderThreadExecutorFactoryCallCount).isEqualTo(1)
            assertThat(activity.fakeThreads.renderThreadIsShutdown()).isFalse()
        }
    }

    @Test
    fun onViewDetachedFromWindow_shutsDownRenderThreadAfterCleanup() {
        withActivity { activity ->
            assertThat(activity.fakeThreads.renderThreadExecutorFactoryCallCount).isEqualTo(1)
            assertThat(activity.fakeThreads.renderThreadIsShutdown()).isFalse()
            activity.rootView.removeView(activity.mainView)
        }

        awaitActivityCondition { activity ->
            activity.fakeThreads.runRenderThreadToIdle()
            activity.fakeThreads.renderThreadIsShutdown()
        }

        withActivity { activity ->
            assertThat(activity.fakeThreads.renderThreadIsShutdown()).isTrue()
            activity.rootView.addView(activity.mainView)
            assertThat(activity.fakeThreads.renderThreadExecutorFactoryCallCount).isEqualTo(2)
            assertThat(activity.fakeThreads.renderThreadIsShutdown()).isFalse()
        }
    }

    @Test
    fun boundsInit_handlesAllRotationTransformHints() {
        val mainViewWidth = 111
        val mainViewHeight = 444

        with(
            Bounds(
                mainViewWidth = mainViewWidth,
                mainViewHeight = mainViewHeight,
                mainViewTransformHint = SurfaceControlCompat.BUFFER_TRANSFORM_IDENTITY,
                requestedFrameRate = null,
            )
        ) {
            assertThat(bufferWidth).isEqualTo(mainViewWidth)
            assertThat(bufferHeight).isEqualTo(mainViewHeight)
            assertThat(rendererTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_IDENTITY)
            assertThat(surfaceTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_IDENTITY)
        }

        with(
            Bounds(
                mainViewWidth = mainViewWidth,
                mainViewHeight = mainViewHeight,
                mainViewTransformHint = SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_180,
                requestedFrameRate = null,
            )
        ) {
            assertThat(bufferWidth).isEqualTo(mainViewWidth)
            assertThat(bufferHeight).isEqualTo(mainViewHeight)
            assertThat(rendererTransform)
                .isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_180)
            assertThat(surfaceTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_180)
        }

        with(
            Bounds(
                mainViewWidth = mainViewWidth,
                mainViewHeight = mainViewHeight,
                mainViewTransformHint = SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90,
                requestedFrameRate = null,
            )
        ) {
            assertThat(bufferWidth).isEqualTo(mainViewHeight)
            assertThat(bufferHeight).isEqualTo(mainViewWidth)
            assertThat(rendererTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90)
            assertThat(surfaceTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_270)
        }

        with(
            Bounds(
                mainViewWidth = mainViewWidth,
                mainViewHeight = mainViewHeight,
                mainViewTransformHint = SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_270,
                requestedFrameRate = null,
            )
        ) {
            assertThat(bufferWidth).isEqualTo(mainViewHeight)
            assertThat(bufferHeight).isEqualTo(mainViewWidth)
            assertThat(rendererTransform)
                .isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_270)
            assertThat(surfaceTransform).isEqualTo(SurfaceControlCompat.BUFFER_TRANSFORM_ROTATE_90)
        }

        with(
            Bounds(
                mainViewWidth = mainViewWidth,
                mainViewHeight = mainViewHeight,
                // Unsupported value
                mainViewTransformHint = SurfaceControlCompat.BUFFER_TRANSFORM_MIRROR_HORIZONTAL,
                requestedFrameRate = null,
            )
        ) {
            assertThat(bufferWidth).isEqualTo(mainViewWidth)
            assertThat(bufferHeight).isEqualTo(mainViewHeight)
            assertThat(rendererTransform).isNull()
            assertThat(surfaceTransform).isNull()
        }
    }

    @Test
    fun selectMaxRefreshRate_prefersHighestSeamlessAlternativeOverFallback() {
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 60F,
                    alternativeRefreshRates = floatListOf(90F),
                    sameResolutionRefreshRates = floatListOf(60F, 90F, 144F),
                )
            )
            .isEqualTo(90F)
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 120F,
                    alternativeRefreshRates = floatListOf(60F),
                    sameResolutionRefreshRates = floatListOf(60F, 120F),
                )
            )
            .isEqualTo(120F)
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 59.94F,
                    alternativeRefreshRates = floatListOf(119.88F),
                    sameResolutionRefreshRates = floatListOf(59.94F, 119.88F),
                )
            )
            .isEqualTo(119.88F)
    }

    @Test
    fun selectMaxRefreshRate_fallsBackToSameResolutionWhenNoAlternatives() {
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 60F,
                    alternativeRefreshRates = emptyFloatList(),
                    sameResolutionRefreshRates = floatListOf(60F, 120F),
                )
            )
            .isEqualTo(120F)
    }

    @Test
    fun selectMaxRefreshRate_handlesSingleModeAndEmptyRates() {
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 120F,
                    alternativeRefreshRates = emptyFloatList(),
                    sameResolutionRefreshRates = floatListOf(120F),
                )
            )
            .isEqualTo(120F)
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = 120F,
                    alternativeRefreshRates = emptyFloatList(),
                    sameResolutionRefreshRates = emptyFloatList(),
                )
            )
            .isEqualTo(120F)
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = null,
                    alternativeRefreshRates = emptyFloatList(),
                    sameResolutionRefreshRates = floatListOf(120F),
                )
            )
            .isEqualTo(120F)
        assertThat(
                CanvasInProgressStrokesRenderHelperV33.selectMaxRefreshRate(
                    currentRefreshRate = null,
                    alternativeRefreshRates = emptyFloatList(),
                    sameResolutionRefreshRates = emptyFloatList(),
                )
            )
            .isNull()
    }

    @Test
    fun getMaxRequestedFrameRate_handlesNullAndActiveDisplay() {
        assertThat(CanvasInProgressStrokesRenderHelperV33.getMaxRequestedFrameRate(null)).isNull()
        withActivity { activity ->
            val rate =
                CanvasInProgressStrokesRenderHelperV33.getMaxRequestedFrameRate(
                    activity.mainView.display
                )
            assertThat(rate).isNotNull()
            assertThat(rate).isGreaterThan(0F)
            assertThat(rate).isAtLeast(activity.mainView.display.mode.refreshRate)
        }
    }

    @Test
    fun executeOnRenderThread_shouldExecute() {
        var executed = false
        withActivity { activity ->
            val callback = Runnable {
                activity.renderHelper.assertOnRenderThread()
                executed = true
            }
            activity.renderHelper.executeOnRenderThread(callback)
            assertThat(executed).isFalse()
            assertThat(activity.fakeThreads.runRenderThreadToIdle()).isTrue()
            assertThat(executed).isTrue()
        }
    }

    private fun createTestCohort(): List<FinishedStroke<Stroke>> {
        val brush = Brush(family = StockBrushes.marker(), size = 10f, epsilon = 0.1f)
        val stroke = Stroke(brush, ImmutableStrokeInputBatch.EMPTY)
        return listOf(FinishedStroke(InProgressStrokeId(), stroke, Matrix()))
    }

    private fun awaitNewViewportInitializationQueued() {
        awaitActivityCondition { activity -> activity.fakeThreads.renderThreadReadyTaskCount() > 0 }
    }

    private fun awaitActivityCondition(
        timeoutMs: Long = DEFAULT_WAIT_TIMEOUT_MS,
        condition: (CanvasInProgressStrokesRenderHelperV33TestActivity) -> Boolean,
    ) {
        val deadlineMillis = SystemClock.uptimeMillis() + timeoutMs
        var satisfied = false
        while (!satisfied && SystemClock.uptimeMillis() < deadlineMillis) {
            onIdle()
            withActivity { activity -> satisfied = condition(activity) }
            if (!satisfied) {
                SystemClock.sleep(POLL_INTERVAL_MS)
            }
        }
        assertThat(satisfied).isTrue()
    }

    /**
     * Blocks the instrumentation thread waiting up to [DEFAULT_WAIT_TIMEOUT_MS] for [latch] to
     * reach zero while a background thread repeatedly pumps ready tasks on the activity's fake UI
     * and render executors (at most one ready task per executor per [withActivity] turn, sleeping
     * [IDLE_PUMP_SLEEP_MS] when both queues are empty).
     *
     * Stops and awaits termination of the pumping thread (also up to [DEFAULT_WAIT_TIMEOUT_MS])
     * before returning, failing with an assertion error if either wait times out.
     *
     * @param latch Signals completion of the asynchronous operation being driven.
     * @param onUiTaskRan Invoked on the activity main thread immediately after each fake UI task
     *   runs.
     * @param onRenderTaskRan Invoked on the activity main thread immediately after each fake render
     *   task runs.
     */
    private fun awaitLatchWhilePumpingFakeThreads(
        latch: CountDownLatch,
        onUiTaskRan: () -> Unit = {},
        onRenderTaskRan: () -> Unit = {},
    ) {
        val backgroundExecutor = Executors.newSingleThreadExecutor()
        val awaitingLatch = AtomicBoolean(true)
        backgroundExecutor.execute {
            while (awaitingLatch.get()) {
                var ranAny = false
                withActivity { activity ->
                    if (activity.fakeThreads.runUiThreadOnce()) {
                        onUiTaskRan()
                        ranAny = true
                    }
                    if (activity.fakeThreads.runRenderThreadOnce()) {
                        onRenderTaskRan()
                        ranAny = true
                    }
                }
                // Yield briefly when both fake queues are empty instead of saturating the Android
                // main thread Looper with tight synchronous onActivity() calls while waiting for
                // surfaceChanged or SurfaceFlinger transaction commits.
                if (!ranAny) {
                    SystemClock.sleep(IDLE_PUMP_SLEEP_MS)
                }
            }
        }
        try {
            assertThat(latch.await(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        } finally {
            awaitingLatch.set(false)
            // shutdownNow() _could_ do more to stop the existing task (e.g. interrupt the thread),
            // but it's not guaranteed to and doesn't seem to on at least some of the emulators this
            // test is running on.
            backgroundExecutor.shutdown()
            assertThat(
                    backgroundExecutor.awaitTermination(
                        DEFAULT_WAIT_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS,
                    )
                )
                .isTrue()
        }
    }

    private companion object {
        /**
         * Backoff delay in [awaitLatchWhilePumpingFakeThreads] when neither fake queue has work.
         */
        const val IDLE_PUMP_SLEEP_MS = 10L
        /** Delay between consecutive condition checks in [awaitActivityCondition]. */
        const val POLL_INTERVAL_MS = 50L
        /** Default timeout for condition polling, latch waits, and pump-thread termination. */
        const val DEFAULT_WAIT_TIMEOUT_MS = 10_000L
    }

    private fun withActivity(block: (CanvasInProgressStrokesRenderHelperV33TestActivity) -> Unit) {
        activityScenarioRule.scenario.onActivity { activity ->
            activity.fakeThreads.runOnUiThread {
                // Code run within onActivity can be considered to be on the UI thread for
                // assertions. There is no equivalent of this for the render thread, since the
                // render thread is only accessed by scheduling tasks on the render thread
                // executors, while the UI thread is used by all many standard system callbacks.
                block(activity)
            }
        }
    }
}
