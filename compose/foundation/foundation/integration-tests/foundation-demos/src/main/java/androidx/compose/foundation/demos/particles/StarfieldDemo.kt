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

package androidx.compose.foundation.demos.particles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.particles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/** Demonstrates pre-warming particles so the screen is populated on the very first frame. */
@Composable
fun StarfieldDemo() {
    val state = remember { ParticlesState(maxParticles = StarCount, ::StarData) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "⭐", size = DpSize(48.dp, 48.dp))
        }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(Color(0xFF050814))
                .particles(
                    state = state,
                    textureAtlas = textureAtlas,
                    onUpdate = { particle, customData ->
                        particle.centerY += customData.speedY * (deltaTimeNanos / 1_000_000_000f)
                        if (containerSize.height > 0f && particle.centerY > containerSize.height) {
                            particle.centerY -= containerSize.height
                            particle.centerX = Random.nextFloat() * containerSize.width
                        }
                    },
                )
                // Chained after particles() so containerSize is updated first and stars spawn
                // before the first draw.
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        state.clear()
                        state.spawn(StarCount) { particle, customData ->
                            val depth = 0.2f + Random.nextFloat() * 0.8f
                            particle.centerX = Random.nextFloat() * containerSize.width
                            particle.centerY = Random.nextFloat() * containerSize.height
                            customData.speedY = (2f + depth * 8f).dp.toPx()
                            val particleSize = (4f + depth * 7f).dp.toPx()
                            particle.width = particleSize
                            particle.height = particleSize
                            particle.alpha = 0.2f + depth * 0.8f
                        }
                    }
                }
    )
}

private class StarData {
    var speedY = 0f
}

/** Number of stars spawned to fill the screen on the first frame. */
private const val StarCount = 250
