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

package androidx.compose.foundation.text.selection

import androidx.collection.LongIntMap
import androidx.collection.LongObjectMap
import androidx.collection.MutableLongIntMap
import androidx.collection.buildLongObjectMap
import androidx.collection.emptyLongObjectMap
import androidx.collection.longObjectMapOf
import androidx.collection.mutableLongIntMapOf
import androidx.collection.mutableLongObjectMapOf
import androidx.compose.foundation.internal.checkPrecondition
import androidx.compose.foundation.text.selection.Direction.AFTER
import androidx.compose.foundation.text.selection.Direction.BEFORE
import androidx.compose.foundation.text.selection.Direction.ON
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastForEachIndexed

/**
 * Selection data around how the pointer relates to the actual positions of the Text components.
 *
 * # Explanation of Slots
 *
 * The Slot value is meant to sit either *on* an index or *between* indices. The former means the
 * pointer is on a `Text` (like slot value `1` and index `0` below). The latter means the pointer is
 * not on a `Text`, but between `Text`s (like slot value `0` or `2` below). So a slot value of `2`
 * means that the pointer is between the `Text`s at index `0` and `1`, perhaps in padding or a
 * non-selectable `Text`.
 *
 * ```
 * slot value  0  1  2  3  4  5  6  7  8  9  10
 * info index     0     1     2     3     4
 * ```
 *
 * ## Mappings:
 * The `|`, `/`, and `\` represent a slot mapping.
 *
 * ### Mapping minimum slot:
 * ```
 * slot value  0  1  2  3  4  5  6  7  8  9  10
 *              \ |   \ |   \ |   \ |   \ | /
 * info index     0     1     2     3     4
 *
 * min-slot index = slot / 2
 * ```
 *
 * ### Mapping maximum slot:
 * ```
 * slot value  0  1  2  3  4  5  6  7  8  9  10
 *              \ | /   | /   | /   | /   | /
 * info index     0     1     2     3     4
 * max-slot index = (slot - 1) / 2
 * ```
 */
internal interface SelectionLayout {
    /** The number of [SelectableInfo]s in this [SelectionLayout]. */
    val size: Int

    /** The slot of the start anchor. */
    val startSlot: Int

    /** The slot of the end anchor. */
    val endSlot: Int

    /** The [CrossStatus] of this layout as determined by the slot/offsets. */
    val crossStatus: CrossStatus

    /** The [SelectableInfo] that the start is on. */
    val startInfo: SelectableInfo

    /** The [SelectableInfo] that the end is on. */
    val endInfo: SelectableInfo

    /** The [SelectableInfo] that the start/end is on as determined by [isStartHandle]. */
    val currentInfo: SelectableInfo

    /** The [SelectableInfo] for the first selectable on the screen. */
    val firstInfo: SelectableInfo

    /** The [SelectableInfo] for the last selectable on the screen. */
    val lastInfo: SelectableInfo

    /**
     * Run a function on every [SelectableInfo] between [firstInfo] and [lastInfo] (not including
     * [firstInfo]/[lastInfo]).
     */
    fun forEachMiddleInfo(block: (SelectableInfo) -> Unit)

    /** Whether the start or end anchor is currently being moved. */
    val isStartHandle: Boolean

    /** The previous [Selection] that we are modifying. */
    val previousSelection: Selection?

    /** Returns the [SelectableInfo] of the selectable with the given id. */
    fun infoForSelectable(selectableId: Long): SelectableInfo?

    /**
     * Whether this layout, compared to another layout, has any relevant changes that would require
     * recomputing selection.
     *
     * @param other the selection layout to check for changes compared to this one
     */
    fun shouldRecomputeSelection(other: SelectionLayout?): Boolean

    /**
     * Splits a selection into a Map of selectable ID to Selections limited to that selectable ID.
     *
     * @param selection The selection to turn into subSelections
     */
    fun createSubSelections(selection: Selection): LongObjectMap<Selection>
}

