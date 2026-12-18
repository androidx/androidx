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

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * Platform-independent [MeshGradientRenderer] that renders a mesh gradient with a GPU mesh, where
 * the bicubic Bezier surface evaluation and per-pixel color interpolation are performed by a
 * backend mesh shader.
 *
 * All of the platform-neutral work lives here: adaptive subdivision, the uv/index geometry, the
 * OkLab color conversion (with a per-point cache), and assembling each patch's packed geometry and
 * precomputed polynomial color uniforms. The backend supplies only the mesh creation and draw calls
 * through [onGeometryChanged], [onMeshInstancesChanged] and [drawPatch].
 *
 * Subclasses are stateful and reuse their mesh objects and buffers across frames; this base reuses
 * the per-patch uniform buffers to avoid per-frame allocations.
 */
internal abstract class BaseShaderMeshGradientRenderer : MeshGradientRenderer {

    private var lastSubdivisionU: Int = -1
    private var lastSubdivisionV: Int = -1

    private var uvBuffArray: FloatArray? = null
    private var indicesArray: ShortArray? = null

    private var lastMeshSize: Size = Size.Unspecified
    private var lastPatchCount: Int = -1
    private var lastHasBicubicColor: Boolean = false
    private var lastIsOpaque: Boolean = false

    private var baseMeshColorsOkLab = FloatArray(0)

    // Cached colors array from the last draw call to compare against and avoid color conversions if
    // a point's color is unchanged.
    private var cachedBaseMeshColors: IntArray? = null

    // Reusable per-patch uniform buffers:
    // - patchGeometry: 6 float4s (24 floats) packing the 4 patch corners and 8 active Bezier
    //   handles.
    // - patchBilinearColorCoeffs: lazily allocated 4 float4s (16 floats) holding bilinear
    //   difference coefficients [c0, cU, cV, cUV] in OkLab.
    // - patchBicubicColorCoeffs / patchBicubicTemp: lazily allocated 16 float4s (64 floats) each
    //   for computing and holding Catmull-Rom monomial coefficients for sequential Horner
    //   evaluation in OkLab.
    private val patchGeometry = FloatArray(24)
    private var patchBilinearColorCoeffs: FloatArray? = null
    private var patchBicubicColorCoeffs: FloatArray? = null
    private var patchBicubicTemp: FloatArray? = null

    /**
     * Gives the backend a chance to draw the gradient itself (e.g. a software-canvas fallback) and
     * skip the mesh pipeline. Returns true if the [config] was fully handled; false to proceed with
     * the mesh path. Defaults to always using the mesh path.
     */
    protected open fun DrawScope.drawFallbackIfNeeded(config: MeshGradientConfig): Boolean = false

    /**
     * Notifies the backend that the mesh geometry (the uv/index buffers) changed because the
     * subdivisions changed, so it should rebuild any buffers derived from them. Not called on a
     * pure size or patch-count change, so the buffers can be reused across resizes.
     *
     * @param uvBuffer Per-vertex uv coordinates, `subdivisionsU * subdivisionsV * 2` floats.
     * @param indexBuffer Triangle indices into the vertex arrays.
     * @param subdivisionsU The number of horizontal subdivisions.
     * @param subdivisionsV The number of vertical subdivisions.
     */
    protected abstract fun onGeometryChanged(
        uvBuffer: FloatArray,
        indexBuffer: ShortArray,
        subdivisionsU: Int,
        subdivisionsV: Int,
    )

    /**
     * Notifies the backend that its cached mesh instances must be (re)built because the
     * subdivisions, [patchCount], [bounds], or shader variant ([hasBicubicColor] / [isOpaque])
     * changed. When the subdivisions changed, [onGeometryChanged] is called first, so the latest
     * geometry buffers are available.
     *
     * @param subdivisionsU The number of horizontal subdivisions.
     * @param subdivisionsV The number of vertical subdivisions.
     * @param patchCount The number of patches (`rows * columns`).
     * @param bounds The size of the area the gradient is drawn into.
     * @param hasBicubicColor Whether bicubic (Catmull-Rom) rather than bilinear color interpolation
     *   is active.
     * @param isOpaque Whether every vertex color in the mesh has alpha == 1.0.
     */
    protected abstract fun onMeshInstancesChanged(
        subdivisionsU: Int,
        subdivisionsV: Int,
        patchCount: Int,
        bounds: Size,
        hasBicubicColor: Boolean,
        isOpaque: Boolean,
    )

