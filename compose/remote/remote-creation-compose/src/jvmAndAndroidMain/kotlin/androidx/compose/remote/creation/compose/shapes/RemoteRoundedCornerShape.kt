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
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteLayoutDirection
import androidx.compose.remote.creation.compose.layout.RemoteOffset
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteRoundedCornerShape(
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
        size: RemoteSize?,
        offset: RemoteOffset,
    ): RemoteOutline {
        return RemoteOutline.Rounded(
            topStart = topStart,
            topEnd = topEnd,
            bottomEnd = bottomEnd,
            bottomStart = bottomStart,
            topLeft = offset,
            size = size,
        )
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

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteCircleShape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(50)

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteRectangleShape: RemoteRoundedCornerShape = RemoteRoundedCornerShape(0.rf)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteRoundedCornerShape(corner: RemoteCornerSize): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(corner, corner, corner, corner)

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteRoundedCornerShape(size: RemoteDp): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(RemoteCornerSize(size))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteRoundedCornerShape(size: RemoteFloat): RemoteRoundedCornerShape =
    RemoteRoundedCornerShape(RemoteCornerSize(size))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Stable
public fun RemoteRoundedCornerShape(
    @IntRange(from = 0, to = 100) percent: Int
): RemoteRoundedCornerShape = RemoteRoundedCornerShape(RemoteCornerSize(percent))

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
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
