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

import androidx.compose.remote.core.operations.layout.modifiers.ShapeType
import androidx.compose.remote.creation.compose.capture.RemoteDensityBehavior
import androidx.compose.remote.creation.compose.layout.RemoteSize
import androidx.compose.remote.creation.compose.layout.remoteComponent
import androidx.compose.remote.creation.compose.shapes.RemoteCircleShape
import androidx.compose.remote.creation.compose.shapes.RemoteRectangleShape
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.shapes.RemoteShape
import androidx.compose.remote.creation.compose.shapes.toDimension
import androidx.compose.remote.creation.compose.state.InternalRemoteStateScope
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteStateScope
import androidx.compose.remote.creation.compose.state.densityBehavior
import androidx.compose.remote.creation.modifiers.BorderModifier as CreationBorderModifier
import androidx.compose.remote.creation.modifiers.DynamicBorderModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.runtime.Stable

internal data class BorderModifier(
    public val width: RemoteDp,
    public val color: RemoteColor,
    public val shape: RemoteShape = RemoteRectangleShape,
) : RemoteModifier.Element {
    override fun RemoteStateScope.toRecordingModifierElement(): RecordingModifier.Element =
        with(this as InternalRemoteStateScope) {
            var shapeType = ShapeType.RECTANGLE
            var roundedCorner = 0f

            if (shape == RemoteCircleShape) {
                shapeType = ShapeType.CIRCLE
            } else if (shape == RemoteRectangleShape) {
                shapeType = ShapeType.RECTANGLE
            } else if (shape is RemoteRoundedCornerShape) {
                val component = remoteComponent()
                shapeType = ShapeType.ROUNDED_RECTANGLE

                val remoteSize = RemoteSize(component.width, component.height)
                roundedCorner =
                    shape.topStart.toDimension(remoteSize, density, densityBehavior).floatId
            }

            val resolvedWidth =
                if (densityBehavior == RemoteDensityBehavior.Dp) {
                    width.value.floatId
                } else {
                    width.toPx().floatId
                }

            val constantColor = color.constantValueOrNull
            if (constantColor != null) {
                CreationBorderModifier(resolvedWidth, roundedCorner, constantColor, shapeType)
            } else {
                DynamicBorderModifier(resolvedWidth, roundedCorner, color.id.toShort(), shapeType)
            }
        }
}

/**
 * Draws a border inset inside the element's bounds without affecting layout size.
 *
 * Example of drawing a rounded border around a composable:
 *
 * @sample androidx.compose.remote.creation.compose.samples.ModifierBorderSample
 * @param width The width of the border in [RemoteDp]. Must be non-negative; a width of `0.rdp`
 *   draws no border.
 * @param color The [RemoteColor] of the border.
 * @param shape The [RemoteShape] of the border. When [RemoteRoundedCornerShape] is used, only the
 *   [RemoteRoundedCornerShape.topStart] corner size is currently taken into consideration for all
 *   corners. Defaults to [RemoteRectangleShape].
 * @return a [RemoteModifier] that draws a border around the element
 * @throws IllegalArgumentException if [width] is a negative constant.
 */
@Stable
public fun RemoteModifier.border(
    width: RemoteDp,
    color: RemoteColor,
    shape: RemoteShape = RemoteRectangleShape,
): RemoteModifier {
    width.constantValueOrNull?.let {
        require(it >= 0f) { "Border width must be non-negative, was $it" }
    }
    return then(BorderModifier(width, color, shape))
}
