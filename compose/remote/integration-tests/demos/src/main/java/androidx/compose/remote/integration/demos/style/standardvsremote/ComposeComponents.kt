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

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun StyledBox(
    modifier: Modifier = Modifier,
    style: DemoStyle = DemoStyle.Empty,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val properties = style.properties
    val width = properties[StyleProperty.WIDTH] as? Dp
    val height = properties[StyleProperty.HEIGHT] as? Dp
    val background = properties[StyleProperty.BACKGROUND] as? Color
    val shape = (properties[StyleProperty.SHAPE] as? Shape) ?: RectangleShape

    var boxModifier = modifier
    if (width != null) {
        boxModifier = boxModifier.width(width)
    }
    if (height != null) {
        boxModifier = boxModifier.height(height)
    }
    if (background != null) {
        boxModifier = boxModifier.background(background, shape)
    }
    Box(modifier = boxModifier, contentAlignment = contentAlignment, content = content)
}

/**
 * A button whose look, including its size and the text style of its label, is defined by [style].
 *
 * A style that sets no size leaves the button as large as its label and content padding.
 *
 * The style can use a `disabled { }` block to override properties when [enabled] is `false`.
 */
@Composable
internal fun StyledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DemoStyle = DemoStyle.Empty,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val resolvedStyle = style.resolve(enabled = enabled)

    val width = resolvedStyle[StyleProperty.WIDTH] as? Dp
    val height = resolvedStyle[StyleProperty.HEIGHT] as? Dp
    val clip = (resolvedStyle[StyleProperty.CLIP] as? Boolean) ?: false
    val shape = (resolvedStyle[StyleProperty.SHAPE] as? Shape) ?: RectangleShape
    val alpha = (resolvedStyle[StyleProperty.ALPHA] as? Float) ?: 1f
    val background = resolvedStyle[StyleProperty.BACKGROUND] as? Color
    val paddingHorizontal = (resolvedStyle[StyleProperty.CONTENT_PADDING_HORIZONTAL] as? Dp) ?: 0.dp
    val paddingVertical = (resolvedStyle[StyleProperty.CONTENT_PADDING_VERTICAL] as? Dp) ?: 0.dp
    val textStyle = (resolvedStyle[StyleProperty.TEXT_STYLE] as? TextStyle) ?: TextStyle.Default

    var buttonModifier = modifier
    if (width != null) {
        buttonModifier = buttonModifier.width(width)
    }
    if (height != null) {
        buttonModifier = buttonModifier.height(height)
    }
    buttonModifier = buttonModifier.graphicsLayer {
        this.clip = clip
        this.shape = shape
        this.alpha = alpha
    }
    if (background != null) {
        buttonModifier = buttonModifier.background(background, shape)
    }
    buttonModifier =
        buttonModifier
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = paddingHorizontal, vertical = paddingVertical)

    Box(modifier = buttonModifier, contentAlignment = Alignment.Center) {
        BasicText(text = text, style = textStyle)
    }
}
