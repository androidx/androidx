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

package androidx.wear.compose.foundation.lazy

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalReduceMotion
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class TransformingLazyColumnItemAnimationTest {

    @get:Rule val rule = createComposeRule()

    private val containerSize = 200.dp
    private val itemSize = 80.dp
    private val frameDuration = 16L
    private val animationDuration = 160L // 10 frames for easy math
    private val listTag = "list"
    private val tolerancePx = 1.5f
    private val tolerance: Dp
        get() = maxOf(0.5.dp, with(rule.density) { tolerancePx.toDp() })

    private val animationSpec =
        tween<IntOffset>(durationMillis = animationDuration.toInt(), easing = LinearEasing)

    @Before
    fun setUp() {
        rule.mainClock.autoAdvance = false
    }

    @Test
    fun reorder_reverseLayout_animatesCorrectly() {
        // Set up 2 items in reverse layout (Item 0 at bottom 80dp, Item 1 at top 0dp)
        var list by mutableStateOf(listOf(0, 1))
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(80.dp)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(0.dp)

        // Trigger reorder
        rule.runOnUiThread { list = listOf(1, 0) }

        // Verify frame-by-frame smooth transitions
        onAnimationFrame { fraction ->
            val expectedY0 = 80.dp - (80.dp * fraction)
            val expectedY1 = 0.dp + (80.dp * fraction)
            rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(expectedY0)
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(expectedY1)
        }
    }

    @Test
    fun insertion_reverseLayout_heightTransformsSmoothly() {
        // Set up 1 item that scales dynamically based on scroll progress
        var list by mutableStateOf(listOf(0))
        val containerHeight = 300.dp
        val baseHeight = 100.dp
        val heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val fraction = progress.topOffsetFraction
                if (fraction.isNaN()) height
                else {
                    val scale = 0.6f + 0.4f * (1f - 2f * abs(fraction - 0.5f))
                    (height * scale).roundToInt()
                }
            }
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(width = 100.dp, height = containerHeight),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.transformedHeight(heightProvider) // Outer (handles layout spacing)
                            .requiredSize(width = 100.dp, height = baseHeight) // Inner (base size)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.waitForIdle()

        // Insert Item 1 at the top, pushing Item 0 downwards
        rule.runOnUiThread { list = listOf(1, 0) }

        // Verify that Item 0's position transitions smoothly without bouncing
        var previousY = Dp.Unspecified
        onAnimationFrame { fraction ->
            val y =
                rule.onNodeWithTag("item_0").fetchSemanticsNode().positionInRoot.y.let {
                    with(rule.density) { it.toDp() }
                }
            if (previousY != Dp.Unspecified) {
                val yDelta = abs(y.value - previousY.value)
                // A threshold of 15dp per frame (at 60Hz/16ms) is a heuristic that safely exceeds
                // the maximum expected velocity of a smooth spring animation (typically <
                // 8dp/frame),
                // while unequivocally catching any sudden layout leaps or "pops" (which exceed
                // 20dp+).
                assertWithMessage("Position jumped abruptly by $yDelta dp at fraction $fraction")
                    .that(yDelta)
                    .isLessThan(15f)
            }
            previousY = y
        }
    }

    @Test
    fun deletion_offscreenItem_scrollProgressKeepsAnimating() {
        // Set up 4 items where the boundary Item 2 is scaled down and partially offscreen
        var list by mutableStateOf(listOf(0, 1, 2, 3))
        val heightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
            { height, progress ->
                val fraction = progress.topOffsetFraction
                if (fraction.isNaN()) height
                else {
                    val scale = 0.5f + 0.5f * (1f - fraction)
                    (height * scale).roundToInt()
                }
            }
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = false,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.transformedHeight(heightProvider)
                            .requiredSize(width = 80.dp, height = itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(80.dp)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(144.dp)

        // Delete Item 0, forcing Item 1, 2, and 3 to slide up
        rule.runOnUiThread { list = listOf(1, 2, 3) }

        // Verify that incoming Item 3's position transitions smoothly (proving Item 2 scaled
        // smoothly)
        var previousY3 = Dp.Unspecified
        onAnimationFrame { fraction ->
            if (fraction > 0f) {
                val y3 =
                    rule.onNodeWithTag("item_3").fetchSemanticsNode().positionInRoot.y.let {
                        with(rule.density) { it.toDp() }
                    }
                if (previousY3 != Dp.Unspecified) {
                    val y3Delta = abs(y3.value - previousY3.value)
                    // A threshold of 15dp per frame (at 60Hz/16ms) is a heuristic that safely
                    // exceeds
                    // the maximum expected velocity of a smooth spring animation (typically <
                    // 8dp/frame),
                    // while unequivocally catching any sudden layout leaps or "pops" (which exceed
                    // 20dp+).
                    assertWithMessage("Item 3 position jumped by $y3Delta dp at fraction $fraction")
                        .that(y3Delta)
                        .isLessThan(15f)
                }
                previousY3 = y3
            }
        }
    }

    @Test
    fun reorder_multipleItems_animatesSmoothly() {
        // Set up 4 items in standard layout
        var list by mutableStateOf(listOf(0, 1, 2, 3))
        val localItemSize = 50.dp
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = false,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = 80.dp, height = localItemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(50.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(100.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_3").assertTopPositionInRootIsEqualTo(150.dp, tolerance = 1.5.dp)

        // Trigger massive multi-item reorder (complete reverse)
        rule.runOnUiThread { list = listOf(3, 2, 1, 0) }

        // Verify frame-by-frame smooth transitions for all 4 items
        onAnimationFrame { fraction ->
            val expectedY0 = 0.dp + (150.dp * fraction)
            val expectedY1 = 50.dp + (50.dp * fraction)
            val expectedY2 = 100.dp - (50.dp * fraction)
            val expectedY3 = 150.dp - (150.dp * fraction)
            rule
                .onNodeWithTag("item_0")
                .assertTopPositionInRootIsEqualTo(expectedY0, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_1")
                .assertTopPositionInRootIsEqualTo(expectedY1, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_2")
                .assertTopPositionInRootIsEqualTo(expectedY2, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_3")
                .assertTopPositionInRootIsEqualTo(expectedY3, tolerance = 1.5.dp)
        }
    }

    @Test
    fun reorder_multipleItemsInReverseLayout_animatesSmoothly() {
        // Set up 4 items in reverse layout (Item 0 at bottom, Item 3 at top)
        var list by mutableStateOf(listOf(0, 1, 2, 3))
        val localItemSize = 50.dp
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = 80.dp, height = localItemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(150.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(100.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(50.dp, tolerance = 1.5.dp)
        rule.onNodeWithTag("item_3").assertTopPositionInRootIsEqualTo(0.dp, tolerance = 1.5.dp)

        // Trigger massive multi-item reorder (complete reverse)
        rule.runOnUiThread { list = listOf(3, 2, 1, 0) }

        // Verify frame-by-frame smooth transitions in reverse layout
        onAnimationFrame { fraction ->
            val expectedY0 = 150.dp - (150.dp * fraction)
            val expectedY1 = 100.dp - (50.dp * fraction)
            val expectedY2 = 50.dp + (50.dp * fraction)
            val expectedY3 = 0.dp + (150.dp * fraction)
            rule
                .onNodeWithTag("item_0")
                .assertTopPositionInRootIsEqualTo(expectedY0, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_1")
                .assertTopPositionInRootIsEqualTo(expectedY1, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_2")
                .assertTopPositionInRootIsEqualTo(expectedY2, tolerance = 1.5.dp)
            rule
                .onNodeWithTag("item_3")
                .assertTopPositionInRootIsEqualTo(expectedY3, tolerance = 1.5.dp)
        }
    }

    @Test
    fun multipleAdditionsAndDeletions_standardLayout_animatesSmoothly() {
        // Set up 3 items in standard layout
        var list by mutableStateOf(listOf(0, 1, 2))
        val localItemSize = 50.dp
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = false,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = 80.dp, height = localItemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        // Ensure the tolerance is larger than 1px, 0.5px is too small at densities below 2.0f
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(50.dp, tolerance)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(100.dp, tolerance)

        // Delete Item 0 & 1, insert Item 3 at the top
        rule.runOnUiThread { list = listOf(3, 2) }

        // Verify that Item 2 slides up smoothly to fill the gap
        onAnimationFrame { fraction ->
            val expectedY2 = 100.dp - (50.dp * fraction)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(expectedY2, tolerance)
        }
    }

    @Test
    fun multipleAdditionsAndDeletions_reverseLayout_animatesSmoothly() {
        // Set up 3 items bottom-aligned in reverse layout
        var list by mutableStateOf(listOf(0, 1, 2))
        val localItemSize = 50.dp
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                reverseLayout = true,
                verticalArrangement = Arrangement.Bottom,
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = 80.dp, height = localItemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(150.dp, tolerance = 1.dp)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(100.dp, tolerance = 1.dp)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(50.dp, tolerance = 1.dp)

        // Delete Item 0 & 1, insert Item 3 at the top
        rule.runOnUiThread { list = listOf(3, 2) }

        // Verify that Item 2 slides down smoothly to fill the gap
        onAnimationFrame { fraction ->
            val expectedY2 = 50.dp + (50.dp * fraction)
            rule
                .onNodeWithTag("item_2")
                .assertTopPositionInRootIsEqualTo(expectedY2, tolerance = 1.dp)
        }
    }

    @Test
    fun dispatchRawDelta_doesNotAnimatePlacement() {
        val state = TransformingLazyColumnState()
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(5, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(80.dp, tolerance)

        // Scroll without a scroll {} block, as done by nested scrolling (onPostScroll), so
        // isScrollInProgress stays false.
        rule.runOnUiThread {
            assertThat(state.isScrollInProgress).isFalse()
            val consumed = state.dispatchRawDelta(with(rule.density) { 40.dp.toPx() })
            assertThat(consumed).isNonZero()
        }

        // The scroll offset change must be applied immediately and not be animated.
        onAnimationFrame { _ ->
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(40.dp, tolerance)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(120.dp, tolerance)
        }
    }

    @Test
    fun dispatchRawDelta_thenDeletion_animatesSmoothly() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4))
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 40.dp.toPx() }) }
        rule.waitForIdle()
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(120.dp, tolerance)

        // Delete Item 1, Item 2 should slide up into its place.
        rule.runOnUiThread { list = listOf(0, 2, 3, 4) }

        onAnimationFrame { fraction ->
            val expectedY2 = 120.dp - (80.dp * fraction)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(expectedY2, tolerance)
        }
    }

    @Test
    fun dispatchRawDelta_duringPlacementAnimation_keepsAnimating() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4))
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(160.dp, tolerance)

        // Delete Item 1, Item 2 starts sliding up from 160dp to 80dp.
        rule.runOnUiThread { list = listOf(0, 2, 3, 4) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(animationDuration / 2)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(120.dp, tolerance)

        // Scroll by 20dp in the middle of the animation. The scroll is applied immediately and the
        // running animation continues towards the scrolled target (80dp - 20dp).
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 20.dp.toPx() }) }
        rule.waitForIdle()
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(100.dp, tolerance)

        rule.mainClock.advanceTimeBy(animationDuration / 2)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(60.dp, tolerance)
    }

    @Test
    fun dispatchRawDelta_revealedItem_isNotAnimated() {
        val state = TransformingLazyColumnState()
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(6, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_3").assertDoesNotExist()

        // Scroll Item 0 out and Item 3 in.
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 100.dp.toPx() }) }

        onAnimationFrame { _ ->
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo((-20).dp, tolerance)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(60.dp, tolerance)
            rule.onNodeWithTag("item_3").assertTopPositionInRootIsEqualTo(140.dp, tolerance)
        }
    }

    @Test
    fun dispatchRawDelta_doesNotRedrawAnimatedItems() {
        rule.mainClock.autoAdvance = true
        val state = TransformingLazyColumnState()
        var draws = 0
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(10, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .drawBehind { if (key == 1) draws++ }
                    )
                }
            }
        }
        rule.waitForIdle()
        draws = 0

        // Nested scrolling dispatches a raw delta for every pointer move. Moving an item should
        // only move its layer and not invalidate its content.
        val step = with(rule.density) { 2.dp.toPx() }
        repeat(10) {
            rule.runOnUiThread { state.dispatchRawDelta(step) }
            rule.waitForIdle()
        }
        assertThat(draws).isEqualTo(0)
    }

    @Test
    fun dispatchRawDelta_reverse_revealedItem_isNotAnimated() {
        val state = TransformingLazyColumnState()
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(6, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        // Scroll Item 0 out and let any animation settle.
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 100.dp.toPx() }) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(animationDuration * 2)
        rule.waitForIdle()
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo((-20).dp, tolerance)

        // Scroll back, revealing Item 0 at the top.
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { -100.dp.toPx() }) }

        onAnimationFrame { _ ->
            rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(80.dp, tolerance)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun dispatchRawDelta_scrolledOutItem_isNotAnimatedAway() {
        val state = TransformingLazyColumnState()
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize).testTag(listTag),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(6, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = containerSize, height = itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .background(if (key == 0) Color.Red else Color.Blue)
                    )
                }
            }
        }

        // Scroll Item 0 (red) fully out. Item 1 (blue) is now at [-20dp, 60dp].
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 100.dp.toPx() }) }

        // Item 0 must not be drawn sliding out on top of Item 1.
        onAnimationFrame { _ -> assertThat(colorAt(10.dp)).isEqualTo(Color.Blue) }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun dispatchRawDelta_duringFadeOut_movesFadingItemWithContent() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4, 5))
        val fadeOutDuration = 1000
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize).testTag(listTag),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = containerSize, height = itemSize)
                            .animateItem(
                                fadeInSpec = null,
                                placementSpec = null,
                                fadeOutSpec = tween(fadeOutDuration, easing = LinearEasing),
                            )
                            .background(if (key == 1) Color.Red else Color.Blue)
                    )
                }
            }
        }

        // Delete Item 1 (red). It fades out at [80dp, 160dp] while the other items snap.
        rule.runOnUiThread { list = listOf(0, 2, 3, 4, 5) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(fadeOutDuration / 2L)
        rule.waitForIdle()
        assertThat(colorAt(140.dp)).isNotEqualTo(Color.Blue)

        // Scroll by 40dp during the fade out. The fading item moves with the content to
        // [40dp, 120dp].
        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 40.dp.toPx() }) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        assertThat(colorAt(140.dp)).isEqualTo(Color.Blue)
        assertThat(colorAt(60.dp)).isNotEqualTo(Color.Blue)
    }

    @Test
    fun deletion_firstItemAtTop_animatesSmoothly() {
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4))
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(80.dp, tolerance)

        rule.runOnUiThread { list = listOf(1, 2, 3, 4) }

        onAnimationFrame { fraction ->
            val expectedY1 = 80.dp - (80.dp * fraction)
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(expectedY1, tolerance)
        }
    }

    @Test
    fun dispatchRawDelta_withTransformedHeights_doesNotAnimate() {
        val state = TransformingLazyColumnState()
        rule.setContent { TransformedItemsList(state) }
        rule.waitForIdle()

        rule.runOnUiThread { state.dispatchRawDelta(with(rule.density) { 30.dp.toPx() }) }

        assertPositionsDoNotChangeOverAnimation()
    }

    @Test
    fun scrollBy_withTransformedHeights_doesNotAnimateAfterScrollEnds() {
        val state = TransformingLazyColumnState()
        rule.setContent { TransformedItemsList(state) }
        rule.waitForIdle()

        rule.runOnIdle { runBlocking { state.scrollBy(with(rule.density) { 30.dp.toPx() }) } }

        assertPositionsDoNotChangeOverAnimation()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun fadeInSpec_animatesInsertedItemAlphaProgressively() {
        var list by mutableStateOf(listOf(1, 2, 3))
        // Without a key, firstLayoutItemProvider anchors newly inserted index 0 at the top of
        // the viewport on every layout pass instead of matching existing key 1 and pushing index 0
        // off-screen above.
        val firstLayoutItemProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 0,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 0,
            )
        }
        val topItemCenterY = itemSize / 2
        rule.setContent {
            TransformingLazyColumn(
                modifier =
                    Modifier.requiredSize(containerSize).background(Color.White).testTag(listTag),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                firstLayoutItemProvider = firstLayoutItemProvider,
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(width = containerSize, height = itemSize)
                            .animateItem(
                                fadeInSpec =
                                    tween(
                                        durationMillis = animationDuration.toInt(),
                                        easing = LinearEasing,
                                    ),
                                placementSpec = null,
                                fadeOutSpec = null,
                            )
                            .background(if (key == 0) Color.Red else Color.Blue)
                    )
                }
            }
        }
        rule.waitForIdle()
        assertThat(colorAt(topItemCenterY)).isEqualTo(Color.Blue)

        rule.runOnUiThread { list = listOf(0, 1, 2, 3) }
        rule.waitForIdle()
        assertThat(colorAt(topItemCenterY)).isEqualTo(Color.White)

        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(animationDuration / 2)
        rule.waitForIdle()

        val midColor = colorAt(topItemCenterY)
        assertThat(midColor).isNotEqualTo(Color.White)
        assertThat(midColor).isNotEqualTo(Color.Red)
        assertThat(midColor).isNotEqualTo(Color.Blue)
        assertThat(midColor.red).isWithin(0.05f).of(1f)
        assertThat(midColor.green).isWithin(0.15f).of(0.5f)
        assertThat(midColor.blue).isWithin(0.15f).of(0.5f)

        rule.mainClock.advanceTimeBy(animationDuration)
        rule.waitForIdle()

        assertThat(colorAt(topItemCenterY)).isEqualTo(Color.Red)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun fadeOutSpec_reverseLayout_drawsDisappearingItemAtMirroredVisualYAndCleansUp() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf(listOf(0, 1, 2))
        val localItemSize = 60.dp
        val item0ProbeY = containerSize - localItemSize / 2
        val item1LowerProbeY = containerSize - localItemSize - localItemSize / 6
        val item2ProbeY = containerSize - localItemSize * 2 - localItemSize / 2
        val topBackgroundProbeY = (containerSize - localItemSize * 3) / 2
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier =
                    Modifier.requiredSize(containerSize).background(Color.Black).testTag(listTag),
                reverseLayout = true,
                verticalArrangement =
                    Arrangement.spacedBy(space = 0.dp, alignment = Alignment.Bottom),
            ) {
                items(list, key = { it }) { key ->
                    val itemColor =
                        when (key) {
                            0 -> Color.Green
                            1 -> Color.Red
                            else -> Color.Blue
                        }
                    Box(
                        Modifier.requiredSize(width = containerSize, height = localItemSize)
                            .animateItem(
                                fadeInSpec = null,
                                placementSpec = null,
                                fadeOutSpec =
                                    tween(
                                        durationMillis = animationDuration.toInt(),
                                        easing = LinearEasing,
                                    ),
                            )
                            .background(itemColor)
                    )
                }
            }
        }
        rule.waitForIdle()
        assertThat(colorAt(item0ProbeY)).isEqualTo(Color.Green)
        assertThat(colorAt(item1LowerProbeY)).isEqualTo(Color.Red)
        assertThat(colorAt(item2ProbeY)).isEqualTo(Color.Blue)
        assertThat(colorAt(topBackgroundProbeY)).isEqualTo(Color.Black)

        // Delete key 1: with placementSpec = null, key 2 (Blue) immediately moves into [80, 140]
        // while key 1 (Red) fades out over [80, 140].
        rule.runOnUiThread { list = listOf(0, 2) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(animationDuration / 2)
        rule.waitForIdle()

        val midColor = colorAt(item1LowerProbeY)
        assertThat(midColor).isNotEqualTo(Color.Red)
        assertThat(midColor).isNotEqualTo(Color.Blue)
        assertThat(midColor).isNotEqualTo(Color.Green)
        assertThat(midColor).isNotEqualTo(Color.Black)
        assertThat(midColor.red).isWithin(0.15f).of(0.5f)
        assertThat(midColor.blue).isWithin(0.15f).of(0.5f)
        assertThat(midColor.green).isWithin(0.05f).of(0f)
        assertThat(colorAt(item0ProbeY)).isEqualTo(Color.Green)
        assertThat(colorAt(item2ProbeY)).isEqualTo(Color.Black)
        assertThat(colorAt(topBackgroundProbeY)).isEqualTo(Color.Black)

        rule.mainClock.advanceTimeBy(animationDuration)
        rule.waitForIdle()

        assertThat(colorAt(item1LowerProbeY)).isEqualTo(Color.Blue)
        assertThat(colorAt(item0ProbeY)).isEqualTo(Color.Green)
        assertThat(colorAt(item2ProbeY)).isEqualTo(Color.Black)

        rule.runOnIdle { requireNotNull(state.remeasurement).forceRemeasure() }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(state.animator.getAnimation(1)).isNull() }
    }

    @Test
    fun nullAnimationSpecs_skipsPlacementAndFadeAnimationsImmediately() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf(listOf(0, 1, 2, 3))
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(
                                fadeInSpec = null,
                                placementSpec = null,
                                fadeOutSpec = null,
                            )
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(itemSize, tolerance)

        rule.runOnUiThread { list = listOf(1, 2, 3) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.runOnIdle {
            assertThat(state.animator.getAnimation(0)).isNull()
            assertThat(state.animator.getAnimation(1)).isNull()
        }

        rule.runOnUiThread { list = listOf(1, 99, 2, 3) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        // After deleting 0, item_2 became the center anchor at itemSize (80.dp), so inserting 99
        // before it places item_99 at 0.dp and pushes item_1 off-screen above.
        rule.onNodeWithTag("item_99").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(itemSize, tolerance)
        rule.runOnIdle {
            assertThat(state.animator.getAnimation(99)).isNull()
            assertThat(state.animator.getAnimation(2)).isNull()
        }
    }

    @Test
    fun deletion_middleItem_neighborAboveDoesNotJump() {
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4))
        val localItemSize = 60.dp
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(localItemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(60.dp, tolerance)
        rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(120.dp, tolerance)

        rule.runOnUiThread { list = listOf(0, 2, 3, 4) }

        onAnimationFrame { fraction ->
            rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
            val expectedY2 = 120.dp - (60.dp * fraction)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(expectedY2, tolerance)
        }
    }

    @Test
    fun deletion_bottomItem_withTransformedHeights_animatesSmoothly() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf((0 until 6).toList())
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier =
                    Modifier.requiredSize(width = 100.dp, height = containerSize).testTag(listTag),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.transformedHeight(transformedHeightProvider)
                            .requiredSize(width = 100.dp, height = 60.dp)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { runBlocking { state.scrollToItem(5) } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag("item_5").assertIsDisplayed()
        val listTopY = rule.onNodeWithTag(listTag).fetchSemanticsNode().positionInRoot.y
        val initialY4 = rule.onNodeWithTag("item_4").fetchSemanticsNode().positionInRoot.y

        rule.runOnUiThread { list = (0 until 5).toList() }
        // rule.mainClock.autoAdvance is false (from @Before), so layoutInfo already exposes the
        // post-deletion target offset while the placement animation is still at frame 0.
        val targetY4 = rule.runOnIdle {
            listTopY + state.layoutInfo.visibleItems.first { it.key == 4 }.offset.toFloat()
        }
        assertThat(targetY4).isGreaterThan(initialY4)

        onAnimationFrame { fraction ->
            val y4 = rule.onNodeWithTag("item_4").fetchSemanticsNode().positionInRoot.y
            val expectedY4 = initialY4 + (targetY4 - initialY4) * fraction
            assertWithMessage("item_4 deviated from linear path at fraction $fraction")
                .that(abs(y4 - expectedY4))
                .isAtMost(tolerancePx)
        }
        rule.runOnIdle {
            val lastItem = state.layoutInfo.visibleItems.last()
            assertThat(lastItem.key).isEqualTo(4)
            assertThat(
                    abs(
                        lastItem.offset + lastItem.transformedHeight -
                            state.layoutInfo.viewportSize.height
                    )
                )
                .isAtMost(1)
        }
    }

    @Test
    fun animateItem_withFirstLayoutItemProvider_pinsTopItemWhileDisplacedItemAnimatesBelow() {
        var list by mutableStateOf(listOf(0, 1, 2, 3))
        val firstLayoutItemProvider = TransformingLazyColumnFirstLayoutItemProvider { _ ->
            TransformingLazyColumnFirstLayoutItemProvider.ItemInfo(
                index = 0,
                itemEdge = TransformingLazyColumnFirstLayoutItemProvider.ItemEdge.Start,
                offset = 0,
                key = 0,
            )
        }
        rule.setContent {
            TransformingLazyColumn(
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
                firstLayoutItemProvider = firstLayoutItemProvider,
            ) {
                items(list, key = { it }) { key ->
                    Box(
                        Modifier.requiredSize(itemSize)
                            .animateItem(placementSpec = animationSpec)
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(80.dp, tolerance)

        rule.runOnUiThread { list = listOf(0, 99, 1, 2, 3) }

        onAnimationFrame { fraction ->
            rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
            rule.onNodeWithTag("item_99").assertTopPositionInRootIsEqualTo(80.dp, tolerance)
            val expectedY1 = 80.dp + (80.dp * fraction)
            rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(expectedY1, tolerance)
        }
    }

    @Test
    fun animateItem_withPinnableContainer_pinnedOffscreenItemDeleted_doesNotCrash() {
        val state = TransformingLazyColumnState()
        var list by mutableStateOf((0 until 10).toList())
        var pinnableContainer: PinnableContainer? = null
        val composedKeys = mutableSetOf<Int>()
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                modifier = Modifier.requiredSize(containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(list, key = { it }) { key ->
                    if (key == 0) {
                        pinnableContainer = LocalPinnableContainer.current
                    }
                    DisposableEffect(key) {
                        composedKeys.add(key)
                        onDispose { composedKeys.remove(key) }
                    }
                    Box(
                        Modifier.requiredSize(width = containerSize, height = itemSize)
                            .animateItem(
                                placementSpec = animationSpec,
                                fadeOutSpec =
                                    tween(
                                        durationMillis = animationDuration.toInt(),
                                        easing = LinearEasing,
                                    ),
                            )
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.runOnIdle { requireNotNull(pinnableContainer).pin() }
        rule.runOnIdle { runBlocking { state.scrollToItem(5) } }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(composedKeys).contains(0)
            assertThat(state.layoutInfo.visibleItems.map { it.key }).doesNotContain(0)
            assertThat(state.animator.getAnimation(0)).isNotNull()
        }

        rule.runOnUiThread { list = (1 until 10).toList() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(animationDuration * 3)
        rule.waitForIdle()
        rule.runOnIdle { requireNotNull(state.remeasurement).forceRemeasure() }
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(composedKeys).doesNotContain(0)
            assertThat(state.animator.getAnimation(0)).isNull()
            val visibleItems = state.layoutInfo.visibleItems
            assertThat(visibleItems).isNotEmpty()
            for (i in 0 until visibleItems.size - 1) {
                assertThat(visibleItems[i + 1].index).isEqualTo(visibleItems[i].index + 1)
                assertThat(visibleItems[i + 1].offset)
                    .isEqualTo(visibleItems[i].offset + visibleItems[i].transformedHeight)
            }
        }
        rule.onNodeWithTag("item_5").assertIsDisplayed()
    }

    @Test
    fun localReduceMotion_disablesAnimateItemAndUpdatesWhenToggled() {
        val state = TransformingLazyColumnState()
        var reduceMotion by mutableStateOf(true)
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4))
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                TransformingLazyColumn(
                    state = state,
                    modifier = Modifier.requiredSize(containerSize),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    items(list, key = { it }) { key ->
                        Box(
                            Modifier.requiredSize(itemSize)
                                .animateItem(
                                    fadeInSpec =
                                        tween(
                                            durationMillis = animationDuration.toInt(),
                                            easing = LinearEasing,
                                        ),
                                    placementSpec = animationSpec,
                                    fadeOutSpec =
                                        tween(
                                            durationMillis = animationDuration.toInt(),
                                            easing = LinearEasing,
                                        ),
                                )
                                .testTag("item_$key")
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(itemSize, tolerance)

        rule.runOnUiThread { list = listOf(1, 2, 3, 4) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("item_1").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.runOnIdle {
            assertThat(state.animator.getAnimation(0)).isNull()
            assertThat(state.animator.getAnimation(1)).isNull()
        }

        rule.runOnUiThread { reduceMotion = false }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnUiThread { list = listOf(2, 3, 4) }

        onAnimationFrame { fraction ->
            val expectedY2 = itemSize - (itemSize * fraction)
            rule.onNodeWithTag("item_2").assertTopPositionInRootIsEqualTo(expectedY2, tolerance)
        }

        rule.runOnUiThread { reduceMotion = true }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnUiThread { list = listOf(3, 4) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("item_3").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        rule.runOnIdle {
            assertThat(state.animator.getAnimation(2)).isNull()
            assertThat(state.animator.getAnimation(3)).isNull()
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun upwardItemResize_withTransformedHeight_doesNotAnimateOrOverlapFollowingItem() {
        val state = TransformingLazyColumnState(initialAnchorItemIndex = 4)
        var item3Height by mutableStateOf(30.dp)
        setUpwardResizeContent(
            state = state,
            modifier = Modifier.background(Color.White).testTag(listTag),
            itemHeight = { upwardResizeHeight(it, item3Height) },
            itemModifier = { key ->
                Modifier.graphicsLayer {
                        val scale = symmetricScale(scrollProgress)
                        translationY = -size.height * (1f - scale) / 2f
                        scaleY = scale
                    }
                    .then(if (key == 3) Modifier.background(Color.Red) else Modifier)
            },
        )

        val initialItem2TopPx = itemTopPx(2)
        val initialItem4TopPx = itemTopPx(4)
        val initialItem3 = state.visibleItem(3)
        assertThat(initialItem3.transformedHeight).isLessThan(initialItem3.measuredHeight)

        // Grow upward-measured item 3 in place above anchor item 4.
        rule.runOnUiThread { item3Height = 90.dp }
        var expectedTopPx = Float.NaN
        var item2StartTopPx = Float.NaN
        var item2EndTopPx = Float.NaN
        onAnimationFrame { fraction ->
            if (fraction == 0f) {
                val grown = state.visibleItem(3)
                assertThat(grown.transformedHeight).isLessThan(grown.measuredHeight)
                assertThat(grown.transformedHeight).isGreaterThan(initialItem3.transformedHeight)
                expectedTopPx = grown.offset.toFloat()
            }
            assertNear(itemTopPx(3), expectedTopPx, "item_3 top at $fraction")
            assertNear(itemTopPx(4), initialItem4TopPx, "item_4 top at $fraction")
            // Item 3 must never draw over Item 4's region (starting at 70dp).
            assertWithMessage("pixel inside item_4 region at $fraction")
                .that(colorAt(85.dp))
                .isEqualTo(Color.White)

            val item2Top = itemTopPxOrNull(2)
            if (fraction == 0f && item2Top != null) item2StartTopPx = item2Top
            if (fraction == 1f && item2Top != null) item2EndTopPx = item2Top
        }
        // Item 2 (above item 3) did not change height and should still animate upward.
        assertNear(item2StartTopPx, initialItem2TopPx, "item_2 start top")
        assertThat(item2EndTopPx).isNotNaN()
        assertThat(item2EndTopPx).isLessThan(item2StartTopPx - tolerancePx)

        // Shrink item 3 back in place; it should also settle immediately without animating.
        val grownHeight = state.visibleItem(3).transformedHeight
        rule.runOnUiThread { item3Height = 30.dp }
        expectedTopPx = Float.NaN
        onAnimationFrame { fraction ->
            if (fraction == 0f) {
                val shrunk = state.visibleItem(3)
                assertThat(shrunk.transformedHeight).isLessThan(grownHeight)
                expectedTopPx = shrunk.offset.toFloat()
            }
            assertNear(itemTopPx(3), expectedTopPx, "shrunk item_3 top at $fraction")
            assertNear(itemTopPx(4), initialItem4TopPx, "item_4 top on shrink at $fraction")
        }
    }

    @Test
    fun upwardItemHeightGrowth_reverseLayout_doesNotOverlapFollowingItem() {
        val state = TransformingLazyColumnState(initialAnchorItemIndex = 4)
        var item3Height by mutableStateOf(30.dp)
        setUpwardResizeContent(
            state = state,
            reverseLayout = true,
            itemHeight = { upwardResizeHeight(it, item3Height) },
        )

        val containerHeightPx = with(rule.density) { containerSize.roundToPx() }
        val initialHeight = state.visibleItem(3).transformedHeight
        val initialVisualTopPx = itemTopPx(3)

        rule.runOnUiThread { item3Height = 90.dp }
        var expectedVisualTopPx = Float.NaN
        onAnimationFrame { fraction ->
            if (fraction == 0f) {
                val grown = state.visibleItem(3)
                assertThat(grown.transformedHeight).isGreaterThan(initialHeight)
                expectedVisualTopPx =
                    (containerHeightPx - grown.offset - grown.transformedHeight).toFloat()
                assertNear(expectedVisualTopPx, initialVisualTopPx, "item_3 reverse visual top")
            }
            assertNear(itemTopPx(3), expectedVisualTopPx, "item_3 visual top at $fraction")
        }
    }

    @Test
    fun upwardItemHeightGrowthAndMove_animatesOnlyBottomEdgeDelta() {
        val state = TransformingLazyColumnState(initialAnchorItemIndex = 4)
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4, 5))
        var item3Height by mutableStateOf(30.dp)
        setUpwardResizeContent(
            state = state,
            keys = { list },
            heightProvider = ::bottomScaledHeight,
            itemHeight = { upwardResizeHeight(it, 30.dp) },
            itemModifier = { key ->
                if (key == 3) {
                    // Read item3Height during measure so list + resize always apply in one pass.
                    Modifier.layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, item3Height.roundToPx()) { placeable.place(0, 0) }
                    }
                } else {
                    Modifier
                }
            },
        )

        val containerHeightPx = with(rule.density) { containerSize.roundToPx() }
        val item4TopPx = itemTopPx(4)
        val initialItem3 = state.visibleItem(3)
        val previousBottom = initialItem3.offset + initialItem3.transformedHeight
        assertNear(previousBottom.toFloat(), item4TopPx, "initial item_3 bottom flush with item_4")

        // Insert a 20dp item below item 3 and grow item 3 across a scaling gradient; only the
        // resize height change evaluated at the previous bottom edge should be compensated.
        rule.runOnUiThread {
            list = listOf(0, 1, 2, 3, 99, 4, 5)
            item3Height = 80.dp
        }
        var startTopPx = Float.NaN
        var finalTopPx = Float.NaN
        onAnimationFrame { fraction ->
            if (fraction == 0f) {
                val grown = state.visibleItem(3)
                val heightAtOldBottom =
                    bottomScaledHeight(
                        grown.measuredHeight,
                        TransformingLazyColumnItemScrollProgress.upwardMeasuredItemScrollProgress(
                            offset = previousBottom,
                            height = grown.measuredHeight,
                            containerHeight = containerHeightPx,
                        ),
                    )
                assertThat(heightAtOldBottom).isGreaterThan(grown.transformedHeight)
                finalTopPx = grown.offset.toFloat()
                startTopPx = (previousBottom - heightAtOldBottom).toFloat()
                assertThat(startTopPx).isGreaterThan(finalTopPx + tolerancePx)
            }
            assertNear(
                itemTopPx(3),
                startTopPx + (finalTopPx - startTopPx) * fraction,
                "item_3 top at $fraction",
            )
        }
    }

    @Test
    fun upwardItemMoveThenMidAnimationGrowth_animatesSmoothlyWithoutOverlap() {
        val state = TransformingLazyColumnState(initialAnchorItemIndex = 4)
        var list by mutableStateOf(listOf(0, 1, 2, 3, 4, 5))
        var item3Height by mutableStateOf(60.dp)
        setUpwardResizeContent(
            state = state,
            keys = { list },
            itemHeight = { key ->
                when (key) {
                    3 -> item3Height
                    4 -> 30.dp
                    5 -> 100.dp
                    else -> 40.dp
                }
            },
        )
        val initialItem3Height = state.visibleItem(3).transformedHeight
        val initialTopPx = itemTopPx(3)

        // Push item 3 upward into the top transition zone without changing its measuredHeight;
        // it must still animate linearly from its previous top even though transformedHeight
        // shrank.
        rule.runOnUiThread { list = listOf(0, 1, 2, 3, 99, 4, 5) }
        var moveStartTime = 0L
        var midTargetTopPx = Float.NaN
        onAnimationFrame(duration = animationDuration / 2) { halfFraction ->
            if (halfFraction == 0f) {
                moveStartTime = rule.mainClock.currentTime
                val moved = state.visibleItem(3)
                assertThat(moved.transformedHeight).isLessThan(initialItem3Height)
                midTargetTopPx = moved.offset.toFloat()
            }
            val expectedTopPx = initialTopPx + (midTargetTopPx - initialTopPx) * (halfFraction / 2f)
            assertNear(itemTopPx(3), expectedTopPx, "item_3 top during move at $halfFraction")
        }

        // Grow item 3 mid-animation; compensation must use static targetTransformedHeight so the
        // running linear tween continues uninterrupted without a frame-0 jump or overlap.
        rule.runOnUiThread { item3Height = 100.dp }
        var finalTargetTopPx = Float.NaN
        onAnimationFrame(duration = animationDuration / 2) { fraction ->
            if (fraction == 0f) {
                finalTargetTopPx = state.visibleItem(3).offset.toFloat()
            }
            val totalProgress =
                ((rule.mainClock.currentTime - moveStartTime).toFloat() / animationDuration)
                    .coerceIn(0f, 1f)
            val expectedTopPx =
                finalTargetTopPx + (initialTopPx - midTargetTopPx) * (1f - totalProgress)
            assertNear(itemTopPx(3), expectedTopPx, "item_3 top after resize at $fraction")
        }
    }

    @Test
    fun upwardItemHeightGrowth_topPinnedFitsScreen_doesNotJumpOffscreen() {
        var item0Height by mutableStateOf(30.dp)
        var startPadding by mutableStateOf(0.dp)
        setUpwardResizeContent(
            keys = { listOf(0, 1) },
            heightProvider = null,
            contentPadding = { PaddingValues(start = startPadding) },
            itemHeight = { if (it == 0) item0Height else 60.dp },
        )
        rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)

        // Grow top-pinned upward item 0 while also changing crossAxisOffset (delta.y == 0).
        rule.runOnUiThread {
            item0Height = 70.dp
            startPadding = 10.dp
        }
        onAnimationFrame { _ ->
            rule.onNodeWithTag("item_0").assertTopPositionInRootIsEqualTo(0.dp, tolerance)
        }
    }

    @Test
    fun upwardItemHeightGrowth_topPinnedWithTransformedHeight_doesNotJumpOffscreen() {
        val state = TransformingLazyColumnState()
        var item0Height by mutableStateOf(30.dp)
        setUpwardResizeContent(
            state = state,
            keys = { listOf(0, 1) },
            heightProvider = ::bottomScaledHeight,
            itemHeight = { if (it == 0) item0Height else 60.dp },
        )
        val initialOffset = state.visibleItem(0).offset
        val initialTopPx = itemTopPx(0)

        // With transformedHeight, pinToStart()'s gradientDescent can leave a non-zero top-edge
        // residual; compensation must not amplify it into an offscreen jump.
        rule.runOnUiThread { item0Height = 100.dp }
        var targetOffsetPx = Float.NaN
        onAnimationFrame { fraction ->
            if (fraction == 0f) {
                val newOffset = state.visibleItem(0).offset
                assertThat(newOffset).isNotEqualTo(initialOffset)
                targetOffsetPx = newOffset.toFloat()
            }
            val expectedTopPx = initialTopPx + (targetOffsetPx - initialTopPx) * fraction
            assertNear(itemTopPx(0), expectedTopPx, "top-pinned item_0 at $fraction")
        }
    }

    private fun upwardResizeHeight(key: Int, item3Height: Dp): Dp =
        when (key) {
            3 -> item3Height
            4 -> 60.dp
            5 -> 80.dp
            99 -> 20.dp
            else -> 40.dp
        }

    private fun TransformingLazyColumnState.visibleItem(index: Int) = rule.runOnIdle {
        layoutInfo.visibleItems.first { it.index == index }
    }

    private fun itemTopPx(key: Int): Float =
        rule.onNodeWithTag("item_$key").fetchSemanticsNode().positionInRoot.y

    private fun itemTopPxOrNull(key: Int): Float? =
        rule.onAllNodesWithTag("item_$key").fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y

    private fun assertNear(actual: Float, expected: Float, message: String) {
        assertWithMessage(message).that(abs(actual - expected)).isAtMost(tolerancePx)
    }

    private fun setUpwardResizeContent(
        state: TransformingLazyColumnState = TransformingLazyColumnState(),
        keys: () -> List<Int> = { listOf(0, 1, 2, 3, 4, 5) },
        itemHeight: (Int) -> Dp,
        modifier: Modifier = Modifier,
        reverseLayout: Boolean = false,
        contentPadding: () -> PaddingValues = { PaddingValues() },
        heightProvider: ((Int, TransformingLazyColumnItemScrollProgress) -> Int)? =
            transformedHeightProvider,
        itemModifier: TransformingLazyColumnItemScope.(Int) -> Modifier = { Modifier },
    ) {
        rule.setContent {
            TransformingLazyColumn(
                state = state,
                reverseLayout = reverseLayout,
                contentPadding = contentPadding(),
                modifier = modifier.requiredSize(width = 100.dp, height = containerSize),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(keys(), key = { it }) { key ->
                    Box(
                        (heightProvider?.let { Modifier.transformedHeight(it) } ?: Modifier)
                            .then(itemModifier(key))
                            .animateItem(placementSpec = animationSpec)
                            .requiredSize(width = 100.dp, height = itemHeight(key))
                            .testTag("item_$key")
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun bottomScaledHeight(
        height: Int,
        progress: TransformingLazyColumnItemScrollProgress,
    ): Int {
        val fraction = progress.bottomOffsetFraction
        return if (fraction.isNaN()) height
        else (height * (0.4f + 0.6f * fraction.coerceIn(0f, 1f))).roundToInt()
    }

    private fun symmetricScale(progress: TransformingLazyColumnItemScrollProgress): Float {
        val fraction = progress.topOffsetFraction
        return if (fraction.isNaN()) 1f
        else 0.6f + 0.4f * (1f - 2f * abs(fraction - 0.5f)).coerceIn(0f, 1f)
    }

    private val transformedHeightProvider: (Int, TransformingLazyColumnItemScrollProgress) -> Int =
        { height, progress ->
            (height * symmetricScale(progress)).roundToInt()
        }

    @Composable
    private fun TransformedItemsList(state: TransformingLazyColumnState) {
        TransformingLazyColumn(
            state = state,
            modifier = Modifier.requiredSize(width = 100.dp, height = containerSize),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            items(10, key = { it }) { key ->
                Box(
                    Modifier.transformedHeight(transformedHeightProvider)
                        .requiredSize(width = 100.dp, height = 60.dp)
                        .animateItem(placementSpec = animationSpec)
                        .testTag("item_$key")
                )
            }
        }
    }

    private fun assertPositionsDoNotChangeOverAnimation() {
        val tags = (0 until 10).map { "item_$it" }
        fun positions() = tags.map { tag ->
            rule.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.y
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        val initial = positions()
        onAnimationFrame { fraction ->
            positions().forEachIndexed { index, y ->
                val expected = initial[index]
                if (y != null && expected != null) {
                    assertWithMessage("item_$index at fraction $fraction")
                        .that(abs(y - expected))
                        .isAtMost(tolerancePx)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun colorAt(y: Dp): Color {
        val pixels = rule.onNodeWithTag(listTag).captureToImage().toPixelMap()
        return pixels[pixels.width / 2, with(rule.density) { y.roundToPx() }]
    }

    private fun onAnimationFrame(
        duration: Long = animationDuration,
        onFrame: (fraction: Float) -> Unit,
    ) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        var expectedTime = rule.mainClock.currentTime
        for (i in 0..duration step frameDuration) {
            val fraction = i / duration.toFloat()
            onFrame(fraction)
            if (i < duration) {
                rule.mainClock.advanceTimeBy(frameDuration)
                expectedTime += frameDuration
                assertThat(rule.mainClock.currentTime).isEqualTo(expectedTime)
            }
        }
    }
}
