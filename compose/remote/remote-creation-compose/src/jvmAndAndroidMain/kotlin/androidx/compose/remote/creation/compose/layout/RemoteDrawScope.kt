/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.layout

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.DrawTextOnCircle
import androidx.compose.remote.creation.RemotePath
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePathFillType
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline

/**
 * Marks a drawing scope for RemoteCompose, preventing implicit access to outer drawing scopes (such
 * as calling [RemoteDrawScope] methods inside [RemoteDrawScope.withTransform]'s `transformBlock`).
 */
@DslMarker public annotation class RemoteDrawScopeMarker

/**
 * Defines geometric transformations and clipping operations applied within
 * [RemoteDrawScope.withTransform].
 */
@RemoteDrawScopeMarker
public sealed interface RemoteDrawTransform {
    /** Dimensions of the current drawing area in pixels. */
    public val size: RemoteSize

    /** Center coordinate of the current drawing area in pixels. */
    public val center: RemoteOffset
        get() = RemoteOffset(size.width / 2f, size.height / 2f)

    /**
     * Translates the coordinate space by [left] and [top] pixels.
     *
     * @param left horizontal translation offset in pixels. Defaults to `0f.rf`.
     * @param top vertical translation offset in pixels. Defaults to `0f.rf`.
     */
    public fun translate(left: RemoteFloat = 0f.rf, top: RemoteFloat = 0f.rf)

    /**
     * Rotates the coordinate space clockwise by [degrees] around [pivot].
     *
     * @param degrees clockwise rotation angle in degrees
     * @param pivot coordinate around which the rotation occurs, defaults to [center]
     */
    public fun rotate(degrees: RemoteFloat, pivot: RemoteOffset = center)

    /**
     * Scales the coordinate space uniformly by [scale] along both axes around [pivot].
     *
     * @param scale uniform scale factor along both axes
     * @param pivot coordinate that remains unchanged after scaling, defaults to [center]
     */
    public fun scale(scale: RemoteFloat, pivot: RemoteOffset = center) {
        scale(scale, scale, pivot)
    }

    /**
     * Scales the coordinate space by [scaleX] horizontally and [scaleY] vertically around [pivot].
     *
     * @param scaleX horizontal scale factor
     * @param scaleY vertical scale factor
     * @param pivot coordinate that remains unchanged after scaling, defaults to [center]
     */
    public fun scale(
        scaleX: RemoteFloat,
        scaleY: RemoteFloat,
        pivot: RemoteOffset = center,
    )

    /**
     * Intersects the current clip region with the rectangle `[left, top, right, bottom]`.
     *
     * @param left left bound of the clip rectangle in pixels. Defaults to `0f.rf`.
     * @param top top bound of the clip rectangle in pixels. Defaults to `0f.rf`.
     * @param right right bound of the clip rectangle in pixels. Defaults to `size.width`.
     * @param bottom bottom bound of the clip rectangle in pixels. Defaults to `size.height`.
     */
    public fun clipRect(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        right: RemoteFloat = size.width,
        bottom: RemoteFloat = size.height,
    )
}

internal class RemoteCanvasDrawTransform(internal val scope: RemoteDrawScope) :
    RemoteDrawTransform {
    override val size: RemoteSize
        get() = scope.size

    override fun translate(left: RemoteFloat, top: RemoteFloat) {
        scope.remoteCanvas.translate(left, top)
    }

    override fun rotate(degrees: RemoteFloat, pivot: RemoteOffset) {
        if (pivot.x.constantValueOrNull == 0f && pivot.y.constantValueOrNull == 0f) {
            scope.remoteCanvas.rotate(degrees)
        } else {
            scope.remoteCanvas.rotate(degrees, pivot)
        }
    }

    override fun scale(scaleX: RemoteFloat, scaleY: RemoteFloat, pivot: RemoteOffset) {
        if (pivot.x.constantValueOrNull == 0f && pivot.y.constantValueOrNull == 0f) {
            scope.remoteCanvas.scale(scaleX, scaleY)
        } else {
            scope.remoteCanvas.scale(scaleX, scaleY, pivot)
        }
    }

    override fun clipRect(
        left: RemoteFloat,
        top: RemoteFloat,
        right: RemoteFloat,
        bottom: RemoteFloat,
    ) {
        scope.remoteCanvas.clipRect(left, top, right, bottom)
    }
}

