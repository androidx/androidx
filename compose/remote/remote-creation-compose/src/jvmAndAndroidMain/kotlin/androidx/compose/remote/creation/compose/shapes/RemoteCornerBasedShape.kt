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

package androidx.compose.remote.creation.compose.shapes

import androidx.compose.remote.creation.compose.capture.RemoteDensity
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.max
import androidx.compose.remote.creation.compose.state.min
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import kotlin.math.min as kotlinMin

/**
 * Base class for [RemoteShape]s defined by four [RemoteCornerSize]s.
 *
 * See [RemoteRoundedCornerShape] for an example of usage.
 *
 * @property topStart The [RemoteCornerSize] of the top start corner.
 * @property topEnd The [RemoteCornerSize] of the top end corner.
 * @property bottomEnd The [RemoteCornerSize] of the bottom end corner.
 * @property bottomStart The [RemoteCornerSize] of the bottom start corner.
 * @see RemoteRoundedCornerShape
 */
@Immutable
public abstract class RemoteCornerBasedShape(
    public val topStart: RemoteCornerSize,
    public val topEnd: RemoteCornerSize,
    public val bottomEnd: RemoteCornerSize,
    public val bottomStart: RemoteCornerSize,
) : RemoteShape {

    final override fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
    ): RemoteOutline =
        createOutline(
            size = size,
            layoutDirection = layoutDirection,
            density = density,
            strokeWidth = 0f.rf,
        )

    /**
     * Creates a [RemoteOutline] for this shape, optionally configured for drawing a stroked border.
     *
     * @param size The [RemoteSize] of the outer component boundary, in pixels.
     * @param layoutDirection The current [RemoteLayoutDirection].
     * @param density The [RemoteDensity] to apply to the shape.
     * @param strokeWidth The stroke width of the border in pixels (`0f.rf` if drawing a solid
     *   background fill). When positive, each corner radius is inset by `strokeWidth / 2` and the
     *   outline bounds are inset by `strokeWidth / 2` to keep the centered stroke within component
     *   bounds. Defaults to `0f.rf`.
     * @param offset The top-left [RemoteOffset] of the outline in pixels (defaults to `(strokeWidth
     *   / 2, strokeWidth / 2)` for stroked borders).
     * @return The [RemoteOutline] for this shape.
     */
    public fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
        strokeWidth: RemoteFloat = 0f.rf,
        offset: RemoteOffset = RemoteOffset(strokeWidth / 2f.rf, strokeWidth / 2f.rf),
    ): RemoteOutline {
        // When all four corners are equal (e.g. RemoteCircleShape), compute a single shared
        // RemoteFloat radius expression so that:
        // 1. Only one float expression is emitted into the document instead of four duplicate ones.
        // 2. All four corners share the same RemoteFloat instance/cacheKey, allowing
        //    RemoteOutline.Rounded.drawOutline to detect that the corners are uniform and emit a
        //    native drawRoundRect operation instead of falling back to a 4-segment cubic Bezier
        //    path approximation.
        if (topStart == topEnd && topEnd == bottomEnd && bottomEnd == bottomStart) {
            var radius =
                if (topStart is RemotePercentCornerSize) {
                    size.minDimension * (kotlinMin(topStart.percent, 50) / 100f).rf
                } else {
                    min(topStart.toPx(size, density), size.minDimension * 0.5f.rf)
                }
            val halfStroke = strokeWidth / 2f.rf
            radius = max(radius - halfStroke, 0f)
            return createOutline(
                corner = radius,
                layoutDirection = layoutDirection,
                size = RemoteSize(size.width - strokeWidth, size.height - strokeWidth),
                offset = offset,
            )
        }

        var topStart = topStart.toPx(size, density)
        var topEnd = topEnd.toPx(size, density)
        var bottomEnd = bottomEnd.toPx(size, density)
        var bottomStart = bottomStart.toPx(size, density)

        val minDimension = size.minDimension
        val startSum = max(topStart + bottomStart, 0.0001f.rf)
        val endSum = max(topEnd + bottomEnd, 0.0001f.rf)
        val shouldScaleStart = (topStart + bottomStart).isGreaterThan(minDimension)
        val shouldScaleEnd = (topEnd + bottomEnd).isGreaterThan(minDimension)
        val scaleStart = minDimension / startSum
        val scaleEnd = minDimension / endSum

        topStart = shouldScaleStart.select(ifTrue = topStart * scaleStart, ifFalse = topStart)
        bottomStart =
            shouldScaleStart.select(ifTrue = bottomStart * scaleStart, ifFalse = bottomStart)
        topEnd = shouldScaleEnd.select(ifTrue = topEnd * scaleEnd, ifFalse = topEnd)
        bottomEnd = shouldScaleEnd.select(ifTrue = bottomEnd * scaleEnd, ifFalse = bottomEnd)

        val halfStroke = strokeWidth / 2f.rf
        topStart = max(topStart - halfStroke, 0f)
        topEnd = max(topEnd - halfStroke, 0f)
        bottomEnd = max(bottomEnd - halfStroke, 0f)
        bottomStart = max(bottomStart - halfStroke, 0f)

        return createOutline(
            topStart = topStart,
            topEnd = topEnd,
            bottomEnd = bottomEnd,
            bottomStart = bottomStart,
            layoutDirection = layoutDirection,
            size = RemoteSize(size.width - strokeWidth, size.height - strokeWidth),
            offset = offset,
        )
    }

    /**
     * Creates a [RemoteOutline] of this shape when all four corners share a single uniform [corner]
     * radius expression.
     */
    internal fun createOutline(
        corner: RemoteFloat,
        layoutDirection: RemoteLayoutDirection,
        size: RemoteSize,
        offset: RemoteOffset = RemoteOffset.Zero,
    ): RemoteOutline =
        createOutline(
            topStart = corner,
            topEnd = corner,
            bottomEnd = corner,
            bottomStart = corner,
            layoutDirection = layoutDirection,
            size = size,
            offset = offset,
        )

    /**
     * Creates [RemoteOutline] of this shape.
     *
     * @param topStart The resolved size of the top start corner, in pixels.
     * @param topEnd The resolved size of the top end corner, in pixels.
     * @param bottomEnd The resolved size of the bottom end corner, in pixels.
     * @param bottomStart The resolved size of the bottom start corner, in pixels.
     * @param layoutDirection The current [RemoteLayoutDirection].
     * @param size The resolved [RemoteSize] of the shape outline, in pixels.
     * @param offset The top-left [RemoteOffset] of the shape outline, in pixels. Defaults to
     *   [RemoteOffset.Zero].
     * @return The [RemoteOutline] for this shape with the resolved corner sizes.
     */
    public abstract fun createOutline(
        topStart: RemoteFloat,
        topEnd: RemoteFloat,
        bottomEnd: RemoteFloat,
        bottomStart: RemoteFloat,
        layoutDirection: RemoteLayoutDirection,
        size: RemoteSize,
        offset: RemoteOffset = RemoteOffset.Zero,
    ): RemoteOutline

    /**
     * Creates a copy of this Shape with new corner sizes.
     *
     * @param topStart The [RemoteCornerSize] of the top start corner. Defaults to `this.topStart`.
     * @param topEnd The [RemoteCornerSize] of the top end corner. Defaults to `this.topEnd`.
     * @param bottomEnd The [RemoteCornerSize] of the bottom end corner. Defaults to
     *   `this.bottomEnd`.
     * @param bottomStart The [RemoteCornerSize] of the bottom start corner. Defaults to
     *   `this.bottomStart`.
     * @return a copy of this [RemoteCornerBasedShape] with the updated corner sizes
     */
    public abstract fun copy(
        topStart: RemoteCornerSize = this.topStart,
        topEnd: RemoteCornerSize = this.topEnd,
        bottomEnd: RemoteCornerSize = this.bottomEnd,
        bottomStart: RemoteCornerSize = this.bottomStart,
    ): RemoteCornerBasedShape
}
