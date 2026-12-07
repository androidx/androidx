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

package androidx.compose.material3

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class ScrollFieldTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun scrollField_initialState() {
        val itemCount = 10
        val initialIndex = 3
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = initialIndex)
            ScrollField(state = state, contentDescription = null)
        }

        assertThat(state.selectedOption).isEqualTo(initialIndex)

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3"))
    }

    @Test
    fun scrollField_selectOption() {
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = NonWrappingItemCount, index = 0)
            ScrollField(state = state, contentDescription = null)
        }

        rule.onNodeWithText("01", useUnmergedTree = true).performClick()
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(1)

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1"))
    }

    @Test
    fun scrollField_defaultItemSpacing() {
        rule.setContent {
            ScrollField(
                state = rememberScrollFieldState(itemCount = NonWrappingItemCount, index = 0),
                contentDescription = null,
            )
        }

        assertDistanceBetweenItemCenters(ScrollFieldDefaults.ItemHeight)
    }

    @Test
    fun scrollField_customItemHeight() {
        val itemHeight = 80.dp
        rule.setContent {
            ScrollFieldImpl(
                state = rememberScrollFieldState(itemCount = NonWrappingItemCount, index = 0),
                contentDescription = null,
                itemHeight = itemHeight,
            )
        }

        assertDistanceBetweenItemCenters(itemHeight)
    }

    @Test
    fun scrollField_setProgressSemantics() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 3)
            ScrollField(state = state, contentDescription = null)
        }

        val scrollFieldNode =
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

        val rangeInfo =
            scrollFieldNode
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertThat(rangeInfo).isNotNull()
        val initialProgress = rangeInfo!!.current

        scrollFieldNode.performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(initialProgress + 1f)
        }
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(4)
        scrollFieldNode.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "4")
        )

        scrollFieldNode.performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(initialProgress)
        }
        rule.waitForIdle()
        assertThat(state.selectedOption).isEqualTo(3)
        scrollFieldNode.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3")
        )
    }

    @Test
    fun scrollField_customAccessibilityDescription() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 5)
            ScrollField(
                state = state,
                contentDescription = null,
                fieldAccessibilityDescription = { index -> "Option $index" },
            )
        }

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Option 5"))
    }

    @Test
    fun scrollFieldState_targetOption() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            ScrollField(state = state, contentDescription = null)
        }

        assertThat(state.targetOption).isEqualTo(0)

        // Initiate a scroll
        rule.mainClock.autoAdvance = false
        val scrollFieldNode =
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

        val rangeInfo =
            scrollFieldNode
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ProgressBarRangeInfo)

        // Use SetProgress to scroll forward by 1 page (which should result in option 1)
        scrollFieldNode.performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(rangeInfo!!.current + 1f)
        }

        // Advance the clock slightly to start the animation but not finish it
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        // targetOption should instantly update to 1, even if the animation hasn't settled yet
        assertThat(state.targetOption).isEqualTo(1)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertThat(state.targetOption).isEqualTo(1)
        assertThat(state.selectedOption).isEqualTo(1)
    }

    @Test
    fun scrollField_keyboardNavigation() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 3)
            ScrollField(state = state, contentDescription = null)
        }

        val scrollFieldNode =
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

        scrollFieldNode.requestFocus()
        scrollFieldNode.assertIsFocused()
        rule.waitForIdle()

        scrollFieldNode.performKeyInput { pressKey(Key.DirectionDown) }
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(4)

        scrollFieldNode.performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(3)
    }

    @Test
    fun scrollField_contentDescription() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 5)
            ScrollField(state = state, contentDescription = "Test description")
        }

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assertContentDescriptionEquals("Test description")
    }

    @Test
    fun scrollFieldState_setSelectedOption() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            ScrollField(state = state, contentDescription = null)
        }

        assertThat(state.selectedOption).isEqualTo(0)

        rule.runOnIdle { state.selectedOption = 5 }
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(5)

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "5"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun scrollFieldState_invalidItemCount() {
        ScrollFieldState(PagerState(0) { 100 }, itemCount = 0)
    }

    @Test
    fun scrollFieldState_scrollToOption_coerced() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 5)
            ScrollField(state = state, contentDescription = null)
        }

        rule.runOnIdle { kotlinx.coroutines.runBlocking { state.scrollToOption(20) } }
        rule.waitForIdle()
        assertThat(state.selectedOption).isEqualTo(9)

        rule.runOnIdle { kotlinx.coroutines.runBlocking { state.scrollToOption(-5) } }
        rule.waitForIdle()
        assertThat(state.selectedOption).isEqualTo(0)
    }

    @Test
    fun scrollFieldState_animateScrollToOption_coerced() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        lateinit var scope: CoroutineScope

        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 5)
            scope = rememberCoroutineScope()
            ScrollField(state = state, contentDescription = null)
        }

        scope.launch { state.animateScrollToOption(20) }

        rule.waitForIdle()
        assertThat(state.selectedOption).isEqualTo(9)
    }

    @Test
    fun scrollField_rememberState_coercedIndex() {
        val itemCount = 10
        lateinit var stateHigh: ScrollFieldState
        lateinit var stateLow: ScrollFieldState
        rule.setContent {
            stateHigh = rememberScrollFieldState(itemCount = itemCount, index = 20)
            stateLow = rememberScrollFieldState(itemCount = itemCount, index = -5)
        }

        assertThat(stateHigh.selectedOption).isEqualTo(9)
        assertThat(stateLow.selectedOption).isEqualTo(0)
    }

    @Test
    fun scrollField_selectionAnimationSpec_propagated() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        var capturedSpec: FiniteAnimationSpec<Float>? = null
        val customSpec = tween<Float>(durationMillis = 500)

        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            ScrollField(
                state = state,
                contentDescription = null,
                selectionAnimationSpec = customSpec,
                field = { index, selected, _ ->
                    capturedSpec = LocalSelectionAnimationSpec.current
                    ScrollFieldDefaults.Item(
                        index = index,
                        selected = selected,
                        enabled = true,
                        colors = ScrollFieldDefaults.colors(),
                    )
                },
            )
        }

        assertThat(capturedSpec).isEqualTo(customSpec)
    }

    @Test
    fun scrollField_overshootSelectionAnimationSpec() {
        val itemCount = 10
        lateinit var state: ScrollFieldState
        var capturedSpec: FiniteAnimationSpec<Float>? = null
        var maxSelectionFraction = 0f
        lateinit var scope: CoroutineScope
        lateinit var expectedOvershootSpec: FiniteAnimationSpec<Float>

        rule.mainClock.autoAdvance = false

        rule.setContent {
            scope = rememberCoroutineScope()
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            expectedOvershootSpec = ScrollFieldDefaults.overshootSelectionAnimationSpec
            ScrollField(
                state = state,
                contentDescription = null,
                selectionAnimationSpec = expectedOvershootSpec,
                field = { index, selected, enabled ->
                    capturedSpec = LocalSelectionAnimationSpec.current
                    val selectionFraction by
                        animateFloatAsState(
                            targetValue = if (selected) 1f else 0f,
                            animationSpec =
                                LocalSelectionAnimationSpec.current ?: expectedOvershootSpec,
                        )
                    if (index == 1) {
                        maxSelectionFraction = maxOf(maxSelectionFraction, selectionFraction)
                    }
                    ScrollFieldDefaults.Item(
                        index = index,
                        selected = selected,
                        enabled = true,
                        colors = ScrollFieldDefaults.colors(),
                    )
                },
            )
        }

        assertThat(capturedSpec).isEqualTo(expectedOvershootSpec)

        scope.launch { state.animateScrollToOption(1) }

        // Advance the clock frame by frame (100 frames = 1600ms) to ensure
        // the page scroll transition finishes and the spring animation reaches its peak
        repeat(100) {
            rule.mainClock.advanceTimeBy(16)
        }

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(1)
        assertThat(maxSelectionFraction).isGreaterThan(1.0f)
    }

    @Test
    fun scrollField_flingBehavior_maxFlingItems() {
        val itemCount = 100
        lateinit var state: ScrollFieldState

        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            ScrollField(
                state = state,
                contentDescription = null,
                modifier =
                    Modifier.size(width = 100.dp, height = ScrollFieldDefaults.ScrollFieldHeight),
                flingBehavior = ScrollFieldDefaults.flingBehavior(state = state, maxFlingItems = 1),
            )
        }

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .performTouchInput {
                swipeWithVelocity(
                    start = Offset(centerX, centerY + 24.dp.toPx()),
                    end = Offset(centerX, centerY - 24.dp.toPx()),
                    endVelocity = 1500.dp.toPx(),
                )
            }
        rule.waitForIdle()

        assertThat(state.selectedOption).isEqualTo(1)
        assertThat(state.pagerState.currentPageOffsetFraction).isEqualTo(0f)
    }

    @Test
    fun scrollField_flingBehavior_multiItemFling() {
        val itemCount = 100
        lateinit var state: ScrollFieldState

        rule.setContent {
            state = rememberScrollFieldState(itemCount = itemCount, index = 0)
            ScrollField(
                state = state,
                contentDescription = null,
                modifier =
                    Modifier.size(width = 100.dp, height = ScrollFieldDefaults.ScrollFieldHeight),
                flingBehavior =
                    ScrollFieldDefaults.flingBehavior(state = state, maxFlingItems = 25),
            )
        }

        rule
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .performTouchInput {
                swipeWithVelocity(
                    start = Offset(centerX, centerY + 24.dp.toPx()),
                    end = Offset(centerX, centerY - 24.dp.toPx()),
                    endVelocity = 1500.dp.toPx(),
                )
            }
        rule.waitForIdle()

        assertThat(state.selectedOption).isGreaterThan(1)
        assertThat(state.pagerState.currentPageOffsetFraction).isEqualTo(0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun scrollField_flingBehavior_invalidMaxFlingItems() {
        rule.setContent {
            ScrollFieldDefaults.flingBehavior(
                state = rememberScrollFieldState(itemCount = 100),
                maxFlingItems = 0,
            )
        }
    }

    private fun assertDistanceBetweenItemCenters(expected: Dp) {
        val selectedBounds =
            rule.onNodeWithText("00", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val nextBounds =
            rule.onNodeWithText("01", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val selectedCenter = (selectedBounds.top + selectedBounds.bottom) / 2
        val nextCenter = (nextBounds.top + nextBounds.bottom) / 2
        (nextCenter - selectedCenter).assertIsEqualTo(expected, "distance between item centers")
    }
}

// Enough items that the wheel doesn't wrap around on screen, so each item's text is shown only once
// and onNodeWithText finds a single node.
private const val NonWrappingItemCount = 30
