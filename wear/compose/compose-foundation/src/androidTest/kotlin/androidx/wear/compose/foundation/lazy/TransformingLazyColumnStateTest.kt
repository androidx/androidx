/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.filters.MediumTest
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState.Companion.OffsetToTriggerInitialPin
import com.google.common.truth.Truth.assertThat
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith

@MediumTest
@RunWith(TestParameterInjector::class)
class TransformingLazyColumnStateTest {
    @get:Rule val rule = createComposeRule()

    private val lazyListTag = "LazyList"

    private val itemsCount = 20
    private val itemSizePx = 100
    private var itemSizeDp = Dp.Unspecified

    private lateinit var scope: CoroutineScope

    @Before
    fun setup() {
        with(rule.density) { itemSizeDp = itemSizePx.toDp() }
    }

    @Test
    fun testInitialState() {
        lateinit var state: TransformingLazyColumnState
        rule.setContent { state = rememberTransformingLazyColumnState() }
        assertThat(state.anchorItemIndex).isEqualTo(0)
        assertThat(state.anchorItemScrollOffset).isEqualTo(OffsetToTriggerInitialPin)
    }

    @Test
    fun testInitialScrollPosition() {
        lateinit var state: TransformingLazyColumnState
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 10,
                    initialAnchorItemScrollOffset = 20,
                )
        }
        assertThat(state.anchorItemIndex).isEqualTo(10)
        assertThat(state.anchorItemScrollOffset).isEqualTo(20)
    }

    @Test
    fun testAwaitFirstLayoutScrollPosition() {
        lateinit var state: TransformingLazyColumnState
        val shouldLayout = mutableStateOf(false)

        rule.setContent {
            state = rememberTransformingLazyColumnState()
            LaunchedEffect(Unit) { state.animateScrollToItem(10) }

            if (shouldLayout.value) {
                TransformingLazyColumn(state = state) {
                    items(itemsCount) { Spacer(modifier = Modifier.height(itemSizeDp)) }
                }
            }
        }

        rule.waitForIdle()

        // Scroll doesn't happen until the first layout.
        assertThat(state.anchorItemIndex).isEqualTo(0)

        // Force the positioning of the TLC.
        shouldLayout.value = true
        rule.waitForIdle()

        // Scroll happens.
        assertThat(state.anchorItemIndex).isEqualTo(10)
    }

    @Test
    fun testCheckLastScrollDirection() {
        lateinit var state: TransformingLazyColumnState
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 10,
                    initialAnchorItemScrollOffset = 20,
                )
            scope = rememberCoroutineScope()

            TransformingLazyColumn(Modifier.height(itemSizeDp * 3f).testTag(lazyListTag), state) {
                items(itemsCount) { Spacer(modifier = Modifier.height(itemSizeDp)) }
            }
        }

        // Assert both isLastScrollForward and isLastScrollBackward are false before any scroll
        assertThat(state.lastScrolledBackward).isEqualTo(false)
        assertThat(state.lastScrolledBackward).isEqualTo(false)

        rule.runOnIdle { scope.launch { state.animateScrollBy(100f, tween(1000)) } }
        // Assert isLastScrollForward is true during forward-scroll and isLastScrollBackward is
        // false
        rule.runOnIdle {
            assertThat(state.lastScrolledForward).isTrue()
            assertThat(state.lastScrolledBackward).isFalse()
        }

        rule.mainClock.advanceTimeBy(500)

        // Assert isLastScrollForward is true after forward-scroll and isLastScrollBackward is false
        rule.runOnIdle {
            assertThat(state.lastScrolledForward).isTrue()
            assertThat(state.lastScrolledBackward).isFalse()
        }

        rule.runOnIdle { scope.launch { state.animateScrollBy(-100f, tween(1000)) } }

        rule.mainClock.advanceTimeBy(500)

        // Assert isLastScrollForward is false during backward-scroll and isLastScrollBackward is
        // true
        rule.runOnIdle {
            assertThat(state.lastScrolledForward).isFalse()
            assertThat(state.lastScrolledBackward).isTrue()
        }

        // Stop halfway through the animation
        state.animator.releaseAnimations()

        // Assert isLastScrollForward is false after backward-scroll and isLastScrollBackward is
        // true
        rule.runOnIdle {
            assertThat(state.lastScrolledForward).isFalse()
            assertThat(state.lastScrolledBackward).isTrue()
        }
    }

    @Test
    fun animateScrollToItem_visibleItemCanBeCentered_anchorMatchesTarget() {
        val itemsCount = 10
        val itemsPerPage = 5
        val targetIndex = 4
        val expectedAnchorIndex = 4

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = true)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_visibleItemNearStart_anchorIsMiddleItem() {
        val itemsCount = 10
        val itemsPerPage = 5
        val targetIndex = 1
        val expectedAnchorIndex = 2

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = true)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_visibleItemLastItem_anchorIsMiddleItem() {
        val itemsCount = 5
        val itemsPerPage = 5
        val targetIndex = 4
        val expectedAnchorIndex = 2

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = true)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_nonVisibleItemCanBeCentered_anchorMatchesTarget_shortDistance() {
        val itemsCount = 10
        val itemsPerPage = 5
        val targetIndex = 7
        val expectedAnchorIndex = 7

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = false)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_nonVisibleItemCanBeCentered_anchorMatchesTarget_mediumDistance() {
        val itemsCount = 30
        val itemsPerPage = 5
        val targetIndex = 15
        val expectedAnchorIndex = 15

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = false)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_nonVisibleItemCanBeCentered_anchorMatchesTarget_longDistance() {
        val itemsCount = 100
        val itemsPerPage = 5
        val targetIndex = 80
        val expectedAnchorIndex = 80

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = false)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_nonVisibleItemCanBeCentered_anchorMatchesTarget_hugeDistance() {
        val itemsCount = 1000
        val itemsPerPage = 5
        val targetIndex = 950
        val expectedAnchorIndex = 950

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = false)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun animateScrollToItem_nonVisibleItemNearEnd_anchorIsMiddleItem() {
        val itemsCount = 10
        val itemsPerPage = 5
        val targetIndex = 8
        val expectedAnchorIndex = 7

        // ARRANGE
        val state = setupLazyColumn(itemsCount, itemsPerPage)
        assertItemInitialVisibility(state, targetIndex, expectedVisible = false)

        // ACT
        scope.launch { state.animateScrollToItem(index = targetIndex) }
        rule.waitForIdle()

        // ASSERT
        assertItemCenteredAfterScroll(
            state,
            expectedAnchorIndex = expectedAnchorIndex,
            targetIndex = targetIndex,
        )
    }

    @Test
    fun scrollToItem_tallItemWithTopScaling_staysCenteredAfterRemeasure() {
        lateinit var state: TransformingLazyColumnState
        val containerHeightPx = 200
        val tallItemIndex = 3
        val tallItemHeightPx = 150
        val smallItemHeightPx = 50
        val heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val scale = 0.6f + 0.4f * (progress.topOffsetFraction / 0.1f).coerceIn(0f, 1f)
                (height * scale).roundToInt()
            }
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            TransformingLazyColumn(
                modifier = Modifier.requiredHeight(with(rule.density) { containerHeightPx.toDp() }),
                state = state,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(7) { index ->
                    val heightPx =
                        if (index == tallItemIndex) tallItemHeightPx else smallItemHeightPx
                    Spacer(
                        Modifier.transformedHeight(heightProvider)
                            .requiredHeight(with(rule.density) { heightPx.toDp() })
                            .testTag("item_$index")
                    )
                }
            }
        }

        val expectedTopPx = (containerHeightPx - tallItemHeightPx) / 2
        rule.runOnIdle { scope.launch { state.scrollToItem(tallItemIndex, scrollOffset = 0) } }
        rule.runOnIdle {
            val tallItem = state.layoutInfo.visibleItems.first { it.index == tallItemIndex }
            assertThat(state.anchorItemIndex).isEqualTo(tallItemIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(tallItem.offset).isEqualTo(expectedTopPx)
            assertThat(tallItem.transformedHeight).isEqualTo(tallItemHeightPx)
        }
        // Remeasure to exercise restoring the anchor from its top offset and last measured height.
        rule.runOnIdle { checkNotNull(state.remeasurement).forceRemeasure() }

        rule.runOnIdle {
            val tallItem = state.layoutInfo.visibleItems.first { it.index == tallItemIndex }
            assertThat(state.anchorItemIndex).isEqualTo(tallItemIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(tallItem.offset).isEqualTo(expectedTopPx)
            assertThat(tallItem.transformedHeight).isEqualTo(tallItemHeightPx)
        }
        rule
            .onNodeWithTag("item_$tallItemIndex")
            .assertTopPositionInRootIsEqualTo(with(rule.density) { expectedTopPx.toDp() })
    }

    @Test
    fun stateRestoration_withTransformedHeightInTransitionArea_restoresExactLayout(
        @TestParameter reverseLayout: Boolean
    ) {
        val restorationTester = StateRestorationTester(rule)
        val containerHeightPx = 300
        val itemHeightPx = 160
        val targetIndex = 8
        val targetScrollOffset = 30
        lateinit var state: TransformingLazyColumnState
        lateinit var scope: CoroutineScope

        restorationTester.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            with(rule.density) {
                TransformingLazyColumn(
                    modifier =
                        Modifier.requiredHeight(containerHeightPx.toDp()).testTag(lazyListTag),
                    state = state,
                    reverseLayout = reverseLayout,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(itemsCount) { index ->
                        Spacer(
                            modifier =
                                Modifier.requiredHeight(itemHeightPx.toDp())
                                    .testTag("item_$index")
                                    .transformedHeight { height, progress ->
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

        rule.runOnIdle { scope.launch { state.scrollToItem(targetIndex, targetScrollOffset) } }

        var savedAnchorIndex = -1
        var savedAnchorScrollOffset = Int.MIN_VALUE
        var savedItemOffset = Int.MIN_VALUE
        var savedTransformedHeight = Int.MIN_VALUE
        rule.runOnIdle {
            val item = state.layoutInfo.visibleItems.first { it.index == targetIndex }
            assertThat(state.layoutInfo.reverseLayout).isEqualTo(reverseLayout)
            assertThat(state.anchorItemIndex).isEqualTo(targetIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(targetScrollOffset)
            assertThat(item.transformedHeight).isLessThan(itemHeightPx)
            savedAnchorIndex = state.anchorItemIndex
            savedAnchorScrollOffset = state.anchorItemScrollOffset
            savedItemOffset = item.offset
            savedTransformedHeight = item.transformedHeight
        }
        val tolerancePx = with(rule.density) { 1.dp.toPx() }
        val expectedVisualTopPx =
            if (reverseLayout) {
                (containerHeightPx - savedItemOffset - savedTransformedHeight).toFloat()
            } else {
                savedItemOffset.toFloat()
            }
        val listBoundsBefore = rule.onNodeWithTag(lazyListTag).getUnclippedBoundsInRoot()
        val savedVisualBounds = rule.onNodeWithTag("item_$targetIndex").getUnclippedBoundsInRoot()
        val savedVisualTopPx =
            with(rule.density) { (savedVisualBounds.top - listBoundsBefore.top).toPx() }
        assertThat(savedVisualTopPx).isWithin(tolerancePx).of(expectedVisualTopPx)

        restorationTester.emulateSavedInstanceStateRestore()

        rule.runOnIdle {
            val restoredItem = state.layoutInfo.visibleItems.first { it.index == targetIndex }
            assertThat(state.layoutInfo.reverseLayout).isEqualTo(reverseLayout)
            assertThat(state.anchorItemIndex).isEqualTo(savedAnchorIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(savedAnchorScrollOffset)
            assertThat(restoredItem.offset).isEqualTo(savedItemOffset)
            assertThat(restoredItem.transformedHeight).isEqualTo(savedTransformedHeight)
        }
        val listBoundsAfter = rule.onNodeWithTag(lazyListTag).getUnclippedBoundsInRoot()
        val restoredVisualBounds =
            rule.onNodeWithTag("item_$targetIndex").getUnclippedBoundsInRoot()
        val restoredVisualTopPx =
            with(rule.density) { (restoredVisualBounds.top - listBoundsAfter.top).toPx() }
        assertThat(restoredVisualTopPx).isWithin(tolerancePx).of(expectedVisualTopPx)
        assertThat(with(rule.density) { (restoredVisualBounds.top - savedVisualBounds.top).toPx() })
            .isWithin(tolerancePx)
            .of(0f)
        assertThat(
                with(rule.density) {
                    (restoredVisualBounds.bottom - savedVisualBounds.bottom).toPx()
                }
            )
            .isWithin(tolerancePx)
            .of(0f)
    }

    @Test
    fun stateRestoration_defaultState_pinsToStart(@TestParameter reverseLayout: Boolean) {
        val restorationTester = StateRestorationTester(rule)
        val containerHeightPx = 300
        val itemHeightPx = 100
        lateinit var state: TransformingLazyColumnState

        restorationTester.setContent {
            state = rememberTransformingLazyColumnState()
            with(rule.density) {
                TransformingLazyColumn(
                    modifier =
                        Modifier.requiredHeight(containerHeightPx.toDp()).testTag(lazyListTag),
                    state = state,
                    reverseLayout = reverseLayout,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(itemsCount) { index ->
                        Spacer(
                            modifier =
                                Modifier.requiredHeight(itemHeightPx.toDp()).testTag("item_$index")
                        )
                    }
                }
            }
        }

        fun assertPinnedToStart() {
            rule.runOnIdle {
                assertThat(state.layoutInfo.reverseLayout).isEqualTo(reverseLayout)
                assertThat(state.canScrollBackward).isFalse()
                assertThat(state.canScrollForward).isTrue()
                val firstItem = state.layoutInfo.visibleItems.first()
                assertThat(firstItem.index).isEqualTo(0)
                assertThat(firstItem.offset).isEqualTo(0)
            }
            val tolerance = 1.dp
            val listBounds = rule.onNodeWithTag(lazyListTag).getUnclippedBoundsInRoot()
            val item0Bounds = rule.onNodeWithTag("item_0").getUnclippedBoundsInRoot()
            val item1Bounds = rule.onNodeWithTag("item_1").getUnclippedBoundsInRoot()
            if (reverseLayout) {
                assertThat(item0Bounds.bottom - listBounds.bottom).isAtLeast(-tolerance)
                assertThat(item0Bounds.bottom - listBounds.bottom).isAtMost(tolerance)
                assertThat(item0Bounds.top).isGreaterThan(item1Bounds.top)
            } else {
                assertThat(item0Bounds.top - listBounds.top).isAtLeast(-tolerance)
                assertThat(item0Bounds.top - listBounds.top).isAtMost(tolerance)
                assertThat(item0Bounds.top).isLessThan(item1Bounds.top)
            }
        }

        assertPinnedToStart()

        restorationTester.emulateSavedInstanceStateRestore()

        assertPinnedToStart()
    }

    @Test
    fun stateRestoration_atStart_withIncreasedDensityAndFontScale_staysPinnedToStart(
        @TestParameter reverseLayout: Boolean
    ) {
        val restorationTester = StateRestorationTester(rule)
        var currentDensity = Density(density = 2f, fontScale = 1f)
        lateinit var state: TransformingLazyColumnState

        restorationTester.setContent {
            CompositionLocalProvider(LocalDensity provides currentDensity) {
                state = rememberTransformingLazyColumnState()
                with(currentDensity) {
                    TransformingLazyColumn(
                        modifier = Modifier.requiredHeight(300.toDp()),
                        state = state,
                        contentPadding = PaddingValues(top = 30.dp, bottom = 20.dp),
                        reverseLayout = reverseLayout,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(10) {
                            val itemHeight = 20.dp + 12.sp.toDp()
                            Spacer(modifier = Modifier.requiredHeight(itemHeight))
                        }
                    }
                }
            }
        }

        val expectedInitialBeforePadding = if (reverseLayout) 40 else 60
        val initialState = rule.runOnIdle {
            assertThat(state.layoutInfo.reverseLayout).isEqualTo(reverseLayout)
            assertThat(state.canScrollBackward).isFalse()
            assertThat(state.anchorItemIndex).isGreaterThan(0)
            assertThat(state.layoutInfo.beforeContentPadding)
                .isEqualTo(expectedInitialBeforePadding)
            assertThat(state.layoutInfo.visibleItems.first().index).isEqualTo(0)
            assertThat(state.layoutInfo.visibleItems.first().offset)
                .isEqualTo(expectedInitialBeforePadding)
            state
        }

        currentDensity = Density(density = 2.5f, fontScale = 1.24f)
        restorationTester.emulateSavedInstanceStateRestore()

        val expectedRestoredBeforePadding = if (reverseLayout) 50 else 75
        rule.runOnIdle {
            assertThat(state).isNotSameInstanceAs(initialState)
            assertThat(state.layoutInfo.reverseLayout).isEqualTo(reverseLayout)
            assertThat(state.canScrollBackward).isFalse()
            assertThat(state.layoutInfo.beforeContentPadding)
                .isEqualTo(expectedRestoredBeforePadding)
            assertThat(state.layoutInfo.visibleItems.first().index).isEqualTo(0)
            assertThat(state.layoutInfo.visibleItems.first().offset)
                .isEqualTo(expectedRestoredBeforePadding)
        }
    }

    private fun setupLazyColumn(itemsCount: Int, itemsPerPage: Int): TransformingLazyColumnState {
        lateinit var state: TransformingLazyColumnState

        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()

            TransformingLazyColumn(
                Modifier.height(itemSizeDp * itemsPerPage),
                verticalArrangement = Arrangement.Top,
                state = state,
            ) {
                items(itemsCount) {
                    BasicText(
                        "item-$it",
                        modifier =
                            Modifier.background(Color.Red).height(itemSizeDp).testTag("item-$it"),
                    )
                }
            }
        }

        return state
    }

    private fun assertItemInitialVisibility(
        state: TransformingLazyColumnState,
        targetIndex: Int,
        expectedVisible: Boolean,
    ) {
        rule.runOnIdle {
            val isTargetVisibleInitially =
                state.layoutInfo.visibleItems.any { it.index == targetIndex }
            assertThat(isTargetVisibleInitially).isEqualTo(expectedVisible)
        }
    }

    private fun assertItemCenteredAfterScroll(
        state: TransformingLazyColumnState,
        targetIndex: Int,
        expectedAnchorIndex: Int,
    ) {
        // The animateScrollToItem function is designed to make the targetIndex the new anchor
        // by centering it in the viewport. If there are not enough items to scroll up or down past
        // the targetItem (centering not possible), the anchor will not match the targetIndex.
        rule.runOnIdle {
            assertThat(state.anchorItemIndex).isEqualTo(expectedAnchorIndex)
            assertThat(state.anchorItemScrollOffset).isEqualTo(0)

            val isTargetVisibleFinally =
                state.layoutInfo.visibleItems.any { it.index == targetIndex }
            assertThat(isTargetVisibleFinally).isTrue()
        }
        rule.onNodeWithTag("item-$targetIndex").assertExists()
    }
}