private class MultiSelectionLayout(
    val selectableIdToInfoListIndex: LongIntMap,
    val infoList: List<SelectableInfo>,
    override val startSlot: Int,
    override val endSlot: Int,
    override val isStartHandle: Boolean,
    override val previousSelection: Selection?,
) : SelectionLayout {
    init {
        checkPrecondition(infoList.size > 1) {
            "MultiSelectionLayout requires an infoList size greater than 1, was ${infoList.size}."
        }
    }

    private var _infoBySelectableId: LongObjectMap<SelectableInfo>? = null
    private val infoBySelectableId: LongObjectMap<SelectableInfo>
        get() {
            var result = _infoBySelectableId
            if (result == null) {
                result = buildLongObjectMap { infoList.fastForEach { put(it.selectableId, it) } }
                _infoBySelectableId = result
            }
            return result
        }

    // Most of these properties are unused unless shouldRecomputeSelection returns true,
    // hence why getters are used everywhere.

    override val size
        get() = infoList.size

    private val slotCrossStatus: CrossStatus
        get() =
            when {
                startSlot < endSlot -> CrossStatus.NOT_CROSSED
                startSlot > endSlot -> CrossStatus.CROSSED
                else -> CrossStatus.COLLAPSED
            }

    override val crossStatus: CrossStatus
        get() {
            val startIndex = startOrEndSlotToIndex(startSlot, isStartSlot = true)
            val endIndex = startOrEndSlotToIndex(endSlot, isStartSlot = false)
            if (startIndex == endIndex) {
                val rawCrossStatus = infoList[startIndex].rawCrossStatus
                if (rawCrossStatus != CrossStatus.COLLAPSED) {
                    return rawCrossStatus
                }
            }
            return slotCrossStatus
        }

    override val startInfo: SelectableInfo
        get() = infoList[startOrEndSlotToIndex(startSlot, isStartSlot = true)]

    override val endInfo: SelectableInfo
        get() = infoList[startOrEndSlotToIndex(endSlot, isStartSlot = false)]

    override val currentInfo: SelectableInfo
        get() = if (isStartHandle) startInfo else endInfo

    override val firstInfo: SelectableInfo
        get() = if (crossStatus == CrossStatus.CROSSED) endInfo else startInfo

    override val lastInfo: SelectableInfo
        get() = if (crossStatus == CrossStatus.CROSSED) startInfo else endInfo

    override fun forEachMiddleInfo(block: (SelectableInfo) -> Unit) {
        val minIndex = getInfoListIndexBySelectableId(firstInfo.selectableId)
        val maxIndex = getInfoListIndexBySelectableId(lastInfo.selectableId)
        if (minIndex + 1 >= maxIndex) {
            return
        }

        for (i in minIndex + 1 until maxIndex) {
            block(infoList[i])
        }
    }

    override fun infoForSelectable(selectableId: Long): SelectableInfo? {
        return infoBySelectableId[selectableId]
    }

    override fun shouldRecomputeSelection(other: SelectionLayout?): Boolean =
        previousSelection == null ||
            other == null ||
            other !is MultiSelectionLayout ||
            isStartHandle != other.isStartHandle ||
            startSlot != other.startSlot ||
            endSlot != other.endSlot ||
            shouldAnyInfoRecomputeSelection(other)

    private fun shouldAnyInfoRecomputeSelection(other: MultiSelectionLayout): Boolean {
        if (size != other.size) return true
        for (i in infoList.indices) {
            val thisInfo = infoList[i]
            val otherInfo = other.infoList[i]
            if (thisInfo.shouldRecomputeSelection(otherInfo)) {
                return true
            }
        }
        return false
    }

    override fun createSubSelections(selection: Selection): LongObjectMap<Selection> =
        createSubSelections(
            selection = selection,
            sortedItems = infoList,
            getId = { it.selectableId },
            getSelectAll = { info, _ ->
                if (selection.handlesCrossed) {
                    info.makeSingleLayoutSelection(info.textLength, 0)
                } else {
                    info.makeSingleLayoutSelection(0, info.textLength)
                }
            },
            createBoundarySelection = { info, isStart, offset, _ ->
                val isCrossed = selection.handlesCrossed
                if (isStart) {
                    if (isCrossed) {
                        info.makeSingleLayoutSelection(start = offset, end = 0)
                    } else {
                        info.makeSingleLayoutSelection(start = offset, end = info.textLength)
                    }
                } else {
                    if (isCrossed) {
                        info.makeSingleLayoutSelection(start = info.textLength, end = offset)
                    } else {
                        info.makeSingleLayoutSelection(start = 0, end = offset)
                    }
                }
            },
        )

    override fun toString(): String =
        "MultiSelectionLayout(isStartHandle=$isStartHandle, " +
            "startPosition=${(startSlot + 1).toFloat() / 2}, " +
            "endPosition=${(endSlot + 1).toFloat() / 2}, " +
            "crossed=$crossStatus, " +
            "infos=${
            buildString {
                append("[\n\t")
                var first = true
                infoList
                    .fastForEachIndexed { index, info ->
                        if (first) {
                            first = false
                        } else {
                            append(",\n\t")
                        }
                        append("${(index + 1)} -> $info")
                    }
                append("\n]")
            }
        })"

    private fun startOrEndSlotToIndex(slot: Int, isStartSlot: Boolean): Int {
        // Map slots to selectable indices to return the most compact range of selectables.
        // For slots on a selectable, the rounding/adjustment doesn't change the result because
        // they're odd.
        // For slots between selectables return the index of the selectable after the slot for
        // the start one and the selectable before the slot for the end one.
        // When both slots are equal and are between selectables, return the index of the selectable
        // before them.
        // Use slotCrossStatus (purely slot order) rather than crossStatus to avoid recursion
        // and to keep boundary gap slots (e.g., startSlot=4, endSlot=3) within infoList bounds.
        val roundDown =
            when (slotCrossStatus) {
                CrossStatus.COLLAPSED -> true // Collapsed implies startSlot==endSlot, so round down
                CrossStatus.NOT_CROSSED -> !isStartSlot // Round down for end slot (it's larger)
                CrossStatus.CROSSED -> isStartSlot // Round down for start slot (it's larger)
            }
        val adjustment = if (roundDown) 1 else 0
        return (slot - adjustment) / 2
    }

    private fun getInfoListIndexBySelectableId(id: Long): Int =
        try {
            selectableIdToInfoListIndex[id]
        } catch (e: NoSuchElementException) {
            throw IllegalStateException("Invalid selectableId: $id", e)
        }
}