    /**
     * Sets the per-patch uniforms on the backend's cached mesh for [patchIndex] and draws it.
     *
     * Note that [patchGeometry] and [patchColorCoeffs] are internal reusable buffers overwritten on
     * subsequent [drawPatch] calls. Implementations must consume or copy their contents
     * synchronously rather than retaining references to the arrays.
     *
     * @param canvas The canvas to draw into.
     * @param patchIndex The index of the patch to draw.
     * @param patchGeometry Packed geometry uniform (24 floats = 6 `float4`s), scaled to bounds:
     *   `[0] = (pA, pB)`, `[1] = (pC, pD)`, `[2] = (rA, lB)`, `[3] = (rC, lD)`, `[4] = (bA, bB)`,
     *   `[5] = (tC, tD)`.
     * @param patchColorCoeffs Precomputed OkLab color polynomial coefficients: 16 floats (4
     *   `float4`s `[c0, cU, cV, cUV]`) when `hasBicubicColor` (from [onMeshInstancesChanged]) is
     *   false, or 64 floats (16 `float4`s indexed `vPow * 4 + uPow`) when it is true. When
     *   `isOpaque` (from [onMeshInstancesChanged]) is true, only the first 3 channels (`L`, `a`,
     *   `b`) of each `float4` are updated; the 4th (alpha) lane is undefined and must not be read.
     */
    protected abstract fun drawPatch(
        canvas: Canvas,
        patchIndex: Int,
        patchGeometry: FloatArray,
        patchColorCoeffs: FloatArray,
    )

    override fun DrawScope.draw(config: MeshGradientConfig) {
        if (drawFallbackIfNeeded(config)) return

        val (subdivisionsU, subdivisionsV) =
            calculateMeshGradientSubdivisions(config.rows, config.columns, config.positions, size)

        val subdivisionsChanged =
            lastSubdivisionU != subdivisionsU || lastSubdivisionV != subdivisionsV
        if (uvBuffArray == null || indicesArray == null || subdivisionsChanged) {
            buildVertexAndIndexBuffer(subdivisionsU, subdivisionsV)
            onGeometryChanged(uvBuffArray!!, indicesArray!!, subdivisionsU, subdivisionsV)
            lastSubdivisionU = subdivisionsU
            lastSubdivisionV = subdivisionsV
        }

        val colorsArraySize = (config.rows + 1) * (config.columns + 1) * 4
        if (baseMeshColorsOkLab.size != colorsArraySize) {
            baseMeshColorsOkLab = FloatArray(colorsArraySize)
            cachedBaseMeshColors = null
        }
        val isOpaque = convertBaseMeshColorsToOkLab(config.colors, baseMeshColorsOkLab)

        val numberOfPatches = config.rows * config.columns
        val hasBicubicColor = config.hasBicubicColor
        if (
            subdivisionsChanged ||
                size != lastMeshSize ||
                lastPatchCount != numberOfPatches ||
                lastHasBicubicColor != hasBicubicColor ||
                lastIsOpaque != isOpaque
        ) {
            onMeshInstancesChanged(
                subdivisionsU,
                subdivisionsV,
                numberOfPatches,
                size,
                hasBicubicColor,
                isOpaque,
            )
            lastMeshSize = size
            lastPatchCount = numberOfPatches
            lastHasBicubicColor = hasBicubicColor
            lastIsOpaque = isOpaque
        }

        val bicubicTemp: FloatArray?
        val colorCoeffs: FloatArray
        if (hasBicubicColor) {
            colorCoeffs =
                patchBicubicColorCoeffs ?: FloatArray(64).also { patchBicubicColorCoeffs = it }
            bicubicTemp = patchBicubicTemp ?: FloatArray(64).also { patchBicubicTemp = it }
        } else {
            colorCoeffs =
                patchBilinearColorCoeffs ?: FloatArray(16).also { patchBilinearColorCoeffs = it }
            bicubicTemp = null
        }
        var patchIdx = 0
        for (patchRow in 0 until config.rows) {
            for (patchCol in 0 until config.columns) {
                readPatchGeometry(
                    patchRow,
                    patchCol,
                    config.columns,
                    config.positions,
                    config.leftBezierOffsets,
                    config.rightBezierOffsets,
                    config.topBezierOffsets,
                    config.bottomBezierOffsets,
                    size,
                    patchGeometry,
                )
                if (bicubicTemp != null) {
                    computeBicubicColorCoeffs(
                        patchRow,
                        patchCol,
                        config.rows,
                        config.columns,
                        baseMeshColorsOkLab,
                        isOpaque,
                        bicubicTemp,
                        colorCoeffs,
                    )
                } else {
                    computeBilinearColorCoeffs(
                        patchRow,
                        patchCol,
                        config.columns,
                        baseMeshColorsOkLab,
                        isOpaque,
                        colorCoeffs,
                    )
                }

                drawPatch(drawContext.canvas, patchIdx, patchGeometry, colorCoeffs)
                patchIdx++
            }
        }
    }

