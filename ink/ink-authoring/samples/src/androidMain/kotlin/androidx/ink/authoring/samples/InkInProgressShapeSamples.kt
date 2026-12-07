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

@file:JvmName("InkInProgressShapeSamples")

package androidx.ink.authoring.samples

import androidx.annotation.Sampled
import androidx.ink.authoring.ExperimentalInkCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InkInProgressShape
import androidx.ink.brush.Brush
import androidx.ink.geometry.Box
import androidx.ink.geometry.BoxAccumulator
import androidx.ink.geometry.MutableSegment
import androidx.ink.geometry.MutableVec
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import kotlin.jvm.JvmName

/**
 * Creates a custom [InProgressShape] that wraps [inkShape] to render a straight line using any Ink
 * [Brush], preserving the random noise seed across mid-gesture restarts so randomized brush tip
 * effects do not flicker as the endpoint moves and projecting predicted input collinearly onto the
 * line segment.
 */
@ExperimentalInkCustomShapeWorkflowApi
@Sampled
public fun createStraightLineInkInProgressShape(
    inkShape: InkInProgressShape
): InProgressShape<Brush, Stroke> {
    class StraightLineInkShape : InProgressShape<Brush, Stroke> {
        private var brush: Brush? = null
        private var startSystemElapsedTimeMillis = 0L
        private var hasRealInput = false
        private var hasPendingInputs = false
        private var hasPendingPredicted = false
        private var hadShownPredicted = false
        private var inputsAreFinished = false
        private var delegateInputsFinished = false

        private val firstRealInput = StrokeInput()
        private val lastRealInput = StrokeInput()
        private val lastPredictedInput = StrokeInput()
        private val scratchInput = StrokeInput()
        private val scratchVec = MutableVec()
        private val realSegment = MutableSegment()
        private val straightLineReal = MutableStrokeInputBatch()
        private val straightLinePredicted = MutableStrokeInputBatch()
        private val previousBounds = BoxAccumulator()
        private val updatedRegion = BoxAccumulator()

        override fun start(shapeSpec: Brush, systemElapsedTimeMillis: Long) {
            prepareToRecycle()
            brush = shapeSpec
            startSystemElapsedTimeMillis = systemElapsedTimeMillis
            // Initial start picks a fresh random noise seed, which update() preserves across
            // restarts.
            inkShape.start(shapeSpec, systemElapsedTimeMillis)
        }

        override fun enqueueInputs(
            realInputs: StrokeInputBatch,
            predictedInputs: StrokeInputBatch,
        ) {
            if (!realInputs.isEmpty()) {
                if (!hasRealInput) {
                    realInputs.populate(0, firstRealInput)
                    hasRealInput = true
                }
                realInputs.populate(realInputs.size - 1, lastRealInput)
                hasPendingInputs = true
            }
            if (!predictedInputs.isEmpty()) {
                predictedInputs.populate(predictedInputs.size - 1, lastPredictedInput)
                hasPendingPredicted = true
                hasPendingInputs = true
            } else {
                hasPendingPredicted = false
                if (hadShownPredicted) {
                    hasPendingInputs = true
                }
            }
        }

        override fun changesWithTime(): Boolean = inkShape.changesWithTime()

        override fun update(shapeDurationMillis: Long) {
            val needsRebuild =
                hasRealInput &&
                    !delegateInputsFinished &&
                    !isCanceled() &&
                    (hasPendingInputs || (inputsAreFinished && hadShownPredicted))
            if (needsRebuild) {
                // InkInProgressShape is designed for appending inputs rather than replacing them,
                // so each
                // straight-line update restarts it with a 2-point real segment (plus an optional
                // collinear
                // predicted point). Canceling first exposes the entire previous bounding box via
                // getUpdatedRegion() so the old line position is erased, while passing the original
                // start
                // time and inkShape.noiseSeed preserves animation progress and brush tip effect
                // continuity
                // across restarts.
                inkShape.cancel()
                previousBounds.add(inkShape.getUpdatedRegion())
                inkShape.start(
                    checkNotNull(brush),
                    startSystemElapsedTimeMillis,
                    noiseSeed = inkShape.noiseSeed,
                )

                straightLineReal.clear()
                straightLineReal.add(firstRealInput)
                if (
                    lastRealInput.x != firstRealInput.x ||
                        lastRealInput.y != firstRealInput.y ||
                        lastRealInput.elapsedTimeMillis != firstRealInput.elapsedTimeMillis
                ) {
                    straightLineReal.add(lastRealInput)
                }
                realSegment.start.x = firstRealInput.x
                realSegment.start.y = firstRealInput.y
                realSegment.end.x = lastRealInput.x
                realSegment.end.y = lastRealInput.y

                straightLinePredicted.clear()
                hadShownPredicted = false
                if (
                    !inputsAreFinished &&
                        hasPendingPredicted &&
                        lastPredictedInput.elapsedTimeMillis >= lastRealInput.elapsedTimeMillis &&
                        realSegment.computeDisplacement(scratchVec).computeMagnitudeSquared() > 0f
                ) {
                    scratchVec.x = lastPredictedInput.x
                    scratchVec.y = lastPredictedInput.y
                    val predictedRatioAlongReal = realSegment.project(scratchVec)
                    // Only show a predicted point extending forward past the last real input,
                    // coerced onto
                    // the line through realSegment to prevent kinks or backwards-folding artifacts.
                    if (predictedRatioAlongReal > 1f && predictedRatioAlongReal.isFinite()) {
                        realSegment.computeLerpPoint(predictedRatioAlongReal, scratchVec)
                        scratchInput.update(
                            x = scratchVec.x,
                            y = scratchVec.y,
                            elapsedTimeMillis = lastPredictedInput.elapsedTimeMillis,
                            toolType = lastPredictedInput.toolType,
                            strokeUnitLengthCm = lastPredictedInput.strokeUnitLengthCm,
                            pressure = lastPredictedInput.pressure,
                            tiltRadians = lastPredictedInput.tiltRadians,
                            orientationRadians = lastPredictedInput.orientationRadians,
                        )
                        straightLinePredicted.add(scratchInput)
                        hadShownPredicted = true
                    }
                }
                inkShape.enqueueInputs(straightLineReal, straightLinePredicted)
                hasPendingInputs = false
            }
            if (inputsAreFinished && !delegateInputsFinished && !isCanceled()) {
                inkShape.finishInput()
                delegateInputsFinished = true
            }
            inkShape.update(shapeDurationMillis)
        }

        override fun cancel() = inkShape.cancel()

        override fun isCanceled(): Boolean = inkShape.isCanceled()

        override fun getUpdatedRegion(): Box? {
            updatedRegion.reset()
            updatedRegion.add(inkShape.getUpdatedRegion())
            updatedRegion.add(previousBounds)
            return updatedRegion.box
        }

        override fun resetUpdatedRegion() {
            previousBounds.reset()
            inkShape.resetUpdatedRegion()
        }

        override fun finishInput() {
            // Defer inkShape.finishInput() until update() so any final real endpoint is submitted
            // without predicted inputs before finishing.
            inputsAreFinished = true
        }

        override fun forceCompletion() = inkShape.forceCompletion()

        override fun getCompletedShape(): Stroke? = inkShape.getCompletedShape()

        override fun prepareToRecycle() {
            brush = null
            startSystemElapsedTimeMillis = 0L
            hasRealInput = false
            hasPendingInputs = false
            hasPendingPredicted = false
            hadShownPredicted = false
            inputsAreFinished = false
            delegateInputsFinished = false
            straightLineReal.clear()
            straightLinePredicted.clear()
            previousBounds.reset()
            updatedRegion.reset()
            inkShape.prepareToRecycle()
        }
    }

    return StraightLineInkShape()
}
