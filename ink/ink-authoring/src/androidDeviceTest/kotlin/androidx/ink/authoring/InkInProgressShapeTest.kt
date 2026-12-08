/*
 * Copyright (C) 2025 The Android Open Source Project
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

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.testing.awaitNativePointerCleanupAfter
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalInkCustomShapeWorkflowApi::class, ExperimentalInkAnimationApi::class)
@RunWith(AndroidJUnit4::class)
class InkInProgressShapeTest {

    @Test
    fun getUpdatedRegion_withPaintAnimationThatProgressed_shouldIncludeEntireStroke() {
        val shape = InkInProgressShape()

        // Create a brush with a brush paint animation.
        val brushSize = 10f
        val texture =
            BrushPaint.StampingTexture(
                clientTextureId = "test",
                animationFrames = 8,
                animationRows = 3,
                animationColumns = 3,
                animationDurationMillis = 1000,
            )
        val family = BrushFamily(paint = BrushPaint(listOf(texture)))
        val brush = Brush(family = family, size = brushSize, epsilon = 0.1f)

        shape.start(brush, systemElapsedTimeMillis = 0)

        // Start a stroke with the paint-animated brush and an initial animation progress value.
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 14f, y = 23f, elapsedTimeMillis = 321),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 300)

        // Extend the stroke with an updated animation progress value.
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 34f, y = 63f, elapsedTimeMillis = 338),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 500)

        // Make the below assertions easier by just considering this last update.
        shape.resetUpdatedRegion()

        // Extend the stroke again with another updated animation progress value.
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 54f, y = 93f, elapsedTimeMillis = 355),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.update(shapeDurationMillis = 700)

        // Since the animation progress changed since the last draw, the modified region should
        // cover
        // the entire stroke, not just the new part.
        val updatedRegion = assertNotNull(shape.getUpdatedRegion())
        assertThat(updatedRegion.width).isWithin(0.5f).of((54f - 14f) + brushSize)
        assertThat(updatedRegion.height).isWithin(0.5f).of((93f - 23f) + brushSize)
    }

    @Test
    fun getUpdatedRegion_withPaintAnimationThatDidNotProgress_shouldIncludeOnlyNewPartOfStroke() {
        // TODO: b/394129093 - Once the redraw bug is fixed, duplicate the above test without a
        // progress
        // update on the second add. Since the animation is still on the same progress, the modified
        // region should cover just the new part.
    }

    @OptIn(InkInternalOnlyApi::class)
    @Test
    fun prepareToRecycle_doesNotRetainBrush() {
        val shape = InkInProgressShape()
        // Warm up static companion state before tracking native allocations.
        shape.start(
            Brush(family = BrushFamily(), size = 10f, epsilon = 0.1f),
            systemElapsedTimeMillis = 0,
        )
        shape.prepareToRecycle()

        awaitNativePointerCleanupAfter {
            shape.start(
                Brush(family = BrushFamily(), size = 10f, epsilon = 0.1f),
                systemElapsedTimeMillis = 0,
            )
            shape.prepareToRecycle()
        }

        assertThat(shape.isCanceled()).isFalse()
    }

    @Test
    fun noiseSeed_defaultsToZeroAndResetsOnPrepareToRecycle() {
        val shape = InkInProgressShape()
        val brush = Brush(family = BrushFamily(), size = 10f, epsilon = 0.1f)

        assertThat(shape.noiseSeed).isEqualTo(0)

        shape.start(brush, systemElapsedTimeMillis = 0L, noiseSeed = 12345)
        assertThat(shape.noiseSeed).isEqualTo(12345)

        shape.prepareToRecycle()
        assertThat(shape.noiseSeed).isEqualTo(0)
    }

    @Test
    fun start_withExplicitNoiseSeed_propagatesToCompletedStrokeAndPreservesAcrossRestarts() {
        val shape = InkInProgressShape()
        val brush = Brush(family = BrushFamily(), size = 10f, epsilon = 0.1f)

        shape.start(brush, systemElapsedTimeMillis = 0L, noiseSeed = 42)
        assertThat(shape.noiseSeed).isEqualTo(42)

        // Restart mid-gesture while preserving the current noiseSeed.
        shape.cancel()
        shape.start(brush, systemElapsedTimeMillis = 0L, noiseSeed = shape.noiseSeed)
        assertThat(shape.noiseSeed).isEqualTo(42)

        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.finishInput()
        shape.update(shapeDurationMillis = 10L)

        val completedStroke = assertNotNull(shape.getCompletedShape())
        assertThat(completedStroke.inputs.getNoiseSeed()).isEqualTo(42)
    }

    @Test
    fun start_withoutExplicitNoiseSeed_choosesRandomSeedAndPropagatesToCompletedStroke() {
        val shape = InkInProgressShape()
        val brush = Brush(family = BrushFamily(), size = 10f, epsilon = 0.1f)

        val observedSeeds = mutableSetOf<Int>()
        repeat(10) {
            shape.start(brush, systemElapsedTimeMillis = 0L)
            observedSeeds.add(shape.noiseSeed)
        }
        assertThat(observedSeeds.size).isGreaterThan(1)

        val chosenSeed = shape.noiseSeed
        shape.enqueueInputs(
            realInputs =
                MutableStrokeInputBatch()
                    .add(type = InputToolType.STYLUS, x = 10f, y = 20f, elapsedTimeMillis = 0L),
            predictedInputs = ImmutableStrokeInputBatch.EMPTY,
        )
        shape.finishInput()
        shape.update(shapeDurationMillis = 10L)

        val completedStroke = assertNotNull(shape.getCompletedShape())
        assertThat(completedStroke.inputs.getNoiseSeed()).isEqualTo(chosenSeed)
    }
}
