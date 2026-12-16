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

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.StyleResolver
import androidx.compose.foundation.style.appearance
import androidx.compose.foundation.style.ifSet
import androidx.compose.foundation.style.placement
import androidx.compose.foundation.style.rememberStyleResolver
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleResolver
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

@Composable
internal fun StyledBox(
    modifier: Modifier = Modifier,
    style: DemoStyle = DemoStyle.Companion,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val styleResolver = rememberStyleResolver(style.toCommonStyle())
    Box(
        modifier =
            modifier
                .styleResolver(styleResolver)
                .placement {
                    styleResolver.resolve {
                        ifSet(widthProperty) { width = it }
                        ifSet(heightProperty) { height = it }
                    }
                }
                .appearance {
                    styleResolver.resolve {
                        ifSet(backgroundProperty) { background = it }
                    }
                },
        contentAlignment = contentAlignment,
        content = content,
    )
}

/**
 * A button whose look, including its size and the text style of its label, is defined by [style].
 *
 * A style that sets no size leaves the button as large as its label and content padding.
 *
 * The style can use `state(demoDisabledKey) { }` and `pressed { }` blocks to change the look with
 * the state of the button.
 */
@Composable
internal fun StyledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DemoStyle = DemoStyle.Companion,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val styleState = rememberUpdatedStyleState(interactionSource) { it[demoDisabledKey] = !enabled }
    val styleResolver = rememberStyleResolver(style.toCommonStyle(), styleState)
    Box(
        modifier =
            modifier
                .styleResolver(styleResolver)
                .placement {
                    styleResolver.resolve {
                        ifSet(widthProperty) { width = it }
                        ifSet(heightProperty) { height = it }
                    }
                }
                .graphicsLayer {
                    styleResolver.resolve {
                        clip = clipProperty.value
                        shape = shapeProperty.value
                        alpha = alphaProperty.value
                    }
                }
                .appearance {
                    styleResolver.resolve {
                        ifSet(shapeProperty) { shape = it }
                        ifSet(backgroundProperty) { background = it }
                    }
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(StyleContentPaddingValues(styleResolver)),
        contentAlignment = Alignment.Center,
    ) {
        // Read the resolved text style during measurement via SubcomposeLayout until BasicText
        // exposes a public deferred text style API.
        SubcomposeLayout { constraints ->
            val textStyle = styleResolver.resolve { textStyleProperty.value }
            val placeables =
                subcompose(Unit) { BasicText(text = text, style = textStyle) }
                    .map { it.measure(constraints) }
            val width = placeables.maxOfOrNull { it.width } ?: 0
            val height = placeables.maxOfOrNull { it.height } ?: 0
            layout(width, height) { placeables.forEach { it.placeRelative(0, 0) } }
        }
    }
}

/** [PaddingValues] that read the content padding from [resolver] each time they are queried. */
private class StyleContentPaddingValues(private val resolver: StyleResolver) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = horizontal()

    override fun calculateTopPadding(): Dp = vertical()

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = horizontal()

    override fun calculateBottomPadding(): Dp = vertical()

    private fun horizontal(): Dp = resolver.resolve { contentPaddingHorizontalProperty.value }

    private fun vertical(): Dp = resolver.resolve { contentPaddingVerticalProperty.value }

    override fun equals(other: Any?): Boolean =
        other is StyleContentPaddingValues && other.resolver == resolver

    override fun hashCode(): Int = resolver.hashCode()
}