/**
 * Create a selection layout that has only one slot.
 *
 * @param isStartHandle whether this is the start or end anchor
 * @param previousSelection the previous selection
 * @param info the single [SelectableInfo]
 */
private class SingleSelectionLayout(
    override val isStartHandle: Boolean,
    override val startSlot: Int,
    override val endSlot: Int,
    override val previousSelection: Selection?,
    private val info: SelectableInfo,
) : SelectionLayout {
    companion object {
        const val DEFAULT_SLOT = 1
        const val DEFAULT_SELECTABLE_ID = 1L
    }

    override val size
        get() = 1

    override val crossStatus: CrossStatus
        get() {
            val rawCrossStatus = info.rawCrossStatus
            return when {
                // When the rawCrossStatus is not collapsed, return it instead of relying on
                // startSlot/endSlot. Dragging from inside a selectable up and then to the
                // right and outside, we get endSlot=startSlot+1 (because the endHandle is now
                // AFTER the selectable) but the handles *are* crossed.
                // On the other hand, we can't just return rawCrossStatus because when it is
                // collapsed, the slots can determine the cross status. For example, dragging from
                // a one-letter selectable to above it will have both raw handle offsets 0, but
                // startSlot will be 0 and endSlot will be 1
                rawCrossStatus != CrossStatus.COLLAPSED -> rawCrossStatus
                startSlot < endSlot -> CrossStatus.NOT_CROSSED
                startSlot > endSlot -> CrossStatus.CROSSED
                else -> rawCrossStatus
            }
        }

    override val startInfo: SelectableInfo
        get() = info

    override val endInfo: SelectableInfo
        get() = info

    override val currentInfo: SelectableInfo
        get() = info

    override val firstInfo: SelectableInfo
        get() = info

    override val lastInfo: SelectableInfo
        get() = info

    override fun forEachMiddleInfo(block: (SelectableInfo) -> Unit) {
        // there are no middle infos, so do nothing
    }

    override fun infoForSelectable(selectableId: Long): SelectableInfo? {
        return if (selectableId == info.selectableId) info else null
    }

    override fun shouldRecomputeSelection(other: SelectionLayout?): Boolean =
        previousSelection == null ||
            other == null ||
            other !is SingleSelectionLayout ||
            startSlot != other.startSlot ||
            endSlot != other.endSlot ||
            isStartHandle != other.isStartHandle ||
            info.shouldRecomputeSelection(other.info)

    override fun createSubSelections(selection: Selection): LongObjectMap<Selection> {
        return longObjectMapOf(
            info.selectableId,
            selection.normalizeSingleSelectableHandlesCrossed(),
        )
    }

    override fun toString(): String =
        "SingleSelectionLayout(isStartHandle=$isStartHandle, crossed=$crossStatus, info=\n\t$info)"
}