/**
 * A remote-compatible drawing scope for RemoteCompose. Unlike
 * [androidx.compose.ui.graphics.drawscope.DrawScope], this interface uses remote types consistently
 * and does not attempt to implement the standard [androidx.compose.ui.graphics.drawscope.DrawScope]
 * interface to avoid API incompatibilities.
 */
@RemoteDrawScopeMarker
public sealed interface RemoteDrawScope : RemoteStateScope {
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val remoteCanvas: RemoteCanvas

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val remoteComposeCreationState: RemoteComposeCreationState
        get() = remoteCanvas.creationState

    /** The width of the drawing area in pixels as a [RemoteFloat]. */
    public val width: RemoteFloat

    /** The height of the drawing area in pixels as a [RemoteFloat]. */
    public val height: RemoteFloat

    /** The center of the drawing area in pixels as a [RemoteOffset]. */
    public val center: RemoteOffset
        get() = RemoteOffset(width / 2f, height / 2f)

    /** The size of the drawing area in pixels as a [RemoteSize]. */
    public val size: RemoteSize
        get() = RemoteSize(width, height)

    /**
     * Applies [paint] for drawing commands executed within [block].
     *
     * Note that this does not automatically restore the previous paint state after [block]
     * completes; subsequent drawing commands should pass or apply their own [RemotePaint].
     *
     * @param paint The [RemotePaint] to apply before executing [block].
     * @param block Drawing commands to execute with [paint] active.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun usePaint(paint: RemotePaint, block: () -> Unit)

    /**
     * Draws a rectangle with the given [paint], [topLeft] offset, and [size].
     *
     * @param paint The [RemotePaint] to use for drawing the rectangle.
     * @param topLeft The top left offset of the rectangle. Defaults to [RemoteOffset.Zero].
     * @param size The [RemoteSize] of the rectangle. Defaults to the remaining area from [topLeft]
     *   to the bottom-right of this scope (`RemoteSize(width - topLeft.x, height - topLeft.y)`).
     */
    public fun drawRect(
        paint: RemotePaint,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = RemoteSize(width - topLeft.x, height - topLeft.y),
    )

    /**
     * Draws a rounded rectangle with the given [paint], [topLeft] offset, [size], and
     * [cornerRadius].
     *
     * @param paint The [RemotePaint] to use for drawing the rounded rectangle.
     * @param topLeft The top-left offset of the rounded rectangle. Defaults to [RemoteOffset.Zero].
     * @param size The [RemoteSize] of the rounded rectangle. Defaults to the remaining area from
     *   [topLeft] to the bottom-right of this scope (`RemoteSize(width - topLeft.x, height -
     *   topLeft.y)`).
     * @param cornerRadius The x and y radii of the rounded corners in pixels. Defaults to
     *   [RemoteCornerRadius.Zero].
     */
    public fun drawRoundRect(
        paint: RemotePaint,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = RemoteSize(width - topLeft.x, height - topLeft.y),
        cornerRadius: RemoteCornerRadius = RemoteCornerRadius.Zero,
    )

    /**
     * Draws a circle at [center] with the given [radius] and [paint].
     *
     * @param paint The [RemotePaint] to use for drawing the circle.
     * @param radius The radius of the circle in pixels.
     * @param center The center coordinate of the circle. Defaults to `this.center`.
     */
    public fun drawCircle(
        paint: RemotePaint,
        radius: RemoteFloat,
        center: RemoteOffset = this@RemoteDrawScope.center,
    )

    /**
     * Draws an oval bounded by the rectangle defined by [topLeft] and [size].
     *
     * @param paint The [RemotePaint] to use for drawing the oval.
     * @param topLeft The top-left offset of the bounding rectangle. Defaults to
     *   [RemoteOffset.Zero].
     * @param size The [RemoteSize] of the bounding rectangle. Defaults to the remaining area from
     *   [topLeft] to the bottom-right of this scope (`RemoteSize(width - topLeft.x, height -
     *   topLeft.y)`).
     */
    public fun drawOval(
        paint: RemotePaint,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = RemoteSize(width - topLeft.x, height - topLeft.y),
    )

