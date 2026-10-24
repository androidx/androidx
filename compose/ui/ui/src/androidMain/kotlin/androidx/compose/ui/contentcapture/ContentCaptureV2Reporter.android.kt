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

package androidx.compose.ui.contentcapture

import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.autofill.AutofillId
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableIntObjectMap
import androidx.collection.MutableIntSet
import androidx.collection.MutableOrderedScatterSet
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.NodeCoordinator
import androidx.compose.ui.platform.AndroidSemanticsHost
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsInfo
import androidx.compose.ui.semantics.SemanticsListener
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.util.fastJoinToString
import androidx.compose.ui.util.trace

/**
 * What was last reported to the session for one node, so later flushes send only deltas.
 *
 * The nodes also form the reported tree through [parent], [firstChild], [nextSibling] and
 * [prevSibling]. The links live in the node itself, so the tree allocates nothing of its own.
 */
internal class CachedNodeState(
    val id: Int,
    val autofillId: AutofillId,
    /** The reported parent, or `null` for a node reported directly under the host. */
    val parent: CachedNodeState?,
    var boundsCoordinator: NodeCoordinator,
    var left: Int,
    var top: Int,
    var right: Int,
    var bottom: Int,
    var text: String?,
    var contentDescription: String?,
) {
    /** First reported child of this node, or `null` when it has no reported children. */
    var firstChild: CachedNodeState? = null

    /** Next and previous reported node under the same [parent]. */
    var nextSibling: CachedNodeState? = null
    var prevSibling: CachedNodeState? = null
}

/**
 * Reports the Compose layout and semantics hierarchy to a Content Capture v2
 * [ContentCaptureSessionWrapper] as incremental deltas.
 *
 * Matching `android.view.View` under Content Capture v2, every attached, placed, non-deactivated
 * and non-transparent (`alpha > 0f`) [LayoutNode] is reported regardless of whether it has text or
 * a content description — with no rect occlusion or viewport culling — except synthetic
 * [SemanticsProperties.LinkTestMarker] nodes and strict descendants of `clearAndSetSemantics` nodes
 * (`AndroidView` interop nodes also require `visibility == View.VISIBLE`). Password nodes stay in
 * the hierarchy with `text = null`, matching `android.widget.TextView`.
 *
 * The platform reports the host [View] itself. Top-level Compose nodes name the host view's
 * [AutofillId] as their parent with bounds relative to the host view. For `AndroidView` interop
 * nodes, the [AutofillId] of the node's `AndroidViewHolder` is reported under its Compose parent at
 * its inner layout bounds so hosted platform views attach at the right spot in the hierarchy.
 *
 * ### Complexity
 * - Pure text or content-description updates run in O(changed nodes) via [changedContentIds]
 *   without walking the tree.
 * - Layout, visibility or structural updates run one O(N) walk over the reported [CachedNodeState]
 *   tree ([removeStaleNodes], unlinking stale subtrees children-first and updating bounds) followed
 *   by one O(N) top-down walk of attached, placed, non-deactivated and non-transparent (`alpha >
 *   0f`) [LayoutNode]s ([reportAppearances]) — with no rect occlusion or viewport culling — and
 *   then emit `notifyNodeDisappeared` for any unlinked ids that did not reappear, with zero
 *   per-flush heap allocations.
 *
 * ### Scheduling
 * The reporter is the [Runnable] of its own flush. [scheduleFlush] posts it on the host view's
 * handler, at most once per [flushIntervalMillis]. This schedule shares no state with the Content
 * Capture v1 change checker in [AndroidContentCaptureManager]: the manager creates the reporter
 * only when v2 reports for the host, and the v1 checker is not posted while it does.
 */
