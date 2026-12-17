/*
 * Copyright (C) 2026 The Android Open Source Project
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

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.view.StrokePaintAnimator
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.assertFailsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalInkAnimationApi::class, ExperimentalInkHandoffApi::class)
@RunWith(AndroidJUnit4::class)
@SmallTest
class InProgressStrokesViewAnimationClockTest {

    @get:Rule
    val activityScenarioRule = ActivityScenarioRule(InProgressStrokesViewTestActivity::class.java)

    private fun createAnimatedBrush(animationDurationMillis: Long = 1000L): Brush =
        Brush.createWithColorIntArgb(
            family =
                BrushFamily(
                    paint =
                        BrushPaint(
                            listOf(
                                BrushPaint.StampingTexture(
                                    clientTextureId = "test",
                                    animationFrames = 4,
                                    animationRows = 2,
                                    animationColumns = 2,
                                    animationDurationMillis = animationDurationMillis,
                                )
                            )
                        )
                ),
            colorIntArgb = Color.GREEN,
            size = 25f,
            epsilon = 0.1f,
        )

    private fun recordingFinishedStrokesListener(
        finishedCohorts: MutableList<Map<InProgressStrokeId, Stroke>>
    ) =
        object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) {
                finishedCohorts.add(strokes)
            }
        }

    private fun createAttachedStrokesView(
        configureBeforeAttach: (InProgressStrokesView) -> Unit = {}
    ): InProgressStrokesView {
        lateinit var strokesView: InProgressStrokesView
        activityScenarioRule.scenario.onActivity { activity ->
            strokesView = InProgressStrokesView(activity)
            configureBeforeAttach(strokesView)
            activity.setContentView(strokesView)
        }
        idleIfOnMainThread()
        return strokesView
    }

    private fun idleIfOnMainThread() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Espresso.onIdle()
        }
    }

    private fun drawViewToBitmap(strokesView: InProgressStrokesView) {
        activityScenarioRule.scenario.onActivity {
            val bitmap =
                Bitmap.createBitmap(
                    strokesView.width.coerceAtLeast(1),
                    strokesView.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
            strokesView.draw(Canvas(bitmap))
        }
    }

    private fun waitUntil(
        strokesView: InProgressStrokesView,
        timeoutMillis: Long = 5_000L,
        condition: () -> Boolean,
    ) {
        val deadlineMillis = SystemClock.uptimeMillis() + timeoutMillis
        while (!condition() && SystemClock.uptimeMillis() < deadlineMillis) {
            activityScenarioRule.scenario.onActivity {
                strokesView.sync(100, TimeUnit.MILLISECONDS)
            }
            idleIfOnMainThread()
            if (!condition() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                drawViewToBitmap(strokesView)
                idleIfOnMainThread()
            }
            if (!condition()) {
                SystemClock.sleep(50)
            }
        }
        assertThat(condition()).isTrue()
    }

    private fun startAndFinishStroke(
        strokesView: InProgressStrokesView,
        brush: Brush,
        finishedCohorts: MutableList<Map<InProgressStrokeId, Stroke>>,
    ): Map<InProgressStrokeId, Stroke> {
        val expectedCohortCount = finishedCohorts.size + 1
        activityScenarioRule.scenario.onActivity {
            val strokeId =
                strokesView.startStroke(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    brush,
                )
            strokesView.finishStroke(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    elapsedTimeMillis = 16L,
                    toolType = InputToolType.STYLUS,
                ),
                strokeId,
            )
        }
        waitUntil(strokesView) { finishedCohorts.size >= expectedCohortCount }
        return finishedCohorts.last()
    }

    @Test
    fun strokePaintAnimationClock_defaultsToStoppedClock() {
        activityScenarioRule.scenario.onActivity { activity ->
            val strokesView = InProgressStrokesView(activity)
            assertThat(strokesView.getStrokePaintAnimationClock())
                .isSameInstanceAs(StrokePaintAnimationClock.STOPPED_CLOCK)
        }
    }

    @Test
    fun strokePaintAnimationClock_canBeGetSetReplacedAndResetBeforeInit() {
        activityScenarioRule.scenario.onActivity { activity ->
            val strokesView = InProgressStrokesView(activity)
            val animator = StrokePaintAnimator()
            val customClock = StrokePaintAnimationClock { 42L }

            strokesView.setStrokePaintAnimationClock(animator)
            assertThat(strokesView.getStrokePaintAnimationClock()).isSameInstanceAs(animator)

            strokesView.setStrokePaintAnimationClock(customClock)
            assertThat(strokesView.getStrokePaintAnimationClock()).isSameInstanceAs(customClock)

            strokesView.setStrokePaintAnimationClock(StrokePaintAnimationClock.STOPPED_CLOCK)
            assertThat(strokesView.getStrokePaintAnimationClock())
                .isSameInstanceAs(StrokePaintAnimationClock.STOPPED_CLOCK)

            strokesView.setStrokePaintAnimationClock(customClock)
            activity.setContentView(strokesView)
            strokesView.eagerInit()
            assertThat(strokesView.getStrokePaintAnimationClock()).isSameInstanceAs(customClock)
        }
    }

    @Test
    fun strokePaintAnimationClock_setAfterEagerInit_throwsIllegalStateException() {
        val strokesView = createAttachedStrokesView()

        activityScenarioRule.scenario.onActivity {
            strokesView.eagerInit()
            val exception =
                assertFailsWith<IllegalStateException> {
                    strokesView.setStrokePaintAnimationClock(StrokePaintAnimator())
                }
            assertThat(exception).hasMessageThat().contains("strokePaintAnimationClock")
        }
    }

    @Test
    fun strokePaintAnimationClock_setAfterStartStroke_throwsIllegalStateException() {
        val strokesView = createAttachedStrokesView()
        val brush = createAnimatedBrush()

        activityScenarioRule.scenario.onActivity {
            val strokeId =
                strokesView.startStroke(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    brush,
                )
            val exception =
                assertFailsWith<IllegalStateException> {
                    strokesView.setStrokePaintAnimationClock(StrokePaintAnimationClock { 10L })
                }
            assertThat(exception).hasMessageThat().contains("strokePaintAnimationClock")
            strokesView.cancelStroke(strokeId)
        }
    }

    @Test
    fun startAndFinishStroke_withCustomStrokePaintAnimationClock_setsBasePaintAnimationPhase() {
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val finishedCohorts = CopyOnWriteArrayList<Map<InProgressStrokeId, Stroke>>()
        val clockState =
            object {
                @Volatile var millis: Long = 250L
            }
        val strokesView = createAttachedStrokesView { view ->
            view.setStrokePaintAnimationClock(StrokePaintAnimationClock { clockState.millis })
            view.addFinishedStrokesListener(recordingFinishedStrokesListener(finishedCohorts))
        }

        val firstCohort = startAndFinishStroke(strokesView, brush, finishedCohorts)
        assertThat(firstCohort.values.single().inputs.getBasePaintAnimationPhase())
            .isWithin(1e-5f)
            .of(0.75f)
        activityScenarioRule.scenario.onActivity {
            strokesView.removeFinishedStrokes(firstCohort.keys)
        }

        clockState.millis = 750L
        val secondCohort = startAndFinishStroke(strokesView, brush, finishedCohorts)
        assertThat(secondCohort.values.single().inputs.getBasePaintAnimationPhase())
            .isWithin(1e-5f)
            .of(0.25f)
        activityScenarioRule.scenario.onActivity {
            strokesView.removeFinishedStrokes(secondCohort.keys)
        }
    }

    @Test
    fun startAndFinishStroke_withStrokePaintAnimator_setsBasePaintAnimationPhase() {
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val finishedCohorts = CopyOnWriteArrayList<Map<InProgressStrokeId, Stroke>>()
        lateinit var animator: StrokePaintAnimator
        val strokesView = createAttachedStrokesView { view ->
            animator =
                StrokePaintAnimator().apply {
                    resetClockState()
                    advanceByMillis(125L)
                }
            view.setStrokePaintAnimationClock(animator)
            view.addFinishedStrokesListener(recordingFinishedStrokesListener(finishedCohorts))
        }

        val firstCohort = startAndFinishStroke(strokesView, brush, finishedCohorts)
        assertThat(firstCohort.values.single().inputs.getBasePaintAnimationPhase())
            .isWithin(1e-5f)
            .of(0.875f)
        activityScenarioRule.scenario.onActivity {
            strokesView.removeFinishedStrokes(firstCohort.keys)
        }

        activityScenarioRule.scenario.onActivity { animator.advanceByMillis(250L) }
        val secondCohort = startAndFinishStroke(strokesView, brush, finishedCohorts)
        assertThat(secondCohort.values.single().inputs.getBasePaintAnimationPhase())
            .isWithin(1e-5f)
            .of(0.625f)
        activityScenarioRule.scenario.onActivity {
            strokesView.removeFinishedStrokes(secondCohort.keys)
        }
    }

    @Test
    fun startAndFinishStroke_withDefaultStoppedClock_setsZeroBasePaintAnimationPhase() {
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val finishedCohorts = CopyOnWriteArrayList<Map<InProgressStrokeId, Stroke>>()
        val strokesView = createAttachedStrokesView { view ->
            view.addFinishedStrokesListener(recordingFinishedStrokesListener(finishedCohorts))
        }

        val cohort = startAndFinishStroke(strokesView, brush, finishedCohorts)
        assertThat(cohort.values.single().inputs.getBasePaintAnimationPhase()).isEqualTo(0.0f)
        activityScenarioRule.scenario.onActivity { strokesView.removeFinishedStrokes(cohort.keys) }
    }
}
