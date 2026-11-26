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

package androidx.compose.foundation.lazy

import androidx.collection.IntList
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.internal.checkPrecondition
import androidx.compose.foundation.internal.requirePrecondition
import androidx.compose.foundation.internal.requirePreconditionNotNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.layout.LazyLayoutItemAnimator
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.ObservableScopeInvalidator
import androidx.compose.foundation.lazy.layout.StickyItemsPlacement
import androidx.compose.foundation.lazy.layout.applyStickyItems
import androidx.compose.foundation.lazy.layout.updatedVisibleItems
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.fastSumBy
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope

/**
 * Measures and calculates the positions for the requested items. The result is produced as a
 * [LazyListMeasureResult] which contains all the calculations.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun measureLazyList(
    itemsCount: Int,
    measuredItemProvider: LazyListMeasuredItemProvider,
    mainAxisAvailableSize: Int,
    beforeContentPadding: Int,
    afterContentPadding: Int,
    spaceBetweenItems: Int,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    scrollToBeConsumed: Float,
    constraints: Constraints,
    isVertical: Boolean,
    verticalArrangement: Arrangement.Vertical?,
    horizontalArrangement: Arrangement.Horizontal?,
    reverseLayout: Boolean,
    density: Density,
    itemAnimator: LazyLayoutItemAnimator<LazyListMeasuredItem>,
    beyondBoundsItemCount: Int,
    pinnedItems: IntList,
    hasLookaheadOccurred: Boolean,
    isLookingAhead: Boolean,
    coroutineScope: CoroutineScope,
    placementScopeInvalidator: ObservableScopeInvalidator,
    graphicsContext: GraphicsContext,
    stickyItemsPlacement: StickyItemsPlacement?,
    shouldRunItemAnimation: Boolean,
    layoutDirection: LayoutDirection,
    layout: (Int, Int, Placeable.PlacementScope.() -> Unit) -> MeasureResult,
    prefetchState: LazyLayoutPrefetchState?,
    @Suppress("DEPRECATION") prefetchStrategy: LazyListPrefetchStrategy?,
): LazyListMeasureResult {
    requirePrecondition(beforeContentPadding >= 0) { "invalid beforeContentPadding" }
    requirePrecondition(afterContentPadding >= 0) { "invalid afterContentPadding" }

    itemAnimator.onBeforeMeasure(
        keyIndexMap = measuredItemProvider.keyIndexMap,
        isVertical = isVertical,
        spaceBetweenItems = spaceBetweenItems,
        beforeContentPadding = beforeContentPadding,
    )

    if (itemsCount <= 0) {
        // empty data set. reset the current scroll and report zero size
        var layoutWidth = constraints.minWidth
        var layoutHeight = constraints.minHeight
        itemAnimator.onMeasured(
            consumedScroll = 0,
            layoutWidth = layoutWidth,
            layoutHeight = layoutHeight,
            positionedItems = mutableListOf(),
            keyIndexMap = measuredItemProvider.keyIndexMap,
            itemProvider = measuredItemProvider,
            isVertical = isVertical,
            laneCount = 1,
            isLookingAhead = isLookingAhead,
            hasLookaheadOccurred = hasLookaheadOccurred,
            layoutMinOffset = 0,
            layoutMaxOffset = 0,
            coroutineScope = coroutineScope,
            graphicsContext = graphicsContext,
            shouldRunItemAnimation = true,
            reverseLayout = reverseLayout,
            layoutDirection = layoutDirection,
        )

        if (!isLookingAhead) {
            val disappearingItemsSize = itemAnimator.minSizeToFitDisappearingItems
            if (disappearingItemsSize != IntSize.Zero) {
                layoutWidth = constraints.constrainWidth(disappearingItemsSize.width)
                layoutHeight = constraints.constrainHeight(disappearingItemsSize.height)
            }
        }

        // Deleted items still shrinking ("ghosts") reserve space here so an empty list shrinks
        // smoothly with them.
        val trailingGhostSpace = itemAnimator.trailingGhostSpace
        val emptyListGhostHostItem =
            if (!isLookingAhead && itemAnimator.hasTrailingGhosts) {
                val previousFirstTrailingGhostOffset =
                    itemAnimator.previousFirstTrailingGhostOffset(isVertical = isVertical)
                val visibleTrailingGhostSpace =
                    if (previousFirstTrailingGhostOffset < 0) {
                        (trailingGhostSpace + previousFirstTrailingGhostOffset).coerceAtLeast(0)
                    } else {
                        trailingGhostSpace
                    }
                if (isVertical) {
                    layoutHeight =
                        constraints.constrainHeight(maxOf(layoutHeight, visibleTrailingGhostSpace))
                } else {
                    layoutWidth =
                        constraints.constrainWidth(maxOf(layoutWidth, visibleTrailingGhostSpace))
                }

                val trailingGhostsStartOffset =
                    density.calculateTrailingGhostsStartOffset(
                        previousFirstTrailingGhostOffset = previousFirstTrailingGhostOffset,
                        trailingGhostSpace = trailingGhostSpace,
                        mainAxisAvailableSize = mainAxisAvailableSize,
                        itemAnimator = itemAnimator,
                        isVertical = isVertical,
                        layoutWidth = layoutWidth,
                        layoutHeight = layoutHeight,
                        verticalArrangement = verticalArrangement,
                        horizontalArrangement = horizontalArrangement,
                        reverseLayout = reverseLayout,
                    )

                measuredItemProvider.createEmptyListGhostHostItem().apply {
                    setTrailingGhostSpace(
                        reservedSpace = trailingGhostSpace,
                        spacingBeforeGhosts = 0,
                    )
                    positionAfterLeadingGap(
                        mainAxisOffset = trailingGhostsStartOffset,
                        layoutWidth = layoutWidth,
                        layoutHeight = layoutHeight,
                    )
                }
            } else {
                null
            }

        return LazyListMeasureResult(
            firstVisibleItem = null,
            firstVisibleItemScrollOffset = 0,
            canScrollForward = false,
            consumedScroll = 0f,
            measureResult =
                layout(layoutWidth, layoutHeight) {
                    emptyListGhostHostItem?.place(this, isLookingAhead)
                },
            scrollBackAmount = 0f,
            visibleItemsInfo = emptyList(),
            viewportStartOffset = -beforeContentPadding,
            viewportEndOffset = mainAxisAvailableSize + afterContentPadding,
            totalItemsCount = 0,
            reverseLayout = reverseLayout,
            orientation = if (isVertical) Orientation.Vertical else Orientation.Horizontal,
            afterContentPadding = afterContentPadding,
            mainAxisItemSpacing = spaceBetweenItems,
            remeasureNeeded = false,
            coroutineScope = coroutineScope,
            density = density,
            childConstraints = measuredItemProvider.childConstraints,
            stickingItemsCombinedSize = 0,
            prefetchState = prefetchState,
            prefetchStrategy = prefetchStrategy,
        )
    } else {
        var currentFirstItemIndex = firstVisibleItemIndex
        var currentFirstItemScrollOffset = firstVisibleItemScrollOffset
        if (currentFirstItemIndex >= itemsCount) {
            // the data set has been updated and now we have less items that we were
            // scrolled to before
            currentFirstItemIndex = itemsCount - 1
            currentFirstItemScrollOffset = 0
        }

        // represents the real amount of scroll we applied as a result of this measure pass.
        var scrollDelta = scrollToBeConsumed.fastRoundToInt()

        // applying the whole requested scroll offset. we will figure out if we can't consume
        // all of it later
        currentFirstItemScrollOffset -= scrollDelta

        // if the current scroll offset is less than minimally possible
        if (currentFirstItemIndex == 0 && currentFirstItemScrollOffset < 0) {
            scrollDelta += currentFirstItemScrollOffset
            currentFirstItemScrollOffset = 0
        }

        // this will contain all the MeasuredItems representing the visible items
        val visibleItems = ArrayDeque<LazyListMeasuredItem>()

        // define min and max offsets
        val minOffset = -beforeContentPadding + if (spaceBetweenItems < 0) spaceBetweenItems else 0
        val maxOffset = mainAxisAvailableSize

        // include the start padding so we compose items in the padding area and neutralise item
        // spacing (if the spacing is negative this will make sure the previous item is composed)
        // before starting scrolling forward we will remove it back
        currentFirstItemScrollOffset += minOffset

        // max of cross axis sizes of all visible items
        var maxCrossAxis = 0

        // will be set to true if we composed some items only to know their size and apply scroll,
        // while in the end this item will not end up in the visible viewport. we will need an
        // extra remeasure in order to dispose such items.
        var remeasureNeeded = false

        // we had scrolled backward or we compose items in the start padding area, which means
        // items before current firstItemScrollOffset should be visible. compose them and update
        // firstItemScrollOffset
        while (currentFirstItemScrollOffset < 0 && currentFirstItemIndex > 0) {
            val previous = currentFirstItemIndex - 1
            val measuredItem = measuredItemProvider.getAndMeasure(previous)
            visibleItems.add(0, measuredItem)
            maxCrossAxis = maxOf(maxCrossAxis, measuredItem.crossAxisSize)
            currentFirstItemScrollOffset += measuredItem.totalMainAxisSize
            currentFirstItemIndex = previous
        }

        // if we were scrolled backward, but there were not enough items before. this means
        // not the whole scroll was consumed
        if (currentFirstItemScrollOffset < minOffset) {
            val notConsumedScrollDelta = minOffset - currentFirstItemScrollOffset
            currentFirstItemScrollOffset = minOffset
            scrollDelta -= notConsumedScrollDelta
        }

        // neutralize previously added padding as we stopped filling the before content padding
        currentFirstItemScrollOffset -= minOffset

        var index = currentFirstItemIndex
        val maxMainAxis = (maxOffset + afterContentPadding).coerceAtLeast(0)
        var currentMainAxisOffset = -currentFirstItemScrollOffset

        // first we need to skip items we already composed while composing backward
        var indexInVisibleItems = 0
        while (indexInVisibleItems < visibleItems.size) {
            if (currentMainAxisOffset >= maxMainAxis) {
                // this item is out of the bounds and will not be visible.
                visibleItems.removeAt(indexInVisibleItems)
                remeasureNeeded = true
            } else {
                index++
                currentMainAxisOffset += visibleItems[indexInVisibleItems].totalMainAxisSize
                indexInVisibleItems++
            }
        }

        // then composing visible items forward until we fill the whole viewport.
        // we want to have at least one item in visibleItems even if in fact all the items are
        // offscreen, this can happen if the content padding is larger than the available size.
        while (
            index < itemsCount &&
                (currentMainAxisOffset < maxMainAxis ||
                    currentMainAxisOffset <= 0 || // filling beforeContentPadding area
                    visibleItems.isEmpty())
        ) {
            val measuredItem = measuredItemProvider.getAndMeasure(index)
            currentMainAxisOffset += measuredItem.totalMainAxisSize

            val endsBeforeViewportStart = currentMainAxisOffset < minOffset
            val endsAtViewportStart = currentMainAxisOffset == minOffset
            val isExpandingFromNoSize =
                measuredItem.hasAnimatedSize && measuredItem.totalMainAxisSize == 0
            val isOffscreen =
                endsBeforeViewportStart || (endsAtViewportStart && !isExpandingFromNoSize)

            val isLastItem = index == itemsCount - 1

            when {
                endsAtViewportStart && isExpandingFromNoSize -> {
                    // An item with an expand in animation from zero must be
                    // positioned for the expansion to start, If it is at the
                    // border, we must include the item.
                    maxCrossAxis = maxOf(maxCrossAxis, measuredItem.crossAxisSize)
                    visibleItems.add(measuredItem)
                }
                isOffscreen && !isLastItem -> {
                    currentFirstItemIndex = index + 1
                    currentFirstItemScrollOffset -= measuredItem.totalMainAxisSize
                    remeasureNeeded = true
                }
                else -> {
                    maxCrossAxis = maxOf(maxCrossAxis, measuredItem.crossAxisSize)
                    visibleItems.add(measuredItem)
                }
            }

            index++
        }

        // Reserve space after the last item for deleted trailing items still shrinking as ghosts.
        if (index == itemsCount && itemAnimator.hasTrailingGhosts) {
            visibleItems.lastOrNull()?.let { lastVisibleItem ->
                val extraSpacingBeforeTrailingGhosts =
                    if (lastVisibleItem.index == itemsCount - 1) {
                        spaceBetweenItems
                    } else {
                        0
                    }

                val reservedTrailingSpace =
                    (extraSpacingBeforeTrailingGhosts + itemAnimator.trailingGhostSpace)
                        .coerceAtLeast(0)
                lastVisibleItem.setTrailingGhostSpace(
                    reservedSpace = reservedTrailingSpace,
                    spacingBeforeGhosts = spaceBetweenItems,
                )
                currentMainAxisOffset += reservedTrailingSpace
            }
        }

        val preScrollBackScrollDelta = scrollDelta
        // we didn't fill the whole viewport with items starting from firstVisibleItemIndex.
        // lets try to scroll back if we have enough items before firstVisibleItemIndex.
        if (currentMainAxisOffset < maxOffset) {
            val toScrollBack = maxOffset - currentMainAxisOffset
            currentFirstItemScrollOffset -= toScrollBack
            currentMainAxisOffset += toScrollBack
            while (
                currentFirstItemScrollOffset < beforeContentPadding && currentFirstItemIndex > 0
            ) {
                val previousIndex = currentFirstItemIndex - 1
                val measuredItem = measuredItemProvider.getAndMeasure(previousIndex)
                visibleItems.add(0, measuredItem)
                maxCrossAxis = maxOf(maxCrossAxis, measuredItem.crossAxisSize)
                currentFirstItemScrollOffset += measuredItem.totalMainAxisSize
                currentFirstItemIndex = previousIndex
            }
            scrollDelta += toScrollBack
            if (currentFirstItemScrollOffset < 0) {
                scrollDelta += currentFirstItemScrollOffset
                currentMainAxisOffset += currentFirstItemScrollOffset
                currentFirstItemScrollOffset = 0
            }
        }

        // report the amount of pixels we consumed. scrollDelta can be smaller than
        // scrollToBeConsumed if there were not enough items to fill the offered space or it
        // can be larger if items were resized, or if, for example, we were previously
        // displaying the item 15, but now we have only 10 items in total in the data set.
        val consumedScroll =
            if (
                scrollToBeConsumed.fastRoundToInt().sign == scrollDelta.sign &&
                    abs(scrollToBeConsumed.fastRoundToInt()) >= abs(scrollDelta)
            ) {
                scrollDelta.toFloat()
            } else {
                scrollToBeConsumed
            }

        val unconsumedScroll = scrollToBeConsumed - consumedScroll
        // When scrolling to the bottom via gesture, there could be scrollback due to
        // not being able to consume the whole scroll. In that case, the amount of
        // scrollBack is the inverse of unconsumed scroll.
        val scrollBackAmount: Float =
            if (isLookingAhead && scrollDelta > preScrollBackScrollDelta && unconsumedScroll <= 0) {
                scrollDelta - preScrollBackScrollDelta + unconsumedScroll
            } else 0f

        // the initial offset for items from visibleItems list
        requirePrecondition(currentFirstItemScrollOffset >= 0) {
            "negative currentFirstItemScrollOffset"
        }
        val visibleItemsScrollOffset = -currentFirstItemScrollOffset
        var firstItem = visibleItems.first()

        // even if we compose items to fill before content padding we should ignore items fully
        // located there for the state's scroll position calculation (first item + first offset)
        if (beforeContentPadding > 0 || spaceBetweenItems < 0) {
            for (i in 0 until visibleItems.size - 1) {
                val size = visibleItems[i].totalMainAxisSize
                if (currentFirstItemScrollOffset != 0 && size <= currentFirstItemScrollOffset) {
                    currentFirstItemScrollOffset -= size
                    firstItem = visibleItems[i + 1]
                } else {
                    break
                }
            }
        }

        // Compose extra items before
        val extraItemsBefore =
            createItemsBeforeList(
                currentFirstItemIndex = currentFirstItemIndex,
                measuredItemProvider = measuredItemProvider,
                beyondBoundsItemCount = beyondBoundsItemCount,
                pinnedItems = pinnedItems,
            )

        // Update maxCrossAxis with extra items
        extraItemsBefore.fastForEach { maxCrossAxis = maxOf(maxCrossAxis, it.crossAxisSize) }

        // Compose items after last item
        val extraItemsAfter =
            createItemsAfterList(
                visibleItems = visibleItems,
                measuredItemProvider = measuredItemProvider,
                itemsCount = itemsCount,
                beyondBoundsItemCount = beyondBoundsItemCount,
                pinnedItems = pinnedItems,
            )

        // Update maxCrossAxis with extra items
        extraItemsAfter.fastForEach { maxCrossAxis = maxOf(maxCrossAxis, it.crossAxisSize) }

        val noExtraItems =
            firstItem == visibleItems.first() &&
                extraItemsBefore.isEmpty() &&
                extraItemsAfter.isEmpty()

        var layoutWidth =
            constraints.constrainWidth(if (isVertical) maxCrossAxis else currentMainAxisOffset)
        var layoutHeight =
            constraints.constrainHeight(if (isVertical) currentMainAxisOffset else maxCrossAxis)

        val positionedItems =
            calculateItemsOffsets(
                items = visibleItems,
                extraItemsBefore = extraItemsBefore,
                extraItemsAfter = extraItemsAfter,
                layoutWidth = layoutWidth,
                layoutHeight = layoutHeight,
                finalMainAxisOffset = currentMainAxisOffset,
                maxOffset = maxOffset,
                itemsScrollOffset = visibleItemsScrollOffset,
                isVertical = isVertical,
                verticalArrangement = verticalArrangement,
                horizontalArrangement = horizontalArrangement,
                reverseLayout = reverseLayout,
                density = density,
            )

        var firstVisibleIndex =
            if (noExtraItems) positionedItems.firstOrNull()?.index ?: 0
            else visibleItems.firstOrNull()?.index ?: 0
        var lastVisibleIndex =
            if (noExtraItems) positionedItems.lastOrNull()?.index ?: 0
            else visibleItems.lastOrNull()?.index ?: 0

        itemAnimator.onMeasured(
            consumedScroll = consumedScroll.toInt(),
            layoutWidth = layoutWidth,
            layoutHeight = layoutHeight,
            positionedItems = positionedItems,
            keyIndexMap = measuredItemProvider.keyIndexMap,
            itemProvider = measuredItemProvider,
            isVertical = isVertical,
            laneCount = 1,
            isLookingAhead = isLookingAhead,
            hasLookaheadOccurred = hasLookaheadOccurred,
            coroutineScope = coroutineScope,
            layoutMinOffset = currentFirstItemScrollOffset,
            layoutMaxOffset = currentMainAxisOffset,
            graphicsContext = graphicsContext,
            shouldRunItemAnimation = shouldRunItemAnimation,
            layoutDirection = layoutDirection,
            reverseLayout = reverseLayout,
        )

        if (!isLookingAhead) {
            val disappearingItemsSize = itemAnimator.minSizeToFitDisappearingItems
            if (disappearingItemsSize != IntSize.Zero) {
                val oldMainAxisSize = if (isVertical) layoutHeight else layoutWidth
                layoutWidth =
                    constraints.constrainWidth(maxOf(layoutWidth, disappearingItemsSize.width))
                layoutHeight =
                    constraints.constrainHeight(maxOf(layoutHeight, disappearingItemsSize.height))
                val newMainAxisSize = if (isVertical) layoutHeight else layoutWidth
                if (newMainAxisSize != oldMainAxisSize) {
                    positionedItems.fastForEach { it.updateMainAxisLayoutSize(newMainAxisSize) }
                }
            }
        }

        // apply sticky items logic.
        val stickingItems =
            stickyItemsPlacement.applyStickyItems(
                visibleItems.firstOrNull()?.index ?: 0,
                visibleItems.lastOrNull()?.index ?: 0,
                positionedItems,
                measuredItemProvider.headerIndexes,
                beforeContentPadding,
                afterContentPadding,
                layoutWidth,
                layoutHeight,
                isVertical,
            ) {
                measuredItemProvider.getAndMeasure(it)
            }

        if (!ComposeFoundationFlags.isLazyListItemAnimatorVisibleBoundsFixEnabled) {
            firstVisibleIndex =
                if (noExtraItems) positionedItems.firstOrNull()?.index ?: 0
                else visibleItems.firstOrNull()?.index ?: 0
            lastVisibleIndex =
                if (noExtraItems) positionedItems.lastOrNull()?.index ?: 0
                else visibleItems.lastOrNull()?.index ?: 0
        }

        return LazyListMeasureResult(
            firstVisibleItem = firstItem,
            firstVisibleItemScrollOffset = currentFirstItemScrollOffset,
            canScrollForward = index < itemsCount || currentMainAxisOffset > maxOffset,
            consumedScroll = consumedScroll,
            measureResult =
                layout(layoutWidth, layoutHeight) {
                    // Tagging as motion frame of reference placement, meaning the placement
                    // contains scrolling. This allows the consumer of this placement offset to
                    // differentiate this offset vs. offsets from structural changes. Generally
                    // speaking, this signals a preference to directly apply changes rather than
                    // animating, to avoid a chasing effect to scrolling.
                    withMotionFrameOfReferencePlacement {
                        // place normal items
                        positionedItems.fastForEach { it.place(this, isLookingAhead) }
                        // stickingItems should be placed after all other items
                        stickingItems.fastForEach { it.place(this, isLookingAhead) }
                    }

                    // we attach it during the placement so LazyListState can trigger re-placement
                    placementScopeInvalidator.attachToScope()
                },
            scrollBackAmount = scrollBackAmount,
            visibleItemsInfo =
                updatedVisibleItems(
                    firstVisibleIndex = firstVisibleIndex,
                    lastVisibleIndex = lastVisibleIndex,
                    positionedItems = positionedItems,
                    stickingItems = stickingItems,
                ),
            viewportStartOffset = -beforeContentPadding,
            viewportEndOffset = maxOffset + afterContentPadding,
            totalItemsCount = itemsCount,
            reverseLayout = reverseLayout,
            orientation = if (isVertical) Orientation.Vertical else Orientation.Horizontal,
            afterContentPadding = afterContentPadding,
            mainAxisItemSpacing = spaceBetweenItems,
            remeasureNeeded = remeasureNeeded,
            coroutineScope = coroutineScope,
            density = density,
            childConstraints = measuredItemProvider.childConstraints,
            stickingItemsCombinedSize = stickingItems.fastSumBy { it.size },
            prefetchState = prefetchState,
            prefetchStrategy = prefetchStrategy,
        )
    }
}

private fun createItemsAfterList(
    visibleItems: MutableList<LazyListMeasuredItem>,
    measuredItemProvider: LazyListMeasuredItemProvider,
    itemsCount: Int,
    beyondBoundsItemCount: Int,
    pinnedItems: IntList,
): List<LazyListMeasuredItem> {
    var list: MutableList<LazyListMeasuredItem>? = null

    var end = visibleItems.last().index

    end = minOf(end + beyondBoundsItemCount, itemsCount - 1)

    for (i in visibleItems.last().index + 1..end) {
        if (list == null) list = mutableListOf()
        list.add(measuredItemProvider.getAndMeasure(i))
    }

    // The list contains monotonically increasing indices.
    list?.let {
        if (it.last().index > end) {
            end = it.last().index
        }
    }
    pinnedItems.forEach { index ->
        if (index > end) {
            if (list == null) list = mutableListOf()
            list?.add(measuredItemProvider.getAndMeasure(index))
        }
    }

    return list ?: emptyList()
}

private fun createItemsBeforeList(
    currentFirstItemIndex: Int,
    measuredItemProvider: LazyListMeasuredItemProvider,
    beyondBoundsItemCount: Int,
    pinnedItems: IntList,
): List<LazyListMeasuredItem> {
    var list: MutableList<LazyListMeasuredItem>? = null

    var start = currentFirstItemIndex

    start = maxOf(0, start - beyondBoundsItemCount)

    for (i in currentFirstItemIndex - 1 downTo start) {
        if (list == null) list = mutableListOf()
        list.add(measuredItemProvider.getAndMeasure(i))
    }

    pinnedItems.forEachReversed { index ->
        if (index < start) {
            if (list == null) list = mutableListOf()
            list?.add(measuredItemProvider.getAndMeasure(index))
        }
    }

    return list ?: emptyList()
}

/** Calculates [LazyListMeasuredItem]s offsets. */
private fun calculateItemsOffsets(
    items: List<LazyListMeasuredItem>,
    extraItemsBefore: List<LazyListMeasuredItem>,
    extraItemsAfter: List<LazyListMeasuredItem>,
    layoutWidth: Int,
    layoutHeight: Int,
    finalMainAxisOffset: Int,
    maxOffset: Int,
    itemsScrollOffset: Int,
    isVertical: Boolean,
    verticalArrangement: Arrangement.Vertical?,
    horizontalArrangement: Arrangement.Horizontal?,
    reverseLayout: Boolean,
    density: Density,
): MutableList<LazyListMeasuredItem> {
    val mainAxisLayoutSize = if (isVertical) layoutHeight else layoutWidth
    val hasSpareSpace = finalMainAxisOffset < minOf(mainAxisLayoutSize, maxOffset)
    if (hasSpareSpace) {
        checkPrecondition(itemsScrollOffset == 0) { "non-zero itemsScrollOffset" }
    }

    val positionedItems =
        ArrayList<LazyListMeasuredItem>(items.size + extraItemsBefore.size + extraItemsAfter.size)

    if (hasSpareSpace) {
        requirePrecondition(extraItemsBefore.isEmpty() && extraItemsAfter.isEmpty()) {
            "no extra items"
        }

        val itemsCount = items.size
        fun Int.reverseAware() = if (!reverseLayout) this else itemsCount - this - 1

        val sizes =
            IntArray(itemsCount) { index -> items[index.reverseAware()].mainAxisSizeWithGaps }
        val offsets = IntArray(itemsCount)
        if (isVertical) {
            with(
                requirePreconditionNotNull(verticalArrangement) {
                    "null verticalArrangement when isVertical == true"
                }
            ) {
                density.arrange(mainAxisLayoutSize, sizes, offsets)
            }
        } else {
            with(
                requirePreconditionNotNull(horizontalArrangement) {
                    "null horizontalArrangement when isVertical == false"
                }
            ) {
                // Enforces Ltr layout direction as it is mirrored with placeRelative later.
                density.arrange(mainAxisLayoutSize, sizes, LayoutDirection.Ltr, offsets)
            }
        }

        for (i in 0 until itemsCount) {
            // when reverseLayout == true, offsets are stored in the reversed order to items
            val absoluteOffset = offsets[i.reverseAware()]
            val item = items[i]
            val relativeOffset =
                if (reverseLayout) {
                    // inverse offset to align with scroll direction for positioning
                    mainAxisLayoutSize - absoluteOffset - item.mainAxisSizeWithGaps
                } else {
                    absoluteOffset
                }
            item.positionAfterLeadingGap(relativeOffset, layoutWidth, layoutHeight)
            positionedItems.add(item)
        }
    } else {
        var currentMainAxis = itemsScrollOffset
        extraItemsBefore.fastForEach {
            currentMainAxis -= it.totalMainAxisSize
            it.positionAfterLeadingGap(currentMainAxis, layoutWidth, layoutHeight)
            positionedItems.add(it)
        }

        currentMainAxis = itemsScrollOffset
        items.fastForEach {
            it.positionAfterLeadingGap(currentMainAxis, layoutWidth, layoutHeight)
            positionedItems.add(it)
            currentMainAxis += it.totalMainAxisSize
        }

        extraItemsAfter.fastForEach {
            it.positionAfterLeadingGap(currentMainAxis, layoutWidth, layoutHeight)
            positionedItems.add(it)
            currentMainAxis += it.totalMainAxisSize
        }
    }
    return positionedItems
}

