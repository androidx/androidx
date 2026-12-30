/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.material3.internal

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.InnerShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.shadow.ShadowContext

// TODO(b/594290829): Candidate for upstreaming once shadow painter caching stabilizes.
/**
 * Provides rendering and painter-caching logic for drawing drop shadows and inner shadows inside a
 * [DrawScope].
 *
 * [ShadowRenderer] caches [DropShadowPainter]s and [InnerShadowPainter]s per instance across frames
 * for both single ([Shadow]) and multi-layer (`List<Shadow>`) shadows, recreating cached painters
 * only when the [Shape] or individual [Shadow] parameters change.
 *
 * Shapes are compared with `equals`, so a mutable or state-reading [Shape] that still equals the
 * previous one does not refresh the cached painters by itself.
 */
internal class ShadowRenderer
@VisibleForTesting
@RememberInComposition
constructor(
    createDropShadowPainter: (Shape, Shadow) -> Painter,
    createInnerShadowPainter: (Shape, Shadow) -> Painter,
) {
    /**
     * Creates a [ShadowRenderer] that creates its painters with the [ShadowContext] returned by
     * [onProvideShadowContext].
     *
     * @param onProvideShadowContext Provides the [ShadowContext] used to create shadow painters
     *   when needed (for example, `{ requireGraphicsContext().shadowContext }` inside a
     *   [androidx.compose.ui.node.DrawModifierNode]).
     */
    @RememberInComposition
    constructor(
        onProvideShadowContext: () -> ShadowContext
    ) : this(
        createDropShadowPainter = { shape, shadow ->
            onProvideShadowContext().createDropShadowPainter(shape, shadow)
        },
        createInnerShadowPainter = { shape, shadow ->
            onProvideShadowContext().createInnerShadowPainter(shape, shadow)
        },
    )

    private val dropShadowCache = ShadowLayerCache(createDropShadowPainter)
    private val innerShadowCache = ShadowLayerCache(createInnerShadowPainter)

    /**
     * Draws one or more drop shadows defined by [shadows] and [shape] into [drawScope].
     *
     * @param drawScope The [DrawScope] to draw the drop shadows into.
     * @param shape The [Shape] of the shadow outline.
     * @param shadows The [Shadow] layers to draw in order; an empty list is a no-op.
     */
    fun drawDropShadow(drawScope: DrawScope, shape: Shape, shadows: List<Shadow>) {
        dropShadowCache.draw(drawScope, shape, shadows)
    }

    /**
     * Draws a single drop [shadow] with [shape] into [drawScope].
     *
     * @param drawScope The [DrawScope] to draw the drop shadow into.
     * @param shape The [Shape] of the shadow outline.
     * @param shadow The [Shadow] configuration to draw.
     */
    fun drawDropShadow(drawScope: DrawScope, shape: Shape, shadow: Shadow) {
        dropShadowCache.draw(drawScope, shape, shadow)
    }

    /**
     * Draws one or more inner shadows defined by [shadows] and [shape] into [drawScope].
     *
     * @param drawScope The [DrawScope] to draw the inner shadows into.
     * @param shape The [Shape] of the shadow outline.
     * @param shadows The [Shadow] layers to draw in order; an empty list is a no-op.
     */
    fun drawInnerShadow(drawScope: DrawScope, shape: Shape, shadows: List<Shadow>) {
        innerShadowCache.draw(drawScope, shape, shadows)
    }

    /**
     * Draws a single inner [shadow] with [shape] into [drawScope].
     *
     * @param drawScope The [DrawScope] to draw the inner shadow into.
     * @param shape The [Shape] of the shadow outline.
     * @param shadow The [Shadow] configuration to draw.
     */
    fun drawInnerShadow(drawScope: DrawScope, shape: Shape, shadow: Shadow) {
        innerShadowCache.draw(drawScope, shape, shadow)
    }
}

private val EmptyShadows: Array<Shadow?> = emptyArray()
private val EmptyPainters: Array<Painter?> = emptyArray()

/**
 * Draws shadow layers with painters from [create], keeping one painter per layer.
 *
 * Every cached painter was created for [lastShape] and for the [Shadow] at the same index in
 * [lastShadows].
 */
private class ShadowLayerCache(private val create: (Shape, Shadow) -> Painter) {
    private var lastShape: Shape? = null
    private var lastShadows: Array<Shadow?> = EmptyShadows
    private var cachedPainters: Array<Painter?> = EmptyPainters

    fun draw(drawScope: DrawScope, shape: Shape, shadows: List<Shadow>) {
        if (shadows.isEmpty()) return
        reconcile(shadows.size, shape)
        for (i in shadows.indices) {
            drawLayer(drawScope, i, shape, shadows[i])
        }
    }

    fun draw(drawScope: DrawScope, shape: Shape, shadow: Shadow) {
        reconcile(1, shape)
        drawLayer(drawScope, 0, shape, shadow)
    }

    /** Resizes the cache to [count] layers, and clears all of them if [shape] changed. */
    private fun reconcile(count: Int, shape: Shape) {
        if (lastShape != shape) {
            lastShadows.fill(null)
            cachedPainters.fill(null)
            lastShape = shape
        }
        if (cachedPainters.size != count) {
            lastShadows = lastShadows.copyOf(count)
            cachedPainters = cachedPainters.copyOf(count)
        }
    }

    private fun drawLayer(drawScope: DrawScope, index: Int, shape: Shape, shadow: Shadow) {
        val shadows = lastShadows
        val painters = cachedPainters
        var painter = painters[index]
        if (painter == null || shadows[index] != shadow) {
            // Update the slot only after create returns, so that it stays consistent if it throws.
            painter = create(shape, shadow)
            shadows[index] = shadow
            painters[index] = painter
        }
        with(drawScope) { with(painter) { draw(size) } }
    }
}