/**
 * Create a selection layout that has only one slot.
 *
 * This is intended for TextField, where multiple selectables is of no concern.
 *
 * @param layoutResult the [TextLayoutResult] for the text field
 * @param rawStartHandleOffset the index of the start handle
 * @param rawEndHandleOffset the index of the end handle
 * @param rawPreviousHandleOffset the previous handle offset based on [isStartHandle], or
 *   [UNASSIGNED_SLOT] if none
 * @param previousSelectionRange the previous selection
 * @param isStartOfSelection whether this is the start of a selection gesture (no previous context)
 * @param isStartHandle whether this is the start or end anchor
 */
internal fun getTextFieldSelectionLayout(
    layoutResult: TextLayoutResult,
    rawStartHandleOffset: Int,
    rawEndHandleOffset: Int,
    rawPreviousHandleOffset: Int,
    previousSelectionRange: TextRange,
    isStartOfSelection: Boolean,
    isStartHandle: Boolean,
): SelectionLayout =
    SingleSelectionLayout(
        isStartHandle = isStartHandle,
        startSlot = SingleSelectionLayout.DEFAULT_SLOT,
        endSlot = SingleSelectionLayout.DEFAULT_SLOT,
        previousSelection =
            if (isStartOfSelection) null
            else
                Selection(
                    start =
                        Selection.AnchorInfo(
                            layoutResult.getTextDirectionForOffset(previousSelectionRange.start),
                            previousSelectionRange.start,
                            SingleSelectionLayout.DEFAULT_SELECTABLE_ID,
                        ),
                    end =
                        Selection.AnchorInfo(
                            layoutResult.getTextDirectionForOffset(previousSelectionRange.end),
                            previousSelectionRange.end,
                            SingleSelectionLayout.DEFAULT_SELECTABLE_ID,
                        ),
                    handlesCrossed = previousSelectionRange.reversed,
                ),
        info =
            SelectableInfo(
                selectableId = SingleSelectionLayout.DEFAULT_SELECTABLE_ID,
                slot = SingleSelectionLayout.DEFAULT_SLOT,
                rawStartHandleOffset = rawStartHandleOffset,
                rawEndHandleOffset = rawEndHandleOffset,
                textLayoutResult = layoutResult,
                rawPreviousHandleOffset = rawPreviousHandleOffset,
            ),
    )

/** Whether something is crossed as determined by the position of the start/end. */
internal enum class CrossStatus {
    /** The start comes after the end. */
    CROSSED,

    /** The start comes before the end. */
    NOT_CROSSED,

    /** The start is the same as the end. */
    COLLAPSED,
}

/** Slot has not been assigned yet */
internal const val UNASSIGNED_SLOT = -1

