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
import android.os.Build
import android.os.Looper
import android.view.View
import androidx.annotation.RequiresApi
import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterSet
import androidx.collection.ScatterSet
import androidx.collection.mutableScatterSetOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.util.trace
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** Window-level backdrop hooks exposed to `AndroidGraphicsContext` and [GraphicsLayer]. */
internal interface BackdropHost {
    val isActive: Boolean

    /** Notifies the host that a draw pass started on [canvas]. */
    fun onDrawPassStarted(canvas: NativeCanvas)

    /** Notifies the host that the current draw pass ended, normally when [completed] is true. */
    fun onDrawPassEnded(completed: Boolean)

    /** Handles a draw of [layer] into [canvas] with no tracked parent layer. */
    fun onParentlessDraw(layer: GraphicsLayer, canvas: Canvas): GraphicsLayer?

    /** Marks active captures stale after hardware display lists are trimmed. */
    fun onTrimMemory()
}

/** Lazy provider of a window's [BackdropHost], implemented by `AndroidGraphicsContext`. */
internal interface BackdropHostProvider {
    val activeBackdropHost: BackdropHost?

    /** Returns the window's [BackdropHost], creating it if supported. */
    fun getOrCreateBackdropHost(): BackdropHost?
}

/** API 31+ backdrop entry points kept in a dedicated helper for class-verification safety. */
@RequiresApi(Build.VERSION_CODES.S)
internal object Api31BackdropUtils {
    /** Creates a [BackdropHost] bound to [ownerView]. */
    fun createBackdropHost(ownerView: View): BackdropHost = BackdropHostImpl(ownerView)

    /** Sets or clears [layer]'s backdrop [RenderEffect]. */
    fun setBackdropRenderEffect(layer: GraphicsLayer, effect: RenderEffect?) {
        BackdropLayerImpl.setBackdropEffect(layer, effect)
    }
}

