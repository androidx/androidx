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

package androidx.compose.foundation.particles

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ParticlesStateTest {

    @Test
    fun particlesState_maxParticlesBelowMinimum_throws() {
        assertThrows(IllegalArgumentException::class.java) { ParticlesState(maxParticles = 0) }
        assertThrows(IllegalArgumentException::class.java) {
            ParticlesState(maxParticles = -1)
        }
    }

    @Test
    fun particlesState_beforeSpawn_hasEmptyBuffers() {
        val state = ParticlesState(maxParticles = Int.MAX_VALUE)

        assertEquals(0, state.particleFloatBuffer.size)
        assertEquals(0, state.particleIntBuffer.size)
        assertEquals(0, state.customDataBuffer.size)
        assertEquals(0, state.recycledCustomDataBuffer.size)
    }

    @Test
    fun spawn_withoutCustomData_keepsDataBuffersEmpty() {
        val state = ParticlesState(maxParticles = 10)

        state.spawn(5) { _, _ -> }

        assertEquals(10 * FloatsPerParticle, state.particleFloatBuffer.size)
        assertEquals(10 * IntsPerParticle, state.particleIntBuffer.size)
        assertEquals(0, state.customDataBuffer.size)
        assertEquals(0, state.recycledCustomDataBuffer.size)
    }

    @Test
    fun spawn_withCustomData_allocatesBuffersAndCallsCustomDataFactoryUpToCapacity() {
        class TestData {
            var velocityX = 0f
            var velocityY = 0f
            var bounceCount = 0
            var hasBounced = false
            var accentColor = Color.White
        }
        var createdCount = 0
        val maxParticles = 10
        val state =
            ParticlesState(maxParticles = maxParticles) {
                createdCount++
                TestData()
            }

        assertEquals(0, createdCount)
        state.spawn(1) { _, _ -> }

        assertEquals(maxParticles, createdCount)
        assertEquals(maxParticles * FloatsPerParticle, state.particleFloatBuffer.size)
        assertEquals(maxParticles * IntsPerParticle, state.particleIntBuffer.size)
        assertEquals(maxParticles, state.customDataBuffer.size)
        assertEquals(maxParticles, state.recycledCustomDataBuffer.size)
    }

    @Test
    fun spawn_growsBuffersThroughCapacityTiersUpToMaxParticles() {
        val state = ParticlesState(maxParticles = 16_384)
        assertEquals(0, state.particleFloatBuffer.size)
        assertEquals(0, state.particleIntBuffer.size)

        val expectedTiers =
            listOf(
                1 to 64,
                65 to 128,
                129 to 1024,
                1025 to 2048,
                2049 to 4096,
                4097 to 8192,
                8193 to 16384,
            )
        for ((targetActiveCount, expectedCapacity) in expectedTiers) {
            state.spawn(targetActiveCount - state.activeCount) { _, _ -> }
            assertEquals(expectedCapacity * FloatsPerParticle, state.particleFloatBuffer.size)
            assertEquals(expectedCapacity * IntsPerParticle, state.particleIntBuffer.size)
        }
    }

    @Test
    fun spawn_clampsBufferGrowthToMaxParticles() {
        val state = ParticlesState(maxParticles = 500)

        state.spawn(129) { _, _ -> }

        assertEquals(500 * FloatsPerParticle, state.particleFloatBuffer.size)
        assertEquals(500 * IntsPerParticle, state.particleIntBuffer.size)
    }

    @Test
    fun spawn_largeBatch_jumpsDirectlyToRequiredTier() {
        val state = ParticlesState(maxParticles = 16_384)
        state.spawn(500) { _, _ -> }
        assertEquals(1024 * FloatsPerParticle, state.particleFloatBuffer.size)
        assertEquals(1024 * IntsPerParticle, state.particleIntBuffer.size)

        val largeState = ParticlesState(maxParticles = 16_384)
        largeState.spawn(2000) { _, _ -> }
        assertEquals(2048 * FloatsPerParticle, largeState.particleFloatBuffer.size)
        assertEquals(2048 * IntsPerParticle, largeState.particleIntBuffer.size)
    }

    @Test
    fun particleBufferCapacity_aboveMaxPowerOfTwo_clampsToMaxParticlesWithoutOverflow() {
        val maxPowerOfTwo = 1 shl 30
        assertEquals(maxPowerOfTwo, particleBufferCapacity(maxPowerOfTwo, Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, particleBufferCapacity(maxPowerOfTwo + 1, Int.MAX_VALUE))
    }

    @Test
    fun spawn_exceedingMaxBufferSize_throws() {
        val state = ParticlesState(maxParticles = Int.MAX_VALUE)

        assertThrows(IllegalStateException::class.java) { state.spawn(Int.MAX_VALUE) { _, _ -> } }
    }

    @Test
    fun spawn_acrossBufferGrowth_preservesExistingParticlesAndData() {
        class TestData {
            var id = 0
            var speed = 0f
        }
        var createdCount = 0
        val state =
            ParticlesState(maxParticles = 2000) {
                createdCount++
                TestData()
            }

        // Grow across 0 -> 64 -> 128 -> 1024 while recording distinct values for every particle.
        var nextId = 0
        for (batchSize in listOf(50, 50, 100)) {
            state.spawn(batchSize) { particle, customData ->
                val particleId = nextId++
                customData.id = particleId
                customData.speed = particleId * 2.5f
                particle.centerX = particleId.toFloat()
            }
        }
        assertEquals(200, state.activeCount)
        assertEquals(1024 * FloatsPerParticle, state.particleFloatBuffer.size)
        assertEquals(1024 * IntsPerParticle, state.particleIntBuffer.size)
        assertEquals(1024, createdCount)

        var checkedIndex = 0
        state.update(16_000_000L) { particle, customData ->
            assertEquals(checkedIndex, customData.id)
            assertEquals(checkedIndex * 2.5f, customData.speed, 0f)
            assertEquals(checkedIndex.toFloat(), particle.centerX, 0f)
            checkedIndex++
        }
        assertEquals(200, checkedIndex)
    }

    @Test
    fun spawn_afterClearAndDeactivate_reusesCustomDataWithoutCallingCustomDataFactory() {
        class TestData {
            var tag = 0
        }
        var createdCount = 0
        val state =
            ParticlesState(maxParticles = 10) {
                createdCount++
                TestData()
            }

        val initialInstances = mutableSetOf<TestData>()
        state.spawn(10) { _, customData ->
            customData.tag = spawnIndex
            initialInstances.add(customData)
        }
        assertEquals(10, createdCount)
        assertEquals(10, initialInstances.size)

        // Deactivate even particles, respawn, then clear and respawn all.
        state.update(16_000_000L) { _, customData -> if (customData.tag % 2 == 0) deactivate() }
        assertEquals(5, state.activeCount)

        val respawnedInstances = mutableSetOf<TestData>()
        state.spawn(5) { _, customData -> respawnedInstances.add(customData) }
        assertEquals(10, createdCount)
        assertEquals(5, respawnedInstances.size)
        assertTrue(initialInstances.containsAll(respawnedInstances))

        state.clear()
        val afterClearInstances = mutableSetOf<TestData>()
        state.spawn(10) { _, customData -> afterClearInstances.add(customData) }
        assertEquals(10, createdCount)
        assertEquals(initialInstances, afterClearInstances)
    }

    @Test
    fun spawn_reentrantCallInCustomDataFactory_throws() {
        lateinit var state: ParticlesState<Any>
        state =
            ParticlesState(maxParticles = 4) {
                assertThrows(IllegalStateException::class.java) { state.spawn(1) { _, _ -> } }
                assertThrows(IllegalStateException::class.java) {
                    state.update(16_000_000L) { _, _ -> }
                }
                assertThrows(IllegalStateException::class.java) { state.clear() }
                Any()
            }

        state.spawn(1) { _, _ -> }
        assertEquals(1, state.activeCount)
    }

    @Test
    fun spawn_withinCapacity_incrementsActiveCountAndProvidesSpawnIndices() {
        val state = ParticlesState(maxParticles = 10)
        val observedIndices = mutableListOf<Int>()

        val spawned =
            state.spawn(5) { _, _ ->
                observedIndices.add(spawnIndex)
                assertEquals(5, spawnCount)
            }

        assertEquals(5, spawned)
        assertEquals(5, state.activeCount)
        assertEquals(listOf(0, 1, 2, 3, 4), observedIndices)
    }

    @Test
    fun spawn_exceedingRemainingCapacity_capsAtMaxParticles() {
        val state = ParticlesState(maxParticles = 5)
        assertEquals(3, state.spawn(3) { _, _ -> })
        assertEquals(3, state.activeCount)

        val observedIndices = mutableListOf<Int>()
        val spawned =
            state.spawn(10) { _, _ ->
                observedIndices.add(spawnIndex)
                assertEquals(2, spawnCount)
            }

        assertEquals(2, spawned)
        assertEquals(5, state.activeCount)
        assertEquals(listOf(0, 1), observedIndices)
    }

    @Test
    fun spawn_whenFull_returnsZeroWithoutInvokingBlock() {
        val state = ParticlesState(maxParticles = 5)
        state.spawn(5) { _, _ -> }

        var invokedWhenFull = false
        assertEquals(0, state.spawn(1) { _, _ -> invokedWhenFull = true })
        assertFalse(invokedWhenFull)
        assertEquals(5, state.activeCount)
    }

    @Test
    fun spawn_zeroCount_returnsZeroWithoutInvokingBlock() {
        val state = ParticlesState(maxParticles = 5)
        var invoked = false

        assertEquals(0, state.spawn(0) { _, _ -> invoked = true })
        assertFalse(invoked)
        assertEquals(0, state.activeCount)
    }

    @Test
    fun spawn_negativeCount_throws() {
        val state = ParticlesState(maxParticles = 5)

        assertThrows(IllegalArgumentException::class.java) { state.spawn(-1) { _, _ -> } }
    }

    @Test
    fun spawn_initializesBuiltInDefaultPropertyValues() {
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            assertEquals(0f, particle.centerX, 0f)
            assertEquals(0f, particle.centerY, 0f)
            assertEquals(0f, particle.width, 0f)
            assertEquals(0f, particle.height, 0f)
            assertEquals(0f, particle.rotationDegrees, 0f)
            assertEquals(1f, particle.alpha, 0f)
            assertEquals(0, particle.spriteIndex)
            assertEquals(Color.White, particle.color)
        }
    }

    @Test
    fun spawn_nonPowerOfTwoCount_initializesAllSlotsWithoutOverwritingExistingParticles() {
        val state = ParticlesState(maxParticles = 12)

        // Dirty all 12 slots first so stale values would show up if resetParticleSlots missed any.
        state.spawn(12) { particle, _ ->
            particle.centerX = -50f
            particle.alpha = 0.25f
            particle.spriteIndex = 99
            particle.color = Color.Red
        }
        state.clear()

        // Populate slots [0..2] with distinct values that must remain untouched.
        state.spawn(3) { particle, _ ->
            particle.centerX = 100f + spawnIndex
            particle.spriteIndex = spawnIndex + 1
        }

        // Spawn 7 particles into [3..9] (non-power-of-two batch: 1 -> 2 -> 4 -> +3).
        state.spawn(7) { _, _ -> }

        val observedCenterX = mutableListOf<Float>()
        val observedSprites = mutableListOf<Int>()
        val observedAlphas = mutableListOf<Float>()
        val observedColors = mutableListOf<Color>()

        state.update(16_000_000L) { particle, _ ->
            observedCenterX.add(particle.centerX)
            observedSprites.add(particle.spriteIndex)
            observedAlphas.add(particle.alpha)
            observedColors.add(particle.color)
        }

        assertEquals(10, observedCenterX.size)
        // First 3 particles retained their values.
        assertEquals(listOf(100f, 101f, 102f), observedCenterX.subList(0, 3))
        assertEquals(listOf(1, 2, 3), observedSprites.subList(0, 3))

        // Next 7 particles were initialized to built-in defaults (not stale dirty data).
        assertEquals(List(7) { 0f }, observedCenterX.subList(3, 10))
        assertEquals(List(7) { 0 }, observedSprites.subList(3, 10))
        assertEquals(List(7) { 1f }, observedAlphas.subList(3, 10))
        assertEquals(List(7) { Color.White }, observedColors.subList(3, 10))
    }

    @Test
    fun spawn_afterClear_resetsBuiltInPropertiesToDefaults() {
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.alpha = 0.3f
            particle.color = Color.Red
        }

        state.clear()

        state.spawn(1) { particle, _ ->
            assertEquals(0f, particle.centerX, 0f)
            assertEquals(1f, particle.alpha, 0f)
            assertEquals(Color.White, particle.color)
        }
    }

    @Test
    fun spawn_afterDeactivate_resetsBuiltInPropertiesToDefaults() {
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.alpha = 0.3f
            particle.color = Color.Red
        }

        state.update(16_000_000L) { _, _ -> deactivate() }
        assertEquals(0, state.activeCount)

        state.spawn(1) { particle, _ ->
            assertEquals(0f, particle.centerX, 0f)
            assertEquals(1f, particle.alpha, 0f)
            assertEquals(Color.White, particle.color)
        }
    }

    @Test
    fun spawn_nestedCalls_throws() {
        val state = ParticlesState(maxParticles = 5)

        state.spawn(1) { _, _ ->
            assertThrows(IllegalStateException::class.java) { state.spawn(1) { _, _ -> } }
            assertThrows(IllegalStateException::class.java) {
                state.update(16_000_000L) { _, _ -> }
            }
            assertThrows(IllegalStateException::class.java) { state.clear() }
        }
    }

    @Test
    fun spawn_particleAccessedOutsideCallback_throws() {
        val state = ParticlesState(maxParticles = 2)
        lateinit var capturedParticle: Particle

        state.spawn(1) { particle, _ -> capturedParticle = particle }

        assertThrows(IllegalStateException::class.java) { capturedParticle.centerX }
        assertThrows(IllegalStateException::class.java) { capturedParticle.centerX = 9f }
        assertThrows(IllegalStateException::class.java) { capturedParticle.spriteIndex }
        assertThrows(IllegalStateException::class.java) { capturedParticle.spriteIndex = 2 }
    }

    @Test
    fun update_negativeDeltaTime_throws() {
        val state = ParticlesState(maxParticles = 5)

        assertThrows(IllegalArgumentException::class.java) { state.update(-1L) { _, _ -> } }
        assertThrows(IllegalArgumentException::class.java) {
            state.update(Long.MIN_VALUE) { _, _ -> }
        }
    }

    @Test
    fun update_whenEmpty_doesNotInvokeUpdateBlock() {
        val state = ParticlesState(maxParticles = 5)
        var invoked = false

        state.update(16_000_000L) { _, _ -> invoked = true }

        assertFalse(invoked)
    }

    @Test
    fun update_modifiesParticleAndCustomDataProperties() {
        class TestData {
            var velocityX = 0f
            var stage = 0
            var hasBounced = false
            var trailColor = Color.White
        }
        val state = ParticlesState(maxParticles = 1, ::TestData)

        state.spawn(1) { particle, customData ->
            particle.centerX = 10f
            particle.centerY = 20f
            particle.width = 30f
            particle.height = 40f
            particle.rotationDegrees = 15f
            particle.alpha = 0.8f
            particle.spriteIndex = 1
            particle.color = Color.Red
            customData.velocityX = 100f
            customData.stage = 2
            customData.hasBounced = true
            customData.trailColor = Color.Green
        }

        state.update(500_000_000L) { particle, customData ->
            assertEquals(500_000_000L, deltaTimeNanos)
            assertEquals(10f, particle.centerX, 0f)
            assertEquals(20f, particle.centerY, 0f)
            assertEquals(30f, particle.width, 0f)
            assertEquals(40f, particle.height, 0f)
            assertEquals(15f, particle.rotationDegrees, 0f)
            assertEquals(0.8f, particle.alpha, 0f)
            assertEquals(1, particle.spriteIndex)
            assertEquals(Color.Red, particle.color)
            assertEquals(100f, customData.velocityX, 0f)
            assertEquals(2, customData.stage)
            assertTrue(customData.hasBounced)
            assertEquals(Color.Green, customData.trailColor)

            particle.centerX += customData.velocityX * (deltaTimeNanos / 1_000_000_000f)
            particle.centerY += 5f
            particle.width = 35f
            particle.height = 45f
            particle.rotationDegrees = 90f
            particle.alpha = 0.4f
            particle.spriteIndex = 2
            particle.color = Color.Blue
            customData.velocityX = 50f
            customData.stage = 4
            customData.hasBounced = false
            customData.trailColor = Color.Yellow
        }

        var verified = false
        state.update(250_000_000L) { particle, customData ->
            assertEquals(250_000_000L, deltaTimeNanos)
            assertEquals(60f, particle.centerX, 0f)
            assertEquals(25f, particle.centerY, 0f)
            assertEquals(35f, particle.width, 0f)
            assertEquals(45f, particle.height, 0f)
            assertEquals(90f, particle.rotationDegrees, 0f)
            assertEquals(0.4f, particle.alpha, 0f)
            assertEquals(2, particle.spriteIndex)
            assertEquals(Color.Blue, particle.color)
            assertEquals(50f, customData.velocityX, 0f)
            assertEquals(4, customData.stage)
            assertFalse(customData.hasBounced)
            assertEquals(Color.Yellow, customData.trailColor)
            verified = true
        }
        assertTrue(verified)
    }

    @Test
    fun update_deactivate_removesParticlesPreservingOrderAndCustomValues() {
        class TestData {
            var id = 0
            var speed = 0f
        }
        val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Cyan)
        val state = ParticlesState(maxParticles = 5, ::TestData)

        state.spawn(5) { particle, customData ->
            val i = spawnIndex
            customData.id = i
            customData.speed = (i + 1) * 10f
            particle.color = colors[i]
        }

        // Deactivate particles 0, 2, and 4; keep 1 and 3.
        state.update(16_000_000L) { _, customData ->
            if (customData.id % 2 == 0) {
                deactivate()
            }
        }

        assertEquals(2, state.activeCount)

        val remainingIds = mutableListOf<Int>()
        val remainingSpeeds = mutableListOf<Float>()
        val remainingColors = mutableListOf<Color>()
        state.update(16_000_000L) { particle, customData ->
            remainingIds.add(customData.id)
            remainingSpeeds.add(customData.speed)
            remainingColors.add(particle.color)
        }

        assertEquals(listOf(1, 3), remainingIds)
        assertEquals(listOf(20f, 40f), remainingSpeeds)
        assertEquals(listOf(Color.Green, Color.Yellow), remainingColors)
    }

    @Test
    fun update_deactivateConsecutiveParticles_movesSurvivingSlicesPreservingOrderAndValues() {
        class TestData {
            var id = 0
            var speed = 0f
        }
        val state = ParticlesState(maxParticles = 12, ::TestData)
        state.spawn(12) { particle, customData ->
            customData.id = spawnIndex
            customData.speed = spawnIndex * 10f
            particle.centerX = spawnIndex * 100f
        }

        // Leading gap (0, 1), single gap (5), adjacent gaps (7, 8), and trailing gap (11) leave
        // surviving slices [2..4] (overlapping shift to [0..2]), [6], and [9..10].
        val deactivatedIds = setOf(0, 1, 5, 7, 8, 11)
        state.update(16_000_000L) { _, customData ->
            if (customData.id in deactivatedIds) deactivate()
        }
        assertEquals(6, state.activeCount)

        // Unshifted leading slice [2, 3], middle gap (4), and shifted trailing slice [6, 9, 10].
        state.update(16_000_000L) { _, customData -> if (customData.id == 4) deactivate() }
        assertEquals(5, state.activeCount)

        val remainingIds = mutableListOf<Int>()
        state.update(16_000_000L) { particle, customData ->
            remainingIds.add(customData.id)
            assertEquals(customData.id * 10f, customData.speed, 0f)
            assertEquals(customData.id * 100f, particle.centerX, 0f)
        }
        assertEquals(listOf(2, 3, 6, 9, 10), remainingIds)
    }

    @Test
    fun update_whenBlockThrowsAfterDeactivation_preservesDistinctPooledInstances() {
        class TestData {
            var id = 0
        }
        val state = ParticlesState(maxParticles = 5, ::TestData)
        val allInstances = mutableSetOf<TestData>()
        state.spawn(5) { particle, customData ->
            particle.centerX = spawnIndex * 10f
            customData.id = spawnIndex
            allInstances.add(customData)
        }

        // Deactivate 0 and 2 (triggering slice copy of 1 -> 0), then throw on 3.
        assertThrows(RuntimeException::class.java) {
            state.update(16_000_000L) { _, customData ->
                when (customData.id) {
                    0,
                    2 -> deactivate()
                    3 -> throw RuntimeException("boom")
                }
            }
        }

        // Surviving and unvisited particles remain active and aligned across buffers; all 5
        // distinct pooled instances stay in customDataBuffer and recycledCustomDataBuffer is clear.
        assertEquals(3, state.activeCount)
        val bufferInstances = (0 until 5).map { state.customDataBuffer[it] as TestData }.toSet()
        assertEquals(allInstances, bufferInstances)
        for (i in 0 until state.recycledCustomDataBuffer.size) {
            assertNull(state.recycledCustomDataBuffer[i])
        }

        val remainingIds = mutableListOf<Int>()
        state.update(16_000_000L) { particle, customData ->
            remainingIds.add(customData.id)
            assertEquals(customData.id * 10f, particle.centerX, 0f)
        }
        assertEquals(listOf(1, 3, 4), remainingIds)
    }

    @Test
    fun update_nestedCalls_throws() {
        val state = ParticlesState(maxParticles = 5)
        state.spawn(1) { _, _ -> }

        state.update(16_000_000L) { _, _ ->
            assertThrows(IllegalStateException::class.java) { state.spawn(1) { _, _ -> } }
            assertThrows(IllegalStateException::class.java) {
                state.update(16_000_000L) { _, _ -> }
            }
            assertThrows(IllegalStateException::class.java) { state.clear() }
        }
    }

    @Test
    fun update_particleAccessedOutsideCallback_throws() {
        val state = ParticlesState(maxParticles = 2)
        state.spawn(1) { _, _ -> }
        lateinit var capturedParticle: Particle

        state.update(16_000_000L) { particle, _ -> capturedParticle = particle }

        assertThrows(IllegalStateException::class.java) { capturedParticle.centerY }
        assertThrows(IllegalStateException::class.java) { capturedParticle.color = Color.Red }
        assertThrows(IllegalStateException::class.java) { capturedParticle.spriteIndex }
        assertThrows(IllegalStateException::class.java) { capturedParticle.spriteIndex = 2 }
    }

    @Test
    fun update_deactivateCalledOutsideCallback_throws() {
        val state = ParticlesState(maxParticles = 2)
        state.spawn(1) { _, _ -> }
        lateinit var capturedScope: ParticleUpdateScope

        state.update(16_000_000L) { _, _ -> capturedScope = this }

        assertThrows(IllegalStateException::class.java) { capturedScope.deactivate() }
    }

    @Test
    fun clear_resetsActiveCountToZero() {
        val state = ParticlesState(maxParticles = 5)
        state.spawn(4) { _, _ -> }
        assertEquals(4, state.activeCount)

        state.clear()

        assertEquals(0, state.activeCount)
    }

    @Test
    fun particle_colorProperty_convertsNonSrgbColorsToSrgb() {
        val displayP3Red = Color(1f, 0f, 0f, 1f, ColorSpaces.DisplayP3)
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.color = displayP3Red
            assertEquals(Color(displayP3Red.toArgb()), particle.color)
        }
    }

    @Test
    fun scopes_whenUnattached_useDefaultHostValues() {
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { _, _ ->
            assertEquals(Size.Zero, containerSize)
            assertEquals(1f, density, 0f)
            assertEquals(1f, fontScale, 0f)
            assertEquals(24f, 24.dp.toPx(), 0f)
            assertEquals(16f, 16.sp.toPx(), 0f)
        }

        state.update(16_000_000L) { _, _ ->
            assertEquals(Size.Zero, containerSize)
            assertEquals(1f, density, 0f)
            assertEquals(1f, fontScale, 0f)
            assertEquals(24f, 24.dp.toPx(), 0f)
            assertEquals(16f, 16.sp.toPx(), 0f)
        }
    }
}
