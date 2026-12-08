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

import android.graphics.Matrix
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterSet
import androidx.collection.ScatterSet
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayerImpl
import androidx.compose.ui.graphics.layer.GraphicsLayerV29
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection

/** Bitmask tracking the lifecycle, invalidation, and safety state of a [BackdropCapture]. */
@VisibleForTesting
@JvmInline
internal value class BackdropCaptureState(val bits: Int) {
    /** Returns true when all bits of [flag] are set in this state. */
    operator fun contains(flag: BackdropCaptureState): Boolean = (bits and flag.bits) == flag.bits

    /** Returns a copy of this state with [flag] set. */
    operator fun plus(flag: BackdropCaptureState): BackdropCaptureState =
        BackdropCaptureState(bits or flag.bits)

    /** Returns a copy of this state with [flag] cleared. */
    operator fun minus(flag: BackdropCaptureState): BackdropCaptureState =
        BackdropCaptureState(bits and flag.bits.inv())

    override fun toString(): String {
        if (bits == 0) return "BackdropCaptureState(None)"
        return buildString {
            append("BackdropCaptureState(")
            var first = true
            fun appendFlag(flag: BackdropCaptureState, name: String) {
                if (flag in this@BackdropCaptureState) {
                    if (!first) append('|')
                    append(name)
                    first = false
                }
            }
            appendFlag(HasSpine, "HasSpine")
            appendFlag(SpineBound, "SpineBound")
            appendFlag(SceneStale, "SceneStale")
            appendFlag(CaptureStale, "CaptureStale")
            appendFlag(SceneEmpty, "SceneEmpty")
            appendFlag(Undrawn, "Undrawn")
            appendFlag(Blocked, "Blocked")
            appendFlag(ForeignSpine, "ForeignSpine")
            appendFlag(EmptiedForCycle, "EmptiedForCycle")
            appendFlag(Released, "Released")
            appendFlag(HeldUntilChange, "HeldUntilChange")
            appendFlag(ReplayInvalidated, "ReplayInvalidated")
            appendFlag(DrawnByTarget, "DrawnByTarget")
            appendFlag(RecordedTargetAgain, "RecordedTargetAgain")
            appendFlag(Replaying, "Replaying")
            appendFlag(RecordingCapture, "RecordingCapture")
            appendFlag(CaptureHasScene, "CaptureHasScene")
            appendFlag(PendingSpineSync, "PendingSpineSync")
            append(')')
        }
    }

    companion object {
        /** A valid ancestor spine from a window root to the target layer has been resolved. */
        val HasSpine = BackdropCaptureState(1 shl 0)

        /** Spine layers and target layer have been isolated and bound to their expected parents. */
        val SpineBound = BackdropCaptureState(1 shl 1)

        /** Scene layer needs to be re-replayed on the next flush. */
        val SceneStale = BackdropCaptureState(1 shl 2)

        /** Capture layer needs to be re-recorded on the next flush. */
        val CaptureStale = BackdropCaptureState(1 shl 3)

        /** Scene layer currently holds an empty display list. */
        val SceneEmpty = BackdropCaptureState(1 shl 4)

        /** Target layer was not reachable from any window root during the last flush. */
        val Undrawn = BackdropCaptureState(1 shl 5)

        /** Capture is withheld because an unexpected or untracked referrer draws its path. */
        val Blocked = BackdropCaptureState(1 shl 6)

        /** At least one ancestor on the spine belongs to a different backdrop host. */
        val ForeignSpine = BackdropCaptureState(1 shl 7)

        /** Scene was cleared to break a display-list cycle and is held until the cycle clears. */
        val EmptiedForCycle = BackdropCaptureState(1 shl 8)

        /** Capture has been permanently released and must not record or update again. */
        val Released = BackdropCaptureState(1 shl 9)

        /**
         * Scene was cleared after a replay failure or invalidation and waits for a dependency
         * change.
         */
        val HeldUntilChange = BackdropCaptureState(1 shl 10)

        /** Scene was invalidated while its own replay was in flight. */
        val ReplayInvalidated = BackdropCaptureState(1 shl 11)

        /** Target layer's display list has been recorded with this capture's capture layer. */
        val DrawnByTarget = BackdropCaptureState(1 shl 12)

        /** Target layer was already force-rerecorded once to inject the capture layer. */
        val RecordedTargetAgain = BackdropCaptureState(1 shl 13)

        /** Scene layer is currently executing a replay pass. */
        val Replaying = BackdropCaptureState(1 shl 14)

        /** Capture layer is currently executing its record block. */
        val RecordingCapture = BackdropCaptureState(1 shl 15)

        /** Capture layer's last recording drew the scene layer with a valid inverse transform. */
        val CaptureHasScene = BackdropCaptureState(1 shl 16)

        /**
         * Newly bound spine parents still need mirror/replaced-node re-recording in syncBoundSpine.
         */
        val PendingSpineSync = BackdropCaptureState(1 shl 17)
    }
}

