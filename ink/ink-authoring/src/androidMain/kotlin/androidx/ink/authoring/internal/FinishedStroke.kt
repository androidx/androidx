/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.graphics.Matrix
import androidx.ink.authoring.InProgressStrokeId

/**
 * Includes the [CompletedShapeT] along with transforms indicating where the stroke is on screen.
 *
 * [strokeToViewTransform] maps stroke coordinates to view coordinates under
 * [startViewToWorldTransform] (the view's `viewToWorldTransform` when the stroke started, with
 * inverse [startWorldToViewTransform]). Use [fillStrokeToViewTransform] to obtain the effective
 * transform under a newer world-to-view transform.
 */
internal class FinishedStroke<CompletedShapeT : Any>(
    val strokeId: InProgressStrokeId,
    val stroke: CompletedShapeT,
    val strokeToViewTransform: Matrix,
    val startViewToWorldTransform: Matrix = Matrix(),
    val startWorldToViewTransform: Matrix = Matrix(),
) {
    /**
     * Populates [outTransform] with the transform from stroke coordinates to view coordinates,
     * starting from [strokeToViewTransform] and accounting for any change from
     * [startWorldToViewTransform] to [currentWorldToViewTransform].
     */
    fun fillStrokeToViewTransform(currentWorldToViewTransform: Matrix, outTransform: Matrix) {
        outTransform.set(strokeToViewTransform)
        if (currentWorldToViewTransform != startWorldToViewTransform) {
            outTransform.postConcat(startViewToWorldTransform)
            outTransform.postConcat(currentWorldToViewTransform)
        }
    }
}
