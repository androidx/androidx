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

import androidx.annotation.IntRange
import androidx.annotation.VisibleForTesting
import androidx.collection.mutableObjectListOf
import androidx.compose.foundation.internal.checkPrecondition
import androidx.compose.foundation.internal.requirePrecondition
import androidx.compose.foundation.lazy.layout.ObservableScopeInvalidator
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.FrequentlyChangingValue
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.min

/**
 * Creates a [ParticlesState] with only the built-in [Particle] properties.
 *
 * [remember][androidx.compose.runtime.remember] the returned state in composition so particles
 * persist across recompositions.
 *
 * @sample androidx.compose.foundation.samples.ParticleEmitterSample
 * @param maxParticles maximum number of particles that can be active at a time (`>= 1`)
 * @return new [ParticlesState]
 * @throws IllegalArgumentException if [maxParticles] is less than `1`
 */
@RememberInComposition
public fun ParticlesState(@IntRange(from = 1) maxParticles: Int): ParticlesState<Unit> =
    ParticlesState(maxParticles, UnitCustomDataFactory)

/**
 * Manages the state and simulation of active particles.
 *
 * Spawn particles with [spawn], remove them all with [clear], and observe [activeCount].
 * [Modifier.particles] and [Modifier.simulateParticles] advance the simulation every frame; call
 * [update] directly only when driving the simulation without either modifier.
 *
 * [remember][androidx.compose.runtime.remember] this state in composition so particles persist
 * across recompositions.
 *
 * Custom per-particle data instances created by [customDataFactory] are retained for the lifetime
 * of this state and reused across spawns to avoid per-frame allocations. Use a mutable class for
 * `T`, initialize all of its fields in [spawn] or [ParticleEmitter.onSpawn] so values from
 * previously deactivated particles do not carry over, and avoid storing large objects in `T` since
 * inactive instances stay in memory while this state is alive.
 *
 * Note: `ParticlesState` is not thread-safe. Call [spawn], [clear], and [update] only on the UI
 * thread; calling them from another thread while [Modifier.particles] or [drawParticles] runs can
 * corrupt active particles.
 *
 * @sample androidx.compose.foundation.samples.ParticlesSample
 * @param T mutable custom per-particle data type
 * @param maxParticles maximum number of particles that can be active at a time (`>= 1`)
 * @param customDataFactory creates the custom data for one particle; must return a new mutable
 *   instance on every call. Instances are retained and reused across spawns
 * @throws IllegalArgumentException if [maxParticles] is less than `1`
 */
