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

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.filters.MediumTest
import androidx.wear.compose.foundation.TEST_TAG
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(TestParameterInjector::class)
class TransformingLazyColumnSemanticsTest {
    @get:Rule val rule = createComposeRule()

    private val lazyListTag = "LazyList"

    @Test
    fun testScrollingToEndOfList_displaysLastItem() {
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.height(100.dp).semantics { testTag = lazyListTag }
            ) {
                items(10) { index ->
                    Box(modifier = Modifier.height(100.dp).semantics { testTag = "Item $index" })
                }
            }
        }
        rule.onNodeWithTag(lazyListTag).performScrollToNode(hasTestTag("Item 9"))
        rule.onNodeWithTag("Item 9").assertIsPlaced()
        rule.onNodeWithTag("Item 0").assertIsNotPlaced()
    }

    @Test
    fun testScrollAxisRange_updatesOnScroll() {
        val state = TransformingLazyColumnState()

        rule.setContent {
            TransformingLazyColumn(Modifier.height(100.dp).testTag(TEST_TAG), state = state) {
                items(100) { Box(Modifier.requiredSize(50.dp).testTag("item#$it")) }
            }
        }

        rule.runOnIdle { state.requestScrollToItem(50) }
        rule.waitForIdle()

        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { scrollAxisRange ->
            val scrollRatio = scrollAxisRange.value() / scrollAxisRange.maxValue()
            abs(scrollRatio - 0.5f) < 0.001f
        }

        // Scroll to end
        rule.runOnIdle { runBlocking { state.scrollBy(20_000f) } }
        rule.waitForIdle()

        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { scrollAxisRange ->
            val scrollRatio = scrollAxisRange.value() / scrollAxisRange.maxValue()
            scrollRatio in 0.99f..1f
        }

        // Scroll to start
        rule.runOnIdle { runBlocking { state.scrollBy(-20_000f) } }
        rule.waitForIdle()

        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { scrollAxisRange ->
            scrollAxisRange.value() == 0f
        }
    }

    @Test
    fun testScrollOffset_increasesMonotonically_whenScrollingForward() {
        // Start at a stable index (e.g., 5) to avoid initial "pin-to-top" edge cases
        val state = TransformingLazyColumnState(5)
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.height(200.dp).testTag(TEST_TAG),
                state = state,
            ) {
                // Use fixed height items to make math predictable
                items(100) { Box(Modifier.height(50.dp)) }
            }
        }
        var previousValue = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange().value()

        // Scroll forward in steps.
        // This crosses the boundary of item indices (5 -> 6) to ensure no jumps occur.
        repeat(5) {
            val scrollDelta = 25f
            rule.runOnIdle { runBlocking { state.scrollBy(scrollDelta) } }
            rule.waitForIdle()

            val currentValue = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange().value()
            // Check 1: Monotonicity
            // The previous bug subtracted the offset, so scrolling forward (+Delta)
            // caused the reported value to DECREASE. This assertion catches that.
            assert(currentValue > previousValue) {
                "ScrollOffset should increase when scrolling forward. Prev: $previousValue, Curr: $currentValue"
            }
            // Check 2: Magnitude
            // The reported semantics value should change by roughly the same amount we scrolled.
            val diff = currentValue - previousValue
            assert(abs(diff - scrollDelta) < 1f) {
                "ScrollOffset change ($diff) should match scroll delta ($scrollDelta)"
            }
            previousValue = currentValue
        }
    }

    @Test
    fun testCollectionInfo_updatesWhenStateChanges() {
        val firstState = TransformingLazyColumnState()
        val secondState = TransformingLazyColumnState()
        var useSecondState by mutableStateOf(false)
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.height(100.dp).testTag(TEST_TAG),
                state = if (useSecondState) secondState else firstState,
            ) {
                items(if (useSecondState) 10 else 5) { Box(Modifier.height(50.dp)) }
            }
        }

        assertThat(
                rule
                    .onNodeWithTag(TEST_TAG)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.CollectionInfo]
                    .rowCount
            )
            .isEqualTo(5)

        useSecondState = true
        rule.waitForIdle()

        assertThat(
                rule
                    .onNodeWithTag(TEST_TAG)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.CollectionInfo]
                    .rowCount
            )
            .isEqualTo(10)
    }

    @Test
    fun scrollAxisRange_reverseLayout_setsReverseScrollingAndUpdatesOnScroll() {
        val state = TransformingLazyColumnState()

        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.height(100.dp).testTag(TEST_TAG),
                state = state,
                reverseLayout = true,
            ) {
                items(100) { Box(Modifier.requiredSize(50.dp).testTag("item#$it")) }
            }
        }

        val initialRange = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange()
        assertThat(initialRange.reverseScrolling).isTrue()
        rule.runOnIdle {
            assertThat(initialRange.value()).isEqualTo(0f)
            assertThat(initialRange.maxValue()).isGreaterThan(0f)
        }
        rule.runOnIdle { runBlocking { state.scrollToItem(5) } }
        rule.waitForIdle()

        var previousValue = readVerticalScrollAxisValue()
        repeat(5) { step ->
            val scrollDelta = 25f
            rule.runOnIdle { runBlocking { state.scrollBy(scrollDelta) } }
            rule.waitForIdle()
            val currentValue = readVerticalScrollAxisValue()
            assertWithMessage("step=$step").that(currentValue).isGreaterThan(previousValue)
            assertWithMessage("step=$step")
                .that(abs((currentValue - previousValue) - scrollDelta))
                .isLessThan(1f)
            previousValue = currentValue
        }

        rule.runOnIdle { runBlocking { state.scrollToItem(50) } }
        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { range ->
            val scrollRatio = range.value() / range.maxValue()
            abs(scrollRatio - 0.5f) < 0.001f
        }

        // 100 items * (50.dp + 4.dp spacing) = 5396.dp; scale by density so full-list scroll works
        // on high-density displays (e.g. 4x where 5396.dp > 20,000px).
        val fullListScrollPx = with(rule.density) { 6_000.dp.toPx() }
        rule.runOnIdle { runBlocking { state.scrollBy(fullListScrollPx) } }
        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { range ->
            val scrollRatio = range.value() / range.maxValue()
            scrollRatio in 0.99f..1f
        }

        rule.runOnIdle { runBlocking { state.scrollBy(-fullListScrollPx) } }
        rule.waitForIdle()
        rule.onNodeWithTag(TEST_TAG).assertVerticalScrollAxisRange { range ->
            range.value() == 0f
        }
    }

    @Test
    fun scrollToIndexAction_scrollsTargetItemIntoView(@TestParameter reverseLayout: Boolean) {
        val itemsCount = 100
        lateinit var state: TransformingLazyColumnState

        rule.setContent {
            state = rememberTransformingLazyColumnState()
            TransformingLazyColumn(
                modifier = Modifier.height(100.dp).testTag(TEST_TAG),
                state = state,
                reverseLayout = reverseLayout,
            ) {
                items(itemsCount) { Box(Modifier.requiredSize(50.dp).testTag("item#$it")) }
            }
        }

        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(SemanticsActions.ScrollToIndex) {
            assertThat(it(12)).isTrue()
        }
        rule.waitForIdle()

        rule.runOnIdle { assertThat(state.anchorItemIndex).isEqualTo(12) }
        rule.onNodeWithTag("item#12").assertIsDisplayed()
        rule.onNodeWithTag("item#0").assertDoesNotExist()
        if (reverseLayout) {
            assertThat(rule.onNodeWithTag("item#12").getUnclippedBoundsInRoot().top)
                .isGreaterThan(rule.onNodeWithTag("item#13").getUnclippedBoundsInRoot().top)
        } else {
            assertThat(rule.onNodeWithTag("item#12").getUnclippedBoundsInRoot().top)
                .isLessThan(rule.onNodeWithTag("item#13").getUnclippedBoundsInRoot().top)
        }

        // Verify start and end boundary indices scroll cleanly to the bounds.
        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(SemanticsActions.ScrollToIndex) {
            assertThat(it(0)).isTrue()
        }
        rule.runOnIdle { assertThat(state.canScrollBackward).isFalse() }
        rule.onNodeWithTag("item#0").assertIsDisplayed()

        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(SemanticsActions.ScrollToIndex) {
            assertThat(it(itemsCount - 1)).isTrue()
        }
        rule.runOnIdle { assertThat(state.canScrollForward).isFalse() }
        rule.onNodeWithTag("item#${itemsCount - 1}").assertIsDisplayed()
    }

    @Test
    fun scrollActions_availabilityAndExecution(@TestParameter reverseLayout: Boolean) {
        var userScrollEnabled by mutableStateOf(true)
        lateinit var state: TransformingLazyColumnState
        lateinit var scope: CoroutineScope

        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = 10)
            scope = rememberCoroutineScope()
            TransformingLazyColumn(
                modifier = Modifier.height(100.dp).testTag(TEST_TAG),
                state = state,
                contentPadding = PaddingValues(vertical = 10.dp),
                reverseLayout = reverseLayout,
                userScrollEnabled = userScrollEnabled,
            ) {
                items(40) { Box(Modifier.requiredSize(50.dp).testTag("item#$it")) }
            }
        }

        val node = rule.onNodeWithTag(TEST_TAG).fetchSemanticsNode()
        assertThat(SemanticsActions.ScrollBy in node.config).isTrue()
        assertThat(SemanticsActions.ScrollByOffset in node.config).isTrue()
        assertThat(SemanticsActions.ScrollToIndex in node.config).isTrue()
        assertThat(SemanticsActions.GetScrollViewportLength in node.config).isTrue()

        val viewportLengths = mutableListOf<Float>()
        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(
            SemanticsActions.GetScrollViewportLength
        ) {
            assertThat(it(viewportLengths)).isTrue()
        }
        val expectedViewportHeight = rule.runOnIdle {
            val layoutInfo = state.layoutInfo
            (layoutInfo.viewportSize.height -
                    layoutInfo.beforeContentPadding -
                    layoutInfo.afterContentPadding)
                .toFloat()
        }
        assertThat(viewportLengths).containsExactly(expectedViewportHeight)

        val initialRange = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange()
        assertThat(initialRange.reverseScrolling).isEqualTo(reverseLayout)
        val initialValue = rule.runOnIdle { initialRange.value() }
        // SemanticsActions.ScrollBy deltas are in logical scroll-offset space, so +y always
        // scrolls forward regardless of reverseLayout.
        val forwardDeltaY = with(rule.density) { 50.dp.toPx() }
        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(SemanticsActions.ScrollBy) {
            assertThat(it(0f, forwardDeltaY)).isTrue()
        }
        rule.waitForIdle()
        val afterForwardValue = readVerticalScrollAxisValue()
        assertThat(afterForwardValue).isGreaterThan(initialValue)

        rule.onNodeWithTag(TEST_TAG).performSemanticsAction(SemanticsActions.ScrollBy) {
            assertThat(it(0f, -forwardDeltaY)).isTrue()
        }
        rule.waitForIdle()
        val afterBackwardValue = readVerticalScrollAxisValue()
        assertThat(afterBackwardValue).isLessThan(afterForwardValue)

        // SemanticsActions.ScrollByOffset also operates in logical scroll-offset space and returns
        // the consumed Offset.
        val scrollByOffsetAction =
            rule
                .onNodeWithTag(TEST_TAG)
                .fetchSemanticsNode()
                .config[SemanticsActions.ScrollByOffset]
        var consumedForwardOffset = Offset.Unspecified
        rule.runOnIdle {
            scope.launch { consumedForwardOffset = scrollByOffsetAction(Offset(0f, forwardDeltaY)) }
        }
        rule.runOnIdle {
            assertThat(consumedForwardOffset.x).isEqualTo(0f)
            assertThat(consumedForwardOffset.y).isWithin(1f).of(forwardDeltaY)
        }
        val afterScrollByOffsetForward = readVerticalScrollAxisValue()
        assertThat(afterScrollByOffsetForward).isGreaterThan(afterBackwardValue)

        var consumedBackwardOffset = Offset.Unspecified
        rule.runOnIdle {
            scope.launch {
                consumedBackwardOffset = scrollByOffsetAction(Offset(0f, -forwardDeltaY))
            }
        }
        rule.runOnIdle {
            assertThat(consumedBackwardOffset.x).isEqualTo(0f)
            assertThat(consumedBackwardOffset.y).isWithin(1f).of(-forwardDeltaY)
        }
        val afterScrollByOffsetBackward = readVerticalScrollAxisValue()
        assertThat(afterScrollByOffsetBackward).isLessThan(afterScrollByOffsetForward)

        // Verify ScrollAxisRange reaches 0 and maxValue at start/end bounds.
        val fullListScrollPx = with(rule.density) { 2_500.dp.toPx() }
        rule.runOnIdle { runBlocking { state.scrollBy(-fullListScrollPx) } }
        rule.waitForIdle()
        val atStart = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange()
        rule.runOnIdle { assertThat(atStart.value()).isEqualTo(0f) }

        rule.runOnIdle { runBlocking { state.scrollBy(fullListScrollPx) } }
        rule.waitForIdle()
        val atEnd = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange()
        rule.runOnIdle { assertThat(atEnd.value()).isWithin(1f).of(atEnd.maxValue()) }

        rule.runOnIdle { userScrollEnabled = false }
        rule.waitForIdle()
        val disabledNode = rule.onNodeWithTag(TEST_TAG).fetchSemanticsNode()
        assertThat(SemanticsActions.ScrollBy in disabledNode.config).isFalse()
        assertThat(SemanticsActions.ScrollByOffset in disabledNode.config).isFalse()
        assertThat(SemanticsActions.ScrollToIndex in disabledNode.config).isFalse()
    }

    private fun readVerticalScrollAxisValue(): Float {
        val range = rule.onNodeWithTag(TEST_TAG).getVerticalScrollAxisRange()
        return rule.runOnIdle { range.value() }
    }
}

private fun SemanticsNodeInteraction.getVerticalScrollAxisRange(): ScrollAxisRange {
    val node = fetchSemanticsNode()
    return node.config.find { it.key == SemanticsProperties.VerticalScrollAxisRange }?.value
        as? ScrollAxisRange ?: throw AssertionError("VerticalScrollAxisRange not found")
}

private fun SemanticsNodeInteraction.assertVerticalScrollAxisRange(
    check: (ScrollAxisRange) -> Boolean
) {
    assert(
        SemanticsMatcher("VerticalScrollAxisRange") { node ->
            node.config
                .find { it.key == SemanticsProperties.VerticalScrollAxisRange }
                ?.let { check(it.value as ScrollAxisRange) } == true
        }
    )
}
