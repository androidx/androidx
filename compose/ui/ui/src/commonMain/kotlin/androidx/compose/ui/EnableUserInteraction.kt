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
import androidx.compose.ui.focus.FocusTargetNode
import androidx.compose.ui.focus.invalidateFocusTarget
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireLayoutNode
import androidx.compose.ui.node.requireOwner
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsPropertyReceiver

/**
 * Configures whether user interaction is enabled for this component and its descendant subtree.
 *
 * When [enabled] is `false`, user interaction with this component and its descendants is disabled
 * across pointer input, focus, accessibility, and other services such as autofill and content
 * capture. Active pointer gestures are cancelled and active focus within this subtree is cleared
 * (and not automatically restored when [enabled] returns to `true`).
 *
 * This modifier operates strictly on the composition subtree rather than visual bounds:
 * - Siblings drawn behind or in front of this node are unaffected.
 * - Separate windows (such as [Popup][androidx.compose.ui.window.Popup] or
 *   [Dialog][androidx.compose.ui.window.Dialog]) have their own hierarchies and are not affected.
 * - Setting [enabled] to `true` cannot re-enable interaction inside a disabled ancestor.
 *
 * **Choosing between `enableUserInteraction` and [interactionBarrier]:** Always prefer
 * `enableUserInteraction` when you control the subtree to disable—it has better performance because
 * it avoids geometric occlusion tracking and works reliably regardless of visual overlap or
 * animations (for example, behind modal overlays such as dialogs or navigation drawers). Only use
 * [interactionBarrier] for non-modal UIs when you do not control the underlying subtree or need
 * content outside the foreground component's bounds to stay interactive (for example, a bottom bar
 * or floating navigation bar).
 *
 * @sample androidx.compose.ui.samples.EnableUserInteractionSample
 * @param enabled Whether user interaction is enabled for this component and its descendants.
 * @return A [Modifier] that enables or disables user interaction for this subtree.
 * @see interactionBarrier
 */
@Stable
public fun Modifier.enableUserInteraction(enabled: Boolean): Modifier =
    this then UserInteractionElement(enabled)

private data class UserInteractionElement(val enabled: Boolean) :
    ModifierNodeElement<UserInteractionNode>() {
    override fun create(): UserInteractionNode = UserInteractionNode(enabled)

    override fun update(node: UserInteractionNode) {
        node.update(enabled)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "enableUserInteraction"
        properties["enabled"] = enabled
    }
}

internal class UserInteractionNode(var enabled: Boolean) : Modifier.Node(), SemanticsModifierNode {

    private var isCountedDisabled: Boolean = false

    override val shouldAutoInvalidate: Boolean
        get() = false

    override val isImportantForBounds: Boolean
        get() = false

    override fun onAttach() {
        super.onAttach()
        if (!enabled) {
            incrementDisabledCountIfNeeded()
            onUserInteractionDisabled()
        }
    }

    override fun onDetach() {
        decrementDisabledCountIfNeeded()
        super.onDetach()
    }

    fun update(enabled: Boolean) {
        if (this.enabled != enabled) {
            this.enabled = enabled
            if (isAttached) {
                invalidateSemantics()
                if (!enabled) {
                    incrementDisabledCountIfNeeded()
                    onUserInteractionDisabled()
                } else {
                    decrementDisabledCountIfNeeded()
                }
            }
        }
    }

    private fun incrementDisabledCountIfNeeded() {
        if (!isCountedDisabled) {
            requireOwner().incrementDisabledUserInteractionCount()
            isCountedDisabled = true
        }
    }

    private fun decrementDisabledCountIfNeeded() {
        if (isCountedDisabled) {
            val owner = requireOwner()
            owner.decrementDisabledUserInteractionCount()
            isCountedDisabled = false
            val focusOwner = owner.focusOwner
            if (focusOwner.activeInteractionBarriers?.isNotEmpty() == true) {
                focusOwner.activeFocusTargetNode?.invalidateFocusTarget()
            }
        }
    }

    private fun onUserInteractionDisabled() {
        val thisLayoutNode = requireLayoutNode()
        val activeTarget = requireOwner().focusOwner.activeFocusTargetNode
        if (activeTarget != null && activeTarget.isInSubtreeOf(thisLayoutNode)) {
            activeTarget.invalidateFocusTarget()
        }
        thisLayoutNode.cancelActivePointerInputInSubtree()
    }

    // Empty implementation forces this LayoutNode to generate a SemanticsNode,
    // ensuring accessibility traversal visits and prunes at this exact boundary.
    override fun SemanticsPropertyReceiver.applySemantics() {}
}

internal fun LayoutNode.isUserInteractionDisabled(): Boolean {
    nodes.headToTail(Nodes.UserInteraction.mask) {
        if (it is UserInteractionNode && !it.enabled) return true
    }
    return false
}

internal fun LayoutNode.isInUserInteractionDisabledSubtree(): Boolean {
    if (owner?.disabledUserInteractionCount == 0) return false
    var curr: LayoutNode? = this
    while (curr != null) {
        if (curr.isUserInteractionDisabled()) return true
        curr = curr.parent
    }
    return false
}

internal fun SemanticsNode.isInUserInteractionDisabledSubtree(): Boolean {
    val targetLayoutNode = (if (isFake) parent?.layoutNode else layoutNode) ?: return false
    return targetLayoutNode.isInUserInteractionDisabledSubtree()
}

internal fun FocusTargetNode.isInUserInteractionDisabledSubtree(): Boolean =
    coordinator?.layoutNode?.isInUserInteractionDisabledSubtree() == true

private fun FocusTargetNode.isInSubtreeOf(ancestor: LayoutNode): Boolean {
    var curr: LayoutNode? = coordinator?.layoutNode
    while (curr != null) {
        if (curr === ancestor) return true
        curr = curr.parent
    }
    return false
}

private fun LayoutNode.cancelActivePointerInputInSubtree() {
    nodes.tailToHead(Nodes.PointerInput.mask) { node ->
        if (node.isAttached) {
            node.removeFromPointerInputTracking()
        }
    }
    forEachChild { child -> child.cancelActivePointerInputInSubtree() }
}

/**
 * Removes [this] pointer-input spine node from [androidx.compose.ui.input.pointer.HitPathTracker]
 * if it is currently part of an active hit path, dispatching pointer cancel children-first.
 *
 * `HitPathTracker.addHitPath` installs `removePointerInputModifierNode(node)` on
 * [Modifier.Node.detachedListener]. Invoking it removes the node from the tracker immediately and
 * remains an idempotent no-op if the node later detaches for real, while subsequent hits (after
 * re-enabling) re-install the listener on `addHitPath`.
 */
private fun Modifier.Node.removeFromPointerInputTracking() {
    detachedListener?.invoke()
}
