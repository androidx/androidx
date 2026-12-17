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

import android.graphics.Canvas
import android.graphics.Matrix
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.geometry.AffineTransform
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokePaintAnimationClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalInkAnimationApi::class, InkInternalOnlyApi::class)
@RunWith(AndroidJUnit4::class)
class InkShapeWorkflowTest {

    private class RecordingCanvasStrokeRenderer : CanvasStrokeRenderer {
        val inProgressDrawClockMillis = mutableListOf<Long>()
        val completedDrawClockMillis = mutableListOf<Long>()

        override fun drawInternal(
            canvas: Canvas,
            stroke: Stroke,
            strokeToScreenTransform: AffineTransform,
            animatorClockStateMillis: Long,
        ) {
            completedDrawClockMillis.add(animatorClockStateMillis)
        }

        override fun drawInternal(
            canvas: Canvas,
            stroke: Stroke,
            strokeToScreenTransform: Matrix,
            animatorClockStateMillis: Long,
        ) {
            completedDrawClockMillis.add(animatorClockStateMillis)
        }

        override fun drawInternal(
            canvas: Canvas,
            inProgressStroke: InProgressStroke,
            strokeToScreenTransform: AffineTransform,
            animatorClockStateMillis: Long,
        ) {
            inProgressDrawClockMillis.add(animatorClockStateMillis)
        }

        override fun drawInternal(
            canvas: Canvas,
            inProgressStroke: InProgressStroke,
            strokeToScreenTransform: Matrix,
            animatorClockStateMillis: Long,
        ) {
            inProgressDrawClockMillis.add(animatorClockStateMillis)
        }
    }

    private fun createAnimatedBrush(animationDurationMillis: Long = 1000L): Brush {
        val texture =
            BrushPaint.StampingTexture(
                clientTextureId = "test",
                animationFrames = 4,
                animationRows = 2,
                animationColumns = 2,
                animationDurationMillis = animationDurationMillis,
            )
        return Brush(
            family = BrushFamily(paint = BrushPaint(listOf(texture))),
            size = 10f,
            epsilon = 0.1f,
        )
    }

    private fun finishShapeWithSingleInput(shape: InkInProgressShape, brush: Brush): Stroke {
        shape.start(brush, systemElapsedTimeMillis = 0L)
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.finishInput()
        shape.update(shapeDurationMillis = 0L)
        return assertNotNull(shape.getCompletedShape())
    }

    @Test
    fun create_withClock_setsBasePaintAnimationPhaseFromClock() {
        var clockStateMillis = 250L
        val workflow = InkShapeWorkflow(StrokePaintAnimationClock { clockStateMillis })
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)

        val firstShape = workflow.create(workflow.getShapeType(brush))
        val firstStroke = finishShapeWithSingleInput(firstShape, brush)
        assertThat(firstStroke.inputs.getBasePaintAnimationPhase()).isWithin(1e-5f).of(0.75f)

        clockStateMillis = 500L
        val secondShape = workflow.create(workflow.getShapeType(brush))
        val secondStroke = finishShapeWithSingleInput(secondShape, brush)
        assertThat(secondStroke.inputs.getBasePaintAnimationPhase()).isWithin(1e-5f).of(0.5f)
    }

    @Test
    fun create_defaultConstructor_usesStoppedClock() {
        val workflow = InkShapeWorkflow()
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)

        val shape = workflow.create(workflow.getShapeType(brush))
        val stroke = finishShapeWithSingleInput(shape, brush)

        assertThat(stroke.inputs.getBasePaintAnimationPhase()).isEqualTo(0.0f)
    }

    @Test
    fun inProgressShapeRenderer_withClock_passesClockStateMillisToCanvasStrokeRenderer() {
        var clockStateMillis = 150L
        val createdRenderers = mutableListOf<RecordingCanvasStrokeRenderer>()
        val workflow =
            InkShapeWorkflow.createWithCustomRendererFactory(
                StrokePaintAnimationClock { clockStateMillis }
            ) {
                RecordingCanvasStrokeRenderer().also { createdRenderers.add(it) }
            }
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val shape = workflow.create(workflow.getShapeType(brush))
        shape.start(brush, systemElapsedTimeMillis = 0L)
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 0L)

        val canvas = Canvas()
        val transform = Matrix()
        workflow.inProgressShapeRenderer.draw(canvas, shape, transform)

        clockStateMillis = 350L
        workflow.inProgressShapeRenderer.draw(canvas, shape, transform)

        // InkShapeWorkflow creates two CanvasStrokeRenderer instances: one for in-progress
        // rendering
        // and one for completed rendering.
        assertThat(createdRenderers).hasSize(2)
        assertThat(createdRenderers[0].inProgressDrawClockMillis)
            .containsExactly(150L, 350L)
            .inOrder()
        assertThat(createdRenderers[1].inProgressDrawClockMillis).isEmpty()
    }

    @Test
    fun inProgressShapeRenderer_withStoppedClock_passesZeroClockStateMillis() {
        val createdRenderers = mutableListOf<RecordingCanvasStrokeRenderer>()
        val workflow =
            InkShapeWorkflow.createWithCustomRendererFactory(
                StrokePaintAnimationClock.STOPPED_CLOCK
            ) {
                RecordingCanvasStrokeRenderer().also { createdRenderers.add(it) }
            }
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val shape = workflow.create(workflow.getShapeType(brush))
        shape.start(brush, systemElapsedTimeMillis = 0L)
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 0L)

        workflow.inProgressShapeRenderer.draw(Canvas(), shape, Matrix())

        assertThat(createdRenderers).hasSize(2)
        assertThat(createdRenderers[0].inProgressDrawClockMillis).containsExactly(0L)
    }

    @Test
    fun completedShapeRenderer_forwardsAnimatorClockStateMillisToCanvasStrokeRenderer() {
        val createdRenderers = mutableListOf<RecordingCanvasStrokeRenderer>()
        val workflow =
            InkShapeWorkflow.createWithCustomRendererFactory(StrokePaintAnimationClock { 100L }) {
                RecordingCanvasStrokeRenderer().also { createdRenderers.add(it) }
            }
        val brush = createAnimatedBrush(animationDurationMillis = 1000L)
        val shape = workflow.create(workflow.getShapeType(brush))
        val stroke = finishShapeWithSingleInput(shape, brush)

        workflow.completedShapeRenderer.draw(
            canvas = Canvas(),
            shape = stroke,
            strokeToScreenTransform = Matrix(),
            animatorClockStateMillis = 420L,
        )

        assertThat(createdRenderers).hasSize(2)
        assertThat(createdRenderers[1].completedDrawClockMillis).containsExactly(420L)
        assertThat(createdRenderers[0].completedDrawClockMillis).isEmpty()
    }
}
