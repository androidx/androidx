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

import androidx.compose.foundation.internal.checkPrecondition
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.node.DelegatableNode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws active particles from [state] using [textureAtlas].
 *
 * Use this function with [Modifier.simulateParticles] inside
 * [Canvas][androidx.compose.foundation.Canvas], [drawBehind][androidx.compose.ui.draw.drawBehind],
 * or [drawWithContent][androidx.compose.ui.draw.drawWithContent] when you need custom draw
 * ordering. This function only draws the current [state]. [Modifier.simulateParticles] runs the
 * frame loop and [ParticleEmitter], and updates [ParticlesState.containerSize] along with the
 * `containerSize`, `density`, and `fontScale` of [ParticleSpawnScope] and [ParticleUpdateScope]
 * from its layout. To step the simulation yourself, call [ParticlesState.update] instead. To
 * animate and draw on top of content without a custom draw scope, use [Modifier.particles].
 *
 * Skips drawing when [ParticlesState.activeCount] is `0`.
 *
 * [state] retains the last drawn [textureAtlas] until it detaches from [Modifier.particles] or
 * [Modifier.simulateParticles], or draws particles with another [TextureAtlas]. When calling
 * [drawParticles] without either modifier, scope [state] to the same lifecycle as [textureAtlas].
 *
 * Note: On Android versions below Android 10 (API 29), this function draws particles only on
 * software canvases, such as one backed by an [androidx.compose.ui.graphics.ImageBitmap], and draws
 * nothing on hardware-accelerated canvases.
 *
 * @sample androidx.compose.foundation.samples.SimulateParticlesSample
 * @param state state containing the active particles to render
 * @param textureAtlas sprite sheet indexed by [Particle.spriteIndex]
 * @param blendMode blend mode used to composite particles onto the canvas. Defaults to
 *   [BlendMode.SrcOver]
 * @see Modifier.particles
 * @see Modifier.simulateParticles
 * @see ParticlesState
 * @see TextureAtlas
 */
public fun DrawScope.drawParticles(
    state: ParticlesState<*>,
    textureAtlas: TextureAtlas,
    blendMode: BlendMode = BlendMode.SrcOver,
) {
    state.attachToDrawScope()
    if (state.isMotionEnabled) {
        Snapshot.withoutReadObservation {
            drawParticlesInternal(state, textureAtlas, blendMode)
        }
    }
}

/**
 * Draws active particles from [state] without subscribing the draw scope to [state].
 *
 * The caller must redraw whenever [state] changes.
 */
internal fun DrawScope.drawParticlesInternal(
    state: ParticlesState<*>,
    textureAtlas: TextureAtlas,
    blendMode: BlendMode,
) {
    val activeCount = state.activeCount
    if (activeCount == 0 || !canDrawParticleMesh()) return

    val mesh = state.mesh
    mesh.build(state, textureAtlas)
    if (mesh.quadCount == 0) return
    mesh.paint.blendMode = blendMode

    drawParticleMesh(mesh)
}

/** Returns whether the target canvas supports drawing the particle quad mesh. */
internal expect fun DrawScope.canDrawParticleMesh(): Boolean

/** Returns whether the host view supports rendering the particle quad mesh. */
internal expect fun DelegatableNode.isParticleRenderingSupported(): Boolean

/**
 * Draws the particle mesh onto the platform canvas, batching at most [MaxQuadsPerDrawCall] quads
 * per draw call so each call stays within signed 16-bit vertex indices.
 */
internal expect fun DrawScope.drawParticleMesh(mesh: ParticleMesh)

/** Builds and holds the batched quad mesh and [Paint] used to draw active particles. */
internal class ParticleMesh(private val maxParticles: Int) {
    var capacity: Int = 0
        private set

    var verticesBuffer: FloatArray = EmptyFloatArray
        private set

    var textureCoordinatesBuffer: FloatArray = EmptyFloatArray
        private set

    var colorsBuffer: IntArray = EmptyIntArray
        private set

    var indicesBuffer: ShortArray = EmptyShortArray
        private set

    val paint: Paint = Paint()

    /** Tracks whether particle coordinates or attributes have mutated since the last mesh build. */
    var isDirty: Boolean = true

    /**
     * Number of quads written by the last [build], at most [ParticlesState.activeCount]. Excludes
     * particles with an unmapped sprite index or zero width or height.
     */
    var quadCount: Int = 0
        private set

    private var cachedTextureAtlas: TextureAtlas? = null

    /**
     * Sprite bounds of [cachedTextureAtlas] as `[left, top, right, bottom]` floats per sprite,
     * unpacked once per atlas so [build] skips per-particle [TextureAtlas] getter calls and index
     * checks.
     */
    private var cachedSpriteBounds: FloatArray = EmptyFloatArray

