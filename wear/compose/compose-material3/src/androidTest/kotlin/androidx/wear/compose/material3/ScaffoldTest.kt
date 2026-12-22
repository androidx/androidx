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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.rememberPagerState
import com.google.common.truth.Truth.assertThat
import junit.framework.TestCase.assertEquals
import kotlin.OptIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test

class ScaffoldTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun app_scaffold_supports_testtag() {
        rule.setContentWithTheme { AppScaffold(modifier = Modifier.testTag(TEST_TAG)) {} }

        rule.onNodeWithTag(TEST_TAG).assertExists()
    }

    @Test
    fun screen_scaffold_supports_testtag() {
        rule.setContentWithTheme { ScreenScaffold(modifier = Modifier.testTag(TEST_TAG)) {} }

        rule.onNodeWithTag(TEST_TAG).assertExists()
    }

    @Test
    fun app_scaffold_displays_content() {
        rule.setContentWithTheme {
            AppScaffold(modifier = Modifier.testTag(TEST_TAG)) { Text(CONTENT_MESSAGE) }
        }

        rule.onNodeWithText(CONTENT_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun screen_scaffold_displays_content() {
        rule.setContentWithTheme {
            ScreenScaffold(modifier = Modifier.testTag(TEST_TAG)) { Text(CONTENT_MESSAGE) }
        }

        rule.onNodeWithText(CONTENT_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun displays_app_time_text_by_default() {
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text(TIME_TEXT_MESSAGE) }) { ScreenScaffold {} }
        }

        rule.onNodeWithText(TIME_TEXT_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun displays_screen_time_text_when_provided() {
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text("App Time Text") }) {
                ScreenScaffold(timeText = { Text(TIME_TEXT_MESSAGE) }) {}
            }
        }

        rule.onNodeWithText(TIME_TEXT_MESSAGE).assertIsDisplayed()
    }

    @Test
    fun displays_screen_time_text_after_app_scaffold_recomposes() {
        val count = mutableStateOf(0)
        rule.setContentWithTheme {
            AppScaffold(
                contentColor =
                    if (count.value % 2 == 0) Color.White else Color.White.copy(alpha = 0.99f),
                timeText = { Text("App Time Text") },
            ) {
                ScreenScaffold(timeText = { Text(TIME_TEXT_MESSAGE) }) {}
            }
        }
        rule.onNodeWithText(TIME_TEXT_MESSAGE).assertIsDisplayed()

        // Force AppScaffold to recompose
        count.value++
        rule.waitForIdle()

        rule.onNodeWithText(TIME_TEXT_MESSAGE).assertIsDisplayed()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun screen_scaffold_preserves_scroll_info_provider_across_recompositions() {
        val timeTextColor = Color.Red
        val recomposeTrigger = mutableStateOf(0)
        rule.setContentWithTheme {
            AppScaffold {
                val scrollState = rememberScalingLazyListState()
                ScreenScaffold(
                    modifier =
                        Modifier.testTag(TEST_TAG)
                            .background(
                                if (recomposeTrigger.value == 0) Color.White else Color.Black
                            ),
                    scrollState = scrollState,
                    scrollIndicator = {
                        Box(
                            modifier =
                                Modifier.size(20.dp)
                                    .align(Alignment.CenterEnd)
                                    .background(Color.Blue)
                        )
                    },
                    timeText = { Box(Modifier.size(20.dp).background(timeTextColor)) },
                ) {
                    ScalingLazyColumn(
                        state = scrollState,
                        modifier =
                            Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                    ) {
                        items(50) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                    }
                }
            }
        }

        // Verify TimeText (Red) is displayed initially.
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Scroll down slightly (50px) so Item 1 remains visible in viewport.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput {
            swipe(start = center, end = center.copy(y = center.y - 50f), durationMillis = 200)
        }
        rule.waitForIdle()
        // Verify TimeText is scrolled away.
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(timeTextColor)

        // Force ScreenScaffold to recompose and verify TimeText stays scrolled away.
        recomposeTrigger.value++
        rule.waitForIdle()
        // Without 'remember' in ScreenScaffold, ScrollInfoProvider is recreated, resetting
        // initialStartOffset and causing TimeText to snap back into view (failing this assertion).
        // With 'remember' in ScreenScaffold, ScrollInfoProvider is preserved, so TimeText stays
        // scrolled away.
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertDoesNotContainColor(timeTextColor)
    }

    @Test
    fun app_scaffold_time_text_updates_dynamically() {
        val currentLambda =
            androidx.compose.runtime.mutableStateOf<@Composable () -> Unit>({
                Text("Initial Time")
            })
        rule.setContentWithTheme {
            AppScaffold(timeText = currentLambda.value) { ScreenScaffold {} }
        }
        rule.onNodeWithText("Initial Time").assertIsDisplayed()

        // Swap the actual lambda instance reference completely
        currentLambda.value = { Text("Updated Time") }
        rule.waitForIdle()

        rule.onNodeWithText("Updated Time").assertIsDisplayed()
    }

    @Test
    fun screen_scaffold_time_text_updates_dynamically() {
        val currentLambda =
            androidx.compose.runtime.mutableStateOf<@Composable () -> Unit>({
                Text("Initial Screen Time")
            })
        rule.setContentWithTheme {
            AppScaffold { ScreenScaffold(timeText = currentLambda.value) {} }
        }
        rule.onNodeWithText("Initial Screen Time").assertIsDisplayed()

        // Swap the actual lambda instance reference completely
        currentLambda.value = { Text("Updated Screen Time") }
        rule.waitForIdle()

        rule.onNodeWithText("Updated Screen Time").assertIsDisplayed()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun app_scaffold_contains_container_color() {
        val containerColor = Color.Red

        rule.setContentWithTheme {
            AppScaffold(modifier = Modifier.testTag(TEST_TAG), containerColor = containerColor) {}
        }

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(containerColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun displays_scroll_indicator_initially_when_scrollable() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithSLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
            )
        }

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(scrollIndicatorColor)
    }

    @Test
    fun idlingDetector_resetsStageToNew_whenScrollInfoProviderChanges() {
        var scaffoldState: ScaffoldState? = null
        val initialProvider = MutableScrollInfoProvider(initialScrolling = true)
        val providerState = mutableStateOf<ScrollInfoProvider?>(initialProvider)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = providerState.value) {}
            }
        }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        rule.runOnUiThread {
            providerState.value = MutableScrollInfoProvider(initialScrolling = false)
        }
        rule.mainClock.advanceTimeByFrame()

        assertScreenStage(scaffoldState, ScreenStage.New)
    }

    @Test
    fun idlingDetector_staysScrolling_whenSwitchingToAlreadyScrollingProvider() {
        var scaffoldState: ScaffoldState? = null
        val providerState =
            mutableStateOf<ScrollInfoProvider?>(MutableScrollInfoProvider(initialScrolling = false))
        val scrollingProvider = MutableScrollInfoProvider(initialScrolling = true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = providerState.value) {}
            }
        }

        // Advance halfway through the initial New window and verify stage remains New.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.New)

        // Switch to an already-scrolling provider so the initial New timer must be
        // cancelled.
        rule.runOnUiThread { providerState.value = scrollingProvider }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Stop the newly attached scrolling provider and verify ScreenStage.Scrolling
        // holds past when the cancelled New timer would have fired.
        rule.runOnUiThread { scrollingProvider.isScrollInProgress = false }
        rule.mainClock.advanceTimeBy(IDLE_DELAY * 3 / 4)
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Advance past the full cooldown and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Switch from Idle to another already-scrolling provider and verify it enters
        // Scrolling.
        val secondScrollingProvider = MutableScrollInfoProvider(initialScrolling = true)
        rule.runOnUiThread { providerState.value = secondScrollingProvider }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Stop the second scrolling provider and verify it holds through the full
        // cooldown before returning to Idle.
        rule.runOnUiThread { secondScrollingProvider.isScrollInProgress = false }
        assertCooldownToIdle(scaffoldState)
    }

    @Test
    fun idlingDetector_providerSwitchMidNewWindow_resetsFullIdleDelay() {
        var scaffoldState: ScaffoldState? = null
        val providerA = MutableScrollInfoProvider(initialScrolling = false)
        val providerB = MutableScrollInfoProvider(initialScrolling = false)
        val providerState = mutableStateOf<ScrollInfoProvider?>(providerA)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = providerState.value) {}
            }
        }

        // Advance halfway through providerA's initial New window, then switch to
        // providerB.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
            providerState.value = providerB
        }
        rule.mainClock.advanceTimeByFrame()

        // Past IDLE_DELAY since providerA started, but before IDLE_DELAY since providerB
        // attached: providerA's timer must have been cancelled so providerB stays in New.
        rule.mainClock.advanceTimeBy(IDLE_DELAY * 3 / 4)
        assertScreenStage(scaffoldState, ScreenStage.New)

        // Advance past providerB's full IDLE_DELAY and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }

    @Test
    fun idlingDetector_nestedPagerAndScreenScaffold_transitionsCleanlyToIdle() {
        var scaffoldState: ScaffoldState? = null
        val provider = MutableScrollInfoProvider(initialScrolling = false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                val pagerState = rememberPagerState(pageCount = { 2 })
                HorizontalPagerScaffold(pagerState = pagerState) {
                    HorizontalPager(state = pagerState) {
                        ScreenScaffold(scrollInfoProvider = provider) {}
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Verify initial New stage.
        assertScreenStage(scaffoldState, ScreenStage.New)

        // Advance past IDLE_DELAY and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Scroll and verify transition through Scrolling cooldown back to Idle.
        assertScrollAndCooldownToIdle(provider, scaffoldState)
    }

    @Test
    fun idlingDetector_nestedPagerAndScreenScaffold_pagerSwipeUpdatesScreenStage() {
        var scaffoldState: ScaffoldState? = null
        lateinit var pagerState: PagerState
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                pagerState = rememberPagerState(pageCount = { 3 })
                HorizontalPagerScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    pagerState = pagerState,
                ) {
                    HorizontalPager(
                        state = pagerState,
                        flingBehavior =
                            PagerScaffoldDefaults.snapWithSpringFlingBehavior(pagerState),
                    ) { page ->
                        ScreenScaffold { Box(Modifier.fillMaxSize()) { Text("Page $page") } }
                    }
                }
            }
        }

        // Advance past IDLE_DELAY and verify initial transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Swipe the pager horizontally in a nested AppScaffold -> HorizontalPagerScaffold
        // -> ScreenScaffold hierarchy and verify it transitions to Scrolling.
        rule.onNodeWithTag(TEST_TAG).performTouchInput { swipeLeft() }
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !pagerState.isScrollInProgress }
        rule.runOnUiThread {
            assertThat(pagerState.currentPage).isEqualTo(1)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
        }

        // Verify stage holds Scrolling through cooldown and then transitions to Idle.
        assertCooldownToIdle(scaffoldState)
    }

    @Test
    fun idlingDetector_standaloneScreenScaffold_tracksScrollAndCooldown() {
        var scaffoldState: ScaffoldState? = null
        val provider = MutableScrollInfoProvider(initialScrolling = false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            ScreenScaffold(scrollInfoProvider = provider) {
                scaffoldState = LocalScaffoldState.current
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Verify standalone ScreenScaffoldState and initial New stage.
        rule.runOnUiThread {
            assertThat(scaffoldState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
        }

        // Advance past IDLE_DELAY and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Scroll and verify transition through Scrolling cooldown back to Idle.
        assertScrollAndCooldownToIdle(provider, scaffoldState)
    }

    @Test
    fun idlingDetector_resetsStageToNew_onNullAndNonNullProviderTransitions() {
        var scaffoldState: ScaffoldState? = null
        val providerState = mutableStateOf<ScrollInfoProvider?>(null)
        val scrollableProvider = MutableScrollInfoProvider(initialScrolling = false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = providerState.value) {}
            }
        }

        // Advance past IDLE_DELAY with null provider and verify Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Attach non-null scrollable provider and verify stage resets to New.
        rule.runOnUiThread { providerState.value = scrollableProvider }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.New)

        // Start scrolling and verify stage transitions to Scrolling.
        rule.runOnUiThread { scrollableProvider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Switch provider back to null and verify stage resets to New.
        rule.runOnUiThread { providerState.value = null }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.New)

        // Advance past IDLE_DELAY and verify transition back to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }

    @Test
    fun idlingDetector_staggeredOverlappingScaffolds_doesNotResetOrExpireEarly() {
        var scaffoldState: ScaffoldState? = null
        val primaryProvider = MutableScrollInfoProvider(initialScrolling = false)
        val inactiveSecondaryProvider = MutableScrollInfoProvider(initialScrolling = true)
        var showInactiveSecondary by mutableStateOf(false)
        var showActiveNullProviderSecondary by mutableStateOf(false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = primaryProvider) {}
                if (showInactiveSecondary) {
                    CompositionLocalProvider(LocalScreenIsActive provides false) {
                        ScreenScaffold(scrollInfoProvider = inactiveSecondaryProvider) {}
                    }
                }
                if (showActiveNullProviderSecondary) {
                    ScreenScaffold(scrollInfoProvider = null) {}
                }
            }
        }

        // Let primary screen reach Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Mount an inactive scrolling scaffold and verify it does not hijack
        // currentScrollInfoProvider or disturb Idle.
        rule.runOnUiThread { showInactiveSecondary = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value)
                .isSameInstanceAs(primaryProvider)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Mount an active null-provider scaffold and verify Idle is not disturbed.
        rule.runOnUiThread { showActiveNullProviderSecondary = true }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Scroll primary, stop, and mount/remount secondary mid-cooldown: stage must
        // remain Scrolling for the full IDLE_DELAY cooldown without resetting to New or expiring
        // early.
        rule.runOnUiThread { primaryProvider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { primaryProvider.isScrollInProgress = false }
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
            showActiveNullProviderSecondary = false
        }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { showActiveNullProviderSecondary = true }
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 4)
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Advance past remaining IDLE_DELAY and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }

    @Test
    fun idlingDetector_resumingScrollDuringCooldown_cancelsIdleTimer() {
        var scaffoldState: ScaffoldState? = null
        val provider = MutableScrollInfoProvider(initialScrolling = false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = provider) {}
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Scroll and stop, advance halfway through cooldown, verify Scrolling, then
        // scroll and stop again.
        rule.runOnUiThread { provider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { provider.isScrollInProgress = false }
        // Advance halfway through the cooldown, then start scrolling again.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
            provider.isScrollInProgress = true
        }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { provider.isScrollInProgress = false }

        // Before IDLE_DELAY elapses after the second scroll (but past IDLE_DELAY from the
        // first), stage must still be Scrolling because the first cooldown timer was cancelled.
        rule.mainClock.advanceTimeBy(IDLE_DELAY * 3 / 4)
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Advance past remaining IDLE_DELAY after the second scroll and verify Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }

    @Test
    fun idlingDetector_nestedStandaloneScreenScaffold_tracksOwnScrollState() {
        var outerScaffoldState: ScaffoldState? = null
        var innerScaffoldState: ScaffoldState? = null
        val outerProvider = MutableScrollInfoProvider(initialScrolling = false)
        val innerProvider = MutableScrollInfoProvider(initialScrolling = false)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            ScreenScaffold(scrollInfoProvider = outerProvider) {
                outerScaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = innerProvider) {
                    innerScaffoldState = LocalScaffoldState.current
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Verify outer and inner scaffolds have distinct ScreenScaffoldState instances.
        rule.runOnUiThread {
            assertThat(outerScaffoldState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(innerScaffoldState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(innerScaffoldState).isNotSameInstanceAs(outerScaffoldState)
        }

        // Advance past IDLE_DELAY and verify both scaffolds transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(outerScaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
            assertThat(innerScaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Scrolling the inner standalone scaffold must update its own stage without
        // disturbing the outer standalone scaffold.
        rule.runOnUiThread { innerProvider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(innerScaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
            assertThat(outerScaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Stop inner scroll and verify inner scaffold cools down to Idle.
        rule.runOnUiThread { innerProvider.isScrollInProgress = false }
        assertCooldownToIdle(innerScaffoldState)
    }

    @Test
    fun screenStageHolder_restartAfterIdle_staysIdleWithoutResettingToNew() {
        val provider = MutableScrollInfoProvider(initialScrolling = false)
        val holder = ScreenStageHolder(mutableStateOf(provider))
        var runDetector by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            if (runDetector) {
                holder.IdlingDetector()
            }
        }

        // Advance past IDLE_DELAY and verify stage reaches Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(holder, ScreenStage.Idle)

        // Stop and restart IdlingDetector on the same holder while provider is unchanged:
        // screenStage must remain Idle instead of spuriously resetting to New.
        rule.runOnUiThread { runDetector = false }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { runDetector = true }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(holder, ScreenStage.Idle)
    }

    @Test
    fun screenStageHolder_restartMidCooldown_restartsIdleTimer() {
        val provider = MutableScrollInfoProvider(initialScrolling = false)
        val holder = ScreenStageHolder(mutableStateOf(provider))
        var runDetector by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            if (runDetector) {
                holder.IdlingDetector()
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Scroll and stop so baseStage is ScreenStage.Scrolling during cooldown.
        rule.runOnUiThread { provider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { provider.isScrollInProgress = false }
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(holder, ScreenStage.Scrolling)

        // Stop and restart IdlingDetector mid-cooldown while provider is unchanged and
        // not scrolling: stage must stay Scrolling and restart the idle timer.
        rule.runOnUiThread { runDetector = false }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { runDetector = true }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(holder, ScreenStage.Scrolling)

        // Advance halfway through the restarted cooldown and verify stage stays
        // Scrolling.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(holder, ScreenStage.Scrolling)

        // Advance past remaining cooldown and verify transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2 + 500)
        assertScreenStage(holder, ScreenStage.Idle)
    }

    @Test
    fun screenStageHolder_screenStage_evaluatesSynchronouslyBeforeFrame() {
        val providerA = MutableScrollInfoProvider(initialScrolling = false)
        val providerState = mutableStateOf<ScrollInfoProvider?>(providerA)
        val holder = ScreenStageHolder(providerState)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme { holder.IdlingDetector() }

        // Advance past IDLE_DELAY and verify stage reaches Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(holder, ScreenStage.Idle)

        // Starting scroll on the active provider must synchronously evaluate to Scrolling
        // before advancing a frame (before IdlingDetector's snapshotFlow runs).
        rule.runOnUiThread {
            providerA.isScrollInProgress = true
            assertThat(holder.screenStage.value).isEqualTo(ScreenStage.Scrolling)
        }

        // Return providerA to Idle so the next check starts from a settled providerA
        // state.
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { providerA.isScrollInProgress = false }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(holder, ScreenStage.Idle)

        // Switching to a different provider that is already scrolling must synchronously
        // evaluate to Scrolling (taking precedence over provider != lastProvider ->
        // ScreenStage.New).
        val scrollingProvider = MutableScrollInfoProvider(initialScrolling = true)
        rule.runOnUiThread {
            providerState.value = scrollingProvider
            assertThat(holder.screenStage.value).isEqualTo(ScreenStage.Scrolling)
        }

        // Advance into Scrolling cooldown on scrollingProvider, then switch to a
        // non-scrolling provider without advancing a frame: stage must synchronously evaluate to
        // New.
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { scrollingProvider.isScrollInProgress = false }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(holder.screenStage.value).isEqualTo(ScreenStage.Scrolling)
            providerState.value = MutableScrollInfoProvider(initialScrolling = false)
            assertThat(holder.screenStage.value).isEqualTo(ScreenStage.New)
        }
    }

    @Test
    fun idlingDetector_scrollState_transitionsToIdleAfterScroll() {
        var scaffoldState: ScaffoldState? = null
        lateinit var scrollState: ScrollState
        lateinit var scope: CoroutineScope
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            scrollState = rememberScrollState()
            scope = rememberCoroutineScope()
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                ScreenScaffold(scrollState = scrollState) {
                    Column(
                        modifier =
                            Modifier.fillMaxSize().verticalScroll(scrollState).testTag(TEST_TAG)
                    ) {
                        repeat(20) { Box(Modifier.size(60.dp)) }
                    }
                }
            }
        }

        // Advance past IDLE_DELAY and verify initial transition to Idle.
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Start an animated scroll and verify screenStage enters Scrolling.
        val animatedTarget = with(rule.density) { 60.dp.roundToPx() }
        val jumpTarget = with(rule.density) { 120.dp.roundToPx() }
        rule.runOnUiThread { scope.launch { scrollState.animateScrollTo(animatedTarget) } }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        // Let the animation finish and verify screenStage stays Scrolling during the
        // cooldown before transitioning back to Idle.
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !scrollState.isScrollInProgress }
        rule.runOnUiThread {
            assertThat(scrollState.value).isEqualTo(animatedTarget)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
        }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)

        // Instant scrollTo must also never leave screenStage stuck in Scrolling (even before
        // IDLE_DELAY elapses).
        rule.runOnUiThread { scope.launch { scrollState.scrollTo(jumpTarget) } }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(scrollState.value).isEqualTo(jumpTarget)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(scrollState.value).isEqualTo(jumpTarget)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Touch swipe must enter Scrolling, stay Scrolling after fling ends, and
        // transition back to Idle after IDLE_DELAY.
        rule.onNodeWithTag(TEST_TAG).performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !scrollState.isScrollInProgress }
        rule.runOnUiThread {
            assertThat(scrollState.value).isGreaterThan(jumpTarget)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
        }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_backNavFromScrolledChild_doesNotFlickerTimeText() {
        val timeTextColor = Color.Blue
        var scaffoldState: ScaffoldState? = null
        val parentProvider =
            MutableScrollInfoProvider(initialScrolling = false, anchorItemOffset = Float.NaN)
        val childProvider =
            MutableScrollInfoProvider(initialScrolling = false, anchorItemOffset = 0f)
        var showChild by mutableStateOf(false)
        var checkingParentDismissal by mutableStateOf(false)
        val observedStagesForParent = mutableListOf<ScreenStage>()
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    modifier = Modifier.testTag(TEST_TAG),
                    timeText = { Box(Modifier.size(40.dp).background(timeTextColor)) },
                ) {
                    scaffoldState = LocalScaffoldState.current
                    CompositionLocalProvider(LocalScreenIsActive provides !showChild) {
                        ScreenScaffold(scrollInfoProvider = parentProvider) {
                            Box(
                                Modifier.fillMaxSize().layout { measurable, constraints ->
                                    if (
                                        checkingParentDismissal &&
                                            scaffoldState
                                                ?.screenContent
                                                ?.currentScrollInfoProvider
                                                ?.value === parentProvider
                                    ) {
                                        observedStagesForParent.add(
                                            scaffoldState!!.screenStage.value
                                        )
                                    }
                                    val placeable = measurable.measure(constraints)
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                            )
                        }
                    }
                    if (showChild) {
                        ScreenScaffold(scrollInfoProvider = childProvider) {}
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Verify TimeText is displayed on the initial parent screen.
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Open child screen and let ScreenContent.ScreenTimeText recompose to
        // childProvider before scrolling the child.
        rule.runOnUiThread { showChild = true }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Scroll child screen, then lift finger so stage remains Scrolling during the
        // IDLE_DELAY cooldown.
        rule.runOnUiThread { childProvider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { childProvider.isScrollInProgress = false }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Dismiss child screen back to the scrolled-down parent screen and inspect the
        // disposal frame for parentProvider.
        rule.runOnUiThread {
            checkingParentDismissal = true
            showChild = false
        }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
            assertThat(observedStagesForParent).doesNotContain(ScreenStage.Scrolling)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Inspect the recomposition/layout frame for parentProvider and verify no
        // Scrolling stage is observed and TimeText stays visible.
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.New)
            assertThat(observedStagesForParent).isNotEmpty()
            assertThat(observedStagesForParent).doesNotContain(ScreenStage.Scrolling)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)

        // Advance 100ms further and verify no Scrolling stage or TimeText flicker occurs.
        rule.mainClock.advanceTimeBy(100)
        rule.runOnUiThread {
            assertThat(observedStagesForParent).doesNotContain(ScreenStage.Scrolling)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun displays_scroll_indicator_initially_when_scrollable_tlc() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithTLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
            )
        }

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun doesnt_display_scroll_indicator_for_small_content_slc() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithSLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
                itemsCount = 1,
            )
        }

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun doesnt_display_scroll_indicator_for_small_content_with_edge_button_slc() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithSLCAndEdgeButton(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
                itemsCount = 1,
            )
        }

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun doesnt_display_scroll_indicator_for_small_content_tlc() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithTLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
                itemsCount = 1,
            )
        }

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun doesnt_display_scroll_indicator_for_small_content_with_edge_button_tlc() {
        val scrollIndicatorColor = Color.Red

        rule.setContentWithTheme {
            TestScreenScaffoldWithTLCAndEdgeButton(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
                itemsCount = 1,
            )
        }

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun hides_scroll_indicator_after_delay() {
        val scrollIndicatorColor = Color.Red
        rule.setContentWithTheme {
            TestScreenScaffoldWithSLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
            )
        }

        // After a 2500 delay, the scroll indicator is animated away. Allow a little longer for the
        // animation to complete.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4000)

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun shows_scroll_indicator_on_scroll_without_app_scaffold() {
        val scrollIndicatorColor = Color.Red
        rule.setContentWithTheme {
            val scrollState = rememberScalingLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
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
                    state = scrollState,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(DEFAULT_ITEMS_COUNT) {
                        Button(onClick = {}, label = { Text("Item ${it + 1}") })
                    }
                }
            }
        }

        // Wait for 5 seconds and verify the scroll indicator is not shown.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(5000)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)

        // Perform a scroll and verify the scroll indicator appears again.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun hides_scroll_indicator_after_delay_lazycolumn() {
        val scrollIndicatorColor = Color.Red
        rule.setContentWithTheme {
            TestScreenScaffoldWithTLC(
                scrollIndicatorColor = scrollIndicatorColor,
                timeTextColor = Color.Blue,
            )
        }

        // After a 2500 delay, the scroll indicator is animated away. Allow a little longer for the
        // animation to complete.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4000)

        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun keeps_scroll_indicator_visible_when_keep_indicator_visible_is_true() {
        val scrollIndicatorColor = Color.Red
        lateinit var scaffoldState: ScaffoldState

        rule.setContentWithTheme {
            val scrollState = rememberScalingLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                scrollIndicator = {
                    scaffoldState = LocalScaffoldState.current!!
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .align(Alignment.CenterEnd)
                                .background(scrollIndicatorColor)
                    )
                },
                timeText = { Box(Modifier.size(20.dp).background(Color.White)) },
            ) {
                ScalingLazyColumn(
                    state = scrollState,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(DEFAULT_ITEMS_COUNT) {
                        Button(onClick = {}, label = { Text("Item ${it + 1}") })
                    }
                }
            }
        }

        // Acquire a hold and verify that the scroll indicator stays visible after the idle delay.
        rule.runOnIdle { scaffoldState.acquireKeepIndicatorVisible() }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4000)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(scrollIndicatorColor)

        // Release the hold and verify that the scroll indicator fades away.
        rule.runOnIdle { scaffoldState.releaseKeepIndicatorVisible() }
        rule.mainClock.advanceTimeBy(4000)
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(scrollIndicatorColor)
    }

    @Test
    fun scaffoldState_keepIndicatorVisible_concurrentHolds_staysTrueWhenOneReleased() {
        val scaffoldState = ScreenScaffoldState(mutableStateOf(null))
        scaffoldState.acquireKeepIndicatorVisible()
        scaffoldState.acquireKeepIndicatorVisible()

        scaffoldState.releaseKeepIndicatorVisible()

        assertThat(scaffoldState.keepIndicatorVisible.value).isTrue()
    }

    @Test
    fun scaffoldState_keepIndicatorVisible_concurrentHolds_becomesFalseWhenAllReleased() {
        val scaffoldState = ScreenScaffoldState(mutableStateOf(null))
        scaffoldState.acquireKeepIndicatorVisible()
        scaffoldState.acquireKeepIndicatorVisible()
        scaffoldState.releaseKeepIndicatorVisible()

        scaffoldState.releaseKeepIndicatorVisible()

        assertThat(scaffoldState.keepIndicatorVisible.value).isFalse()
    }

    @Test
    fun scaffoldState_keepIndicatorVisible_extraReleaseAtZero_doesNotUnderflowSubsequentHold() {
        val scaffoldState = ScreenScaffoldState(mutableStateOf(null))
        scaffoldState.releaseKeepIndicatorVisible()

        scaffoldState.acquireKeepIndicatorVisible()

        assertThat(scaffoldState.keepIndicatorVisible.value).isTrue()
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun shows_time_text_after_delay() {
        val timeTextColor = Color.Red
        rule.setContentWithTheme {
            TestScreenScaffoldWithSLC(
                scrollIndicatorColor = Color.Blue,
                timeTextColor = timeTextColor,
            )
        }

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        // After a 2500 delay, the time text is animated back in. Allow a little longer for the
        // animation to complete.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4000)

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun shows_time_text_after_delay_lazycolumn() {
        val timeTextColor = Color.Red
        rule.setContentWithTheme {
            TestScreenScaffoldWithTLC(
                scrollIndicatorColor = Color.Blue,
                timeTextColor = timeTextColor,
            )
        }

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp(durationMillis = 10) }
        // After a 2500 delay, the time text is animated back in. Allow a little longer for the
        // animation to complete.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4000)

        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(timeTextColor)
    }

    @Test
    fun no_initial_room_for_edge_button() {
        var spaceAvailable: Int = Int.MAX_VALUE

        rule.setContentWithTheme {
            // Ensure we use the same size no mater where this is run.
            Box(Modifier.size(300.dp)) {
                TestScreenScaffoldWithSLCAndEdgeButton(
                    scrollIndicatorColor = Color.Blue,
                    timeTextColor = Color.Red,
                ) {
                    BoxWithConstraints {
                        // Check how much space we have for the edge button
                        spaceAvailable = constraints.maxHeight
                    }
                }
            }
        }

        assertEquals(0, spaceAvailable)
    }

    @Test
    fun no_initial_room_for_edge_button_wear_lazy_column() {
        var spaceAvailable: Int = Int.MAX_VALUE

        rule.setContentWithTheme {
            // Ensure we use the same size no mater where this is run.
            Box(Modifier.size(300.dp)) {
                TestScreenScaffoldWithTLCAndEdgeButton(
                    scrollIndicatorColor = Color.Blue,
                    timeTextColor = Color.Red,
                ) {
                    BoxWithConstraints {
                        // Check how much space we have for the edge button
                        spaceAvailable = constraints.maxHeight
                    }
                }
            }
        }

        assertEquals(0, spaceAvailable)
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun plenty_of_room_for_edge_button_after_scroll() {
        var spaceAvailable: Int = Int.MAX_VALUE
        var expectedSpace = 0f
        // The logic for this test only works if `screenSize` <= the actual screen size on the
        // device under test.
        val screenSize = SMALL_SCREEN_WIDTH.dp
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                val density = LocalDensity.current
                expectedSpace = with(density) { ((screenSize - ButtonDefaults.Height) / 2).toPx() }

                Box(Modifier.size(screenSize)) {
                    TestScreenScaffoldWithSLCAndEdgeButton(
                        scrollIndicatorColor = Color.Blue,
                        timeTextColor = Color.Red,
                        itemsCount = 10,
                    ) {
                        // Check how much space we have for the edge button
                        BoxWithConstraints { spaceAvailable = constraints.maxHeight }
                    }
                }
            }
        }

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()

        // Use floats so we can specify a pixel of tolerance. SLC is less precise with respect to
        // contentPadding, hence the tolerance is higher.
        assertThat(spaceAvailable.toFloat()).isWithin(1.5f).of(expectedSpace)
    }

    @Test
    fun room_for_edge_button_without_animation_in_inspection_mode() {
        var spaceAvailable: Int = Int.MAX_VALUE
        // Previews render a single frame: the edge button can't rely on its reveal animation.
        rule.mainClock.autoAdvance = false

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                // Ensure we use the same size no mater where this is run.
                Box(Modifier.size(300.dp)) {
                    // A single item, so there is room for the edge button below it.
                    TestScreenScaffoldWithTLCAndEdgeButton(
                        scrollIndicatorColor = Color.Blue,
                        timeTextColor = Color.Red,
                        itemsCount = 1,
                    ) {
                        BoxWithConstraints { spaceAvailable = constraints.maxHeight }
                    }
                }
            }
        }
        rule.waitForIdle()

        assertThat(spaceAvailable).isGreaterThan(0)
    }

    @Test
    fun room_for_edge_button_after_scroll_in_inspection_mode() {
        val edgeButtonTag = "EB_TAG"
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                Box(Modifier.size(300.dp)) {
                    TestScreenScaffoldWithTLCAndEdgeButton(
                        scrollIndicatorColor = Color.Blue,
                        timeTextColor = Color.Red,
                        itemsCount = 10,
                    ) {
                        EdgeButton(onClick = {}, Modifier.testTag(edgeButtonTag)) {
                            Text("Edge Button")
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(edgeButtonTag).assertIsNotDisplayed()

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()

        rule.onNodeWithTag(edgeButtonTag).assertIsDisplayed()
    }

    @Test
    fun edge_button_hidden_after_scrolling_back_in_inspection_mode() {
        val edgeButtonTag = "EB_TAG"
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                Box(Modifier.size(300.dp)) {
                    TestScreenScaffoldWithTLCAndEdgeButton(
                        scrollIndicatorColor = Color.Blue,
                        timeTextColor = Color.Red,
                        itemsCount = 10,
                    ) {
                        EdgeButton(onClick = {}, Modifier.testTag(edgeButtonTag)) {
                            Text("Edge Button")
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // Verify edge button is initially not displayed.
        rule.onNodeWithTag(edgeButtonTag).assertIsNotDisplayed()

        // Scroll to bottom and verify edge button is displayed.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()
        rule.onNodeWithTag(edgeButtonTag).assertIsDisplayed()

        // Scroll back up and verify edge button is hidden again.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeDown() } }
        rule.waitForIdle()
        rule.onNodeWithTag(edgeButtonTag).assertIsNotDisplayed()
    }

    @Test
    fun no_initial_room_for_edge_button_lc() {
        var spaceAvailable: Int = Int.MAX_VALUE

        rule.setContentWithTheme {
            // Ensure we use the same size no mater where this is run.
            Box(Modifier.size(300.dp)) {
                TestEdgeButtonLazyColumn {
                    BoxWithConstraints {
                        // Check how much space we have for the edge button
                        spaceAvailable = constraints.maxHeight
                    }
                }
            }
        }

        assertEquals(0, spaceAvailable)
    }

    @Test fun no_room_for_edge_button_after_scroll_lc() = check_edge_button_lc(0.dp)

    @Test
    fun some_room_for_edge_button_after_scroll_lc() = check_edge_button_lc(50.dp, itemsCount = 10)

    @Test
    fun big_room_for_edge_button_after_scroll_reversed_slc() = check_edge_button_reversed_slc(75.dp)

    @Test
    fun some_room_for_edge_button_after_scroll_reversed_slc() =
        check_edge_button_reversed_slc(50.dp)

    /*
     * Set up an AppScaffold + ScreenScaffold (with an EdgeButton slot) + ScalingLazyColumn
     * Check that when we scroll all the way down, there is no space for the edge button, and when
     * we scroll all the way up, there is the expected space (equal to verticalPadding)
     */
    private fun check_edge_button_reversed_slc(verticalPadding: Dp) {
        var spaceAvailable: Int = Int.MAX_VALUE
        var expectedSpace: Float = Float.MAX_VALUE
        val screenSize = 300.dp
        rule.setContentWithTheme {
            expectedSpace = with(LocalDensity.current) { verticalPadding.toPx().coerceAtLeast(0f) }

            Box(Modifier.size(screenSize)) {
                TestEdgeButtonScalingLazyColumn(
                    verticalPadding = verticalPadding,
                    itemsCount = 10,
                    reverseLayout = true,
                ) {
                    // Check how much space we have for the edge button
                    BoxWithConstraints { spaceAvailable = constraints.maxHeight }
                }
            }
        }

        // Scroll all the way down and verify no space for the edge button.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeDown() } }
        rule.waitForIdle()
        // Use floats so we can specify a pixel of tolerance.
        assertThat(spaceAvailable.toFloat()).isWithin(1f).of(0f)

        // Scroll all the way up and verify expected space for the edge button.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()
        // Use floats so we can specify a pixel of tolerance. SLC is less precise with respect to
        // contentPadding, hence the tolerance is higher.
        assertThat(spaceAvailable.toFloat()).isWithin(1.5f).of(expectedSpace)
    }

    @Test
    fun no_room_for_edge_button_after_scroll_reversed_lc() = check_edge_button_reversed_lc(0.dp)

    @Test
    fun some_room_for_edge_button_after_scroll_reversed_lc() = check_edge_button_reversed_lc(50.dp)

    @Test
    fun test_edge_button_added_dynamically() {
        val edgeButtonTag = "EB_TAG"
        val showEdgeButton = mutableStateOf(false)
        rule.setContentWithTheme {
            AppScaffold {
                val scrollState = rememberTransformingLazyColumnState()
                ScreenScaffold(
                    scrollState = scrollState,
                    edgeButton = {
                        if (showEdgeButton.value) {
                            EdgeButton(onClick = {}, Modifier.testTag(edgeButtonTag)) { Text("EB") }
                        }
                    },
                ) { padding ->
                    TransformingLazyColumn(
                        state = scrollState,
                        modifier =
                            Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                        contentPadding = padding,
                    ) {
                        items(10) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                    }
                }
            }
        }

        // Scroll down and verify edge button does not exist while hidden.
        repeat(3) {
            rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
            rule.waitForIdle()
        }
        rule.onNodeWithTag(edgeButtonTag).assertDoesNotExist()

        // Enable edge button, scroll down, and verify it is displayed.
        showEdgeButton.value = true
        rule.waitForIdle()
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag(edgeButtonTag).assertIsDisplayed()
    }

    /*
     * Set up an AppScaffold + ScreenScaffold (with an EdgeButton slot) + LazyColumn
     * Check that when we scroll all the way down, there is no space for the edge button, and when
     * we scroll all the way up, there is the expected space (equal to verticalPadding)
     */
    private fun check_edge_button_reversed_lc(verticalPadding: Dp) {
        var spaceAvailable: Int = Int.MAX_VALUE
        var expectedSpace: Float = Float.MAX_VALUE
        val screenSize = 300.dp
        rule.setContentWithTheme {
            expectedSpace = with(LocalDensity.current) { verticalPadding.toPx().coerceAtLeast(0f) }

            Box(Modifier.size(screenSize)) {
                TestEdgeButtonLazyColumn(
                    verticalPadding = verticalPadding,
                    itemsCount = 10,
                    reverseLayout = true,
                ) {
                    // Check how much space we have for the edge button
                    BoxWithConstraints { spaceAvailable = constraints.maxHeight }
                }
            }
        }

        // Scroll all the way down and verify no space for the edge button.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeDown() } }
        rule.waitForIdle()
        // Use floats so we can specify a pixel of tolerance.
        assertThat(spaceAvailable.toFloat()).isWithin(1f).of(0f)

        // Scroll all the way up and verify expected space for the edge button.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()
        // Use floats so we can specify a pixel of tolerance.
        assertThat(spaceAvailable.toFloat()).isWithin(1f).of(expectedSpace)
    }

    private fun check_edge_button_lc(
        verticalPadding: Dp = 0.dp,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
    ) {
        var spaceAvailable: Int = Int.MAX_VALUE
        var expectedSpace: Float = Float.MAX_VALUE
        val screenSize = 300.dp
        rule.setContentWithTheme {
            expectedSpace = with(LocalDensity.current) { verticalPadding.toPx().coerceAtLeast(0f) }

            Box(Modifier.size(screenSize)) {
                TestEdgeButtonLazyColumn(verticalPadding, itemsCount) {
                    // Check how much space we have for the edge button
                    BoxWithConstraints { spaceAvailable = constraints.maxHeight }
                }
            }
        }

        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { repeat(5) { swipeUp() } }
        rule.waitForIdle()

        // Use floats so we can specify a pixel of tolerance.
        assertThat(spaceAvailable.toFloat()).isWithin(1f).of(expectedSpace)
    }

    @Composable
    private fun TestScreenScaffoldWithSLCAndEdgeButton(
        scrollIndicatorColor: Color,
        timeTextColor: Color,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
        @Suppress("ComposableLambdaParameterNaming")
        edgeButton: @Composable BoxScope.() -> Unit = {
            EdgeButton(onClick = {}) { Text("Edge Button") }
        },
    ) {
        AppScaffold {
            val scrollState = rememberScalingLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                scrollIndicator = {
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .align(Alignment.CenterEnd)
                                .background(scrollIndicatorColor)
                    )
                },
                timeText = { Box(Modifier.size(20.dp).background(timeTextColor)) },
                edgeButton = edgeButton,
                edgeButtonSpacing = ScreenScaffoldDefaults.EdgeButtonMinSpacing,
            ) {
                ScalingLazyColumn(
                    state = scrollState,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    @Composable
    private fun TestScreenScaffoldWithSLC(
        scrollIndicatorColor: Color,
        timeTextColor: Color,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
    ) {
        AppScaffold {
            val scrollState = rememberScalingLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                scrollIndicator = {
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .align(Alignment.CenterEnd)
                                .background(scrollIndicatorColor)
                    )
                },
                timeText = { Box(Modifier.size(20.dp).background(timeTextColor)) },
            ) {
                ScalingLazyColumn(
                    state = scrollState,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    @Composable
    private fun TestScreenScaffoldWithTLC(
        scrollIndicatorColor: Color,
        timeTextColor: Color,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
    ) {
        AppScaffold {
            val scrollState = rememberTransformingLazyColumnState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                scrollIndicator = {
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .align(Alignment.CenterEnd)
                                .background(scrollIndicatorColor)
                    )
                },
                timeText = { Box(Modifier.size(20.dp).background(timeTextColor)) },
            ) {
                TransformingLazyColumn(
                    state = scrollState,
                    contentPadding = it,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    @Composable
    private fun TestScreenScaffoldWithTLCAndEdgeButton(
        scrollIndicatorColor: Color,
        timeTextColor: Color,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
        @Suppress("ComposableLambdaParameterNaming")
        edgeButton: @Composable BoxScope.() -> Unit = {
            EdgeButton(onClick = {}) { Text("Edge Button") }
        },
    ) {
        AppScaffold {
            val scrollState = rememberTransformingLazyColumnState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                scrollIndicator = {
                    Box(
                        modifier =
                            Modifier.size(20.dp)
                                .align(Alignment.CenterEnd)
                                .background(scrollIndicatorColor)
                    )
                },
                timeText = { Box(Modifier.size(20.dp).background(timeTextColor)) },
                edgeButton = edgeButton,
                edgeButtonSpacing = 0.dp,
            ) {
                TransformingLazyColumn(
                    state = scrollState,
                    contentPadding = it,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    @Composable
    private fun TestEdgeButtonLazyColumn(
        verticalPadding: Dp = 0.dp,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
        reverseLayout: Boolean = false,
        @Suppress("ComposableLambdaParameterNaming")
        edgeButton: @Composable BoxScope.() -> Unit = {},
    ) {
        AppScaffold {
            val scrollState = rememberLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                edgeButton = edgeButton,
                edgeButtonSpacing = 0.dp,
            ) {
                LazyColumn(
                    state = scrollState,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = verticalPadding),
                    reverseLayout = reverseLayout,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    @Composable
    private fun TestEdgeButtonScalingLazyColumn(
        verticalPadding: Dp = 0.dp,
        itemsCount: Int = DEFAULT_ITEMS_COUNT,
        reverseLayout: Boolean = false,
        @Suppress("ComposableLambdaParameterNaming")
        edgeButton: @Composable BoxScope.() -> Unit = {},
    ) {
        AppScaffold {
            val scrollState = rememberScalingLazyListState()
            ScreenScaffold(
                modifier = Modifier.testTag(TEST_TAG),
                scrollState = scrollState,
                edgeButton = edgeButton,
                edgeButtonSpacing = 0.dp,
            ) {
                ScalingLazyColumn(
                    state = scrollState,
                    autoCentering = null,
                    modifier = Modifier.fillMaxSize().background(Color.Black).testTag(SCROLL_TAG),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = verticalPadding),
                    reverseLayout = reverseLayout,
                ) {
                    items(itemsCount) { Button(onClick = {}, label = { Text("Item ${it + 1}") }) }
                }
            }
        }
    }

    data class TestConstraintsScope(val constraints: Constraints)

    @Composable
    fun BoxWithConstraints(onPlaced: TestConstraintsScope.() -> Unit) {
        Box(
            modifier =
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    onPlaced(TestConstraintsScope(constraints))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
        )
    }

    @Test
    fun screenStack_timeText_topScreenOverride_takesPrecedence() {
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text("App Time") }) {
                ScreenScaffold(timeText = { Text("Screen 1 Time") }) {
                    ScreenScaffold(timeText = { Text("Screen 2 Time") }) {}
                }
            }
        }

        rule.onNodeWithText("Screen 2 Time").assertExists()
    }

    @Test
    fun screenStack_timeText_topScreenNull_inheritsUnderlyingScreenOverride() {
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text("App Time") }) {
                ScreenScaffold(timeText = { Text("Screen 1 Time") }) {
                    ScreenScaffold(timeText = null) {}
                }
            }
        }

        rule.onNodeWithText("Screen 1 Time").assertExists()
    }

    @Test
    fun screenStack_timeText_allScreensNull_fallsBackToAppScaffold() {
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text("App Time") }) {
                ScreenScaffold(timeText = null) { ScreenScaffold(timeText = null) {} }
            }
        }

        rule.onNodeWithText("App Time").assertExists()
    }

    @Test
    fun screenStack_statusBar_topScreenInherit_inheritsUnderlyingScreenOverride() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = { TimeText() }) { ScreenScaffold {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun screenStack_statusBar_allScreensInherit_fallsBackToAppScaffold() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold { ScreenScaffold {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isTrue()
        }
    }

    @Test
    fun screenScaffold_explicitStatusBarModes_resolveDirectly() {
        var enabledScreenShow: Boolean? = null
        var disabledScreenShow: Boolean? = null
        var enabledTopPadding = 0.dp
        var disabledTopPadding = 0.dp

        rule.setContentWithTheme {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                            enabledTopPadding = contentPadding.calculateTopPadding()
                            enabledScreenShow = LocalStatusBarState.current?.showStatusBar?.value
                        }
                        ScreenScaffold(
                            timeText = { TimeText() },
                            contentPadding = PaddingValues(0.dp),
                        ) { contentPadding ->
                            disabledTopPadding = contentPadding.calculateTopPadding()
                            disabledScreenShow = LocalStatusBarState.current?.showStatusBar?.value
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(enabledScreenShow).isTrue()
            assertThat(enabledTopPadding).isGreaterThan(0.dp)
            assertThat(disabledScreenShow).isFalse()
            assertThat(disabledTopPadding).isEqualTo(0.dp)
        }
    }

    @Test
    fun screenScaffold_inheritStatusBarMode_inheritsFromParentScreen() {
        var outerShow: Boolean? = null
        var innerShow: Boolean? = null
        var innerTopPadding = 0.dp

        rule.setContentWithTheme {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        ScreenScaffold(timeText = { TimeText() }) {
                            outerShow = LocalStatusBarState.current?.showStatusBar?.value
                            ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                                innerTopPadding = contentPadding.calculateTopPadding()
                                innerShow = LocalStatusBarState.current?.showStatusBar?.value
                            }
                        }
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(outerShow).isFalse()
            assertThat(innerShow).isFalse()
            assertThat(innerTopPadding).isEqualTo(0.dp)
        }
    }

    @Test
    fun screenScaffold_inheritStatusBarMode_whenNoParentScreen_inheritsFromAppScaffold() {
        var screenShow: Boolean? = null
        var doesAppScaffoldWantStatusBar by mutableStateOf(true)
        var topPadding = 0.dp
        rule.setContentWithTheme {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold(
                        timeText =
                            if (doesAppScaffoldWantStatusBar) AppScaffoldDefaults.timeText else ({})
                    ) {
                        ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                            topPadding = contentPadding.calculateTopPadding()
                            screenShow = LocalStatusBarState.current?.showStatusBar?.value
                        }
                    }
                }
            }
        }

        // Verify screen inherits status bar enabled and top padding from AppScaffold.
        rule.runOnIdle {
            assertThat(screenShow).isTrue()
            assertThat(topPadding).isGreaterThan(0.dp)
        }

        // Disable status bar on AppScaffold and verify screen updates to disabled.
        rule.runOnUiThread { doesAppScaffoldWantStatusBar = false }
        rule.runOnIdle {
            assertThat(screenShow).isFalse()
            assertThat(topPadding).isEqualTo(0.dp)
        }
    }

    @Test
    fun pagerScaffold_inheritStatusBarMode_inheritsFromAppScaffold() {
        var pageScreenShow: Boolean? = null
        var doesAppScaffoldWantStatusBar by mutableStateOf(true)
        var topPadding = 0.dp
        rule.setContentWithTheme {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold(
                        timeText =
                            if (doesAppScaffoldWantStatusBar) AppScaffoldDefaults.timeText else ({})
                    ) {
                        val pagerState = rememberPagerState { 1 }
                        HorizontalPagerScaffold(pagerState = pagerState) {
                            ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                                topPadding = contentPadding.calculateTopPadding()
                                pageScreenShow = LocalStatusBarState.current?.showStatusBar?.value
                            }
                        }
                    }
                }
            }
        }

        // Verify page screen inherits status bar enabled and top padding from AppScaffold.
        rule.runOnIdle {
            assertThat(pageScreenShow).isTrue()
            assertThat(topPadding).isGreaterThan(0.dp)
        }

        // Disable status bar on AppScaffold and verify page screen updates to disabled.
        rule.runOnUiThread { doesAppScaffoldWantStatusBar = false }
        rule.runOnIdle {
            assertThat(pageScreenShow).isFalse()
            assertThat(topPadding).isEqualTo(0.dp)
        }
    }

    @Test
    fun pagerScaffold_registersWithScreenContent_statusBarAndScrollInfo() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 1 }
                    HorizontalPagerScaffold(pagerState = pagerState) { Box {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value).isNotNull()
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isTrue()
        }
    }

    @Test
    fun pagerScaffold_childScreenScaffold_layersStatusBarOnTopOfPager() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 1 }
                    HorizontalPagerScaffold(pagerState = pagerState) {
                        ScreenScaffold(timeText = {}) {}
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun pagerScaffold_whenAppStatusBarDisabled_registersDisabledWithScreenContent() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold(timeText = {}) {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 1 }
                    HorizontalPagerScaffold(pagerState = pagerState) { Box {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun verticalPagerScaffold_registersWithScreenContent_statusBarAndScrollInfo() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 2 }
                    VerticalPagerScaffold(pagerState = pagerState) { Box {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value).isNotNull()
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isTrue()
        }
    }

    @Test
    fun verticalPagerScaffold_childScreenScaffold_layersStatusBarOnTopOfPager() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 1 }
                    VerticalPagerScaffold(pagerState = pagerState) {
                        ScreenScaffold(timeText = {}) {}
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun verticalPagerScaffold_whenAppStatusBarDisabled_registersDisabledWithScreenContent() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold(timeText = {}) {
                    scaffoldState = LocalScaffoldState.current
                    val pagerState = rememberPagerState { 1 }
                    VerticalPagerScaffold(pagerState = pagerState) { Box {} }
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun localStatusBarState_defaultIsNull() {
        var observedState: StatusBarState? = null

        rule.setContentWithTheme { observedState = LocalStatusBarState.current }

        rule.runOnIdle { assertThat(observedState).isNull() }
    }

    @Test
    fun screenScaffold_whenHardwareUnsupported_alwaysResolvesToDisabled() {
        var disabledScreenShow: Boolean? = null
        var inheritScreenShow: Boolean? = null

        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold {
                    ScreenScaffold(timeText = { TimeText() }) {
                        disabledScreenShow = LocalStatusBarState.current?.showStatusBar?.value
                    }
                    ScreenScaffold {
                        inheritScreenShow = LocalStatusBarState.current?.showStatusBar?.value
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(disabledScreenShow).isFalse()
            assertThat(inheritScreenShow).isFalse()
        }
    }

    @Test
    fun screenStack_statusBar_screenIsActive_togglesPrecedence() {
        var scaffoldState: ScaffoldState? = null
        var screenIsActive by mutableStateOf(true)
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    CompositionLocalProvider(LocalScreenIsActive provides screenIsActive) {
                        ScreenScaffold(timeText = { TimeText() }) {}
                    }
                }
            }
        }

        // When screen is active, its Disabled mode takes precedence.
        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }

        // When screen is inactive, it leaves the stack and falls back to AppScaffold
        // (true).
        rule.runOnUiThread { screenIsActive = false }
        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isTrue()
        }

        // When reactivated, it re-joins the top of stack and its Disabled mode takes
        // precedence.
        rule.runOnUiThread { screenIsActive = true }
        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun screenStack_timeText_screenIsActive_togglesPrecedence() {
        var screenIsActive by mutableStateOf(true)
        rule.setContentWithTheme {
            AppScaffold(timeText = { Text("App Time") }) {
                CompositionLocalProvider(LocalScreenIsActive provides screenIsActive) {
                    ScreenScaffold(timeText = { Text("Screen Time") }) {}
                }
            }
        }

        // When screen is active, its timeText is displayed.
        rule.onNodeWithText("Screen Time").assertExists()
        rule.onNodeWithText("App Time").assertDoesNotExist()

        // When screen is deactivated, it drops off stack and AppScaffold timeText is
        // displayed.
        rule.runOnUiThread { screenIsActive = false }
        rule.onNodeWithText("App Time").assertExists()
        rule.onNodeWithText("Screen Time").assertDoesNotExist()

        // When screen is reactivated, ScreenScaffold timeText is displayed again.
        rule.runOnUiThread { screenIsActive = true }
        rule.onNodeWithText("Screen Time").assertExists()
        rule.onNodeWithText("App Time").assertDoesNotExist()
    }

    @Test
    fun screenStack_scrollInfo_topScreenScrollable_returnsTopProvider() {
        var scaffoldState: ScaffoldState? = null
        var state2Provider: ScrollInfoProvider? = null

        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                val state1 = rememberScalingLazyListState()
                val state2 = rememberScalingLazyListState()
                state2Provider = remember(state2) { ScrollInfoProvider(state2) }

                ScreenScaffold(scrollState = state1) {
                    ScreenScaffold(scrollInfoProvider = state2Provider) {}
                }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value)
                .isEqualTo(state2Provider)
        }
    }

    @Test
    fun screenStack_scrollInfo_topScreenNull_inheritsUnderlyingScreenOverride() {
        var scaffoldState: ScaffoldState? = null
        var state1Provider: ScrollInfoProvider? = null

        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                val state1 = rememberScalingLazyListState()
                state1Provider = remember(state1) { ScrollInfoProvider(state1) }

                ScreenScaffold(scrollInfoProvider = state1Provider) { ScreenScaffold {} }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value)
                .isEqualTo(state1Provider)
        }
    }

    @Test
    fun screenStack_scrollInfo_allScreensNull_returnsNull() {
        var scaffoldState: ScaffoldState? = null

        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current

                ScreenScaffold { ScreenScaffold {} }
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value).isNull()
        }
    }

    @Test
    fun screenStack_suppressStatusBar_doesNotAffectScrollInfoProvider() {
        var scaffoldState: ScaffoldState? = null
        var stateProvider: ScrollInfoProvider? = null

        rule.setContentWithTheme {
            AppScaffold {
                scaffoldState = LocalScaffoldState.current
                val state = rememberScalingLazyListState()
                stateProvider = remember(state) { ScrollInfoProvider(state) }

                ScreenScaffold(
                    scrollInfoProvider = stateProvider,
                    modifier = Modifier.suppressStatusBar(),
                ) {}
            }
        }

        rule.runOnIdle {
            assertThat(scaffoldState?.screenContent?.currentScrollInfoProvider?.value)
                .isEqualTo(stateProvider)
            assertThat(scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value)
                .isFalse()
        }
    }

    @Test
    fun appScaffold_fallbackTimeText_usesLocalTimeSource() {
        var timeSourceCalled = false
        val customTimeSource =
            object : TimeSource {
                @Composable
                override fun currentTime(): String {
                    timeSourceCalled = true
                    return "10:10"
                }
            }

        rule.setContentWithTheme {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides false,
                LocalTimeSource provides customTimeSource,
            ) {
                AppScaffold { ScreenScaffold { Text(CONTENT_MESSAGE) } }
            }
        }

        rule.onNodeWithText(CONTENT_MESSAGE).assertIsDisplayed()
        rule.onNodeWithTag("time_text").assertIsDisplayed()
        rule.runOnIdle { assertThat(timeSourceCalled).isTrue() }
    }

    @Test
    fun resolveScaffoldState_nestedInAppScaffold_sharesAppState() {
        var appState: ScaffoldState? = null
        var outerAppChildState: ScaffoldState? = null
        var innerAppChildState: ScaffoldState? = null
        var appPagerChildState: ScaffoldState? = null

        rule.setContentWithTheme {
            AppScaffold {
                appState = LocalScaffoldState.current
                ScreenScaffold {
                    outerAppChildState = LocalScaffoldState.current
                    ScreenScaffold { innerAppChildState = LocalScaffoldState.current }
                }
                val appPagerState = rememberPagerState(pageCount = { 2 })
                HorizontalPagerScaffold(pagerState = appPagerState) {
                    HorizontalPager(state = appPagerState) {
                        ScreenScaffold { appPagerChildState = LocalScaffoldState.current }
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(appState).isInstanceOf(AppScaffoldState::class.java)
            assertThat(outerAppChildState).isSameInstanceAs(appState)
            assertThat(innerAppChildState).isSameInstanceAs(appState)
            assertThat(appPagerChildState).isSameInstanceAs(appState)
        }
    }

    @Test
    fun resolveScaffoldState_pagerScaffoldInAppScaffold_registersScrollInfoProvider() {
        var appWithPagerOnlyState: ScaffoldState? = null

        rule.setContentWithTheme {
            AppScaffold {
                appWithPagerOnlyState = LocalScaffoldState.current
                val pagerState = rememberPagerState(pageCount = { 2 })
                HorizontalPagerScaffold(pagerState = pagerState) {
                    HorizontalPager(state = pagerState) { Box(Modifier.fillMaxSize()) }
                }
            }
        }

        rule.runOnIdle {
            // HorizontalPagerScaffold inside AppScaffold registers its ScrollInfoProvider with
            // the enclosing AppScaffoldState.
            assertThat(appWithPagerOnlyState).isInstanceOf(AppScaffoldState::class.java)
            assertThat(appWithPagerOnlyState!!.screenContent.currentScrollInfoProvider.value)
                .isNotNull()
        }
    }

    @Test
    fun resolveScaffoldState_nestedStandaloneScaffolds_isolatesScreenState() {
        var outerStandaloneState: ScaffoldState? = null
        var innerStandaloneState: ScaffoldState? = null
        var standalonePagerChildState: ScaffoldState? = null
        rule.setContentWithTheme {
            ScreenScaffold {
                outerStandaloneState = LocalScaffoldState.current
                ScreenScaffold { innerStandaloneState = LocalScaffoldState.current }
                val standalonePagerState = rememberPagerState(pageCount = { 2 })
                HorizontalPagerScaffold(pagerState = standalonePagerState) {
                    HorizontalPager(state = standalonePagerState) {
                        ScreenScaffold { standalonePagerChildState = LocalScaffoldState.current }
                    }
                }
            }
        }

        rule.runOnIdle {
            // Verify standalone scaffolds create distinct ScreenScaffoldState instances.
            assertThat(outerStandaloneState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(innerStandaloneState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(standalonePagerChildState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(innerStandaloneState).isNotSameInstanceAs(outerStandaloneState)
            assertThat(standalonePagerChildState).isNotSameInstanceAs(outerStandaloneState)

            // Acquiring a hold on inner standalone state must not affect outer standalone state.
            innerStandaloneState!!.acquireKeepIndicatorVisible()
            assertThat(innerStandaloneState!!.keepIndicatorVisible.value).isTrue()
            assertThat(outerStandaloneState!!.keepIndicatorVisible.value).isFalse()
            innerStandaloneState!!.releaseKeepIndicatorVisible()
            assertThat(innerStandaloneState!!.keepIndicatorVisible.value).isFalse()
        }
    }

    @Test
    fun resolveScaffoldState_nestedStandaloneScaffoldsAndPager_isolateScreenStage() {
        var outerStandaloneState: ScaffoldState? = null
        var innerStandaloneState: ScaffoldState? = null
        var innerScrolling by mutableStateOf(false)
        var showNestedPager by mutableStateOf(false)
        val outerProvider =
            object : ScrollInfoProvider {
                override val isScrollAwayValid: Boolean = true
                override val isScrollable: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val anchorItemOffset: Float = 0f
                override val lastItemOffset: Float = 0f
            }
        val innerProvider =
            object : ScrollInfoProvider {
                override val isScrollAwayValid: Boolean = true
                override val isScrollable: Boolean = true
                override val isScrollInProgress: Boolean
                    get() = innerScrolling

                override val anchorItemOffset: Float = 0f
                override val lastItemOffset: Float = 0f
            }
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            ScreenScaffold(scrollInfoProvider = outerProvider) {
                outerStandaloneState = LocalScaffoldState.current
                ScreenScaffold(scrollInfoProvider = innerProvider) {
                    innerStandaloneState = LocalScaffoldState.current
                }
                if (showNestedPager) {
                    val pagerState = rememberPagerState(pageCount = { 2 })
                    HorizontalPagerScaffold(pagerState = pagerState) {
                        HorizontalPager(state = pagerState) {
                            Box(Modifier.fillMaxSize().testTag(NESTED_PAGER_TAG))
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        // Let both standalone scaffolds settle to Idle.
        rule.mainClock.advanceTimeBy(2500)
        rule.runOnUiThread {
            assertThat(outerStandaloneState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
            assertThat(innerStandaloneState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Scrolling the inner standalone ScreenScaffold must not disturb the outer
        // screenStage.
        rule.runOnUiThread { innerScrolling = true }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(innerStandaloneState?.screenStage?.value).isEqualTo(ScreenStage.Scrolling)
            assertThat(outerStandaloneState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Mounting a HorizontalPagerScaffold inside a standalone ScreenScaffold must use
        // its own ScreenScaffoldState rather than resetting the outer scaffold's Idle stage to
        // New.
        rule.runOnUiThread { showNestedPager = true }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.onNodeWithTag(NESTED_PAGER_TAG).assertExists()
        rule.runOnIdle {
            assertThat(outerStandaloneState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }
    }

    @Test
    fun scaffoldState_updateParentScale_updatesAppStateAndNoOpsForStandalone() {
        var appState: ScaffoldState? = null
        var standaloneState: ScaffoldState? = null
        rule.setContentWithTheme {
            AppScaffold { appState = LocalScaffoldState.current }
            ScreenScaffold { standaloneState = LocalScaffoldState.current }
        }

        rule.runOnIdle {
            // Verify initial scaffold state types and default parentScale.
            val baseAppState: ScaffoldState = checkNotNull(appState)
            assertThat(baseAppState).isInstanceOf(AppScaffoldState::class.java)
            val typedAppState = baseAppState as AppScaffoldState
            val baseStandaloneState: ScaffoldState = checkNotNull(standaloneState)
            assertThat(baseStandaloneState).isInstanceOf(ScreenScaffoldState::class.java)
            assertThat(typedAppState.parentScale.floatValue).isEqualTo(1f)

            // Dispatch polymorphically through ScaffoldState before checking
            // AppScaffoldState.
            baseAppState.updateParentScale(0.85f)
            assertThat(typedAppState.parentScale.floatValue).isEqualTo(0.85f)

            // Updating a standalone ScreenScaffoldState is a no-op and does not affect
            // appState.
            baseStandaloneState.updateParentScale(0.5f)
            assertThat(typedAppState.parentScale.floatValue).isEqualTo(0.85f)
        }
    }

    @Test
    fun edgeButton_heightAnimation_doesNotRecompose_screenScaffold() {
        val lastItemOffsetState = mutableFloatStateOf(0f)
        val scrollInfoProvider =
            object : ScrollInfoProvider {
                override val isScrollAwayValid: Boolean = true
                override val isScrollable: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val anchorItemOffset: Float = 0f
                override val lastItemOffset: Float
                    get() = lastItemOffsetState.floatValue
            }
        rule.withCompositionTrace { recorder ->
            rule.setContentWithTheme {
                ScreenConfiguration(SCREEN_SIZE_SMALL) {
                    AppScaffold {
                        ScreenScaffold(
                            scrollInfoProvider = scrollInfoProvider,
                            edgeButton = {
                                EdgeButton(onClick = {}, modifier = Modifier.testTag(TEST_TAG)) {
                                    Text("Edge")
                                }
                            },
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }

            // Verify initial composition events and capture initial EdgeButton height.
            assertThat(recorder.eventsInMaterial3File("ScreenScaffold.kt")).isNotEmpty()
            assertThat(recorder.eventsInMaterial3File("EdgeButton.kt")).isNotEmpty()
            val initialHeight =
                rule.onNodeWithTag(TEST_TAG).fetchSemanticsNode().boundsInRoot.height
            rule.mainClock.autoAdvance = false

            // Update lastItemOffset (so target height lands between the 16.dp threshold
            // and 62.dp EdgeButton outer height cap across densities) and flush any initial
            // target-update recomposition.
            val targetOffsetPx = with(rule.density) { 72.dp.toPx() }
            rule.runOnIdle { lastItemOffsetState.floatValue = targetOffsetPx }
            rule.advanceFramesAndWaitForIdle(frameCount = 1)
            recorder.reset()

            // Advance partway into the height animation and verify EdgeButton grows
            // without recomposing ScreenScaffold or EdgeButton.
            rule.advanceFramesAndWaitForIdle(frameCount = 3)
            val midHeight = rule.onNodeWithTag(TEST_TAG).fetchSemanticsNode().boundsInRoot.height
            assertThat(midHeight).isGreaterThan(initialHeight)
            assertThat(recorder.eventsInMaterial3File("ScreenScaffold.kt")).isEmpty()
            assertThat(recorder.eventsInMaterial3File("EdgeButton.kt")).isEmpty()

            // Step through completion across 1x-4x densities (~35-40 frames, below
            // IDLE_DELAY = 2000ms) and verify no further recompositions occur.
            rule.advanceFramesAndWaitForIdle(frameCount = 42)
            val finalHeight = rule.onNodeWithTag(TEST_TAG).fetchSemanticsNode().boundsInRoot.height
            assertThat(finalHeight).isGreaterThan(midHeight)
            assertThat(recorder.eventsInMaterial3File("ScreenScaffold.kt")).isEmpty()
            assertThat(recorder.eventsInMaterial3File("EdgeButton.kt")).isEmpty()
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun idlingDetector_swipeThenScrollToIndexAfterIdle_keepsTimeTextVisibleAtOneFrame() {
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

        // Real swipe settles to Scrolling, then Idle so ScrollAway resets hasConfirmedScroll and
        // scrolls past item 0.
        rule.onNodeWithTag(SCROLL_TAG).performTouchInput { swipeUp() }
        rule.mainClock.advanceTimeUntil(timeoutMillis = 5_000L) { !listState.isScrollInProgress }
        rule.mainClock.advanceTimeBy(IDLE_DELAY + 500)
        rule.runOnUiThread {
            assertThat(listState.anchorItemIndex).isGreaterThan(0)
            assertThat(scaffoldState?.screenStage?.value).isEqualTo(ScreenStage.Idle)
        }

        // Synchronous jump while already scrolled down must not snap TimeText alpha to 0f even on
        // the very next frame (before any fade-in animation could run).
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

    private fun assertScreenStage(scaffoldState: ScaffoldState?, expected: ScreenStage) {
        rule.runOnUiThread { assertThat(scaffoldState?.screenStage?.value).isEqualTo(expected) }
    }

    private fun assertScreenStage(holder: ScreenStageHolder, expected: ScreenStage) {
        rule.runOnUiThread { assertThat(holder.screenStage.value).isEqualTo(expected) }
    }

    private fun assertScrollAndCooldownToIdle(
        provider: MutableScrollInfoProvider,
        scaffoldState: ScaffoldState?,
    ) {
        rule.runOnUiThread { provider.isScrollInProgress = true }
        rule.mainClock.advanceTimeByFrame()
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        rule.runOnUiThread { provider.isScrollInProgress = false }
        assertCooldownToIdle(scaffoldState)
    }

    private fun assertCooldownToIdle(scaffoldState: ScaffoldState?) {
        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2)
        assertScreenStage(scaffoldState, ScreenStage.Scrolling)

        rule.mainClock.advanceTimeBy(IDLE_DELAY / 2 + 500)
        assertScreenStage(scaffoldState, ScreenStage.Idle)
    }
}

private const val CONTENT_MESSAGE = "The Content"
private const val TIME_TEXT_MESSAGE = "The Time Text"
private const val SCROLL_TAG = "ScrollTag"
private const val NESTED_PAGER_TAG = "NestedPagerTag"
private const val DEFAULT_ITEMS_COUNT = 100
private const val SMALL_SCREEN_WIDTH = 190

@Suppress("UNCHECKED_CAST")
private val LocalStatusBarEnabledForTest: ProvidableCompositionLocal<Boolean>
    get() = LocalStatusBarEnabled as ProvidableCompositionLocal<Boolean>

private class MutableScrollInfoProvider(
    initialScrolling: Boolean = false,
    override val anchorItemOffset: Float = 0f,
) : ScrollInfoProvider {
    override var isScrollInProgress by mutableStateOf(initialScrolling)
    override val isScrollAwayValid: Boolean = true
    override val isScrollable: Boolean = true
    override val lastItemOffset: Float = 0f
}

private val ScaffoldState.screenContent: ScreenContent
    get() = (this as AppScaffoldState).screenContent
