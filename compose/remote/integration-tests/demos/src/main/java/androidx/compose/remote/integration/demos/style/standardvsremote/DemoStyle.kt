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

package androidx.compose.remote.integration.demos.style.standardvsremote

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp

internal enum class StyleProperty {
    WIDTH,
    HEIGHT,
    BACKGROUND,
    SHAPE,
    CLIP,
    ALPHA,
    CONTENT_PADDING_HORIZONTAL,
    CONTENT_PADDING_VERTICAL,
    TEXT_STYLE,
    DISABLED,
}

internal class DemoStyleScope(internal val properties: HashMap<StyleProperty, Any> = HashMap()) {
    fun background(color: Color) {
        properties[StyleProperty.BACKGROUND] = color
    }

    fun shape(shape: Shape) {
        properties[StyleProperty.SHAPE] = shape
    }

    fun clip(value: Boolean = true) {
        properties[StyleProperty.CLIP] = value
    }

    /**
     * Sets the opacity of the component and its content, from `0f` (transparent) to `1f` (opaque).
     */
    fun alpha(value: Float) {
        properties[StyleProperty.ALPHA] = value
    }

    fun contentPadding(horizontal: Dp, vertical: Dp) {
        properties[StyleProperty.CONTENT_PADDING_HORIZONTAL] = horizontal
        properties[StyleProperty.CONTENT_PADDING_VERTICAL] = vertical
    }

    /**
     * Sets the complete [TextStyle] of the text drawn by the component. A later or higher-layer
     * call replaces the whole value; the styles are not merged.
     */
    fun textStyle(value: TextStyle) {
        properties[StyleProperty.TEXT_STYLE] = value
    }

    fun size(width: Dp, height: Dp) {
        properties[StyleProperty.WIDTH] = width
        properties[StyleProperty.HEIGHT] = height
    }

    fun size(size: Dp) {
        size(width = size, height = size)
    }

    fun disabled(block: DemoStyleScope.() -> Unit) {
        @Suppress("UNCHECKED_CAST")
        val disabledProperties =
            (properties[StyleProperty.DISABLED] as? HashMap<StyleProperty, Any>) ?: HashMap()
        DemoStyleScope(disabledProperties).apply(block)
        properties[StyleProperty.DISABLED] = disabledProperties
    }
}

internal data class DemoStyle(val properties: HashMap<StyleProperty, Any> = HashMap()) {
    fun resolve(enabled: Boolean = true): Map<StyleProperty, Any> {
        if (enabled) return properties
        @Suppress("UNCHECKED_CAST")
        val disabledOverrides = properties[StyleProperty.DISABLED] as? Map<StyleProperty, Any>
        return if (disabledOverrides != null) properties + disabledOverrides else properties
    }

    infix fun then(other: DemoStyle): DemoStyle {
        val merged = HashMap(properties)
        for ((key, value) in other.properties) {
            if (key == StyleProperty.DISABLED) {
                @Suppress("UNCHECKED_CAST") val existing = merged[key] as? Map<StyleProperty, Any>
                @Suppress("UNCHECKED_CAST") val incoming = value as? Map<StyleProperty, Any>
                if (existing != null && incoming != null) {
                    merged[key] = HashMap(existing).apply { putAll(incoming) }
                } else {
                    merged[key] = value
                }
            } else {
                merged[key] = value
            }
        }
        return DemoStyle(merged)
    }

    companion object {
        val Empty = DemoStyle()

        operator fun invoke(block: DemoStyleScope.() -> Unit): DemoStyle {
            val scope = DemoStyleScope()
            scope.block()
            return DemoStyle(scope.properties)
        }
    }
}
