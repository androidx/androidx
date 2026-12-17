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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class TransformingLazyColumnScrollTest {
    @get:Rule val rule = createComposeRule()

    private val lazyListTag = "LazyList"

    private val itemsCount = 20
    private lateinit var state: TransformingLazyColumnState

    private val itemSizePx = 100
    private var itemSizeDp = Dp.Unspecified

    private lateinit var scope: CoroutineScope

    @Before
    fun setup() {
        with(rule.density) { itemSizeDp = itemSizePx.toDp() }
    }

    private fun testScroll(
        initialAnchorItemIndex: Int = -1,
        initialAnchorItemScrollOffset: Int = 0,
        spacingPx: Int = 0,
        containerSizePx: Int = itemSizePx * 3,
        reverseLayout: Boolean = false,
        frameClock: MonotonicFrameClock = AutoTestFrameClock(),
        scrollBlock: suspend () -> Unit,
        assertBlock: () -> Unit,
    ) {
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = initialAnchorItemIndex,
                    initialAnchorItemScrollOffset = initialAnchorItemScrollOffset,
                )
            scope = rememberCoroutineScope()
            with(rule.density) {
                TestContent(spacingPx.toDp(), containerSizePx.toDp(), reverseLayout)
            }
        }
        runBlocking { withContext(Dispatchers.Main + frameClock) { scrollBlock() } }
        rule.runOnIdle { assertBlock() }
    }

    @Test
    fun setupWorks() =
        testScroll(scrollBlock = {}) {
            assertThat(state.anchorItemIndex).isEqualTo(1)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }

    @Test
    fun scrollToItem() =
        testScroll(scrollBlock = { state.scrollToItem(3) }) {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }

    @Test
    fun scrollToItemWithOffset() =
        testScroll(scrollBlock = { state.scrollToItem(3, 10) }) {
            assertThat(state.layoutInfo.visibleItems.firstOrNull()?.index).isEqualTo(2)
            val item3Offset = state.layoutInfo.visibleItems.first { it.index == 3 }.offset
            assertThat(item3Offset).isEqualTo(itemSizePx - 10)
        }

    @Test
    fun scrollToItemWithNegativeOffset() =
        testScroll(scrollBlock = { state.scrollToItem(3, -10) }) {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(-10)
        }

    @Test
    fun scrollToItemWithOffsetLargerThanAvailableSize() =
        testScroll(scrollBlock = { state.scrollToItem(itemsCount - 1, -10) }) {
            assertThat(state.anchorItemIndex).isEqualTo(itemsCount - 2) // last item fills the space
            assertThat(state.anchorItemScrollOffset).isEqualTo(0) // not 10
        }

    @Test
    fun scrollToItemWithIndexLargerThanItemsCount() =
        testScroll(scrollBlock = { state.scrollToItem(itemsCount + 2) }) {
            assertThat(state.anchorItemIndex).isEqualTo(itemsCount - 2) // last item fills the space
        }

    @Test
    fun scrollToItem_withTransformedHeightAndScrollOffset_usesUnscaledCenterAndStaysStable() {
        val containerSizePx = 300
        val viewportCenterPx = containerSizePx / 2
        val itemHeightPx = 160
        val targetIndex = 8
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state,
                    verticalArrangement = Arrangement.spacedBy(0.toDp()),
                ) {
                    items(itemsCount) {
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp()).transformedHeight {
                                    height,
                                    progress ->
                                    val centerFraction =
                                        (progress.topOffsetFraction +
                                            progress.bottomOffsetFraction) / 2f
                                    val edgeDist =
                                        (abs(centerFraction - 0.5f) - 0.05f).coerceAtLeast(0f)
                                    val scale = (1f - edgeDist * 2f).coerceIn(0.5f, 1f)
                                    (height * scale).roundToInt().coerceAtLeast(1)
                                }
                        )
                    }
                }
            }
        }

        for (scrollOffset in listOf(30, -30)) {
            val expectedOffset = viewportCenterPx - itemHeightPx / 2 - scrollOffset
            runBlocking(Dispatchers.Main) { state.scrollToItem(targetIndex, scrollOffset) }

            var settledTransformedHeight = 0
            rule.runOnIdle {
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.isScrollInProgress)
                    .isFalse()
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemIndex)
                    .isEqualTo(targetIndex)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemScrollOffset)
                    .isEqualTo(scrollOffset)
                val targetItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.offset)
                    .isEqualTo(expectedOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.transformedHeight)
                    .isLessThan(itemHeightPx)
                settledTransformedHeight = targetItem.transformedHeight
                checkNotNull(state.remeasurement).forceRemeasure()
            }

            rule.runOnIdle {
                val targetItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemIndex)
                    .isEqualTo(targetIndex)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemScrollOffset)
                    .isEqualTo(scrollOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.offset)
                    .isEqualTo(expectedOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.transformedHeight)
                    .isEqualTo(settledTransformedHeight)
            }
        }
    }

    @Test
    fun requestScrollToItem_withTransformedHeightAndScrollOffset_usesUnscaledCenterAndStaysStable() {
        val containerSizePx = 300
        val viewportCenterPx = containerSizePx / 2
        val itemHeightPx = 160
        val targetIndex = 8
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state,
                    verticalArrangement = Arrangement.spacedBy(0.toDp()),
                ) {
                    items(itemsCount) {
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp()).transformedHeight {
                                    height,
                                    progress ->
                                    val centerFraction =
                                        (progress.topOffsetFraction +
                                            progress.bottomOffsetFraction) / 2f
                                    val edgeDist =
                                        (abs(centerFraction - 0.5f) - 0.05f).coerceAtLeast(0f)
                                    val scale = (1f - edgeDist * 2f).coerceIn(0.5f, 1f)
                                    (height * scale).roundToInt().coerceAtLeast(1)
                                }
                        )
                    }
                }
            }
        }

        for (scrollOffset in listOf(30, -30)) {
            val expectedOffset = viewportCenterPx - itemHeightPx / 2 - scrollOffset
            rule.runOnIdle {
                state.requestScrollToItem(targetIndex, scrollOffset)
                checkNotNull(state.remeasurement).forceRemeasure()
            }

            var settledTransformedHeight = 0
            rule.runOnIdle {
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.isScrollInProgress)
                    .isFalse()
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemIndex)
                    .isEqualTo(targetIndex)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemScrollOffset)
                    .isEqualTo(scrollOffset)
                val targetItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.offset)
                    .isEqualTo(expectedOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.transformedHeight)
                    .isLessThan(itemHeightPx)
                settledTransformedHeight = targetItem.transformedHeight
                checkNotNull(state.remeasurement).forceRemeasure()
            }

            rule.runOnIdle {
                val targetItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemIndex)
                    .isEqualTo(targetIndex)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(state.anchorItemScrollOffset)
                    .isEqualTo(scrollOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.offset)
                    .isEqualTo(expectedOffset)
                assertWithMessage("scrollOffset=$scrollOffset")
                    .that(targetItem.transformedHeight)
                    .isEqualTo(settledTransformedHeight)
            }
        }
    }

    @Test
    fun animateScrollToItem_anchorItemWithOffset_scrollsInCorrectDirectionWithoutJump() {
        val recordedOffsets = mutableListOf<Int>()
        testScroll(
            initialAnchorItemIndex = 5,
            initialAnchorItemScrollOffset = 30,
            frameClock = AutoTestFrameClock { recordedOffsets.add(state.anchorItemScrollOffset) },
            scrollBlock = { state.animateScrollToItem(5, 0) },
        ) {
            assertThat(state.anchorItemIndex).isEqualTo(5)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            // The offset should move monotonically from 30 down toward 0 (never above 30),
            // and the last animation frame before snapToItem should already be within 1px of 0.
            assertThat(recordedOffsets.maxOrNull() ?: 0).isAtMost(30)
            assertThat(abs(recordedOffsets.last())).isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_withTransformedHeight_landsSmoothlyWithoutEndJump() {
        val containerSizePx = itemSizePx * 3
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(containerSizePx = containerSizePx)

        // Scroll forward to off-screen item 10 and record its visual center on each frame.
        val item10Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 10 }
                        ?.let { item10Centers.add(it.offset + it.transformedHeight / 2) }
                }
        ) {
            state.animateScrollToItem(10)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(10)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item10Centers).isInOrder(Comparator.reverseOrder<Int>())
            assertThat(abs(item10Centers.last() - viewportCenterPx)).isAtMost(1)
        }

        // Scroll backward to off-screen item 2 and record its visual center on each frame.
        val item2Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 2 }
                        ?.let { item2Centers.add(it.offset + it.transformedHeight / 2) }
                }
        ) {
            state.animateScrollToItem(2)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(2)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item2Centers).isInOrder()
            assertThat(abs(item2Centers.last() - viewportCenterPx)).isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_alreadyVisibleTransformedItemWithSpacing_landsSmoothly() {
        val containerSizePx = itemSizePx * 3
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 2,
            spacingPx = 12,
            containerSizePx = containerSizePx,
        )

        // Item 3 is already visible below anchor item 2; scroll forward to it.
        val item3Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 3 }
                        ?.let { item3Centers.add(it.offset + it.transformedHeight / 2) }
                }
        ) {
            state.animateScrollToItem(3)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item3Centers).isInOrder(Comparator.reverseOrder<Int>())
            assertThat(abs(item3Centers.last() - viewportCenterPx)).isAtMost(1)
        }

        // Item 2 is now visible above anchor item 3; scroll backward to it.
        val item2Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 2 }
                        ?.let { item2Centers.add(it.offset + it.transformedHeight / 2) }
                }
        ) {
            state.animateScrollToItem(2)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(2)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item2Centers).isInOrder()
            assertThat(abs(item2Centers.last() - viewportCenterPx)).isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_withScrollOffset_landsSmoothlyAtRequestedOffset() {
        val containerSizePx = itemSizePx * 3
        val viewportCenterPx = containerSizePx / 2
        val targetIndex = 8
        // Use an offset (-68px) that places the target item outside the flat center region (±60px)
        // so that the target item itself is transformed (transformedHeight < itemSizePx) at its
        // final destination.
        val targetScrollOffset = -68
        val expectedCenterPx = viewportCenterPx - targetScrollOffset
        setTransformedContent(containerSizePx = containerSizePx)

        val targetCenters = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == targetIndex }
                        ?.let { targetCenters.add(it.offset + it.measuredHeight / 2) }
                }
        ) {
            state.animateScrollToItem(targetIndex, targetScrollOffset)
        }

        rule.runOnIdle {
            assertThat(targetCenters).isInOrder(Comparator.reverseOrder<Int>())
            assertThat(abs(targetCenters.last() - expectedCenterPx)).isAtMost(1)

            val targetItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
            assertThat(targetItem.transformedHeight).isLessThan(itemSizePx)
            assertThat(targetItem.offset)
                .isEqualTo(viewportCenterPx - itemSizePx / 2 - targetScrollOffset)
        }
    }

    @Test
    fun animateScrollToItem_tallItemWithTopAndBottomScaling_landsSmoothlyWithoutEndJump() {
        val containerSizePx = 200
        val tallItemHeightPx = 150
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 5,
            itemHeightPx = tallItemHeightPx,
            containerSizePx = containerSizePx,
            flatCenterHalfFraction = 0.05f,
            scaleSlope = 1f,
        )

        // Scroll forward to already-visible tall item 6 while anchor item 5 shrinks in the top
        // transition area.
        val item6Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 6 }
                        ?.let {
                            item6Bounds.add(
                                ItemBounds(it.offset, it.transformedHeight, it.measuredHeight)
                            )
                        }
                }
        ) {
            state.animateScrollToItem(6)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(6)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item6Bounds.map { it.unscaledCenter })
                .isInOrder(Comparator.reverseOrder<Int>())
            val lastBeforeSnap = item6Bounds.last()
            val finalItem6 = state.layoutInfo.visibleItems.first { it.index == 6 }
            assertThat(abs(lastBeforeSnap.unscaledCenter - viewportCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem6.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem6.transformedHeight))
                .isAtMost(1)
        }

        // Scroll backward to already-visible tall item 5 while anchor item 6 shrinks in the bottom
        // transition area.
        val item5Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 5 }
                        ?.let {
                            item5Bounds.add(
                                ItemBounds(it.offset, it.transformedHeight, it.measuredHeight)
                            )
                        }
                }
        ) {
            state.animateScrollToItem(5)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(5)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item5Bounds.map { it.unscaledCenter }).isInOrder()
            val lastBeforeSnap = item5Bounds.last()
            val finalItem5 = state.layoutInfo.visibleItems.first { it.index == 5 }
            assertThat(abs(lastBeforeSnap.unscaledCenter - viewportCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem5.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem5.transformedHeight))
                .isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_skippedItemChangesHeightWhileScrolling_landsSmoothlyWithoutEndJump() {
        val containerSizePx = 300
        val viewportCenterPx = containerSizePx / 2
        val itemHeightPx = 80
        val shrinkingItemIndex = 6
        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = 5)
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(itemsCount) { index ->
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp())
                                    .then(
                                        if (index == shrinkingItemIndex) {
                                            Modifier.transformedHeight { height, progress ->
                                                val centerFraction =
                                                    (progress.topOffsetFraction +
                                                        progress.bottomOffsetFraction) / 2f
                                                val edgeDist = abs(centerFraction - 0.5f)
                                                val scale = (1f - edgeDist * 2f).coerceIn(0.5f, 1f)
                                                (height * scale).roundToInt().coerceAtLeast(1)
                                            }
                                        } else {
                                            Modifier
                                        }
                                    )
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val item7Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 7 }
                        ?.let {
                            item7Bounds.add(
                                ItemBounds(it.offset, it.transformedHeight, it.measuredHeight)
                            )
                        }
                }
        ) {
            state.animateScrollToItem(7)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(7)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item7Bounds.map { it.unscaledCenter })
                .isInOrder(Comparator.reverseOrder<Int>())
            val lastBeforeSnap = item7Bounds.last()
            val finalItem7 = state.layoutInfo.visibleItems.first { it.index == 7 }
            assertThat(abs(lastBeforeSnap.unscaledCenter - viewportCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem7.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem7.transformedHeight))
                .isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_reverseLayoutWithTransformedHeight_landsSmoothlyWithoutEndJump() {
        val containerSizePx = 200
        val tallItemHeightPx = 150
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 5,
            itemHeightPx = tallItemHeightPx,
            containerSizePx = containerSizePx,
            flatCenterHalfFraction = 0.05f,
            scaleSlope = 1f,
            reverseLayout = true,
        )

        val item6Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 6 }
                        ?.let {
                            item6Bounds.add(
                                ItemBounds(it.offset, it.transformedHeight, it.measuredHeight)
                            )
                        }
                }
        ) {
            state.animateScrollToItem(6)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(6)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(item6Bounds.map { it.unscaledCenter })
                .isInOrder(Comparator.reverseOrder<Int>())
            val lastBeforeSnap = item6Bounds.last()
            val finalItem6 = state.layoutInfo.visibleItems.first { it.index == 6 }
            assertThat(abs(lastBeforeSnap.unscaledCenter - viewportCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem6.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem6.transformedHeight))
                .isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_visibleItemAfterShrunkIntermediateWithOppositeSignScrollOffset_scrollsInCorrectDirection() {
        val itemHeightPx = 80
        val containerSizePx = itemHeightPx * 4
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 6,
            itemHeightPx = itemHeightPx,
            containerSizePx = containerSizePx,
            flatCenterHalfFraction = 0.15f,
            scaleSlope = 2f,
        )
        rule.waitForIdle()

        // Item 7 between anchor 6 and target 8 is shrunk, so item 8's actual offset is closer to
        // viewportCenterPx than approximateDistanceTo (using measuredHeight for item 7) predicts.
        // Pick a negative scrollOffset placing the desired unscaled center below item 8's current
        // unscaled center (requiring a backward scroll) while approximateDistanceTo is positive.
        val initialItem8Center = rule.runOnIdle {
            val item7 = state.layoutInfo.visibleItems.first { it.index == 7 }
            assertThat(item7.transformedHeight).isLessThan(itemHeightPx)
            val item8 = state.layoutInfo.visibleItems.first { it.index == 8 }
            item8.offset + item8.measuredHeight / 2
        }
        val expectedCenterPx = initialItem8Center + 8
        val targetScrollOffset = viewportCenterPx - expectedCenterPx

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    assertThat(
                            scope.approximateDistanceTo(
                                targetIndex = 8,
                                targetOffset = targetScrollOffset,
                            )
                        )
                        .isGreaterThan(0)
                    assertThat(
                            scope.visibleRemainingDistanceTo(
                                targetIndex = 8,
                                targetOffset = targetScrollOffset,
                            )
                        )
                        .isLessThan(0f)
                }
            }
        }

        val item8Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 8 }
                        ?.let {
                            item8Bounds.add(
                                ItemBounds(
                                    offset = it.offset,
                                    transformedHeight = it.transformedHeight,
                                    measuredHeight = it.measuredHeight,
                                )
                            )
                        }
                }
        ) {
            state.animateScrollToItem(8, targetScrollOffset)
        }

        rule.runOnIdle {
            assertThat(item8Bounds.map { it.unscaledCenter }).isInOrder()
            val lastBeforeSnap = item8Bounds.last()
            val finalItem8 = state.layoutInfo.visibleItems.first { it.index == 8 }
            // Last animation frame before snapToItem lands smoothly near the target without
            // jumping in unscaled center, top offset, or transformed height.
            assertThat(abs(lastBeforeSnap.unscaledCenter - expectedCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem8.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem8.transformedHeight))
                .isAtMost(1)
            // Final settled position after snapToItem.
            assertThat(finalItem8.offset)
                .isEqualTo(viewportCenterPx - itemHeightPx / 2 - targetScrollOffset)
        }
    }

    @Test
    fun animateScrollToItem_offScreenItemWithReversingScrollOffset_reversesImmediatelyAndExtrapolates() {
        val containerSizePx = 200
        val viewportCenterPx = containerSizePx / 2
        // Negative scrollOffset places the desired center below the viewport bottom
        // (viewportCenterPx - scrollOffset = 300 > containerSizePx + itemSizePx / 2 = 250),
        // guaranteeing that when the target first enters during the forward approach its
        // remaining distance is negative (reversing direction) and it scrolls back off-screen
        // during the seek phase.
        val reversingScrollOffset = -200
        setTransformedContent(
            initialAnchorItemIndex = 1,
            itemHeightPx = itemSizePx,
            containerSizePx = containerSizePx,
            // Off-screen extrapolation from the last known target position assumes that visible
            // items keep their height while the target is off-screen.
            scaleSlope = 0f,
        )

        var seekStarted = false
        val seekItem14Centers = mutableListOf<Int>()
        var lastFrameOffsets = emptyMap<Int, Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock(recordAbortedFrames = true) {
                    val visibleItems = state.layoutInfo.visibleItems
                    lastFrameOffsets = visibleItems.associate { it.index to it.offset }
                    // ItemFoundInScroll is thrown inside onFrame on the frame where item 15 first
                    // appears; recordAbortedFrames still records that frame, so the first sample is
                    // the frame where the target is found, under the fixed 16ms virtual clock.
                    if (!seekStarted && 15 in lastFrameOffsets) {
                        seekStarted = true
                    }
                    if (seekStarted) {
                        visibleItems
                            .firstOrNull { it.index == 14 }
                            ?.let { seekItem14Centers.add(it.offset + it.measuredHeight / 2) }
                    }
                }
        ) {
            state.animateScrollToItem(15, reversingScrollOffset)
        }

        rule.runOnIdle {
            assertThat(seekStarted).isTrue()
            assertThat(seekItem14Centers.size).isAtLeast(2)
            assertThat(seekItem14Centers).isInOrder()
            // Backward motion on the very next frame after the target is found confirms the forward
            // approach velocity was zeroed and the seek continued on the same frame, rather than
            // stalling for a frame or carrying on forward against the reversed target.
            assertThat(seekItem14Centers[1]).isGreaterThan(seekItem14Centers[0])
            // Item 15 scrolled back off-screen, exercising off-screen extrapolation.
            assertThat(state.layoutInfo.visibleItems.none { it.index == 15 }).isTrue()
            val finalAnchor =
                state.layoutInfo.visibleItems.first { it.index == state.anchorItemIndex }
            val lastFrameAnchorOffset = lastFrameOffsets.getValue(state.anchorItemIndex)
            assertThat(abs(lastFrameAnchorOffset - finalAnchor.offset)).isAtMost(1)
            // Desired unscaled center of item 15 is 300px -> item 13 sits at viewportCenterPx.
            assertThat(state.anchorItemIndex).isEqualTo(13)
            assertThat(abs(finalAnchor.offset + finalAnchor.measuredHeight / 2 - viewportCenterPx))
                .isAtMost(1)
        }
    }

    @Test
    fun animateScrollToItem_alreadyAtTargetPosition_skipsAnimation() {
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 0,
            flatCenterHalfFraction = 0.05f,
            scaleSlope = 2f,
        )

        var frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(3, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }

        // Sub-pixel residual from a prior raw scroll delta should be cleared by the final snap
        // without running a spring animation.
        rule.runOnIdle { state.dispatchRawDelta(0.3f) }
        frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(3, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(state.scrollToBeConsumed).isEqualTo(0f)
        }

        // Exact 0.5f boundary residual (scrollToBeConsumed == +0.5f) should also skip animation
        // and not round to 1px during snapToItem's remeasure.
        rule.runOnIdle { state.dispatchRawDelta(-0.5f) }
        frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(3, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(state.scrollToBeConsumed).isEqualTo(0f)
        }

        // A second consecutive call to the same target should also skip animation.
        frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(3, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }

        // Back-to-back call immediately after a real animated scroll should also skip animation
        // (no tiny float residual left by spreadOver on the final frame).
        runBlocking(Dispatchers.Main + AutoTestFrameClock()) { state.animateScrollToItem(5, 0) }
        frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(5, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(5)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }
    }

    @Test
    fun animateScrollToItem_subPixelResidualAtEndBound_restsAtTarget() {
        // At the end bound, a backward raw delta leaves scrollToBeConsumed == +0.5f, which
        // onScroll cannot consume forward and which would round to 1px on the next measure pass.
        assertAnimateToItemAtBoundClearsResidual(
            targetIndex = itemsCount - 1,
            rawDelta = -0.5f,
            expectedResidual = 0.5f,
        )
    }

    @Test
    fun animateScrollToItem_subPixelResidualAtStartBound_restsAtTarget() {
        // At the start bound, a forward raw delta leaves scrollToBeConsumed == -0.5f, which
        // onScroll cannot consume backward.
        assertAnimateToItemAtBoundClearsResidual(
            targetIndex = 0,
            rawDelta = 0.5f,
            expectedResidual = -0.5f,
        )
    }

    private fun assertAnimateToItemAtBoundClearsResidual(
        targetIndex: Int,
        rawDelta: Float,
        expectedResidual: Float,
    ) {
        val containerSizePx = itemSizePx * 3
        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = targetIndex)
            with(rule.density) {
                TransformingLazyColumn(
                    modifier = Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state = state,
                    // Lets the first and last items rest centered at the scroll bounds.
                    contentPadding =
                        PaddingValues(vertical = ((containerSizePx - itemSizePx) / 2).toDp()),
                ) {
                    items(itemsCount) { Spacer(Modifier.height(itemSizePx.toDp())) }
                }
            }
        }
        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(targetIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            if (targetIndex == 0) {
                assertThat(state.canScrollBackward).isFalse()
            } else {
                assertThat(state.canScrollForward).isFalse()
            }
            state.dispatchRawDelta(rawDelta)
            assertThat(state.scrollToBeConsumed).isEqualTo(expectedResidual)
        }

        var frames = 0
        runBlocking(Dispatchers.Main + AutoTestFrameClock { frames++ }) {
            state.animateScrollToItem(targetIndex, 0)
        }
        rule.runOnIdle {
            assertThat(frames).isEqualTo(0)
            assertThat(state.anchorItemIndex).isEqualTo(targetIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test
    fun animateScrollToItem_offScreenTallTransformingItem_landsSmoothlyWithoutEndJump() {
        val containerSizePx = 200
        val tallItemHeightPx = 150
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 1,
            itemHeightPx = tallItemHeightPx,
            containerSizePx = containerSizePx,
            flatCenterHalfFraction = 0.05f,
            scaleSlope = 1f,
        )

        val item15Bounds = mutableListOf<ItemBounds>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 15 }
                        ?.let {
                            item15Bounds.add(
                                ItemBounds(it.offset, it.transformedHeight, it.measuredHeight)
                            )
                        }
                }
        ) {
            state.animateScrollToItem(15)
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(15)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            // Seek must run multiple frames (not abort on frame 1 from carried-over approach
            // velocity) and converge monotonically once the first seek scroll runs. Frame 0 is
            // skipped from the monotonicity check because it reflects the pre-scroll approach
            // layout where the previous anchor item's transformedHeight lags by one frame and
            // expands on the next remeasure, which can momentarily nudge the newly visible target
            // downward at low densities.
            assertThat(item15Bounds.size).isAtLeast(3)
            assertThat(item15Bounds.drop(1).map { it.unscaledCenter })
                .isInOrder(Comparator.reverseOrder<Int>())
            val lastBeforeSnap = item15Bounds.last()
            val finalItem15 = state.layoutInfo.visibleItems.first { it.index == 15 }
            assertThat(abs(lastBeforeSnap.unscaledCenter - viewportCenterPx)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.offset - finalItem15.offset)).isAtMost(1)
            assertThat(abs(lastBeforeSnap.transformedHeight - finalItem15.transformedHeight))
                .isAtMost(1)
        }
    }

    @Test
    fun approximateDistanceTo_targetIsAnchorItem_returnsExpectedLinearDistance() {
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 10,
            spacingPx = 10,
        )

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    assertThat(scope.approximateDistanceTo(targetIndex = 3, targetOffset = 0))
                        .isEqualTo(-10)
                    assertThat(scope.approximateDistanceTo(targetIndex = 3, targetOffset = 15))
                        .isEqualTo(-10 + 15)
                }
            }
        }
    }

    @Test
    fun approximateDistanceTo_targetIsVisibleItemAfterAnchor_returnsExpectedLinearDistance() {
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 10,
            spacingPx = 10,
        )

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    // Uses full itemSizePx + spacing relative to anchor, not shrunk
                    // transformedHeight
                    assertThat(scope.approximateDistanceTo(targetIndex = 4, targetOffset = 0))
                        .isEqualTo((itemSizePx + 10) - 10)
                    assertThat(scope.approximateDistanceTo(targetIndex = 4, targetOffset = 15))
                        .isEqualTo((itemSizePx + 10) - 10 + 15)
                }
            }
        }
    }

    @Test
    fun approximateDistanceTo_targetIsVisibleItemBeforeAnchor_returnsExpectedLinearDistance() {
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 10,
            spacingPx = 10,
        )

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    assertThat(scope.approximateDistanceTo(targetIndex = 2, targetOffset = 0))
                        .isEqualTo(-(itemSizePx + 10) - 10)
                    assertThat(scope.approximateDistanceTo(targetIndex = 2, targetOffset = 15))
                        .isEqualTo(-(itemSizePx + 10) - 10 + 15)
                }
            }
        }
    }

    @Test
    fun visibleRemainingDistanceTo_visibleAndOffScreenItems_usesUnscaledCenterAndPendingScroll() {
        val containerSizePx = itemSizePx * 3
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 10,
            spacingPx = 10,
            containerSizePx = containerSizePx,
            flatCenterHalfFraction = 0.05f,
            scaleSlope = 2f,
        )

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    // Anchor item: matches -anchorItemScrollOffset + targetOffset.
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 3, targetOffset = 0))
                        .isEqualTo(-10f)
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 3, targetOffset = 15))
                        .isEqualTo(5f)

                    // Visible shrunk item: uses actual layout offset with untransformed
                    // measuredHeight center.
                    val item4 = state.layoutInfo.visibleItems.first { it.index == 4 }
                    assertThat(item4.transformedHeight).isLessThan(itemSizePx)
                    val expectedItem4Distance =
                        (item4.offset + item4.measuredHeight / 2 - viewportCenterPx).toFloat()
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 4, targetOffset = 0))
                        .isEqualTo(expectedItem4Distance)
                    assertThat(
                            scope.visibleRemainingDistanceTo(targetIndex = 4, targetOffset = -20)
                        )
                        .isEqualTo(expectedItem4Distance - 20f)

                    // Extreme sentinel targetOffsets do not overflow 32-bit Int and preserve sign.
                    assertThat(
                            scope.visibleRemainingDistanceTo(
                                targetIndex = 4,
                                targetOffset = Int.MAX_VALUE,
                            )
                        )
                        .isGreaterThan(0f)
                    assertThat(
                            scope.visibleRemainingDistanceTo(
                                targetIndex = 4,
                                targetOffset = Int.MIN_VALUE,
                            )
                        )
                        .isLessThan(0f)

                    // Off-screen item: returns null so callers can extrapolate continuously.
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 10, targetOffset = 0))
                        .isNull()

                    // Pending sub-pixel scroll (<= 0.5px, no remeasure triggered) reduces the
                    // remaining distance immediately.
                    scrollBy(0.4f)
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 3, targetOffset = 0))
                        .isWithin(1e-4f)
                        .of(-10.4f)
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 4, targetOffset = 0))
                        .isWithin(1e-4f)
                        .of(expectedItem4Distance - 0.4f)
                }
            }
        }
    }

    @Test
    fun visibleRemainingDistanceTo_sparseVisibleItems_usesFallbackLookup() {
        val containerSizePx = 200
        val viewportCenterPx = containerSizePx / 2
        val spacingPx = -50
        // With negative spacing, short item 1 sits entirely above the viewport (bottom <= 0)
        // while item 0 and taller items 2 and 3 remain visible, creating a gap in visibleItems.
        val itemHeights = listOf(20, 20, 120, 250)
        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = 0)
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state,
                    verticalArrangement = Arrangement.spacedBy(spacingPx.toDp()),
                ) {
                    items(itemHeights.size) { index ->
                        Spacer(modifier = Modifier.height(itemHeights[index].toDp()))
                    }
                }
            }
        }

        rule.runOnIdle {
            val visibleItems = state.layoutInfo.visibleItems
            assertThat(visibleItems.map { it.index }).containsExactly(0, 2, 3).inOrder()
            // Confirm O(1) index slot does not match item 2 (slot 2 holds item 3) or item 3
            // (slot 3 is out of bounds), guaranteeing the fastFirstOrNull fallback runs.
            assertThat(visibleItems.getOrNull(2 - visibleItems.first().index)?.index)
                .isNotEqualTo(2)
            assertThat(visibleItems.getOrNull(3 - visibleItems.first().index)).isNull()

            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 1)).isNull()
                    val item2 = visibleItems.first { it.index == 2 }
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 2))
                        .isEqualTo(
                            (item2.offset + item2.measuredHeight / 2 - viewportCenterPx).toFloat()
                        )
                    val item3 = visibleItems.first { it.index == 3 }
                    assertThat(scope.visibleRemainingDistanceTo(targetIndex = 3))
                        .isEqualTo(
                            (item3.offset + item3.measuredHeight / 2 - viewportCenterPx).toFloat()
                        )
                }
            }
        }
    }

    @Test
    fun spreadOver_finalFrame_returnsExactRemainingWithoutFloatRoundOff() {
        assertThat(37.1f.spreadOver(fromProgress = 1f - 1e-4f, toProgress = 1f)).isEqualTo(37.1f)
        assertThat((-12.3f).spreadOver(fromProgress = 1f - 1e-4f, toProgress = 1f))
            .isEqualTo(-12.3f)
    }

    @Test
    fun approximateDistanceTo_targetIsOffScreenItem_returnsExpectedLinearDistance() {
        setTransformedContent(
            initialAnchorItemIndex = 3,
            initialAnchorItemScrollOffset = 10,
            spacingPx = 10,
        )

        rule.runOnIdle {
            runBlocking {
                state.scroll {
                    val scope = TransformingLazyColumnScrollScope(state, this)
                    val expectedOffscreen = (itemSizePx + 10) * (10 - 3) - 10
                    assertThat(scope.approximateDistanceTo(targetIndex = 10, targetOffset = 0))
                        .isEqualTo(expectedOffscreen)
                    assertThat(scope.approximateDistanceTo(targetIndex = 10, targetOffset = 15))
                        .isEqualTo(expectedOffscreen + 15)
                }
            }
        }
    }

    @Test
    fun anchorItemScrollProgressAndTransformedHeight_updatesImmediatelyOnScroll() {
        val containerSizePx = 200
        val itemHeightPx = 140
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 2,
                    initialAnchorItemScrollOffset = 0,
                )
            with(rule.density) {
                TransformingLazyColumn(
                    modifier = Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state = state,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(10) {
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp()).transformedHeight {
                                    measuredHeight,
                                    scrollProgress ->
                                    (measuredHeight *
                                            (0.5f +
                                                2f *
                                                    scrollProgress.topOffsetFraction.coerceIn(
                                                        0f,
                                                        0.25f,
                                                    )))
                                        .roundToInt()
                                }
                        )
                    }
                }
            }
        }

        rule.runOnIdle { state.dispatchRawDelta(10f) }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(2)
            val item2 = state.layoutInfo.visibleItems.first { it.index == 2 }
            val item3 = state.layoutInfo.visibleItems.first { it.index == 3 }
            assertThat(item2.scrollProgress.topOffsetFraction)
                .isWithin(0.001f)
                .of(item2.offset.toFloat() / containerSizePx)
            val expectedTransformedHeight =
                (itemHeightPx *
                        (0.5f + 2f * item2.scrollProgress.topOffsetFraction.coerceIn(0f, 0.25f)))
                    .roundToInt()
            assertThat(item2.transformedHeight).isEqualTo(expectedTransformedHeight)
            assertThat(item3.offset).isEqualTo(item2.offset + item2.transformedHeight)
        }
    }

    @Test
    fun anchorItemShrinksAboveCenterOnScroll_updatesAnchorImmediately() {
        val containerSizePx = 200
        val itemHeightPx = 120
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 2,
                    initialAnchorItemScrollOffset = 0,
                )
            with(rule.density) {
                TransformingLazyColumn(
                    modifier = Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state = state,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(10) {
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp()).transformedHeight {
                                    measuredHeight,
                                    scrollProgress ->
                                    if (
                                        scrollProgress.topOffsetFraction < 0.1f &&
                                            scrollProgress.bottomOffsetFraction < 0.7f
                                    ) {
                                        measuredHeight / 2
                                    } else {
                                        measuredHeight
                                    }
                                }
                        )
                    }
                }
            }
        }

        rule.runOnIdle { state.dispatchRawDelta(35f) }

        var item2ScrollProgressBeforeRemeasure: TransformingLazyColumnItemScrollProgress? = null
        var item2OffsetBeforeRemeasure = 0
        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            val item2 = state.layoutInfo.visibleItems.first { it.index == 2 }
            item2ScrollProgressBeforeRemeasure = item2.scrollProgress
            item2OffsetBeforeRemeasure = item2.offset
            state.remeasurement?.forceRemeasure()
        }

        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            val item2 = state.layoutInfo.visibleItems.first { it.index == 2 }
            assertThat(item2.scrollProgress).isEqualTo(item2ScrollProgressBeforeRemeasure)
            assertThat(item2.offset).isEqualTo(item2OffsetBeforeRemeasure)
        }
    }

    @Test
    fun scrollToItem_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(reverseLayout = true, scrollBlock = { state.scrollToItem(3) }) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }
        assertReverseVisualBounds(index = 3, containerSizePx = containerSizePx)
    }

    @Test
    fun scrollToItemWithOffset_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(reverseLayout = true, scrollBlock = { state.scrollToItem(3, 10) }) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.layoutInfo.visibleItems.firstOrNull()?.index).isEqualTo(2)
            assertThat(state.layoutInfo.visibleItems.first { it.index == 3 }.offset)
                .isEqualTo(itemSizePx - 10)
        }
        assertReverseVisualBounds(index = 3, containerSizePx = containerSizePx)
        assertReverseVisualBounds(index = 2, containerSizePx = containerSizePx)
        assertThat(rule.onNodeWithTag("item_2").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("item_3").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun scrollToItemWithNegativeOffset_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(reverseLayout = true, scrollBlock = { state.scrollToItem(3, -10) }) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(-10)
        }
        assertReverseVisualBounds(index = 3, containerSizePx = containerSizePx)
    }

    @Test
    fun scrollToItemWithOffsetLargerThanAvailableSize_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(
            reverseLayout = true,
            scrollBlock = { state.scrollToItem(itemsCount - 1, -10) },
        ) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(itemsCount - 2)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
        }
        assertReverseVisualBounds(index = itemsCount - 2, containerSizePx = containerSizePx)
    }

    @Test
    fun scrollToItemWithIndexLargerThanItemsCount_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(reverseLayout = true, scrollBlock = { state.scrollToItem(itemsCount + 2) }) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(itemsCount - 2)
        }
        assertReverseVisualBounds(index = itemsCount - 2, containerSizePx = containerSizePx)
    }

    @Test
    fun requestScrollToItem_reverseLayout() {
        val containerSizePx = itemSizePx * 3
        testScroll(
            reverseLayout = true,
            scrollBlock = {
                state.requestScrollToItem(4, 15)
                checkNotNull(state.remeasurement).forceRemeasure()
            },
        ) {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(4)
            assertThat(state.anchorItemScrollOffset).isEqualTo(15)
            assertThat(state.layoutInfo.visibleItems.first { it.index == 4 }.offset)
                .isEqualTo(itemSizePx - 15)
        }
        assertReverseVisualBounds(index = 4, containerSizePx = containerSizePx)

        rule.runOnIdle {
            state.requestScrollToItem(itemsCount + 2)
            checkNotNull(state.remeasurement).forceRemeasure()
        }
        rule.runOnIdle { assertThat(state.anchorItemIndex).isEqualTo(itemsCount - 2) }
        assertReverseVisualBounds(index = itemsCount - 2, containerSizePx = containerSizePx)
    }

    @Test
    fun animateScrollToItem_reverseLayout_offScreenForwardAndBackwardWithOffset() {
        val containerSizePx = itemSizePx * 3
        val viewportCenterPx = containerSizePx / 2
        setTransformedContent(
            initialAnchorItemIndex = 2,
            containerSizePx = containerSizePx,
            scaleSlope = 0f,
            reverseLayout = true,
        )

        val item12Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 12 }
                        ?.let { item12Centers.add(it.offset + it.measuredHeight / 2) }
                }
        ) {
            state.animateScrollToItem(12, 15)
        }
        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(12)
            assertThat(state.anchorItemScrollOffset).isEqualTo(15)
            assertThat(item12Centers.size).isAtLeast(2)
            assertThat(item12Centers).isInOrder(Comparator.reverseOrder<Int>())
            assertThat(abs(item12Centers.last() - (viewportCenterPx - 15))).isAtMost(1)
        }
        assertReverseVisualBounds(index = 12, containerSizePx = containerSizePx)
        assertThat(rule.onNodeWithTag("item_11").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("item_12").getUnclippedBoundsInRoot().top)

        val item3Centers = mutableListOf<Int>()
        runBlocking(
            Dispatchers.Main +
                AutoTestFrameClock {
                    state.layoutInfo.visibleItems
                        .firstOrNull { it.index == 3 }
                        ?.let { item3Centers.add(it.offset + it.measuredHeight / 2) }
                }
        ) {
            state.animateScrollToItem(3, -15)
        }
        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(3)
            assertThat(state.anchorItemScrollOffset).isEqualTo(-15)
            assertThat(item3Centers.size).isAtLeast(2)
            assertThat(item3Centers).isInOrder()
            assertThat(abs(item3Centers.last() - (viewportCenterPx + 15))).isAtMost(1)
        }
        assertReverseVisualBounds(index = 3, containerSizePx = containerSizePx)
        assertThat(rule.onNodeWithTag("item_2").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("item_3").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun anchorItemScrollProgressAndTransformedHeight_updatesOnDispatchRawDelta_reverseLayout() {
        val containerSizePx = 200
        val itemHeightPx = 140
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 2,
                    initialAnchorItemScrollOffset = 0,
                )
            with(rule.density) {
                TransformingLazyColumn(
                    modifier = Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state = state,
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(10) { index ->
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp())
                                    .testTag("item_$index")
                                    .transformedHeight { measuredHeight, scrollProgress ->
                                        (measuredHeight *
                                                (0.5f +
                                                    2f *
                                                        scrollProgress.topOffsetFraction.coerceIn(
                                                            0f,
                                                            0.25f,
                                                        )))
                                            .roundToInt()
                                    }
                        )
                    }
                }
            }
        }

        var beforeOffset = 0
        var beforeProgress = TransformingLazyColumnItemScrollProgress.Unspecified
        var beforeTransformedHeight = 0
        rule.runOnIdle {
            val preScrollItem2 = state.layoutInfo.visibleItems.first { it.index == 2 }
            beforeOffset = preScrollItem2.offset
            beforeProgress = preScrollItem2.scrollProgress
            beforeTransformedHeight = preScrollItem2.transformedHeight
            state.dispatchRawDelta(10f)
        }

        rule.runOnIdle {
            assertThat(state.layoutInfo.reverseLayout).isTrue()
            assertThat(state.anchorItemIndex).isEqualTo(2)
            val item2 = state.layoutInfo.visibleItems.first { it.index == 2 }
            val item3 = state.layoutInfo.visibleItems.first { it.index == 3 }
            assertThat(abs((item2.offset - beforeOffset) + 10)).isAtMost(1)
            assertThat(item2.scrollProgress).isNotEqualTo(beforeProgress)
            assertThat(item2.transformedHeight).isNotEqualTo(beforeTransformedHeight)
            assertThat(item2.scrollProgress.topOffsetFraction)
                .isWithin(0.001f)
                .of(item2.offset.toFloat() / containerSizePx)
            // Initial centered item 2 sits at offset = (200 - 140) / 2 = 30. Scrolling forward by
            // 10px shifts offset to 20 -> topOffsetFraction = 20 / 200 = 0.1f ->
            // scale = 0.5 + 2 * 0.1 = 0.7f -> transformedHeight = round(140 * 0.7) = 98.
            assertThat(item2.transformedHeight).isEqualTo(98)
            assertThat(item3.offset).isEqualTo(item2.offset + item2.transformedHeight)
        }

        assertReverseVisualBounds(index = 2, containerSizePx = containerSizePx)
        assertThat(rule.onNodeWithTag("item_2").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("item_3").getUnclippedBoundsInRoot().top)
    }

    private fun assertReverseVisualBounds(index: Int, containerSizePx: Int) {
        val item = rule.runOnIdle {
            assertThat(state.layoutInfo.viewportSize.height).isEqualTo(containerSizePx)
            state.layoutInfo.visibleItems.first { it.index == index }
        }
        val listBounds = rule.onNodeWithTag(lazyListTag).getUnclippedBoundsInRoot()
        val itemBounds = rule.onNodeWithTag("item_$index").getUnclippedBoundsInRoot()
        val tolerancePx = with(rule.density) { 1.dp.toPx() }
        val visualTopInListPx = with(rule.density) { (itemBounds.top - listBounds.top).toPx() }
        val expectedVisualTopPx = (containerSizePx - item.offset - item.transformedHeight).toFloat()
        assertThat(visualTopInListPx).isWithin(tolerancePx).of(expectedVisualTopPx)
    }

    private fun setTransformedContent(
        initialAnchorItemIndex: Int = -1,
        initialAnchorItemScrollOffset: Int = 0,
        spacingPx: Int = 0,
        itemHeightPx: Int = itemSizePx,
        containerSizePx: Int = itemSizePx * 3,
        flatCenterHalfFraction: Float = 0.2f,
        scaleSlope: Float = 1.5f,
        reverseLayout: Boolean = false,
    ) {
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = initialAnchorItemIndex,
                    initialAnchorItemScrollOffset = initialAnchorItemScrollOffset,
                )
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    Modifier.height(containerSizePx.toDp()).testTag(lazyListTag),
                    state,
                    verticalArrangement = Arrangement.spacedBy(spacingPx.toDp()),
                    reverseLayout = reverseLayout,
                ) {
                    items(itemsCount) { index ->
                        Spacer(
                            modifier =
                                Modifier.height(itemHeightPx.toDp())
                                    .testTag("item_$index")
                                    .transformedHeight { height, progress ->
                                        // Keep a flat unscaled region around the viewport center
                                        // and shrink items up to 50% near the top/bottom edges,
                                        // similar to ResponsiveTransformationSpec.
                                        val centerFraction =
                                            (progress.topOffsetFraction +
                                                progress.bottomOffsetFraction) / 2f
                                        val edgeDist =
                                            (abs(centerFraction - 0.5f) - flatCenterHalfFraction)
                                                .coerceAtLeast(0f)
                                        val scale = (1f - edgeDist * scaleSlope).coerceIn(0.5f, 1f)
                                        (height * scale).roundToInt().coerceAtLeast(1)
                                    }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun TestContent(spacingDp: Dp, containerSizeDp: Dp, reverseLayout: Boolean = false) =
        TransformingLazyColumn(
            Modifier.height(containerSizeDp).testTag(lazyListTag),
            state,
            reverseLayout = reverseLayout,
            verticalArrangement = Arrangement.spacedBy(spacingDp),
        ) {
            items(itemsCount) { Spacer(modifier = Modifier.height(itemSizeDp).testTag("item_$it")) }
        }
}

private data class ItemBounds(
    val offset: Int,
    val transformedHeight: Int,
    val measuredHeight: Int,
) {
    val unscaledCenter: Int
        get() = offset + measuredHeight / 2
}

private class AutoTestFrameClock(
    /**
     * Whether [onFrameComplete] also runs when `onFrame` throws (e.g. `ItemFoundInScroll` thrown on
     * the frame where the target is found), so that frame is recorded too.
     */
    private val recordAbortedFrames: Boolean = false,
    private val onFrameComplete: () -> Unit = {},
) : MonotonicFrameClock {
    private val time = AtomicLong(0)

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        if (!recordAbortedFrames) {
            val result = onFrame(time.getAndAdd(16_000_000))
            onFrameComplete()
            return result
        }
        try {
            return onFrame(time.getAndAdd(16_000_000))
        } finally {
            onFrameComplete()
        }
    }
}
