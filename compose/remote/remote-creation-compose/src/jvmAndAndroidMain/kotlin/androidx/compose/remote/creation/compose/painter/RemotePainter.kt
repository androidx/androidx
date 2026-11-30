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

import androidx.compose.remote.creation.compose.layout.RemoteDrawScope
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.state.RemoteBlendMode
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.rf

/**
 * A class that holds drawing operations for a remote component. This is analogous to the
 * [androidx.compose.ui.graphics.painter.Painter] class for remote compose operations. Subclasses of
 * `RemotePainter` are responsible for implementing the [onDraw] method, which defines the drawing
 * operations.
 */
public abstract class RemotePainter {

    private var paint: RemotePaint? = null
    internal var currentAlpha: RemoteFloat = 1.0f.rf
    internal var currentBlendMode: RemoteBlendMode = RemoteBlendMode.SrcOver

    /**
     * Defines the drawing operations for this painter.
     *
     * @receiver The [RemoteDrawScope] into which the painter draws.
     */
    protected abstract fun RemoteDrawScope.onDraw()

    /**
     * The intrinsic size of the painter in pixels before any scaling or transformations are
     * applied, or `null` if the painter has no intrinsic size and fills the destination bounds.
     */
    public abstract val intrinsicSize: RemoteSize?

    /**
     * Lazily create a [RemotePaint] object or return the existing instance if it is already
     * allocated
     */
    private fun obtainPaint(): RemotePaint {
        return paint ?: RemotePaint().also { paint = it }
    }

    private fun configureBlendMode(blendMode: RemoteBlendMode) {
        currentBlendMode = blendMode
        obtainPaint().blendMode = blendMode
    }

    /** Update the alpha component of RemoteColor. */
    private fun configureAlpha(alpha: RemoteFloat) {
        currentAlpha = alpha
        obtainPaint().apply { color = color.copy(alpha = alpha) }
    }

    /**
     * The main entry point for drawing this painter into the full bounds of [RemoteDrawScope.size].
     *
     * @param alpha Alpha opacity applied when drawing the painter, in the range `0.0f` to `1.0f`.
     *   Defaults to `1.0f.rf`.
     * @param blendMode The [RemoteBlendMode] applied when drawing the painter. Defaults to
     *   [RemoteBlendMode.SrcOver].
     * @receiver The [RemoteDrawScope] into which the painter is drawn.
     */
    public fun RemoteDrawScope.draw(
        alpha: RemoteFloat = 1.0f.rf,
        blendMode: RemoteBlendMode = RemoteBlendMode.SrcOver,
    ) {
        configureBlendMode(blendMode)
        configureAlpha(alpha)
        usePaint(obtainPaint()) { onDraw() }
    }
}
