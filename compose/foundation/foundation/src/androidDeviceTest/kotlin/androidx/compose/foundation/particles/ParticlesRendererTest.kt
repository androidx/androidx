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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TextureAtlas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ParticlesRendererTest {

    @Test
    fun build_unrotatedParticle_writesExpectedQuadVertices() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 100f
            particle.centerY = 200f
            particle.width = 20f
            particle.height = 10f
            particle.rotationDegrees = 0f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val vertices = mesh.verticesBuffer

        // TL(90, 195), TR(110, 195), BR(110, 205), BL(90, 205)
        assertEquals(90f, vertices[0], 0f)
        assertEquals(195f, vertices[1], 0f)
        assertEquals(110f, vertices[2], 0f)
        assertEquals(195f, vertices[3], 0f)
        assertEquals(110f, vertices[4], 0f)
        assertEquals(205f, vertices[5], 0f)
        assertEquals(90f, vertices[6], 0f)
        assertEquals(205f, vertices[7], 0f)
    }

    @Test
    fun build_rotatedParticle_writesExpectedQuadVertices() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 100f
            particle.centerY = 200f
            particle.width = 20f
            particle.height = 10f
            particle.rotationDegrees = 90f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val vertices = mesh.verticesBuffer

        // TL(105, 190), TR(105, 210), BR(95, 210), BL(95, 190)
        assertEquals(105f, vertices[0], 0.001f)
        assertEquals(190f, vertices[1], 0.001f)
        assertEquals(105f, vertices[2], 0.001f)
        assertEquals(210f, vertices[3], 0.001f)
        assertEquals(95f, vertices[4], 0.001f)
        assertEquals(210f, vertices[5], 0.001f)
        assertEquals(95f, vertices[6], 0.001f)
        assertEquals(190f, vertices[7], 0.001f)
    }

    @Test
    fun build_multipleSprites_writesSelectedSpriteTextureCoordinates() {
        val atlas =
            TextureAtlas(
                ImageBitmap(64, 32),
                listOf(IntRect(0, 0, 16, 16), IntRect(16, 8, 48, 24)),
            )
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
            particle.spriteIndex = 1
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val uvs = mesh.textureCoordinatesBuffer

        // TL(16, 8), TR(48, 8), BR(48, 24), BL(16, 24)
        assertEquals(16f, uvs[0], 0f)
        assertEquals(8f, uvs[1], 0f)
        assertEquals(48f, uvs[2], 0f)
        assertEquals(8f, uvs[3], 0f)
        assertEquals(48f, uvs[4], 0f)
        assertEquals(24f, uvs[5], 0f)
        assertEquals(16f, uvs[6], 0f)
        assertEquals(24f, uvs[7], 0f)
    }

    @Test
    fun build_negativeWidth_flipsHorizontalTextureCoordinates() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 50f
            particle.centerY = 50f
            particle.width = -20f
            particle.height = 10f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)

        // Quad vertices still use positive abs(width): [40..60] x [45..55]
        val vertices = mesh.verticesBuffer
        assertEquals(40f, vertices[0], 0f)
        assertEquals(45f, vertices[1], 0f)
        assertEquals(60f, vertices[4], 0f)
        assertEquals(55f, vertices[5], 0f)

        // Texture coordinates swap left/right (32, 0) while keeping top/bottom (0, 32)
        val uvs = mesh.textureCoordinatesBuffer
        assertEquals(32f, uvs[0], 0f)
        assertEquals(0f, uvs[1], 0f)
        assertEquals(0f, uvs[2], 0f)
        assertEquals(0f, uvs[3], 0f)
        assertEquals(0f, uvs[4], 0f)
        assertEquals(32f, uvs[5], 0f)
        assertEquals(32f, uvs[6], 0f)
        assertEquals(32f, uvs[7], 0f)
    }

    @Test
    fun build_negativeHeight_flipsVerticalTextureCoordinates() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 50f
            particle.centerY = 50f
            particle.width = 20f
            particle.height = -10f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)

        // Quad vertices still use positive abs(height): [40..60] x [45..55]
        val vertices = mesh.verticesBuffer
        assertEquals(40f, vertices[0], 0f)
        assertEquals(45f, vertices[1], 0f)
        assertEquals(60f, vertices[4], 0f)
        assertEquals(55f, vertices[5], 0f)

        // Texture coordinates keep left/right (0, 32) while swapping top/bottom (32, 0)
        val uvs = mesh.textureCoordinatesBuffer
        assertEquals(0f, uvs[0], 0f)
        assertEquals(32f, uvs[1], 0f)
        assertEquals(32f, uvs[2], 0f)
        assertEquals(32f, uvs[3], 0f)
        assertEquals(32f, uvs[4], 0f)
        assertEquals(0f, uvs[5], 0f)
        assertEquals(0f, uvs[6], 0f)
        assertEquals(0f, uvs[7], 0f)
    }

    @Test
    fun build_outOfBoundsSpriteIndex_skipsParticle() {
        val atlas = createTextureAtlas() // 1 sprite (valid index: 0)
        val state = ParticlesState(maxParticles = 2)

        state.spawn(2) { particle, _ ->
            particle.width = 20f
            particle.height = 20f
            particle.spriteIndex = if (spawnIndex == 0) -1 else atlas.spriteCount
        }

        val mesh = state.mesh
        mesh.build(state, atlas)

        assertEquals(0, mesh.quadCount)
    }

    @Test
    fun build_zeroWidthOrHeight_skipsParticle() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 2)

        state.spawn(2) { particle, _ ->
            particle.width = if (spawnIndex == 0) 0f else 10f
            particle.height = if (spawnIndex == 0) 10f else 0f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)

        assertEquals(0, mesh.quadCount)
    }

    @Test
    fun build_skippedParticle_packsRemainingQuadsInOrder() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 3)

        state.spawn(3) { particle, _ ->
            particle.centerX = 10f * (spawnIndex + 1)
            particle.width = 2f
            particle.height = 2f
            if (spawnIndex == 1) particle.spriteIndex = -1
        }

        val mesh = state.mesh
        mesh.build(state, atlas)

        assertEquals(2, mesh.quadCount)
        // Quad 0 is particle 0 (centerX = 10); quad 1 is particle 2 (centerX = 30).
        assertEquals(9f, mesh.verticesBuffer[0], 0f)
        assertEquals(29f, mesh.verticesBuffer[FloatsPerQuad], 0f)
    }

    @Test
    fun build_appliesAlphaToVertexColors() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
            particle.alpha = 0.5f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val colors = mesh.colorsBuffer

        val expectedColor = Color.Red.copy(alpha = 0.5f).toArgb()
        for (v in 0 until VerticesPerQuad) {
            assertEquals(expectedColor, colors[v])
        }
    }

    @Test
    fun build_semiTransparentColor_multipliesColorAlphaByParticleAlpha() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red.copy(alpha = 0.5f)
            particle.alpha = 0.5f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val colors = mesh.colorsBuffer

        val expectedColor = Color.Red.copy(alpha = 0.25f).toArgb()
        for (v in 0 until VerticesPerQuad) {
            assertEquals(expectedColor, colors[v])
        }
    }

    @Test
    fun build_alphaBelowZero_clampsToTransparent() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
            particle.alpha = -0.5f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val colors = mesh.colorsBuffer

        val transparentRed = Color.Red.copy(alpha = 0f).toArgb()
        for (v in 0 until VerticesPerQuad) {
            assertEquals(transparentRed, colors[v])
        }
    }

    @Test
    fun build_alphaAboveOne_clampsToOpaque() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
            particle.alpha = 1.5f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        val colors = mesh.colorsBuffer

        val opaqueRed = Color.Red.toArgb()
        for (v in 0 until VerticesPerQuad) {
            assertEquals(opaqueRed, colors[v])
        }
    }

    @Test
    fun build_differentAtlas_rebuildsMesh() {
        val atlas1 = TextureAtlas(ImageBitmap(16, 16), listOf(IntRect(0, 0, 16, 16)))
        val atlas2 = TextureAtlas(ImageBitmap(32, 32), listOf(IntRect(0, 0, 32, 32)))
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
        }

        val mesh = state.mesh
        mesh.build(state, atlas1)
        assertFalse(mesh.isDirty)
        assertEquals(16f, mesh.textureCoordinatesBuffer[2], 0f)

        // Passing a different TextureAtlas instance forces a rebuild even when isDirty is false
        mesh.build(state, atlas2)
        assertEquals(32f, mesh.textureCoordinatesBuffer[2], 0f)
    }

    @Test
    fun build_afterUpdate_rebuildsMesh() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)

        state.spawn(1) { particle, _ ->
            particle.centerX = 20f
            particle.width = 20f
            particle.height = 20f
        }

        val mesh = state.mesh
        mesh.build(state, atlas)
        assertFalse(mesh.isDirty)

        state.update(16_000_000L) { particle, _ -> particle.centerX = 30f }
        assertTrue(mesh.isDirty)

        mesh.build(state, atlas)
        // Top-left X: centerX (30) - halfWidth (10)
        assertEquals(20f, mesh.verticesBuffer[0], 0f)
    }

    @Test
    fun build_whenEmpty_keepsEmptyBuffers() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 16_384)
        val mesh = state.mesh

        assertEquals(0, mesh.capacity)
        mesh.build(state, atlas)

        assertEquals(0, mesh.capacity)
        assertEquals(0, mesh.quadCount)
        assertEquals(0, mesh.verticesBuffer.size)
        assertEquals(0, mesh.textureCoordinatesBuffer.size)
        assertEquals(0, mesh.colorsBuffer.size)
        assertEquals(0, mesh.indicesBuffer.size)
    }

    @Test
    fun build_growsMeshBuffersThroughCapacityTiers() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 16_384)
        val mesh = state.mesh

        val expectedTiers = listOf(1 to 64, 65 to 128, 129 to 1024, 1025 to 2048)
        for ((targetActiveCount, expectedCapacity) in expectedTiers) {
            state.spawn(targetActiveCount - state.activeCount) { particle, _ ->
                particle.width = 10f
                particle.height = 10f
            }
            mesh.build(state, atlas)

            assertEquals(expectedCapacity, mesh.capacity)
            assertEquals(targetActiveCount, mesh.quadCount)
            assertEquals(expectedCapacity * FloatsPerQuad, mesh.verticesBuffer.size)
            assertEquals(expectedCapacity * FloatsPerQuad, mesh.textureCoordinatesBuffer.size)
            assertEquals(expectedCapacity * IndicesPerQuad, mesh.indicesBuffer.size)
        }
    }

    @Test
    fun build_afterGrowth_populatesIndicesForExistingAndNewQuads() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 16_384)
        val mesh = state.mesh

        // Initial allocation (64) followed by growth (128).
        state.spawn(1) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
        }
        mesh.build(state, atlas)
        state.spawn(64) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
        }
        mesh.build(state, atlas)

        // Check quad 0 (copied prefix), quad 64 (first newly filled quad), and quad 127 (last).
        for (quad in listOf(0, 64, 127)) {
            val indexOffset = quad * IndicesPerQuad
            val vertexOffset = quad * VerticesPerQuad
            assertEquals((vertexOffset + 0).toShort(), mesh.indicesBuffer[indexOffset + 0])
            assertEquals((vertexOffset + 1).toShort(), mesh.indicesBuffer[indexOffset + 1])
            assertEquals((vertexOffset + 2).toShort(), mesh.indicesBuffer[indexOffset + 2])
            assertEquals((vertexOffset + 0).toShort(), mesh.indicesBuffer[indexOffset + 3])
            assertEquals((vertexOffset + 2).toShort(), mesh.indicesBuffer[indexOffset + 4])
            assertEquals((vertexOffset + 3).toShort(), mesh.indicesBuffer[indexOffset + 5])
        }
    }

    @Test
    fun build_clampsMeshCapacityToMaxParticles() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 500)
        val mesh = state.mesh

        state.spawn(129) { particle, _ ->
            particle.width = 10f
            particle.height = 10f
        }
        mesh.build(state, atlas)

        assertEquals(500, mesh.capacity)
    }

    @Test
    fun drawParticles_rendersSpriteWithColorTint() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
        }

        val targetBitmap = ImageBitmap(20, 20)
        val drawScope = CanvasDrawScope()
        drawScope.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(targetBitmap),
            size = Size(20f, 20f),
        ) {
            drawParticles(state = state, textureAtlas = atlas)
        }

        val pixelMap = targetBitmap.toPixelMap()
        // Center of the particle (10, 10) is tinted Red
        assertEqualsWithTolerance(Color.Red, pixelMap[10, 10])
        // Outside the particle quad (1, 1) remains transparent
        assertEquals(Color.Transparent, pixelMap[1, 1])
    }

    @Test
    fun drawParticles_withBlendMode_compositesParticles() {
        val atlas = createTextureAtlas()
        val state = ParticlesState(maxParticles = 1)
        state.spawn(1) { particle, _ ->
            particle.centerX = 10f
            particle.centerY = 10f
            particle.width = 10f
            particle.height = 10f
            particle.color = Color.Red
        }

        val targetBitmap = ImageBitmap(20, 20)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(targetBitmap),
            size = Size(20f, 20f),
        ) {
            drawRect(color = Color.Green)
            drawParticles(state = state, textureAtlas = atlas, blendMode = BlendMode.Plus)
        }

        val pixelMap = targetBitmap.toPixelMap()
        // Additive blend of Red particle over Green background produces Yellow
        assertEqualsWithTolerance(Color.Yellow, pixelMap[10, 10])
        assertEqualsWithTolerance(Color.Green, pixelMap[1, 1])
    }

    @Test
    fun drawParticles_aboveSingleDrawCallLimit_batchesAndDrawsAllQuads() {
        val atlas = createTextureAtlas()
        val particleCount = MaxQuadsPerDrawCall + 1
        val state = ParticlesState(maxParticles = particleCount)
        state.spawn(particleCount) { particle, _ ->
            val isSecondBatch = spawnIndex == MaxQuadsPerDrawCall
            particle.centerX = if (isSecondBatch) 15f else 5f
            particle.centerY = 10f
            particle.width = 6f
            particle.height = 6f
            particle.color = if (isSecondBatch) Color.Blue else Color.Red
        }

        val targetBitmap = ImageBitmap(20, 20)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(targetBitmap),
            size = Size(20f, 20f),
        ) {
            drawParticles(state = state, textureAtlas = atlas)
        }

        assertEquals(particleCount, state.mesh.quadCount)
        assertEquals(MaxQuadsPerDrawCall * IndicesPerQuad, state.mesh.indicesBuffer.size)
        val pixelMap = targetBitmap.toPixelMap()
        assertEqualsWithTolerance(Color.Red, pixelMap[5, 10])
        assertEqualsWithTolerance(Color.Blue, pixelMap[15, 10])
    }

    private fun createTextureAtlas(): TextureAtlas {
        val bitmap = ImageBitmap(32, 32)
        Canvas(bitmap).drawRect(0f, 0f, 32f, 32f, Paint().apply { color = Color.White })
        return TextureAtlas(bitmap, listOf(IntRect(0, 0, 32, 32)))
    }

    private fun assertEqualsWithTolerance(
        expected: Color,
        actual: Color,
        tolerance: Float = 0.01f,
    ) {
        assertEquals(expected.red, actual.red, tolerance)
        assertEquals(expected.green, actual.green, tolerance)
        assertEquals(expected.blue, actual.blue, tolerance)
        assertEquals(expected.alpha, actual.alpha, tolerance)
    }
}
