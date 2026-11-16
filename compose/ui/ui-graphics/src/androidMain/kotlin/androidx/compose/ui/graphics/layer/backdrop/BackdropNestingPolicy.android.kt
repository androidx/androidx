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
import androidx.collection.ObjectList

/**
 * Maximum nesting depth of backdrop layers that can observe one another, and the corresponding
 * total weight budget (`2^(MaxDepth - 1)`).
 *
 * HWUI traverses display-list references without a visited set, so a chain of `d` nested backdrop
 * layers causes `2^(d - 1)` traversals of the earliest layer's subtree. Bounding the depth to
 * [MaxDepth] caps this exponential fan-out at [MaxWeight].
 */
internal const val MaxDepth = 4
internal const val MaxWeight = 1 shl (MaxDepth - 1)

/**
 * Enforces the nesting weight budget ([MaxWeight], i.e. [MaxDepth] nested backdrop layers: 1, 2, 4,
 * 8) across all captures in paint order.
 *
 * Keeps the nearest earlier backdrop layers first and reserves budget so the nearest always fits.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal object BackdropNestingPolicy {

    /**
     * Plans which candidate backdrop layers each capture keeps and applies the result. Returns true
     * when any capture needs another replay pass.
     */
    fun plan(captures: ObjectList<BackdropCapture>): Boolean {
        captures.forEach { it.resetAllowance() }
        captures.forEachReversed { reserveForNearest(it) }
        captures.forEach { planCapture(it) }
        var needsAnotherRound = false
        captures.forEach { if (applyPlan(it)) needsAnotherRound = true }
        return needsAnotherRound
    }

    private fun reserveForNearest(capture: BackdropCapture) {
        if (!capture.usesScene() || capture.candidates.isEmpty()) return
        val room = capture.allowance - 1
        if (room < 1) return
        val nearest = capture.candidates[capture.candidates.size - 1]
        if (capture.spine.contains(nearest)) {
            (nearest.impl as? BackdropLayerImpl)?.capture?.limitAllowance(room)
        } else {
            capture.host.limitAllowanceBelow(nearest, room, capture)
        }
    }

    private fun planCapture(capture: BackdropCapture) {
        capture.plannedDropped.clear()
        if (!capture.usesScene()) {
            capture.weight = 1
            return
        }
        val cut = firstKeptCandidateIndex(capture, capture.allowance - 1)
        if (cut > 0 && !capture.replayer.isCullActive && capture.replayer.targetToScene.isAffine) {
            // Cull unreachable candidates before dropping any layer for the nesting limit.
            var all = 0
            capture.candidates.forEach { all += capture.referencedWeight(it) }
            capture.weight = 1 + all
            capture.invalidateScene()
            return
        }
        for (i in 0 until cut) {
            val layer = capture.candidates[i]
            if (capture.referencedWeight(layer) > 0 && !capture.plannedDropped.contains(layer)) {
                capture.plannedDropped.add(layer)
            }
        }
        var sum = 0
        for (i in cut until capture.candidates.size) {
            val layer = capture.candidates[i]
            if (!capture.plannedDropped.contains(layer)) sum += capture.referencedWeight(layer)
        }
        capture.weight = 1 + sum
    }

    private fun applyPlan(capture: BackdropCapture): Boolean {
        if (!capture.usesScene()) {
            capture.plannedDropped.clear()
            return false
        }
        // Catches the cull-before-drop invalidation from planCapture(), which marks the scene
        // stale to trigger a culled replay without populating plannedDropped.
        if (capture.isSceneStale && capture.plannedDropped.isEmpty() && capture.dropped.isEmpty()) {
            return true
        }
        var needsAnotherRound = false
        var same = capture.plannedDropped.size == capture.dropped.size
        var i = 0
        while (same && i < capture.dropped.size) {
            same = capture.plannedDropped.contains(capture.dropped[i])
            i++
        }
        if (!same) {
            capture.dropped.clear()
            capture.dropped.addAll(capture.plannedDropped)
            capture.invalidateScene()
            needsAnotherRound = true
        }
        capture.plannedDropped.clear()
        return needsAnotherRound
    }

    private fun firstKeptCandidateIndex(capture: BackdropCapture, budget: Int): Int {
        var sum = 0
        var index = capture.candidates.size
        while (index > 0) {
            sum += capture.referencedWeight(capture.candidates[index - 1])
            if (sum > budget) break
            index--
        }
        return index
    }
}
