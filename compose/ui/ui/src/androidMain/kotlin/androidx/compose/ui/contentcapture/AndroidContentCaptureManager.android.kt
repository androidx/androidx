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

package androidx.compose.ui.contentcapture

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LongSparseArray
import android.view.View
import android.view.ViewStructure
import android.view.translation.TranslationRequestValue
import android.view.translation.ViewTranslationRequest
import android.view.translation.ViewTranslationResponse
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.collection.IntObjectMap
import androidx.collection.MutableIntObjectMap
import androidx.collection.MutableObjectList
import androidx.collection.intObjectMapOf
import androidx.collection.mutableIntObjectMapOf
import androidx.collection.mutableObjectListOf
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.internal.checkPreconditionNotNull
import androidx.compose.ui.isInUserInteractionDisabledSubtree
import androidx.compose.ui.isOccludedByInteractionBarrier
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.platform.AndroidSemanticsHost
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.platform.SemanticsNodeCopy
import androidx.compose.ui.platform.getTextLayoutResult
import androidx.compose.ui.platform.toLegacyClassName
import androidx.compose.ui.semantics.AdjustedSemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyProvider
import androidx.compose.ui.semantics.getAllUncoveredSemanticsNodesToIntObjectMap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.isAccessibilityIgnoredLink
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastJoinToString
import androidx.compose.ui.util.trace
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.util.function.Consumer

