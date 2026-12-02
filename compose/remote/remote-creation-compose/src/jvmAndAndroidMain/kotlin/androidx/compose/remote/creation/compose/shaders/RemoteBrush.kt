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
import androidx.compose.remote.creation.compose.state.isIdentity
import androidx.compose.runtime.Immutable

/**
 * A remote representation of a [androidx.compose.ui.graphics.Brush] that can be serialized and
 * reconstructed on a remote surface.
 */
@Immutable
public abstract class RemoteBrush internal constructor() {

    /**
     * Applies this [RemoteBrush] to [paint] for a drawing area of the given [size].
     *
     * Implementations update [RemotePaint.color] and/or [RemotePaint.shader] on [paint] (for
     * example, a solid color brush sets [RemotePaint.color] and clears [RemotePaint.shader], while
     * a shader brush sets [RemotePaint.shader] and resets [RemotePaint.color] to
     * [RemoteColor.Black]).
     *
     * @param paint The [RemotePaint] to configure.
     * @param size The [RemoteSize] of the drawing area in pixels, used for shader calculation.
     */
    public abstract fun applyTo(paint: RemotePaint, size: RemoteSize)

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

/**
 * Brush that applies a shader to the drawn area.
 *
 * Base class for shader-based brushes such as gradients and image textures.
 */
@Immutable
public abstract class RemoteShaderBrush internal constructor() : RemoteBrush() {
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public abstract fun createShader(size: RemoteSize): RemoteShader

    final override fun applyTo(paint: RemotePaint, size: RemoteSize) {
        val shader = createShader(size)
        paint.shader = shader
        paint.color = RemoteColor.Black
    }

    /**
     * Applies this [RemoteShaderBrush] to [paint] with a given [size] and [matrix3x3]
     * transformation.
     *
     * Sets [RemotePaint.shader] to the created shader with [matrix3x3] applied and resets
     * [RemotePaint.color] to [RemoteColor.Black].
     *
     * Example of applying a rotated gradient shader brush to a [RemotePaint]:
     *
     * @sample androidx.compose.remote.creation.compose.samples.RemoteCanvasShaderMatrixSample
     * @param paint The [RemotePaint] to apply the shader to.
     * @param size The [RemoteSize] of the drawing area in pixels.
     * @param matrix3x3 The 3x3 matrix to apply to the shader. If the shader already has a
     *   [RemoteShader.remoteMatrix3x3] (for example from content scaling), [matrix3x3] is composed
     *   with it.
     */
    public fun applyTo(paint: RemotePaint, size: RemoteSize, matrix3x3: RemoteMatrix3x3) {
        val shader = createShader(size)
        val existingMatrix = shader.remoteMatrix3x3
        shader.remoteMatrix3x3 =
            when {
                existingMatrix.isIdentity -> matrix3x3
                matrix3x3.isIdentity -> existingMatrix
                else -> matrix3x3 * existingMatrix
            }
        paint.shader = shader
        paint.color = RemoteColor.Black
    }
}
