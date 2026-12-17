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
@file:Suppress("UNUSED", "VariableInitializerIsRedundant")

package androidx.compose.foundation.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.style.Breadth
import androidx.compose.foundation.style.CommonStyle
import androidx.compose.foundation.style.CommonStyleScope
import androidx.compose.foundation.style.CustomStyle
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Fill
import androidx.compose.foundation.style.StyleStateKey
import androidx.compose.foundation.style.appearance
import androidx.compose.foundation.style.disabled
import androidx.compose.foundation.style.hovered
import androidx.compose.foundation.style.placement
import androidx.compose.foundation.style.pressed
import androidx.compose.foundation.style.rememberStyleResolver
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.state
import androidx.compose.foundation.style.stylePropertyOf
import androidx.compose.foundation.style.styleResolver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// TODO(b/597804722): Remove once CommonStyleScope implements the *StyleStateScope interfaces.
@Suppress("DEPRECATION")
@Composable
@Sampled
fun StyleStateSample() {
    val backgroundProperty = stylePropertyOf("background") { Color.Transparent }
    fun CommonStyleScope.background(color: Color) = backgroundProperty.provide(color)
    val sizeProperty = stylePropertyOf("size") { 50.dp }
    fun CommonStyleScope.size(value: Dp) = sizeProperty.provide(value)

    // Create a styleable clickable box
    @Composable
    fun ClickableStyleableBox(
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        style: CommonStyle = CommonStyle,
        enabled: Boolean = true,
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val styleState = rememberUpdatedStyleState(interactionSource) { it.isDisabled = !enabled }
        val styleResolver = rememberStyleResolver(style, styleState)
        Box(
            modifier =
                modifier
                    .styleResolver(styleResolver)
                    .clickable(interactionSource = interactionSource, onClick = onClick)
                    .placement {
                        styleResolver.resolve {
                            val size = Breadth(sizeProperty.value)
                            width = size
                            height = size
                        }
                    }
                    .appearance {
                        styleResolver.resolve { background = Fill(backgroundProperty.value) }
                    }
        )
    }

    // Create a 150x150 green box that is clickable
    ClickableStyleableBox(
        onClick = {},
        style = {
            background(Color.Green)
            size(150.dp)
            hovered { background(Color.Yellow) }
            pressed { background(Color.Red) }
            disabled { background(Color.Gray) }
        },
    )
}

@Sampled
@Composable
fun StyleStateKeySample() {
    // Create a new StyleStateKey
    val playingStateKey = StyleStateKey(false)

    // In the module scope are the following declarations:
    //
    //    // A custom style scope which has all the properties of CommonStyleScope
    //    interface MediaPlayerStyleScope : CommonStyleScope {
    //        fun borderColor(color: Color)
    //    }
    //
    //    // A custom style type
    //    fun interface MediaPlayerStyle : CustomStyle<MediaPlayerStyleScope> {
    //        companion object : MediaPlayerStyle {
    //            override fun MediaPlayerStyleScope.applyStyle() { }
    //        }
    //    }

    // Introduce a function to convert the custom style to a CommonStyle
    fun MediaPlayerStyle.toCommonStyle(): CommonStyle = CommonStyle {
        val scope = object : CommonStyleScope by this, MediaPlayerStyleScope {}
        with(scope) { applyStyle() }
    }

    // Introduce an extension function to read the style state. This will only be
    // available in a MediaPlayerStyle.
    fun MediaPlayerStyleScope.playerPlaying(block: () -> Unit) {
        state(playingStateKey, block)
    }

    // The MediaPlayer composable
    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun MediaPlayer(
        url: String,
        modifier: Modifier = Modifier,
        style: MediaPlayerStyle = MediaPlayerStyle,
        playing: Boolean = true,
    ) {
        val styleState =
            rememberUpdatedStyleState(null) { state -> state[playingStateKey] = playing }
        val styleResolver = rememberStyleResolver(style.toCommonStyle(), styleState)
        Box(
            modifier =
                modifier.styleResolver(styleResolver).appearance {
                    styleResolver.resolve { border = Fill(borderColorProperty.value) }
                }
        ) {
            // Implementation of the media player
        }
    }

    // Using the style in a composable that sets the state.
    MediaPlayer(
        url = "https://example.com/media/video",
        style = {
            borderColor(Color.Gray)

            // This only sets the border color to green when the media player is playing
            playerPlaying { borderColor(Color.Green) }
        },
    )
}

private val borderColorProperty = stylePropertyOf("borderColor") { Color.Transparent }

interface MediaPlayerStyleScope : CommonStyleScope {
    fun borderColor(color: Color) = borderColorProperty.provide(color)
}

fun interface MediaPlayerStyle : CustomStyle<MediaPlayerStyleScope> {
    companion object : MediaPlayerStyle {
        override fun MediaPlayerStyleScope.applyStyle() {}
    }
}