private fun Density.calculateTrailingGhostsStartOffset(
    previousFirstTrailingGhostOffset: Int,
    trailingGhostSpace: Int,
    mainAxisAvailableSize: Int,
    itemAnimator: LazyLayoutItemAnimator<LazyListMeasuredItem>,
    isVertical: Boolean,
    layoutWidth: Int,
    layoutHeight: Int,
    verticalArrangement: Arrangement.Vertical?,
    horizontalArrangement: Arrangement.Horizontal?,
    reverseLayout: Boolean,
): Int {
    return if (previousFirstTrailingGhostOffset < 0) {
        previousFirstTrailingGhostOffset
    } else if (trailingGhostSpace <= mainAxisAvailableSize) {
        val mainAxisLayoutSize = if (isVertical) layoutHeight else layoutWidth
        val offset =
            with(itemAnimator) {
                if (isVertical) {
                    verticalArrangement?.let { arrangement ->
                        calculateArrangedGhostBlockOffset(
                            blockSize = trailingGhostSpace,
                            mainAxisLayoutSize = mainAxisLayoutSize,
                            verticalArrangement = arrangement,
                        )
                    }
                } else {
                    horizontalArrangement?.let { arrangement ->
                        calculateArrangedGhostBlockOffset(
                            blockSize = trailingGhostSpace,
                            mainAxisLayoutSize = mainAxisLayoutSize,
                            horizontalArrangement = arrangement,
                        )
                    }
                }
            } ?: 0

        if (reverseLayout) mainAxisLayoutSize - offset - trailingGhostSpace else offset
    } else {
        0
    }
}
