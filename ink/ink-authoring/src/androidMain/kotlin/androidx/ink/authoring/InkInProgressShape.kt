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

import android.util.Log
import androidx.ink.brush.Brush
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.geometry.Box
import androidx.ink.geometry.BoxAccumulator
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import androidx.ink.strokes.StrokePaintAnimationClock
import kotlin.random.Random

/**
 * An implementation of [InProgressShape] that wraps [androidx.ink.strokes.InProgressStroke] to
 * build standard Jetpack Ink [Stroke] objects from [Brush] specifications.
 *
 * This is the [InProgressShape] created by [InkShapeWorkflow.create], and can also be composed
 * inside a custom [InProgressShape] to delegate standard Ink stroke construction (or to transform
 * pointer inputs into a standard Ink stroke, such as snapping a freehand gesture to a straight line
 * rendered with an Ink [Brush]).
 *
 * When delegating to [InkInProgressShape] within a custom [ShapeWorkflow], render instances using
 * [InkShapeWorkflow.inProgressShapeRenderer].
 *
 * @param strokePaintAnimationClock Clock providing animation state for animated brush paints.
 * @sample androidx.ink.authoring.samples.createStraightLineInkInProgressShape
 */
@OptIn(ExperimentalInkAnimationApi::class)
public class InkInProgressShape
@ExperimentalInkAnimationApi
public constructor(private val strokePaintAnimationClock: StrokePaintAnimationClock) :
    InProgressShape<Brush, Stroke> {

    /** Creates an [InkInProgressShape] with default non-animated paint clock state. */
    public constructor() : this(StrokePaintAnimationClock.STOPPED_CLOCK)

    internal val inProgressStroke = InProgressStroke()

    /**
     * The per-stroke seed value currently being used to seed the brush's noise behaviors, if any.
     *
     * Combined with each [androidx.ink.brush.behavior.NoiseNode.seed] in the [Brush] (across all
     * coats and behaviors) and preserved on the completed [Stroke.inputs]. Updated on each call to
     * [start] (to a random value if not explicitly provided) and reset to `0` by
     * [prepareToRecycle]. When a custom [InProgressShape] delegates to [InkInProgressShape] and
     * needs to call [start] multiple times during a single gesture (for example, to rebuild a
     * straight line or snapped shape with a [Brush] that uses randomized tip effects without those
     * effects flickering between frames), pass this value to [start] to preserve tip effect
     * continuity across restarts.
     *
     * @sample androidx.ink.authoring.samples.createStraightLineInkInProgressShape
     */
    public var noiseSeed: Int = 0
        private set

    private var hasBrushPaintAnimation = false
    private var hasBrushTipAnimation = false

    private var canceled = false

    override fun isCanceled(): Boolean = canceled

    private var updateSinceResetUpdatedRegion = false
    private var cancelSinceResetUpdatedRegion = false

    /** Used by [getUpdatedRegion]. */
    private val scratchUpdatedRegion = BoxAccumulator()

    /** Used by [getBoundingBox]. */
    private val scratchBoundingBox = BoxAccumulator()

    /**
     * Used on a very short-term basis to be overwritten by `populate*` functions, and its result
     * added somewhere else for accumulation.
     */
    private val scratchBoxAccumulator = BoxAccumulator()

    /**
     * Starts this shape with the given [shapeSpec] and [systemElapsedTimeMillis], choosing a new
     * random value for [noiseSeed].
     *
     * @param shapeSpec The [Brush] used to style the upcoming inputs.
     * @param systemElapsedTimeMillis The system time corresponding to an elapsed time of 0 for this
     *   shape (see [InProgressShape.start]).
     */
    override fun start(shapeSpec: Brush, systemElapsedTimeMillis: Long) {
        start(shapeSpec, systemElapsedTimeMillis, noiseSeed = Random.Default.nextInt())
    }

    /**
     * Starts this shape with the given [shapeSpec], [systemElapsedTimeMillis], and [noiseSeed].
     *
     * Behaves like [InProgressShape.start], except it uses the explicitly supplied [noiseSeed]
     * instead of choosing a random value. This is useful for reproducible behavior or when a custom
     * [InProgressShape] delegates to [InkInProgressShape] and restarts it mid-gesture while
     * preserving the previous [noiseSeed] so randomized tip effects do not flicker between frames.
     *
     * @param shapeSpec The [Brush] used to style the upcoming inputs.
     * @param systemElapsedTimeMillis The system time corresponding to an elapsed time of 0 for this
     *   shape (see [InProgressShape.start]).
     * @param noiseSeed The per-stroke seed value used to seed the brush's noise behaviors, if any.
     * @sample androidx.ink.authoring.samples.createStraightLineInkInProgressShape
     */
    public fun start(shapeSpec: Brush, systemElapsedTimeMillis: Long, noiseSeed: Int) {
        prepareToRecycle()
        this.noiseSeed = noiseSeed
        val brushFamilyLoopDurationMillis = shapeSpec.family.paintAnimationLoopDurationMillis
        val basePaintAnimationPhase =
            StrokePaintAnimationClock.calculateBasePaintAnimationPhaseForNewStroke(
                clockStateMillis = strokePaintAnimationClock.getClockStateMillis(),
                brushFamilyLoopDurationMillis = brushFamilyLoopDurationMillis,
            )
        inProgressStroke.start(
            brush = shapeSpec,
            noiseSeed = noiseSeed,
            basePaintAnimationPhase = basePaintAnimationPhase,
        )
        hasBrushPaintAnimation = brushFamilyLoopDurationMillis > 0L
        hasBrushTipAnimation = inProgressStroke.changesWithTime()
    }

    override fun enqueueInputs(realInputs: StrokeInputBatch, predictedInputs: StrokeInputBatch) {
        try {
            inProgressStroke.enqueueInputs(realInputs, predictedInputs)
        } catch (t: Throwable) {
            // TODO(b/306361370): Throw here once input is more sanitized.
            Log.w("InkInProgressShape", "Error during InProgressStroke.enqueueInputs", t)
        }
    }

    override fun changesWithTime(): Boolean = hasBrushTipAnimation || hasBrushPaintAnimation

    override fun update(shapeDurationMillis: Long) {
        // Update these values even if the underlying [InProgressStroke] doesn't need updating, so
        // that
        // brush paint animations can be properly rendered.
        updateSinceResetUpdatedRegion = true
        runCatching { inProgressStroke.updateShape(shapeDurationMillis) }
            .exceptionOrNull()
            ?.let {
                Log.w(
                    InkInProgressShape::class.simpleName,
                    "Error during InProgressStroke.updateShape",
                    it,
                )
            }
    }

    override fun cancel() {
        canceled = true
        cancelSinceResetUpdatedRegion = true
    }

    override fun getUpdatedRegion(): Box? {
        scratchUpdatedRegion.reset()
        if (cancelSinceResetUpdatedRegion) {
            // When a stroke has been canceled, the entire stroke is considered updated because it
            // is
            // being removed from the screen.
            scratchUpdatedRegion.add(getBoundingBox())
        }
        if (updateSinceResetUpdatedRegion) {
            scratchUpdatedRegion.add(inProgressStroke.populateUpdatedRegion(scratchBoxAccumulator))
            // When a stroke has brush paint animation, assume it needs to fully re-render with each
            // timestamp change. This means the updated region is mostly equivalent to the stroke's
            // bounding box, but also include the stroke's updated region in case there's an update
            // that
            // lies outside the current bounding box - for example, an overshot prediction being
            // erased or
            // the disappearing end of a laser pointer style stroke.
            if (hasBrushPaintAnimation) {
                scratchUpdatedRegion.add(getBoundingBox())
            }
        }
        return scratchUpdatedRegion.box
    }

    private fun getBoundingBox(): Box? {
        scratchBoundingBox.reset()
        for (coatIndex in 0 until inProgressStroke.getBrushCoatCount()) {
            scratchBoundingBox.add(
                inProgressStroke.populateMeshBounds(coatIndex, scratchBoxAccumulator)
            )
        }
        return scratchBoundingBox.box
    }

    override fun resetUpdatedRegion() {
        cancelSinceResetUpdatedRegion = false
        updateSinceResetUpdatedRegion = false
        inProgressStroke.resetUpdatedRegion()
    }

    override fun finishInput() {
        inProgressStroke.finishInput()
    }

    override fun forceCompletion() {
        inProgressStroke.updateShape(Long.MAX_VALUE)
    }

    override fun getCompletedShape(): Stroke? =
        if (inProgressStroke.isInputFinished() && !inProgressStroke.isUpdateNeeded()) {
            inProgressStroke.toImmutable()
        } else {
            null
        }

    override fun prepareToRecycle() {
        updateSinceResetUpdatedRegion = false
        cancelSinceResetUpdatedRegion = false
        canceled = false
        hasBrushPaintAnimation = false
        hasBrushTipAnimation = false
        noiseSeed = 0
        inProgressStroke.clear()
    }
}