/**
 * A builder for [SelectionLayout] that ensures the data structures and slots are properly
 * constructed.
 *
 * @param previousHandlePosition the previous handle position matching the handle directed to by
 *   [isStartHandle]
 * @param containerCoordinates the coordinates of the [SelectionContainer] for converting
 *   [SelectionContainer] coordinates to their respective [Selectable] coordinates
 * @param isStartHandle whether the currently pressed/clicked handle is the start
 * @param previousLayout The [SelectionLayout] created when [currentPosition] was
 *   [previousHandlePosition]. When non-null, it is used to obtain
 *   [SelectableInfo.rawPreviousHandleOffset] instead of re-computing it from
 *   [previousHandlePosition]. Note that this is not just an optimization. When selectables are
 *   moved (due to drag-to-scroll, for example) inside the selection container, it becomes
 *   impossible to correctly deduce [SelectableInfo.rawPreviousHandleOffset] from
 *   [previousHandlePosition] (because to do that, the "previous" layout coordinates are needed, but
 *   are not available).
 * @param selectableIdOrderingComparator determines the ordering of selectables by their IDs
 * @param allowSelectionBetweenSelectables whether selection in the "empty" area where there are no
 *   selectables is allowed.
 */
internal class SelectionLayoutBuilder(
    val currentPosition: Offset,
    val previousHandlePosition: Offset,
    val containerCoordinates: LayoutCoordinates,
    val isStartHandle: Boolean,
    val previousSelection: Selection?,
    val previousLayout: SelectionLayout?,
    val selectableIdOrderingComparator: Comparator<Long>,
    val allowSelectionBetweenSelectables: Boolean = false,
) {
    private val selectableIdToInfoListIndex: MutableLongIntMap = mutableLongIntMapOf()
    private val infoList: MutableList<SelectableInfo> = mutableListOf()
    private var startSlot: Int = UNASSIGNED_SLOT
    private var endSlot: Int = UNASSIGNED_SLOT
    private var currentSlot: Int = UNASSIGNED_SLOT

    /** Whether no selection infos have been added yet */
    val isEmpty: Boolean
        get() = infoList.isEmpty()

    /**
     * Finishes building the [SelectionLayout] and returns it.
     *
     * @return the [SelectionLayout] or null if no [SelectableInfo]s were added.
     */
    fun build(): SelectionLayout? {
        val lastSlot = currentSlot + 1 // The "empty" slot after the last text
        return when (infoList.size) {
            0 -> {
                null
            }
            1 -> {
                SingleSelectionLayout(
                    info = infoList.single(),
                    startSlot = if (startSlot == UNASSIGNED_SLOT) lastSlot else startSlot,
                    endSlot = if (endSlot == UNASSIGNED_SLOT) lastSlot else endSlot,
                    previousSelection = previousSelection,
                    isStartHandle = isStartHandle,
                )
            }
            else -> {
                MultiSelectionLayout(
                    selectableIdToInfoListIndex = selectableIdToInfoListIndex,
                    infoList = infoList,
                    startSlot = if (startSlot == UNASSIGNED_SLOT) lastSlot else startSlot,
                    endSlot = if (endSlot == UNASSIGNED_SLOT) lastSlot else endSlot,
                    isStartHandle = isStartHandle,
                    previousSelection = previousSelection,
                )
            }
        }
    }

    /** Appends a selection info to this builder. */
    fun appendInfo(
        selectableId: Long,
        rawStartHandleOffset: Int,
        startXHandleDirection: Direction,
        startYHandleDirection: Direction,
        rawEndHandleOffset: Int,
        endXHandleDirection: Direction,
        endYHandleDirection: Direction,
        rawPreviousHandleOffset: Int,
        textLayoutResult: TextLayoutResult,
    ): SelectableInfo {
        // We need currentSlot to equal the slot of the "last" info when getLayout is called,
        // so increment this before adding the info and leave the correct slot in place at the end.
        currentSlot += 2

        val selectableInfo =
            SelectableInfo(
                selectableId = selectableId,
                slot = currentSlot,
                rawStartHandleOffset = rawStartHandleOffset,
                rawEndHandleOffset = rawEndHandleOffset,
                rawPreviousHandleOffset = rawPreviousHandleOffset,
                textLayoutResult = textLayoutResult,
            )

        startSlot = updateSlot(startSlot, startXHandleDirection, startYHandleDirection)
        endSlot = updateSlot(endSlot, endXHandleDirection, endYHandleDirection)
        selectableIdToInfoListIndex[selectableId] = infoList.size
        infoList += selectableInfo
        return selectableInfo
    }

    /**
     * Find the slot for a selectable given the current position's directions from the selectable.
     *
     * The selectables must be ordered in the order in which they would be selected, and then this
     * function should be called for each of those selectables.
     *
     * It is expected that the input [slot] is also assigned the result of this function.
     *
     * This function is stateful.
     *
     * @param slot the current value of this slot.
     * @param xPositionDirection Where the x-position is relative to the selectable
     * @param yPositionDirection Where the y-position is relative to the selectable
     */
    private fun updateSlot(
        slot: Int,
        xPositionDirection: Direction,
        yPositionDirection: Direction,
    ): Int {
        if (slot != UNASSIGNED_SLOT) {
            // don't overwrite if the slot has already been determined
            return slot
        }

        // slot has not been determined yet,
        // see if we are on or past the selectable we are looking for
        return when (resolve2dDirection(xPositionDirection, yPositionDirection)) {
            // If we get here, that means we never found a selectable that contains our gesture
            // position. This is the first selectable that is after the position,
            // so our slot must be between the previous and current selectables.
            BEFORE -> currentSlot - 1

            // The gesture position is directly on this selectable, so use this one.
            ON -> currentSlot

            // keep looking
            AFTER -> slot
        }
    }
}