/**
 * Per-target coordinator for [GraphicsLayer.backdropRenderEffect].
 *
 * [sceneLayer] records what the window drew before [targetLayer] via [replayer]; [captureLayer]
 * maps [sceneLayer] into [targetLayer]'s coordinates and carries the [RenderEffect], so moving
 * [targetLayer] only re-records [captureLayer].
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BackdropCapture(
    val targetLayer: GraphicsLayer,
    val host: BackdropHostImpl,
    effect: RenderEffect,
) {
    var effect: RenderEffect = effect
        set(value) {
            if (field != value) {
                field = value
                captureLayer.renderEffect = value.forBackdropCapture()
                val newMargin = value.backdropCaptureMarginPx
                if (newMargin != decalBlurMarginPx) {
                    decalBlurMarginPx = newMargin
                    isCaptureStale = true
                }
            }
        }

    var decalBlurMarginPx: Int = effect.backdropCaptureMarginPx
        private set

    // Neither layer has a host so they never participate in another backdrop.
    val captureLayer: GraphicsLayer =
        newLayer().apply { renderEffect = effect.forBackdropCapture() }
    val sceneLayer: GraphicsLayer = newLayer()

    val replayer = BackdropSceneReplayer(this, host)

    val spine = MutableObjectList<GraphicsLayer>(0)
    val earlierRoots = MutableObjectList<GraphicsLayer>(0)

    /** Backdrop-bearing layers encountered in painter order during the last scene replay. */
    val candidates = MutableObjectList<GraphicsLayer>(0)

    /** Subset of [candidates] whose backdrop captures were kept and counted toward [weight]. */
    val weightedCaptures = MutableObjectList<GraphicsLayer>(0)

    /** Candidates currently substituted with content-only mirrors to stay within [MaxWeight]. */
    val dropped = MutableObjectList<GraphicsLayer>(0)

    /** Scratch set computed by [BackdropNestingPolicy] before updating [dropped]. */
    val plannedDropped = MutableObjectList<GraphicsLayer>(0)

    private val cycleRoots = MutableObjectList<GraphicsLayer>(0)
    private var extraReferrers = MutableObjectList<GraphicsLayer>(0)
    private var previousExtraReferrers = MutableObjectList<GraphicsLayer>(0)

    private val retained = MutableScatterSet<GraphicsLayer>(0)
    private val sceneToTarget = Matrix()

    private var recordedSize = IntSize.Zero
    private var targetBlock: (DrawScope.() -> Unit)? = null

    var allowance = MaxWeight
        private set

    var weight = 1

    private var state =
        BackdropCaptureState.SceneStale +
            BackdropCaptureState.CaptureStale +
            BackdropCaptureState.SceneEmpty

    private fun setFlag(flag: BackdropCaptureState, value: Boolean) {
        state = if (value) state + flag else state - flag
    }

    private var hasSpine: Boolean
        get() = BackdropCaptureState.HasSpine in state
        set(value) = setFlag(BackdropCaptureState.HasSpine, value)

    private var isSpineBound: Boolean
        get() = BackdropCaptureState.SpineBound in state
        set(value) = setFlag(BackdropCaptureState.SpineBound, value)

    var isSceneStale: Boolean
        get() = BackdropCaptureState.SceneStale in state
        private set(value) = setFlag(BackdropCaptureState.SceneStale, value)

    private var isCaptureStale: Boolean
        get() = BackdropCaptureState.CaptureStale in state
        set(value) = setFlag(BackdropCaptureState.CaptureStale, value)

    var isSceneEmpty: Boolean
        get() = BackdropCaptureState.SceneEmpty in state
        private set(value) = setFlag(BackdropCaptureState.SceneEmpty, value)

    var isUndrawn: Boolean
        get() = BackdropCaptureState.Undrawn in state
        private set(value) = setFlag(BackdropCaptureState.Undrawn, value)

    var isBlocked: Boolean
        get() = BackdropCaptureState.Blocked in state
        private set(value) = setFlag(BackdropCaptureState.Blocked, value)

    private var isForeignSpine: Boolean
        get() = BackdropCaptureState.ForeignSpine in state
        set(value) = setFlag(BackdropCaptureState.ForeignSpine, value)

    private var isEmptiedForCycle: Boolean
        get() = BackdropCaptureState.EmptiedForCycle in state
        set(value) = setFlag(BackdropCaptureState.EmptiedForCycle, value)

    var isReleased: Boolean
        get() = BackdropCaptureState.Released in state
        private set(value) = setFlag(BackdropCaptureState.Released, value)

    /**
     * Set when scene replay failed or created a new reference at or above [targetLayer]; the scene
     * stays empty until a layer it depends on changes.
     */
    private var isHeldUntilChange: Boolean
        get() = BackdropCaptureState.HeldUntilChange in state
        set(value) = setFlag(BackdropCaptureState.HeldUntilChange, value)

    private var isReplayInvalidated: Boolean
        get() = BackdropCaptureState.ReplayInvalidated in state
        set(value) = setFlag(BackdropCaptureState.ReplayInvalidated, value)

    private var isDrawnByTarget: Boolean
        get() = BackdropCaptureState.DrawnByTarget in state
        set(value) = setFlag(BackdropCaptureState.DrawnByTarget, value)

    private var hasRecordedTargetAgain: Boolean
        get() = BackdropCaptureState.RecordedTargetAgain in state
        set(value) = setFlag(BackdropCaptureState.RecordedTargetAgain, value)

    private var isReplaying: Boolean
        get() = BackdropCaptureState.Replaying in state
        set(value) = setFlag(BackdropCaptureState.Replaying, value)

    private var isRecordingCapture: Boolean
        get() = BackdropCaptureState.RecordingCapture in state
        set(value) = setFlag(BackdropCaptureState.RecordingCapture, value)

    private var captureHasScene: Boolean
        get() = BackdropCaptureState.CaptureHasScene in state
        set(value) = setFlag(BackdropCaptureState.CaptureHasScene, value)

    private var hasPendingSpineSync: Boolean
        get() = BackdropCaptureState.PendingSpineSync in state
        set(value) = setFlag(BackdropCaptureState.PendingSpineSync, value)

    val hasCapturedScene: Boolean
        get() = !isReleased && !isSceneEmpty && captureHasScene

    val isWithheld: Boolean
        get() = !isReleased && (isBlocked || isEmptiedForCycle || isHeldUntilChange)

    val isStale: Boolean
        get() = !isReleased && !isUndrawn && (isSceneStale || isCaptureStale)

    val isTargetReleased: Boolean
        get() = targetLayer.isReleased

    private fun newLayer(): GraphicsLayer =
        GraphicsLayer(GraphicsLayerV29(targetLayer.impl.ownerId))

    /** Returns the current window size clamped to at least 1x1 pixels. */
    fun windowSize(): IntSize = IntSize(maxOf(host.windowWidth, 1), maxOf(host.windowHeight, 1))

    /** Releases retained layers, scene/capture RenderNodes, and replayer resources. */
    fun release() {
        isReleased = true
        releaseRetainedLayers()
        spine.clear()
        earlierRoots.clear()
        candidates.clear()
        weightedCaptures.clear()
        dropped.clear()
        plannedDropped.clear()
        cycleRoots.clear()
        hasSpine = false
        weight = 1
        // Other display lists may still draw these nodes: no scene may outlive its capture.
        captureLayer.discardDisplayList()
        captureLayer.release()
        if (!isReplaying) {
            sceneLayer.discardDisplayList()
            sceneLayer.release()
        }
        replayer.release()
    }

    private fun releaseRetainedLayers() {
        retained.forEach { host.releaseWrapper(it) }
        retained.clear()
        for (i in 0 until extraReferrers.size) host.releaseWrapper(extraReferrers[i])
        extraReferrers.clear()
    }

    /** Detaches and releases this capture if [targetLayer] has been released. */
    fun releaseIfTargetReleased() {
        if (isReleased || !targetLayer.isReleased) return
        val wrapper = targetLayer.impl as? BackdropLayerImpl
        if (wrapper != null && wrapper.capture === this) {
            wrapper.syncCapture()
        } else {
            host.remove(this)
            release()
        }
    }

    /** Records [targetLayer] into [impl] with [captureLayer] drawn behind [block]. */
    fun recordTarget(
        impl: GraphicsLayerImpl,
        density: Density,
        layoutDirection: LayoutDirection,
        layer: GraphicsLayer,
        block: DrawScope.() -> Unit,
    ) {
        targetBlock = block
        impl.record(density, layoutDirection, layer, targetRecordBlock)
    }

    private val targetRecordBlock: DrawScope.() -> Unit = {
        isDrawnByTarget = true
        // parentLayer = null because targetLayer's ChildLayerDependenciesTracker is not yet active
        // here.
        with(targetLayer) { clipToPathOutline { drawIntoCanvas { captureLayer.draw(it, null) } } }
        targetBlock?.invoke(this)
    }

    /** Returns true when [layer] is [targetLayer] or lies on its resolved [spine]. */
    fun isAtOrBelow(layer: GraphicsLayer): Boolean =
        layer === targetLayer || (hasSpine && spine.contains(layer))

    /**
     * Returns the multiplicative draw count of [targetLayer] beneath [layer], capped at [MaxWeight]
     * + 1.
     */
    fun drawsBelow(layer: GraphicsLayer): Int {
        if (isReleased) return 0
        if (layer === targetLayer) return 1
        if (!hasSpine) return 0
        val index = spine.indexOf(layer)
        if (index < 0) return 0
        var draws = 1
        for (i in index + 1..spine.size) {
            val count = host.childDraws(spine[i - 1], pathAt(i))
            if (count > 1) draws = minOf(draws * count, MaxWeight + 1)
        }
        return draws
    }

    /** Re-records any spine parent whose last recording did not stamp its child's draw count. */
    fun rerecordUnstampedParents(unsafe: ScatterSet<GraphicsLayer>?) {
        if (isReleased || !hasSpine || hasUnknownReferrer(unsafe, checkSameParentDraws = false)) {
            return
        }
        for (k in 1..spine.size) {
            val parent = spine[k - 1]
            val parentWrapper = parent.impl as? BackdropLayerImpl ?: continue
            val childWrapper = pathAt(k).impl as? BackdropLayerImpl ?: continue
            if (
                parentWrapper.lastRecordingId == 0 ||
                    childWrapper.drawsCountedIn != parentWrapper.lastRecordingId
            ) {
                host.rerecordOnce(parent)
            }
        }
    }

    /** Invalidates the scene or capture when a relevant [layer] re-records. */
    fun onLayerRecorded(layer: GraphicsLayer) {
        if (layer === targetLayer) {
            if (targetLayer.size != recordedSize) isCaptureStale = true
        } else if (hasSpine) {
            if (
                spine.contains(layer) ||
                    replayer.inlinedOffSpineLayers.contains(layer) ||
                    cycleRoots.contains(layer) ||
                    extraReferrers.contains(layer)
            ) {
                isSceneStale = true
                clearCycleHold()
                isHeldUntilChange = false
            } else {
                val index = replayer.culledLayers.indexOf(layer)
                if (index >= 0 && replayer.culledLayerSizes[index] != layer.size.packedValue) {
                    isSceneStale = true
                }
            }
        }
    }

    /**
     * Invalidates the scene or capture when a property on [layer] changes; returns true if
     * affected.
     */
    fun onLayerPropertyChanged(layer: GraphicsLayer): Boolean {
        if (layer === targetLayer) {
            isCaptureStale = true
            return true
        }
        if (!hasSpine) return false
        val watched =
            spine.contains(layer) ||
                replayer.culledLayers.contains(layer) ||
                replayer.inlinedOffSpineLayers.contains(layer)
        if (watched || (dropped.isNotEmpty() && candidates.contains(layer))) {
            isSceneStale = true
            isHeldUntilChange = false
            return true
        }
        return false
    }

    /** Attempts to relocate [targetLayer] under [roots] and reactivate an undrawn capture. */
    fun revive(roots: MutableObjectList<GraphicsLayer>): Boolean {
        if (isReleased || !findSpine(roots)) return false
        isUndrawn = false
        isSceneStale = true
        clearCycleHold()
        isHeldUntilChange = false
        return true
    }

    /**
     * Invalidates this scene if it references [resolved]'s target layer or spine without counting
     * its weight.
     */
    fun onSpineResolved(resolved: BackdropCapture) {
        if (isSceneStale || isSceneEmpty) return
        for (i in 0..resolved.spine.size) {
            if (referencesUnweighted(resolved.pathAt(i))) {
                isSceneStale = true
                return
            }
        }
    }

    private fun referencesUnweighted(layer: GraphicsLayer): Boolean =
        sceneLayer.drawsChildLayer(layer) && !weightedCaptures.contains(layer)

    /** Marks both scene and capture stale after hardware display lists are trimmed. */
    fun onDisplayListsLost() {
        isSceneStale = true
        isCaptureStale = true
    }

    /**
     * Releases a cycle hold if the graph changed or [cycleRoots] can no longer reach [targetLayer].
     */
    fun recheckCycle(roots: MutableObjectList<GraphicsLayer>): Boolean {
        if (!isEmptiedForCycle) return false
        if (isSceneStale || !sameEarlierRoots(roots) || !host.canReach(cycleRoots, targetLayer)) {
            clearCycleHold()
            isSceneStale = true
            return true
        }
        return false
    }

    private fun clearCycleHold() {
        if (isEmptiedForCycle) {
            isEmptiedForCycle = false
            cycleRoots.clear()
        }
    }

    /** Marks [sceneLayer] stale so it replays on the next flush. */
    fun invalidateScene() {
        isSceneStale = true
    }

    /** Marks [captureLayer] stale so it re-records on the next flush. */
    fun invalidateCapture() {
        isCaptureStale = true
    }

    /** Keeps the scene empty until a layer it depends on changes. */
    fun holdUntilChange() {
        if (isReleased) return
        clearSceneOrDefer()
        isSceneStale = false
        isHeldUntilChange = true
    }

    /**
     * Empties the scene to break a cycle and retains its root references until the cycle clears.
     */
    fun clearSceneForCycle() {
        cycleRoots.clear()
        // Retained so re-recording any root, which can break the cycle, ends the hold.
        sceneLayer.forEachChildLayer {
            cycleRoots.add(it)
            retain(it)
        }
        clearScene()
        isEmptiedForCycle = true
        isSceneStale = false
    }

    /**
     * Empties [sceneLayer] immediately, or defers invalidation if a replay is currently in flight.
     */
    fun clearSceneOrDefer() {
        if (isReleased) return
        if (isReplaying) {
            // Defer until replay ends; the scene being recorded is not yet committed.
            isReplayInvalidated = true
            return
        }
        if (isSceneEmpty) return
        clearScene()
        isSceneStale = true
    }

    /**
     * Resolves [targetLayer]'s spine under [roots] and watches spine layers; returns true if newly
     * resolved.
     */
    fun prepare(roots: MutableObjectList<GraphicsLayer>): Boolean {
        if (isReleased || isUndrawn) return false
        if (!isDrawnByTarget && !hasRecordedTargetAgain && targetLayer.impl.hasDisplayList) {
            hasRecordedTargetAgain = true
            host.rerecordLayer(targetLayer, evenWithoutDisplayList = false)
            if (isReleased) return false
        }
        if (!isSceneStale && !sameEarlierRoots(roots)) {
            isSceneStale = true
            clearCycleHold()
            isHeldUntilChange = false
        }
        if (!isSceneStale) return false
        if (!findSpine(roots)) {
            isUndrawn = true
            host.onCaptureUndrawn()
            isSceneStale = true
            clearCycleHold()
            clearScene()
            releaseRetainedLayers()
            spine.clear()
            earlierRoots.clear()
            hasSpine = false
            isSpineBound = false
            hasPendingSpineSync = false
            return false
        }
        watchSpine()
        return true
    }

    private fun pruneRetained() {
        retained.removeIf { layer ->
            val keep =
                !layer.isReleased &&
                    (spine.contains(layer) ||
                        replayer.culledLayers.contains(layer) ||
                        replayer.inlinedOffSpineLayers.contains(layer) ||
                        cycleRoots.contains(layer))
            if (!keep) host.releaseWrapper(layer)
            !keep
        }
    }

    private fun watchSpine() {
        pruneRetained()
        isForeignSpine = false
        for (i in 0 until spine.size) {
            val layer = spine[i]
            if (layer.backdropLayer?.backdropHost === host) retain(layer) else isForeignSpine = true
        }
        isSpineBound = false
        hasPendingSpineSync = false
    }

    /**
     * Isolates spine layers and [targetLayer] for this activation and binds each layer's expected
     * parent. Only called when unblocked, so each layer on the path has a unique tracked parent.
     * Parent re-recording is deferred to [syncBoundSpine] so all newly bound siblings are bound
     * first.
     */
    private fun bindSpine() {
        isSpineBound = true
        hasPendingSpineSync = true
        for (i in 0..spine.size) {
            val layer = pathAt(i)
            if (layer.backdropLayer?.backdropHost === host) {
                (layer.impl as? BackdropLayerImpl)?.isolateForActivation()
            }
        }
        for (i in 0..spine.size) {
            val layer = pathAt(i)
            val wrapper = layer.impl as? BackdropLayerImpl ?: continue
            val parent = if (i == 0) null else spine[i - 1]
            wrapper.expectedParent = parent
            wrapper.isExpectedParentKnown = true
        }
    }

    /**
     * Completes a deferred [bindSpine] by re-recording parents that previously drew mirrors or
     * replaced nodes along this capture's path.
     */
    fun syncBoundSpine() {
        if (!hasPendingSpineSync) return
        hasPendingSpineSync = false
        if (isReleased || !hasSpine) return
        for (i in 0..spine.size) {
            val layer = pathAt(i)
            if (layer.impl !is BackdropLayerImpl) continue
            val parent = if (i == 0) null else spine[i - 1]
            host.onExpectedParentFound(layer, parent)
        }
        host.drawReplacedNodes(spine, targetLayer)
    }

    /** Retains [layer]'s backdrop wrapper for the lifetime of this capture's reference. */
    fun retain(layer: GraphicsLayer) {
        if (layer.backdropLayer?.backdropHost === host && retained.add(layer)) {
            host.retainWrapper(layer)
        }
    }

    /**
     * Blocks the capture unless every display list drawing [targetLayer] or its [spine] is
     * accounted for (at most once by its spine parent or the host view, plus other captures'
     * scenes). Returns true when this call newly bound the spine and requires [syncBoundSpine].
     */
    fun checkReferrers(unsafe: ScatterSet<GraphicsLayer>?): Boolean {
        if (isReleased || !hasSpine) {
            isBlocked = false
            return false
        }
        val unknown = hasUnknownReferrer(unsafe, checkSameParentDraws = true)
        if (unknown != isBlocked) isSceneStale = true
        isBlocked = unknown
        var newlyBound = false
        if (!isBlocked && !isSpineBound) {
            bindSpine()
            newlyBound = true
        }
        watchExtraReferrers()
        return newlyBound
    }

    private fun watchExtraReferrers() {
        if (extraReferrers.isEmpty() && (!isBlocked || isReleased || !hasSpine)) return
        val previous = extraReferrers
        extraReferrers = previousExtraReferrers
        previousExtraReferrers = previous
        extraReferrers.clear()
        if (isBlocked && !isReleased && hasSpine) {
            host.collectExtraReferrers(this, extraReferrers)
        }
        // Retain before releasing previous so layers in both stay wrapped.
        for (i in 0 until extraReferrers.size) host.retainWrapper(extraReferrers[i])
        for (i in 0 until previous.size) host.releaseWrapper(previous[i])
        previous.clear()
    }

    /** Returns the expected parent of [layer] along [spine], or null if it is a window root. */
    fun expectedParentOf(layer: GraphicsLayer): GraphicsLayer? {
        if (layer === targetLayer) return if (spine.isEmpty()) null else spine[spine.size - 1]
        val index = spine.indexOf(layer)
        return if (index <= 0) null else spine[index - 1]
    }

    private fun hasUnknownReferrer(
        unsafe: ScatterSet<GraphicsLayer>?,
        checkSameParentDraws: Boolean,
    ): Boolean {
        if (isForeignSpine || (unsafe != null && unsafe.contains(targetLayer))) return true
        for (i in 0..spine.size) {
            val layer = pathAt(i)
            val known = (if (i == 0) 0 else 1) + host.sceneReferenceCount(layer)
            val drawnMultipleTimes =
                if (i == 0) {
                    host.isDuplicateRoot(layer)
                } else {
                    checkSameParentDraws && host.childDraws(spine[i - 1], layer) > 1
                }
            if (drawnMultipleTimes || layer.trackedParentCount > known) return true
        }
        return false
    }

    /** Re-checks referrers against [unsafe] and clears the scene if the capture becomes blocked. */
    fun clearIfReferrersUnknown(unsafe: ScatterSet<GraphicsLayer>?) {
        checkReferrers(unsafe)
        if (isBlocked && !isSceneEmpty) clearSceneOrDefer()
    }

    /** Marks [captureLayer] stale after the window dimensions change. */
    fun onWindowResized() {
        isCaptureStale = true
    }

    private fun pathAt(index: Int): GraphicsLayer =
        if (index < spine.size) spine[index] else targetLayer

    /** Returns true when this capture's [targetLayer] paints before [other]'s under [roots]. */
    fun paintsBefore(other: BackdropCapture, roots: MutableObjectList<GraphicsLayer>): Boolean {
        if (!hasSpine) return false
        if (!other.hasSpine) return true
        var i = 0
        while (true) {
            val mine = pathAt(i)
            val theirs = other.pathAt(i)
            if (mine !== theirs) {
                return if (i == 0) {
                    roots.indexOf(mine) < roots.indexOf(theirs)
                } else {
                    drawOrderOf(mine) < drawOrderOf(theirs)
                }
            }
            if (i >= spine.size) return i < other.spine.size
            if (i >= other.spine.size) return false
            i++
        }
    }

    private fun drawOrderOf(layer: GraphicsLayer): Int =
        (layer.impl as? BackdropLayerImpl)?.drawOrder ?: 0

    /** Replays [sceneLayer] and re-records [captureLayer] as needed for the current pass. */
    fun update(roots: MutableObjectList<GraphicsLayer>) {
        if (isReleased || isUndrawn) return
        if (!hasSpine || isBlocked) {
            if (!isSceneEmpty) clearScene()
            return
        }
        if (isEmptiedForCycle || isHeldUntilChange) return
        var rounds = 0
        do {
            if (!isSceneStale && replayer.isTargetReached && !isSceneEmpty && isCaptureStale) {
                replayer.computeShownArea()
                if (replayer.isCullOutdated()) isSceneStale = true
            }
            if (isSceneStale) {
                isReplayInvalidated = false
                try {
                    replayScene(roots)
                } catch (_: Exception) {
                    // Replayed draw blocks run outside their normal pass: contain failures.
                    isReplayInvalidated = true
                }
                if (isReleased) return
                if (isReplayInvalidated) {
                    isReplayInvalidated = false
                    holdUntilChange()
                    return
                }
                // Check before any other draw block runs so a synchronous render never sees a
                // cycle.
                if (!isSceneEmpty && host.sceneReachesTarget(this)) {
                    clearSceneForCycle()
                    return
                }
            }
            if (isReleased) return
            if (isCaptureStale) {
                isCaptureStale = false
                recordCapture()
            }
            rounds++
        } while ((isSceneStale || isCaptureStale) && rounds < MaxUpdateRounds)
    }

    private fun replayScene(roots: MutableObjectList<GraphicsLayer>) {
        var attempts = 0
        var again: Boolean
        do {
            recordScene(roots, cull = replayer.isTargetReached)
            if (isReleased) return
            attempts++
            again = false
            if (replayer.isTargetReached) {
                replayer.computeShownArea()
                if (replayer.isCullActive && replayer.isCullOutdated()) again = true
            }
        } while (again && attempts < MaxReplays)
        isSceneStale = false
        isCaptureStale = true
        if (!replayer.isTargetReached) clearScene()
    }

    /**
     * Returns true when this capture currently has a live, non-empty scene reaching [targetLayer].
     */
    fun usesScene(): Boolean =
        !isReleased && !isUndrawn && !isSceneEmpty && replayer.isTargetReached

    /** Resets [allowance] to [MaxWeight] before a nesting budget pass. */
    fun resetAllowance() {
        allowance = MaxWeight
    }

    /** Tightens [allowance] to at most [limit]. */
    fun limitAllowance(limit: Int) {
        if (limit < allowance) allowance = limit
    }

    /**
     * Verifies actual scene weight against [MaxWeight], clearing the scene if it exceeds the bound.
     */
    fun enforceWeight() {
        if (isReleased || isSceneEmpty) {
            weight = 1
            return
        }
        val actual = maxOf(computeWeight(), host.actualSceneWeight(this))
        if (actual > MaxWeight) {
            clearSceneOrDefer()
            host.graphValidator.clearWeightCache()
        } else {
            if (weight != actual) host.graphValidator.clearWeightCache()
            weight = actual
        }
    }

    private fun computeWeight(): Int {
        var sum = 0
        for (i in 0 until weightedCaptures.size) sum += referencedWeight(weightedCaptures[i])
        return 1 + sum
    }

    /** Returns the weight contributed by referencing [layer] in this capture's scene. */
    fun referencedWeight(layer: GraphicsLayer): Int =
        if (spine.contains(layer)) {
            (layer.impl as? BackdropLayerImpl)?.capture?.weight ?: 0
        } else {
            host.captureWeightOf(layer, this)
        }

    private fun rootLayer(): GraphicsLayer = if (spine.isEmpty()) targetLayer else spine[0]

    private fun sameEarlierRoots(roots: MutableObjectList<GraphicsLayer>): Boolean {
        if (!hasSpine) return true
        val index = roots.indexOf(rootLayer())
        if (index < 0) return false
        if (index != earlierRoots.size) return false
        for (i in 0 until index) if (roots[i] !== earlierRoots[i]) return false
        return true
    }

    private fun findSpine(roots: MutableObjectList<GraphicsLayer>): Boolean {
        hasSpine = false
        spine.clear()
        if (roots.contains(targetLayer)) {
            hasSpine = true
            return true
        }
        val visited = host.graphValidator.obtainVisited()
        for (i in 0 until roots.size) {
            visited.clear()
            if (findTargetBelow(roots[i], visited)) {
                visited.clear()
                hasSpine = true
                return true
            }
        }
        visited.clear()
        return false
    }

    private fun findTargetBelow(
        layer: GraphicsLayer,
        visited: MutableScatterSet<GraphicsLayer>,
    ): Boolean {
        if (layer.isReleased || !visited.add(layer)) return false
        spine.add(layer)
        var found = false
        layer.forEachChildLayer { child ->
            if (!found && (child === targetLayer || findTargetBelow(child, visited))) found = true
        }
        if (!found) spine.removeAt(spine.size - 1)
        return found
    }

    private fun recordScene(roots: MutableObjectList<GraphicsLayer>, cull: Boolean) {
        val root = rootLayer()
        earlierRoots.clear()
        val rootIndex = roots.indexOf(root)
        for (i in 0 until rootIndex) earlierRoots.add(roots[i])
        candidates.clear()
        weightedCaptures.clear()
        replayer.prepareForRecord(cull)
        // Clear previous scene before replaying so a synchronous render never syncs a stale edge.
        if (!isSceneEmpty) recordEmptyScenePlaceholder()
        isSceneEmpty = false
        replayer.serial = host.nextReplaySerial()
        isReplaying = true
        try {
            sceneLayer.record(
                root.recordedDensity,
                root.recordedLayoutDirection,
                windowSize(),
                sceneBlock,
            )
        } finally {
            isReplaying = false
            host.onSceneRecorded()
        }
        if (isReleased) {
            sceneLayer.discardDisplayList()
            sceneLayer.release()
        } else {
            pruneRetained()
        }
    }

    private val sceneBlock: DrawScope.() -> Unit = {
        if (isReplaying) {
            replayer.replay(this)
        } else if (!isSceneEmpty) {
            // Display list was discarded and is recovering mid-frame; record empty until flush.
            isSceneStale = true
            host.onCaptureStale()
        }
    }

    private fun recordEmptyScenePlaceholder() {
        sceneLayer.record(
            targetLayer.recordedDensity,
            targetLayer.recordedLayoutDirection,
            windowSize(),
            EmptyBlock,
        )
    }

    private fun clearScene() {
        isSceneEmpty = true
        captureHasScene = false
        replayer.clearTrackedLayers()
        candidates.clear()
        weightedCaptures.clear()
        dropped.clear()
        weight = 1
        host.graphValidator.clearWeightCache()
        if (!isReleased) pruneRetained()
        if (!isReplaying && !isReleased) recordEmptyScenePlaceholder()
        if (!isRecordingCapture && !isReleased) {
            captureLayer.record(
                targetLayer.recordedDensity,
                targetLayer.recordedLayoutDirection,
                targetLayer.size,
                EmptyBlock,
            )
        }
    }

    private fun recordCapture() {
        recordedSize = targetLayer.size
        val margin = decalBlurMarginPx
        val left = maxOf(targetLayer.outsetLeft, margin)
        val top = maxOf(targetLayer.outsetTop, margin)
        val right = maxOf(targetLayer.outsetRight, margin)
        val bottom = maxOf(targetLayer.outsetBottom, margin)
        captureLayer.setOutsets(left, top, right, bottom)
        captureLayer.setRectOutline(
            Offset(-left.toFloat(), -top.toFloat()),
            Size(
                (left + targetLayer.size.width + right).toFloat(),
                (top + targetLayer.size.height + bottom).toFloat(),
            ),
        )
        captureLayer.clip = margin == 0
        val hadScene = captureHasScene
        captureHasScene = false
        if (replayer.isTargetReached && !isSceneEmpty) {
            replayer.computeShownArea()
            captureHasScene = replayer.targetToScene.invert(sceneToTarget)
        }
        isRecordingCapture = true
        try {
            captureLayer.record(
                targetLayer.recordedDensity,
                targetLayer.recordedLayoutDirection,
                targetLayer.size,
                captureBlock,
            )
        } finally {
            isRecordingCapture = false
        }
        if (!hadScene && captureHasScene) {
            host.onSceneRecorded()
        }
    }

    private val captureBlock: DrawScope.() -> Unit = {
        if (isRecordingCapture) {
            if (captureHasScene) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val saveCount = native.save()
                    native.concat(sceneToTarget)
                    sceneLayer.draw(canvas, drawContext.graphicsLayer)
                    native.restoreToCount(saveCount)
                }
            }
        } else {
            // Display list was discarded and is recovering mid-frame; re-record on the next flush.
            isCaptureStale = true
            host.onCaptureStale()
        }
    }
}

private val EmptyBlock: DrawScope.() -> Unit = {}

private const val MaxUpdateRounds = 2
private const val MaxReplays = 2
