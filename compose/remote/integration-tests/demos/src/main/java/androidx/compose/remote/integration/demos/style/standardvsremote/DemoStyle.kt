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

@file:OptIn(ExperimentalFoundationStyleApi::class)

package androidx.compose.remote.integration.demos.style.standardvsremote

import androidx.compose.foundation.style.Breadth
import androidx.compose.foundation.style.CommonStyle
import androidx.compose.foundation.style.CommonStyleScope
import androidx.compose.foundation.style.CustomStyle
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Fill
import androidx.compose.foundation.style.StyleStateKey
import androidx.compose.foundation.style.stylePropertyOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.jvm.JvmInline

internal val backgroundProperty = stylePropertyOf("background") { Fill.None }
internal val widthProperty = stylePropertyOf("width") { Breadth.None }
internal val heightProperty = stylePropertyOf("height") { Breadth.None }
internal val shapeProperty = stylePropertyOf<Shape>("shape") { RectangleShape }
internal val clipProperty = stylePropertyOf("clip") { false }
internal val alphaProperty = stylePropertyOf("alpha") { 1f }
internal val contentPaddingHorizontalProperty = stylePropertyOf("contentPaddingHorizontal") { 0.dp }
internal val contentPaddingVerticalProperty = stylePropertyOf("contentPaddingVertical") { 0.dp }
internal val textStyleProperty = stylePropertyOf("textStyle") { TextStyle.Default }

// TODO: Remove demoDisabledKey once this demo bumps past foundation:1.14.0-alpha01.
// Custom key used so this demo compiles against both the pinned 1.14.0-alpha01 prebuilt
// (StyleStateKey.Enabled / isEnabled) and ToT under useMaxDepVersions (StyleStateKey.Disabled /
// isDisabled).
internal val demoDisabledKey = StyleStateKey(false)

interface DemoStyleScope : CommonStyleScope {
    fun background(color: Color) {
        backgroundProperty.provide(Fill(color))
    }

    fun shape(shape: Shape) {
        shapeProperty.provide(shape)
    }

    fun clip(value: Boolean = true) {
        clipProperty.provide(value)
    }

    /**
     * Sets the opacity of the component and its content, from `0f` (transparent) to `1f` (opaque).
     */
    fun alpha(value: Float) {
        alphaProperty.provide(value)
    }

    fun contentPadding(horizontal: Dp, vertical: Dp) {
        contentPaddingHorizontalProperty.provide(horizontal)
        contentPaddingVerticalProperty.provide(vertical)
    }

    /**
     * Sets the complete [TextStyle] of the text drawn by the component. A later or higher-layer
     * call replaces the whole value; the styles are not merged.
     */
    fun textStyle(value: TextStyle) {
        textStyleProperty.provide(value)
    }

    fun size(width: Dp, height: Dp) {
        widthProperty.provide(Breadth(width))
        heightProperty.provide(Breadth(height))
    }

    fun size(size: Dp) {
        size(width = size, height = size)
    }
}

fun interface DemoStyle : CustomStyle<DemoStyleScope> {
    companion object : DemoStyle {
        @Suppress("MissingJvmStatic") override fun DemoStyleScope.applyStyle() {}
    }
}

internal class CombinedDemoStyle(val styles: List<DemoStyle>) : DemoStyle {
    override fun DemoStyleScope.applyStyle() {
        for (style in styles) {
            with(style) { applyStyle() }
        }
    }

    override fun equals(other: Any?): Boolean = other is CombinedDemoStyle && styles == other.styles

    override fun hashCode(): Int = styles.hashCode()
}

infix fun DemoStyle.then(other: DemoStyle): DemoStyle =
    when {
        this === DemoStyle -> other
        other === DemoStyle -> this
        else -> {
            val merged = buildList {
                if (this@then is CombinedDemoStyle) addAll(this@then.styles) else add(this@then)
                if (other is CombinedDemoStyle) addAll(other.styles) else add(other)
            }
            CombinedDemoStyle(merged)
        }
    }

@JvmInline
private value class DemoCommonStyle(val style: DemoStyle) : CommonStyle {
    override fun CommonStyleScope.applyStyle() {
        val scope = object : CommonStyleScope by this, DemoStyleScope {}
        with(scope) { style.run { applyStyle() } }
    }
}

fun DemoStyle.toCommonStyle(): CommonStyle =
    if (this === DemoStyle) CommonStyle else DemoCommonStyle(this)