/** Where the position of a cursor/press is compared to a selectable. */
internal enum class Direction {
    /** The cursor/press is before the selectable */
    BEFORE,

    /** The cursor/press is on the selectable */
    ON,

    /** The cursor/press is after the selectable */
    AFTER,
}

/**
 * Determine direction based on an x/y direction.
 *
 * This will use the [y] direction unless it is [ON], in which case it will use the [x] direction.
 */
internal fun resolve2dDirection(x: Direction, y: Direction): Direction =
    when (y) {
        BEFORE -> BEFORE
        ON ->
            when (x) {
                BEFORE -> BEFORE
                ON -> ON
                AFTER -> AFTER
            }
        AFTER -> AFTER
    }

/** Data about a specific selectable within a [SelectionLayout]. */
internal class SelectableInfo(
    val selectableId: Long,
    val slot: Int,
    val rawStartHandleOffset: Int,
    val rawEndHandleOffset: Int,
    val rawPreviousHandleOffset: Int,
    val textLayoutResult: TextLayoutResult,
) {

    /** The [String] in the selectable. */
    val inputText: String
        get() = textLayoutResult.layoutInput.text.text

    /** The length of the [String] in the selectable. */
    val textLength: Int
        get() = inputText.length

    /** Whether the raw offsets of this info are crossed. */
    val rawCrossStatus: CrossStatus
        get() =
            when {
                rawStartHandleOffset < rawEndHandleOffset -> CrossStatus.NOT_CROSSED
                rawStartHandleOffset > rawEndHandleOffset -> CrossStatus.CROSSED
                else -> CrossStatus.COLLAPSED
            }

    private val startRunDirection
        get() = textLayoutResult.getTextDirectionForOffset(rawStartHandleOffset)

    private val endRunDirection
        get() = textLayoutResult.getTextDirectionForOffset(rawEndHandleOffset)

    /**
     * Whether this info, compared to another info, has any relevant changes that would require
     * recomputing selection.
     *
     * @param other the selectable info to check for changes compared to this one
     */
    fun shouldRecomputeSelection(other: SelectableInfo): Boolean =
        selectableId != other.selectableId ||
            rawStartHandleOffset != other.rawStartHandleOffset ||
            rawEndHandleOffset != other.rawEndHandleOffset

    /** Get a [Selection.AnchorInfo] for this [SelectableInfo] at the given [offset]. */
    fun anchorForOffset(offset: Int): Selection.AnchorInfo =
        Selection.AnchorInfo(
            direction = textLayoutResult.getTextDirectionForOffset(offset),
            offset = offset,
            selectableId = selectableId,
        )

    /**
     * Get a [Selection] within the selectable represented by this [SelectableInfo] for the given
     * [start] and [end] offsets.
     */
    fun makeSingleLayoutSelection(start: Int, end: Int): Selection =
        Selection(
            start = anchorForOffset(start),
            end = anchorForOffset(end),
            handlesCrossed = start > end,
        )

    override fun toString(): String =
        "SelectionInfo(id=$selectableId, " +
            "range=($rawStartHandleOffset-$startRunDirection,$rawEndHandleOffset-$endRunDirection), " +
            "prevOffset=$rawPreviousHandleOffset)"
}