    /**
     * Draws an arc scaled to fit inside the rectangle defined by [topLeft] and [size].
     *
     * @param paint The [RemotePaint] to use for drawing the arc.
     * @param startAngle Starting angle in degrees where 0 degrees is at 3 o'clock.
     * @param sweepAngle Clockwise sweep angle in degrees relative to [startAngle].
     * @param useCenter Whether the arc is connected to the center of the oval (forming a wedge).
     * @param topLeft The top-left offset of the bounding rectangle. Defaults to
     *   [RemoteOffset.Zero].
     * @param size The [RemoteSize] of the bounding rectangle. Defaults to the remaining area from
     *   [topLeft] to the bottom-right of this scope (`RemoteSize(width - topLeft.x, height -
     *   topLeft.y)`).
     */
    public fun drawArc(
        paint: RemotePaint,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
        useCenter: Boolean,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        size: RemoteSize = RemoteSize(width - topLeft.x, height - topLeft.y),
    )

    /**
     * Draws a line segment between [start] and [end] using the given [paint].
     *
     * @param paint The [RemotePaint] to use for drawing the line.
     * @param start The starting point of the line.
     * @param end The ending point of the line.
     */
    public fun drawLine(paint: RemotePaint, start: RemoteOffset, end: RemoteOffset)

    /**
     * Draws [image] with its top-left corner at [topLeft] using [paint].
     *
     * @param image [RemoteImageBitmap] to draw
     * @param topLeft top-left coordinate where [image] is drawn in pixels. Defaults to
     *   [RemoteOffset.Zero].
     * @param paint [RemotePaint] applied when drawing [image]. Defaults to a default [RemotePaint].
     */
    public fun drawImage(
        image: RemoteImageBitmap,
        topLeft: RemoteOffset = RemoteOffset.Zero,
        paint: RemotePaint = RemotePaint(),
    )

    /** Draws a bitmap scaled to the destination rectangle. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawScaledBitmap(
        image: RemoteImageBitmap,
        srcOffset: RemoteOffset = RemoteOffset.Zero,
        srcSize: RemoteSize = RemoteSize(image.width, image.height),
        dstOffset: RemoteOffset = RemoteOffset.Zero,
        dstSize: RemoteSize = size,
        scaleType: RemoteContentScale = RemoteContentScale.Fit,
        scaleFactor: RemoteFloat = 1f.rf,
        contentDescription: String? = null,
    )

    /** Draws a path. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawPath(
        path: RemotePath,
        pathFillType: RemotePathFillType = RemotePathFillType.NonZero,
        paint: RemotePaint?,
    )

    /** Draws a path. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawPath(path: RemotePath, paint: RemotePaint?)

    /** Draws a tween path. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawTweenPath(
        path1: RemotePath,
        path2: RemotePath,
        tween: RemoteFloat,
        start: RemoteFloat = 0f.rf,
        stop: RemoteFloat = 1f.rf,
        paint: RemotePaint?,
    )

    /**
     * Draws [text] with its origin at `([x], [y])` on the baseline using [paint].
     *
     * @param text [RemoteString] to draw
     * @param x horizontal origin in pixels
     * @param y baseline y-coordinate in pixels
     * @param paint [RemotePaint] controlling text size, color, and typeface
     */
    public fun drawText(
        text: RemoteString,
        x: RemoteFloat,
        y: RemoteFloat,
        paint: RemotePaint,
    )

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawAnchoredText(
        text: RemoteString,
        anchorX: RemoteFloat,
        anchorY: RemoteFloat,
        paint: RemotePaint? = null,
        panX: RemoteFloat = 0f.rf,
        panY: RemoteFloat = 0f.rf,
        flags: Int = 0,
    )

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawTextOnPath(
        text: RemoteString,
        path: RemotePath,
        hOffset: RemoteFloat = 0f.rf,
        vOffset: RemoteFloat = 0f.rf,
        paint: RemotePaint?,
    )

