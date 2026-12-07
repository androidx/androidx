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
import android.graphics.Matrix
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.ink.authoring.internal.FakeInProgressShape
import androidx.ink.authoring.internal.FakeShapeSpec
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.view.StrokePaintAnimator
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.assertFailsWith
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(
    ExperimentalInkAnimationApi::class,
    ExperimentalInkCustomShapeWorkflowApi::class,
    ExperimentalInkHandoffApi::class,
)
@RunWith(AndroidJUnit4::class)
@SmallTest
class InProgressShapesViewTest {

    @get:Rule
    val activityScenarioRule = ActivityScenarioRule(InProgressStrokesViewTestActivity::class.java)

    private class RecordingShapeWorkflow :
        ShapeWorkflow<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch> {

        val completedDrawClockMillis = CopyOnWriteArrayList<Long>()

        override fun getShapeType(shapeSpec: FakeShapeSpec): Int = 0

        override fun create(shapeType: Int): FakeInProgressShape = FakeInProgressShape()

        override val inProgressShapeRenderer =
            object : InProgressShapeRenderer<FakeInProgressShape> {
                override fun draw(
                    canvas: Canvas,
                    shape: FakeInProgressShape,
                    strokeToScreenTransform: Matrix,
                ) {}
            }

        override val completedShapeRenderer =
            object : CompletedShapeRenderer<ImmutableStrokeInputBatch> {
                override fun draw(
                    canvas: Canvas,
                    shape: ImmutableStrokeInputBatch,
                    strokeToScreenTransform: Matrix,
                    animatorClockStateMillis: Long,
                ) {
                    completedDrawClockMillis.add(animatorClockStateMillis)
                }
            }
    }

    private fun recordingCompletedShapesListener(
        completedCohorts: MutableList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>
    ) =
        object : InProgressShapesCompletedListener<ImmutableStrokeInputBatch> {
            override fun onShapesCompleted(
                shapes: Map<InProgressStrokeId, ImmutableStrokeInputBatch>
            ) {
                completedCohorts.add(shapes)
            }
        }

    private fun createAttachedShapesView(
        workflow: RecordingShapeWorkflow,
        configureBeforeAttach:
            (
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>
            ) -> Unit =
            {},
    ): InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch> {
        lateinit var shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>
        activityScenarioRule.scenario.onActivity { activity ->
            shapesView =
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>(
                    activity
                )
            shapesView.customShapeWorkflow = workflow
            configureBeforeAttach(shapesView)
            activity.setContentView(shapesView)
        }
        idleIfOnMainThread()
        return shapesView
    }