/**
 * Verify that the selection is truly collapsed.
 *
 * If the selection is contained within one selectable, this simply checks if the offsets are equal.
 *
 * If the Selection spans multiple selectables, then this will verify that every selected selectable
 * contains a zero-width selection.
 */
internal fun Selection?.isCollapsed(layout: SelectionLayout?): Boolean {
    this ?: return true
    layout ?: return true

    // Selection is within one selectable, simply check if the offsets are the same.
    if (start.selectableId == end.selectableId) {
        return start.offset == end.offset
    }

    // check that maxAnchor offset is 0, else the selection cannot be collapsed.
    val maxAnchor = if (handlesCrossed) start else end
    if (maxAnchor.offset != 0) {
        return false
    }

    // check that the minAnchor offset is equal to the length of the text,
    // else the selection is not collapsed
    val minAnchor = if (handlesCrossed) end else start
    if (layout.firstInfo.textLength != minAnchor.offset) {
        return false
    }

    // Every selectable between the min and max must have empty text,
    // else there is some text selected.
    var allTextsEmpty = true
    layout.forEachMiddleInfo {
        if (it.inputText.isNotEmpty()) {
            allTextsEmpty = false
        }
    }

    return allTextsEmpty
}

internal fun <T> createSubSelections(
    selection: Selection,
    sortedItems: List<T>,
    getId: (T) -> Long,
    getSelectAll: (T, handlesCrossed: Boolean) -> Selection?,
    createBoundarySelection:
        (item: T, isStart: Boolean, offset: Int, handlesCrossed: Boolean) -> Selection?,
): LongObjectMap<Selection> {
    val startId = selection.start.selectableId
    val endId = selection.end.selectableId

    if (startId == endId) {
        return longObjectMapOf(startId, selection.normalizeSingleSelectableHandlesCrossed())
    }

    val startIndex = sortedItems.indexOfFirst { getId(it) == startId }
    val endIndex = sortedItems.indexOfFirst { getId(it) == endId }

    if (startIndex == -1 || endIndex == -1) {
        return emptyLongObjectMap()
    }

    val firstIndex = minOf(startIndex, endIndex)
    val lastIndex = maxOf(startIndex, endIndex)
    val handlesCrossed = startIndex > endIndex

    val result = mutableLongObjectMapOf<Selection>()

    for (i in firstIndex..lastIndex) {
        val item = sortedItems[i]
        val id = getId(item)

        val subSelection =
            when (id) {
                startId ->
                    createBoundarySelection(item, true, selection.start.offset, handlesCrossed)
                endId -> createBoundarySelection(item, false, selection.end.offset, handlesCrossed)
                else -> getSelectAll(item, handlesCrossed)
            }
        subSelection?.let { result[id] = it }
    }

    return result
}

private fun Selection.normalizeSingleSelectableHandlesCrossed(): Selection {
    val shouldBeCrossed = start.offset > end.offset
    return if (handlesCrossed != shouldBeCrossed) {
        copy(handlesCrossed = shouldBeCrossed)
    } else {
        this
    }
}
