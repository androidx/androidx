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

import android.graphics.BlendMode
import android.graphics.Mesh
import android.graphics.MeshSpecification
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.DrawScope
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import org.intellij.lang.annotations.Language

/**
 * API 34+ [BaseShaderMeshGradientRenderer] that renders a mesh gradient using Android's `Mesh` API
 * (available from API 34).
 *
 * This API leverages Android's `Mesh` API to render a zero-twist bicubic Bezier patch mesh. Each
 * patch is defined by 4 corner points, 8 active Bezier handles packed into `patchGeometry[6]`, and
 * precomputed OkLab color polynomial coefficients (`patchColors[4]` for bilinear or
 * `patchColors[16]` for bicubic Catmull-Rom). Per-pixel shading is performed by specialized cached
 * [MeshSpecification] shaders; the platform-neutral setup lives in
 * [BaseShaderMeshGradientRenderer].
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class MeshGradientRendererV34Impl : BaseShaderMeshGradientRenderer() {
    private val paint = Paint()
    private val boundsRect = RectF()

    // Mesh instances once created for a patch are stored here for reuse in subsequent draw calls.
    private var meshObjects: Array<Mesh>? = null

    private var vertexDataBuffer: ByteBuffer? = null
    private var indexBuffer: ShortBuffer? = null

    // In case the canvas is not hardware-accelerated, we use this renderer instance that uses
    // `drawVertices` to draw the mesh.
    private var meshGradientFallbackRendererImpl: MeshGradientRenderer? = null

    override fun DrawScope.drawFallbackIfNeeded(config: MeshGradientConfig): Boolean {
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) return false
        // Fallback to `drawVertices` since it is supported on a software backed canvas.
        val fallback =
            meshGradientFallbackRendererImpl
                ?: MeshGradientRendererImpl().also { meshGradientFallbackRendererImpl = it }
        with(fallback) { draw(config) }
        return true
    }

    override fun onGeometryChanged(
        uvBuffer: FloatArray,
        indexBuffer: ShortArray,
        subdivisionsU: Int,
        subdivisionsV: Int,
    ) {
        vertexDataBuffer =
            ByteBuffer.allocateDirect(uvBuffer.size * 4).apply {
                order(ByteOrder.nativeOrder())
                asFloatBuffer().put(uvBuffer)
                position(0)
            }
        this.indexBuffer =
            ByteBuffer.allocateDirect(indexBuffer.size * 2)
                .apply {
                    order(ByteOrder.nativeOrder())
                    asShortBuffer().put(indexBuffer)
                    position(0)
                }
                .asShortBuffer()
    }

    override fun onMeshInstancesChanged(
        subdivisionsU: Int,
        subdivisionsV: Int,
        patchCount: Int,
        bounds: Size,
        hasBicubicColor: Boolean,
        isOpaque: Boolean,
    ) {
        val vertexDataBuffer = this.vertexDataBuffer ?: return
        val indexBuffer = this.indexBuffer ?: return
        val vertexCount = subdivisionsU * subdivisionsV
        val spec = meshSpecificationFor(hasBicubicColor, isOpaque)
        boundsRect.set(0f, 0f, bounds.width, bounds.height)
        meshObjects =
            Array(patchCount) {
                Mesh(spec, Mesh.TRIANGLES, vertexDataBuffer, vertexCount, indexBuffer, boundsRect)
            }
    }

    override fun drawPatch(
        canvas: Canvas,
        patchIndex: Int,
        patchGeometry: FloatArray,
        patchColorCoeffs: FloatArray,
    ) {
        val mesh = meshObjects!![patchIndex]

        mesh.setFloatUniform("patchGeometry", patchGeometry)
        mesh.setFloatUniform("patchColors", patchColorCoeffs)

        // Using BlendMode.DST since this argument dictates blending with mesh primitives as the
        // destination color and paint's color/shader as the source color.
        canvas.nativeCanvas.drawMesh(mesh, BlendMode.DST, paint)
    }

    private companion object {
        private const val Stride = 8

        private val attributes =
            arrayOf(MeshSpecification.Attribute(MeshSpecification.TYPE_FLOAT2, 0, "uv"))

        private val varyings =
            arrayOf(MeshSpecification.Varying(MeshSpecification.TYPE_FLOAT2, "uv"))

        private val linearSrgbColorSpace = ColorSpaces.LinearSrgb.toAndroidColorSpace()

        private val bilinearOpaqueSpec by
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                makeMeshSpec(
                    BilinearOpaqueFragmentShaderSource,
                    MeshSpecification.ALPHA_TYPE_OPAQUE,
                )
            }

        private val bilinearTranslucentSpec by
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                makeMeshSpec(
                    BilinearTranslucentFragmentShaderSource,
                    MeshSpecification.ALPHA_TYPE_UNPREMULTIPLIED,
                )
            }

        private val bicubicOpaqueSpec by
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                makeMeshSpec(BicubicOpaqueFragmentShaderSource, MeshSpecification.ALPHA_TYPE_OPAQUE)
            }

        private val bicubicTranslucentSpec by
            lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
                makeMeshSpec(
                    BicubicTranslucentFragmentShaderSource,
                    MeshSpecification.ALPHA_TYPE_UNPREMULTIPLIED,
                )
            }

        private fun meshSpecificationFor(
            hasBicubicColor: Boolean,
            isOpaque: Boolean,
        ): MeshSpecification =
            if (hasBicubicColor) {
                if (isOpaque) bicubicOpaqueSpec else bicubicTranslucentSpec
            } else {
                if (isOpaque) bilinearOpaqueSpec else bilinearTranslucentSpec
            }

        private fun makeMeshSpec(fragmentShader: String, alphaType: Int): MeshSpecification =
            MeshSpecification.make(
                attributes,
                Stride,
                varyings,
                VertexShaderSource,
                fragmentShader,
                linearSrgbColorSpace,
                alphaType,
            )
    }
}

/**
 * Evaluates the zero-twist bicubic Bezier patch directly in Hermite/Coons form from the 6 packed
 * `float4` geometry uniforms:
 * - `patchGeometry[0]` = `(pA, pB)`
 * - `patchGeometry[1]` = `(pC, pD)`
 * - `patchGeometry[2]` = `(rA, lB)`
 * - `patchGeometry[3]` = `(rC, lD)`
 * - `patchGeometry[4]` = `(bA, bB)`
 * - `patchGeometry[5]` = `(tC, tD)`
 */
