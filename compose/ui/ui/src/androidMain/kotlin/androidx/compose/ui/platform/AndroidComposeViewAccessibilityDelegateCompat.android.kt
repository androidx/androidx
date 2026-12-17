/*
 * Copyright 2020 The Android Open Source Project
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

@file:OptIn(ExperimentalComposeUiHostApi::class)

package androidx.compose.ui.platform

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect as AndroidRect
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.text.SpannableString
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.View.OnAttachStateChangeListener
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityManager.AccessibilityStateChangeListener
import android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_RENDERING_INFO_KEY
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX
import android.view.accessibility.AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
import androidx.annotation.IntRange
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.collection.ArraySet
import androidx.collection.IntObjectMap
import androidx.collection.MutableIntIntMap
import androidx.collection.MutableIntObjectMap
import androidx.collection.MutableIntSet
import androidx.collection.MutableObjectIntMap
import androidx.collection.intListOf
import androidx.collection.intObjectMapOf
import androidx.collection.mutableIntListOf
import androidx.collection.mutableIntObjectMapOf
import androidx.collection.mutableObjectIntMapOf
import androidx.collection.mutableScatterSetOf
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.R
import androidx.compose.ui.contentcapture.ContentCaptureManager
import androidx.compose.ui.geometry.MutableRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.internal.checkPreconditionNotNull
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.ObservationTarget
import androidx.compose.ui.platform.accessibility.hasCollectionInfo
import androidx.compose.ui.platform.accessibility.setCollectionInfo
import androidx.compose.ui.platform.accessibility.setCollectionItemInfo
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.AdjustedSemanticsNode
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.Role.Companion.Carousel
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsActions.CustomActions
import androidx.compose.ui.semantics.SemanticsActions.PageDown
import androidx.compose.ui.semantics.SemanticsActions.PageLeft
import androidx.compose.ui.semantics.SemanticsActions.PageRight
import androidx.compose.ui.semantics.SemanticsActions.PageUp
import androidx.compose.ui.semantics.SemanticsActions.RequestFocus
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsProperties.IsSensitiveData
import androidx.compose.ui.semantics.SemanticsPropertiesAndroid
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyProvider
import androidx.compose.ui.semantics.UnmergedConfigComparator
import androidx.compose.ui.semantics.forEachUncoveredSemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.isHidden
import androidx.compose.ui.semantics.isImportantForAccessibility
import androidx.compose.ui.semantics.semanticsConfiguration
import androidx.compose.ui.semantics.subtreeSortedByGeometryGrouping
import androidx.compose.ui.spatial.RectManager
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.InternalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.URLSpanCache
import androidx.compose.ui.text.platform.toAccessibilitySpannableString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toRect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastJoinToString
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.trace
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
import androidx.core.view.ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE
import androidx.core.view.accessibility.AccessibilityEventCompat
import androidx.core.view.accessibility.AccessibilityManagerCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.FOCUS_ACCESSIBILITY
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.FOCUS_INPUT
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.io.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

private inline fun LayoutInfo.findClosestParentNode(
    selector: (LayoutInfo) -> Boolean
): LayoutInfo? {
    var currentParent = this.parentInfo
    while (currentParent != null) {
        if (selector(currentParent)) {
            return currentParent
        } else {
            currentParent = currentParent.parentInfo
        }
    }

    return null
}

/**
 * Host contract required by [AndroidComposeViewAccessibilityDelegateCompat] and
 * [androidx.compose.ui.contentcapture.AndroidContentCaptureManager].
 */
internal interface AndroidSemanticsHost {
    val view: View
    val density: Density
    val semanticsOwner: SemanticsOwner
    val rectManager: RectManager
    val fontFamilyResolver: FontFamily.Resolver
    val activeFocusedNode: LayoutInfo?

    fun localToScreen(localPosition: Offset): Offset

    @OptIn(ExperimentalComposeUiHostApi::class)
    fun <T : ObservationTarget> observeReads(target: T, onChanged: (T) -> Unit, block: () -> Unit)

    fun measureAndLayout(sendPointerUpdate: Boolean)

    fun semanticsIdToView(semanticsId: Int): View?

    fun dispatchInteropGenericMotionEvent(event: MotionEvent): Boolean

    fun clearFocusForAccessibility()
}

