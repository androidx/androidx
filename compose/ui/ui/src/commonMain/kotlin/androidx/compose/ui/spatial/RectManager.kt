/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.spatial

import androidx.annotation.VisibleForTesting
import androidx.collection.IntObjectMap
import androidx.collection.MutableObjectList
import androidx.collection.intObjectMapOf
import androidx.collection.mutableObjectListOf
import androidx.compose.ui.currentTimeMillis
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.geometry.MutableRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.isIdentity
import androidx.compose.ui.internal.requirePrecondition
import androidx.compose.ui.isInUserInteractionDisabledSubtree
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatableNode.RegistrationHandle
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.NodeCoordinator
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.requireCoordinator
import androidx.compose.ui.node.requireLayoutNode
import androidx.compose.ui.node.requireOwner
import androidx.compose.ui.node.requireSemanticsInfo
import androidx.compose.ui.postDelayed
import androidx.compose.ui.removePost
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.trace
import kotlin.math.max

internal class RectManager(
    /** [LayoutNode.semanticsId] to [LayoutNode] mapping, maintained by Owner. */
    private val layoutNodes: IntObjectMap<LayoutNode> = intObjectMapOf(),
    private val executeDelayed: ExecuteDelayed = ExecuteDelayUsingPostAndRemove,
) {
    val rects: RectList = RectList()

    @VisibleForTesting internal val throttledCallbacks = ThrottledCallbacks()
    // Only used by the RectListDebugger, so it is only allocated when a callback is registered.
    private var callbacks: MutableObjectList<() -> Unit>? = null
    private var isDirty = false
    private var isScreenOrWindowDirty = false
    private var isFragmented = false
    private var dispatchToken: Any? = null
    private var scheduledDispatchDeadline: Long = -1
    // Whether a dispatch was already requested since the last dispatchCallbacks() or
    // removeScheduledCallback(). Many nodes get invalidated per frame, and only the first one
    // needs to schedule the dispatch.
    private var isDispatchRequested = false
    private val dispatchLambda = {
        dispatchToken = null
        trace("OnPositionedDispatch") { dispatchCallbacks() }
    }

    fun invalidate() {
        isDirty = true
    }

    fun updateOffsets(
        screenOffset: IntOffset,
        windowOffset: IntOffset,
        viewToWindowMatrix: Matrix,
        windowWidth: Int,
        windowHeight: Int,
    ) {
        val analysis = viewToWindowMatrix.analyzeComponents()
        isScreenOrWindowDirty =
            throttledCallbacks.updateOffsets(
                screenOffset,
                windowOffset,
                if (analysis.hasNonTranslationComponents) viewToWindowMatrix else null,
                windowWidth,
                windowHeight,
            ) || isScreenOrWindowDirty
    }

    fun resetOffsets() {
        isScreenOrWindowDirty =
            throttledCallbacks.updateOffsets(
                screen = IntOffset.Zero,
                window = IntOffset.Zero,
                matrix = null,
                windowWidth = 0,
                windowHeight = 0,
            )
    }

    // TODO: we need to make sure these are dispatched after draw if needed
    fun dispatchCallbacks() {
        // on every invalidation we schedule callback, and then in some cases we call this function
        // manually in the end of the frame, which means that the callback is not needed anymore
        removeScheduledCallback()

        val currentTime = currentTimeMillis()

        // For ThrottledCallbacks on global changes we need to make sure they are all called for any
        // change
        val isDispatchGlobalCallbacks = isDirty || isScreenOrWindowDirty

        if (isDirty) {
            isDirty = false
            callbacks?.forEach { it() }
            // If isScreenOrWindowDirty is also true, skip firing updated rects here; the
            // isScreenOrWindowDirty block below will iterate all rects with callbacks in a single
            // RectList pass (updating their stored rect coordinates and firing with the new
            // screen/window offsets), avoiding a second pass over RectList and preventing
            // double-firing in the same dispatchCallbacks() call.
            if (isScreenOrWindowDirty) {
                rects.clearUpdated()
            } else {
                rects.consumeUpdatedRects { id, topLeft, bottomRight ->
                    throttledCallbacks.fireOnUpdatedRect(id, topLeft, bottomRight, currentTime)
                }
            }
        }
        if (isScreenOrWindowDirty) {
            isScreenOrWindowDirty = false
            // Iterate via RectList (rather than rectChangedMap) so callbacks always fire in
            // deterministic hierarchy/placement order, and pass each rect's current topLeft and
            // bottomRight from RectList so any rect changes from this pass are included.
            rects.forEachRectWithCallbacks { id, topLeft, bottomRight ->
                throttledCallbacks.fireOnUpdatedRect(id, topLeft, bottomRight, currentTime)
            }
        }
        // rects updated by the callbacks, or not consumed because this is a re-entrant dispatch,
        // are dispatched next time. a re-entrant dispatch removed the scheduled dispatch, so
        // schedule it again.
        if (rects.hasPendingUpdates) {
            isDirty = true
            requestDispatch()
        }
        if (isDispatchGlobalCallbacks) {
            throttledCallbacks.fireGlobalChangeEntries(currentTime)
        }
        // The hierarchy is "settled" in terms of nodes being added/removed for this frame
        // This makes it a reasonable time to "defragment" the RectList data structure. This
        // will keep operations on this data structure efficient over time. This is a fairly
        // cheap operation to run, so we just do it every time
        if (isFragmented && !rects.isConsumingUpdates) {
            isFragmented = false
            // TODO: if we want to take advantage of the "generation", we will be motivated to
            //  call this less often. Alternatively we could track the number of remove() calls
            //  we have made and only call defragment once it exceeds a certain percentage of
            //  the overall list.
            rects.defragment()
        }
        // this gets called frequently, but we might need to schedule it more often to ensure that
        // debounced callbacks get fired
        throttledCallbacks.triggerDebounced(currentTime)
        if (throttledCallbacks.minDebounceDeadline > 0) {
            scheduleDebounceCallback(ensureSomethingScheduled = true)
        }
    }

    fun scheduleDebounceCallback(ensureSomethingScheduled: Boolean) {
        val canExitEarly = !ensureSomethingScheduled || dispatchToken != null
        val nextDeadline = throttledCallbacks.minDebounceDeadline
        if (nextDeadline < 0 && canExitEarly) {
            return
        }
        val currentScheduledDeadline = scheduledDispatchDeadline
        if (currentScheduledDeadline == nextDeadline && canExitEarly) {
            return
        }
        dispatchToken?.let { executeDelayed.removeDelayedExecution(it) }
        val currentTime = currentTimeMillis()
        val nextFrameIsh = currentTime + 16
        val deadline = max(nextDeadline, nextFrameIsh)
        scheduledDispatchDeadline = deadline
        val delay = deadline - currentTime
        dispatchToken = executeDelayed.executeDelayed(delay, dispatchLambda)
    }

    fun removeScheduledCallback() {
        isDispatchRequested = false
        dispatchToken?.let {
            executeDelayed.removeDelayedExecution(it)
            dispatchToken = null
        }
    }

    /**
     * Makes sure a [dispatchCallbacks] is scheduled after a rect or callback got invalidated. Only
     * the first call after a dispatch schedules it.
     */
    private fun requestDispatch() {
        if (!isDispatchRequested) {
            scheduleDebounceCallback(ensureSomethingScheduled = true)
            isDispatchRequested = true
        }
    }

    fun registerOnChangedCallback(callback: () -> Unit): Any? {
        val callbacks = callbacks ?: mutableObjectListOf<() -> Unit>().also { callbacks = it }
        callbacks.add(callback)
        return callback
    }

    fun registerOnRectChangedCallback(
        id: Int,
        throttleMillis: Long,
        debounceMillis: Long,
        node: DelegatableNode,
        callback: (RelativeLayoutBounds) -> Unit,
    ): RegistrationHandle {
        return throttledCallbacks
            .registerOnRectChanged(id, throttleMillis, debounceMillis, node, callback)
            .also {
                val layoutNode = node.node.requireLayoutNode()
                if (layoutNode.inRectList()) {
                    rects.updateHasCallbacksAt(layoutNode.indexInRectList(), true)
                }
                invalidate()
                requestDispatch()
            }
    }

    fun registerOnGlobalLayoutCallback(
        id: Int,
        throttleMillis: Long,
        debounceMillis: Long,
        node: DelegatableNode,
        callback: (RelativeLayoutBounds) -> Unit,
    ): RegistrationHandle {
        return throttledCallbacks.registerOnGlobalChange(
            id = id,
            throttleMillis = throttleMillis,
            debounceMillis = debounceMillis,
            node = node,
            callback = callback,
        )
    }

    fun unregisterOnChangedCallback(token: Any?) {
        @Suppress("UNCHECKED_CAST")
        token as? (() -> Unit) ?: return
        callbacks?.remove(token)
    }

    fun invalidateCallbacksFor(layoutNode: LayoutNode) {
        if (layoutNode.inRectList()) {
            isDirty = true
            val index = layoutNode.indexInRectList()
            rects.markUpdatedAt(index)
        }
        requestDispatch()
    }

    fun updateFlagsFor(layoutNode: LayoutNode, focusable: Boolean, gesturable: Boolean) {
        if (layoutNode.isAttached && layoutNode.inRectList()) {
            rects.updateFlagsAt(
                index = layoutNode.indexInRectList(),
                focusable = focusable,
                gesturable = gesturable,
            )
        }
    }

    fun recalculateRectIfDirty(layoutNode: LayoutNode) {
        // no need to update the positions on not placed items, as technically not placed items
        // doesn't have a position. they will get the correct position once they became placed.
        if (!layoutNode.isPlaced || !layoutNode.rectInParentDirty) return
        // Our goal here is to get the right "root" coordinates for every layout. We can use
        // LayoutCoordinates.localToRoot to calculate this somewhat readily, however this
        // function is getting called with a very high frequency and so it is important that
        // extracting these coordinates remains relatively cheap to limit the overhead of this
        // tracking. The LayoutCoordinates will traverse up the entire "spine" of the hierarchy,
        // so as we do this calculation for many nodes, we would be making many redundant
        // calculations. In order to optimize it, we only re-calculate when offset from
        // parent changes and add it to the already stored in the rect list parent offset.
        val parent = layoutNode.parent
        val parentOuterInnerOffset =
            if (parent != null && !parent.hasPositionalLayerTransformationsInOffsetFromRoot) {
                if (parent.outerToInnerOffsetDirty) {
                    parent.outerToInnerOffsetDirty = false
                    parent.outerToInnerOffset = parent.outerToInnerOffset()
                }
                parent.outerToInnerOffset
            } else if (parent == null) {
                IntOffset.Zero
            } else {
                // parent has layer transformations
                IntOffset.Max
            }
        val outer = layoutNode.outerCoordinator
        if (parentOuterInnerOffset.isSet && !outer.hasPositionalLayerTransformations()) {
            if (!layoutNode.hasPositionalLayerTransformationsInOffsetFromRoot) {
                val offsetFromParent = parentOuterInnerOffset + outer.position

                val delegate = layoutNode.measurePassDelegate
                val width = delegate.measuredWidth
                val height = delegate.measuredHeight

                if (layoutNode.inRectList()) {
                    val index = layoutNode.indexInRectList()
                    if (parent != null) {
                        rects.moveBasedOnParentOffset(
                            index = index,
                            parentIndex = parent.indexInRectList(),
                            offsetFromParentX = offsetFromParent.x,
                            offsetFromParentY = offsetFromParent.y,
                            width = width,
                            height = height,
                        )
                    } else {
                        rects.moveAt(
                            index = layoutNode.indexInRectList(),
                            l = offsetFromParent.x,
                            t = offsetFromParent.y,
                            r = offsetFromParent.x + width,
                            b = offsetFromParent.y + height,
                        )
                    }
                } else {
                    val semanticsId = layoutNode.semanticsId
                    val focusable = layoutNode.nodes.has(Nodes.FocusTarget)
                    val gesturable = layoutNode.nodes.has(Nodes.PointerInput)
                    val hasCallbacks = throttledCallbacks.rectChangedMap.containsKey(semanticsId)

                    if (parent != null) {
                        layoutNode.rectListIndex =
                            rects.insertBasedOnParentOffset(
                                value = semanticsId,
                                parentId = parent.semanticsId,
                                parentIndex = parent.indexInRectList(),
                                offsetFromParentX = offsetFromParent.x,
                                offsetFromParentY = offsetFromParent.y,
                                width = width,
                                height = height,
                                focusable = focusable,
                                gesturable = gesturable,
                                hasCallbacks = hasCallbacks,
                            )
                    } else {
                        // inserting the root, which has no parent.
                        // when parent is null offsetFromParent is just the outer coordinator
                        // offset.
                        layoutNode.rectListIndex =
                            rects.insert(
                                value = semanticsId,
                                l = offsetFromParent.x,
                                t = offsetFromParent.y,
                                r = offsetFromParent.x + width,
                                b = offsetFromParent.y + height,
                                focusable = focusable,
                                gesturable = gesturable,
                                hasCallbacks = hasCallbacks,
                                parentId = -1,
                                parentIndex = NotFound,
                            )
                    }
                }
            } else {
                // even if we don't have layer transformations anymore, we had it previously
                // and the whole subtree was calculated with that. we need to recalculate the
                // rects for the subtree. after that next moves will be handled more efficiently
                insertOrUpdateTransformedNodeSubhierarchy(layoutNode)

                // this will recursively reset [hasPositionalLayerTransformationsInOffsetFromRoot]
                // to false if this specific node was the only reason the whole subtree were having
                // a layer transformation, and this transformation was removed.
                // [insertOrUpdateTransformedNodeSubhierarchy] is doing opposite, it is setting
                // [hasPositionalLayerTransformationsInOffsetFromRoot] to true for the subtree
                layoutNode.resetHasPositionalLayerTransformationsForSubtreeIfNeeded()
            }
        } else {
            // If unset is returned then that means there is a rotation/skew/scale
            insertOrUpdateTransformedNodeSubhierarchy(layoutNode)
        }
        layoutNode.rectInParentDirty = false
        invalidate()
        requestDispatch()
    }

    fun getOffsetFromRectListFor(layoutNode: LayoutNode): IntOffset =
        if (layoutNode.inRectList()) {
            val topLeft = rects.getTopLeftAt(layoutNode.indexInRectList())
            IntOffset(unpackX(topLeft), unpackY(topLeft))
        } else {
            IntOffset.Max
        }

    private fun LayoutNode.resetHasPositionalLayerTransformationsForSubtreeIfNeeded() {
        if (
            hasPositionalLayerTransformationsInOffsetFromRoot &&
                !outerCoordinator.hasPositionalLayerTransformations()
        ) {
            hasPositionalLayerTransformationsInOffsetFromRoot = false
            if (outerToInnerOffsetDirty) {
                val it = outerToInnerOffset()
                outerToInnerOffset = it
                outerToInnerOffsetDirty = false
            }
            if (outerToInnerOffset != IntOffset.Max) {
                forEachChild { it.resetHasPositionalLayerTransformationsForSubtreeIfNeeded() }
            }
        }
    }

    private fun insertOrUpdateTransformedNodeSubhierarchy(layoutNode: LayoutNode) {
        insertOrUpdateTransformedNode(layoutNode)
        layoutNode.forEachChild {
            if (it.isPlaced) {
                insertOrUpdateTransformedNodeSubhierarchy(it)
            }
        }
    }

    private val cachedRect = MutableRect(0f, 0f, 0f, 0f)

    private fun insertOrUpdateTransformedNode(layoutNode: LayoutNode) {
        layoutNode.hasPositionalLayerTransformationsInOffsetFromRoot = true

        val coord = layoutNode.outerCoordinator
        val delegate = layoutNode.measurePassDelegate
        val width = delegate.measuredWidth
        val height = delegate.measuredHeight
        val rect = cachedRect

        rect.set(0f, 0f, width.toFloat(), height.toFloat())

        coord.boundingRectInRoot(rect)

        val l = rect.left.toInt()
        val t = rect.top.toInt()
        val r = rect.right.toInt()
        val b = rect.bottom.toInt()
        val id = layoutNode.semanticsId

        if (layoutNode.inRectList()) {
            rects.updateAt(layoutNode.indexInRectList(), l, t, r, b)
        } else {
            val parent = layoutNode.parent
            layoutNode.rectListIndex =
                rects.insert(
                    value = id,
                    l = l,
                    t = t,
                    r = r,
                    b = b,
                    parentId = parent?.semanticsId ?: -1,
                    parentIndex = parent?.indexInRectList() ?: NotFound,
                    focusable = layoutNode.nodes.has(Nodes.FocusTarget),
                    gesturable = layoutNode.nodes.has(Nodes.PointerInput),
                    hasCallbacks = throttledCallbacks.rectChangedMap.containsKey(id),
                )
        }
        layoutNode.rectInParentDirty = false
        invalidate()
    }

    private fun NodeCoordinator.boundingRectInRoot(rect: MutableRect) {
        var coordinator: NodeCoordinator? = this
        while (coordinator != null) {
            val layoutNode = coordinator.layoutNode
            if (
                coordinator === layoutNode.outerCoordinator &&
                    !layoutNode.hasPositionalLayerTransformationsInOffsetFromRoot
            ) {
                val offset = getOffsetFromRectListFor(layoutNode)
                if (offset != IntOffset.Max) {
                    rect.translate(offset.toOffset())
                    return
                }
            }

            val layer = coordinator.layer
            if (layer != null) {
                val matrix = layer.underlyingMatrix
                if (!matrix.isIdentity()) {
                    matrix.map(rect)
                }
            }
            rect.translate(coordinator.position.toOffset())
            coordinator = coordinator.wrappedBy
        }
    }

    private fun NodeCoordinator.hasPositionalLayerTransformations() =
        layer?.underlyingMatrix?.isIdentity() == false

    /**
     * @return combined offset for all coordinators not including the outer one. it can also return
     *   [IntOffset.Max], if there are layer transformations.
     */
    private fun LayoutNode.outerToInnerOffset(): IntOffset {
        val terminator = outerCoordinator
        var position = IntOffset.Zero
        var coordinator: NodeCoordinator? = innerCoordinator
        while (coordinator != null) {
            if (coordinator === terminator) break
            if (coordinator.hasPositionalLayerTransformations()) {
                return IntOffset.Max
            }
            position += coordinator.position
            coordinator = coordinator.wrappedBy
        }
        return position
    }

    fun remove(layoutNode: LayoutNode) {
        if (layoutNode.inRectList()) {
            rects.removeAt(layoutNode.indexInRectList())
            layoutNode.rectListIndex = NotFound
            layoutNode.rectInParentDirty = true
            layoutNode.outerToInnerOffsetDirty = true
            invalidate()
            isFragmented = true
        }
    }

    inline fun withRect(id: Int, block: (Int, Int, Int, Int) -> Unit) {
        val cachedNode = layoutNodes[id]
        if (cachedNode?.inRectList() != true) {
            return
        }
        rects.withRectAt(cachedNode.indexInRectList(), block)
    }

    inline fun withCoordinatorRect(
        layoutNode: LayoutNode,
        coordinator: NodeCoordinator,
        block: (Int, Int, Int, Int) -> Unit,
    ) {
        if (!layoutNode.inRectList()) return
        if (coordinator === layoutNode.outerCoordinator) {
            rects.withRectAt(layoutNode.indexInRectList(), block)
        } else {
            val rect = coordinatorRectInRoot(coordinator)
            block(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    internal fun coordinatorRectInRoot(coordinator: NodeCoordinator): MutableRect {
        val rect = cachedRect
        val size = coordinator.size
        rect.set(0f, 0f, size.width.toFloat(), size.height.toFloat())
        coordinator.boundingRectInRoot(rect)
        return rect
    }

    /**
     * For occlusion calculation, returns whether the [LayoutNode] corresponding to [targetId] is
     * drawn first compared to the [LayoutNode] corresponding to [otherId].
     *
     * @return true when the target will be drawn first, false for everything else, including when
     *   either is an ancestor of the other.
     */
    internal fun isTargetDrawnFirst(targetId: Int, otherId: Int): Boolean {
        var nodeA = layoutNodes[targetId] ?: return false
        var nodeB = layoutNodes[otherId] ?: return false

        if (nodeA.depth == 0 || nodeB.depth == 0) {
            // Fail early when either is Root
            return false
        }

        while (nodeA.depth > nodeB.depth) {
            nodeA = nodeA.parent ?: return false // Early check avoids these null parent cases
        }

        if (nodeA === nodeB) {
            // Node B was parent of Node A
            return false
        }

        while (nodeB.depth > nodeA.depth) {
            nodeB = nodeB.parent ?: return false
        }

        if (nodeA === nodeB) {
            // Node A was parent of Node B
            return false
        }

        // Keep track of the branching parent for both nodes, the draw order of these decide how
        // [targetId] and [otherId] compare.
        var lastParentA: LayoutNode = nodeA
        var lastParentB: LayoutNode = nodeB

        while (nodeA !== nodeB) {
            lastParentA = nodeA
            lastParentB = nodeB
            // Null parent means we went past the root without finding common ancestor, shouldn't
            // happen but we only return true when we know the target is drawn first
            nodeA = nodeA.parent ?: return false
            nodeB = nodeB.parent ?: return false
        }

        // Lower zIndex is drawn first, otherwise lower placeOrder decides draw order
        if (lastParentA.measurePassDelegate.zIndex == lastParentB.measurePassDelegate.zIndex) {
            return lastParentA.placeOrder < lastParentB.placeOrder
        } else {
            return lastParentA.measurePassDelegate.zIndex < lastParentB.measurePassDelegate.zIndex
        }
    }

    /**
     * Traverses the [RectList] to find the most suitable focusable node matching the given rect
     * ([left], [top], [right], [bottom]).
     *
     * Returns the best candidate node that:
     * - Is focusable
     * - Is not currently focused
     * - Is a descendant of the container ([containerId])
     * - Intersects with the given rect ([left], [top], [right], [bottom])
     * - Appears as high as possible in the node hierarchy
     *
     * Returns `null` if:
     * - No matching focusable node is found, or
     * - The given rect intersects a node that is already focused (regardless of its position in the
     *   hierarchy)
     *
     * **Note:** If there are multiple focusable modifier nodes inside the given container node,
     * only the first one in the chain will have an effect. Subsequent focusable modifiers will be
     * ignored.
     *
     * @param containerId the container layout node semantic id that we want to restrict our search
     *   to.
     * @return The most relevant focusable node, or `null` if none is applicable.
     */
    internal fun findFocusableNodeFromRect(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        containerId: Int,
    ): FocusTargetModifierNode? {
        val container = layoutNodes[containerId] ?: return null
        if (container.isInUserInteractionDisabledSubtree()) return null
        val currentlyFocusedId =
            container
                .requireOwner()
                .focusOwner
                .activeFocusTargetNode
                ?.requireSemanticsInfo()
                ?.semanticsId ?: -1

        var bestTarget: FocusTargetModifierNode? = null
        var bestDepth = Int.MAX_VALUE

        rects.forEachFocusableIntersection(left, top, right, bottom) { semanticsId ->
            val node = layoutNodes[semanticsId]
            if (node != null) {
                // If we are still intersecting the currently focused node, do not change focus.
                if (currentlyFocusedId == semanticsId && currentlyFocusedId != -1) return null
                // We want to find the "highest" focusable node that intersects, which means the
                // smallest depth. We also want to constrain the results to only those which are
                // inside of the container.
                if (
                    node.depth < bestDepth &&
                        node.isDescendantOf(container) &&
                        !node.isInUserInteractionDisabledSubtree()
                ) {
                    val target = node.nodes.head(Nodes.FocusTarget)
                    if (target != null && target.intersects(left, top, right, bottom)) {
                        bestTarget = target
                        bestDepth = node.depth
                    }
                }
            }
        }

        return bestTarget
    }

    /**
     * The boundaries of a Modifier.Node may differ from those of its LayoutNode (e.g., due to
     * modifiers like `offset()` or `padding()`).
     *
     * This method checks whether the actual global coordinates of the Modifier.Node intersect with
     * the given rectangle.
     *
     * @return `true` if the Modifier.Node intersects the given coordinates, or if it shares
     *   coordinates with its LayoutNode.
     */
    internal fun DelegatableNode.intersects(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val coordinator = requireCoordinator(Nodes.FocusTarget)
        val layout = coordinator.layoutNode

        // The LayoutNode's intersection has already been checked earlier.
        // If this ModifierNode uses the same coordinator, we can skip it.
        if (coordinator == layout.outerCoordinator) {
            return true
        }

        // Get the local position of the modifier node (relative to its LayoutNode).
        val localTopLeft = layout.outerCoordinator.localPositionOf(coordinator)
        // Convert the local position to global (relative to the root).
        val topLeft = layout.outerCoordinator.localToRoot(localTopLeft)
        val size = coordinator.size

        val containerLeft: Int = topLeft.x.fastRoundToInt()
        val containerRight: Int = containerLeft + size.width
        val containerTop: Int = topLeft.y.fastRoundToInt()
        val containerBottom: Int = containerTop + size.height

        // Intersection.
        return left < containerRight &&
            right > containerLeft &&
            top < containerBottom &&
            bottom > containerTop
    }

    internal fun LayoutNode.isDescendantOf(container: LayoutNode): Boolean {
        val ups = this.depth - container.depth
        if (ups <= 0) return false // node has higher or equal depth than container
        var node = this
        repeat(ups) { node = node.parent ?: return false }
        return node === container
    }

    fun unsetHasCallbacksFor(layoutNode: LayoutNode) {
        if (layoutNode.inRectList()) {
            rects.updateHasCallbacksAt(layoutNode.indexInRectList(), false)
        }
    }

    private fun LayoutNode.indexInRectList(): Int {
        val cachedIndex = rectListIndex
        val result =
            if (cachedIndex == NotFound) {
                NotFound
            } else {
                rects.indexOf(semanticsId, cachedIndex)
            }

        requirePrecondition(result != NotFound) { "LayoutNode $semanticsId not found in RectList" }

        rectListIndex = result
        return result
    }

    private fun LayoutNode.inRectList(): Boolean = rectListIndex != NotFound
}

/**
 * Returns true if the offset is not IntOffset.Max. In this class we are using `IntOffset.Max` to be
 * a sentinel value for "unspecified" so that we can avoid boxing.
 */
private val IntOffset.isSet: Boolean
    get() = this != IntOffset.Max

/**
 * We have logic that looks at whether or not a Matrix is an identity matrix, in which case we avoid
 * doing expensive matrix calculations. Additionally, even if the matrix is non-identity, we can
 * avoid a lot of extra work if the matrix is only doing translations, and no rotations/skews/scale.
 *
 * Since checking for these conditions involves a lot of overlapping work, we have this bespoke
 * function which will return an Int that encodes the answer to both questions. If the 2nd bit of
 * the result is set, this means that there are no rotations/skews/scales. If the first bit of the
 * result is set, it means that there are no translations.
 *
 * This also means that the result of `0b11` indicates that it is the identity matrix.
 */
private fun Matrix.analyzeComponents(): Int {
    // See top-level comment
    val v = values
    if (v.size < 16) return 0

    // Uses `and` instead of `&&` to avoid overhead of the short-circuit jumps
    val isIdentity3x3 =
        (v[0] == 1f).toInt() and
            (v[1] == 0f).toInt() and
            (v[2] == 0f).toInt() and
            (v[4] == 0f).toInt() and
            (v[5] == 1f).toInt() and
            (v[6] == 0f).toInt() and
            (v[8] == 0f).toInt() and
            (v[9] == 0f).toInt() and
            (v[10] == 1f).toInt()

    // translation components
    val hasNoTranslationComponents =
        (v[12] == 0f).toInt() and
            (v[13] == 0f).toInt() and
            (v[14] == 0f).toInt() and
            (v[15] == 1f).toInt()

    return isIdentity3x3 shl 1 or hasNoTranslationComponents
}

@Suppress("NOTHING_TO_INLINE")
private inline val Int.isIdentity: Boolean
    get() = this == 0b11

@Suppress("NOTHING_TO_INLINE")
private inline val Int.hasNonTranslationComponents: Boolean
    get() = this and 0b10 == 0

@Suppress("NOTHING_TO_INLINE") internal inline fun Boolean.toInt(): Int = if (this) 1 else 0

/**
 * An interface that allows implementations of [postDelayed] and [removePost] for a specific owner.
 * On Android, this means that we don't have to use the main thread for executing the lambda, and it
 * can be executed on the real UI thread.
 */
internal interface ExecuteDelayed {
    /**
     * Execute [block] after [delayMillis] milliseconds have passed. A token is returned that can be
     * used by [removeDelayedExecution] to cancel the execution.
     */
    fun executeDelayed(delayMillis: Long, block: () -> Unit): Any

    /**
     * Removes the execution of a block that has previously been executed by [executeDelayed]. If
     * the block has already been executed, nothing happens.
     */
    fun removeDelayedExecution(token: Any)
}

private object ExecuteDelayUsingPostAndRemove : ExecuteDelayed {
    override fun executeDelayed(delayMillis: Long, block: () -> Unit): Any =
        postDelayed(delayMillis, block)

    override fun removeDelayedExecution(token: Any) = removePost(token)
}