@Language("AGSL")
private const val VertexShaderSource =
    """
    uniform float4 patchGeometry[6];

    Varyings main(const Attributes attributes) {
        float2 uv = attributes.uv;
        float2 uv2 = uv * uv;
        float2 invUv = 1.0 - uv;
        float2 s = uv2 * (3.0 - 2.0 * uv);
        float2 invS = 1.0 - s;
        float2 b1 = 3.0 * uv * invUv * invUv;
        float2 b2 = 3.0 * uv2 * invUv;

        float2 top = invS.x * patchGeometry[0].xy + s.x * patchGeometry[0].zw
                   + b1.x * patchGeometry[2].xy + b2.x * patchGeometry[2].zw;
        float2 bot = invS.x * patchGeometry[1].xy + s.x * patchGeometry[1].zw
                   + b1.x * patchGeometry[3].xy + b2.x * patchGeometry[3].zw;
        float2 topDown = invS.x * patchGeometry[4].xy + s.x * patchGeometry[4].zw;
        float2 botUp   = invS.x * patchGeometry[5].xy + s.x * patchGeometry[5].zw;

        Varyings varyings;
        varyings.position = invS.y * top + s.y * bot + b1.y * topDown + b2.y * botUp;
        varyings.uv = uv;
        return varyings;
    }
    """

/**
 * Shared OkLab to Linear sRGB conversion kept in `float3` (FP32) to prevent FP16 cancellation
 * artifacts near dark/saturated colors after sRGB gamma encoding.
 *
 * From Bjorn Ottosson's OkLab specification:
 * https://bottosson.github.io/posts/oklab/#converting-from-linear-srgb-to-oklab
 */
