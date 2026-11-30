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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable

/**
 * An immutable 2D floating-point corner radius in pixels with [x] and [y] radii represented as
 * [RemoteFloat]s.
 *
 * This class mirrors `androidx.compose.ui.geometry.CornerRadius` for remote creation, allowing
 * corner radii to be backed by remote state or dynamic expressions.
 *
 * @property x The corner radius along the x-axis, in pixels.
 * @property y The corner radius along the y-axis, in pixels. Defaults to [x].
 */
@Immutable
public class RemoteCornerRadius(public val x: RemoteFloat, public val y: RemoteFloat = x) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteCornerRadius) return false
        return x == other.x && y == other.y
    }

    override fun hashCode(): Int {
        var result = x.hashCode()
        result = 31 * result + y.hashCode()
        return result
    }

    override fun toString(): String = "RemoteCornerRadius(x=$x, y=$y)"

    public companion object {
        /** A [RemoteCornerRadius] with both [x] and [y] set to 0. */
        public val Zero: RemoteCornerRadius = RemoteCornerRadius(0f.rf, 0f.rf)
    }
}
