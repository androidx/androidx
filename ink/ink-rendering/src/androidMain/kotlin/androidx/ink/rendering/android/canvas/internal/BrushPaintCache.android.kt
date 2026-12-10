/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.rendering.android.canvas.internal

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuffColorFilter
import android.graphics.Shader
import android.os.Build
import androidx.annotation.FloatRange
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushPaint.StampingTexture
import androidx.ink.brush.BrushPaint.TextureLayer
import androidx.ink.brush.BrushPaint.TilingTexture
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.brush.color.Color as ComposeColor
import androidx.ink.brush.color.toArgb
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.StrokeInput
import java.util.WeakHashMap

/**
 * Helper class for obtaining [Paint] from [BrushPaint].
 *
 * @param additionalPaintFlags Used to set [Paint.flags] for all [Paint] objects it creates.
 * @param applyColorFilterToTexture If true, the [BrushPaint] and the provided color are used to
 *   configure [Paint.colorFilter] to apply a color to the paint's shader. This should generally be
 *   set when using an API that expects a color to be uniformly applied by the Paint, instead of
 *   providing per-vertex-modified colors to the draw call.
 */
@OptIn(InkInternalOnlyApi::class)
internal class BrushPaintCache(
    val textureStore: TextureBitmapStore,
    /**
     * Flags that are set on the [Paint] in addition to the defaults enable by this class (currently
     * [Paint.FILTER_BITMAP_FLAG]). Note that default does not match the behavior of the no-argument
     * [Paint] constructor, which also sets [Paint.ANTI_ALIAS_FLAG] starting at Android S).
     */
    val additionalPaintFlags: Int = 0,
    val applyColorFilterToTexture: Boolean = false,
) {

    /** Holds onto the [Paint] for each [BrushPaint] for efficiency. */
    private val paintCache = WeakHashMap<BrushPaint, PaintCacheData>()

    /** Used to construct and update a shader, holding on to data that's needed for later update. */
    private inner class ShaderHelper(
        private val textureLayers: List<TextureLayer>,
        private val bitmaps: List<Bitmap?>,
        private val bitmapShaders: List<Shader?>,
    ) {
        private val scratchMatrix = Matrix()

        // Dedicated `Matrix` per resolved layer, used both to skip redundant `setLocalMatrix`
        // updates
        // and because `Shader.setLocalMatrix` before API 26 saves the `Matrix` reference rather
        // than
        // copying its data to an internal instance.
        private val currentLocalMatrices: List<Matrix?> = bitmapShaders.map {
            if (it == null) null else Matrix()
        }

        private var isInitialized = false

        init {
            require(
                bitmaps.size == textureLayers.size && bitmapShaders.size == textureLayers.size
            ) {
                "textureLayers, bitmaps, and bitmapShaders should be parallel lists."
            }
            for (i in 0 until textureLayers.size) {
                require(bitmapShaders[i] == null || bitmaps[i] != null) {
                    "bitmap[$i] should be non-null if bitmapShaders[$i] is non-null."
                }
            }
        }

        private fun buildShader(): Shader? =
            // Each layer is combined with the result of combining all of the previous layers, using
            // the
            // immediately previous layer's blend mode. (Effectively, ComposeShader acts as the
            // non-leaf
            // nodes in a binary tree; more like a linked-list in this case because the destination
            // side
            // is always a leaf.) No layers reduce to null, a single layer reduces to the single
            // BitmapShader.
            bitmapShaders.reduceIndexedOrNull<Shader?, Shader?> { i, acc, shader ->
                when {
                    // TextureLayers that fail to resolve to a texture Bitmap are ignored. This
                    // seems like
                    // clearer behavior than refusing to apply the whole texture, and a more gentle
                    // fallback
                    // than crashing. It also allows textures to be disabled with a
                    // TextureBitmapStore whose
                    // load method returns null.
                    acc == null -> shader
                    shader == null -> acc
                    // The constructor arguments are destination, source, blend mode.
                    else ->
                        ComposeShader(
                            shader,
                            acc,
                            textureLayers[i - 1].blendMode.toPorterDuffMode(),
                        )
                }
            }

        /**
         * When [strokeToGraphicsObjectTransform] is null (the typical value), it means that the
         * graphics object (e.g. [android.graphics.Mesh] or [android.graphics.Path] is in stroke
         * space. But this parameter allows the graphics object to be expressed in another
         * coordinate space, which is necessary for proper visual behavior on certain API levels
         * (see [CanvasPathRenderer] code for before [Build.VERSION_CODES.P] for example).
         */
        fun updateLocalTransform(
            paint: Paint,
            @FloatRange(from = 0.0) brushSize: Float,
            firstInput: StrokeInput,
            lastInput: StrokeInput,
            strokeToGraphicsObjectTransform: Matrix?,
        ) {
            var anyMatrixChanged = !isInitialized
            for (i in 0 until textureLayers.size) {
                val bitmapShader = bitmapShaders[i] ?: continue
                val textureLayer = textureLayers[i]
                val bitmap =
                    checkNotNull(bitmaps[i]) {
                        "bitmap[$i] should be non-null if bitmapShaders[$i] is non-null."
                    }
                val currentLocalMatrix =
                    checkNotNull(currentLocalMatrices[i]) {
                        "currentLocalMatrices[$i] should be non-null if bitmapShader[$i] is non-null."
                    }
                // The texture coordinates being drawn are in the graphics object space of the
                // stroke - this
                // is typically stroke space, but may be another space according to
                // strokeToGraphicsObjectTransform. However, [BitmapShader] assumes we're working
                // with texel
                // coordinates, so we need to compute the combined chain of transforms from that
                // coordinate
                // space to the graphics object space.
                val texelToGraphicsObjectTransform = scratchMatrix.also {
                    it.reset()
                    if (strokeToGraphicsObjectTransform != null) {
                        it.preConcat(strokeToGraphicsObjectTransform)
                    }
                    when (textureLayer) {
                        // For tiling textures, we must end up in graphics object space.
                        is TilingTexture -> {
                            // This code assembles the chain of transforms backwards from stroke
                            // space.
                            //
                            // While we're in stroke space, shift the origin to the position
                            // specified by the
                            // [TextureLayer].
                            when (textureLayer.origin) {
                                TilingTexture.Origin.STROKE_SPACE_ORIGIN -> {}
                                TilingTexture.Origin.FIRST_STROKE_INPUT -> {
                                    it.preTranslate(firstInput.x, firstInput.y)
                                }
                                TilingTexture.Origin.LAST_STROKE_INPUT -> {
                                    it.preTranslate(lastInput.x, lastInput.y)
                                }
                            }

                            // To get to stroke space, we first need to scale from the coordinate
                            // space where
                            // distance is measured in the chosen SizeUnit for this particular
                            // texture layer.
                            //
                            // Compute (SizeUnit -> stroke) = (stroke -> stroke) * (SizeUnit ->
                            // stroke)
                            when (textureLayer.sizeUnit) {
                                TextureLayer.SizeUnit.BRUSH_SIZE ->
                                    it.preScale(brushSize, brushSize)
                                TextureLayer.SizeUnit.STROKE_COORDINATES -> {
                                    // Nothing to do, since stroke space and SizeUnit space are
                                    // identical.
                                }
                            }

                            // To get to SizeUnit space, we first need to scale from the texture UV
                            // coordinate
                            // space; that is, the coordinate space where the texture image is a
                            // unit square.
                            //
                            // Compute (UV -> stroke) = (SizeUnit -> stroke) * (UV -> SizeUnit)
                            it.preScale(textureLayer.sizeX, textureLayer.sizeY)

                            // The texture rotation is specified as being around the center of the
                            // first
                            // repetition, so include a pivot point of 50% in both axes in texture
                            // UV space.
                            it.preRotate(textureLayer.rotationDegrees, 0.5f, 0.5f)

                            // The texture offset is specified as fractions of the texture size; in
                            // other words,
                            // it should be applied within texture UV space.
                            it.preTranslate(textureLayer.offsetX, textureLayer.offsetY)
                        }
                        // For stamping textures, we must end up in surface UV space. The shader
                        // will apply
                        // animation parameters as needed to calculate texture UV from that (see
                        // `calculateStampingTextureUv()` in
                        // `sksl_vertex_shader_helper_functions.h`).
                        is StampingTexture -> {}
                    }

                    // To get to texture UV space, we first need to scale from the coordinate space
                    // where
                    // distance is measured in texels; that is, where each texel is a unit square.
                    //
                    // Compute (texel -> stroke) = (UV -> stroke) * (texel -> UV)
                    it.preScale(1f / bitmap.width, 1f / bitmap.height)
                }
                if (!isInitialized || texelToGraphicsObjectTransform != currentLocalMatrix) {
                    currentLocalMatrix.set(texelToGraphicsObjectTransform)
                    // Do not use Matrix.isIdentity - it returns false for the identity matrix on
                    // earlier API
                    // levels.
                    val localMatrix =
                        if (currentLocalMatrix == IDENTITY_MATRIX) {
                            null
                        } else {
                            currentLocalMatrix
                        }
                    bitmapShader.setLocalMatrix(localMatrix)
                    anyMatrixChanged = true
                }
            }
            if (!isInitialized || (anyMatrixChanged && paint.shader is ComposeShader)) {
                // Before API 26, `ComposeShader` eagerly captures its child shaders' native
                // instances in
                // its constructor, and across API levels updating a child `BitmapShader`'s local
                // matrix
                // does not invalidate an already-realized parent `ComposeShader`. Build
                // `paint.shader`
                // after child local matrices are applied, and rebuild `ComposeShader` whenever any
                // child
                // local matrix changes.
                paint.shader = buildShader()
                isInitialized = true
            }
        }
    }

    private class ColorFilterHelper {
        private var colorFilterColor: ComposeColor = ComposeColor.Transparent

        fun updateColorFilterColor(paint: Paint, brushPaint: BrushPaint, paintColor: ComposeColor) {
            if (paint.colorFilter != null && colorFilterColor == paintColor) return
            val lastTextureLayer =
                requireNotNull(brushPaint.textureLayers.lastOrNull()) {
                    "Paint.colorFilter should only be used when Paint.shader is set, which should only " +
                        "happen when there is at least one item in BrushPaint.textureLayers."
                }
            // In [CanvasMeshRenderer], when we call [Canvas.drawMesh] with the last texture layer's
            // blend
            // mode, that method treats the mesh color as the DST, and the shader texture as the SRC
            // (which matches how we've specified the meaning of [TextureLayer.BlendMode]). Here, we
            // are
            // using a color filter to emulate that behavior for the sake of [CanvasPathRenderer],
            // but the
            // color filter treats [paintColor] as the SRC, and the path texture as the DST.  So we
            // need
            // to use [toReversePorterDuffMode] here so as to swap SRC and DST from what the
            // [TextureLayer.BlendMode] says.
            val colorBlendMode = lastTextureLayer.blendMode.toReversePorterDuffMode()
            paint.colorFilter = PorterDuffColorFilter(paintColor.toArgb(), colorBlendMode)
            colorFilterColor = paintColor
        }
    }

    private fun createCacheData(brushPaint: BrushPaint): PaintCacheData {
        val paint =
            Paint(additionalPaintFlags).apply {
                // This sets Paint.FILTER_BITMAP_FLAG for consistency. For Android versions <= O,
                // bilinear
                // sampling is always used on scaled bitmaps when hardware acceleration is available
                // and
                // the behavior depends on this flag otherwise. Starting at Android Q, this flag is
                // set by
                // default by either Paint() or Paint(flags). So setting it results in consistent
                // behavior
                // for Android P and for <= O when hardware acceleration is not available. Note that
                // Paint()
                // but not Paint(flags) also sets ANTI_ALIAS_FLAG starting at Android S.
                isFilterBitmap = true
            }
        val textureLayers = brushPaint.textureLayers
        if (textureLayers.isEmpty()) {
            // Early exit for efficiency.
            return PaintCacheData(paint)
        }
        val bitmaps = textureLayers.map {
            when (it) {
                is TilingTexture -> textureStore[it.clientTextureId]
                is StampingTexture -> textureStore[it.clientTextureId]
                else -> null
            }
        }
        val bitmapShaders =
            textureLayers.zip(bitmaps) { layer, bitmap ->
                if (bitmap == null) return@zip null
                when (layer) {
                    is TilingTexture ->
                        BitmapShader(
                            bitmap,
                            layer.wrapX.toShaderTileMode(),
                            layer.wrapY.toShaderTileMode(),
                        )
                    else -> BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                }.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        // Explicitly set FILTER_MODE_LINEAR rather than relying on
                        // FILTER_MODE_DEFAULT +
                        // Paint.isFilterBitmap. Android's ComposeShader.createNativeInstance passes
                        // the 0-arg
                        // getNativeInstance() (filterFromPaint = false) to nativeCreate(), causing
                        // child
                        // BitmapShaders at FILTER_MODE_DEFAULT inside a ComposeShader to fall back
                        // to
                        // nearest-neighbor filtering and rebuild their native instances on every
                        // draw.
                        filterMode = BitmapShader.FILTER_MODE_LINEAR
                    }
                }
            }
        val hasShader = bitmapShaders.any { it != null }
        return PaintCacheData(
            paint,
            // Only construct the ShaderHelper if we actually loaded some texture bitmaps.
            // `paint.shader`
            // is populated by `ShaderHelper.updateLocalTransform` after child local matrices are
            // applied.
            if (hasShader) ShaderHelper(textureLayers, bitmaps, bitmapShaders) else null,
            if (applyColorFilterToTexture && hasShader) ColorFilterHelper() else null,
        )
    }

    private fun PaintCacheData.update(
        brushPaint: BrushPaint,
        paintColor: ComposeColor,
        @FloatRange(from = 0.0) brushSize: Float,
        firstInput: StrokeInput,
        lastInput: StrokeInput,
        strokeToGraphicsObjectTransform: Matrix?,
    ) {
        shaderHelper?.updateLocalTransform(
            paint,
            brushSize,
            firstInput,
            lastInput,
            strokeToGraphicsObjectTransform,
        )
        var finalPaintColor = paintColor
        if (colorFilterHelper != null) {
            colorFilterHelper.updateColorFilterColor(paint, brushPaint, paintColor)
            finalPaintColor = ComposeColor.White
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            paint.color = finalPaintColor.toArgb()
        } else {
            paint.setColor(finalPaintColor.value.toLong())
        }
    }

    /**
     * Obtains a [Paint] for the [BrushPaint] from the cache, creating it if necessary and updating
     * its local transform. If a [TextureLayer] can't be resolved to a bitmap for any layer (e.g.
     * according to [TilingTexture.clientTextureId] or [StampingTexture.clientTextureId]), that
     * layer is ignored.
     *
     * @param brushPaint Used to configure [Paint.shader].
     * @param paintColor Used to set [Paint.color].
     * @param brushSize Used for supporting [TextureLayer.SizeUnit.BRUSH_SIZE].
     * @param firstInput Used for supporting [TilingTexture.Origin.FIRST_STROKE_INPUT].
     * @param lastInput Used for supporting [TilingTexture.Origin.LAST_STROKE_INPUT].
     * @param strokeToGraphicsObjectTransform Indicates that the graphics object that the resulting
     *   [Paint] will be drawn with is in a different coordinate space than stroke space. Setting
     *   this properly allows textures to still be rendered as expected with relationship to stroke
     *   space.
     */
    fun obtain(
        brushPaint: BrushPaint,
        paintColor: ComposeColor,
        @FloatRange(from = 0.0) brushSize: Float,
        firstInput: StrokeInput,
        lastInput: StrokeInput,
        strokeToGraphicsObjectTransform: Matrix? = null,
    ): Paint {
        val cached = paintCache.getOrPut(brushPaint) { createCacheData(brushPaint) }
        cached.update(
            brushPaint,
            paintColor,
            brushSize,
            firstInput,
            lastInput,
            strokeToGraphicsObjectTransform,
        )
        return cached.paint
    }

    private class PaintCacheData(
        val paint: Paint,
        val shaderHelper: ShaderHelper? = null,
        val colorFilterHelper: ColorFilterHelper? = null,
    )

    private companion object {
        // Would be better to use the immutable [Matrix.IDENTITY_MATRIX], but that's in API version
        // 31.
        val IDENTITY_MATRIX = Matrix()
    }
}

internal fun TextureLayer.Wrap.toShaderTileMode(): Shader.TileMode =
    when (this) {
        TextureLayer.Wrap.REPEAT -> Shader.TileMode.REPEAT
        TextureLayer.Wrap.MIRROR -> Shader.TileMode.MIRROR
        TextureLayer.Wrap.CLAMP -> Shader.TileMode.CLAMP
        else -> Shader.TileMode.REPEAT
    }
