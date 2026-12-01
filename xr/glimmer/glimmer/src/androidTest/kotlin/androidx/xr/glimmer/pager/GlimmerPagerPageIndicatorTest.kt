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

package androidx.xr.glimmer.pager

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import androidx.xr.glimmer.Text
import androidx.xr.glimmer.calculateLowEmphasisContentColor
import androidx.xr.glimmer.contentColorProvider
import androidx.xr.glimmer.setGlimmerThemeContent
import androidx.xr.glimmer.testutils.captureToImage
import androidx.xr.glimmer.testutils.createGlimmerRule
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
// The expected min sdk is 35, but we test on 33 for wider device coverage (some APIs are not
// available below 33)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class GlimmerPagerPageIndicatorTest {

    @get:Rule(order = 0)
    val rule = createComposeRule(config = ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    @get:Rule(order = 1) val glimmerRule = createGlimmerRule()

    @Test
    fun direction_updatesDynamicallyAcrossLayoutDirectionAndReverseLayout() {
        val pageCount = 3
        val state = GlimmerPagerState(currentPage = 0) { pageCount }
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)
        var reverseLayout by mutableStateOf(false)

        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                GlimmerHorizontalPager(
                    state = state,
                    modifier = Modifier.size(300.dp),
                    reverseLayout = reverseLayout,
                    pageIndicator = {
                        GlimmerHorizontalPagerDefaults.PageIndicator(
                            state = state,
                            selectedIndicatorColor = SelectedColor,
                            unselectedIndicatorColor = UnselectedColor,
                            modifier = Modifier.testTag(IndicatorTag),
                        )
                    },
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text("Page $page") }
                }
            }
        }

        assertEndpointDotColors(
            visibleDots = pageCount,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        rule.runOnIdle { reverseLayout = true }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = pageCount,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )

        rule.runOnIdle { layoutDirection = LayoutDirection.Rtl }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = pageCount,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        rule.runOnIdle { reverseLayout = false }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = pageCount,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )
    }

    @Test
    fun halfwayToSecondPage_reverseLayout_selectedPillIsRightOfCenter() {
        val state = GlimmerPagerState(currentPage = 0, currentPageOffsetFraction = 0.5f) { 3 }
        rule.setGlimmerThemeContent {
            GlimmerHorizontalPager(
                state = state,
                modifier = Modifier.size(300.dp),
                reverseLayout = true,
                pageIndicator = {
                    GlimmerHorizontalPagerDefaults.PageIndicator(
                        state = state,
                        selectedIndicatorColor = SelectedColor,
                        unselectedIndicatorColor = UnselectedColor,
                        modifier = Modifier.testTag(IndicatorTag),
                    )
                },
            ) { page ->
                Box(Modifier.fillMaxSize()) { Text("Page $page") }
            }
        }

        val pixels = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val halfStepPx = with(rule.density) { (IndicatorCenterToCenter / 2f).toPx() }
        val leftMidX = (pixels.width / 2f - halfStepPx).roundToInt()
        val rightMidX = (pixels.width / 2f + halfStepPx).roundToInt()
        val centerY = pixels.height / 2

        assertWithMessage("Right half-step should be part of expanding selected pill")
            .that(pixels[rightMidX, centerY])
            .isEqualTo(SelectedColor)
        assertWithMessage("Left half-step should not be selected")
            .that(pixels[leftMidX, centerY])
            .isNotEqualTo(SelectedColor)
    }

    @Test
    fun halfwayToSecondPage_rtl_selectedPillIsRightOfCenter() {
        val state = GlimmerPagerState(currentPage = 0, currentPageOffsetFraction = 0.5f) { 3 }
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GlimmerHorizontalPager(
                    state = state,
                    modifier = Modifier.size(300.dp),
                    reverseLayout = false,
                    pageIndicator = {
                        GlimmerHorizontalPagerDefaults.PageIndicator(
                            state = state,
                            selectedIndicatorColor = SelectedColor,
                            unselectedIndicatorColor = UnselectedColor,
                            modifier = Modifier.testTag(IndicatorTag),
                        )
                    },
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text("Page $page") }
                }
            }
        }

        val pixels = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val halfStepPx = with(rule.density) { (IndicatorCenterToCenter / 2f).toPx() }
        val leftMidX = (pixels.width / 2f - halfStepPx).roundToInt()
        val rightMidX = (pixels.width / 2f + halfStepPx).roundToInt()
        val centerY = pixels.height / 2

        assertWithMessage("Right half-step should be part of expanding selected pill")
            .that(pixels[rightMidX, centerY])
            .isEqualTo(SelectedColor)
        assertWithMessage("Left half-step should not be selected")
            .that(pixels[leftMidX, centerY])
            .isNotEqualTo(SelectedColor)
    }

    @Test
    fun halfwayToSecondPage_rtlAndReverseLayout_selectedPillIsLeftOfCenter() {
        val state = GlimmerPagerState(currentPage = 0, currentPageOffsetFraction = 0.5f) { 3 }
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GlimmerHorizontalPager(
                    state = state,
                    modifier = Modifier.size(300.dp),
                    reverseLayout = true,
                    pageIndicator = {
                        GlimmerHorizontalPagerDefaults.PageIndicator(
                            state = state,
                            selectedIndicatorColor = SelectedColor,
                            unselectedIndicatorColor = UnselectedColor,
                            modifier = Modifier.testTag(IndicatorTag),
                        )
                    },
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text("Page $page") }
                }
            }
        }

        val pixels = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val halfStepPx = with(rule.density) { (IndicatorCenterToCenter / 2f).toPx() }
        val leftMidX = (pixels.width / 2f - halfStepPx).roundToInt()
        val rightMidX = (pixels.width / 2f + halfStepPx).roundToInt()
        val centerY = pixels.height / 2

        assertWithMessage("Left half-step should be part of expanding selected pill")
            .that(pixels[leftMidX, centerY])
            .isEqualTo(SelectedColor)
        assertWithMessage("Right half-step should not be selected")
            .that(pixels[rightMidX, centerY])
            .isNotEqualTo(SelectedColor)
    }

    @Test
    fun largePageCount_scrollJumpAndReturn_ltr() = runTest {
        val pageCount = 10
        val state = GlimmerPagerState(currentPage = 0) { pageCount }
        rule.setGlimmerThemeContent {
            GlimmerHorizontalPager(
                state = state,
                modifier = Modifier.size(300.dp),
                reverseLayout = false,
                pageIndicator = {
                    GlimmerHorizontalPagerDefaults.PageIndicator(
                        state = state,
                        selectedIndicatorColor = SelectedColor,
                        unselectedIndicatorColor = UnselectedColor,
                        modifier = Modifier.testTag(IndicatorTag),
                    )
                },
            ) { page ->
                Box(Modifier.fillMaxSize()) { Text("Page $page") }
            }
        }

        rule.waitForIdle()
        withContext(Dispatchers.Main) { state.scrollToPage(pageCount - 1) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )

        withContext(Dispatchers.Main) { state.scrollToPage(0) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )
    }

    @Test
    fun largePageCount_scrollJumpAndReturn_reverseLayout() = runTest {
        val pageCount = 10
        val state = GlimmerPagerState(currentPage = 0) { pageCount }
        rule.setGlimmerThemeContent {
            GlimmerHorizontalPager(
                state = state,
                modifier = Modifier.size(300.dp),
                reverseLayout = true,
                pageIndicator = {
                    GlimmerHorizontalPagerDefaults.PageIndicator(
                        state = state,
                        selectedIndicatorColor = SelectedColor,
                        unselectedIndicatorColor = UnselectedColor,
                        modifier = Modifier.testTag(IndicatorTag),
                    )
                },
            ) { page ->
                Box(Modifier.fillMaxSize()) { Text("Page $page") }
            }
        }

        rule.waitForIdle()
        withContext(Dispatchers.Main) { state.scrollToPage(pageCount - 1) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        withContext(Dispatchers.Main) { state.scrollToPage(0) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )
    }

    @Test
    fun largePageCount_scrollJumpAndReturn_rtl() = runTest {
        val pageCount = 10
        val state = GlimmerPagerState(currentPage = 0) { pageCount }
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GlimmerHorizontalPager(
                    state = state,
                    modifier = Modifier.size(300.dp),
                    reverseLayout = false,
                    pageIndicator = {
                        GlimmerHorizontalPagerDefaults.PageIndicator(
                            state = state,
                            selectedIndicatorColor = SelectedColor,
                            unselectedIndicatorColor = UnselectedColor,
                            modifier = Modifier.testTag(IndicatorTag),
                        )
                    },
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text("Page $page") }
                }
            }
        }

        rule.waitForIdle()
        withContext(Dispatchers.Main) { state.scrollToPage(pageCount - 1) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        withContext(Dispatchers.Main) { state.scrollToPage(0) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )
    }

    @Test
    fun largePageCount_scrollJumpAndReturn_rtlAndReverseLayout() = runTest {
        val pageCount = 10
        val state = GlimmerPagerState(currentPage = 0) { pageCount }
        rule.setGlimmerThemeContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                GlimmerHorizontalPager(
                    state = state,
                    modifier = Modifier.size(300.dp),
                    reverseLayout = true,
                    pageIndicator = {
                        GlimmerHorizontalPagerDefaults.PageIndicator(
                            state = state,
                            selectedIndicatorColor = SelectedColor,
                            unselectedIndicatorColor = UnselectedColor,
                            modifier = Modifier.testTag(IndicatorTag),
                        )
                    },
                ) { page ->
                    Box(Modifier.fillMaxSize()) { Text("Page $page") }
                }
            }
        }

        rule.waitForIdle()
        withContext(Dispatchers.Main) { state.scrollToPage(pageCount - 1) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )

        withContext(Dispatchers.Main) { state.scrollToPage(0) }
        rule.waitForIdle()
        assertEndpointDotColors(
            visibleDots = MaxNumberOfIndicators,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )
    }

    @Test
    fun zeroPages_measuresZeroSize() {
        val state = GlimmerPagerState { 0 }
        setUnboundedIndicator {
            GlimmerHorizontalPagerDefaults.PageIndicator(
                state = state,
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule.onNodeWithTag(ContainerTag).assertWidthIsEqualTo(0.dp).assertHeightIsEqualTo(0.dp)
        rule.onNodeWithTag(IndicatorTag).assertIsNotDisplayed()
    }

    @Test
    fun multiplePages_measuresExpectedWidthUpToMaxCap() {
        var pageCount by mutableIntStateOf(4)
        val state = GlimmerPagerState { pageCount }
        setUnboundedIndicator {
            GlimmerHorizontalPagerDefaults.PageIndicator(
                state = state,
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(expectedWidthFor(visibleDots = 4))
            .assertHeightIsEqualTo(SelectedIndicatorSize)

        rule.runOnIdle { pageCount = 10 }
        rule.waitForIdle()

        rule
            .onNodeWithTag(IndicatorTag)
            .assertWidthIsEqualTo(expectedWidthFor(visibleDots = MaxNumberOfIndicators))
            .assertHeightIsEqualTo(SelectedIndicatorSize)

        rule.runOnIdle { pageCount = 0 }
        rule.waitForIdle()

        rule.onNodeWithTag(ContainerTag).assertWidthIsEqualTo(0.dp).assertHeightIsEqualTo(0.dp)
        rule.onNodeWithTag(IndicatorTag).assertIsNotDisplayed()
    }

    @Test
    fun constrainedSize_respectsMaxConstraints() {
        val state = GlimmerPagerState { 5 }
        rule.setGlimmerThemeContent {
            Box(Modifier.wrapContentSize(unbounded = true)) {
                Box(Modifier.size(80.dp, 10.dp)) {
                    GlimmerHorizontalPagerDefaults.PageIndicator(
                        state = state,
                        modifier = Modifier.testTag(IndicatorTag),
                    )
                }
            }
        }

        rule.onNodeWithTag(IndicatorTag).assertWidthIsEqualTo(80.dp).assertHeightIsEqualTo(10.dp)
    }

    @Test
    fun defaultColors_followContentColor() {
        val contentColor = Color.Black
        val state = GlimmerPagerState(currentPage = 0) { 3 }
        setUnboundedIndicator {
            Box(Modifier.contentColorProvider(contentColor)) {
                GlimmerHorizontalPagerDefaults.PageIndicator(
                    state = state,
                    modifier = Modifier.testTag(IndicatorTag),
                )
            }
        }

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = contentColor,
            expectedRightColor = calculateLowEmphasisContentColor(contentColor),
        )
    }

    @Test
    fun customColors_updateDynamically() {
        val state = GlimmerPagerState(currentPage = 0) { 3 }
        var selectedColor by mutableStateOf(SelectedColor)
        var unselectedColor by mutableStateOf(UnselectedColor)

        setUnboundedIndicator {
            GlimmerHorizontalPagerDefaults.PageIndicator(
                state = state,
                selectedIndicatorColor = selectedColor,
                unselectedIndicatorColor = unselectedColor,
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        rule.runOnIdle {
            selectedColor = Color.Green
            unselectedColor = Color.Yellow
        }
        rule.waitForIdle()

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = Color.Green,
            expectedRightColor = Color.Yellow,
        )
    }

    @Test
    fun partialCustomColor_unspecifiedFallsBackToContentColor() {
        val contentColor = Color.Black
        val state = GlimmerPagerState(currentPage = 0) { 3 }

        setUnboundedIndicator {
            Box(Modifier.contentColorProvider(contentColor)) {
                GlimmerHorizontalPagerDefaults.PageIndicator(
                    state = state,
                    selectedIndicatorColor = SelectedColor,
                    unselectedIndicatorColor = Color.Unspecified,
                    modifier = Modifier.testTag(IndicatorTag),
                )
            }
        }

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = SelectedColor,
            expectedRightColor = calculateLowEmphasisContentColor(contentColor),
        )
    }

    @Test
    fun stateSwap_updatesDisplayedPage() {
        val firstState = GlimmerPagerState(currentPage = 0) { 3 }
        val lastState = GlimmerPagerState(currentPage = 2) { 3 }
        var activeState by mutableStateOf(firstState)

        setUnboundedIndicator {
            GlimmerHorizontalPagerDefaults.PageIndicator(
                state = activeState,
                selectedIndicatorColor = SelectedColor,
                unselectedIndicatorColor = UnselectedColor,
                modifier = Modifier.testTag(IndicatorTag),
            )
        }

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = SelectedColor,
            expectedRightColor = UnselectedColor,
        )

        rule.runOnIdle { activeState = lastState }
        rule.waitForIdle()

        assertEndpointDotColors(
            visibleDots = 3,
            expectedLeftColor = UnselectedColor,
            expectedRightColor = SelectedColor,
        )
    }

    private fun setUnboundedIndicator(content: @Composable () -> Unit) {
        rule.setGlimmerThemeContent {
            Box(Modifier.wrapContentSize(unbounded = true)) {
                Box(Modifier.testTag(ContainerTag)) { content() }
            }
        }
    }

    private fun assertEndpointDotColors(
        visibleDots: Int,
        expectedLeftColor: Color,
        expectedRightColor: Color,
    ) {
        val pixels = rule.onNodeWithTag(IndicatorTag).captureToImage().toPixelMap()
        val halfLengthPx =
            with(rule.density) { IndicatorCenterToCenter.toPx() } * (visibleDots - 1) / 2f
        val leftDotX = (pixels.width / 2f - halfLengthPx).roundToInt()
        val rightDotX = (pixels.width / 2f + halfLengthPx).roundToInt()
        val centerY = pixels.height / 2

        assertWithMessage("Leftmost dot color")
            .that(pixels[leftDotX, centerY])
            .isEqualTo(expectedLeftColor)
        assertWithMessage("Rightmost dot color")
            .that(pixels[rightDotX, centerY])
            .isEqualTo(expectedRightColor)
    }

    private fun expectedWidthFor(visibleDots: Int): Dp =
        IndicatorCenterToCenter * visibleDots + SelectedIndicatorSize
}

private const val ContainerTag = "container"
private const val IndicatorTag = "page-indicator"
private const val MaxNumberOfIndicators = 7
private val IndicatorCenterToCenter = 27.dp
private val SelectedIndicatorSize = 18.dp
private val SelectedColor = Color.Red
private val UnselectedColor = Color.Blue