@Language("AGSL")
private const val OkLabToLinearSrgbAgsl =
    """
    float3 oklab_to_linear_srgb(float3 c) {
        float3 lms_ = c.x
            + c.y * float3(0.3963377774, -0.1055613458, -0.0894841775)
            + c.z * float3(0.2158037573, -0.0638541728, -1.2914855480);
        float3 lms = lms_ * lms_ * lms_;
        return float3(
            +4.0767416621 * lms.x - 3.3077115913 * lms.y + 0.2309699292 * lms.z,
            -1.2684380046 * lms.x + 2.6097574011 * lms.y - 0.3413193965 * lms.z,
            -0.0041960863 * lms.x - 0.7034186147 * lms.y + 1.7076147010 * lms.z
        );
    }
    """

@Language("AGSL")
private const val BilinearOpaqueFragmentShaderSource =
    """
    uniform float4 patchColors[4];
    $OkLabToLinearSrgbAgsl
    float2 main(const Varyings varyings, out half4 color) {
        float u = varyings.uv.x;
        float v = varyings.uv.y;
        float3 mixed = (patchColors[0].xyz + patchColors[1].xyz * u)
                     + (patchColors[2].xyz + patchColors[3].xyz * u) * v;
        float3 linearSrgb = clamp(oklab_to_linear_srgb(mixed), 0.0, 1.0);
        color = half4(linearSrgb, 1.0);
        return varyings.position;
    }
    """

@Language("AGSL")
private const val BilinearTranslucentFragmentShaderSource =
    """
    uniform float4 patchColors[4];
    $OkLabToLinearSrgbAgsl
    float2 main(const Varyings varyings, out half4 color) {
        float u = varyings.uv.x;
        float v = varyings.uv.y;
        float4 mixed = (patchColors[0] + patchColors[1] * u)
                     + (patchColors[2] + patchColors[3] * u) * v;
        float3 linearSrgb = clamp(oklab_to_linear_srgb(mixed.xyz), 0.0, 1.0);
        float alpha = clamp(mixed.a, 0.0, 1.0);
        color = half4(linearSrgb, alpha);
        return varyings.position;
    }
    """

@Language("AGSL")
private const val BicubicOpaqueFragmentShaderSource =
    """
    uniform float4 patchColors[16];
    $OkLabToLinearSrgbAgsl
    float2 main(const Varyings varyings, out half4 color) {
        float u = varyings.uv.x;
        float v = varyings.uv.y;
        float3 c = ((patchColors[15].xyz * u + patchColors[14].xyz) * u + patchColors[13].xyz) * u + patchColors[12].xyz;
        c = c * v + (((patchColors[11].xyz * u + patchColors[10].xyz) * u + patchColors[9].xyz)  * u + patchColors[8].xyz);
        c = c * v + (((patchColors[7].xyz  * u + patchColors[6].xyz)  * u + patchColors[5].xyz)  * u + patchColors[4].xyz);
        c = c * v + (((patchColors[3].xyz  * u + patchColors[2].xyz)  * u + patchColors[1].xyz)  * u + patchColors[0].xyz);
        float3 linearSrgb = clamp(oklab_to_linear_srgb(c), 0.0, 1.0);
        color = half4(linearSrgb, 1.0);
        return varyings.position;
    }
    """

@Language("AGSL")
private const val BicubicTranslucentFragmentShaderSource =
    """
    uniform float4 patchColors[16];
    $OkLabToLinearSrgbAgsl
    float2 main(const Varyings varyings, out half4 color) {
        float u = varyings.uv.x;
        float v = varyings.uv.y;
        float4 c = ((patchColors[15] * u + patchColors[14]) * u + patchColors[13]) * u + patchColors[12];
        c = c * v + (((patchColors[11] * u + patchColors[10]) * u + patchColors[9])  * u + patchColors[8]);
        c = c * v + (((patchColors[7]  * u + patchColors[6])  * u + patchColors[5])  * u + patchColors[4]);
        c = c * v + (((patchColors[3]  * u + patchColors[2])  * u + patchColors[1])  * u + patchColors[0]);
        float3 linearSrgb = clamp(oklab_to_linear_srgb(c.xyz), 0.0, 1.0);
        float alpha = clamp(c.a, 0.0, 1.0);
        color = half4(linearSrgb, alpha);
        return varyings.position;
    }
    """
