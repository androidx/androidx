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

package androidx.compose.animation.samples

import androidx.annotation.Sampled
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.LocalLookaheadAnimationVisualDebugConfig
import androidx.compose.animation.LookaheadAnimationVisualDebugConfig
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Suppress("DisallowLookaheadAnimationVisualDebug")
@Sampled
@Composable
fun LookaheadAnimationVisualDebuggingSample() {
    var isExpanded by remember { mutableStateOf(false) }
    // Provide a non-null LookaheadAnimationVisualDebugConfig to enable visual debugging for all
    // descendants in the subtree, regardless of whether they are defined in the same lexical scope.
    CompositionLocalProvider(
        LocalLookaheadAnimationVisualDebugConfig provides
            LookaheadAnimationVisualDebugConfig(showKeyLabels = true)
    ) {
        SharedTransitionLayout(Modifier.fillMaxSize().clickable { isExpanded = !isExpanded }) {
            AnimatedVisibility(visible = isExpanded) {
                Box(
                    Modifier.offset(100.dp, 100.dp)
                        .size(200.dp)
                        .sharedElement(
                            rememberSharedContentState(key = "box"),
                            animatedVisibilityScope = this,
                        )
                        .background(Color.Red)
                )
            }
            AnimatedVisibility(visible = !isExpanded) {
                Box(
                    Modifier.offset(0.dp, 0.dp)
                        .size(50.dp)
                        .sharedElement(
                            rememberSharedContentState(key = "box"),
                            animatedVisibilityScope = this,
                        )
                        .background(Color.Blue)
                )
            }
        }
    }
}

@Suppress("DisallowLookaheadAnimationVisualDebug")
@Sampled
@Composable
fun LookaheadAnimationVisualDebugColorSample() {
    var isExpanded by remember { mutableStateOf(false) }
    // Provide a non-null LookaheadAnimationVisualDebugConfig to enable visual debugging.
    CompositionLocalProvider(
        LocalLookaheadAnimationVisualDebugConfig provides LookaheadAnimationVisualDebugConfig()
    ) {
        // Override activeElementColor for a subtree via copy() so other settings are preserved and
        // debugging stays disabled if the outer config is null.
        CompositionLocalProvider(
            LocalLookaheadAnimationVisualDebugConfig provides
                LocalLookaheadAnimationVisualDebugConfig.current?.copy(
                    activeElementColor = Color.Blue
                )
        ) {
            SharedTransitionLayout(Modifier.fillMaxSize().clickable { isExpanded = !isExpanded }) {
                AnimatedVisibility(visible = isExpanded) {
                    Box(
                        Modifier.offset(100.dp, 100.dp)
                            .size(200.dp)
                            .sharedElement(
                                rememberSharedContentState(key = "box"),
                                animatedVisibilityScope = this,
                            )
                            .background(Color.Red)
                    )
                }
                AnimatedVisibility(visible = !isExpanded) {
                    Box(
                        Modifier.offset(0.dp, 0.dp)
                            .size(50.dp)
                            .sharedElement(
                                rememberSharedContentState(key = "box"),
                                animatedVisibilityScope = this,
                            )
                            .background(Color.Blue)
                    )
                }
            }
        }
    }
}
