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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.particles
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Demonstrates a one-shot burst that wakes on [ParticlesState.spawn] and sleeps when idle. */
@Composable
fun HeartBurstDemo() {
    val state = remember { ParticlesState(maxParticles = 500, ::HeartData) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "❤️", size = DpSize(48.dp, 48.dp))
        }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .particles(
                    state = state,
                    textureAtlas = textureAtlas,
                    onUpdate = { particle, customData ->
                        val dt = deltaTimeNanos / 1_000_000_000f
                        val remainingLifetime = customData.lifetime - dt
                        if (remainingLifetime <= 0f) {
                            deactivate()
                        } else {
                            customData.lifetime = remainingLifetime
                            val nextVelocityY = customData.velocityY + 165.dp.toPx() * dt
                            customData.velocityY = nextVelocityY
                            particle.centerX += customData.velocityX * dt
                            particle.centerY += nextVelocityY * dt
                            particle.alpha = (remainingLifetime / 1.5f).coerceIn(0f, 1f)
                        }
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(
            onClick = {
                state.spawn(40) { particle, customData ->
                    particle.centerX = containerSize.width * 0.5f
                    particle.centerY = containerSize.height * 0.5f
                    val angle = (-Random.nextFloat() * PI * 0.7 - PI * 0.15).toFloat()
                    val speed = (90f + Random.nextFloat() * 165f).dp.toPx()
                    customData.velocityX = cos(angle) * speed
                    customData.velocityY = sin(angle) * speed
                    customData.lifetime = 1.2f + Random.nextFloat() * 0.6f
                    val particleSize = (15f + Random.nextFloat() * 9f).dp.toPx()
                    particle.width = particleSize
                    particle.height = particleSize
                    particle.spriteIndex = 0
                }
            }
        ) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = "Heart Burst",
                tint = Color(0xFFE91E63),
                modifier = Modifier.size(48.dp),
            )
        }
    }
}

private class HeartData {
    var velocityX = 0f
    var velocityY = 0f
    var lifetime = 0f
}
