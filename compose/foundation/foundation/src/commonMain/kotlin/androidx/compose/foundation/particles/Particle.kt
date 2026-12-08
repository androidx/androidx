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
import androidx.annotation.IntRange
import androidx.compose.foundation.internal.checkPrecondition
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density

/**
 * Prevents nested [ParticleSpawnScope] or [ParticleUpdateScope] blocks from implicitly accessing
 * outer particle scope receivers.
 */
@DslMarker public annotation class ParticleScopeMarker

/**
 * Visual properties of a particle.
 *
 * Exposes geometry ([centerX], [centerY], [width], [height], [rotationDegrees]) and appearance
 * ([alpha], [color], [spriteIndex]) properties.
 *
 * Store custom per-particle state (such as velocity or lifetime) by passing a data factory to
 * [ParticlesState].
 *
 * Note: [ParticlesState] reuses a single [Particle] instance across all particles. Do not store
 * references to it outside a [ParticlesState.spawn], [ParticlesState.update],
 * [ParticleEmitter.onSpawn], [Modifier.particles], or [Modifier.simulateParticles] callback;
 * accessing properties outside a callback throws [IllegalStateException].
 *
 * Keep geometry values finite. A `NaN` or infinite value can stop all particles from drawing.
 *
 * @sample androidx.compose.foundation.samples.ParticlesSample
 * @see ParticleSpawnScope
 * @see ParticleUpdateScope
 */
public class Particle internal constructor() {
    /**
     * Horizontal X coordinate of the particle's center in pixels.
     *
     * Measured from the left edge of the [Modifier.particles] or [Modifier.simulateParticles] host
     * layout. Defaults to `0f` when spawned.
     */
    public var centerX: Float
        get() = readFloat(FloatCenterXOffset)
        set(value) = writeFloat(FloatCenterXOffset, value)

    /**
     * Vertical Y coordinate of the particle's center in pixels.
     *
     * Measured from the top edge of the [Modifier.particles] or [Modifier.simulateParticles] host
     * layout. Defaults to `0f` when spawned.
     */
    public var centerY: Float
        get() = readFloat(FloatCenterYOffset)
        set(value) = writeFloat(FloatCenterYOffset, value)

    /**
     * Width of the particle in pixels. Negative values flip the sprite horizontally. Defaults to
     * `0f`
     */
    public var width: Float
        get() = readFloat(FloatWidthOffset)
        set(value) = writeFloat(FloatWidthOffset, value)

    /**
     * Height of the particle in pixels. Negative values flip the sprite vertically. Defaults to
     * `0f`
     */
    public var height: Float
        get() = readFloat(FloatHeightOffset)
        set(value) = writeFloat(FloatHeightOffset, value)

    /** Clockwise rotation of the particle around its center, in degrees. Defaults to `0f`. */
    public var rotationDegrees: Float
        get() = readFloat(FloatRotationDegreesOffset)
        set(value) = writeFloat(FloatRotationDegreesOffset, value)

    /**
     * Opacity multiplier of the particle in `0f..1f`. Defaults to `1f`.
     *
     * Values outside `0f..1f` are clamped when drawn.
     */
    @get:FloatRange(from = 0.0, to = 1.0)
    @setparam:FloatRange(from = 0.0, to = 1.0)
    public var alpha: Float
        get() = readFloat(FloatAlphaOffset)
        set(value) = writeFloat(FloatAlphaOffset, value)

    /**
     * Color tint for the particle sprite. Defaults to [Color.White].
     *
     * Setting [color] converts the value to the
     * [sRGB][androidx.compose.ui.graphics.colorspace.ColorSpaces.Srgb] color space. [Color.alpha]
     * is multiplied by the particle's [alpha] when drawn.
     */
    public var color: Color
        get() = Color(readInt(IntColorOffset))
        set(value) = writeInt(IntColorOffset, value.toArgb())

    /**
     * Sprite index of the particle in the [TextureAtlas]. Defaults to `0`.
     *
     * Particles with an index outside `0 until` [TextureAtlas.spriteCount] (such as `-1`) are not
     * drawn but remain active; call [ParticleUpdateScope.deactivate] to remove them.
     */
    public var spriteIndex: Int
        get() = readInt(IntSpriteIndexOffset)
        set(value) = writeInt(IntSpriteIndexOffset, value)

    /** Flat [ParticlesState] backing array storing [FloatsPerParticle] floats per particle. */
    private var floatBuffer: FloatArray = EmptyFloatArray

    /** Flat [ParticlesState] backing array storing [IntsPerParticle] ints per particle. */
    private var intBuffer: IntArray = EmptyIntArray

    /**
     * Base index into [floatBuffer] for the current particle, or [InvalidOffset] outside a
     * [ParticlesState.spawn] or [ParticlesState.update] callback.
     */
    private var floatOffset: Int = InvalidOffset

    /**
     * Base index into [intBuffer] for the current particle, or [InvalidOffset] outside a
     * [ParticlesState.spawn] or [ParticlesState.update] callback.
     */
    private var intOffset: Int = InvalidOffset

    internal fun updateBuffers(floatBuffer: FloatArray, intBuffer: IntArray) {
        this.floatBuffer = floatBuffer
        this.intBuffer = intBuffer
    }

    internal fun moveTo(floatOffset: Int, intOffset: Int) {
        this.floatOffset = floatOffset
        this.intOffset = intOffset
    }

    internal fun invalidate() {
        floatOffset = InvalidOffset
        intOffset = InvalidOffset
    }

