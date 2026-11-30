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
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public class RemoteSize(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val width: RemoteFloat,
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public val height: RemoteFloat,
) {

    @Stable
    public operator fun minus(offset: RemoteOffset): RemoteSize {
        return RemoteSize(width - offset.x, height - offset.y)
    }

    @Stable
    public val minDimension: RemoteFloat
        get() = width.min(height)

    @Stable
    public val center: RemoteOffset
        get() = RemoteOffset(width / 2f, height / 2f)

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
        public val Zero: RemoteSize = RemoteSize(0f.rf, 0f.rf)
    }
}
