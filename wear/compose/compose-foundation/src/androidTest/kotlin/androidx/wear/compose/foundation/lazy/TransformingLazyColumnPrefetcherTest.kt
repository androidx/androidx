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

package androidx.wear.compose.foundation.lazy

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.GestureInclusion
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class TransformingLazyColumnPrefetcherTest {

    @get:Rule val rule = createComposeRule()

    private val listTag = "TransformingLazyColumn"
    private val itemsCount = 20
    private val itemSizePx = 100
    private var itemSizeDp = Dp.Unspecified

    lateinit var state: TransformingLazyColumnState
    lateinit var scope: CoroutineScope

    @Before
    fun setup() {
        with(rule.density) { itemSizeDp = itemSizePx.toDp() }
    }

    @Test
    fun notPrefetchingForwardInitially() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            TestContent()
        }

        // we can fit 1.5 items in the viewport, item 1 should not exist
        rule.onNodeWithTag("0").assertExists()
        rule.onNodeWithTag("1").assertExists()
        rule.onNodeWithTag("2").assertDoesNotExist()
    }

    @Test
    fun notPrefetchingBackwardInitially() {
        rule.setContent {
            state = rememberTransformingLazyColumnState(initialAnchorItemIndex = 2)
            scope = rememberCoroutineScope()
            TestContent()
        }

        rule.onNodeWithTag("0").assertDoesNotExist()
    }

    @Test
    fun prefetchingForwardAfterSmallScroll() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            scope = rememberCoroutineScope()
            TestContent()
        }
        val preFetchIndex = 2
        rule.runOnIdle { runBlocking { state.scrollBy(5f) } }

        rule.waitForIdle()
        rule.onNodeWithTag("$preFetchIndex").assertExists()
        rule.onNodeWithTag("${preFetchIndex + 1}").assertDoesNotExist()
    }

    @Test
    fun prefetchingBackwardAfterSmallScroll() {
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 5,
                    initialAnchorItemScrollOffset = -10,
                )
            scope = rememberCoroutineScope()
            TestContent()
        }

        val preFetchIndex = 3
        rule.runOnIdle { runBlocking { state.scrollBy(-5f) } }

        rule.waitForIdle()

        rule.onNodeWithTag("$preFetchIndex").assertExists()
        rule.onNodeWithTag("${preFetchIndex - 1}").assertDoesNotExist()
    }

    @Test
    fun reverseLayout_notPrefetchingInitially() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            TestContent(reverseLayout = true)
        }

        rule.onNodeWithTag("0").assertExists()
        rule.onNodeWithTag("1").assertExists()
        rule.onNodeWithTag("2").assertDoesNotExist()
        assertThat(rule.onNodeWithTag("0").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("1").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun reverseLayout_prefetchingForwardAfterSmallScroll() {
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            TestContent(reverseLayout = true)
        }

        rule.onNodeWithTag("2").assertDoesNotExist()
        rule.runOnIdle { runBlocking { state.scrollBy(5f) } }

        rule.waitForIdle()
        rule.onNodeWithTag("2").assertExists()
        rule.runOnIdle {
            assertThat(state.layoutInfo.visibleItems.map { it.index }).doesNotContain(2)
        }
        rule.onNodeWithTag("3").assertDoesNotExist()
        assertThat(rule.onNodeWithTag("0").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("1").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun reverseLayout_prefetchingBackwardAfterSmallScroll() {
        rule.setContent {
            state =
                rememberTransformingLazyColumnState(
                    initialAnchorItemIndex = 5,
                    initialAnchorItemScrollOffset = -10,
                )
            TestContent(reverseLayout = true)
        }

        rule.onNodeWithTag("3").assertDoesNotExist()
        rule.runOnIdle { runBlocking { state.scrollBy(-5f) } }

        rule.waitForIdle()
        rule.onNodeWithTag("3").assertExists()
        rule.runOnIdle {
            assertThat(state.layoutInfo.visibleItems.map { it.index }).doesNotContain(3)
        }
        rule.onNodeWithTag("2").assertDoesNotExist()
        assertThat(rule.onNodeWithTag("4").getUnclippedBoundsInRoot().top)
            .isGreaterThan(rule.onNodeWithTag("5").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun prefetchingWithContentPadding_forward_prefetchesNextItem() {
        val paddingPx = 20
        val paddingDp = with(rule.density) { paddingPx.toDp() }
        // Viewport of 210px with 0 spacing: without 20px beforeContentPadding, item 2 (200..300)
        // would be visible initially; with 20px padding, items 0..1 span 20..220 so item 2 starts
        // off-screen and prefetches on scrollBy(5f) while remaining outside visibleItems.
        val containerSizeDp = with(rule.density) { (2 * itemSizePx + 10).toDp() }
        rule.setContent {
            state = rememberTransformingLazyColumnState()
            TestContent(
                containerSizeDp = containerSizeDp,
                contentPadding = PaddingValues(vertical = paddingDp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            )
        }

        rule.runOnIdle {
            assertThat(state.layoutInfo.beforeContentPadding).isEqualTo(paddingPx)
            assertThat(state.layoutInfo.afterContentPadding).isEqualTo(paddingPx)
        }
        rule.onNodeWithTag("2").assertDoesNotExist()
        rule.runOnIdle { runBlocking { state.scrollBy(5f) } }
        rule.waitForIdle()
        rule.onNodeWithTag("2").assertExists()
        rule.runOnIdle {
            assertThat(state.layoutInfo.visibleItems.map { it.index }).doesNotContain(2)
        }
        rule.onNodeWithTag("3").assertDoesNotExist()
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Test
    fun nestedInsideHorizontalPager_prefetchesAndScrollsInnerList() {
        val pageCount = 4
        val pagerItemHeight = 80.dp
        val pagerHeight = 120.dp
        val pagerState = PagerState(pageCount = { pageCount })
        val tlcStates = List(pageCount) { TransformingLazyColumnState() }
        rule.setContent {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.size(width = 180.dp, height = pagerHeight).testTag(listTag),
                gestureInclusion =
                    object : GestureInclusion {
                        override fun ignoreGestureStart(
                            offset: Offset,
                            layoutCoordinates: LayoutCoordinates,
                        ): Boolean = false
                    },
            ) { page ->
                TransformingLazyColumn(
                    state = tlcStates[page],
                    modifier = Modifier.fillMaxSize().testTag("tlc-$page"),
                ) {
                    items(itemsCount) { index ->
                        Box(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .height(pagerItemHeight)
                                    .testTag("page-$page-item-$index")
                        ) {
                            BasicText(text = "page-$page-item-$index")
                        }
                    }
                }
            }
        }

        // Initially page 0 items 0..1 are visible; item 2 and page 1 are not yet composed.
        rule.onNodeWithTag("page-0-item-0").assertIsDisplayed()
        rule.onNodeWithTag("page-0-item-2").assertDoesNotExist()
        rule.onNodeWithTag("page-1-item-0").assertDoesNotExist()

        // Partial horizontal pager scroll toward page 1 composes page 1's TLC before settling.
        rule.runOnIdle { runBlocking { pagerState.scrollBy(20f) } }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(pagerState.currentPage).isEqualTo(0) }
        rule.onNodeWithTag("page-1-item-0").assertExists()
        rule.runOnIdle { runBlocking { pagerState.scrollBy(-20f) } }
        rule.waitForIdle()

        // Inner TLC scroll on page 0 prefetches off-screen item 2 without making it visible yet.
        rule.runOnIdle { runBlocking { tlcStates[0].scrollBy(5f) } }
        rule.waitForIdle()
        rule.onNodeWithTag("page-0-item-2").assertExists()
        rule.runOnIdle {
            assertThat(tlcStates[0].layoutInfo.visibleItems.map { it.index }).doesNotContain(2)
        }
        rule.onNodeWithTag("page-0-item-3").assertDoesNotExist()

        for (page in 0 until pageCount) {
            rule.runOnIdle {
                assertWithMessage("forward page=$page").that(pagerState.currentPage).isEqualTo(page)
            }
            rule.onNodeWithTag("page-$page-item-0").assertIsDisplayed()
            if (page < pageCount - 1) {
                val anchorBefore = rule.runOnIdle { tlcStates[page].anchorItemIndex }
                rule.onNodeWithTag("tlc-$page").performTouchInput { swipeUp() }
                rule.waitForIdle()
                rule.runOnIdle {
                    assertWithMessage("page=$page inner TLC did not scroll")
                        .that(tlcStates[page].canScrollBackward)
                        .isTrue()
                    assertWithMessage("page=$page inner TLC anchor did not advance")
                        .that(tlcStates[page].anchorItemIndex)
                        .isGreaterThan(anchorBefore)
                }
                rule.onNodeWithTag(listTag).performTouchInput { swipeLeft() }
                rule.waitForIdle()
            }
        }

        for (page in (0 until pageCount).reversed()) {
            rule.runOnIdle {
                assertWithMessage("backward page=$page")
                    .that(pagerState.currentPage)
                    .isEqualTo(page)
            }
            if (page > 0) {
                rule.onNodeWithTag(listTag).performTouchInput { swipeRight() }
                rule.waitForIdle()
            }
        }
    }

    @Test
    fun nestedInsideVerticalPager_prefetchesInnerListAndHandsOffNestedScroll() {
        val pageCount = 4
        val pagerItemHeight = 80.dp
        val pagerHeight = 120.dp
        val fullInnerScrollPx = with(rule.density) { 2_000.dp.toPx() }
        val pagerState = PagerState(pageCount = { pageCount })
        val tlcStates = List(pageCount) { TransformingLazyColumnState() }
        rule.setContent {
            VerticalPager(
                state = pagerState,
                modifier = Modifier.size(width = 180.dp, height = pagerHeight).testTag(listTag),
            ) { page ->
                TransformingLazyColumn(
                    state = tlcStates[page],
                    modifier = Modifier.fillMaxSize().testTag("tlc-$page"),
                ) {
                    items(itemsCount) { index ->
                        Box(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .height(pagerItemHeight)
                                    .testTag("page-$page-item-$index")
                        ) {
                            BasicText(text = "page-$page-item-$index")
                        }
                    }
                }
            }
        }

        // Initially page 0 items 0..1 are visible; item 2 and page 1 are not yet composed.
        rule.onNodeWithTag("page-0-item-0").assertIsDisplayed()
        rule.onNodeWithTag("page-0-item-2").assertDoesNotExist()
        rule.onNodeWithTag("page-1-item-0").assertDoesNotExist()

        // Inner TLC scroll on page 0 prefetches off-screen item 2 without making it visible yet.
        rule.runOnIdle { runBlocking { tlcStates[0].scrollBy(5f) } }
        rule.waitForIdle()
        rule.onNodeWithTag("page-0-item-2").assertExists()
        rule.runOnIdle {
            assertThat(tlcStates[0].layoutInfo.visibleItems.map { it.index }).doesNotContain(2)
        }
        rule.onNodeWithTag("page-0-item-3").assertDoesNotExist()

        // Partial vertical pager scroll toward page 1 composes page 1's TLC before settling.
        rule.runOnIdle { runBlocking { pagerState.scrollBy(20f) } }
        rule.waitForIdle()
        rule.runOnIdle { assertThat(pagerState.currentPage).isEqualTo(0) }
        rule.onNodeWithTag("page-1-item-0").assertExists()
        rule.runOnIdle { runBlocking { pagerState.scrollBy(-20f) } }
        rule.waitForIdle()

        for (page in 0 until pageCount) {
            rule.runOnIdle {
                assertWithMessage("forward page=$page").that(pagerState.currentPage).isEqualTo(page)
            }
            rule.onNodeWithTag("page-$page-item-0").assertIsDisplayed()
            if (page < pageCount - 1) {
                // Scroll inner TLC to end so swipeUp on the inner TLC hands off to VerticalPager.
                rule.runOnIdle { runBlocking { tlcStates[page].scrollBy(fullInnerScrollPx) } }
                rule.runOnIdle {
                    assertWithMessage("page=$page should be at end before handoff")
                        .that(tlcStates[page].canScrollForward)
                        .isFalse()
                }
                rule.onNodeWithTag("tlc-$page").performTouchInput { swipeUp() }
            }
        }

        for (page in (0 until pageCount).reversed()) {
            rule.runOnIdle {
                assertWithMessage("backward page=$page")
                    .that(pagerState.currentPage)
                    .isEqualTo(page)
            }
            if (page > 0) {
                // Return inner TLC to start so swipeDown on the inner TLC hands off to pager.
                rule.runOnIdle { runBlocking { tlcStates[page].scrollBy(-fullInnerScrollPx) } }
                rule.runOnIdle {
                    assertWithMessage("page=$page should be at start before handoff")
                        .that(tlcStates[page].canScrollBackward)
                        .isFalse()
                }
                rule.onNodeWithTag("tlc-$page").performTouchInput { swipeDown() }
            }
        }
    }

    @Composable
    private fun TestContent(
        containerSizeDp: Dp = 1.5f * itemSizeDp,
        reverseLayout: Boolean = false,
        contentPadding: PaddingValues = PaddingValues(),
        verticalArrangement: Arrangement.Vertical =
            Arrangement.spacedBy(
                space = 4.dp,
                alignment = if (!reverseLayout) Alignment.Top else Alignment.Bottom,
            ),
    ) =
        TransformingLazyColumn(
            modifier = Modifier.height(containerSizeDp).testTag(listTag),
            state = state,
            reverseLayout = reverseLayout,
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
        ) {
            items(itemsCount) {
                Spacer(modifier = Modifier.height(itemSizeDp).testTag(it.toString()))
            }
        }
}
