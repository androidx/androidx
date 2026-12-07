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

import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.min
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable

/**
 * An immutable 2D floating-point offset that can be used to represent a point or a vector in a
 * remote UI context.
 *
 * This class is similar to `androidx.compose.ui.geometry.Offset`, but uses [RemoteFloat] for its
 * coordinates to support remote state synchronization.
 *
 * @property x The horizontal displacement.
 * @property y The vertical displacement.
 */
@Immutable
public class RemoteOffset(
    public val x: RemoteFloat,
    public val y: RemoteFloat,
) {
    /** The magnitude of the smaller of the two components, [x] and [y]. */
    public val minDimension: RemoteFloat
        get() = min(x, y)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteOffset) return false
        return x == other.x && y == other.y
    }

    override fun hashCode(): Int {
        var result = x.hashCode()
        result = 31 * result + y.hashCode()
        return result
    }

    override fun toString(): String = "RemoteOffset(x=$x, y=$y)"

    public companion object {
        /** A [RemoteOffset] with both [x] and [y] set to zero. */
        public val Zero: RemoteOffset = RemoteOffset(0.rf, 0.rf)

        /** A [RemoteOffset] with both [x] and [y] set to positive infinity. */
        public val Infinite: RemoteOffset =
            RemoteOffset(Float.POSITIVE_INFINITY.rf, Float.POSITIVE_INFINITY.rf)
    }
}
