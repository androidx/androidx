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

package androidx.compose.ui.focus

import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.MockOwner
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.unit.Constraints
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

class FocusOwnerImplTest {

    private var previousRejectFocusDuringDetachFlag: Boolean = false

    @OptIn(ExperimentalComposeUiApi::class)
    @Before
    fun setUp() {
        previousRejectFocusDuringDetachFlag = ComposeUiFlags.isRejectFocusDuringDetachEnabled
        ComposeUiFlags.isRejectFocusDuringDetachEnabled = true
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @After
    fun tearDown() {
        ComposeUiFlags.isRejectFocusDuringDetachEnabled = previousRejectFocusDuringDetachFlag
    }

    private fun Modifier.focusTargetNodeElement(node: FocusTargetNode): Modifier =
        this then
            object : ModifierNodeElement<FocusTargetNode>() {
                override fun create(): FocusTargetNode = node

                override fun update(node: FocusTargetNode) {}

                override fun hashCode(): Int = node.hashCode()

                override fun equals(other: Any?): Boolean = other === this
            }

    private fun Modifier.nodeElement(node: Modifier.Node): Modifier =
        this then
            object : ModifierNodeElement<Modifier.Node>() {
                override fun create(): Modifier.Node = node

                override fun update(node: Modifier.Node) {}

                override fun hashCode(): Int = node.hashCode()

                override fun equals(other: Any?): Boolean = other === this
            }

    private fun createFocusOwner(
        root: LayoutNode,
        onRequestOwnerFocus: () -> Boolean = { true },
        onClearOwnerFocus: () -> Unit = {},
        onEndApplyChangesListenerRegistered: (() -> Unit) -> Unit = {},
    ): Pair<MockOwner, FocusOwnerImpl> {
        val platformFocusOwner =
            object : PlatformFocusOwner {
                override fun requestOwnerFocus(
                    focusDirection: FocusDirection?,
                    previouslyFocusedRect: Rect?,
                ): Boolean = onRequestOwnerFocus()

                override fun clearOwnerFocus() {
                    onClearOwnerFocus()
                }

                override fun moveFocusInChildren(focusDirection: FocusDirection): Boolean = false

                override fun getEmbeddedViewFocusRect(): Rect? = null
            }
        lateinit var focusOwner: FocusOwnerImpl
        val owner =
            object : MockOwner(root = root) {
                override val focusOwner: FocusOwner
                    get() = focusOwner

                override fun registerOnEndApplyChangesListener(listener: () -> Unit) {
                    onEndApplyChangesListenerRegistered(listener)
                }
            }
        focusOwner = FocusOwnerImpl(platformFocusOwner, owner)
        return owner to focusOwner
    }

    @Test
    fun activeFocusTargetNode_previousDetached_passesNullPreviousToListeners() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val receivedEvents =
            mutableListOf<Pair<FocusTargetModifierNode?, FocusTargetModifierNode?>>()
        focusOwner.listeners +=
            object : FocusListener {
                override fun onFocusChanged(
                    previous: FocusTargetModifierNode?,
                    current: FocusTargetModifierNode?,
                ) {
                    receivedEvents += previous to current
                }
            }

        val firstNode = FocusTargetNode()
        val secondNode = FocusTargetNode()
        val firstLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(firstNode) }
        val secondLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(secondNode) }
        root.insertAt(0, firstLayoutNode)
        root.insertAt(1, secondLayoutNode)
        root.attach(owner)

        // Reproduce the detach window: between runDetachLifecycle() and markAsDetached(),
        // isAttached is still true, so if activeFocusTargetNode is assigned during that window
        // and markAsDetached() subsequently runs, the backing field retains a detached node.
        firstNode.runDetachLifecycle()
        focusOwner.activeFocusTargetNode = firstNode
        assertThat(receivedEvents).containsExactly(null to firstNode)
        receivedEvents.clear()

        firstNode.markAsDetached()
        assertThat(firstNode.isAttached).isFalse()

        // Assigning a new active node directly (without reading the getter first) must not pass
        // the detached node as `previous`.
        focusOwner.activeFocusTargetNode = secondNode
        assertThat(receivedEvents).containsExactly(null to secondNode)
    }

    @Test
    fun requestFocus_duringDetachWindow_isRejected() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val node = FocusTargetNode()
        val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        // After runDetachLifecycle() (onDetach) but before markAsDetached(), isAttached is still
        // true, yet the node is detaching and must not accept focus.
        node.runDetachLifecycle()
        assertThat(node.isAttached).isTrue()
        assertThat(node.requestFocus()).isFalse()
        assertThat(node.performRequestFocus()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()

        node.markAsDetached()
    }

    @Test
    fun requestFocus_onDetachingFocusGroup_doesNotGrantFocusToChild() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val groupNode = FocusTargetNode(focusability = Focusability.Never)
        val childNode = FocusTargetNode()
        val groupLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(groupNode) }
        val childLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(childNode) }
        groupLayoutNode.insertAt(0, childLayoutNode)
        root.insertAt(0, groupLayoutNode)
        root.attach(owner)

        // During LayoutNode.detach(), the parent's runDetachLifecycle() runs before its children
        // detach. A re-entrant requestFocus() on the detaching focus group (canFocus = false) must
        // not fall through to findChildCorrespondingToFocusEnter and grant focus to a child.
        groupNode.runDetachLifecycle()
        assertThat(groupNode.isAttached).isTrue()
        assertThat(childNode.isAttached).isTrue()
        assertThat(groupNode.requestFocus()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()

        childNode.runDetachLifecycle()
        childNode.markAsDetached()
        groupNode.markAsDetached()
    }

    @Test
    fun requestFocus_afterDetachAndMarkAsAttached_succeedsBeforeOnAttach() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val node = FocusTargetNode()
        val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        node.runDetachLifecycle()
        node.markAsDetached()

        // On reuse/reattach, markAsAttached() runs before head-side or child onAttach() callbacks,
        // which may call requestFocus() before FocusTargetNode.onAttach() runs.
        node.markAsAttached()
        assertThat(node.requestFocus()).isTrue()
        assertThat(focusOwner.activeFocusTargetNode).isSameInstanceAs(node)

        node.runAttachLifecycle()
        assertThat(focusOwner.activeFocusTargetNode).isSameInstanceAs(node)
    }

    @Test
    fun requestFocus_duringReset_isClearedAndRejectedBySubsequentDetach() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val node = FocusTargetNode()
        val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        assertThat(node.requestFocus()).isTrue()
        // onReset() can synchronously trigger an initial focus scenario (e.g. during in-place
        // ReusableContent reuse where the node will be reattached immediately after resetState()).
        node.reset()
        assertThat(node.requestFocus()).isTrue()
        assertThat(focusOwner.activeFocusTargetNode).isSameInstanceAs(node)

        // The immediately following detach lifecycle clears focus and rejects re-entry.
        node.runDetachLifecycle()
        assertThat(focusOwner.activeFocusTargetNode).isNull()
        assertThat(node.requestFocus()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()

        node.markAsDetached()
    }

    @Test
    fun activeFocusTargetNode_detachedThenReattached_doesNotResurrect() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val node = FocusTargetNode()
        val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        node.runDetachLifecycle()
        focusOwner.activeFocusTargetNode = node
        focusOwner.isFocusCaptured = true
        node.markAsDetached()

        // Clearing is lazy on read; normal focus paths reject detaching nodes up front so the
        // backing field is only populated here via direct assignment. Reading
        // activeFocusTargetNode clears the detached backing field and isFocusCaptured.
        assertThat(focusOwner.activeFocusTargetNode).isNull()
        assertThat(focusOwner.isFocusCaptured).isFalse()

        // Re-attaching the node must not resurrect it as activeFocusTargetNode.
        node.markAsAttached()
        node.runAttachLifecycle()
        assertThat(focusOwner.activeFocusTargetNode).isNull()
    }

    @Test
    fun lastLocalNode_skipsUnattachedDescendant() {
        val root = LayoutNode()
        val (owner, _) = createFocusOwner(root)
        val focusNode = FocusTargetNode()
        val attachedDescendant =
            object : Modifier.Node(), GlobalPositionAwareModifierNode {
                override fun onGloballyPositioned(coordinates: LayoutCoordinates) {}
            }
        val detachingDescendant =
            object : Modifier.Node(), GlobalPositionAwareModifierNode {
                override fun onGloballyPositioned(coordinates: LayoutCoordinates) {}
            }

        val layoutNode =
            LayoutNode().apply {
                modifier =
                    Modifier.focusTargetNodeElement(focusNode)
                        .nodeElement(attachedDescendant)
                        .nodeElement(detachingDescendant)
            }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        assertThat(focusNode.lastLocalNode(Nodes.GlobalPositionAware))
            .isSameInstanceAs(detachingDescendant)

        // Simulate the window in NodeChain.detachAndRemoveNode where markAsDetached() has flipped
        // isAttached = false on the tail-side descendant before removeNode() unlinks it.
        detachingDescendant.runDetachLifecycle()
        detachingDescendant.markAsDetached()
        assertThat(focusNode.lastLocalNode(Nodes.GlobalPositionAware))
            .isSameInstanceAs(attachedDescendant)
    }

    @Test
    fun saveAndRestoreFocusedChild_onDetachingNode_returnFalse() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val groupNode = FocusTargetNode(focusability = Focusability.Never)
        val childNode = FocusTargetNode()
        val groupLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(groupNode) }
        val childLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(childNode) }
        groupLayoutNode.insertAt(0, childLayoutNode)
        root.insertAt(0, groupLayoutNode)
        root.attach(owner)

        assertThat(childNode.requestFocus()).isTrue()
        assertThat(groupNode.saveFocusedChild()).isTrue()

        // Parent detaches before children: saveFocusedChild and restoreFocusedChild on the
        // detaching parent must return false and must not focus the not-yet-detached child.
        groupNode.runDetachLifecycle()
        assertThat(groupNode.saveFocusedChild()).isFalse()
        // Re-populate the hash cleared by onDetach() so the receiver guard in
        // restoreFocusedChild() is directly exercised.
        groupNode.previouslyFocusedChildHash = childLayoutNode.compositeKeyHash
        assertThat(groupNode.restoreFocusedChild()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isSameInstanceAs(childNode)

        focusOwner.clearFocus(force = true)
        assertThat(groupNode.restoreFocusedChild()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()

        childNode.runDetachLifecycle()
        childNode.markAsDetached()
        groupNode.markAsDetached()
    }

    @Test
    fun restoreFocusedChild_nonDetachingParentWithDetachingChild_returnsFalse() {
        val root = LayoutNode()
        val (owner, focusOwner) = createFocusOwner(root)
        val groupNode = FocusTargetNode(focusability = Focusability.Never)
        val childNode = FocusTargetNode()
        val groupLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(groupNode) }
        val childLayoutNode =
            LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(childNode) }
        groupLayoutNode.insertAt(0, childLayoutNode)
        root.insertAt(0, groupLayoutNode)
        root.attach(owner)

        assertThat(childNode.requestFocus()).isTrue()
        assertThat(groupNode.saveFocusedChild()).isTrue()

        // Child is in its detach window while the parent remains attached and non-detaching.
        childNode.runDetachLifecycle()
        assertThat(childNode.isAttached).isTrue()
        assertThat(groupNode.previouslyFocusedChildHash).isEqualTo(childLayoutNode.compositeKeyHash)
        assertThat(groupNode.restoreFocusedChild()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()

        childNode.markAsDetached()
    }

    @Test
    fun performRequestFocus_detachedDuringRequestOwnerFocus_isRejected() {
        val root = LayoutNode()
        val node = FocusTargetNode()
        var clearOwnerFocusCount = 0
        val endApplyChangesListeners = mutableListOf<() -> Unit>()
        val (owner, focusOwner) =
            createFocusOwner(
                root = root,
                onRequestOwnerFocus = {
                    node.runDetachLifecycle()
                    node.markAsDetached()
                    true
                },
                onClearOwnerFocus = { clearOwnerFocusCount++ },
                onEndApplyChangesListenerRegistered = { endApplyChangesListeners += it },
            )
        val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        assertThat(node.performRequestFocus()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()
        assertThat(endApplyChangesListeners).hasSize(1)
        endApplyChangesListeners.single().invoke()
        assertThat(clearOwnerFocusCount).isEqualTo(1)
    }

    @Test
    fun performRequestFocus_detachedDuringFetchFocusProperties_isRejected() {
        val root = LayoutNode()
        val node = FocusTargetNode()
        var clearOwnerFocusCount = 0
        var detachOnApplyProperties = false
        val endApplyChangesListeners = mutableListOf<() -> Unit>()
        val (owner, focusOwner) =
            createFocusOwner(
                root = root,
                onClearOwnerFocus = { clearOwnerFocusCount++ },
                onEndApplyChangesListenerRegistered = { endApplyChangesListeners += it },
            )
        val detachingPropertiesNode =
            object : Modifier.Node(), FocusPropertiesModifierNode {
                override fun applyFocusProperties(focusProperties: FocusProperties) {
                    if (detachOnApplyProperties) {
                        node.runDetachLifecycle()
                        node.markAsDetached()
                    }
                }
            }
        val layoutNode =
            LayoutNode().apply {
                modifier =
                    Modifier.nodeElement(detachingPropertiesNode).focusTargetNodeElement(node)
            }
        root.insertAt(0, layoutNode)
        root.attach(owner)

        detachOnApplyProperties = true
        assertThat(node.performRequestFocus()).isFalse()
        assertThat(focusOwner.activeFocusTargetNode).isNull()
        assertThat(endApplyChangesListeners).hasSize(1)
        endApplyChangesListeners.single().invoke()
        assertThat(clearOwnerFocusCount).isEqualTo(1)
    }

    @Test
    fun isEligibleForFocusSearch_duringDetachWindow_isFalse() {
        val fixedSizeMeasurePolicy = MeasurePolicy { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { it.place(0, 0) }
            }
        }
        val root = LayoutNode().apply { measurePolicy = fixedSizeMeasurePolicy }
        val (owner, _) = createFocusOwner(root)
        val node = FocusTargetNode()
        val layoutNode =
            LayoutNode().apply {
                measurePolicy = fixedSizeMeasurePolicy
                modifier = Modifier.focusTargetNodeElement(node)
            }
        root.insertAt(0, layoutNode)
        root.attach(owner)
        root.remeasure(Constraints.fixed(10, 10))
        root.place(0, 0)

        assertThat(node.isEligibleForFocusSearch).isTrue()

        node.runDetachLifecycle()
        assertThat(node.isAttached).isTrue()
        assertThat(node.isEligibleForFocusSearch).isFalse()

        node.markAsDetached()
    }

    @Test
    fun twoDimensionalFocusSearch_skipsDetachingChild() {
        val fixedSizeMeasurePolicy = MeasurePolicy { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEach { it.place(0, 0) }
            }
        }
        val root = LayoutNode().apply { measurePolicy = fixedSizeMeasurePolicy }
        val (owner, _) = createFocusOwner(root)
        val groupNode = FocusTargetNode(focusability = Focusability.Never)
        val childNode = FocusTargetNode()
        val groupLayoutNode =
            LayoutNode().apply {
                measurePolicy = fixedSizeMeasurePolicy
                modifier = Modifier.focusTargetNodeElement(groupNode)
            }
        val childLayoutNode =
            LayoutNode().apply {
                measurePolicy = fixedSizeMeasurePolicy
                modifier = Modifier.focusTargetNodeElement(childNode)
            }
        groupLayoutNode.insertAt(0, childLayoutNode)
        root.insertAt(0, groupLayoutNode)
        root.attach(owner)
        root.remeasure(Constraints.fixed(10, 10))
        root.place(0, 0)

        val previouslyFocusedRect = Rect(-20f, 0f, -10f, 10f)
        val foundBeforeDetach = mutableListOf<FocusTargetNode>()
        assertThat(
                groupNode.twoDimensionalFocusSearch(
                    direction = FocusDirection.Right,
                    previouslyFocusedRect = null,
                ) {
                    foundBeforeDetach += it
                    true
                }
            )
            .isTrue()
        assertThat(
                groupNode.twoDimensionalFocusSearch(
                    direction = FocusDirection.Right,
                    previouslyFocusedRect = previouslyFocusedRect,
                ) {
                    foundBeforeDetach += it
                    true
                }
            )
            .isTrue()
        assertThat(foundBeforeDetach).containsExactly(childNode, childNode)

        // While childNode is in its detach window, both collectAccessibleChildren (null rect) and
        // searchChildren (non-null rect) must skip it.
        childNode.runDetachLifecycle()
        assertThat(childNode.isAttached).isTrue()
        val foundDuringDetach = mutableListOf<FocusTargetNode>()
        assertThat(
                groupNode.twoDimensionalFocusSearch(
                    direction = FocusDirection.Right,
                    previouslyFocusedRect = null,
                ) {
                    foundDuringDetach += it
                    true
                }
            )
            .isFalse()
        assertThat(
                groupNode.twoDimensionalFocusSearch(
                    direction = FocusDirection.Right,
                    previouslyFocusedRect = previouslyFocusedRect,
                ) {
                    foundDuringDetach += it
                    true
                }
            )
            .isFalse()
        assertThat(foundDuringDetach).isEmpty()

        childNode.markAsDetached()
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun requestFocus_duringDetachWindow_flagDisabled_preservesLegacyBehavior() {
        val previousFlag = ComposeUiFlags.isRejectFocusDuringDetachEnabled
        ComposeUiFlags.isRejectFocusDuringDetachEnabled = false
        try {
            val root = LayoutNode()
            val (owner, focusOwner) = createFocusOwner(root)
            val node = FocusTargetNode()
            val layoutNode = LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(node) }
            root.insertAt(0, layoutNode)
            root.attach(owner)

            node.runDetachLifecycle()
            assertThat(node.isAttached).isTrue()
            assertThat(node.requestFocus()).isTrue()
            assertThat(focusOwner.activeFocusTargetNode).isSameInstanceAs(node)

            node.markAsDetached()
        } finally {
            ComposeUiFlags.isRejectFocusDuringDetachEnabled = previousFlag
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun activeFocusTargetNode_flagDisabled_preservesLegacyBehavior() {
        val previousFlag = ComposeUiFlags.isRejectFocusDuringDetachEnabled
        ComposeUiFlags.isRejectFocusDuringDetachEnabled = false
        try {
            val root = LayoutNode()
            val (owner, focusOwner) = createFocusOwner(root)
            val receivedEvents =
                mutableListOf<Pair<FocusTargetModifierNode?, FocusTargetModifierNode?>>()
            focusOwner.listeners +=
                object : FocusListener {
                    override fun onFocusChanged(
                        previous: FocusTargetModifierNode?,
                        current: FocusTargetModifierNode?,
                    ) {
                        receivedEvents += previous to current
                    }
                }

            val firstNode = FocusTargetNode()
            val secondNode = FocusTargetNode()
            val firstLayoutNode =
                LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(firstNode) }
            val secondLayoutNode =
                LayoutNode().apply { modifier = Modifier.focusTargetNodeElement(secondNode) }
            root.insertAt(0, firstLayoutNode)
            root.insertAt(1, secondLayoutNode)
            root.attach(owner)

            firstNode.runDetachLifecycle()
            focusOwner.activeFocusTargetNode = firstNode
            focusOwner.isFocusCaptured = true
            receivedEvents.clear()
            firstNode.markAsDetached()

            // With the flag disabled, reading activeFocusTargetNode returns null for a detached
            // node without clearing the backing field or isFocusCaptured.
            assertThat(focusOwner.activeFocusTargetNode).isNull()
            assertThat(focusOwner.isFocusCaptured).isTrue()

            // The setter reads the raw backing field and passes the detached node as `previous`.
            focusOwner.activeFocusTargetNode = secondNode
            assertThat(receivedEvents).containsExactly(firstNode to secondNode)
        } finally {
            ComposeUiFlags.isRejectFocusDuringDetachEnabled = previousFlag
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun lastLocalNode_flagDisabled_preservesLegacyBehavior() {
        val previousFlag = ComposeUiFlags.isRejectFocusDuringDetachEnabled
        ComposeUiFlags.isRejectFocusDuringDetachEnabled = false
        try {
            val root = LayoutNode()
            val (owner, _) = createFocusOwner(root)
            val focusNode = FocusTargetNode()
            val attachedDescendant =
                object : Modifier.Node(), GlobalPositionAwareModifierNode {
                    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {}
                }
            val detachingDescendant =
                object : Modifier.Node(), GlobalPositionAwareModifierNode {
                    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {}
                }
            val layoutNode =
                LayoutNode().apply {
                    modifier =
                        Modifier.focusTargetNodeElement(focusNode)
                            .nodeElement(attachedDescendant)
                            .nodeElement(detachingDescendant)
                }
            root.insertAt(0, layoutNode)
            root.attach(owner)

            detachingDescendant.runDetachLifecycle()
            detachingDescendant.markAsDetached()
            assertThat(focusNode.lastLocalNode(Nodes.GlobalPositionAware))
                .isSameInstanceAs(detachingDescendant)
        } finally {
            ComposeUiFlags.isRejectFocusDuringDetachEnabled = previousFlag
        }
    }
}
