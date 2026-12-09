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

package androidx.compose.ui

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.registerOnLayoutRectChanged
import androidx.compose.ui.node.DelegatableNode.RegistrationHandle
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.NodeCoordinator
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.requireCoordinator
import androidx.compose.ui.node.requireLayoutNode
import androidx.compose.ui.node.requireOwner
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.findSemanticsModifierNodeToGetBounds
import androidx.compose.ui.unit.IntSize

/**
 * Acts as a spatial barrier that blocks user interaction with sibling or cousin elements drawn
 * geometrically behind this component's clipped bounds in z-order, while leaving this component's
 * own descendants unaffected.
 *
 * When [enabled] is `true`, through-interactions behind this barrier's bounds are blocked across
 * pointer input, focus, accessibility, and other services such as autofill and content capture,
 * without making the barrier itself clickable or focusable. Active focus on a covered element is
 * cleared and not automatically restored when uncovered or disabled. The barrier's bounds match its
 * position in the modifier chain.
 *
 * **Choosing between `interactionBarrier` and [enableUserInteraction]:** Always prefer
 * [enableUserInteraction] when you control the subtree to disable—it has better performance because
 * it avoids geometric occlusion tracking and works reliably regardless of visual overlap or
 * animations (for example, behind modal overlays such as dialogs or navigation drawers). Only use
 * `interactionBarrier` for non-modal UIs when you do not control the underlying subtree or need
 * content outside this component's bounds to stay interactive (for example, a bottom bar or
 * floating navigation bar).
 *
 * @sample androidx.compose.ui.samples.InteractionBarrierSample
 * @param enabled Whether the interaction barrier is active. Defaults to `true`. When `false`, this
 *   modifier is a no-op and does not remove another active `interactionBarrier(true)` on the same
 *   modifier chain (e.g. `interactionBarrier(true).interactionBarrier(false)`) or on an ancestor.
 * @return A [Modifier] that applies the spatial interaction barrier when [enabled] is `true`.
 * @see enableUserInteraction
 */
@Stable
public fun Modifier.interactionBarrier(enabled: Boolean = true): Modifier =
    if (enabled) this then InteractionBarrierElement else this

private object InteractionBarrierElement : ModifierNodeElement<InteractionBarrierNode>() {
    override fun create(): InteractionBarrierNode = InteractionBarrierNode()

    override fun update(node: InteractionBarrierNode) {}

    override fun InspectorInfo.inspectableProperties() {
        name = "interactionBarrier"
    }

    override fun hashCode(): Int = 0

    override fun equals(other: Any?): Boolean = other === this
}

internal class InteractionBarrierNode :
    Modifier.Node(), PointerInputModifierNode, SemanticsModifierNode {

    private var rectChangedHandle: RegistrationHandle? = null

    override fun onAttach() {
        super.onAttach()
        val focusOwner = requireOwner().focusOwner
        focusOwner.registerInteractionBarrier(this)
        rectChangedHandle =
            registerOnLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) {
                focusOwner.onBarrierPositionChanged()
            }
        if (focusOwner.activeFocusTargetNode != null) {
            val layoutNode = requireLayoutNode()
            if (layoutNode.isPlaced) {
                layoutNode.requestRelayout()
            }
        }
    }

    override fun onDetach() {
        rectChangedHandle?.unregister()
        rectChangedHandle = null
        requireOwner().focusOwner.unregisterInteractionBarrier(this)
        super.onDetach()
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {}

    override fun onCancelPointerInput() {}

    // Empty implementation forces this LayoutNode to generate a SemanticsNode,
    // which is needed for accessibility pruning in SemanticsOwner.
    override fun SemanticsPropertyReceiver.applySemantics() {}
}

