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
    ExperimentalInkHandoffApi::class,
    ExperimentalInkViewTransformApi::class,
)
@RunWith(AndroidJUnit4::class)
@SmallTest
class InProgressShapesViewTest {

    @get:Rule
    val activityScenarioRule = ActivityScenarioRule(InProgressStrokesViewTestActivity::class.java)

    private class RecordingShapeWorkflow :
        ShapeWorkflow<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch> {

        val completedDrawClockMillis = CopyOnWriteArrayList<Long>()
        val completedDrawTransforms = CopyOnWriteArrayList<Matrix>()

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
                    completedDrawTransforms.add(Matrix(strokeToScreenTransform))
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
        shapeToViewTransform: Matrix = Matrix(),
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
                    shapeToViewTransform,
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

    private fun drawAndCollectCompletedTransforms(
        shapesView:
            InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>,
        workflow: RecordingShapeWorkflow,
    ): List<Matrix> {
        lateinit var recordedTransforms: List<Matrix>
        activityScenarioRule.scenario.onActivity {
            workflow.completedDrawTransforms.clear()
            val bitmap =
                Bitmap.createBitmap(
                    shapesView.width.coerceAtLeast(1),
                    shapesView.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
            shapesView.draw(Canvas(bitmap))
            recordedTransforms = workflow.completedDrawTransforms.toList()
        }
        return recordedTransforms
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

    @Test
    fun motionEventToViewTransform_returnsDefensiveCopy_andRejectsNonInvertible() {
        activityScenarioRule.scenario.onActivity { activity ->
            val shapesView =
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>(
                    activity
                )
            assertThat(shapesView.motionEventToViewTransform).isEqualTo(Matrix())

            val copy = shapesView.motionEventToViewTransform
            copy.setTranslate(10f, 20f)
            assertThat(shapesView.motionEventToViewTransform).isEqualTo(Matrix())

            val validTransform = Matrix().apply { setTranslate(30f, 40f) }
            shapesView.motionEventToViewTransform = validTransform
            assertThat(shapesView.motionEventToViewTransform).isEqualTo(validTransform)

            val singularTransform = Matrix().apply { setScale(0f, 1f) }
            assertFailsWith<IllegalArgumentException> {
                shapesView.motionEventToViewTransform = singularTransform
            }
            assertThat(shapesView.motionEventToViewTransform).isEqualTo(validTransform)
        }
    }

    @Test
    fun viewToWorldTransform_defaultsToIdentity_returnsDefensiveCopy_andDoesNotForceInit() {
        val workflow = RecordingShapeWorkflow()
        activityScenarioRule.scenario.onActivity { activity ->
            val shapesView =
                InProgressShapesView<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch>(
                    activity
                )
            assertThat(shapesView.getViewToWorldTransform()).isEqualTo(Matrix())

            val copy = shapesView.getViewToWorldTransform()
            copy.setTranslate(10f, 20f)
            assertThat(shapesView.getViewToWorldTransform()).isEqualTo(Matrix())

            val initialTransform = Matrix().apply { setTranslate(30f, 40f) }
            shapesView.setViewToWorldTransform(initialTransform)
            assertThat(shapesView.getViewToWorldTransform()).isEqualTo(initialTransform)

            val singularTransform = Matrix().apply { setScale(0f, 1f) }
            assertFailsWith<IllegalArgumentException> {
                shapesView.setViewToWorldTransform(singularTransform)
            }
            assertThat(shapesView.getViewToWorldTransform()).isEqualTo(initialTransform)

            // Setting viewToWorldTransform before initialization must not force initialization, so
            // pre-init properties can still be configured.
            shapesView.customShapeWorkflow = workflow
            shapesView.setStrokePaintAnimationClock(StrokePaintAnimationClock { 10L })

            // Verify InProgressStrokesView delegates viewToWorldTransform cleanly as well.
            val strokesView = InProgressStrokesView(activity)
            assertThat(strokesView.getViewToWorldTransform()).isEqualTo(Matrix())
            strokesView.setViewToWorldTransform(initialTransform)
            assertThat(strokesView.getViewToWorldTransform()).isEqualTo(initialTransform)
            assertFailsWith<IllegalArgumentException> {
                strokesView.setViewToWorldTransform(singularTransform)
            }
        }
    }

    @Test
    fun viewToWorldTransform_updatedWhileCompletedShapesHeld_transformsFinishedShapesDraw() {
        val workflow = RecordingShapeWorkflow()
        val completedCohorts =
            CopyOnWriteArrayList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>()
        val shapesView =
            createAttachedShapesView(workflow) { view ->
                view.addCompletedShapesListener(recordingCompletedShapesListener(completedCohorts))
            }

        val cohort = startAndFinishShape(shapesView, completedCohorts)
        assertThat(drawAndCollectCompletedTransforms(shapesView, workflow))
            .containsExactly(Matrix())

        val worldToView =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(15f, 25f)
            }
        val viewToWorld = invertMatrix(worldToView)
        activityScenarioRule.scenario.onActivity { shapesView.setViewToWorldTransform(viewToWorld) }
        val scaledTransforms = drawAndCollectCompletedTransforms(shapesView, workflow)
        assertThat(scaledTransforms).hasSize(1)
        assertMatrixCloseTo(scaledTransforms[0], worldToView)

        val rotatedWorldToView =
            Matrix().apply {
                setRotate(45f)
                postTranslate(-10f, 30f)
            }
        val rotatedViewToWorld = invertMatrix(rotatedWorldToView)
        activityScenarioRule.scenario.onActivity {
            shapesView.setViewToWorldTransform(rotatedViewToWorld)
        }
        val rotatedTransforms = drawAndCollectCompletedTransforms(shapesView, workflow)
        assertThat(rotatedTransforms).hasSize(1)
        assertMatrixCloseTo(rotatedTransforms[0], rotatedWorldToView)

        activityScenarioRule.scenario.onActivity { shapesView.removeCompletedShapes(cohort.keys) }
    }

    @Test
    fun viewToWorldTransform_multipleCohortsStartedAtDifferentTransforms_allRenderWithLatestTransform() {
        val workflow = RecordingShapeWorkflow()
        val completedCohorts =
            CopyOnWriteArrayList<Map<InProgressStrokeId, ImmutableStrokeInputBatch>>()
        val worldToView0 = Matrix().apply { setTranslate(10f, 20f) }
        val shapesView =
            createAttachedShapesView(workflow) { view ->
                view.setViewToWorldTransform(invertMatrix(worldToView0))
                view.addCompletedShapesListener(recordingCompletedShapesListener(completedCohorts))
            }

        val cohort1 =
            startAndFinishShape(shapesView, completedCohorts, shapeToViewTransform = worldToView0)

        val worldToView1 =
            Matrix().apply {
                setScale(2f, 2f)
                postTranslate(40f, -15f)
            }
        activityScenarioRule.scenario.onActivity {
            shapesView.setViewToWorldTransform(invertMatrix(worldToView1))
        }
        val cohort2 =
            startAndFinishShape(shapesView, completedCohorts, shapeToViewTransform = worldToView1)

        val worldToView2 =
            Matrix().apply {
                setScale(0.5f, 0.5f)
                postTranslate(100f, 200f)
            }
        activityScenarioRule.scenario.onActivity {
            shapesView.setViewToWorldTransform(invertMatrix(worldToView2))
        }
        val transforms = drawAndCollectCompletedTransforms(shapesView, workflow)
        assertThat(transforms).hasSize(2)
        assertMatrixCloseTo(transforms[0], worldToView2)
        assertMatrixCloseTo(transforms[1], worldToView2)

        activityScenarioRule.scenario.onActivity {
            shapesView.removeCompletedShapes(cohort1.keys + cohort2.keys)
        }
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
}
