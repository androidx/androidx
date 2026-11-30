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

package androidx.compose.remote.creation.compose.modifier

import androidx.compose.remote.creation.compose.painter.RemotePainter
import androidx.compose.remote.creation.compose.shaders.RemoteBrush
import androidx.compose.remote.creation.compose.shapes.RemoteRectangleShape
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.shapes.drawOutline
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.modifiers.DynamicSolidBackgroundModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.SolidBackgroundModifier
import androidx.compose.runtime.Stable

internal data class BackgroundModifier(val color: RemoteColor) : RemoteModifier.Element {
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            if (color.hasConstantValue) {
                SolidBackgroundModifier(
                    color.red.floatId,
                    color.green.floatId,
                    color.blue.floatId,
                    color.alpha.floatId,
                )
            } else {
                DynamicSolidBackgroundModifier(color.id)
            }
        }
}

internal data class ShapedColorBackgroundModifier(
    val color: RemoteColor,
    val shape: RemoteShape,
) :
    DrawWithContentModifier({
        drawOutline(
            shape.createOutline(size, layoutDirection, density),
            paint = RemotePaint { this.color = color },
        )
        drawContent()
    })

/**
 * Draws a solid [color] background with the given [shape] behind the content.
 *
 * Example of applying a clipped solid background color:
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierBackgroundAndClipSample
 * @param color The [RemoteColor] to use for the background.
 * @param shape The [RemoteShape] of the background. Defaults to [RemoteRectangleShape].
 * @return a [RemoteModifier] that draws a [color] background behind the content
 */
@Stable
public fun RemoteModifier.background(
    color: RemoteColor,
    shape: RemoteShape = RemoteRectangleShape,
): RemoteModifier =
    if (shape == RemoteRectangleShape) {
        this.then(BackgroundModifier(color))
    } else {
        this.then(ShapedColorBackgroundModifier(color, shape))
    }

internal data class BrushBackgroundModifier(
    val brush: RemoteBrush,
    val shape: RemoteShape = RemoteRectangleShape,
) :
    DrawWithContentModifier({
        val paint = RemotePaint { with(brush) { applyTo(this@RemotePaint, size) } }
        if (shape == RemoteRectangleShape) {
            drawRect(paint = paint)
        } else {
            drawOutline(shape.createOutline(size, layoutDirection, density), paint = paint)
        }
        drawContent()
    })

internal data class PainterBackgroundModifier(val painter: RemotePainter) :
    DrawWithContentModifier({
        with(painter) { draw() }
        drawContent()
    })

/**
 * Draws a [brush] background with the given [shape] behind the content.
 *
 * @param brush The [RemoteBrush] to use for the background.
 * @param shape The [RemoteShape] of the background. Defaults to [RemoteRectangleShape].
 * @return a [RemoteModifier] that draws a [brush] background behind the content
 */
@Stable
public fun RemoteModifier.background(
    brush: RemoteBrush,
    shape: RemoteShape = RemoteRectangleShape,
): RemoteModifier = this.then(BrushBackgroundModifier(brush, shape))

/**
 * Draws a [painter] behind the content.
 *
 * Unlike Compose's `Modifier.paint`, this modifier ignores [RemotePainter.intrinsicSize], does not
 * affect layout measurement, and draws into the component's current bounds.
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierBackgroundPainterSample
 * @param painter The [RemotePainter] to use for the background.
 * @return a [RemoteModifier] that draws [painter] behind the content
 */
@Stable
public fun RemoteModifier.background(painter: RemotePainter): RemoteModifier =
    this.then(PainterBackgroundModifier(painter))
