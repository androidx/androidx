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

package androidx.wear.compose.material3

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.internal.scaffold.OffsetOverscrollEffect
import com.google.common.truth.Truth
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class ScrollIndicatorTest {
    @get:Rule val rule = createComposeRule()

    private var itemSizePx: Int = 50
    private var itemSizeDp: Dp = Dp.Infinity
    private var itemSpacingPx = 6
    private var itemSpacingDp: Dp = Dp.Infinity
    private var viewportSizeDp = Dp.Infinity

    @Before
    fun before() {
        with(rule.density) {
            itemSizeDp = itemSizePx.toDp()
            itemSpacingDp = itemSpacingPx.toDp()
            viewportSizeDp = itemSizeDp * 3f + itemSpacingDp * 2f
        }
    }

    @Test
    fun scalingLazyColumnStateAdapter_veryLongContent() {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 40,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_longContent() {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 15,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_mediumContent() {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            itemsCount = 6,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_shortContent() {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.7f,
            itemsCount = 3,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_veryShortContent() {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.7f,
            itemsCount = 1,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_mediumContent_withContentPadding() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        // We can get an approximate indicator size by dividing viewPort size by the length of all
        // items - including visible (top) content padding.
        val expectedIndicatorSize =
            viewportSizeDp /
                (itemSizeDp * itemsCount + itemSpacingDp * (itemsCount - 1) + contentPadding)

        verifySlcPositionAndSize(
            expectedIndicatorPosition = {
                // As we centered the list at the 1st item and added a contentPadding - we
                // expect indicator value to be larger than 0.
                Truth.assertThat(it).isAtLeast(0.1f)
            },
            expectedIndicatorSize = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorSize)
            },
            autoCentering = null,
            initialCenterItemIndex = 1,
            itemsCount = itemsCount,
            contentPaddingDp = contentPadding,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_veryLongContent_scrolled() {
        verifySlcScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 40)
    }

    @Test
    fun scalingLazyColumnStateAdapter_longContent_scrolled() {
        verifySlcScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 16)
    }

    @Test
    fun scalingLazyColumnStateAdapter_mediumContent_scrolled() {
        verifySlcScrollToCenter(expectedIndicatorSize = 0.5f, itemsCount = 6)
    }

    @Test
    fun scalingLazyColumnStateAdapter_shortContent_scrolled() {
        val itemsCount = 4
        // By default in this test we use SLC with AutoCentering at 0th item. Last item will also be
        // centered. Knowing that, the size of the screen and size of the item, we can say that the
        // top and bottom paddings should be equal to itemSizeDp + itemSpacingDp.
        val autoCenteringPadding = itemSizeDp + itemSpacingDp
        // We can get an approximate indicator size by dividing viewPort size by the length of all
        // items - including visible (top) auto centering padding.
        val expectedIndicatorSize =
            viewportSizeDp /
                (itemSizeDp * itemsCount + itemSpacingDp * (itemsCount - 1) + autoCenteringPadding)

        verifySlcScrollToCenter(expectedIndicatorSize = expectedIndicatorSize, itemsCount = 4)
    }

    @Test
    fun scalingLazyColumnStateAdapter_mediumContent_reversed() {
        // ScrollIndicators state isn't affected by reverseLayout flag, only its
        // representation - that's why indicatorPosition remains 0.
        verifySlcPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            reverseLayout = true,
            itemsCount = 6,
        )
    }

    @Test
    fun scalingLazyColumnStateAdapter_overscroll() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        lateinit var state: ScalingLazyListState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberScalingLazyListState()
            ScreenScaffold(scrollState = state) {
                indicatorState =
                    ScalingLazyColumnStateAdapter(
                        state,
                        rememberOverscrollEffect() as OffsetOverscrollEffect,
                        false,
                    )
                ScalingLazyColumn(
                    state = state,
                    contentPadding = PaddingValues(contentPadding),
                    modifier = Modifier.testTag(TEST_TAG).requiredSize(viewportSizeDp),
                ) {
                    items(itemsCount) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
            }
        }
        val expectedIndicatorSize =
            indicatorState.sizeFraction - ScrollIndicatorDefaults.overscrollShrinkSizeFraction

        rule.onNodeWithTag(TEST_TAG).performTouchInput {
            down(center)
            moveTo(Offset(center.x, center.y + 2000))
            // We don't lift the finger as otherwise overscroll will be reset
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(0f)
            // Size fraction should be fully shrinked - equal to minimum possible size fraction
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    @Test
    fun lazyColumnStateAdapter_veryLongContent() {
        verifyLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 40,
        )
    }

    @Test
    fun lazyColumnStateAdapter_longContent() {
        verifyLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 15,
        )
    }

    @Test
    fun lazyColumnStateAdapter_mediumContent() {
        verifyLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            itemsCount = 6,
        )
    }

    @Test
    fun lazyColumnStateAdapter_veryLongContent_scrolled() {
        verifyLazyColumnScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 40)
    }

    @Test
    fun lazyColumnStateAdapter_longContent_scrolled() {
        verifyLazyColumnScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 16)
    }

    @Test
    fun lazyColumnStateAdapter_mediumContent_scrolled() {
        verifyLazyColumnScrollToCenter(expectedIndicatorSize = 0.5f, itemsCount = 6)
    }

    @Test
    fun lazyColumnStateAdapter_shortContent_scrolled() {
        verifyLazyColumnScrollToCenter(expectedIndicatorSize = 0.7f, itemsCount = 4)
    }

    @Test
    fun lazyColumnStateAdapter_mediumContent_reversed() {
        // ScrollIndicators state isn't affected by reverseLayout flag, only its
        // representation - that's why indicatorPosition remains 0.
        verifyLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            reverseLayout = true,
            itemsCount = 6,
        )
    }

    @Test
    fun lazyColumnStateAdapter_overscroll() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        lateinit var state: LazyListState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberLazyListState()
            ScreenScaffold(scrollState = state) {
                indicatorState =
                    LazyColumnStateAdapter(
                        state,
                        rememberOverscrollEffect() as OffsetOverscrollEffect,
                        false,
                    )
                LazyColumn(
                    state = state,
                    contentPadding = PaddingValues(contentPadding),
                    modifier = Modifier.testTag(TEST_TAG).requiredSize(viewportSizeDp),
                ) {
                    items(itemsCount) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
            }
        }
        val expectedIndicatorSize =
            indicatorState.sizeFraction - ScrollIndicatorDefaults.overscrollShrinkSizeFraction

        rule.onNodeWithTag(TEST_TAG).performTouchInput {
            down(center)
            moveTo(Offset(center.x, center.y + 2000))
            // We don't lift the finger as otherwise overscroll will be reset
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(0f)
            // Size fraction should be fully shrinked - equal to minimum possible size fraction
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    @Test
    fun transformingLazyColumnStateAdapter_veryLongContent() {
        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 40,
        )
    }

    @Test
    fun transformingLazyColumnStateAdapter_longContent() {
        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 15,
        )
    }

    @Test
    fun transformingLazyColumnStateAdapter_mediumContent() {
        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            itemsCount = 6,
        )
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun transformingLazyColumn_scrollIndicator_reverseLayout_startsAtBottomAndMovesUpOnScroll() {
        val indicatorTag = "scroll-indicator"
        lateinit var state: TransformingLazyColumnState
        rule.setContentWithTheme {
            state = rememberTransformingLazyColumnState()
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                TransformingLazyColumn(
                    state = state,
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(itemSpacingDp, Alignment.Bottom),
                    modifier = Modifier.requiredSize(viewportSizeDp),
                ) {
                    items(15) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
                ScrollIndicator(
                    state = state,
                    modifier = Modifier.align(Alignment.CenterEnd).testTag(indicatorTag),
                    colors =
                        ScrollIndicatorColors(
                            indicatorColor = Color.Green,
                            trackColor = Color.Blue,
                        ),
                    positionAnimationSpec = snap(),
                )
            }
        }

        // Verify indicator starts in the bottom half before scrolling
        val (initialTopGreen, initialBottomGreen) = countGreenPixelsByHalf(indicatorTag)
        Truth.assertThat(initialTopGreen).isEqualTo(0)
        Truth.assertThat(initialBottomGreen).isGreaterThan(10)

        // Scroll to the end and verify indicator moves to the top half
        rule.runOnIdle { runBlocking { state.scrollBy(10_000f) } }
        rule.waitForIdle()
        val (scrolledTopGreen, scrolledBottomGreen) = countGreenPixelsByHalf(indicatorTag)
        Truth.assertThat(scrolledBottomGreen).isEqualTo(0)
        Truth.assertThat(scrolledTopGreen).isGreaterThan(10)
    }

    @Test
    fun transformingLazyColumnStateAdapter_shortContent_sizeClampedToMax() {
        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = ScrollIndicatorDefaults.maxSizeFraction,
            itemsCount = 2,
        )
    }

    @Test
    fun transformingLazyColumnStateAdapter_scrolled_updatesPositionFraction() {
        lateinit var state: TransformingLazyColumnState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            indicatorState =
                remember(state) { TransformingLazyColumnStateAdapter(state, null, false) }
            TransformingLazyColumn(
                state = state,
                verticalArrangement = Arrangement.spacedBy(itemSpacingDp, Alignment.Top),
                modifier = Modifier.requiredSize(viewportSizeDp),
            ) {
                items(15) {
                    Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                }
            }
        }

        // Verify initial position and size, then scroll down 5 items
        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isEqualTo(0f)
            Truth.assertThat(indicatorState.sizeFraction)
                .isWithin(0.05f)
                .of(ScrollIndicatorDefaults.minSizeFraction)
            runBlocking { state.scrollBy((itemSizePx.toFloat() + itemSpacingPx.toFloat()) * 5f) }
        }

        // Verify mid-list position fraction, then scroll to the end
        rule.runOnIdle {
            // 15 uniform items with 3 visible in viewportSizeDp -> scrolling 5 items places the
            // indicator at 5 / (15 - 3).
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(5f / 12f)
            runBlocking { state.scrollBy(10_000f) }
        }

        // Verify indicator reaches the end position fraction
        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(1f)
        }
    }

    @Test
    fun transformingLazyColumnStateAdapter_mediumContent_withContentPadding() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        // As TLC is centered at the centre of 0th item, we expect the list to have the top at
        // position 0f, and the bottom at position 2f. To calculate the indicator size we need to
        // divide their difference by the size of the list.
        val expectedIndicatorSize = 2f / itemsCount

        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = {
                // By default TLC is centered around the 0th item, and content padding is equal to
                // exactly 1 item in height. That means that our TLC is at the very top of the list.
                Truth.assertThat(it).isEqualTo(0.0f)
            },
            expectedIndicatorSize = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorSize)
            },
            itemsCount = itemsCount,
            contentPaddingDp = contentPadding,
        )
    }

    @Test
    fun transformingLazyColumnStateAdapter_overscroll() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        lateinit var state: TransformingLazyColumnState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            ScreenScaffold(scrollState = state) {
                indicatorState =
                    TransformingLazyColumnStateAdapter(
                        state,
                        rememberOverscrollEffect() as OffsetOverscrollEffect,
                        false,
                    )
                TransformingLazyColumn(
                    state = state,
                    contentPadding = PaddingValues(contentPadding),
                    modifier = Modifier.testTag(TEST_TAG).requiredSize(viewportSizeDp),
                ) {
                    items(itemsCount) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
            }
        }
        val expectedIndicatorSize =
            indicatorState.sizeFraction - ScrollIndicatorDefaults.overscrollShrinkSizeFraction

        rule.onNodeWithTag(TEST_TAG).performTouchInput {
            down(center)
            moveTo(Offset(center.x, center.y + 2000))
            // We don't lift the finger as otherwise overscroll will be reset
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(0f)
            // Size fraction should be fully shrinked - equal to minimum possible size fraction
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun transformingLazyColumn_scrollIndicator_preservesThumbSizeOnColorChange() {
        var colorsState by
            mutableStateOf(
                ScrollIndicatorColors(indicatorColor = Color.Green, trackColor = Color.Blue)
            )
        lateinit var state: TransformingLazyColumnState
        rule.setContentWithTheme {
            state = rememberTransformingLazyColumnState()
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                TransformingLazyColumn(
                    state = state,
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier.requiredSize(90.dp),
                ) {
                    items(3) { Box(Modifier.requiredSize(30.dp)) }
                    items(3) { Box(Modifier.requiredSize(100.dp)) }
                }
                ScrollIndicator(
                    state = state,
                    modifier = Modifier.align(Alignment.CenterEnd).testTag(TEST_TAG),
                    colors = colorsState,
                    positionAnimationSpec = snap(),
                )
            }
        }

        // Scroll to the end and measure initial green thumb pixels
        rule.runOnIdle { runBlocking { state.scrollBy(5000f) } }
        val greenThumbPixelsBeforeColorChange =
            countDominantColorPixels(TEST_TAG, targetColor = Color.Green)
        Truth.assertThat(greenThumbPixelsBeforeColorChange).isGreaterThan(20)

        // Change indicator color to red and verify thumb size is preserved
        rule.runOnIdle {
            colorsState = ScrollIndicatorColors(indicatorColor = Color.Red, trackColor = Color.Blue)
        }
        val redThumbPixelsAfterColorChange =
            countDominantColorPixels(TEST_TAG, targetColor = Color.Red)
        Truth.assertThat(redThumbPixelsAfterColorChange.toFloat())
            .isWithin(5f)
            .of(greenThumbPixelsBeforeColorChange.toFloat())
    }

    @Test
    fun transformingLazyColumnStateAdapter_equalsAndHashCode() {
        lateinit var state1: TransformingLazyColumnState
        lateinit var state2: TransformingLazyColumnState
        lateinit var overscrollEffect1: OffsetOverscrollEffect
        lateinit var overscrollEffect1Duplicate: OffsetOverscrollEffect
        lateinit var overscrollEffect2: OffsetOverscrollEffect
        rule.setContent {
            state1 = rememberTransformingLazyColumnState()
            state2 = rememberTransformingLazyColumnState()
            val innerEffect = checkNotNull(rememberOverscrollEffect())
            overscrollEffect1 = OffsetOverscrollEffect(innerEffect, viewportHeight = 100)
            overscrollEffect1Duplicate = OffsetOverscrollEffect(innerEffect, viewportHeight = 100)
            overscrollEffect2 = OffsetOverscrollEffect(innerEffect, viewportHeight = 200)
        }

        lateinit var base: TransformingLazyColumnStateAdapter
        lateinit var identical: TransformingLazyColumnStateAdapter
        lateinit var differentState: TransformingLazyColumnStateAdapter
        lateinit var differentReduceMotion: TransformingLazyColumnStateAdapter
        lateinit var nullOverscroll: TransformingLazyColumnStateAdapter
        lateinit var differentOverscroll: TransformingLazyColumnStateAdapter
        rule.runOnIdle {
            base =
                TransformingLazyColumnStateAdapter(
                    state = state1,
                    overscrollEffect = overscrollEffect1,
                    reduceMotionEnabled = false,
                )
            identical =
                TransformingLazyColumnStateAdapter(
                    state = state1,
                    overscrollEffect = overscrollEffect1Duplicate,
                    reduceMotionEnabled = false,
                )
            differentState =
                TransformingLazyColumnStateAdapter(
                    state = state2,
                    overscrollEffect = overscrollEffect1,
                    reduceMotionEnabled = false,
                )
            differentReduceMotion =
                TransformingLazyColumnStateAdapter(
                    state = state1,
                    overscrollEffect = overscrollEffect1,
                    reduceMotionEnabled = true,
                )
            nullOverscroll =
                TransformingLazyColumnStateAdapter(
                    state = state1,
                    overscrollEffect = null,
                    reduceMotionEnabled = false,
                )
            differentOverscroll =
                TransformingLazyColumnStateAdapter(
                    state = state1,
                    overscrollEffect = overscrollEffect2,
                    reduceMotionEnabled = false,
                )
        }

        rule.runOnIdle {
            Truth.assertThat(base).isEqualTo(identical)
            Truth.assertThat(base.hashCode()).isEqualTo(identical.hashCode())
            Truth.assertThat(base).isNotEqualTo(differentState)
            Truth.assertThat(base).isNotEqualTo(differentReduceMotion)
            Truth.assertThat(base.hashCode()).isNotEqualTo(differentReduceMotion.hashCode())
            Truth.assertThat(base).isNotEqualTo(nullOverscroll)
            Truth.assertThat(base).isNotEqualTo(differentOverscroll)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun transformingLazyColumn_scrollIndicator_updatesOnReduceMotionChange() {
        val itemsCount = 6
        val contentPadding = itemSizeDp + itemSpacingDp
        val indicatorTag = "scroll-indicator"
        val noOpOverscrollEffect =
            object : OverscrollEffect {
                override fun applyToScroll(
                    delta: Offset,
                    source: NestedScrollSource,
                    performScroll: (Offset) -> Offset,
                ): Offset = performScroll(delta)

                override suspend fun applyToFling(
                    velocity: Velocity,
                    performFling: suspend (Velocity) -> Velocity,
                ) {
                    val _ = performFling(velocity)
                }

                override val isInProgress: Boolean = false
                override val node: DelegatableNode = object : Modifier.Node() {}
            }
        val offsetOverscrollEffect =
            OffsetOverscrollEffect(noOpOverscrollEffect, viewportHeight = 200)
        val overscrollFactory =
            object : OverscrollFactory {
                override fun createOverscrollEffect(): OverscrollEffect = offsetOverscrollEffect

                override fun equals(other: Any?): Boolean = this === other

                override fun hashCode(): Int = System.identityHashCode(this)
            }
        var activeOverscrollFactory by mutableStateOf<OverscrollFactory?>(null)
        var reduceMotionEnabled by mutableStateOf(false)
        rule.setContentWithTheme {
            val state = rememberTransformingLazyColumnState()
            CompositionLocalProvider(
                LocalOverscrollFactory provides activeOverscrollFactory,
                LocalReduceMotion provides reduceMotionEnabled,
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                    TransformingLazyColumn(
                        state = state,
                        contentPadding = PaddingValues(contentPadding),
                        modifier = Modifier.testTag(TEST_TAG).requiredSize(viewportSizeDp),
                    ) {
                        items(itemsCount) { Box(Modifier.requiredSize(itemSizeDp)) }
                    }
                    ScrollIndicator(
                        state = state,
                        modifier = Modifier.align(Alignment.CenterEnd).testTag(indicatorTag),
                        colors =
                            ScrollIndicatorColors(
                                indicatorColor = Color.Green,
                                trackColor = Color.Blue,
                            ),
                        positionAnimationSpec = snap(),
                    )
                }
            }
        }

        // Measure and verify initial green thumb pixels
        val initialThumbPixels = countDominantColorPixels(indicatorTag, targetColor = Color.Green)
        Truth.assertThat(initialThumbPixels).isGreaterThan(20)

        // Activate overscroll and provide factory (overscrollEffect null -> non-null),
        // then verify thumb shrinks
        rule.runOnIdle {
            offsetOverscrollEffect.applyToScroll(Offset(0f, 200f), NestedScrollSource.UserInput) {
                Offset.Zero
            }
            activeOverscrollFactory = overscrollFactory
        }
        val overscrolledThumbPixels =
            countDominantColorPixels(indicatorTag, targetColor = Color.Green)
        Truth.assertThat(overscrolledThumbPixels).isLessThan(initialThumbPixels - 10)

        // Toggle LocalReduceMotion to true while overscroll is active and verify thumb
        // un-shrinks
        rule.runOnIdle { reduceMotionEnabled = true }
        val reducedMotionThumbPixels =
            countDominantColorPixels(indicatorTag, targetColor = Color.Green)
        Truth.assertThat(reducedMotionThumbPixels.toFloat())
            .isWithin(5f)
            .of(initialThumbPixels.toFloat())
    }

    @Test
    fun columnStateAdapter_veryLongContent() {
        verifyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 40,
        )
    }

    @Test
    fun columnStateAdapter_longContent() {
        verifyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.3f,
            itemsCount = 15,
        )
    }

    @Test
    fun columnStateAdapter_mediumContent() {
        verifyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            itemsCount = 6,
        )
    }

    @Test
    fun columnStateAdapter_veryLongContent_scrolled() {
        verifyColumnScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 40)
    }

    @Test
    fun columnStateAdapter_longContent_scrolled() {
        verifyColumnScrollToCenter(expectedIndicatorSize = 0.3f, itemsCount = 16)
    }

    @Test
    fun columnStateAdapter_mediumContent_scrolled() {
        verifyColumnScrollToCenter(expectedIndicatorSize = 0.5f, itemsCount = 6)
    }

    @Test
    fun columnStateAdapter_shortContent_scrolled() {
        verifyColumnScrollToCenter(expectedIndicatorSize = 0.7f, itemsCount = 4)
    }

    @Test
    fun columnStateAdapter_mediumContent_reversed() {
        // ScrollIndicators state isn't affected by reverseLayout flag, only its
        // representation - that's why indicatorPosition remains 0.
        verifyColumnPositionAndSize(
            expectedIndicatorPosition = 0f,
            expectedIndicatorSize = 0.5f,
            reverseLayout = true,
            itemsCount = 6,
        )
    }

    @Test
    fun columnStateAdapter_overscroll() {
        val itemsCount = 10
        lateinit var state: ScrollState
        lateinit var indicatorState: IndicatorState
        var viewPortSize = IntSize.Zero
        rule.setContent {
            state = rememberScrollState()
            ScreenScaffold(
                modifier =
                    Modifier.onSizeChanged { viewPortSize = it }.requiredSize(viewportSizeDp),
                scrollState = state,
            ) {
                indicatorState =
                    ScrollStateAdapter(
                        scrollState = state,
                        overscrollEffect = rememberOverscrollEffect() as OffsetOverscrollEffect,
                        false,
                    ) {
                        viewPortSize
                    }

                Column(Modifier.testTag(TEST_TAG).verticalScroll(state = state)) {
                    for (it in 0 until itemsCount) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
            }
        }
        val expectedIndicatorSize =
            indicatorState.sizeFraction - ScrollIndicatorDefaults.overscrollShrinkSizeFraction

        rule.onNodeWithTag(TEST_TAG).performTouchInput {
            down(center)
            moveTo(Offset(center.x, center.y + 2000))
            // We don't lift the finger as otherwise overscroll will be reset
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction).isWithin(0.05f).of(0f)
            // Size fraction should be fully shrinked - equal to minimum possible size fraction
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun gives_indicator_custom_color() {
        val customIndicatorColor = Color.Red

        rule.setContentWithTheme {
            Box {
                val state = rememberScalingLazyListState()
                ScalingLazyColumn(
                    state = state,
                    contentPadding = PaddingValues(100.dp),
                    autoCentering = null,
                    modifier = Modifier.background(Color.Black),
                ) {
                    items(10) {
                        Text("item $it", modifier = Modifier.height(100.dp), color = Color.Blue)
                    }
                }
                ScrollIndicator(
                    state = state,
                    modifier = Modifier.align(Alignment.CenterEnd).testTag(TEST_TAG),
                    colors = ScrollIndicatorDefaults.colors(indicatorColor = customIndicatorColor),
                )
            }
        }

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(customIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun gives_track_custom_color() {
        val customTrackColor = Color.Red

        rule.setContentWithTheme {
            Box {
                val state = rememberScalingLazyListState()
                ScalingLazyColumn(
                    state = state,
                    contentPadding = PaddingValues(100.dp),
                    autoCentering = null,
                    modifier = Modifier.background(Color.Black),
                ) {
                    items(10) {
                        Text("item $it", modifier = Modifier.height(100.dp), color = Color.Blue)
                    }
                }
                ScrollIndicator(
                    state = state,
                    modifier = Modifier.align(Alignment.CenterEnd).testTag(TEST_TAG),
                    colors = ScrollIndicatorDefaults.colors(trackColor = customTrackColor),
                )
            }
        }

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(customTrackColor)
    }

    @Test
    fun scroll_animation_does_not_recompose_scroll_indicator() {
        lateinit var scrollState: ScrollState
        rule.withCompositionTrace { recorder ->
            rule.setContentWithTheme {
                scrollState = rememberScrollState()
                Box(modifier = Modifier.requiredSize(viewportSizeDp)) {
                    Column(modifier = Modifier.verticalScroll(scrollState)) {
                        repeat(10) { Box(Modifier.requiredSize(itemSizeDp)) }
                    }
                    ScrollIndicator(
                        state = scrollState,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    )
                }
            }
            Truth.assertThat(recorder.eventsInMaterial3File("ScrollIndicator.kt")).isNotEmpty()
            recorder.reset()
            rule.mainClock.autoAdvance = false

            // Scroll and step across ScrollIndicatorDefaults.PositionAnimationSpec (500ms).
            rule.runOnIdle { runBlocking { scrollState.scrollBy(itemSizePx * 4f) } }
            rule.advanceFramesAndWaitForIdle(frameCount = 36)

            rule.runOnIdle { Truth.assertThat(scrollState.value).isGreaterThan(0) }
            Truth.assertThat(recorder.eventsInMaterial3File("ScrollIndicator.kt")).isEmpty()
        }
    }

    private fun verifySlcScrollToCenter(expectedIndicatorSize: Float, itemsCount: Int) {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = { Truth.assertThat(it).isWithin(0.05f).of(0.5f) },
            expectedIndicatorSize = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorSize)
            },
            initialCenterItemIndex = 0,
            // Scrolling by half of the total list height, minus original central position of the
            // list, which is 0.5th item.
            scrollByItems = itemsCount / 2f - 0.5f,
            itemsCount = itemsCount,
        )
    }

    private fun verifySlcPositionAndSize(
        expectedIndicatorPosition: Float,
        expectedIndicatorSize: Float,
        reverseLayout: Boolean = false,
        itemsCount: Int = 0,
    ) {
        verifySlcPositionAndSize(
            expectedIndicatorPosition = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorPosition)
            },
            expectedIndicatorSize = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorSize)
            },
            reverseLayout = reverseLayout,
            itemsCount = itemsCount,
        )
    }

    private fun verifySlcPositionAndSize(
        expectedIndicatorPosition: (actual: Float) -> Unit,
        expectedIndicatorSize: (actual: Float) -> Unit,
        verticalArrangement: Arrangement.Vertical =
            Arrangement.spacedBy(space = itemSpacingDp, alignment = Alignment.Bottom),
        reverseLayout: Boolean = false,
        initialCenterItemIndex: Int = 1,
        autoCentering: AutoCenteringParams? =
            AutoCenteringParams(itemIndex = initialCenterItemIndex),
        contentPaddingDp: Dp = 0.dp,
        scrollByItems: Float = 0f,
        itemsCount: Int = 0,
    ) {
        lateinit var state: ScalingLazyListState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberScalingLazyListState(initialCenterItemIndex)
            indicatorState = ScalingLazyColumnStateAdapter(state, null, false)
            ScalingLazyColumn(
                state = state,
                verticalArrangement = verticalArrangement,
                reverseLayout = reverseLayout,
                modifier = Modifier.requiredSize(viewportSizeDp),
                autoCentering = autoCentering,
                contentPadding = PaddingValues(contentPaddingDp),
            ) {
                items(itemsCount) { Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) }
            }
        }

        rule.runOnIdle {
            if (scrollByItems != 0f) {
                runBlocking {
                    state.scrollBy((itemSizePx.toFloat() + itemSpacingPx.toFloat()) * scrollByItems)
                }
            }
        }

        rule.runOnIdle {
            expectedIndicatorPosition(indicatorState.positionFraction)
            expectedIndicatorSize(indicatorState.sizeFraction)
        }
    }

    private fun verifyLazyColumnScrollToCenter(expectedIndicatorSize: Float, itemsCount: Int) {
        verifyLazyColumnPositionAndSize(
            expectedIndicatorPosition = 0.5f,
            expectedIndicatorSize = expectedIndicatorSize,
            // Scrolling by half of the list height, minus original central position of the list,
            // which is 1.5th item.
            scrollByItems = itemsCount / 2f - 1.5f,
            itemsCount = itemsCount,
        )
    }

    private fun verifyLazyColumnPositionAndSize(
        expectedIndicatorPosition: Float,
        expectedIndicatorSize: Float,
        verticalArrangement: Arrangement.Vertical =
            Arrangement.spacedBy(space = itemSpacingDp, alignment = Alignment.Bottom),
        reverseLayout: Boolean = false,
        scrollByItems: Float = 0f,
        itemsCount: Int = 0,
    ) {
        lateinit var state: LazyListState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberLazyListState()
            indicatorState = LazyColumnStateAdapter(state, null, false)
            LazyColumn(
                state = state,
                verticalArrangement = verticalArrangement,
                reverseLayout = reverseLayout,
                modifier = Modifier.requiredSize(viewportSizeDp),
            ) {
                items(itemsCount) {
                    Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                }
            }
        }

        rule.runOnIdle {
            if (scrollByItems != 0f) {
                runBlocking {
                    state.scrollBy((itemSizePx.toFloat() + itemSpacingPx.toFloat()) * scrollByItems)
                }
            }
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction)
                .isWithin(0.05f)
                .of(expectedIndicatorPosition)
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    private fun verifyColumnScrollToCenter(expectedIndicatorSize: Float, itemsCount: Int) {
        verifyColumnPositionAndSize(
            expectedIndicatorPosition = 0.5f,
            expectedIndicatorSize = expectedIndicatorSize,
            // Scrolling by half of the list height, minus original central position of the list,
            // which is 1.5th item.
            scrollByItems = itemsCount / 2f - 1.5f,
            itemsCount = itemsCount,
        )
    }

    private fun verifyColumnPositionAndSize(
        expectedIndicatorPosition: Float,
        expectedIndicatorSize: Float,
        verticalArrangement: Arrangement.Vertical =
            Arrangement.spacedBy(space = itemSpacingDp, alignment = Alignment.Bottom),
        reverseLayout: Boolean = false,
        scrollByItems: Float = 0f,
        itemsCount: Int = 0,
    ) {
        lateinit var state: ScrollState
        lateinit var indicatorState: IndicatorState
        var viewPortSize = IntSize.Zero
        rule.setContent {
            state = rememberScrollState()
            indicatorState = ScrollStateAdapter(state, null, false) { viewPortSize }
            Box(
                modifier = Modifier.onSizeChanged { viewPortSize = it }.requiredSize(viewportSizeDp)
            ) {
                Column(
                    verticalArrangement = verticalArrangement,
                    modifier =
                        Modifier.verticalScroll(state = state, reverseScrolling = reverseLayout),
                ) {
                    for (it in 0 until itemsCount) {
                        Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                    }
                }
            }
        }

        rule.runOnIdle {
            if (scrollByItems != 0f) {
                runBlocking {
                    state.scrollBy((itemSizePx.toFloat() + itemSpacingPx.toFloat()) * scrollByItems)
                }
            }
        }

        rule.runOnIdle {
            Truth.assertThat(indicatorState.positionFraction)
                .isWithin(0.05f)
                .of(expectedIndicatorPosition)
            Truth.assertThat(indicatorState.sizeFraction).isWithin(0.05f).of(expectedIndicatorSize)
        }
    }

    private fun verifyTransformingLazyColumnPositionAndSize(
        expectedIndicatorPosition: Float,
        expectedIndicatorSize: Float,
        itemsCount: Int = 0,
    ) {
        verifyTransformingLazyColumnPositionAndSize(
            expectedIndicatorPosition = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorPosition)
            },
            expectedIndicatorSize = {
                Truth.assertThat(it).isWithin(0.05f).of(expectedIndicatorSize)
            },
            itemsCount = itemsCount,
        )
    }

    private fun verifyTransformingLazyColumnPositionAndSize(
        expectedIndicatorPosition: (actual: Float) -> Unit,
        expectedIndicatorSize: (actual: Float) -> Unit,
        verticalArrangement: Arrangement.Vertical =
            Arrangement.spacedBy(space = itemSpacingDp, alignment = Alignment.Bottom),
        contentPaddingDp: Dp = 0.dp,
        scrollByItems: Float = 0f,
        itemsCount: Int = 0,
    ) {
        lateinit var state: TransformingLazyColumnState
        lateinit var indicatorState: IndicatorState
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            indicatorState = TransformingLazyColumnStateAdapter(state, null, false)
            TransformingLazyColumn(
                state = state,
                contentPadding = PaddingValues(contentPaddingDp),
                verticalArrangement = verticalArrangement,
                modifier = Modifier.requiredSize(viewportSizeDp),
            ) {
                items(itemsCount) {
                    Box(Modifier.requiredSize(itemSizeDp).background(Color.Red)) { Text("$it") }
                }
            }
        }

        rule.runOnIdle {
            if (scrollByItems != 0f) {
                runBlocking {
                    state.scrollBy((itemSizePx.toFloat() + itemSpacingPx.toFloat()) * scrollByItems)
                }
            }
        }

        rule.runOnIdle {
            expectedIndicatorPosition(indicatorState.positionFraction)
            expectedIndicatorSize(indicatorState.sizeFraction)
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun countGreenPixelsByHalf(tag: String): Pair<Int, Int> {
        val pixelMap = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val midY = pixelMap.height / 2
        var topCount = 0
        var bottomCount = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val pixel = pixelMap[x, y]
                if (pixel.green > 0.5f && pixel.red < 0.2f && pixel.blue < 0.2f) {
                    if (y < midY) topCount++ else bottomCount++
                }
            }
        }
        return topCount to bottomCount
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun countDominantColorPixels(tag: String, targetColor: Color): Int {
        val pixelMap = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        var count = 0
        for (y in 0 until pixelMap.height) {
            for (x in 0 until pixelMap.width) {
                val pixel = pixelMap[x, y]
                val matchesTarget =
                    when (targetColor) {
                        Color.Red -> pixel.red > 0.5f && pixel.green < 0.2f && pixel.blue < 0.2f
                        Color.Green -> pixel.green > 0.5f && pixel.red < 0.2f && pixel.blue < 0.2f
                        else -> pixel == targetColor
                    }
                if (matchesTarget) count++
            }
        }
        return count
    }
}
