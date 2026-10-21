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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.rememberTextureAtlas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Demonstrates chained sub-emitter spawning from a rocket state into a spark state. */
@Composable
fun FireworksDemo() {
    val rocketState = remember { ParticlesState(maxParticles = 64, ::RocketData) }
    val sparkState = remember { ParticlesState(maxParticles = 2000, ::SparkData) }
    val textureAtlas = rememberTextureAtlas {
        addSprite { drawCircle(Color.White, radius = size.minDimension / 2f) }
        addSprite {
            val strokeWidth = size.height * 0.2f
            val capRadius = strokeWidth / 2f
            drawLine(
                color = Color.White,
                start = Offset(capRadius, size.height / 2f),
                end = Offset(size.width - capRadius, size.height / 2f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(Color.Black)
                .pointerInput(rocketState) {
                    detectTapGestures { tapOffset ->
                        rocketState.spawn(4) { rocket, customData ->
                            rocket.centerX = tapOffset.x
                            rocket.centerY = containerSize.height
                            customData.velocityX = ((Random.nextFloat() - 0.5f) * 200f).dp.toPx()
                            customData.velocityY = -(400f + Random.nextFloat() * 150f).dp.toPx()
                            customData.lifetime = 1.1f + Random.nextFloat() * 0.4f
                            val rocketSize = 8.dp.toPx()
                            rocket.width = rocketSize
                            rocket.height = rocketSize
                            rocket.color = Color.White
                            rocket.spriteIndex = 0
                        }
                    }
                }
                .particles(
                    state = rocketState,
                    textureAtlas = textureAtlas,
                    blendMode = BlendMode.Plus,
                    onUpdate = { rocket, customData ->
                        val dt = deltaTimeNanos / 1_000_000_000f
                        val remainingLifetime = customData.lifetime - dt
                        val nextVelocityY = customData.velocityY + 165.dp.toPx() * dt
                        customData.velocityY = nextVelocityY
                        rocket.centerX += customData.velocityX * dt
                        rocket.centerY += nextVelocityY * dt

                        if (remainingLifetime <= 0f || nextVelocityY >= 0f) {
                            val burstColor =
                                if (Random.nextBoolean()) {
                                    Color.Red
                                } else {
                                    Color.Yellow
                                }
                            deactivate()
                            sparkState.spawn(60) { spark, sparkData ->
                                spark.centerX = rocket.centerX
                                spark.centerY = rocket.centerY
                                val angle = Random.nextFloat() * 2f * PI.toFloat()
                                val speed = (22f + Random.nextFloat() * 100f).dp.toPx()
                                sparkData.velocityX = cos(angle) * speed
                                sparkData.velocityY = sin(angle) * speed
                                sparkData.lifetime = 1f + Random.nextFloat() * 0.5f
                                val sparkSize = 5.dp.toPx()
                                spark.width = sparkSize
                                spark.height = sparkSize
                                spark.rotationDegrees = angle * (180f / PI.toFloat())
                                spark.color = burstColor
                                spark.spriteIndex = 1
                            }
                        } else {
                            customData.lifetime = remainingLifetime
                        }
                    },
                )
                .particles(
                    state = sparkState,
                    textureAtlas = textureAtlas,
                    blendMode = BlendMode.Plus,
                    onUpdate = { spark, customData ->
                        val dt = deltaTimeNanos / 1_000_000_000f
                        val remainingLifetime = customData.lifetime - dt
                        if (remainingLifetime <= 0f) {
                            deactivate()
                        } else {
                            customData.lifetime = remainingLifetime
                            val damping = 1f - 1.5f * dt
                            val nextVelocityX = customData.velocityX * damping
                            val nextVelocityY = customData.velocityY * damping
                            customData.velocityX = nextVelocityX
                            customData.velocityY = nextVelocityY
                            spark.centerX += nextVelocityX * dt
                            spark.centerY += nextVelocityY * dt
                            spark.alpha = remainingLifetime.coerceIn(0f, 1f)
                        }
                    },
                ),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            text = "Tap anywhere to launch a firework",
            color = Color.White,
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

private class RocketData {
    var velocityX = 0f
    var velocityY = 0f
    var lifetime = 0f
}

private class SparkData {
    var velocityX = 0f
    var velocityY = 0f
    var lifetime = 0f
}
