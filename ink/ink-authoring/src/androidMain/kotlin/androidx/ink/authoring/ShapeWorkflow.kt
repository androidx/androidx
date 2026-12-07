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

/**
 * An interface that can be implemented to provide custom inking functionality which replaces or
 * augments the standard Jetpack Ink behavior. Providing an implementation of this is an advanced
 * feature that isn't recommended for most apps - most use cases should prefer to use
 * [InProgressStrokesView] (or `InProgressStrokes` in Jetpack Compose) with
 * [androidx.ink.brush.StockBrushes] or a custom [androidx.ink.brush.BrushFamily], which can be
 * loaded with [androidx.ink.storage.BrushFamilySerialization.decode] if created with the
 * [Cahier](https://github.com/android/cahier#brush-designer) brush designer. But if those don't
 * satisfy the need for fully custom programmatic geometry of stroke-like objects based on pointer
 * input data, this interface can be implemented to control that while still taking advantage of
 * Ink's low latency drawing capabilities via [InProgressShapesView] (or
 * [androidx.ink.authoring.compose.InProgressShapes] in Jetpack Compose).
 *
 * The primary purpose of this object is to manage the recycling lifecycle of [InProgressShape]
 * instances and supply the renderers used for wet ([inProgressShapeRenderer]) and handed-off dry
 * ([completedShapeRenderer]) shapes. A new instance will only be requested via [create] when the
 * internal recycling logic determines it's necessary, and most of the time it will reuse existing
 * recycled instances via [InProgressShape.start].
 *
 * A common pattern is to implement a custom [ShapeWorkflow] that conditionally delegates standard
 * Ink [androidx.ink.brush.Brush] shapes to [InkShapeWorkflow] (and wraps [InkInProgressShape] and
 * [InkShapeWorkflow]'s renderers) while handling specialized shapes (such as straight lines or
 * geometric primitives) directly. When delegating to [InkShapeWorkflow]:
 * * Keep shape type IDs returned by [getShapeType] distinct from those returned by
 *   [InkShapeWorkflow.getShapeType] (for example, by remapping delegated IDs rather than assuming a
 *   fixed integer value).
 * * Forward both [CompletedShapeRenderer.draw] and [CompletedShapeRenderer.changesWithTime] to
 *   [InkShapeWorkflow.completedShapeRenderer] for delegated Ink [androidx.ink.strokes.Stroke]
 *   shapes (or delegate [completedShapeRenderer] directly to
 *   [InkShapeWorkflow.completedShapeRenderer] if all completed shapes are
 *   [androidx.ink.strokes.Stroke]s).
 *
 * @param ShapeSpecT A styling specification type, typically pure declarative data, that indicates
 *   how pointer inputs are turned into geometry and rendered pixels. A standard, pure Ink
 *   implementation ([InkShapeWorkflow]) uses [androidx.ink.brush.Brush] for this.
 * @param InProgressShapeT A specific type of [InProgressShape] that includes the logic for how a
 *   [ShapeSpecT] and incrementally added pointer events are turned into geometry and rendered
 *   pixels. A standard, pure Ink implementation ([InkShapeWorkflow]) uses [InkInProgressShape]
 *   (backed by [androidx.ink.strokes.InProgressStroke]).
 * @param CompletedShapeT A type that represents the end result of an [InProgressShapeT], after all
 *   inputs have been delivered to it and it has been fully processed. This is often different from
 *   an [InProgressShapeT] as it can be immutable, and may therefore represent its underlying data
 *   in a more optimized form. A standard, pure Ink implementation ([InkShapeWorkflow]) uses
 *   [androidx.ink.strokes.Stroke] for this.
 * @sample androidx.ink.authoring.samples.conditionalInkShapeWorkflowSample
 */
@ExperimentalInkCustomShapeWorkflowApi
public interface ShapeWorkflow<
    in ShapeSpecT : Any,
    InProgressShapeT : InProgressShape<ShapeSpecT, CompletedShapeT>,
    CompletedShapeT : Any,
> {

    /**
     * Return the shape type of an item being drawn with the given [shapeSpec] for the purposes of
     * recycling the [InProgressShapeT] instances. The simplest implementation of this can use a
     * single shape type, but multiple shape types are supported. The returned integer value serves
     * as a unique identifier - there are no limits on its value, and the numeric value of one type
     * compared to another is meaningless beyond the fact that they are distinct.
     *
     * When delegating some shapes to another [ShapeWorkflow] such as [InkShapeWorkflow], map the
     * delegated shape type IDs into a non-overlapping range so they cannot collide with your custom
     * shape type IDs.
     *
     * This will typically be called on a separate render thread, but before
     * [android.os.Build.VERSION_CODES.Q], there is no separate render thread and the UI thread is
     * used instead.
     */
    public fun getShapeType(shapeSpec: ShapeSpecT): Int

    /**
     * Called when a new [InProgressShape] is needed for the given [shapeType] to represent a shape.
     *
     * The new [InProgressShape] will be used to represent a particular in-progress drawn object
     * using [InProgressShape.start]. Since this object will be reused more than once, it is a good
     * idea to do more expensive initialization once in this function at creation time to avoid
     * unnecessary work in [InProgressShape.start] and the functions that are called at a high
     * frequency in [InProgressShape] like [InProgressShape.enqueueInputs] and
     * [InProgressShape.update].
     *
     * This will typically be called on a separate render thread, but before
     * [android.os.Build.VERSION_CODES.Q], there is no separate render thread and the UI thread is
     * used instead.
     */
    public fun create(shapeType: Int): InProgressShapeT

    /**
     * An object that is called to render an [InProgressShapeT] instance to an
     * [android.graphics.Canvas]. This will typically be called on a separate render thread, but
     * before [android.os.Build.VERSION_CODES.Q], there is no separate render thread and the UI
     * thread is used instead. Because this runs on a different thread from
     * [completedShapeRenderer], do not share non-thread-safe mutable rendering state (such as a
     * single [android.graphics.Paint] or
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer]) between the two renderers. A
     * standard, pure Ink implementation ([InkShapeWorkflow]) uses
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer] for this.
     */
    public val inProgressShapeRenderer: InProgressShapeRenderer<InProgressShapeT>

    /**
     * An object that is called to render a [CompletedShapeT] instance to an
     * [android.graphics.Canvas] while [InProgressShapesView] continues to display completed shapes
     * prior to [InProgressShapesView.removeCompletedShapes]. This will only ever be used on the UI
     * thread. Because this runs on a different thread from [inProgressShapeRenderer], do not share
     * non-thread-safe mutable rendering state between the two renderers. A standard, pure Ink
     * implementation ([InkShapeWorkflow]) uses
     * [androidx.ink.rendering.android.canvas.CanvasStrokeRenderer] for this.
     */
    public val completedShapeRenderer: CompletedShapeRenderer<CompletedShapeT>
}
