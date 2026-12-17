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

package androidx.ink.authoring.compose

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Matrix as ComposeMatrix
import androidx.compose.ui.graphics.setFrom
import androidx.ink.authoring.CompletedShapeRenderer
import androidx.ink.authoring.ExperimentalInkHandoffApi
import androidx.ink.authoring.ExperimentalInkViewTransformApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.InProgressShapesView
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.ShapeWorkflow
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.geometry.Box
import androidx.ink.geometry.ImmutableBox
import androidx.ink.geometry.ImmutableVec
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalInkHandoffApi::class, ExperimentalInkViewTransformApi::class)
@RunWith(AndroidJUnit4::class)
@SmallTest
class InProgressShapesTest {

    @get:Rule val activityScenarioRule = ActivityScenarioRule(ComponentActivity::class.java)

    private class TestShapeSpec

    private class TestInProgressShape : InProgressShape<TestShapeSpec, ImmutableStrokeInputBatch> {
        private val updatedInputs = MutableStrokeInputBatch()
        private val pendingInputs = MutableStrokeInputBatch()
        private var inputsFinished = false
        private var updated = false
        private var canceled = false
        private var updatedRegionDirty = false

        override fun start(shapeSpec: TestShapeSpec, systemElapsedTimeMillis: Long) {
            updatedInputs.clear()
            pendingInputs.clear()
            inputsFinished = false
            updated = false
            canceled = false
            updatedRegionDirty = false
        }

        override fun enqueueInputs(
            realInputs: StrokeInputBatch,
            predictedInputs: StrokeInputBatch,
        ) {
            pendingInputs.add(realInputs)
        }

        override fun changesWithTime(): Boolean = false

        override fun update(shapeDurationMillis: Long) {
            updatedInputs.add(pendingInputs)
            pendingInputs.clear()
            updated = true
            updatedRegionDirty = true
        }

        override fun finishInput() {
            inputsFinished = true
        }

        override fun forceCompletion() {
            inputsFinished = true
            updated = true
        }

        override fun cancel() {
            canceled = true
            updatedRegionDirty = true
        }

        override fun isCanceled(): Boolean = canceled

        override fun getUpdatedRegion(): Box? = if (updatedRegionDirty) TEST_UPDATE_BOX else null

        override fun resetUpdatedRegion() {
            updatedRegionDirty = false
        }

        override fun getCompletedShape(): ImmutableStrokeInputBatch? =
            if (inputsFinished && updated && !canceled) updatedInputs.toImmutable() else null

        private companion object {
            val TEST_UPDATE_BOX =
                ImmutableBox.fromCenterAndDimensions(
                    center = ImmutableVec(1f, 2f),
                    width = 3f,
                    height = 4f,
                )
        }
    }

