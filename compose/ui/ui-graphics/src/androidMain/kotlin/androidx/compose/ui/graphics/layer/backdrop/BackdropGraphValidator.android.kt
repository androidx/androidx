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

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.collection.MutableObjectIntMap
import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterSet
import androidx.collection.ScatterSet
import androidx.collection.mutableScatterSetOf
import androidx.compose.ui.graphics.layer.GraphicsLayer

/**
 * Verifies display-list graph invariants for backdrop captures.
 *
 * HWUI walks RenderNode display lists without a visited set, so a cycle causes infinite recursion
 * and unbounded nesting causes exponential traversal. This validator proves acyclicity across
 * capture scenes, taints subtrees reachable from untracked hardware display lists, discovers
 * unexpected referrers, and verifies [MaxWeight] nesting bounds.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class BackdropGraphValidator {
    private val visited = mutableScatterSetOf<GraphicsLayer>()
    private val walkPath = MutableObjectList<GraphicsLayer>(0)
    private val dfsStackIndex = MutableObjectIntMap<GraphicsLayer>(0)
    private val subtreeWeightCache = MutableObjectIntMap<GraphicsLayer>(0)
    private var tainted: MutableScatterSet<GraphicsLayer>? = null

    val cycleCaptures = MutableObjectList<BackdropCapture>(0)

    /** Returns the shared scratch visited set for single-threaded graph traversals. */
    fun obtainVisited(): MutableScatterSet<GraphicsLayer> = visited

    /** Clears cached untracked-subtree taint results. */
    fun clearTainted() {
        tainted?.clear()
    }

    /** Clears captures recorded by the last [findCycles] call. */
    fun clearCycleCaptures() {
        cycleCaptures.clear()
    }

    /** Clears memoized subtree weights accumulated across [actualSceneWeight] calls. */
    fun clearWeightCache() {
        subtreeWeightCache.clear()
    }

    /** Adds [layer] and every layer reachable from its child display lists into [result]. */
    fun collectSubtree(layer: GraphicsLayer, result: MutableScatterSet<GraphicsLayer>) {
        if (!result.add(layer)) return
        layer.forEachChildLayer { collectSubtree(it, result) }
    }

    /**
     * Collects all layers reachable from [untrackedRootLayers] (layers drawn into untracked
     * hardware display lists), pruning released entries.
     */
    fun collectUntrackedSubtrees(
        untrackedRootLayers: MutableSet<GraphicsLayer>?
    ): ScatterSet<GraphicsLayer>? {
        if (untrackedRootLayers.isNullOrEmpty()) return null
        var result = tainted
        if (result == null) {
            result = mutableScatterSetOf()
            tainted = result
        }
        result.clear()
        val iterator = untrackedRootLayers.iterator()
        while (iterator.hasNext()) {
            val layer = iterator.next()
            if (layer.isReleased && layer.trackedParentCount == 0) {
                iterator.remove()
            } else {
                collectSubtree(layer, result)
            }
        }
        return if (result.isEmpty()) null else result
    }

    /**
     * Adds to [out] each layer reachable from [roots] that draws [capture]'s target layer or spine
     * without being its expected parent.
     */
    fun collectExtraReferrers(
        roots: MutableObjectList<GraphicsLayer>,
        capture: BackdropCapture,
        host: BackdropHostImpl,
        out: MutableObjectList<GraphicsLayer>,
    ) {
        visited.clear()
        for (i in 0 until roots.size) {
            collectExtraReferrersBelow(roots[i], capture, host, out, visited)
        }
        visited.clear()
    }

    private fun collectExtraReferrersBelow(
        layer: GraphicsLayer,
        capture: BackdropCapture,
        host: BackdropHostImpl,
        out: MutableObjectList<GraphicsLayer>,
        seen: MutableScatterSet<GraphicsLayer>,
    ) {
        if (!seen.add(layer)) return
        layer.forEachChildLayer { child ->
            if (
                capture.isAtOrBelow(child) &&
                    capture.expectedParentOf(child) !== layer &&
                    layer.backdropLayer?.backdropHost === host &&
                    !out.contains(layer)
            ) {
                out.add(layer)
            }
            collectExtraReferrersBelow(child, capture, host, out, seen)
        }
    }

    /**
     * Returns true when a layer referenced by [capture]'s scene can reach [capture]'s target layer.
     */
    fun sceneReachesTarget(capture: BackdropCapture): Boolean {
        visited.clear()
        var reaches = false
        capture.sceneLayer.forEachChildLayer { child ->
            if (!reaches && canReachFrom(child, capture.targetLayer, visited)) reaches = true
        }
        visited.clear()
        return reaches
    }

    /** Returns true when [target] is reachable from any layer in [sources]. */
    fun canReach(sources: MutableObjectList<GraphicsLayer>, target: GraphicsLayer): Boolean {
        if (sources.isEmpty()) return false
        visited.clear()
        var found = false
        for (i in 0 until sources.size) {
            if (canReachFrom(sources[i], target, visited)) {
                found = true
                break
            }
        }
        visited.clear()
        return found
    }

    private fun canReachFrom(
        layer: GraphicsLayer,
        target: GraphicsLayer,
        seen: MutableScatterSet<GraphicsLayer>,
    ): Boolean {
        if (layer === target) return true
        if (!seen.add(layer)) return false
        var reached = false
        layer.forEachChildLayer { child ->
            if (!reached && canReachFrom(child, target, seen)) reached = true
        }
        if (!reached) {
            val capture = (layer.impl as? BackdropLayerImpl)?.capture
            if (capture != null && !capture.isReleased) {
                reached = canReachFrom(capture.captureLayer, target, seen)
            }
        }
        return reached
    }

    /**
     * Computes the actual capture weight reachable from [capture]'s scene, memoized in
     * [subtreeWeightCache] with early exit once [MaxWeight] is exceeded.
     */
    fun actualSceneWeight(
        capture: BackdropCapture,
        captures: MutableObjectList<BackdropCapture>,
        host: BackdropHostImpl,
    ): Int {
        if (!capture.hasCapturedScene) return 1
        visited.clear()
        visited.add(capture.sceneLayer)
        var sum = 0
        try {
            capture.sceneLayer.forEachChildLayer { child ->
                if (sum <= MaxWeight) {
                    val childWeight = subtreeCaptureWeight(child, captures, host, visited)
                    if (childWeight > 0) {
                        // Scene-level draw multiplicity is enforced by
                        // BackdropCapture.computeWeight().
                        sum = minOf(sum + childWeight, MaxWeight + 1)
                    }
                }
            }
        } finally {
            visited.clear()
        }
        return minOf(1 + sum, MaxWeight + 1)
    }

    private fun subtreeCaptureWeight(
        layer: GraphicsLayer,
        captures: MutableObjectList<BackdropCapture>,
        host: BackdropHostImpl,
        visiting: MutableScatterSet<GraphicsLayer>,
    ): Int {
        if (layer.isReleased) return MaxWeight + 1
        val cached = subtreeWeightCache.getOrDefault(layer, -1)
        if (cached >= 0) return cached
        if (!visiting.add(layer)) return MaxWeight + 1
        var inlinedWeight = 0
        // Capture layers are created without a host; skip the capture scan for host-owned layers.
        if (layer.backdropLayer?.backdropHostProvider == null) {
            for (i in 0 until captures.size) {
                val c = captures[i]
                if (!c.isReleased && c.captureLayer === layer) {
                    inlinedWeight = c.weight
                    break
                }
            }
        }
        var total = inlinedWeight
        if (inlinedWeight == 0) {
            val targetCapture = (layer.impl as? BackdropLayerImpl)?.capture
            if (targetCapture != null && !targetCapture.isReleased) {
                total = targetCapture.weight
            }
            if (total <= MaxWeight) {
                layer.forEachChildLayer { child ->
                    if (total <= MaxWeight) {
                        val childWeight = subtreeCaptureWeight(child, captures, host, visiting)
                        if (childWeight > 0) {
                            total =
                                minOf(
                                    total + host.childDraws(layer, child) * childWeight,
                                    MaxWeight + 1,
                                )
                        }
                    }
                }
            }
        }
        visiting.remove(layer)
        subtreeWeightCache[layer] = total
        return total
    }

    /**
     * Walks all capture scenes to detect display-list cycles. Populates [cycleCaptures] with any
     * capture whose scene lies on a cycle and returns true if any cycle was found.
     */
    fun findCycles(captures: MutableObjectList<BackdropCapture>): Boolean {
        dfsStackIndex.clear()
        walkPath.clear()
        cycleCaptures.clear()
        try {
            for (i in 0 until captures.size) {
                val scene = captures[i].sceneLayer
                if (!dfsStackIndex.containsKey(scene)) visitForCycles(scene, captures)
            }
        } finally {
            dfsStackIndex.clear()
            walkPath.clear()
        }
        return cycleCaptures.isNotEmpty()
    }

    private fun visitForCycles(
        layer: GraphicsLayer,
        captures: MutableObjectList<BackdropCapture>,
    ) {
        dfsStackIndex[layer] = walkPath.size
        walkPath.add(layer)
        layer.forEachChildLayer { visitEdgeForCycles(it, captures) }
        // A backdrop layer draws its captureLayer with parentLayer = null, outside its tracker.
        val capture = (layer.impl as? BackdropLayerImpl)?.capture
        if (capture != null) visitEdgeForCycles(capture.captureLayer, captures)
        walkPath.removeAt(walkPath.size - 1)
        dfsStackIndex[layer] = DfsVisited
    }

    private fun visitEdgeForCycles(
        child: GraphicsLayer,
        captures: MutableObjectList<BackdropCapture>,
    ) {
        val start = dfsStackIndex.getOrDefault(child, DfsUnvisited)
        if (start == DfsUnvisited) {
            visitForCycles(child, captures)
            return
        }
        if (start == DfsVisited) return
        for (i in start until walkPath.size) {
            val onCycle = walkPath[i]
            for (j in 0 until captures.size) {
                val capture = captures[j]
                if (capture.sceneLayer === onCycle && !cycleCaptures.contains(capture)) {
                    cycleCaptures.add(capture)
                }
            }
        }
    }
}

private const val DfsUnvisited = Int.MIN_VALUE
private const val DfsVisited = -1