internal fun LayoutNode.isOccludedByInteractionBarrier(
    targetCoordinator: NodeCoordinator? = null,
    clipTargetBounds: Boolean = true,
): Boolean {
    if (!isPlaced) return false
    val owner = owner ?: return false
    val activeBarriers = owner.focusOwner.activeInteractionBarriers ?: return false
    if (activeBarriers.isEmpty()) return false

    val resolvedCoordinator =
        targetCoordinator
            ?: findSemanticsModifierNodeToGetBounds()?.requireCoordinator(Nodes.Semantics)
            ?: innerCoordinator
    if (!resolvedCoordinator.isAttached) return false

    val rootCoords = owner.root.coordinates
    val targetBoundsInRoot =
        if (clipTargetBounds) {
            val clipped = rootCoords.localBoundingBoxOf(resolvedCoordinator, clipBounds = true)
            if (clipped.isEmpty) {
                rootCoords.localBoundingBoxOf(resolvedCoordinator, clipBounds = false)
            } else {
                clipped
            }
        } else {
            // Unclipped so off-screen scrollable candidates remain eligible for focus search.
            rootCoords.localBoundingBoxOf(resolvedCoordinator, clipBounds = false)
        }

    for (i in 0 until activeBarriers.size) {
        val barrierNode = activeBarriers[i]
        if (!barrierNode.isAttached) continue
        val barrierCoordinator = barrierNode.coordinator ?: continue
        if (!barrierCoordinator.isAttached) continue
        val barrierLayoutNode = barrierCoordinator.layoutNode
        if (!barrierLayoutNode.isPlaced) continue
        if (barrierLayoutNode === this) continue
        if (barrierLayoutNode.isInUserInteractionDisabledSubtree()) continue

        // Clipped so barriers only block interaction within their visible, hit-tested bounds.
        val barrierBoundsInRoot =
            rootCoords.localBoundingBoxOf(barrierCoordinator, clipBounds = true)

        // Zero-area barriers cannot occlude anything.
        if (barrierBoundsInRoot.isEmpty) continue

        // Fast-exit if the barrier does not contain the target.
        if (!barrierBoundsInRoot.contains(targetBoundsInRoot)) {
            continue
        }

        // Ancestor or descendant barriers do not occlude the target.
        val lca = findLca(this, barrierLayoutNode) ?: continue
        if (lca === barrierLayoutNode || lca === this) {
            continue
        }

        // Compare z-order at LCA level.
        val childTarget = findChildOfLca(lca, this) ?: continue
        val childBarrier = findChildOfLca(lca, barrierLayoutNode) ?: continue

        val zSorted = lca.zSortedChildrenList
        var indexTarget = -1
        var indexBarrier = -1
        for (j in 0 until zSorted.size) {
            val child = zSorted[j]
            if (child === childTarget) indexTarget = j
            if (child === childBarrier) indexBarrier = j
            if (indexTarget >= 0 && indexBarrier >= 0) break
        }

        if (indexTarget >= 0 && indexBarrier > indexTarget) {
            return true
        }
    }

    return false
}

internal fun SemanticsNode.isOccludedByInteractionBarrier(): Boolean {
    val targetLayoutNode = (if (isFake) parent?.layoutNode else layoutNode) ?: return false
    if (targetLayoutNode.owner?.focusOwner?.activeInteractionBarriers?.isNotEmpty() != true) {
        return false
    }
    val coord = findCoordinatorToGetBounds() ?: return false
    return coord.layoutNode.isOccludedByInteractionBarrier(
        targetCoordinator = coord,
        clipTargetBounds = true,
    )
}

private fun findLca(node1: LayoutNode, node2: LayoutNode): LayoutNode? {
    var depth1 = 0
    var curr1: LayoutNode? = node1
    while (curr1 != null) {
        depth1++
        curr1 = curr1.parent
    }

    var depth2 = 0
    var curr2: LayoutNode? = node2
    while (curr2 != null) {
        depth2++
        curr2 = curr2.parent
    }

    curr1 = node1
    curr2 = node2

    while (depth1 > depth2) {
        curr1 = curr1?.parent
        depth1--
    }
    while (depth2 > depth1) {
        curr2 = curr2?.parent
        depth2--
    }

    while (curr1 != null && curr2 != null && curr1 !== curr2) {
        curr1 = curr1.parent
        curr2 = curr2.parent
    }

    return if (curr1 === curr2) curr1 else null
}

private fun findChildOfLca(lca: LayoutNode, descendant: LayoutNode): LayoutNode? {
    var curr = descendant
    while (curr.parent != null && curr.parent !== lca) {
        curr = curr.parent!!
    }
    return if (curr.parent === lca) curr else null
}

private operator fun Rect.contains(other: Rect): Boolean {
    return left <= other.left && right >= other.right && top <= other.top && bottom >= other.bottom
}