    /**
     * Rotates the coordinate space clockwise by [degrees] around [pivot] while running [block].
     *
     * @param degrees clockwise rotation angle in degrees
     * @param pivot coordinate around which the rotation occurs, defaults to [center]
     * @param block drawing commands to run in the rotated coordinate space
     */
    public fun rotate(
        degrees: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ rotate(degrees, pivot) }, block)
    }

    /**
     * Translates the coordinate space by [left] and [top] pixels while running [block].
     *
     * @param left horizontal translation offset in pixels. Defaults to `0f.rf`.
     * @param top vertical translation offset in pixels. Defaults to `0f.rf`.
     * @param block drawing commands to run in the translated coordinate space
     */
    public fun translate(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ translate(left, top) }, block)
    }

    /**
     * Scales the coordinate space uniformly by [scale] around [pivot] while running [block].
     *
     * @param scale uniform scale factor along both axes
     * @param pivot coordinate that remains unchanged after scaling, defaults to [center]
     * @param block drawing commands to run in the scaled coordinate space
     */
    public fun scale(
        scale: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ scale(scale, scale, pivot) }, block)
    }

    /**
     * Scales the coordinate space by [scaleX] and [scaleY] around [pivot] while running [block].
     *
     * @param scaleX horizontal scale factor
     * @param scaleY vertical scale factor
     * @param pivot coordinate that remains unchanged after scaling, defaults to [center]
     * @param block drawing commands to run in the scaled coordinate space
     */
    public fun scale(
        scaleX: RemoteFloat,
        scaleY: RemoteFloat,
        pivot: RemoteOffset = center,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ scale(scaleX, scaleY, pivot) }, block)
    }

    /**
     * Saves the canvas state, applies [transformBlock], runs [drawBlock], and restores the state.
     *
     * @param transformBlock transformations and clips applied on a [RemoteDrawTransform] receiver
     * @param drawBlock drawing commands run while the transformations and clips are active
     */
    public fun withTransform(
        transformBlock: RemoteDrawTransform.() -> Unit,
        drawBlock: RemoteDrawScope.() -> Unit,
    )

    /**
     * Draws text along a circle centered at [center] with the given [radius].
     *
     * @param text The text to draw.
     * @param center The center coordinates of the circle in pixels.
     * @param radius The radius of the circle in pixels.
     * @param startAngle The starting angle for the text in degrees.
     * @param warpRadiusOffset The radial offset of the text from the circle in pixels.
     * @param paint The [RemotePaint] of the text.
     * @param alignment The [CircularAlignment] of the text relative to start. Defaults to
     *   [CircularAlignment.Center].
     * @param placement The [CircularPlacement] inside or outside the circle. Defaults to
     *   [CircularPlacement.Outside].
     */
    public fun drawTextOnCircle(
        text: RemoteString,
        center: RemoteOffset,
        radius: RemoteFloat,
        startAngle: RemoteFloat,
        warpRadiusOffset: RemoteFloat,
        paint: RemotePaint,
        alignment: CircularAlignment = CircularAlignment.Center,
        placement: CircularPlacement = CircularPlacement.Outside,
    )

    /** Alignment of text along a circular path. */
    @Immutable
    @JvmInline
    public value class CircularAlignment internal constructor(internal val value: Int) {
        internal fun toCore(): DrawTextOnCircle.Alignment =
            when (this) {
                Start -> DrawTextOnCircle.Alignment.START
                Center -> DrawTextOnCircle.Alignment.CENTER
                End -> DrawTextOnCircle.Alignment.END
                else -> DrawTextOnCircle.Alignment.CENTER
            }

        override fun toString(): String =
            when (this) {
                Start -> "RemoteDrawScope.CircularAlignment.Start"
                Center -> "RemoteDrawScope.CircularAlignment.Center"
                End -> "RemoteDrawScope.CircularAlignment.End"
                else -> "RemoteDrawScope.CircularAlignment($value)"
            }

        public companion object {
            /** Aligns text at the start angle. */
            @Stable public val Start: CircularAlignment = CircularAlignment(0)

            /** Centers text around the start angle. */
            @Stable public val Center: CircularAlignment = CircularAlignment(1)

            /** Aligns text so its end is at the start angle. */
            @Stable public val End: CircularAlignment = CircularAlignment(2)
        }
    }

    /** Placement of text relative to the circular path. */
    @Immutable
    @JvmInline
    public value class CircularPlacement internal constructor(internal val value: Int) {
        internal fun toCore(): DrawTextOnCircle.Placement =
            when (this) {
                Outside -> DrawTextOnCircle.Placement.OUTSIDE
                Inside -> DrawTextOnCircle.Placement.INSIDE
                else -> DrawTextOnCircle.Placement.OUTSIDE
            }

        override fun toString(): String =
            when (this) {
                Outside -> "RemoteDrawScope.CircularPlacement.Outside"
                Inside -> "RemoteDrawScope.CircularPlacement.Inside"
                else -> "RemoteDrawScope.CircularPlacement($value)"
            }

        public companion object {
            /** Places text on the outside of the circular path. */
            @Stable public val Outside: CircularPlacement = CircularPlacement(0)

            /** Places text on the inside of the circular path. */
            @Stable public val Inside: CircularPlacement = CircularPlacement(1)
        }
    }

    /**
     * Clips the drawing area to `[left, top, right, bottom]` while running [block].
     *
     * @param left left bound of the clip rectangle in pixels. Defaults to `0f.rf`.
     * @param top top bound of the clip rectangle in pixels. Defaults to `0f.rf`.
     * @param right right bound of the clip rectangle in pixels. Defaults to `width`.
     * @param bottom bottom bound of the clip rectangle in pixels. Defaults to `height`.
     * @param block drawing commands to run within the clipped rectangle
     */
    public fun clipRect(
        left: RemoteFloat = 0f.rf,
        top: RemoteFloat = 0f.rf,
        right: RemoteFloat = width,
        bottom: RemoteFloat = height,
        block: RemoteDrawScope.() -> Unit,
    ) {
        withTransform({ clipRect(left, top, right, bottom) }, block)
    }

    /** Clips the drawing area to the specified [path] and executes [block] within it. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun clipPath(path: RemotePath, block: RemoteDrawScope.() -> Unit)

    /** Executes [body] if [condition] evaluates to true. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawConditionally(condition: RemoteBoolean, body: RemoteDrawScope.() -> Unit)

    /** Draws into an offscreen bitmap and executes [body]. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun drawToOffscreenBitmap(bitmap: RemoteImageBitmap, body: RemoteDrawScope.() -> Unit)

    /** Executes [body] commands in a loop. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun loop(
        from: RemoteFloat,
        until: RemoteFloat,
        step: RemoteFloat,
        body: RemoteDrawScope.(index: RemoteFloat) -> Unit,
    )

    /** Access to remote-specific utilities like time and animations. */
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val remote: RemoteAccess
}

