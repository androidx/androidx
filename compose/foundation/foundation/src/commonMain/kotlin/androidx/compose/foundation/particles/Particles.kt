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

import androidx.annotation.FloatRange
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.internal.requirePrecondition
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.MeasuredSizeAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Animates and draws particles, such as confetti, snow, or sparks, for this component.
 *
 * To set up a particle effect:
 * 1. Create and [remember][androidx.compose.runtime.remember] a [ParticlesState], optionally
 *    passing a factory for custom mutable per-particle data (such as velocity or age).
 * 2. Build the particle sprites with [androidx.compose.ui.graphics.rememberTextureAtlas].
 * 3. Apply [Modifier.particles] and update each particle in [onUpdate].
 *
 * Spawn particles in bursts (such as on a click) by calling [ParticlesState.spawn], or continuously
 * (such as for falling snow) by passing an [emitter]. Set [ParticleEmitter.particlesPerSecond] to
 * `0f` to stop emitting while existing particles finish. Once [ParticlesState.maxParticles]
 * particles are active, new spawns are dropped until active particles are removed. To remove a
 * single particle (such as when it leaves this component or its lifetime ends), call
 * [ParticleUpdateScope.deactivate] in [onUpdate]; to remove all particles at once, call
 * [ParticlesState.clear].
 *
 * In [Particle], particle centers ([Particle.centerX], [Particle.centerY]) are in pixels relative
 * to the top-left corner of this component, and [ParticleSpawnScope.containerSize] /
 * [ParticleUpdateScope.containerSize] provide the size of this component. Set
 * [Particle.spriteIndex] to pick a sprite, [Particle.color] to tint it, and [Particle.alpha] to
 * fade it. The sprite stretches to fill [Particle.width] by [Particle.height] without preserving
 * its aspect ratio; negative values flip the sprite. Use [TextureAtlas.getSpriteSize] to match a
 * sprite's aspect ratio.
 *
 * Each frame, in order, this modifier:
 * - Runs [onUpdate] for each active particle and removes particles that call
 *   [ParticleUpdateScope.deactivate].
 * - Spawns new particles from [emitter].
 * - Draws all active particles from [textureAtlas] on top of the content.
 *
 * This modifier pauses updates and drawing while no particles are active
 * ([ParticlesState.activeCount] is `0`) and [emitter] is `null` or has
 * [ParticleEmitter.particlesPerSecond] set to `0f`. Spawning particles or passing an emitter with
 * [ParticleEmitter.particlesPerSecond] greater than `0f` resumes updates automatically. This
 * modifier follows [MotionDurationScale]; when [MotionDurationScale.scaleFactor] is `0f`, it clears
 * active particles and pauses emission and updates.
 *
 * If [state] is passed to multiple [Modifier.particles] or [Modifier.simulateParticles] modifiers,
 * only the most recently attached modifier updates the simulation (and draws particles if it is
 * [Modifier.particles]). To draw particles with custom ordering (such as behind content or
 * interleaved with [androidx.compose.foundation.Canvas] drawings), use [Modifier.simulateParticles]
 * with [drawParticles].
 *
 * Note: [onUpdate] runs once per active particle on every frame, so with thousands of particles it
 * runs hundreds of thousands of times per second. Avoid allocating objects or doing heavy work
 * inside it.
 *
 * Note: On Android versions below Android 10 (API 29), this modifier draws particles only on
 * software canvases. On hardware-accelerated canvases, it clears active particles and pauses
 * emission, updates, and drawing.
 *
 * @sample androidx.compose.foundation.samples.ParticlesSample
 * @sample androidx.compose.foundation.samples.ParticleEmitterSample
 * @param T custom per-particle data type stored in [state]
 * @param state state holding the active particles
 * @param textureAtlas sprite sheet indexed by [Particle.spriteIndex]
 * @param blendMode blend mode used to composite particles onto the canvas. Defaults to
 *   [BlendMode.SrcOver]; use [BlendMode.Plus] or [BlendMode.Screen] for glowing or additive effects
 * @param emitter configuration for continuous, rate-based emission over time, or `null` to spawn
 *   particles only in bursts via [ParticlesState.spawn]
 * @param onUpdate updates each active [Particle] and its custom data every frame within
 *   [ParticleUpdateScope] (with [ParticleUpdateScope.deltaTimeNanos] capped at `100_000_000L`
 *   nanoseconds (100 ms) after dropped frames); keep geometry values finite (see [Particle])
 * @return [Modifier] that simulates and draws particles for [state]
 * @see androidx.compose.ui.graphics.rememberTextureAtlas
 * @see Modifier.simulateParticles
 * @see drawParticles
 */
