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

package androidx.ink.authoring

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ColorInt
import androidx.ink.authoring.testing.MultiTouchInputCreator
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.Stroke
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onIdle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.screenshot.AndroidXScreenshotTestRule
import androidx.test.screenshot.assertAgainstGolden
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import org.junit.Before
import org.junit.Rule
import org.junit.rules.ErrorCollector

/** Base class for emulator-based tests using [InProgressStrokesView]. */
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
@OptIn(InkInternalOnlyApi::class, ExperimentalInkHandoffApi::class)
open class InProgressStrokesViewTestBase {

    @get:Rule
    val activityScenarioRule = ActivityScenarioRule(InProgressStrokesViewTestActivity::class.java)

    private val context = ApplicationProvider.getApplicationContext<Context>()

    protected val finishedStrokeCohorts = CopyOnWriteArrayList<Map<InProgressStrokeId, Stroke>>()
    private val onStrokesFinishedListener =
        object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                finishedStrokeCohorts.add(strokes)
            }
        }

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule(SCREENSHOT_GOLDEN_DIRECTORY)

    /**
     * Accumulates results for the entire test to minimize how often the tests need to be repeated
     * when updates to the goldens are necessary.
     */
    @get:Rule val errorCollector = ErrorCollector()

    @Before
    fun setup() {
        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.eagerInit()
            activity.inProgressStrokesView.addFinishedStrokesListener(onStrokesFinishedListener)
        }
        // Wait for layout and SurfaceView creation without blocking the UI thread so
        // surfaceChanged()
        // can run before the initial render-thread sync.
        awaitCondition({ "Expected InProgressStrokesView surface to be ready" }) {
            var ready = false
            activityScenarioRule.scenario.onActivity { activity ->
                val view = activity.inProgressStrokesView
                val surfaceReady =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val surfaceView = view.findDescendantSurfaceView()
                        surfaceView != null &&
                            surfaceView.holder.surface.isValid &&
                            !surfaceView.holder.surfaceFrame.isEmpty
                    } else {
                        true
                    }
                ready = view.isAttachedToWindow && view.width > 0 && view.height > 0 && surfaceReady
            }
            ready
        }
        onIdle()
        activityScenarioRule.scenario.onActivity { activity ->
            activity.inProgressStrokesView.sync(DEFAULT_WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
    }

    protected fun runMultiTouchGesture(
        inputStream: MultiTouchInputCreator,
        actionToCancel: Int? = null,
    ) {
        activityScenarioRule.scenario.onActivity { activity ->
            val pointerIdToStrokeId = mutableMapOf<Int, InProgressStrokeId>()
            inputStream.runGestureWith { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        val pointerIndex = event.actionIndex
                        val pointerId = event.getPointerId(pointerIndex)
                        pointerIdToStrokeId[pointerId] =
                            activity.inProgressStrokesView.startStroke(
                                event,
                                pointerId,
                                basicBrush(color = BRUSH_COLORS[pointerIdToStrokeId.size]),
                            )
                    }
                    MotionEvent.ACTION_MOVE -> {
                        for (pointerIndex in 0 until event.pointerCount) {
                            val pointerId = event.getPointerId(pointerIndex)
                            val strokeId = checkNotNull(pointerIdToStrokeId[pointerId])
                            activity.inProgressStrokesView.addToStroke(
                                event,
                                pointerId,
                                strokeId,
                                prediction = null,
                            )
                        }
                    }
                    MotionEvent.ACTION_POINTER_UP,
                    MotionEvent.ACTION_UP -> {
                        val pointerIndex = event.actionIndex
                        val pointerId = event.getPointerId(pointerIndex)
                        val strokeId = checkNotNull(pointerIdToStrokeId[pointerId])
                        if (event.actionMasked == actionToCancel) {
                            activity.inProgressStrokesView.cancelStroke(strokeId, event)
                        } else {
                            activity.inProgressStrokesView.finishStroke(event, pointerId, strokeId)
                        }
                    }
                }
            }
        }
    }

    /**
     * Polls [condition] on the instrumentation thread until it returns `true` or [timeoutMs]
     * elapses, without blocking the UI thread so Choreographer frames and async handoffs can make
     * progress.
     */
    protected fun awaitCondition(
        message: () -> String,
        timeoutMs: Long = DEFAULT_WAIT_TIMEOUT_MS,
        condition: () -> Boolean,
    ) {
        val deadlineMillis = SystemClock.uptimeMillis() + timeoutMs
        while (!condition() && SystemClock.uptimeMillis() < deadlineMillis) {
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        if (!condition()) {
            throw AssertionError(message())
        }
    }

    protected fun awaitFinishedStrokeCohorts(
        expectedCount: Int,
        timeoutMs: Long = DEFAULT_WAIT_TIMEOUT_MS,
    ) {
        awaitCondition(
            message = {
                "Expected at least $expectedCount finished stroke cohort(s), " +
                    "but got ${finishedStrokeCohorts.size}"
            },
            timeoutMs = timeoutMs,
        ) {
            finishedStrokeCohorts.size >= expectedCount
        }
    }

    private fun View.findDescendantSurfaceView(): SurfaceView? {
        if (this is SurfaceView) return this
        if (this is ViewGroup) {
            for (i in 0 until childCount) {
                getChildAt(i).findDescendantSurfaceView()?.let {
                    return it
                }
            }
        }
        return null
    }

    /**
     * Waits for actions to complete, both on the render thread and the UI thread, for a specified
     * period of time. The default time is 1 second.
     */
    protected fun yieldingSleep(timeMs: Long = 1000) {
        onIdle()
        activityScenarioRule.scenario.onActivity { activity ->
            // Ensures that everything in the action queue before this point has been processed.
            activity.inProgressStrokesView.sync(timeMs, TimeUnit.MILLISECONDS)
        }
        repeat((timeMs / SLEEP_INTERVAL_MS).toInt()) {
            onIdle()
            SystemClock.sleep(SLEEP_INTERVAL_MS)
        }
    }

    /**
     * Take screenshots of the entire device rather than just a View in order to include all layers
     * being composed on screen. This will include the front buffer layer.
     * [InProgressStrokesViewTestActivity] is set up to exclude parts of the screen that are
     * irrelevant and may just cause flakes, such as the status bar and toolbar.
     */
    protected fun assertThatTakingScreenshotMatchesGolden(key: String) {
        // Wait for queued UI and render-thread actions before the first capture. sync() returns
        // inside
        // onDraw() once commands are recorded, so on API 33+ a second sync() waits past the async
        // front-buffer render and SurfaceControl commit. The retry loop below still covers
        // compositor
        // presentation, async cohort handoffs to HWUI, API 29-32 front-buffer buffering, and API 28
        // (where sync() is a no-op). Keep the timeout bounded because sync() blocks the UI thread
        // if a
        // cohort handoff is already awaiting onStrokeCohortHandoffToHwuiComplete().
        onIdle()
        activityScenarioRule.scenario.onActivity { activity ->
            val syncDeadlineMs = SystemClock.uptimeMillis() + INITIAL_SYNC_TIMEOUT_MS
            activity.inProgressStrokesView.sync(INITIAL_SYNC_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val remainingMs = syncDeadlineMs - SystemClock.uptimeMillis()
            if (remainingMs > 0) {
                activity.inProgressStrokesView.sync(remainingMs, TimeUnit.MILLISECONDS)
            }
        }
        // Save just one failure despite multiple attempts to improve the signal-to-noise ratio.
        var lastFailure: AssertionError? = null
        for (attempt in 0 until SCREENSHOT_RETRY_COUNT) {
            val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            if (bitmap != null) {
                val failure = compareAgainstGolden(bitmap, key) ?: return
                lastFailure = failure.error
                if (!failure.retryable) break
            }
            yieldingSleep(500L * (1 shl attempt))
        }
        // Don't fail right away, but accumulate results for the entire test.
        errorCollector.addError(checkNotNull(lastFailure))
    }

    private data class ComparisonFailure(val error: AssertionError, val retryable: Boolean)

    /**
     * Returns `null` if [bitmap] matches the golden image for [key], or a [ComparisonFailure] with
     * whether another retry could succeed.
     */
    private fun compareAgainstGolden(bitmap: Bitmap, key: String): ComparisonFailure? {
        // The only function available is an assertion, so catch the thrown error and treat it as a
        // single failure in a sequence of retries. Will be rethrown at the end of the test if
        // appropriate (via `errorCollector`).
        try {
            bitmap.assertAgainstGolden(screenshotRule, "${this::class.simpleName}_$key")
            return null
        } catch (e: AssertionError) {
            return ComparisonFailure(e, retryable = true)
        }
    }

    protected fun basicBrush(@ColorInt color: Int) =
        Brush.createWithColorIntArgb(
            family = StockBrushes.marker(),
            colorIntArgb = color,
            size = 25F,
            epsilon = 0.1F,
        )

    protected companion object {
        const val SLEEP_INTERVAL_MS = 200L
        const val POLL_INTERVAL_MS = 50L
        // Shared budget matching the initial retry backoff; bounds UI-thread stalls during
        // handoffs.
        private const val INITIAL_SYNC_TIMEOUT_MS = 500L
        const val DEFAULT_WAIT_TIMEOUT_MS = 10_000L
        const val SCREENSHOT_RETRY_COUNT = 5

        val BRUSH_COLORS =
            listOf(
                TestColors.AVOCADO_GREEN,
                TestColors.HOT_PINK,
                TestColors.COBALT_BLUE,
                TestColors.ORANGE,
                TestColors.DEEP_PURPLE,
            )
    }
}
