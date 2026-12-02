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
import androidx.compose.foundation.style.stylePropertyOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import kotlin.jvm.JvmInline

internal val backgroundProperty = stylePropertyOf("background") { Fill.None }
internal val widthProperty = stylePropertyOf("width") { Breadth.None }
internal val heightProperty = stylePropertyOf("height") { Breadth.None }

interface DemoStyleScope : CommonStyleScope {
    fun background(color: Color) {
        backgroundProperty.provide(Fill(color))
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