    fun build(state: ParticlesState<*>, textureAtlas: TextureAtlas) {
        // Draw can be invalidated for reasons unrelated to the simulation (e.g. a theme change,
        // a sibling redraw, or a layer re-record). Rebuilding an O(activeCount) mesh is expensive,
        // so skip it when nothing has moved since the last build.
        if (!isDirty && cachedTextureAtlas === textureAtlas) {
            return
        }
        if (cachedTextureAtlas !== textureAtlas) {
            cachedTextureAtlas = textureAtlas
            cachedSpriteBounds = flattenSpriteBounds(textureAtlas)
            paint.shader = ImageShader(textureAtlas.image)
        }
        isDirty = false

        val activeCount = state.activeCount
        ensureCapacity(activeCount)
        val particleFloatBuffer = state.particleFloatBuffer
        val particleIntBuffer = state.particleIntBuffer
        val spriteCount = textureAtlas.spriteCount
        val spriteBounds = cachedSpriteBounds

        val vertices = verticesBuffer
        val textureCoordinates = textureCoordinatesBuffer
        val colors = colorsBuffer

        var particleFloatOffset = 0
        var particleIntOffset = 0
        var colorOffset = 0
        var vertexOffset = 0
        var quadCount = 0

        for (particleIndex in 0 until activeCount) {
            val spriteIndex = particleIntBuffer[particleIntOffset + IntSpriteIndexOffset]
            val width = particleFloatBuffer[particleFloatOffset + FloatWidthOffset]
            val height = particleFloatBuffer[particleFloatOffset + FloatHeightOffset]

            // Unmapped and zero-size particles cover no pixels, so write no quad for them.
            // indicesBuffer repeats the same topology for every quad, so the remaining quads pack
            // contiguously from slot 0 in particle order.
            if (spriteIndex in 0 until spriteCount && width != 0f && height != 0f) {
                val centerX = particleFloatBuffer[particleFloatOffset + FloatCenterXOffset]
                val centerY = particleFloatBuffer[particleFloatOffset + FloatCenterYOffset]
                val rotationDegrees =
                    particleFloatBuffer[particleFloatOffset + FloatRotationDegreesOffset]
                val alpha = particleFloatBuffer[particleFloatOffset + FloatAlphaOffset]
                val colorInt = particleIntBuffer[particleIntOffset + IntColorOffset]

                writeQuadColors(
                    colorOffset = colorOffset,
                    rawColor = colorInt,
                    alpha = alpha,
                    colorsBuffer = colors,
                )

                writeQuadTextureCoordinates(
                    textureOffset = vertexOffset,
                    spriteIndex = spriteIndex,
                    spriteBounds = spriteBounds,
                    textureCoordinatesBuffer = textureCoordinates,
                    flipX = width < 0f,
                    flipY = height < 0f,
                )

                writeQuadVertices(
                    vertexOffset = vertexOffset,
                    centerX = centerX,
                    centerY = centerY,
                    width = abs(width),
                    height = abs(height),
                    rotationDegrees = rotationDegrees,
                    verticesBuffer = vertices,
                )

                colorOffset += VerticesPerQuad
                vertexOffset += FloatsPerQuad
                quadCount++
            }

            particleFloatOffset += FloatsPerParticle
            particleIntOffset += IntsPerParticle
        }
        this.quadCount = quadCount
    }

    fun release() {
        paint.shader = null
        cachedTextureAtlas = null
        cachedSpriteBounds = EmptyFloatArray
        quadCount = 0
        isDirty = true
    }

    /** Pads [colorsBuffer] to [minSize] entries if smaller, preserving existing colors. */
    fun padColorsBuffer(minSize: Int) {
        if (colorsBuffer.size < minSize) {
            colorsBuffer = colorsBuffer.copyOf(minSize)
        }
    }

    private fun ensureCapacity(requiredCapacity: Int) {
        if (requiredCapacity <= capacity) return
        val maxBufferCapacity = Int.MAX_VALUE / FloatsPerQuad
        checkPrecondition(requiredCapacity <= maxBufferCapacity) {
            "Requested mesh capacity ($requiredCapacity) exceeds maximum buffer size"
        }
        val newCapacity =
            particleBufferCapacity(requiredCapacity, minOf(maxParticles, maxBufferCapacity))
        verticesBuffer = FloatArray(newCapacity * FloatsPerQuad)
        textureCoordinatesBuffer = FloatArray(newCapacity * FloatsPerQuad)
        colorsBuffer = IntArray(newCapacity * VerticesPerQuad)
        // Batched draw calls reuse indicesBuffer from offset 0, so it never needs to grow past
        // MaxQuadsPerDrawCall.
        if (capacity < MaxQuadsPerDrawCall) {
            indicesBuffer =
                createIndicesBuffer(
                    indicesBuffer,
                    capacity,
                    minOf(newCapacity, MaxQuadsPerDrawCall),
                )
        }
        capacity = newCapacity
    }
}

