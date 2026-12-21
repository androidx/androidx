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

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.WearComposeFoundationFlags
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import com.google.common.truth.Truth.assertThat
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Host Robolectric tests for whole-pixel snap points and sub-pixel residual settlement in
 * [TransformingLazyColumnSnapFlingBehavior] and [RotaryScrollableDefaults.snapBehavior]. Uses
 * `w800dp-h800dp` so high-density viewports are never clamped by Robolectric's default 470px
 * window.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w800dp-h800dp")
class TransformingLazyColumnSnapFlingBehaviorTest {
    @get:Rule val rule = createComposeRule()

    @Test // Even viewport (350px), even item (88px), -0.5f residual (280dpi, b/591742234).
    fun performFling_280dpiNegativeHalfPixelResidual_restsAtZeroOffset() =
        assertFlingRestsAtSnapOffset(
            density = 1.75f,
            expectedViewportPx = 350,
            expectedItemPx = 88,
            scrollDeltas = listOf(52.5f),
            expectedIndexDeltas = listOf(1),
        )

    @Test // Even viewport (500px), odd item (125px), -0.5f residual (400dpi).
    fun performFling_400dpiOddItemInEvenViewport_restsAtZeroOffset() =
        assertFlingRestsAtSnapOffset(
            density = 2.5f,
            expectedViewportPx = 500,
            expectedItemPx = 125,
            scrollDeltas = listOf(75.5f),
            expectedIndexDeltas = listOf(1),
        )

    @Test // Odd viewport (525px), odd item (131px), odd snapOffset (53px), 2 steps (420dpi,
    // b/591906968).
    fun performFling_420dpiSnapOffsetAndHalfPixelResidual_restsAtExactSnapOffset() =
        assertFlingRestsAtSnapOffset(
            density = 2.625f,
            expectedViewportPx = 525,
            expectedItemPx = 131,
            scrollDeltas = listOf(78.5f, 78.5f),
            expectedIndexDeltas = listOf(0, 1),
            snapOffsetDp = 20.dp,
            expectedSnapOffsetPx = 53,
        )

    @Test // Odd viewport (227px), even item (80px), -0.5f residual (mdpi).
    fun performFling_mdpiOdd227dpViewport_restsAtZeroOffset() =
        assertFlingRestsAtSnapOffset(
            density = 1.0f,
            expectedViewportPx = 227,
            expectedItemPx = 80,
            scrollDeltas = listOf(48.5f),
            expectedIndexDeltas = listOf(1),
            viewportDp = 227.dp,
            itemDp = 80.dp,
        )

