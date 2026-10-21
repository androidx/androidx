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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.particles.ParticleEmitter
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.drawParticles
import androidx.compose.foundation.particles.simulateParticles
import androidx.compose.material.Slider
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Demonstrates continuous rate-based emission using [ParticleEmitter] and drawing behind content
 * with [Modifier.simulateParticles] and [drawParticles].
 */
@Composable
fun SnowfallDemo() {
    val state = remember { ParticlesState(maxParticles = 1500, ::SnowflakeData) }
    val textureAtlas = rememberTextureAtlas {
        addSprite { drawCircle(Color.White, radius = size.minDimension / 2f) }
    }

    var particlesPerSecond by remember { mutableFloatStateOf(20f) }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(Color.Black)
                .simulateParticles(
                    state = state,
                    emitter =
                        ParticleEmitter(particlesPerSecond = particlesPerSecond) {
                            particle,
                            customData ->
                            val depth = 0.3f + Random.nextFloat() * 0.7f
                            particle.centerX = Random.nextFloat() * containerSize.width
                            particle.centerY = -8.dp.toPx()
                            customData.speedY = (30f + depth * 65f).dp.toPx()
                            customData.phase = Random.nextFloat() * 2f * PI.toFloat()
                            val particleSize = (3f + depth * 7f).dp.toPx()
                            particle.width = particleSize
                            particle.height = particleSize
                            particle.alpha = 0.3f + depth * 0.7f
                        },
                    onUpdate = { particle, customData ->
                        val dt = deltaTimeNanos / 1_000_000_000f
                        particle.centerY += customData.speedY * dt
                        particle.centerX +=
                            sin(customData.phase + particle.centerY / 24.dp.toPx()) *
                                11.dp.toPx() *
                                dt
                        if (
                            containerSize.height > 0f &&
                                particle.centerY > containerSize.height + 8.dp.toPx()
                        ) {
                            deactivate()
                        }
                    },
                )
                .drawBehind { drawParticles(state = state, textureAtlas = textureAtlas) }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = "Particles per second: ${particlesPerSecond.toInt()}",
                color = Color.White,
            )
            Slider(
                value = particlesPerSecond,
                onValueChange = { particlesPerSecond = it },
                valueRange = 0f..100f,
            )
        }
    }
}

private class SnowflakeData {
    var speedY = 0f
    var phase = 0f
}
