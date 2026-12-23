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

package androidx.wear.compose.material3

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IdlingDetectorUnconfinedDispatcherTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @get:Rule
    val rule = createComposeRule(ComposeUiTestConfig(UnconfinedTestDispatcher()))

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_transformingLazyColumn_initialScrollToItem_keepsTimeTextVisible() {
        val timeTextColor = Color.Blue
        var scaffoldState: ScaffoldState? = null
        lateinit var listState: TransformingLazyColumnState

        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            listState = rememberTransformingLazyColumnState()
            LaunchedEffect(Unit) { listState.scrollToItem(10) }
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    timeText = { Box(Modifier.size(40.dp).background(timeTextColor)) },
                ) {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(scrollState = listState) {
                        TransformingLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag(SCROLL_TAG),
                        ) {
                            items(20) { index ->
                                Box(Modifier.size(60.dp)) { Text("Item $index") }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        rule.runOnUiThread {
            assertThat(listState.anchorItemIndex).isGreaterThan(0)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_transformingLazyColumn_swipeThenScrollToIndexAfterIdle_keepsTimeTextVisibleAtOneFrame() {
        val timeTextColor = Color.Blue
        val scrollIndicatorColor = Color.Red
        var scaffoldState: ScaffoldState? = null
        lateinit var listState: TransformingLazyColumnState

        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            listState = rememberTransformingLazyColumnState()
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    timeText = { Box(Modifier.size(40.dp).background(timeTextColor)) },
                ) {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(
                        scrollState = listState,
                        scrollIndicator = {
                            Box(
                                modifier =
                                    Modifier.size(20.dp)
                                        .align(Alignment.CenterEnd)
                                        .background(scrollIndicatorColor)
                            )
                        },
                    ) {
                        TransformingLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag(SCROLL_TAG),
                        ) {
                            items(30) { index ->
                                Box(Modifier.size(60.dp)) { Text("Item $index") }
                            }
                        }
                    }
                }
            }
        }

        // Swipe past item 0 and settle to Idle so ScrollAway resets hasConfirmedScroll.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !listState.isScrollInProgress }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(listState.anchorItemIndex).isGreaterThan(0)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        rule.onNodeWithTag(SCROLL_TAG).performScrollToIndex(20)
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(listState.anchorItemIndex).isAtLeast(15)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Advance past the indicator fade-in spring (~332ms) while still within IDLE_DELAY to
        // ensure
        // ScrollIndicator never appeared either.
        rule.mainClock.advanceTimeBy(500)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_scalingLazyColumn_afterIdle_scrollToItem_keepsTimeTextVisibleAtOneFrame() {
        val timeTextColor = Color.Blue
        val scrollIndicatorColor = Color.Red
        var scaffoldState: ScaffoldState? = null
        lateinit var listState: ScalingLazyListState
        lateinit var scope: CoroutineScope

        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            listState = rememberScalingLazyListState(initialCenterItemIndex = 10)
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    timeText = { Box(Modifier.size(40.dp).background(timeTextColor)) },
                ) {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(
                        scrollState = listState,
                        scrollIndicator = {
                            Box(
                                modifier =
                                    Modifier.size(20.dp)
                                        .align(Alignment.CenterEnd)
                                        .background(scrollIndicatorColor)
                            )
                        },
                    ) {
                        ScalingLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag(SCROLL_TAG),
                        ) {
                            items(30) { index ->
                                Box(Modifier.size(60.dp)) { Text("Item $index") }
                            }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        rule.runOnUiThread { scope.launch { listState.scrollToItem(20) } }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(listState.centerItemIndex).isEqualTo(20)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        rule.mainClock.advanceTimeBy(500)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_transformingLazyColumn_scrollToIndexMidNewWindow_preservesIdleTimer() {
        val timeTextColor = Color.Blue
        val scrollIndicatorColor = Color.Red
        var scaffoldState: ScaffoldState? = null
        lateinit var listState: TransformingLazyColumnState

        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            listState = rememberTransformingLazyColumnState()
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    timeText = { Box(Modifier.size(40.dp).background(timeTextColor)) },
                ) {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(
                        scrollState = listState,
                        scrollIndicator = {
                            Box(
                                modifier =
                                    Modifier.size(20.dp)
                                        .align(Alignment.CenterEnd)
                                        .background(scrollIndicatorColor)
                            )
                        },
                    ) {
                        TransformingLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().testTag(SCROLL_TAG),
                        ) {
                            items(20) { index ->
                                Box(Modifier.size(60.dp)) { Text("Item $index") }
                            }
                        }
                    }
                }
            }
        }

        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
        }

        rule.onNodeWithTag(SCROLL_TAG).performScrollToIndex(10)
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2 + 500)
        rule.runOnUiThread {
            assertThat(listState.anchorItemIndex).isGreaterThan(0)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
        val image = rule.onNodeWithTag(TEST_TAG).captureToImage()
        image.assertContainsColor(timeTextColor)
        image.assertDoesNotContainColor(scrollIndicatorColor)
    }

    @Test
    fun idlingDetector_transformingLazyColumn_touchSwipe_stillLatchesScrollingCooldown() {
        var scaffoldState: ScaffoldState? = null
        lateinit var listState: TransformingLazyColumnState

        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            listState = rememberTransformingLazyColumnState()
            AppScaffold(modifier = Modifier.testTag(TEST_TAG)) {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollState = listState) {
                    TransformingLazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().testTag(SCROLL_TAG),
                    ) {
                        items(20) { index ->
                            Box(Modifier.size(60.dp)) { Text("Item $index") }
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !listState.isScrollInProgress }
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
        }

        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
        }

        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2 + 500)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
    }
}

private const val SCROLL_TAG = "ScrollTag"

@Suppress("UNCHECKED_CAST")
private val LocalStatusBarEnabledForTest: ProvidableCompositionLocal<Boolean>
    get() = LocalStatusBarEnabled as ProvidableCompositionLocal<Boolean>