    @Test
    fun performFling_alignedTargetPositiveHalfPixelResidual_clearsResidualBeforeMeasure() {
        val h = setUpList(density = 1.75f, expectedViewportPx = 350, expectedItemPx = 88)
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(-0.5f)
                    assertThat(h.state.scrollToBeConsumed).isEqualTo(0.5f)
                    with(h.fling) { performFling(0f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.anchorItemIndex).isEqualTo(INITIAL_INDEX)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test // Odd viewport/item/snapOffset with -0.5f pre-scroll residual on rotary snap.
    fun rotarySnap_420dpiWithSnapOffsetAndNegativeResidual_restsAtExactSnapOffset() {
        val h =
            setUpList(
                density = 2.625f,
                expectedViewportPx = 525,
                expectedItemPx = 131,
                snapOffsetDp = 20.dp,
                withRotarySnap = true,
            )
        rule.runOnIdle { h.scope.launch { h.state.scroll { scrollBy(0.5f) } } }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(h.state.scrollToBeConsumed).isEqualTo(-0.5f) }
        rule.onNode(hasScrollAction()).performRotaryScrollInput {
            rotateToScrollVertically(131 * 1.2f)
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.anchorItemIndex).isEqualTo(INITIAL_INDEX + 1)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(53)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test // Sub-threshold -1.5px turn (/ 3f -> -0.5px scrollBy -> +0.5f residual) then snap.
    fun rotarySnap_inGesturePositiveHalfPixelResidual_restsAtZeroOffset() {
        val h =
            setUpList(
                density = 3.5f,
                expectedViewportPx = 700,
                expectedItemPx = 175,
                withRotarySnap = true,
            )
        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasScrollAction()).performRotaryScrollInput {
                rotateToScrollVertically(-1.5f)
            }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle { assertThat(h.state.scrollToBeConsumed).isEqualTo(0.5f) }
            rule.onNode(hasScrollAction()).performRotaryScrollInput {
                advanceEventTime(15L)
                rotateToScrollVertically(175 * 1.3f)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.anchorItemIndex).isEqualTo(INITIAL_INDEX + 1)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test
    fun performFling_bottomBoundPositiveHalfPixelResidual_staysPinnedAtBound() {
        val h =
            setUpList(
                density = 1.75f,
                expectedViewportPx = 350,
                expectedItemPx = 88,
                itemCount = 15,
            )
        rule.runOnIdle { h.scope.launch { h.state.scroll { scrollBy(100_000f) } } }
        rule.waitForIdle()
        val (endIndex, endOffset) =
            rule.runOnIdle {
                assertThat(h.state.canScrollForward).isFalse()
                h.state.anchorItemIndex to h.state.anchorItemScrollOffset
            }

        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(-0.5f)
                    assertThat(h.state.scrollToBeConsumed).isEqualTo(0.5f)
                    with(h.fling) { performFling(0f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.canScrollForward).isFalse()
            assertThat(h.state.anchorItemIndex).isEqualTo(endIndex)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(endOffset)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test
    fun performFling_boundWithOnePixelInwardOffset_settlesOffsetAndForwardsVelocity() {
        val h =
            setUpList(
                density = 1f,
                expectedViewportPx = 200,
                expectedItemPx = 100,
                viewportDp = 200.dp,
                itemDp = 100.dp,
                contentPadding = PaddingValues(bottom = 51.dp),
                itemCount = 15,
            )
        // At !canScrollForward, item 14's center sits at 99px (1px inward from snapLine 100px).
        rule.runOnIdle { h.scope.launch { h.state.scroll { scrollBy(100_000f) } } }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.canScrollForward).isFalse()
            assertThat(h.state.anchorItemIndex).isEqualTo(14)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(1)
        }

        // Direct bound early return settles the 1px inward offset while forwarding velocity.
        var directRemainingVelocity = 0f
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    directRemainingVelocity = with(h.fling) { performFling(200f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(directRemainingVelocity).isEqualTo(200f)
            assertThat(h.state.anchorItemIndex).isEqualTo(14)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }

        // Spring-to-bound handover also settles the 1px inward offset while forwarding velocity.
        var springRemainingVelocity = 0f
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(100_000f)
                    scrollBy(-5f)
                    springRemainingVelocity = with(h.fling) { performFling(500f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(springRemainingVelocity).isGreaterThan(0f)
            assertThat(h.state.anchorItemIndex).isEqualTo(14)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test
    fun performFling_subThresholdOpposingVelocityIntoContentPadding_cushionsAndRebounds() {
        val h =
            setUpList(
                density = 1f,
                expectedViewportPx = 200,
                expectedItemPx = 50,
                viewportDp = 200.dp,
                itemDp = 50.dp,
                contentPadding = PaddingValues(bottom = 95.dp),
                itemCount = 15,
            )
        // Bottom padding allows 20px past item 14's center; back off 10px so item 14 sits 10px
        // past the snap line with 10px of open padding ahead to the bound.
        var hitPaddedBound = false
        var remainingVelocity = Float.NaN
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(100_000f)
                    scrollBy(-10f)
                    assertThat(h.state.canScrollForward).isTrue()
                    assertThat(h.state.anchorItemIndex).isEqualTo(14)
                    assertThat(h.state.anchorItemScrollOffset).isEqualTo(10)
                    val trackingScope =
                        object : ScrollScope {
                            override fun scrollBy(pixels: Float): Float =
                                this@scroll.scrollBy(pixels).also {
                                    if (!h.state.canScrollForward) hitPaddedBound = true
                                }
                        }
                    remainingVelocity = with(h.fling) { trackingScope.performFling(600f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(hitPaddedBound).isTrue()
            assertThat(remainingVelocity).isEqualTo(0f)
            assertThat(h.state.canScrollForward).isTrue()
            assertThat(h.state.anchorItemIndex).isEqualTo(14)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(0)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test
    fun performFling_ancestorConsumesScrollWithoutRemeasure_doesNotPumpRetargets() {
        val h = setUpList(density = 1f, expectedViewportPx = 200, expectedItemPx = 50)
        var totalPumped = 0f
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(20f)
                    scrollBy(-0.5f)
                    assertThat(h.state.scrollToBeConsumed).isEqualTo(0.5f)
                    // Simulate an ancestor NestedScrollConnection consuming every delta in
                    // onPreScroll so the list never remeasures during the snap spring.
                    val interceptingScope =
                        object : ScrollScope {
                            override fun scrollBy(pixels: Float): Float {
                                totalPumped += abs(pixels)
                                return pixels
                            }
                        }
                    with(h.fling) { interceptingScope.performFling(0f) }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            // Without the layout-change guard, 100 retargets would pump hundreds of pixels.
            // Two single-pass SnapBackSprings (initial + settleRemainingOffset) stay well below
            // 60px total, and the fallback branch still clears the +0.5f sub-pixel residual.
            assertThat(totalPumped).isLessThan(60f)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(20)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @Test // Fast fling (> SpringSnapSpeedThreshold) decay -> spring handover at 420dpi.
    fun performFling_420dpiFastDecayToSpringHandover_restsAtExactSnapOffset() {
        val density = 2.625f
        val h =
            setUpList(
                density = density,
                expectedViewportPx = 525,
                expectedItemPx = 131,
                snapOffsetDp = 20.dp,
            )
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll { with(h.fling) { performFling(1500f * density) } }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.anchorItemIndex).isGreaterThan(INITIAL_INDEX + 1)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(53)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun rotarySnap_bottomBoundPositiveHalfPixelResidual_staysPinnedAtBound() {
        val h =
            setUpList(
                density = 1.75f,
                expectedViewportPx = 350,
                expectedItemPx = 88,
                itemCount = 15,
                withRotarySnap = true,
            )
        rule.runOnIdle { h.scope.launch { h.state.scroll { scrollBy(100_000f) } } }
        rule.waitForIdle()
        val (endIndex, endOffset) =
            rule.runOnIdle {
                assertThat(h.state.canScrollForward).isFalse()
                h.state.anchorItemIndex to h.state.anchorItemScrollOffset
            }

        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasScrollAction()).performRotaryScrollInput {
                rotateToScrollVertically(-1.5f)
            }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle { assertThat(h.state.scrollToBeConsumed).isEqualTo(0.5f) }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.mainClock.advanceTimeBy(1_000L)
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(h.state.canScrollForward).isFalse()
            assertThat(h.state.anchorItemIndex).isEqualTo(endIndex)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(endOffset)
            assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
        }
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Test // Verifies whole-pixel segment centers (641px / 4 segments) and non-scrollable snapLine.
    fun snapPointsProvider_oddSegmentedItemAndNonScrollableList_usesWholePixels() {
        assumeTrue(WearComposeFoundationFlags.isTransformingLazyColumnSnapSegmentsEnabled)
        lateinit var segmentedPoints: TransformingLazyColumnSnapPointsProvider
        lateinit var nonScrollablePoints: TransformingLazyColumnSnapPointsProvider
        lateinit var anchorState: TransformingLazyColumnState
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                anchorState = rememberTransformingLazyColumnState(initialAnchorItemIndex = 2)
                segmentedPoints =
                    rememberTransformingLazyColumnSnapPoints(anchorState, snapOffsetPx = 0)
                TransformingLazyColumn(modifier = Modifier.size(501.dp), state = anchorState) {
                    items(5) {
                        Box(
                            Modifier.fillMaxWidth().height(641.dp).snapSegmentThreshold { _, _ ->
                                200
                            }
                        )
                    }
                }
                val singleState = rememberTransformingLazyColumnState()
                nonScrollablePoints =
                    rememberTransformingLazyColumnSnapPoints(singleState, snapOffsetPx = 15)
                TransformingLazyColumn(modifier = Modifier.size(227.dp), state = singleState) {
                    item { Box(Modifier.fillMaxWidth().height(80.dp)) }
                }
            }
        }
        rule.runOnIdle {
            val top = anchorState.layoutInfo.visibleItems.first { it.index == 2 }.offset.toFloat()
            val seg = segmentedPoints.current()
            assertThat(seg.snapLine).isEqualTo(250f)
            assertThat(seg.points.all { floor(it.position) == it.position }).isTrue()
            assertThat(seg.points.filter { it.key.itemIndex == 2 }.map { it.position })
                .containsExactly(top + 80f, top + 240f, top + 400f, top + 560f)
                .inOrder()
            assertThat(nonScrollablePoints.current().snapLine).isEqualTo((227 / 2 - 15).toFloat())
        }
    }

    @Test
    fun performFling_subFlingVelocityTowardStartBound_consumesVelocity() {
        val h =
            setUpList(
                density = 1f,
                expectedViewportPx = 200,
                expectedItemPx = 120,
                itemDp = 120.dp,
                itemCount = 20,
            )
        rule.runOnIdle { h.scope.launch { h.state.scroll { scrollBy(-100_000f) } } }
        rule.waitForIdle()
        val (initialIndex, initialOffset) =
            rule.runOnIdle { h.state.anchorItemIndex to h.state.anchorItemScrollOffset }

        var remainingVelocity = Float.NaN
        rule.runOnIdle {
            h.scope.launch {
                h.state.scroll {
                    scrollBy(35f)
                    // Sub-1 px/s residual velocity (e.g., from VelocityTracker on a zero-velocity
                    // release) pointing back toward the start edge.
                    remainingVelocity = with(h.fling) { performFling(-0.005f) }
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle {
            assertThat(h.state.canScrollBackward).isFalse()
            assertThat(h.state.anchorItemIndex).isEqualTo(initialIndex)
            assertThat(h.state.anchorItemScrollOffset).isEqualTo(initialOffset)
            assertThat(remainingVelocity).isEqualTo(0f)
        }
    }

    private fun assertFlingRestsAtSnapOffset(
        density: Float,
        expectedViewportPx: Int,
        expectedItemPx: Int,
        scrollDeltas: List<Float>,
        expectedIndexDeltas: List<Int>,
        viewportDp: Dp = 200.dp,
        itemDp: Dp = 50.dp,
        snapOffsetDp: Dp = 0.dp,
        expectedSnapOffsetPx: Int = 0,
    ) {
        val h =
            setUpList(density, expectedViewportPx, expectedItemPx, viewportDp, itemDp, snapOffsetDp)
        scrollDeltas.zip(expectedIndexDeltas).forEach { (delta, expectedIndexDelta) ->
            rule.runOnIdle {
                h.scope.launch {
                    h.state.scroll {
                        scrollBy(delta)
                        assertThat(h.state.scrollToBeConsumed).isEqualTo(-0.5f)
                        with(h.fling) { performFling(0f) }
                    }
                }
            }
            rule.waitForIdle()
            rule.runOnIdle {
                assertThat(h.state.anchorItemIndex).isEqualTo(INITIAL_INDEX + expectedIndexDelta)
                assertThat(h.state.anchorItemScrollOffset).isEqualTo(expectedSnapOffsetPx)
                assertThat(h.state.scrollToBeConsumed).isEqualTo(0f)
            }
        }
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    private fun setUpList(
        density: Float,
        expectedViewportPx: Int,
        expectedItemPx: Int,
        viewportDp: Dp = 200.dp,
        itemDp: Dp = 50.dp,
        snapOffsetDp: Dp = 0.dp,
        contentPadding: PaddingValues = PaddingValues(),
        itemCount: Int = 100,
        withRotarySnap: Boolean = false,
    ): Harness {
        assumeTrue(WearComposeFoundationFlags.isTransformingLazyColumnSnapSegmentsEnabled)
        lateinit var state: TransformingLazyColumnState
        lateinit var fling: FlingBehavior
        lateinit var scope: CoroutineScope
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                state = rememberTransformingLazyColumnState(initialAnchorItemIndex = INITIAL_INDEX)
                fling = TransformingLazyColumnDefaults.snapFlingBehavior(state, snapOffsetDp)
                scope = rememberCoroutineScope()
                TransformingLazyColumn(
                    state = state,
                    modifier = Modifier.size(viewportDp),
                    contentPadding = contentPadding,
                    rotaryScrollableBehavior =
                        if (withRotarySnap) {
                            RotaryScrollableDefaults.snapBehavior(state, snapOffset = snapOffsetDp)
                        } else null,
                    flingBehavior = fling,
                ) {
                    items(itemCount) { Box(Modifier.fillMaxWidth().height(itemDp)) }
                }
            }
        }
        rule.runOnIdle {
            assertThat(state.layoutInfo.viewportSize.height).isEqualTo(expectedViewportPx)
            assertThat(state.layoutInfo.visibleItems.first().measuredHeight)
                .isEqualTo(expectedItemPx)
        }
        return Harness(state, fling, scope)
    }

    private class Harness(
        val state: TransformingLazyColumnState,
        val fling: FlingBehavior,
        val scope: CoroutineScope,
    )

    private companion object {
        const val INITIAL_INDEX = 10
    }
}