/**
 * Coordinates [BackdropCapture] instances for one window.
 *
 * Captures are updated at the end of a hardware window draw pass once every layer has recorded, so
 * replaying ancestor draw blocks cannot re-enter an in-progress recording.
 *
 * HWUI walks display-list references without a visited set, so a capture's scene must never reach
 * its own target layer or exceed [MaxWeight]. Untracked display lists are kept from reaching a
 * capture by:
 * - Isolating participating layers onto fresh RenderNodes on each host activation
 *   ([BackdropLayerImpl.isolateForActivation]);
 * - Substituting a capture-free [IsolatedLayerMirror] whenever a participating layer is drawn
 *   outside its expected parent or the window;
 * - Accepting a draw pass as the window's own only when [HostViewDrawPassTracker] observed the
 *   window's draw dispatch.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BackdropHostImpl(ownerView: View) : BackdropHost {

    @Volatile
    private var uiThread: Thread = (ownerView.handler?.looper ?: Looper.getMainLooper()).thread

    private val passTracker =
        HostViewDrawPassTracker(
            ownerView = ownerView,
            isHostActive = { isActive },
            onDetached = { if (captures.isEmpty() && isActive) deactivate() },
        )
    val graphValidator = BackdropGraphValidator()

    private val captures = MutableObjectList<BackdropCapture>(0)

    /**
     * Window-root layers in painter order. During a pass, the first [rootCount] entries are those
     * drawn so far; the remainder persist from the previous pass so an unchanged root list stays
     * clean.
     */
    private val roots = MutableObjectList<GraphicsLayer>(0)
    private var rootCount = 0
    private var duplicateRoots: MutableScatterSet<GraphicsLayer>? = null

    private val newTargetPath = MutableObjectList<GraphicsLayer>(0)
    private val mirrors = MutableObjectList<IsolatedLayerMirror>(0)
    private val recordingMirrors = MutableObjectList<IsolatedLayerMirror>(0)
    private val recordingLayers = MutableObjectList<GraphicsLayer>(0)
    private val recordingCanvases = MutableObjectList<NativeCanvas>(0)
    private val recordingChildren = MutableObjectList<MutableScatterSet<GraphicsLayer>>(0)

    /**
     * Layers drawn parentless into untracked hardware display lists. Held weakly so abandoned
     * layers can be garbage-collected; active captures strongly retain their own spine and target
     * layer.
     */
    private var untrackedRootLayers: MutableSet<GraphicsLayer>? = null

    /**
     * Canvases into which participating layers were drawn as mirrors outside their expected parent.
     * Multiple canvases per layer are retained so an untracked RenderNode draw cannot clobber a
     * recorded parent canvas before [onExpectedParentFound].
     */
    private var mirroredDraws:
        WeakHashMap<GraphicsLayer, MutableObjectList<WeakReference<Canvas>>>? =
        null

    /** Weakly tracked wrappers created for this host so [deactivate] can unwrap unused ones. */
    private val wrappedLayers: MutableSet<BackdropLayerImpl> =
        Collections.newSetFromMap(WeakHashMap())

    private var recordedInFlush: MutableScatterSet<GraphicsLayer>? = null
    private var rerecordedInPhase: MutableScatterSet<GraphicsLayer>? = null

    /** Last non-pass canvas seen outside a wrapped recording, to detect repeated draws into it. */
    private var lastUnwrappedCanvas: NativeCanvas? = null

    override var isActive = false
        private set

    /**
     * Incremented on activation and deactivation so stale [BackdropLayerImpl.isExpectedParentKnown]
     * and [BackdropLayerImpl.isIsolated] epochs are invalidated across inactive periods.
     */
    var activationEpoch = 0
        private set

    var activeReplay: BackdropReplay? = null

    var activeReplaySerial = 0
        private set

    /** Positive ID of the in-progress [BackdropLayerImpl.record], or 0 when none is active. */
    var activeRecordingId = 0

    var isFlushing = false
        private set

    private var drawCounter = 0
    private var recordingCounter = 0
    private var updatingCaptureIndex = -1

    /** Set when a capture's scene or capture layer needs updating on the next flush. */
    private var isDirty = false

    /**
     * Set when display-list graph edges or mirror draws changed, requiring cycle and weight
     * verification.
     */
    private var isGraphDirty = false

    private var hasSideEffectInFlush = false
    private var isRerecording = false
    private var needsAnotherFlushPass = false
    private var hasUndrawnCapture = false
    private var hasWithheldCapture = false
    private var hasRemovedInFlush = false
    private var isDeactivationPending = false
    private var shouldDeactivateAfterDrawPass = false

    val windowWidth: Int
        get() = passTracker.windowWidth

    val windowHeight: Int
        get() = passTracker.windowHeight

    /** Returns true when called on the UI thread owning this host's window. */
    fun isOnUiThread(): Boolean = Thread.currentThread() === uiThread

    /** Registers [capture] with this host, activating window pass tracking if needed. */
    fun add(capture: BackdropCapture) {
        captures.add(capture)
        isDeactivationPending = false
        shouldDeactivateAfterDrawPass = false
        if (!isActive) {
            isActive = true
            activationEpoch = nextPositiveCounter(activationEpoch)
            passTracker.onActivate()
        }
        isDirty = true
        isGraphDirty = true
        requestDraw()
    }

    /** Unregisters [capture] and schedules host deactivation once no captures remain. */
    fun remove(capture: BackdropCapture) {
        isDirty = true
        isGraphDirty = true
        if (isFlushing) {
            hasRemovedInFlush = true
        } else {
            captures.remove(capture)
            if (captures.isEmpty()) scheduleDeactivation()
        }
        requestDraw()
    }

    /**
     * Deactivates only after a full window draw pass runs with no captures, avoiding churn when an
     * effect is removed for a single frame.
     */
    private fun scheduleDeactivation() {
        if (isDeactivationPending || !isActive) return
        isDeactivationPending = true
        requestDraw()
    }

    private fun deactivate() {
        isActive = false
        activationEpoch = nextPositiveCounter(activationEpoch)
        isDeactivationPending = false
        shouldDeactivateAfterDrawPass = false
        roots.clear()
        rootCount = 0
        duplicateRoots?.clear()
        lastUnwrappedCanvas = null
        isDirty = false
        isGraphDirty = false
        hasUndrawnCapture = false
        hasWithheldCapture = false
        graphValidator.clearTainted()
        passTracker.onDeactivate()
        var hasUntrackedMirror = false
        for (wrapper in wrappedLayers) {
            if (wrapper.untrackedMirrorDraws > 0) {
                hasUntrackedMirror = true
                break
            }
        }
        val iterator = wrappedLayers.iterator()
        while (iterator.hasNext()) {
            val wrapper = iterator.next()
            if (
                wrapper.untrackedMirrorDraws == 0 &&
                    (!hasUntrackedMirror || !wrapper.isMirrorDrawnInMirror)
            ) {
                wrapper.releaseMirror()
            }
            if (wrapper.unwrapIfUnused()) iterator.remove()
        }
    }

    /** Marks the host dirty so stale captures refresh on the next draw pass. */
    fun onCaptureStale() {
        isDirty = true
    }

    /** Records that at least one capture is waiting for its target layer to be drawn. */
    fun onCaptureUndrawn() {
        hasUndrawnCapture = true
    }

    /** Marks the display-list graph dirty after a capture records its scene. */
    fun onSceneRecorded() {
        isGraphDirty = true
    }

    /**
     * Invalidates captures whose target layer or spine includes a newly released backdrop
     * [targetLayer].
     */
    fun onCaptureReleased(targetLayer: GraphicsLayer) {
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture.isAtOrBelow(targetLayer)) {
                capture.invalidateScene()
                isDirty = true
            }
        }
        if (isDirty && !passTracker.isInPass) requestDraw()
    }

    /** Requests a window draw pass on the host's view. */
    fun requestDraw() {
        passTracker.requestDraw()
    }

    override fun onTrimMemory() {
        if (!isActive || !isOnUiThread()) return
        for (i in 0 until captures.size) {
            captures[i].onDisplayListsLost()
        }
        isDirty = true
        requestDraw()
    }

    override fun onDrawPassStarted(canvas: NativeCanvas) {
        if (!isOnUiThread()) return
        if (!passTracker.beginDrawPass(canvas, activeRecordingId)) return
        uiThread = Thread.currentThread()
        if (passTracker.checkWindowResized()) {
            for (i in 0 until captures.size) captures[i].onWindowResized()
            isDirty = true
        }
        if (!isActive || isFlushing) return
        if (isDeactivationPending && captures.isEmpty()) shouldDeactivateAfterDrawPass = true
        rootCount = 0
        duplicateRoots?.clear()
        lastUnwrappedCanvas = null
        drawCounter = 0
        if (passTracker.startObservingWindowPass()) {
            isDirty = true
            isGraphDirty = true
        }
    }

    override fun onDrawPassEnded(completed: Boolean) {
        if (!isOnUiThread()) return
        if (completed) onDrawPassCompleted() else onDrawPassAborted()
    }

    private fun onDrawPassCompleted() {
        if (passTracker.popIgnoredDrawPass()) return
        if (!passTracker.isInPass) return
        lastUnwrappedCanvas = null
        try {
            if (isActive && passTracker.isObservingWindowPass && !isFlushing && isOnUiThread()) {
                if (rootCount < roots.size) {
                    roots.removeRange(rootCount, roots.size)
                    isDirty = true
                }
                flush()
            }
        } finally {
            passTracker.endDrawPass()
            if (shouldDeactivateAfterDrawPass) {
                shouldDeactivateAfterDrawPass = false
                if (captures.isEmpty()) deactivate() else isDeactivationPending = false
            }
        }
    }

    private fun onDrawPassAborted() {
        if (passTracker.popIgnoredDrawPass()) return
        if (!passTracker.isInPass) return
        passTracker.endDrawPass()
        lastUnwrappedCanvas = null
        if (shouldDeactivateAfterDrawPass) {
            shouldDeactivateAfterDrawPass = false
            requestDraw()
        }
        if (isActive && isOnUiThread()) {
            passTracker.stopObservingWindowPass()
            clearUnsafeScenes()
            isDirty = true
            isGraphDirty = true
        }
    }

    override fun onParentlessDraw(layer: GraphicsLayer, canvas: Canvas): GraphicsLayer? {
        val native = canvas.nativeCanvas
        val mirror = recordingMirror(native)
        if (mirror != null) {
            if (layer.impl !is BackdropLayerImpl) mirror.referencedLayers.add(layer)
            return null
        }
        val replay = activeReplay
        if (replay != null && native.isHardwareAccelerated && replay.isRecordingInto(native)) {
            val wrapper = layer.impl as? BackdropLayerImpl ?: return replay.onReferenced(layer)
            wrapper.isReferencedByReplay = true
            return null
        }
        val isWindowPass = passTracker.isPassCanvas(native)
        if (isWindowPass) {
            if (isActive && !isFlushing) isolatePathsToNewTargets(layer)
            if (passTracker.isObservingWindowPass && !isFlushing) onRootDrawn(layer)
            return null
        }
        val wrapper = layer.impl as? BackdropLayerImpl
        // Drawn as its mirror: no display list here references its backing node.
        if (wrapper != null && mirrorsInto(wrapper, native)) return null
        if (!native.isHardwareAccelerated) return null
        if (!passTracker.hasObservedPassInEpoch) return null
        recordUntrackedDraw(layer)
        return null
    }

    /**
     * When [root] draws a target layer whose spine is not yet bound, isolates the path from [root]
     * to that target immediately so this window pass draws the fresh nodes and shows the backdrop
     * without waiting an extra frame.
     */
    private fun isolatePathsToNewTargets(root: GraphicsLayer) {
        if ((root.impl as? BackdropLayerImpl)?.isIsolated == true) return
        var isolatedInCall: MutableScatterSet<GraphicsLayer>? = null
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture.isReleased || capture.isBlocked || capture.isUndrawn) continue
            val targetLayer = capture.targetLayer
            val targetWrapper = targetLayer.impl as? BackdropLayerImpl ?: continue
            if (targetLayer === root || targetWrapper.isExpectedParentKnown) continue
            val seen = graphValidator.obtainVisited()
            seen.clear()
            newTargetPath.clear()
            val found = findPath(root, targetLayer, seen)
            seen.clear()
            if (!found || !newTargetPath.isOnlyPathTo(targetLayer)) {
                newTargetPath.clear()
                continue
            }
            // Re-recorded by this draw only if the drawing parent is; the root always is.
            var recordedByThisDraw = true
            for (k in 0 until newTargetPath.size) {
                val layer = newTargetPath[k]
                val wrapper = BackdropLayerImpl.wrap(layer)
                val isolatedNow =
                    if (isolatedInCall != null && isolatedInCall.contains(layer)) {
                        true
                    } else {
                        val isolated = wrapper.isolateForActivation()
                        if (isolated) {
                            var set = isolatedInCall
                            if (set == null) {
                                set = mutableScatterSetOf()
                                isolatedInCall = set
                            }
                            set.add(layer)
                        }
                        isolated
                    }
                recordedByThisDraw = isolatedNow && recordedByThisDraw
                if (recordedByThisDraw) {
                    wrapper.isNodeReplaced = false
                    clearMirroredDrawForCanvas(
                        if (k + 1 < newTargetPath.size) newTargetPath[k + 1] else targetLayer,
                        layer.backdropLayer?.recordingCanvas,
                    )
                }
                wrapper.expectedParent = if (k == 0) null else newTargetPath[k - 1]
                wrapper.isExpectedParentKnown = true
            }
            targetWrapper.expectedParent = newTargetPath[newTargetPath.size - 1]
            targetWrapper.isExpectedParentKnown = true
            if (recordedByThisDraw) targetWrapper.isNodeReplaced = false
            newTargetPath.clear()
        }
    }

    private fun MutableObjectList<GraphicsLayer>.isOnlyPathTo(targetLayer: GraphicsLayer): Boolean {
        if (targetLayer.trackedParentCount != 1) return false
        for (i in 0 until size) {
            val layer = this[i]
            if (layer.backdropLayer?.backdropHost !== this@BackdropHostImpl) return false
            if (layer.trackedParentCount != if (i == 0) 0 else 1) return false
        }
        return true
    }

    private fun findPath(
        layer: GraphicsLayer,
        target: GraphicsLayer,
        seen: MutableScatterSet<GraphicsLayer>,
    ): Boolean {
        if (layer === target) return true
        if (layer.isReleased || !seen.add(layer)) return false
        newTargetPath.add(layer)
        var found = false
        layer.forEachChildLayer { if (!found && findPath(it, target, seen)) found = true }
        if (!found) newTargetPath.removeAt(newTargetPath.size - 1)
        return found
    }

    private fun onRootDrawn(layer: GraphicsLayer) {
        for (i in 0 until rootCount) {
            if (roots[i] === layer) {
                var duplicates = duplicateRoots
                if (duplicates == null) {
                    duplicates = mutableScatterSetOf()
                    duplicateRoots = duplicates
                }
                if (duplicates.add(layer)) isGraphDirty = true
                return
            }
        }
        if (rootCount < roots.size && roots[rootCount] === layer) {
            rootCount++
        } else {
            roots.removeRange(rootCount, roots.size)
            roots.add(layer)
            rootCount++
            isDirty = true
        }
    }

    /** Returns true when [layer] was drawn more than once as a window root in the current pass. */
    fun isDuplicateRoot(layer: GraphicsLayer): Boolean = duplicateRoots?.contains(layer) == true

    private fun recordUntrackedDraw(layer: GraphicsLayer) {
        if (!isOnUiThread()) return
        var set = untrackedRootLayers
        if (set == null) {
            set = Collections.newSetFromMap(WeakHashMap())
            untrackedRootLayers = set
        }
        if (!set.add(layer)) return
        if (isActive) {
            isGraphDirty = true
            if (isFlushing) hasSideEffectInFlush = true
            clearScenesBelow(layer)
            if (!passTracker.isInPass) requestDraw()
        }
    }

    /**
     * Registers a live [IsolatedLayerMirror] so it re-records if a referenced child is later
     * wrapped.
     */
    fun addMirror(mirror: IsolatedLayerMirror) {
        mirrors.add(mirror)
    }

    /** Unregisters a released [IsolatedLayerMirror]. */
    fun removeMirror(mirror: IsolatedLayerMirror) {
        mirrors.remove(mirror)
    }

    /** Pushes [mirror] onto the active mirror-recording stack. */
    fun onMirrorRecordingStarted(mirror: IsolatedLayerMirror) {
        recordingMirrors.add(mirror)
    }

    /** Pops the most recently started [IsolatedLayerMirror] from the recording stack. */
    fun onMirrorRecordingFinished() {
        recordingMirrors.removeAt(recordingMirrors.size - 1)
    }

    /** Returns the [IsolatedLayerMirror] currently recording into [canvas], or null. */
    fun recordingMirror(canvas: NativeCanvas): IsolatedLayerMirror? {
        if (recordingMirrors.isEmpty()) return null
        val mirror = recordingMirrors[recordingMirrors.size - 1]
        return if (mirror.isRecordingInto(canvas)) mirror else null
    }

    /** Tracks [wrapper] for cleanup and re-records any mirror that referenced [layer] unwrapped. */
    fun onWrapped(layer: GraphicsLayer, wrapper: BackdropLayerImpl) {
        wrappedLayers.add(wrapper)
        for (i in 0 until mirrors.size) {
            val mirror = mirrors[i]
            if (mirror.referencedLayers.contains(layer)) mirror.record()
        }
    }

    private fun clearScenesBelow(layer: GraphicsLayer) {
        var anyNonEmpty = false
        for (i in 0 until captures.size) {
            if (!captures[i].isSceneEmpty) {
                anyNonEmpty = true
                break
            }
        }
        if (!anyNonEmpty) {
            isDirty = true
            return
        }
        val below = graphValidator.obtainVisited()
        below.clear()
        graphValidator.collectSubtree(layer, below)
        var subtreeHasCapture = false
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (!capture.isReleased && below.contains(capture.targetLayer)) {
                subtreeHasCapture = true
                capture.clearSceneOrDefer()
            }
        }
        below.clear()
        if (subtreeHasCapture) {
            enforceWeights()
        }
        isDirty = true
    }

    private fun clearAllScenes() {
        for (i in 0 until captures.size) captures[i].clearSceneOrDefer()
        isDirty = true
    }

    private fun clearUnsafeScenes() {
        val unsafe = graphValidator.collectUntrackedSubtrees(untrackedRootLayers)
        for (i in 0 until captures.size) captures[i].clearIfReferrersUnknown(unsafe)
        graphValidator.clearTainted()
        var rounds = 0
        while (rounds++ <= captures.size && graphValidator.findCycles(captures)) {
            val cycleCaptures = graphValidator.cycleCaptures
            for (i in 0 until cycleCaptures.size) cycleCaptures[i].clearSceneForCycle()
        }
        graphValidator.clearCycleCaptures()
        enforceWeights()
    }

    private fun enforceWeights() {
        graphValidator.clearWeightCache()
        try {
            for (i in 0 until captures.size) captures[i].enforceWeight()
        } finally {
            graphValidator.clearWeightCache()
        }
    }

    /** Increments the retain count on [layer]'s backdrop wrapper, wrapping it if needed. */
    fun retainWrapper(layer: GraphicsLayer) {
        BackdropLayerImpl.wrap(layer).retainCount++
    }

    /** Decrements the retain count on [layer]'s backdrop wrapper and unwraps it if unused. */
    fun releaseWrapper(layer: GraphicsLayer) {
        val wrapper = layer.impl as? BackdropLayerImpl ?: return
        wrapper.retainCount--
        wrapper.unwrapIfUnused()
    }

    /** Allocates the next positive recording ID for draw-count stamping. */
    fun nextRecordingId(): Int {
        recordingCounter = nextPositiveCounter(recordingCounter)
        return recordingCounter
    }

    /** Allocates the next positive serial for scene replay interception. */
    fun nextReplaySerial(): Int {
        activeReplaySerial = nextPositiveCounter(activeReplaySerial)
        return activeReplaySerial
    }

    private fun nextPositiveCounter(current: Int): Int =
        if (current == Int.MAX_VALUE) 1 else current + 1

    private inline fun notifyOtherCapturesInFlush(action: (BackdropCapture) -> Unit) {
        for (i in 0 until captures.size) {
            if (i != updatingCaptureIndex) {
                val capture = captures[i]
                val wasStale = capture.isStale
                action(capture)
                if (i < updatingCaptureIndex && !wasStale && capture.isStale) {
                    needsAnotherFlushPass = true
                }
            }
        }
    }

    /** Notifies captures that [layer] finished recording and schedules a draw pass if needed. */
    fun onRecorded(layer: GraphicsLayer) {
        if (isRerecording) return
        isGraphDirty = true
        if (isFlushing) {
            hasSideEffectInFlush = true
            // Guard against a draw block that records a layer every time it is replayed.
            var seen = recordedInFlush
            if (seen == null) {
                seen = mutableScatterSetOf()
                recordedInFlush = seen
            }
            if (!seen.add(layer)) return
            notifyOtherCapturesInFlush { it.onLayerRecorded(layer) }
            return
        }
        for (i in 0 until captures.size) {
            val capture = captures[i]
            capture.onLayerRecorded(layer)
            if (capture.isStale) isDirty = true
        }
        if (!passTracker.isInPass) requestDraw()
    }

    /**
     * Records draw order/count for [wrapper] and clears affected scenes when drawn outside the
     * window pass so a synchronous render mid-flush cannot close a display-list cycle.
     */
    fun onDrawn(wrapper: BackdropLayerImpl, canvas: Canvas) {
        val recordingId = activeRecordingId
        if (recordingId != 0) {
            wrapper.drawOrder = ++drawCounter
            if (wrapper.drawsCountedIn == recordingId) {
                wrapper.draws++
            } else {
                wrapper.drawsCountedIn = recordingId
                wrapper.draws = 1
            }
        }
        val native = canvas.nativeCanvas
        if (!passTracker.isPassCanvas(native)) {
            isGraphDirty = true
            if (isFlushing) {
                if (!isRedrawnByRecordingParent(wrapper.graphicsLayer, native)) {
                    hasSideEffectInFlush = true
                    clearScenesBelow(wrapper.graphicsLayer)
                }
            } else {
                var multipleDraws = recordingId != 0 && wrapper.draws > 1
                if (recordingId == 0) {
                    if (lastUnwrappedCanvas === native) {
                        multipleDraws = true
                    } else {
                        lastUnwrappedCanvas = native
                    }
                }
                if (multipleDraws) clearAllScenes() else clearScenesBelow(wrapper.graphicsLayer)
                if (!passTracker.isInPass) requestDraw()
            }
        }
    }

    /** Pushes [layer] and its recording [canvas] onto the active wrapped-recording stack. */
    fun onWrappedRecordingStarted(layer: GraphicsLayer, canvas: NativeCanvas) {
        val depth = recordingLayers.size
        recordingLayers.add(layer)
        recordingCanvases.add(canvas)
        while (recordingChildren.size <= depth) recordingChildren.add(mutableScatterSetOf())
        val children = recordingChildren[depth]
        children.clear()
        if (isFlushing) layer.forEachChildLayer { children.add(it) }
    }

    /** Pops the most recently started wrapped layer from the recording stack. */
    fun onWrappedRecordingFinished() {
        val last = recordingLayers.size - 1
        recordingChildren[last].clear()
        recordingLayers.removeAt(last)
        recordingCanvases.removeAt(last)
    }

    private fun isRedrawnByRecordingParent(layer: GraphicsLayer, canvas: NativeCanvas): Boolean {
        val last = recordingLayers.size - 1
        return last >= 0 &&
            recordingCanvases[last] === canvas &&
            recordingChildren[last].contains(layer)
    }

    /**
     * Returns true when [wrapper] is drawn into a hardware canvas other than its expected parent or
     * the window, recording [canvas] so a newly-bound parent can re-record later.
     */
    fun recordAndCheckMirroredDraw(wrapper: BackdropLayerImpl, canvas: Canvas): Boolean {
        if (!mirrorsInto(wrapper, canvas.nativeCanvas)) return false
        if (passTracker.isPassCanvas(canvas.nativeCanvas)) {
            wrapper.isMirroredInWindowPass = true
            isGraphDirty = true
            if (isFlushing) hasSideEffectInFlush = true
            return true
        }
        var draws = mirroredDraws
        if (draws == null) {
            draws = WeakHashMap()
            mirroredDraws = draws
        }
        var list = draws[wrapper.graphicsLayer]
        if (list == null) {
            list = MutableObjectList(1)
            draws[wrapper.graphicsLayer] = list
        }
        var alreadyRecorded = false
        var i = list.size - 1
        while (i >= 0) {
            val recorded = list[i].get()
            if (recorded == null) {
                list.removeAt(i)
            } else if (recorded === canvas) {
                alreadyRecorded = true
            }
            i--
        }
        if (!alreadyRecorded) {
            list.add(WeakReference(canvas))
            wrapper.untrackedMirrorDraws++
        }
        isGraphDirty = true
        if (isFlushing) hasSideEffectInFlush = true
        if (!passTracker.isInPass) requestDraw()
        return true
    }

    private fun mirrorsInto(wrapper: BackdropLayerImpl, native: NativeCanvas): Boolean {
        if (!wrapper.isExpectedParentKnown && wrapper.capture == null) return false
        if (!native.isHardwareAccelerated || !isOnUiThread()) return false
        val parent = wrapper.expectedParent
        val drawnAsExpected =
            if (wrapper.isExpectedParentKnown && parent != null) {
                parent.backdropLayer?.isRecordingInto(native) == true
            } else {
                passTracker.isPassCanvas(native)
            }
        return !drawnAsExpected
    }

    /**
     * If [parent] previously drew [layer]'s mirror before being bound as its expected parent,
     * re-records [parent] so it draws [layer] directly.
     */
    fun onExpectedParentFound(layer: GraphicsLayer, parent: GraphicsLayer?) {
        val wrapper = layer.impl as? BackdropLayerImpl
        val mirroredInWindow = wrapper?.isMirroredInWindowPass == true
        if (mirroredInWindow) wrapper.isMirroredInWindowPass = false
        val matched = clearMirroredDrawForCanvas(layer, parent?.backdropLayer?.recordingCanvas)
        if (parent == null) {
            if (mirroredInWindow) requestDraw()
        } else if (matched && !parent.isReleased) {
            rerecordOnce(parent)
        }
    }

    private fun clearMirroredDrawForCanvas(child: GraphicsLayer, canvas: Canvas?): Boolean {
        val draws = mirroredDraws ?: return false
        val list = draws[child] ?: return false
        var matched = false
        var i = list.size - 1
        while (i >= 0) {
            val recorded = list[i].get()
            if (recorded == null) {
                list.removeAt(i)
            } else if (canvas != null && recorded === canvas) {
                list.removeAt(i)
                matched = true
                (child.impl as? BackdropLayerImpl)?.let {
                    it.untrackedMirrorDraws = (it.untrackedMirrorDraws - 1).coerceAtLeast(0)
                }
            }
            i--
        }
        if (list.isEmpty()) draws.remove(child)
        return matched
    }

    /** Collects layers reachable from window roots that unexpectedly draw [capture]'s path. */
    fun collectExtraReferrers(capture: BackdropCapture, out: MutableObjectList<GraphicsLayer>) {
        graphValidator.collectExtraReferrers(roots, capture, this, out)
    }

    /** Returns true when [capture]'s scene can reach [capture]'s target layer. */
    fun sceneReachesTarget(capture: BackdropCapture): Boolean =
        graphValidator.sceneReachesTarget(capture)

    /** Returns true when [target] is reachable from any layer in [sources]. */
    fun canReach(sources: MutableObjectList<GraphicsLayer>, target: GraphicsLayer): Boolean =
        graphValidator.canReach(sources, target)

    /** Computes the verified capture weight reachable from [capture]'s scene. */
    fun actualSceneWeight(capture: BackdropCapture): Int =
        graphValidator.actualSceneWeight(capture, captures, this)

    /** Notifies captures when a property on [layer] changes and requests a draw if affected. */
    fun onLayerPropertyChanged(layer: GraphicsLayer) {
        if (isFlushing) {
            notifyOtherCapturesInFlush { it.onLayerPropertyChanged(layer) }
            return
        }
        var changed = false
        for (i in 0 until captures.size) {
            if (captures[i].onLayerPropertyChanged(layer)) changed = true
        }
        if (changed) {
            isDirty = true
            if (!passTracker.isInPass) requestDraw()
        }
    }

    /** Returns the combined capture weight of all captures other than [asking] below [layer]. */
    fun captureWeightOf(layer: GraphicsLayer, asking: BackdropCapture): Int {
        var weight = 0
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture !== asking) weight += capture.weight * capture.drawsBelow(layer)
        }
        return weight
    }

    /** Caps the nesting allowance of every capture other than [asking] drawn below [layer]. */
    fun limitAllowanceBelow(layer: GraphicsLayer, room: Int, asking: BackdropCapture) {
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture === asking) continue
            val draws = capture.drawsBelow(layer)
            if (draws > 0) capture.limitAllowance(maxOf(room / draws, 1))
        }
    }

    /** Returns how many active capture scenes directly reference [layer]. */
    fun sceneReferenceCount(layer: GraphicsLayer): Int {
        var count = 0
        for (i in 0 until captures.size) {
            if (captures[i].sceneLayer.drawsChildLayer(layer)) count++
        }
        return count
    }

    /** Returns how many times [parent]'s last recording drew [child], defaulting to 1. */
    fun childDraws(parent: GraphicsLayer, child: GraphicsLayer): Int {
        val childWrapper = child.impl as? BackdropLayerImpl ?: return 1
        val parentWrapper = parent.impl as? BackdropLayerImpl ?: return 1
        return if (
            parentWrapper.lastRecordingId != 0 &&
                childWrapper.drawsCountedIn == parentWrapper.lastRecordingId
        ) {
            maxOf(childWrapper.draws, 1)
        } else {
            1
        }
    }

    private fun flush() {
        if (hasUndrawnCapture && reviveUndrawn()) isDirty = true
        var anyNewlyBound = false
        if (!isDirty && !isGraphDirty) {
            if (!hasWithheldCapture) return
            val unsafe = graphValidator.collectUntrackedSubtrees(untrackedRootLayers)
            var woke = false
            for (i in 0 until captures.size) {
                val capture = captures[i]
                if (capture.checkReferrers(unsafe)) anyNewlyBound = true
                if (!capture.isBlocked && capture.recheckCycle(roots)) woke = true
                if (capture.isStale) woke = true
            }
            if (anyNewlyBound) woke = true
            graphValidator.clearTainted()
            if (!woke) {
                refreshWithheldFlag()
                return
            }
        }
        trace("BackdropHost:flush") {
            isFlushing = true
            hasSideEffectInFlush = false
            var completed = false
            try {
                if (anyNewlyBound) syncNewlyBoundSpines()
                for (i in 0 until captures.size) {
                    captures[i].releaseIfTargetReleased()
                }
                if (isGraphDirty) {
                    for (i in 0 until captures.size) {
                        captures[i].recheckCycle(roots)
                    }
                }
                val unsafe = graphValidator.collectUntrackedSubtrees(untrackedRootLayers)
                var retried = false
                while (true) {
                    isDirty = false
                    updateCaptures(unsafe)
                    if (!isGraphDirty) break
                    isGraphDirty = false
                    if (!graphValidator.findCycles(captures)) break
                    val cycleCaptures = graphValidator.cycleCaptures
                    for (i in 0 until cycleCaptures.size) {
                        val capture = cycleCaptures[i]
                        if (retried) capture.clearSceneForCycle() else capture.invalidateScene()
                    }
                    if (retried) break
                    retried = true
                }
                // Only re-verify after the settle loop when a cycle retry, pending graph mutation,
                // or
                // replayed draw-block side effect could have introduced new edges since the checks
                // above.
                if (retried || isGraphDirty || hasSideEffectInFlush) {
                    clearUnsafeScenes()
                }
                isGraphDirty = false
                completed = true
            } finally {
                if (!completed) {
                    passTracker.stopObservingWindowPass()
                    for (i in 0 until captures.size) captures[i].clearSceneOrDefer()
                    isDirty = true
                    isGraphDirty = true
                }
                graphValidator.clearTainted()
                graphValidator.clearCycleCaptures()
                recordedInFlush?.clear()
                rerecordedInPhase?.clear()
                updatingCaptureIndex = -1
                hasSideEffectInFlush = false
                isFlushing = false
                if (hasRemovedInFlush) {
                    hasRemovedInFlush = false
                    var i = captures.size - 1
                    while (i >= 0) {
                        if (captures[i].isReleased) captures.removeAt(i)
                        i--
                    }
                }
                if (captures.isEmpty() && isActive) scheduleDeactivation()
            }
            refreshWithheldFlag()
            if (isDirty) requestDraw()
        }
    }

    private fun refreshWithheldFlag() {
        hasWithheldCapture = false
        for (i in 0 until captures.size) {
            if (captures[i].isWithheld) hasWithheldCapture = true
        }
    }

    private fun reviveUndrawn(): Boolean {
        var found = false
        var stillUndrawn = false
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture.isUndrawn) {
                if (capture.isTargetReleased || capture.revive(roots)) {
                    found = true
                } else {
                    stillUndrawn = true
                }
            }
        }
        hasUndrawnCapture = stillUndrawn
        return found
    }

    private fun updateCaptures(unsafe: ScatterSet<GraphicsLayer>?) {
        var pass = 0
        do {
            needsAnotherFlushPass = false
            for (i in 0 until captures.size) {
                val capture = captures[i]
                if (capture.prepare(roots)) {
                    for (j in 0 until captures.size) {
                        if (j != i) captures[j].onSpineResolved(capture)
                    }
                }
            }
            rerecordSpineParents(unsafe)
            var anyNewlyBound = false
            for (i in 0 until captures.size) {
                if (captures[i].checkReferrers(unsafe)) anyNewlyBound = true
            }
            if (anyNewlyBound) syncNewlyBoundSpines()
            sortByPaintOrder()
            var round = 0
            var again: Boolean
            do {
                for (i in 0 until captures.size) {
                    updatingCaptureIndex = i
                    captures[i].update(roots)
                }
                updatingCaptureIndex = -1
                again = BackdropNestingPolicy.plan(captures)
                round++
            } while (again && round < MaxSettleRounds)
            if (isGraphDirty) enforceWeights()
            pass++
        } while (needsAnotherFlushPass && pass < MaxFlushPasses)
    }

    private fun syncNewlyBoundSpines() {
        rerecordedInPhase?.clear()
        try {
            for (i in 0 until captures.size) {
                captures[i].syncBoundSpine()
            }
        } finally {
            rerecordedInPhase?.clear()
        }
    }

    /**
     * Re-records once each spine parent that recorded before its child started participating, so
     * [BackdropLayerImpl.drawOrder] and [BackdropLayerImpl.draws] are known before sorting.
     */
    private fun rerecordSpineParents(unsafe: ScatterSet<GraphicsLayer>?) {
        for (i in 0 until captures.size) {
            captures[i].rerecordUnstampedParents(unsafe)
        }
        rerecordedInPhase?.clear()
    }

    /** Re-records [parent] at most once per phase to stamp child draw counts and order. */
    fun rerecordOnce(parent: GraphicsLayer) {
        var done = rerecordedInPhase
        if (done == null) {
            done = mutableScatterSetOf()
            rerecordedInPhase = done
        }
        if (!done.add(parent)) return
        rerecordLayer(parent, evenWithoutDisplayList = false)
    }

    fun rerecordLayer(layer: GraphicsLayer, evenWithoutDisplayList: Boolean) {
        val wasRerecording = isRerecording
        isRerecording = true
        try {
            Snapshot.withoutReadObservation { layer.rerecord(force = evenWithoutDisplayList) }
            isGraphDirty = true
        } catch (_: Exception) {
            for (i in 0 until captures.size) {
                val capture = captures[i]
                if (capture.isAtOrBelow(layer)) capture.holdUntilChange()
            }
        } finally {
            isRerecording = wasRerecording
        }
    }

    /**
     * Invalidates scenes referencing [layer]'s previous node and clears untracked-draw taint, since
     * untracked display lists hold the old capture-free node.
     */
    fun onNodeReplaced(layer: GraphicsLayer) {
        if (untrackedRootLayers?.remove(layer) == true) isGraphDirty = true
        for (i in 0 until captures.size) {
            val capture = captures[i]
            if (capture.sceneLayer.drawsChildLayer(layer)) {
                capture.invalidateScene()
                isDirty = true
                if (isFlushing) needsAnotherFlushPass = true
            }
        }
    }

    /**
     * Re-records parents of replaced nodes bottom-up so they reference the new RenderNodes. A
     * replaced host-view root records here and is drawn on the next host-view pass.
     */
    fun drawReplacedNodes(spine: MutableObjectList<GraphicsLayer>, targetLayer: GraphicsLayer) {
        var i = spine.size
        while (i >= 0) {
            val layer = if (i == spine.size) targetLayer else spine[i]
            val wrapper = layer.impl as? BackdropLayerImpl
            if (wrapper != null && wrapper.isNodeReplaced && !layer.isReleased) {
                wrapper.isNodeReplaced = false
                if (i == 0) {
                    if (!layer.impl.hasDisplayList) {
                        rerecordLayer(layer, evenWithoutDisplayList = true)
                    }
                    requestDraw()
                } else {
                    val parent = spine[i - 1]
                    // An empty parent was replaced too and records when its own parent does.
                    if (!parent.isReleased && parent.impl.hasDisplayList) {
                        rerecordOnce(parent)
                    }
                }
            }
            i--
        }
    }

    private fun sortByPaintOrder() {
        for (i in 1 until captures.size) {
            val capture = captures[i]
            var j = i - 1
            while (j >= 0 && capture.paintsBefore(captures[j], roots)) {
                captures[j + 1] = captures[j]
                j--
            }
            captures[j + 1] = capture
        }
    }
}

private const val MaxFlushPasses = 3
private const val MaxSettleRounds = 6