    private fun readFloat(slot: Int): Float {
        val offset = floatOffset
        checkPrecondition(offset >= 0) { OutsideCallbackErrorMessage }
        return floatBuffer[offset + slot]
    }

    private fun writeFloat(slot: Int, value: Float) {
        val offset = floatOffset
        checkPrecondition(offset >= 0) { OutsideCallbackErrorMessage }
        floatBuffer[offset + slot] = value
    }

    private fun readInt(slot: Int): Int {
        val offset = intOffset
        checkPrecondition(offset >= 0) { OutsideCallbackErrorMessage }
        return intBuffer[offset + slot]
    }

    private fun writeInt(slot: Int, value: Int) {
        val offset = intOffset
        checkPrecondition(offset >= 0) { OutsideCallbackErrorMessage }
        intBuffer[offset + slot] = value
    }
}

/**
 * Receiver scope for initializing newly spawned particles in [ParticlesState.spawn] and
 * [ParticleEmitter.onSpawn].
 *
 * Provides the host layout's [containerSize], [Density] for unit conversions, [spawnIndex], and
 * batch [spawnCount].
 *
 * Note: [ParticlesState] reuses a single [ParticleSpawnScope] instance across spawns; do not store
 * references to it outside the spawn callback.
 */
@ParticleScopeMarker
public class ParticleSpawnScope internal constructor() : Density {
    /**
     * Measured size of the [Modifier.particles] or [Modifier.simulateParticles] host layout in
     * pixels, or [Size.Zero] if not attached or not yet measured.
     */
    public var containerSize: Size = Size.Zero
        internal set

    /**
     * Density of the [Modifier.particles] or [Modifier.simulateParticles] host layout, or `1f` if
     * not attached.
     */
    override var density: Float = 1f
        internal set

    /**
     * Font scaling factor of the [Modifier.particles] or [Modifier.simulateParticles] host layout,
     * or `1f` if not attached.
     */
    override var fontScale: Float = 1f
        internal set

    /** Zero-based index of the current particle in this batch (`0 until` [spawnCount]). */
    public var spawnIndex: Int = 0
        internal set

    /**
     * Number of particles spawned in this batch (`1` to [ParticlesState.maxParticles]).
     *
     * [ParticlesState.spawn] caps this value at the remaining capacity
     * ([ParticlesState.maxParticles] minus [ParticlesState.activeCount]).
     */
    public var spawnCount: Int = 0
        internal set
}

/**
 * Receiver scope for updating active particles in [Modifier.particles],
 * [Modifier.simulateParticles], and [ParticlesState.update].
 *
 * Provides the host layout's [containerSize], [Density] for unit conversions, elapsed
 * [deltaTimeNanos], and [deactivate] to remove the current particle.
 *
 * Note: [ParticlesState] reuses a single [ParticleUpdateScope] instance across particles and
 * frames; do not store references to it outside the update callback. Calling [deactivate] outside
 * an update callback throws [IllegalStateException].
 */
@ParticleScopeMarker
public class ParticleUpdateScope internal constructor() : Density {
    /**
     * Measured size of the [Modifier.particles] or [Modifier.simulateParticles] host layout in
     * pixels, or [Size.Zero] if not attached or not yet measured.
     */
    public var containerSize: Size = Size.Zero
        internal set

    /**
     * Density of the [Modifier.particles] or [Modifier.simulateParticles] host layout, or `1f` if
     * not attached.
     */
    override var density: Float = 1f
        internal set

    /**
     * Font scaling factor of the [Modifier.particles] or [Modifier.simulateParticles] host layout,
     * or `1f` if not attached.
     */
    override var fontScale: Float = 1f
        internal set

    /**
     * Elapsed time in nanoseconds since the previous update.
     *
     * [Modifier.particles] and [Modifier.simulateParticles] cap this value at `100_000_000L`
     * nanoseconds (100 ms) after dropped frames.
     */
    @get:IntRange(from = 0)
    public var deltaTimeNanos: Long = 0L
        internal set

    internal var isUpdating: Boolean = false
    internal var isDeactivated: Boolean = false

    /** Deactivates the current particle after this update, stopping further updates and drawing. */
    public fun deactivate() {
        checkPrecondition(isUpdating) { OutsideUpdateScopeErrorMessage }
        isDeactivated = true
    }
}

internal const val FloatCenterXOffset = 0
internal const val FloatCenterYOffset = 1
internal const val FloatWidthOffset = 2
internal const val FloatHeightOffset = 3
internal const val FloatRotationDegreesOffset = 4
internal const val FloatAlphaOffset = 5
internal const val FloatsPerParticle = 6

internal const val IntColorOffset = 0
internal const val IntSpriteIndexOffset = 1
internal const val IntsPerParticle = 2

internal val DefaultParticleFloats =
    floatArrayOf(
        0f, // centerX
        0f, // centerY
        0f, // width
        0f, // height
        0f, // rotationDegrees
        1f, // alpha
    )

internal val DefaultParticleInts = intArrayOf(DefaultParticleColorArgb, 0) // color, spriteIndex

internal val EmptyFloatArray = FloatArray(0)
internal val EmptyIntArray = IntArray(0)

private const val DefaultParticleColorArgb: Int = 0xFFFFFFFF.toInt()

private const val InvalidOffset = -1

private const val OutsideCallbackErrorMessage =
    "Particle properties cannot be accessed outside a spawn or update callback."

private const val OutsideUpdateScopeErrorMessage =
    "ParticleUpdateScope.deactivate() cannot be called outside an update callback."
