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
package androidx.compose.remote.creation.compose.painter

import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.layout.RemoteDrawScope
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteBlendMode
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.rf

@get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public val RemoteDefaultAlpha: RemoteFloat = 1.0f.rf

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class RemotePainter {

    private var paint: RemotePaint? = null

    public abstract fun RemoteDrawScope.onDraw()

    public abstract val intrinsicSize: RemoteSize?

    /**
     * Lazily create a [RemotePaint] object or return the existing instance if it is already
     * allocated
     */
    private fun obtainPaint(): RemotePaint {
        return paint ?: RemotePaint().also { paint = it }
    }

    private fun configureBlendMode(blendMode: RemoteBlendMode?) {
        if (blendMode == null) {
            return
        }
        obtainPaint().blendMode = blendMode
    }

    /** Update the alpha component of RemoteColor. */
    private fun configureAlpha(alpha: RemoteFloat) {
        obtainPaint().apply { color = color.copy(alpha = alpha) }
    }

    public fun RemoteDrawScope.draw(
        blendMode: RemoteBlendMode? = null,
        alpha: RemoteFloat = RemoteDefaultAlpha,
    ) {
        configureBlendMode(blendMode)
        configureAlpha(alpha)
        usePaint(obtainPaint()) { onDraw() }
    }
}
