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

import androidx.annotation.RestrictTo
import androidx.ink.brush.Brush
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokePaintAnimationClock

/**
 * The standard Jetpack Ink implementation of [ShapeWorkflow] for authoring [Stroke] objects from
 * [Brush] specifications, backed by [InkInProgressShape] and [CanvasStrokeRenderer].
 *
 * Apps that only need standard Ink strokes should prefer [InProgressStrokesView] (or
 * `InProgressStrokes` in Jetpack Compose) instead of using this class directly. The primary use
 * case for [InkShapeWorkflow] is composition inside a custom [ShapeWorkflow] that conditionally
 * delegates standard Ink [Brush] shapes to [InkShapeWorkflow] while implementing custom shapes
 * itself.
 *
 * @sample androidx.ink.authoring.samples.conditionalInkShapeWorkflowSample
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // FutureJetpackApi
@ExperimentalInkCustomShapeWorkflowApi
@OptIn(ExperimentalInkAnimationApi::class)
public class InkShapeWorkflow
private constructor(
    private val strokePaintAnimationClock: StrokePaintAnimationClock,
    inProgressStrokeRenderer: CanvasStrokeRenderer,
    completedStrokeRenderer: CanvasStrokeRenderer,
) : ShapeWorkflow<Brush, InkInProgressShape, Stroke> {

    /**
     * Creates an [InkShapeWorkflow] with the given [textureBitmapStore] and default non-animated
     * paint clock state ([StrokePaintAnimationClock.STOPPED_CLOCK]).
     *
     * @param textureBitmapStore The [TextureBitmapStore] used to retrieve image data for drawing
     *   textured strokes. Defaults to a no-op store that loads no custom textures.
     */
    @JvmOverloads
    public constructor(
        textureBitmapStore: TextureBitmapStore = TextureBitmapStore { null }
    ) : this(
        StrokePaintAnimationClock.STOPPED_CLOCK,
        CanvasStrokeRenderer.create(textureBitmapStore),
        CanvasStrokeRenderer.create(textureBitmapStore),
    )

    /**
     * Creates an [InkShapeWorkflow] with the given [strokePaintAnimationClock] and
     * [textureBitmapStore].
     *
     * @param strokePaintAnimationClock Clock providing animation state for animated brush paints.
     * @param textureBitmapStore The [TextureBitmapStore] used to retrieve image data for drawing
     *   textured strokes. Defaults to a no-op store that loads no custom textures.
     */
    @ExperimentalInkAnimationApi
    @JvmOverloads
    public constructor(
        strokePaintAnimationClock: StrokePaintAnimationClock,
        textureBitmapStore: TextureBitmapStore = TextureBitmapStore { null },
    ) : this(
        strokePaintAnimationClock,
        CanvasStrokeRenderer.create(textureBitmapStore),
        CanvasStrokeRenderer.create(textureBitmapStore),
    )

    // Only one shape type for now, backed by InProgressStroke. But theoretically, if the underlying
    // resources of InProgressShape are tailored to specific brush types (e.g. particles vs.
    // continuous), then that could be differentiated here for further optimization.
    override fun getShapeType(shapeSpec: Brush): Int = 9_14_11 // INK

    override fun create(shapeType: Int): InkInProgressShape =
        InkInProgressShape(strokePaintAnimationClock)

    // Uses its own instance of CanvasStrokeRenderer on the render thread.
    override val inProgressShapeRenderer: InProgressShapeRenderer<InkInProgressShape> =
        InkInProgressShapeRenderer(strokePaintAnimationClock, inProgressStrokeRenderer)

    // Uses its own instance of CanvasStrokeRenderer on the UI thread.
    override val completedShapeRenderer: CompletedShapeRenderer<Stroke> =
        InkCompletedShapeRenderer(completedStrokeRenderer)

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
    @InkInternalOnlyApi
    public companion object {
        /**
         * Creates an [InkShapeWorkflow] using [customRendererFactory] to construct separate
         * [CanvasStrokeRenderer] instances for [inProgressShapeRenderer] (render thread) and
         * [completedShapeRenderer] (UI thread).
         */
        @JvmStatic
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
        @InkInternalOnlyApi
        @ExperimentalInkAnimationApi
        public fun createWithCustomRendererFactory(
            strokePaintAnimationClock: StrokePaintAnimationClock,
            customRendererFactory: () -> CanvasStrokeRenderer,
        ): InkShapeWorkflow =
            InkShapeWorkflow(
                strokePaintAnimationClock,
                customRendererFactory(),
                customRendererFactory(),
            )
    }
}