@Stable
public class ParticlesState<T>
@RememberInComposition
public constructor(
    @IntRange(from = 1) public val maxParticles: Int,
    private val customDataFactory: () -> T,
) {
    init {
        requirePrecondition(maxParticles >= 1) { "maxParticles ($maxParticles) must be >= 1" }
    }

    /**
     * Number of currently active particles, from `0` to [maxParticles].
     *
     * Observable property updated as particles spawn and deactivate. Reading it directly in
     * composition causes recomposition on every count change; wrap threshold checks (such as
     * `state.activeCount > 0`) in [androidx.compose.runtime.derivedStateOf] to recompose only when
     * the derived value changes, or observe changes via [androidx.compose.runtime.snapshotFlow].
     */
    @get:FrequentlyChangingValue
    public var activeCount: Int by mutableIntStateOf(0)
        private set

    /**
     * Measured size of the [Modifier.particles] or [Modifier.simulateParticles] host layout in
     * pixels.
     *
     * Returns [Size.Zero] when not attached or before measurement.
     */
    public var containerSize: Size by mutableStateOf(Size.Zero)
        private set

    internal var particleFloatBuffer: FloatArray = EmptyFloatArray
        private set

    internal var particleIntBuffer: IntArray = EmptyIntArray
        private set

    @VisibleForTesting
    internal var customDataBuffer: Array<Any?> = EmptyAnyArray
        private set

    @VisibleForTesting
    internal var recycledCustomDataBuffer: Array<Any?> = EmptyAnyArray
        private set

    private var _mesh: ParticleMesh? = null
    internal val mesh: ParticleMesh
        get() = _mesh ?: ParticleMesh(maxParticles).also { _mesh = it }

    internal val isMotionEnabled: Boolean
        get() = attachedNodes.lastOrNull()?.isMotionEnabled ?: true

    private val hasCustomData: Boolean = customDataFactory !== UnitCustomDataFactory
    private var particleCapacity: Int = 0

    private val particle: Particle = Particle()
    private val particleSpawnScope = ParticleSpawnScope()
    private val particleUpdateScope = ParticleUpdateScope()
    private var isSpawning = false
    private var isUpdating = false

    private val attachedNodes = mutableObjectListOf<SimulateParticlesNode<*>>()

    /**
     * Invalidates standalone [drawParticles] callers whenever particle data changes, including
     * frames where [activeCount] stays the same. Set on each [drawParticles] call and reset on the
     * next [invalidateDraw] so [Modifier.particles] avoids writing snapshot state when no
     * standalone [drawParticles] scope is observing.
     */
    private val drawScopeInvalidator = ObservableScopeInvalidator()
    private var isDrawScopeObserved = false

    /**
     * Spawns up to [particleCount] particles and initializes each one with [block].
     *
     * Adds new particles to the currently active ones without replacing them; call [clear] first to
     * replace existing particles. Spawns only up to the remaining capacity ([maxParticles] minus
     * [activeCount]).
     *
     * Not thread-safe; call only on the UI thread.
     *
     * @param particleCount maximum number of particles to spawn
     * @param block initializes each newly spawned [Particle] and its custom data within
     *   [ParticleSpawnScope]. Custom data instances are reused across spawns and keep values from
     *   previous particles, so initialize every field and do not store references to them outside
     *   [block]
     * @return number of particles spawned (`0` if at [maxParticles] capacity)
     * @throws IllegalArgumentException if [particleCount] is negative
     * @throws IllegalStateException if called inside a `spawn` or [update] callback
     */
    @Suppress("UNCHECKED_CAST")
    public fun spawn(
        @IntRange(from = 0) particleCount: Int,
        block: ParticleSpawnScope.(particle: Particle, customData: T) -> Unit,
    ): Int {
        requirePrecondition(particleCount >= 0) {
            "particleCount ($particleCount) must be >= 0"
        }
        checkNotSpawningOrUpdating("spawn")
        val currentActiveCount = activeCount
        val availableCapacity = maxParticles - currentActiveCount
        val particlesToSpawn = min(particleCount, availableCapacity)
        if (particlesToSpawn == 0) return 0

        isSpawning = true
        try {
            val requiredCapacity = currentActiveCount + particlesToSpawn
            if (requiredCapacity > particleCapacity) {
                growParticleBuffers(requiredCapacity, currentActiveCount)
            }
            resetParticleSlots(startIndex = currentActiveCount, particleCount = particlesToSpawn)

            particleSpawnScope.spawnCount = particlesToSpawn

            var particleFloatOffset = currentActiveCount * FloatsPerParticle
            var particleIntOffset = currentActiveCount * IntsPerParticle
            val customDataBuffer = this.customDataBuffer
            val useCustomData = hasCustomData
            for (spawnIndex in 0 until particlesToSpawn) {
                particle.moveTo(particleFloatOffset, particleIntOffset)
                particleSpawnScope.spawnIndex = spawnIndex
                val customData =
                    (if (useCustomData) customDataBuffer[currentActiveCount + spawnIndex] else Unit)
                        as T
                particleSpawnScope.block(particle, customData)
                particleFloatOffset += FloatsPerParticle
                particleIntOffset += IntsPerParticle
            }

            activeCount = currentActiveCount + particlesToSpawn
            invalidateDraw()
            return particlesToSpawn
        } finally {
            particle.invalidate()
            isSpawning = false
        }
    }

    /**
     * Steps the particle simulation forward by [deltaTimeNanos].
     *
     * Runs [block] for each active particle and removes any particles that call
     * [ParticleUpdateScope.deactivate], preserving the relative order of remaining particles.
     *
     * [Modifier.particles] and [Modifier.simulateParticles] already call this every frame. Do not
     * call it for a state attached to either modifier; doing so advances the simulation twice per
     * frame.
     *
     * Not thread-safe; call only on the UI thread.
     *
     * @param deltaTimeNanos elapsed time in nanoseconds since the last simulation step
     * @param block updates each active [Particle] and its custom data within [ParticleUpdateScope];
     *   keep geometry values finite (see [Particle])
     * @throws IllegalArgumentException if [deltaTimeNanos] is negative
     * @throws IllegalStateException if called inside a [spawn] or `update` callback
     */
    @Suppress("UNCHECKED_CAST")
    public fun update(
        @IntRange(from = 0) deltaTimeNanos: Long,
        block: ParticleUpdateScope.(particle: Particle, customData: T) -> Unit,
    ) {
        requirePrecondition(deltaTimeNanos >= 0L) {
            "deltaTimeNanos ($deltaTimeNanos) must be >= 0"
        }
        checkNotSpawningOrUpdating("update")
        val initialActiveCount = activeCount
        if (initialActiveCount <= 0) return

        isUpdating = true
        var survivingCount = 0
        var recycledCount = 0
        // Start index of the current slice of consecutive surviving particles, copied as a single
        // block whenever a particle deactivates or the loop finishes.
        var survivorSliceStartIndex = 0
        val customDataBuffer = this.customDataBuffer
        val recycledCustomDataBuffer = this.recycledCustomDataBuffer
        val useCustomData = hasCustomData
        try {
            particleUpdateScope.deltaTimeNanos = deltaTimeNanos
            particleUpdateScope.isUpdating = true

            var particleFloatOffset = 0
            var particleIntOffset = 0
            for (particleIndex in 0 until initialActiveCount) {
                particle.moveTo(particleFloatOffset, particleIntOffset)
                particleUpdateScope.isDeactivated = false
                val customData = (if (useCustomData) customDataBuffer[particleIndex] else Unit) as T
                particleUpdateScope.block(particle, customData)

                if (particleUpdateScope.isDeactivated) {
                    if (useCustomData) {
                        recycledCustomDataBuffer[recycledCount++] = customData
                    }
                    val survivorSliceCount = particleIndex - survivorSliceStartIndex
                    copyParticles(
                        sourceIndex = survivorSliceStartIndex,
                        destinationIndex = survivingCount,
                        particleCount = survivorSliceCount,
                    )
                    survivingCount += survivorSliceCount
                    survivorSliceStartIndex = particleIndex + 1
                }
                particleFloatOffset += FloatsPerParticle
                particleIntOffset += IntsPerParticle
            }
        } finally {
            // Move remaining survivors (or unvisited particles if block threw) after the last
            // deactivated particle, then return any deactivated custom data instances to the pool.
            val trailingSurvivorCount = initialActiveCount - survivorSliceStartIndex
            copyParticles(
                sourceIndex = survivorSliceStartIndex,
                destinationIndex = survivingCount,
                particleCount = trailingSurvivorCount,
            )
            survivingCount += trailingSurvivorCount
            if (recycledCount > 0) {
                recycledCustomDataBuffer.copyInto(
                    destination = customDataBuffer,
                    destinationOffset = survivingCount,
                    startIndex = 0,
                    endIndex = recycledCount,
                )
                recycledCustomDataBuffer.fill(null, 0, recycledCount)
            }
            particleUpdateScope.isUpdating = false
            particle.invalidate()
            isUpdating = false
            if (survivingCount != initialActiveCount) {
                activeCount = survivingCount
            }
            invalidateDraw()
        }
    }

    /**
     * Clears all active particles, resetting [activeCount] to `0`.
     *
     * Not thread-safe; call only on the UI thread.
     *
     * @throws IllegalStateException if called inside a [spawn] or [update] callback
     */
    public fun clear() {
        checkNotSpawningOrUpdating("clear")
        if (activeCount > 0) {
            activeCount = 0
            invalidateDraw()
        }
    }

    override fun toString(): String = Snapshot.withoutReadObservation {
        "ParticlesState(activeCount=$activeCount, maxParticles=$maxParticles)"
    }

    internal fun setContainerSize(size: IntSize) {
        val newSize = size.toSize()
        if (particleSpawnScope.containerSize == newSize) return
        containerSize = newSize
        particleSpawnScope.containerSize = newSize
        particleUpdateScope.containerSize = newSize
    }

    internal fun setDensity(density: Density) {
        particleSpawnScope.density = density.density
        particleSpawnScope.fontScale = density.fontScale
        particleUpdateScope.density = density.density
        particleUpdateScope.fontScale = density.fontScale
    }

    /**
     * Attaches [node] to this state and makes it the active node, which runs the frame loop and
     * updates [containerSize] (and draws particles if it is a [DrawModifierNode]). The previous
     * active node stops its loop and stops drawing particles.
     */
    internal fun attachNode(node: SimulateParticlesNode<*>) {
        val previousActiveNode = attachedNodes.lastOrNull()
        if (previousActiveNode === node) return
        attachedNodes.remove(node)
        attachedNodes.add(node)
        previousActiveNode?.onActiveNodeChanged()
        node.onActiveNodeChanged()
    }

    internal fun detachNode(node: SimulateParticlesNode<*>) {
        val wasActiveNode = isActiveNode(node)
        attachedNodes.remove(node)
        if (!wasActiveNode) return

        if (attachedNodes.isEmpty()) {
            releaseMesh()
            setContainerSize(IntSize.Zero)
            setDensity(DefaultDensity)
        } else {
            attachedNodes.last().onActiveNodeChanged()
        }
    }

    internal fun isActiveNode(node: SimulateParticlesNode<*>): Boolean =
        attachedNodes.lastOrNull() === node

    internal fun attachToDrawScope() {
        isDrawScopeObserved = true
        drawScopeInvalidator.attachToScope()
    }

    private fun invalidateDraw() {
        _mesh?.isDirty = true
        (attachedNodes.lastOrNull() as? DrawModifierNode)?.invalidateDraw()
        if (isDrawScopeObserved) {
            isDrawScopeObserved = false
            drawScopeInvalidator.invalidateScope()
        }
    }

    private fun releaseMesh() {
        _mesh?.release()
        _mesh = null
    }

    private fun checkNotSpawningOrUpdating(action: String) {
        checkPrecondition(!isSpawning) { "Cannot call $action() inside a spawn callback." }
        checkPrecondition(!isUpdating) { "Cannot call $action() inside an update callback." }
    }

    private fun growParticleBuffers(requiredCapacity: Int, currentActiveCount: Int) {
        val maxBufferCapacity =
            min(Int.MAX_VALUE / FloatsPerParticle, Int.MAX_VALUE / IntsPerParticle)
        checkPrecondition(requiredCapacity <= maxBufferCapacity) {
            "Requested particle capacity ($requiredCapacity) exceeds maximum buffer size"
        }
        val newCapacity =
            particleBufferCapacity(requiredCapacity, min(maxParticles, maxBufferCapacity))
        val newFloatBuffer = FloatArray(newCapacity * FloatsPerParticle)
        val newIntBuffer = IntArray(newCapacity * IntsPerParticle)
        particleFloatBuffer.copyInto(
            destination = newFloatBuffer,
            endIndex = currentActiveCount * FloatsPerParticle,
        )
        particleIntBuffer.copyInto(
            destination = newIntBuffer,
            endIndex = currentActiveCount * IntsPerParticle,
        )
        if (hasCustomData) {
            val newCustomDataBuffer = arrayOfNulls<Any?>(newCapacity)
            customDataBuffer.copyInto(
                destination = newCustomDataBuffer,
                endIndex = particleCapacity,
            )
            for (i in particleCapacity until newCapacity) {
                newCustomDataBuffer[i] = customDataFactory()
            }
            customDataBuffer = newCustomDataBuffer
            recycledCustomDataBuffer = arrayOfNulls(newCapacity)
        }
        particleFloatBuffer = newFloatBuffer
        particleIntBuffer = newIntBuffer
        particleCapacity = newCapacity
        particle.updateBuffers(newFloatBuffer, newIntBuffer)
    }

    /**
     * Resets [particleCount] slots starting at [startIndex] to [DefaultParticleFloats] and
     * [DefaultParticleInts] by seeding the first slot and doubling the copied range each pass.
     */
    private fun resetParticleSlots(startIndex: Int, particleCount: Int) {
        val startFloatOffset = startIndex * FloatsPerParticle
        DefaultParticleFloats.copyInto(particleFloatBuffer, destinationOffset = startFloatOffset)
        val startIntOffset = startIndex * IntsPerParticle
        DefaultParticleInts.copyInto(particleIntBuffer, destinationOffset = startIntOffset)

        var resetCount = 1
        while (resetCount < particleCount) {
            val copyCount = min(resetCount, particleCount - resetCount)
            particleFloatBuffer.copyInto(
                destination = particleFloatBuffer,
                destinationOffset = startFloatOffset + resetCount * FloatsPerParticle,
                startIndex = startFloatOffset,
                endIndex = startFloatOffset + copyCount * FloatsPerParticle,
            )
            particleIntBuffer.copyInto(
                destination = particleIntBuffer,
                destinationOffset = startIntOffset + resetCount * IntsPerParticle,
                startIndex = startIntOffset,
                endIndex = startIntOffset + copyCount * IntsPerParticle,
            )
            resetCount += copyCount
        }
    }

    /**
     * Copies all float, int, and custom data attributes of [particleCount] consecutive particles
     * from [sourceIndex] to [destinationIndex] to compact surviving particles during [update]. The
     * source and destination ranges can overlap.
     */
    private fun copyParticles(sourceIndex: Int, destinationIndex: Int, particleCount: Int) {
        if (particleCount == 0 || sourceIndex == destinationIndex) return

        val sourceFloatOffset = sourceIndex * FloatsPerParticle
        particleFloatBuffer.copyInto(
            destination = particleFloatBuffer,
            destinationOffset = destinationIndex * FloatsPerParticle,
            startIndex = sourceFloatOffset,
            endIndex = sourceFloatOffset + particleCount * FloatsPerParticle,
        )
        val sourceIntOffset = sourceIndex * IntsPerParticle
        particleIntBuffer.copyInto(
            destination = particleIntBuffer,
            destinationOffset = destinationIndex * IntsPerParticle,
            startIndex = sourceIntOffset,
            endIndex = sourceIntOffset + particleCount * IntsPerParticle,
        )
        if (hasCustomData) {
            customDataBuffer.copyInto(
                destination = customDataBuffer,
                destinationOffset = destinationIndex,
                startIndex = sourceIndex,
                endIndex = sourceIndex + particleCount,
            )
        }
    }
}