private fun createIndicesBuffer(
    previous: ShortArray,
    previousCapacity: Int,
    newCapacity: Int,
): ShortArray =
    ShortArray(newCapacity * IndicesPerQuad).apply {
        if (previousCapacity > 0) {
            previous.copyInto(this)
        }
        var indexOffset = previousCapacity * IndicesPerQuad
        var vertexOffset = previousCapacity * VerticesPerQuad
        while (indexOffset < size) {
            // Triangle 1: Top-Left (0), Top-Right (1), Bottom-Right (2)
            this[indexOffset + 0] = (vertexOffset + 0).toShort()
            this[indexOffset + 1] = (vertexOffset + 1).toShort()
            this[indexOffset + 2] = (vertexOffset + 2).toShort()

            // Triangle 2: Top-Left (0), Bottom-Right (2), Bottom-Left (3)
            this[indexOffset + 3] = (vertexOffset + 0).toShort()
            this[indexOffset + 4] = (vertexOffset + 2).toShort()
            this[indexOffset + 5] = (vertexOffset + 3).toShort()

            indexOffset += IndicesPerQuad
            vertexOffset += VerticesPerQuad
        }
    }

private fun flattenSpriteBounds(textureAtlas: TextureAtlas): FloatArray {
    val spriteCount = textureAtlas.spriteCount
    val spriteBounds = FloatArray(spriteCount * SpriteBoundsStride)
    for (spriteIndex in 0 until spriteCount) {
        val offset = spriteIndex * SpriteBoundsStride
        spriteBounds[offset + 0] = textureAtlas.getSpriteLeft(spriteIndex).toFloat()
        spriteBounds[offset + 1] = textureAtlas.getSpriteTop(spriteIndex).toFloat()
        spriteBounds[offset + 2] = textureAtlas.getSpriteRight(spriteIndex).toFloat()
        spriteBounds[offset + 3] = textureAtlas.getSpriteBottom(spriteIndex).toFloat()
    }
    return spriteBounds
}

private fun writeQuadColors(
    colorOffset: Int,
    rawColor: Int,
    alpha: Float,
    colorsBuffer: IntArray,
) {
    val blendedColor = applyAlpha(rawColor, alpha)
    colorsBuffer[colorOffset + 0] = blendedColor
    colorsBuffer[colorOffset + 1] = blendedColor
    colorsBuffer[colorOffset + 2] = blendedColor
    colorsBuffer[colorOffset + 3] = blendedColor
}

/**
 * Writes the 4 quad corner texture coordinates (TL, TR, BR, BL) in atlas pixel space into
 * [textureCoordinatesBuffer]. Skia-backed `drawVertices` samples image shaders in pixel space
 * rather than normalized `0f..1f` UVs. Flipping swaps coordinate bounds without changing the
 * triangle winding order.
 */
private fun writeQuadTextureCoordinates(
    textureOffset: Int,
    spriteIndex: Int,
    spriteBounds: FloatArray,
    textureCoordinatesBuffer: FloatArray,
    flipX: Boolean,
    flipY: Boolean,
) {
    val boundsOffset = spriteIndex * SpriteBoundsStride
    var textureLeft = spriteBounds[boundsOffset + 0]
    var textureTop = spriteBounds[boundsOffset + 1]
    var textureRight = spriteBounds[boundsOffset + 2]
    var textureBottom = spriteBounds[boundsOffset + 3]

    if (flipX) {
        val temp = textureLeft
        textureLeft = textureRight
        textureRight = temp
    }
    if (flipY) {
        val temp = textureTop
        textureTop = textureBottom
        textureBottom = temp
    }

    // Write 8 floats for the 4 quad corners in the same order as writeQuadVertices (TL, TR, BR,
    // BL).
    // Top-Left Corner (textureLeft, textureTop)
    textureCoordinatesBuffer[textureOffset + 0] = textureLeft
    textureCoordinatesBuffer[textureOffset + 1] = textureTop

    // Top-Right Corner (textureRight, textureTop)
    textureCoordinatesBuffer[textureOffset + 2] = textureRight
    textureCoordinatesBuffer[textureOffset + 3] = textureTop

    // Bottom-Right Corner (textureRight, textureBottom)
    textureCoordinatesBuffer[textureOffset + 4] = textureRight
    textureCoordinatesBuffer[textureOffset + 5] = textureBottom

    // Bottom-Left Corner (textureLeft, textureBottom)
    textureCoordinatesBuffer[textureOffset + 6] = textureLeft
    textureCoordinatesBuffer[textureOffset + 7] = textureBottom
}