public fun <T> Modifier.particles(
    state: ParticlesState<T>,
    textureAtlas: TextureAtlas,
    blendMode: BlendMode = BlendMode.SrcOver,
    emitter: ParticleEmitter<T>? = null,
    onUpdate: ParticleUpdateScope.(particle: Particle, customData: T) -> Unit,
): Modifier = this then ParticlesElement(state, textureAtlas, blendMode, emitter, onUpdate)

/**
 * Simulates particles for [state] without drawing them.
 *
 * Use with [drawParticles] inside [androidx.compose.foundation.Canvas],
 * [drawBehind][androidx.compose.ui.draw.drawBehind], or
 * [drawWithContent][androidx.compose.ui.draw.drawWithContent] when you need custom draw ordering
 * (such as drawing particles behind content or between other canvas layers). To animate and draw
 * particles on top of content without a custom draw scope, use [Modifier.particles].
 *
 * Updates [ParticlesState.containerSize] and the `containerSize`, `density`, and `fontScale` of
 * [ParticleSpawnScope] and [ParticleUpdateScope] from this layout. Each frame, in order, this
 * modifier:
 * - Runs [onUpdate] for each active particle and removes particles that call
 *   [ParticleUpdateScope.deactivate].
 * - Spawns new particles from [emitter].
 *
 * This modifier pauses updates while no particles are active ([ParticlesState.activeCount] is `0`)
 * and [emitter] is `null` or has [ParticleEmitter.particlesPerSecond] set to `0f`. Spawning
 * particles or passing an emitter with [ParticleEmitter.particlesPerSecond] greater than `0f`
 * resumes updates automatically. This modifier follows [MotionDurationScale]; when
 * [MotionDurationScale.scaleFactor] is `0f`, it clears active particles, pauses emission and
 * updates, and suppresses drawing in [drawParticles].
 *
 * If [state] is passed to multiple [Modifier.particles] or [Modifier.simulateParticles] modifiers,
 * only the most recently attached modifier updates the simulation (and draws particles if it is
 * [Modifier.particles]).
 *
 * Note: [onUpdate] runs once per active particle on every frame, so with thousands of particles it
 * runs hundreds of thousands of times per second. Avoid allocating objects or doing heavy work
 * inside it.
 *
 * Note: On Android versions below Android 10 (API 29), [drawParticles] draws particles only on
 * software canvases. On hardware-accelerated canvases, this modifier clears active particles and
 * pauses emission and updates.
 *
 * @sample androidx.compose.foundation.samples.SimulateParticlesSample
 * @param T custom per-particle data type stored in [state]
 * @param state state holding the active particles
 * @param emitter configuration for continuous, rate-based emission over time, or `null` to spawn
 *   particles only in bursts via [ParticlesState.spawn]
 * @param onUpdate updates each active [Particle] and its custom data every frame within
 *   [ParticleUpdateScope] (with [ParticleUpdateScope.deltaTimeNanos] capped at `100_000_000L`
 *   nanoseconds (100 ms) after dropped frames); keep geometry values finite (see [Particle])
 * @return [Modifier] that simulates particles for [state]
 * @see ParticlesState
 * @see Modifier.particles
 * @see drawParticles
 */
public fun <T> Modifier.simulateParticles(
    state: ParticlesState<T>,
    emitter: ParticleEmitter<T>? = null,
    onUpdate: ParticleUpdateScope.(particle: Particle, customData: T) -> Unit,
): Modifier = this then SimulateParticlesElement(state, emitter, onUpdate)

