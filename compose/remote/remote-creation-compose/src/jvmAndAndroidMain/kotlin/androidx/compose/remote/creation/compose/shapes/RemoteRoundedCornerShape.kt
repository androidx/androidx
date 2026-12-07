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

import androidx.annotation.IntRange
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/**
 * A shape describing the rectangle with rounded corners.
 *
 * This shape will automatically mirror the corner sizes in [RemoteLayoutDirection.Rtl].
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteRoundedCornerShapeSample
 * @param topStart The [RemoteCornerSize] of the top start corner (top-left in LTR, top-right in
 *   RTL).
 * @param topEnd The [RemoteCornerSize] of the top end corner (top-right in LTR, top-left in RTL).
 * @param bottomEnd The [RemoteCornerSize] of the bottom end corner (bottom-right in LTR,
 *   bottom-left in RTL).
 * @param bottomStart The [RemoteCornerSize] of the bottom start corner (bottom-left in LTR,
 *   bottom-right in RTL).
 * @constructor Creates a [RemoteRoundedCornerShape] with the specified corner sizes. In
 *   [RemoteLayoutDirection.Rtl], start corners ([topStart], [bottomStart]) are mapped to the right
 *   side and end corners ([topEnd], [bottomEnd]) are mapped to the left side.
 */
@Immutable
public class RemoteRoundedCornerShape
public constructor(
    topStart: RemoteCornerSize,
    topEnd: RemoteCornerSize,
    bottomEnd: RemoteCornerSize,
    bottomStart: RemoteCornerSize,
) :
    RemoteCornerBasedShape(
        topStart = topStart,
        topEnd = topEnd,
        bottomEnd = bottomEnd,
        bottomStart = bottomStart,
    ) {
    override fun createOutline(
        topStart: RemoteFloat,
        topEnd: RemoteFloat,
        bottomEnd: RemoteFloat,
        bottomStart: RemoteFloat,
        layoutDirection: RemoteLayoutDirection,
        size: RemoteSize,
        offset: RemoteOffset,
    ): RemoteOutline {
        if (
            topStart.constantValueOrNull == 0f &&
                topEnd.constantValueOrNull == 0f &&
                bottomEnd.constantValueOrNull == 0f &&
                bottomStart.constantValueOrNull == 0f
        ) {
            return RemoteOutline.Rectangle(topLeft = offset, size = size)
        }
        return if (layoutDirection == RemoteLayoutDirection.Ltr) {
            RemoteOutline.Rounded(
                topLeftRadius = topStart,
                topRightRadius = topEnd,
                bottomRightRadius = bottomEnd,
                bottomLeftRadius = bottomStart,
                size = size,
                topLeft = offset,
            )
        } else {
            RemoteOutline.Rounded(
                topLeftRadius = topEnd,
                topRightRadius = topStart,
                bottomRightRadius = bottomStart,
                bottomLeftRadius = bottomEnd,
                size = size,
                topLeft = offset,
            )
        }
    }

    override fun copy(
        topStart: RemoteCornerSize,
        topEnd: RemoteCornerSize,
        bottomEnd: RemoteCornerSize,
        bottomStart: RemoteCornerSize,
    ): RemoteRoundedCornerShape {
        return RemoteRoundedCornerShape(
            topStart = topStart,
            topEnd = topEnd,
            bottomEnd = bottomEnd,
            bottomStart = bottomStart,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteRoundedCornerShape) return false
        if (topStart != other.topStart) return false
        if (topEnd != other.topEnd) return false
        if (bottomEnd != other.bottomEnd) return false
        if (bottomStart != other.bottomStart) return false
        return true
    }

    override fun hashCode(): Int {
        var result = topStart.hashCode()
        result = 31 * result + topEnd.hashCode()
        result = 31 * result + bottomEnd.hashCode()
        result = 31 * result + bottomStart.hashCode()
        return result
    }

    override fun toString(): String {
        return "RemoteRoundedCornerShape(topStart=$topStart, topEnd=$topEnd, bottomEnd=$bottomEnd, bottomStart=$bottomStart)"
    }
}

/** Circular [RemoteShape] with all the corners sized as 50% of the shape size. */
public val RemoteCircleShape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(50)

/** A rectangular [RemoteShape] with no rounded corners. */
public val RemoteRectangleShape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(0.rf)

/**
 * Creates [RemoteRoundedCornerShape] with the same size applied for all four corners.
 *
 * @param corner [RemoteCornerSize] to apply.
 * @return a [RemoteRoundedCornerShape] with [corner] applied to all four corners
 */
@Stable
public fun RemoteRoundedCornerShape(corner: RemoteCornerSize): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(corner, corner, corner, corner)

