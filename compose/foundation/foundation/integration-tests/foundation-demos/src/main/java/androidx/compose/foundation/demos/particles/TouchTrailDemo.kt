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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.particles
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.random.Random

/** Demonstrates interactive pointer-driven emission without recomposition. */
@Composable
fun TouchTrailDemo() {
    val state = remember { ParticlesState(maxParticles = 2000, ::TrailData) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "⭐", size = DpSize(48.dp, 48.dp))
        }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(Color.Black)
                .pointerInput(state) {
                    val spacingPx = 8.dp.toPx()
                    detectDragGestures { change, dragAmount ->
                        val currentPosition = change.position
                        val previousPosition = currentPosition - dragAmount
                        change.consume()
                        val requestedCount =
                            (dragAmount.getDistance() / spacingPx).toInt().coerceIn(1, 20)
                        state.spawn(requestedCount) { particle, customData ->
                            val fraction = (spawnIndex + 1).toFloat() / spawnCount
                            particle.centerX = lerp(previousPosition.x, currentPosition.x, fraction)
                            particle.centerY = lerp(previousPosition.y, currentPosition.y, fraction)
                            customData.velocityX = ((Random.nextFloat() - 0.5f) * 52f).dp.toPx()
                            customData.velocityY = ((Random.nextFloat() - 0.5f) * 52f).dp.toPx()
                            customData.lifetime = TrailLifetimeSeconds
                            val particleSize = 14.dp.toPx()
                            particle.width = particleSize
                            particle.height = particleSize
                        }
                    }
                }
                .particles(
                    state = state,
                    textureAtlas = textureAtlas,
                    blendMode = BlendMode.Plus,
                    onUpdate = { particle, customData ->
                        val dt = deltaTimeNanos / 1_000_000_000f
                        val remainingLifetime = customData.lifetime - dt
                        if (remainingLifetime <= 0f) {
                            deactivate()
                        } else {
                            customData.lifetime = remainingLifetime
                            particle.centerX += customData.velocityX * dt
                            particle.centerY += customData.velocityY * dt
                            particle.alpha =
                                (remainingLifetime / TrailLifetimeSeconds).coerceIn(0f, 1f)
                        }
                    },
                ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            text = "Drag anywhere to emit trail",
            color = Color.White,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

private class TrailData {
    var velocityX = 0f
    var velocityY = 0f
    var lifetime = 0f
}

/** Lifetime of each trail particle, in seconds; particles fade out over this duration. */
private const val TrailLifetimeSeconds = 0.8f