    private class RecordingShapeWorkflow :
        ShapeWorkflow<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch> {

        val completedDrawClockMillis = CopyOnWriteArrayList<Long>()
        val completedDrawTransforms = CopyOnWriteArrayList<Matrix>()

        override fun getShapeType(shapeSpec: TestShapeSpec): Int = 0

        override fun create(shapeType: Int): TestInProgressShape = TestInProgressShape()

        override val inProgressShapeRenderer =
            object : InProgressShapeRenderer<TestInProgressShape> {
                override fun draw(
                    canvas: Canvas,
                    shape: TestInProgressShape,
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

    private fun findInProgressShapesView(
        view: View
    ): InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? {
        if (view is InProgressShapesView<*, *, *>) {
            @Suppress("UNCHECKED_CAST")
            return view
                as
                InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findInProgressShapesView(view.getChildAt(i))?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun requireHostedShapesView():
        InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch> {
        var found:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null
        val deadlineMillis = SystemClock.uptimeMillis() + 5_000L
        while (found == null && SystemClock.uptimeMillis() < deadlineMillis) {
            idleIfOnMainThread()
            activityScenarioRule.scenario.onActivity { activity ->
                found = findInProgressShapesView(activity.window.decorView)
            }
            if (found == null) {
                SystemClock.sleep(50)
            }
        }
        return checkNotNull(found) {
            "Expected hosted InProgressShapesView inside Compose hierarchy."
        }
    }

    private fun idleIfOnMainThread() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Espresso.onIdle()
        }
    }

    private fun drawViewToBitmap(view: View) {
        val bitmap =
            Bitmap.createBitmap(
                view.width.coerceAtLeast(1),
                view.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
        view.draw(Canvas(bitmap))
    }

    private fun finishShapeAndWaitForCompletion(
        shapesView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>,
        completedCohortCount: AtomicInteger,
    ) {
        val expectedCount = completedCohortCount.get() + 1
        activityScenarioRule.scenario.onActivity {
            val shapeId =
                shapesView.startShape(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    TestShapeSpec(),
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

        val deadlineMillis = SystemClock.uptimeMillis() + 5_000L
        while (
            completedCohortCount.get() < expectedCount &&
                SystemClock.uptimeMillis() < deadlineMillis
        ) {
            activityScenarioRule.scenario.onActivity { shapesView.sync(100, TimeUnit.MILLISECONDS) }
            idleIfOnMainThread()
            if (
                completedCohortCount.get() < expectedCount &&
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
            ) {
                activityScenarioRule.scenario.onActivity { drawViewToBitmap(shapesView) }
                idleIfOnMainThread()
            }
            if (completedCohortCount.get() < expectedCount) {
                SystemClock.sleep(50)
            }
        }
        assertThat(completedCohortCount.get()).isAtLeast(expectedCount)
    }

    /**
     * Calls the base [InProgressShapes] overload without opting in to [ExperimentalInkAnimationApi]
     * to verify source compatibility for existing callers.
     */
    @Composable
    private fun NonExperimentalInProgressShapesHost(
        workflow: RecordingShapeWorkflow,
        onShapesCompleted: (List<ImmutableStrokeInputBatch>) -> Unit,
    ) {
        InProgressShapes(
            customShapeWorkflow = workflow,
            defaultShapeSpec = TestShapeSpec(),
            onShapesCompleted = onShapesCompleted,
        )
    }

    @Test
    fun inProgressShapes_withoutAnimationApiOptIn_passesZeroClockStateMillis() {
        val workflow = RecordingShapeWorkflow()
        val completedCohortCount = AtomicInteger(0)
        var hostedView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null

        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                NonExperimentalInProgressShapesHost(workflow = workflow) {
                    // InProgressShapes removes completed shapes right after this callback returns,
                    // so draw
                    // during the callback while FinishedShapesView still holds the completed shape.
                    hostedView?.let { drawViewToBitmap(it) }
                    completedCohortCount.incrementAndGet()
                }
            }
        }

        val shapesView = requireHostedShapesView()
        hostedView = shapesView
        finishShapeAndWaitForCompletion(shapesView, completedCohortCount)

        assertThat(workflow.completedDrawClockMillis).containsExactly(0L)
    }

    @OptIn(ExperimentalInkAnimationApi::class)
    @Test
    fun inProgressShapes_withAnimationApiOptInAndOmittedClock_resolvesUnambiguouslyAndPassesZero() {
        val workflow = RecordingShapeWorkflow()
        val completedCohortCount = AtomicInteger(0)
        var hostedView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null

        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressShapes(
                    customShapeWorkflow = workflow,
                    defaultShapeSpec = TestShapeSpec(),
                ) {
                    hostedView?.let { drawViewToBitmap(it) }
                    completedCohortCount.incrementAndGet()
                }
            }
        }

        val shapesView = requireHostedShapesView()
        hostedView = shapesView
        finishShapeAndWaitForCompletion(shapesView, completedCohortCount)

        assertThat(workflow.completedDrawClockMillis).containsExactly(0L)
    }

    @OptIn(ExperimentalInkAnimationApi::class)
    @Test
    fun inProgressShapes_withStrokePaintAnimationClock_passesAdvancingClockState() {
        val workflow = RecordingShapeWorkflow()
        val completedCohortCount = AtomicInteger(0)
        val clockMillis = AtomicLong(125L)
        var hostedView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null

        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                InProgressShapes(
                    customShapeWorkflow = workflow,
                    defaultShapeSpec = TestShapeSpec(),
                    strokePaintAnimationClock = StrokePaintAnimationClock { clockMillis.get() },
                ) {
                    hostedView?.let { drawViewToBitmap(it) }
                    completedCohortCount.incrementAndGet()
                }
            }
        }

        val shapesView = requireHostedShapesView()
        hostedView = shapesView

        finishShapeAndWaitForCompletion(shapesView, completedCohortCount)
        assertThat(workflow.completedDrawClockMillis).containsExactly(125L)

        workflow.completedDrawClockMillis.clear()
        clockMillis.set(350L)
        finishShapeAndWaitForCompletion(shapesView, completedCohortCount)
        assertThat(workflow.completedDrawClockMillis).containsExactly(350L)
    }

