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

@file:JvmName("InProgressShapesViewSamples")

package androidx.ink.authoring.samples

import android.annotation.SuppressLint
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.annotation.Sampled
import androidx.ink.authoring.ExperimentalInkCustomShapeWorkflowApi
import androidx.ink.authoring.InProgressShape
import androidx.ink.authoring.InProgressShapesCompletedListener
import androidx.ink.authoring.InProgressShapesView
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.ShapeWorkflow
import androidx.input.motionprediction.MotionEventPredictor
import kotlin.jvm.JvmName

/**
 * Demonstrates configuring an [InProgressShapesView] with a [ShapeWorkflow], registering an
 * [InProgressShapesCompletedListener], and forwarding touch events with [MotionEventPredictor].
 */
@ExperimentalInkCustomShapeWorkflowApi
@SuppressLint("ClickableViewAccessibility")
@Sampled
public fun <
    ShapeSpecT : Any,
    InProgressShapeT : InProgressShape<ShapeSpecT, CompletedShapeT>,
    CompletedShapeT : Any,
> configureInProgressShapesViewSample(
    inProgressShapesView: InProgressShapesView<ShapeSpecT, InProgressShapeT, CompletedShapeT>,
    dryLayerView: View,
    shapeWorkflow: ShapeWorkflow<ShapeSpecT, InProgressShapeT, CompletedShapeT>,
    onAddCompletedShapes: (Collection<CompletedShapeT>) -> Unit,
    currentShapeSpec: () -> ShapeSpecT,
) {
    // Configure customShapeWorkflow before calling eagerInit() or startShape().
    inProgressShapesView.customShapeWorkflow = shapeWorkflow
    inProgressShapesView.eagerInit()

    inProgressShapesView.addCompletedShapesListener(
        object : InProgressShapesCompletedListener<CompletedShapeT> {
            override fun onShapesCompleted(shapes: Map<InProgressStrokeId, CompletedShapeT>) {
                // Add completed shapes to your dry layer, invalidate it, and remove them from
                // InProgressShapesView in the same UI thread run loop to avoid flicker.
                onAddCompletedShapes(shapes.values)
                dryLayerView.invalidate()
                inProgressShapesView.removeCompletedShapes(shapes.keys)
            }
        }
    )

    val predictor = MotionEventPredictor.newInstance(inProgressShapesView)
    inProgressShapesView.setOnTouchListener { view, event ->
        predictor.record(event)
        val predictedEvent = predictor.predict()
        try {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.requestUnbufferedDispatch(event)
                    val pointerId = event.getPointerId(event.actionIndex)
                    inProgressShapesView.startShape(event, pointerId, currentShapeSpec())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until event.pointerCount) {
                        inProgressShapesView.addToShape(
                            event,
                            event.getPointerId(i),
                            predictedEvent,
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val pointerId = event.getPointerId(event.actionIndex)
                    val isCanceled =
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            (event.flags and MotionEvent.FLAG_CANCELED) != 0
                    if (isCanceled) {
                        inProgressShapesView.cancelShape(event, pointerId)
                    } else {
                        inProgressShapesView.finishShape(event, pointerId)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    inProgressShapesView.cancelUnfinishedShapes()
                    true
                }
                else -> false
            }
        } finally {
            predictedEvent?.recycle()
        }
    }
}

/**
 * Demonstrates handing off completed shapes from [InProgressShapesView] to a dry-layer [View]
 * without flicker by calling [View.invalidate] and [InProgressShapesView.removeCompletedShapes] in
 * the same UI thread run loop.
 */
@ExperimentalInkCustomShapeWorkflowApi
@Sampled
public fun <CompletedShapeT : Any> onShapesCompletedHandoffSample(
    inProgressShapesView: InProgressShapesView<*, *, CompletedShapeT>,
    dryLayerView: View,
    onAddCompletedShapes: (Collection<CompletedShapeT>) -> Unit,
) {
    inProgressShapesView.addCompletedShapesListener(
        object : InProgressShapesCompletedListener<CompletedShapeT> {
            override fun onShapesCompleted(shapes: Map<InProgressStrokeId, CompletedShapeT>) {
                onAddCompletedShapes(shapes.values)
                dryLayerView.invalidate()
                inProgressShapesView.removeCompletedShapes(shapes.keys)
            }
        }
    )
}