/**
 * Writes screen-space quad corner coordinates (TL, TR, BR, BL) centered at ([centerX], [centerY])
 * into [verticesBuffer], rotating around the center when [rotationDegrees] is non-zero.
 */
private fun writeQuadVertices(
    vertexOffset: Int,
    centerX: Float,
    centerY: Float,
    width: Float,
    height: Float,
    rotationDegrees: Float,
    verticesBuffer: FloatArray,
) {
    // Particles are anchored at (centerX, centerY). Compute the center-to-edge half-extents to
    // offset the 4 corners symmetrically around the center.
    val halfWidth = width * 0.5f
    val halfHeight = height * 0.5f

    if (rotationDegrees == 0f) {
        // Fast path for unrotated particles: bypass trigonometry and evaluate axis-aligned offsets.
        val left = centerX - halfWidth
        val top = centerY - halfHeight
        val right = centerX + halfWidth
        val bottom = centerY + halfHeight

        // Top-Left Corner
        verticesBuffer[vertexOffset + 0] = left
        verticesBuffer[vertexOffset + 1] = top

        // Top-Right Corner
        verticesBuffer[vertexOffset + 2] = right
        verticesBuffer[vertexOffset + 3] = top

        // Bottom-Right Corner
        verticesBuffer[vertexOffset + 4] = right
        verticesBuffer[vertexOffset + 5] = bottom

        // Bottom-Left Corner
        verticesBuffer[vertexOffset + 6] = left
        verticesBuffer[vertexOffset + 7] = bottom
    } else {
        val rotationRadians = rotationDegrees * DegreesToRadians
        val cosRotation = cos(rotationRadians)
        val sinRotation = sin(rotationRadians)

        val widthCos = halfWidth * cosRotation // Horizontal projection along rotated X axis
        val widthSin = halfWidth * sinRotation // Vertical projection along rotated X axis
        val heightCos = halfHeight * cosRotation // Vertical projection along rotated Y axis
        val heightSin = halfHeight * sinRotation // Horizontal projection along rotated Y axis

        // Top-Left Corner (-halfWidth, -halfHeight)
        verticesBuffer[vertexOffset + 0] = centerX - widthCos + heightSin
        verticesBuffer[vertexOffset + 1] = centerY - widthSin - heightCos

        // Top-Right Corner (halfWidth, -halfHeight)
        verticesBuffer[vertexOffset + 2] = centerX + widthCos + heightSin
        verticesBuffer[vertexOffset + 3] = centerY + widthSin - heightCos

        // Bottom-Right Corner (halfWidth, halfHeight)
        verticesBuffer[vertexOffset + 4] = centerX + widthCos - heightSin
        verticesBuffer[vertexOffset + 5] = centerY + widthSin + heightCos

        // Bottom-Left Corner (-halfWidth, halfHeight)
        verticesBuffer[vertexOffset + 6] = centerX - widthCos - heightSin
        verticesBuffer[vertexOffset + 7] = centerY - widthSin + heightCos
    }
}

private fun applyAlpha(rawColor: Int, alpha: Float): Int {
    if (alpha >= 1f) return rawColor
    val clampedAlpha = alpha.coerceAtLeast(0f)
    val a = (((rawColor ushr 24) and 0xFF) * clampedAlpha + 0.5f).toInt()
    return (a shl 24) or (rawColor and 0x00FFFFFF)
}

/** Number of 2D vertices per particle quad mesh (4 corners: TL, TR, BR, BL). */
internal const val VerticesPerQuad: Int = 4

/** Number of floating-point components per 2D vertex coordinate (X, Y). */
internal const val FloatsPerVertex: Int = 2

/** Total number of floats per quad for vertex positions or UV coordinates (8). */
internal const val FloatsPerQuad: Int = VerticesPerQuad * FloatsPerVertex

/** Number of triangle indices per particle quad (2 triangles * 3 vertices = 6). */
internal const val IndicesPerQuad: Int = 6

/**
 * Maximum number of particle quads drawn per `drawVertices` call (`8,192`), keeping vertex indices
 * within non-negative signed 16-bit `Short` values (`0..32,767`).
 */
internal const val MaxQuadsPerDrawCall: Int = (Short.MAX_VALUE + 1) / VerticesPerQuad

/** Number of bound values cached per sprite (`[left, top, right, bottom]`). */
private const val SpriteBoundsStride: Int = 4

private const val DegreesToRadians: Float = (PI / 180.0).toFloat()

private val EmptyShortArray = ShortArray(0)
