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

import android.graphics.Canvas
import android.graphics.Matrix

/**
 * Implement this interface to render an [InProgressShape] to a [Canvas] while the shape is still in
 * progress.
 *
 * Provided to [InProgressShapesView] via [ShapeWorkflow.inProgressShapeRenderer]. When building a
 * custom [ShapeWorkflow] that conditionally delegates standard Ink strokes to [InkShapeWorkflow],
 * delegate rendering of [InkInProgressShape] instances to
 * [InkShapeWorkflow.inProgressShapeRenderer].
 */
@ExperimentalInkCustomShapeWorkflowApi
public interface InProgressShapeRenderer<in InProgressShapeT : InProgressShape<*, *>> {
    /**
     * Draw the given [shape] onto the provided [canvas]. This will typically be called on a
     * separate render thread, but before [android.os.Build.VERSION_CODES.Q], there is no separate
     * render thread and the UI thread is used instead.
     *
     * @param canvas The [Canvas] to draw to, with [strokeToScreenTransform] already applied.
     *   Implementations should draw in the [shape]'s local coordinate space and must not re-apply
     *   [strokeToScreenTransform] to [canvas].
     * @param shape The [InProgressShape] to draw.
     * @param strokeToScreenTransform The full [Matrix] transform from the [shape]'s local
     *   coordinate space to screen coordinates that has already been applied to [canvas]. Most
     *   implementations do not need to use this matrix directly, but it is provided for renderers
     *   that need it (for example, for analytical anti-aliasing or when delegating to
     *   [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer]).
     */
    public fun draw(canvas: Canvas, shape: InProgressShapeT, strokeToScreenTransform: Matrix)
}