/**
 * Creates [RemoteRoundedCornerShape] with the same size applied for all four corners.
 *
 * Example of clipping and bordering a composable with a [RemoteRoundedCornerShape]:
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierBorderSample
 * @param size Size in [RemoteDp] to apply.
 * @return a [RemoteRoundedCornerShape] with [size] applied to all four corners
 */
@Stable
public fun RemoteRoundedCornerShape(size: RemoteDp): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(RemoteCornerSize(size))

/**
 * Creates [RemoteRoundedCornerShape] with the same size applied for all four corners.
 *
 * @param size Size in pixels to apply.
 * @return a [RemoteRoundedCornerShape] with [size] applied to all four corners
 */
@Stable
public fun RemoteRoundedCornerShape(size: RemoteFloat): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(RemoteCornerSize(size))

/**
 * Creates [RemoteRoundedCornerShape] with the same size applied for all four corners.
 *
 * @param percent Size in percents to apply.
 * @return a [RemoteRoundedCornerShape] with [percent] applied to all four corners
 */
@Stable
public fun RemoteRoundedCornerShape(
    @IntRange(from = 0, to = 100) percent: Int
): RemoteRoundedCornerShape = RemoteRoundedCornerShape(RemoteCornerSize(percent))

/**
 * Creates [RemoteRoundedCornerShape] with sizes defined in [RemoteDp].
 *
 * @param topStart A size of the top start corner. Defaults to `0.rdp`.
 * @param topEnd A size of the top end corner. Defaults to `0.rdp`.
 * @param bottomEnd A size of the bottom end corner. Defaults to `0.rdp`.
 * @param bottomStart A size of the bottom start corner. Defaults to `0.rdp`.
 * @return a [RemoteRoundedCornerShape] with the specified corner sizes
 */
@Stable
public fun RemoteRoundedCornerShape(
    topStart: RemoteDp = 0.rdp,
    topEnd: RemoteDp = 0.rdp,
    bottomEnd: RemoteDp = 0.rdp,
    bottomStart: RemoteDp = 0.rdp,
): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(
        topStart = RemoteCornerSize(topStart),
        topEnd = RemoteCornerSize(topEnd),
        bottomEnd = RemoteCornerSize(bottomEnd),
        bottomStart = RemoteCornerSize(bottomStart),
    )

/**
 * Creates [RemoteRoundedCornerShape] with sizes defined in pixels.
 *
 * @param topStart A size of the top start corner in pixels. Defaults to `0.rf`.
 * @param topEnd A size of the top end corner in pixels. Defaults to `0.rf`.
 * @param bottomEnd A size of the bottom end corner in pixels. Defaults to `0.rf`.
 * @param bottomStart A size of the bottom start corner in pixels. Defaults to `0.rf`.
 * @return a [RemoteRoundedCornerShape] with the specified corner sizes in pixels
 */
@Stable
public fun RemoteRoundedCornerShape(
    topStart: RemoteFloat = 0.rf,
    topEnd: RemoteFloat = 0.rf,
    bottomEnd: RemoteFloat = 0.rf,
    bottomStart: RemoteFloat = 0.rf,
): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(
        topStart = RemoteCornerSize(topStart),
        topEnd = RemoteCornerSize(topEnd),
        bottomEnd = RemoteCornerSize(bottomEnd),
        bottomStart = RemoteCornerSize(bottomStart),
    )

/**
 * Creates [RemoteRoundedCornerShape] with sizes defined in percents of the shape's smaller side.
 *
 * @param topStartPercent The top start corner radius as a percentage of the smaller side, with a
 *   range of 0 - 100. Defaults to `0`.
 * @param topEndPercent The top end corner radius as a percentage of the smaller side, with a range
 *   of 0 - 100. Defaults to `0`.
 * @param bottomEndPercent The bottom end corner radius as a percentage of the smaller side, with a
 *   range of 0 - 100. Defaults to `0`.
 * @param bottomStartPercent The bottom start corner radius as a percentage of the smaller side,
 *   with a range of 0 - 100. Defaults to `0`.
 * @return a [RemoteRoundedCornerShape] with the specified corner percentages
 */
@Stable
public fun RemoteRoundedCornerShape(
    @IntRange(from = 0, to = 100) topStartPercent: Int = 0,
    @IntRange(from = 0, to = 100) topEndPercent: Int = 0,
    @IntRange(from = 0, to = 100) bottomEndPercent: Int = 0,
    @IntRange(from = 0, to = 100) bottomStartPercent: Int = 0,
): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(
        topStart = RemoteCornerSize(topStartPercent),
        topEnd = RemoteCornerSize(topEndPercent),
        bottomEnd = RemoteCornerSize(bottomEndPercent),
        bottomStart = RemoteCornerSize(bottomStartPercent),
    )
