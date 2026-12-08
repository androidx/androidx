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

package androidx.compose.ui.graphics.layer.backdrop

import android.graphics.Canvas as NativeCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.collection.MutableLongList
import androidx.collection.MutableObjectList
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.AndroidCanvas
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.toSize

/** Callbacks an active scene replay handles when layers are drawn into its canvas. */
@RequiresApi(Build.VERSION_CODES.S)
internal interface BackdropReplay {
    /** Returns true while this replay is recording into [canvas]. */
    fun isRecordingInto(canvas: NativeCanvas): Boolean

    /** Handles drawing [layer] into [canvas]; returns true if the replay handled it. */
    fun intercept(layer: GraphicsLayer, canvas: Canvas): Boolean

    /** Records an off-spine reference to [layer] and returns the owning scene layer, if any. */
    fun onReferenced(layer: GraphicsLayer): GraphicsLayer?
}

/**
 * Copies the current recorded transformation matrix of this canvas into [outMatrix].
 *
 * No non-deprecated replacement exists on [android.graphics.Canvas] or
 * [android.graphics.RecordingCanvas] on API 31+. Because `sceneLayer`'s own `RecordingCanvas`
 * starts at the identity matrix (unlike a hardware-accelerated View canvas), `getMatrix` returns
 * the exact local transform recorded so far.
 */
@Suppress("DEPRECATION")
internal fun NativeCanvas.readRecordedMatrix(outMatrix: Matrix) {
    getMatrix(outMatrix)
}

