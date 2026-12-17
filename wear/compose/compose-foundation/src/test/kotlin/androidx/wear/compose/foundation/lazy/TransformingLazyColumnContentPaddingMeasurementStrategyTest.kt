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

package androidx.wear.compose.foundation.lazy

import androidx.collection.IntList
import androidx.collection.emptyIntList
import androidx.collection.intListOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState.Companion.OffsetToTriggerInitialPin
import androidx.wear.compose.foundation.lazy.layout.LazyLayoutItemAnimator
import androidx.wear.compose.foundation.lazy.layout.LazyLayoutKeyIndexMap
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TransformingLazyColumnContentPaddingMeasurementStrategyTest {
    private val screenHeight = 100
    private val screenWidth = 120
    private val density = Density(1f)

    private val containerConstraints =
        Constraints(
            minWidth = screenWidth,
            maxWidth = screenWidth,
            minHeight = screenHeight,
            maxHeight = screenHeight,
        )

    @Test
    fun emptyList_emptyResult() {
        val result = strategy.measure(listOf())

        assertThat(result.visibleItems).isEmpty()
    }

    @Test
    fun fullScreenItem_takesFullHeight() {
        val result = strategy.measure(listOf(screenHeight))

        assertThat(result.visibleItems.size).isEqualTo(1)

        assertThat(result.visibleItems.first().index).isEqualTo(0)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
        assertThat(result.visibleItems.first().measuredHeight).isEqualTo(screenHeight)
        assertThat(result.visibleItems.first().transformedHeight).isEqualTo(screenHeight)
    }

    @Test
    fun fullScreenItem_scrollsBackToCenter() {
        val result =
            strategy.measure(
                listOf(screenHeight),
                // Scroll is ignored as the item is constrained by the screen.
                scrollToBeConsumed = 25f,
            )

        assertThat(result.visibleItems.size).isEqualTo(1)

        assertThat(result.visibleItems.first().index).isEqualTo(0)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
        assertThat(result.visibleItems.first().measuredHeight).isEqualTo(screenHeight)
        assertThat(result.visibleItems.first().transformedHeight).isEqualTo(screenHeight)
    }

    @Test
    fun halfScreenItem_takesHalfHeightAndTopAligned() {
        val result = strategy.measure(listOf(screenHeight / 2))

        assertThat(result.visibleItems.size).isEqualTo(1)

        assertThat(result.visibleItems.first().index).isEqualTo(0)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
        assertThat(result.visibleItems.first().measuredHeight).isEqualTo(screenHeight / 2)
        assertThat(result.visibleItems.first().transformedHeight).isEqualTo(screenHeight / 2)
    }

    @Test
    fun twoItemsWithFirstTopAligned_measuredWithCorrectOffsets() {
        val result = strategy.measure(listOf(screenHeight / 2, screenHeight / 2))

        assertThat(result.visibleItems.size).isEqualTo(2)

        assertThat(result.visibleItems.map { it.offset }).isEqualTo(listOf(0, screenHeight / 2))
    }

    @Test
    fun twoItemsWithFirstTopAlignedWithPadding_measuredWithCorrectOffsets() {
        val topPadding = 5.dp
        val topPaddingPx = with(density) { topPadding.roundToPx() }
        val strategyWithTopPadding = measurementStrategy(PaddingValues(top = topPadding))

        val result = strategyWithTopPadding.measure(listOf(screenHeight / 2, screenHeight / 2))

        assertThat(result.visibleItems.size).isEqualTo(2)

        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(listOf(0 + topPaddingPx, screenHeight / 2 + topPaddingPx))
        assertThat(result.beforeContentPadding).isEqualTo(topPaddingPx)
    }

    @Test
    fun twoItemsWithLastOneAlignedWithPadding_measuredWithCorrectOffsets() {
        val bottomPadding = 5.dp
        val bottomPaddingPx = with(density) { bottomPadding.roundToPx() }
        val strategyWithBottomPadding = measurementStrategy(PaddingValues(bottom = bottomPadding))

        val result = strategyWithBottomPadding.measure(listOf(screenHeight / 2, screenHeight / 2))

        assertThat(result.visibleItems.size).isEqualTo(2)

        assertThat(result.visibleItems.map { it.offset }).isEqualTo(listOf(0, screenHeight / 2))
        assertThat(result.afterContentPadding).isEqualTo(bottomPaddingPx)
    }

    @Test
    fun threeHalfScreenItemsWithFirstOneTopAligned_pushesLastItemOffscreen() {
        val result =
            strategy.measure(
                listOf(
                    // Is centered.
                    screenHeight / 2,
                    screenHeight / 2,
                    // Offscreen item.
                    screenHeight / 2,
                )
            )

        assertThat(result.visibleItems.size).isEqualTo(2)
    }

    @Test
    fun threeItemsWithSecondOneCentered_measuredWithCorrectOffsets() {
        val result =
            strategy.measure(
                listOf(
                    screenHeight / 2,
                    // Is centered.
                    screenHeight / 2,
                    // Offscreen item.
                    screenHeight / 2,
                ),
                anchorItemIndex = 1,
            )

        assertThat(result.visibleItems.size).isEqualTo(3)
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(listOf(-screenHeight / 4, screenHeight / 4, screenHeight * 3 / 4))
    }

    @Test
    fun threeItemsWithSecondOneCenteredAndOffset_measuredWithCorrectOffsets() {
        val tinyOffset = 5
        val result =
            strategy.measure(
                listOf(
                    screenHeight / 2,
                    // Is centered with the offset.
                    screenHeight / 2,
                    screenHeight / 2,
                ),
                anchorItemIndex = 1,
                anchorItemScrollOffset = tinyOffset,
            )

        assertThat(result.visibleItems.size).isEqualTo(3)
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(
                listOf(
                    -screenHeight / 4 - tinyOffset,
                    screenHeight / 4 - tinyOffset,
                    screenHeight * 3 / 4 - tinyOffset,
                )
            )
    }

    @Test
    fun threeItemsWithSecondOneCenteredAndScrolled_measuredWithCorrectOffsets() {
        val scrollAmount = 5
        val result =
            strategy.measure(
                listOf(
                    screenHeight / 2,
                    // Is centered with the scroll.
                    screenHeight / 2,
                    // Offscreen item.
                    screenHeight / 2,
                ),
                anchorItemIndex = 1,
                scrollToBeConsumed = scrollAmount.toFloat(),
            )

        assertThat(result.visibleItems.size).isEqualTo(3)
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(
                listOf(
                    -screenHeight / 4 + scrollAmount,
                    screenHeight / 4 + scrollAmount,
                    screenHeight * 3 / 4 + scrollAmount,
                )
            )
    }

    @Test
    fun fullScreenItemWithTransformedHeight_takesHalfOfHeight() {
        val result =
            strategy.measure(
                listOf(
                    // Center item that appears half of the size.
                    screenHeight
                ),
                transformedHeight = { measuredHeight, _ -> measuredHeight / 2 },
            )

        assertThat(result.canScrollForward).isFalse()
        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.visibleItems.size).isEqualTo(1)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
        assertThat(result.visibleItems.first().measuredHeight).isEqualTo(screenHeight)
        assertThat(result.visibleItems.first().transformedHeight).isEqualTo(screenHeight / 2)
    }

    @Test
    fun renderContentSmallerThanTheScreen_hasNoScrolling() {
        val result =
            strategy.measure(
                listOf(
                    // Centered item.
                    screenHeight / 5,
                    screenHeight / 5,
                    screenHeight / 5,
                )
            )

        assertThat(result.canScrollForward).isFalse()
        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.visibleItems.size).isEqualTo(3)
    }

    @Test
    fun renderContentOnTopOfList_hasNoBackwardScrolling() {
        val result =
            strategy.measure(
                listOf(
                    // Centered item.
                    screenHeight / 2,
                    screenHeight / 2,
                    screenHeight / 2,
                )
            )

        assertThat(result.canScrollForward).isTrue()
        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.visibleItems.size).isEqualTo(2)
    }

    @Test
    fun renderContentOnBottomOfList_hasNoForwardScrolling() {
        val result =
            strategy.measure(
                listOf(
                    screenHeight / 2,
                    screenHeight / 2,
                    // Centered item.
                    screenHeight / 2,
                ),
                anchorItemIndex = 2,
            )

        assertThat(result.canScrollForward).isFalse()
        assertThat(result.canScrollBackward).isTrue()
        assertThat(result.visibleItems.size).isEqualTo(2)
    }

    @Test
    fun renderFullscreenContentOnTopOfList_hasNoBackwardScrolling() {
        val result = strategy.measure(listOf(screenHeight, screenHeight, screenHeight))

        assertThat(result.canScrollForward).isTrue()
        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.visibleItems.size).isEqualTo(1)
    }

    @Test
    fun renderFullscreenContentOnBottomOfList_hasNoForwardScrolling() {
        val result =
            strategy.measure(listOf(screenHeight, screenHeight, screenHeight), anchorItemIndex = 2)

        assertThat(result.canScrollForward).isFalse()
        assertThat(result.canScrollBackward).isTrue()
        assertThat(result.visibleItems.size).isEqualTo(1)
    }

    @Test
    fun dynamicHeightItems_measuredWithCorrectOffsets() {
        val result =
            strategy.measure(
                listOf(
                    // Will be half of the size and therefore placed at 0 offset.
                    screenHeight / 2,
                    // Centered.
                    screenHeight / 2,
                ),
                anchorItemIndex = 1,
                transformedHeight = { measuredHeight, scrollProgression ->
                    if (scrollProgression.topOffsetFraction < 0.25f) {
                        measuredHeight / 2
                    } else measuredHeight
                },
            )

        assertThat(result.visibleItems.size).isEqualTo(2)
        assertThat(result.visibleItems.map { it.offset }).isEqualTo(listOf(0, screenHeight / 4))
    }

    @Test
    fun flingBackwards_restoresLayoutCorrectly() {
        val itemSize = screenHeight / 4

        val result =
            strategy.measure(
                listOf(
                    // Items visible before the fling.
                    itemSize,
                    itemSize,
                    itemSize,
                    itemSize,
                    // Items visible after the fling.
                    itemSize,
                    itemSize,
                    itemSize,
                    itemSize,
                ),
                scrollToBeConsumed = -10 * screenHeight.toFloat(),
            )
        assertThat(result.visibleItems.map { it.index }).isEqualTo(listOf(4, 5, 6, 7))
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(listOf(0, itemSize, 2 * itemSize, 3 * itemSize))
    }

    @Test
    fun flingForward_restoresLayoutCorrectly() {
        val itemSize = screenHeight / 4

        val result =
            strategy.measure(
                listOf(
                    // Items visible after the fling.
                    itemSize,
                    itemSize,
                    itemSize,
                    itemSize,
                    // Items visible before the fling.
                    itemSize,
                    itemSize,
                    itemSize,
                    itemSize,
                ),
                anchorItemIndex = 4,
                scrollToBeConsumed = 10 * screenHeight.toFloat(),
            )
        assertThat(result.visibleItems.map { it.index }).isEqualTo(listOf(0, 1, 2, 3))
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(listOf(0, itemSize, 2 * itemSize, 3 * itemSize))
    }

    @Test
    fun initialLayout_contentFitScreen_restoresLayoutCorrectly() {
        val itemSize = screenHeight / 10

        val result = strategy.measure(listOf(itemSize, itemSize, itemSize, itemSize))
        assertThat(result.visibleItems.map { it.index }).isEqualTo(listOf(0, 1, 2, 3))
        assertThat(result.visibleItems.map { it.offset })
            .isEqualTo(listOf(0, itemSize, 2 * itemSize, 3 * itemSize))
    }

    @Test
    fun fullSizeBottomContentPadding_doesNotCrash() {
        val strategy =
            measurementStrategy(
                // Padding takes the full size.
                PaddingValues(bottom = with(density) { screenHeight.toDp() })
            )

        val itemSize = screenHeight / 4

        val result = strategy.measure(listOf(itemSize, itemSize))
        assertThat(result.visibleItems.size).isEqualTo(2)
    }

    @Test
    fun fullSizeTopContentPadding_doesNotCrash() {
        val strategy =
            measurementStrategy(
                // Padding takes the full size.
                PaddingValues(top = with(density) { screenHeight.toDp() })
            )

        val itemSize = screenHeight / 4

        val result =
            strategy.measure(
                itemHeights = listOf(itemSize, itemSize),
                lastMeasuredAnchorItemHeight = itemSize,
            )
        assertThat(result.visibleItems.size).isEqualTo(2)
    }

    @Test
    fun anchorRestoredByKey_whenItemBeforeAnchorIsRemoved() {
        val itemSize = screenHeight / 2
        val initialItems = listOf("A", "B", "Anchor", "D", "E")
        val finalItems = listOf("A", "Anchor", "D", "E")
        val anchorItemIndex = 2

        // 1. Measure the initial layout with item "Anchor" (index 2) as the anchor.
        val initialResult =
            strategy.measure(
                itemHeights = List(initialItems.size) { itemSize },
                keys = initialItems,
                // We don't set an anchor key but set an anchor index instead.
                anchorItemIndex = anchorItemIndex,
            )
        val anchorOffset = initialResult.visibleItems.first { it.key == "Anchor" }.offset
        // Assert that the visible items are B, Anchor and D, and we don't see any other items.
        assertThat(initialResult.visibleItems.map { it.key }).isEqualTo(listOf("B", "Anchor", "D"))

        // 2. Now, measure again after item "B" has been removed.
        // We pass the *key* of the last known anchor item, "Anchor".
        val finalResult =
            strategy.measure(
                itemHeights = List(finalItems.size) { itemSize },
                keys = finalItems,
                anchorItemKey = "Anchor",
                // anchorItemIndex should be ignored as the "Anchor" key is present.
                anchorItemIndex = anchorItemIndex,
            )

        // 3. Assert that the layout correctly found "Anchor" by its key,
        // updated its anchor index, and maintained its scroll offset.
        val finalAnchorOffset = finalResult.visibleItems.first { it.key == "Anchor" }.offset

        // The new anchor should remain the same, "Anchor" at its new index, 1.
        assertThat(finalResult.anchorItemIndex).isEqualTo(1)
        // The offset of the anchor after deletion should remain the same.
        assertThat(finalAnchorOffset).isEqualTo(anchorOffset)
        // The visible items should now be A, Anchor and D.
        assertThat(finalResult.visibleItems.map { it.key }).isEqualTo(listOf("A", "Anchor", "D"))
    }

    @Test
    fun anchorDoesntChange_whenItemAfterAnchorIsRemoved() {
        val itemSize = screenHeight / 2
        val initialItems = listOf("A", "B", "Anchor", "D", "E")
        val finalItems = listOf("A", "B", "Anchor", "E")
        val anchorItemIndex = 2

        // 1. Measure the initial layout with item "Anchor" (index 2) as the anchor.
        val initialResult =
            strategy.measure(
                itemHeights = List(initialItems.size) { itemSize },
                keys = initialItems,
                // We don't set an anchor key but set an anchor index instead.
                anchorItemIndex = anchorItemIndex,
            )
        val anchorOffset = initialResult.visibleItems.first { it.key == "Anchor" }.offset
        // Assert that the visible items are B, Anchor and D, and we don't see any other items.
        assertThat(initialResult.visibleItems.map { it.key }).isEqualTo(listOf("B", "Anchor", "D"))

        // 2. Now, measure again after item "D" has been removed.
        // We pass the *key* of the last known anchor item, "Anchor".
        val finalResult =
            strategy.measure(
                itemHeights = List(finalItems.size) { itemSize },
                keys = finalItems,
                anchorItemKey = "Anchor",
                // anchorItemIndex should be ignored as the "Anchor" key is present.
                anchorItemIndex = anchorItemIndex,
            )

        // 3. Assert that the layout correctly found "Anchor" by its key,
        // updated its anchor index, and maintained its scroll offset.
        val finalAnchorOffset = finalResult.visibleItems.first { it.key == "Anchor" }.offset

        // The new anchor should remain the same, "Anchor" at the same index, 2.
        assertThat(finalResult.anchorItemIndex).isEqualTo(2)
        // The offset of the anchor after deletion should remain the same.
        assertThat(finalAnchorOffset).isEqualTo(anchorOffset)
        // The visible items should now be B, Anchor and E.
        assertThat(finalResult.visibleItems.map { it.key }).isEqualTo(listOf("B", "Anchor", "E"))
    }

    @Test
    fun anchorMovesToNextItem_whenAnchorItselfIsDeleted() {
        val itemSize = screenHeight / 2
        val initialItems = listOf("A", "B", "Anchor", "D", "E")
        val finalItems = listOf("A", "B", "D", "E") // "Anchor" is removed.
        val anchorItemIndex = 2

        // 1. Measure the initial layout with "Anchor" centered.
        val initialResult =
            strategy.measure(
                itemHeights = List(initialItems.size) { itemSize },
                keys = initialItems,
                anchorItemIndex = anchorItemIndex,
            )
        // Assert that the visible items are B, Anchor, and D.
        assertThat(initialResult.visibleItems.map { it.key }).isEqualTo(listOf("B", "Anchor", "D"))

        // 2. Now, measure again after "Anchor" has been removed.
        // We pass the key of the deleted item. The strategy should select
        // the next item ("D") as the new anchor.
        val finalResult =
            strategy.measure(
                itemHeights = List(finalItems.size) { itemSize },
                keys = finalItems,
                anchorItemKey =
                    "Anchor", // Key of the deleted item. We shouldn't have it in the finalItems.
                anchorItemIndex = anchorItemIndex,
            )

        // 3. Assert that the new anchor is "D" (at its new index 2)
        assertThat(finalResult.anchorItemIndex).isEqualTo(2)
        assertThat(finalResult.visibleItems.map { it.key }).isEqualTo(listOf("B", "D", "E"))
    }

    @Test
    fun initialLayout_normalLayout_hasCorrectLogicalOffset() {
        val topPadding = 10.dp
        val strategy = measurementStrategy(PaddingValues(top = topPadding), reverseLayout = false)

        val result = strategy.measure(listOf(screenHeight / 2))

        // For a normal layout, the logical offset of the first item should be the top padding.
        val item = result.visibleItems.first()
        assertThat(item.offset).isEqualTo(with(density) { topPadding.roundToPx() })
    }

    @Test
    fun initialLayout_reverseLayout_hasCorrectLogicalOffset() {
        val bottomPadding = 15.dp
        val strategy =
            measurementStrategy(PaddingValues(bottom = bottomPadding), reverseLayout = true)

        val result =
            strategy.measure(
                itemHeights = listOf(screenHeight / 2),
                verticalArrangement = Arrangement.Bottom,
            )

        // For a reverse layout, the logical offset of the first item should still be the
        // `beforeContentPadding`, which is the bottom padding in this case.
        val item = result.visibleItems.first()
        assertThat(item.offset).isEqualTo(with(density) { bottomPadding.roundToPx() })
    }

    @Test
    fun contentPadding_reverseLayout_isAppliedCorrectly() {
        val topPadding = 5.dp
        val bottomPadding = 10.dp
        val topPaddingPx = with(density) { topPadding.roundToPx() }
        val bottomPaddingPx = with(density) { bottomPadding.roundToPx() }
        val strategyWithPadding =
            measurementStrategy(
                PaddingValues(top = topPadding, bottom = bottomPadding),
                reverseLayout = true,
            )

        val result = strategyWithPadding.measure(listOf(screenHeight / 2, screenHeight / 2))

        // In reverseLayout, 'before' padding is at the bottom, 'after' is at the top.
        assertThat(result.beforeContentPadding).isEqualTo(bottomPaddingPx)
        assertThat(result.afterContentPadding).isEqualTo(topPaddingPx)
    }

    @Test
    fun scrolling_reverseLayout_reportsCorrectCanScrollFlags() {
        val result =
            measurementStrategy(reverseLayout = true)
                .measure(listOf(screenHeight, screenHeight, screenHeight))

        // At the start of a reversed list (bottom), we can scroll forward (up) but not backward
        // (down).
        assertThat(result.canScrollForward).isTrue()
        assertThat(result.canScrollBackward).isFalse()
    }

    @Test
    fun minimumVerticalContentPadding_firstItemVisible_overridesInitialPadding() {
        val initialTop = 10.dp
        val requiredTop = 50.dp
        val requiredTopPx = with(density) { requiredTop.roundToPx() }
        val strategy = measurementStrategy(PaddingValues(top = initialTop))

        val result =
            strategy.measure(
                itemHeights = listOf(screenHeight / 2, screenHeight / 2),
                minimumVerticalContentPaddings =
                    listOf(MinimumVerticalContentPadding(top = requiredTop, bottom = 0.dp), null),
                anchorItemScrollOffset = -25,
            )

        assertThat(result.visibleItems.first().offset).isEqualTo(requiredTopPx)
        assertThat(result.beforeContentPadding).isEqualTo(requiredTopPx)
    }

    @Test
    fun minimumVerticalContentPadding_scrollPositionInMiddle_returnsInitialPadding() {
        val initialPadding = 10.dp
        val initialPaddingPx = with(density) { initialPadding.roundToPx() }
        val requiredPadding = 50.dp
        val strategy = measurementStrategy(PaddingValues(initialPadding)) // 10.dp all around

        val result =
            strategy.measure(
                itemHeights = List(5) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        MinimumVerticalContentPadding(requiredPadding),
                        null,
                        null,
                        null,
                        MinimumVerticalContentPadding(requiredPadding),
                    ),
                anchorItemIndex = 2,
            )

        assertThat(result.beforeContentPadding).isEqualTo(initialPaddingPx)
        assertThat(result.afterContentPadding).isEqualTo(initialPaddingPx)
    }

    @Test
    fun minimumVerticalContentPadding_firstItemVisibleWithLargeInitialPadding_returnsInitialPadding() {
        val initialTop = 100.dp
        val initialTopPx = with(density) { initialTop.roundToPx() }
        val requiredTop = 10.dp

        val strategy = measurementStrategy(PaddingValues(top = initialTop))

        val result =
            strategy.measure(
                itemHeights = List(3) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        MinimumVerticalContentPadding(top = requiredTop, bottom = 0.dp),
                        null,
                        null,
                    ),
                anchorItemIndex = 0,
            )

        assertThat(result.beforeContentPadding).isEqualTo(initialTopPx)
    }

    @Test
    fun minimumVerticalContentPadding_lastItemVisible_overridesInitialPadding() {
        val initialBottom = 10.dp
        val requiredBottom = 50.dp
        val requiredBottomPx = with(density) { requiredBottom.roundToPx() }

        val strategy = measurementStrategy(PaddingValues(bottom = initialBottom))

        val result =
            strategy.measure(
                itemHeights = List(3) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        null,
                        null,
                        MinimumVerticalContentPadding(top = 0.dp, bottom = requiredBottom),
                    ),
                anchorItemIndex = 2,
            )

        assertThat(result.afterContentPadding).isEqualTo(requiredBottomPx)
    }

    @Test
    fun minimumVerticalContentPadding_lastItemVisibleWithLargeInitialPadding_returnsInitialPadding() {
        val initialBottom = 100.dp
        val initialBottomPx = with(density) { initialBottom.roundToPx() }
        val requiredBottom = 10.dp

        val strategy = measurementStrategy(PaddingValues(bottom = initialBottom))

        val result =
            strategy.measure(
                itemHeights = List(3) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        null,
                        null,
                        MinimumVerticalContentPadding(top = 0.dp, bottom = requiredBottom),
                    ),
                anchorItemIndex = 2,
            )

        assertThat(result.afterContentPadding).isEqualTo(initialBottomPx)
    }

    @Test
    fun minimumVerticalContentPadding_reverseLayoutAndFirstItemVisible_usesBottomPadding() {
        val requiredBottom = 50.dp
        val requiredBottomPx = with(density) { requiredBottom.roundToPx() }
        val strategy = measurementStrategy(PaddingValues(0.dp), reverseLayout = true)

        val result =
            strategy.measure(
                itemHeights = List(3) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        MinimumVerticalContentPadding(top = 10.dp, bottom = requiredBottom),
                        null,
                        null,
                    ),
                anchorItemIndex = 0,
                reverseLayout = true,
            )

        assertThat(result.beforeContentPadding).isEqualTo(requiredBottomPx)
    }

    @Test
    fun minimumVerticalContentPadding_reverseLayoutAndLastItemVisible_usesTopPadding() {
        val requiredTop = 50.dp
        val requiredTopPx = with(density) { requiredTop.roundToPx() }
        val strategy = measurementStrategy(PaddingValues(0.dp), reverseLayout = true)

        val result =
            strategy.measure(
                itemHeights = List(3) { screenHeight / 2 },
                minimumVerticalContentPaddings =
                    listOf(
                        null,
                        null,
                        MinimumVerticalContentPadding(top = requiredTop, bottom = 10.dp),
                    ),
                anchorItemIndex = 2,
                reverseLayout = true,
            )

        assertThat(result.afterContentPadding).isEqualTo(requiredTopPx)
    }

    @Test
    fun minimumVerticalContentPadding_singleItem_calculatesBothPaddings() {
        val requiredTop = 13.dp
        val requiredBottom = 23.dp
        val requiredTopPx = with(density) { requiredTop.roundToPx() }
        val requiredBottomPx = with(density) { requiredBottom.roundToPx() }
        val strategy = measurementStrategy(PaddingValues(0.dp))

        val result =
            strategy.measure(
                itemHeights = listOf(screenHeight / 4),
                minimumVerticalContentPaddings =
                    listOf(MinimumVerticalContentPadding(requiredTop, requiredBottom)),
                verticalArrangement = Arrangement.Top,
                anchorItemIndex = 0,
            )

        assertThat(result.beforeContentPadding).isEqualTo(requiredTopPx)
        assertThat(result.afterContentPadding).isEqualTo(requiredBottomPx)
        assertThat(result.visibleItems.first().offset).isEqualTo(requiredTopPx)
    }

    @Test
    fun firstLayoutItemProvider_enabled_restoresItemAtOffset() {
        val itemSize = screenHeight / 2
        val items = listOf("A", "B", "C")
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "B",
                index = 1,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(itemHeights = List(items.size) { itemSize }, keys = items)

        // Verify index 1 was used as first layout item and placed at offset 20
        assertThat(result.anchorItemIndex).isEqualTo(1)
        val itemB = result.visibleItems.first { it.key == "B" }
        assertThat(itemB.offset).isEqualTo(20)
    }

    @Test
    fun firstLayoutItemProvider_keyExists_prioritizesKeyOverIndex() {
        val itemSize = screenHeight / 2
        val items = listOf("A", "B", "C") // B is at index 1
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "B", // Key is B (which exists in list at index 1)
                index = 0, // Returned index is 0
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(itemHeights = List(items.size) { itemSize }, keys = items)

        // Reconciled index should be 1 (prioritized key B) instead of 0
        assertThat(result.anchorItemIndex).isEqualTo(1)
        val itemB = result.visibleItems.first { it.key == "B" }
        assertThat(itemB.offset).isEqualTo(20)
    }

    @Test
    fun firstLayoutItemProvider_keyDoesNotExist_fallsBackToIndex() {
        val itemSize = screenHeight / 2
        val items = listOf("A", "B", "C")
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "X", // Non-existent key
                index = 1, // Fallback index
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(itemHeights = List(items.size) { itemSize }, keys = items)

        // Reconciles to index 1 (fallback) since key X was not found in map
        assertThat(result.anchorItemIndex).isEqualTo(1)
        val itemB = result.visibleItems.first { it.key == "B" }
        assertThat(itemB.offset).isEqualTo(20)
    }

    @Test
    fun firstLayoutItemProvider_keyIsNull_fallsBackToIndex() {
        val itemSize = screenHeight / 2
        val items = listOf("A", "B", "C")
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = null,
                index = 1,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(itemHeights = List(items.size) { itemSize }, keys = items)

        assertThat(result.anchorItemIndex).isEqualTo(1)
        val itemB = result.visibleItems.first { it.key == "B" }
        assertThat(itemB.offset).isEqualTo(20)
    }

    @Test
    fun firstLayoutItemProvider_topAlignmentBelowCenter_placesItemAtTargetOffset() {
        // Center is at 50. Top offset at 60 is strictly below the center (forces fast-path
        // downward).
        val offset = 60
        val targetIndex = 5
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = offset,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(
                itemHeights =
                    List(10) {
                        40
                    }, // Using 10 items to prevent 'fitsScreen()' forced top-alignment
                transformedHeight = { h, _ -> h / 2 },
            )

        val targetItem = result.visibleItems.first { it.index == targetIndex }
        assertThat(targetItem.offset).isEqualTo(offset)
    }

    @Test
    fun firstLayoutItemProvider_bottomAlignmentAboveCenter_placesItemAtTargetOffset() {
        // Center is at 50. Bottom offset at 40 is strictly above the center (forces fast-path
        // upward).
        val bottomOffset = 40
        val targetIndex = 5
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = bottomOffset,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(itemHeights = List(10) { 40 }, transformedHeight = { h, _ -> h / 2 })

        val targetItem = result.visibleItems.first { it.index == targetIndex }
        assertThat(targetItem.offset + targetItem.transformedHeight).isEqualTo(bottomOffset)
    }

    @Test
    fun firstLayoutItemProvider_topAlignmentAboveCenter_placesItemAtTargetOffset() {
        // Center is at 50. Top offset at 20 is strictly above the center (forces binary search).
        val offset = 20
        val targetIndex = 5
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = offset,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(
                itemHeights = List(10) { 40 },
                transformedHeight = { measuredHeight, progress ->
                    // Dynamic height based on offset makes the item resize dynamically
                    val ratio = progress.topOffsetFraction
                    (measuredHeight * (0.2f + ratio)).toInt().coerceIn(5, measuredHeight)
                },
            )

        val targetItem = result.visibleItems.first { it.index == targetIndex }
        assertThat(targetItem.offset).isEqualTo(offset)
    }

    @Test
    fun firstLayoutItemProvider_bottomAlignmentBelowCenter_placesItemAtTargetOffset() {
        // Center is at 50. Bottom offset at 80 is strictly below the center (forces binary search).
        val bottomOffset = 80
        val targetIndex = 5
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = bottomOffset,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(
                itemHeights = List(10) { 40 },
                transformedHeight = { measuredHeight, progress ->
                    val ratio = progress.bottomOffsetFraction
                    (measuredHeight * (0.2f + ratio)).toInt().coerceIn(5, measuredHeight)
                },
            )

        val targetItem = result.visibleItems.first { it.index == targetIndex }
        assertThat(targetItem.offset + targetItem.transformedHeight).isEqualTo(bottomOffset)
    }

    @Test
    fun firstLayoutItemProvider_downwardCascadeCrossesCenter_alignsAdjacentItemsSeamlessly() {
        // Pin item 2's TOP to 5.
        // Item 3 will be laid out below it, and its top will still be above the center (< 50).
        val targetIndex = 2
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 5,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(
                itemHeights = List(10) { 40 },
                transformedHeight = { measuredHeight, progress ->
                    val ratio = progress.topOffsetFraction
                    (measuredHeight * (0.2f + ratio)).toInt().coerceIn(5, measuredHeight)
                },
            )

        val layoutItem = result.visibleItems.first { it.index == targetIndex }
        val itemNext = result.visibleItems.first { it.index == targetIndex + 1 }

        assertThat(layoutItem.offset).isEqualTo(5)
        // Item Next top offset should perfectly align with layout item bottom
        assertThat(itemNext.offset).isEqualTo(layoutItem.offset + layoutItem.transformedHeight)
    }

    @Test
    fun firstLayoutItemProvider_upwardCascadeCrossesCenter_alignsAdjacentItemsSeamlessly() {
        // Pin item 7's BOTTOM to 95.
        // Item 6 will be laid out above it, and its bottom will still be below the center (> 50).
        val targetIndex = 7
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = 95,
            )
        }
        val strategy = measurementStrategy(firstLayoutItemProvider = provider)
        val result =
            strategy.measure(
                itemHeights = List(10) { 40 },
                transformedHeight = { measuredHeight, progress ->
                    val ratio = progress.bottomOffsetFraction
                    (measuredHeight * (0.2f + ratio)).toInt().coerceIn(5, measuredHeight)
                },
            )

        val layoutItem = result.visibleItems.first { it.index == targetIndex }
        val itemPrevious = result.visibleItems.first { it.index == targetIndex - 1 }

        assertThat(layoutItem.offset + layoutItem.transformedHeight).isEqualTo(95)
        // Item Previous bottom offset should perfectly align with layout item top
        assertThat(itemPrevious.offset + itemPrevious.transformedHeight)
            .isEqualTo(layoutItem.offset)
    }

    @Test
    fun firstLayoutItemProvider_returnsDefaultItem_fallsBackToNormalMeasurement() {
        val provider = TransformingLazyColumnFirstLayoutItemProvider { current -> current }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = provider)
        val strategyWithoutProvider = measurementStrategy()
        // Use 10 items to ensure the screen is fully filled and overscroll correction is bypassed
        val itemHeights = List(10) { screenHeight / 2 }

        val resultWith = strategyWithProvider.measure(itemHeights, anchorItemIndex = 5)
        val resultWithout = strategyWithoutProvider.measure(itemHeights, anchorItemIndex = 5)

        assertThat(resultWith.anchorItemIndex).isEqualTo(resultWithout.anchorItemIndex)
        assertThat(resultWith.visibleItems.map { it.offset })
            .isEqualTo(resultWithout.visibleItems.map { it.offset })
    }

    @Test
    fun firstLayoutItemProvider_withReverseLayout_resolvesCorrectOffsets() {
        val itemSize = 40
        val items = List(10) { "item_$it" } // 10 items to prevent fitsScreen/overscroll pinning
        val targetIndex = 5
        val targetOffset = 30
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "item_$targetIndex",
                index = targetIndex,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = targetOffset,
            )
        }
        val strategyWithProvider =
            measurementStrategy(reverseLayout = true, firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                anchorItemIndex = targetIndex,
                anchorItemScrollOffset = 0,
                reverseLayout = true, // Pass to helper to fix the internal item mismatch!
            )

        val targetItem = result.visibleItems.first { it.key == "item_$targetIndex" }
        assertThat(targetItem.offset).isEqualTo(targetOffset)
    }

    @Test
    fun firstLayoutItemProvider_outOfBoundsIndex_coercesIndexToLastIndex() {
        val itemSize = 60
        val items = listOf("A", "B", "C")
        // Custom provider returns index = 5 (which is out of bounds for list size 3)
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = null,
                index = 5,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                anchorItemIndex = 1,
                anchorItemScrollOffset = 0,
            )

        // Verifies index 5 is coerced to index 2 ("C")
        assertThat(result.anchorItemIndex).isEqualTo(2)
        val itemC = result.visibleItems.first { it.key == "C" }
        assertThat(itemC.offset).isEqualTo(40)
    }

    @Test
    fun firstLayoutItemProvider_outOfBoundsIndex_coercesIndexToZero() {
        val itemSize = 60
        val items = listOf("A", "B", "C")
        // Custom provider returns index = -5 (which is out of bounds for list size 3)
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = null,
                index = -5,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 20,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                anchorItemIndex = 1,
                anchorItemScrollOffset = 0,
            )

        // Verifies index -5 is coerced to index 0 ("A")
        assertThat(result.anchorItemIndex).isEqualTo(0)
        val itemA = result.visibleItems.first { it.key == "A" }
        assertThat(itemA.offset).isEqualTo(0)
    }

    @Test
    fun firstLayoutItemProvider_extremeOffScreenOffsetTop_doesNotThrowAndRecoversLayout() {
        val itemSize = screenHeight / 4 // 25px
        val items = listOf("A", "B", "C") // Total height 75px
        // B (index 1) is anchored at 10_000 (completely off-screen bottom)
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "B",
                index = 1,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 10_000,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                anchorItemIndex = 1,
                anchorItemScrollOffset = 0,
            )

        // Verify that the layout was recovered and the items are placed on-screen.
        assertThat(result.visibleItems).isNotEmpty()
        assertThat(result.visibleItems.first().index).isEqualTo(0)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
    }

    @Test
    fun firstLayoutItemProvider_extremeOffScreenOffsetBottom_doesNotThrowAndRecoversLayout() {
        val itemSize = screenHeight / 4 // 25px
        val items = listOf("A", "B", "C") // Total height 75px
        // B (index 1) is bottom-anchored at -10_000 (completely off-screen top)
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "B",
                index = 1,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = -10_000,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)

        val result =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                anchorItemIndex = 1,
                anchorItemScrollOffset = 0,
            )

        // Verify recovery
        assertThat(result.visibleItems).isNotEmpty()
        assertThat(result.visibleItems.first().index).isEqualTo(0)
        assertThat(result.visibleItems.first().offset).isEqualTo(0)
    }

    @Test
    fun firstLayoutItemProvider_scaledItemReturnedDuringScroll_appliesScrollToAnchorItem() {
        val itemSize = 20
        val spacing = 0
        val items = listOf("0", "1", "2", "3", "4", "5")
        // Custom provider always returns index 0 at its previous offset (-10)
        val customProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "0",
                index = 0,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = -10,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = customProvider)
        // Custom measured item provider that scales only index 0
        val customMeasuredItemProvider =
            MeasuredItemProvider { index, offset, measurementDirection, progressProvider ->
                val transformedHeight: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? =
                    if (index == 0) {
                        { height, progress ->
                            if (progress.isSpecified) {
                                if (progress.topOffsetFraction <= -0.08f) {
                                    15 // Scaled to 15px (instead of 10px)
                                } else {
                                    height // 20px (unscaled)
                                }
                            } else {
                                height
                            }
                        }
                    } else {
                        null
                    }
                TransformingLazyColumnMeasuredItem(
                    index = index,
                    offset = offset,
                    placeable =
                        EmptyPlaceable(
                            width = screenWidth,
                            height = itemSize,
                            transformedHeight = transformedHeight,
                            minimumTopContentPadding = null,
                            minimumBottomContentPadding = null,
                        ),
                    containerConstraints = containerConstraints,
                    spacing = spacing,
                    leftPadding = 0,
                    rightPadding = 0,
                    measureScrollProgress = progressProvider(itemSize),
                    measurementDirection = measurementDirection,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    layoutDirection = LayoutDirection.Ltr,
                    key = items[index],
                    contentType = null,
                    reverseLayout = false,
                )
            }

        val result =
            strategyWithProvider.measure(
                itemsCount = items.size,
                measuredItemProvider = customMeasuredItemProvider,
                keyIndexMap =
                    object : LazyLayoutKeyIndexMap {
                        override fun getIndex(key: Any): Int = items.indexOf(key)

                        override fun getKey(index: Int): Any? = items[index]
                    },
                verticalArrangement = Arrangement.Top,
                containerConstraints = containerConstraints,
                anchorItemKey = "2",
                anchorItemIndex = 2,
                anchorItemScrollOffset = 0,
                lastMeasuredAnchorItemHeight = 20,
                scrollToBeConsumed = 10f, // Scroll by 10px
                coroutineScope = CoroutineScope(EmptyCoroutineContext),
                density = density,
                pinnedItems = emptyIntList(),
                layout = { width, height, _ ->
                    object : MeasureResult {
                        override val width = width
                        override val height = height
                        override val alignmentLines
                            get() = TODO("Not yet implemented")

                        override fun placeChildren() {}
                    }
                },
            )

        // Verify that the scroll delta of 10px was applied to the center item (which resolves to
        // index 3 covering the center 50px, moving from 45px to 55px).
        // Item 2 moves from 25px to 35px (delta 10px).
        // Item 1 moves from 5px to 15px (delta 10px).
        // Item 0 moves from -10px to -5px (delta 5px, as it expands from 15px to 20px).
        val item2 = result.visibleItems.first { it.index == 2 }
        assertThat(item2.offset).isEqualTo(35)
        val item1 = result.visibleItems.first { it.index == 1 }
        val item0 = result.visibleItems.first { it.index == 0 }
        assertThat(item1.offset).isEqualTo(15)
        assertThat(item0.offset).isEqualTo(-5)
    }

    @Test
    fun pinnedItems_includesExtraItemsBefore() {
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50, 50, 50),
                anchorItemIndex = 2, // Visible item index 2 in center
                pinnedItems = intListOf(0, 1),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        // Index 0 should be measured as extra items before (Index 1 is already visible)
        assertThat(measuredItemOffsets).containsKey(0)
        assertThat(measuredItemOffsets).containsKey(1) // Measured as visible
        assertThat(result.visibleItems.map { it.index }).contains(1)
        assertThat(result.visibleItems.map { it.index }).doesNotContain(0)

        // Check positioning: extra items should be placed above visible items
        val firstVisibleItem = result.visibleItems.first() // This should be Item 1
        val item0 = measuredItemOffsets[0]!!

        // itemSpacing is 8 (hardcoded in test helper)
        // firstVisibleItem is Item 1. Its offset is -33.
        // item0 (extra) is placed above Item 1.
        // Its BOTTOM should be firstVisibleItem.offset - 8
        assertThat(item0).isEqualTo(firstVisibleItem.offset - 8)
    }

    @Test
    fun pinnedItems_multipleExtraBefore_maintainsAscendingIndexOrder() {
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50, 50, 50, 50),
                anchorItemIndex = 4, // Item 4 is in center, items 0 and 1 are extra items before
                pinnedItems = intListOf(0, 1),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            )

        // positionedItems (which includes extra pinned items) must have indices in ascending order
        val indices = result.positionedItems.map { it.index }
        assertThat(indices).isEqualTo(indices.sorted())
    }

    @Test
    fun pinnedItems_includesExtraItemsAfter() {
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50, 50, 50),
                anchorItemIndex = 1, // Visible item index 1 in center
                pinnedItems = intListOf(2, 3),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        // Index 3 should be measured as extra items after (Index 2 is already visible)
        assertThat(measuredItemOffsets).containsKey(3)
        assertThat(measuredItemOffsets).containsKey(2) // Measured as visible
        assertThat(result.visibleItems.map { it.index }).contains(2)
        assertThat(result.visibleItems.map { it.index }).doesNotContain(3)

        // Check positioning: extra items should be placed below visible items
        val lastVisibleItem = result.visibleItems.last() // This should be Item 2
        val item3 = measuredItemOffsets[3]!!

        // itemSpacing is 8
        // lastVisibleItem is Item 2.
        // item3 (extra) is placed below Item 2.
        // Its TOP should be lastVisibleItem.offset + lastVisibleItem.transformedHeight + 8
        assertThat(item3).isEqualTo(lastVisibleItem.offset + lastVisibleItem.transformedHeight + 8)
    }

    @Test
    fun pinnedItems_mixedBeforeAndAfter() {
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50, 50, 50, 50),
                anchorItemIndex = 2, // Visible item index 2
                pinnedItems = intListOf(0, 4),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        assertThat(measuredItemOffsets).containsKey(0)
        assertThat(measuredItemOffsets).containsKey(4)
        assertThat(result.visibleItems.map { it.index }).doesNotContain(0)
        assertThat(result.visibleItems.map { it.index }).doesNotContain(4)

        val firstVisible = result.visibleItems.first()
        val lastVisible = result.visibleItems.last()

        assertThat(measuredItemOffsets[0]).isEqualTo(firstVisible.offset - 8)
        assertThat(measuredItemOffsets[4])
            .isEqualTo(lastVisible.offset + lastVisible.transformedHeight + 8)
    }

    @Test
    fun pinnedItems_alreadyVisible_notDuplicatedInExtra() {
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50, 50),
                anchorItemIndex = 1, // All items likely visible
                pinnedItems = intListOf(1),
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        // Index 1 is visible
        assertThat(result.visibleItems.map { it.index }).contains(1)
        // Index 1 is measured (as visible item/anchor)
        assertThat(measuredItemOffsets).containsKey(1)
    }

    @Test
    fun pinnedItems_reverseLayout_correctDirectionsAndProgress() {
        val measuredItems = mutableListOf<TransformingLazyColumnMeasuredItem>()
        val customMeasuredItemProvider =
            MeasuredItemProvider { index, offset, measurementDirection, progressProvider ->
                val item =
                    TransformingLazyColumnMeasuredItem(
                        index = index,
                        offset = offset,
                        placeable =
                            EmptyPlaceable(
                                width = screenWidth,
                                height = 50,
                                transformedHeight = null,
                                minimumTopContentPadding = null,
                                minimumBottomContentPadding = null,
                            ),
                        containerConstraints = containerConstraints,
                        spacing = 8,
                        leftPadding = 0,
                        rightPadding = 0,
                        measureScrollProgress = progressProvider(50),
                        measurementDirection = measurementDirection,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        layoutDirection = LayoutDirection.Ltr,
                        key = index.toString(),
                        contentType = null,
                        reverseLayout = true,
                    )
                measuredItems.add(item)
                item
            }

        val reverseStrategy = measurementStrategy(reverseLayout = true)
        reverseStrategy.measure(
            itemsCount = 4,
            measuredItemProvider = customMeasuredItemProvider,
            keyIndexMap =
                object : LazyLayoutKeyIndexMap {
                    override fun getIndex(key: Any): Int = key.toString().toInt()

                    override fun getKey(index: Int): Any? = index.toString()
                },
            verticalArrangement = Arrangement.spacedBy(8.dp),
            containerConstraints = containerConstraints,
            anchorItemKey = "2",
            anchorItemIndex = 2,
            anchorItemScrollOffset = -40, // Shift down to make items 0 and 3 invisible
            lastMeasuredAnchorItemHeight = 50,
            scrollToBeConsumed = 0f,
            coroutineScope = CoroutineScope(EmptyCoroutineContext),
            density = density,
            pinnedItems = intListOf(0, 3), // 0 is before, 3 is after
            layout = { width, height, _ ->
                object : MeasureResult {
                    override val width = width
                    override val height = height
                    override val alignmentLines
                        get() = TODO("Not yet implemented")

                    override fun placeChildren() {}
                }
            },
        )

        // Find the measured extra items
        val item0 = measuredItems.first { it.index == 0 }
        val item3 = measuredItems.first { it.index == 3 }

        // Since PinnableContainer logic does not consider reverseLayout (visual offset is resolved
        // on placement), extraBefore items are measured UPWARD and extraAfter items DOWNWARD.
        assertThat(item0.measurementDirection).isEqualTo(MeasurementDirection.UPWARD)
        assertThat(item3.measurementDirection).isEqualTo(MeasurementDirection.DOWNWARD)
    }

    @Test
    fun pinnedItems_emptyVisibleItems_beforePaddingLargerThanScreenHeight() {
        val strategyWithLargeBeforePadding =
            measurementStrategy(contentPadding = PaddingValues(top = 150.dp))
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategyWithLargeBeforePadding.measure(
                itemHeights = listOf(50),
                anchorItemIndex = 0,
                pinnedItems = intListOf(0),
                // Since anchor is at 0, strategy centers it (~25px). We need to push
                // it down by 125px so it settles at 150px (offscreen topPadding boundary).
                anchorItemScrollOffset = -125,
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        // No items should be visible
        assertThat(result.visibleItems).isEmpty()

        // Pinned item-0 should be measured (placed)
        assertThat(measuredItemOffsets).containsKey(0)
        // Since it is extraItemsAfter (index 0 > -1), it starts at topOffset = maxHeight = 100
        assertThat(measuredItemOffsets[0]).isEqualTo(100)
    }

    @Test
    fun pinnedItems_emptyVisibleItems_afterPaddingLargerThanScreenHeight() {
        val strategyWithLargeAfterPadding =
            measurementStrategy(contentPadding = PaddingValues(bottom = 150.dp))
        val measuredItemOffsets = mutableMapOf<Int, Int>()

        // We set anchorItemScrollOffset to align at bottom
        val result =
            strategyWithLargeAfterPadding.measure(
                itemHeights = listOf(50),
                anchorItemIndex = 0,
                pinnedItems = intListOf(0),
                // scrolled to bottom, so it pushes item up by 150px
                anchorItemScrollOffset = 150,
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        assertThat(result.visibleItems).isEmpty()
        assertThat(measuredItemOffsets).containsKey(0)
        assertThat(measuredItemOffsets[0]).isEqualTo(0)
    }

    @Test
    fun pinnedItems_emptyVisibleItems_spacingLargerThanScreenHeight() {
        val measuredItemOffsets = mutableMapOf<Int, Int>()
        val result =
            strategy.measure(
                itemHeights = listOf(50, 50),
                anchorItemIndex = 1,
                pinnedItems = intListOf(0, 1),
                // verticalArrangement with spacing 150
                verticalArrangement = Arrangement.spacedBy(150.dp),
                // scrolled so that viewport is in the middle:
                // item 1 is at 100+ (offscreen bottom), item 0 is at <0 (offscreen top)
                anchorItemScrollOffset = -120, // push item 1 down
                onItemMeasured = { index, offset -> measuredItemOffsets[index] = offset },
            )

        assertThat(result.visibleItems).isEmpty()
        assertThat(measuredItemOffsets).containsKey(0)
        assertThat(measuredItemOffsets).containsKey(1)

        // item-0 (index 0) is extraItemsBefore (starts at bottomOffset = 0)
        assertThat(measuredItemOffsets[0]).isEqualTo(0)
        // item-1 (index 1) is extraItemsAfter (starts at topOffset = 100 -> offset = 100)
        assertThat(measuredItemOffsets[1]).isEqualTo(100)
    }

    @Test
    fun initialCenterAnchor_nonZeroScrollOffsetInTopTransitionArea_usesUnscaledOffsetAndStaysStable() {
        val itemHeights = listOf(25, 25, 25, 76, 25, 25, 25)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale = 0.6f + 0.4f * (progress.topOffsetFraction / 0.1f).coerceIn(0f, 1f)
                (height * scale).roundToInt()
            }

        for ((scrollOffset, expectedTransformedHeight) in listOf(7 to 61, 8 to 58)) {
            val expectedOffset = screenHeight / 2 - 76 / 2 - scrollOffset
            val pass1 =
                strategy.measure(
                    itemHeights = itemHeights,
                    transformedHeight = transformedHeight,
                    anchorItemIndex = 3,
                    anchorItemScrollOffset = scrollOffset,
                    lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
                )
            val pass1Item = pass1.visibleItems.first { it.index == 3 }
            assertWithMessage("scrollOffset=$scrollOffset").that(pass1.anchorItemIndex).isEqualTo(3)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass1.anchorItemScrollOffset)
                .isEqualTo(scrollOffset)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass1.lastMeasuredItemHeight)
                .isEqualTo(76)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass1Item.offset)
                .isEqualTo(expectedOffset)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass1Item.transformedHeight)
                .isEqualTo(expectedTransformedHeight)

            val pass2 =
                strategy.measure(
                    itemHeights = itemHeights,
                    transformedHeight = transformedHeight,
                    anchorItemKey = pass1.anchorItemKey,
                    anchorItemIndex = pass1.anchorItemIndex,
                    anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                    lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
                )
            val pass2Item = pass2.visibleItems.first { it.index == 3 }
            assertWithMessage("scrollOffset=$scrollOffset").that(pass2.anchorItemIndex).isEqualTo(3)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass2.anchorItemScrollOffset)
                .isEqualTo(scrollOffset)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass2Item.offset)
                .isEqualTo(pass1Item.offset)
            assertWithMessage("scrollOffset=$scrollOffset")
                .that(pass2Item.transformedHeight)
                .isEqualTo(pass1Item.transformedHeight)
        }
    }

    @Test
    fun initialCenterAnchor_negativeScrollOffsetInBottomTransitionArea_usesUnscaledOffsetAndStaysStable() {
        val itemHeights = listOf(25, 25, 25, 80, 25, 25, 25)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale =
                    1f - 0.5f * ((progress.bottomOffsetFraction - 0.8f) / 0.4f).coerceIn(0f, 1f)
                (height * scale).roundToInt()
            }

        val pass1 =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemIndex = 3,
                anchorItemScrollOffset = -5,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val pass1Item = pass1.visibleItems.first { it.index == 3 }
        assertThat(pass1.anchorItemIndex).isEqualTo(3)
        assertThat(pass1.anchorItemScrollOffset).isEqualTo(-5)
        assertThat(pass1.lastMeasuredItemHeight).isEqualTo(80)
        assertThat(pass1Item.offset).isEqualTo(15)
        assertThat(pass1Item.transformedHeight).isEqualTo(65)

        val pass2 =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = pass1.anchorItemKey,
                anchorItemIndex = pass1.anchorItemIndex,
                anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
            )
        val pass2Item = pass2.visibleItems.first { it.index == 3 }
        assertThat(pass2.anchorItemIndex).isEqualTo(3)
        assertThat(pass2.anchorItemScrollOffset).isEqualTo(-5)
        assertThat(pass2Item.offset).isEqualTo(pass1Item.offset)
        assertThat(pass2Item.transformedHeight).isEqualTo(pass1Item.transformedHeight)
    }

    @Test
    fun anchorItemScrollOffset_scrollingIntoTransitionArea_changesLinearlyAndRestoresAccurately() {
        val itemHeights = listOf(25, 25, 25, 76, 25, 25, 25)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale = 0.6f + 0.4f * (progress.topOffsetFraction / 0.1f).coerceIn(0f, 1f)
                (height * scale).roundToInt()
            }

        val initial =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemIndex = 3,
                anchorItemScrollOffset = 0,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val initialItem = initial.visibleItems.first { it.index == 3 }
        assertThat(initialItem.offset).isEqualTo(12)
        assertThat(initialItem.transformedHeight).isEqualTo(76)

        // Scroll forward by 7px into the top transition area; on the subsequent remeasure pass
        // transformedHeight shrinks from 76 to 61 while anchorItemScrollOffset remains linear at 7.
        val scrolled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = initial.anchorItemKey,
                anchorItemIndex = initial.anchorItemIndex,
                anchorItemScrollOffset = initial.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = initial.lastMeasuredItemHeight,
                scrollToBeConsumed = -7f,
            )
        val scrolledItem = scrolled.visibleItems.first { it.index == 3 }
        assertThat(scrolled.anchorItemIndex).isEqualTo(3)
        assertThat(scrolled.anchorItemScrollOffset).isEqualTo(7)
        assertThat(scrolledItem.offset).isEqualTo(5)

        val settled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = scrolled.anchorItemKey,
                anchorItemIndex = scrolled.anchorItemIndex,
                anchorItemScrollOffset = scrolled.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = scrolled.lastMeasuredItemHeight,
            )
        val settledItem = settled.visibleItems.first { it.index == 3 }
        assertThat(settled.anchorItemIndex).isEqualTo(3)
        assertThat(settled.anchorItemScrollOffset).isEqualTo(7)
        assertThat(settledItem.offset).isEqualTo(5)
        assertThat(settledItem.transformedHeight).isEqualTo(61)

        // Scroll forward another 2px while the anchor is already scaled (61px); offset should move
        // to 3 and anchorItemScrollOffset should advance linearly to 9 without drift.
        val scrolledAgain =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = settled.anchorItemKey,
                anchorItemIndex = settled.anchorItemIndex,
                anchorItemScrollOffset = settled.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = settled.lastMeasuredItemHeight,
                scrollToBeConsumed = -2f,
            )
        val scrolledAgainItem = scrolledAgain.visibleItems.first { it.index == 3 }
        assertThat(scrolledAgain.anchorItemIndex).isEqualTo(3)
        assertThat(scrolledAgain.anchorItemScrollOffset).isEqualTo(9)
        assertThat(scrolledAgainItem.offset).isEqualTo(3)

        val settledAgain =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = scrolledAgain.anchorItemKey,
                anchorItemIndex = scrolledAgain.anchorItemIndex,
                anchorItemScrollOffset = scrolledAgain.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = scrolledAgain.lastMeasuredItemHeight,
            )
        val settledAgainItem = settledAgain.visibleItems.first { it.index == 3 }
        assertThat(settledAgain.anchorItemIndex).isEqualTo(3)
        assertThat(settledAgain.anchorItemScrollOffset).isEqualTo(9)
        assertThat(settledAgainItem.offset).isEqualTo(3)
        assertThat(settledAgainItem.transformedHeight).isEqualTo(55)

        // Restoring from saved (anchorItemIndex, anchorItemScrollOffset) reproduces exact offset.
        val restored =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemIndex = settledAgain.anchorItemIndex,
                anchorItemScrollOffset = settledAgain.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val restoredItem = restored.visibleItems.first { it.index == 3 }
        assertThat(restoredItem.offset).isEqualTo(settledAgainItem.offset)
        assertThat(restoredItem.transformedHeight).isEqualTo(settledAgainItem.transformedHeight)
    }

    @Test
    fun initialCenterAnchor_oddHeightItem_placesAtExactOffsetAndStaysStable() {
        val itemHeights = listOf(25, 25, 51, 25, 25)

        val pass1 =
            strategy.measure(
                itemHeights = itemHeights,
                anchorItemIndex = 2,
                anchorItemScrollOffset = 5,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val pass1Item = pass1.visibleItems.first { it.index == 2 }
        assertThat(pass1.anchorItemIndex).isEqualTo(2)
        assertThat(pass1.anchorItemScrollOffset).isEqualTo(5)
        assertThat(pass1Item.offset).isEqualTo(20)
        assertThat(pass1Item.transformedHeight).isEqualTo(51)

        val pass2 =
            strategy.measure(
                itemHeights = itemHeights,
                anchorItemKey = pass1.anchorItemKey,
                anchorItemIndex = pass1.anchorItemIndex,
                anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
            )
        val pass2Item = pass2.visibleItems.first { it.index == 2 }
        assertThat(pass2.anchorItemIndex).isEqualTo(2)
        assertThat(pass2.anchorItemScrollOffset).isEqualTo(5)
        assertThat(pass2Item.offset).isEqualTo(pass1Item.offset)
        assertThat(pass2Item.transformedHeight).isEqualTo(pass1Item.transformedHeight)
    }

    @Test
    fun initialCenterAnchor_expandingTransformation_usesUnscaledOffsetAndStaysStable() {
        val itemHeights = listOf(25, 25, 25, 50, 25, 25, 25)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale = 1f + 0.4f * (1f - (progress.topOffsetFraction / 0.5f).coerceIn(0f, 1f))
                (height * scale).roundToInt()
            }

        val pass1 =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemIndex = 3,
                anchorItemScrollOffset = 0,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val pass1Item = pass1.visibleItems.first { it.index == 3 }
        assertThat(pass1.anchorItemIndex).isEqualTo(3)
        assertThat(pass1.anchorItemScrollOffset).isEqualTo(0)
        assertThat(pass1.lastMeasuredItemHeight).isEqualTo(50)
        assertThat(pass1Item.offset).isEqualTo(25)
        assertThat(pass1Item.transformedHeight).isEqualTo(60)

        val pass2 =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                anchorItemKey = pass1.anchorItemKey,
                anchorItemIndex = pass1.anchorItemIndex,
                anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
            )
        val pass2Item = pass2.visibleItems.first { it.index == 3 }
        assertThat(pass2.anchorItemIndex).isEqualTo(3)
        assertThat(pass2.anchorItemScrollOffset).isEqualTo(0)
        assertThat(pass2Item.offset).isEqualTo(pass1Item.offset)
        assertThat(pass2Item.transformedHeight).isEqualTo(pass1Item.transformedHeight)
    }

    @Test
    fun scaledAnchor_dynamicMeasuredHeightChange_preservesTopOffset() {
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale = 0.6f + 0.4f * (progress.topOffsetFraction / 0.1f).coerceIn(0f, 1f)
                (height * scale).roundToInt()
            }

        val pass1 =
            strategy.measure(
                itemHeights = listOf(25, 25, 25, 76, 25, 25, 25),
                transformedHeight = transformedHeight,
                anchorItemIndex = 3,
                anchorItemScrollOffset = 7,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val pass1Item = pass1.visibleItems.first { it.index == 3 }
        assertThat(pass1Item.offset).isEqualTo(5)
        assertThat(pass1Item.transformedHeight).isEqualTo(61)
        assertThat(pass1.lastMeasuredItemHeight).isEqualTo(76)

        // Anchor measuredHeight grows from 76 to 90; top offset stays pinned at 5 while
        // anchorItemScrollOffset and lastMeasuredItemHeight update to the new measuredHeight.
        val pass2 =
            strategy.measure(
                itemHeights = listOf(25, 25, 25, 90, 25, 25, 25),
                transformedHeight = transformedHeight,
                anchorItemKey = pass1.anchorItemKey,
                anchorItemIndex = pass1.anchorItemIndex,
                anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
            )
        val pass2Item = pass2.visibleItems.first { it.index == 3 }
        assertThat(pass2.anchorItemIndex).isEqualTo(3)
        assertThat(pass2Item.offset).isEqualTo(5)
        assertThat(pass2Item.transformedHeight).isEqualTo(72)
        assertThat(pass2.anchorItemScrollOffset).isEqualTo(screenHeight / 2 - 90 / 2 - 5)
        assertThat(pass2.lastMeasuredItemHeight).isEqualTo(90)
    }

    @Test
    fun zeroHeightAnchor_expandsOnRemeasure_preservesTopOffset() {
        val spacing = Arrangement.spacedBy(12.dp)
        val pass1 =
            strategy.measure(
                itemHeights = listOf(40, 40, 0, 40, 40),
                verticalArrangement = spacing,
                anchorItemIndex = 2,
                anchorItemScrollOffset = 4,
                lastMeasuredAnchorItemHeight = Int.MIN_VALUE,
            )
        val pass1Item = pass1.visibleItems.first { it.index == 2 }
        assertThat(pass1.anchorItemIndex).isEqualTo(2)
        assertThat(pass1.anchorItemScrollOffset).isEqualTo(4)
        assertThat(pass1.lastMeasuredItemHeight).isEqualTo(0)
        assertThat(pass1Item.offset).isEqualTo(46)

        // Expanding from 0 to 40 must reuse lastMeasuredAnchorItemHeight == 0 (not treat 0 as
        // unmeasured), preserving the top offset at 46 instead of jumping upward by 20px.
        val pass2 =
            strategy.measure(
                itemHeights = listOf(40, 40, 40, 40, 40),
                verticalArrangement = spacing,
                anchorItemKey = pass1.anchorItemKey,
                anchorItemIndex = pass1.anchorItemIndex,
                anchorItemScrollOffset = pass1.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = pass1.lastMeasuredItemHeight,
            )
        val pass2Item = pass2.visibleItems.first { it.index == 2 }
        assertThat(pass2.anchorItemIndex).isEqualTo(2)
        assertThat(pass2Item.offset).isEqualTo(46)
        assertThat(pass2.anchorItemScrollOffset).isEqualTo(screenHeight / 2 - 40 / 2 - 46)
        assertThat(pass2.lastMeasuredItemHeight).isEqualTo(40)
    }

    @Test
    fun zeroHeightAnchor_deletedWithPositiveScrollOffset_coercesReplacementOffsetToNonNegative() {
        // Simulates deleting a measuredHeight == 0 anchor whose scrollOffset = 60 gave top
        // offset = 50 - 0/2 - 60 = -10. Because lastMeasuredAnchorItemHeight == 0 is treated as
        // measured, the replacement item inherits offset.coerceAtLeast(0) == 0.
        val result =
            strategy.measure(
                itemHeights = listOf(25, 25, 40, 40, 40),
                keys = listOf("a", "b", "c", "d", "e"),
                anchorItemKey = "deleted",
                anchorItemIndex = 2,
                anchorItemScrollOffset = 60,
                lastMeasuredAnchorItemHeight = 0,
            )
        val replacementItem = result.visibleItems.first { it.index == 2 }
        assertThat(replacementItem.offset).isEqualTo(0)
    }

    @Test
    fun scrollProgress_upwardAndDownwardHemispheres_matchAnchorDirectionContract() {
        val spacing = 4.dp
        val spacingPx = with(density) { spacing.roundToPx() }
        val itemHeights = List(5) { 30 }
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val center = (progress.topOffsetFraction + progress.bottomOffsetFraction) / 2f
                val scale = (1f - abs(center - 0.5f)).coerceIn(0.4f, 1f)
                (measuredHeight * scale).roundToInt()
            }

        val result =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(spacing),
                anchorItemIndex = 2,
            )

        assertThat(result.visibleItems.map { it.index }).isEqualTo(listOf(0, 1, 2, 3, 4))
        result.assertContiguousVisibleItems(spacingPx)
        for (i in result.visibleItems.indices) {
            val item = result.visibleItems[i]
            val progressSpan =
                item.scrollProgress.bottomOffsetFraction - item.scrollProgress.topOffsetFraction
            assertThat(progressSpan)
                .isWithin(0.001f)
                .of(item.measuredHeight / screenHeight.toFloat())
            if (item.index != 2) {
                assertThat(item.transformedHeight).isLessThan(item.measuredHeight)
            }
            if (item.index < 2) {
                val nextItem = result.visibleItems[i + 1]
                assertThat(item.scrollProgress.bottomOffsetFraction)
                    .isWithin(0.001f)
                    .of((nextItem.offset - spacingPx) / screenHeight.toFloat())
            } else if (item.index > 2) {
                val prevItem = result.visibleItems[i - 1]
                assertThat(item.scrollProgress.topOffsetFraction)
                    .isWithin(0.001f)
                    .of(
                        (prevItem.offset + prevItem.transformedHeight + spacingPx) /
                            screenHeight.toFloat()
                    )
            } else {
                assertThat(item.scrollProgress.topOffsetFraction)
                    .isWithin(0.001f)
                    .of(item.offset / screenHeight.toFloat())
            }
        }
        result.checkLayoutIsCorrect()
    }

    @Test
    fun fixedTopOffsetSolver_steepNonLinearTransformationInTopHalf_convergesWithoutOverlap() {
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 2,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 10,
            )
        }
        val strategyWithProvider =
            measurementStrategy(
                contentPadding = PaddingValues(),
                firstLayoutItemProvider = provider,
            )
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val t = (progress.bottomOffsetFraction / 0.5f).coerceIn(0f, 1f)
                val scale = 0.3f + 0.7f * t * t
                (measuredHeight * scale).roundToInt()
            }

        val result =
            strategyWithProvider.measure(
                itemHeights = List(10) { 30 },
                transformedHeight = transformedHeight,
            )

        assertThat(result.canScrollBackward).isTrue()
        assertThat(result.canScrollForward).isTrue()
        val item2 = result.visibleItems.first { it.index == 2 }
        assertThat(item2.transformedHeight).isLessThan(item2.measuredHeight)
        assertThat(abs(item2.offset - 10)).isAtMost(1)
        result.assertContiguousVisibleItems()
        result.checkLayoutIsCorrect()
    }

    @Test
    fun fixedBottomOffsetSolver_steepNonLinearTransformationInBottomHalf_convergesWithoutOverlap() {
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 7,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = screenHeight - 10,
            )
        }
        val strategyWithProvider =
            measurementStrategy(
                contentPadding = PaddingValues(),
                firstLayoutItemProvider = provider,
            )
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val t = ((1f - progress.topOffsetFraction) / 0.5f).coerceIn(0f, 1f)
                val scale = 0.3f + 0.7f * t * t
                (measuredHeight * scale).roundToInt()
            }

        val result =
            strategyWithProvider.measure(
                itemHeights = List(10) { 30 },
                transformedHeight = transformedHeight,
            )

        assertThat(result.canScrollBackward).isTrue()
        assertThat(result.canScrollForward).isTrue()
        val item7 = result.visibleItems.first { it.index == 7 }
        assertThat(item7.transformedHeight).isLessThan(item7.measuredHeight)
        assertThat(abs(item7.offset + item7.transformedHeight - (screenHeight - 10))).isAtMost(1)
        result.assertContiguousVisibleItems()
        result.checkLayoutIsCorrect()
    }

    @Test
    fun extremeForwardFling_withTransformedHeights_pinsToEndWithoutLosingItems() {
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val center = (progress.topOffsetFraction + progress.bottomOffsetFraction) / 2f
                val scale = (1f - abs(center - 0.5f) * 0.8f).coerceIn(0.4f, 1f)
                (measuredHeight * scale).roundToInt().coerceAtLeast(1)
            }

        val result =
            strategy.measure(
                itemHeights = List(10) { 30 },
                transformedHeight = transformedHeight,
                anchorItemIndex = 0,
                scrollToBeConsumed = -5000f,
            )

        assertThat(result.canScrollForward).isFalse()
        assertThat(result.canScrollBackward).isTrue()
        assertThat(result.visibleItems.first().offset).isAtMost(0)
        val lastItem = result.visibleItems.last()
        assertThat(lastItem.index).isEqualTo(9)
        assertThat(abs(lastItem.offset + lastItem.transformedHeight - screenHeight)).isAtMost(1)
        result.assertContiguousVisibleItems()
        result.checkLayoutIsCorrect()
    }

    @Test
    fun extremeBackwardFling_withTransformedHeights_pinsToStartWithoutLosingItems() {
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val center = (progress.topOffsetFraction + progress.bottomOffsetFraction) / 2f
                val scale = (1f - abs(center - 0.5f) * 0.8f).coerceIn(0.4f, 1f)
                (measuredHeight * scale).roundToInt().coerceAtLeast(1)
            }

        val result =
            strategy.measure(
                itemHeights = List(10) { 30 },
                transformedHeight = transformedHeight,
                anchorItemIndex = 9,
                scrollToBeConsumed = 5000f,
            )

        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.canScrollForward).isTrue()
        val firstItem = result.visibleItems.first()
        assertThat(firstItem.index).isEqualTo(0)
        assertThat(abs(firstItem.offset)).isAtMost(1)
        assertThat(result.visibleItems.last().let { it.offset + it.transformedHeight })
            .isAtLeast(screenHeight)
        result.assertContiguousVisibleItems()
        result.checkLayoutIsCorrect()
    }

    @Test
    fun fitsScreen_supportedArrangements_standardAndReverseLayout() {
        val itemHeights = listOf(20, 20)
        val cases =
            listOf(
                Triple(Arrangement.Top, false, listOf(0, 20)),
                Triple(Arrangement.Top, true, listOf(60, 80)),
                Triple(Arrangement.spacedBy(4.dp, Alignment.Top), false, listOf(0, 24)),
                Triple(Arrangement.spacedBy(4.dp, Alignment.Top), true, listOf(56, 80)),
                Triple(Arrangement.Bottom, false, listOf(60, 80)),
                Triple(Arrangement.Bottom, true, listOf(0, 20)),
                Triple(Arrangement.spacedBy(4.dp, Alignment.Bottom), false, listOf(56, 80)),
                Triple(Arrangement.spacedBy(4.dp, Alignment.Bottom), true, listOf(0, 24)),
                Triple(Arrangement.Center, false, listOf(30, 50)),
                Triple(Arrangement.Center, true, listOf(30, 50)),
                Triple(
                    Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    false,
                    listOf(28, 52),
                ),
                Triple(
                    Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    true,
                    listOf(28, 52),
                ),
            )

        for (i in cases.indices) {
            val (arrangement, reverseLayout, expectedOffsets) = cases[i]
            val currentStrategy = measurementStrategy(reverseLayout = reverseLayout)

            val result =
                currentStrategy.measure(
                    itemHeights = itemHeights,
                    verticalArrangement = arrangement,
                    reverseLayout = reverseLayout,
                )

            val message = "case $i: arrangement=$arrangement reverseLayout=$reverseLayout"
            assertWithMessage(message)
                .that(result.visibleItems.map { it.offset })
                .isEqualTo(expectedOffsets)
            assertWithMessage(message).that(result.canScrollForward).isFalse()
            assertWithMessage(message).that(result.canScrollBackward).isFalse()
        }
    }

    @Test
    fun fitsScreen_customUnsupportedArrangement_fallsBackToTopToBottom() {
        val itemHeights = listOf(20, 20)
        val cases = listOf(false to listOf(0, 20), true to listOf(60, 80))

        for ((reverseLayout, expectedOffsets) in cases) {
            val currentStrategy = measurementStrategy(reverseLayout = reverseLayout)
            val result =
                currentStrategy.measure(
                    itemHeights = itemHeights,
                    verticalArrangement = Arrangement.SpaceBetween,
                    reverseLayout = reverseLayout,
                )

            val message = "reverseLayout=$reverseLayout"
            assertWithMessage(message)
                .that(result.visibleItems.map { it.offset })
                .isEqualTo(expectedOffsets)
            assertWithMessage(message).that(result.canScrollForward).isFalse()
            assertWithMessage(message).that(result.canScrollBackward).isFalse()
        }
    }

    @Test
    fun manyZeroHeightItems_terminatesAtOutlierLimitWithoutHanging() {
        val itemHeights = List(100) { 20 }
        val anchorIndex = 50
        val measuredIndices = mutableSetOf<Int>()

        val result =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = { _, _ -> 0 },
                verticalArrangement = Arrangement.Top,
                anchorItemKey = anchorIndex,
                anchorItemIndex = anchorIndex,
                onItemMeasured = { index, _ -> measuredIndices.add(index) },
            )

        assertThat(result.visibleItems).isNotEmpty()
        assertThat(result.visibleItems.first().index).isGreaterThan(0)
        assertThat(result.visibleItems.first().index).isLessThan(anchorIndex)
        assertThat(result.visibleItems.last().index).isGreaterThan(anchorIndex)
        assertThat(result.visibleItems.last().index).isLessThan(itemHeights.lastIndex)
        assertThat(measuredIndices).doesNotContain(0)
        assertThat(measuredIndices).doesNotContain(itemHeights.lastIndex)
    }

    @Test
    fun negativeSpacingExceedingItemHeight_terminatesCleanly() {
        val itemHeights = List(100) { 10 }
        val anchorIndex = 50
        val measuredIndices = mutableSetOf<Int>()

        val result =
            strategy.measure(
                itemHeights = itemHeights,
                verticalArrangement = Arrangement.spacedBy((-12).dp),
                anchorItemKey = anchorIndex,
                anchorItemIndex = anchorIndex,
                onItemMeasured = { index, _ -> measuredIndices.add(index) },
            )

        assertThat(result.visibleItems).isNotEmpty()
        assertThat(result.visibleItems.first().index).isGreaterThan(0)
        assertThat(result.visibleItems.first().index).isLessThan(anchorIndex)
        assertThat(result.visibleItems.last().index).isGreaterThan(anchorIndex)
        assertThat(result.visibleItems.last().index).isLessThan(itemHeights.lastIndex)
        assertThat(measuredIndices).doesNotContain(0)
        assertThat(measuredIndices).doesNotContain(itemHeights.lastIndex)
    }

    @Test
    fun layoutCorrectnessCheck_holdsAcrossScrollSequenceAndReverseLayout() {
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val center = (progress.topOffsetFraction + progress.bottomOffsetFraction) / 2f
                val scale = (1f - abs(center - 0.5f) * 0.6f).coerceIn(0.5f, 1f)
                (measuredHeight * scale).roundToInt().coerceAtLeast(1)
            }
        val itemHeights = List(10) { 30 }
        val minimumPaddings =
            List(10) { index ->
                if (index == 0 || index == 9) {
                    MinimumVerticalContentPadding(top = 18.dp, bottom = 14.dp)
                } else {
                    null
                }
            }
        val maxSteps = 50

        for (reverseLayout in listOf(false, true)) {
            val currentStrategy =
                measurementStrategy(
                    contentPadding = PaddingValues(vertical = 12.dp),
                    reverseLayout = reverseLayout,
                )

            var result =
                currentStrategy.measure(
                    itemHeights = itemHeights,
                    transformedHeight = transformedHeight,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    anchorItemIndex = 0,
                    reverseLayout = reverseLayout,
                    minimumVerticalContentPaddings = minimumPaddings,
                )
            result.checkLayoutIsCorrect()

            fun measureScrollStep(scrollToBeConsumed: Float) {
                result =
                    currentStrategy.measure(
                        itemHeights = itemHeights,
                        transformedHeight = transformedHeight,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        anchorItemKey = result.anchorItemKey,
                        anchorItemIndex = result.anchorItemIndex,
                        anchorItemScrollOffset = result.anchorItemScrollOffset,
                        lastMeasuredAnchorItemHeight = result.lastMeasuredItemHeight,
                        scrollToBeConsumed = scrollToBeConsumed,
                        reverseLayout = reverseLayout,
                        minimumVerticalContentPaddings = minimumPaddings,
                    )
                result.checkLayoutIsCorrect()
            }

            val message = "reverseLayout=$reverseLayout"
            var forwardSteps = 0
            while (result.canScrollForward && forwardSteps < maxSteps) {
                measureScrollStep(-15f)
                forwardSteps++
            }
            assertWithMessage(message).that(forwardSteps).isLessThan(maxSteps)
            repeat(2) { measureScrollStep(-15f) }
            assertWithMessage(message).that(result.canScrollForward).isFalse()
            assertWithMessage(message).that(result.canScrollBackward).isTrue()
            assertWithMessage(message)
                .that(result.visibleItems.last().index)
                .isEqualTo(itemHeights.lastIndex)

            var backwardSteps = 0
            while (result.canScrollBackward && backwardSteps < maxSteps) {
                measureScrollStep(15f)
                backwardSteps++
            }
            assertWithMessage(message).that(backwardSteps).isLessThan(maxSteps)
            repeat(2) { measureScrollStep(15f) }
            assertWithMessage(message).that(result.canScrollBackward).isFalse()
            assertWithMessage(message).that(result.canScrollForward).isTrue()
            assertWithMessage(message).that(result.visibleItems.first().index).isEqualTo(0)
        }
    }

    @Test
    fun midListScroll_withConstantTransformAcrossViewport_shiftsVisibleItemsByScrollDelta() {
        val itemHeights = List(9) { 30 }
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, _ ->
                (measuredHeight * 0.8f).roundToInt().coerceAtLeast(1)
            }

        val initial =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemIndex = 4,
            )
        val settled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemKey = initial.anchorItemKey,
                anchorItemIndex = initial.anchorItemIndex,
                anchorItemScrollOffset = initial.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = initial.lastMeasuredItemHeight,
            )
        val settledAnchor = settled.visibleItems.first { it.index == 4 }
        val settledOffsetsByIndex = settled.visibleItems.associate { it.index to it.offset }

        // Small mid-list scroll with a constant transform across the viewport shifts every visible
        // item by exactly the scroll delta while keeping transformedHeight unchanged.
        val scrolled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemKey = settled.anchorItemKey,
                anchorItemIndex = settled.anchorItemIndex,
                anchorItemScrollOffset = settled.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = settled.lastMeasuredItemHeight,
                scrollToBeConsumed = -2f,
            )

        assertThat(scrolled.anchorItemIndex).isEqualTo(4)
        val scrolledAnchor = scrolled.visibleItems.first { it.index == 4 }
        assertThat(scrolledAnchor.scrollProgress).isNotEqualTo(settledAnchor.scrollProgress)
        assertThat(scrolledAnchor.transformedHeight).isEqualTo(settledAnchor.transformedHeight)
        assertThat(scrolled.visibleItems.map { it.index })
            .isEqualTo(settled.visibleItems.map { it.index })
        for (item in scrolled.visibleItems) {
            assertWithMessage("item ${item.index} offset")
                .that(item.offset)
                .isEqualTo(settledOffsetsByIndex.getValue(item.index) - 2)
        }
        scrolled.assertContiguousVisibleItems()
        scrolled.checkLayoutIsCorrect()
    }

    @Test
    fun midListScroll_whenAnchorTransformedHeightChanges_recomputesNeighborsWithoutOverlap() {
        val itemHeights = List(11) { 60 }
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val scale = (0.6f + 0.4f * progress.topOffsetFraction).coerceIn(0.6f, 1f)
                (measuredHeight * scale).roundToInt().coerceAtLeast(1)
            }

        val initial =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemIndex = 5,
            )
        val settled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemKey = initial.anchorItemKey,
                anchorItemIndex = initial.anchorItemIndex,
                anchorItemScrollOffset = initial.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = initial.lastMeasuredItemHeight,
            )
        assertThat(settled.anchorItemIndex).isEqualTo(5)
        val anchorBefore = settled.visibleItems.first { it.index == settled.anchorItemIndex }
        val nextBefore = settled.visibleItems.first { it.index == 6 }

        val scrolled =
            strategy.measure(
                itemHeights = itemHeights,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                anchorItemKey = settled.anchorItemKey,
                anchorItemIndex = settled.anchorItemIndex,
                anchorItemScrollOffset = settled.anchorItemScrollOffset,
                lastMeasuredAnchorItemHeight = settled.lastMeasuredItemHeight,
                scrollToBeConsumed = -6f,
            )

        assertThat(scrolled.anchorItemIndex).isEqualTo(5)
        val anchorAfter = scrolled.visibleItems.first { it.index == scrolled.anchorItemIndex }
        assertThat(anchorAfter.transformedHeight).isNotEqualTo(anchorBefore.transformedHeight)
        // Neighbors must adjust to anchor 5's updated transformedHeight rather than shifting by
        // the raw scroll delta alone and leaving a gap or overlap.
        val nextAfter = scrolled.visibleItems.first { it.index == 6 }
        assertThat(nextAfter.offset).isEqualTo(anchorAfter.offset + anchorAfter.transformedHeight)
        assertThat(nextAfter.offset).isNotEqualTo(nextBefore.offset - 6)
        scrolled.assertContiguousVisibleItems()
        scrolled.checkLayoutIsCorrect()
    }

    @Test
    fun firstLayoutItemProvider_scaledItemAtItemEdgeEnd_pinsItemAtEndOffset() {
        val targetBottomOffset = screenHeight - 10
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 7,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = targetBottomOffset,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = provider)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { measuredHeight, progress ->
                val t = ((1f - progress.topOffsetFraction) / 0.5f).coerceIn(0f, 1f)
                val scale = 0.3f + 0.7f * t * t
                (measuredHeight * scale).roundToInt()
            }

        val result =
            strategyWithProvider.measure(
                itemHeights = List(10) { 30 },
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            )

        val item7 = result.visibleItems.first { it.index == 7 }
        assertThat(item7.transformedHeight).isLessThan(item7.measuredHeight)
        assertThat(abs(item7.offset + item7.transformedHeight - targetBottomOffset)).isAtMost(1)
        result.assertContiguousVisibleItems()
        result.checkLayoutIsCorrect()
    }

    @Test
    fun firstLayoutItemProvider_scaledItemAtItemEdgeEndWithScrollDelta_movesCenterItemLinearly() {
        val itemSize = 20
        val items = List(6) { "$it" }
        // Pin item 5's bottom to screenHeight + 10 (below the viewport) where it shrinks from 20px
        // to 15px, leaving unscaled item 2 covering the 50px viewport center.
        val provider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                key = "5",
                index = 5,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.End,
                offset = screenHeight + 10,
            )
        }
        val strategyWithProvider = measurementStrategy(firstLayoutItemProvider = provider)
        val transformedHeight: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                if (progress.isSpecified && progress.bottomOffsetFraction >= 1.08f) {
                    15
                } else {
                    height
                }
            }

        val baseline =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            )
        val scrolled =
            strategyWithProvider.measure(
                itemHeights = List(items.size) { itemSize },
                keys = items,
                transformedHeight = transformedHeight,
                verticalArrangement = Arrangement.spacedBy(0.dp),
                scrollToBeConsumed = -10f,
            )

        val baselineCenterItem = baseline.visibleItems.first { it.index == 2 }
        val scrolledCenterItem = scrolled.visibleItems.first { it.index == 2 }
        assertThat(baselineCenterItem.offset).isEqualTo(35)
        assertThat(scrolledCenterItem.offset).isEqualTo(baselineCenterItem.offset - 10)
        assertThat(scrolled.visibleItems.first { it.index == 3 }.offset)
            .isEqualTo(baseline.visibleItems.first { it.index == 3 }.offset - 10)

        val baselineBoundItem = baseline.visibleItems.first { it.index == 5 }
        val scrolledBoundItem = scrolled.visibleItems.first { it.index == 5 }
        assertThat(baselineBoundItem.transformedHeight).isEqualTo(15)
        assertThat(scrolledBoundItem.transformedHeight).isEqualTo(20)
        assertThat(scrolledBoundItem.offset).isEqualTo(baselineBoundItem.offset - 10)
        scrolled.assertContiguousVisibleItems()
        scrolled.checkLayoutIsCorrect()
    }

    @Test
    fun singleOverflowingTransformedItem_initialPin_staysScrollableAndPinnedToStart() {
        val asymmetricStrategy = measurementStrategy(PaddingValues(top = 10.dp, bottom = 35.dp))
        val result =
            asymmetricStrategy.measure(
                itemHeights = listOf(70),
                transformedHeight = { measuredHeight, progress ->
                    if (progress.topOffsetFraction >= 1f || progress.bottomOffsetFraction <= 0f) {
                        (measuredHeight * 0.7f).roundToInt()
                    } else {
                        measuredHeight
                    }
                },
                verticalArrangement = Arrangement.Center,
                anchorItemScrollOffset = OffsetToTriggerInitialPin,
            )

        assertThat(result.canScrollBackward).isFalse()
        assertThat(result.canScrollForward).isTrue()
        assertThat(result.visibleItems.single().offset).isEqualTo(10)
    }

    private fun TransformingLazyColumnMeasureResult.assertContiguousVisibleItems(
        spacingPx: Int = 0
    ) {
        for (i in 0 until visibleItems.size - 1) {
            val current = visibleItems[i]
            val next = visibleItems[i + 1]
            assertThat(next.index).isEqualTo(current.index + 1)
            assertThat(next.offset)
                .isEqualTo(current.offset + current.transformedHeight + spacingPx)
        }
    }

    private val mockGraphicContext =
        object : GraphicsContext {
            override fun createGraphicsLayer(): GraphicsLayer {
                TODO("Not yet implemented")
            }

            override fun releaseGraphicsLayer(layer: GraphicsLayer) {
                TODO("Not yet implemented")
            }
        }

    private val mockItemAnimator = LazyLayoutItemAnimator()

    private fun measurementStrategy(
        contentPadding: PaddingValues = PaddingValues(),
        reverseLayout: Boolean = false,
        firstLayoutItemProvider: TransformingLazyColumnFirstLayoutItemProvider? = null,
    ) =
        TransformingLazyColumnContentPaddingMeasurementStrategy(
            contentPadding,
            density = density,
            layoutDirection = LayoutDirection.Ltr,
            mockGraphicContext,
            mockItemAnimator,
            isScrollInProgress = { false },
            reverseLayout = reverseLayout,
            firstLayoutItemProvider = { firstLayoutItemProvider },
        )

    private val strategy = measurementStrategy(PaddingValues())

    private fun TransformingLazyColumnContentPaddingMeasurementStrategy.measure(
        itemHeights: List<Int>,
        keys: List<Any> = List(itemHeights.size) { it },
        transformedHeight: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? = null,
        verticalArrangement: Arrangement.Vertical = Arrangement.Top,
        anchorItemKey: Any = Any(),
        anchorItemIndex: Int = 0,
        anchorItemScrollOffset: Int = 0,
        lastMeasuredAnchorItemHeight: Int = Int.MIN_VALUE,
        scrollToBeConsumed: Float = 0f,
        reverseLayout: Boolean = false,
        minimumVerticalContentPaddings: List<MinimumVerticalContentPadding?>? = null,
        pinnedItems: IntList = emptyIntList(),
        onItemMeasured: ((Int, Int) -> Unit)? = null,
    ): TransformingLazyColumnMeasureResult =
        measure(
            itemsCount = itemHeights.size,
            measuredItemProvider =
                makeMeasuredItemProvider(
                    itemHeights,
                    keys,
                    transformedHeight,
                    reverseLayout,
                    minimumVerticalContentPaddings,
                    onItemMeasured,
                ),
            keyIndexMap =
                object : LazyLayoutKeyIndexMap {
                    override fun getIndex(key: Any): Int = keys.indexOf(key)

                    override fun getKey(index: Int): Any? = keys[index]
                },
            verticalArrangement = verticalArrangement,
            containerConstraints = containerConstraints,
            anchorItemKey = anchorItemKey,
            anchorItemIndex = anchorItemIndex,
            anchorItemScrollOffset = anchorItemScrollOffset,
            lastMeasuredAnchorItemHeight = lastMeasuredAnchorItemHeight,
            scrollToBeConsumed = scrollToBeConsumed,
            coroutineScope = CoroutineScope(EmptyCoroutineContext),
            density = density,
            pinnedItems = pinnedItems,
            layout = { width, height, _ ->
                object : MeasureResult {
                    override val width = width
                    override val height = height
                    override val alignmentLines
                        get() = TODO("Not yet implemented")

                    override fun placeChildren() {}
                }
            },
        )

    private fun makeMeasuredItemProvider(
        itemHeights: List<Int>,
        keys: List<Any>,
        transformedHeight: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? = null,
        reverseLayout: Boolean = false,
        minimumVerticalContentPaddings: List<MinimumVerticalContentPadding?>? = null,
        onItemMeasured: ((Int, Int) -> Unit)? = null,
    ) = MeasuredItemProvider { index, offset, measurementDirection, progressProvider ->
        onItemMeasured?.invoke(index, offset)
        val minimumVerticalContentPaddings = minimumVerticalContentPaddings?.getOrNull(index)
        TransformingLazyColumnMeasuredItem(
            index = index,
            offset = offset,
            placeable =
                EmptyPlaceable(
                    width = screenWidth,
                    height = itemHeights[index],
                    transformedHeight = transformedHeight,
                    minimumTopContentPadding = minimumVerticalContentPaddings?.top,
                    minimumBottomContentPadding = minimumVerticalContentPaddings?.bottom,
                ),
            containerConstraints = containerConstraints,
            spacing = 8,
            leftPadding = 0,
            rightPadding = 0,
            measureScrollProgress = progressProvider(itemHeights[index]),
            measurementDirection = measurementDirection,
            horizontalAlignment = Alignment.CenterHorizontally,
            layoutDirection = LayoutDirection.Ltr,
            key = keys[index],
            contentType = null,
            reverseLayout = reverseLayout,
        )
    }

    private data class MinimumVerticalContentPadding(val top: Dp, val bottom: Dp = top)
}
