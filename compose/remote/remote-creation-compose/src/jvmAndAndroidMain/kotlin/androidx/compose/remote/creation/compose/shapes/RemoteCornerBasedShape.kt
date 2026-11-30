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

import androidx.annotation.RestrictTo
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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public abstract class RemoteCornerBasedShape(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val topStart: RemoteCornerSize,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val topEnd: RemoteCornerSize,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val bottomEnd: RemoteCornerSize,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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

    public fun createOutline(
        size: RemoteSize,
        layoutDirection: RemoteLayoutDirection,
        density: RemoteDensity,
        strokeWidth: RemoteFloat = 0f.rf,
        offset: RemoteOffset = RemoteOffset(strokeWidth / 2f, strokeWidth / 2f),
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
                    size.minDimension * (kotlinMin(topStart.percent, 50) / 100f)
                } else {
                    min(topStart.toPx(size, density), size.minDimension * 0.5f)
                }
            val halfStroke = strokeWidth / 2f
            radius = max(radius - halfStroke, 0f)
            return createOutline(
                corner = radius,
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

        val halfStroke = strokeWidth / 2f
        topStart = max(topStart - halfStroke, 0f)
        topEnd = max(topEnd - halfStroke, 0f)
        bottomEnd = max(bottomEnd - halfStroke, 0f)
        bottomStart = max(bottomStart - halfStroke, 0f)

        return createOutline(
            topStart = topStart,
            topEnd = topEnd,
            bottomEnd = bottomEnd,
            bottomStart = bottomStart,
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
        size: RemoteSize? = null,
        offset: RemoteOffset = RemoteOffset.Zero,
    ): RemoteOutline =
        createOutline(
            topStart = corner,
            topEnd = corner,
            bottomEnd = corner,
            bottomStart = corner,
            size = size,
            offset = offset,
        )

    public abstract fun createOutline(
        topStart: RemoteFloat,
        topEnd: RemoteFloat,
        bottomEnd: RemoteFloat,
        bottomStart: RemoteFloat,
        size: RemoteSize? = null,
        offset: RemoteOffset = RemoteOffset.Zero,
    ): RemoteOutline

    public abstract fun copy(
        topStart: RemoteCornerSize = this.topStart,
        topEnd: RemoteCornerSize = this.topEnd,
        bottomEnd: RemoteCornerSize = this.bottomEnd,
        bottomStart: RemoteCornerSize = this.bottomStart,
    ): RemoteCornerBasedShape
}
