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

package androidx.compose.remote.creation.compose.shaders

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.runtime.Immutable

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public abstract class RemoteBrush internal constructor() {

    public abstract fun RemoteStateScope.applyTo(paint: RemotePaint, size: RemoteSize)

    public companion object {
        internal fun resolve(value: RemoteFloat, infinityValue: RemoteFloat): RemoteFloat {
            return if (value.constantValueOrNull == Float.POSITIVE_INFINITY) {
                infinityValue
            } else {
                value
            }
        }
    }
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@Immutable
public abstract class RemoteShaderBrush internal constructor() : RemoteBrush() {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public abstract fun RemoteStateScope.createShader(size: RemoteSize): RemoteShader

    override fun RemoteStateScope.applyTo(paint: RemotePaint, size: RemoteSize) {
        val shader = createShader(size)
        paint.shader = shader
        paint.color = RemoteColor.Black
    }

    public open fun RemoteStateScope.applyTo(
        paint: RemotePaint,
        size: RemoteSize,
        matrix3x3: RemoteMatrix3x3,
    ) {
        val shader = createShader(size)
        shader.remoteMatrix3x3 = matrix3x3
        paint.shader = shader
        paint.color = RemoteColor.Black
    }
}