    /** Builds the per-vertex uv coordinates and the triangle index buffer for the subdivisions. */
    private fun buildVertexAndIndexBuffer(tesselationFactorU: Int, tesselationFactorV: Int) {
        val vertexCount = tesselationFactorU * tesselationFactorV
        val uvBuffArray = FloatArray(vertexCount * 2)
        val indicesArray = ShortArray((tesselationFactorU - 1) * (tesselationFactorV - 1) * 6)

        var indicesWriteIndex = 0
        for (u in 0..<tesselationFactorU) {
            for (v in 0..<tesselationFactorV) {
                val uvWriteIndex = (u * (tesselationFactorV) + v) * 2
                uvBuffArray[uvWriteIndex] = u.toFloat() / (tesselationFactorU - 1).toFloat()
                uvBuffArray[uvWriteIndex + 1] = v.toFloat() / (tesselationFactorV - 1).toFloat()

                if (u < tesselationFactorU - 1 && v < tesselationFactorV - 1) {
                    indicesArray[indicesWriteIndex] = (u * (tesselationFactorV) + v).toShort()
                    indicesArray[indicesWriteIndex + 1] =
                        ((u + 1) * (tesselationFactorV) + v).toShort()
                    indicesArray[indicesWriteIndex + 2] =
                        (u * (tesselationFactorV) + (v + 1)).toShort()

                    indicesArray[indicesWriteIndex + 3] =
                        (u * (tesselationFactorV) + (v + 1)).toShort()
                    indicesArray[indicesWriteIndex + 4] =
                        ((u + 1) * (tesselationFactorV) + v).toShort()
                    indicesArray[indicesWriteIndex + 5] =
                        ((u + 1) * (tesselationFactorV) + (v + 1)).toShort()
                    indicesWriteIndex += 6
                }
            }
        }

        this.uvBuffArray = uvBuffArray
        this.indicesArray = indicesArray
    }

    /**
     * Converts any changed vertex colors in [inputArray] to OkLab in [outArray] and returns whether
     * all vertices are fully opaque (alpha == 0xFF).
     */
    private fun convertBaseMeshColorsToOkLab(inputArray: IntArray, outArray: FloatArray): Boolean {
        var allOpaque = true
        val cache = cachedBaseMeshColors
        if (cache == null) {
            // Since we do not have any cached color, convert all colors without any comparison.
            // This will usually be the case when drawing the gradient for the first time.
            val newCache = IntArray(inputArray.size)
            for (i in inputArray.indices) {
                val argb = inputArray[i]
                if ((argb ushr 24) != 0xFF) allOpaque = false
                val color = Color(argb).convert(ColorSpaces.Oklab)
                outArray[i * 4 + 0] = color.red // L
                outArray[i * 4 + 1] = color.green // a
                outArray[i * 4 + 2] = color.blue // b
                outArray[i * 4 + 3] = color.alpha
                newCache[i] = argb
            }
            cachedBaseMeshColors = newCache
        } else {
            for (i in inputArray.indices) {
                val argb = inputArray[i]
                if ((argb ushr 24) != 0xFF) allOpaque = false
                if (cache[i] == argb) continue
                val color = Color(argb).convert(ColorSpaces.Oklab)
                outArray[i * 4 + 0] = color.red // L
                outArray[i * 4 + 1] = color.green // a
                outArray[i * 4 + 2] = color.blue // b
                outArray[i * 4 + 3] = color.alpha
                cache[i] = argb
            }
        }
        return allOpaque
    }