@OptIn(
    InternalComposeUiApi::class,
    androidx.compose.ui.platform.ExperimentalComposeUiHostApi::class,
)
internal class ContentCaptureV2Reporter(
    private val manager: AndroidContentCaptureManager,
    private val host: AndroidSemanticsHost,
) : SemanticsListener, Runnable {

    private val view: View
        get() = host.view

    private val semanticsOwner
        get() = host.semanticsOwner

    private val rectManager
        get() = host.rectManager

    private val root: LayoutNode
        get() = semanticsOwner.rootInfo as LayoutNode

    /**
     * Nodes currently reported to the session, by `semanticsId`. This is the O(1) index by id; the
     * [CachedNodeState] links hold the hierarchy.
     */
    internal val activeNodes = MutableIntObjectMap<CachedNodeState>(0)

    /** First node reported directly under the host; the roots of the [CachedNodeState] tree. */
    private var firstHostChild: CachedNodeState? = null

    /** Reported nodes whose semantics changed since the last [flush]. */
    private val changedContentIds = MutableIntSet(0)

    /**
     * [AutofillId]s unlinked during [removeStaleNodes], in children-before-parent order. Nodes that
     * stay active in [reportAppearances] (for example `movableContentOf` reparenting or
     * `AndroidView` reuse) are removed from this set and updated in place instead of disappearing;
     * any remaining ids are sent to `notifyNodeDisappeared` at the end of the layout pass.
     */
    private val pendingDisappearIds = MutableOrderedScatterSet<AutofillId>(0)

    /**
     * Set when a node may have appeared, disappeared, moved, resized, changed transparency or
     * toggled `clearAndSetSemantics`. Gates [removeStaleNodes] and [reportAppearances] so flushes
     * caused only by text or content-description updates skip the tree walk.
     */
    internal var layoutChangedSinceFlush = false

    /** `false` while the host view is hidden or temporarily detached; nothing is reported then. */
    internal var isHostVisibleAndAttached = false
        private set

    /**
     * [AutofillId] of the host view, the parent of the nodes reported directly under it. Read each
     * time the host becomes visible: nothing is reported before that, and the id of a view cannot
     * change while the view is attached.
     */
    private var hostAutofillId: AutofillId? = null

    private val onRectsChanged: () -> Unit = { onTreeChanged() }

    /** Minimum time between two scheduled flushes, in milliseconds. */
    @VisibleForTesting internal var flushIntervalMillis = 100L

    /** Whether [run] is posted on the host view's handler and has not run yet. */
    internal var isFlushScheduled = false
        private set

    /** [SystemClock.uptimeMillis] of the last [run], which spaces scheduled flushes apart. */
    private var lastFlushTime = 0L

    private val isHostShown
        get() = view.isShown && view.windowVisibility == View.VISIBLE

    fun onStart() {
        if (!semanticsOwner.listeners.contains(this)) {
            semanticsOwner.listeners.add(this)
            rectManager.registerOnChangedCallback(onRectsChanged)
        }
        layoutChangedSinceFlush = true
        // View only dispatches onVisibilityAggregated on attach when shown, so read the state here.
        updateHostVisibility(isHostShown)
    }

    fun onStop() {
        cancelScheduledFlush()
        semanticsOwner.listeners.remove(this)
        rectManager.unregisterOnChangedCallback(onRectsChanged)
        updateHostVisibility(false)
    }

    fun onStartTemporaryDetach() = updateHostVisibility(false)

    fun onFinishTemporaryDetach() = updateHostVisibility(isHostShown)

    fun onVisibilityAggregated(isVisible: Boolean) = updateHostVisibility(isVisible)

    /**
     * Called when a node is attached, detached, deactivated, reused, laid out or crosses
     * transparency, and by [onRectsChanged] when rects change; the next [flush] syncs the tree.
     */
    fun onTreeChanged() {
        layoutChangedSinceFlush = true
        scheduleFlush()
    }

    override fun onSemanticsChanged(
        semanticsInfo: SemanticsInfo,
        previousSemanticsConfiguration: SemanticsConfiguration?,
    ) {
        val id = semanticsInfo.semanticsId
        val config = semanticsInfo.semanticsConfiguration
        val clearingChanged =
            (previousSemanticsConfiguration?.isClearingSemantics == true) !=
                (config?.isClearingSemantics == true)
        val linkMarkerChanged =
            (previousSemanticsConfiguration?.contains(SemanticsProperties.LinkTestMarker) ==
                true) != (config?.contains(SemanticsProperties.LinkTestMarker) == true)
        if (clearingChanged || linkMarkerChanged) {
            layoutChangedSinceFlush = true
        }
        val activeNode = activeNodes[id]
        if (activeNode != null) {
            val layoutNode = semanticsOwner.getSemanticsInfo(id) as? LayoutNode
            if (
                layoutNode == null ||
                    !layoutNode.isAttached ||
                    layoutNode.isDeactivated ||
                    boundsCoordinatorOf(layoutNode) !== activeNode.boundsCoordinator
            ) {
                layoutChangedSinceFlush = true
            }
            changedContentIds.add(id)
            val passwordChanged =
                (previousSemanticsConfiguration?.contains(SemanticsProperties.Password) == true) !=
                    (config?.contains(SemanticsProperties.Password) == true)
            if (passwordChanged && activeNode.firstChild != null) {
                forEachChild(activeNode) { enqueueSubtreeContentChanged(it) }
            }
        } else if (id != root.semanticsId) {
            layoutChangedSinceFlush = true
        }
        scheduleFlush()
    }

    private fun enqueueSubtreeContentChanged(node: CachedNodeState) {
        changedContentIds.add(node.id)
        forEachChild(node) { enqueueSubtreeContentChanged(it) }
    }

    /**
     * Posts a [flush] on the host view's handler unless one is already posted. It runs at once when
     * the last scheduled flush is at least [flushIntervalMillis] old, and after the rest of that
     * interval otherwise, so a burst of changes is sent as one batch.
     *
     * Nothing is posted while the host is hidden or the reporter is stopped: [onStop] leaves
     * [isHostVisibleAndAttached] `false`, and [flush] does nothing then.
     */
    private fun scheduleFlush() {
        if (isFlushScheduled || !isHostVisibleAndAttached) return
        val handler = manager.handler ?: return
        isFlushScheduled = true
        val nextRunTime = lastFlushTime + flushIntervalMillis
        val delay = nextRunTime - SystemClock.uptimeMillis()
        if (delay <= 0) {
            handler.post(this)
        } else {
            handler.postDelayed(this, delay)
        }
    }

    /** Drops the [flush] posted by [scheduleFlush], if any. */
    internal fun cancelScheduledFlush() {
        manager.handler?.removeCallbacks(this)
        isFlushScheduled = false
    }

    /** The flush posted by [scheduleFlush]. */
    override fun run() {
        isFlushScheduled = false
        lastFlushTime = SystemClock.uptimeMillis()
        if (!isHostVisibleAndAttached || !view.isAttachedToWindow) return
        trace("Compose:ContentCapture:v2Flush") { flush() }
    }

    fun flush() {
        if (!isHostVisibleAndAttached) return
        val session = manager.contentCaptureSession ?: return
        host.measureAndLayout(sendPointerUpdate = true)
        rectManager.dispatchCallbacks()

        if (layoutChangedSinceFlush) {
            layoutChangedSinceFlush = false
            removeStaleNodes(session)
            reportAppearances(session)
            if (pendingDisappearIds.isNotEmpty()) {
                pendingDisappearIds.forEach { id -> session.notifyNodeDisappeared(id) }
                pendingDisappearIds.clear()
            }
        }

        changedContentIds.forEach { id ->
            val node = activeNodes[id] ?: return@forEach
            val layoutNode = semanticsOwner.getSemanticsInfo(id) as? LayoutNode ?: return@forEach
            val config = layoutNode.semanticsConfiguration
            val newText = if (layoutNode.isInPasswordSubtree()) null else textOf(config)
            val newContentDescription = contentDescriptionOf(config)
            var changed = 0
            if (newText != node.text) {
                node.text = newText
                changed = changed or ContentCaptureSessionWrapper.CHANGED_TEXT
            }
            if (newContentDescription != node.contentDescription) {
                node.contentDescription = newContentDescription
                changed = changed or ContentCaptureSessionWrapper.CHANGED_CONTENT_DESCRIPTION
            }
            if (changed != 0) {
                session.notifyNodeAppearedOrChanged(
                    id = node.autofillId,
                    text = newText,
                    contentDescription = newContentDescription,
                    changed = changed,
                )
            }
        }
        changedContentIds.clear()
    }

    /**
     * Starts or stops reporting when the host view is shown or hidden, or attached or temporarily
     * detached. Showing the host reads [hostAutofillId] and schedules a [flush]. Hiding it reports
     * every node in [activeNodes] as disappeared, children before their parent.
     */
    private fun updateHostVisibility(isVisible: Boolean) {
        if (isVisible == isHostVisibleAndAttached) return
        isHostVisibleAndAttached = isVisible
        if (isVisible) {
            hostAutofillId =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) view.autofillId else null
            layoutChangedSinceFlush = true
            scheduleFlush()
        } else {
            // Unlike View, the platform does not cascade the host's disappearance to virtual nodes.
            manager.contentCaptureSession?.let { session ->
                forEachChild(null) { removeSubtree(it, session) }
            }
            activeNodes.clear()
            firstHostChild = null
            changedContentIds.clear()
            pendingDisappearIds.clear()
        }
    }

    /**
     * Unlinks [node] and its reported descendants, children before their parent. The platform
     * promotes the children of a disappeared node to roots, so removing a parent first would
     * briefly report its children as separate roots.
     *
     * When [session] is non-null, `notifyNodeDisappeared` is sent immediately (used when hiding or
     * stopping the host). When [session] is `null`, each [CachedNodeState.autofillId] is queued in
     * [pendingDisappearIds] so nodes that reappear in the same flush can update in place without
     * detaching children.
     */
    private fun removeSubtree(node: CachedNodeState, session: ContentCaptureSessionWrapper?) {
        forEachChild(node) { removeSubtree(it, session) }
        removeNode(node, session)
    }

    /** Calls [block] for each reported child of [parent], or of the host; [block] may remove it. */
    private inline fun forEachChild(parent: CachedNodeState?, block: (CachedNodeState) -> Unit) {
        var child = if (parent == null) firstHostChild else parent.firstChild
        while (child != null) {
            val next = child.nextSibling
            block(child)
            child = next
        }
    }

    /**
     * Unlinks reported nodes that are gone, hidden, re-parented or cleared by an ancestor, with
     * their reported descendants (queueing their ids in [pendingDisappearIds]), and updates bounds
     * for the nodes that stay.
     *
     * One depth-first walk of the [CachedNodeState] tree visits every reported node at most once. A
     * stale node drops its whole subtree via [removeSubtree], so its descendants are not checked.
     */
    private fun removeStaleNodes(session: ContentCaptureSessionWrapper) {
        val root = this.root
        if (
            !root.isAttached ||
                root.isDeactivated ||
                !root.isPlaced ||
                hasTransparentLayer(root.innerCoordinator, root.outerCoordinator.wrappedBy) ||
                root.semanticsConfiguration?.isClearingSemantics == true
        ) {
            forEachChild(null) { removeSubtree(it, session = null) }
            return
        }
        forEachChild(null) { removeStaleNodes(session, it, parentLeft = 0, parentTop = 0) }
    }

    private fun removeStaleNodes(
        session: ContentCaptureSessionWrapper,
        node: CachedNodeState,
        parentLeft: Int,
        parentTop: Int,
    ) {
        val layoutNode = semanticsOwner.getSemanticsInfo(node.id) as? LayoutNode
        if (layoutNode == null) {
            removeSubtree(node, session = null)
            return
        }
        val boundsCoordinator = boundsCoordinatorOf(layoutNode)
        if (isStale(layoutNode, boundsCoordinator, node)) {
            removeSubtree(node, session = null)
            return
        }
        var left = 0
        var top = 0
        var right = 0
        var bottom = 0
        var hasRect = false
        rectManager.withCoordinatorRect(layoutNode, boundsCoordinator) { l, t, r, b ->
            hasRect = true
            left = l
            top = t
            right = r
            bottom = b
        }
        if (!hasRect) {
            removeSubtree(node, session = null)
            return
        }
        node.boundsCoordinator = boundsCoordinator
        // `clearAndSetSemantics` or a transparent layer inside boundsCoordinator hides children
        // while keeping this node itself reported.
        if (
            layoutNode.semanticsConfiguration?.isClearingSemantics == true ||
                hasTransparentLayer(layoutNode.innerCoordinator, boundsCoordinator)
        ) {
            forEachChild(node) { removeSubtree(it, session = null) }
        } else {
            forEachChild(node) { removeStaleNodes(session, it, left, top) }
        }
        left -= parentLeft
        top -= parentTop
        right -= parentLeft
        bottom -= parentTop
        if (left != node.left || top != node.top || right != node.right || bottom != node.bottom) {
            node.left = left
            node.top = top
            node.right = right
            node.bottom = bottom
            session.notifyNodeAppearedOrChanged(
                id = node.autofillId,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                changed = ContentCaptureSessionWrapper.CHANGED_BOUNDS,
            )
        }
    }

    /**
     * Returns whether [node] must be removed because of [layoutNode]'s own state: detached,
     * deactivated, unplaced, synthetic [SemanticsProperties.LinkTestMarker], unattached/hidden
     * interop holder, transparent at or above [boundsCoordinator], or moved under a different
     * parent. Ancestors are visited first in [removeStaleNodes].
     */
    private fun isStale(
        layoutNode: LayoutNode,
        boundsCoordinator: NodeCoordinator,
        node: CachedNodeState,
    ): Boolean {
        if (!layoutNode.isAttached || layoutNode.isDeactivated || !layoutNode.isPlaced) {
            return true
        }
        val config = layoutNode.semanticsConfiguration
        if (config?.contains(SemanticsProperties.LinkTestMarker) == true) return true
        val interopHolder = layoutNode.interopViewFactoryHolder
        if (
            interopHolder != null &&
                (interopHolder.parent == null || interopHolder.visibility != View.VISIBLE)
        ) {
            return true
        }
        if (hasTransparentLayer(boundsCoordinator, layoutNode.outerCoordinator.wrappedBy))
            return true
        val layoutParent = layoutNode.parent
        val cachedParent = node.parent
        return if (layoutParent == null || layoutParent === root) {
            cachedParent != null
        } else {
            cachedParent == null || layoutParent.semanticsId != cachedParent.id
        }
    }

    /**
     * Unlinks [node] from the tree and [activeNodes], disappearing it via [session] or queueing its
     * id in [pendingDisappearIds] when [session] is `null`.
     */
    private fun removeNode(node: CachedNodeState, session: ContentCaptureSessionWrapper?) {
        if (session != null) {
            session.notifyNodeDisappeared(node.autofillId)
        } else {
            pendingDisappearIds.add(node.autofillId)
        }
        val previous = node.prevSibling
        val next = node.nextSibling
        if (previous != null) {
            previous.nextSibling = next
        } else if (node.parent != null) {
            node.parent.firstChild = next
        } else {
            firstHostChild = next
        }
        next?.prevSibling = previous
        node.nextSibling = null
        node.prevSibling = null
        activeNodes.remove(node.id)
    }

    /**
     * Walks attached, placed, non-deactivated and non-transparent (`alpha > 0f`) [LayoutNode]s
     * top-down (with no rect occlusion or viewport culling) and reports any node not yet in
     * [activeNodes]. Stopping at unplaced, deactivated, transparent,
     * [SemanticsProperties.LinkTestMarker] and `clearAndSetSemantics` boundaries keeps the walk
     * proportional to the reportable nodes.
     */
    private fun reportAppearances(session: ContentCaptureSessionWrapper) {
        if (hostAutofillId == null) return
        val root = this.root
        if (
            !root.isAttached ||
                root.isDeactivated ||
                !root.isPlaced ||
                hasTransparentLayer(root.innerCoordinator, root.outerCoordinator.wrappedBy)
        ) {
            return
        }
        val rootConfig = root.semanticsConfiguration
        if (rootConfig?.isClearingSemantics == true) return
        val rootIsPassword = rootConfig?.contains(SemanticsProperties.Password) == true
        root.forEachChild { child ->
            reportAppearances(
                session = session,
                layoutNode = child,
                parent = null,
                parentLeft = 0,
                parentTop = 0,
                isParentPassword = rootIsPassword,
            )
        }
    }

    private fun reportAppearances(
        session: ContentCaptureSessionWrapper,
        layoutNode: LayoutNode,
        parent: CachedNodeState?,
        parentLeft: Int,
        parentTop: Int,
        isParentPassword: Boolean,
    ) {
        if (!layoutNode.isAttached || layoutNode.isDeactivated || !layoutNode.isPlaced) return
        val config = layoutNode.semanticsConfiguration
        if (config?.contains(SemanticsProperties.LinkTestMarker) == true) return
        val interopHolder = layoutNode.interopViewFactoryHolder
        if (
            interopHolder != null &&
                (interopHolder.parent == null || interopHolder.visibility != View.VISIBLE)
        ) {
            return
        }
        val boundsCoordinator = boundsCoordinatorOf(layoutNode)
        val id = layoutNode.semanticsId
        var node = activeNodes[id]
        val isPasswordSubtree =
            isParentPassword || config?.contains(SemanticsProperties.Password) == true
        val nodeRootLeft: Int
        val nodeRootTop: Int
        if (node != null) {
            // Surviving nodes already had their relative bounds refreshed in removeStaleNodes.
            nodeRootLeft = parentLeft + node.left
            nodeRootTop = parentTop + node.top
        } else {
            if (hasTransparentLayer(boundsCoordinator, layoutNode.outerCoordinator.wrappedBy))
                return
            var left = 0
            var top = 0
            var right = 0
            var bottom = 0
            var hasRect = false
            rectManager.withCoordinatorRect(layoutNode, boundsCoordinator) { l, t, r, b ->
                hasRect = true
                left = l
                top = t
                right = r
                bottom = b
            }
            if (!hasRect) return
            node =
                appearNode(
                    session = session,
                    layoutNode = layoutNode,
                    config = config,
                    parent = parent,
                    boundsCoordinator = boundsCoordinator,
                    left = left - parentLeft,
                    top = top - parentTop,
                    right = right - parentLeft,
                    bottom = bottom - parentTop,
                    isPasswordSubtree = isPasswordSubtree,
                ) ?: return
            nodeRootLeft = left
            nodeRootTop = top
        }
        if (
            config?.isClearingSemantics == true ||
                hasTransparentLayer(layoutNode.innerCoordinator, boundsCoordinator)
        ) {
            return
        }
        layoutNode.forEachChild { child ->
            reportAppearances(
                session = session,
                layoutNode = child,
                parent = node,
                parentLeft = nodeRootLeft,
                parentTop = nodeRootTop,
                isParentPassword = isPasswordSubtree,
            )
        }
    }

    private fun appearNode(
        session: ContentCaptureSessionWrapper,
        layoutNode: LayoutNode,
        config: SemanticsConfiguration?,
        parent: CachedNodeState?,
        boundsCoordinator: NodeCoordinator,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        isPasswordSubtree: Boolean,
    ): CachedNodeState? {
        val id = layoutNode.semanticsId
        val parentAutofillId =
            (if (parent == null) hostAutofillId else parent.autofillId) ?: return null
        val interopHolder = layoutNode.interopViewFactoryHolder
        val autofillId =
            if (interopHolder != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    interopHolder.autofillId
                } else {
                    null
                }
            } else {
                session.newAutofillId(id.toLong())
            } ?: return null
        val text = if (isPasswordSubtree) null else textOf(config)
        val contentDescription = contentDescriptionOf(config)
        val node =
            CachedNodeState(
                id = id,
                autofillId = autofillId,
                parent = parent,
                boundsCoordinator = boundsCoordinator,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                text = text,
                contentDescription = contentDescription,
            )
        activeNodes[id] = node
        val firstSibling = if (parent == null) firstHostChild else parent.firstChild
        node.nextSibling = firstSibling
        firstSibling?.prevSibling = node
        if (parent == null) firstHostChild = node else parent.firstChild = node
        pendingDisappearIds.remove(autofillId)
        session.notifyNodeAppearedOrChanged(
            id = autofillId,
            parentId = parentAutofillId,
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            text = text,
            contentDescription = contentDescription,
            changed = ContentCaptureSessionWrapper.CHANGED_ALL,
        )
        // Sync hoisted or paused/resumed translation visibility on newly reported nodes (for
        // example deactivated ReusableContentHost items or newly uncovered subtrees that
        // forEachSemanticsConfig skipped).
        if (!isPasswordSubtree && config != null) {
            manager.updateTranslationOnAppeared(layoutNode, config)
        }
        return node
    }

    private fun boundsCoordinatorOf(layoutNode: LayoutNode): NodeCoordinator =
        if (layoutNode.interopViewFactoryHolder != null) {
            layoutNode.innerCoordinator
        } else {
            layoutNode.findCoordinatorToGetBounds()
        }

    /**
     * Whether a layer with an alpha of `0` or less sits on a coordinator from [from] outwards,
     * stopping before [until]. A transparent layer at or outside a node's bounds coordinator hides
     * the node and its subtree; one inside it hides only the node's children.
     *
     * Callers stay within the coordinators of one [LayoutNode], so the top-down walks check each
     * coordinator a constant number of times instead of climbing to the root for every node.
     */
    private fun hasTransparentLayer(from: NodeCoordinator, until: NodeCoordinator?): Boolean {
        var coordinator: NodeCoordinator? = from
        while (coordinator !== until && coordinator != null) {
            if (coordinator.alpha <= 0f) return true
            coordinator = coordinator.wrappedBy
        }
        return false
    }

    private fun textOf(config: SemanticsConfiguration?): String? {
        if (config == null || config.contains(SemanticsProperties.Password)) return null
        config.getOrNull(SemanticsProperties.EditableText)?.let {
            return it.text
        }
        config.getOrNull(SemanticsProperties.InputText)?.let {
            return it.text
        }
        val textList = config.getOrNull(SemanticsProperties.Text) ?: return null
        if (textList.isEmpty()) return null
        return if (textList.size == 1) textList[0].text else textList.fastJoinToString("\n")
    }

    private fun contentDescriptionOf(config: SemanticsConfiguration?): String? {
        val list = config?.getOrNull(SemanticsProperties.ContentDescription) ?: return null
        if (list.isEmpty()) return null
        return if (list.size == 1) list[0] else list.fastJoinToString("\n")
    }
}

internal fun LayoutNode.isInPasswordSubtree(): Boolean {
    var current: LayoutNode? = this
    while (current != null) {
        if (current.semanticsConfiguration?.contains(SemanticsProperties.Password) == true) {
            return true
        }
        current = current.parent
    }
    return false
}
