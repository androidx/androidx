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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

@Sampled
@Composable
fun BackdropRenderEffectSample() {
    val density = LocalDensity.current
    val blurEffect =
        remember(density) {
            val radiusPx = with(density) { 12.dp.toPx() }
            BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
        }
    Box(
        Modifier.size(200.dp).background(Brush.verticalGradient(listOf(Color.Red, Color.Blue))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Behind the panel")
        // Blurs the gradient and text behind this layer while keeping its own content sharp.
        Box(
            Modifier.size(160.dp, 80.dp).graphicsLayer { backdropRenderEffect = blurEffect },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("Sharp foreground")
        }
    }
}

@Sampled
@Composable
fun BackdropRenderEffectOutsetsSample() {
    val density = LocalDensity.current
    val radius = 12.dp
    val blurEffect =
        remember(density) {
            val radiusPx = with(density) { radius.toPx() }
            BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
        }
    val blurOutsets = remember { LayerOutsets(radius * 2) }
    val panelShape = remember { RoundedCornerShape(16.dp) }
    Box(
        Modifier.size(200.dp).background(Brush.horizontalGradient(listOf(Color.Red, Color.Blue))),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Behind the panel")
        Box(
            Modifier.size(160.dp, 80.dp).graphicsLayer {
                backdropRenderEffect = blurEffect
                // Without outsets nothing outside the bounds is read, and the edges of the panel
                // repeat the outermost pixels of the backdrop. With them, the edges blur the
                // content that surrounds the panel.
                outsets = blurOutsets
                // The clip stays at the layer's bounds: the outset area is read but not shown.
                clip = true
                shape = panelShape
            }
        )
    }
}
