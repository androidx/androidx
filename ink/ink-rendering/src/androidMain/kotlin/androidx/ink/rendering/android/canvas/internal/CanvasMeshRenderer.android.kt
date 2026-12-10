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

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorSpace as AndroidColorSpace
import android.graphics.Matrix
import android.graphics.Mesh as AndroidMesh
import android.graphics.MeshSpecification
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.annotation.Size
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableObjectLongMap
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushPaint.AnimationRepeatMode
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.TextureBitmapStore
import androidx.ink.brush.color.Color as ComposeColor
import androidx.ink.brush.color.colorspace.ColorSpaces as ComposeColorSpaces
import androidx.ink.geometry.Box
import androidx.ink.geometry.BoxAccumulator
import androidx.ink.geometry.Mesh as InkMesh
import androidx.ink.geometry.MeshAttributeUnpackingParams
import androidx.ink.geometry.MeshFormat
import androidx.ink.geometry.getRawTriangleIndexBuffer
import androidx.ink.geometry.getRawVertexBuffer
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.NativeLoader
import androidx.ink.nativeloader.UsedByNative
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.getRawTriangleIndexBuffer
import androidx.ink.strokes.getRawVertexBuffer
import java.util.WeakHashMap

/**
 * Renders Ink objects using [Canvas.drawMesh]. This is the most fully-featured and performant
 * [Canvas] Ink renderer.
 *
 * This is not thread safe, so if it must be used from multiple threads, the caller is responsible
 * for synchronizing access. If it is being used in two very different contexts where there are
 * unlikely to be cached mesh data in common, the easiest solution to thread safety is to have two
 * different instances of this object.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@OptIn(InkInternalOnlyApi::class, ExperimentalInkAnimationApi::class)
internal class CanvasMeshRenderer(
    textureStore: TextureBitmapStore = TextureBitmapStore { null },
    /** Monotonic time with a non-epoch zero time. */
    private val getDurationTimeMillis: () -> Long = SystemClock::elapsedRealtime,
) : CanvasStrokeCoatRenderer {

    private val meshSupport: CanvasMeshSupport = CanvasMeshSupport()

    /** Caches [Paint] objects so these can be reused between strokes with the same [BrushPaint]. */
    private val paintCache = BrushPaintCache(textureStore)

    /**
     * Caches [android.graphics.Mesh] instances so that they can be reused between calls to
     * [Canvas.drawMesh], greatly improving performance.
     *
     * On Android U, a bug in [android.graphics.Mesh] uniform handling causes a mesh rendered twice
     * with different uniform values to overwrite the first draw's uniform values with the second
     * draw's values. Therefore, [MeshData] tracks the most recent uniform data that a mesh has been
     * drawn with, and if the next draw differs from the previous draw, a new
     * [android.graphics.Mesh] will be created to satisfy it. This allows the typical use case,
     * where a stroke is drawn the same way frame to frame, to remain fast and reuse cached
     * [android.graphics.Mesh] instances. But less typical use cases, like animations that change
     * the color or scale/rotation of strokes, will still work but will be a little slower.
     *
     * On Android V+, this bug has been fixed, so the same [android.graphics.Mesh] can be reused
     * with different uniform values even within the same frame. [MeshData] still tracks the most
     * recently uploaded uniform values so that warm draws with unchanged uniforms skip all uniform
     * updates, and draws with changed uniforms update only the changed uniforms in place without
     * recreating the [android.graphics.Mesh] or re-uploading immutable attribute unpacking
     * parameters.
     */
    private val inkMeshToAndroidMesh = WeakHashMap<InkMesh, MeshData>()

    /** Counts uniform upload operations in [drawFromStroke] for testing cache hit behavior. */
    private var strokeUniformUpdateCount = 0

    /**
     * On Android U, this holds strong references to [android.graphics.Mesh] instances that were
     * recently used in [draw], so that they aren't garbage collected too soon causing their
     * underlying memory to be freed before the render thread can use it. Otherwise, the render
     * thread may use the memory after it is freed, leading to undefined behavior (typically a
     * crash). The values of this map are the last time (according to [getDurationTimeMillis]) that
     * the corresponding mesh has been drawn, so that its contents can be periodically evicted to
     * keep memory usage under control.
     *
     * On Android V+, this bug has been fixed, so this map will remain empty.
     */
    private val recentlyDrawnMeshesToLastDrawTimeMillis = MutableObjectLongMap<AndroidMesh>()

    /**
     * The last time that [recentlyDrawnMeshesToLastDrawTimeMillis] was checked for old meshes that
     * can be cleaned up.
     */
    private var recentlyDrawnMeshesLastCleanupTimeMillis = Long.MIN_VALUE

    /**
     * Cached [android.graphics.Mesh]es so that they can be reused between calls to
     * [Canvas.drawMesh], greatly improving performance. Each [InProgressStroke] maps to a list of
     * [InProgressMeshData] objects, one for each brush coat. Because [InProgressStroke] is mutable,
     * this cache is based not just on the existence of data, but whether that data's version number
     * matches that of the [InProgressStroke].
     */
    private val inProgressStrokeToAndroidMeshes =
        WeakHashMap<InProgressStroke, List<InProgressMeshData>>()

    /**
     * Caches [ShaderMetadata]s so that when two [MeshFormat] objects have equivalent packed
     * representations (see [MeshFormat.isPackedEquivalent]), the same [ShaderMetadata] object can
     * be used instead of reconstructed. This is a list instead of a map because:
     * 1. There should never be more than ~9 unique values of [MeshFormat], so a linear scan is not
     *    an undue cost when constructing a new [android.graphics.Mesh].
     * 2. [MeshFormat] does not implement `hashCode` and `equals` in a way that would be relevant
     *    here, since we only care about the packed representation for this use case. This could be
     *    worked around with a wrapper type of [MeshFormat] that is specific to the packed
     *    representation, but it didn't seem worth the extra effort.
     *
     * @See [obtainShaderMetadata] for the management of this cache.
     */
    private val meshFormatToPackedShaderMetadata = ArrayList<Pair<MeshFormat, ShaderMetadata>>()

    /**
     * Holds a mapping from [MeshFormat] to [ShaderMetadata], so that when two [MeshFormat] objects
     * are equivalent when it comes to their unpacked representation (see
     * [MeshFormat.isUnpackedEquivalent]), then the same [MeshSpecification] object can be used
     * instead of reconstructed. This is a list instead of a map because
     * 1. There should never be more than ~9 unique values of [MeshFormat], so a linear scan is not
     *    an undue cost when constructing a new [android.graphics.Mesh].
     * 2. [MeshFormat] does not implement `hashCode` and `equals` in a way that would be relevant
     *    here, since we only care about the unpacked representation for this use case.
     *
     * @See [obtainShaderMetadata] for the management of this cache.
     */
    private val meshFormatToUnpackedShaderMetadata = ArrayList<Pair<MeshFormat, ShaderMetadata>>()

    /** Scratch space used as the argument to [Matrix.getValues]. */
    private val matrixValuesScratchArray = FloatArray(9)

    /** Scratch space used to hold the scale/skew components of a [Matrix] in column-major order. */
    @Size(4) private val objectToCanvasLinearComponentScratch = FloatArray(4)

    /** Allocated once and reused for performance, passed to [AndroidMesh.setFloatUniform]. */
    private val brushColorScratchArray = FloatArray(4)

    // First and last inputs for the stroke being rendered, reused so that we don't need to allocate
    // new ones for every stroke.
    private val scratchFirstInput = StrokeInput()
    private val scratchLastInput = StrokeInput()

    /** Reused by [createAndroidMesh] to avoid allocating a [BoxAccumulator] per mesh partition. */
    private val scratchBoxAccumulator = BoxAccumulator()

    private fun noDrawingNeeded(meshCount: Int, inputCount: Int) = meshCount == 0 || inputCount == 0

    private fun canDraw(
        canvas: Canvas,
        meshCount: Int,
        inputCount: Int,
        meshFormat: MeshFormat?,
        paint: BrushPaint,
    ): Boolean {
        if (noDrawingNeeded(meshCount = meshCount, inputCount = inputCount)) return true
        if (!meshSupport.canDrawMesh(canvas)) return false
        if (meshFormat == null || !paint.isCompatibleWithMeshFormat(meshFormat)) return false
        if (!SUPPORTED_SELF_OVERLAP_MODES.contains(paint.selfOverlap)) return false
        return true
    }

    override fun canDraw(
        canvas: Canvas,
        stroke: Stroke,
        coatIndex: Int,
        paintPreferenceIndex: Int,
    ): Boolean =
        canDraw(
            canvas = canvas,
            meshCount = stroke.shape.renderGroupMeshes(coatIndex).size,
            inputCount = stroke.inputs.size,
            meshFormat = stroke.shape.renderGroupFormat(coatIndex),
            paint =
                stroke.brush.getPaint(
                    coatIndex = coatIndex,
                    paintPreferenceIndex = paintPreferenceIndex,
                ),
        )

    override fun draw(
        canvas: Canvas,
        stroke: Stroke,
        coatIndex: Int,
        paintPreferenceIndex: Int,
        strokeToScreenTransform: Matrix,
        paintAnimationProgress: Float,
    ) {
        val meshes = stroke.shape.renderGroupMeshes(coatIndex)
        val inputCount = stroke.inputs.size
        if (noDrawingNeeded(meshCount = meshes.size, inputCount = inputCount)) return
        val paint =
            stroke.brush.getPaint(
                coatIndex = coatIndex,
                paintPreferenceIndex = paintPreferenceIndex,
            )
        stroke.inputs.populate(0, scratchFirstInput)
        stroke.inputs.populate(inputCount - 1, scratchLastInput)
        fillObjectToCanvasLinearComponent(
            strokeToScreenTransform,
            objectToCanvasLinearComponentScratch,
        )
        val brushColor = paint.applyColorFunctions(stroke.brush.internalColor)
        val textureMappingValue = paint.getTextureMappingValue()
        val numTextureAnimationFrames = getNumTextureAnimationFrames(paint)
        val numTextureAnimationRows = getNumTextureAnimationRows(paint)
        val numTextureAnimationColumns = getNumTextureAnimationColumns(paint)
        val animationRepeatMode = getAnimationRepeatModeInt(paint)
        val blendMode = finalBlendMode(paint)
        // A white paint color ensures that the paint color doesn't affect how the paint texture
        // is blended with the mesh coloring.
        val androidPaint =
            paintCache.obtain(
                paint,
                ComposeColor.White,
                stroke.brush.size,
                scratchFirstInput,
                scratchLastInput,
            )
        // Iterate by index to avoid allocating an Iterator on every coat draw.
        for (meshIndex in meshes.indices) {
            drawFromStroke(
                canvas,
                meshes[meshIndex],
                brushColor,
                textureMappingValue,
                paintAnimationProgress,
                numTextureAnimationFrames,
                numTextureAnimationRows,
                numTextureAnimationColumns,
                animationRepeatMode,
                blendMode,
                androidPaint,
            )
        }
    }

    /** Draw an [InkMesh] as if it is part of a stroke. */
    private fun drawFromStroke(
        canvas: Canvas,
        inkMesh: InkMesh,
        brushColor: ComposeColor,
        textureMappingValue: Int,
        paintAnimationProgress: Float,
        numTextureAnimationFrames: Int,
        numTextureAnimationRows: Int,
        numTextureAnimationColumns: Int,
        animationRepeatModeInt: Int,
        blendMode: BlendMode,
        paint: Paint,
    ) {
        val cachedMeshData = inkMeshToAndroidMesh[inkMesh]
        val uniformBugFixed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        val androidMesh =
            if (
                cachedMeshData == null ||
                    (!uniformBugFixed &&
                        !cachedMeshData.areUniformsEquivalent(
                            brushColor,
                            objectToCanvasLinearComponentScratch,
                            textureMappingValue,
                            paintAnimationProgress,
                            numTextureAnimationFrames,
                            numTextureAnimationRows,
                            numTextureAnimationColumns,
                            animationRepeatModeInt,
                        ))
            ) {
                val bounds = inkMesh.bounds ?: return // Nothing to draw if the mesh is empty.
                val shaderMetadata = obtainShaderMetadata(inkMesh.format, isPacked = true)
                val newMesh = inkMesh.createAndroidMesh(shaderMetadata, bounds)
                updateAndroidMesh(
                    newMesh,
                    shaderMetadata,
                    objectToCanvasLinearComponentScratch,
                    brushColor,
                    inkMesh.vertexAttributeUnpackingParams,
                    textureMappingValue,
                    paintAnimationProgress,
                    numTextureAnimationFrames,
                    numTextureAnimationRows,
                    numTextureAnimationColumns,
                    animationRepeatModeInt,
                )
                strokeUniformUpdateCount++
                inkMeshToAndroidMesh[inkMesh] =
                    MeshData.create(
                        newMesh,
                        shaderMetadata,
                        brushColor,
                        objectToCanvasLinearComponentScratch,
                        textureMappingValue,
                        paintAnimationProgress,
                        numTextureAnimationFrames,
                        numTextureAnimationRows,
                        numTextureAnimationColumns,
                        animationRepeatModeInt,
                    )
                newMesh
            } else {
                if (
                    uniformBugFixed &&
                        !cachedMeshData.areUniformsEquivalent(
                            brushColor,
                            objectToCanvasLinearComponentScratch,
                            textureMappingValue,
                            paintAnimationProgress,
                            numTextureAnimationFrames,
                            numTextureAnimationRows,
                            numTextureAnimationColumns,
                            animationRepeatModeInt,
                        )
                ) {
                    // On Android V+, reuse the cached AndroidMesh in place and only upload uniforms
                    // that
                    // actually changed. Unchanged warm draws skip JNI uniform updates completely.
                    updateChangedUniforms(
                        cachedMeshData,
                        objectToCanvasLinearComponentScratch,
                        brushColor,
                        textureMappingValue,
                        paintAnimationProgress,
                        numTextureAnimationFrames,
                        numTextureAnimationRows,
                        numTextureAnimationColumns,
                        animationRepeatModeInt,
                    )
                    strokeUniformUpdateCount++
                }
                cachedMeshData.androidMesh
            }

        canvas.drawMesh(androidMesh, blendMode, paint)

        if (!uniformBugFixed) {
            val currentTimeMillis = getDurationTimeMillis()
            // Before the `androidMesh` variable goes out of scope, save it as a hard reference
            // (temporarily) as a workaround for the Android U bug where drawMesh would not hand off
            // or
            // share ownership of the mesh data properly so data could be used by the render thread
            // after
            // being freed and cause a crash.
            saveRecentlyDrawnAndroidMesh(androidMesh, currentTimeMillis)
            // Clean up meshes that were previously saved as hard references, but shouldn't be saved
            // forever otherwise we'll run out of memory. Anything purged by this will only be kept
            // around
            // if its associated InkMesh is still referenced, due to their presence in
            // `inkMeshToAndroidMesh`.
            cleanUpRecentlyDrawnAndroidMeshes(currentTimeMillis)
        }
    }

    override fun canDraw(
        canvas: Canvas,
        inProgressStroke: InProgressStroke,
        coatIndex: Int,
        paintPreferenceIndex: Int,
    ): Boolean =
        canDraw(
            canvas = canvas,
            meshCount = inProgressStroke.getMeshPartitionCount(coatIndex),
            inputCount = inProgressStroke.getInputCount(),
            meshFormat = inProgressStroke.getMeshFormat(coatIndex),
            paint =
                checkNotNull(inProgressStroke.brush)
                    .getPaint(coatIndex = coatIndex, paintPreferenceIndex = paintPreferenceIndex),
        )

    override fun draw(
        canvas: Canvas,
        inProgressStroke: InProgressStroke,
        coatIndex: Int,
        paintPreferenceIndex: Int,
        strokeToScreenTransform: Matrix,
        paintAnimationProgress: Float,
    ) {
        val inputCount = inProgressStroke.getInputCount()
        if (
            noDrawingNeeded(
                meshCount = inProgressStroke.getMeshPartitionCount(coatIndex),
                inputCount = inputCount,
            )
        ) {
            return
        }
        inProgressStroke.populateInput(scratchFirstInput, 0)
        inProgressStroke.populateInput(scratchLastInput, inputCount - 1)
        val meshFormat = inProgressStroke.getMeshFormat(coatIndex)
        val brush =
            checkNotNull(inProgressStroke.brush) {
                "Attempting to draw an InProgressStroke that has not been started."
            }
        val paint =
            brush.getPaint(coatIndex = coatIndex, paintPreferenceIndex = paintPreferenceIndex)
        fillObjectToCanvasLinearComponent(
            strokeToScreenTransform,
            objectToCanvasLinearComponentScratch,
        )
        val brushColor = paint.applyColorFunctions(brush.internalColor)
        val shaderMetadata = obtainShaderMetadata(meshFormat, isPacked = false)
        val textureMappingValue = paint.getTextureMappingValue()
        val numTextureAnimationFrames = getNumTextureAnimationFrames(paint)
        val numTextureAnimationRows = getNumTextureAnimationRows(paint)
        val numTextureAnimationColumns = getNumTextureAnimationColumns(paint)
        val animationRepeatModeInt = getAnimationRepeatModeInt(paint)
        val blendMode = finalBlendMode(paint)
        val androidPaint =
            paintCache.obtain(
                paint,
                ComposeColor.White,
                brush.size,
                scratchFirstInput,
                scratchLastInput,
            )
        val inProgressMeshData = obtainInProgressMeshData(inProgressStroke, coatIndex)
        for (meshIndex in 0 until inProgressMeshData.androidMeshes.size) {
            val androidMesh = inProgressMeshData.androidMeshes[meshIndex] ?: continue
            updateAndroidMesh(
                androidMesh,
                shaderMetadata,
                objectToCanvasLinearComponentScratch,
                brushColor,
                attributeUnpackingParams = null,
                textureMappingValue,
                paintAnimationProgress,
                numTextureAnimationFrames,
                numTextureAnimationRows,
                numTextureAnimationColumns,
                animationRepeatModeInt,
            )
            canvas.drawMesh(androidMesh, blendMode, androidPaint)
        }
    }

    /** Create a new [AndroidMesh] for the given [InkMesh]. */
    private fun InkMesh.createAndroidMesh(
        shaderMetadata: ShaderMetadata,
        bounds: Box,
    ): AndroidMesh =
        AndroidMesh(
            shaderMetadata.meshSpecification,
            AndroidMesh.TRIANGLES,
            getRawVertexBuffer(),
            vertexCount,
            getRawTriangleIndexBuffer(),
            RectF(bounds.xMin, bounds.yMin, bounds.xMax, bounds.yMax),
        )

    /**
     * Sets all shader uniforms on [androidMesh]. Used when creating a new [AndroidMesh] for a
     * [Stroke] or when updating an [InProgressStroke] mesh.
     */
    private fun updateAndroidMesh(
        androidMesh: AndroidMesh,
        shaderMetadata: ShaderMetadata,
        @Size(min = 4) meshToCanvasLinearComponent: FloatArray,
        brushColor: ComposeColor,
        attributeUnpackingParams: List<MeshAttributeUnpackingParams>?,
        textureMappingValue: Int,
        paintAnimationProgress: Float,
        numTextureAnimationFrames: Int,
        numTextureAnimationRows: Int,
        numTextureAnimationColumns: Int,
        animationRepeatModeInt: Int,
    ) {
        androidMesh.setFloatUniform(
            shaderMetadata.objectToCanvasLinearComponentUniformName,
            meshToCanvasLinearComponent[0],
            meshToCanvasLinearComponent[1],
            meshToCanvasLinearComponent[2],
            meshToCanvasLinearComponent[3],
        )

        // Don't use setColorUniform because it does some color space conversion that we don't want.
        // Instead, set the uniform as an array of 4 floats (L, a, b, alpha), representing the color
        // in
        // Oklab space.
        androidMesh.setFloatUniform(
            shaderMetadata.brushColorOklabUniformName,
            brushColorScratchArray.also {
                brushColor.convert(ComposeColorSpaces.Oklab).fillFloatArray(brushColorScratchArray)
            },
        )

        androidMesh.setIntUniform(shaderMetadata.textureMappingName, textureMappingValue)
        androidMesh.setFloatUniform(
            shaderMetadata.textureAnimationProgressName,
            paintAnimationProgress,
        )
        androidMesh.setIntUniform(
            shaderMetadata.numTextureAnimationFramesName,
            numTextureAnimationFrames,
        )
        androidMesh.setIntUniform(
            shaderMetadata.numTextureAnimationRowsName,
            numTextureAnimationRows,
        )
        androidMesh.setIntUniform(
            shaderMetadata.numTextureAnimationColumnsName,
            numTextureAnimationColumns,
        )
        androidMesh.setIntUniform(shaderMetadata.animationRepeatModeName, animationRepeatModeInt)

        if (attributeUnpackingParams == null) return

        attributeUnpackingParams.let {
            val positionParams = it[shaderMetadata.positionAttributeIndex]
            androidMesh.setFloatUniform(
                shaderMetadata.positionUnpackingParamsUniformName,
                positionParams.xOffset,
                positionParams.xScale,
                positionParams.yOffset,
                positionParams.yScale,
            )

            val sideDerivativeParams = it[shaderMetadata.sideDerivativeAttributeIndex]
            androidMesh.setFloatUniform(
                shaderMetadata.sideDerivativeUnpackingParamsUniformName,
                sideDerivativeParams.xOffset,
                sideDerivativeParams.xScale,
                sideDerivativeParams.yOffset,
                sideDerivativeParams.yScale,
            )

            val forwardDerivativeParams = it[shaderMetadata.forwardDerivativeAttributeIndex]
            androidMesh.setFloatUniform(
                shaderMetadata.forwardDerivativeUnpackingParamsUniformName,
                forwardDerivativeParams.xOffset,
                forwardDerivativeParams.xScale,
                forwardDerivativeParams.yOffset,
                forwardDerivativeParams.yScale,
            )
        }
    }

    /**
     * Updates only the uniforms on [meshData]'s [AndroidMesh] that differ from the values most
     * recently uploaded to it, and updates [meshData] in place to mirror the new uniform state.
     * Packed attribute unpacking parameters depend only on the immutable [InkMesh] and are already
     * uploaded when the mesh is created.
     */
    private fun updateChangedUniforms(
        meshData: MeshData,
        @Size(4) meshToCanvasLinearComponent: FloatArray,
        brushColor: ComposeColor,
        textureMappingValue: Int,
        paintAnimationProgress: Float,
        numTextureAnimationFrames: Int,
        numTextureAnimationRows: Int,
        numTextureAnimationColumns: Int,
        animationRepeatModeInt: Int,
    ) {
        val androidMesh = meshData.androidMesh
        val shaderMetadata = meshData.shaderMetadata

        if (!meshToCanvasLinearComponent.contentEquals(meshData.objectToCanvasLinearComponent)) {
            androidMesh.setFloatUniform(
                shaderMetadata.objectToCanvasLinearComponentUniformName,
                meshToCanvasLinearComponent[0],
                meshToCanvasLinearComponent[1],
                meshToCanvasLinearComponent[2],
                meshToCanvasLinearComponent[3],
            )
            System.arraycopy(
                /* src = */ meshToCanvasLinearComponent,
                /* srcPos = */ 0,
                /* dest = */ meshData.objectToCanvasLinearComponent,
                /* destPos = */ 0,
                /* length = */ 4,
            )
        }

        if (brushColor != meshData.brushColor) {
            // Don't use setColorUniform because it does some color space conversion that we don't
            // want.
            // Instead, set the uniform as an array of 4 floats (L, a, b, alpha), representing the
            // color
            // in Oklab space.
            androidMesh.setFloatUniform(
                shaderMetadata.brushColorOklabUniformName,
                brushColorScratchArray.also {
                    brushColor
                        .convert(ComposeColorSpaces.Oklab)
                        .fillFloatArray(brushColorScratchArray)
                },
            )
            meshData.brushColor = brushColor
        }

        if (textureMappingValue != meshData.textureMappingValue) {
            androidMesh.setIntUniform(shaderMetadata.textureMappingName, textureMappingValue)
            meshData.textureMappingValue = textureMappingValue
        }

        if (numTextureAnimationFrames != meshData.numTextureAnimationFrames) {
            androidMesh.setIntUniform(
                shaderMetadata.numTextureAnimationFramesName,
                numTextureAnimationFrames,
            )
            meshData.numTextureAnimationFrames = numTextureAnimationFrames
        }

        if (
            numTextureAnimationFrames != 1 &&
                paintAnimationProgress != meshData.textureAnimationProgress
        ) {
            androidMesh.setFloatUniform(
                shaderMetadata.textureAnimationProgressName,
                paintAnimationProgress,
            )
            meshData.textureAnimationProgress = paintAnimationProgress
        }

        if (numTextureAnimationRows != meshData.numTextureAnimationRows) {
            androidMesh.setIntUniform(
                shaderMetadata.numTextureAnimationRowsName,
                numTextureAnimationRows,
            )
            meshData.numTextureAnimationRows = numTextureAnimationRows
        }

        if (numTextureAnimationColumns != meshData.numTextureAnimationColumns) {
            androidMesh.setIntUniform(
                shaderMetadata.numTextureAnimationColumnsName,
                numTextureAnimationColumns,
            )
            meshData.numTextureAnimationColumns = numTextureAnimationColumns
        }

        if (animationRepeatModeInt != meshData.animationRepeatModeInt) {
            androidMesh.setIntUniform(
                shaderMetadata.animationRepeatModeName,
                animationRepeatModeInt,
            )
            meshData.animationRepeatModeInt = animationRepeatModeInt
        }
    }

    private fun fillObjectToCanvasLinearComponent(
        objectToCanvasTransform: Matrix,
        @Size(min = 4) objectToCanvasLinearComponent: FloatArray,
    ) {
        objectToCanvasTransform.getValues(matrixValuesScratchArray)
        objectToCanvasLinearComponent.let {
            it[0] = matrixValuesScratchArray[Matrix.MSCALE_X]
            it[1] = matrixValuesScratchArray[Matrix.MSKEW_Y]
            it[2] = matrixValuesScratchArray[Matrix.MSKEW_X]
            it[3] = matrixValuesScratchArray[Matrix.MSCALE_Y]
        }
    }

    private fun obtainInProgressMeshData(
        inProgressStroke: InProgressStroke,
        coatIndex: Int,
    ): InProgressMeshData {
        val cachedMeshDatas = inProgressStrokeToAndroidMeshes[inProgressStroke]
        if (
            cachedMeshDatas != null && cachedMeshDatas.size == inProgressStroke.getBrushCoatCount()
        ) {
            val inProgressMeshData = cachedMeshDatas[coatIndex]
            if (inProgressMeshData.version == inProgressStroke.getVersion()) {
                return inProgressMeshData
            }
        }
        val inProgressMeshDatas = computeInProgressMeshDatas(inProgressStroke)
        inProgressStrokeToAndroidMeshes[inProgressStroke] = inProgressMeshDatas
        return inProgressMeshDatas[coatIndex]
    }

    private fun computeInProgressMeshDatas(
        inProgressStroke: InProgressStroke
    ): List<InProgressMeshData> =
        buildList() {
            for (coatIndex in 0 until inProgressStroke.getBrushCoatCount()) {
                val androidMeshes =
                    buildList() {
                        for (meshIndex in
                            0 until inProgressStroke.getMeshPartitionCount(coatIndex)) {
                            add(createAndroidMesh(inProgressStroke, coatIndex, meshIndex))
                        }
                    }
                add(InProgressMeshData(inProgressStroke.getVersion(), androidMeshes))
            }
        }

    /**
     * Create a new [AndroidMesh] for the unpacked mesh at [meshIndex] in brush coat [coatIndex] of
     * the given [inProgressStroke].
     */
    @VisibleForTesting
    internal fun createAndroidMesh(
        inProgressStroke: InProgressStroke,
        coatIndex: Int,
        meshIndex: Int,
    ): AndroidMesh? {
        inProgressStroke.populateMeshBounds(coatIndex, scratchBoxAccumulator)
        val bounds = scratchBoxAccumulator.box ?: return null // Empty mesh; nothing to render.
        val vertexCount = inProgressStroke.getVertexCount(coatIndex, meshIndex)
        if (vertexCount < 3) {
            // Fail gracefully when mesh doesn't contain enough vertices for a full triangle. The
            // empty
            // bounds check above should cover a truly empty mesh, so this case should log only on
            // even
            // stranger cases with just 1 or 2 vertices.
            return null
        }
        return AndroidMesh(
            obtainShaderMetadata(inProgressStroke.getMeshFormat(coatIndex), isPacked = false)
                .meshSpecification,
            AndroidMesh.TRIANGLES,
            inProgressStroke.getRawVertexBuffer(coatIndex, meshIndex),
            vertexCount,
            inProgressStroke.getRawTriangleIndexBuffer(coatIndex, meshIndex),
            RectF(bounds.xMin, bounds.yMin, bounds.xMax, bounds.yMax),
        )
    }

    /**
     * Returns a [ShaderMetadata] compatible with the [isPacked] state of the given [MeshFormat]'s
     * vertex format. This may be newly created, or an internally cached value.
     *
     * This method manages read and write access to both [meshFormatToPackedShaderMetadata] and
     * [meshFormatToUnpackedShaderMetadata]
     */
    @VisibleForTesting
    internal fun obtainShaderMetadata(meshFormat: MeshFormat, isPacked: Boolean): ShaderMetadata {
        val meshFromatToShaderMetaData =
            if (isPacked) meshFormatToPackedShaderMetadata else meshFormatToUnpackedShaderMetadata
        // Check the cache first.
        return getCachedValue(meshFormat, meshFromatToShaderMetaData, isPacked)
            ?: createShaderMetadata(meshFormat, isPacked).also {
                // Populate the cache before returning the newly-created ShaderMetadata.
                meshFromatToShaderMetaData.add(Pair(meshFormat, it))
            }
    }

    private fun createShaderMetadata(meshFormat: MeshFormat, isPacked: Boolean): ShaderMetadata {
        // Fill "out" parameter arrays with invalid data, to fail fast in case anything goes wrong.
        val attributeTypesOut = IntArray(MAX_ATTRIBUTES) { Type.INVALID_NATIVE_VALUE }
        val attributeOffsetsBytesOut = IntArray(MAX_ATTRIBUTES) { INVALID_OFFSET }
        val attributeNamesOut = Array(MAX_ATTRIBUTES) { INVALID_NAME }
        val vertexStrideBytesOut = intArrayOf(INVALID_VERTEX_STRIDE)
        val varyingTypesOut = IntArray(MAX_VARYINGS) { Type.INVALID_NATIVE_VALUE }
        val varyingNamesOut = Array(MAX_VARYINGS) { INVALID_NAME }
        val uniformIdsOut = IntArray(MAX_UNIFORMS) { UniformId.INVALID_NATIVE_VALUE }
        val uniformUnpackingIndicesOut = IntArray(MAX_UNIFORMS) { INVALID_ATTRIBUTE_INDEX }
        val uniformNamesOut = Array(MAX_UNIFORMS) { INVALID_NAME }
        val vertexShaderOut = arrayOf("unset vertex shader")
        val fragmentShaderOut = arrayOf("unset fragment shader")
        CanvasMeshRendererNative.fillSkiaMeshSpecData(
            meshFormat.nativePointer,
            isPacked,
            attributeTypesOut,
            attributeOffsetsBytesOut,
            attributeNamesOut,
            vertexStrideBytesOut,
            varyingTypesOut,
            varyingNamesOut,
            uniformIdsOut,
            uniformUnpackingIndicesOut,
            uniformNamesOut,
            vertexShaderOut,
            fragmentShaderOut,
        )
        val attributes = mutableListOf<MeshSpecification.Attribute>()
        for (attrIndex in 0 until MAX_ATTRIBUTES) {
            val type = Type.fromNativeValue(attributeTypesOut[attrIndex]) ?: break
            val offset = attributeOffsetsBytesOut[attrIndex]
            val name = attributeNamesOut[attrIndex]
            attributes.add(MeshSpecification.Attribute(type.meshSpecValue, offset, name))
        }
        val varyings = mutableListOf<MeshSpecification.Varying>()
        for (varyingIndex in 0 until MAX_VARYINGS) {
            val type = Type.fromNativeValue(varyingTypesOut[varyingIndex]) ?: break
            val name = varyingNamesOut[varyingIndex]
            varyings.add(MeshSpecification.Varying(type.meshSpecValue, name))
        }
        var brushColorOklabUniformName = INVALID_NAME
        var positionUnpackingParamsUniformName = INVALID_NAME
        var positionAttributeIndex = INVALID_ATTRIBUTE_INDEX
        var sideDerivativeUnpackingParamsUniformName = INVALID_NAME
        var sideDerivativeAttributeIndex = INVALID_ATTRIBUTE_INDEX
        var forwardDerivativeUnpackingParamsUniformName = INVALID_NAME
        var forwardDerivativeAttributeIndex = INVALID_ATTRIBUTE_INDEX
        var objectToCanvasLinearComponentUniformName = INVALID_NAME
        var textureMappingName = INVALID_NAME
        var textureAnimationProgressName = INVALID_NAME
        var numTextureAnimationFramesName = INVALID_NAME
        var numTextureAnimationRowsName = INVALID_NAME
        var numTextureAnimationColumnsName = INVALID_NAME
        var animationRepeatModeName = INVALID_NAME

        for (uniformIndex in 0 until MAX_UNIFORMS) {
            val id = UniformId.fromNativeValue(uniformIdsOut[uniformIndex]) ?: break
            val name = uniformNamesOut[uniformIndex]
            val attributeIndex = uniformUnpackingIndicesOut[uniformIndex]
            when (id) {
                UniformId.OBJECT_TO_CANVAS_LINEAR_COMPONENT ->
                    objectToCanvasLinearComponentUniformName = name
                UniformId.BRUSH_COLOR_OKLAB -> brushColorOklabUniformName = name
                UniformId.POSITION_UNPACKING_TRANSFORM -> {
                    check(isPacked) {
                        "Unpacking transform uniform is only supported for packed meshes."
                    }
                    positionUnpackingParamsUniformName = name
                    positionAttributeIndex = attributeIndex
                }
                UniformId.SIDE_DERIVATIVE_UNPACKING_TRANSFORM -> {
                    check(isPacked) {
                        "Unpacking transform uniform is only supported for packed meshes."
                    }
                    sideDerivativeUnpackingParamsUniformName = name
                    sideDerivativeAttributeIndex = attributeIndex
                }
                UniformId.FORWARD_DERIVATIVE_UNPACKING_TRANSFORM -> {
                    check(isPacked) {
                        "Unpacking transform uniform is only supported for packed meshes."
                    }
                    forwardDerivativeUnpackingParamsUniformName = name
                    forwardDerivativeAttributeIndex = attributeIndex
                }
                UniformId.TEXTURE_MAPPING -> textureMappingName = name
                UniformId.TEXTURE_ANIMATION_PROGRESS -> textureAnimationProgressName = name
                UniformId.NUM_TEXTURE_ANIMATION_FRAMES -> numTextureAnimationFramesName = name
                UniformId.NUM_TEXTURE_ANIMATION_ROWS -> numTextureAnimationRowsName = name
                UniformId.NUM_TEXTURE_ANIMATION_COLUMNS -> numTextureAnimationColumnsName = name
                UniformId.ANIMATION_REPEAT_MODE -> animationRepeatModeName = name
            }
        }
        // Color and object-to-canvas uniforms are required for all meshes.
        check(objectToCanvasLinearComponentUniformName != INVALID_NAME)
        check(brushColorOklabUniformName != INVALID_NAME)
        // Unpacking transform uniforms are required for and only for packed meshes.
        check(
            !isPacked ||
                (positionUnpackingParamsUniformName != INVALID_NAME &&
                    sideDerivativeUnpackingParamsUniformName != INVALID_NAME &&
                    forwardDerivativeUnpackingParamsUniformName != INVALID_NAME)
        )

        return ShaderMetadata(
            meshSpecification =
                MeshSpecification.make(
                    attributes.toTypedArray(),
                    validVertexStrideBytes(vertexStrideBytesOut[0]),
                    varyings.toTypedArray(),
                    vertexShaderOut[0],
                    fragmentShaderOut[0],
                    // The shaders output linear, premultiplied, non-clamped sRGB colors.
                    AndroidColorSpace.get(AndroidColorSpace.Named.LINEAR_EXTENDED_SRGB),
                    MeshSpecification.ALPHA_TYPE_PREMULTIPLIED,
                ),
            objectToCanvasLinearComponentUniformName = objectToCanvasLinearComponentUniformName,
            brushColorOklabUniformName = brushColorOklabUniformName,
            positionUnpackingParamsUniformName = positionUnpackingParamsUniformName,
            positionAttributeIndex = positionAttributeIndex,
            sideDerivativeUnpackingParamsUniformName = sideDerivativeUnpackingParamsUniformName,
            sideDerivativeAttributeIndex = sideDerivativeAttributeIndex,
            forwardDerivativeUnpackingParamsUniformName =
                forwardDerivativeUnpackingParamsUniformName,
            forwardDerivativeAttributeIndex = forwardDerivativeAttributeIndex,
            textureMappingName = textureMappingName,
            textureAnimationProgressName = textureAnimationProgressName,
            numTextureAnimationFramesName = numTextureAnimationFramesName,
            numTextureAnimationRowsName = numTextureAnimationRowsName,
            numTextureAnimationColumnsName = numTextureAnimationColumnsName,
            animationRepeatModeName = animationRepeatModeName,
        )
    }

    private fun validVertexStrideBytes(vertexStride: Int): Int {
        // MeshSpecification.make is documented to accept a vertex stride between 1 and 1024 bytes
        // (inclusive), but its only supported vertex attribute types are in multiples of 4 bytes,
        // so
        // its true lower bound is 4 bytes.
        require(vertexStride in 4..1024)
        return vertexStride
    }

    private fun saveRecentlyDrawnAndroidMesh(androidMesh: AndroidMesh, currentTimeMillis: Long) {
        recentlyDrawnMeshesToLastDrawTimeMillis[androidMesh] = currentTimeMillis
    }

    private fun cleanUpRecentlyDrawnAndroidMeshes(currentTimeMillis: Long) {
        if (
            recentlyDrawnMeshesLastCleanupTimeMillis + EVICTION_SCAN_PERIOD_MS > currentTimeMillis
        ) {
            return
        }
        recentlyDrawnMeshesToLastDrawTimeMillis.removeIf { _, lastDrawTimeMillis ->
            lastDrawTimeMillis + MESH_STRONG_REFERENCE_DURATION_MS < currentTimeMillis
        }
        recentlyDrawnMeshesLastCleanupTimeMillis = currentTimeMillis
    }

    @VisibleForTesting
    internal fun getRecentlyDrawnAndroidMeshesCount(): Int {
        return recentlyDrawnMeshesToLastDrawTimeMillis.size
    }

    @VisibleForTesting
    internal fun getStrokeUniformUpdateCount(): Int {
        return strokeUniformUpdateCount
    }

    @VisibleForTesting
    internal fun getCachedAndroidMesh(inkMesh: InkMesh): AndroidMesh? {
        return inkMeshToAndroidMesh[inkMesh]?.androidMesh
    }

    private fun ComposeColor.fillFloatArray(@Size(min = 4) outRgba: FloatArray) {
        outRgba[0] = this.red
        outRgba[1] = this.green
        outRgba[2] = this.blue
        outRgba[3] = this.alpha
    }

    private class MeshData
    private constructor(
        val androidMesh: AndroidMesh,
        val shaderMetadata: ShaderMetadata,
        var brushColor: ComposeColor,
        /** Mutated in place by [updateChangedUniforms] on Android V+; never exposed externally. */
        @Size(4) val objectToCanvasLinearComponent: FloatArray,
        var textureMappingValue: Int,
        var textureAnimationProgress: Float,
        var numTextureAnimationFrames: Int,
        var numTextureAnimationRows: Int,
        var numTextureAnimationColumns: Int,
        var animationRepeatModeInt: Int,
    ) {

        fun areUniformsEquivalent(
            otherBrushColor: ComposeColor,
            @Size(4) otherObjectToCanvasLinearComponent: FloatArray,
            otherTextureMappingValue: Int,
            otherTextureAnimationProgress: Float,
            otherNumTextureAnimationFrames: Int,
            otherNumTextureAnimationRows: Int,
            otherNumTextureAnimationColumns: Int,
            otherAnimationRepeatModeInt: Int,
        ): Boolean {
            return otherBrushColor == brushColor &&
                otherObjectToCanvasLinearComponent.contentEquals(objectToCanvasLinearComponent) &&
                otherTextureMappingValue == textureMappingValue &&
                otherNumTextureAnimationFrames == numTextureAnimationFrames &&
                otherNumTextureAnimationRows == numTextureAnimationRows &&
                otherNumTextureAnimationColumns == numTextureAnimationColumns &&
                otherAnimationRepeatModeInt == animationRepeatModeInt &&
                // Ignore animation progress if there's only one frame (no animation).
                (numTextureAnimationFrames == 1 ||
                    // We intentionally compare animation progress floats by equality. The apparent
                    // alternative would be converting to a frame index, but two particles in the
                    // same stroke
                    // may have different animation offsets, which may not be quantized to frame
                    // index
                    // boundaries. So there is no global "frame index" that is guaranteed to be
                    // meaningful for
                    // all particles.
                    otherTextureAnimationProgress == textureAnimationProgress)
        }

        companion object {
            fun create(
                androidMesh: AndroidMesh,
                shaderMetadata: ShaderMetadata,
                brushColor: ComposeColor,
                @Size(4) objectToCanvasLinearComponent: FloatArray,
                textureMappingValue: Int,
                textureAnimationProgress: Float,
                numTextureAnimationFrames: Int,
                numTextureAnimationRows: Int,
                numTextureAnimationColumns: Int,
                animationRepeatModeInt: Int,
            ): MeshData {
                val copied = FloatArray(4)
                System.arraycopy(
                    /* src = */ objectToCanvasLinearComponent,
                    /* srcPos = */ 0,
                    /* dest = */ copied,
                    /* destPos = */ 0,
                    /* length = */ 4,
                )
                return MeshData(
                    androidMesh,
                    shaderMetadata,
                    brushColor,
                    copied,
                    textureMappingValue,
                    textureAnimationProgress,
                    numTextureAnimationFrames,
                    numTextureAnimationRows,
                    numTextureAnimationColumns,
                    animationRepeatModeInt,
                )
            }
        }
    }

    /**
     * Contains the [android.graphics.Mesh] data for an [InProgressStroke], along with metadata used
     * to verify if that data is still valid.
     */
    private class InProgressMeshData(
        /** If this does not match [InProgressStroke.getVersion], the data is invalid. */
        val version: Long,
        /**
         * At each index, the [android.graphics.Mesh] for the corresponding partition index of the
         * [InProgressStroke], or `null` if that partition is empty.
         */
        val androidMeshes: List<AndroidMesh?>,
    )

    companion object {

        private val SUPPORTED_SELF_OVERLAP_MODES = setOf(SelfOverlap.ANY, SelfOverlap.ACCUMULATE)

        /**
         * On Android U, how long to hold a reference to an [android.graphics.Mesh] after it has
         * been drawn with [Canvas.drawMesh]. This is an imperfect workaround for a bug in the
         * native layer where the render thread is not given ownership of the mesh data to prevent
         * it from being freed before the render thread uses it for drawing.
         */
        private const val MESH_STRONG_REFERENCE_DURATION_MS = 5000
        private const val EVICTION_SCAN_PERIOD_MS = 2000

        /** All the metadata about values sent to the shader for a given mesh. Used for caching. */
        internal class ShaderMetadata(
            val meshSpecification: MeshSpecification,
            val objectToCanvasLinearComponentUniformName: String,
            val brushColorOklabUniformName: String,
            val positionUnpackingParamsUniformName: String,
            val positionAttributeIndex: Int,
            val sideDerivativeUnpackingParamsUniformName: String,
            val sideDerivativeAttributeIndex: Int,
            val forwardDerivativeUnpackingParamsUniformName: String,
            val forwardDerivativeAttributeIndex: Int,
            val textureMappingName: String,
            val textureAnimationProgressName: String,
            val numTextureAnimationFramesName: String,
            val numTextureAnimationRowsName: String,
            val numTextureAnimationColumnsName: String,
            val animationRepeatModeName: String,
        )

        internal enum class UniformId(val nativeValue: Int) {
            /**
             * The 2x2 linear component of the affine transformation from mesh / "object"
             * coordinates to the canvas. This requires that the `meshToCanvasTransform` matrix used
             * during drawing is an affine transform. Set it with [AndroidMesh.setFloatUniform]. It
             * is a `float4` with the following expected entries:
             * - `[0]`: `matrixValues[Matrix.MSCALE_X]`
             * - `[1]`: `matrixValues[Matrix.MSKEW_X]`
             * - `[2]`: `matrixValues[Matrix.MSKEW_Y]`
             * - `[3]`: `matrixValues[Matrix.MSCALE_Y]`
             */
            OBJECT_TO_CANVAS_LINEAR_COMPONENT(0),

            /**
             * The base color of the Stroke's brush, in (unpremultiplied) Oklab space, which will be
             * combined with per-vertex color shifts in the shaders. Must be specified for every
             * format.
             */
            BRUSH_COLOR_OKLAB(1),

            /**
             * The transform parameters to convert packed [InkMesh] coordinates into actual
             * ("object") coordinates. Set it with [AndroidMesh.setFloatUniform]. Must be specified
             * for packed meshes only. It is a `float4` with the following entries:
             * - `[0]`: x offset
             * - `[1]`: x scale
             * - `[2]`: y offset
             * - `[3]`: y scale
             */
            POSITION_UNPACKING_TRANSFORM(2),

            /**
             * The transform parameters to convert packed [InkMesh] side-derivative attribute values
             * into their unpacked values. Set it with [AndroidMesh.setFloatUniform]. Must be
             * specified for packed meshes only. It is a `float4` with the following entries:
             * - `[0]`: x offset
             * - `[1]`: x scale
             * - `[2]`: y offset
             * - `[3]`: y scale
             */
            SIDE_DERIVATIVE_UNPACKING_TRANSFORM(3),

            /**
             * The transform parameters to convert packed [InkMesh] forward-derivative attribute
             * values into their unpacked values. Set it with [AndroidMesh.setFloatUniform]. Must be
             * specified for packed meshes only. It is a `float4` with the following entries:
             * - `[0]`: x offset
             * - `[1]`: x scale
             * - `[2]`: y offset
             * - `[3]`: y scale
             */
            FORWARD_DERIVATIVE_UNPACKING_TRANSFORM(4),

            /**
             * The integer value of the [BrushPaint.TextureLayer.mappingInt] mode used for this
             * brush coat. Set it with [AndroidMesh.setIntUniform]. Must be specified for every
             * format. It is an `int`.
             */
            // TODO: b/375203215 - Get rid of this uniform once we are able to mix tiling and
            // winding
            // textures in a single [BrushPaint].
            TEXTURE_MAPPING(5),

            /**
             * The current progress of the texture animation. It is a `float` in the range [0, 1].
             *
             * We must pass both animation progress and number of frames to the shader, rather than
             * computing a frame index from these on the CPU and passing only that. Why? Each
             * particle in a stroke can have a different progress offset, and these offsets are not
             * quantized to animation frame boundaries. Therefore the conversion to frame indices
             * depends on both the stroke-wide progress and the per-particle offset, the latter of
             * which is only available in the vertex shader.
             */
            TEXTURE_ANIMATION_PROGRESS(6),

            /**
             * The number of frames in the texture animation. It is an `int`, and must be at
             * least 1.
             */
            NUM_TEXTURE_ANIMATION_FRAMES(7),
            NUM_TEXTURE_ANIMATION_ROWS(8),
            NUM_TEXTURE_ANIMATION_COLUMNS(9),

            /**
             * Specifies what should happen when a texture animation repeats. It is an `int`, and
             * must either be 0 for "restart" mode or 1 for "reverse" mode.
             */
            ANIMATION_REPEAT_MODE(10);

            companion object {
                const val INVALID_NATIVE_VALUE = -1

                fun fromNativeValue(nativeValue: Int): UniformId? {
                    for (type in UniformId.values()) {
                        if (type.nativeValue == nativeValue) return type
                    }
                    return null
                }
            }
        }

        //
        // [MeshSpecification] limits the number of attributes to 8 and the number of varyings to 6
        // (see
        // https://developer.android.com/reference/android/graphics/MeshSpecification). This
        // limitation
        // comes from Skia (see https://api.skia.org/classSkMeshSpecification.html).
        private const val MAX_ATTRIBUTES = 8
        private const val MAX_VARYINGS = 6
        // [MeshSpecification] doesn't seem to place any clear limit on the number of uniforms, so
        // this
        // value is just the size we choose to use for our array. Currently it is set to the actual
        // number of uniforms we happen to use right now.
        private const val MAX_UNIFORMS = 11

        private const val INVALID_OFFSET = -1
        private const val INVALID_VERTEX_STRIDE = -1
        private const val INVALID_NAME = ")"
        private const val INVALID_ATTRIBUTE_INDEX = -1

        internal enum class Type(val nativeValue: Int, val meshSpecValue: Int) {
            FLOAT(0, MeshSpecification.TYPE_FLOAT),
            FLOAT2(1, MeshSpecification.TYPE_FLOAT2),
            FLOAT3(2, MeshSpecification.TYPE_FLOAT3),
            FLOAT4(3, MeshSpecification.TYPE_FLOAT4),
            UBYTE4(4, MeshSpecification.TYPE_UBYTE4);

            // Note that we don't include `INT` here (even though we use that as a uniform type)
            // because
            // there is no [MeshSpecification] constant for it. On the native side, the `kInt`
            // enumerator
            // is assigned a value of 5.

            companion object {
                const val INVALID_NATIVE_VALUE = -1

                fun fromNativeValue(nativeValue: Int): Type? {
                    for (type in Type.values()) {
                        if (type.nativeValue == nativeValue) return type
                    }
                    return null
                }
            }
        }

        /**
         * Returns the [T] associated with [key] in [cache]. If [isPacked] is false, keys are
         * considered equivalent if their unpacked format is the same; if true, if their packed
         * format is the same. This provides a map-like getter interface for a cache implemented as
         * a list of key-value pairs. Returns `null` if no equivalent key is found.
         */
        private fun <T> getCachedValue(
            key: MeshFormat,
            cache: ArrayList<Pair<MeshFormat, T>>,
            isPacked: Boolean,
        ): T? {
            // Iterate by index to avoid allocating an Iterator on every mesh or coat draw.
            for (i in cache.indices) {
                val (format, item) = cache[i]
                if (isPacked && format.isPackedEquivalent(key)) {
                    return item
                } else if (!isPacked && format.isUnpackedEquivalent(key)) {
                    return item
                }
            }
            return null
        }

        private fun finalBlendMode(brushPaint: BrushPaint): BlendMode =
            brushPaint.textureLayers.lastOrNull()?.let { it.blendMode.toBlendMode() }
                ?: BlendMode.MODULATE

        /**
         * Returns the number of texture animation frames in the [BrushPaint]. (This is actually
         * specified separately in each texture layer, but currently, we require all texture layers
         * in the same paint to have the same number of animation frames.)
         */
        private fun getNumTextureAnimationFrames(brushPaint: BrushPaint): Int {
            val layer = brushPaint.textureLayers.firstOrNull()
            return when (layer) {
                is BrushPaint.StampingTexture -> layer.animationFrames
                else -> 1
            }
        }

        private fun getNumTextureAnimationRows(brushPaint: BrushPaint): Int {
            val layer = brushPaint.textureLayers.firstOrNull()
            return when (layer) {
                is BrushPaint.StampingTexture -> layer.animationRows
                else -> 1
            }
        }

        private fun getNumTextureAnimationColumns(brushPaint: BrushPaint): Int {
            val layer = brushPaint.textureLayers.firstOrNull()
            return when (layer) {
                is BrushPaint.StampingTexture -> layer.animationColumns
                else -> 1
            }
        }

        private fun getAnimationRepeatModeInt(brushPaint: BrushPaint): Int {
            val stampingLayer =
                brushPaint.textureLayers.firstOrNull() as? BrushPaint.StampingTexture
            return if (stampingLayer?.animationRepeatMode == AnimationRepeatMode.REVERSE) 1 else 0
        }

        private val MeshAttributeUnpackingParams.xOffset
            get() = components[0].offset

        private val MeshAttributeUnpackingParams.xScale
            get() = components[0].scale

        private val MeshAttributeUnpackingParams.yOffset
            get() = components[1].offset

        private val MeshAttributeUnpackingParams.yScale
            get() = components[1].scale
    }
}