/**
 * Computes the backing buffer capacity for [requiredCapacity], clamped to [maxParticles].
 *
 * Starts small (`64 -> 128`) so small bursts avoid allocating up to [maxParticles] upfront. Past
 * `128`, jumps straight to `1024` (where all [ParticleMesh] buffers cross ART's 12 KB non-moving
 * threshold, avoiding per-frame JNI copies in `Canvas.drawVertices`), then doubles (`2048 -> 4096
 * -> 8192 -> ...`).
 */
internal fun particleBufferCapacity(requiredCapacity: Int, maxParticles: Int): Int {
    if (requiredCapacity > MaxPowerOfTwoCapacity) return maxParticles
    var capacity =
        when {
            requiredCapacity <= InitialCapacity -> InitialCapacity
            requiredCapacity <= SmallCapacity -> SmallCapacity
            else -> LargeCapacity
        }
    while (capacity < requiredCapacity) {
        capacity *= 2
    }
    return min(capacity, maxParticles)
}

private const val InitialCapacity: Int = 64
private const val SmallCapacity: Int = 128
private const val LargeCapacity: Int = 1024
private const val MaxPowerOfTwoCapacity: Int = 1 shl 30

private val DefaultDensity = Density(1f)

private val EmptyAnyArray = emptyArray<Any?>()
private val UnitCustomDataFactory: () -> Unit = {}
