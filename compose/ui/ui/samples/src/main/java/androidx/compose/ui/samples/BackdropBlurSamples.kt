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

package androidx.compose.ui.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.backdropBlur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp

@Sampled
@Composable
fun BackdropBlurSample() {
    val shape = remember { RoundedCornerShape(16.dp) }
    Box(
        Modifier.size(200.dp).background(Brush.verticalGradient(listOf(Color.Red, Color.Blue))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Behind the panel")
        // The gradient and text above are drawn before this panel, so they appear blurred inside
        // its rounded shape. The foreground text is the panel's own content and draws sharp on top.
        Box(
            Modifier.size(160.dp, 80.dp)
                .backdropBlur(12.dp, BlurredEdgeTreatment(shape))
                // Optional translucent frosted-glass tint drawn sharp on top of the blurred
                // backdrop.
                .background(Color.White.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText("Sharp foreground")
        }
    }
}

@Sampled
@Composable
fun AsymmetricBackdropBlurSample() {
    Box(
        Modifier.size(200.dp).background(Brush.horizontalGradient(listOf(Color.Red, Color.Blue))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Behind the panel")
        // Blurs the backdrop horizontally while keeping vertical edges sharp.
        Box(
            Modifier.size(160.dp, 80.dp)
                .backdropBlur(
                    radiusX = 16.dp,
                    radiusY = 0.dp,
                    edgeTreatment = BlurredEdgeTreatment.Rectangle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            BasicText("Sharp foreground")
        }
    }
}

@Sampled
@Composable
fun ProgressiveBackdropBlurSample() {
    val blurRadiusSpec = remember {
        BlurRadiusSpec.verticalGradient(startRadius = 0.dp, endRadius = 24.dp)
    }
    Box(Modifier.size(200.dp).background(Brush.horizontalGradient(listOf(Color.Red, Color.Blue)))) {
        BasicText("Content under the bar", Modifier.align(Alignment.BottomCenter))
        // A bottom bar whose backdrop is sharp at its top edge and increasingly blurred toward its
        // bottom edge, so the bar has no visible boundary.
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(64.dp)
                .backdropBlur(blurRadiusSpec)
        )
    }
}

@Sampled
@Composable
fun ScrollDrivenBackdropBlurSample() {
    val scrollState = rememberScrollState()
    Box(Modifier.size(200.dp)) {
        Column(Modifier.verticalScroll(scrollState)) {
            repeat(20) { index ->
                BasicText(
                    "Item $index",
                    Modifier.fillMaxWidth()
                        .background(if (index % 2 == 0) Color.Cyan else Color.Yellow)
                        .padding(12.dp),
                )
            }
        }
        // A top bar that starts out clear and blurs the list as it scrolls underneath. The scroll
        // position is read inside the block, so scrolling updates the blur without recomposing.
        Box(
            Modifier.fillMaxWidth().height(48.dp).backdropBlur {
                val radius = scrollState.value.toDp().coerceAtMost(16.dp)
                blurRadiusSpec = BlurRadiusSpec.uniform(radius)
            }
        )
    }
}

@Sampled
@Composable
fun BackdropBlurGrainSample() {
    val shape = remember { RoundedCornerShape(16.dp) }
    val uniformBlur = remember { BlurRadiusSpec.uniform(16.dp) }
    val progressiveBlur = remember {
        BlurRadiusSpec.verticalGradient(startRadius = 0.dp, endRadius = 24.dp)
    }
    Box(
        Modifier.size(200.dp)
            .background(Brush.verticalGradient(listOf(Color.DarkGray, Color.LightGray))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Behind the panel")
        // Frosted panel configured with the positional Modifier.backdropBlur overload.
        Box(
            Modifier.size(160.dp, 72.dp)
                .backdropBlur(uniformBlur, BlurredEdgeTreatment(shape), grainIntensity = 0.4f)
        )
        // Progressive frosted bar configured through BackdropBlurScope.grainIntensity.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).backdropBlur {
                blurRadiusSpec = progressiveBlur
                grainIntensity = 0.4f
            }
        )
    }
}