    /**
     * Packs the 4 corner positions and the 8 active Bezier control offsets of a patch (scaled by
     * [size]) into [outArray] as 6 `float4`s (24 floats):
     * - `[0] = (pA, pB)`, `[1] = (pC, pD)`
     * - `[2] = (rA, lB)`, `[3] = (rC, lD)`
     * - `[4] = (bA, bB)`, `[5] = (tC, tD)`
     */
    private fun readPatchGeometry(
        patchRow: Int,
        patchCol: Int,
        columns: Int,
        positions: FloatArray,
        leftBezierOffsets: FloatArray,
        rightBezierOffsets: FloatArray,
        topBezierOffsets: FloatArray,
        bottomBezierOffsets: FloatArray,
        size: Size,
        outArray: FloatArray,
    ) {
        val strideWidth = columns + 1

        val topLeftIdx = (patchRow * strideWidth + patchCol) * 2
        val topRightIdx = topLeftIdx + 2
        val bottomLeftIdx = ((patchRow + 1) * strideWidth + patchCol) * 2
        val bottomRightIdx = bottomLeftIdx + 2

        val w = size.width
        val h = size.height

        // Corners: (pA, pB) and (pC, pD)
        outArray[0] = positions[topLeftIdx] * w
        outArray[1] = positions[topLeftIdx + 1] * h
        outArray[2] = positions[topRightIdx] * w
        outArray[3] = positions[topRightIdx + 1] * h
        outArray[4] = positions[bottomLeftIdx] * w
        outArray[5] = positions[bottomLeftIdx + 1] * h
        outArray[6] = positions[bottomRightIdx] * w
        outArray[7] = positions[bottomRightIdx + 1] * h

        // Horizontal handles: (rA, lB) and (rC, lD)
        outArray[8] = rightBezierOffsets[topLeftIdx] * w
        outArray[9] = rightBezierOffsets[topLeftIdx + 1] * h
        outArray[10] = leftBezierOffsets[topRightIdx] * w
        outArray[11] = leftBezierOffsets[topRightIdx + 1] * h
        outArray[12] = rightBezierOffsets[bottomLeftIdx] * w
        outArray[13] = rightBezierOffsets[bottomLeftIdx + 1] * h
        outArray[14] = leftBezierOffsets[bottomRightIdx] * w
        outArray[15] = leftBezierOffsets[bottomRightIdx + 1] * h

        // Vertical handles: (bA, bB) and (tC, tD)
        outArray[16] = bottomBezierOffsets[topLeftIdx] * w
        outArray[17] = bottomBezierOffsets[topLeftIdx + 1] * h
        outArray[18] = bottomBezierOffsets[topRightIdx] * w
        outArray[19] = bottomBezierOffsets[topRightIdx + 1] * h
        outArray[20] = topBezierOffsets[bottomLeftIdx] * w
        outArray[21] = topBezierOffsets[bottomLeftIdx + 1] * h
        outArray[22] = topBezierOffsets[bottomRightIdx] * w
        outArray[23] = topBezierOffsets[bottomRightIdx + 1] * h
    }