internal fun RemoteDrawScope(remoteCanvas: RemoteCanvas): RemoteDrawScope =
    RemoteCanvasDrawScope(remoteCanvas)

internal open class RemoteCanvasDrawScope(override val remoteCanvas: RemoteCanvas) :
    RemoteDrawScope, InternalRemoteStateScope by remoteCanvas.creationState {

    override val width: RemoteFloat
        get() = remoteCanvas.remote.component.width

    override val height: RemoteFloat
        get() = remoteCanvas.remote.component.height

    override fun usePaint(paint: RemotePaint, block: () -> Unit) {
        val previousPaint = remoteCanvas.currentPaint
        remoteCanvas.usePaint(paint)
        try {
            block()
        } finally {
            remoteCanvas.usePaint(previousPaint ?: RemotePaint())
        }
    }

    override fun drawRect(paint: RemotePaint, topLeft: RemoteOffset, size: RemoteSize) {
        remoteCanvas.drawRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            paint,
        )
    }

    override fun drawRoundRect(
        paint: RemotePaint,
        topLeft: RemoteOffset,
        size: RemoteSize,
        cornerRadius: RemoteCornerRadius,
    ) {
        remoteCanvas.drawRoundRect(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            cornerRadius.x,
            cornerRadius.y,
            paint,
        )
    }

    override fun drawCircle(paint: RemotePaint, radius: RemoteFloat, center: RemoteOffset) {
        RemoteSize(radius * 2f, radius * 2f)
        remoteCanvas.drawCircle(center.x, center.y, radius, paint)
    }

    override fun drawOval(paint: RemotePaint, topLeft: RemoteOffset, size: RemoteSize) {
        remoteCanvas.drawOval(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            paint,
        )
    }

    override fun drawArc(
        paint: RemotePaint,
        startAngle: RemoteFloat,
        sweepAngle: RemoteFloat,
        useCenter: Boolean,
        topLeft: RemoteOffset,
        size: RemoteSize,
    ) {
        remoteCanvas.drawArc(
            topLeft.x,
            topLeft.y,
            topLeft.x + size.width,
            topLeft.y + size.height,
            startAngle,
            sweepAngle,
            useCenter,
            paint,
        )
    }

    override fun drawLine(paint: RemotePaint, start: RemoteOffset, end: RemoteOffset) {
        remoteCanvas.drawLine(start.x, start.y, end.x, end.y, paint)
    }

    override fun drawImage(image: RemoteImageBitmap, topLeft: RemoteOffset, paint: RemotePaint) {
        RemoteSize(image.width, image.height)
        remoteCanvas.drawBitmap(image, topLeft.x, topLeft.y, paint)
    }

    override fun drawScaledBitmap(
        image: RemoteImageBitmap,
        srcOffset: RemoteOffset,
        srcSize: RemoteSize,
        dstOffset: RemoteOffset,
        dstSize: RemoteSize,
        scaleType: RemoteContentScale,
        scaleFactor: RemoteFloat,
        contentDescription: String?,
    ) {
        remoteCanvas.drawScaledBitmap(
            image,
            srcOffset.x,
            srcOffset.y,
            srcOffset.x + srcSize.width,
            srcOffset.y + srcSize.height,
            dstOffset.x,
            dstOffset.y,
            dstOffset.x + dstSize.width,
            dstOffset.y + dstSize.height,
            scaleType.value,
            scaleFactor,
            contentDescription,
        )
    }

    override fun drawPath(
        path: RemotePath,
        pathFillType: RemotePathFillType,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawPath(path, pathFillType, paint)
    }

    override fun drawPath(path: RemotePath, paint: RemotePaint?) {
        remoteCanvas.drawPath(path, paint = paint)
    }

    override fun drawTweenPath(
        path1: RemotePath,
        path2: RemotePath,
        tween: RemoteFloat,
        start: RemoteFloat,
        stop: RemoteFloat,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawTweenPath(path1, path2, tween, start, stop, paint)
    }

    override fun drawText(
        text: RemoteString,
        x: RemoteFloat,
        y: RemoteFloat,
        paint: RemotePaint,
    ) {
        remoteCanvas.drawText(text, x, y, paint)
    }

    override fun drawAnchoredText(
        text: RemoteString,
        anchorX: RemoteFloat,
        anchorY: RemoteFloat,
        paint: RemotePaint?,
        panX: RemoteFloat,
        panY: RemoteFloat,
        flags: Int,
    ) {
        remoteCanvas.drawAnchoredText(
            text = text,
            anchorX = anchorX,
            anchorY = anchorY,
            panx = panX,
            pany = panY,
            flags = flags,
            paint = paint,
        )
    }

    override fun drawTextOnPath(
        text: RemoteString,
        path: RemotePath,
        hOffset: RemoteFloat,
        vOffset: RemoteFloat,
        paint: RemotePaint?,
    ) {
        remoteCanvas.drawTextOnPath(text, path, hOffset, vOffset, paint)
    }

    override fun withTransform(
        transformBlock: RemoteDrawTransform.() -> Unit,
        drawBlock: RemoteDrawScope.() -> Unit,
    ) {
        remoteCanvas.save()
        RemoteCanvasDrawTransform(this).transformBlock()
        this.drawBlock()
        remoteCanvas.restore()
    }

    override fun drawTextOnCircle(
        text: RemoteString,
        center: RemoteOffset,
        radius: RemoteFloat,
        startAngle: RemoteFloat,
        warpRadiusOffset: RemoteFloat,
        paint: RemotePaint,
        alignment: RemoteDrawScope.CircularAlignment,
        placement: RemoteDrawScope.CircularPlacement,
    ) {
        remoteCanvas.drawTextOnCircle(
            text,
            center.x,
            center.y,
            radius,
            startAngle,
            warpRadiusOffset,
            alignment.toCore(),
            placement.toCore(),
            paint,
        )
    }

    override fun clipPath(path: RemotePath, block: RemoteDrawScope.() -> Unit) {
        remoteCanvas.save()
        remoteCanvas.clipPath(path)
        this.block()
        remoteCanvas.restore()
    }

    override fun drawConditionally(condition: RemoteBoolean, body: RemoteDrawScope.() -> Unit) {
        remoteCanvas.drawConditionally(condition) { this.body() }
    }

    override fun drawToOffscreenBitmap(
        bitmap: RemoteImageBitmap,
        body: RemoteDrawScope.() -> Unit,
    ) {
        remoteCanvas.drawToOffscreenBitmap(bitmap) { this.body() }
    }

    override fun loop(
        from: RemoteFloat,
        until: RemoteFloat,
        step: RemoteFloat,
        body: RemoteDrawScope.(index: RemoteFloat) -> Unit,
    ) {
        remoteCanvas.loop(from, until, step) { index -> this.body(index) }
    }

    override val remote: RemoteAccess = RemoteAccess(this)
}