/**
 * Configures continuous, rate-based particle emission for [Modifier.particles] and
 * [Modifier.simulateParticles].
 *
 * Spawns [particlesPerSecond] particles each second, spread evenly over time regardless of frame
 * rate, and initializes each one with [onSpawn]. Drops particles beyond
 * [ParticlesState.maxParticles]. Passing `0f` for [particlesPerSecond] pauses emission.
 *
 * @sample androidx.compose.foundation.samples.ParticleEmitterSample
 * @param T custom per-particle data type initialized by [onSpawn]
 * @param particlesPerSecond finite number of particles to spawn per second (`>= 0f`)
 * @param onSpawn initializes each newly spawned [Particle] and its custom data within
 *   [ParticleSpawnScope]. Custom data instances are reused across spawns and keep values from
 *   previous particles, so initialize every field and do not store references to them outside
 *   [onSpawn]
 * @throws IllegalArgumentException if [particlesPerSecond] is negative or non-finite
 * @see Modifier.particles
 * @see Modifier.simulateParticles
 * @see ParticleSpawnScope
 */
@Immutable
public class ParticleEmitter<T>(
    @FloatRange(from = 0.0) public val particlesPerSecond: Float,
    public val onSpawn: ParticleSpawnScope.(particle: Particle, customData: T) -> Unit,
) {
    init {
        requirePrecondition(particlesPerSecond >= 0f && particlesPerSecond.isFinite()) {
            "particlesPerSecond must be a finite value >= 0f, but was $particlesPerSecond"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParticleEmitter<*>) return false
        if (particlesPerSecond != other.particlesPerSecond) return false
        if (onSpawn !== other.onSpawn) return false
        return true
    }

    override fun hashCode(): Int {
        var result = particlesPerSecond.hashCode()
        result = 31 * result + onSpawn.hashCode()
        return result
    }

    override fun toString(): String = "ParticleEmitter(particlesPerSecond=$particlesPerSecond)"
}

private class SimulateParticlesElement<T>(
    val state: ParticlesState<T>,
    val emitter: ParticleEmitter<T>?,
    val onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
) : ModifierNodeElement<SimulateParticlesNode<T>>() {
    override fun create(): SimulateParticlesNode<T> =
        SimulateParticlesNode(state, emitter, onUpdate)

    override fun update(node: SimulateParticlesNode<T>) {
        node.update(state, emitter, onUpdate)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SimulateParticlesElement<*>) return false

        if (state != other.state) return false
        if (emitter != other.emitter) return false
        if (onUpdate !== other.onUpdate) return false

        return true
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = 31 * result + (emitter?.hashCode() ?: 0)
        result = 31 * result + onUpdate.hashCode()
        return result
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "simulateParticles"
        properties["state"] = state
        properties["emitter"] = emitter
        properties["onUpdate"] = onUpdate
    }
}

private class ParticlesElement<T>(
    val state: ParticlesState<T>,
    val textureAtlas: TextureAtlas,
    val blendMode: BlendMode,
    val emitter: ParticleEmitter<T>?,
    val onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
) : ModifierNodeElement<ParticlesNode<T>>() {
    override fun create(): ParticlesNode<T> =
        ParticlesNode(state, textureAtlas, blendMode, emitter, onUpdate)

    override fun update(node: ParticlesNode<T>) {
        node.update(state, textureAtlas, blendMode, emitter, onUpdate)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParticlesElement<*>) return false

        if (state != other.state) return false
        if (textureAtlas != other.textureAtlas) return false
        if (blendMode != other.blendMode) return false
        if (emitter != other.emitter) return false
        if (onUpdate !== other.onUpdate) return false

        return true
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = 31 * result + textureAtlas.hashCode()
        result = 31 * result + blendMode.hashCode()
        result = 31 * result + (emitter?.hashCode() ?: 0)
        result = 31 * result + onUpdate.hashCode()
        return result
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "particles"
        properties["state"] = state
        properties["textureAtlas"] = textureAtlas
        properties["blendMode"] = blendMode
        properties["emitter"] = emitter
        properties["onUpdate"] = onUpdate
    }
}