/** Singleton wrapper around native JNI calls. */
@UsedByNative
@OptIn(InkInternalOnlyApi::class)
internal object CanvasMeshRendererNative {
    init {
        NativeLoader.load()
    }

    /**
     * Retrieves data analogous to [MeshSpecification] from native code. It makes use of "out"
     * parameters to return this data, as it is tedious (and therefore error-prone) to construct and
     * return complex objects from JNI. These "out" parameters are all arrays, as those are well
     * supported by JNI, especially primitive arrays.
     *
     * @param meshFormatNativePointer The pointer address of a [MeshFormat].
     * @param isPacked Whether to fill the mesh spec with properties describing a packed format (as
     *   in `ink::Mesh`) or an unpacked format (as in `ink::MutableMesh`).
     * @param attributeTypesOut An array that can hold at least [CanvasMeshRenderer.MAX_ATTRIBUTES]
     *   values. It will contain the resulting attribute types aligning with
     *   [CanvasMeshRenderer.Type.nativeValue]. The number of attributes will be determined by the
     *   first index of this array with an invalid value, and that attribute count will determine
     *   the number of entries to look at in [attributeOffsetsBytesOut] and [attributeNamesOut]. See
     *   [MeshSpecification.Attribute.getType].
     * @param attributeOffsetsBytesOut An array that can hold at least
     *   [CanvasMeshRenderer.MAX_ATTRIBUTES] values. Specifies the layout of each vertex of the raw
     *   data for a mesh, where each vertex is a contiguous chunk of memory and each attribute is
     *   located at a particular number of bytes (offset) from the beginning of that vertex's chunk
     *   of memory.
     * @param attributeNamesOut The names of each attribute, referenced in the shader code.
     * @param vertexStrideBytesOut In the raw data of the mesh vertices, the number of bytes between
     *   the start of each vertex. See [attributeOffsetsBytesOut] for how each attribute is laid
     *   out.
     * @param varyingTypesOut An array that can hold at least [CanvasMeshRenderer.MAX_VARYINGS]
     *   values. It will contain the resulting varying types aligning with
     *   [CanvasMeshRenderer.Type.nativeValue]. The number of varyings will be determined by the
     *   first index of this array with an invalid value, and that varying count will determine the
     *   number of entries to look at in [varyingNamesOut]. See [MeshSpecification.Varying.getType].
     * @param varyingNamesOut The names of each varying, referenced in the shader code.
     * @param vertexShaderOut An array with at least one element that will be filled in by the
     *   string vertex shader code.
     * @param fragmentShaderOut An array with at least one element that will be filled in by the
     *   string fragment shader code.
     * @throws IllegalArgumentException if an unrecognized format was passed in
     */
    @UsedByNative
    external fun fillSkiaMeshSpecData(
        meshFormatNativePointer: Long,
        isPacked: Boolean,
        attributeTypesOut: IntArray,
        attributeOffsetsBytesOut: IntArray,
        attributeNamesOut: Array<String>,
        vertexStrideBytesOut: IntArray,
        varyingTypesOut: IntArray,
        varyingNamesOut: Array<String>,
        uniformIdsOut: IntArray,
        uniformUnpackingIndicesOut: IntArray,
        uniformNamesOut: Array<String>,
        vertexShaderOut: Array<String>,
        fragmentShaderOut: Array<String>,
    )
}
