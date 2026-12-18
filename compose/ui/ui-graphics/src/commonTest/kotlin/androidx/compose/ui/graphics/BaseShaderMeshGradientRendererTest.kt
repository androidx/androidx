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

package androidx.compose.ui.graphics

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.EmptyCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BaseShaderMeshGradientRendererTest {

    @Test
    fun testReadPatchGeometryPacksCornersAndActiveHandlesScaledToBounds() {
        val renderer = RecordingShaderMeshGradientRenderer()
        val width = 200f
        val height = 100f
        val rows = 2
        val columns = 3
        val stride = columns + 1
        val config = MeshGradientConfig(rows = rows, columns = columns, hasBicubicColor = false)
        config.configure {
            for (r in 0..rows) {
                for (c in 0..columns) {
                    val id = r * stride + c + 1
                    setVertex(
                        row = r,
                        column = c,
                        position = Offset(c / columns.toFloat(), r / rows.toFloat()),
                        color = Color.Red,
                        leftControlPoint = Offset(-0.01f * id, 0.02f * id),
                        topControlPoint = Offset(0.03f * id, -0.04f * id),
                        rightControlPoint = Offset(0.05f * id, 0.06f * id),
                        bottomControlPoint = Offset(-0.07f * id, 0.08f * id),
                    )
                }
            }
        }

        drawRenderer(renderer, config, Size(width, height))

        assertEquals(rows * columns, renderer.recordedPatches.size)
        for (patchIdx in 0 until rows * columns) {
            val patch = renderer.recordedPatches[patchIdx]
            assertEquals(patchIdx, patch.patchIndex)
            assertEquals(24, patch.patchGeometry.size)

            val pr = patchIdx / columns
            val pc = patchIdx % columns
            val tl = (pr * stride + pc) * 2
            val tr = tl + 2
            val bl = ((pr + 1) * stride + pc) * 2
            val br = bl + 2

            val expected =
                floatArrayOf(
                    // [0] = (pA, pB)
                    config.positions[tl] * width,
                    config.positions[tl + 1] * height,
                    config.positions[tr] * width,
                    config.positions[tr + 1] * height,
                    // [1] = (pC, pD)
                    config.positions[bl] * width,
                    config.positions[bl + 1] * height,
                    config.positions[br] * width,
                    config.positions[br + 1] * height,
                    // [2] = (rA, lB)
                    config.rightBezierOffsets[tl] * width,
                    config.rightBezierOffsets[tl + 1] * height,
                    config.leftBezierOffsets[tr] * width,
                    config.leftBezierOffsets[tr + 1] * height,
                    // [3] = (rC, lD)
                    config.rightBezierOffsets[bl] * width,
                    config.rightBezierOffsets[bl + 1] * height,
                    config.leftBezierOffsets[br] * width,
                    config.leftBezierOffsets[br + 1] * height,
                    // [4] = (bA, bB)
                    config.bottomBezierOffsets[tl] * width,
                    config.bottomBezierOffsets[tl + 1] * height,
                    config.bottomBezierOffsets[tr] * width,
                    config.bottomBezierOffsets[tr + 1] * height,
                    // [5] = (tC, tD)
                    config.topBezierOffsets[bl] * width,
                    config.topBezierOffsets[bl + 1] * height,
                    config.topBezierOffsets[br] * width,
                    config.topBezierOffsets[br + 1] * height,
                )

            for (i in expected.indices) {
                assertEquals(expected[i], patch.patchGeometry[i], 1e-5f, "patch=$patchIdx idx=$i")
            }
        }
    }

    @Test
    fun testBilinearColorCoeffsMatchReferenceInterpolation() {
        verifyBilinearColorCoeffs(
            alphas = floatArrayOf(0.2f, 0.8f, 0.5f, 1.0f),
            expectOpaque = false,
        )
    }

    @Test
    fun testOpaqueBilinearColorCoeffsMatchReferenceInterpolation() {
        verifyBilinearColorCoeffs(alphas = floatArrayOf(1f), expectOpaque = true)
    }

    private fun verifyBilinearColorCoeffs(alphas: FloatArray, expectOpaque: Boolean) {
        val renderer = RecordingShaderMeshGradientRenderer()
        val rows = 2
        val columns = 3
        val config = MeshGradientConfig(rows = rows, columns = columns, hasBicubicColor = false)
        configurePaletteGrid(config, rows, columns, alphas)

        drawRenderer(renderer, config, Size(120f, 100f))
        assertBilinearCoeffsMatchReference(renderer, config, rows, columns, expectOpaque)
    }

    @Test
    fun testBicubicColorCoeffsMatchReferenceCatmullRom() {
        verifyBicubicColorCoeffs(alphas = floatArrayOf(0f, 1f, 0.4f, 0.9f), expectOpaque = false)
    }

    @Test
    fun testOpaqueBicubicColorCoeffsMatchReferenceCatmullRom() {
        verifyBicubicColorCoeffs(alphas = floatArrayOf(1f), expectOpaque = true)
    }

    private fun verifyBicubicColorCoeffs(alphas: FloatArray, expectOpaque: Boolean) {
        val renderer = RecordingShaderMeshGradientRenderer()
        val rows = 3
        val columns = 4
        val config = MeshGradientConfig(rows = rows, columns = columns, hasBicubicColor = true)
        configurePaletteGrid(config, rows, columns, alphas)

        drawRenderer(renderer, config, Size(160f, 120f))
        assertBicubicCoeffsMatchReference(renderer, config, rows, columns, expectOpaque)
    }

    @Test
    fun testBilinearIncrementalColorCacheUpdateMatchesReference() {
        verifyIncrementalColorCacheUpdate(hasBicubicColor = false)
    }

    @Test
    fun testBicubicIncrementalColorCacheUpdateMatchesReference() {
        verifyIncrementalColorCacheUpdate(hasBicubicColor = true)
    }

    private fun verifyIncrementalColorCacheUpdate(hasBicubicColor: Boolean) {
        val renderer = RecordingShaderMeshGradientRenderer()
        val rows = 2
        val columns = 3
        val stride = columns + 1
        val palette =
            listOf(Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.Yellow, Color.Magenta)
        val vertexColors = Array((rows + 1) * stride) { i -> palette[i % palette.size] }
        val config =
            MeshGradientConfig(rows = rows, columns = columns, hasBicubicColor = hasBicubicColor)

        fun configureFromColors() {
            config.configure {
                for (r in 0..rows) {
                    for (c in 0..columns) {
                        setVertex(
                            row = r,
                            column = c,
                            position = Offset(c / columns.toFloat(), r / rows.toFloat()),
                            color = vertexColors[r * stride + c],
                        )
                    }
                }
            }
        }

        fun assertCoeffs(expectOpaque: Boolean) {
            if (hasBicubicColor) {
                assertBicubicCoeffsMatchReference(renderer, config, rows, columns, expectOpaque)
            } else {
                assertBilinearCoeffsMatchReference(renderer, config, rows, columns, expectOpaque)
            }
        }

        // Frame 1 (cache == null): all vertices opaque.
        configureFromColors()
        drawRenderer(renderer, config, Size(120f, 100f))
        assertEquals(1, renderer.meshInstancesChangeCount)
        assertCoeffs(expectOpaque = true)

        // Frame 2 (cache != null): mutate a subset of vertices (opaque RGB update + translucent
        // updates) while keeping the remaining opaque vertices as cache hits.
        vertexColors[0 * stride + 1] = Color.White
        vertexColors[1 * stride + 2] = Color.Magenta.copy(alpha = 0.35f)
        vertexColors[2 * stride + 0] = Color.Cyan.copy(alpha = 0.7f)
        configureFromColors()
        drawRenderer(renderer, config, Size(120f, 100f))
        assertEquals(2, renderer.meshInstancesChangeCount)
        assertCoeffs(expectOpaque = false)

        // Frame 3 (cache != null): transition back to all-opaque with another partial update,
        // exercising reusable color coefficient buffers on subsequent draws.
        vertexColors[0 * stride + 0] = Color.Black
        vertexColors[1 * stride + 2] = Color.Yellow
        vertexColors[2 * stride + 0] = Color.Green
        configureFromColors()
        drawRenderer(renderer, config, Size(120f, 100f))
        assertEquals(3, renderer.meshInstancesChangeCount)
        assertCoeffs(expectOpaque = true)
    }

    private fun configurePaletteGrid(
        config: MeshGradientConfig,
        rows: Int,
        columns: Int,
        alphas: FloatArray,
    ) {
        val palette =
            listOf(Color.Red, Color.Green, Color.Blue, Color.Cyan, Color.Yellow, Color.Magenta)
        config.configure {
            for (r in 0..rows) {
                for (c in 0..columns) {
                    val idx = r * (columns + 1) + c
                    setVertex(
                        row = r,
                        column = c,
                        position = Offset(c / columns.toFloat(), r / rows.toFloat()),
                        color =
                            palette[idx % palette.size].copy(alpha = alphas[(r + c) % alphas.size]),
                    )
                }
            }
        }
    }

    private fun assertBilinearCoeffsMatchReference(
        renderer: RecordingShaderMeshGradientRenderer,
        config: MeshGradientConfig,
        rows: Int,
        columns: Int,
        expectOpaque: Boolean,
    ) {
        assertEquals(rows * columns, renderer.recordedPatches.size)
        assertFalse(renderer.lastMeshInstancesChange!!.hasBicubicColor)
        assertEquals(expectOpaque, renderer.lastMeshInstancesChange!!.isOpaque)

        val stride = columns + 1
        val okLabGrid =
            Array(config.colors.size) { i -> colorToOkLabComponents(Color(config.colors[i])) }
        val samples = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val channels = if (expectOpaque) 3 else 4

        for (patchIdx in 0 until rows * columns) {
            val patch = renderer.recordedPatches[patchIdx]
            assertEquals(patchIdx, patch.patchIndex)
            assertEquals(16, patch.patchColorCoeffs.size)

            val pr = patchIdx / columns
            val pc = patchIdx % columns
            val tl = pr * stride + pc
            val tr = tl + 1
            val bl = (pr + 1) * stride + pc
            val br = bl + 1

            for (u in samples) {
                for (v in samples) {
                    for (ch in 0 until channels) {
                        val left = okLabGrid[tl][ch] * (1f - v) + okLabGrid[bl][ch] * v
                        val right = okLabGrid[tr][ch] * (1f - v) + okLabGrid[br][ch] * v
                        val expected = left * (1f - u) + right * u

                        val c0 = patch.patchColorCoeffs[ch]
                        val cU = patch.patchColorCoeffs[4 + ch]
                        val cV = patch.patchColorCoeffs[8 + ch]
                        val cUV = patch.patchColorCoeffs[12 + ch]
                        val actual = (c0 + cU * u) + (cV + cUV * u) * v

                        assertEquals(expected, actual, 1e-5f, "patch=$patchIdx u=$u v=$v ch=$ch")
                    }
                }
            }
        }
    }

    private fun assertBicubicCoeffsMatchReference(
        renderer: RecordingShaderMeshGradientRenderer,
        config: MeshGradientConfig,
        rows: Int,
        columns: Int,
        expectOpaque: Boolean,
    ) {
        assertEquals(rows * columns, renderer.recordedPatches.size)
        assertTrue(renderer.lastMeshInstancesChange!!.hasBicubicColor)
        assertEquals(expectOpaque, renderer.lastMeshInstancesChange!!.isOpaque)

        val okLabGrid =
            Array(config.colors.size) { i -> colorToOkLabComponents(Color(config.colors[i])) }
        val samples = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        val channels = if (expectOpaque) 3 else 4

        for (patchIdx in 0 until rows * columns) {
            val patch = renderer.recordedPatches[patchIdx]
            assertEquals(patchIdx, patch.patchIndex)
            assertEquals(64, patch.patchColorCoeffs.size)

            val pr = patchIdx / columns
            val pc = patchIdx % columns

            for (u in samples) {
                val tu = catmullRomWeights(u)
                for (v in samples) {
                    val tv = catmullRomWeights(v)
                    for (ch in 0 until channels) {
                        var expected = 0f
                        for (r in 0 until 4) {
                            val row = (pr - 1 + r).coerceIn(0, rows)
                            var rowVal = 0f
                            for (c in 0 until 4) {
                                val col = (pc - 1 + c).coerceIn(0, columns)
                                rowVal += tu[c] * okLabGrid[row * (columns + 1) + col][ch]
                            }
                            expected += tv[r] * rowVal
                        }

                        val actual = evaluateHornerBicubic(patch.patchColorCoeffs, u, v, ch)
                        assertEquals(expected, actual, 1e-5f, "patch=$patchIdx u=$u v=$v ch=$ch")
                    }
                }
            }
        }
    }

    @Test
    fun testOpaqueDetectionAndMeshInstancesInvalidation() {
        val renderer = RecordingShaderMeshGradientRenderer()
        val config = MeshGradientConfig(rows = 1, columns = 1, hasBicubicColor = false)

        fun configureAll(color: Color, bottomRightAlpha: Float = color.alpha) {
            config.configure {
                setVertex(0, 0, Offset(0f, 0f), color)
                setVertex(0, 1, Offset(1f, 0f), color)
                setVertex(1, 0, Offset(0f, 1f), color)
                setVertex(1, 1, Offset(1f, 1f), color.copy(alpha = bottomRightAlpha))
            }
        }

        // Initial opaque bilinear draw triggers both geometry and mesh-instance creation.
        configureAll(Color.Red)
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(1, renderer.meshInstancesChangeCount)
        assertEquals(listOf("geometry", "meshInstances"), renderer.callbackOrder)
        assertTrue(renderer.lastMeshInstancesChange!!.isOpaque)
        assertFalse(renderer.lastMeshInstancesChange!!.hasBicubicColor)
        assertEquals(1, renderer.lastMeshInstancesChange!!.patchCount)

        // Steady-state redraw with updated opaque RGB color does not rebuild geometry or meshes.
        configureAll(Color.Blue)
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(1, renderer.meshInstancesChangeCount)
        assertTrue(renderer.callbackOrder.isEmpty())
        assertTrue(renderer.lastMeshInstancesChange!!.isOpaque)

        // Making a single vertex translucent flips isOpaque -> false and rebuilds mesh instances.
        configureAll(Color.Blue, bottomRightAlpha = 0.5f)
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(2, renderer.meshInstancesChangeCount)
        assertFalse(renderer.lastMeshInstancesChange!!.isOpaque)

        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(2, renderer.meshInstancesChangeCount)
        assertFalse(renderer.lastMeshInstancesChange!!.isOpaque)

        // Returning all vertices to alpha == 1.0 flips isOpaque -> true and rebuilds mesh
        // instances.
        configureAll(Color.Blue, bottomRightAlpha = 1f)
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(3, renderer.meshInstancesChangeCount)
        assertTrue(renderer.lastMeshInstancesChange!!.isOpaque)

        // Toggling hasBicubicColor rebuilds mesh instances and switches color uniform size 16 <->
        // 64.
        config.hasBicubicColor = true
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(4, renderer.meshInstancesChangeCount)
        assertTrue(renderer.lastMeshInstancesChange!!.hasBicubicColor)
        assertEquals(64, renderer.recordedPatches.last().patchColorCoeffs.size)

        config.hasBicubicColor = false
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(5, renderer.meshInstancesChangeCount)
        assertFalse(renderer.lastMeshInstancesChange!!.hasBicubicColor)
        assertEquals(16, renderer.recordedPatches.last().patchColorCoeffs.size)

        // Small resize within the same subdivision bucket rebuilds mesh instances, not geometry.
        drawRenderer(renderer, config, Size(101f, 101f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(6, renderer.meshInstancesChangeCount)
        assertEquals(listOf("meshInstances"), renderer.callbackOrder)
        assertEquals(Size(101f, 101f), renderer.lastMeshInstancesChange!!.bounds)

        // Changing patch count while staying in the same subdivision bucket (both clamp to
        // MinSubdivision = 4 at 20x20) isolates lastPatchCount != numberOfPatches without
        // triggering onGeometryChanged.
        drawRenderer(renderer, config, Size(20f, 20f))
        assertEquals(2, renderer.geometryChangeCount)
        assertEquals(7, renderer.meshInstancesChangeCount)
        assertEquals(listOf("geometry", "meshInstances"), renderer.callbackOrder)

        val grid2x2 = MeshGradientConfig(rows = 2, columns = 2, hasBicubicColor = false)
        grid2x2.configure {
            for (r in 0..2) {
                for (c in 0..2) {
                    setVertex(r, c, Offset(c * 0.5f, r * 0.5f), Color.Green)
                }
            }
        }
        drawRenderer(renderer, grid2x2, Size(20f, 20f))
        assertEquals(2, renderer.geometryChangeCount)
        assertEquals(8, renderer.meshInstancesChangeCount)
        assertEquals(listOf("meshInstances"), renderer.callbackOrder)
        assertEquals(4, renderer.lastMeshInstancesChange!!.patchCount)
    }

    @Test
    fun testSubdivisionChangesFireGeometryBeforeMeshInstances() {
        val renderer = RecordingShaderMeshGradientRenderer()
        val config = MeshGradientConfig(rows = 1, columns = 1, hasBicubicColor = false)
        config.configure {
            setVertex(0, 0, Offset(0f, 0f), Color.Red)
            setVertex(0, 1, Offset(1f, 0f), Color.Blue)
            setVertex(1, 0, Offset(0f, 1f), Color.Green)
            setVertex(1, 1, Offset(1f, 1f), Color.Yellow)
        }

        // Initial draw at 100x100 -> subdivisions (13, 13).
        drawRenderer(renderer, config, Size(100f, 100f))
        assertEquals(1, renderer.geometryChangeCount)
        assertEquals(1, renderer.meshInstancesChangeCount)
        assertEquals(listOf("geometry", "meshInstances"), renderer.callbackOrder)
        assertEquals(13, renderer.lastMeshInstancesChange!!.subdivisionsU)
        assertEquals(13, renderer.lastMeshInstancesChange!!.subdivisionsV)

        // U-only subdivision change (width 100 -> 120 => subdivisionsU 13 -> 15, V unchanged).
        drawRenderer(renderer, config, Size(120f, 100f))
        assertEquals(2, renderer.geometryChangeCount)
        assertEquals(2, renderer.meshInstancesChangeCount)
        assertEquals(listOf("geometry", "meshInstances"), renderer.callbackOrder)
        assertEquals(15, renderer.lastMeshInstancesChange!!.subdivisionsU)
        assertEquals(13, renderer.lastMeshInstancesChange!!.subdivisionsV)

        // V-only subdivision change (height 100 -> 140 => subdivisionsV 13 -> 18, U unchanged).
        drawRenderer(renderer, config, Size(120f, 140f))
        assertEquals(3, renderer.geometryChangeCount)
        assertEquals(3, renderer.meshInstancesChangeCount)
        assertEquals(listOf("geometry", "meshInstances"), renderer.callbackOrder)
        assertEquals(15, renderer.lastMeshInstancesChange!!.subdivisionsU)
        assertEquals(18, renderer.lastMeshInstancesChange!!.subdivisionsV)

        // Resize within the same (15, 18) subdivision bucket does not invoke onGeometryChanged.
        drawRenderer(renderer, config, Size(119f, 139f))
        assertEquals(3, renderer.geometryChangeCount)
        assertEquals(4, renderer.meshInstancesChangeCount)
        assertEquals(listOf("meshInstances"), renderer.callbackOrder)
    }

    @Test
    fun testFallbackShortCircuitsMeshPipeline() {
        val renderer = RecordingShaderMeshGradientRenderer(useFallback = true)
        val config = MeshGradientConfig(rows = 1, columns = 1, hasBicubicColor = false)
        config.configure {
            setVertex(0, 0, Offset(0f, 0f), Color.Red)
            setVertex(0, 1, Offset(1f, 0f), Color.Blue)
            setVertex(1, 0, Offset(0f, 1f), Color.Green)
            setVertex(1, 1, Offset(1f, 1f), Color.Yellow)
        }

        drawRenderer(renderer, config, Size(100f, 100f))

        assertEquals(1, renderer.fallbackDrawCount)
        assertEquals(0, renderer.geometryChangeCount)
        assertEquals(0, renderer.meshInstancesChangeCount)
        assertTrue(renderer.recordedPatches.isEmpty())
    }

    private fun drawRenderer(
        renderer: RecordingShaderMeshGradientRenderer,
        config: MeshGradientConfig,
        size: Size,
    ) {
        renderer.recordedPatches.clear()
        renderer.callbackOrder.clear()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, NoOpCanvas, size) {
            with(renderer) { draw(config) }
        }
    }

    private fun colorToOkLabComponents(color: Color): FloatArray {
        val okLab = color.convert(ColorSpaces.Oklab)
        return floatArrayOf(okLab.red, okLab.green, okLab.blue, okLab.alpha)
    }

    private fun catmullRomWeights(t: Float): FloatArray {
        val t2 = t * t
        val t3 = t2 * t
        return floatArrayOf(
            0.5f * (-t + 2f * t2 - t3),
            0.5f * (2f - 5f * t2 + 3f * t3),
            0.5f * (t + 4f * t2 - 3f * t3),
            0.5f * (-t2 + t3),
        )
    }

    private fun evaluateHornerBicubic(coeffs: FloatArray, u: Float, v: Float, ch: Int): Float {
        fun evalRow(row: Int): Float {
            val base = row * 16 + ch
            return ((coeffs[base + 12] * u + coeffs[base + 8]) * u + coeffs[base + 4]) * u +
                coeffs[base]
        }

        var c = evalRow(3)
        c = c * v + evalRow(2)
        c = c * v + evalRow(1)
        c = c * v + evalRow(0)
        return c
    }

    private data class MeshInstancesChange(
        val subdivisionsU: Int,
        val subdivisionsV: Int,
        val patchCount: Int,
        val bounds: Size,
        val hasBicubicColor: Boolean,
        val isOpaque: Boolean,
    )

    private class RecordedPatch(
        val patchIndex: Int,
        val patchGeometry: FloatArray,
        val patchColorCoeffs: FloatArray,
    )

    private class RecordingShaderMeshGradientRenderer(private val useFallback: Boolean = false) :
        BaseShaderMeshGradientRenderer() {
        var fallbackDrawCount = 0
        var geometryChangeCount = 0
        var meshInstancesChangeCount = 0
        var lastMeshInstancesChange: MeshInstancesChange? = null
        val callbackOrder = mutableListOf<String>()
        val recordedPatches = mutableListOf<RecordedPatch>()

        override fun DrawScope.drawFallbackIfNeeded(config: MeshGradientConfig): Boolean {
            if (!useFallback) return false
            fallbackDrawCount++
            return true
        }

        override fun onGeometryChanged(
            uvBuffer: FloatArray,
            indexBuffer: ShortArray,
            subdivisionsU: Int,
            subdivisionsV: Int,
        ) {
            geometryChangeCount++
            callbackOrder.add("geometry")
        }

        override fun onMeshInstancesChanged(
            subdivisionsU: Int,
            subdivisionsV: Int,
            patchCount: Int,
            bounds: Size,
            hasBicubicColor: Boolean,
            isOpaque: Boolean,
        ) {
            meshInstancesChangeCount++
            callbackOrder.add("meshInstances")
            lastMeshInstancesChange =
                MeshInstancesChange(
                    subdivisionsU,
                    subdivisionsV,
                    patchCount,
                    bounds,
                    hasBicubicColor,
                    isOpaque,
                )
        }

        override fun drawPatch(
            canvas: Canvas,
            patchIndex: Int,
            patchGeometry: FloatArray,
            patchColorCoeffs: FloatArray,
        ) {
            recordedPatches.add(
                RecordedPatch(
                    patchIndex = patchIndex,
                    patchGeometry = patchGeometry.copyOf(),
                    patchColorCoeffs = patchColorCoeffs.copyOf(),
                )
            )
        }
    }

    private object NoOpCanvas : Canvas by EmptyCanvas {
        override fun save() {}

        override fun restore() {}
    }
}