@OptIn(
    InternalTextApi::class,
    ExperimentalComposeUiApi::class,
    ExperimentalComposeUiHostApi::class,
)
internal class AndroidComposeViewAccessibilityDelegateCompat(
    private val host: AndroidSemanticsHost
) :
    AccessibilityDelegateCompat(),
    OnAttachStateChangeListener,
    AccessibilityStateChangeListener,
    TouchExplorationStateChangeListener,
    Runnable {

    private val view: View
        get() = host.view

    private val semanticsOwner: SemanticsOwner
        get() = host.semanticsOwner

    @Suppress("ConstPropertyName")
    companion object {
        /** Virtual node identifier value for invalid nodes. */
        const val InvalidId = Integer.MIN_VALUE
        const val ClassName = "android.view.View"
        const val TextFieldClassName = "android.widget.EditText"
        const val TextClassName = "android.widget.TextView"
        const val LogTag = "AccessibilityDelegate"
        const val ExtraDataTestTagKey = "androidx.compose.ui.semantics.testTag"
        const val ExtraDataIdKey = "androidx.compose.ui.semantics.id"
        const val ExtraDataShapeTypeKey = "androidx.compose.ui.semantics.shapeType"
        const val ExtraDataShapeTypeRectangle = 0
        const val ExtraDataShapeTypeRounded = 1
        const val ExtraDataShapeTypeGeneric = 2
        const val ExtraDataShapeRectKey = "androidx.compose.ui.semantics.shapeRect"
        const val ExtraDataShapeRectCornersKey = "androidx.compose.ui.semantics.shapeCorners"
        const val ExtraDataShapeRegionKey = "androidx.compose.ui.semantics.shapeRegion"

        /**
         * Intent size limitations prevent sending over a megabyte of data. Limit text length to
         * 100K characters - 200KB.
         */
        const val ParcelSafeTextLength = 100000

        /** The undefined cursor position. */
        const val AccessibilityCursorPositionUndefined = -1

        // 20 is taken from AbsSeekbar.java.
        const val AccessibilitySliderStepsCount = 20

        const val CONTENT_CHANGE_TYPE_CHECKED = AccessibilityEvent.CONTENT_CHANGE_TYPE_CHECKED

        /**
         * Timeout to determine whether a text selection changed event and the pending text
         * traversed event could be resulted from the same traverse action.
         */
        const val TextTraversedEventTimeoutMillis: Long = 1000
        private val AccessibilityActionsResourceIds =
            intListOf(
                R.id.accessibility_custom_action_0,
                R.id.accessibility_custom_action_1,
                R.id.accessibility_custom_action_2,
                R.id.accessibility_custom_action_3,
                R.id.accessibility_custom_action_4,
                R.id.accessibility_custom_action_5,
                R.id.accessibility_custom_action_6,
                R.id.accessibility_custom_action_7,
                R.id.accessibility_custom_action_8,
                R.id.accessibility_custom_action_9,
                R.id.accessibility_custom_action_10,
                R.id.accessibility_custom_action_11,
                R.id.accessibility_custom_action_12,
                R.id.accessibility_custom_action_13,
                R.id.accessibility_custom_action_14,
                R.id.accessibility_custom_action_15,
                R.id.accessibility_custom_action_16,
                R.id.accessibility_custom_action_17,
                R.id.accessibility_custom_action_18,
                R.id.accessibility_custom_action_19,
                R.id.accessibility_custom_action_20,
                R.id.accessibility_custom_action_21,
                R.id.accessibility_custom_action_22,
                R.id.accessibility_custom_action_23,
                R.id.accessibility_custom_action_24,
                R.id.accessibility_custom_action_25,
                R.id.accessibility_custom_action_26,
                R.id.accessibility_custom_action_27,
                R.id.accessibility_custom_action_28,
                R.id.accessibility_custom_action_29,
                R.id.accessibility_custom_action_30,
                R.id.accessibility_custom_action_31,
            )
    }

    // TODO(b/272068594): The current tests assert whether this variable was set. We should instead
    //  assert the behavior that is affected based on the value set here. (Eg, If we have a
    //  previously hovered item, we send a hover exit event when a new item is hovered).
    /** Virtual view id for the currently hovered logical item. */
    @VisibleForTesting internal var hoveredVirtualViewId = InvalidId

    /** Whether hover enter/move was last forwarded to an interop view in `AndroidViewsHandler`. */
    private var isHoveringInteropView: Boolean = false

    // We could use UiAutomation.OnAccessibilityEventListener, but the tests were
    // flaky, so we use this callback to test accessibility events.
    @VisibleForTesting
    internal var onSendAccessibilityEvent: (AccessibilityEvent) -> Boolean = {
        view.parent.requestSendAccessibilityEvent(view, it)
    }

    // AndroidComposeView shares the accessibility and clipboard managers of its
    // ComposeViewContext. Other hosts get their own, created on first use.
    private var ownAccessibilityManager: AccessibilityManager? = null

    private val accessibilityManager: AccessibilityManager
        get() =
            composeViewContext?.accessibilityManager?.accessibilityManager
                ?: ownAccessibilityManager
                ?: (view.context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                        as AccessibilityManager)
                    .also { ownAccessibilityManager = it }

    @Suppress("DEPRECATION") private var ownClipboardManager: ClipboardManager? = null

    @Suppress("DEPRECATION")
    private val clipboardManager: ClipboardManager
        get() =
            composeViewContext?.clipboardManager
                ?: ownClipboardManager
                ?: AndroidClipboardManager(view.context).also { ownClipboardManager = it }

    internal var accessibilityForceEnabledForTesting = false
        set(value) {
            field = value
            currentSemanticsNodesInvalidated = true
        }

    /**
     * Delay before dispatching a recurring accessibility event in milliseconds. This delay
     * guarantees that a recurring event will be send at most once during the
     * [SendRecurringAccessibilityEventsIntervalMillis] time frame.
     */
    internal var SendRecurringAccessibilityEventsIntervalMillis = 100L

    private var _enabledServices: List<AccessibilityServiceInfo>? = null

    private fun resetEnabledAccessibilityServiceList() {
        _enabledServices = null
    }

    // Only AndroidComposeView is known to keep its ComposeViewContext's accessibility state
    // updated while it is attached. Other hosts listen to the AccessibilityManager themselves
    // (see onViewAttachedToWindow), so this must not change between attach and detach.
    private val composeViewContext: ComposeViewContext?
        get() = (view as? AndroidComposeView)?.composeViewContext

    private val enabledServices: List<AccessibilityServiceInfo>
        get() =
            composeViewContext?.enabledServices
                ?: _enabledServices
                ?: accessibilityManager
                    .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    .also { _enabledServices = it }

    private val isAccessibilityEnabled: Boolean
        get() = composeViewContext?.isAccessibilityEnabled ?: accessibilityManager.isEnabled

    /**
     * True if any accessibility service enabled in the system, except the UIAutomator (as it
     * doesn't appear in the list of enabled services)
     */
    internal val isEnabled: Boolean
        get() =
            accessibilityForceEnabledForTesting ||
                // checking the list allows us to filter out the UIAutomator which doesn't appear in
                // it.
                (isAccessibilityEnabled && enabledServices.isNotEmpty())

    /**
     * True if accessibility service with the touch exploration (e.g. Talkback) is enabled in the
     * system. Note that UIAutomator doesn't request touch exploration therefore returns false
     */
    internal val isTouchExplorationEnabled
        get() =
            accessibilityForceEnabledForTesting ||
                (isAccessibilityEnabled &&
                    (composeViewContext?.isTouchExplorationEnabled
                        ?: accessibilityManager.isTouchExplorationEnabled))

    internal var requestFromAccessibilityToolForTesting: Boolean? = null

    /**
     * Handler returns non-null ONLY when [view] is attached.
     *
     * Callers should not cache this value. Null means that we are not attached and don't need to
     * process.
     */
    private val handler: Handler?
        get() = view.handler

    private var nodeProvider = ComposeAccessibilityNodeProvider()

    private var accessibilityFocusedVirtualViewId = InvalidId
    private var focusedVirtualViewId = InvalidId
    // Virtual view id of the node whose input focus gain was last reported with TYPE_VIEW_FOCUSED
    // while the node was visible to the user. Reset as soon as that node no longer holds input
    // focus, so a node that keeps focus while it scrolls out of and back into the viewport is
    // reported only once.
    private var reportedFocusedVirtualViewId = InvalidId
    private var currentlyAccessibilityFocusedANI: AccessibilityNodeInfoCompat? = null
    private var currentlyFocusedANI: AccessibilityNodeInfoCompat? = null
    private var sendingFocusAffectingEvent = false
    private val pendingHorizontalScrollEvents = MutableIntObjectMap<ScrollAxisRange>()
    private val pendingVerticalScrollEvents = MutableIntObjectMap<ScrollAxisRange>()

    // For actionIdToId and labelToActionId, the keys are the virtualViewIds. The value of
    // actionIdToLabel holds assigned custom action id to custom action label mapping. The
    // value of labelToActionId holds custom action label to assigned custom action id mapping.
    @VisibleForTesting
    internal val actionIdToLabel = MutableIntObjectMap<MutableIntObjectMap<CharSequence>>(0)
    @VisibleForTesting
    internal val labelToActionId = MutableIntObjectMap<MutableObjectIntMap<CharSequence>>(0)
    private var accessibilityCursorPosition = AccessibilityCursorPositionUndefined

    // We hold this node id to reset the [accessibilityCursorPosition] to undefined when
    // traversal with granularity switches to the next node
    private var previousTraversedNode: Int? = null
    private val subtreeChangedLayoutNodes = ArraySet<LayoutInfo>()
    // When false, the bounds update notification can be scheduled. When true, it has already been
    // scheduled.
    private var boundsUpdateNotified = false
    // The time (SystemClock.uptimeMillis()) that the bounds was last updated for accessibility.
    // Used to regulate when the next one should be targeted as it should arrive no less than 100ms
    // after the last one.
    private var lastBoundsUpdateNotification = 0L
    private var currentSemanticsNodesInvalidated = true

    private class PendingTextTraversedEvent(
        val node: SemanticsNode,
        val action: Int,
        val granularity: Int,
        val fromIndex: Int,
        val toIndex: Int,
        val traverseTime: Long,
    )

    private var pendingTextTraversedEvent: PendingTextTraversedEvent? = null

    /**
     * Up to date semantics nodes in pruned semantics tree. It always reflects the current semantics
     * tree. They key is the virtual view id(the root node has a key of
     * AccessibilityNodeProviderCompat.HOST_VIEW_ID and other node has a key of its id).
     */
    private var currentSemanticsNodes: IntObjectMap<AdjustedSemanticsNode> = intObjectMapOf()
        @OptIn(ExperimentalComposeUiApi::class)
        get() {
            if (currentSemanticsNodesInvalidated) { // first instance of retrieving all nodes
                currentSemanticsNodesInvalidated = false
                // Default capacity chosen to accommodate common scenarios
                val nodes = MutableIntObjectMap<AdjustedSemanticsNode>(48)
                val rootId = semanticsOwner.rootInfo.semanticsId
                semanticsOwner.forEachUncoveredSemanticsNode {
                    node,
                    left,
                    top,
                    right,
                    bottom,
                    hidden ->
                    val virtualViewId =
                        if (node.id == rootId) AccessibilityNodeProviderCompat.HOST_VIEW_ID
                        else node.id
                    nodes[virtualViewId] =
                        AdjustedSemanticsNode(node, IntRect(left, top, right, bottom), hidden)
                }
                field = nodes
                if (isEnabled) {
                    setTraversalValues(field, idToBeforeMap, idToAfterMap, view.context.resources)
                }
            }
            return field
        }

    private var paneDisplayed = MutableIntSet()

    internal var idToBeforeMap = MutableIntIntMap()
    internal var idToAfterMap = MutableIntIntMap()
    internal val ExtraDataTestTraversalBeforeVal =
        @Suppress("SpellCheckingInspection")
        "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
    internal val ExtraDataTestTraversalAfterVal =
        @Suppress("SpellCheckingInspection")
        "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALAFTER_VAL"

    private val urlSpanCache = URLSpanCache()

    // previousSemanticsNodes holds the previous pruned semantics tree so that we can compare the
    // current and previous trees in onSemanticsChange(). We use SemanticsNodeCopy here because
    // SemanticsNode's children are dynamically generated and always reflect the current children.
    // We need to keep a copy of its old structure for comparison.
    private var previousSemanticsNodes: MutableIntObjectMap<SemanticsNodeCopy> =
        mutableIntObjectMapOf()
    private var previousSemanticsRoot: SemanticsNodeCopy? = null
    private var checkingForSemanticsChanges = false

    // A mapping from semantics node IDs to the local drawing order (among the children of a single
    // parent) of the corresponding layout nodes.
    @VisibleForTesting internal val drawingOrder = MutableIntIntMap(0)

    // Used in Runnable and cached in the class instance so it doesn't have to be allocated on
    // every call.
    private val subtreeChangedSemanticsNodesIds = MutableIntSet()

    private var accessibilityListenersRegistered = false

    init {
        // Remove callbacks that rely on view being attached to a window when we become
        // detached.
        view.addOnAttachStateChangeListener(this)
        if (composeViewContext == null && view.isAttachedToWindow) {
            registerAccessibilityListeners()
        }
    }

    private fun registerAccessibilityListeners() {
        if (accessibilityListenersRegistered) return
        accessibilityListenersRegistered = true
        // Whenever the window is reattached, clear the cached `enabledServices` list in case
        // there have been changes while the window was detached that the listeners might not catch.
        resetEnabledAccessibilityServiceList()
        accessibilityManager.addAccessibilityStateChangeListener(this)
        accessibilityManager.addTouchExplorationStateChangeListener(this)
    }

    override fun onViewAttachedToWindow(view: View) {
        if (composeViewContext == null) {
            registerAccessibilityListeners()
        }
    }

    override fun onViewDetachedFromWindow(view: View) {
        // TODO: b/498432814 - Handler shouldn't be null on detach; investigate re-entrant
        //  detachment to see if handler? can be removed.
        view.removeCallbacks(this)
        handler?.removeCallbacks(this)
        handler?.removeCallbacks(semanticsChangeChecker)
        boundsUpdateNotified = false
        checkingForSemanticsChanges = false
        isHoveringInteropView = false
        actionIdToLabel.clear()
        labelToActionId.clear()
        drawingOrder.clear()
        subtreeChangedLayoutNodes.clear()
        pendingHorizontalScrollEvents.clear()
        pendingVerticalScrollEvents.clear()
        scrollObservationScopes.fastForEach { it.pixelScrollDelta = Offset.Zero }
        if (composeViewContext == null && accessibilityListenersRegistered) {
            accessibilityListenersRegistered = false
            accessibilityManager.removeAccessibilityStateChangeListener(this)
            accessibilityManager.removeTouchExplorationStateChangeListener(this)
        }
    }

    override fun onAccessibilityStateChanged(enabled: Boolean) {
        resetEnabledAccessibilityServiceList()
    }

    override fun onTouchExplorationStateChanged(enabled: Boolean) {
        if (!enabled) {
            isHoveringInteropView = false
        }
        resetEnabledAccessibilityServiceList()
    }

    /**
     * Returns true if there is any semantics node in the tree that can scroll in the given
     * [orientation][vertical] and [direction] at the given [position] in the view associated with
     * this delegate.
     *
     * @param direction The direction to check for scrolling: <0 means scrolling left or up, >0
     *   means scrolling right or down.
     * @param position The position in the view to check in view-local coordinates.
     */
    internal fun canScroll(vertical: Boolean, direction: Int, position: Offset): Boolean {
        // Workaround for access from bg thread, it is not supported by semantics (b/298159434)
        if (Looper.getMainLooper().thread != Thread.currentThread()) {
            return false
        }

        return canScroll(currentSemanticsNodes, vertical, direction, position)
    }

    private fun canScroll(
        currentSemanticsNodes: IntObjectMap<AdjustedSemanticsNode>,
        vertical: Boolean,
        direction: Int,
        position: Offset,
    ): Boolean {
        // No down event has occurred yet which gives us a location to hit test.
        if (position == Offset.Unspecified || !position.isValid()) return false

        val scrollRangeProperty =
            when (vertical) {
                true -> SemanticsProperties.VerticalScrollAxisRange
                false -> SemanticsProperties.HorizontalScrollAxisRange
            }

        var foundNode = false
        currentSemanticsNodes.forEachValue { node ->
            // Only consider nodes that are under the touch event. Checks the adjusted bounds to
            // avoid overlapping siblings. Because position is a float (touch event can happen in-
            // between pixels), convert the int-based Android Rect to a float-based Compose Rect
            // before doing the comparison.
            if (!node.adjustedBounds.toRect().contains(position)) {
                return@forEachValue
            }

            // Using `unmergedConfig` here is okay since we iterate through all nodes anyway
            val scrollRange =
                node.semanticsNode.unmergedConfig.getOrNull(scrollRangeProperty)
                    ?: return@forEachValue

            // A node simply having scrollable semantics doesn't mean it's necessarily scrollable
            // in the given direction – it must also not be scrolled to its limit in that direction.
            var actualDirection = if (scrollRange.reverseScrolling) -direction else direction
            if (direction == 0 && scrollRange.reverseScrolling) {
                // The View implementation of canScroll* treat zero as a positive direction, so
                // this code should do the same. That means if scrolling is reversed, zero should be
                // a negative direction. The actual number doesn't matter, just its sign.
                actualDirection = -1
            }

            if (actualDirection < 0) {
                if (scrollRange.value() > 0) {
                    foundNode = true
                    return@forEachValue
                }
            } else {
                if (scrollRange.value() < scrollRange.maxValue()) {
                    foundNode = true
                    return@forEachValue
                }
            }
        }
        return foundNode
    }

    private fun isRequestFromAccessibilityTool(): Boolean {
        when (requestFromAccessibilityToolForTesting) {
            true -> return true
            false -> return false
            else ->
                return AccessibilityManagerCompat.isRequestFromAccessibilityTool(
                    accessibilityManager
                )
        }
    }

    private fun createNodeInfo(virtualViewId: Int): AccessibilityNodeInfoCompat? {
        val lifecycleOwner = composeViewContext?.lifecycleOwner ?: view.findViewTreeLifecycleOwner()
        if (lifecycleOwner?.lifecycle?.currentState == Lifecycle.State.DESTROYED) {
            return emptyNodeInfoOrNull()
        }
        val semanticsNodeWithAdjustedBounds =
            currentSemanticsNodes[virtualViewId] ?: return emptyNodeInfoOrNull()
        val semanticsNode: SemanticsNode = semanticsNodeWithAdjustedBounds.semanticsNode
        val isSensitiveData = semanticsNode.config.getOrNull(IsSensitiveData) == true
        if (isSensitiveData && !isRequestFromAccessibilityTool()) {
            return null
        }
        val info: AccessibilityNodeInfoCompat = AccessibilityNodeInfoCompat.obtain()
        info.setAccessibilityDataSensitive(isSensitiveData)
        if (virtualViewId == AccessibilityNodeProviderCompat.HOST_VIEW_ID) {
            info.setParent(view.getParentForAccessibility() as? View)
        } else {
            var parentId =
                checkPreconditionNotNull(semanticsNode.parent?.id) {
                    "semanticsNode $virtualViewId has null parent"
                }
            if (parentId == semanticsOwner.rootInfo.semanticsId) {
                parentId = AccessibilityNodeProviderCompat.HOST_VIEW_ID
            }
            info.setParent(view, parentId)
        }
        info.setSource(view, virtualViewId)

        info.setBoundsInScreen(boundsInScreen(semanticsNodeWithAdjustedBounds))

        populateAccessibilityNodeInfoProperties(virtualViewId, info, semanticsNode)

        return info
    }

    /**
     * There are cases when [createNodeInfo] is called when the view is already destroyed or if the
     * semantics node is removed from composition. In this case we return null.
     *
     * But looks like this is causing crash in Assistant. This happens because 1) Assistant falls
     * back to using ANIs until we implement b/393515913 and 2) there's no null check in platform's
     * code until API 35. As a workaround we will return non-null empty ANI for such use cases to
     * avoid the crash.
     *
     * This change should be reverted when b/393515913 is fixed.
     */
    private fun emptyNodeInfoOrNull(): AccessibilityNodeInfoCompat? {
        // Accessibility Manager is not enabled if this code is used by Assistant
        return if (!isAccessibilityEnabled) {
            AccessibilityNodeInfoCompat.obtain()
        } else null
    }

    private fun boundsInScreen(node: AdjustedSemanticsNode): AndroidRect {
        val boundsInRoot = node.adjustedBounds
        return toBoundsInScreen(
            left = boundsInRoot.left.toFloat(),
            top = boundsInRoot.top.toFloat(),
            right = boundsInRoot.right.toFloat(),
            bottom = boundsInRoot.bottom.toFloat(),
        )
    }

    private fun toBoundsInScreen(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ): AndroidRect {
        val topLeftInScreen: Offset = host.localToScreen(Offset(left, top))
        val bottomRightInScreen = host.localToScreen(Offset(right, bottom))

        // Due to rotation, the top left corner of the local bounds may not be the top left corner
        // of the screen bounds.
        return android.graphics.Rect(
            floor(min(topLeftInScreen.x, bottomRightInScreen.x)).toInt(),
            floor(min(topLeftInScreen.y, bottomRightInScreen.y)).toInt(),
            ceil(max(topLeftInScreen.x, bottomRightInScreen.x)).toInt(),
            ceil(max(topLeftInScreen.y, bottomRightInScreen.y)).toInt(),
        )
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun populateAccessibilityNodeInfoProperties(
        virtualViewId: Int,
        info: AccessibilityNodeInfoCompat,
        semanticsNode: SemanticsNode,
    ) {
        val resources = view.context.resources
        val isInMergingHiddenSubtree =
            currentSemanticsNodes[virtualViewId]?.isInMergingHiddenSubtree == true

        // set classname
        info.className = ClassName

        // Set a classname for text nodes before setting a classname based on a role ensuring that
        // the latter if present wins (see b/343392125)
        if (semanticsNode.unmergedConfig.contains(SemanticsProperties.EditableText)) {
            info.className = TextFieldClassName
        }
        if (semanticsNode.unmergedConfig.contains(SemanticsProperties.Text)) {
            info.className = TextClassName
        }
        val accessibilityChildren = mutableListOf<SemanticsNode>()
        semanticsNode.collectAccessibilityChildren(accessibilityChildren)
        val role = semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.Role)
        role?.let {
            if (semanticsNode.isFake || accessibilityChildren.isEmpty()) {
                if (role == Role.Tab) {
                    info.roleDescription = resources.getString(R.string.tab)
                } else if (role == Role.Switch) {
                    info.roleDescription = resources.getString(R.string.switch_role)
                } else {
                    val className = role.toLegacyClassName()
                    // Images are often minor children of larger widgets, so we only want to
                    // announce the Image role when the image itself is focusable.
                    if (
                        role != Role.Image ||
                            semanticsNode.isUnmergedLeafNode ||
                            semanticsNode.unmergedConfig.isMergingSemanticsOfDescendants
                    ) {
                        info.className = className
                    }
                }
            }
        }

        info.packageName = view.context.packageName

        // This property exists to distinguish semantically meaningful nodes from purely structural
        // or decorative UI elements.  Most nodes are considered important, except:
        // * Invisible nodes.
        // * Non-merging nodes with only non-accessibility-speakable properties.
        //     * Of the built-in ones, the key example is testTag.
        //     * Custom SemanticsPropertyKeys defined outside the UI package
        //       are also non-speakable.
        // * Non-merging nodes that are empty: notably, clearAndSetSemantics {}
        //   and the root of the SemanticsNode tree.
        info.isImportantForAccessibility = semanticsNode.isImportantForAccessibility

        val isRequestFromAccessibilityTool = isRequestFromAccessibilityTool()
        var childDrawingOrder = 0
        val isTraversalGroup =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.IsTraversalGroup) ?: false
        val isMerging = semanticsNode.unmergedConfig.isMergingSemanticsOfDescendants
        val childrenSize = accessibilityChildren.size

        if (isTraversalGroup && isMerging && childrenSize > 1) {
            val sortedChildren = getSortedChildren(accessibilityChildren)
            for (i in 0 until childrenSize) {
                val child = sortedChildren[i]
                val childNodeWithBounds = currentSemanticsNodes[child.id]
                if (childNodeWithBounds != null && child.id != View.NO_ID) {
                    addChildToNodeInfo(
                        childNodeWithBounds,
                        info,
                        isRequestFromAccessibilityTool,
                        childDrawingOrder,
                    )
                    childDrawingOrder++
                }
            }
        } else {
            accessibilityChildren.fastForEach { child ->
                val childNodeWithBounds = currentSemanticsNodes[child.id]
                if (childNodeWithBounds != null && child.id != View.NO_ID) {
                    addChildToNodeInfo(
                        childNodeWithBounds,
                        info,
                        isRequestFromAccessibilityTool,
                        childDrawingOrder,
                    )
                    childDrawingOrder++
                }
            }
        }

        // Manage internal accessibility focus state.
        if (virtualViewId == accessibilityFocusedVirtualViewId) {
            info.isAccessibilityFocused = true
            info.addAction(AccessibilityActionCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        } else {
            info.isAccessibilityFocused = false
            info.addAction(AccessibilityActionCompat.ACTION_ACCESSIBILITY_FOCUS)
        }

        setText(semanticsNode, info)
        setContentInvalid(semanticsNode, info)
        info.stateDescription = getInfoStateDescriptionOrNull(semanticsNode, resources)
        info.isCheckable = getInfoIsCheckable(semanticsNode)

        val toggleState =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.ToggleableState)
        // TODO(b/406574577): Remove suppression once 1.17.0 stable is released.
        @Suppress("DEPRECATION")
        toggleState?.let {
            if (toggleState == ToggleableState.On) {
                info.isChecked = true
            } else if (toggleState == ToggleableState.Off) {
                info.isChecked = false
            }
        }
        semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.Selected)?.let {
            if (role == Role.Tab) {
                // Tab in native android uses selected property
                info.isSelected = it
            } else {
                // TODO(b/406574577): Remove suppression once 1.17.0 stable is released.
                @Suppress("DEPRECATION")
                info.isChecked = it
            }
        }

        if (
            !semanticsNode.unmergedConfig.isMergingSemanticsOfDescendants ||
                // we don't emit fake nodes for nodes without children, therefore we should assign
                // content description for such nodes
                accessibilityChildren.isEmpty()
        ) {
            info.contentDescription =
                semanticsNode.unmergedConfig
                    .getOrNull(SemanticsProperties.ContentDescription)
                    ?.firstOrNull()
        }

        // Map testTag to resourceName if testTagsAsResourceId == true (which can be set by an
        // ancestor)
        val testTag = semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.TestTag)
        if (testTag != null) {
            val key = SemanticsPropertiesAndroid.TestTagsAsResourceId
            val testTagsAsResourceId =
                if (semanticsNode.unmergedConfig.contains(key)) {
                    semanticsNode.unmergedConfig[key]
                } else {
                    val ancestor =
                        semanticsNode.layoutInfo.findClosestParentNode {
                            it.semanticsConfiguration?.contains(key) == true
                        }
                    ancestor?.semanticsConfiguration?.getOrNull(key) ?: false
                }

            if (testTagsAsResourceId) {
                info.viewIdResourceName = testTag
            }
        }

        val hintText = semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.HintText)
        if (hintText != null) {
            info.hintText = hintText
        }

        semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.Heading)?.let {
            info.isHeading = true
        }

        semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.TextEntryKey)?.let {
            info.isTextEntryKey = true
        }

        // Drawing order is not applicable for the root node.
        if (virtualViewId != AccessibilityNodeProviderCompat.HOST_VIEW_ID) {
            val drawingOrderForNode = drawingOrder.getOrDefault(semanticsNode.id, -1)
            if (drawingOrderForNode != -1) {
                info.drawingOrder = drawingOrderForNode
            } else {
                Log.w(
                    LogTag,
                    "Drawing order is not available, was AccessibilityNodeInfo requested " +
                        "for a child node before its parent?",
                )
            }
        }

        info.isPassword =
            semanticsNode.unmergedConfig.contains(SemanticsProperties.Password) &&
                semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.IsPasswordObfuscated) !=
                    false
        info.isEditable =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.IsEditable) == true
        info.maxTextLength =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.MaxTextLength) ?: -1
        info.isEnabled = semanticsNode.enabled()
        info.isFocusable = semanticsNode.unmergedConfig.contains(SemanticsProperties.Focused)
        if (info.isFocusable) {
            info.isFocused = semanticsNode.unmergedConfig[SemanticsProperties.Focused]
            if (info.isFocused) {
                info.addAction(AccessibilityNodeInfoCompat.ACTION_CLEAR_FOCUS)
                focusedVirtualViewId = virtualViewId
            } else {
                info.addAction(AccessibilityNodeInfoCompat.ACTION_FOCUS)
            }
        }

        // Mark invisible nodes
        info.isVisibleToUser = !(semanticsNode.isHidden || isInMergingHiddenSubtree)
        if (ComposeUiFlags.isAccessibilityShouldIncludeOffscreenChildrenEnabled) {
            // We started to report more nodes on the edges of scrollable containers, and we don't
            // use clip bounds for them. Therefore, we mark them as invisible to user to signal this
            // information to the accessibility services.
            info.setInvisibleIfEmptyBounds(
                if (semanticsNode.isFake) semanticsNode.parent!! else semanticsNode
            )
        }

        semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.LiveRegion)?.let {
            info.liveRegion =
                when (it) {
                    LiveRegionMode.Polite -> ACCESSIBILITY_LIVE_REGION_POLITE
                    LiveRegionMode.Assertive -> ACCESSIBILITY_LIVE_REGION_ASSERTIVE
                    else -> ACCESSIBILITY_LIVE_REGION_POLITE
                }
        }
        info.isClickable = false
        semanticsNode.unmergedConfig.getOrNull(SemanticsActions.OnClick)?.let {
            // Selectable tabs and radio buttons that are already selected cannot be selected again
            // so they should not be exposed as clickable.
            val isSelected =
                semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.Selected) == true
            val isRadioButtonOrTab = role == Role.Tab || role == Role.RadioButton
            info.isClickable = !isRadioButtonOrTab || (isRadioButtonOrTab && !isSelected)
            if (semanticsNode.enabled() && info.isClickable) {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, it.label)
                )
            }
        }
        info.isLongClickable = false
        semanticsNode.unmergedConfig.getOrNull(SemanticsActions.OnLongClick)?.let {
            info.isLongClickable = true
            if (semanticsNode.enabled()) {
                info.addAction(
                    AccessibilityActionCompat(
                        AccessibilityNodeInfoCompat.ACTION_LONG_CLICK,
                        it.label,
                    )
                )
            }
        }

        // The config will contain this action only if there is a text selection at the moment.
        semanticsNode.unmergedConfig.getOrNull(SemanticsActions.CopyText)?.let {
            info.addAction(
                AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_COPY, it.label)
            )
        }
        if (semanticsNode.enabled()) {
            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.SetText)?.let {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_SET_TEXT, it.label)
                )
            }

            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.OnImeAction)?.let {
                info.addAction(
                    AccessibilityActionCompat(android.R.id.accessibilityActionImeEnter, it.label)
                )
            }

            // The config will contain this action only if there is a text selection at the moment.
            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.CutText)?.let {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CUT, it.label)
                )
            }

            // The config will contain the action anyway, therefore we check the clipboard text to
            // decide whether to add the action to the node or not.
            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.PasteText)?.let {
                if (info.isFocused && clipboardManager.hasText()) {
                    info.addAction(
                        AccessibilityActionCompat(
                            AccessibilityNodeInfoCompat.ACTION_PASTE,
                            it.label,
                        )
                    )
                }
            }
        }

        val text = getIterableTextForAccessibility(semanticsNode)
        if (!text.isNullOrEmpty()) {
            info.setTextSelection(
                getAccessibilitySelectionStart(semanticsNode),
                getAccessibilitySelectionEnd(semanticsNode),
            )
            val setSelectionAction =
                semanticsNode.unmergedConfig.getOrNull(SemanticsActions.SetSelection)
            // ACTION_SET_SELECTION should be provided even when SemanticsActions.SetSelection
            // semantics action is not provided by the component
            info.addAction(
                AccessibilityActionCompat(
                    AccessibilityNodeInfoCompat.ACTION_SET_SELECTION,
                    setSelectionAction?.label,
                )
            )
            info.addAction(AccessibilityNodeInfoCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY)
            info.addAction(AccessibilityNodeInfoCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY)
            info.movementGranularities =
                AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_CHARACTER or
                    AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_WORD or
                    AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PARAGRAPH
            // We only traverse the text when contentDescription is not set.
            val contentDescription =
                semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.ContentDescription)
            if (
                contentDescription.isNullOrEmpty() &&
                    semanticsNode.unmergedConfig.contains(SemanticsActions.GetTextLayoutResult) &&
                    // Talkback does not handle below granularities for text field (which includes
                    // label/hint) when text field is not in focus
                    !semanticsNode.excludeLineAndPageGranularities()
            ) {
                info.movementGranularities =
                    info.movementGranularities or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_LINE or
                        AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PAGE
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val extraDataKeys: MutableList<String> = mutableListOf()
            extraDataKeys.add(ExtraDataIdKey)
            if (
                !info.text.isNullOrEmpty() &&
                    semanticsNode.unmergedConfig.contains(SemanticsActions.GetTextLayoutResult)
            ) {
                extraDataKeys.add(EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)
            }
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                    Api37Impl.hasExtraDataRenderingInfo(info, semanticsNode)
            ) {
                extraDataKeys.add(EXTRA_DATA_RENDERING_INFO_KEY)
            }
            if (semanticsNode.unmergedConfig.contains(SemanticsProperties.TestTag)) {
                extraDataKeys.add(ExtraDataTestTagKey)
            }
            if (semanticsNode.unmergedConfig.contains(SemanticsProperties.Shape)) {
                extraDataKeys.add(ExtraDataShapeTypeKey)
                extraDataKeys.add(ExtraDataShapeRectKey)
                extraDataKeys.add(ExtraDataShapeRectCornersKey)
                extraDataKeys.add(ExtraDataShapeRegionKey)
            }

            semanticsNode._unmergedConfig.forEachAccessibilityExtraKey { key ->
                key.accessibilityExtraKey?.let { extraDataKeys.add(it) }
            }

            info.availableExtraData = extraDataKeys
        }

        val rangeInfo =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        if (rangeInfo != null) {
            if (semanticsNode.unmergedConfig.contains(SemanticsActions.SetProgress)) {
                info.className = "android.widget.SeekBar"
            } else {
                info.className = "android.widget.ProgressBar"
            }
            if (rangeInfo !== ProgressBarRangeInfo.Indeterminate) {
                info.rangeInfo =
                    AccessibilityNodeInfoCompat.RangeInfoCompat.obtain(
                        AccessibilityNodeInfoCompat.RangeInfoCompat.RANGE_TYPE_FLOAT,
                        rangeInfo.range.start,
                        rangeInfo.range.endInclusive,
                        rangeInfo.current,
                    )
            }
            if (
                semanticsNode.unmergedConfig.contains(SemanticsActions.SetProgress) &&
                    semanticsNode.enabled()
            ) {
                if (
                    rangeInfo.current <
                        rangeInfo.range.endInclusive.coerceAtLeast(rangeInfo.range.start)
                ) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                }
                if (
                    rangeInfo.current >
                        rangeInfo.range.start.coerceAtMost(rangeInfo.range.endInclusive)
                ) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                }
            }
        }
        addSetProgressAction(info, semanticsNode)

        setCollectionInfo(semanticsNode, info)
        setCollectionItemInfo(semanticsNode, info)

        // Will the scrollable scroll when ACTION_SCROLL_FORWARD is performed?
        fun ScrollAxisRange.canScrollForward(): Boolean {
            return value() < maxValue() && !reverseScrolling || value() > 0f && reverseScrolling
        }

        // Will the scrollable scroll when ACTION_SCROLL_BACKWARD is performed?
        fun ScrollAxisRange.canScrollBackward(): Boolean {
            return value() > 0f && !reverseScrolling || value() < maxValue() && reverseScrolling
        }

        val xScrollState =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)
        val scrollAction = semanticsNode.unmergedConfig.getOrNull(SemanticsActions.ScrollBy)
        if (xScrollState != null && scrollAction != null) {
            // Talkback defines SCROLLABLE_ROLE_FILTER_FOR_DIRECTION_NAVIGATION, so we need to
            // assign a role for auto scroll to work. Node with collectionInfo resolved by
            // Talkback to ROLE_LIST and supports autoscroll too
            if (!semanticsNode.hasCollectionInfo()) {
                info.className = "android.widget.HorizontalScrollView"
            }
            if (xScrollState.maxValue() > 0f) {
                info.isScrollable = true
            }
            if (semanticsNode.enabled()) {
                if (xScrollState.canScrollForward()) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                    info.addAction(
                        if (!semanticsNode.isRtl) {
                            AccessibilityActionCompat.ACTION_SCROLL_RIGHT
                        } else {
                            AccessibilityActionCompat.ACTION_SCROLL_LEFT
                        }
                    )
                }
                if (xScrollState.canScrollBackward()) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                    info.addAction(
                        if (!semanticsNode.isRtl) {
                            AccessibilityActionCompat.ACTION_SCROLL_LEFT
                        } else {
                            AccessibilityActionCompat.ACTION_SCROLL_RIGHT
                        }
                    )
                }
            }
        }
        val yScrollState =
            semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        if (yScrollState != null && scrollAction != null) {
            // Talkback defines SCROLLABLE_ROLE_FILTER_FOR_DIRECTION_NAVIGATION, so we need to
            // assign a role for auto scroll to work. Node with collectionInfo resolved by
            // Talkback to ROLE_LIST and supports autoscroll too
            if (!semanticsNode.hasCollectionInfo()) {
                info.className = "android.widget.ScrollView"
            }
            if (yScrollState.maxValue() > 0f) {
                info.isScrollable = true
            }
            if (semanticsNode.enabled()) {
                if (yScrollState.canScrollForward()) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_DOWN)
                }
                if (yScrollState.canScrollBackward()) {
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
                    info.addAction(AccessibilityActionCompat.ACTION_SCROLL_UP)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Api29Impl.addPageActions(info, semanticsNode)
        }

        info.paneTitle = semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.PaneTitle)

        if (semanticsNode.enabled()) {
            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.Expand)?.let {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_EXPAND, it.label)
                )
            }

            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.Collapse)?.let {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_COLLAPSE, it.label)
                )
            }

            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.Dismiss)?.let {
                info.addAction(
                    AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_DISMISS, it.label)
                )
            }

            if (semanticsNode.unmergedConfig.contains(CustomActions)) {
                val customActions = semanticsNode.unmergedConfig[CustomActions]
                if (customActions.size >= AccessibilityActionsResourceIds.size) {
                    throw IllegalStateException(
                        "Can't have more than " +
                            "${AccessibilityActionsResourceIds.size} custom actions for one widget"
                    )
                }
                val currentActionIdToLabel = MutableIntObjectMap<CharSequence>(customActions.size)
                val currentLabelToActionId = mutableObjectIntMapOf<CharSequence>()
                // If this virtual node had custom action id assignment before, we try to keep the
                // id
                // unchanged for the same action (identified by action label). This way, we can
                // minimize the influence of custom action change between custom actions are
                // presented to the user and actually performed.
                if (labelToActionId.containsKey(virtualViewId)) {
                    val oldLabelToActionId = labelToActionId[virtualViewId]
                    val availableIds =
                        mutableIntListOf().apply {
                            AccessibilityActionsResourceIds.forEach { add(it) }
                        }
                    val unassignedActions = mutableListOf<CustomAccessibilityAction>()
                    customActions.fastForEach { action ->
                        if (oldLabelToActionId!!.contains(action.label)) {
                            val actionId = oldLabelToActionId[action.label]
                            currentActionIdToLabel.put(actionId, action.label)
                            currentLabelToActionId[action.label] = actionId
                            availableIds.remove(actionId)
                            info.addAction(AccessibilityActionCompat(actionId, action.label))
                        } else {
                            unassignedActions.add(action)
                        }
                    }
                    unassignedActions.fastForEachIndexed { index, action ->
                        val actionId = availableIds[index]
                        currentActionIdToLabel.put(actionId, action.label)
                        currentLabelToActionId[action.label] = actionId
                        info.addAction(AccessibilityActionCompat(actionId, action.label))
                    }
                } else {
                    customActions.fastForEachIndexed { index, action ->
                        val actionId = AccessibilityActionsResourceIds[index]
                        currentActionIdToLabel.put(actionId, action.label)
                        currentLabelToActionId[action.label] = actionId
                        info.addAction(AccessibilityActionCompat(actionId, action.label))
                    }
                }
                actionIdToLabel.put(virtualViewId, currentActionIdToLabel)
                labelToActionId.put(virtualViewId, currentLabelToActionId)
            }
        }

        info.isScreenReaderFocusable =
            isScreenReaderFocusable(semanticsNode, resources, isInMergingHiddenSubtree)

        // `beforeId` refers to the semanticsId that should be read before this `virtualViewId`.
        val beforeId = idToBeforeMap.getOrDefault(virtualViewId, -1)
        if (beforeId != -1) {
            val beforeView = host.semanticsIdToView(beforeId)
            if (beforeView != null) {
                // If the node that should come before this one is a view, we want to pass in the
                // "before" view itself, resolved via `semanticsIdToView`.
                info.setTraversalBefore(beforeView)
            } else {
                // Otherwise, we'll set the "before" value by passing in the semanticsId.
                info.setTraversalBefore(view, beforeId)
            }
            addExtraDataToAccessibilityNodeInfoHelper(
                virtualViewId,
                info,
                ExtraDataTestTraversalBeforeVal,
                null,
            )
        }

        val afterId = idToAfterMap.getOrDefault(virtualViewId, -1)
        if (afterId != -1) {
            val afterView = host.semanticsIdToView(afterId)
            // Specially use `traversalAfter` value if the node after is a View,
            // as expressing the order using traversalBefore in this case would require mutating the
            // View itself, which is not under Compose's full control.
            if (afterView != null) {
                info.setTraversalAfter(afterView)
                addExtraDataToAccessibilityNodeInfoHelper(
                    virtualViewId,
                    info,
                    ExtraDataTestTraversalAfterVal,
                    null,
                )
            }
        }

        // set the className provided through the [SemanticsPropertyReceiver.accessibilityClassName]
        // as a last step to ensure it overrides a classname derived from other semantics properties
        semanticsNode.unmergedConfig
            .getOrNull(SemanticsPropertiesAndroid.AccessibilityClassName)
            ?.let { info.className = it }
    }

    private fun getSortedChildren(children: List<SemanticsNode>): Array<SemanticsNode> {
        val size = children.size
        return Array(size) { children[it] }.apply { sortWith(UnmergedConfigComparator) }
    }

    private fun addChildToNodeInfo(
        childNodeWithBounds: AdjustedSemanticsNode,
        info: AccessibilityNodeInfoCompat,
        isRequestFromAccessibilityTool: Boolean,
        childDrawingOrder: Int,
    ) {
        val child = childNodeWithBounds.semanticsNode
        val holder = host.semanticsIdToView(child.id)
        if (holder != null) {
            info.addChild(holder)
        } else {
            val childHasSensitiveData = child.config.getOrNull(IsSensitiveData) == true
            // If the child has isSensitiveData=true then the node request must come
            // from an accessibility tool in order for the child to be included.
            if (isRequestFromAccessibilityTool || !childHasSensitiveData) {
                info.addChild(view, child.id)
            }
        }
        // The children are already ordered by the drawing order at this point.
        drawingOrder.put(child.id, childDrawingOrder)
    }

    /** Set the error text for this node */
    private fun setContentInvalid(node: SemanticsNode, info: AccessibilityNodeInfoCompat) {
        if (node.unmergedConfig.contains(SemanticsProperties.Error)) {
            info.isContentInvalid = true
            info.error = node.unmergedConfig.getOrNull(SemanticsProperties.Error)
        }
    }

    /** Marks the node as not visible to user if its bounds have zero width or height */
    private fun AccessibilityNodeInfoCompat.setInvisibleIfEmptyBounds(node: SemanticsNode) {
        if (node.clippedTouchBoundsInRoot.isEmpty) isVisibleToUser = false
    }

    @OptIn(InternalTextApi::class)
    private fun AnnotatedString.toSpannableString(): SpannableString? {
        return trimToSize(
            toAccessibilitySpannableString(
                density = host.density,
                fontFamilyResolver = host.fontFamilyResolver,
                urlSpanCache = urlSpanCache,
            ),
            ParcelSafeTextLength,
        )
    }

    private fun setText(node: SemanticsNode, info: AccessibilityNodeInfoCompat) {
        info.text = getInfoText(node)?.toSpannableString()
    }

    /**
     * Returns whether this virtual view is accessibility focused.
     *
     * @return True if the view is accessibility focused.
     */
    private fun isAccessibilityFocused(virtualViewId: Int): Boolean {
        return (accessibilityFocusedVirtualViewId == virtualViewId)
    }

    /**
     * Attempts to give accessibility focus to a virtual view.
     *
     * <p>
     * A virtual view will not actually take focus if {@link AccessibilityManager#isEnabled()}
     * returns false, {@link AccessibilityManager#isTouchExplorationEnabled()} returns false, or the
     * view already has accessibility focus.
     *
     * @param virtualViewId The id of the virtual view on which to place accessibility focus.
     * @return Whether this virtual view actually took accessibility focus.
     */
    private fun requestAccessibilityFocus(virtualViewId: Int): Boolean {
        if (!isTouchExplorationEnabled) {
            return false
        }
        // TODO: Check virtual view visibility.
        if (!isAccessibilityFocused(virtualViewId)) {
            // Clear focus from the previously focused view, if applicable.
            if (accessibilityFocusedVirtualViewId != InvalidId) {
                sendEventForVirtualView(
                    accessibilityFocusedVirtualViewId,
                    AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED,
                )
            }

            // Set focus on the new view.
            accessibilityFocusedVirtualViewId = virtualViewId
            // TODO(b/272068594): Do we have to set currentlyFocusedANI object too?

            view.invalidate()
            sendEventForVirtualView(
                virtualViewId,
                AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
            )
            return true
        }
        return false
    }

    /**
     * Populates an event of the specified type with information about an item and attempts to send
     * it up through the view hierarchy.
     *
     * <p>
     * You should call this method after performing a user action that normally fires an
     * accessibility event, such as clicking on an item.
     * <pre>public performItemClick(T item) {
     *   ...
     *   sendEventForVirtualView(item.id, AccessibilityEvent.TYPE_VIEW_CLICKED)
     * }
     * </pre>
     *
     * @param virtualViewId The virtual view id for which to send an event.
     * @param eventType The type of event to send.
     * @param contentChangeType The contentChangeType of this event.
     * @param contentDescription Content description of this event.
     * @return true if the event was sent successfully.
     */
    private fun sendEventForVirtualView(
        virtualViewId: Int,
        eventType: Int,
        contentChangeType: Int? = null,
        contentDescription: List<String>? = null,
    ): Boolean {
        if (virtualViewId == InvalidId || !isEnabled) {
            return false
        }

        val event: AccessibilityEvent = createEvent(virtualViewId, eventType)
        if (contentChangeType != null) {
            event.contentChangeTypes = contentChangeType
        }
        if (contentDescription != null) {
            event.contentDescription = contentDescription.fastJoinToString(",")
        }

        return sendEvent(event)
    }

    /**
     * Send an accessibility event.
     *
     * @param event The accessibility event to send.
     * @return true if the event was sent successfully.
     */
    private fun sendEvent(event: AccessibilityEvent): Boolean {
        // only send an event if there's an enabled service listening for events of this type
        if (!isEnabled) {
            return false
        }

        if (
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
        ) {
            sendingFocusAffectingEvent = true
        }
        try {
            return onSendAccessibilityEvent.invoke(event)
        } finally {
            sendingFocusAffectingEvent = false
        }
    }

    /**
     * Constructs and returns an {@link AccessibilityEvent} populated with information about the
     * specified item.
     *
     * @param virtualViewId The virtual view id for the item for which to construct an event.
     * @param eventType The type of event to construct.
     * @return An {@link AccessibilityEvent} populated with information about the specified item.
     */
    @Suppress("DEPRECATION")
    @VisibleForTesting
    private fun createEvent(virtualViewId: Int, eventType: Int): AccessibilityEvent {
        val event: AccessibilityEvent = AccessibilityEvent.obtain(eventType)
        event.isEnabled = true
        // TODO(b/403526104) this might need to also be a proper class name
        event.className = ClassName

        // Don't allow the client to override these properties.
        event.packageName = view.context.packageName
        event.setSource(view, virtualViewId)

        if (isEnabled) {
            // populate additional information from the node
            currentSemanticsNodes[virtualViewId]?.let {
                event.isPassword =
                    it.semanticsNode.unmergedConfig.contains(SemanticsProperties.Password) &&
                        it.semanticsNode.unmergedConfig.getOrNull(
                            SemanticsProperties.IsPasswordObfuscated
                        ) != false
                AccessibilityEventCompat.setAccessibilityDataSensitive(
                    event,
                    it.semanticsNode.unmergedConfig.getOrNull(IsSensitiveData) == true,
                )
            }
        }

        return event
    }

    private fun createTextSelectionChangedEvent(
        virtualViewId: Int,
        fromIndex: Int?,
        toIndex: Int?,
        itemCount: Int?,
        text: CharSequence?,
    ): AccessibilityEvent {
        return createEvent(virtualViewId, AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED)
            .apply {
                fromIndex?.let { this.fromIndex = it }
                toIndex?.let { this.toIndex = it }
                itemCount?.let { this.itemCount = it }
                text?.let { this.text.add(it) }
            }
    }

    /**
     * Attempts to clear accessibility focus from a virtual view.
     *
     * @param virtualViewId The id of the virtual view from which to clear accessibility focus.
     * @return Whether this virtual view actually cleared accessibility focus.
     */
    private fun clearAccessibilityFocus(virtualViewId: Int): Boolean {
        if (isAccessibilityFocused(virtualViewId)) {
            accessibilityFocusedVirtualViewId = InvalidId
            currentlyAccessibilityFocusedANI = null
            view.invalidate()
            sendEventForVirtualView(
                virtualViewId,
                AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED,
            )
            return true
        }
        return false
    }

    /**
     * Performs the specified accessibility action on the virtual view.
     *
     * @param virtualViewId The identifier of the virtual view on which to perform the action.
     * @param action The action to perform.
     * @param arguments Optional arguments for the action.
     * @return `true` if the action was performed successfully, `false` otherwise.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun performActionHelper(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
        val node = currentSemanticsNodes[virtualViewId]?.semanticsNode ?: return false

        if (
            node.unmergedConfig.getOrNull(IsSensitiveData) == true &&
                !isRequestFromAccessibilityTool()
        ) {
            return false
        }

        // Actions can be performed when disabled.
        when (action) {
            AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS ->
                return requestAccessibilityFocus(virtualViewId)
            AccessibilityNodeInfoCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS ->
                return clearAccessibilityFocus(virtualViewId)
            AccessibilityNodeInfoCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY,
            AccessibilityNodeInfoCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY -> {
                if (arguments != null) {
                    val granularity =
                        arguments.getInt(
                            AccessibilityNodeInfoCompat.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT
                        )
                    val extendSelection =
                        arguments.getBoolean(
                            AccessibilityNodeInfoCompat.ACTION_ARGUMENT_EXTEND_SELECTION_BOOLEAN
                        )
                    return traverseAtGranularity(
                        node,
                        granularity,
                        action == AccessibilityNodeInfoCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY,
                        extendSelection,
                    )
                }
                return false
            }
            AccessibilityNodeInfoCompat.ACTION_SET_SELECTION -> {
                val start =
                    arguments?.getInt(
                        AccessibilityNodeInfoCompat.ACTION_ARGUMENT_SELECTION_START_INT,
                        -1,
                    ) ?: -1
                val end =
                    arguments?.getInt(
                        AccessibilityNodeInfoCompat.ACTION_ARGUMENT_SELECTION_END_INT,
                        -1,
                    ) ?: -1
                // Note: This is a little different from current android framework implementation.
                val success = setAccessibilitySelection(node, start, end, false)
                // Text selection changed event already updates the cache. so this may not be
                // necessary.
                if (success) {
                    sendEventForVirtualView(
                        semanticsNodeIdToAccessibilityVirtualNodeId(node.id),
                        AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED,
                    )
                }
                return success
            }
            AccessibilityNodeInfoCompat.ACTION_COPY -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.CopyText)?.action?.invoke()
                    ?: false
            }
        }

        if (!node.enabled()) {
            return false
        }

        // Actions can't be performed when disabled.
        when (action) {
            AccessibilityNodeInfoCompat.ACTION_CLICK -> {
                val result =
                    node.unmergedConfig.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
                return result ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD,
            AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD,
            android.R.id.accessibilityActionScrollDown,
            android.R.id.accessibilityActionScrollUp,
            android.R.id.accessibilityActionScrollRight,
            android.R.id.accessibilityActionScrollLeft -> {
                // Introduce a few shorthands:
                val scrollForward = action == AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD
                val scrollBackward = action == AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD
                val scrollLeft = action == android.R.id.accessibilityActionScrollLeft
                val scrollRight = action == android.R.id.accessibilityActionScrollRight
                val scrollUp = action == android.R.id.accessibilityActionScrollUp
                val scrollDown = action == android.R.id.accessibilityActionScrollDown

                val scrollHorizontal = scrollLeft || scrollRight || scrollForward || scrollBackward
                val scrollVertical = scrollUp || scrollDown || scrollForward || scrollBackward

                if (scrollForward || scrollBackward) {
                    val rangeInfo =
                        node.unmergedConfig.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
                    val setProgressAction =
                        node.unmergedConfig.getOrNull(SemanticsActions.SetProgress)
                    if (rangeInfo != null && setProgressAction != null) {
                        val max = rangeInfo.range.endInclusive.coerceAtLeast(rangeInfo.range.start)
                        val min = rangeInfo.range.start.coerceAtMost(rangeInfo.range.endInclusive)
                        var increment =
                            if (rangeInfo.steps > 0) {
                                (max - min) / (rangeInfo.steps + 1)
                            } else {
                                (max - min) / AccessibilitySliderStepsCount
                            }
                        if (scrollBackward) {
                            increment = -increment
                        }
                        return setProgressAction.action?.invoke(rangeInfo.current + increment)
                            ?: false
                    }
                }

                // Will the scrollable scroll when ScrollBy is invoked with the given [amount]?
                fun ScrollAxisRange.canScroll(amount: Float): Boolean {
                    return amount < 0 && value() > 0 || amount > 0 && value() < maxValue()
                }

                val fallbackViewport = node.layoutInfo.coordinates.boundsInParent().size
                val activeViewPortForScroll = getScrollViewportLength(node.unmergedConfig)

                // The lint warning text is unstable because anonymous lambdas have an autogenerated
                // name, so suppress this lint warning with @SuppressLint instead of a baseline.
                val scrollAction =
                    node.unmergedConfig.getOrNull(SemanticsActions.ScrollBy) ?: return false

                val xScrollState =
                    node.unmergedConfig.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)

                if (xScrollState != null && scrollHorizontal) {
                    var amountToScroll = (activeViewPortForScroll ?: fallbackViewport.width)

                    if (scrollLeft || scrollBackward) {
                        amountToScroll = -amountToScroll
                    }
                    if (xScrollState.reverseScrolling) {
                        amountToScroll = -amountToScroll
                    }
                    if (node.isRtl && (scrollLeft || scrollRight)) {
                        amountToScroll = -amountToScroll
                    }

                    // normal scrollable vs pageable scrollable. If a node can handle
                    // page actions it will scroll by a full page.
                    if (xScrollState.canScroll(amountToScroll)) {
                        val canPageHorizontally =
                            node.unmergedConfig.contains(PageLeft) ||
                                node.unmergedConfig.contains(PageRight)
                        return if (canPageHorizontally) {
                            val horizontalPageAction =
                                if (amountToScroll > 0) {
                                    node.unmergedConfig.getOrNull(PageRight)
                                } else {
                                    node.unmergedConfig.getOrNull(PageLeft)
                                }
                            horizontalPageAction?.action?.invoke() ?: false
                        } else {
                            scrollAction.action?.invoke(amountToScroll, 0f) ?: false
                        }
                    }
                }

                val yScrollState =
                    node.unmergedConfig.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                if (yScrollState != null && scrollVertical) {
                    var amountToScroll = (activeViewPortForScroll ?: fallbackViewport.height)

                    if (scrollUp || scrollBackward) {
                        amountToScroll = -amountToScroll
                    }
                    if (yScrollState.reverseScrolling) {
                        amountToScroll = -amountToScroll
                    }

                    // normal scrollable vs pageable scrollable. If a node can handle
                    // page actions it will scroll by a full page.
                    if (yScrollState.canScroll(amountToScroll)) {
                        val canPageVertically =
                            node.unmergedConfig.contains(PageUp) ||
                                node.unmergedConfig.contains(PageDown)
                        return if (canPageVertically) {
                            val verticalPageAction =
                                if (amountToScroll > 0) {
                                    node.unmergedConfig.getOrNull(PageDown)
                                } else {
                                    node.unmergedConfig.getOrNull(PageUp)
                                }
                            verticalPageAction?.action?.invoke() ?: false
                        } else {
                            scrollAction.action?.invoke(0f, amountToScroll) ?: false
                        }
                    }
                }

                return false
            }
            android.R.id.accessibilityActionPageUp -> {
                val pageAction = node.unmergedConfig.getOrNull(PageUp)
                return pageAction?.action?.invoke() ?: false
            }
            android.R.id.accessibilityActionPageDown -> {
                val pageAction = node.unmergedConfig.getOrNull(PageDown)
                return pageAction?.action?.invoke() ?: false
            }
            android.R.id.accessibilityActionPageLeft -> {
                val pageAction = node.unmergedConfig.getOrNull(PageLeft)
                return pageAction?.action?.invoke() ?: false
            }
            android.R.id.accessibilityActionPageRight -> {
                val pageAction = node.unmergedConfig.getOrNull(PageRight)
                return pageAction?.action?.invoke() ?: false
            }
            android.R.id.accessibilityActionSetProgress -> {
                if (
                    arguments == null ||
                        !arguments.containsKey(
                            AccessibilityNodeInfoCompat.ACTION_ARGUMENT_PROGRESS_VALUE
                        )
                ) {
                    return false
                }
                return node.unmergedConfig
                    .getOrNull(SemanticsActions.SetProgress)
                    ?.action
                    ?.invoke(
                        arguments.getFloat(
                            AccessibilityNodeInfoCompat.ACTION_ARGUMENT_PROGRESS_VALUE
                        )
                    ) ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_FOCUS -> {
                // The item might not be focusable in touch mode, so we use requestFocusFromTouch()
                // to exit touch mode before requesting focus (b/387576999).
                // Note that this causes a temporary focus shift to the view if it was not focused,
                // which is then corrected by immediately focusing the desired Composable node.
                // We considered calling super.performAccessibilityAction() which would put the
                // system in keyboard mode, but it only works when AndroidComposeView did not have
                // focus.
                if (view.isInTouchMode) view.requestFocusFromTouch()

                return node.unmergedConfig.getOrNull(RequestFocus)?.action?.invoke() ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_CLEAR_FOCUS -> {
                return if (node.unmergedConfig.getOrNull(SemanticsProperties.Focused) == true) {
                    host.clearFocusForAccessibility()
                    true
                } else {
                    false
                }
            }
            AccessibilityNodeInfoCompat.ACTION_SET_TEXT -> {
                val text =
                    arguments?.getString(
                        AccessibilityNodeInfoCompat.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE
                    )
                return node.unmergedConfig
                    .getOrNull(SemanticsActions.SetText)
                    ?.action
                    ?.invoke(AnnotatedString(text ?: "")) ?: false
            }
            android.R.id.accessibilityActionImeEnter -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.OnImeAction)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_PASTE -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.PasteText)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_CUT -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.CutText)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_EXPAND -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.Expand)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_COLLAPSE -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.Collapse)?.action?.invoke()
                    ?: false
            }
            AccessibilityNodeInfoCompat.ACTION_DISMISS -> {
                return node.unmergedConfig.getOrNull(SemanticsActions.Dismiss)?.action?.invoke()
                    ?: false
            }
            android.R.id.accessibilityActionShowOnScreen -> {
                return node.scrollOntoScreen()
            }
            // TODO: handling for other system actions
            else -> {
                val label = actionIdToLabel[virtualViewId]?.get(action) ?: return false
                val customActions = node.unmergedConfig.getOrNull(CustomActions) ?: return false
                customActions.fastForEach { customAction ->
                    if (customAction.label == label) {
                        return customAction.action()
                    }
                }
                return false
            }
        }
    }

    /**
     * Scrolls the current [SemanticsNode] into view on the screen.
     *
     * @return `true` if the node was successfully scrolled into view, `false` otherwise.
     */
    private fun SemanticsNode.scrollOntoScreen(): Boolean {
        var scrollableAncestor: SemanticsNode? = parent
        var scrollAction = scrollableAncestor?.unmergedConfig?.getOrNull(SemanticsActions.ScrollBy)
        while (scrollAction == null && scrollableAncestor != null) {
            scrollableAncestor = scrollableAncestor.parent
            scrollAction = scrollableAncestor?.unmergedConfig?.getOrNull(SemanticsActions.ScrollBy)
        }
        if (scrollableAncestor == null) {
            // there's no scrollable ancestor in the Compose hierarchy, let
            // AndroidComposeView handle it
            val rect = boundsInRoot.run {
                android.graphics.Rect(
                    floor(left).toInt(),
                    floor(top).toInt(),
                    ceil(right).roundToInt(),
                    ceil(bottom).roundToInt(),
                )
            }
            return view.requestRectangleOnScreen(rect)
        }

        var retval = false
        var accumulatedOffset = Offset.Zero

        while (scrollableAncestor != null) {
            scrollAction = scrollableAncestor.unmergedConfig.getOrNull(SemanticsActions.ScrollBy)
            if (scrollAction != null) {
                val offset = scrollDxDyForNodeVisible(scrollableAncestor, accumulatedOffset)
                val scrollOffset = adjustForReversedScrollingAndRtl(scrollableAncestor, offset)
                retval =
                    scrollAction.action?.invoke(scrollOffset.x, scrollOffset.y) == true || retval
                accumulatedOffset -= offset
            }
            scrollableAncestor = scrollableAncestor.parent
        }
        return retval
    }

    /**
     * Adjusts the given scroll [offset] based on the [scrollableAncestor]'s `reverseScrolling`
     * property and the current layout direction (RTL/LTR).
     *
     * @param scrollableAncestor The scrollable ancestor [SemanticsNode] whose properties are used
     *   for adjustment.
     * @param offset The original scroll offset to be adjusted.
     * @return The adjusted scroll offset.
     */
    private fun SemanticsNode.adjustForReversedScrollingAndRtl(
        scrollableAncestor: SemanticsNode,
        offset: Offset,
    ): Offset {
        if (offset == Offset.Zero) return offset

        var finalX = offset.x
        var finalY = offset.y

        val xScrollState =
            scrollableAncestor.unmergedConfig.getOrNull(
                SemanticsProperties.HorizontalScrollAxisRange
            )
        if (xScrollState?.reverseScrolling == true) finalX = -finalX
        if (isRtl) finalX = -finalX

        val yScrollState =
            scrollableAncestor.unmergedConfig.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        if (yScrollState?.reverseScrolling == true) finalY = -finalY

        return Offset(finalX, finalY)
    }

    /**
     * Calculates the horizontal (dx) and vertical (dy) scroll deltas required to make this
     * [SemanticsNode] fully visible within its scrollable ancestor.
     *
     * @param scrollableAncestor The scrollable ancestor [SemanticsNode] that contains this node.
     * @param offsetAdjustment An optional offset to apply to the target node's position before
     *   calculating the scroll deltas. This is useful when the target node's position has already
     *   been adjusted by previous scroll operations in a chain of nested scrollables.
     */
    private fun SemanticsNode.scrollDxDyForNodeVisible(
        scrollableAncestor: SemanticsNode,
        offsetAdjustment: Offset,
    ): Offset {
        // TalkBack expects the minimum amount of movement to fully reveal the node.
        // First, get the viewport and the target bounds in root coordinates
        val viewportInParent = scrollableAncestor.layoutInfo.coordinates.boundsInParent()
        val parentInRoot =
            scrollableAncestor.layoutInfo.coordinates.parentLayoutCoordinates?.positionInRoot()
                ?: Offset.Zero
        val outerViewport = viewportInParent.translate(parentInRoot)
        val viewport = insetViewportByContentPadding(scrollableAncestor, outerViewport)
        val target = Rect(positionInRoot + offsetAdjustment, size.toSize())

        // Given the desired scroll value to align either side of the target with the
        // viewport, what delta should we go with?
        // If we need to scroll in opposite directions for both sides, don't scroll at all.
        // Otherwise, take the delta that scrolls the least amount.
        fun scrollDelta(a: Float, b: Float): Float =
            if (sign(a) == sign(b)) if (abs(a) < abs(b)) a else b else 0f

        val dx = scrollDelta(target.left - viewport.left, target.right - viewport.right)
        val dy = scrollDelta(target.top - viewport.top, target.bottom - viewport.bottom)

        return Offset(dx, dy)
    }

    /**
     * Insets the [viewport] of [scrollableAncestor] by its `beforeContentPadding` and
     * `afterContentPadding` (if provided via [getScrollViewportPadding]), accounting for
     * `reverseScrolling` and layout direction (RTL/LTR).
     */
    private fun insetViewportByContentPadding(
        scrollableAncestor: SemanticsNode,
        viewport: Rect,
    ): Rect {
        val viewportPadding =
            getScrollViewportPadding(scrollableAncestor.unmergedConfig) ?: return viewport
        val xScrollState =
            scrollableAncestor.unmergedConfig.getOrNull(
                SemanticsProperties.HorizontalScrollAxisRange
            )
        val yScrollState =
            scrollableAncestor.unmergedConfig.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
        var leftPadding = 0f
        var rightPadding = 0f
        var topPadding = 0f
        var bottomPadding = 0f
        if (xScrollState != null) {
            val reverse = xScrollState.reverseScrolling != scrollableAncestor.isRtl
            leftPadding =
                if (reverse) {
                    viewportPadding.afterContentPadding
                } else {
                    viewportPadding.beforeContentPadding
                }
            rightPadding =
                if (reverse) {
                    viewportPadding.beforeContentPadding
                } else {
                    viewportPadding.afterContentPadding
                }
        }
        if (yScrollState != null) {
            topPadding =
                if (yScrollState.reverseScrolling) {
                    viewportPadding.afterContentPadding
                } else {
                    viewportPadding.beforeContentPadding
                }
            bottomPadding =
                if (yScrollState.reverseScrolling) {
                    viewportPadding.beforeContentPadding
                } else {
                    viewportPadding.afterContentPadding
                }
        }
        val hasHorizontalRoom = viewport.width > leftPadding + rightPadding
        val hasVerticalRoom = viewport.height > topPadding + bottomPadding
        return Rect(
            left = if (hasHorizontalRoom) viewport.left + leftPadding else viewport.left,
            top = if (hasVerticalRoom) viewport.top + topPadding else viewport.top,
            right = if (hasHorizontalRoom) viewport.right - rightPadding else viewport.right,
            bottom = if (hasVerticalRoom) viewport.bottom - bottomPadding else viewport.bottom,
        )
    }

    private fun addExtraDataToAccessibilityNodeInfoHelper(
        virtualViewId: Int,
        info: AccessibilityNodeInfoCompat,
        extraDataKey: String,
        arguments: Bundle?,
    ) {
        val node = currentSemanticsNodes[virtualViewId]?.semanticsNode ?: return
        val text = getIterableTextForAccessibility(node)

        // This extra is just for testing: needed a way to retrieve `traversalBefore` and
        // `traversalAfter` from a non-sealed instance of an ANI
        if (extraDataKey == ExtraDataTestTraversalBeforeVal) {
            idToBeforeMap.getOrDefault(virtualViewId, -1).let {
                if (it != -1) {
                    info.extras.putInt(extraDataKey, it)
                }
            }
        } else if (extraDataKey == ExtraDataTestTraversalAfterVal) {
            idToAfterMap.getOrDefault(virtualViewId, -1).let {
                if (it != -1) {
                    info.extras.putInt(extraDataKey, it)
                }
            }
        } else if (
            node.unmergedConfig.contains(SemanticsActions.GetTextLayoutResult) &&
                arguments != null &&
                extraDataKey == EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
        ) {
            val positionInfoStartIndex =
                arguments.getInt(EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, -1)
            val positionInfoLength =
                arguments.getInt(EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, -1)
            if (
                (positionInfoLength <= 0) ||
                    (positionInfoStartIndex < 0) ||
                    (positionInfoStartIndex >= (text?.length ?: Int.MAX_VALUE))
            ) {
                Log.e(LogTag, "Invalid arguments for accessibility character locations")
                return
            }
            val boundingRects =
                getBoundingBoxes(node, positionInfoStartIndex, positionInfoLength) ?: return
            info.extras.putParcelableArray(extraDataKey, boundingRects)
        } else if (
            node.unmergedConfig.contains(SemanticsProperties.TestTag) &&
                arguments != null &&
                extraDataKey == ExtraDataTestTagKey
        ) {
            val testTag = node.unmergedConfig.getOrNull(SemanticsProperties.TestTag)
            if (testTag != null) {
                info.extras.putCharSequence(extraDataKey, testTag)
            }
        } else if (extraDataKey == ExtraDataIdKey) {
            info.extras.putInt(extraDataKey, node.id)
        } else if (extraDataKey == ExtraDataShapeTypeKey) {
            node.unmergedConfig.getOrNull(SemanticsProperties.Shape)?.let { shape ->
                val shapeBounds = getShapeBounds(node, info.boundsInScreen)
                val outline = shape.createOutline(shapeBounds.size, node.layoutInfo.layoutDirection)
                // We set not only the shape type but also the shape data itself, as an
                // optimization, since we already need to create an Outline to get the shape type
                // and to avoid another request for the shape data.
                when (outline) {
                    is Outline.Rectangle -> {
                        info.extras.putInt(ExtraDataShapeTypeKey, ExtraDataShapeTypeRectangle)
                        info.extras.putParcelable(
                            ExtraDataShapeRectKey,
                            outline.toAndroidRect(shapeBounds.left, shapeBounds.top),
                        )
                    }
                    is Outline.Rounded -> {
                        info.extras.putInt(ExtraDataShapeTypeKey, ExtraDataShapeTypeRounded)
                        info.extras.putParcelable(
                            ExtraDataShapeRectKey,
                            outline.toAndroidRect(shapeBounds.left, shapeBounds.top),
                        )
                        info.extras.putFloatArray(
                            ExtraDataShapeRectCornersKey,
                            outline.toCornerArray(),
                        )
                    }
                    is Outline.Generic -> {
                        info.extras.putInt(ExtraDataShapeTypeKey, ExtraDataShapeTypeGeneric)
                        info.extras.putParcelable(
                            ExtraDataShapeRegionKey,
                            outline.toRegion(shapeBounds.left, shapeBounds.top),
                        )
                    }
                }
            }
        } else if (extraDataKey == ExtraDataShapeRectKey) {
            node.unmergedConfig.getOrNull(SemanticsProperties.Shape)?.let { shape ->
                val shapeBounds = getShapeBounds(node, info.boundsInScreen)
                shape
                    .createOutline(shapeBounds.size, node.layoutInfo.layoutDirection)
                    .toAndroidRect(shapeBounds.left, shapeBounds.top)
                    ?.let { rect -> info.extras.putParcelable(ExtraDataShapeRectKey, rect) }
            }
        } else if (extraDataKey == ExtraDataShapeRectCornersKey) {
            node.unmergedConfig.getOrNull(SemanticsProperties.Shape)?.let { shape ->
                val shapeBounds = getShapeBounds(node, info.boundsInScreen)
                shape
                    .createOutline(shapeBounds.size, node.layoutInfo.layoutDirection)
                    .toCornerArray()
                    ?.let { corners ->
                        info.extras.putFloatArray(ExtraDataShapeRectCornersKey, corners)
                    }
            }
        } else if (extraDataKey == ExtraDataShapeRegionKey) {
            node.unmergedConfig.getOrNull(SemanticsProperties.Shape)?.let { shape ->
                val shapeBounds = getShapeBounds(node, info.boundsInScreen)
                shape
                    .createOutline(shapeBounds.size, node.layoutInfo.layoutDirection)
                    .toRegion(shapeBounds.left, shapeBounds.top)
                    ?.let { region -> info.extras.putParcelable(ExtraDataShapeRegionKey, region) }
            }
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
                extraDataKey == EXTRA_DATA_RENDERING_INFO_KEY
        ) {
            Api37Impl.setExtraRenderingInfo(node, info.unwrap())
        } else {
            node._unmergedConfig.forEachAccessibilityExtraKey { key ->
                val extraKey = key.accessibilityExtraKey
                if (extraKey == extraDataKey) {
                    val value = node._unmergedConfig.getOrNull(key)
                    when (value) {
                        is Serializable -> info.extras.putSerializable(extraKey, value)
                        is Parcelable -> info.extras.putParcelable(extraKey, value)
                        else ->
                            throw IllegalStateException(
                                "Accessibility extra values must be " +
                                    "either Serializable or Parcelable."
                            )
                    }
                    return@forEachAccessibilityExtraKey
                }
            }
        }
    }

    private val AccessibilityNodeInfoCompat.boundsInScreen: AndroidRect
        get() {
            val boundsInScreen = AndroidRect()
            getBoundsInScreen(boundsInScreen)
            return boundsInScreen
        }

    private val shapeBoundsInRoot = MutableRect(0f, 0f, 0f, 0f)

    /**
     * Returns the bounds of the modifier that provides [node]'s [SemanticsProperties.Shape],
     * relative to [nodeBoundsInScreen]. Only called for nodes that define a shape, so
     * [SemanticsNode.calculateShapeBoundsInRoot] always fills [shapeBoundsInRoot] (with the outer
     * layout bounds if the shape modifier can't be matched).
     */
    private fun getShapeBounds(
        node: SemanticsNode,
        nodeBoundsInScreen: AndroidRect,
    ): Rect {
        node.calculateShapeBoundsInRoot(shapeBoundsInRoot)
        val shapeBoundsInScreen =
            toBoundsInScreen(
                left = shapeBoundsInRoot.left,
                top = shapeBoundsInRoot.top,
                right = shapeBoundsInRoot.right,
                bottom = shapeBoundsInRoot.bottom,
            )
        return shapeBoundsInScreen.toBoundsRelativeToNodeBounds(nodeBoundsInScreen)
    }

    private fun AndroidRect.toBoundsRelativeToNodeBounds(nodeBoundsInScreen: AndroidRect): Rect {
        val leftOffset = (this.left - nodeBoundsInScreen.left).toFloat()
        val topOffset = (this.top - nodeBoundsInScreen.top).toFloat()
        return Rect(
            left = leftOffset,
            top = topOffset,
            right = leftOffset + this.width(),
            bottom = topOffset + this.height(),
        )
    }

    /**
     * Returns character bounding boxes in screen coordinates for the given index range, or null if
     * the text layout or coordinates are unavailable.
     */
    private fun getBoundingBoxes(
        node: SemanticsNode,
        startIndex: Int,
        length: Int,
    ): Array<RectF?>? {
        val textLayoutResult = getTextLayoutResult(node.unmergedConfig) ?: return null

        // getBoundingBox() returns coordinates relative to the text layout, so we need the inner
        // coordinator's position in order to match. node.positionInRoot can't be used here because
        // it may resolve to some other bounds-important modifier that is positioned before
        // something like padding in the modifier chain, causing mis-alignment.
        val textLayoutPositionInRoot =
            node.layoutInfo.coordinates.takeIf { it.isAttached }?.positionInRoot() ?: return null

        val textNodeBoundsInRoot = node.boundsInRoot
        val boundingRects = arrayOfNulls<RectF>(length)
        for (i in 0 until length) {
            if (startIndex + i >= textLayoutResult.layoutInput.text.length) {
                continue
            }
            val boundsInRoot =
                textLayoutResult.getBoundingBox(startIndex + i).translate(textLayoutPositionInRoot)

            // Only visible or partially visible locations are used.
            val visibleBounds =
                if (boundsInRoot.overlaps(textNodeBoundsInRoot)) {
                    boundsInRoot.intersect(textNodeBoundsInRoot)
                } else {
                    null
                }

            if (visibleBounds != null) {
                val topLeftInScreen =
                    host.localToScreen(Offset(visibleBounds.left, visibleBounds.top))
                val bottomRightInScreen =
                    host.localToScreen(Offset(visibleBounds.right, visibleBounds.bottom))
                // Due to rotation, the top left corner of the local bounds may not be
                // the top left corner of the screen bounds.
                boundingRects[i] =
                    RectF(
                        min(topLeftInScreen.x, bottomRightInScreen.x),
                        min(topLeftInScreen.y, bottomRightInScreen.y),
                        max(topLeftInScreen.x, bottomRightInScreen.x),
                        max(topLeftInScreen.y, bottomRightInScreen.y),
                    )
            }
        }
        return boundingRects
    }

    private fun Shape.createOutline(size: Size, layoutDirection: LayoutDirection) =
        createOutline(size, layoutDirection, host.density)

    private fun Outline.toAndroidRect(leftOffset: Float, topOffset: Float): AndroidRect? =
        if (this is Outline.Rectangle || this is Outline.Rounded)
            bounds.toAndroidRect(leftOffset, topOffset)
        else null

    /**
     * Returns a radii array for each corner (top-left, top-right, bottom-right, bottom-left) if the
     * outline represents a rounded-corner rectangle, otherwise returns null.
     */
    private fun Outline.toCornerArray(): FloatArray? =
        if (this is Outline.Rounded) {
            floatArrayOf(
                roundRect.topLeftCornerRadius.x,
                roundRect.topLeftCornerRadius.y,
                roundRect.topRightCornerRadius.x,
                roundRect.topRightCornerRadius.y,
                roundRect.bottomRightCornerRadius.x,
                roundRect.bottomRightCornerRadius.y,
                roundRect.bottomLeftCornerRadius.x,
                roundRect.bottomLeftCornerRadius.y,
            )
        } else null

    private fun Outline.toRegion(leftOffset: Float, topOffset: Float): Region? =
        if (this is Outline.Generic) {
            val boundingRectangle = Region(bounds.translate(leftOffset, topOffset).toAndroidRect())
            Region().apply {
                setPath(
                    path.asAndroidPath().apply { offset(leftOffset, topOffset) },
                    boundingRectangle,
                )
            }
        } else null

    private fun Rect.toAndroidRect(leftOffset: Float = 0f, topOffset: Float = 0f): AndroidRect =
        AndroidRect(
            (left + leftOffset).toInt(),
            (top + topOffset).toInt(),
            (right + leftOffset).toInt(),
            (bottom + topOffset).toInt(),
        )

    /**
     * Dispatches hover {@link android.view.MotionEvent}s to the virtual view hierarchy when the
     * Explore by Touch feature is enabled.
     *
     * <p>
     * This method should be called by overriding {@link View#dispatchHoverEvent}:
     * <pre>&#64;Override
     * public boolean dispatchHoverEvent(MotionEvent event) {
     *   if (mHelper.dispatchHoverEvent(this, event) {
     *     return true;
     *   }
     *   return super.dispatchHoverEvent(event);
     * }
     * </pre>
     *
     * @param event The hover event to dispatch to the virtual view hierarchy.
     * @return Whether the hover event was handled.
     */
    internal fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (!isTouchExplorationEnabled) {
            isHoveringInteropView = false
            return false
        }

        when (event.action) {
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_ENTER -> {
                val hitResult = hitTestSemanticsAndInteropAt(event.x, event.y)
                val virtualViewId = hitResult.virtualViewId
                val hitInteropView = hitResult.isInteropHit
                // The android views could be view groups, so the event must be dispatched to the
                // views. Android ViewGroup.java will take care of synthesizing hover enter/exit
                // actions from hover moves.
                //
                // Only forward when an interop view is the front-most hit. Forwarding
                // unconditionally reaches every interop view whose View bounds contain the point,
                // regardless of the Compose content drawn above it, which lets a view that answers
                // hover asynchronously (such as WebView) take accessibility focus away from the
                // Compose node under the finger.
                val handled =
                    if (hitInteropView) {
                        isHoveringInteropView = hitInteropView
                        host.dispatchInteropGenericMotionEvent(event)
                    } else {
                        // Compose content is in front, so the interop layer will stop receiving
                        // the hover moves it would otherwise infer an exit from. Tell it directly.
                        dispatchSynthesizedHoverExitToInterop(event)
                        false
                    }
                // Note that this should be before calling "updateHoveredVirtualView" so that in
                // the corner case of overlapped nodes, the final hover enter event is sent from
                // the node/view that we want to focus.
                updateHoveredVirtualView(virtualViewId)
                return if (virtualViewId == InvalidId) handled else true
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                val wasHoveringInterop = isHoveringInteropView
                isHoveringInteropView = false
                return when {
                    hoveredVirtualViewId != InvalidId -> {
                        updateHoveredVirtualView(InvalidId)
                        true
                    }
                    wasHoveringInterop -> {
                        host.dispatchInteropGenericMotionEvent(event)
                    }
                    else -> false
                }
            }
            else -> {
                return false
            }
        }
    }

    /**
     * Sends a single ACTION_HOVER_EXIT to the interop layer when the front-most hit moves from an
     * interop view to Compose content drawn above it. Without this the previously hovered view
     * never learns that the pointer left, because it stops receiving the hover moves that ViewGroup
     * would otherwise synthesize an exit from.
     */
    private fun dispatchSynthesizedHoverExitToInterop(event: MotionEvent) {
        if (!isHoveringInteropView) return
        // Clear before dispatch to stay reentrancy-safe.
        isHoveringInteropView = false
        val exitEvent = MotionEvent.obtainNoHistory(event)
        try {
            exitEvent.action = MotionEvent.ACTION_HOVER_EXIT
            host.dispatchInteropGenericMotionEvent(exitEvent)
        } finally {
            exitEvent.recycle()
        }
    }

    /**
     * Packs `(virtualViewId: Int, isInteropHit: Boolean)` into a single 64-bit primitive to avoid
     * heap allocations during 60-120Hz hover hit-testing. Uses arithmetic right shift (`shr 32`) so
     * negative IDs such as `InvalidId` (`Integer.MIN_VALUE`) round-trip accurately.
     */
    @JvmInline
    private value class SemanticsHitTestResult(val packedValue: Long) {
        constructor(
            virtualViewId: Int,
            isInteropHit: Boolean,
        ) : this((virtualViewId.toLong() shl 32) or (if (isInteropHit) 1L else 0L))

        val virtualViewId: Int
            get() = (packedValue shr 32).toInt()

        val isInteropHit: Boolean
            get() = (packedValue and 1L) != 0L
    }

    /**
     * Hit test the layout tree for semantics wrappers. The return value is a virtual view id, or
     * InvalidId if an embedded Android View was hit.
     */
    @VisibleForTesting
    internal fun hitTestSemanticsAt(x: Float, y: Float): Int =
        hitTestSemanticsAndInteropAt(x, y).virtualViewId

    /**
     * Whether hover stops at a hit layout: an embedded Android View, or a node that is visible and
     * important for accessibility.
     */
    private fun isHoverTarget(layoutInfo: LayoutInfo): Boolean {
        val id = layoutInfo.semanticsId
        val virtualViewId = semanticsNodeIdToAccessibilityVirtualNodeId(id)
        val current = currentSemanticsNodes[virtualViewId]
        if (current?.isInMergingHiddenSubtree == true) return false
        // Covered nodes aren't in currentSemanticsNodes. The node created for them is not added to
        // the tree; it gives access to the SemanticsNode properties for this hit.
        val semanticsNode = current?.semanticsNode ?: semanticsOwner[id] ?: return false
        if (semanticsNode.isHidden) return false
        // An AndroidView stops hover before semanticsNode.isImportantForAccessibility is checked,
        // since its accessibility importance is determined by its internal native View hierarchy.
        return host.semanticsIdToView(id) != null || semanticsNode.isImportantForAccessibility
    }

    // Cached lambda so hit testing does not allocate on each hover event.
    private val isHoverTargetLambda: (LayoutInfo) -> Boolean = { isHoverTarget(it) }

    private fun hitTestSemanticsAndInteropAt(x: Float, y: Float): SemanticsHitTestResult {
        host.measureAndLayout(sendPointerUpdate = true)
        // Visit front-to-back until we find an embedded View or a node with semantics that are
        // important-for-a11y. Inline text link markers are skipped by hitTest: they are exposed
        // as UrlSpan/ClickableSpan spans instead of virtual nodes.
        val hit =
            semanticsOwner.hitTest(Offset(x, y), isHoverTargetLambda)
                ?: return SemanticsHitTestResult(InvalidId, isInteropHit = false)
        val id = hit.semanticsId
        return if (host.semanticsIdToView(id) != null) {
            SemanticsHitTestResult(InvalidId, isInteropHit = true)
        } else {
            SemanticsHitTestResult(
                semanticsNodeIdToAccessibilityVirtualNodeId(id),
                isInteropHit = false,
            )
        }
    }

    /**
     * Sets the currently hovered item, sending hover accessibility events as necessary to maintain
     * the correct state.
     *
     * @param virtualViewId The virtual view id for the item currently being hovered, or
     *   {@link #InvalidId} if no item is hovered within the parent view.
     */
    private fun updateHoveredVirtualView(virtualViewId: Int) {
        if (hoveredVirtualViewId == virtualViewId) {
            return
        }

        val previousVirtualViewId: Int = hoveredVirtualViewId
        hoveredVirtualViewId = virtualViewId

        /*
        Stay consistent with framework behavior by sending ENTER/EXIT pairs
        in reverse order. This is accurate as of API 18.
        */
        sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        sendEventForVirtualView(previousVirtualViewId, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
    }

    override fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProviderCompat {
        return nodeProvider
    }

    /**
     * Trims the text to [size] length. Returns the string as it is if the length is smaller than
     * [size]. If chars at [size] - 1 and [size] is a surrogate pair, returns a CharSequence of
     * length [size] - 1.
     *
     * @param size length of the result, should be greater than 0
     */
    private fun <T : CharSequence> trimToSize(
        text: T?,
        @Suppress("SameParameterValue") @IntRange(from = 1) size: Int,
    ): T? {
        require(size > 0) { "size should be greater than 0" }
        var len = size
        if (text.isNullOrEmpty() || text.length <= size) return text
        if (Character.isHighSurrogate(text[size - 1]) && Character.isLowSurrogate(text[size])) {
            len = size - 1
        }
        @Suppress("UNCHECKED_CAST")
        return text.subSequence(0, len) as T
    }

    private val semanticsChangeChecker = Runnable {
        if (!view.isAttachedToWindow) {
            checkingForSemanticsChanges = false
            return@Runnable
        }
        trace("Compose:semantics:measureAndLayout") {
            host.measureAndLayout(sendPointerUpdate = true)
        }
        trace("Compose:semantics:checkForSemanticsChanges") { checkForSemanticsChanges() }
        checkingForSemanticsChanges = false
    }

    internal fun onSemanticsChange() {
        // When accessibility is turned off, we still want to keep
        // currentSemanticsNodesInvalidated up to date so that when accessibility is turned on
        // later, we can refresh currentSemanticsNodes if currentSemanticsNodes is stale.
        currentSemanticsNodesInvalidated = true

        val handler = handler ?: return
        if (isEnabled && !checkingForSemanticsChanges) {
            checkingForSemanticsChanges = true
            handler.post(semanticsChangeChecker)
        }
    }

    /**
     * This runnable is scheduled whenever the bounds has changed and the accessibility tree must be
     * updated. It consumes recent layout changes and sends events to the accessibility and content
     * capture framework in batches separated by a 100ms delay.
     */
    override fun run() {
        boundsUpdateNotified = false
        lastBoundsUpdateNotification = SystemClock.uptimeMillis()
        if (isEnabled) {
            try {
                trace("Compose:semantics:boundUpdates") {
                    updateBounds(subtreeChangedSemanticsNodesIds)
                    subtreeChangedSemanticsNodesIds.clear()
                }
            } finally {
                subtreeChangedLayoutNodes.clear()
                pendingHorizontalScrollEvents.clear()
                pendingVerticalScrollEvents.clear()
            }
            // When the bounds of layout nodes change, we will not always get semantics
            // change notifications because bounds is not part of semantics. And bounds
            // change from a layout node without semantics will affect the global bounds
            // of it children which has semantics. Bounds change will affect which nodes
            // are covered and which nodes are not, so the currentSemanticsNodes is not
            // up to date anymore.
            // After the subtree events are sent, accessibility services will get the
            // current visible/invisible state. We also try to do semantics tree diffing
            // to send out the proper accessibility events and update our copy here so
            // that
            // our incremental changes (represented by accessibility events) are
            // consistent
            // with accessibility services. That is: change - notify - new change -
            // notify, if we don't do the tree diffing and update our copy here, we will
            // combine old change and new change, which is missing finer-grained
            // notification.
            if (!checkingForSemanticsChanges) {
                checkingForSemanticsChanges = true
                semanticsChangeChecker.run()
            }
        } else {
            // The pending scroll events are dropped below, so drop their deltas too.
            scrollObservationScopes.fastForEach { it.pixelScrollDelta = Offset.Zero }
            subtreeChangedLayoutNodes.clear()
            pendingHorizontalScrollEvents.clear()
            pendingVerticalScrollEvents.clear()
        }
    }

    private fun updateBounds(subtreeChangedSemanticsNodesIds: MutableIntSet) {
        for (i in subtreeChangedLayoutNodes.indices) {
            val layoutInfo = subtreeChangedLayoutNodes.valueAt(i)
            sendSubtreeChangeAccessibilityEvents(layoutInfo, subtreeChangedSemanticsNodesIds)
            sendTypeViewScrolledAccessibilityEvent(layoutInfo)
        }
    }

    internal fun processSemanticChangesForTest() {
        semanticsChangeChecker.run()
        updateBounds(MutableIntSet())
    }

    internal fun onLayoutChange(layoutInfo: LayoutInfo) {
        // When accessibility is turned off, we still want to keep
        // currentSemanticsNodesInvalidated up to date so that when accessibility is turned on
        // later, we can refresh currentSemanticsNodes if currentSemanticsNodes is stale.
        currentSemanticsNodesInvalidated = true

        // Only using a11y here since the CC manager uses its own flag
        if (!isEnabled) {
            return
        }
        // The layout change of a LayoutNode will also affect its children, so even if it doesn't
        // have semantics attached, we should process it.
        notifySubtreeAccessibilityStateChangedIfNeeded(layoutInfo)
    }

    private fun notifySubtreeAccessibilityStateChangedIfNeeded(layoutInfo: LayoutInfo) {
        if (subtreeChangedLayoutNodes.add(layoutInfo)) {
            if (isEnabled && !boundsUpdateNotified) {
                boundsUpdateNotified = true
                val nextShouldLandAt =
                    lastBoundsUpdateNotification + SendRecurringAccessibilityEventsIntervalMillis
                val delay = nextShouldLandAt - SystemClock.uptimeMillis()
                if (delay <= 0) {
                    view.post(this)
                } else {
                    view.postDelayed(this, delay)
                }
            }
        }
    }

    /**
     * Records the pixel [delta] that [layoutInfo] consumed for its next
     * [AccessibilityEvent.TYPE_VIEW_SCROLLED] event.
     *
     * Positive [ScrollObservationScope.pixelScrollDelta] values mean the viewport moved in the
     * direction of [AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD]. That is down, or toward the
     * layout direction end: right in LTR, left in RTL. [ScrollAxisRange.reverseScrolling] does not
     * change the sign. [performActionHelper] maps that action to the same screen direction for
     * reversed lists. [delta] uses pointer coordinates, so LTR negates both axes and RTL negates
     * only y. Nodes without a [ScrollObservationScope] drop [delta] because no scroll event fires
     * for them.
     */
    internal fun onScrollChanged(layoutInfo: LayoutInfo, delta: Offset) {
        if (!isEnabled || (delta.x == 0f && delta.y == 0f)) return
        val scope = scrollObservationScopes.findById(layoutInfo.semanticsId) ?: return
        val forwardDelta =
            if (layoutInfo.layoutDirection == LayoutDirection.Rtl) Offset(delta.x, -delta.y)
            else -delta
        scope.pixelScrollDelta += forwardDelta
    }

    private fun sendTypeViewScrolledAccessibilityEvent(layoutInfo: LayoutInfo) {
        // The node may be no longer available while we were waiting so check
        // again.
        if (!layoutInfo.isAttached) {
            return
        }
        // Android Views will send proper events themselves.
        if (host.semanticsIdToView(layoutInfo.semanticsId) != null) {
            return
        }

        val id = layoutInfo.semanticsId
        val pendingHorizontalScroll = pendingHorizontalScrollEvents[id]
        val pendingVerticalScroll = pendingVerticalScrollEvents[id]
        if (pendingHorizontalScroll == null && pendingVerticalScroll == null) {
            return
        }

        val event = createEvent(id, AccessibilityEvent.TYPE_VIEW_SCROLLED)
        pendingHorizontalScroll?.let {
            event.scrollX = it.value().toInt()
            event.maxScrollX = it.maxValue().toInt()
        }
        pendingVerticalScroll?.let {
            event.scrollY = it.value().toInt()
            event.maxScrollY = it.maxValue().toInt()
        }
        val scope = scrollObservationScopes.findById(id)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val delta = scope?.pixelScrollDelta ?: Offset.Zero
            Api28Impl.setScrollDelta(event, delta.x.fastRoundToInt(), delta.y.fastRoundToInt())
        }
        scope?.pixelScrollDelta = Offset.Zero
        sendEvent(event)
    }

    private fun sendSubtreeChangeAccessibilityEvents(
        layoutInfo: LayoutInfo,
        subtreeChangedSemanticsNodesIds: MutableIntSet,
    ) {
        // The node may be no longer available while we were waiting so check
        // again.
        if (!layoutInfo.isAttached) {
            return
        }
        // Android Views will send proper events themselves.
        if (host.semanticsIdToView(layoutInfo.semanticsId) != null) {
            return
        }

        // When we finally send the event, make sure it is an accessibility-focusable node.
        var semanticsNode =
            if (layoutInfo.semanticsConfiguration != null) {
                layoutInfo
            } else {
                layoutInfo.findClosestParentNode { it.semanticsConfiguration != null }
            }

        val config = semanticsNode?.semanticsConfiguration ?: return
        if (!config.isMergingSemanticsOfDescendants) {
            semanticsNode
                .findClosestParentNode {
                    it.semanticsConfiguration?.isMergingSemanticsOfDescendants == true
                }
                ?.let { semanticsNode = it }
        }
        val id = semanticsNode?.semanticsId ?: return

        if (!subtreeChangedSemanticsNodesIds.add(id)) {
            return
        }

        sendEventForVirtualView(
            semanticsNodeIdToAccessibilityVirtualNodeId(id),
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE,
        )
    }

    private fun checkForSemanticsChanges() {
        // Accessibility structural change
        trace("Compose:semantics:sendAccessibilitySemanticsStructureChangeEvents") {
            if (isEnabled) {
                val prevRoot =
                    previousSemanticsRoot
                        ?: SemanticsNodeCopy(
                            semanticsOwner.unmergedRootSemanticsNode,
                            intObjectMapOf(),
                        )
                sendAccessibilitySemanticsStructureChangeEvents(
                    semanticsOwner.unmergedRootSemanticsNode,
                    prevRoot,
                )
            }
        }
        // Accessibility property change
        trace("Compose:semantics:sendSemanticsPropertyChangeEvents") {
            sendSemanticsPropertyChangeEvents(currentSemanticsNodes)
        }
        trace("Compose:semantics:updateSemanticsNodesCopyAndPanes") {
            updateSemanticsNodesCopyAndPanes()
        }
    }

    private fun updateSemanticsNodesCopyAndPanes() {
        // Prune custom action mappings for nodes no longer present in currentSemanticsNodes.
        // actionIdToLabel and labelToActionId are always updated together, so they share keys.
        actionIdToLabel.removeIf { virtualViewId, _ ->
            val isStale = !currentSemanticsNodes.containsKey(virtualViewId)
            if (isStale) labelToActionId.remove(virtualViewId)
            isStale
        }
        // Prune drawing orders for nodes no longer present in currentSemanticsNodes.
        drawingOrder.removeIf { id, _ -> !currentSemanticsNodes.containsKey(id) }

        if (accessibilityFocusedVirtualViewId != InvalidId) {
            val focusedNode = currentSemanticsNodes[accessibilityFocusedVirtualViewId]
            if (
                focusedNode == null ||
                    focusedNode.semanticsNode.isHidden ||
                    focusedNode.isInMergingHiddenSubtree
            ) {
                clearAccessibilityFocus(accessibilityFocusedVirtualViewId)
            }
        }

        // TODO(b/172606324): removed this compose specific fix when talkback has a proper solution.
        val toRemove = MutableIntSet()
        paneDisplayed.forEach { id ->
            val currentNode = currentSemanticsNodes[id]?.semanticsNode
            if (
                currentNode == null ||
                    !currentNode.unmergedConfig.contains(SemanticsProperties.PaneTitle)
            ) {
                toRemove.add(id)
                sendPaneChangeEvents(
                    id,
                    AccessibilityEventCompat.CONTENT_CHANGE_TYPE_PANE_DISAPPEARED,
                    previousSemanticsNodes[id]
                        ?.unmergedConfig
                        ?.getOrNull(SemanticsProperties.PaneTitle),
                )
            }
        }
        paneDisplayed.removeAll(toRemove)
        previousSemanticsNodes.clear()
        currentSemanticsNodes.forEach { key, value ->
            if (
                value.semanticsNode.unmergedConfig.contains(SemanticsProperties.PaneTitle) &&
                    paneDisplayed.add(key)
            ) {
                sendPaneChangeEvents(
                    key,
                    AccessibilityEventCompat.CONTENT_CHANGE_TYPE_PANE_APPEARED,
                    value.semanticsNode.unmergedConfig[SemanticsProperties.PaneTitle],
                )
            }
            previousSemanticsNodes[key] =
                SemanticsNodeCopy(value.semanticsNode, currentSemanticsNodes)
        }
        previousSemanticsRoot =
            SemanticsNodeCopy(semanticsOwner.unmergedRootSemanticsNode, currentSemanticsNodes)
    }

    private fun sendSemanticsPropertyChangeEvents(
        newSemanticsNodes: IntObjectMap<AdjustedSemanticsNode>
    ) {
        val oldScrollObservationScopes = ArrayList(scrollObservationScopes)
        scrollObservationScopes.clear()
        newSemanticsNodes.forEachKey { id ->
            // We do doing this search because the new configuration is set as a whole, so we
            // can't indicate which property is changed when setting the new configuration.
            val oldNode = previousSemanticsNodes[id] ?: return@forEachKey
            val newNode =
                checkPreconditionNotNull(newSemanticsNodes[id]?.semanticsNode) {
                    "no value for specified key"
                }

            var propertyChanged = false
            var sendTextSubstitutionChangeEvent = false
            // Sent after the property loop so the event order doesn't depend on map iteration.
            var textSelectionRangeChanged = false

            newNode._unmergedConfig.props.forEach { key, value ->
                var newlyObservingScroll = false
                if (
                    key == SemanticsProperties.HorizontalScrollAxisRange ||
                        key == SemanticsProperties.VerticalScrollAxisRange
                ) {
                    newlyObservingScroll = registerScrollingId(id, oldScrollObservationScopes)
                }
                if (!newlyObservingScroll && value == oldNode.unmergedConfig.getOrNull(key)) {
                    return@forEach
                }
                @Suppress("UNCHECKED_CAST")
                when (key) {
                    SemanticsProperties.PaneTitle -> {
                        val paneTitle = value as String
                        // If oldNode doesn't have pane title, it will be handled in
                        // updateSemanticsNodesCopyAndPanes().
                        if (oldNode.unmergedConfig.contains(SemanticsProperties.PaneTitle)) {
                            sendPaneChangeEvents(
                                id,
                                AccessibilityEventCompat.CONTENT_CHANGE_TYPE_PANE_TITLE,
                                paneTitle,
                            )
                        }
                    }
                    SemanticsProperties.StateDescription -> {
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION,
                        )
                        // Temporary(b/192295060) fix, sending CONTENT_CHANGE_TYPE_UNDEFINED to
                        // force ViewRootImpl to update its accessibility-focused virtual-node.
                        // If we have an androidx fix, we can remove this event.
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_UNDEFINED,
                        )
                    }
                    SemanticsProperties.ToggleableState -> {
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            CONTENT_CHANGE_TYPE_CHECKED,
                        )
                        // Temporary(b/192295060) fix, sending CONTENT_CHANGE_TYPE_UNDEFINED to
                        // force ViewRootImpl to update its accessibility-focused virtual-node.
                        // If we have an androidx fix, we can remove this event.
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_UNDEFINED,
                        )
                    }
                    SemanticsProperties.Error -> {
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_ERROR or
                                AccessibilityEventCompat.CONTENT_CHANGE_TYPE_CONTENT_INVALID,
                        )
                    }
                    SemanticsProperties.ProgressBarRangeInfo -> {
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION,
                        )
                        // Temporary(b/192295060) fix, sending CONTENT_CHANGE_TYPE_UNDEFINED to
                        // force ViewRootImpl to update its accessibility-focused virtual-node.
                        // If we have an androidx fix, we can remove this event.
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEventCompat.CONTENT_CHANGE_TYPE_UNDEFINED,
                        )
                    }
                    SemanticsProperties.Selected -> {
                        // The assumption is among widgets using SemanticsProperties.Selected, only
                        // Tab is using AccessibilityNodeInfo#isSelected, and all others are using
                        // AccessibilityNodeInfo#isCheckable and setting
                        // AccessibilityNodeInfo#stateDescription in this delegate.
                        if (
                            newNode.unmergedConfig.getOrNull(SemanticsProperties.Role) == Role.Tab
                        ) {
                            if (
                                newNode.unmergedConfig.getOrNull(SemanticsProperties.Selected) ==
                                    true
                            ) {
                                val event =
                                    createEvent(
                                        semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                        AccessibilityEvent.TYPE_VIEW_SELECTED,
                                    )
                                // Here we use the merged values instead of `unmergedConfig` as
                                // the rest of the file uses.
                                val contentDescription =
                                    newNode
                                        .getMergedOrNull(SemanticsProperties.ContentDescription)
                                        ?.fastJoinToString(",")
                                val text =
                                    newNode
                                        .getMergedOrNull(SemanticsProperties.Text)
                                        ?.fastJoinToString(",")
                                contentDescription?.let { event.contentDescription = it }
                                text?.let { event.text.add(it) }
                                sendEvent(event)
                            } else {
                                // Send this event to match View.java.
                                sendEventForVirtualView(
                                    semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                                    AccessibilityEventCompat.CONTENT_CHANGE_TYPE_UNDEFINED,
                                )
                            }
                        } else {
                            sendEventForVirtualView(
                                semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                                AccessibilityEventCompat.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION,
                            )
                            // Temporary(b/192295060) fix, sending CONTENT_CHANGE_TYPE_UNDEFINED to
                            // force ViewRootImpl to update its accessibility-focused virtual-node.
                            // If we have an androidx fix, we can remove this event.
                            sendEventForVirtualView(
                                semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                                AccessibilityEventCompat.CONTENT_CHANGE_TYPE_UNDEFINED,
                            )
                        }
                    }
                    SemanticsProperties.ContentDescription -> {
                        sendEventForVirtualView(
                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION,
                            value as List<String>,
                        )
                    }
                    SemanticsProperties.TextSubstitution,
                    SemanticsProperties.IsShowingTextSubstitution -> {
                        sendTextSubstitutionChangeEvent = true
                    }
                    SemanticsProperties.EditableText -> {
                        if (newNode.unmergedConfig.contains(SemanticsActions.SetText)) {

                            val oldText = oldNode.unmergedConfig.getTextForTextField() ?: ""
                            val newText = newNode.unmergedConfig.getTextForTextField() ?: ""
                            val trimmedNewText = trimToSize(newText, ParcelSafeTextLength)

                            var startCount = 0
                            // endCount records how many characters are the same from the end.
                            var endCount = 0
                            val oldTextLen = oldText.length
                            val newTextLen = newText.length
                            val minLength = oldTextLen.coerceAtMost(newTextLen)
                            while (startCount < minLength) {
                                if (oldText[startCount] != newText[startCount]) {
                                    break
                                }
                                startCount++
                            }
                            // abcdabcd vs
                            //     abcd
                            while (endCount < minLength - startCount) {
                                if (
                                    oldText[oldTextLen - 1 - endCount] !=
                                        newText[newTextLen - 1 - endCount]
                                ) {
                                    break
                                }
                                endCount++
                            }
                            val removedCount = oldTextLen - endCount - startCount
                            val addedCount = newTextLen - endCount - startCount

                            val oldNodeIsPassword =
                                oldNode.unmergedConfig.contains(SemanticsProperties.Password) &&
                                    oldNode.unmergedConfig.getOrNull(
                                        SemanticsProperties.IsPasswordObfuscated
                                    ) != false
                            val newNodeIsPassword =
                                newNode.unmergedConfig.contains(SemanticsProperties.Password) &&
                                    newNode.unmergedConfig.getOrNull(
                                        SemanticsProperties.IsPasswordObfuscated
                                    ) != false
                            val oldNodeIsTextfield =
                                oldNode.unmergedConfig.contains(SemanticsProperties.EditableText)

                            // (b/247891690) We won't send a text change event when we only toggle
                            // the password visibility of the node
                            val becamePasswordNode =
                                oldNodeIsTextfield && !oldNodeIsPassword && newNodeIsPassword
                            val becameNotPasswordNode =
                                oldNodeIsTextfield && oldNodeIsPassword && !newNodeIsPassword
                            val event =
                                if (becamePasswordNode || becameNotPasswordNode) {
                                    // (b/247891690) password visibility toggle is handled by a
                                    // selection event. Because internally Talkback already has the
                                    // correct cursor position, there will be no announcement.
                                    // Therefore we first send the "cursor reset" event with the
                                    // selection at (0, 0) and right after that we will send the
                                    // event
                                    // with the correct cursor position. This behaves similarly to
                                    // the
                                    // View-based material EditText which also sends two selection
                                    // events
                                    createTextSelectionChangedEvent(
                                        virtualViewId =
                                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                        fromIndex = 0,
                                        toIndex = 0,
                                        itemCount = newTextLen,
                                        text = trimmedNewText,
                                    )
                                } else {
                                    createEvent(
                                            semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
                                        )
                                        .apply {
                                            this.fromIndex = startCount
                                            this.removedCount = removedCount
                                            this.addedCount = addedCount
                                            this.beforeText = oldText
                                            this.text.add(trimmedNewText)
                                        }
                                }
                            event.className = TextFieldClassName

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
                                Api37Impl.setInputTextSuggestionTextChangeTypes(newNode, event)
                            }
                            sendEvent(event)

                            // (b/247891690) second event with the correct cursor position (see
                            // comment above for more details)
                            if (becamePasswordNode || becameNotPasswordNode) {
                                val textRange =
                                    newNode.unmergedConfig[SemanticsProperties.TextSelectionRange]
                                event.fromIndex = textRange.start
                                event.toIndex = textRange.end
                                sendEvent(event)
                            }
                        } else {
                            sendEventForVirtualView(
                                semanticsNodeIdToAccessibilityVirtualNodeId(id),
                                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                                AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT,
                            )
                        }
                    }
                    // do we need to overwrite TextRange equals?
                    SemanticsProperties.TextSelectionRange -> {
                        textSelectionRangeChanged = true
                    }
                    SemanticsProperties.HorizontalScrollAxisRange,
                    SemanticsProperties.VerticalScrollAxisRange -> {
                        notifySubtreeAccessibilityStateChangedIfNeeded(newNode.layoutInfo)

                        val scope = scrollObservationScopes.findById(id)!!
                        scope.horizontalScrollAxisRange =
                            newNode.unmergedConfig.getOrNull(
                                SemanticsProperties.HorizontalScrollAxisRange
                            )
                        scope.verticalScrollAxisRange =
                            newNode.unmergedConfig.getOrNull(
                                SemanticsProperties.VerticalScrollAxisRange
                            )
                        scheduleScrollEventIfNeeded(scope)
                    }
                    SemanticsProperties.Focused -> {
                        val virtualId = semanticsNodeIdToAccessibilityVirtualNodeId(newNode.id)
                        if (value as Boolean) {
                            focusedVirtualViewId = virtualId
                            sendTypeViewFocusedEvent(virtualId, newNode)
                        } else {
                            if (focusedVirtualViewId == virtualId) {
                                focusedVirtualViewId = InvalidId
                            }
                        }
                        // In View.java this window event is sent for unfocused view. But we send
                        // it for focused too so that TalkBack invalidates its cache. Otherwise
                        // PasteText edit option is not displayed properly on some OS versions.
                        sendEventForVirtualView(
                            virtualId,
                            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                            AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED,
                        )
                    }
                    CustomActions -> {
                        val actions = newNode.unmergedConfig[CustomActions]
                        val oldActions = oldNode.unmergedConfig.getOrNull(CustomActions)
                        if (oldActions != null) {
                            // Suppose actions with the same label should be deduped.
                            val labels = mutableScatterSetOf<String>()
                            actions.fastForEach { action -> labels.add(action.label) }
                            val oldLabels = mutableScatterSetOf<String>()
                            oldActions.fastForEach { action -> oldLabels.add(action.label) }
                            propertyChanged = propertyChanged || labels != oldLabels
                        } else {
                            propertyChanged = propertyChanged || actions.isNotEmpty()
                        }
                    }
                    // TODO(b/151840490) send the correct events for certain properties, like view
                    //  selected.
                    else -> {
                        if (!propertyChanged && !isIgnoredForAccessibilityContentChange(key)) {
                            propertyChanged =
                                if (value is AccessibilityAction<*>) {
                                    !value.accessibilityEquals(
                                        oldNode.unmergedConfig.getOrNull(key)
                                    )
                                } else {
                                    true
                                }
                        }
                    }
                }
            }

            if (textSelectionRangeChanged) {
                val newText = newNode.unmergedConfig.getTextForTextField()?.text ?: ""
                val textRange = newNode.unmergedConfig[SemanticsProperties.TextSelectionRange]
                // Preserve directional (start, end) rather than (min, max) to match TextView:
                // accessibility services like TalkBack expect fromIndex pinned to the anchor and
                // toIndex tracking the moving cursor during backward selection (b/595920648).
                val event =
                    createTextSelectionChangedEvent(
                        semanticsNodeIdToAccessibilityVirtualNodeId(id),
                        textRange.start,
                        textRange.end,
                        newText.length,
                        trimToSize(newText, ParcelSafeTextLength),
                    )
                sendEvent(event)
                sendPendingTextTraversedAtGranularityEvent(newNode.id)
            }

            if (
                sendTextSubstitutionChangeEvent ||
                    (oldNode.unmergedConfig.contains(
                        SemanticsProperties.IsShowingTextSubstitution
                    ) &&
                        !newNode.unmergedConfig.contains(
                            SemanticsProperties.IsShowingTextSubstitution
                        ))
            ) {
                if (getInfoText(oldNode.unmergedConfig) != getInfoText(newNode.unmergedConfig)) {
                    sendEventForVirtualView(
                        semanticsNodeIdToAccessibilityVirtualNodeId(id),
                        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                        AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT,
                    )
                }
            }
            if (!propertyChanged) {
                propertyChanged = newNode.propertiesDeleted(oldNode.unmergedConfig)
            }
            if (propertyChanged) {
                // TODO(b/176105563): throttle the window content change events and merge different
                //  sub types. We can use the subtreeChangedLayoutNodes with sub types.
                sendEventForVirtualView(
                    semanticsNodeIdToAccessibilityVirtualNodeId(id),
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                    AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED,
                )
            }
        }
        sendTypeViewFocusedEventIfNeeded(newSemanticsNodes)
    }

    /**
     * Sends TYPE_VIEW_FOCUSED for [node], which just gained input focus, and records it in
     * [reportedFocusedVirtualViewId] if the node is visible to the user. Nodes with empty touch
     * bounds are reported as not visible (see [setInvisibleIfEmptyBounds]) and accessibility
     * services ignore focus events for them, so they stay unreported and are reported again by
     * [sendTypeViewFocusedEventIfNeeded] once they become visible.
     */
    private fun sendTypeViewFocusedEvent(virtualId: Int, node: SemanticsNode) {
        if (!node.touchBoundsInRoot.isEmpty) {
            reportedFocusedVirtualViewId = virtualId
        }
        sendEvent(createEvent(virtualId, AccessibilityEvent.TYPE_VIEW_FOCUSED))
    }

    /**
     * Reports input focus that the [SemanticsProperties.Focused] diff in
     * [sendSemanticsPropertyChangeEvents] could not observe: the node gained focus while it was
     * outside the pruned semantics tree (for example a lazy list item composed by
     * BeyondBoundsLayout, which is only uncovered once it scrolls into the viewport) or while it
     * was not visible to the user. Screen readers only follow input focus they are told about, so
     * without this event TalkBack never moves to an item that was focused with a keyboard while it
     * was off-screen.
     *
     * The event is sent at most once per focus gain: [reportedFocusedVirtualViewId] is reset
     * whenever input focus is no longer on the reported node, which also covers focus changes that
     * happened while that node was outside the tree.
     */
    private fun sendTypeViewFocusedEventIfNeeded(
        newSemanticsNodes: IntObjectMap<AdjustedSemanticsNode>
    ) {
        val virtualId = inputFocusedVirtualViewId()
        if (virtualId == reportedFocusedVirtualViewId) return
        reportedFocusedVirtualViewId = InvalidId
        if (!AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled) return
        val node = newSemanticsNodes[virtualId]?.semanticsNode ?: return
        if (node.unmergedConfig.getOrNull(SemanticsProperties.Focused) != true) return
        if (node.touchBoundsInRoot.isEmpty) return
        focusedVirtualViewId = virtualId
        sendTypeViewFocusedEvent(virtualId, node)
    }

    /** The virtual view id of the node that currently holds input focus, or [InvalidId]. */
    private fun inputFocusedVirtualViewId(): Int {
        val focusedNode = host.activeFocusedNode?.takeIf { it.isAttached } ?: return InvalidId
        return semanticsNodeIdToAccessibilityVirtualNodeId(focusedNode.semanticsId)
    }

    // List of visible scrollable nodes (which are observing scroll state snapshot writes).
    private val scrollObservationScopes = mutableListOf<ScrollObservationScope>()

    /*
     * Lambda to store in scrolling snapshot observer, which must never be recreated because
     * the snapshot system makes use of lambda reference comparisons.
     * (Note that recent versions of the Kotlin compiler do maintain a persistent
     * object for most lambda expressions, so this is just for the purpose of explicitness.)
     */
    private val scheduleScrollEventIfNeededLambda: (ScrollObservationScope) -> Unit = {
        this.scheduleScrollEventIfNeeded(it)
    }

    private fun registerScrollingId(
        id: Int,
        oldScrollObservationScopes: List<ScrollObservationScope>,
    ): Boolean {
        if (scrollObservationScopes.findById(id) != null) {
            return false
        }
        var newlyObservingScroll = false
        val oldScope = oldScrollObservationScopes.findById(id)
        val newScope =
            if (oldScope != null) {
                oldScope
            } else {
                newlyObservingScroll = true
                ScrollObservationScope(
                    semanticsNodeId = id,
                    allScopes = scrollObservationScopes,
                    oldXValue = null,
                    oldYValue = null,
                    horizontalScrollAxisRange = null,
                    verticalScrollAxisRange = null,
                )
            }
        scrollObservationScopes.add(newScope)
        return newlyObservingScroll
    }

    private fun scheduleScrollEventIfNeeded(scrollObservationScope: ScrollObservationScope) {
        if (!scrollObservationScope.isObservationValid) {
            return
        }
        host.observeReads(
            scrollObservationScope,
            scheduleScrollEventIfNeededLambda,
        ) {
            val newXState = scrollObservationScope.horizontalScrollAxisRange
            val newYState = scrollObservationScope.verticalScrollAxisRange
            val oldXValue = scrollObservationScope.oldXValue
            val oldYValue = scrollObservationScope.oldYValue

            val deltaX =
                if (newXState != null && oldXValue != null) {
                    newXState.value() - oldXValue
                } else {
                    0f
                }
            val deltaY =
                if (newYState != null && oldYValue != null) {
                    newYState.value() - oldYValue
                } else {
                    0f
                }

            if (deltaX != 0f || deltaY != 0f) {
                val scrollerId =
                    semanticsNodeIdToAccessibilityVirtualNodeId(
                        scrollObservationScope.semanticsNodeId
                    )

                // Refresh the current "green box" bounds and invalidate the View to tell
                // ViewRootImpl to redraw it at its latest position.
                currentSemanticsNodes[accessibilityFocusedVirtualViewId]?.let {
                    try {
                        currentlyAccessibilityFocusedANI?.setBoundsInScreen(boundsInScreen(it))
                    } catch (e: IllegalStateException) {
                        // setBoundsInScreen could in theory throw an IllegalStateException if the
                        // system has previously sealed the AccessibilityNodeInfo.  This cannot
                        // happen on stock AOSP, because ViewRootImpl only uses it for bounds
                        // checking, and never forwards it to an accessibility service. But that is
                        // a non-CTS-enforced implementation detail, so we should avoid crashing if
                        // this happens.
                    }
                }
                // Refresh the current "blue box" bounds and invalidate the View to tell
                // ViewRootImpl to redraw it at its latest position.
                currentSemanticsNodes[focusedVirtualViewId]?.let {
                    try {
                        currentlyFocusedANI?.setBoundsInScreen(boundsInScreen(it))
                    } catch (e: IllegalStateException) {
                        // setBoundsInScreen could in theory throw an IllegalStateException if the
                        // system has previously sealed the AccessibilityNodeInfo.  This cannot
                        // happen on stock AOSP, because ViewRootImpl only uses it for bounds
                        // checking, and never forwards it to an accessibility service. But that is
                        // a non-CTS-enforced implementation detail, so we should avoid crashing if
                        // this happens.
                    }
                }
                view.invalidate()

                currentSemanticsNodes[scrollerId]?.semanticsNode?.layoutInfo?.let { layoutInfo ->
                    // Store the data needed for TYPE_VIEW_SCROLLED events.
                    if (newXState != null) {
                        pendingHorizontalScrollEvents[scrollerId] = newXState
                    }
                    if (newYState != null) {
                        pendingVerticalScrollEvents[scrollerId] = newYState
                    }

                    // Schedule a content subtree change event for the scroller. As side effects
                    // this will also schedule a TYPE_VIEW_SCROLLED event, and suppress separate
                    // events from being sent for each child whose bounds moved.
                    notifySubtreeAccessibilityStateChangedIfNeeded(layoutInfo)
                }
            }

            if (newXState != null) {
                scrollObservationScope.oldXValue = newXState.value()
            }
            if (newYState != null) {
                scrollObservationScope.oldYValue = newYState.value()
            }
        }
    }

    private fun sendPaneChangeEvents(semanticsNodeId: Int, contentChangeType: Int, title: String?) {
        val event =
            createEvent(
                semanticsNodeIdToAccessibilityVirtualNodeId(semanticsNodeId),
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            )
        event.contentChangeTypes = contentChangeType
        if (title != null) {
            event.text.add(title)
        }
        sendEvent(event)
    }

    private fun sendAccessibilitySemanticsStructureChangeEvents(
        newNode: SemanticsNode,
        oldNode: SemanticsNodeCopy,
    ) {
        val newChildrenList = mutableListOf<SemanticsNode>()
        newNode.collectAccessibilityChildren(newChildrenList)
        var newChildrenCount = 0

        // If any child is added, clear the subtree rooted at this node and return.
        newChildrenList.fastForEach { child ->
            if (currentSemanticsNodes.contains(child.id)) {
                if (!oldNode.children.contains(child.id)) {
                    notifySubtreeAccessibilityStateChangedIfNeeded(newNode.layoutInfo)
                    return
                }
                newChildrenCount++
            }
        }

        // If any child is deleted, clear the subtree rooted at this node and return.
        if (newChildrenCount != oldNode.children.size) {
            notifySubtreeAccessibilityStateChangedIfNeeded(newNode.layoutInfo)
            return
        }

        newChildrenList.fastForEach { child ->
            previousSemanticsNodes[child.id]?.let { previousNode ->
                if (currentSemanticsNodes.contains(child.id)) {
                    sendAccessibilitySemanticsStructureChangeEvents(child, previousNode)
                }
            }
        }
    }

    private fun semanticsNodeIdToAccessibilityVirtualNodeId(id: Int): Int {
        if (id == semanticsOwner.rootInfo.semanticsId) {
            return AccessibilityNodeProviderCompat.HOST_VIEW_ID
        }
        return id
    }

    private fun traverseAtGranularity(
        node: SemanticsNode,
        granularity: Int,
        forward: Boolean,
        extendSelection: Boolean,
    ): Boolean {
        if (node.id != previousTraversedNode) {
            accessibilityCursorPosition = AccessibilityCursorPositionUndefined
            previousTraversedNode = node.id
        }

        val text = getIterableTextForAccessibility(node)
        if (text.isNullOrEmpty()) {
            return false
        }
        val iterator = getIteratorForGranularity(node, granularity) ?: return false
        var current = getAccessibilitySelectionEnd(node)
        if (current == AccessibilityCursorPositionUndefined) {
            current = if (forward) 0 else text.length
        }
        val range =
            (if (forward) iterator.following(current) else iterator.preceding(current))
                ?: return false
        val segmentStart = range[0]
        val segmentEnd = range[1]
        var selectionStart: Int
        val selectionEnd: Int
        if (extendSelection && isAccessibilitySelectionExtendable(node)) {
            selectionStart = getAccessibilitySelectionStart(node)
            if (selectionStart == AccessibilityCursorPositionUndefined) {
                selectionStart = if (forward) segmentStart else segmentEnd
            }
            selectionEnd = if (forward) segmentEnd else segmentStart
        } else {
            selectionStart = if (forward) segmentEnd else segmentStart
            selectionEnd = selectionStart
        }
        val action =
            if (forward) AccessibilityNodeInfoCompat.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
            else AccessibilityNodeInfoCompat.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY
        pendingTextTraversedEvent =
            PendingTextTraversedEvent(
                node,
                action,
                granularity,
                segmentStart,
                segmentEnd,
                SystemClock.uptimeMillis(),
            )
        setAccessibilitySelection(node, selectionStart, selectionEnd, true)
        return true
    }

    private fun sendPendingTextTraversedAtGranularityEvent(semanticsNodeId: Int) {
        pendingTextTraversedEvent?.let {
            // not the same node, do nothing. Don't set pendingTextTraversedEvent to null either.
            if (semanticsNodeId != it.node.id) {
                return
            }
            if (SystemClock.uptimeMillis() - it.traverseTime <= TextTraversedEventTimeoutMillis) {
                val event =
                    createEvent(
                        semanticsNodeIdToAccessibilityVirtualNodeId(it.node.id),
                        AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY,
                    )
                event.fromIndex = it.fromIndex
                event.toIndex = it.toIndex
                event.action = it.action
                event.movementGranularity = it.granularity
                event.text.add(getIterableTextForAccessibility(it.node))
                sendEvent(event)
            }
        }
        pendingTextTraversedEvent = null
    }

    private fun setAccessibilitySelection(
        node: SemanticsNode,
        start: Int,
        end: Int,
        traversalMode: Boolean,
    ): Boolean {
        // Any widget which has custom action_set_selection needs to provide cursor
        // positions, so events will be sent when cursor position change.
        // When the node is disabled, only the default/virtual set selection can performed.
        if (node.unmergedConfig.contains(SemanticsActions.SetSelection) && node.enabled()) {
            // Hide all selection controllers used for adjusting selection
            // since we are doing so explicitly by other means and these
            // controllers interact with how selection behaves. From TextView.java.
            return node.unmergedConfig[SemanticsActions.SetSelection]
                .action
                ?.invoke(start, end, traversalMode) ?: false
        }
        if (start == end && end == accessibilityCursorPosition) {
            return false
        }
        val text = getIterableTextForAccessibility(node) ?: return false
        accessibilityCursorPosition =
            if (start >= 0 && start == end && end <= text.length) {
                start
            } else {
                AccessibilityCursorPositionUndefined
            }
        val nonEmptyText = text.isNotEmpty()
        val event =
            createTextSelectionChangedEvent(
                semanticsNodeIdToAccessibilityVirtualNodeId(node.id),
                if (nonEmptyText) accessibilityCursorPosition else null,
                if (nonEmptyText) accessibilityCursorPosition else null,
                if (nonEmptyText) text.length else null,
                text,
            )
        sendEvent(event)
        sendPendingTextTraversedAtGranularityEvent(node.id)
        return true
    }

    /**
     * Returns the directional selection start (anchor) index in original text; may be greater than
     * [getAccessibilitySelectionEnd] for reversed selections, matching `TextView`.
     */
    private fun getAccessibilitySelectionStart(node: SemanticsNode): Int {
        // If there is ContentDescription, it will be used instead of text during traversal.
        if (
            !node.unmergedConfig.contains(SemanticsProperties.ContentDescription) &&
                node.unmergedConfig.contains(SemanticsProperties.TextSelectionRange)
        ) {
            return node.unmergedConfig[SemanticsProperties.TextSelectionRange].start
        }
        return accessibilityCursorPosition
    }

    private fun getAccessibilitySelectionEnd(node: SemanticsNode): Int {
        // If there is ContentDescription, it will be used instead of text during traversal.
        if (
            !node.unmergedConfig.contains(SemanticsProperties.ContentDescription) &&
                node.unmergedConfig.contains(SemanticsProperties.TextSelectionRange)
        ) {
            return node.unmergedConfig[SemanticsProperties.TextSelectionRange].end
        }
        return accessibilityCursorPosition
    }

    private fun isAccessibilitySelectionExtendable(node: SemanticsNode): Boolean {
        // Currently only TextField is extendable. Static text may become extendable later.
        return !node.unmergedConfig.contains(SemanticsProperties.ContentDescription) &&
            node.unmergedConfig.contains(SemanticsProperties.EditableText)
    }

    private fun getIteratorForGranularity(
        node: SemanticsNode?,
        granularity: Int,
    ): AccessibilityIterators.TextSegmentIterator? {
        if (node == null) return null

        val text = getIterableTextForAccessibility(node)
        if (text.isNullOrEmpty()) {
            return null
        }
        // TODO(b/160190186) Make sure locale is right in AccessibilityIterators.
        val iterator: AccessibilityIterators.AbstractTextSegmentIterator
        @Suppress("DEPRECATION")
        when (granularity) {
            AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_CHARACTER -> {
                iterator =
                    AccessibilityIterators.CharacterTextSegmentIterator.getInstance(
                        view.context.resources.configuration.locale
                    )
                iterator.initialize(text)
            }
            AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_WORD -> {
                iterator =
                    AccessibilityIterators.WordTextSegmentIterator.getInstance(
                        view.context.resources.configuration.locale
                    )
                iterator.initialize(text)
            }
            AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PARAGRAPH -> {
                iterator = AccessibilityIterators.ParagraphTextSegmentIterator.getInstance()
                iterator.initialize(text)
            }
            AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_LINE,
            AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_PAGE -> {
                // Line and page granularity are only for static text or text field.
                if (!node.unmergedConfig.contains(SemanticsActions.GetTextLayoutResult)) {
                    return null
                }
                val textLayoutResult = getTextLayoutResult(node.unmergedConfig) ?: return null
                if (granularity == AccessibilityNodeInfoCompat.MOVEMENT_GRANULARITY_LINE) {
                    iterator = AccessibilityIterators.LineTextSegmentIterator.getInstance()
                    iterator.initialize(text, textLayoutResult)
                } else {
                    iterator = AccessibilityIterators.PageTextSegmentIterator.getInstance()
                    // TODO: the node should be text/textfield node instead of the current node.
                    iterator.initialize(text, textLayoutResult, node)
                }
            }
            else -> return null
        }
        return iterator
    }

    /**
     * Gets the text reported for accessibility purposes. If a text node has a content description
     * in the unmerged config, it will be used instead of the text.
     *
     * This function is basically prioritising the content description over the text or editable
     * text of the text and text field nodes.
     */
    private fun getIterableTextForAccessibility(node: SemanticsNode?): String? {
        if (node == null) {
            return null
        }
        // Note in android framework, TextView set this to its text. This is changed to
        // prioritize content description, even for Text.
        if (node.unmergedConfig.contains(SemanticsProperties.ContentDescription)) {
            return node.unmergedConfig[SemanticsProperties.ContentDescription].fastJoinToString(",")
        }

        if (node.unmergedConfig.contains(SemanticsProperties.EditableText)) {
            return node.unmergedConfig.getTextForTextField()?.text
        }

        return getTextForTranslationOrFirstText(node.unmergedConfig)?.text
    }

    private fun SemanticsPropertyProvider.getTextForTextField(): AnnotatedString? {
        return getOrNull(SemanticsProperties.EditableText)
    }

    private inner class ComposeAccessibilityNodeProvider : AccessibilityNodeProviderCompat() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfoCompat? {
            return createNodeInfo(virtualViewId).also {
                if (sendingFocusAffectingEvent) {
                    if (virtualViewId == accessibilityFocusedVirtualViewId) {
                        currentlyAccessibilityFocusedANI = it
                    }
                    if (virtualViewId == focusedVirtualViewId) {
                        currentlyFocusedANI = it
                    }
                }
            }
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            return performActionHelper(virtualViewId, action, arguments)
        }

        override fun addExtraDataToAccessibilityNodeInfo(
            virtualViewId: Int,
            info: AccessibilityNodeInfoCompat,
            extraDataKey: String,
            arguments: Bundle?,
        ) {
            addExtraDataToAccessibilityNodeInfoHelper(virtualViewId, info, extraDataKey, arguments)
        }

        override fun findFocus(focus: Int): AccessibilityNodeInfoCompat? {
            return when (focus) {
                // TODO(b/364744967): add test for  FOCUS_ACCESSIBILITY
                FOCUS_ACCESSIBILITY ->
                    if (accessibilityFocusedVirtualViewId == InvalidId) null
                    else createAccessibilityNodeInfo(accessibilityFocusedVirtualViewId)
                FOCUS_INPUT ->
                    if (focusedVirtualViewId == InvalidId) null
                    else createAccessibilityNodeInfo(focusedVirtualViewId)
                else -> throw IllegalArgumentException("Unknown focus type: $focus")
            }
        }
    }

    private fun addSetProgressAction(
        info: AccessibilityNodeInfoCompat,
        semanticsNode: SemanticsNode,
    ) {
        if (semanticsNode.enabled()) {
            semanticsNode.unmergedConfig.getOrNull(SemanticsActions.SetProgress)?.let {
                info.addAction(
                    AccessibilityActionCompat(android.R.id.accessibilityActionSetProgress, it.label)
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private object Api28Impl {
        @JvmStatic
        fun setScrollDelta(event: AccessibilityEvent, deltaX: Int, deltaY: Int) {
            event.scrollDeltaX = deltaX
            event.scrollDeltaY = deltaY
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private object Api29Impl {
        @JvmStatic
        fun addPageActions(info: AccessibilityNodeInfoCompat, semanticsNode: SemanticsNode) {
            val role = semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.Role)
            if (semanticsNode.enabled() && role != Carousel) {
                semanticsNode.unmergedConfig.getOrNull(PageUp)?.let {
                    info.addAction(
                        AccessibilityActionCompat(android.R.id.accessibilityActionPageUp, it.label)
                    )
                }
                semanticsNode.unmergedConfig.getOrNull(PageDown)?.let {
                    info.addAction(
                        AccessibilityActionCompat(
                            android.R.id.accessibilityActionPageDown,
                            it.label,
                        )
                    )
                }
                semanticsNode.unmergedConfig.getOrNull(PageLeft)?.let {
                    info.addAction(
                        AccessibilityActionCompat(
                            android.R.id.accessibilityActionPageLeft,
                            it.label,
                        )
                    )
                }
                semanticsNode.unmergedConfig.getOrNull(PageRight)?.let {
                    info.addAction(
                        AccessibilityActionCompat(
                            android.R.id.accessibilityActionPageRight,
                            it.label,
                        )
                    )
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private object Api37Impl {

        /**
         * Returns true if [setExtraRenderingInfo] would add ExtraRenderingInfo, false if there are
         * no rendering properties to be populated.
         */
        @JvmStatic
        fun hasExtraDataRenderingInfo(
            info: AccessibilityNodeInfoCompat,
            semanticsNode: SemanticsNode,
        ): Boolean {
            return !info.text.isNullOrEmpty() ||
                semanticsNode.unmergedConfig.contains(SemanticsProperties.EditableText) ||
                semanticsNode.unmergedConfig.contains(SemanticsActions.GetTextLayoutResult) ||
                semanticsNode.unmergedConfig.contains(SemanticsProperties.BackgroundColor)
        }

        @JvmStatic
        fun setExtraRenderingInfo(node: SemanticsNode, info: AccessibilityNodeInfo) {
            if (!node.layoutInfo.isAttached) return

            val builder = AccessibilityNodeInfo.ExtraRenderingInfo.Builder()

            val textColor = node.getPrimaryTextColor()
            if (textColor != null) {
                builder.setTextColor(textColor)
            }

            val linkColor = node.getLinkTextColor()
            if (linkColor != null) {
                builder.setLinkTextColor(linkColor)
            }

            // 4. Background Color
            val backgroundColor = node.getBackgroundColor()
            if (backgroundColor != null) {
                builder.setBackgroundColor(backgroundColor)
            }

            info.extraRenderingInfo = builder.build()
        }

        @JvmStatic
        fun setInputTextSuggestionTextChangeTypes(node: SemanticsNode, event: AccessibilityEvent) {
            val inputTextSuggestionState =
                node.unmergedConfig.getOrNull(SemanticsProperties.InputTextSuggestionState)
            val textCompositionRange =
                node.unmergedConfig.getOrNull(SemanticsProperties.TextCompositionRange)
            var textChangeTypes = AccessibilityEvent.TEXT_CHANGE_TYPE_UNDEFINED

            if (textCompositionRange != null) {
                textChangeTypes =
                    textChangeTypes or AccessibilityEvent.TEXT_CHANGE_TYPE_IN_COMPOSITION
            }

            if (
                inputTextSuggestionState != null &&
                    inputTextSuggestionState.isTransliterationSuggestionSelected
            ) {
                textChangeTypes =
                    textChangeTypes or
                        AccessibilityEvent.TEXT_CHANGE_TYPE_CONVERSION_SUGGESTION_SELECTED_BY_IME
            }

            if (
                inputTextSuggestionState != null &&
                    inputTextSuggestionState.isCommittedByInputMethodEditor
            ) {
                textChangeTypes =
                    textChangeTypes or AccessibilityEvent.TEXT_CHANGE_TYPE_COMMITTED_BY_IME
            }

            event.textChangeTypes = event.textChangeTypes or textChangeTypes
        }
    }
}

// Note: This function was separated into a static function due to b/375509809.
/**
 * Calculates custom traversal order for the semantics tree represented by [currentSemanticsNodes]
 * and saves the result in [outputBeforeMap] and [outputAfterMap].
 *
 * @param currentSemanticsNodes: A map of all the nodes in the semantics tree.
 * @param outputBeforeMap: A mutable map that is an output of this function. It stores references to
 *   node that should be traversed before the node specified by the id.
 * @param outputAfterMap: A mutable map that is an output of this function. It stores references to
 *   node that should be traversed after the node specified by the id.
 * @param resources: Application resources.
 */
@OptIn(ExperimentalComposeUiHostApi::class)
private fun setTraversalValues(
    currentSemanticsNodes: IntObjectMap<AdjustedSemanticsNode>,
    outputBeforeMap: MutableIntIntMap,
    outputAfterMap: MutableIntIntMap,
    resources: Resources,
) {
    outputBeforeMap.clear()
    outputAfterMap.clear()

    val hostSemanticsNode =
        currentSemanticsNodes[AccessibilityNodeProviderCompat.HOST_VIEW_ID]?.semanticsNode!!

    val semanticsOrderList =
        hostSemanticsNode.subtreeSortedByGeometryGrouping(
            isVisible = { currentSemanticsNodes.containsKey(it.id) },
            isFocusableContainer = {
                isScreenReaderFocusable(
                    it,
                    resources,
                    currentSemanticsNodes[it.id]?.isInMergingHiddenSubtree == true,
                )
            },
            listToSort = listOf(hostSemanticsNode),
        )

    // Iterate through our ordered list, and creating a mapping of current node to next node ID
    // We'll later read through this and set traversal order with IdToBeforeMap
    for (i in 1..semanticsOrderList.lastIndex) {
        val prevId = semanticsOrderList[i - 1].id
        val currId = semanticsOrderList[i].id
        outputBeforeMap[prevId] = currId
        outputAfterMap[currId] = prevId
    }
}

/** Determines if the node should explicitly map to the merging on accessibility side */
@OptIn(ExperimentalComposeUiHostApi::class)
private fun isScreenReaderFocusable(
    node: SemanticsNode,
    resources: Resources,
    isInMergingHiddenSubtree: Boolean = false,
): Boolean {
    if (node.isHidden || isInMergingHiddenSubtree) return false

    // If the node explicitly merges its descendants, we map it directly to the merging
    // algorithm on the accessibility side.
    if (node.unmergedConfig.isMergingSemanticsOfDescendants) return true

    // Otherwise, we instruct the accessibility service to focus on the node iff:
    // 1. It is not part of a higher-level merging container (which would take focus itself).
    // 2. It is a leaf node.
    // 3. It has explicit text, content description, or state to announce.
    val nodeContentDescriptionOrNull =
        node.unmergedConfig.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
    val isSpeakingNode =
        nodeContentDescriptionOrNull != null ||
            getInfoText(node) != null ||
            getInfoStateDescriptionOrNull(node, resources) != null ||
            getInfoIsCheckable(node)

    return isSpeakingNode && node.isUnmergedLeafNode
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalComposeUiHostApi::class)
private val SemanticsNode.isUnmergedLeafNode: Boolean
    get() {
        if (isFake) return false
        // To be considered a leaf, this node must have no accessibility children. Inline
        // hyperlinks don't count: we expose them to accessibility services via URLSpans rather
        // than separate virtual nodes, and hasAccessibilityChild ignores them.
        if (hasAccessibilityChild()) {
            return false
        }
        val hasMergingParent =
            layoutInfo.findClosestParentNode {
                it.semanticsConfiguration?.isMergingSemanticsOfDescendants == true
            } != null
        return !hasMergingParent
    }

@OptIn(ExperimentalComposeUiHostApi::class)
private fun getTextForTranslationOrFirstText(config: SemanticsPropertyProvider): AnnotatedString? {
    if (config.getOrNull(SemanticsProperties.IsShowingTextSubstitution) == true) {
        config.getOrNull(SemanticsProperties.TextSubstitution)?.let {
            return it
        }
    }
    return config.getOrNull(SemanticsProperties.Text)?.firstOrNull()
}

@OptIn(ExperimentalComposeUiHostApi::class)
private fun getInfoText(node: SemanticsNode): AnnotatedString? = getInfoText(node.unmergedConfig)

@OptIn(ExperimentalComposeUiHostApi::class)
private fun getInfoText(config: SemanticsPropertyProvider): AnnotatedString? {
    val editableTextToAssign = config.getOrNull(SemanticsProperties.EditableText)
    val textToAssign = getTextForTranslationOrFirstText(config)
    return editableTextToAssign ?: textToAssign
}

@OptIn(ExperimentalComposeUiHostApi::class)
private fun getInfoStateDescriptionOrNull(node: SemanticsNode, resources: Resources): String? {
    var stateDescription = node.unmergedConfig.getOrNull(SemanticsProperties.StateDescription)
    val toggleState = node.unmergedConfig.getOrNull(SemanticsProperties.ToggleableState)
    val role = node.unmergedConfig.getOrNull(SemanticsProperties.Role)

    // Check toggle state and retrieve description accordingly
    toggleState?.let {
        when (it) {
            ToggleableState.On -> {
                // Unfortunately, talkback has a bug of using "checked", so we set state
                // description here
                if (role == Role.Switch && stateDescription == null) {
                    stateDescription = resources.getString(R.string.state_on)
                }
            }
            ToggleableState.Off -> {
                // Unfortunately, talkback has a bug of using "not checked", so we set state
                // description here
                if (role == Role.Switch && stateDescription == null) {
                    stateDescription = resources.getString(R.string.state_off)
                }
            }
            ToggleableState.Indeterminate -> {
                if (stateDescription == null) {
                    stateDescription = resources.getString(R.string.indeterminate)
                }
            }
        }
    }

    // Check Selected property and retrieve description accordingly
    node.unmergedConfig.getOrNull(SemanticsProperties.Selected)?.let {
        if (role != Role.Tab) {
            if (stateDescription == null) {
                // If a radio entry (radio button + text) is selectable, it won't have the role
                // RadioButton, so if we use info.isCheckable/info.isChecked, talkback will say
                // "checked/not checked" instead "selected/note selected".
                stateDescription =
                    if (it) {
                        resources.getString(R.string.selected)
                    } else {
                        resources.getString(R.string.not_selected)
                    }
            }
        }
    }

    // Check if a node has progress bar range info and retrieve description accordingly
    val rangeInfo = node.unmergedConfig.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
    rangeInfo?.let {
        // let's set state description here and use state description change events.
        // otherwise, we need to send out type_view_selected event, as the old android
        // versions do. But the support for type_view_selected event for progress bars
        // maybe deprecated in talkback in the future.
        if (rangeInfo !== ProgressBarRangeInfo.Indeterminate) {
            if (stateDescription == null) {
                val valueRange = rangeInfo.range
                val progress =
                    (if (valueRange.endInclusive - valueRange.start == 0f) 0f
                        else
                            (rangeInfo.current - valueRange.start) /
                                (valueRange.endInclusive - valueRange.start))
                        .fastCoerceIn(0f, 1f)

                // We only display 0% or 100% when it is exactly 0% or 100%.
                val percent =
                    when (progress) {
                        0f -> 0
                        1f -> 100
                        else -> (progress * 100).fastRoundToInt().coerceIn(1, 99)
                    }
                stateDescription = resources.getString(R.string.template_percent, percent)
            }
        } else if (stateDescription == null) {
            stateDescription = resources.getString(R.string.in_progress)
        }
    }

    if (node.unmergedConfig.contains(SemanticsProperties.EditableText)) {
        stateDescription = createStateDescriptionForTextField(node, resources)
    }

    return stateDescription
}

/**
 * Empty text field should not be ignored by the TB so we set a state description. When there is a
 * speakable child, like a label or a placeholder text, setting this state description is redundant
 */
@OptIn(ExperimentalComposeUiHostApi::class)
private fun createStateDescriptionForTextField(node: SemanticsNode, resources: Resources): String? {
    // Read single merged keys instead of building the merged configuration.
    val mergedNodeIsUnspeakable =
        node.getMergedOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() &&
            node.getMergedOrNull(SemanticsProperties.Text).isNullOrEmpty() &&
            node.getMergedOrNull(SemanticsProperties.EditableText).isNullOrEmpty() &&
            node.getMergedOrNull(SemanticsProperties.HintText).isNullOrEmpty()
    return if (mergedNodeIsUnspeakable) resources.getString(R.string.state_empty) else null
}

@OptIn(ExperimentalComposeUiHostApi::class)
private fun getInfoIsCheckable(node: SemanticsNode): Boolean {
    var isCheckable = false
    val toggleState = node.unmergedConfig.getOrNull(SemanticsProperties.ToggleableState)
    val role = node.unmergedConfig.getOrNull(SemanticsProperties.Role)

    toggleState?.let { isCheckable = true }

    node.unmergedConfig.getOrNull(SemanticsProperties.Selected)?.let {
        if (role != Role.Tab) {
            isCheckable = true
        }
    }

    return isCheckable
}

// TODO(mnuzen): Move common semantics logic into `SemanticsUtils` file to make a11y delegate
// shorter and more readable.
private fun SemanticsNode.enabled() = (!config.contains(SemanticsProperties.Disabled))

private fun isIgnoredForAccessibilityContentChange(key: SemanticsPropertyKey<*>): Boolean =
    // Properties not exposed via AccessibilityNodeInfo (used by autofill, content capture, or
    // tests); text and toggle accessibility events are handled via EditableText and
    // ToggleableState.
    key == SemanticsProperties.FillableData ||
        key == SemanticsProperties.InputText ||
        key == SemanticsProperties.ContentType ||
        key == SemanticsProperties.ContentDataType ||
        key == SemanticsActions.OnFillData ||
        @Suppress("DEPRECATION") (key == SemanticsActions.OnAutofillText) ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            key == SemanticsPropertiesAndroid.CredentialRequest)

private fun SemanticsNode.propertiesDeleted(oldConfig: SemanticsConfiguration): Boolean {
    val currentProps = _unmergedConfig.props
    return oldConfig.props.any { key, _ ->
        key != SemanticsProperties.TextSubstitution &&
            key != SemanticsProperties.IsShowingTextSubstitution &&
            !isIgnoredForAccessibilityContentChange(key) &&
            !currentProps.containsKey(key)
    }
}

private val SemanticsNode.isRtl
    get() = layoutInfo.layoutDirection == LayoutDirection.Rtl

@OptIn(ExperimentalComposeUiApi::class, ExperimentalComposeUiHostApi::class)
private fun SemanticsNode.excludeLineAndPageGranularities(): Boolean {
    // text field that is not in focus
    if (
        unmergedConfig.contains(SemanticsProperties.EditableText) &&
            unmergedConfig.getOrNull(SemanticsProperties.Focused) != true
    )
        return true

    // text nodes that are part of the 'merged' text field, for example hint or label.
    val ancestor = layoutInfo.findClosestParentNode {
        // looking for text field merging node
        val ancestorConfig = it.semanticsConfiguration
        ancestorConfig?.isMergingSemanticsOfDescendants == true &&
            ancestorConfig.contains(SemanticsProperties.EditableText)
    }
    return ancestor != null &&
        ancestor.semanticsConfiguration?.getOrNull(SemanticsProperties.Focused) != true
}

private fun AccessibilityAction<*>.accessibilityEquals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is AccessibilityAction<*>) return false

    if (label != other.label) return false
    if (action == null && other.action != null) return false
    if (action != null && other.action == null) return false

    return true
}

@Deprecated(
    message = "Use ContentCapture.isEnabled instead",
    replaceWith =
        ReplaceWith(
            expression = "!ContentCaptureManager.isEnabled",
            imports =
                ["androidx.compose.ui.contentcapture.ContentCaptureManager.Companion.isEnabled"],
        ),
    level = DeprecationLevel.WARNING,
)
@Suppress("GetterSetterNames")
@ExperimentalComposeUiApi
public var DisableContentCapture: Boolean
    get() = ContentCaptureManager.isEnabled
    set(value) {
        ContentCaptureManager.isEnabled = value
    }