    @OptIn(ExperimentalInkAnimationApi::class)
    @Test
    fun inProgressShapes_recomposedWithNewClock_usesUpdatedClockWithoutRecreatingView() {
        val workflow = RecordingShapeWorkflow()
        val completedCohortCount = AtomicInteger(0)
        val initialClock = StrokePaintAnimationClock { 125L }
        val updatedClock = StrokePaintAnimationClock { 450L }
        var activeClock by mutableStateOf(initialClock)
        val appliedClock = AtomicReference<StrokePaintAnimationClock?>(null)
        var hostedView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null

        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                val currentClock = activeClock
                InProgressShapes(
                    customShapeWorkflow = workflow,
                    defaultShapeSpec = TestShapeSpec(),
                    strokePaintAnimationClock = currentClock,
                ) {
                    hostedView?.let { drawViewToBitmap(it) }
                    completedCohortCount.incrementAndGet()
                }
                // Runs in composition order after InProgressShapes's SideEffect commits.
                SideEffect { appliedClock.set(currentClock) }
            }
        }

        val initialShapesView = requireHostedShapesView()
        hostedView = initialShapesView

        finishShapeAndWaitForCompletion(initialShapesView, completedCohortCount)
        assertThat(workflow.completedDrawClockMillis).containsExactly(125L)

        // Recompose with a new StrokePaintAnimationClock instance and verify the underlying
        // InProgressShapesView is reused while FinishedShapesView reads from the new clock.
        workflow.completedDrawClockMillis.clear()
        activityScenarioRule.scenario.onActivity {
            activeClock = updatedClock
            Snapshot.sendApplyNotifications()
        }
        val deadlineMillis = SystemClock.uptimeMillis() + 5_000L
        while (appliedClock.get() !== updatedClock && SystemClock.uptimeMillis() < deadlineMillis) {
            idleIfOnMainThread()
            if (appliedClock.get() !== updatedClock) {
                SystemClock.sleep(50)
            }
        }
        assertThat(appliedClock.get()).isSameInstanceAs(updatedClock)

        val recomposedShapesView = requireHostedShapesView()
        assertThat(recomposedShapesView).isSameInstanceAs(initialShapesView)

        finishShapeAndWaitForCompletion(recomposedShapesView, completedCohortCount)
        assertThat(workflow.completedDrawClockMillis).containsExactly(450L)
    }

    @Test
    fun inProgressShapes_recomposedWithNewPointerEventToWorldTransform_updatesViewWithoutRecreatingOrCancelingActiveShape() {
        val workflow = RecordingShapeWorkflow()
        val completedCohortCount = AtomicInteger(0)
        val recordedTransforms = AtomicReference<List<Matrix>>(emptyList())
        val initialViewToWorld = ComposeMatrix()
        initialViewToWorld.translate(x = -10f, y = -20f)
        val updatedViewToWorld = ComposeMatrix()
        updatedViewToWorld.scale(x = 0.5f, y = 0.5f)
        updatedViewToWorld.translate(x = -50f, y = -80f)
        var activeTransform by mutableStateOf(initialViewToWorld)
        val appliedTransform = AtomicReference<Matrix?>(null)
        var hostedView:
            InProgressShapesView<TestShapeSpec, TestInProgressShape, ImmutableStrokeInputBatch>? =
            null

        activityScenarioRule.scenario.onActivity { activity ->
            activity.setContent {
                val currentTransform = activeTransform
                InProgressShapes(
                    customShapeWorkflow = workflow,
                    defaultShapeSpec = TestShapeSpec(),
                    pointerEventToWorldTransform = currentTransform,
                ) {
                    workflow.completedDrawTransforms.clear()
                    hostedView?.let { drawViewToBitmap(it) }
                    recordedTransforms.set(workflow.completedDrawTransforms.toList())
                    completedCohortCount.incrementAndGet()
                }
                SideEffect { appliedTransform.set(Matrix().apply { setFrom(currentTransform) }) }
            }
        }

        val initialShapesView = requireHostedShapesView()
        hostedView = initialShapesView
        val expectedInitialViewToWorld = Matrix().apply { setFrom(initialViewToWorld) }
        val initialWorldToView =
            Matrix().also { assertThat(expectedInitialViewToWorld.invert(it)).isTrue() }
        lateinit var actualInitialViewToWorld: Matrix
        activityScenarioRule.scenario.onActivity {
            actualInitialViewToWorld = initialShapesView.getViewToWorldTransform()
        }
        assertThat(actualInitialViewToWorld).isEqualTo(expectedInitialViewToWorld)

        // Start a shape and keep it unfinished across recomposition.
        lateinit var shapeId: InProgressStrokeId
        var hasUnfinishedBeforeRecomposition = false
        activityScenarioRule.scenario.onActivity {
            shapeId =
                initialShapesView.startShape(
                    StrokeInput.create(
                        x = 10f,
                        y = 20f,
                        elapsedTimeMillis = 0L,
                        toolType = InputToolType.STYLUS,
                    ),
                    TestShapeSpec(),
                    shapeToViewTransform = initialWorldToView,
                )
            hasUnfinishedBeforeRecomposition = initialShapesView.hasUnfinishedShapes()
        }
        assertThat(hasUnfinishedBeforeRecomposition).isTrue()

        // Recompose with a new pointerEventToWorldTransform and verify the hosted view is reused
        // and
        // the active shape remains in progress.
        val expectedUpdatedViewToWorld = Matrix().apply { setFrom(updatedViewToWorld) }
        val expectedUpdatedWorldToView =
            Matrix().also { assertThat(expectedUpdatedViewToWorld.invert(it)).isTrue() }
        activityScenarioRule.scenario.onActivity {
            activeTransform = updatedViewToWorld
            Snapshot.sendApplyNotifications()
        }
        val deadlineMillis = SystemClock.uptimeMillis() + 5_000L
        while (
            appliedTransform.get() != expectedUpdatedViewToWorld &&
                SystemClock.uptimeMillis() < deadlineMillis
        ) {
            idleIfOnMainThread()
            if (appliedTransform.get() != expectedUpdatedViewToWorld) {
                SystemClock.sleep(50)
            }
        }
        assertThat(appliedTransform.get()).isEqualTo(expectedUpdatedViewToWorld)

        val recomposedShapesView = requireHostedShapesView()
        assertThat(recomposedShapesView).isSameInstanceAs(initialShapesView)
        var hasUnfinishedAfterRecomposition = false
        lateinit var actualUpdatedViewToWorld: Matrix
        activityScenarioRule.scenario.onActivity {
            hasUnfinishedAfterRecomposition = recomposedShapesView.hasUnfinishedShapes()
            actualUpdatedViewToWorld = recomposedShapesView.getViewToWorldTransform()
        }
        assertThat(hasUnfinishedAfterRecomposition).isTrue()
        assertThat(actualUpdatedViewToWorld).isEqualTo(expectedUpdatedViewToWorld)

        // Finish the shape and verify FinishedShapesView draws it at the inverse (world -> view).
        activityScenarioRule.scenario.onActivity {
            recomposedShapesView.finishShape(
                StrokeInput.create(
                    x = 30f,
                    y = 40f,
                    elapsedTimeMillis = 16L,
                    toolType = InputToolType.STYLUS,
                ),
                shapeId,
            )
        }
        val finishDeadlineMillis = SystemClock.uptimeMillis() + 5_000L
        while (
            completedCohortCount.get() < 1 && SystemClock.uptimeMillis() < finishDeadlineMillis
        ) {
            activityScenarioRule.scenario.onActivity {
                recomposedShapesView.sync(100, TimeUnit.MILLISECONDS)
            }
            idleIfOnMainThread()
            if (completedCohortCount.get() < 1 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                activityScenarioRule.scenario.onActivity { drawViewToBitmap(recomposedShapesView) }
                idleIfOnMainThread()
            }
            if (completedCohortCount.get() < 1) {
                SystemClock.sleep(50)
            }
        }
        assertThat(completedCohortCount.get()).isAtLeast(1)
        assertThat(recordedTransforms.get()).containsExactly(expectedUpdatedWorldToView)
    }
}
