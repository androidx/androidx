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

package androidx.compose.foundation.samples

import androidx.annotation.Sampled
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.particles.ParticleEmitter
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.drawParticles
import androidx.compose.foundation.particles.particles
import androidx.compose.foundation.particles.simulateParticles
import androidx.compose.material3.Button
import androidx.compose.material3.Text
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
import kotlin.random.Random

@Sampled
@Composable
fun ParticlesSample() {
    class ConfettiData {
        var velocityX = 0f
        var velocityY = 0f
    }
    val state = remember { ParticlesState(maxParticles = 200, customDataFactory = ::ConfettiData) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "🎉", size = DpSize(48.dp, 48.dp))
        }

    Box(
        modifier =
            Modifier.fillMaxSize().particles(state = state, textureAtlas = textureAtlas) {
                particle,
                customData ->
                val dt = deltaTimeNanos / 1_000_000_000f
                customData.velocityY += 400.dp.toPx() * dt
                particle.centerX += customData.velocityX * dt
                particle.centerY += customData.velocityY * dt
                if (
                    particle.centerX !in 0f..containerSize.width ||
                        particle.centerY > containerSize.height
                ) {
                    deactivate()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Button(
            onClick = {
                state.spawn(20) { particle, customData ->
                    particle.centerX = containerSize.width * 0.5f
                    particle.centerY = containerSize.height * 0.5f
                    val sizePx = 24.dp.toPx()
                    particle.width = sizePx
                    particle.height = sizePx
                    customData.velocityX = ((Random.nextFloat() - 0.5f) * 300f).dp.toPx()
                    customData.velocityY = -(150f + Random.nextFloat() * 200f).dp.toPx()
                }
            }
        ) {
            Text("Celebrate")
        }
    }
}

@Sampled
@Composable
fun ParticleEmitterSample() {
    val state = remember { ParticlesState(maxParticles = 200) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "❄️", size = DpSize(48.dp, 48.dp))
        }

    Box(
        Modifier.fillMaxSize().particles(
            state = state,
            textureAtlas = textureAtlas,
            emitter =
                ParticleEmitter(particlesPerSecond = 15f) { particle, _ ->
                    val sizePx = 18.dp.toPx()
                    particle.centerX = Random.nextFloat() * containerSize.width
                    particle.centerY = -sizePx / 2f
                    particle.width = sizePx
                    particle.height = sizePx
                },
        ) { particle, _ ->
            particle.centerY += 100.dp.toPx() * (deltaTimeNanos / 1_000_000_000f)
            if (particle.centerY > containerSize.height + particle.height / 2f) deactivate()
        }
    )
}

@Sampled
@Composable
fun SimulateParticlesSample() {
    val state = remember { ParticlesState(maxParticles = 200) }
    val textMeasurer = rememberTextMeasurer()
    val textureAtlas =
        rememberTextureAtlas(textMeasurer) {
            addText(textMeasurer, "❄️", size = DpSize(48.dp, 48.dp))
        }

    Canvas(
        Modifier.fillMaxSize().simulateParticles(
            state = state,
            emitter =
                ParticleEmitter(particlesPerSecond = 15f) { particle, _ ->
                    val sizePx = 18.dp.toPx()
                    particle.centerX = Random.nextFloat() * containerSize.width
                    particle.centerY = -sizePx / 2f
                    particle.width = sizePx
                    particle.height = sizePx
                },
        ) { particle, _ ->
            particle.centerY += 100.dp.toPx() * (deltaTimeNanos / 1_000_000_000f)
            if (particle.centerY > containerSize.height + particle.height / 2f) deactivate()
        }
    ) {
        drawRect(Color(0xFF0D1B2A))
        drawParticles(state = state, textureAtlas = textureAtlas)
        drawCircle(color = Color.White, radius = 48.dp.toPx())
    }
}