/**
 * Replays the window's painter-order content before [capture]'s target layer into [capture]'s scene
 * layer.
 *
 * Spine layers are replayed inline (without their compositing, which applies when they composite
 * the target layer) while off-spine layers are referenced or culled against [keptArea] /
 * [cullBounds]. Once the target layer is reached, remaining spine drawing is redirected into
 * [discardNode].
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BackdropSceneReplayer(
    private val capture: BackdropCapture,
    private val host: BackdropHostImpl,
) : BackdropReplay {

    private val discardNode = RenderNode("backdropDiscard")
    private val inlineScopes = MutableObjectList<CanvasDrawScope>(0)
    private val shadowNodes = MutableObjectList<RenderNode>(0)
    private var shadowPaint: Paint? = null

    val inlinedOffSpineLayers = MutableObjectList<GraphicsLayer>(0)
    val culledLayers = MutableObjectList<GraphicsLayer>(0)
    val culledLayerSizes = MutableLongList(0)

    val parentToScene = Matrix()
    val targetToScene = Matrix()

    /** [cullBounds] inflated by [CullMarginPx] so small movements avoid re-replaying the scene. */
    val keptArea = RectF()

    /** Target layer's current capture bounds (including outsets and blur margin) in scene space. */
    val shownArea = RectF()

    /** Exact [shownArea] snapshot from the last culled replay, used for culling backdrop layers. */
    val cullBounds = RectF()

    private val scratchRect = RectF()
    private val scratchMatrix = Matrix()

    var isTargetReached = false
    var isCullActive = false
    var hasCulledBackdrop = false

    /**
     * Monotonic replay serial stamped on intercepted layers to avoid double-counting references.
     */
    var serial = 0

    private var spineLevel = 0
    private var inlineDepth = 0
    private var isDiscardingDraws = false
    private var replayCanvas: AndroidCanvas? = null
    private var sceneCanvas: NativeCanvas? = null
    private var discardCanvas: NativeCanvas? = null

    /**
     * Resets replay tracking state and initializes [cullBounds] / [keptArea] when [cull] is true.
     */
    fun prepareForRecord(cull: Boolean) {
        clearTrackedLayers()
        isCullActive = false
        hasCulledBackdrop = false
        if (cull) {
            computeShownArea()
            if (targetToScene.isAffine) {
                isCullActive = true
                cullBounds.set(shownArea)
                keptArea.set(shownArea)
                keptArea.inset(-CullMarginPx, -CullMarginPx)
            }
        }
        isTargetReached = false
    }

    /** Clears lists of layers inlined or culled during the last scene replay. */
    fun clearTrackedLayers() {
        inlinedOffSpineLayers.clear()
        culledLayers.clear()
        culledLayerSizes.clear()
    }

    /** Releases tracked layers and discards auxiliary discard and shadow RenderNodes. */
    fun release() {
        clearTrackedLayers()
        discardNode.discardDisplayList()
        shadowNodes.forEach { it.discardDisplayList() }
        shadowNodes.clear()
    }

    /**
     * Recomputes [targetToScene] and [shownArea] from [parentToScene] and [capture]'s target layer
     * bounds.
     */
    fun computeShownArea() {
        val target = capture.targetLayer
        val margin = capture.decalBlurMarginPx
        targetToScene.set(parentToScene)
        target.preConcatLayerTransform(targetToScene)
        shownArea.set(
            -maxOf(target.outsetLeft, margin).toFloat(),
            -maxOf(target.outsetTop, margin).toFloat(),
            target.size.width + maxOf(target.outsetRight, margin).toFloat(),
            target.size.height + maxOf(target.outsetBottom, margin).toFloat(),
        )
        targetToScene.mapRect(shownArea)
    }

    /** Returns true when [shownArea] moved outside the region covered by the last culled replay. */
    fun isCullOutdated(): Boolean {
        if (!targetToScene.isAffine) return isCullActive
        val movedOutsideCullBounds = !cullBounds.contains(shownArea)
        if (capture.dropped.isNotEmpty() && movedOutsideCullBounds) return true
        return culledLayers.isNotEmpty() &&
            (!keptArea.contains(shownArea) || (hasCulledBackdrop && movedOutsideCullBounds))
    }

    /**
     * Replays earlier window roots and [capture]'s spine into [scope] up to [capture]'s target
     * layer.
     */
    fun replay(scope: DrawScope) {
        val canvas = scope.drawContext.canvas as AndroidCanvas
        val native = canvas.internalCanvas
        val saveCount = native.saveCount
        replayCanvas = canvas
        sceneCanvas = native
        discardCanvas = null
        spineLevel = -1
        inlineDepth = 0
        isDiscardingDraws = false
        val previousReplay = host.activeReplay
        host.activeReplay = this
        try {
            // Spine layers already observe state reads during their own record().
            Snapshot.withoutReadObservation {
                val earlierRoots = capture.earlierRoots
                for (i in 0 until earlierRoots.size) {
                    val earlier = earlierRoots[i]
                    if (!earlier.isReleased) earlier.draw(canvas, null)
                }
                if (capture.spine.isEmpty()) {
                    parentToScene.reset()
                    isTargetReached = true
                } else {
                    capture.spine[0].draw(canvas, null)
                }
            }
        } finally {
            host.activeReplay = previousReplay
            spineLevel = 0
            if (isDiscardingDraws) {
                canvas.internalCanvas = native
                discardNode.endRecording()
                discardNode.discardDisplayList()
            }
            native.restoreToCount(saveCount)
            replayCanvas = null
            sceneCanvas = null
            discardCanvas = null
            isDiscardingDraws = false
        }
    }

    override fun isRecordingInto(canvas: NativeCanvas): Boolean =
        canvas === sceneCanvas || canvas === discardCanvas

    override fun intercept(layer: GraphicsLayer, canvas: Canvas): Boolean {
        if (isDiscardingDraws) return true
        if (layer === capture.targetLayer) {
            sceneCanvas!!.readRecordedMatrix(parentToScene)
            isTargetReached = true
            redirectDrawsToDiscard()
            return true
        }
        val spine = capture.spine
        if (spineLevel + 1 < spine.size && layer === spine[spineLevel + 1]) {
            if (layer.shadowElevation > 0f) drawShadowOf(layer)
            replayInline(layer)
            return true
        }
        if (isCullActive) {
            val drawsCapture = host.captureWeightOf(layer, capture) != 0
            if (isOutsideBounds(layer, if (drawsCapture) cullBounds else keptArea)) {
                capture.retain(layer)
                culledLayers.add(layer)
                culledLayerSizes.add(layer.size.packedValue)
                if (drawsCapture) hasCulledBackdrop = true
                return true
            }
        }
        if (shouldInlineOffSpine(layer)) {
            inlinedOffSpineLayers.add(layer)
            capture.retain(layer)
            replayInline(layer, onSpine = false)
            return true
        }
        if (capture.dropped.contains(layer) && host.captureWeightOf(layer, capture) != 0) {
            // Exceeds stacking budget: draw content without its backdrops.
            capture.candidates.add(layer)
            (layer.impl as? BackdropLayerImpl)?.drawMirror(canvas)
            return true
        }
        return false
    }

    /**
     * Unclipped container layers off the spine (such as lazy-list items) hold backdrop layers
     * without being one; inlining them lets each child backdrop layer be culled or weighed
     * individually instead of counting the entire container against [MaxWeight].
     */
    private fun shouldInlineOffSpine(layer: GraphicsLayer): Boolean {
        val wrapper = layer.impl as? BackdropLayerImpl ?: return false
        return !wrapper.isInlining &&
            wrapper.capture == null &&
            layer.alpha == 1f &&
            layer.shadowElevation == 0f &&
            !layer.requiresIsolatedCompositing &&
            host.captureWeightOf(layer, capture) != 0
    }

    override fun onReferenced(layer: GraphicsLayer): GraphicsLayer? {
        if (isDiscardingDraws) return null
        val wrapper = layer.impl as? BackdropLayerImpl
        if (wrapper == null) {
            if (
                isCullActive &&
                    layer.backdropLayer?.backdropHost === host &&
                    isOutsideBounds(layer, keptArea)
            ) {
                // Two-step handoff: retain() wraps layer in a BackdropLayerImpl so the immediately
                // following impl.draw() enters replay.intercept() to cull it cleanly without
                // adding a phantom sub-layer dependency on sceneLayer.
                capture.retain(layer)
                (layer.impl as? BackdropLayerImpl)?.isReferencedByReplay = true
                return null
            }
            return capture.sceneLayer
        }
        if (wrapper.interceptSerial == serial) return null
        if (host.captureWeightOf(layer, capture) != 0) {
            capture.candidates.add(layer)
            capture.weightedCaptures.add(layer)
        }
        return capture.sceneLayer
    }

    private fun isOutsideBounds(layer: GraphicsLayer, area: RectF): Boolean {
        sceneCanvas!!.readRecordedMatrix(scratchMatrix)
        if (!layer.mapClippedBounds(scratchMatrix, scratchRect)) return false
        return !RectF.intersects(scratchRect, area)
    }

    private fun redirectDrawsToDiscard() {
        val canvas = replayCanvas!!
        val real = canvas.internalCanvas
        val size = capture.windowSize()
        discardNode.setPosition(0, 0, size.width, size.height)
        val discard = discardNode.beginRecording()
        real.readRecordedMatrix(scratchMatrix)
        discard.concat(scratchMatrix)
        // Match the real canvas's save depth so subsequent restore() calls on discard do not
        // underflow.
        repeat(real.saveCount - 1) { discard.save() }
        canvas.internalCanvas = discard
        discardCanvas = discard
        isDiscardingDraws = true
    }

    /**
     * Spine layers are replayed inline rather than drawn as RenderNodes, so a stand-in RenderNode
     * casts [layer]'s elevation shadow before its content.
     */
    private fun drawShadowOf(layer: GraphicsLayer) {
        val native = sceneCanvas!!
        val index = spineLevel + 1
        while (shadowNodes.size <= index) shadowNodes.add(RenderNode("backdropShadow"))
        val node = shadowNodes[index]
        val left = layer.topLeft.x
        val top = layer.topLeft.y
        val width = layer.size.width
        val height = layer.size.height
        val outsetLeft = layer.outsetLeft
        val outsetTop = layer.outsetTop
        val nodeWidth = outsetLeft + width + layer.outsetRight
        val nodeHeight = outsetTop + height + layer.outsetBottom
        node.setPosition(
            left - outsetLeft,
            top - outsetTop,
            left - outsetLeft + nodeWidth,
            top - outsetTop + nodeHeight,
        )
        node.clipToBounds = false
        val pivot = layer.pivotOffset
        node.pivotX = (if (pivot.isUnspecified) width / 2f else pivot.x) + outsetLeft
        node.pivotY = (if (pivot.isUnspecified) height / 2f else pivot.y) + outsetTop
        node.scaleX = layer.scaleX
        node.scaleY = layer.scaleY
        node.translationX = layer.translationX
        node.translationY = layer.translationY
        node.rotationX = layer.rotationX
        node.rotationY = layer.rotationY
        node.rotationZ = layer.rotationZ
        node.cameraDistance = layer.cameraDistance
        node.elevation = layer.shadowElevation
        node.ambientShadowColor = layer.ambientShadowColor.toArgb()
        node.spotShadowColor = layer.spotShadowColor.toArgb()
        node.alpha = layer.alpha
        node.setOutline(layer.obtainConfiguredAndroidOutline())
        // HWUI casts a shadow only for a RenderNode with a non-empty display list.
        val recording = node.beginRecording()
        try {
            recording.drawRect(
                0f,
                0f,
                nodeWidth.toFloat(),
                nodeHeight.toFloat(),
                obtainShadowPaint(),
            )
        } finally {
            node.endRecording()
        }
        native.enableZ()
        native.drawRenderNode(node)
        native.disableZ()
    }

    private fun obtainShadowPaint(): Paint =
        shadowPaint
            ?: Paint().also {
                it.color = AndroidColor.TRANSPARENT
                shadowPaint = it
            }

    private fun replayInline(layer: GraphicsLayer, onSpine: Boolean = true) {
        val canvas = replayCanvas!!
        val native = sceneCanvas!!
        val wrapper = layer.impl as? BackdropLayerImpl
        val wasInlining = wrapper?.isInlining == true
        val saveCount = layer.applyLayerTransformAndClip(canvas)
        if (onSpine) spineLevel++
        val depth = inlineDepth++
        while (inlineScopes.size <= depth) inlineScopes.add(CanvasDrawScope())
        wrapper?.isInlining = true
        try {
            // Left null so child layers drawn here report through onParentlessDraw.
            inlineScopes[depth].draw(
                layer.recordedDensity,
                layer.recordedLayoutDirection,
                canvas,
                layer.size.toSize(),
            ) {
                val inlined = wrapper?.capture
                if (inlined != null) {
                    capture.candidates.add(layer)
                    if (!capture.dropped.contains(layer)) {
                        capture.weightedCaptures.add(layer)
                        inlined.captureLayer.draw(canvas, capture.sceneLayer)
                    }
                }
                layer.replayDrawBlock(this)
            }
        } finally {
            inlineDepth--
            if (onSpine) spineLevel--
            native.restoreToCount(saveCount)
            wrapper?.isInlining = wasInlining
        }
    }
}

private const val CullMarginPx = 256f
