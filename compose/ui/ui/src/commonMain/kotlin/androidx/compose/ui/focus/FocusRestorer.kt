/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.compose.ui.focus

import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester.Companion.Cancel
import androidx.compose.ui.focus.FocusRequester.Companion.Default
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer.PinnedHandle
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireLayoutNode
import androidx.compose.ui.node.visitChildren
import androidx.compose.ui.platform.InspectorInfo

private const val PrevFocusedChild = "pfc"

internal fun FocusTargetNode.saveFocusedChild(): Boolean {
    @OptIn(ExperimentalComposeUiApi::class)
    if (ComposeUiFlags.isRejectFocusDuringDetachEnabled && (!isAttached || isDetaching)) {
        return false
    }
    if (!focusState.hasFocus) return false
    visitChildren(Nodes.FocusTarget) { child ->
        if (child.focusState.hasFocus) {
            val previouslyFocusedChildHash = child.requireLayoutNode().compositeKeyHash
            this.previouslyFocusedChildHash = previouslyFocusedChildHash
            val saveableStateRegistry = currentValueOf(LocalSaveableStateRegistry)
            this.focusRestorationEntry?.unregister()
            this.focusRestorationEntry =
                saveableStateRegistry?.registerProvider(
                    PrevFocusedChild + requireLayoutNode().compositeKeyHash
                ) {
                    previouslyFocusedChildHash
                }
            return true
        }
    }
    return false
}

internal fun FocusTargetNode.restoreFocusedChild(): Boolean {
    @OptIn(ExperimentalComposeUiApi::class)
    if (ComposeUiFlags.isRejectFocusDuringDetachEnabled && (!isAttached || isDetaching)) {
        return false
    }
    // If we haven't gone through a save/restore cycle, the previously focused child hash
    // will still be valid. Otherwise, try to restore it from the registry
    if (previouslyFocusedChildHash == null) {
        val savableStateRegistry = currentValueOf(LocalSaveableStateRegistry)
        savableStateRegistry
            ?.consumeRestored(PrevFocusedChild + requireLayoutNode().compositeKeyHash)
            ?.let { previouslyFocusedChildHash = it as Int }
    }
    // If we still don't have a hash, there is nothing to restore
    if (previouslyFocusedChildHash == null) return false
    visitChildren(Nodes.FocusTarget) { child ->
        // TODO(b/278765590): Find the root issue why visitChildren returns unattached nodes.
        @OptIn(ExperimentalComposeUiApi::class)
        if (ComposeUiFlags.isFocusRestorationEnabled) {
            if (
                child.isAttached &&
                    !child.isDetaching &&
                    child.requireLayoutNode().compositeKeyHash == previouslyFocusedChildHash
            ) {
                return child.requestFocus()
            }
        } else if (
            child.isAttached &&
                !child.isDetaching &&
                child.requireLayoutNode().compositeKeyHash == previouslyFocusedChildHash
        ) {
            return child.restoreFocusedChild() ||
                // When requestFocus fails, it attempts to grant focus to one of its children.
                // We don't want to send focus to the children when restoreFocusedChild() fails,
                // since it has its own fallback logic. So we call requestFocus only if this
                // focus target is itself focusable.
                child.fetchFocusProperties().canFocus && child.requestFocus()
        }
    }
    return false
}

internal fun FocusTargetNode.pinFocusedChild(): PinnedHandle? {
    return findActiveFocusNode()?.currentValueOf(LocalPinnableContainer)?.pin()
}

// TODO: Move focusRestorer to foundation after saveFocusedChild and restoreFocusedChild are stable.
/**
 * This modifier can be used to save and restore focus to a focus group. When focus leaves the focus
 * group, it stores a reference to the item that was previously focused. Then when focus re-enters
 * this focus group, it restores focus to the previously focused item.
 *
 * @param fallback A [FocusRequester] that is used when focus restoration fails to restore the
 *   initially focused item. For example, this might happen if the item is not available to be
 *   focused. The default value of [FocusRequester.Default] chooses the default focusable item.
 * @sample androidx.compose.ui.samples.FocusRestorerSample
 * @sample androidx.compose.ui.samples.FocusRestorerCustomFallbackSample
 */
public fun Modifier.focusRestorer(fallback: FocusRequester = Default): Modifier =
    this then FocusRestorerElement(fallback)

/**
 * Deprecated focusRestorer API. Use the version accepting [FocusRequester] instead of the lambda.
 * This method will be removed soon after submitting.
 */
@ExperimentalComposeUiApi
@Deprecated(
    "Use focusRestorer(FocusRequester) instead",
    ReplaceWith("this.focusRestorer(onRestoreFailed())"),
    DeprecationLevel.WARNING,
)
public fun Modifier.focusRestorer(onRestoreFailed: (() -> FocusRequester)?): Modifier =
    focusRestorer(fallback = onRestoreFailed?.invoke() ?: Default)

internal class FocusRestorerNode(var fallback: FocusRequester) :
    CompositionLocalConsumerModifierNode,
    FocusPropertiesModifierNode,
    FocusRequesterModifierNode,
    Modifier.Node() {
    @OptIn(ExperimentalComposeUiApi::class)
    private val onExit: FocusEnterExitScope.() -> Unit = {
        if (!ComposeUiFlags.isFocusRestorationEnabled) {
            saveFocusedChild()
        }
    }

    private val onEnter: FocusEnterExitScope.() -> Unit = {
        // Restoring the focused child involved calling requestFocus() and will automatically cancel
        // the current focus change. If restoration fails, we don't need to do anything for the
        // default case, where focus will enter this block. We have to handle the non-default case.
        if (!restoreFocusedChild() && fallback != Default) {
            if (fallback == Cancel) cancelFocusChange() else fallback.requestFocus()
        }
    }

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.onEnter = onEnter
        focusProperties.onExit = onExit
    }
}

private data class FocusRestorerElement(val fallback: FocusRequester) :
    ModifierNodeElement<FocusRestorerNode>() {
    override fun create() = FocusRestorerNode(fallback)

    override fun update(node: FocusRestorerNode) {
        node.fallback = fallback
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "focusRestorer"
        properties["fallback"] = fallback
    }
}
