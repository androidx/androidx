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
import androidx.compose.runtime.Stable

/**
 * An immutable, 2D floating-point size in pixels with [width] and [height] represented as
 * [RemoteFloat]s.
 *
 * This class is used in remote creation to represent dimensions that may be backed by remote state.
 * Negative values are not rejected at construction time (since dimensions may be dynamic remote
 * expressions), though consumers generally expect non-negative pixel dimensions.
 *
 * @property width The horizontal dimension, in pixels.
 * @property height The vertical dimension, in pixels.
 */
@Immutable
public class RemoteSize(public val width: RemoteFloat, public val height: RemoteFloat) {

    /** The lesser of [width] and [height] (in pixels). */
    @Stable
    public val minDimension: RemoteFloat
        get() = min(width, height)

    /** The offset to the center of this [RemoteSize]. */
    @Stable
    public val center: RemoteOffset
        get() = RemoteOffset(width / 2f.rf, height / 2f.rf)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteSize) return false
        return width == other.width && height == other.height
    }

    override fun hashCode(): Int {
        var result = width.hashCode()
        result = 31 * result + height.hashCode()
        return result
    }

    override fun toString(): String = "RemoteSize(width=$width, height=$height)"

    public companion object {
        /** A [RemoteSize] with [width] and [height] set to 0. */
        public val Zero: RemoteSize = RemoteSize(0f.rf, 0f.rf)
    }
}