    private fun idleIfOnMainThread() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Espresso.onIdle()
        }
    }

    private fun startAndFinishShape(
        shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        completedCohorts: MutableList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>,
    ): Map<InProgressStrokeId, ImmutableStrokeInputBatch> {
        val expectedCohortCount = completedCohorts.size + 1
        activityScenarioRule.scenario.onActivity {
            val shapeId =
                shapesView.startShape(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    FakeShapeSpec(),
                )
            shapesView.finishShape(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    elapsedTimeMillis = 16L,
                    toolType = InputToolType.STYLUS,
                ),
                shapeId,
            )
        }
        waitUntil(shapesView) { completedCohorts.size >= expectedCohortCount }
        return completedCohorts.last()
    }

    private fun drawViewToBitmap(
        shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>
    ) {
        activityScenarioRule.scenario.onActivity {
            val bitmap =
                Bitmap.createBitmap(
                    shapesView.width.coerceAtLeast(1),
                    shapesView.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
            shapesView.draw(Canvas(bitmap))
        }
    }

    private fun drawAndCollectCompletedClockMillis(
        shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        workflow: RecordingShapeWorkflow,
    ): List<Long> {
        lateinit var recordedClockMillis: List<Long>
        activityScenarioRule.scenario.onActivity {
            workflow.completedDrawClockMillis.clear()
            val bitmap =
                Bitmap.createBitmap(
                    shapesView.width.coerceAtLeast(1),
                    shapesView.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
            shapesView.draw(Canvas(bitmap))
            recordedClockMillis = workflow.completedDrawClockMillis.toList()
        }
        return recordedClockMillis
    }

    private fun waitUntil(
        shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        timeoutMillis: Long = 5_000L,
        condition: () -> Boolean,
    ) {
        val deadlineMillis = SystemClock.uptimeMillis() + timeoutMillis
        while (!condition() && SystemClock.uptimeMillis() < deadlineMillis) {
            activityScenarioRule.scenario.onActivity { shapesView.sync(100, TimeUnit.MILLISECONDS) }
            idleIfOnMainThread()
            if (!condition() && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                drawViewToBitmap(shapesView)
                idleIfOnMainThread()
            }
            if (!condition()) {
                SystemClock.sleep(50)
            }
        }
        assertThat(condition()).isTrue()
    }

    @Test
    fun strokePaintAnimationClock_defaultsToStoppedClock() {
        activityScenarioRule.scenario.onActivity { activity ->
            val shapesView =
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>(
                    activity
                )
            assertThat(shapesView.getStrokePaintAnimationClock())
                .isSameInstanceAs(StrokePaintAnimationClock.STOPPED_CLOCK)
        }
    }

    @Test
    fun strokePaintAnimationClock_canBeGetSetReplacedAndResetBeforeInit() {
        val workflow = RecordingShapeWorkflow()
        activityScenarioRule.scenario.onActivity { activity ->
            val shapesView =
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>(
                    activity
                )
            val animator = StrokePaintAnimator()
            val customClock = StrokePaintAnimationClock { 42L }

            shapesView.setStrokePaintAnimationClock(animator)
            assertThat(shapesView.getStrokePaintAnimationClock()).isSameInstanceAs(animator)

            shapesView.customShapeWorkflow = workflow
            shapesView.setStrokePaintAnimationClock(customClock)
            assertThat(shapesView.getStrokePaintAnimationClock()).isSameInstanceAs(customClock)

            shapesView.setStrokePaintAnimationClock(StrokePaintAnimationClock.STOPPED_CLOCK)
            assertThat(shapesView.getStrokePaintAnimationClock())
                .isSameInstanceAs(StrokePaintAnimationClock.STOPPED_CLOCK)

            shapesView.setStrokePaintAnimationClock(customClock)
            activity.setContentView(shapesView)
            shapesView.eagerInit()
            assertThat(shapesView.getStrokePaintAnimationClock()).isSameInstanceAs(customClock)
        }
    }

    @Test
    fun strokePaintAnimationClock_setAfterEagerInit_throwsIllegalStateException() {
        val workflow = RecordingShapeWorkflow()
        val shapesView = createAttachedShapesView(workflow)

        activityScenarioRule.scenario.onActivity {
            shapesView.eagerInit()
            val exception =
                assertFailsWith<IllegalStateException> {
                    shapesView.setStrokePaintAnimationClock(StrokePaintAnimator())
                }
            assertThat(exception).hasMessageThat().contains("strokePaintAnimationClock")
        }
    }

    @Test
    fun strokePaintAnimationClock_setAfterStartShape_throwsIllegalStateException() {
        val workflow = RecordingShapeWorkflow()
        val shapesView = createAttachedShapesView(workflow)

        activityScenarioRule.scenario.onActivity {
            val shapeId =
                shapesView.startShape(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    FakeShapeSpec(),
                )
            val exception =
                assertFailsWith<IllegalStateException> {
                    shapesView.setStrokePaintAnimationClock(StrokePaintAnimationClock { 10L })
                }
            assertThat(exception).hasMessageThat().contains("strokePaintAnimationClock")
            shapesView.cancelShape(shapeId)
        }
    }

    @Test
    fun completedShapeRenderer_withStrokePaintAnimator_receivesAdvancingClockState() {
        val workflow = RecordingShapeWorkflow()
        val completedCohorts =
            CopyOnWriteArrayList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>()
        lateinit var animator: StrokePaintAnimator
        val shapesView =
            createAttachedShapesView(workflow) { view ->
                animator =
                    StrokePaintAnimator().apply {
                        resetClockState()
                        advanceByMillis(125L)
                    }
                view.setStrokePaintAnimationClock(animator)
                view.addCompletedShapesListener(recordingCompletedShapesListener(completedCohorts))
            }

        val cohort = startAndFinishShape(shapesView, completedCohorts)
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).containsExactly(125L)

        activityScenarioRule.scenario.onActivity { animator.advanceByMillis(225L) }
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).containsExactly(350L)

        activityScenarioRule.scenario.onActivity { shapesView.removeCompletedShapes(cohort.keys) }
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).isEmpty()
    }

    @Test
    fun completedShapeRenderer_withCustomStrokePaintAnimationClock_receivesClockState() {
        val workflow = RecordingShapeWorkflow()
        val completedCohorts =
            CopyOnWriteArrayList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>()
        val clockMillis = AtomicLong(180L)
        val shapesView =
            createAttachedShapesView(workflow) { view ->
                view.setStrokePaintAnimationClock(StrokePaintAnimationClock { clockMillis.get() })
                view.addCompletedShapesListener(recordingCompletedShapesListener(completedCohorts))
            }

        val cohort = startAndFinishShape(shapesView, completedCohorts)
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).containsExactly(180L)

        clockMillis.set(420L)
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).containsExactly(420L)

        activityScenarioRule.scenario.onActivity { shapesView.removeCompletedShapes(cohort.keys) }
    }

    @Test
    fun completedShapeRenderer_withDefaultStoppedClock_receivesZero() {
        val workflow = RecordingShapeWorkflow()
        val completedCohorts =
            CopyOnWriteArrayList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>()
        val shapesView =
            createAttachedShapesView(workflow) { view ->
                view.addCompletedShapesListener(recordingCompletedShapesListener(completedCohorts))
            }

        val cohort = startAndFinishShape(shapesView, completedCohorts)
        assertThat(drawAndCollectCompletedClockMillis(shapesView, workflow)).containsExactly(0L)

        activityScenarioRule.scenario.onActivity { shapesView.removeCompletedShapes(cohort.keys) }
    }
}