    /**
     * Precomputes the bilinear difference basis `[c0, cU, cV, cUV]` in OkLab for the 4 corners of a
     * patch so the fragment shader evaluates `(c0 + cU * u) + (cV + cUV * u) * v` in 3 FMAs.
     */
    private fun computeBilinearColorCoeffs(
        patchRow: Int,
        patchCol: Int,
        columns: Int,
        okLabColors: FloatArray,
        isOpaque: Boolean,
        outCoeffs: FloatArray,
    ) {
        val strideWidth = columns + 1

        val topLeftIdx = (patchRow * strideWidth + patchCol) * 4
        val topRightIdx = topLeftIdx + 4
        val bottomLeftIdx = ((patchRow + 1) * strideWidth + patchCol) * 4
        val bottomRightIdx = bottomLeftIdx + 4

        val channels = if (isOpaque) 3 else 4
        for (ch in 0 until channels) {
            val pA = okLabColors[topLeftIdx + ch]
            val pB = okLabColors[topRightIdx + ch]
            val pC = okLabColors[bottomLeftIdx + ch]
            val pD = okLabColors[bottomRightIdx + ch]
            outCoeffs[ch] = pA
            outCoeffs[4 + ch] = pB - pA
            outCoeffs[8 + ch] = pC - pA
            outCoeffs[12 + ch] = pA - pB - pC + pD
        }
    }

    /**
     * Precomputes the 4x4 Catmull-Rom monomial polynomial matrix `A = (0.5 * M) * C * (0.5 * M)^T`
     * for a patch and its immediate neighbors in OkLab so the fragment shader evaluates
     * `sum_{r=0..3} v^r * sum_{c=0..3} u^c * A[r*4 + c]` via sequential Horner's method with 15
     * FMAs and zero per-pixel basis weight math.
     */
    private fun computeBicubicColorCoeffs(
        patchRow: Int,
        patchCol: Int,
        rows: Int,
        columns: Int,
        okLabColors: FloatArray,
        isOpaque: Boolean,
        temp: FloatArray,
        outCoeffs: FloatArray,
    ) {
        val strideWidth = columns + 1
        val channels = if (isOpaque) 3 else 4

        val col0 = (patchCol - 1).coerceIn(0, columns)
        val col1 = patchCol
        val col2 = patchCol + 1
        val col3 = (patchCol + 2).coerceIn(0, columns)

        // Horizontal Catmull-Rom transform: row -> u monomial powers [1, u, u^2, u^3]
        for (r in 0 until 4) {
            val row = (patchRow - 1 + r).coerceIn(0, rows)
            val rowStart = row * strideWidth
            val i0 = (rowStart + col0) * 4
            val i1 = (rowStart + col1) * 4
            val i2 = (rowStart + col2) * 4
            val i3 = (rowStart + col3) * 4
            val dstBase = r * 16
            for (ch in 0 until channels) {
                val p0 = okLabColors[i0 + ch]
                val p1 = okLabColors[i1 + ch]
                val p2 = okLabColors[i2 + ch]
                val p3 = okLabColors[i3 + ch]
                temp[dstBase + ch] = p1
                temp[dstBase + 4 + ch] = 0.5f * (-p0 + p2)
                temp[dstBase + 8 + ch] = p0 - 2.5f * p1 + 2.0f * p2 - 0.5f * p3
                temp[dstBase + 12 + ch] = -0.5f * p0 + 1.5f * p1 - 1.5f * p2 + 0.5f * p3
            }
        }

        // Vertical Catmull-Rom transform: uPow columns -> v monomial powers [1, v, v^2, v^3]
        for (uPow in 0 until 4) {
            val colOff = uPow * 4
            for (ch in 0 until channels) {
                val q0 = temp[colOff + ch]
                val q1 = temp[16 + colOff + ch]
                val q2 = temp[32 + colOff + ch]
                val q3 = temp[48 + colOff + ch]
                outCoeffs[colOff + ch] = q1
                outCoeffs[16 + colOff + ch] = 0.5f * (-q0 + q2)
                outCoeffs[32 + colOff + ch] = q0 - 2.5f * q1 + 2.0f * q2 - 0.5f * q3
                outCoeffs[48 + colOff + ch] = -0.5f * q0 + 1.5f * q1 - 1.5f * q2 + 0.5f * q3
            }
        }
    }
}
