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

package androidx.compose.foundation.benchmark

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.particles.Particle
import androidx.compose.foundation.particles.ParticleSpawnScope
import androidx.compose.foundation.particles.ParticleUpdateScope
import androidx.compose.foundation.particles.ParticlesState
import androidx.compose.foundation.particles.drawParticles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.testutils.LayeredComposeTestCase
import androidx.compose.testutils.ToggleableTestCase
import androidx.compose.testutils.benchmark.ComposeBenchmarkRule
import androidx.compose.testutils.benchmark.toggleStateBenchmarkDraw
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.unit.IntRect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class ParticlesBenchmark {

    @get:Rule val benchmarkRule = ComposeBenchmarkRule()

    @Test
    fun spawn() {
        val state =
            ParticlesState(
                maxParticles = ParticleCount,
                customDataFactory = ::ParticleData,
            )
        val onSpawn: ParticleSpawnScope.(Particle, ParticleData) -> Unit = { particle, customData ->
            initializeParticle(
                particle,
                customData,
                spawnIndex,
                remainingFrames = 100f,
            )
        }

        benchmarkRule.measureRepeated {
            runWithMeasurementDisabled { state.clear() }
            state.spawn(ParticleCount, onSpawn)
        }
    }

    @Test
    fun update() {
        val state =
            ParticlesState(
                    maxParticles = ParticleCount,
                    customDataFactory = ::ParticleData,
                )
                .apply {
                    spawn(ParticleCount) { particle, customData ->
                        initializeParticle(
                            particle,
                            customData,
                            spawnIndex,
                            remainingFrames = Float.POSITIVE_INFINITY,
                        )
                    }
                }
        val onUpdate = createUpdateBlock()

        benchmarkRule.measureRepeated { state.update(FrameDeltaTimeNanos, onUpdate) }
    }

    @Test
    fun update_withDeactivationAndSpawn() {
        val spawnCount = 80
        val maxLifetimeFrames = 140
        val state =
            ParticlesState(
                maxParticles = ParticleCount,
                customDataFactory = ::ParticleData,
            )
        val onUpdate = createUpdateBlock()
        val onSpawn: ParticleSpawnScope.(Particle, ParticleData) -> Unit = { particle, customData ->
            // Assign strictly decreasing lifetimes in 140..101 and 99..60 (sum = 8,000) so every
            // frame deactivates 1 particle from each of 80 historical batches with survivors
            // between them.
            val lifetime =
                (if (spawnIndex < spawnCount / 2) maxLifetimeFrames - spawnIndex
                    else maxLifetimeFrames - 1 - spawnIndex)
                    .toFloat()
            initializeParticle(particle, customData, spawnIndex, remainingFrames = lifetime)
        }

        // Advance until the buffer reaches exact steady state: ParticleCount active particles
        // with spawnCount non-adjacent particles deactivating every frame.
        repeat(maxLifetimeFrames) {
            state.update(FrameDeltaTimeNanos, onUpdate)
            val spawned = state.spawn(spawnCount, onSpawn)
            check(spawned == spawnCount) {
                "Expected $spawnCount spawned during warmup, but got $spawned"
            }
        }
        check(state.activeCount == ParticleCount) {
            "Expected steady-state activeCount=$ParticleCount, but was ${state.activeCount}"
        }

        benchmarkRule.measureRepeated {
            state.update(FrameDeltaTimeNanos, onUpdate)
            state.spawn(spawnCount, onSpawn)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun drawParticles() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { DrawParticlesTestCase() },
            toggleCausesRecompose = false,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun drawParticles_unrotated() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { UnrotatedDrawParticlesTestCase() },
            toggleCausesRecompose = false,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test
    fun drawParticles_cachedMesh() {
        benchmarkRule.toggleStateBenchmarkDraw(
            { CachedMeshDrawParticlesTestCase() },
            toggleCausesRecompose = false,
        )
    }
}

/**
 * Draws [ParticleCount] particles with [drawParticles]. Each toggle steps [state] in place so the
 * mesh rebuilds and draw is invalidated with particles remaining within bounds.
 */
private class DrawParticlesTestCase : LayeredComposeTestCase(), ToggleableTestCase {
    private val state =
        ParticlesState(maxParticles = ParticleCount).apply {
            spawn(ParticleCount) { particle, _ -> initializeParticle(particle, spawnIndex) }
        }
    private val textureAtlas = createTextureAtlas()

    @Composable
    override fun MeasuredContent() {
        Canvas(Modifier.fillMaxSize()) { drawParticles(state, textureAtlas) }
    }

    override fun toggleState() {
        state.update(FrameDeltaTimeNanos) { particle, _ ->
            val nextRotation = particle.rotationDegrees + 1f
            particle.rotationDegrees =
                if (nextRotation >= 360f) nextRotation - 360f else nextRotation
        }
    }
}

/**
 * Draws [ParticleCount] unrotated particles with [drawParticles], exercising the axis-aligned
 * vertex fast path (`rotationDegrees == 0f`). Each toggle steps [state] in place so the mesh
 * rebuilds and draw is invalidated with particles remaining within bounds.
 */
private class UnrotatedDrawParticlesTestCase : LayeredComposeTestCase(), ToggleableTestCase {
    private val state =
        ParticlesState(maxParticles = ParticleCount).apply {
            spawn(ParticleCount) { particle, _ ->
                initializeParticle(particle, spawnIndex, rotationDegrees = 0f)
            }
        }
    private val textureAtlas = createTextureAtlas()

    @Composable
    override fun MeasuredContent() {
        Canvas(Modifier.fillMaxSize()) { drawParticles(state, textureAtlas) }
    }

    override fun toggleState() {
        state.update(FrameDeltaTimeNanos) { particle, _ ->
            val nextX = particle.centerX + 1f
            particle.centerX = if (nextX >= 1000f) nextX - 1000f else nextX
        }
    }
}

/**
 * Draws [ParticleCount] particles with [drawParticles] when another draw operation invalidates the
 * canvas without mutating [state], exercising the cached-mesh fast path.
 */
private class CachedMeshDrawParticlesTestCase : LayeredComposeTestCase(), ToggleableTestCase {
    private val state =
        ParticlesState(maxParticles = ParticleCount).apply {
            spawn(ParticleCount) { particle, _ -> initializeParticle(particle, spawnIndex) }
        }
    private val textureAtlas = createTextureAtlas()
    private val backgroundColor = mutableStateOf(Color.Black)

    @Composable
    override fun MeasuredContent() {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(backgroundColor.value)
            drawParticles(state, textureAtlas)
        }
    }

    override fun toggleState() {
        backgroundColor.value =
            if (backgroundColor.value == Color.Black) Color.DarkGray else Color.Black
    }
}

private fun createTextureAtlas(): TextureAtlas =
    TextureAtlas(ImageBitmap(64, 64), listOf(IntRect(0, 0, 64, 64)))

private class ParticleData {
    var velocityX = 0f
    var velocityY = 0f
    var angularVelocity = 0f
    var remainingFrames = 0f
}

private fun initializeParticle(particle: Particle, spawnIndex: Int) {
    initializeParticle(particle, spawnIndex, rotationDegrees = (spawnIndex % 360).toFloat())
}

private fun initializeParticle(particle: Particle, spawnIndex: Int, rotationDegrees: Float) {
    particle.centerX = (spawnIndex % 100) * 10f
    particle.centerY = (spawnIndex / 100) * 10f
    particle.width = 24f
    particle.height = 24f
    particle.rotationDegrees = rotationDegrees
    particle.alpha = 0.8f
    particle.color = Color.Red
}

private fun initializeParticle(
    particle: Particle,
    customData: ParticleData,
    spawnIndex: Int,
    remainingFrames: Float,
) {
    initializeParticle(particle, spawnIndex)
    customData.velocityX = 120f
    customData.velocityY = 240f
    customData.angularVelocity = 90f
    customData.remainingFrames = remainingFrames
}

private fun createUpdateBlock(): ParticleUpdateScope.(Particle, ParticleData) -> Unit =
    { particle, customData ->
        val nextRemainingFrames = customData.remainingFrames - 1f
        if (nextRemainingFrames <= 0f) {
            deactivate()
        } else {
            customData.remainingFrames = nextRemainingFrames
            val dt = deltaTimeNanos / 1_000_000_000f
            customData.velocityY += 980f * dt
            particle.centerX += customData.velocityX * dt
            particle.centerY += customData.velocityY * dt
            particle.rotationDegrees += customData.angularVelocity * dt
        }
    }

private const val ParticleCount = 8_000
private const val FrameDeltaTimeNanos = 1_000_000_000L / 120L
