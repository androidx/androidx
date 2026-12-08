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

@file:JvmName("ShapeWorkflowSamples")

package androidx.ink.authoring.samples

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import androidx.annotation.Sampled
import androidx.ink.authoring.CompletedShapeRenderer
import androidx.ink.authoring.ExperimentalInkCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.InProgressShapesView
import androidx.ink.authoring.InkInProgressShape
import androidx.ink.authoring.InkShapeWorkflow
import androidx.ink.authoring.ShapeWorkflow
import androidx.ink.brush.Brush
import androidx.ink.geometry.Box
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import kotlin.jvm.JvmName

/**
 * Demonstrates a custom [ShapeWorkflow] whose shape spec selects upfront between freehand Ink
 * strokes and straight-line Ink strokes, with both modes taking a [Brush] and delegating to
 * [InkShapeWorkflow] and [InkInProgressShape], and configures an [InProgressShapesView] with it.
 */
@OptIn(ExperimentalInkCustomShapeWorkflowApi::class)
@Sampled
public fun conditionalInkShapeWorkflowSample(context: Context) {
    abstract class MyShapeSpec(val brush: Brush)
    class FreehandSpec(brush: Brush) : MyShapeSpec(brush)
    class StraightLineSpec(brush: Brush) : MyShapeSpec(brush)

    // Wrapper around an InkInProgressShape that accepts MyShapeSpec and delegates either directly
    // to inkShape (for freehand strokes) or to createStraightLineInkInProgressShape (for straight
    // lines).
    class MyInProgressShape(
        val inkShape: InkInProgressShape,
        private val delegate: InProgressShape<Brush, Stroke>,
    ) : InProgressShape<MyShapeSpec, Stroke> {
        override fun start(shapeSpec: MyShapeSpec, systemElapsedTimeMillis: Long) =
            delegate.start(shapeSpec.brush, systemElapsedTimeMillis)

        override fun enqueueInputs(
            realInputs: StrokeInputBatch,
            predictedInputs: StrokeInputBatch,
        ) = delegate.enqueueInputs(realInputs, predictedInputs)

        override fun changesWithTime(): Boolean = delegate.changesWithTime()

        override fun update(shapeDurationMillis: Long) = delegate.update(shapeDurationMillis)

        override fun cancel() = delegate.cancel()

        override fun isCanceled(): Boolean = delegate.isCanceled()

        override fun getUpdatedRegion(): Box? = delegate.getUpdatedRegion()

        override fun resetUpdatedRegion() = delegate.resetUpdatedRegion()

        override fun finishInput() = delegate.finishInput()

        override fun forceCompletion() = delegate.forceCompletion()

        override fun getCompletedShape(): Stroke? = delegate.getCompletedShape()

        override fun prepareToRecycle() = delegate.prepareToRecycle()
    }

    class MyShapeWorkflow : ShapeWorkflow<MyShapeSpec, MyInProgressShape, Stroke> {
        // Pass a TextureBitmapStore here if using custom brush textures.
        private val inkWorkflow = InkShapeWorkflow()

        // Remap InkShapeWorkflow shape types into distinct even (freehand) and odd (straight-line)
        // IDs
        // so freehand and straight-line MyInProgressShape instances are pooled separately without
        // colliding.
        private val inkShapeTypes = mutableListOf<Int>()

        override fun getShapeType(shapeSpec: MyShapeSpec): Int {
            val inkType = inkWorkflow.getShapeType(shapeSpec.brush)
            val index =
                inkShapeTypes.indexOf(inkType).takeIf { it >= 0 }
                    ?: inkShapeTypes.size.also { inkShapeTypes.add(inkType) }
            return when (shapeSpec) {
                is FreehandSpec -> index * 2
                is StraightLineSpec -> index * 2 + 1
                else -> throw IllegalArgumentException("Unsupported shapeSpec: $shapeSpec")
            }
        }

        override fun create(shapeType: Int): MyInProgressShape {
            val inkShape = inkWorkflow.create(inkShapeTypes[shapeType / 2])
            val delegate =
                if (shapeType % 2 == 0) {
                    inkShape
                } else {
                    createStraightLineInkInProgressShape(inkShape)
                }
            return MyInProgressShape(inkShape, delegate)
        }

        override val inProgressShapeRenderer: InProgressShapeRenderer<MyInProgressShape> =
            object : InProgressShapeRenderer<MyInProgressShape> {
                override fun draw(
                    canvas: Canvas,
                    shape: MyInProgressShape,
                    strokeToScreenTransform: Matrix,
                ) {
                    inkWorkflow.inProgressShapeRenderer.draw(
                        canvas,
                        shape.inkShape,
                        strokeToScreenTransform,
                    )
                }
            }

        override val completedShapeRenderer: CompletedShapeRenderer<Stroke> =
            inkWorkflow.completedShapeRenderer
    }

    val inProgressShapesView = InProgressShapesView<MyShapeSpec, MyInProgressShape, Stroke>(context)
    inProgressShapesView.customShapeWorkflow = MyShapeWorkflow()
}
