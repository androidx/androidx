/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.ui.node

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyProvider
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.getOrNull

/**
 * A [Modifier.Node] that adds semantics key/value for use in testing, accessibility, and similar
 * use cases.
 *
 * This is the [androidx.compose.ui.Modifier.Node] equivalent of
 * [androidx.compose.ui.semantics.SemanticsModifier]
 */
public interface SemanticsModifierNode : DelegatableNode {
    /**
     * Clears the semantics of all the descendant nodes and sets new semantics.
     *
     * In the merged semantics tree, this clears the semantic information provided by the node's
     * descendants (but not those of the layout node itself, if any) In the unmerged tree, the
     * semantics node is marked with "[SemanticsConfiguration.isClearingSemantics]", but nothing is
     * actually cleared.
     *
     * Compose's default semantics provide baseline usability for screen-readers, but this can be
     * used to provide a more polished screen-reader experience: for example, clearing the semantics
     * of a group of tiny buttons, and setting equivalent actions on the card containing them.
     */
    @get:Suppress("GetterSetterNames")
    public val shouldClearDescendantSemantics: Boolean
        get() = false

    /**
     * Whether the semantic information provided by this node and its descendants should be treated
     * as one logical entity. Most commonly set on screen-reader-focusable items such as buttons or
     * form fields. In the merged semantics tree, all descendant nodes (except those themselves
     * marked [shouldMergeDescendantSemantics]) will disappear from the tree, and their properties
     * will get merged into the parent's configuration (using a merging algorithm that varies based
     * on the type of property -- for example, text properties will get concatenated, separated by
     * commas). In the unmerged semantics tree, the node is simply marked with
     * [SemanticsConfiguration.isMergingSemanticsOfDescendants].
     */
    @get:Suppress("GetterSetterNames")
    public val shouldMergeDescendantSemantics: Boolean
        get() = false

    /**
     * Whether this semantics modifier node should be taken into account when computing the layout
     * boundaries of the corresponding [SemanticsNode], which are used for accessibility and
     * testing. By default, all semantics modifier nodes affect semantics bounds.
     *
     * This property should be set to false if this node should be skipped when looking for a
     * semantics modifier node that will be used to determine the semantics bounds of the layout
     * node. For example, in a chain of
     * `Modifier.outerSemantics(..)`.padding(..).`innerSemantics(..)`, the `outerSemantics` modifier
     * should have [isImportantForBounds] set to false if the semantics and accessibility bounds for
     * the node should be determined by the bounds inside of the padding.
     */
    @get:Suppress("GetterSetterNames")
    public val isImportantForBounds: Boolean
        get() = true

    /**
     * Add semantics key/value pairs to the layout node, for use in testing, accessibility, etc.
     *
     * The [SemanticsPropertyReceiver] provides "key = value"-style setters for any
     * [SemanticsPropertyKey]. Additionally, chaining multiple semantics modifiers is also a
     * supported style.
     *
     * The resulting semantics produce two [SemanticsNode] trees:
     *
     * The "unmerged tree" rooted at [SemanticsOwner.unmergedRootSemanticsNode] has one
     * [SemanticsNode] per layout node which has any [SemanticsModifierNode] on it. This
     * [SemanticsNode] contains all the properties set in all the [SemanticsModifierNode]s on that
     * node.
     *
     * The "merged tree" rooted at [SemanticsOwner.rootSemanticsNode] has equal-or-fewer nodes: it
     * simplifies the structure based on [shouldMergeDescendantSemantics] and
     * [shouldClearDescendantSemantics]. For most purposes (especially accessibility, or the testing
     * of accessibility), the merged semantics tree should be used.
     *
     * Note: The implementation of [applySemantics] should be used to set semantic properties or
     * semantic actions. Don't call [applySemantics] from within [applySemantics]. It will result in
     * an infinite loop.
     */
    public fun SemanticsPropertyReceiver.applySemantics()
}

/**
 * Invalidate semantics associated with this node. This will reset the [SemanticsConfiguration]
 * associated with the layout node backing this modifier node, and will re-calculate it the next
 * time the [SemanticsConfiguration] is read.
 *
 * Semantics are automatically invalidated when backed by mutable state, or if the hierarchy is
 * recomposed. In these cases [SemanticsModifierNode.applySemantics] is called and the latest
 * semantics values are applied. However in cases where semantics properties are not backed by
 * mutable state objects, a change to the semantic property will not trigger
 * [SemanticsModifierNode.applySemantics]. This function can be used to manually invalidate
 * semantics to ensure that [SemanticsModifierNode.applySemantics] will be called the next time the
 * [SemanticsConfiguration] is read.
 */
public fun SemanticsModifierNode.invalidateSemantics(): Unit =
    requireLayoutNode().invalidateSemantics()

@OptIn(ExperimentalComposeUiHostApi::class)
internal val SemanticsPropertyProvider.useMinimumTouchTarget: Boolean
    get() = getOrNull(SemanticsActions.OnClick) != null

/** Returns bounds in root taking touch target size and clipping into consideration */
internal fun Modifier.Node.effectiveBoundsInRoot(
    useMinimumTouchTarget: Boolean,
    clipBounds: Boolean,
    clipToParentIfLargerThanMinTouchTarget: Boolean = false,
): Rect {
    if (!node.isAttached) {
        return Rect.Zero
    }
    if (!useMinimumTouchTarget) {
        return requireCoordinator(Nodes.Semantics).boundsInRoot(clipBounds)
    }

    return requireCoordinator(Nodes.Semantics)
        .touchBoundsInRoot(clipToParentIfLargerThanMinTouchTarget, clipBounds)
}

/** The boundaries of this layout inside the root. */
internal fun LayoutCoordinates.boundsInRoot(clipBounds: Boolean): Rect =
    findRootCoordinates().localBoundingBoxOf(this, clipBounds)