internal open class SimulateParticlesNode<T>(
    state: ParticlesState<T>,
    private var emitter: ParticleEmitter<T>?,
    private var onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
) : Modifier.Node(), MeasuredSizeAwareModifierNode {

    protected var state: ParticlesState<T> = state
        private set

    override val shouldAutoInvalidate: Boolean = false

    /** Accumulates fractional particle counts between frames to pace continuous emission. */
    private var pendingSpawnCount = 0f

    /**
     * Frame timestamp (in nanoseconds) from the previous [stepFrame] call used to compute
     * `deltaTimeNanos`, or [UnspecifiedTime] before the baseline frame is observed.
     */
    private var previousFrameTimeNanos = UnspecifiedTime

    /** Coroutine running the frame loop, or `null` when detached or not the active node. */
    private var simulationJob: Job? = null

    /**
     * Stores the measured layout size to update [ParticlesState.containerSize] when this node
     * becomes active, or [UnspecifiedSize] before measurement.
     */
    private var containerSize = UnspecifiedSize

    /** Pre-allocated frame callback reference to avoid allocating a lambda on every frame. */
    private val frameCallback: (Long) -> Unit = ::stepFrame

    /**
     * [MotionDurationScale.scaleFactor] from this node's coroutine context, or `1f` if none is set.
     */
    private val motionDurationScale: Float
        get() = coroutineScope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f

    /**
     * Whether [motionDurationScale] allows particles to move. `false` for `0f`, and for negative or
     * `NaN` scale factors.
     */
    val isMotionEnabled: Boolean
        get() = motionDurationScale > 0f

    /** Whether both motion and particle rendering are enabled for this node. */
    private val isSimulationEnabled: Boolean
        get() = isMotionEnabled && isParticleRenderingSupported()

    override fun onAttach() {
        state.attachNode(this)
    }

    override fun onDetach() {
        stopSimulationLoop()
        state.detachNode(this)
    }

    override fun onRemeasured(size: IntSize) {
        containerSize = size
        if (state.isActiveNode(this)) {
            state.setContainerSize(size)
        }
    }

    override fun onDensityChange() {
        if (state.isActiveNode(this)) {
            state.setDensity(requireDensity())
        }
    }

    fun update(
        state: ParticlesState<T>,
        emitter: ParticleEmitter<T>?,
        onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
    ) {
        val previousState = this.state
        val previousEmitter = this.emitter

        this.state = state
        this.emitter = emitter
        this.onUpdate = onUpdate

        if (previousState !== state) {
            stopSimulationLoop()
            previousState.detachNode(this)
            if (isAttached) {
                state.attachNode(this)
            }
        }

        if (!emitter.isEmitting) {
            pendingSpawnCount = 0f
        }

        val emitterBecameActive = !previousEmitter.isEmitting && emitter.isEmitting

        // Restarts the loop only when idle; when particles are active, the running frame loop
        // picks up the new emitter on the next frame without resetting frame timing.
        if (previousState === state && emitterBecameActive && state.activeCount == 0) {
            startSimulationLoop()
        }
    }

    open fun onActiveNodeChanged() {
        if (state.isActiveNode(this)) {
            state.setDensity(requireDensity())
            state.setContainerSize(
                if (containerSize != UnspecifiedSize) containerSize else IntSize.Zero
            )
            startSimulationLoop()
        } else {
            stopSimulationLoop()
        }
    }

    private fun startSimulationLoop() {
        stopSimulationLoop()
        if (!isAttached || !state.isActiveNode(this)) return
        simulationJob = coroutineScope.launch {
            while (true) {
                if (state.activeCount == 0 && !(emitter.isEmitting && isSimulationEnabled)) {
                    // Wakes on a spawn, or on motion being re-enabled while emitting. An emitter
                    // change restarts this loop from update() instead.
                    snapshotFlow {
                        state.activeCount > 0 || (emitter.isEmitting && isSimulationEnabled)
                    }
                        .first { it }
                    resetFrameTiming()
                }

                withInfiniteAnimationFrameNanos(frameCallback)
            }
        }
    }

    private fun stopSimulationLoop() {
        simulationJob?.cancel()
        simulationJob = null
        pendingSpawnCount = 0f
        resetFrameTiming()
    }

    private fun resetFrameTiming() {
        previousFrameTimeNanos = UnspecifiedTime
    }

    /** Steps the particle simulation forward by one animation frame. */
    private fun stepFrame(frameTimeNanos: Long) {
        if (!isSimulationEnabled) {
            // Disabled motion or unsupported rendering ends the effect on this frame: drop all
            // particles, including any spawned since the last frame, without running onUpdate or
            // the emitter.
            pendingSpawnCount = 0f
            resetFrameTiming()
            if (state.activeCount > 0) {
                state.clear()
            }
            return
        }

        if (previousFrameTimeNanos == UnspecifiedTime) {
            previousFrameTimeNanos = frameTimeNanos
            return
        }

        val elapsedTimeNanos = frameTimeNanos - previousFrameTimeNanos
        previousFrameTimeNanos = frameTimeNanos

        val deltaTimeNanos =
            (elapsedTimeNanos / motionDurationScale.toDouble())
                .toLong()
                .coerceIn(0L, MaxFrameDeltaTimeNanos)

        state.update(deltaTimeNanos, onUpdate)
        emitContinuousParticles(deltaTimeNanos)
    }

    /**
     * Spawns particles for continuous emitters based on elapsed frame time.
     *
     * Accumulates fractional particles earned each frame (`particlesPerSecond * deltaTimeSeconds`)
     * and spawns only whole particles, retaining the fractional remainder for subsequent frames.
     * For example, at 0.4 particles per frame:
     * - Frame 1: Accumulator reaches 0.4 -> spawns 0, retains 0.4.
     * - Frame 2: Accumulator reaches 0.8 -> spawns 0, retains 0.8.
     * - Frame 3: Accumulator reaches 1.2 -> spawns 1, retains 0.2.
     */
    private fun emitContinuousParticles(deltaTimeNanos: Long) {
        val emitter = this.emitter ?: return
        if (!emitter.isEmitting) return

        val deltaTimeSeconds = deltaTimeNanos / NanosPerSecond
        pendingSpawnCount =
            (pendingSpawnCount + emitter.particlesPerSecond * deltaTimeSeconds).coerceAtMost(
                state.maxParticles.toFloat()
            )
        val particlesToSpawn = pendingSpawnCount.toInt()
        if (particlesToSpawn > 0) {
            pendingSpawnCount -= particlesToSpawn
            state.spawn(particlesToSpawn, emitter.onSpawn)
        }
    }
}