// TODO(b/272068594): Fix the primitive usage after completing the semantics refactor.
// TODO(b/318748747): Add an interface for ContentCaptureManager to the common module, and then this
//  would be the AndroidImplementation. When we create a LocalContentCaptureManager in the future,
//  we would expose the interface but not this implementation.
@OptIn(ExperimentalComposeUiApi::class, ExperimentalComposeUiHostApi::class)
internal class AndroidContentCaptureManager(
    private val host: AndroidSemanticsHost,
    var onContentCaptureSession: () -> ContentCaptureSessionWrapper?,
) : DefaultLifecycleObserver, View.OnAttachStateChangeListener, Runnable {

    internal val view: View
        get() = host.view

    private val semanticsOwner: SemanticsOwner
        get() = host.semanticsOwner

    internal var contentCaptureSession: ContentCaptureSessionWrapper? = null

    private var _v2Reporter: ContentCaptureV2Reporter? = null

    @get:VisibleForTesting
    internal val isV2ReporterInitialized: Boolean
        get() = _v2Reporter != null

    @get:VisibleForTesting
    internal val v2Reporter: ContentCaptureV2Reporter
        get() = _v2Reporter ?: ContentCaptureV2Reporter(this, host).also { _v2Reporter = it }

    /** Whether events are routed to [v2Reporter] instead of the v1 pipeline while started. */
    @VisibleForTesting
    internal var isV2Active: Boolean = false
        private set

    private fun stopV2() {
        isV2Active = false
        _v2Reporter?.onStop()
    }

    /** Stops and drops the v2 reporter, if an earlier start created one. */
    private fun releaseV2Reporter() {
        stopV2()
        _v2Reporter = null
    }

    /** Whether any of the Content Capture v1 buffers and snapshots has been created. */
    @get:VisibleForTesting
    internal val isV1StateInitialized: Boolean
        get() =
            _bufferedEvents != null ||
                _previousSemanticsNodes != null ||
                _previousSemanticsRoot != null

    /** Drops the Content Capture v1 buffers and snapshots, if an earlier start filled them. */
    private fun releaseV1State() {
        _bufferedEvents = null
        _previousSemanticsNodes = null
        _previousSemanticsRoot = null
        currentSemanticsNodes = intObjectMapOf()
        currentSemanticsNodesInvalidated = true
    }

    // The Content Capture v1 buffers and snapshots below are created on first use, so a host that
    // reports through v2 never allocates them. releaseV1State() drops them again.
    private var _bufferedEvents: MutableObjectList<ContentCaptureEvent>? = null

    /**
     * An ordered list of buffered Content Capture v1 `ViewStructure` appear/disappear events,
     * drained with v1-only [ContentCaptureSessionWrapper.flush].
     */
    private val bufferedEvents: MutableObjectList<ContentCaptureEvent>
        get() =
            _bufferedEvents
                ?: mutableObjectListOf<ContentCaptureEvent>().also { _bufferedEvents = it }

    /**
     * Delay before dispatching a recurring accessibility event in milliseconds. This delay
     * guarantees that a recurring event will be send at most once during the
     * [SendRecurringContentCaptureEventsIntervalMillis] time frame.
     */
    @VisibleForTesting internal var SendRecurringContentCaptureEventsIntervalMillis = 100L

    /**
     * Indicates whether translated content is shown or hidden in the host [AndroidSemanticsHost].
     *
     * See
     * [ViewTranslationCallback](https://cs.android.com/android/platform/superproject/+/refs/heads/master:frameworks/base/core/java/android/view/translation/ViewTranslationCallback.java)
     * for more details of the View translation API.
     */
    private enum class TranslateStatus {
        SHOW_ORIGINAL,
        SHOW_TRANSLATED,
    }

    private var translateStatus = TranslateStatus.SHOW_ORIGINAL

    private var currentSemanticsNodesInvalidated = true
    private var lastUpdateTime = 0L

    /**
     * Handler returns non-null ONLY when [view] is attached.
     *
     * Callers should not cache this value. Null means that we are not attached and don't need to
     * process.
     */
    internal val handler: Handler?
        get() = view.handler

    /**
     * Up-to-date semantics nodes in pruned semantics tree. It always reflects the current semantics
     * tree. They key is the virtual view id(the root node has a key of
     * AccessibilityNodeProviderCompat.HOST_VIEW_ID and other node has a key of its id).
     */
    internal var currentSemanticsNodes: IntObjectMap<AdjustedSemanticsNode> = intObjectMapOf()
        get() {
            if (currentSemanticsNodesInvalidated) { // first instance of retrieving all nodes
                currentSemanticsNodesInvalidated = false
                field =
                    semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(
                        customRootNodeId = AccessibilityNodeProviderCompat.HOST_VIEW_ID,
                        skipDisabledUserInteraction = false,
                        applyInteractionBarriers = false,
                        shouldIgnoreNode = { it.isAccessibilityIgnoredLink },
                    )
                currentSemanticsNodesSnapshotTimestampMillis = System.currentTimeMillis()
            }
            return field
        }

    private var currentSemanticsNodesSnapshotTimestampMillis = 0L

    // previousSemanticsNodes holds the previous pruned semantics tree so that we can compare the
    // current and previous trees in onSemanticsChange(). We use SemanticsNodeCopy here because
    // SemanticsNode's children are dynamically generated and always reflect the current children.
    // We need to keep a copy of its old structure for comparison.
    private var _previousSemanticsNodes: MutableIntObjectMap<SemanticsNodeCopy>? = null
    private val previousSemanticsNodes: MutableIntObjectMap<SemanticsNodeCopy>
        get() =
            _previousSemanticsNodes
                ?: mutableIntObjectMapOf<SemanticsNodeCopy>().also { _previousSemanticsNodes = it }

    private var _previousSemanticsRoot: SemanticsNodeCopy? = null
    private var previousSemanticsRoot: SemanticsNodeCopy
        get() =
            _previousSemanticsRoot
                ?: SemanticsNodeCopy(semanticsOwner.unmergedRootSemanticsNode, intObjectMapOf())
                    .also { _previousSemanticsRoot = it }
        set(value) {
            _previousSemanticsRoot = value
        }

    private var checkingForSemanticsChanges = false

    override fun onViewAttachedToWindow(v: View) {}

    override fun onViewDetachedFromWindow(v: View) {
        if (isV2Active) {
            stopV2()
            contentCaptureSession = null
            return
        }
        // TODO: b/498432814 - Handler shouldn't be null on detach; investigate re-entrant
        //  detachment to see if handler? can be removed.
        handler?.removeCallbacks(this)
        checkingForSemanticsChanges = false
        contentCaptureSession = null
    }

    /** True if any content capture service enabled in the system. */
    internal val isEnabled: Boolean
        get() = ContentCaptureManager.isEnabled && contentCaptureSession != null

    override fun onStart(owner: LifecycleOwner) {
        contentCaptureSession = onContentCaptureSession()
        isV2Active =
            AndroidComposeUiFlags.isContentCaptureV2Enabled &&
                isEnabled &&
                contentCaptureSession?.contentCaptureVersion ==
                    ContentCaptureSessionWrapper.VERSION_2
        if (isV2Active) {
            // Content Capture v2 reports for this start, so nothing of v1 is kept while it does.
            releaseV1State()
            v2Reporter.onStart()
            return
        }
        // Content Capture v1 reports for this start, so nothing of v2 is kept while it does.
        releaseV2Reporter()
        updateBuffersOnAppeared(index = -1, semanticsOwner.unmergedRootSemanticsNode)
        notifyContentCaptureChanges()
    }

    override fun onStop(owner: LifecycleOwner) {
        if (isV2Active) {
            // Platform Activity.onStop (and Fragment ON_STOP) does not close the platform
            // ContentCaptureSession and runs before DecorView visibility changes, so stopV2() must
            // run before clearing contentCaptureSession to send notifyNodeDisappeared for every
            // active virtual node.
            // TODO(b/594891126): Replace per-node teardown with a single hierarchy/subtree removal
            //  API once CCAPI2 provides one.
            stopV2()
            contentCaptureSession = null
            return
        }
        updateBuffersOnDisappeared(semanticsOwner.unmergedRootSemanticsNode)
        notifyContentCaptureChanges()
        contentCaptureSession = null
        handler?.removeCallbacks(this)
        checkingForSemanticsChanges = false
    }

    /** This is debounced so that it is executed at least 100ms after the previous call. */
    override fun run() {
        lastUpdateTime = SystemClock.uptimeMillis()
        checkingForSemanticsChanges = false
        // A check posted while Content Capture v1 was reporting must not run after v2 took over.
        if (isV2Active) return

        if (isEnabled && view.isAttachedToWindow) {
            notifyContentCaptureChanges()
            trace("ContentCapture:changeChecker") {
                // TODO(mnuzen): there might be a case where `measureAndLayout()` is called
                // twice -- once by the CC checker and once by the a11y checker.
                host.measureAndLayout(sendPointerUpdate = true)

                // Semantics structural change
                // Always send disappear event first.
                sendContentCaptureDisappearEvents()
                trace("ContentCapture:sendAppearEvents") {
                    sendContentCaptureAppearEvents(
                        semanticsOwner.unmergedRootSemanticsNode,
                        previousSemanticsRoot,
                    )
                }

                // Property change
                checkForContentCapturePropertyChanges(currentSemanticsNodes)
                updateSemanticsCopy()
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    internal fun onSemanticsChange() {
        // When content capture is turned off, we still want to keep
        // currentSemanticsNodesInvalidated up to date so that when content capture is turned on
        // later, we can refresh currentSemanticsNodes if currentSemanticsNodes is stale.
        currentSemanticsNodesInvalidated = true
        // v2 already received this change per node through SemanticsListener.onSemanticsChanged.
        if (isV2Active) return

        if (!isEnabled) return
        if (AndroidComposeUiFlags.isContentCaptureSemanticsBatchingEnabled) {
            notifySubtreeStateChangeIfNeeded()
        } else {
            val localHandler = handler
            if (!checkingForSemanticsChanges && localHandler != null) {
                checkingForSemanticsChanges = true
                localHandler.post(this)
            }
        }
    }

    internal fun onLayoutChange() {
        // When content capture is turned off, we still want to keep
        // currentSemanticsNodesInvalidated up to date so that when content capture is turned on
        // later, we can refresh currentSemanticsNodes if currentSemanticsNodes is stale.
        currentSemanticsNodesInvalidated = true
        if (isV2Active) {
            v2Reporter.onTreeChanged()
            return
        }

        // The layout change of a LayoutNode will also affect its children, so even if it doesn't
        // have semantics attached, we should process it.
        notifySubtreeStateChangeIfNeeded()
    }

    /**
     * Attach, detach, deactivation or reuse of a node, or a layer that became fully transparent or
     * stopped being so: the v2 reporter re-validates its tree on its next flush. Does nothing while
     * Content Capture v1 reports.
     */
    internal fun onTreeChanged() {
        if (isV2Active) {
            v2Reporter.onTreeChanged()
        }
    }

    internal fun onStartTemporaryDetach() {
        if (isV2Active) {
            v2Reporter.onStartTemporaryDetach()
        }
    }

    internal fun onFinishTemporaryDetach() {
        if (isV2Active) {
            v2Reporter.onFinishTemporaryDetach()
        }
    }

    internal fun onVisibilityAggregated(isVisible: Boolean) {
        if (isV2Active) {
            v2Reporter.onVisibilityAggregated(isVisible)
        }
    }

    private fun sendContentCaptureDisappearEvents() {
        previousSemanticsNodes.forEachKey { key ->
            if (!currentSemanticsNodes.contains(key)) {
                bufferContentCaptureViewDisappeared(key)
                notifySubtreeStateChangeIfNeeded()
            }
        }
    }

    private fun sendContentCaptureAppearEvents(newNode: SemanticsNode, oldNode: SemanticsNodeCopy) {
        // Iterate the new tree to notify content capture appear
        newNode.fastForEachReplacedVisibleChildren { index, child ->
            if (!oldNode.children.contains(child.id)) {
                updateBuffersOnAppeared(index, child)
                notifySubtreeStateChangeIfNeeded()
            }
        }

        newNode.replacedChildren.fastForEach { child ->
            if (
                currentSemanticsNodes.contains(child.id) &&
                    previousSemanticsNodes.contains(child.id)
            ) {
                val prevNodeCopy =
                    checkPreconditionNotNull(previousSemanticsNodes[child.id]) {
                        "node not present in pruned tree before this change"
                    }
                sendContentCaptureAppearEvents(child, prevNodeCopy)
            }
        }
    }

    // Analogous to `sendSemanticsPropertyChangeEvents`
    private fun checkForContentCapturePropertyChanges(
        newSemanticsNodes: IntObjectMap<AdjustedSemanticsNode>
    ) {
        newSemanticsNodes.forEachKey { id ->
            // We do doing this search because the new configuration is set as a whole, so we
            // can't indicate which property is changed when setting the new configuration.
            val oldNode = previousSemanticsNodes[id]
            val newNode =
                checkPreconditionNotNull(newSemanticsNodes[id]?.semanticsNode) {
                    "no value for specified key"
                }

            // Content capture requires events to be sent when an item is added/removed.
            if (oldNode == null) {
                if (SemanticsProperties.Text in newNode.unmergedConfig) {
                    val newText =
                        newNode.unmergedConfig.getOrNull(SemanticsProperties.Text)?.firstOrNull()
                    sendContentCaptureTextUpdateEvent(newNode.id, newText.toString())
                }
                return@forEachKey
            }

            if (SemanticsProperties.Text in newNode.unmergedConfig) {
                val oldText =
                    oldNode.unmergedConfig.getOrNull(SemanticsProperties.Text)?.firstOrNull()
                val newText =
                    newNode.unmergedConfig.getOrNull(SemanticsProperties.Text)?.firstOrNull()
                if (oldText != newText) {
                    sendContentCaptureTextUpdateEvent(newNode.id, newText.toString())
                }
            }
        }
    }

    private fun sendContentCaptureTextUpdateEvent(id: Int, newText: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return
        }
        val session = contentCaptureSession ?: return
        // TODO: consider having a `newContentCaptureId` function to improve readability.
        val autofillId = session.newAutofillId(id.toLong())
        checkPreconditionNotNull(autofillId) { "Invalid content capture ID" }
        session.notifyViewTextChanged(autofillId, newText)
    }

    private fun updateSemanticsCopy() {
        previousSemanticsNodes.clear()

        currentSemanticsNodes.forEach { key, value ->
            previousSemanticsNodes[key] =
                SemanticsNodeCopy(value.semanticsNode, currentSemanticsNodes)
        }
        previousSemanticsRoot =
            SemanticsNodeCopy(semanticsOwner.unmergedRootSemanticsNode, currentSemanticsNodes)
    }

    private fun notifySubtreeStateChangeIfNeeded() {
        val handler = handler ?: return
        if (isEnabled && !checkingForSemanticsChanges) {
            checkingForSemanticsChanges = true
            val nextRunTime = lastUpdateTime + SendRecurringContentCaptureEventsIntervalMillis
            val delay = nextRunTime - SystemClock.uptimeMillis()
            if (delay <= 0) {
                handler.post(this)
            } else {
                handler.postDelayed(this, delay)
            }
        }
    }

    private fun SemanticsNode.toViewStructure(index: Int): ViewStructure? {
        val session = contentCaptureSession ?: return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null
        }

        val rootAutofillId = ViewCompat.getAutofillId(view) ?: return null
        val parentNode = parent
        val parentAutofillId =
            if (parentNode != null) {
                session.newAutofillId(parentNode.id.toLong()) ?: return null
            } else {
                rootAutofillId.toAutofillId()
            }
        val structure =
            session.newVirtualViewStructure(parentAutofillId, id.toLong()) ?: return null

        val configuration = this.unmergedConfig
        if (configuration.contains(SemanticsProperties.Password)) {
            return null
        }

        structure.extras?.let {
            // Due to the batching strategy, the ContentCaptureEvent.eventTimestamp is inaccurate.
            // This timestamp in the extra bundle is the equivalent substitution.
            it.putLong(
                VIEW_STRUCTURE_BUNDLE_KEY_TIMESTAMP,
                currentSemanticsNodesSnapshotTimestampMillis,
            )
            // An additional index to help the System Intelligence to rebuild hierarchy with order.
            it.putInt(VIEW_STRUCTURE_BUNDLE_KEY_ADDITIONAL_INDEX, index)
        }

        configuration.getOrNull(SemanticsProperties.TestTag)?.let {
            // Treat test tag as resourceId
            structure.setId(id, null, null, it)
        }
        configuration.getOrNull(SemanticsProperties.IsTraversalGroup)?.let {
            structure.setClassName("android.widget.ViewGroup")
        }
        configuration.getOrNull(SemanticsProperties.Text)?.let {
            structure.setClassName("android.widget.TextView")
            structure.setText(it.fastJoinToString("\n"))
        }
        configuration.getOrNull(SemanticsProperties.EditableText)?.let {
            structure.setClassName("android.widget.EditText")
            structure.setText(it)
        }
        configuration.getOrNull(SemanticsProperties.ContentDescription)?.let {
            structure.setContentDescription(it.fastJoinToString("\n"))
        }
        configuration.getOrNull(SemanticsProperties.Role)?.toLegacyClassName()?.let {
            structure.setClassName(it)
        }

        getTextLayoutResult(configuration)?.let {
            val input = it.layoutInput
            val px = input.style.fontSize.value * input.density.density * input.density.fontScale
            structure.setTextStyle(px, 0, 0, 0)
        }

        with(boundsInParent) {
            structure.setDimens(left.toInt(), top.toInt(), 0, 0, width.toInt(), height.toInt())
        }
        return structure
    }

    private fun SemanticsNode.fastForEachReplacedVisibleChildren(
        action: (Int, SemanticsNode) -> Unit
    ) =
        this.replacedChildren.fastForEachIndexedWithFilter(action) {
            currentSemanticsNodes.contains(it.id)
        }

    private inline fun <T> List<T>.fastForEachIndexedWithFilter(
        action: (Int, T) -> Unit,
        predicate: (T) -> Boolean,
    ) {
        var i = 0
        for (index in indices) {
            val item = get(index)
            if (predicate(item)) {
                action(i, item)
                i++
            }
        }
    }

    private fun bufferContentCaptureViewAppeared(virtualId: Int, viewStructure: ViewStructure?) {
        if (viewStructure == null) {
            return
        }

        bufferedEvents.add(
            ContentCaptureEvent(
                virtualId,
                currentSemanticsNodesSnapshotTimestampMillis,
                ContentCaptureEventType.VIEW_APPEAR,
                viewStructure,
            )
        )
    }

    private fun bufferContentCaptureViewDisappeared(virtualId: Int) {
        bufferedEvents.add(
            ContentCaptureEvent(
                virtualId,
                currentSemanticsNodesSnapshotTimestampMillis,
                ContentCaptureEventType.VIEW_DISAPPEAR,
                null,
            )
        )
    }

    private fun notifyContentCaptureChanges() {
        val session = contentCaptureSession ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return
        }

        if (bufferedEvents.isNotEmpty()) {
            bufferedEvents.forEach { event ->
                when (event.type) {
                    ContentCaptureEventType.VIEW_APPEAR -> {
                        event.structureCompat?.let { node -> session.notifyViewAppeared(node) }
                    }
                    ContentCaptureEventType.VIEW_DISAPPEAR -> {
                        session.newAutofillId(event.id.toLong())?.let { autofillId ->
                            session.notifyViewDisappeared(autofillId)
                        }
                    }
                }
            }
            session.flush()
            bufferedEvents.clear()
        }
    }

    private fun updateBuffersOnAppeared(index: Int, node: SemanticsNode) {
        if (!isEnabled) {
            return
        }

        val targetLayoutNode =
            if (node.isFake) node.parent?.layoutNode ?: node.layoutNode else node.layoutNode
        updateTranslationOnAppeared(targetLayoutNode, node.unmergedConfig)

        bufferContentCaptureViewAppeared(node.id, node.toViewStructure(index))
        node.fastForEachReplacedVisibleChildren { i, child -> updateBuffersOnAppeared(i, child) }
    }

    private fun updateBuffersOnDisappeared(node: SemanticsNode) {
        if (!isEnabled) {
            return
        }
        bufferContentCaptureViewDisappeared(node.id)
        node.replacedChildren.fastForEach { child -> updateBuffersOnDisappeared(child) }
    }

    internal fun updateTranslationOnAppeared(
        layoutNode: LayoutNode,
        config: SemanticsPropertyProvider,
    ) {
        val isShowingTextSubstitution =
            config.getOrNull(SemanticsProperties.IsShowingTextSubstitution) ?: return
        val shouldShow = translateStatus == TranslateStatus.SHOW_TRANSLATED
        if (isShowingTextSubstitution == shouldShow) return
        if (layoutNode.isUserInteractionBlockedForContentCapture()) return
        val _ = config.getOrNull(SemanticsActions.ShowTextSubstitution)?.action?.invoke(shouldShow)
    }

    // TODO(b/272068594): Find a way to use Public API instead of using this in tests.
    internal fun onShowTranslation() {
        translateStatus = TranslateStatus.SHOW_TRANSLATED
        showTranslatedText()
    }

    // TODO(b/272068594): Find a way to use Public API instead of using this in tests.
    internal fun onHideTranslation() {
        translateStatus = TranslateStatus.SHOW_ORIGINAL
        hideTranslatedText()
    }

    // TODO(b/272068594): Find a way to use Public API instead of using this in tests.
    internal fun onClearTranslation() {
        translateStatus = TranslateStatus.SHOW_ORIGINAL
        clearTranslatedText()
    }

    /**
     * Runs [block] on the unmerged semantics configuration of every reported, non-occluded node in
     * the tree matching [predicate]. Used by the translation callbacks to show, hide or clear text
     * substitutions.
     *
     * Content Capture v1 iterates its [currentSemanticsNodes] snapshot. Content Capture v2 does not
     * keep that snapshot, so it walks the attached, active nodes of the live [LayoutNode] tree from
     * the root instead, skipping disabled-interaction and password subtrees and stopping at
     * `clearAndSetSemantics` boundaries. Interaction-barrier occlusion is checked only on nodes
     * matching [predicate] without pruning their children, because geometric occlusion on a parent
     * does not necessarily cover its descendants.
     */
    private fun forEachSemanticsConfig(
        predicate: (SemanticsPropertyProvider) -> Boolean,
        block: (SemanticsPropertyProvider) -> Unit,
    ) {
        if (isV2Active) {
            walkSemanticsConfigs(semanticsOwner.rootInfo as LayoutNode, predicate, block)
        } else {
            currentSemanticsNodes.forEachValue { node ->
                val config = node.semanticsNode.unmergedConfig
                if (
                    predicate(config) &&
                        !node.semanticsNode.isUserInteractionBlockedForContentCapture()
                ) {
                    block(config)
                }
            }
        }
    }

    private fun walkSemanticsConfigs(
        node: LayoutNode,
        predicate: (SemanticsPropertyProvider) -> Boolean,
        block: (SemanticsPropertyProvider) -> Unit,
    ) {
        if (!node.isAttached || node.isDeactivated) return
        if (node.isInUserInteractionDisabledSubtree()) return
        val config = node.semanticsConfiguration
        if (config != null) {
            if (config.contains(SemanticsProperties.LinkTestMarker)) return
            if (config.contains(SemanticsProperties.Password)) return
            if (predicate(config) && !node.isOccludedByInteractionBarrier()) {
                block(config)
            }
            if (config.isClearingSemantics) return
        }
        node.forEachChild { walkSemanticsConfigs(it, predicate, block) }
    }

    private fun getSemanticsConfig(virtualId: Int): SemanticsPropertyProvider? =
        if (isV2Active) {
            (semanticsOwner.getSemanticsInfo(virtualId) as? LayoutNode)
                ?.takeUnless {
                    !it.isAttached ||
                        it.isDeactivated ||
                        it.isUserInteractionBlockedForContentCapture() ||
                        it.hasAncestorClearingSemantics() ||
                        it.isInPasswordSubtree()
                }
                ?.semanticsConfiguration
                ?.takeUnless { it.contains(SemanticsProperties.LinkTestMarker) }
        } else {
            currentSemanticsNodes[virtualId]
                ?.semanticsNode
                ?.takeUnless { it.isUserInteractionBlockedForContentCapture() }
                ?.unmergedConfig
        }

    private fun LayoutNode.hasAncestorClearingSemantics(): Boolean {
        var current = parent
        while (current != null) {
            if (current.semanticsConfiguration?.isClearingSemantics == true) return true
            current = current.parent
        }
        return false
    }

    private fun showTranslatedText() {
        forEachSemanticsConfig(
            predicate = { it.getOrNull(SemanticsProperties.IsShowingTextSubstitution) == false }
        ) { config ->
            val _ = config.getOrNull(SemanticsActions.ShowTextSubstitution)?.action?.invoke(true)
        }
    }

    private fun hideTranslatedText() {
        forEachSemanticsConfig(
            predicate = { it.getOrNull(SemanticsProperties.IsShowingTextSubstitution) == true }
        ) { config ->
            val _ = config.getOrNull(SemanticsActions.ShowTextSubstitution)?.action?.invoke(false)
        }
    }

    private fun clearTranslatedText() {
        forEachSemanticsConfig(
            predicate = { it.getOrNull(SemanticsProperties.IsShowingTextSubstitution) != null }
        ) { config ->
            val _ = config.getOrNull(SemanticsActions.ClearTextSubstitution)?.action?.invoke()
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private object ViewTranslationHelperMethods {
        // Like TextView, this sends the original Text and keeps the translation display-only
        // (TextSubstitution), which Content Capture never reports, so translation cannot loop back
        // into Content Capture.
        @Suppress("UNUSED_PARAMETER")
        @RequiresApi(Build.VERSION_CODES.S)
        fun onCreateVirtualViewTranslationRequests(
            contentCaptureManager: AndroidContentCaptureManager,
            virtualIds: LongArray,
            supportedFormats: IntArray,
            requestsCollector: Consumer<ViewTranslationRequest?>,
        ) {
            virtualIds.forEach { virtualId ->
                val config =
                    contentCaptureManager.getSemanticsConfig(virtualId.toInt()) ?: return@forEach
                val text =
                    AnnotatedString(
                        config.getOrNull(SemanticsProperties.Text)?.fastJoinToString("\n")
                            ?: return@forEach
                    )
                val requestBuilder =
                    ViewTranslationRequest.Builder(contentCaptureManager.view.autofillId, virtualId)
                requestBuilder.setValue(
                    ViewTranslationRequest.ID_TEXT,
                    TranslationRequestValue.forText(text),
                )
                requestsCollector.accept(requestBuilder.build())
            }
        }

        @RequiresApi(Build.VERSION_CODES.S)
        fun onVirtualViewTranslationResponses(
            contentCaptureManager: AndroidContentCaptureManager,
            response: LongSparseArray<ViewTranslationResponse?>,
        ) {
            // TODO(mnuzen): move post into `AndroidComposeView`
            // This callback can be invoked from non UI thread.
            if (Looper.getMainLooper().thread == Thread.currentThread()) {
                doTranslation(contentCaptureManager, response)
            } else {
                contentCaptureManager.view.post { doTranslation(contentCaptureManager, response) }
            }
        }

        private fun doTranslation(
            contentCaptureManager: AndroidContentCaptureManager,
            response: LongSparseArray<ViewTranslationResponse?>,
        ) {
            val size = response.size()
            for (i in 0 until size) {
                val key = response.keyAt(i)
                response.get(key)?.getValue(ViewTranslationRequest.ID_TEXT)?.text?.let { translated
                    ->
                    val _ =
                        contentCaptureManager
                            .getSemanticsConfig(key.toInt())
                            ?.getOrNull(SemanticsActions.SetTextSubstitution)
                            ?.action
                            ?.invoke(AnnotatedString(translated.toString()))
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    internal fun onCreateVirtualViewTranslationRequests(
        virtualIds: LongArray,
        supportedFormats: IntArray,
        requestsCollector: Consumer<ViewTranslationRequest?>,
    ) {
        ViewTranslationHelperMethods.onCreateVirtualViewTranslationRequests(
            this,
            virtualIds,
            supportedFormats,
            requestsCollector,
        )
    }

    @RequiresApi(Build.VERSION_CODES.S)
    internal fun onVirtualViewTranslationResponses(
        contentCaptureManager: AndroidContentCaptureManager,
        response: LongSparseArray<ViewTranslationResponse?>,
    ) {
        ViewTranslationHelperMethods.onVirtualViewTranslationResponses(
            contentCaptureManager,
            response,
        )
    }

    companion object {
        const val VIEW_STRUCTURE_BUNDLE_KEY_TIMESTAMP = "android.view.contentcapture.EventTimestamp"
        const val VIEW_STRUCTURE_BUNDLE_KEY_ADDITIONAL_INDEX =
            "android.view.ViewStructure.extra.EXTRA_VIEW_NODE_INDEX"
    }
}

private enum class ContentCaptureEventType {
    VIEW_APPEAR,
    VIEW_DISAPPEAR,
}

private data class ContentCaptureEvent(
    val id: Int,
    val timestamp: Long,
    val type: ContentCaptureEventType,
    val structureCompat: ViewStructure?,
)

private fun LayoutNode.isUserInteractionBlockedForContentCapture(): Boolean =
    isInUserInteractionDisabledSubtree() || isOccludedByInteractionBarrier()

private fun SemanticsNode.isUserInteractionBlockedForContentCapture(): Boolean =
    isInUserInteractionDisabledSubtree() || isOccludedByInteractionBarrier()
