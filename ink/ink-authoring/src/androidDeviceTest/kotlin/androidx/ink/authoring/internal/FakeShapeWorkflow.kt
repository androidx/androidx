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
package androidx.ink.authoring.internal

import android.graphics.Canvas
import android.graphics.Matrix
import androidx.ink.authoring.CompletedShapeRenderer
import androidx.ink.authoring.ExperimentalInkCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapeRenderer
import androidx.ink.authoring.ShapeWorkflow
import androidx.ink.geometry.Box
import androidx.ink.geometry.ImmutableBox
import androidx.ink.geometry.ImmutableVec
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInputBatch

/** A test-only implementation that implements the [ShapeWorkflow] interface in a trivial way. */
@ExperimentalInkCustomShapeWorkflowApi
internal class FakeShapeWorkflow :
    ShapeWorkflow<FakeShapeSpec, FakeInProgressShape, ImmutableStrokeInputBatch> {

    override fun getShapeType(shapeSpec: FakeShapeSpec): Int {
        // Pretend there is some recycling benefit to treating these different parameter categories
        // as
        // different types of shapes.
        var shapeType = 0
        shapeType += if (shapeSpec.updatesAfterCompletion) 1 else 0
        shapeType += if (shapeSpec.completionAfterFinishDurationMillis > 0) 2 else 0
        return shapeType
    }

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
            ) {}
        }
}

internal class FakeShapeSpec(
    val completionAfterFinishDurationMillis: Long = 0,
    val updatesAfterCompletion: Boolean = false,
)

/** A test-only implementation that implements the [InProgressShape] interface in a trivial way. */
@ExperimentalInkCustomShapeWorkflowApi
internal class FakeInProgressShape : InProgressShape<FakeShapeSpec, ImmutableStrokeInputBatch> {
    private var shapeSpec: FakeShapeSpec? = null
    internal var startSystemElapsedTimeMillis: Long = Long.MIN_VALUE
        private set

    private val updatedRealInputs = MutableStrokeInputBatch()
    private val pendingRealInputs = MutableStrokeInputBatch()
    internal var lastEnqueuedPredictedInputs: ImmutableStrokeInputBatch =
        ImmutableStrokeInputBatch.EMPTY
        private set

    internal var lastUpdateSystemElapsedTimeMillis: Long? = null
    internal var lastUpdateShapeDurationMillis: Long? = null
    internal var updateCount: Int = 0
        private set

    private var forcedCompletion = false
    private var inputsFinished = false
    private var finishedTimeMillis: Long? = null
    private var updateSinceLastReset = false
    private var canceled = false

    override fun isCanceled(): Boolean = canceled

    override fun start(shapeSpec: FakeShapeSpec, systemElapsedTimeMillis: Long) {
        this.shapeSpec = shapeSpec
        startSystemElapsedTimeMillis = systemElapsedTimeMillis

        updatedRealInputs.clear()
        pendingRealInputs.clear()
        lastEnqueuedPredictedInputs = ImmutableStrokeInputBatch.EMPTY
        lastUpdateSystemElapsedTimeMillis = null
        lastUpdateShapeDurationMillis = null
        updateCount = 0
        forcedCompletion = false
        inputsFinished = false
        finishedTimeMillis = null
        updateSinceLastReset = false
        canceled = false
    }

    override fun enqueueInputs(realInputs: StrokeInputBatch, predictedInputs: StrokeInputBatch) {
        pendingRealInputs.add(realInputs)
        lastEnqueuedPredictedInputs = predictedInputs.toImmutable()
    }

    override fun changesWithTime(): Boolean =
        checkNotNull(shapeSpec).let {
            it.updatesAfterCompletion || it.completionAfterFinishDurationMillis > 0
        }

    override fun update(shapeDurationMillis: Long) {
        require(!canceled) { "update must not be called after cancel" }
        require(shapeDurationMillis >= 0L) {
            "shapeDurationMillis must be non-negative, got $shapeDurationMillis"
        }
        lastUpdateShapeDurationMillis?.let { prevShapeDurationMillis ->
            require(shapeDurationMillis >= prevShapeDurationMillis) {
                "shapeDurationMillis must be monotonically non-decreasing, got $shapeDurationMillis " +
                    "after $prevShapeDurationMillis"
            }
        }
        updatedRealInputs.add(pendingRealInputs)
        pendingRealInputs.clear()
        lastUpdateShapeDurationMillis = shapeDurationMillis
        lastUpdateSystemElapsedTimeMillis = startSystemElapsedTimeMillis + shapeDurationMillis
        if (inputsFinished && finishedTimeMillis == null) {
            finishedTimeMillis = lastUpdateSystemElapsedTimeMillis
        }
        updateCount++
        updateSinceLastReset = true
    }

    override fun forceCompletion() {
        forcedCompletion = true
    }

    override fun cancel() {
        canceled = true
        updateSinceLastReset = true
    }

    override fun getUpdatedRegion(): Box? = if (updateSinceLastReset) FAKE_UPDATE_BOX else null

    override fun resetUpdatedRegion() {
        updateSinceLastReset = false
    }

    override fun finishInput() {
        inputsFinished = true
    }

    override fun getCompletedShape(): ImmutableStrokeInputBatch? {
        val spec = checkNotNull(shapeSpec)
        val finishedTime = finishedTimeMillis ?: return null
        val lastUpdateTime = lastUpdateSystemElapsedTimeMillis ?: return null
        return if (
            forcedCompletion ||
                lastUpdateTime >= (finishedTime + spec.completionAfterFinishDurationMillis)
        ) {
            updatedRealInputs.toImmutable()
        } else {
            null
        }
    }

    private companion object {
        val FAKE_UPDATE_BOX =
            ImmutableBox.fromCenterAndDimensions(
                center = ImmutableVec(1F, 2F),
                width = 3F,
                height = 4F,
            )
    }
}