private class ParticlesNode<T>(
    state: ParticlesState<T>,
    private var textureAtlas: TextureAtlas,
    private var blendMode: BlendMode,
    emitter: ParticleEmitter<T>?,
    onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
) : SimulateParticlesNode<T>(state, emitter, onUpdate), DrawModifierNode {

    override fun onActiveNodeChanged() {
        super.onActiveNodeChanged()
        // Redraw immediately: the node losing ownership must drop its particles, and the node
        // gaining it must draw them, even if the simulation is idle.
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (state.isActiveNode(this@ParticlesNode) && isMotionEnabled) {
            // ParticlesState invalidates this node on every change, so skip read observation.
            Snapshot.withoutReadObservation {
                drawParticlesInternal(state, textureAtlas, blendMode)
            }
        }
    }

    fun update(
        state: ParticlesState<T>,
        textureAtlas: TextureAtlas,
        blendMode: BlendMode,
        emitter: ParticleEmitter<T>?,
        onUpdate: ParticleUpdateScope.(Particle, T) -> Unit,
    ) {
        val previousTextureAtlas = this.textureAtlas
        val previousBlendMode = this.blendMode

        this.textureAtlas = textureAtlas
        this.blendMode = blendMode

        super.update(state, emitter, onUpdate)

        if (
            isAttached &&
                state.activeCount > 0 &&
                (previousTextureAtlas !== textureAtlas || previousBlendMode != blendMode)
        ) {
            invalidateDraw()
        }
    }
}

private val ParticleEmitter<*>?.isEmitting: Boolean
    get() = this != null && particlesPerSecond > 0f

private const val UnspecifiedTime: Long = Long.MIN_VALUE
private val UnspecifiedSize: IntSize = IntSize(Int.MIN_VALUE, Int.MIN_VALUE)

/** Conversion factor from nanoseconds to seconds. */
private const val NanosPerSecond: Float = 1_000_000_000f

/**
 * Maximum allowed frame delta time cap (100ms) to prevent large movement jumps during frame drops.
 */
private const val MaxFrameDeltaTimeNanos: Long = 100_000_000L
