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
import android.graphics.Matrix
import android.graphics.Outline
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.BackdropLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayerImpl
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/**
 * Observing [GraphicsLayerImpl] decorator installed on [GraphicsLayer.impl] while a layer owns,
 * contains, or is watched by a [BackdropCapture].
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BackdropLayerImpl(
    private var delegate: GraphicsLayerImpl,
    val graphicsLayer: GraphicsLayer,
    private val host: BackdropHostImpl?,
) : GraphicsLayerImpl, BackdropLayer {

    override val backdropHostProvider: BackdropHostProvider?
        get() = (delegate as? BackdropLayer)?.backdropHostProvider

    override val backdropHost: BackdropHost?
        get() = host?.takeIf { it.isActive }

    override var backdropEffect: RenderEffect? = null

    var capture: BackdropCapture? = null
        private set

    var retainCount = 0

    private var mirror: IsolatedLayerMirror? = null
    private var recordingBlock: (DrawScope.() -> Unit)? = null

    /** Number of unresolved external or pre-bind canvases that drew [mirror]. */
    var untrackedMirrorDraws = 0

    /** Set when [mirror] was drawn while recording another [IsolatedLayerMirror]. */
    var isMirrorDrawnInMirror = false

    /** Set when [mirror] was drawn during a window draw pass before binding as a window root. */
    var isMirroredInWindowPass = false

    /**
     * The layer whose display list is expected to draw this layer (null for a window root) once
     * [isExpectedParentKnown] is true. Draws elsewhere substitute [mirror].
     */
    var expectedParent: GraphicsLayer? = null
    private var expectedEpoch = 0

    var isExpectedParentKnown: Boolean
        get() = expectedEpoch != 0 && expectedEpoch == host?.activationEpoch
        set(value) {
            expectedEpoch = if (value) host?.activationEpoch ?: 0 else 0
        }

    /**
     * Activation epoch in which this layer last moved to a fresh backing node. Unwrapped once the
     * host deactivates or advances to a new epoch and nothing retains this wrapper.
     */
    private var isolatedEpoch = 0

    val isIsolated: Boolean
        get() = isolatedEpoch != 0 && isolatedEpoch == host?.activationEpoch

    /** Set when [isolateForActivation] replaces [delegate], until the parent records again. */
    var isNodeReplaced = false

    /** Set when this layer is about to be drawn parentless into a replayed scene. */
    var isReferencedByReplay = false

    /** Set while [BackdropSceneReplayer] is actively replaying this layer inline. */
    var isInlining = false

    /** Recording ID assigned to this layer's most recent [record] call. */
    var lastRecordingId = 0
        private set

    /** Replay serial in which this layer was last intercepted by [BackdropReplay.intercept]. */
    var interceptSerial = 0
        private set

    /** Painter-order sequence number assigned when drawn inside a parent recording. */
    var drawOrder = 0

    /** Number of times this layer was drawn during the parent recording [drawsCountedIn]. */
    var draws = 0

    /** Recording ID of the parent recording in which [draws] was counted. */
    var drawsCountedIn = 0

    private var lastOutsetLeft = graphicsLayer.outsetLeft
    private var lastOutsetTop = graphicsLayer.outsetTop
    private var lastOutsetRight = graphicsLayer.outsetRight
    private var lastOutsetBottom = graphicsLayer.outsetBottom

    private val scopedBlock: DrawScope.() -> Unit = {
        val activeHost = host!!
        activeHost.onWrappedRecordingStarted(graphicsLayer, drawContext.canvas.nativeCanvas)
        try {
            recordingBlock?.invoke(this)
        } finally {
            activeHost.onWrappedRecordingFinished()
        }
    }

    override val layerId: Long
        get() = delegate.layerId

    override val ownerId: Long
        get() = delegate.ownerId

    override var isInvalidated: Boolean
        get() = delegate.isInvalidated
        set(value) {
            delegate.isInvalidated = value
        }

    override val hasDisplayList: Boolean
        get() = delegate.hasDisplayList

    override fun calculateMatrix(): Matrix = delegate.calculateMatrix()

    /**
     * Draws the backing [delegate] directly for [GraphicsLayer.toImageBitmap], bypassing backdrop
     * tracking, replay interception, and mirror substitution.
     */
    override fun drawForSnapshot(canvas: Canvas) {
        delegate.draw(canvas)
    }

    override val recordingCanvas: Canvas?
        get() = (delegate as? BackdropLayer)?.recordingCanvas

    override fun isRecordingInto(canvas: NativeCanvas): Boolean =
        (delegate as? BackdropLayer)?.isRecordingInto(canvas) == true

    override fun recreateImpl(): GraphicsLayerImpl? = (delegate as? BackdropLayer)?.recreateImpl()

    override var compositingStrategy: CompositingStrategy
        get() = delegate.compositingStrategy
        set(value) {
            delegate.compositingStrategy = value
            onPropertyChanged()
        }

    override var pivotOffset: Offset
        get() = delegate.pivotOffset
        set(value) {
            delegate.pivotOffset = value
            onPropertyChanged()
        }

    override var alpha: Float
        get() = delegate.alpha
        set(value) {
            delegate.alpha = value
            onPropertyChanged()
        }

    override var blendMode: BlendMode
        get() = delegate.blendMode
        set(value) {
            delegate.blendMode = value
            onPropertyChanged()
        }

    override var colorFilter: ColorFilter?
        get() = delegate.colorFilter
        set(value) {
            delegate.colorFilter = value
            onPropertyChanged()
        }

    override var scaleX: Float
        get() = delegate.scaleX
        set(value) {
            delegate.scaleX = value
            onPropertyChanged()
        }

    override var scaleY: Float
        get() = delegate.scaleY
        set(value) {
            delegate.scaleY = value
            onPropertyChanged()
        }

    override var translationX: Float
        get() = delegate.translationX
        set(value) {
            delegate.translationX = value
            onPropertyChanged()
        }

    override var translationY: Float
        get() = delegate.translationY
        set(value) {
            delegate.translationY = value
            onPropertyChanged()
        }

    override var shadowElevation: Float
        get() = delegate.shadowElevation
        set(value) {
            delegate.shadowElevation = value
            onPropertyChanged()
        }

    override var ambientShadowColor: Color
        get() = delegate.ambientShadowColor
        set(value) {
            delegate.ambientShadowColor = value
            onPropertyChanged()
        }

    override var spotShadowColor: Color
        get() = delegate.spotShadowColor
        set(value) {
            delegate.spotShadowColor = value
            onPropertyChanged()
        }

    override var rotationX: Float
        get() = delegate.rotationX
        set(value) {
            delegate.rotationX = value
            onPropertyChanged()
        }

    override var rotationY: Float
        get() = delegate.rotationY
        set(value) {
            delegate.rotationY = value
            onPropertyChanged()
        }

    override var rotationZ: Float
        get() = delegate.rotationZ
        set(value) {
            delegate.rotationZ = value
            onPropertyChanged()
        }

    override var cameraDistance: Float
        get() = delegate.cameraDistance
        set(value) {
            delegate.cameraDistance = value
            onPropertyChanged()
        }

    override var clip: Boolean
        get() = delegate.clip
        set(value) {
            val different = delegate.clip != value
            delegate.clip = value
            if (different) onPropertyChanged()
        }

    override var renderEffect: RenderEffect?
        get() = delegate.renderEffect
        set(value) {
            delegate.renderEffect = value
            onPropertyChanged()
        }

    override fun setPosition(x: Int, y: Int, size: IntSize) {
        delegate.setPosition(x, y, size)
        onPropertyChanged()
    }

    override fun setOutline(outline: Outline?, outlineSize: IntSize) {
        delegate.setOutline(outline, outlineSize)
        onPropertyChanged()
    }

    override fun setOutsets(left: Int, top: Int, right: Int, bottom: Int) {
        val different =
            left != lastOutsetLeft ||
                top != lastOutsetTop ||
                right != lastOutsetRight ||
                bottom != lastOutsetBottom
        lastOutsetLeft = left
        lastOutsetTop = top
        lastOutsetRight = right
        lastOutsetBottom = bottom
        delegate.setOutsets(left, top, right, bottom)
        if (different) onPropertyChanged()
    }

    private fun onPropertyChanged() {
        val activeHost = host ?: return
        if (!activeHost.isOnUiThread()) return
        mirror?.markPropertiesDirty()
        if (!activeHost.isActive) return
        activeHost.onLayerPropertyChanged(graphicsLayer)
    }

    override fun record(
        density: Density,
        layoutDirection: LayoutDirection,
        layer: GraphicsLayer,
        block: DrawScope.() -> Unit,
    ) {
        val activeHost = host
        if (activeHost == null || !activeHost.isOnUiThread()) {
            delegate.record(density, layoutDirection, layer, block)
            return
        }
        if (!activeHost.isActive) {
            delegate.record(density, layoutDirection, layer, block)
            mirror?.record()
            return
        }
        val activeCapture = capture
        val outerRecording = activeHost.activeRecordingId
        val recordingId = activeHost.nextRecordingId()
        lastRecordingId = recordingId
        activeHost.activeRecordingId = recordingId
        val outerBlock = recordingBlock
        recordingBlock = block
        try {
            if (activeCapture != null) {
                isolateForActivation()
                activeCapture.recordTarget(delegate, density, layoutDirection, layer, scopedBlock)
            } else {
                delegate.record(density, layoutDirection, layer, scopedBlock)
            }
        } finally {
            recordingBlock = outerBlock
            activeHost.activeRecordingId = outerRecording
        }
        mirror?.record()
        activeHost.onRecorded(graphicsLayer)
    }

    override fun draw(canvas: Canvas) {
        val activeHost = host
        if (activeHost != null && activeHost.isActive && activeHost.isOnUiThread()) {
            val native = canvas.nativeCanvas
            if (activeHost.recordingMirror(native) != null) {
                isMirrorDrawnInMirror = true
                drawMirror(canvas)
                return
            }
            val replay = activeHost.activeReplay
            if (replay != null && replay.isRecordingInto(native)) {
                val referenced = isReferencedByReplay
                isReferencedByReplay = false
                if (replay.intercept(graphicsLayer, canvas)) {
                    interceptSerial = activeHost.activeReplaySerial
                    return
                }
                interceptSerial = 0
                delegate.draw(canvas)
                if (referenced) replay.onReferenced(graphicsLayer)?.addSubLayer(graphicsLayer)
                return
            }
            if (activeHost.recordAndCheckMirroredDraw(this, canvas)) {
                drawMirror(canvas)
                return
            }
            activeHost.onDrawn(this, canvas)
        }
        delegate.draw(canvas)
    }

    override fun onReleased() {
        if (capture != null) syncCapture()
    }

    override fun discardDisplayList() {
        delegate.discardDisplayList()
        if (graphicsLayer.isReleased) {
            if (capture != null) syncCapture()
            releaseMirror()
        }
    }

    /** Restores the underlying [delegate] on [graphicsLayer] when nothing retains this wrapper. */
    fun unwrapIfUnused(): Boolean {
        val isIsolatedInActiveEpoch = host?.isActive == true && isIsolated
        if (
            !isIsolatedInActiveEpoch &&
                retainCount <= 0 &&
                capture == null &&
                backdropEffect == null &&
                mirror == null
        ) {
            if (graphicsLayer.impl === this) {
                graphicsLayer.impl = delegate
                return true
            }
        }
        return false
    }

    /**
     * Moves this layer to a fresh [GraphicsLayerImpl] once per host activation so any untracked
     * display list holding the previous RenderNode keeps its capture-free content. Returns true
     * when the backing implementation was replaced.
     */
    fun isolateForActivation(): Boolean {
        val activeHost = host ?: return false
        if (isolatedEpoch == activeHost.activationEpoch) return false
        isolatedEpoch = activeHost.activationEpoch
        if (graphicsLayer.isReleased) return false
        val fresh = (delegate as? BackdropLayer)?.recreateImpl() ?: return false
        graphicsLayer.syncPropertiesTo(fresh)
        delegate = fresh
        isNodeReplaced = true
        activeHost.onNodeReplaced(graphicsLayer)
        return true
    }

    /**
     * Draws a capture-free [IsolatedLayerMirror] of [graphicsLayer] into [canvas], creating it
     * lazily.
     */
    fun drawMirror(canvas: Canvas) {
        val activeHost = host ?: return
        var current = mirror
        if (current == null) {
            current = IsolatedLayerMirror(graphicsLayer, activeHost)
            mirror = current
            activeHost.addMirror(current)
            current.record()
        }
        current.draw(canvas)
    }

    internal fun releaseMirror() {
        val current = mirror ?: return
        mirror = null
        untrackedMirrorDraws = 0
        isMirrorDrawnInMirror = false
        isMirroredInWindowPass = false
        host?.removeMirror(current)
        current.release()
        unwrapIfUnused()
    }

    /** Creates, updates, or releases [capture] to match the current [backdropEffect] and state. */
    fun syncCapture() {
        val activeHost = host
        if (activeHost == null || !activeHost.isOnUiThread()) {
            if (activeHost == null) unwrapIfUnused()
            return
        }
        val effect = backdropEffect
        val existing = capture
        if (
            effect == null ||
                !effect.isSupported() ||
                !effect.isBackdropCaptureRequired ||
                graphicsLayer.isReleased
        ) {
            if (existing != null) {
                capture = null
                activeHost.remove(existing)
                existing.release()
                activeHost.onCaptureReleased(graphicsLayer)
            }
            unwrapIfUnused()
            return
        }
        if (existing == null) {
            val created = BackdropCapture(graphicsLayer, activeHost, effect)
            capture = created
            activeHost.add(created)
        } else {
            existing.effect = effect
            if (existing.isStale) activeHost.onCaptureStale()
            if (!activeHost.isFlushing || existing.isStale) activeHost.requestDraw()
        }
    }

    companion object {
        /** Returns [layer]'s [BackdropLayerImpl], installing one if not already wrapped. */
        fun wrap(layer: GraphicsLayer, createHost: Boolean = false): BackdropLayerImpl {
            val current = layer.impl
            if (current is BackdropLayerImpl) return current
            val provider = (current as? BackdropLayer)?.backdropHostProvider
            val resolvedHost =
                (if (createHost) provider?.getOrCreateBackdropHost()
                else provider?.activeBackdropHost)
                    as? BackdropHostImpl
            val wrapper = BackdropLayerImpl(current, layer, resolvedHost)
            layer.impl = wrapper
            if (resolvedHost != null && resolvedHost.isOnUiThread()) {
                resolvedHost.onWrapped(layer, wrapper)
            }
            return wrapper
        }

        /** Sets or clears [layer]'s backdrop [effect] and synchronizes its capture. */
        fun setBackdropEffect(layer: GraphicsLayer, effect: RenderEffect?) {
            val current = layer.impl as? BackdropLayerImpl
            if (current == null) {
                if (effect == null || !effect.isBackdropCaptureRequired) return
            } else if (current.backdropEffect == effect) {
                return
            }
            val wrapper = current ?: wrap(layer, createHost = effect != null)
            wrapper.backdropEffect = effect
            wrapper.syncCapture()
        }
    }
}
