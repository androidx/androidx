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

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.View
import androidx.ink.authoring.samples.conditionalInkShapeWorkflowSample
import androidx.ink.authoring.samples.configureInProgressShapesViewSample
import androidx.ink.authoring.samples.createStraightLineInkInProgressShape
import androidx.ink.authoring.samples.onShapesCompletedHandoffSample
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.test.annotation.UiThreadTest
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalInkCustomShapeWorkflowApi::class)
@RunWith(AndroidJUnit4::class)
@UiThreadTest
class ShapeWorkflowSamplesTest {

    private val context: Context
        get() {
            val appContext = ApplicationProvider.getApplicationContext<Context>()
            val displayManager =
                appContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            return appContext.createDisplayContext(
                displayManager.getDisplay(Display.DEFAULT_DISPLAY)
            )
        }

    @Test
    fun conditionalInkShapeWorkflowSample_runsWithoutError() {
        conditionalInkShapeWorkflowSample(context)
    }

    @Test
    fun createStraightLineInkInProgressShape_projectsPredictionsPreservesSeedAndRecycles() {
        val inkShape = InkInProgressShape()
        val shape = createStraightLineInkInProgressShape(inkShape)
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(),
                colorIntArgb = 0xFF000000.toInt(),
                size = 10f,
                epsilon = 0.1f,
            )

        shape.start(brush, systemElapsedTimeMillis = 100L)
        val initialNoiseSeed = inkShape.noiseSeed

        // Single real point + prediction: zero-length segment must not throw when projecting.
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 30f, y = 20f, elapsedTimeMillis = 8L),
        )
        shape.update(shapeDurationMillis = 0L)
        assertNotNull(shape.getUpdatedRegion())
        shape.resetUpdatedRegion()
        assertThat(shape.getUpdatedRegion()).isNull()

        // Second real point + off-axis forward prediction (100, 50) projected collinearly to (100,
        // 20).
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 50f, y = 20f, elapsedTimeMillis = 10L),
            predictedInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 100f, y = 50f, elapsedTimeMillis = 16L),
        )
        shape.update(shapeDurationMillis = 10L)
        val projectedUpdatedRegion = assertNotNull(shape.getUpdatedRegion())
        assertThat(projectedUpdatedRegion.xMin).isAtMost(10f)
        assertThat(projectedUpdatedRegion.xMax).isAtLeast(100f)
        // Because the off-axis y=50 prediction was projected onto y=20, yMax stays near 20 +
        // size/2.
        assertThat(projectedUpdatedRegion.yMax).isLessThan(35f)

        shape.resetUpdatedRegion()
        assertThat(shape.getUpdatedRegion()).isNull()

        // Backwards prediction (x=30, ratio < 1) is ignored, while updated region still covers old
        // x=100.
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 60f, y = 20f, elapsedTimeMillis = 20L),
            predictedInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 30f, y = 20f, elapsedTimeMillis = 26L),
        )
        shape.update(shapeDurationMillis = 20L)
        val movedUpdatedRegion = assertNotNull(shape.getUpdatedRegion())
        assertThat(movedUpdatedRegion.xMax).isAtLeast(100f)

        shape.finishInput()
        shape.update(shapeDurationMillis = 25L)
        val completedStroke = assertNotNull(shape.getCompletedShape())
        assertThat(completedStroke.inputs.size).isEqualTo(2)
        assertThat(inkShape.noiseSeed).isEqualTo(initialNoiseSeed)
        assertThat(completedStroke.inputs.getNoiseSeed()).isEqualTo(initialNoiseSeed)

        shape.prepareToRecycle()
        assertThat(shape.isCanceled()).isFalse()

        // Verify cancellation after recycle.
        shape.start(brush, systemElapsedTimeMillis = 200L)
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 0f, y = 0f, elapsedTimeMillis = 0L)
                    .add(type = InputToolType.STYLUS, x = 40f, y = 40f, elapsedTimeMillis = 10L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 10L)
        shape.resetUpdatedRegion()
        shape.cancel()
        assertThat(shape.isCanceled()).isTrue()
        assertThat(shape.getUpdatedRegion()).isNotNull()
    }

    @Test
    fun configureInProgressShapesViewSample_configuresWorkflowAndListeners() {
        val view = InProgressShapesView<Brush, InkInProgressShape, Stroke>(context)
        val dryLayerView = View(context)
        val workflow = InkShapeWorkflow()
        val brush =
            Brush.createWithColorIntArgb(
                StockBrushes.marker(),
                colorIntArgb = 0xFF000000.toInt(),
                size = 10f,
                epsilon = 0.1f,
            )
        val completedShapes = mutableListOf<Stroke>()

        configureInProgressShapesViewSample(
            inProgressShapesView = view,
            dryLayerView = dryLayerView,
            shapeWorkflow = workflow,
            onAddCompletedShapes = { completedShapes.addAll(it) },
            currentShapeSpec = { brush },
        )
        assertThat(view.customShapeWorkflow).isSameInstanceAs(workflow)

        onShapesCompletedHandoffSample(
            inProgressShapesView = view,
            dryLayerView = dryLayerView,
            onAddCompletedShapes = { completedShapes.addAll(it) },
        )
    }
}
