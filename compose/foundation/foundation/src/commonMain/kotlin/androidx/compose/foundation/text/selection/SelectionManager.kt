/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.compose.foundation.text.selection

import androidx.annotation.VisibleForTesting
import androidx.collection.LongObjectMap
import androidx.collection.emptyLongObjectMap
import androidx.collection.mutableLongIntMapOf
import androidx.collection.mutableLongObjectMapOf
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.contextmenu.ContextMenuScope
import androidx.compose.foundation.contextmenu.ContextMenuState
import androidx.compose.foundation.gestures.awaitAllPointersUpWithSlopDetection
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitPrimaryFirstDown
import androidx.compose.foundation.internal.checkPreconditionNotNull
import androidx.compose.foundation.internal.requirePrecondition
import androidx.compose.foundation.internal.requirePreconditionNotNull
import androidx.compose.foundation.text.Handle
import androidx.compose.foundation.text.TextContextMenuItems
import androidx.compose.foundation.text.TextContextMenuItems.*
import androidx.compose.foundation.text.TextDragObserver
import androidx.compose.foundation.text.TextItem
import androidx.compose.foundation.text.contextmenu.modifier.ToolbarRequester
import androidx.compose.foundation.text.contextmenu.modifier.ToolbarRequesterImpl
import androidx.compose.foundation.text.contextmenu.modifier.showTextContextMenuOnSecondaryClick
import androidx.compose.foundation.text.contextmenu.modifier.textContextMenuToolbarHandler
import androidx.compose.foundation.text.contextmenu.modifier.translateRootToDestination
import androidx.compose.foundation.text.input.internal.coerceIn
import androidx.compose.foundation.text.isPositionInsideSelection
import androidx.compose.foundation.text.modifiers.DefaultMouseSelectionObserver
import androidx.compose.foundation.text.selection.Selection.AnchorInfo
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.PinnableContainer.PinnedHandle
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastFold
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.fastMapNotNull
import kotlin.math.absoluteValue
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** A bridge class between user interaction to the text composables for text selection. */
internal class SelectionManager(private val selectionRegistrar: SelectionRegistrarImpl) :
    RememberObserver {

    private val _selection: MutableState<Selection?> = mutableStateOf(null)

    /** The current selection. */
    var selection: Selection?
        get() = _selection.value
        set(value) {
            if (_selection.value == value) return
            _selection.value = value
            if (value != null) {
                updateHandleOffsets()
            }
            // SelectionRegistrar.subselections are updated in selectAll, onRelease, and
            // extendSelectionByWord already so they don't need to be updated here.
            updatePinnedSelectables()
        }

    /** Is touch mode active */
    private val _isInTouchMode = mutableStateOf(true)
    var isInTouchMode: Boolean
        get() = _isInTouchMode.value
        set(value) {
            if (_isInTouchMode.value != value) {
                _isInTouchMode.value = value
                updateSelectionToolbar()
            }
        }

    /**
     * The manager will invoke this every time it comes to the conclusion that the selection should
     * change. The expectation is that this callback will end up causing `setSelection` to get
     * called. This is what makes this a "controlled component".
     */
    var onSelectionChange: (Selection?) -> Unit = { selection = it }
        set(newOnSelectionChange) {
            // Wrap the given lambda with one that sets the selection immediately.
            // The onSelectionChange loop requires a composition to happen for the selection
            // to be updated, so we want to shorten that loop for gesture use cases where
            // multiple selection changing events can be acted on within a single composition
            // loop. Previous selection is used as part of that loop so keeping it up to date
            // is important.
            field = { newSelection ->
                selection = newSelection
                newOnSelectionChange(newSelection)
            }
        }

    /** [HapticFeedback] handle to perform haptic feedback. */
    var hapticFeedBack: HapticFeedback? = null

    /** A handler to perform a Copy action */
    var onCopyHandler: ((AnnotatedString) -> Unit)? = null

    /** [TextToolbar] to show floating toolbar(post-M) or primary toolbar(pre-M). */
    var textToolbar: TextToolbar? = null

    @VisibleForTesting internal var toolbarRequester: ToolbarRequester = ToolbarRequesterImpl()

    /** Focus requester used to request focus when selection becomes active. */
    var focusRequester: FocusRequester = FocusRequester()

    /** Return true if the corresponding SelectionContainer has a child that is focused. */
    var hasFocus: Boolean by mutableStateOf(false)

    /** Return true if dragging gesture is currently in process. */
    private val isDraggingInProgress
        get() = draggingHandle != null

    /**
     * When set to true, it will make SelectionManager ignore a copy key event (Ctrl/Cmd + C). It's
     * necessary when it's preferred to handle the native Clipboard copy event, rather than the key
     * event.
     */
    internal var shouldIgnoreCopyKeyEvent: Boolean = false

    /** Modifier for selection container. */
    val modifier
        get() =
            Modifier.onClearSelectionRequested { onRelease() }
                .then(
                    SelectionContainerPositionObserverElement(
                        manager = this,
                        observePositionChanges =
                            @OptIn(ExperimentalFoundationApi::class)
                            (ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled &&
                                showToolbar),
                    )
                )
                .focusRequester(focusRequester)
                .onFocusChanged { focusState ->
                    if (!focusState.hasFocus && hasFocus) {
                        onRelease()
                    }
                    this.hasFocus = focusState.hasFocus
                }
                .focusTarget()
                .updateSelectionTouchMode { isInTouchMode = it }
                .onKeyEvent {
                    if (!shouldIgnoreCopyKeyEvent && isCopyKeyEvent(it)) {
                        copy()
                        true
                    } else {
                        false
                    }
                }
                .then(
                    @OptIn(ExperimentalFoundationApi::class)
                    if (ComposeFoundationFlags.isMouseSelectionBetweenTextEnabled) {
                        Modifier.pointerInput(Unit) {
                            awaitSelectionGestures(mouseSelectionObserver, null)
                        }
                    } else {
                        Modifier
                    }
                )
                .then(if (shouldShowMagnifier) Modifier.selectionMagnifier(this) else Modifier)
                .addContextMenuComponents()

    private val derivedContentRect: Rect? by derivedStateOf { getContentRect() }

    val contextMenuAreaModifier
        get() =
            Modifier.showTextContextMenuOnSecondaryClick { clickLocation ->
                    getContextTextAndSelection()?.let { (text, selection) ->
                        platformSelectionBehaviors?.onShowContextMenu(
                            text = text,
                            selection = selection,
                            secondaryClickLocation = clickLocation,
                        )
                    }
                }
                .textContextMenuToolbarHandler(
                    requester = toolbarRequester,
                    computeContentBounds = { destinationCoordinates ->
                        val rootBounds =
                            derivedContentRect ?: return@textContextMenuToolbarHandler null
                        val localCoordinates = checkPreconditionNotNull(containerLayoutCoordinates)
                        translateRootToDestination(
                            rootContentBounds = rootBounds,
                            localCoordinates = localCoordinates,
                            destinationCoordinates = destinationCoordinates,
                        )
                    },
                    onShow = {
                        getContextTextAndSelection()?.let { (text, selection) ->
                            platformSelectionBehaviors?.onShowSelectionToolbar(text, selection)
                        }
                    },
                )

    private var previousPosition: Offset? = null

    /** Layout Coordinates of the selection container. */
    var containerLayoutCoordinates: LayoutCoordinates? = null
        set(value) {
            field = value

            // If we have a restored selection but no subselections yet, compute and restore them
            // now that the layout is attached.
            if (value != null && value.isAttached) {
                selection?.let { currentSelection ->
                    if (selectionRegistrar.subselections.isEmpty()) {
                        updateSubSelections(currentSelection)
                        focusRequester.requestFocus()
                    }
                }
            }

            if (hasFocus && selection != null) {
                val positionInWindow = value?.positionInWindow()
                if (previousPosition != positionInWindow) {
                    previousPosition = positionInWindow
                    updateHandleOffsets()
                    updateSelectionToolbar()
                }
            }
        }

    /** Updated whenever a position change is received on a selected text. */
    internal var positionChangeState by mutableStateOf(Unit, neverEqualPolicy())

    /**
     * Tracks whether [positionChangeState] has already been invalidated for an unconsumed batch of
     * selected-text position changes, preventing redundant snapshot writes when many selected texts
     * move in the same layout pass.
     */
    internal var isPositionChangePending: Boolean = false

    internal fun onObservedPositionChange() {
        isPositionChangePending = false
        if (showToolbar) {
            updateSelectionToolbar()
        }
    }

    /**
     * The calculated position of the start handle in the [SelectionContainer] coordinates. It is
     * null when handle shouldn't be displayed. It is a [State] so reading it during the composition
     * will cause recomposition every time the position has been changed.
     */
    var startHandlePosition: Offset? by mutableStateOf(null)
        private set

    /**
     * The calculated position of the end handle in the [SelectionContainer] coordinates. It is null
     * when handle shouldn't be displayed. It is a [State] so reading it during the composition will
     * cause recomposition every time the position has been changed.
     */
    var endHandlePosition: Offset? by mutableStateOf(null)
        private set

    /**
     * The handle that is currently being dragged, or null when no handle is being dragged. To get
     * the position of the last drag event, use [currentDragPosition].
     */
    var draggingHandle: Handle? by mutableStateOf(null)
        private set

    /** Line height on start handle position */
    val startHandleLineHeight: Float
        get() {
            val selection = this.selection ?: return 0f
            val selectable = selection.start.let(::getAnchorSelectable) ?: return 0f
            return selectable.getLineHeight(selection.start.offset)
        }

    /** Line height on end handle position */
    val endHandleLineHeight: Float
        get() {
            val selection = this.selection ?: return 0f
            val selectable = selection.end.let(::getAnchorSelectable) ?: return 0f
            return selectable.getLineHeight(selection.end.offset)
        }

    /**
     * When a handle is being dragged (i.e. [draggingHandle] is non-null), this is the last position
     * of the actual drag event. It is not clamped to handle positions. Null when not being dragged.
     */
    var currentDragPosition: Offset? by mutableStateOf(null)
        private set

    private val shouldShowMagnifier
        get() = isDraggingInProgress && isInTouchMode && !isTriviallyCollapsedSelection()

    @VisibleForTesting internal var previousSelectionLayout: SelectionLayout? = null

    /**
     * Whether the user performed selection via a long press, double click or triple click
     * selection. If user performed drag after the initial long press or double/triple click, and
     * also the drag updated the selection, then this value is false. Otherwise, it is true. This
     * variable is only meaningful after onSelectionUpdateStartCallback is called and become
     * meaningless after onSelectionUpdateEndCallback is called.
     */
    private var isLongPressOrClickSelection: Boolean = false

    internal var coroutineScope: CoroutineScope? = null

    internal var platformSelectionBehaviors: PlatformSelectionBehaviors? = null

    /** Maps selectable ids to the corresponding [PinnedHandle], if that selectable is pinned. */
    private val pinnedHandleBySelectableId = mutableLongObjectMapOf<PinnedHandle>()

    private val mouseSelectionObserver by
        lazy(LazyThreadSafetyMode.NONE) {
            selectionRegistrar.DefaultMouseSelectionObserver(
                selectableIdProvider = null,
                layoutCoordinatesProvider = { containerLayoutCoordinates },
            )
        }

    init {
        selectionRegistrar.onPositionChangeCallback = { selectableId ->
            if (selectableId in selectionRegistrar.subselections) {
                @OptIn(ExperimentalFoundationApi::class)
                if (ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled) {
                    val currentSelection = selection
                    if (
                        currentSelection == null ||
                            selectableId == currentSelection.start.selectableId ||
                            selectableId == currentSelection.end.selectableId
                    ) {
                        updateHandleOffsets()
                    }
                    if (!isPositionChangePending) {
                        isPositionChangePending = true
                        positionChangeState = Unit
                    }
                } else {
                    positionChangeState = Unit
                    updateHandleOffsets()
                    updateSelectionToolbar()
                }
            }
        }

        selectionRegistrar.onSelectionUpdateStartCallback =
            { isInTouchMode, layoutCoordinates, rawPosition, selectionMode ->
                val textRect =
                    with(layoutCoordinates.size) { Rect(0f, 0f, width.toFloat(), height.toFloat()) }

                val position =
                    if (textRect.containsInclusive(rawPosition)) {
                        rawPosition
                    } else {
                        rawPosition.coerceIn(textRect)
                    }

                val positionInContainer = convertToContainerCoordinates(layoutCoordinates, position)

                if (positionInContainer.isSpecified) {
                    this.isInTouchMode = isInTouchMode
                    startSelection(
                        position = positionInContainer,
                        isStartHandle = false,
                        adjustment = selectionMode,
                    )

                    focusRequester.requestFocus()
                    hideSelectionToolbar()
                    isLongPressOrClickSelection = true
                }
            }

        selectionRegistrar.onSelectionUpdateSelectAll = { isInTouchMode, selectableId ->
            val (newSelection, newSubselection) =
                selectAllInSelectable(selectableId = selectableId, previousSelection = selection)
            if (newSelection != selection) {
                selectionRegistrar.subselections = newSubselection
                onSelectionChange(newSelection)
            }

            this.isInTouchMode = isInTouchMode
            focusRequester.requestFocus()
            hideSelectionToolbar()
        }

        selectionRegistrar.onSelectionUpdateCallback =
            {
                isInTouchMode,
                layoutCoordinates,
                newPosition,
                previousPosition,
                isStartHandle,
                selectionMode ->
                val newPositionInContainer =
                    convertToContainerCoordinates(layoutCoordinates, newPosition)
                val previousPositionInContainer =
                    convertToContainerCoordinates(layoutCoordinates, previousPosition)

                this.isInTouchMode = isInTouchMode
                updateSelection(
                    position = newPositionInContainer,
                    previousHandlePosition = previousPositionInContainer,
                    isStartHandle = isStartHandle,
                    adjustment = selectionMode,
                )
            }

        selectionRegistrar.onSelectionUpdateEndCallback = {
            showSelectionToolbar()
            // This property is set by updateSelection while dragging, so we need to clear it after
            // the original selection drag.
            draggingHandle = null
            currentDragPosition = null
            previousSelectionLayout = null

            if (isLongPressOrClickSelection && isNonEmptySelection()) {
                suggestSelectionForLongPressOrDoubleClick()
            }
            isLongPressOrClickSelection = false
        }

        // This function is meant to handle changes in the selectable content,
        // such as the text changing.
        selectionRegistrar.onSelectableChangeCallback = { selectableKey ->
            if (selectableKey in selectionRegistrar.subselections) {
                // Clear the selection range of each Selectable.
                onRelease()
                selection = null
            }
        }

        selectionRegistrar.afterSelectableUnsubscribe = { selectableId ->
            if (selectableId == selection?.start?.selectableId) {
                // The selectable that contains a selection handle just unsubscribed.
                // Hide the associated selection handle
                startHandlePosition = null
            }
            if (selectableId == selection?.end?.selectableId) {
                endHandlePosition = null
            }

            if (selectableId in selectionRegistrar.subselections) {
                // Unsubscribing the selectable may make the selection empty, which would hide it.
                updateSelectionToolbar()
            }

            val pinnedHandle = pinnedHandleBySelectableId.remove(selectableId)
            pinnedHandle?.release()
        }
    }

    override fun onRemembered() {}

    override fun onForgotten() {
        // Not sure what scenario can cause the selection manager to be forgotten with the
        // selectables remaining in the composition, but just in case, unpin them.
        unpinAllSelectables()
    }

    override fun onAbandoned() {
        unpinAllSelectables()
    }

    @OptIn(ExperimentalFoundationApi::class)
    private fun unpinAllSelectables() {
        if (!ComposeFoundationFlags.isSelectionAutoScrollEnabled) return

        pinnedHandleBySelectableId.forEachValue { it.release() }
        pinnedHandleBySelectableId.clear()
    }

    @OptIn(ExperimentalFoundationApi::class)
    private fun updatePinnedSelectables() {
        if (!ComposeFoundationFlags.isSelectionAutoScrollEnabled) return

        // Unpin selectables that no longer have a selection
        pinnedHandleBySelectableId.removeIf { selectableId, pinnedHandle ->
            (selectableId !in selectionRegistrar.subselections).also { notSelected ->
                if (notSelected) pinnedHandle.release()
            }
        }

        // Pin selectables that have a selection but are not yet pinned
        selectionRegistrar.subselections.forEach { selectableId, subSelection ->
            if (subSelection.start.offset == subSelection.end.offset) return@forEach
            val selectable = selectionRegistrar.selectableMap[selectableId] ?: return@forEach
            val pinnableContainer = selectable.pinnableContainer ?: return@forEach
            if (selectableId !in pinnedHandleBySelectableId) {
                pinnedHandleBySelectableId[selectableId] = pinnableContainer.pin()
            }
        }
    }

    private fun suggestSelectionForLongPressOrDoubleClick() {
        // The text surrounding the selected text.
        var textInSelectable: CharSequence? = null
        var selectionInSelectable: TextRange? = null
        var targetSelectableId: Long = SelectionRegistrar.InvalidSelectableId

        forEachSelectableWithSelection { selectableId, text, selection, isLastSelectable ->
            // Long press, double click and triple click only select text within one
            // selectable. We check here that only one selectable is selected, and record
            // the text, selection and selectable id for following operations.
            if (isLastSelectable) {
                textInSelectable = text
                selectionInSelectable = selection
                targetSelectableId = selectableId
            }
            false
        }

        if (
            textInSelectable != null &&
                selectionInSelectable != null &&
                targetSelectableId != SelectionRegistrar.InvalidSelectableId &&
                textInSelectable.isNotEmpty()
        ) {
            coroutineScope?.launch {
                val newSelectionRange =
                    platformSelectionBehaviors?.suggestSelectionForLongPressOrDoubleClick(
                        textInSelectable,
                        selectionInSelectable,
                    )
                if (newSelectionRange != null && newSelectionRange != selectionInSelectable) {
                    val selectable = selectionRegistrar.selectableMap[targetSelectableId]
                    // Make sure selectable is still valid. And text is not updated since
                    // we made the query.
                    if (selectable != null && selectable.getText() === textInSelectable) {
                        val textLayout = selectable.textLayoutResult() ?: return@launch
                        val newSelection =
                            Selection(
                                start =
                                    AnchorInfo(
                                        direction =
                                            textLayout.getTextDirectionForOffset(
                                                newSelectionRange.start
                                            ),
                                        offset = newSelectionRange.start,
                                        selectableId = targetSelectableId,
                                    ),
                                end =
                                    AnchorInfo(
                                        direction =
                                            textLayout.getTextDirectionForOffset(
                                                newSelectionRange.end
                                            ),
                                        offset = newSelectionRange.end,
                                        selectableId = targetSelectableId,
                                    ),
                            )

                        selectionRegistrar.subselections =
                            mutableLongObjectMapOf(targetSelectableId, newSelection)
                        onSelectionChange(newSelection)
                        previousSelectionLayout = null
                    }
                }
            }
        }
    }

    /**
     * Returns the [Selectable] responsible for managing the given [AnchorInfo], or null if the
     * anchor is not from a currently-registered [Selectable].
     */
    internal fun getAnchorSelectable(anchor: AnchorInfo): Selectable? {
        return selectionRegistrar.selectableMap[anchor.selectableId]
    }

    private fun updateHandleOffsets() {
        val selection = selection
        val containerCoordinates = containerLayoutCoordinates
        val startSelectable = selection?.start?.let(::getAnchorSelectable)
        val endSelectable = selection?.end?.let(::getAnchorSelectable)
        val startLayoutCoordinates = startSelectable?.getLayoutCoordinates()
        val endLayoutCoordinates = endSelectable?.getLayoutCoordinates()

        if (
            selection == null ||
                containerCoordinates == null ||
                !containerCoordinates.isAttached ||
                (startLayoutCoordinates == null && endLayoutCoordinates == null)
        ) {
            this.startHandlePosition = null
            this.endHandlePosition = null
            return
        }

        val visibleBounds = containerCoordinates.visibleBounds()
        this.startHandlePosition = startLayoutCoordinates?.let { handleCoordinates ->
            // Set the new handle position only if the handle is in visible bounds or
            // the handle is still dragging. If handle goes out of visible bounds during drag,
            // handle popup is also removed from composition, halting the drag gesture. This
            // affects multiple text selection when selected text is configured with maxLines=1
            // and overflow=clip.
            val handlePosition = startSelectable.getHandlePosition(selection, isStartHandle = true)
            if (handlePosition.isUnspecified) return@let null
            val position = containerCoordinates.localPositionOf(handleCoordinates, handlePosition)
            position.takeIf {
                draggingHandle == Handle.SelectionStart || visibleBounds.containsInclusive(it)
            }
        }

        this.endHandlePosition = endLayoutCoordinates?.let { handleCoordinates ->
            val handlePosition = endSelectable.getHandlePosition(selection, isStartHandle = false)
            if (handlePosition.isUnspecified) return@let null
            val position = containerCoordinates.localPositionOf(handleCoordinates, handlePosition)
            position.takeIf {
                draggingHandle == Handle.SelectionEnd || visibleBounds.containsInclusive(it)
            }
        }
    }

    /** Returns non-nullable [containerLayoutCoordinates]. */
    internal fun requireContainerCoordinates(): LayoutCoordinates {
        val coordinates = containerLayoutCoordinates
        requirePreconditionNotNull(coordinates) { "null coordinates" }
        requirePrecondition(coordinates.isAttached) { "unattached coordinates" }
        return coordinates
    }

    internal fun selectAllInSelectable(
        selectableId: Long,
        previousSelection: Selection?,
    ): Pair<Selection?, LongObjectMap<Selection>> {
        val subselections = mutableLongObjectMapOf<Selection>()
        val newSelection =
            selectionRegistrar.sort(requireContainerCoordinates()).fastFold(null) {
                mergedSelection: Selection?,
                selectable: Selectable ->
                val selection =
                    if (selectable.selectableId == selectableId) selectable.getSelectAllSelection()
                    else null
                selection?.let { subselections[selectable.selectableId] = it }
                merge(mergedSelection, selection)
            }
        if (isInTouchMode && newSelection != previousSelection) {
            hapticFeedBack?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        return Pair(newSelection, subselections)
    }

    /** Returns whether the selection encompasses the entire container. */
    @OptIn(ExperimentalFoundationApi::class)
    internal fun isEntireContainerSelected(): Boolean {
        val selectables =
            if (ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled) {
                selectionRegistrar.selectables
            } else {
                selectionRegistrar.sort(requireContainerCoordinates())
            }

        // If there are no selectables, then an empty selection spans the entire container.
        if (selectables.isEmpty()) return true

        // Since some text exists, we must make sure that every selectable is fully selected.
        return selectables.fastAll {
            val text = it.getText()
            if (text.isEmpty()) return@fastAll true // empty text is inherently fully selected

            // If a non-empty selectable isn't included in the sub-selections,
            // then some text in the container is not selected.
            val subSelection =
                selectionRegistrar.subselections[it.selectableId] ?: return@fastAll false

            val selectionStart = subSelection.start.offset
            val selectionEnd = subSelection.end.offset

            // The selection could be reversed,
            // so just verify that the difference between the two offsets matches the text length
            (selectionStart - selectionEnd).absoluteValue == text.length
        }
    }

    /**
     * Updates [SelectionRegistrar.subselections], called when selection changes due to programmatic
     * actions.
     */
    internal fun updateSubSelections(selection: Selection) {
        val selectables = selectionRegistrar.sort(requireContainerCoordinates())
        if (selectables.isEmpty()) return

        selectionRegistrar.subselections =
            createSubSelections(
                selection = selection,
                sortedItems = selectables,
                getId = { it.selectableId },
                getSelectAll = { selectable, isCrossed ->
                    selectable.getSelectAllSelection()?.let { selectAll ->
                        if (isCrossed) {
                            Selection(selectAll.end, selectAll.start, handlesCrossed = true)
                        } else {
                            selectAll
                        }
                    }
                },
                createBoundarySelection = { selectable, isStart, _, isCrossed ->
                    selectable.getSelectAllSelection()?.let { selectAll ->
                        if (isStart) {
                            if (isCrossed) {
                                Selection(selection.start, selectAll.start, handlesCrossed = true)
                            } else {
                                Selection(selection.start, selectAll.end, handlesCrossed = false)
                            }
                        } else {
                            if (isCrossed) {
                                Selection(selectAll.end, selection.end, handlesCrossed = true)
                            } else {
                                Selection(selectAll.start, selection.end, handlesCrossed = false)
                            }
                        }
                    }
                },
            )
    }

    /** Sets Selection internally for testing purposes. */
    @VisibleForTesting
    internal fun setSelection(newSelection: Selection) {
        updateSubSelections(newSelection)
        onSelectionChange(newSelection)
        previousSelectionLayout = null

        // Request focus to show selection handles
        focusRequester.requestFocus()
        showSelectionToolbar()
    }

    /**
     * Sets the selection to the specified [TextRange] within the global space of all Texts inside
     * the [SelectionContainer].
     */
    internal fun setSelection(range: TextRange) {
        val coordinates = containerLayoutCoordinates ?: return
        if (!coordinates.isAttached) return

        val selectables = selectionRegistrar.sort(coordinates)
        if (selectables.isEmpty()) return

        val startAnchor = findAnchorForGlobalOffset(selectables, range.start) ?: return
        val endAnchor = findAnchorForGlobalOffset(selectables, range.end) ?: return
        val newSelection =
            Selection(
                start = startAnchor,
                end = endAnchor,
                handlesCrossed = range.start > range.end,
            )

        updateSubSelections(newSelection)
        onSelectionChange(newSelection)
        previousSelectionLayout = null

        // Request focus to show selection handles
        focusRequester.requestFocus()
        showSelectionToolbar()
    }

    /** Helper for setSelection function. */
    private fun findAnchorForGlobalOffset(
        selectables: List<Selectable>,
        globalOffset: Int,
    ): AnchorInfo? {
        var runningLength = 0
        selectables.fastForEach { selectable ->
            val textLength = selectable.getText().length
            if (globalOffset >= runningLength && globalOffset <= runningLength + textLength) {
                val localOffset = globalOffset - runningLength
                val textLayout = selectable.textLayoutResult()
                val direction = textLayout?.getTextDirectionForOffset(localOffset) ?: return null

                return AnchorInfo(
                    direction = direction,
                    offset = localOffset,
                    selectableId = selectable.selectableId,
                )
            }
            runningLength += textLength
        }
        return null
    }

    /** Creates and sets a selection spanning the entire container. */
    internal fun selectAll() {
        val selectables = selectionRegistrar.sort(requireContainerCoordinates())
        if (selectables.isEmpty()) return

        var firstSubSelection: Selection? = null
        var lastSubSelection: Selection? = null
        val newSubSelections =
            mutableLongObjectMapOf<Selection>().apply {
                selectables.fastForEach { selectable ->
                    val subSelection = selectable.getSelectAllSelection() ?: return@fastForEach
                    if (firstSubSelection == null) firstSubSelection = subSelection
                    lastSubSelection = subSelection
                    put(selectable.selectableId, subSelection)
                }
            }

        if (newSubSelections.isEmpty()) return

        // first/last sub selections are implied to be non-null from here on out
        val newSelection =
            if (firstSubSelection === lastSubSelection) {
                firstSubSelection
            } else {
                Selection(
                    start = firstSubSelection!!.start,
                    end = lastSubSelection!!.end,
                    handlesCrossed = false,
                )
            }

        selectionRegistrar.subselections = newSubSelections
        onSelectionChange(newSelection)
        previousSelectionLayout = null

        // Request focus to show selection handles
        focusRequester.requestFocus()
        showSelectionToolbar()
    }

    /**
     * Extends the selection by a word in the current direction if possible. If nothing is selected,
     * selects the first word.
     */
    internal fun extendSelectionByWord() {
        val containerCoordinates = requireContainerCoordinates()
        val selectables = selectionRegistrar.sort(containerCoordinates)
        if (selectables.isEmpty()) return

        val currentSelection = selection
        if (currentSelection == null) {
            val firstSelectable =
                selectables.fastFirstOrNull { it.getText().isNotEmpty() } ?: return
            val layoutResult = firstSelectable.textLayoutResult() ?: return
            val boundary = layoutResult.getWordBoundary(0)

            val startAnchor =
                AnchorInfo(
                    direction = layoutResult.getTextDirectionForOffset(0),
                    offset = 0,
                    selectableId = firstSelectable.selectableId,
                )
            val endAnchor =
                AnchorInfo(
                    direction = layoutResult.getTextDirectionForOffset(maxOf(0, boundary.end - 1)),
                    offset = boundary.end,
                    selectableId = firstSelectable.selectableId,
                )

            val newSelection = Selection(startAnchor, endAnchor, handlesCrossed = false)

            val newSubSelections = mutableLongObjectMapOf<Selection>()
            newSubSelections[firstSelectable.selectableId] = newSelection

            selectionRegistrar.subselections = newSubSelections
            onSelectionChange(newSelection)
            previousSelectionLayout = null

            // Request focus to show selection handles
            focusRequester.requestFocus()
            showSelectionToolbar()
            return
        }

        var currentSelectableId = currentSelection.end.selectableId
        var currentIndex = selectables.indexOfFirst { it.selectableId == currentSelectableId }
        if (currentIndex == -1) return

        var currentSelectable = selectables[currentIndex]
        var textLayoutResult = currentSelectable.textLayoutResult() ?: return
        var maxOffset = currentSelectable.getText().length
        var currentOffset = currentSelection.end.offset

        if (currentSelection.handlesCrossed) {
            while (currentOffset <= 0) {
                if (currentIndex <= 0) return

                currentIndex--
                currentSelectable = selectables[currentIndex]
                currentSelectableId = currentSelectable.selectableId
                textLayoutResult = currentSelectable.textLayoutResult() ?: return
                maxOffset = currentSelectable.getText().length
                currentOffset = maxOffset
            }

            val boundaryOffset = maxOf(0, currentOffset - 1)
            val boundary = textLayoutResult.getWordBoundary(boundaryOffset)

            currentOffset =
                if (boundary.start < currentOffset) {
                    boundary.start
                } else {
                    val peekOffset = (currentOffset - 1).coerceAtLeast(0)
                    val nextBoundaryStart = textLayoutResult.getWordBoundary(peekOffset).start

                    if (nextBoundaryStart < currentOffset) nextBoundaryStart
                    else (currentOffset - 1).coerceAtLeast(0)
                }
        } else {
            while (currentOffset >= maxOffset) {
                if (currentIndex >= selectables.lastIndex) return

                currentIndex++
                currentSelectable = selectables[currentIndex]
                currentSelectableId = currentSelectable.selectableId
                textLayoutResult = currentSelectable.textLayoutResult() ?: return
                maxOffset = currentSelectable.getText().length
                currentOffset = 0
            }

            val boundary = textLayoutResult.getWordBoundary(currentOffset)

            currentOffset =
                if (boundary.end > currentOffset) {
                    boundary.end
                } else {
                    val peekOffset = (currentOffset + 1).coerceAtMost(maxOf(0, maxOffset - 1))
                    val nextBoundaryEnd = textLayoutResult.getWordBoundary(peekOffset).end

                    if (nextBoundaryEnd > currentOffset) nextBoundaryEnd
                    else (currentOffset + 1).coerceAtMost(maxOffset)
                }
        }

        val directionOffset =
            if (currentSelection.handlesCrossed) {
                currentOffset.coerceAtMost(maxOf(0, maxOffset - 1))
            } else {
                maxOf(0, currentOffset - 1)
            }

        val newEndAnchor =
            AnchorInfo(
                direction = textLayoutResult.getTextDirectionForOffset(directionOffset),
                offset = currentOffset,
                selectableId = currentSelectableId,
            )

        val handlesCrossed =
            if (currentSelection.start.selectableId == currentSelectableId) {
                currentSelection.start.offset > currentOffset
            } else {
                val startIndex = selectables.indexOfFirst {
                    it.selectableId == currentSelection.start.selectableId
                }
                startIndex > currentIndex
            }

        val newSelection = Selection(currentSelection.start, newEndAnchor, handlesCrossed)

        updateSubSelections(newSelection)
        onSelectionChange(newSelection)
        previousSelectionLayout = null

        // Request focus to show selection handles
        focusRequester.requestFocus()
        showSelectionToolbar()
    }

    /**
     * Returns whether the start and end anchors are equal.
     *
     * It is possible that this returns true, but the selection is still empty because it has
     * multiple collapsed selections across multiple selectables. To test for that case, use
     * [isNonEmptySelection].
     */
    internal fun isTriviallyCollapsedSelection(): Boolean {
        val selection = selection ?: return true
        return selection.start == selection.end
    }

    /**
     * Returns whether the selection selects zero characters.
     *
     * It is possible that the selection anchors are different but still result in a zero-width
     * selection. In this case, you may want to still show the selection anchors, but not allow for
     * a user to try and copy zero characters. To test for whether the anchors are equal, use
     * [isTriviallyCollapsedSelection].
     */
    @OptIn(ExperimentalFoundationApi::class)
    internal fun isNonEmptySelection(): Boolean {
        val selection = selection ?: return false
        if (selection.start == selection.end) {
            return false
        }

        if (selection.start.selectableId == selection.end.selectableId) {
            // Selection is in the same selectable, but not the same anchors,
            // so there must be some selected text.
            return true
        }

        // All subselections associated with a selectable must be an empty selection.
        val selectables =
            if (ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled) {
                selectionRegistrar.selectables
            } else {
                selectionRegistrar.sort(requireContainerCoordinates())
            }
        return selectables.fastAny { selectable ->
            selectionRegistrar.subselections[selectable.selectableId]?.run {
                start.offset != end.offset
            } ?: false
        }
    }

    /** Returns currently selected text concatenated by newline characters. */
    internal fun getSelectedText(): AnnotatedString? {
        if (selection == null || selectionRegistrar.subselections.isEmpty()) {
            return null
        }

        return buildAnnotatedString {
            forEachSelectableWithSelection { _, text, selection, isLastSelectable ->
                append(text, selection.min, selection.max)
                if (!isLastSelectable) append('\n')
                true
            }
        }
    }

    /** Returns currently selected texts as a list. */
    internal fun getSelectedTexts(): List<AnnotatedString> {
        if (selection == null || selectionRegistrar.subselections.isEmpty()) {
            return emptyList()
        }

        val selectedTexts = mutableListOf<AnnotatedString>()

        forEachSelectableWithSelection { _, text, selection, _ ->
            val extractedText = text.subSequence(selection.min, selection.max)
            selectedTexts.add(extractedText)
            true
        }

        return selectedTexts
    }

    /** Returns a list of all selectable texts within the container in visual/layout order. */
    internal fun getSelectableTexts(): List<AnnotatedString> {
        if (selectionRegistrar.selectables.isEmpty()) return emptyList()

        val coordinates = containerLayoutCoordinates ?: return emptyList()
        if (!coordinates.isAttached) return emptyList()

        return selectionRegistrar.sort(coordinates).fastMap { it.getText() }
    }

    /**
     * Returns the selected text along with some surrounding context from the selectable(s).
     * - For a single selected selectable, returns its full text, with the `TextRange` marking the
     *   original selection within that text.
     * - For multiple selected selectables, concatenates their relevant portions:
     *     - First selectable: Text from its start up to the end of its selection, joined by '\n'.
     *     - Intermediate selectables: Their selected text portions, joined by `\n`.
     *     - Last selectable: Text from the start of its selection to its end. The `TextRange` marks
     *       the overall selection bounds within this concatenated string.
     *
     * Returns `null` if there's no selection or no selectables.
     *
     * @return A `Pair` of the context [AnnotatedString] and the [TextRange] of the selection within
     *   it, or `null` if no selection.
     */
    internal fun getContextTextAndSelection(): Pair<AnnotatedString, TextRange>? {
        if (selection == null || selectionRegistrar.selectables.isEmpty()) {
            return null
        }

        var start = -1
        var end = -1
        val text = buildAnnotatedString {
            forEachSelectableWithSelection { _, text, selection, isLastSelectable ->
                if (start == -1) {
                    start = selection.min
                    append(text, 0, selection.min)
                }

                append(text, selection.min, selection.max)
                if (!isLastSelectable) {
                    append('\n')
                } else {
                    // set end to current length in AnnotatedString. Builder before appending the
                    // trailing text in the last selectable.
                    end = length
                    append(text, selection.max, text.length)
                }
                true
            }
        }
        if (start == -1 || end == -1) return null

        return Pair(text, TextRange(start, end))
    }

    /**
     * Iterates over each selectable that is currently part of the selection, in their sorted order.
     *
     * For each such selectable, the provided [block] is invoked with:
     * 1. `text`: The [AnnotatedString] content of the current selectable.
     * 2. `selectionRange`: The [TextRange] representing the portion of `text` that is selected
     *    within this specific selectable. This range is relative to the start of `text`.
     * 3. `isLastSelectable`: A [Boolean] indicating whether this is the last selected selectable.
     *
     * [block] returns a [Boolean] indicating whether it should continue iterating over the rest of
     * the [Selectable]s.
     */
    internal inline fun forEachSelectableWithSelection(
        crossinline block:
            (
                selectableId: Long,
                text: AnnotatedString,
                selection: TextRange,
                isLastSelectable: Boolean,
            ) -> Boolean
    ) {
        val sortedSelectables = selectionRegistrar.sort(requireContainerCoordinates())
        val lastSelectableIndex = sortedSelectables.indexOfLast {
            val subSelection = selectionRegistrar.subselections[it.selectableId]
            subSelection != null && subSelection.start.offset != subSelection.end.offset
        }
        // No selectable is selected.
        if (lastSelectableIndex == -1) return

        sortedSelectables.fastForEachIndexed { selectableIndex, selectable ->
            selectionRegistrar.subselections[selectable.selectableId]?.let { subSelection ->
                val currentText = selectable.getText()
                val selectionRange = TextRange(subSelection.start.offset, subSelection.end.offset)
                val isLastSelectable = (selectableIndex >= lastSelectableIndex)
                val shouldContinue =
                    block(selectable.selectableId, currentText, selectionRange, isLastSelectable)
                if (!shouldContinue) return
            }
        }
    }

    internal fun copy() {
        getSelectedText()
            ?.takeIf { it.isNotEmpty() }
            ?.let { textToCopy -> onCopyHandler?.invoke(textToCopy) }
    }

    /**
     * Whether toolbar should be shown right now. Examples: Show toolbar after user finishes
     * selection. Hide it during selection. Hide it when no selection exists.
     */
    internal var showToolbar by mutableStateOf(false)
        private set

    /**
     * Shows the selection toolbar. The toolbar is refreshed even if it is already requested to be
     * shown, so that its position and items reflect the current selection.
     */
    fun showSelectionToolbar() {
        showToolbar = true
        updateSelectionToolbar()
    }

    /** Hides the selection toolbar if it is currently requested to be shown. */
    fun hideSelectionToolbar() {
        if (showToolbar) {
            showToolbar = false
            updateSelectionToolbar()
        }
    }

    private fun toolbarCopy() {
        copy()
        onRelease()
    }

    @OptIn(ExperimentalFoundationApi::class)
    private fun updateSelectionToolbar() {
        if (!hasFocus) {
            return
        }

        if (ComposeFoundationFlags.isNewContextMenuEnabled) {
            if (showToolbar && isInTouchMode && derivedContentRect != null) {
                toolbarRequester.show()
            } else {
                toolbarRequester.hide()
            }
        } else {
            updateSelectionTextToolbar()
        }
    }

    // No need to show the "Copy" context menu item if onCopyHandler is not provided
    internal fun canCopy(): Boolean = onCopyHandler != null && isNonEmptySelection()

    private fun updateSelectionTextToolbar() {
        val textToolbar = textToolbar ?: return
        val rect = if (showToolbar && isInTouchMode) getContentRect() else null
        if (rect != null) {
            textToolbar.showMenu(
                rect = rect,
                onCopyRequested = if (canCopy()) ::toolbarCopy else null,
                onSelectAllRequested = if (isEntireContainerSelected()) null else ::selectAll,
                onAutofillRequested = null,
            )
        } else if (textToolbar.status == TextToolbarStatus.Shown) {
            textToolbar.hide()
        }
    }

    /**
     * Returns the first and last selectables in geometric order that have a subselection without
     * allocating an intermediate list of all selected pairs.
     */
    private fun sortedFirstAndLastSelected(
        containerCoordinates: LayoutCoordinates
    ): List<Pair<Selectable, Selection>> {
        val sorted = selectionRegistrar.sort(containerCoordinates)
        val subselections = selectionRegistrar.subselections
        var first: Selectable? = null
        var firstSub: Selection? = null
        for (i in sorted.indices) {
            val selectable = sorted[i]
            val sub = subselections[selectable.selectableId]
            if (sub != null) {
                first = selectable
                firstSub = sub
                break
            }
        }
        val firstSelectable = first ?: return emptyList()
        var lastSelectable: Selectable = firstSelectable
        var lastSub: Selection = firstSub!!
        for (i in sorted.lastIndex downTo 0) {
            val selectable = sorted[i]
            val sub = subselections[selectable.selectableId]
            if (sub != null) {
                lastSelectable = selectable
                lastSub = sub
                break
            }
        }
        return if (firstSelectable === lastSelectable) {
            listOf(firstSelectable to firstSub!!)
        } else {
            listOf(firstSelectable to firstSub!!, lastSelectable to lastSub)
        }
    }

    /**
     * Calculate selected region as [Rect]. The result is the smallest [Rect] that encapsulates the
     * entire selection, coerced into visible bounds.
     */
    @VisibleForTesting
    @OptIn(ExperimentalFoundationApi::class)
    internal fun getContentRect(): Rect? {
        // TODO(grantapher) Instead of a useless state read, the state should be incorporated into
        //   the selectables themselves.
        positionChangeState // State read. Updated when a selected text position changes.
        isPositionChangePending = false

        selection ?: return null
        val containerCoordinates = containerLayoutCoordinates ?: return null
        if (!containerCoordinates.isAttached) return null

        val selectableSubSelections =
            if (ComposeFoundationFlags.isSelectionPositionChangeOptimizationEnabled) {
                sortedFirstAndLastSelected(containerCoordinates)
            } else {
                selectionRegistrar
                    .sort(requireContainerCoordinates())
                    .fastMapNotNull { selectable ->
                        selectionRegistrar.subselections[selectable.selectableId]?.let {
                            selectable to it
                        }
                    }
                    .firstAndLast()
            }

        if (selectableSubSelections.isEmpty()) return null
        val selectedRegionRect =
            getSelectedRegionRect(selectableSubSelections, containerCoordinates)

        if (selectedRegionRect == invertedInfiniteRect) return null

        val visibleRect = containerCoordinates.visibleBounds().intersect(selectedRegionRect)
        // if the rectangles do not at least touch at the edges, we shouldn't show the toolbar
        if (visibleRect.width < 0 || visibleRect.height < 0) return null

        val rootRect = visibleRect.translate(containerCoordinates.positionInRoot())
        return rootRect.copy(bottom = rootRect.bottom + HandleHeight.value * 4)
    }

    // This is for PressGestureDetector to cancel the selection.
    fun onRelease() {
        selectionRegistrar.subselections = emptyLongObjectMap()
        hideSelectionToolbar()
        previousSelectionLayout = null
        if (selection != null) {
            onSelectionChange(null)
            if (isInTouchMode) {
                hapticFeedBack?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    fun handleDragObserver(isStartHandle: Boolean): TextDragObserver =
        object : TextDragObserver {
            /** The beginning position of the current unconsumed drag movement. */
            var dragBeginPosition = Offset.Unspecified

            /** The total distance of the unconsumed drag movement. */
            var dragTotalDistance = Offset.Zero

            override fun onDown(point: Offset) {
                // if the handle position is null, then it is invisible, so ignore the gesture
                (if (isStartHandle) startHandlePosition else endHandlePosition) ?: return

                val selection = selection ?: return
                val anchor = if (isStartHandle) selection.start else selection.end
                val selectable = getAnchorSelectable(anchor) ?: return
                // The LayoutCoordinates of the composable where the drag gesture should begin. This
                // is used to convert the position of the beginning of the drag gesture from the
                // composable coordinates to selection container coordinates.
                val beginLayoutCoordinates = selectable.getLayoutCoordinates() ?: return

                // The position of the character where the drag gesture should begin. This is in
                // the composable coordinates.
                val handlePosition = selectable.getHandlePosition(selection, isStartHandle)
                if (handlePosition.isUnspecified) return
                val beginCoordinates = getAdjustedCoordinates(handlePosition)

                // Convert the position where drag gesture begins from composable coordinates to
                // selection container coordinates.
                currentDragPosition =
                    requireContainerCoordinates()
                        .localPositionOf(beginLayoutCoordinates, beginCoordinates)
                draggingHandle = if (isStartHandle) Handle.SelectionStart else Handle.SelectionEnd
                hideSelectionToolbar()
            }

            override fun onStart(startPoint: Offset, selectionAdjustment: SelectionAdjustment) {
                draggingHandle ?: return

                val selection = selection!!
                val anchor = if (isStartHandle) selection.start else selection.end
                val selectable =
                    checkPreconditionNotNull(
                        selectionRegistrar.selectableMap[anchor.selectableId]
                    ) {
                        "SelectionRegistrar should contain the current selection's selectableIds"
                    }

                // The LayoutCoordinates of the composable where the drag gesture should begin. This
                // is used to convert the position of the beginning of the drag gesture from the
                // composable coordinates to selection container coordinates.
                val beginLayoutCoordinates =
                    checkPreconditionNotNull(selectable.getLayoutCoordinates()) {
                        "Current selectable should have layout coordinates."
                    }

                // The position of the character where the drag gesture should begin. This is in
                // the composable coordinates.
                val handlePosition = selectable.getHandlePosition(selection, isStartHandle)
                if (handlePosition.isUnspecified) return
                val beginCoordinates = getAdjustedCoordinates(handlePosition)

                // Convert the position where drag gesture begins from composable coordinates to
                // selection container coordinates.
                dragBeginPosition =
                    requireContainerCoordinates()
                        .localPositionOf(beginLayoutCoordinates, beginCoordinates)

                // Zero out the total distance that being dragged.
                dragTotalDistance = Offset.Zero
            }

            override fun onDrag(delta: Offset) {
                draggingHandle ?: return

                dragTotalDistance += delta
                val endPosition = dragBeginPosition + dragTotalDistance
                val consumed =
                    updateSelection(
                        position = endPosition,
                        previousHandlePosition = dragBeginPosition,
                        isStartHandle = isStartHandle,
                        adjustment = SelectionAdjustment.CharacterWithWordAccelerate,
                    )
                if (consumed) {
                    dragBeginPosition = endPosition
                    dragTotalDistance = Offset.Zero
                }
            }

            private fun done() {
                showSelectionToolbar()
                draggingHandle = null
                currentDragPosition = null
            }

            override fun onUp() = done()

            override fun onStop() = done()

            override fun onCancel() = done()
        }

    @OptIn(ExperimentalFoundationApi::class)
    private fun Modifier.addContextMenuComponents(): Modifier =
        if (ComposeFoundationFlags.isNewContextMenuEnabled)
            addSelectionContainerTextContextMenuComponents(this@SelectionManager)
        else this

    /** Clear the selection on up event that isn't a drag-end. */
    private fun Modifier.onClearSelectionRequested(block: () -> Unit): Modifier =
        pointerInput(Unit) {
            awaitEachGesture {
                // Wait for primary pointer to be down. It's required to explicitly filter
                // secondary mouse button to make context menu work correctly.
                val primaryFirstDown = awaitPrimaryFirstDown(requireUnconsumed = false)

                // Wait for all pointers to be up, and if we're not dragging, clear the selection.
                // Do it in the initial phase so that when this happens while dragging, we check
                // isDraggingInProgress before the drag-end event clears it.
                val pointerSlopReached =
                    awaitAllPointersUpWithSlopDetection(primaryFirstDown, PointerEventPass.Initial)
                if (!pointerSlopReached && !isDraggingInProgress) {
                    block()
                }
            }
        }

    private fun convertToContainerCoordinates(
        layoutCoordinates: LayoutCoordinates,
        offset: Offset,
    ): Offset {
        val coordinates = containerLayoutCoordinates
        if (coordinates == null || !coordinates.isAttached) return Offset.Unspecified
        return requireContainerCoordinates().localPositionOf(layoutCoordinates, offset)
    }

    /**
     * Cancel the previous selection and start a new selection at the given [position]. It's used
     * for long-press, double-click, triple-click and so on to start selection.
     *
     * @param position initial position of the selection. Both start and end handle is considered at
     *   this position.
     * @param isStartHandle whether it's considered as the start handle moving. This parameter will
     *   influence the [SelectionAdjustment]'s behavior. For example,
     *   [SelectionAdjustment.Character] only adjust the moving handle.
     * @param adjustment the selection adjustment.
     */
    private fun startSelection(
        position: Offset,
        isStartHandle: Boolean,
        adjustment: SelectionAdjustment,
    ) {
        previousSelectionLayout = null
        updateSelection(
            position = position,
            previousHandlePosition = Offset.Unspecified,
            isStartHandle = isStartHandle,
            adjustment = adjustment,
        )
    }

    /**
     * Updates the selection after one of the selection handle moved.
     *
     * To make sure that [SelectionAdjustment] works correctly, it's expected that only one
     * selection handle is updated each time. The only exception is that when a new selection is
     * started. In this case, [previousHandlePosition] is always null.
     *
     * @param position the position of the current gesture.
     * @param previousHandlePosition the position of the moving handle before the update.
     * @param isStartHandle whether the moving selection handle is the start handle.
     * @param adjustment the [SelectionAdjustment] used to adjust the raw selection range and
     *   produce the final selection range.
     * @return a boolean representing whether the movement is consumed. It's useful for the case
     *   where a selection handle is updating consecutively. When the return value is true, it's
     *   expected that the caller will update the [startHandlePosition] to be the given
     *   [endHandlePosition] in following calls.
     * @see SelectionAdjustment
     */
    internal fun updateSelection(
        position: Offset,
        previousHandlePosition: Offset,
        isStartHandle: Boolean,
        adjustment: SelectionAdjustment,
    ): Boolean {
        draggingHandle = if (isStartHandle) Handle.SelectionStart else Handle.SelectionEnd
        currentDragPosition = position

        val selectionLayout =
            getSelectionLayout(position, previousHandlePosition, isStartHandle) ?: return false

        val needToRecomputeSelection =
            selectionLayout.shouldRecomputeSelection(previousSelectionLayout)
        if (needToRecomputeSelection) {
            val newSelection = adjustment.adjust(selectionLayout)
            if (newSelection != selection) {
                if (shouldPerformHaptics()) {
                    hapticFeedBack?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                selectionRegistrar.subselections = selectionLayout.createSubSelections(newSelection)
                onSelectionChange(newSelection)
                isLongPressOrClickSelection = false
            }
            previousSelectionLayout = selectionLayout
        }

        @OptIn(ExperimentalFoundationApi::class)
        if (ComposeFoundationFlags.isSelectionAutoScrollEnabled) {
            bringDraggedPositionIntoView()
        }

        return needToRecomputeSelection
    }

    private fun bringDraggedPositionIntoView() {
        val selectionLayout = previousSelectionLayout ?: return
        val selectableInfo = selectionLayout.currentInfo
        val selectable = selectionRegistrar.selectableMap[selectableInfo.selectableId] ?: return
        val selectableLayoutCoordinates = selectable.getLayoutCoordinates() ?: return
        val bringIntoViewRequester = selectable.bringIntoViewRequester ?: return
        val dragPosition = currentDragPosition ?: return
        val containerCoordinates = requireContainerCoordinates()
        val positionInSelectable =
            selectableLayoutCoordinates.localPositionOf(
                sourceCoordinates = containerCoordinates,
                relativeToSource = dragPosition,
            )

        var rect = Rect(positionInSelectable, Size.Zero)
        if (isInTouchMode) {
            // In touch mode, also include the edge of the selection (where the cursor would be
            // positioned, if it had existed)
            val offset =
                if (selectionLayout.isStartHandle) {
                    selectableInfo.rawStartHandleOffset
                } else {
                    selectableInfo.rawEndHandleOffset
                }
            val edgeRect = selectableInfo.textLayoutResult.getCursorRect(offset)
            rect = rect.union(edgeRect)
        }

        // Always include the edge of the selectable in the rect, to prevent
        // `bringIntoView` from scrolling too fast, thus potentially skipping composing some items
        // if the scrollable is lazy.
        // When `bringIntoView` is given a rectangle whose span is larger than the viewport, it will
        // scroll only to the nearest edge of the requested rectangle.
        // We don't know for sure the direction of scrolling, but we can include the point on the
        // boundary of the selectable that is nearest to the drag position.
        rect =
            rect.extendedToInclude(selectableLayoutCoordinates.nearestPointTo(positionInSelectable))

        coroutineScope?.launch(start = CoroutineStart.UNDISPATCHED) {
            bringIntoViewRequester.bringIntoView(rect)
        }
    }

    private fun getSelectionLayout(
        position: Offset,
        previousHandlePosition: Offset,
        isStartHandle: Boolean,
    ): SelectionLayout? {
        val containerCoordinates = requireContainerCoordinates()
        val sortedSelectables = selectionRegistrar.sort(containerCoordinates)

        val idToIndexMap = mutableLongIntMapOf()
        sortedSelectables.fastForEachIndexed { index, selectable ->
            idToIndexMap[selectable.selectableId] = index
        }

        val selectableIdOrderingComparator = compareBy<Long> { idToIndexMap[it] }

        // if previous handle is null, then treat this as a new selection
        val previousSelection = if (previousHandlePosition.isUnspecified) null else selection
        val previousLayout =
            if (previousHandlePosition.isUnspecified) null else previousSelectionLayout
        val builder =
            SelectionLayoutBuilder(
                currentPosition = position,
                previousHandlePosition = previousHandlePosition,
                containerCoordinates = containerCoordinates,
                isStartHandle = isStartHandle,
                previousSelection = previousSelection,
                previousLayout = previousLayout,
                selectableIdOrderingComparator = selectableIdOrderingComparator,
                allowSelectionBetweenSelectables =
                    @OptIn(ExperimentalFoundationApi::class)
                    ComposeFoundationFlags.isMouseSelectionBetweenTextEnabled && !isInTouchMode,
            )

        sortedSelectables.fastForEachIndexed { i, selectable ->
            selectable.appendSelectableInfoToBuilder(
                builder = builder,
                isLast = i == sortedSelectables.lastIndex,
            )
        }

        return builder.build()
    }

    @VisibleForTesting
    internal fun shouldPerformHaptics(): Boolean =
        isInTouchMode && selectionRegistrar.selectables.fastAny { it.getText().isNotEmpty() }

    /**
     * Implements the macOS select-word-on-right-click behavior.
     *
     * If the current selection does not already include [position], select the word at [position].
     *
     * Note: this is used in Compose Multiplatform.
     */
    @Suppress("unused")
    fun selectWordAtPositionIfNotAlreadySelected(position: Offset) {
        val containerCoordinates = containerLayoutCoordinates ?: return
        if (!containerCoordinates.isAttached) return

        val isClickedPositionInsideSelection =
            selectionRegistrar.selectables.fastAny { selectable ->
                val selection =
                    selectionRegistrar.subselections[selectable.selectableId]
                        ?: return@fastAny false
                val selectableLayoutCoords =
                    selectable.getLayoutCoordinates() ?: return@fastAny false
                val positionInSelectable =
                    selectableLayoutCoords.localPositionOf(containerCoordinates, position)
                val textLayoutResult = selectable.textLayoutResult() ?: return@fastAny false
                textLayoutResult.isPositionInsideSelection(
                    position = positionInSelectable,
                    selectionRange = selection.toTextRange(),
                )
            }
        if (!isClickedPositionInsideSelection) {
            startSelection(
                position = position,
                isStartHandle = true,
                adjustment = SelectionAdjustment.Word,
            )
        }
    }
}

internal fun merge(lhs: Selection?, rhs: Selection?): Selection? {
    return lhs?.merge(rhs) ?: rhs
}

internal expect fun isCopyKeyEvent(keyEvent: KeyEvent): Boolean

internal expect fun Modifier.selectionMagnifier(manager: SelectionManager): Modifier

internal expect fun Modifier.addSelectionContainerTextContextMenuComponents(
    selectionManager: SelectionManager
): Modifier

internal fun SelectionManager.contextMenuBuilder(
    state: ContextMenuState
): ContextMenuScope.() -> Unit = {
    fun selectionItem(label: TextContextMenuItems, enabled: Boolean, operation: () -> Unit) {
        TextItem(state, label, enabled, operation)
    }

    selectionItem(Copy, enabled = isNonEmptySelection()) { copy() }
    selectionItem(SelectAll, enabled = !isEntireContainerSelected()) { selectAll() }
}

private val invertedInfiniteRect =
    Rect(
        left = Float.POSITIVE_INFINITY,
        top = Float.POSITIVE_INFINITY,
        right = Float.NEGATIVE_INFINITY,
        bottom = Float.NEGATIVE_INFINITY,
    )

private fun <T> List<T>.firstAndLast(): List<T> =
    when (size) {
        0,
        1 -> this
        else -> listOf(first(), last())
    }

/**
 * Get the selected region rect in the given [containerCoordinates]. This will compute the smallest
 * rect that contains every first/last character bounding box of each selectable. If for any reason
 * there are no bounding boxes, then the [invertedInfiniteRect] is returned.
 */
@VisibleForTesting
internal fun getSelectedRegionRect(
    selectableSubSelectionPairs: List<Pair<Selectable, Selection>>,
    containerCoordinates: LayoutCoordinates,
): Rect {
    if (selectableSubSelectionPairs.isEmpty()) return invertedInfiniteRect
    var (containerLeft, containerTop, containerRight, containerBottom) = invertedInfiniteRect
    selectableSubSelectionPairs.fastForEach { (selectable, subSelection) ->
        val startOffset = subSelection.start.offset
        val endOffset = subSelection.end.offset
        if (startOffset == endOffset) return@fastForEach
        val localCoordinates = selectable.getLayoutCoordinates() ?: return@fastForEach

        val minOffset = minOf(startOffset, endOffset)
        val maxOffset = maxOf(startOffset, endOffset)
        val offsets =
            if (minOffset == maxOffset - 1) {
                intArrayOf(minOffset)
            } else {
                intArrayOf(minOffset, maxOffset - 1)
            }
        var (left, top, right, bottom) = invertedInfiniteRect
        for (i in offsets) {
            val rect = selectable.getBoundingBox(i)
            left = minOf(left, rect.left)
            top = minOf(top, rect.top)
            right = maxOf(right, rect.right)
            bottom = maxOf(bottom, rect.bottom)
        }

        val localTopLeft = Offset(left, top)
        val localBottomRight = Offset(right, bottom)

        val containerTopLeft = containerCoordinates.localPositionOf(localCoordinates, localTopLeft)
        val containerBottomRight =
            containerCoordinates.localPositionOf(localCoordinates, localBottomRight)

        containerLeft = minOf(containerLeft, containerTopLeft.x)
        containerTop = minOf(containerTop, containerTopLeft.y)
        containerRight = maxOf(containerRight, containerBottomRight.x)
        containerBottom = maxOf(containerBottom, containerBottomRight.y)
    }
    return Rect(containerLeft, containerTop, containerRight, containerBottom)
}

internal fun calculateSelectionMagnifierCenterAndroid(
    manager: SelectionManager,
    magnifierSize: IntSize,
): Offset {
    val selection = manager.selection ?: return Offset.Unspecified
    return when (manager.draggingHandle) {
        null -> Offset.Unspecified
        Handle.SelectionStart -> getMagnifierCenter(manager, magnifierSize, selection.start)
        Handle.SelectionEnd -> getMagnifierCenter(manager, magnifierSize, selection.end)
        Handle.Cursor -> error("SelectionContainer does not support cursor")
    }
}

private fun getMagnifierCenter(
    manager: SelectionManager,
    magnifierSize: IntSize,
    anchor: AnchorInfo,
): Offset {
    val selectable = manager.getAnchorSelectable(anchor) ?: return Offset.Unspecified
    val containerCoordinates = manager.containerLayoutCoordinates ?: return Offset.Unspecified
    val selectableCoordinates = selectable.getLayoutCoordinates() ?: return Offset.Unspecified
    val offset = anchor.offset

    if (offset > selectable.getLastVisibleOffset()) return Offset.Unspecified

    // The horizontal position doesn't snap to cursor positions but should directly track the
    // actual drag.
    val localDragPosition =
        selectableCoordinates.localPositionOf(containerCoordinates, manager.currentDragPosition!!)
    val dragX = localDragPosition.x

    // But it is constrained by the horizontal bounds of the current line.
    val lineRange = selectable.getRangeOfLineContaining(offset)
    val textConstrainedX =
        if (lineRange.collapsed) {
            // A collapsed range implies the text is empty.
            // line left and right are equal for this offset, so use either
            selectable.getLineLeft(offset)
        } else {
            val lineStartX = selectable.getLineLeft(lineRange.start)
            val lineEndX = selectable.getLineRight(lineRange.end - 1)
            // in RTL/BiDi, lineStartX may be larger than lineEndX
            val minX = minOf(lineStartX, lineEndX)
            val maxX = maxOf(lineStartX, lineEndX)
            dragX.coerceIn(minX, maxX)
        }

    // selectable couldn't determine horizontals
    if (textConstrainedX == -1f) return Offset.Unspecified

    // Hide the magnifier when dragged too far (outside the horizontal bounds of how big the
    // magnifier actually is). See
    // https://cs.android.com/android/platform/superproject/+/master:frameworks/base/core/java/android/widget/Editor.java;l=5228-5231;drc=2fdb6bd709be078b72f011334362456bb758922c
    // Also check whether magnifierSize is calculated. A platform magnifier instance is not
    // created until it's requested for the first time. So the size will only be calculated after we
    // return a specified offset from this function.
    // It is very unlikely that this behavior would cause a flicker since magnifier immediately
    // shows up where the pointer is being dragged. The pointer needs to drag further than the half
    // of magnifier's width to hide by the following logic.
    if (
        magnifierSize != IntSize.Zero &&
            (dragX - textConstrainedX).absoluteValue > magnifierSize.width / 2
    ) {
        return Offset.Unspecified
    }

    val lineCenterY = selectable.getCenterYForOffset(offset)

    // selectable couldn't determine the line center
    if (lineCenterY == -1f) return Offset.Unspecified

    return containerCoordinates.localPositionOf(
        sourceCoordinates = selectableCoordinates,
        relativeToSource = Offset(textConstrainedX, lineCenterY),
    )
}

/** Returns the boundary of the visible area in this [LayoutCoordinates]. */
internal fun LayoutCoordinates.visibleBounds(): Rect {
    // globalBounds is the global boundaries of this LayoutCoordinates after it's clipped by
    // parents. We can think it as the global visible bounds of this Layout. Here globalBounds
    // is convert to local, which is the boundary of the visible area within the LayoutCoordinates.
    val boundsInWindow = boundsInWindow()
    return Rect(windowToLocal(boundsInWindow.topLeft), windowToLocal(boundsInWindow.bottomRight))
}

internal fun Rect.containsInclusive(offset: Offset): Boolean =
    offset.x in left..right && offset.y in top..bottom

private fun Rect.union(rect: Rect): Rect {
    return Rect(
        left = min(left, rect.left),
        top = min(top, rect.top),
        right = max(right, rect.right),
        bottom = max(bottom, rect.bottom),
    )
}

/**
 * Returns the smallest rectangle that includes both `this` and [offset].
 *
 * For example, `Rect(10f, 10f, 30f, 20f)` extended to include `Offset(30f, 30f)` will return
 * `Rect(10f, 10f, 30f, 30f)`.
 *
 * Note that [offset] could be on the boundary of the returned [Rect], and [Rect.contains] can thus
 * return `false` on it.
 */
private fun Rect.extendedToInclude(offset: Offset): Rect {
    return Rect(
        left = min(left, offset.x),
        top = min(top, offset.y),
        right = max(right, offset.x),
        bottom = max(bottom, offset.y),
    )
}

/** Returns the point in the bounds (in the local coordinate system) that is nearest to [point]. */
private fun LayoutCoordinates.nearestPointTo(point: Offset): Offset {
    return Offset(
        x = point.x.coerceIn(0f, size.width.toFloat()),
        y = point.y.coerceIn(0f, size.height.toFloat()),
    )
}

/**
 * Combines [GlobalPositionAwareModifierNode] (for tracking
 * [SelectionManager.containerLayoutCoordinates]) and [ObserverModifierNode] (for coalescing toolbar
 * updates once per snapshot apply pass after all moved selectables finish their positioned
 * callbacks).
 */
private class SelectionContainerPositionObserverElement(
    private val manager: SelectionManager,
    private val observePositionChanges: Boolean,
) : ModifierNodeElement<SelectionContainerPositionObserverNode>() {
    override fun create(): SelectionContainerPositionObserverNode =
        SelectionContainerPositionObserverNode(manager, observePositionChanges)

    override fun update(node: SelectionContainerPositionObserverNode) {
        node.update(manager, observePositionChanges)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "selectionContainerPositionObserver"
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SelectionContainerPositionObserverElement) return false
        return manager === other.manager && observePositionChanges == other.observePositionChanges
    }

    override fun hashCode(): Int {
        var result = manager.hashCode()
        result = 31 * result + observePositionChanges.hashCode()
        return result
    }
}

private class SelectionContainerPositionObserverNode(
    private var manager: SelectionManager,
    private var observePositionChanges: Boolean,
) : Modifier.Node(), GlobalPositionAwareModifierNode, ObserverModifierNode {
    fun update(newManager: SelectionManager, newObservePositionChanges: Boolean) {
        val changed = manager !== newManager || observePositionChanges != newObservePositionChanges
        manager = newManager
        observePositionChanges = newObservePositionChanges
        if (isAttached && changed && observePositionChanges) {
            syncObservation()
        }
    }

    override fun onAttach() {
        if (observePositionChanges) {
            syncObservation()
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        manager.containerLayoutCoordinates = coordinates
    }

    private fun syncObservation() {
        val hadPending = manager.isPositionChangePending
        observePositionState()
        if (hadPending) {
            manager.onObservedPositionChange()
        }
    }

    private fun observePositionState() {
        manager.isPositionChangePending = false
        observeReads { manager.positionChangeState }
    }

    override fun onObservedReadsChanged() {
        if (observePositionChanges) {
            observePositionState()
            manager.onObservedPositionChange()
        }
    }
}
