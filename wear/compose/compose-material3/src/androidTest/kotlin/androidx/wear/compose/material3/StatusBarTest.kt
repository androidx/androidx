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

@file:OptIn(ExperimentalLayoutApi::class)

package androidx.wear.compose.material3

import android.content.Context
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.wear.compose.foundation.LocalScreenIsActive
import androidx.wear.compose.foundation.ScrollInfoProvider
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import java.time.LocalDate
import java.time.LocalTime
import kotlin.OptIn
import org.junit.Assert
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class StatusBarTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun isStatusBarEnabled_doesNotCrash() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext

        val result = isStatusBarEnabled(targetContext)

        // Verify invocation completes safely without throwing uncaught exceptions
        Assert.assertNotNull(result)
    }

    @Test
    fun localStatusBarEnabled_canBeOverridden() {
        var actual: Boolean? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                actual = LocalStatusBarEnabled.current
            }
        }

        Assert.assertEquals(true, actual)
    }

    @Test
    fun isStatusBarSupported_whenLocalStatusBarEnabled_propagatesToScaffold() {
        var showStatusBar = false

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    showStatusBar =
                        LocalScaffoldState.current
                            ?.screenContent
                            ?.shouldActiveWindowShowStatusBar
                            ?.value ?: false
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }

        Assert.assertTrue(
            "Expected status bar support to propagate when LocalStatusBarEnabled is true",
            showStatusBar,
        )
    }

    @Test
    fun statusBar_resolution_whenSupported_isTrue() {
        var resolvedStatus: Boolean? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    resolvedStatus =
                        LocalScaffoldState.current
                            ?.screenContent
                            ?.shouldActiveWindowShowStatusBar
                            ?.value
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }

        Assert.assertEquals(true, resolvedStatus)
    }

    @Test
    fun statusBar_resolution_whenNotSupported_resolvesToFalse() {
        var resolvedStatus: Boolean? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold {
                    resolvedStatus =
                        LocalScaffoldState.current
                            ?.screenContent
                            ?.shouldActiveWindowShowStatusBar
                            ?.value
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }

        Assert.assertEquals(false, resolvedStatus)
    }

    @Test
    fun appScaffold_whenNotSupported_displaysLocalTimeText() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(timeText = { Text("10:10") }) {
                    scaffoldState = LocalScaffoldState.current
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("10:10").assertIsDisplayed()
        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun appScaffold_dynamicTimeTextMutation_updatesDisplayedTimeText() {
        var timeTextContent by mutableStateOf<@Composable () -> Unit>({ Text("InitialTimeText") })
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(timeText = timeTextContent) {
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("InitialTimeText").assertIsDisplayed()

        composeTestRule.runOnUiThread { timeTextContent = { Text("UpdatedTimeText") } }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("UpdatedTimeText").assertIsDisplayed()
        composeTestRule.onNodeWithText("InitialTimeText").assertDoesNotExist()
    }

    @Test
    fun appScaffold_dynamicTimeTextMutation_withSuppressionToggling_updatesDisplayedTimeText() {
        var timeTextContent by mutableStateOf<@Composable () -> Unit>({ Text("InitialTimeText") })
        var suppress by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold(
                    timeText = timeTextContent,
                    modifier = if (suppress) Modifier.suppressStatusBar() else Modifier,
                ) {
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial time text is displayed
        composeTestRule.onNodeWithText("InitialTimeText").assertIsDisplayed()

        // Suppress time bar and verify time text is silenced
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("InitialTimeText").assertDoesNotExist()

        // Mutate timeText while suppressed and verify it remains silenced
        composeTestRule.runOnUiThread { timeTextContent = { Text("UpdatedTimeText") } }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("InitialTimeText").assertDoesNotExist()
        composeTestRule.onNodeWithText("UpdatedTimeText").assertDoesNotExist()

        // Unsuppress and verify latest updated time text is displayed (not stale initial)
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("UpdatedTimeText").assertIsDisplayed()
        composeTestRule.onNodeWithText("InitialTimeText").assertDoesNotExist()
    }

    @Test
    fun screenScaffold_padding_whenNotSupported_ignoresInsetPaddings() {
        var resolvedTopPadding = 0.dp
        var defaultTopPadding = 0.dp

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides false) {
                AppScaffold {
                    defaultTopPadding = ScreenScaffoldDefaults.contentPadding.calculateTopPadding()
                    ScreenScaffold { contentPadding ->
                        resolvedTopPadding = contentPadding.calculateTopPadding()
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "When status bar is not supported, top padding should ignore status bar insets and match scaffold default",
            defaultTopPadding,
            resolvedTopPadding,
        )
    }

    @Test
    fun statusBar_override_propagates() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = { TimeText() }) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun screenScaffold_customTimeText_disablesStatusBar() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = { TimeText() }) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun screenScaffold_emptyTimeText_disablesStatusBar() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = {}) { Box(modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun screenScaffold_defaultTimeText_enablesStatusBar() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            true,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun appScaffold_orchestrator_coordination_scrollsAuto() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        val scrollState = mutableStateOf(false)
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float
                    get() = 10f

                override val isScrollAwayValid: Boolean
                    get() = true

                override val isScrollInProgress: Boolean
                    get() = scrollState.value

                override val isScrollable: Boolean
                    get() = true

                override val lastItemOffset: Float
                    get() = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                AppScaffold {
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initial stationary state -> show() should be called
        Assert.assertTrue(
            "Initially stationary: show() should be called",
            testView.testController.showCount > 0,
        )
        Assert.assertEquals(
            "Initially stationary: hide() count should be 0",
            0,
            testView.testController.hideCount,
        )

        // Start scrolling -> hide() should be called
        // Reset counters for the action phase
        testView.testController.showCount = 0
        testView.testController.hideCount = 0
        composeTestRule.runOnUiThread { scrollState.value = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "Scrolling list: hide() should be called",
            testView.testController.hideCount > 0,
        )
        Assert.assertEquals(
            "Scrolling list: show() count should be 0",
            0,
            testView.testController.showCount,
        )

        // Stop scrolling (returns to idle/stationary) -> show() called after delay
        // Reset counters
        testView.testController.showCount = 0
        testView.testController.hideCount = 0
        composeTestRule.runOnUiThread { scrollState.value = false }
        composeTestRule.waitForIdle()
        // Allow wait for IDLE_DELAY (2000ms)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeBy(3000)
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        // Idle stationary -> show() should yield triggers
        Assert.assertTrue(
            "Returning to stationary: show() should be called after delay",
            testView.testController.showCount > 0,
        )
    }

    @Test
    fun appScaffold_orchestrator_whenScrollingAndOffsetIsNaN_hidesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        val scrollState = mutableStateOf(false)
        val offsetState = mutableStateOf(Float.NaN)
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float
                    get() = offsetState.value

                override val isScrollAwayValid: Boolean
                    get() = true

                override val isScrollInProgress: Boolean
                    get() = scrollState.value

                override val isScrollable: Boolean
                    get() = true

                override val lastItemOffset: Float
                    get() = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                AppScaffold {
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initial stationary state -> show() should be called
        Assert.assertTrue(
            "Initially stationary: show() should be called",
            testView.testController.showCount > 0,
        )

        // Start scrolling with NaN anchorItemOffset -> hide() must be called
        // Reset counters for the action phase
        testView.testController.showCount = 0
        testView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            scrollState.value = true
            offsetState.value = Float.NaN
        }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "Scrolling with NaN offset: hide() must be called",
            testView.testController.hideCount > 0,
        )
        Assert.assertEquals(
            "Scrolling with NaN offset: show() count must be 0",
            0,
            testView.testController.showCount,
        )

        // While scrolling, return to top (offset <= 0f) -> show() should be called
        testView.testController.showCount = 0
        testView.testController.hideCount = 0
        composeTestRule.runOnUiThread { offsetState.value = 0f }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "Scrolling at top (offset <= 0): show() must be called",
            testView.testController.showCount > 0,
        )
    }

    @Test
    fun appScaffold_orchestrator_showStatusBarFalse_hidesSystemStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                AppScaffold(timeText = {}) { Box(modifier = Modifier.fillMaxSize()) }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertTrue(
            "isStatusBarEnabled = false: hide() should be called upon initialization",
            testView.testController.hideCount > 0,
        )
        Assert.assertEquals(
            "isStatusBarEnabled = false: show() should never be called",
            0,
            testView.testController.showCount,
        )
    }

    @Test
    fun appScaffold_withInitialScreenDisablingStatusBar_neverShowsStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                AppScaffold {
                    ScreenScaffold(timeText = {}) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "show() should never be called when initial screen disables status bar",
            0,
            testView.testController.showCount,
        )
        Assert.assertEquals(
            "hide() should be called upon initialization",
            1,
            testView.testController.hideCount,
        )
    }

    @Test
    fun screenScaffold_padding_isolatedFromOverlayScreenWithDisabledMode() {
        var backgroundScreenTopPadding = 0.dp
        var expectedStatusBarTopPadding = 0.dp
        var showOverlayScreen by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    val density = LocalDensity.current
                    val insets =
                        androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility
                    expectedStatusBarTopPadding =
                        insets.asPaddingValues(density).calculateTopPadding()

                    // Background screen with statusBarMode = Enabled and contentPadding = 0.dp
                    // so that top padding is entirely driven by status bar insets
                    ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                        backgroundScreenTopPadding = contentPadding.calculateTopPadding()
                        Box(modifier = Modifier.fillMaxSize())
                    }

                    // Overlay screen (e.g. Dialog) with statusBarMode = Disabled
                    if (showOverlayScreen) {
                        ScreenScaffold(timeText = { TimeText() }) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val initialBackgroundPadding = backgroundScreenTopPadding
        Assert.assertEquals(
            "Initial background screen padding should match system status bar top inset",
            expectedStatusBarTopPadding,
            initialBackgroundPadding,
        )

        // Open overlay with StatusBarMode.Disabled
        composeTestRule.runOnUiThread { showOverlayScreen = true }
        composeTestRule.waitForIdle()

        // Background screen layout padding MUST remain isolated and unchanged
        Assert.assertEquals(
            "Background screen padding should NOT change when an overlay screen with Disabled mode opens",
            initialBackgroundPadding,
            backgroundScreenTopPadding,
        )
    }

    @Test
    fun screenScaffold_padding_withCustomContentPadding_isolatedFromOverlayScreenWithDisabledMode() {
        var backgroundScreenTopPadding = 0.dp
        var expectedTopPadding = 0.dp
        var showOverlayScreen by mutableStateOf(false)
        val customTopPadding = 16.dp
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    val density = LocalDensity.current
                    val insets =
                        androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility
                    val statusBarTopInset = insets.asPaddingValues(density).calculateTopPadding()
                    expectedTopPadding = maxOf(statusBarTopInset, customTopPadding)

                    // Background screen with statusBarMode = Enabled and custom contentPadding
                    ScreenScaffold(contentPadding = PaddingValues(top = customTopPadding)) {
                        contentPadding ->
                        backgroundScreenTopPadding = contentPadding.calculateTopPadding()
                        Box(modifier = Modifier.fillMaxSize())
                    }

                    // Overlay screen (e.g. Dialog) with statusBarMode = Disabled
                    if (showOverlayScreen) {
                        ScreenScaffold(timeText = { TimeText() }) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val initialBackgroundPadding = backgroundScreenTopPadding
        Assert.assertEquals(
            "Initial background screen padding should match maxOf(statusBarInset, customTopPadding)",
            expectedTopPadding,
            initialBackgroundPadding,
        )

        // Open overlay with StatusBarMode.Disabled
        composeTestRule.runOnUiThread { showOverlayScreen = true }
        composeTestRule.waitForIdle()

        // Background screen layout padding MUST remain isolated and unchanged
        Assert.assertEquals(
            "Background screen padding should NOT change when an overlay screen with Disabled mode opens",
            initialBackgroundPadding,
            backgroundScreenTopPadding,
        )
    }

    @Test
    fun screenScaffold_disabledMode_paddingIsStableAcrossFrames() {
        val observedPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        ScreenScaffold(
                            timeText = { TimeText() },
                            contentPadding = PaddingValues(0.dp),
                        ) { contentPadding ->
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().layout { measurable, constraints ->
                                        observedPaddings.add(contentPadding.calculateTopPadding())
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            placeable.place(0, 0)
                                        }
                                    }
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertTrue("Observed at least one measure pass", observedPaddings.isNotEmpty())
        Assert.assertTrue(
            "Screen with StatusBarMode.Disabled should maintain stable 0.dp status bar padding across all frames without shifting, but observed: $observedPaddings",
            observedPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun screenScaffold_switchingFromEnabledToDisabledScreen_paddingIsStableAcrossFrames() {
        val observedDisabledPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()
        var showDisabledScreen by mutableStateOf(false)
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        if (!showDisabledScreen) {
                            ScreenScaffold(contentPadding = PaddingValues(0.dp)) {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        } else {
                            ScreenScaffold(
                                timeText = { TimeText() },
                                contentPadding = PaddingValues(0.dp),
                            ) { contentPadding ->
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().layout { measurable, constraints ->
                                            observedDisabledPaddings.add(
                                                contentPadding.calculateTopPadding()
                                            )
                                            val placeable = measurable.measure(constraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.place(0, 0)
                                            }
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Navigate / switch from Enabled screen to Disabled screen
        composeTestRule.runOnUiThread { showDisabledScreen = true }
        composeTestRule.waitForIdle()

        Assert.assertTrue(
            "Observed at least one measure pass for new screen",
            observedDisabledPaddings.isNotEmpty(),
        )
        Assert.assertTrue(
            "Newly navigated screen with StatusBarMode.Disabled should maintain stable 0.dp status bar padding across all frames without shifting, but observed: $observedDisabledPaddings",
            observedDisabledPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun screenScaffold_inheritMode_insideDisabledContainer_paddingIsStableAcrossFrames() {
        val observedInnerPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        // Outer container (e.g. DialogBase) with StatusBarMode.Disabled
                        ScreenScaffold(
                            timeText = { TimeText() },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            // Inner screen with StatusBarMode.Inherit
                            ScreenScaffold(contentPadding = PaddingValues(0.dp)) { contentPadding ->
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().layout { measurable, constraints ->
                                            observedInnerPaddings.add(
                                                contentPadding.calculateTopPadding()
                                            )
                                            val placeable = measurable.measure(constraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.place(0, 0)
                                            }
                                        }
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertTrue(
            "Observed at least one measure pass for inner screen",
            observedInnerPaddings.isNotEmpty(),
        )
        Assert.assertTrue(
            "Inner screen with Inherit mode inside Disabled container must maintain stable 0.dp status bar padding across all frames without shifting, but observed: $observedInnerPaddings",
            observedInnerPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun dialog_whenOpen_suppressesStatusBar() {
        var scaffoldState: ScaffoldState? = null
        var showDialog by mutableStateOf(false)
        var backgroundTopPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            backgroundTopPadding = padding.calculateTopPadding()
                            Dialog(
                                visible = showDialog,
                                onDismissRequest = { showDialog = false },
                            ) {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial closed-dialog state has enabled status bar and positive padding
        val initialPadding = checkNotNull(backgroundTopPadding)
        Assert.assertTrue(initialPadding > 0.dp)
        // When dialog is closed, background screen is active with Enabled ->
        // shouldActiveWindowShowStatusBar
        // is true
        Assert.assertEquals(
            true,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )

        // Open dialog and verify status bar is suppressed while padding stays isolated
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        // When dialog is open and top-most, it suppresses status bar ->
        // shouldActiveWindowShowStatusBar
        // is false
        Assert.assertEquals(
            "Dialog must suppress status bar when it is the top-most item",
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
        // Background screen content padding remains isolated and unchanged
        Assert.assertEquals(initialPadding, backgroundTopPadding)

        // Dismiss dialog and verify background status bar state and padding are restored
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
        // When dialog is dismissed, it restores the background screen state ->
        // shouldActiveWindowShowStatusBar
        // is true
        Assert.assertEquals(
            "Dismissing dialog must restore background screen status bar state",
            true,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
        Assert.assertEquals(initialPadding, backgroundTopPadding)
    }

    @Test
    fun dialog_withInnerScreenScaffoldInherit_inheritsDisabledFromDialog() {
        var scaffoldState: ScaffoldState? = null
        var showDialog by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold {
                        Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                            ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Inner screen with Inherit must inherit Disabled from enclosing Dialog
        Assert.assertEquals(
            "Inner ScreenScaffold with Inherit must inherit Disabled from Dialog",
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun dialog_whenOpen_doesNotTriggerAppScaffoldBackgroundTimeText() {
        var showDialog by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold {
                        Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)

        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()

        // When dialog opens, AppScaffold in the background must NOT suddenly start drawing local
        // TimeText
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun screenScaffold_padding_whenSupportedAndShowStatusBarTrue_appliesInsetPaddings() {
        var resolvedTopPadding = 0.dp
        var expectedStatusBarTopPercent = 0.dp

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    val density = LocalDensity.current
                    val insets =
                        androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility
                    expectedStatusBarTopPercent =
                        insets.asPaddingValues(density).calculateTopPadding()

                    ScreenScaffold { contentPadding ->
                        resolvedTopPadding = contentPadding.calculateTopPadding()
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // The top padding should include the status bar top insets
        Assert.assertTrue(
            "Expected finalTopPadding ($resolvedTopPadding) to be >= system status bar top inset ($expectedStatusBarTopPercent)",
            resolvedTopPadding >= expectedStatusBarTopPercent,
        )
    }

    @Test
    fun screenScaffold_padding_whenSupportedAndShowStatusBarFalse_ignoresInsetPaddings() {
        var resolvedTopPadding = 0.dp
        var defaultTopPadding = 0.dp

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    defaultTopPadding = ScreenScaffoldDefaults.contentPadding.calculateTopPadding()
                    ScreenScaffold(timeText = { TimeText() }) { contentPadding ->
                        resolvedTopPadding = contentPadding.calculateTopPadding()
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // When showStatusBar is false, status bar insets should be ignored (0.dp), falling back
        // strictly
        // to ScreenScaffoldDefaults
        Assert.assertEquals(
            "Expected top padding to match scaffold defaults contentPadding top",
            defaultTopPadding,
            resolvedTopPadding,
        )
    }

    @Test
    fun statusBarOrchestrator_whenInitiallyUnattached_capturesVisibilityOnAttachAndRestores() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)
        val orchestrator = StatusBarOrchestrator(testView)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        testView.simulateAttach()

        // Hide status bar and verify hide() is called
        orchestrator.hide()
        Assert.assertEquals(1, testView.testController.hideCount)

        // Restore initial status bar state and verify show() is called
        orchestrator.restoreInitialStatusBarState()
        Assert.assertEquals(1, testView.testController.showCount)
    }

    @Test
    fun statusBarOrchestrator_whenInitiallyUnattached_capturesVisibilityOnShowOrHideAndRestores() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)
        val orchestrator = StatusBarOrchestrator(testView)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets

        // Hide status bar to capture initial visibility and verify hide() is called
        orchestrator.hide()
        Assert.assertEquals(1, testView.testController.hideCount)

        // Restore initial status bar state and verify show() is called
        orchestrator.restoreInitialStatusBarState()
        Assert.assertEquals(1, testView.testController.showCount)
    }

    @Test
    fun statusBarOrchestrator_whenHideCalledFirst_capturesInitialVisibilityAndRestores() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)
        val orchestrator = StatusBarOrchestrator(testView)
        // Mock initial system status bar as visible before hide() is called
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets

        // Call hide() first and verify hideCount increments while showCount stays 0
        orchestrator.hide()
        Assert.assertEquals("hide() count should be 1", 1, testView.testController.hideCount)
        Assert.assertEquals("show() count should be 0", 0, testView.testController.showCount)

        // Call restoreInitialStatusBarState() to restore initially captured visible state
        orchestrator.restoreInitialStatusBarState()
        Assert.assertEquals(
            "restoreInitialStatusBarState() should invoke show() to restore initial state",
            1,
            testView.testController.showCount,
        )
    }

    @Test
    fun statusBarOrchestrator_consecutiveCalls_isIdempotent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)
        val orchestrator = StatusBarOrchestrator(testView)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets

        // Consecutive hide() calls are idempotent
        orchestrator.hide()
        orchestrator.hide()
        orchestrator.hide()
        Assert.assertEquals(
            "hide() should only be invoked once for redundant calls",
            1,
            testView.testController.hideCount,
        )

        // Consecutive show() calls are idempotent
        orchestrator.show()
        orchestrator.show()
        Assert.assertEquals(
            "show() should only be invoked once for redundant calls",
            1,
            testView.testController.showCount,
        )
    }

    @Test
    fun statusBarOrchestrator_restoreInitialStatusBarState_clearsDesiredVisibility() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        testView.simulateAttach()
        val orchestrator = StatusBarOrchestrator(testView)

        // Hide status bar and verify hide() is called
        orchestrator.hide()
        Assert.assertEquals(1, testView.testController.hideCount)

        // Restore initial status bar state and verify show() is called
        orchestrator.restoreInitialStatusBarState()
        Assert.assertEquals(1, testView.testController.showCount)

        // Simulate subsequent layout pass and verify orchestrator does not re-hide
        testView.simulateLayout()
        Assert.assertEquals(1, testView.testController.hideCount)
    }

    @Test
    fun statusBar_nestedOverrides_innermostTakesPrecedence() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold {
                        ScreenScaffold(timeText = { TimeText() }) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "Innermost ScreenScaffold override (false) should take precedence over parent (true)",
            false,
            scaffoldState?.screenContent?.shouldActiveWindowShowStatusBar?.value,
        )
    }

    @Test
    fun statusBarOrchestrator_whenControllerNullInitially_retainsListenerAndAppliesVisibilityWhenControllerBecomesAvailable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        var controllerAvailable = false
        testView.controllerProvider = { if (controllerAvailable) testView.testController else null }
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        val orchestrator = StatusBarOrchestrator(testView)

        // Request hide() while controller is null and verify hideCount stays 0
        orchestrator.hide()
        Assert.assertEquals(0, testView.testController.hideCount)

        // Simulate layout change while controller is still null
        testView.simulateLayout()
        Assert.assertEquals(0, testView.testController.hideCount)

        // Make controller available, trigger layout pass, and verify hide() runs
        controllerAvailable = true
        testView.simulateLayout()
        // Verify hide() was called once controller became available
        Assert.assertEquals(1, testView.testController.hideCount)
    }

    @Test
    fun statusBarOrchestrator_whenUnattached_cleansUpBothListenersOnReadinessViaLayout() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)

        // Initialize orchestrator while unattached and without insets
        StatusBarOrchestrator(testView)
        Assert.assertEquals(1, testView.attachListenerCount)
        Assert.assertEquals(1, testView.layoutListenerCount)

        // Attach view when insets are not yet available; listeners stay registered
        testView.simulateAttach()
        Assert.assertEquals(1, testView.attachListenerCount)
        Assert.assertEquals(1, testView.layoutListenerCount)

        // Insets arrive during layout pass; verify both listeners are cleaned up
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        testView.simulateLayout()
        Assert.assertEquals(
            "Attach listener should be cleaned up when layout pass achieves readiness",
            0,
            testView.attachListenerCount,
        )
        Assert.assertEquals(
            "Layout listener should be cleaned up when layout pass achieves readiness",
            0,
            testView.layoutListenerCount,
        )
    }

    @Test
    fun statusBarOrchestrator_whenUnattached_cleansUpBothListenersOnReadinessViaAttach() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)

        // Initialize orchestrator while unattached and without insets
        StatusBarOrchestrator(testView)
        Assert.assertEquals(1, testView.attachListenerCount)
        Assert.assertEquals(1, testView.layoutListenerCount)

        // Insets available upon attachment; verify both listeners are cleaned up
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        testView.mockRootWindowInsets = mockInsets
        testView.simulateAttach()
        Assert.assertEquals(
            "Attach listener should be cleaned up when attach achieves readiness",
            0,
            testView.attachListenerCount,
        )
        Assert.assertEquals(
            "Layout listener should be cleaned up when attach achieves readiness",
            0,
            testView.layoutListenerCount,
        )
    }

    @Test
    fun statusBarOrchestrator_whenUnattached_cleansUpBothListenersOnRestore() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(context)
        Assert.assertNull(testView.rootWindowInsets)

        // Initialize orchestrator while unattached and without insets
        val orchestrator = StatusBarOrchestrator(testView)
        Assert.assertEquals(1, testView.attachListenerCount)
        Assert.assertEquals(1, testView.layoutListenerCount)

        // Restore before attachment and verify both listeners are unregistered
        orchestrator.restoreInitialStatusBarState()
        Assert.assertEquals(
            "Attach listener should be cleaned up on restoreInitialStatusBarState",
            0,
            testView.attachListenerCount,
        )
        Assert.assertEquals(
            "Layout listener should be cleaned up on restoreInitialStatusBarState",
            0,
            testView.layoutListenerCount,
        )
    }

    @Test
    fun screenScaffold_doesNotRecompose_onInitialFrame() {
        var compositionCount = 0

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    ScreenScaffold {
                        compositionCount++
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "ScreenScaffold should only compose once on initial frame without spurious" +
                " recomposition",
            1,
            compositionCount,
        )
    }

    @Test
    fun screenScaffold_padding_whenParentConsumesInsets_excludesConsumedInsets() {
        var resolvedTopPadding = 0.dp
        var defaultTopPadding = 0.dp

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    defaultTopPadding = ScreenScaffoldDefaults.contentPadding.calculateTopPadding()
                    val insets =
                        androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility
                    Box(modifier = Modifier.fillMaxSize().consumeWindowInsets(insets)) {
                        ScreenScaffold { contentPadding ->
                            resolvedTopPadding = contentPadding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "When parent layout consumes status bar insets, ScreenScaffold should exclude" +
                " them and match default contentPadding",
            defaultTopPadding,
            resolvedTopPadding,
        )
    }

    @Test
    fun orchestrator_dispose_cleansUpListenersWithoutMutatingInsets() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView = TestView(targetContext)
        val orchestrator = StatusBarOrchestrator(testView)

        // Request show() to establish listeners and desired state
        orchestrator.show()
        Assert.assertTrue(
            "Listener should be attached if view is not yet attached to window",
            testView.attachListenerCount > 0,
        )

        // Dispose orchestrator and verify listeners removed without mutating insets
        orchestrator.dispose()
        Assert.assertEquals(
            "Dispose should remove attach listeners",
            0,
            testView.attachListenerCount,
        )
        Assert.assertEquals(
            "Dispose should not invoke show() on controller",
            0,
            testView.testController.showCount,
        )
        Assert.assertEquals(
            "Dispose should not invoke hide() on controller",
            0,
            testView.testController.hideCount,
        )
    }

    @Test
    fun multiWindow_screensInSameWindow_shareOrchestratorAndRefCount() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val hostWindow = TestView(targetContext)
        val otherWindow = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        hostWindow.mockRootWindowInsets = mockInsets
        otherWindow.mockRootWindowInsets = mockInsets
        val view1 =
            TestView(targetContext).apply {
                mockRootView = otherWindow
                mockRootWindowInsets = mockInsets
                controllerProvider = { otherWindow.testController }
            }
        val view2 =
            TestView(targetContext).apply {
                mockRootView = otherWindow
                mockRootWindowInsets = mockInsets
                controllerProvider = { otherWindow.testController }
            }
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(hostWindow),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val key1 = Any()
        val key2 = Any()

        // Add two screens sharing the same window and verify they share an orchestrator
        // Add first screen
        screenContent.addStatusBar(
            key = key1,
            view = mutableStateOf(view1),
            showStatusBar = mutableStateOf(true),
        )
        val orchestrator1 = screenContent.currentActiveOrchestrator.value
        // Add second screen sharing the same window
        screenContent.addStatusBar(
            key = key2,
            view = mutableStateOf(view2),
            showStatusBar = mutableStateOf(true),
        )
        val orchestrator2 = screenContent.currentActiveOrchestrator.value
        // Both screens should resolve to the exact same orchestrator instance
        Assert.assertSame(
            "Screens sharing same rootView should share the exact same orchestrator",
            orchestrator1,
            orchestrator2,
        )

        // Mutate status bar (hide)
        orchestrator2.hide()
        Assert.assertEquals(1, otherWindow.testController.hideCount)

        // Remove first screen; window still in use by screen 2 so restore() not called
        screenContent.removeStatusBar(key1)
        Assert.assertEquals(
            "Removing first screen should not restore window when second screen is still active",
            0,
            otherWindow.testController.showCount,
        )

        // Remove second screen; orchestrator is disposed without mutating insets
        screenContent.removeStatusBar(key2)
        Assert.assertEquals(
            "Removing last screen in window must dispose orchestrator without mutating window insets",
            0,
            otherWindow.testController.showCount,
        )
    }

    @Test
    fun multiWindow_dialogWindow_drivesDialogOrchestratorAndDisposesWithoutRestoringOnDismiss() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val appWindowView = TestView(targetContext)
        val dialogView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        appWindowView.mockRootWindowInsets = mockInsets
        dialogView.mockRootWindowInsets = mockInsets
        var showDialog by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides appWindowView,
            ) {
                AppScaffold {
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }

                    if (showDialog) {
                        // Provide dialog's LocalView inside dialog content
                        CompositionLocalProvider(LocalView provides dialogView) {
                            ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify app window is active initially and dialog window is untouched
        Assert.assertTrue(
            "Initial app window should receive show()",
            appWindowView.testController.showCount > 0,
        )
        Assert.assertEquals(
            "Dialog window should not be touched yet",
            0,
            dialogView.testController.showCount,
        )

        // Open Dialog and verify dialog window receives show()
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        // Dialog window should now receive show()
        Assert.assertTrue(
            "Dialog window should receive show() when dialog screen is top-of-stack",
            dialogView.testController.showCount > 0,
        )

        // Close Dialog and verify disposal without mutating dialog insets
        // Reset dialog controller counts before closing
        dialogView.testController.showCount = 0
        dialogView.testController.hideCount = 0
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
        // Dismissing dialog screen should dispose the dialog window without mutating dialog insets
        Assert.assertEquals(
            "Dismissing dialog screen should not mutate dialog window insets (lets WindowManager transition naturally)",
            0,
            dialogView.testController.showCount,
        )
        Assert.assertEquals(
            "Dismissing dialog screen should not mutate dialog window insets",
            0,
            dialogView.testController.hideCount,
        )
    }

    @Test
    fun appScaffold_appWindow_heldByAppScaffoldAndRestoredOnUnmount() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val appWindowView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        appWindowView.mockRootWindowInsets = mockInsets
        var mountAppScaffold by mutableStateOf(true)
        composeTestRule.setContent {
            if (mountAppScaffold) {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides appWindowView,
                ) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
            }
        }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "App window should receive show()",
            appWindowView.testController.showCount > 0,
        )
        appWindowView.testController.showCount = 0

        // Unmount AppScaffold -> app window should be restored
        composeTestRule.runOnUiThread { mountAppScaffold = false }
        composeTestRule.waitForIdle()

        Assert.assertTrue(
            "Unmounting AppScaffold should restore app window",
            appWindowView.testController.showCount > 0,
        )
    }

    @Test
    fun appScaffold_appWindowView_disposedWhenAppWindowViewChanges() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val appWindowViewA = TestView(targetContext)
        val appWindowViewB = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        appWindowViewA.mockRootWindowInsets = mockInsets
        appWindowViewB.mockRootWindowInsets = mockInsets
        var currentAppWindowView by mutableStateOf(appWindowViewA)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides currentAppWindowView,
            ) {
                AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
            }
        }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "Initial app window should receive show()",
            appWindowViewA.testController.showCount > 0,
        )
        Assert.assertEquals(
            "Second app window should not be touched yet",
            0,
            appWindowViewB.testController.showCount,
        )
        // Reset show count on view A before switching
        appWindowViewA.testController.showCount = 0

        // Switch app window view to appWindowViewB
        composeTestRule.runOnUiThread { currentAppWindowView = appWindowViewB }
        composeTestRule.waitForIdle()

        // appWindowViewA should be disposed without mutating insets
        Assert.assertEquals(
            "Switching app window view should dispose previous app window without insets mutation",
            0,
            appWindowViewA.testController.showCount,
        )
        // appWindowViewB should now be active
        Assert.assertTrue(
            "New app window should receive show()",
            appWindowViewB.testController.showCount > 0,
        )
    }

    @Test
    fun multiWindow_screenViewChanges_switchesWindowsCleanly() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val hostWindow = TestView(targetContext)
        val windowA = TestView(targetContext)
        val windowB = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        hostWindow.mockRootWindowInsets = mockInsets
        windowA.mockRootWindowInsets = mockInsets
        windowB.mockRootWindowInsets = mockInsets
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(hostWindow),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val key = Any()
        var currentScreenView by mutableStateOf<View>(windowA)

        // Register screen on windowA and verify hide() targets windowA
        screenContent.addStatusBar(
            key = key,
            view = derivedStateOf { currentScreenView },
            showStatusBar = mutableStateOf(true),
        )
        screenContent.currentActiveOrchestrator.value.hide()
        Assert.assertEquals(1, windowA.testController.hideCount)

        // Switch screen view to windowB and verify windowA disposed without mutation
        currentScreenView = windowB
        // WindowB is now active
        val activeOrchestrator = screenContent.currentActiveOrchestrator.value
        activeOrchestrator.hide()
        Assert.assertEquals(1, windowB.testController.hideCount)
        Assert.assertEquals(
            "Switching window via screen view state change should dispose old window without insets mutation",
            0,
            windowA.testController.showCount,
        )

        // Remove screen and verify windowB is disposed without insets mutation
        screenContent.removeStatusBar(key)
        Assert.assertEquals(
            "Removing screen should dispose new window without insets mutation",
            0,
            windowB.testController.showCount,
        )
    }

    @Test
    fun multiWindow_screenSharingHostWindow_doesNotRestoreHostWindowWhenRemoved() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val hostWindow = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        hostWindow.mockRootWindowInsets = mockInsets
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(hostWindow),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val key = Any()

        // Add screen sharing hostWindow and hide status bar
        screenContent.addStatusBar(
            key = key,
            view = mutableStateOf(hostWindow),
            showStatusBar = mutableStateOf(true),
        )
        screenContent.currentActiveOrchestrator.value.hide()
        Assert.assertEquals(1, hostWindow.testController.hideCount)

        // Remove screen and verify hostWindow is not restored while still in use
        screenContent.removeStatusBar(key)
        Assert.assertEquals(
            "Host window should not be restored while still used by appWindowView",
            0,
            hostWindow.testController.showCount,
        )
    }

    @Test
    fun multiWindow_multipleScreensSharingSameWindow_disposesOnlyWhenAllScreensRemoved() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val hostWindow = TestView(targetContext)
        val dialogWindow = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        hostWindow.mockRootWindowInsets = mockInsets
        dialogWindow.mockRootWindowInsets = mockInsets
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(hostWindow),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val key1 = Any()
        val key2 = Any()

        // Add two screens sharing dialogWindow and hide status bar
        screenContent.addStatusBar(
            key = key1,
            view = mutableStateOf(dialogWindow),
            showStatusBar = mutableStateOf(true),
        )
        screenContent.addStatusBar(
            key = key2,
            view = mutableStateOf(dialogWindow),
            showStatusBar = mutableStateOf(true),
        )
        screenContent.currentActiveOrchestrator.value.hide()
        Assert.assertEquals(1, dialogWindow.testController.hideCount)

        // Remove key2; dialogWindow stays active while key1 still uses it
        screenContent.removeStatusBar(key2)
        Assert.assertEquals(
            "Dialog window should not be disposed while key1 is still using it",
            0,
            dialogWindow.testController.showCount,
        )

        // Remove key1; dialogWindow is disposed without mutating insets
        screenContent.removeStatusBar(key1)
        Assert.assertEquals(
            "Dialog window should be disposed without mutating insets once all screens using it are removed",
            0,
            dialogWindow.testController.showCount,
        )
    }

    @Test
    fun multiWindow_cleanupAllOrchestrators_restoresAllActiveWindows() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val windowA = TestView(targetContext)
        val windowB = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        windowA.mockRootWindowInsets = mockInsets
        windowB.mockRootWindowInsets = mockInsets
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(windowA),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val keyA = Any()
        val keyB = Any()
        screenContent.addStatusBar(
            key = keyA,
            view = mutableStateOf(windowA),
            showStatusBar = mutableStateOf(true),
        )
        screenContent.currentActiveOrchestrator.value.hide()
        screenContent.addStatusBar(
            key = keyB,
            view = mutableStateOf(windowB),
            showStatusBar = mutableStateOf(true),
        )
        screenContent.currentActiveOrchestrator.value.hide()

        screenContent.cleanupAllOrchestrators()

        Assert.assertEquals(
            "cleanupAllOrchestrators should restore windowA",
            1,
            windowA.testController.showCount,
        )
        Assert.assertEquals(
            "cleanupAllOrchestrators should restore windowB",
            1,
            windowB.testController.showCount,
        )
    }

    @Test
    fun multiWindow_appWindowView_registersAndCleansUpDirectly() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val windowA = TestView(targetContext)
        val windowB = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        windowA.mockRootWindowInsets = mockInsets
        windowB.mockRootWindowInsets = mockInsets
        var currentAppWindowView by mutableStateOf(windowA)
        val screenContent =
            ScreenContent(
                appWindowView = derivedStateOf { currentAppWindowView },
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )

        // Setting appWindowView makes it active fallback and hides status bar
        screenContent.currentActiveOrchestrator.value.hide()
        Assert.assertEquals(1, windowA.testController.hideCount)

        // Switching appWindowView disposes windowA without insets mutation
        currentAppWindowView = windowB
        screenContent.currentActiveOrchestrator.value.hide()
        Assert.assertEquals(1, windowB.testController.hideCount)
        Assert.assertEquals(
            "Switching app window view should dispose previous orchestrator without insets mutation",
            0,
            windowA.testController.showCount,
        )
    }

    @Test
    fun multiWindow_orchestratorIsForWindow_handlesAttachmentLifecycle() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val view1 = TestView(targetContext)
        val view2 = TestView(targetContext)
        val orchestrator = StatusBarOrchestrator(view1)

        // When unattached, isForWindow matches view1 by identity
        Assert.assertTrue(orchestrator.isForWindow(view1))
        Assert.assertFalse(orchestrator.isForWindow(view2))

        // Attach both views to the same DecorView root window and verify match
        view1.mockRootView = decorView
        view2.mockRootView = decorView
        // Now isForWindow matches view2 because both share the same rootView (DecorView)
        Assert.assertTrue(orchestrator.isForWindow(view2))
    }

    @Test
    fun view_isSameWindow_matchesByIdentityAndRootView() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView1 = TestView(targetContext)
        val decorView2 = TestView(targetContext)
        val view1 = TestView(targetContext)
        val view2 = TestView(targetContext)

        // Unattached views match only by instance identity
        // Same instance matches
        Assert.assertTrue(view1.isSameWindow(view1))
        // Different unattached instances do not match
        Assert.assertFalse(view1.isSameWindow(view2))

        // Same root view matches
        view1.mockRootView = decorView1
        view2.mockRootView = decorView1
        Assert.assertTrue(view1.isSameWindow(view2))

        // Different root views do not match
        view2.mockRootView = decorView2
        Assert.assertFalse(view1.isSameWindow(view2))
    }

    @Test
    fun screenContent_shouldAppWindowShowStatusBar_isolatesLayeredViewsFromAppWindow() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val appDecor = TestView(targetContext)
        val dialogDecor = TestView(targetContext)
        val appView = TestView(targetContext).apply { mockRootView = appDecor }
        val dialogView = TestView(targetContext).apply { mockRootView = dialogDecor }
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(appView),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val appScreenKey = Any()
        val dialogScreenKey = Any()

        // Add app screen with showStatusBar = true
        screenContent.addStatusBar(
            key = appScreenKey,
            view = mutableStateOf(appView),
            showStatusBar = mutableStateOf(true),
        )
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(screenContent.shouldAppWindowShowStatusBar.value)

        // Add dialog screen on top with showStatusBar = false; app window stays true
        screenContent.addStatusBar(
            key = dialogScreenKey,
            view = mutableStateOf(dialogView),
            showStatusBar = mutableStateOf(false),
        )
        // Top-of-stack (dialog) drives shouldActiveWindowShowStatusBar to false (for System status
        // bar
        // hide)
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)
        // BUT App window status bar state remains true (TimeText won't show in app window)
        Assert.assertTrue(screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun multiWindow_layeredViewWithDisabledStatusBar_doesNotShowLocalTimeTextInAppScaffold() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val appWindowView = TestView(targetContext)
        val dialogView = TestView(targetContext)
        val mockInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        appWindowView.mockRootWindowInsets = mockInsets
        dialogView.mockRootWindowInsets = mockInsets
        var showDialog by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides appWindowView,
            ) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }

                    if (showDialog) {
                        CompositionLocalProvider(LocalView provides dialogView) {
                            ScreenScaffold(timeText = {}) { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)
        // App window has status bar enabled -> shouldAppWindowShowStatusBar is true
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)

        // Open Dialog with empty timeText (Disabled)
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()

        // Dialog orchestrator should have received hide()
        Assert.assertTrue(
            "Dialog window should receive hide()",
            dialogView.testController.hideCount > 0,
        )
        // But local AppTimeText in AppScaffold must STILL NOT be displayed!
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun multiWindow_realDialogWithDisabledStatusBar_doesNotShowLocalTimeTextInAppScaffold() {
        var showDialog by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }

                    Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                        ScreenScaffold(timeText = {}) {
                            Box(modifier = Modifier.fillMaxSize()) { Text("DialogContent") }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial app window has status bar enabled and dialog is closed
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
        composeTestRule.onNodeWithText("DialogContent").assertDoesNotExist()

        // Open real Dialog with empty timeText (Disabled); app window stays enabled
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        // Dialog content is displayed
        composeTestRule.onNodeWithText("DialogContent").assertIsDisplayed()
        // Local AppTimeText in AppScaffold must STILL NOT be displayed because AppScaffold's
        // window status bar remains enabled for the app window
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)

        // Dismiss Dialog and verify dialog is gone while app window stays enabled
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DialogContent").assertDoesNotExist()
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun screenContent_shouldActiveWindowShowStatusBar_evaluatesStack() {
        val testView = mutableStateOf(View(ApplicationProvider.getApplicationContext()))
        val screenContent =
            ScreenContent(
                appWindowView = testView,
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val backgroundScreenKey = Any()
        val overlayScreenKey = Any()

        // Add background screen with showStatusBar = true
        screenContent.addStatusBar(
            key = backgroundScreenKey,
            view = testView,
            showStatusBar = mutableStateOf(true),
        )
        // Background screen makes shouldActiveWindowShowStatusBar true
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)

        // Add overlay screen with showStatusBar = false
        screenContent.addStatusBar(
            key = overlayScreenKey,
            view = testView,
            showStatusBar = mutableStateOf(false),
        )
        // Active top screen (overlay) sets shouldActiveWindowShowStatusBar to false
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)

        // Remove overlay screen -> shouldActiveWindowShowStatusBar reverts to true
        screenContent.removeStatusBar(overlayScreenKey)
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)
    }

    @Test
    fun screenContent_shouldActiveWindowShowStatusBar_fallsBackToDoesAppScaffoldWantStatusBar() {
        val testView = mutableStateOf(View(ApplicationProvider.getApplicationContext()))
        val screenContent =
            ScreenContent(
                appWindowView = testView,
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )

        // With no screens, falls back to doesAppScaffoldWantStatusBar (true)
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)

        // Add screen with showStatusBar = false and verify active window reflects false
        val screenKey = Any()
        screenContent.addStatusBar(
            key = screenKey,
            view = testView,
            showStatusBar = mutableStateOf(false),
        )
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)

        // Remove screen and verify fallback to doesAppScaffoldWantStatusBar (true)
        screenContent.removeStatusBar(screenKey)
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)
    }

    @Test
    fun screenContent_currentTimeText_whenStatusBarConfigured_doesNotFallbackToAppTimeTextOnSuppression() {
        val testView = mutableStateOf(View(ApplicationProvider.getApplicationContext()))
        val appTimeTextComposable: @Composable () -> Unit = { Text("AppDefaultTimeText") }
        val screenContent =
            ScreenContent(
                appWindowView = testView,
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf(appTimeTextComposable),
            )

        // Add a screen with showStatusBar = false (simulating Stepper suppression on the window)
        val screenKey = Any()
        screenContent.addStatusBar(
            key = screenKey,
            view = testView,
            showStatusBar = mutableStateOf(false),
        )

        Assert.assertFalse(screenContent.shouldAppWindowShowStatusBar.value)
        // With status bar configured (doesAppScaffoldWantStatusBar = true), suppression on the
        // window must
        // NOT cause currentTimeText to fall back to appTimeText
        Assert.assertNotSame(
            "currentTimeText should not fall back to appTimeText when status bar is suppressed",
            appTimeTextComposable,
            screenContent.currentTimeText.value,
        )
    }

    @Test
    fun screenContent_addStatusBar_doesNotAffectScreenContent() {
        val testView = mutableStateOf(View(ApplicationProvider.getApplicationContext()))
        val screenContent =
            ScreenContent(
                appWindowView = testView,
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val screenKey = Any()
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }

        // Add screen content and verify scrollInfoProvider is active
        screenContent.addScreenContent(
            key = screenKey,
            timeText = mutableStateOf(null),
            scrollInfoProvider = mutableStateOf(mockScrollInfo),
        )
        Assert.assertSame(mockScrollInfo, screenContent.currentScrollInfoProvider.value)

        // Add status bar layer (e.g. Modifier.suppressStatusBar); screen content intact
        val statusBarKey = Any()
        screenContent.addStatusBar(
            key = statusBarKey,
            view = testView,
            showStatusBar = mutableStateOf(false),
        )
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, screenContent.currentScrollInfoProvider.value)

        // Remove status bar; visibility restored while screen content remains intact
        screenContent.removeStatusBar(statusBarKey)
        Assert.assertTrue(screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun screenContent_addScreenContent_doesNotAffectStatusBar() {
        val testView = mutableStateOf(View(ApplicationProvider.getApplicationContext()))
        val screenContent =
            ScreenContent(
                appWindowView = testView,
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )

        // Add status bar layer with showStatusBar = false
        val statusBarKey = Any()
        screenContent.addStatusBar(
            key = statusBarKey,
            view = testView,
            showStatusBar = mutableStateOf(false),
        )
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)

        // Add screen content (e.g. PagerScaffold settled page); status bar unaffected
        val screenKey = Any()
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        screenContent.addScreenContent(
            key = screenKey,
            timeText = mutableStateOf(null),
            scrollInfoProvider = mutableStateOf(mockScrollInfo),
        )
        Assert.assertFalse(screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun screenContent_removeStatusBar_cleansUpOrchestratorWhileScreenContentRemains() {
        val hostWindow = View(ApplicationProvider.getApplicationContext())
        val secondaryWindow = View(ApplicationProvider.getApplicationContext())
        val screenContent =
            ScreenContent(
                appWindowView = mutableStateOf(hostWindow),
                doesAppScaffoldWantStatusBar = mutableStateOf(true),
                appTimeText = mutableStateOf({}),
            )
        val key = Any()
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }

        // Add screen content and status bar for the secondary window
        screenContent.addScreenContent(
            key = key,
            timeText = mutableStateOf(null),
            scrollInfoProvider = mutableStateOf(mockScrollInfo),
        )
        screenContent.addStatusBar(
            key = key,
            view = mutableStateOf(secondaryWindow),
            showStatusBar = mutableStateOf(false),
        )
        val orchestrator = screenContent.currentActiveOrchestrator.value
        Assert.assertTrue(orchestrator.isForWindow(secondaryWindow))

        // Remove only status bar; cleans up secondary orchestrator while content remains
        screenContent.removeStatusBar(key)
        Assert.assertTrue(screenContent.currentActiveOrchestrator.value.isForWindow(hostWindow))
        Assert.assertSame(mockScrollInfo, screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun stepper_whenDisplayedInScaffold_suppressesStatusBar() {
        var showStepper by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            if (showStepper) {
                                Stepper(
                                    value = 2f,
                                    onValueChange = {},
                                    steps = 3,
                                    increaseIcon = { Text("+") },
                                    decreaseIcon = { Text("-") },
                                ) {
                                    Text("StepperContent")
                                }
                            } else {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive top padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)

        // Show Stepper and verify suppression, 0.dp padding, and no appTimeText fallback
        composeTestRule.runOnUiThread { showStepper = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)
        Assert.assertNotSame(
            "currentTimeText should not fall back to appTimeText when Stepper suppresses status bar",
            AppScaffoldDefaults.timeText,
            state.screenContent.currentTimeText.value,
        )

        // Hide Stepper and verify status bar and top padding are restored
        composeTestRule.runOnUiThread { showStepper = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)
    }

    @Test
    fun stepper_whenDisplayedDirectlyInAppScaffold_suppressesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    Stepper(
                        value = 2f,
                        onValueChange = {},
                        steps = 3,
                        increaseIcon = { Text("+") },
                        decreaseIcon = { Text("-") },
                    ) {
                        Text("StepperDirectInAppScaffold")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
    }

    @Test
    fun stepper_whenInitiallyPresentInScaffold_suppressesStatusBar() {
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Stepper(
                                value = 2f,
                                onValueChange = {},
                                steps = 3,
                                increaseIcon = { Text("+") },
                                decreaseIcon = { Text("-") },
                            ) {
                                Text("StepperContent")
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)
    }

    @Test
    fun boxSuppressStatusBar_whenInitiallyPresentInScaffold_suppressesStatusBarAndCollapsesPadding() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides testView,
                ) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize().suppressStatusBar())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)
    }

    @Test
    fun stepper_whenNavigatedTo_maintainsSuppressionAfterScreenBecomesActive() {
        var screenIsActive by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        CompositionLocalProvider(LocalScreenIsActive provides screenIsActive) {
                            ScreenScaffold(
                                contentPadding =
                                    androidx.compose.foundation.layout.PaddingValues(0.dp)
                            ) { padding ->
                                topPadding = padding.calculateTopPadding()
                                Stepper(
                                    value = 2f,
                                    onValueChange = {},
                                    steps = 3,
                                    increaseIcon = { Text("+") },
                                    decreaseIcon = { Text("-") },
                                ) {
                                    Text("StepperContent")
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)

        // Navigation transition completes: screenIsActive becomes true
        composeTestRule.runOnUiThread { screenIsActive = true }
        composeTestRule.waitForIdle()

        // Stepper is inside ScreenScaffold; status bar should remain suppressed
        Assert.assertFalse(
            "Stepper inside ScreenScaffold should suppress status bar after screen activates",
            state.screenContent.shouldActiveWindowShowStatusBar.value,
        )
        Assert.assertEquals(0.dp, topPadding)
    }

    @Test
    fun stepper_whenDisplayedOutOfScaffold_hardHidesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var showStepper by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                if (showStepper) {
                    Stepper(
                        value = 2f,
                        onValueChange = {},
                        steps = 3,
                        increaseIcon = { Text("+") },
                        decreaseIcon = { Text("-") },
                    ) {
                        Text("StepperContent")
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Show Stepper outside scaffold and verify hide() is called
        composeTestRule.runOnUiThread { showStepper = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Hide Stepper and verify show() restores status bar
        composeTestRule.runOnUiThread { showStepper = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun dialog_whenDisplayedOutOfScaffold_doesNotCrashAndHardHidesStatusBar() {
        var showDialog by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                    Text("DialogOutOfScaffold")
                }
            }
        }
        composeTestRule.waitForIdle()

        // Open dialog outside scaffold and verify it is displayed without crashing
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DialogOutOfScaffold").assertIsDisplayed()

        // Dismiss dialog and verify dismissal completes without crashing
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
    }

    @Test
    fun dialog_standalone_onDismiss_disposesWithoutRestoringBaseline() {
        var showDialog by mutableStateOf(true)
        var dialogView: View? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                    dialogView = LocalView.current
                    Text("StandaloneDialog")
                }
            }
        }
        composeTestRule.onNodeWithText("StandaloneDialog").assertIsDisplayed()
        val dialogOrchestrator = awaitMutatedOrchestrator(expectedHandleCount = 1) { dialogView }

        composeTestRule.runOnUiThread { showDialog = false }

        composeTestRule.onNodeWithText("StandaloneDialog").assertDoesNotExist()
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, dialogOrchestrator.activeHandleCount)
            Assert.assertTrue(
                "Standalone Dialog dismissal must dispose without restoring baseline",
                dialogOrchestrator.hasMutatedStatusBar,
            )
        }
    }

    @Test
    fun dialog_standaloneWithSuppressedInnerScreenScaffold_onDismiss_disposesWithoutRestoringBaseline() {
        var showDialog by mutableStateOf(true)
        var dialogView: View? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                    dialogView = LocalView.current
                    ScreenScaffold(
                        modifier = Modifier.suppressStatusBar(),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Text("StandaloneDialogWithInnerScaffold")
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("StandaloneDialogWithInnerScaffold").assertIsDisplayed()
        val dialogOrchestrator = awaitMutatedOrchestrator(expectedHandleCount = 2) { dialogView }

        composeTestRule.runOnUiThread { showDialog = false }

        composeTestRule.onNodeWithText("StandaloneDialogWithInnerScaffold").assertDoesNotExist()
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, dialogOrchestrator.activeHandleCount)
            Assert.assertTrue(
                "Standalone Dialog with suppressed inner ScreenScaffold must dispose without " +
                    "restoring baseline",
                dialogOrchestrator.hasMutatedStatusBar,
            )
        }
    }

    @Test
    fun dialog_insideStandaloneScreenScaffold_suppressesAndDisposesWithoutRestoring() {
        var showDialog by mutableStateOf(true)
        var scaffoldState: ScaffoldState? = null
        var hostView: View? = null
        var dialogView: View? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                ScreenScaffold(contentPadding = PaddingValues(0.dp)) {
                    scaffoldState = LocalScaffoldState.current
                    hostView = LocalView.current
                    Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                        dialogView = LocalView.current
                        Text("DialogInStandaloneScaffold")
                    }
                }
            }
        }
        composeTestRule.onNodeWithText("DialogInStandaloneScaffold").assertIsDisplayed()
        val dialogOrchestrator = awaitMutatedOrchestrator(expectedHandleCount = 1) { dialogView }
        composeTestRule.runOnIdle {
            Assert.assertEquals(ScreenScaffoldState::class.java, scaffoldState?.javaClass)
            Assert.assertNotSame(hostView, checkNotNull(dialogView))
        }

        composeTestRule.runOnUiThread { showDialog = false }

        composeTestRule.onNodeWithText("DialogInStandaloneScaffold").assertDoesNotExist()
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, dialogOrchestrator.activeHandleCount)
            Assert.assertTrue(
                "Dialog inside standalone ScreenScaffold must dispose without restoring baseline",
                dialogOrchestrator.hasMutatedStatusBar,
            )
        }
    }

    @Test
    fun statusBarRegistration_appScaffoldState_registersLayerWithoutReadingStandaloneSuppression() {
        val testView = createAttachedTestView()
        val appScaffoldState = AppScaffoldState(appWindowView = mutableStateOf(testView))
        val mode = mutableStateOf(StatusBarMode.Disabled)
        var screenIsActive by mutableStateOf(true)
        val parentState = CountingParentState()
        val statusBarState =
            createStatusBarState(
                unsuppressedStatusBarMode = mode,
                parentStatusBarState = parentState,
            )
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalScreenIsActive provides screenIsActive,
                LocalView provides testView,
            ) {
                appScaffoldState.StatusBarRegistration(statusBarState)
            }
        }

        // Verify initial Disabled layer registers without eagerly reading parentState
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, parentState.readCount)
            Assert.assertFalse(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertTrue(parentState.readCount > 0)
            parentState.resetReadCount()
        }

        // Switch to Enabled mode and verify lazy read on status bar evaluation
        composeTestRule.runOnUiThread {
            mode.value = StatusBarMode.Enabled
            parentState.invalidate()
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, parentState.readCount)
            Assert.assertTrue(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertTrue(parentState.readCount > 0)
            parentState.resetReadCount()
        }

        // Deactivate screen (force recomposition and disposal) and verify unregistration
        composeTestRule.runOnUiThread {
            mode.value = StatusBarMode.Disabled
            screenIsActive = false
            parentState.invalidate()
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, parentState.readCount)
            Assert.assertTrue(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            parentState.resetReadCount()
        }

        // Reactivate screen and verify re-registration without eager parentState read
        composeTestRule.runOnUiThread {
            screenIsActive = true
            parentState.invalidate()
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, parentState.readCount)
            Assert.assertFalse(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertTrue(parentState.readCount > 0)
        }
    }

    @Test
    fun statusBarRegistration_switchingScaffoldState_disposesPreviousRegistration() {
        val view = createAttachedTestView()
        val appScaffoldState1 = AppScaffoldState(appWindowView = mutableStateOf(view))
        val appScaffoldState2 = AppScaffoldState(appWindowView = mutableStateOf(view))
        val screenScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val statusBarState =
            createStatusBarState(
                unsuppressedStatusBarMode = mutableStateOf(StatusBarMode.Disabled),
                suppressWhenStandalone = mutableStateOf(true),
            )
        var activeScaffoldState by mutableStateOf<ScaffoldState>(appScaffoldState1)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides view,
            ) {
                activeScaffoldState.StatusBarRegistration(statusBarState)
            }
        }

        // Verify initial registration on appScaffoldState1
        composeTestRule.runOnIdle {
            Assert.assertFalse(
                appScaffoldState1.screenContent.shouldActiveWindowShowStatusBar.value
            )
            Assert.assertTrue(appScaffoldState2.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(0, view.attachListenerCount)
            Assert.assertEquals(0, view.testController.hideCount)
        }

        // Switch to screenScaffoldState and verify handoff to standalone suppression
        composeTestRule.runOnUiThread { activeScaffoldState = screenScaffoldState }
        composeTestRule.runOnIdle {
            Assert.assertTrue(appScaffoldState1.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(1, view.attachListenerCount)
            Assert.assertEquals(1, view.testController.hideCount)
            Assert.assertEquals(0, view.testController.showCount)
        }

        // Switch to appScaffoldState2 and verify standalone released and layer registered
        composeTestRule.runOnUiThread { activeScaffoldState = appScaffoldState2 }
        composeTestRule.runOnIdle {
            Assert.assertFalse(
                appScaffoldState2.screenContent.shouldActiveWindowShowStatusBar.value
            )
            Assert.assertEquals(1, view.testController.hideCount)
            Assert.assertEquals(1, view.testController.showCount)
        }

        // Switch back to appScaffoldState1 and verify appScaffoldState2 disposed
        composeTestRule.runOnUiThread { activeScaffoldState = appScaffoldState1 }
        composeTestRule.runOnIdle {
            Assert.assertTrue(appScaffoldState2.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertFalse(
                appScaffoldState1.screenContent.shouldActiveWindowShowStatusBar.value
            )
            Assert.assertEquals(1, view.testController.hideCount)
            Assert.assertEquals(1, view.testController.showCount)
        }
    }

    @Test
    fun dialog_switchingScaffoldState_disposesPreviousStatusBarRegistration() {
        val appWindowView = createAttachedTestView()
        val appScaffoldState = AppScaffoldState(appWindowView = mutableStateOf(appWindowView))
        val screenScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        var currentScaffoldState by mutableStateOf<ScaffoldState?>(appScaffoldState)
        var showDialog by mutableStateOf(true)
        var dialogView: View? = null
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalScaffoldState provides currentScaffoldState,
            ) {
                Dialog(visible = showDialog, onDismissRequest = { showDialog = false }) {
                    dialogView = LocalView.current
                    Text("HandoffDialog")
                }
            }
        }

        // Verify dialog registers on appScaffoldState with zero standalone window handles
        composeTestRule.onNodeWithText("HandoffDialog").assertIsDisplayed()
        composeTestRule.runOnIdle {
            val capturedDialogView = checkNotNull(dialogView)
            Assert.assertFalse(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(
                0,
                WindowStatusBarOrchestrator.getIfAttached(capturedDialogView)?.activeHandleCount
                    ?: 0,
            )
        }

        // Switch to screenScaffoldState and verify handoff to standalone window suppression
        composeTestRule.runOnUiThread { currentScaffoldState = screenScaffoldState }
        val dialogOrchestrator = awaitMutatedOrchestrator(expectedHandleCount = 1) { dialogView }
        composeTestRule.runOnIdle {
            Assert.assertTrue(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
        }

        // Switch to null scaffoldState and verify standalone suppression remains active
        composeTestRule.runOnUiThread { currentScaffoldState = null }
        composeTestRule.runOnIdle {
            Assert.assertTrue(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(1, dialogOrchestrator.activeHandleCount)
            Assert.assertTrue(dialogOrchestrator.hasMutatedStatusBar)
        }

        // Switch back to appScaffoldState and verify handoff disposes without restoring baseline
        composeTestRule.runOnUiThread { currentScaffoldState = appScaffoldState }
        composeTestRule.runOnIdle {
            Assert.assertFalse(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(0, dialogOrchestrator.activeHandleCount)
            Assert.assertTrue(dialogOrchestrator.hasMutatedStatusBar)
        }

        // Dismiss dialog and verify all registrations are disposed
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.onNodeWithText("HandoffDialog").assertDoesNotExist()
        composeTestRule.runOnIdle {
            Assert.assertTrue(appScaffoldState.screenContent.shouldActiveWindowShowStatusBar.value)
            Assert.assertEquals(0, dialogOrchestrator.activeHandleCount)
        }
    }

    @Test
    fun statusBarRegistration_screenScaffoldStateAndStandaloneSuppression_driveWindowSuppression() {
        val standaloneView = createAttachedTestView()
        val directStandaloneView = createAttachedTestView()
        val modalView = createAttachedTestView()
        val standaloneScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val standaloneStatusBarState = createStatusBarState()
        val directStandaloneStatusBarState = createStatusBarState()
        val modalStatusBarState =
            createStatusBarState(
                unsuppressedStatusBarMode = mutableStateOf(StatusBarMode.Disabled),
                suppressWhenStandalone = mutableStateOf(true),
            )
        var suppressStandalone by mutableStateOf(false)
        var suppressDirectStandalone by mutableStateOf(false)
        var showModal by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides standaloneView,
            ) {
                standaloneScaffoldState.StatusBarRegistration(standaloneStatusBarState)
                Box(standaloneStatusBarState.coordinatorModifier) {
                    if (suppressStandalone) {
                        Box(Modifier.suppressStatusBar())
                    }
                }
            }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides directStandaloneView,
            ) {
                StandaloneStatusBarSuppression(
                    isSuppressed = { directStandaloneStatusBarState.isStandaloneSuppressed }
                )
                Box(directStandaloneStatusBarState.coordinatorModifier) {
                    if (suppressDirectStandalone) {
                        Box(Modifier.suppressStatusBar())
                    }
                }
            }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides modalView,
            ) {
                if (showModal) {
                    StandaloneStatusBarSuppression(
                        isSuppressed = { modalStatusBarState.isStandaloneSuppressed }
                    )
                }
            }
        }

        // Verify no orchestrator creation or suppression initially
        composeTestRule.runOnIdle {
            // While unsuppressed, StandaloneStatusBarSuppression skips orchestrator creation.
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
            Assert.assertEquals(0, standaloneView.testController.hideCount)
            Assert.assertEquals(0, standaloneView.testController.showCount)
            Assert.assertEquals(0, directStandaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.showCount)
            Assert.assertEquals(0, modalView.testController.hideCount)
            Assert.assertEquals(0, modalView.testController.showCount)
        }

        // Enable standalone and modal suppressions and verify hide() on all views
        composeTestRule.runOnUiThread {
            suppressStandalone = true
            suppressDirectStandalone = true
            showModal = true
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, standaloneView.attachListenerCount)
            Assert.assertEquals(1, directStandaloneView.attachListenerCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(0, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.showCount)
            Assert.assertEquals(1, modalView.testController.hideCount)
            Assert.assertEquals(0, modalView.testController.showCount)
        }

        // Disable all suppressions and verify show() restores all views and clears listeners
        composeTestRule.runOnUiThread {
            suppressStandalone = false
            suppressDirectStandalone = false
            showModal = false
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
            Assert.assertEquals(0, modalView.attachListenerCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(1, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(1, directStandaloneView.testController.showCount)
            Assert.assertEquals(1, modalView.testController.hideCount)
            Assert.assertEquals(1, modalView.testController.showCount)
        }
    }

    @Test
    fun rememberStatusBarState_togglingSuppressWhenStandalone_preservesInstance() {
        val view = createAttachedTestView()
        val scaffoldState = ScreenScaffoldState(mutableStateOf(null))
        var suppressWhenStandalone by mutableStateOf(false)
        var latestState: StatusBarState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides view,
            ) {
                val statusBarState =
                    rememberStatusBarState(
                        unsuppressedStatusBarMode = StatusBarMode.Disabled,
                        suppressWhenStandalone = suppressWhenStandalone,
                    )
                latestState = statusBarState
                scaffoldState.StatusBarRegistration(statusBarState)
            }
        }

        // Capture initial StatusBarState and verify no suppression initially
        lateinit var initialState: StatusBarState
        composeTestRule.runOnIdle {
            initialState = latestState!!
            Assert.assertEquals(0, view.attachListenerCount)
            Assert.assertEquals(0, view.testController.hideCount)
            Assert.assertEquals(0, view.testController.showCount)
        }

        // Enable suppressWhenStandalone; verify instance preserved and hide() called
        composeTestRule.runOnUiThread { suppressWhenStandalone = true }
        composeTestRule.runOnIdle {
            Assert.assertSame(initialState, latestState)
            Assert.assertEquals(1, view.attachListenerCount)
            Assert.assertEquals(1, view.testController.hideCount)
            Assert.assertEquals(0, view.testController.showCount)
        }

        // Disable suppressWhenStandalone; verify instance preserved and show() called
        composeTestRule.runOnUiThread { suppressWhenStandalone = false }
        composeTestRule.runOnIdle {
            Assert.assertSame(initialState, latestState)
            Assert.assertEquals(1, view.testController.hideCount)
            Assert.assertEquals(1, view.testController.showCount)
        }
    }

    @Test
    fun statusBarRegistration_whenStatusBarDisabled_doesNotReadStandaloneSuppression() {
        val standaloneView = createAttachedTestView()
        val directStandaloneView = createAttachedTestView()
        val standaloneScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val suppressedParent = createStatusBarState()
        var statusBarEnabled by mutableStateOf(false)
        val activeParent = mutableStateOf<StatusBarState?>(null)
        val standaloneParent = CountingParentState(activeParent)
        val directStandaloneParent = CountingParentState(activeParent)
        val standaloneStatusBarState = createStatusBarState(parentStatusBarState = standaloneParent)
        val directStandaloneStatusBarState =
            createStatusBarState(parentStatusBarState = directStandaloneParent)
        composeTestRule.setContent {
            Box(suppressedParent.coordinatorModifier) { Box(Modifier.suppressStatusBar()) }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides statusBarEnabled,
                LocalView provides standaloneView,
            ) {
                standaloneScaffoldState.StatusBarRegistration(standaloneStatusBarState)
            }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides statusBarEnabled,
                LocalView provides directStandaloneView,
            ) {
                StandaloneStatusBarSuppression(
                    isSuppressed = { directStandaloneStatusBarState.isStandaloneSuppressed }
                )
            }
        }

        // Verify zero reads and no listeners while status bar is initially disabled
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, standaloneParent.readCount)
            Assert.assertEquals(0, directStandaloneParent.readCount)
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
        }

        // Mutate suppression state while disabled (must not read isStandaloneSuppressed
        // or hide)
        composeTestRule.runOnUiThread { activeParent.value = suppressedParent }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, standaloneParent.readCount)
            Assert.assertEquals(0, directStandaloneParent.readCount)
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
            Assert.assertEquals(0, standaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.hideCount)
        }

        // Enable status bar; verify isStandaloneSuppressed is evaluated and applied
        var standaloneReadsWhenEnabled = 0
        var directStandaloneReadsWhenEnabled = 0
        composeTestRule.runOnUiThread { statusBarEnabled = true }
        composeTestRule.runOnIdle {
            Assert.assertTrue(standaloneParent.readCount > 0)
            Assert.assertTrue(directStandaloneParent.readCount > 0)
            standaloneReadsWhenEnabled = standaloneParent.readCount
            directStandaloneReadsWhenEnabled = directStandaloneParent.readCount
            Assert.assertEquals(1, standaloneView.attachListenerCount)
            Assert.assertEquals(1, directStandaloneView.attachListenerCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(0, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.showCount)
        }

        // Disable status bar while active; verify suppression released and reads stop
        composeTestRule.runOnUiThread { statusBarEnabled = false }
        composeTestRule.runOnIdle {
            Assert.assertEquals(standaloneReadsWhenEnabled, standaloneParent.readCount)
            Assert.assertEquals(directStandaloneReadsWhenEnabled, directStandaloneParent.readCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(1, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(1, directStandaloneView.testController.showCount)
        }

        // Clear activeParent while disabled and verify no further reads or mutations
        composeTestRule.runOnUiThread { activeParent.value = null }
        composeTestRule.runOnIdle {
            Assert.assertEquals(standaloneReadsWhenEnabled, standaloneParent.readCount)
            Assert.assertEquals(directStandaloneReadsWhenEnabled, directStandaloneParent.readCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(1, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(1, directStandaloneView.testController.showCount)
        }
    }

    @Test
    fun statusBarRegistration_whenScreenInactive_doesNotReadStandaloneSuppression() {
        val standaloneView = createAttachedTestView()
        val directStandaloneView = createAttachedTestView()
        val standaloneScaffoldState = ScreenScaffoldState(mutableStateOf(null))
        val suppressedParent = createStatusBarState()
        var screenIsActive by mutableStateOf(false)
        val activeParent = mutableStateOf<StatusBarState?>(null)
        val standaloneParent = CountingParentState(activeParent)
        val directStandaloneParent = CountingParentState(activeParent)
        val standaloneStatusBarState = createStatusBarState(parentStatusBarState = standaloneParent)
        val directStandaloneStatusBarState =
            createStatusBarState(parentStatusBarState = directStandaloneParent)
        composeTestRule.setContent {
            Box(suppressedParent.coordinatorModifier) { Box(Modifier.suppressStatusBar()) }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalScreenIsActive provides screenIsActive,
                LocalView provides standaloneView,
            ) {
                standaloneScaffoldState.StatusBarRegistration(standaloneStatusBarState)
            }
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalScreenIsActive provides screenIsActive,
                LocalView provides directStandaloneView,
            ) {
                StandaloneStatusBarSuppression(
                    isSuppressed = { directStandaloneStatusBarState.isStandaloneSuppressed }
                )
            }
        }

        // Verify zero reads and no suppression while screen is initially inactive
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, standaloneParent.readCount)
            Assert.assertEquals(0, directStandaloneParent.readCount)
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
            Assert.assertEquals(0, standaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.hideCount)
        }

        // Mutate suppression state while inactive (must not read isStandaloneSuppressed
        // or hide)
        composeTestRule.runOnUiThread { activeParent.value = suppressedParent }
        composeTestRule.runOnIdle {
            Assert.assertEquals(0, standaloneParent.readCount)
            Assert.assertEquals(0, directStandaloneParent.readCount)
            Assert.assertEquals(0, standaloneView.attachListenerCount)
            Assert.assertEquals(0, directStandaloneView.attachListenerCount)
            Assert.assertEquals(0, standaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.hideCount)
        }

        // Become active; verify isStandaloneSuppressed is evaluated and applied
        var standaloneReadsWhenActive = 0
        var directStandaloneReadsWhenActive = 0
        composeTestRule.runOnUiThread { screenIsActive = true }
        composeTestRule.runOnIdle {
            Assert.assertTrue(standaloneParent.readCount > 0)
            Assert.assertTrue(directStandaloneParent.readCount > 0)
            standaloneReadsWhenActive = standaloneParent.readCount
            directStandaloneReadsWhenActive = directStandaloneParent.readCount
            Assert.assertEquals(1, standaloneView.attachListenerCount)
            Assert.assertEquals(1, directStandaloneView.attachListenerCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(0, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(0, directStandaloneView.testController.showCount)
        }

        // Become inactive again; verify suppression released and reads stop
        composeTestRule.runOnUiThread { screenIsActive = false }
        composeTestRule.runOnIdle {
            Assert.assertEquals(standaloneReadsWhenActive, standaloneParent.readCount)
            Assert.assertEquals(directStandaloneReadsWhenActive, directStandaloneParent.readCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(1, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(1, directStandaloneView.testController.showCount)
        }

        // Clear activeParent while inactive and verify no further reads or mutations
        composeTestRule.runOnUiThread { activeParent.value = null }
        composeTestRule.runOnIdle {
            Assert.assertEquals(standaloneReadsWhenActive, standaloneParent.readCount)
            Assert.assertEquals(directStandaloneReadsWhenActive, directStandaloneParent.readCount)
            Assert.assertEquals(1, standaloneView.testController.hideCount)
            Assert.assertEquals(1, standaloneView.testController.showCount)
            Assert.assertEquals(1, directStandaloneView.testController.hideCount)
            Assert.assertEquals(1, directStandaloneView.testController.showCount)
        }
    }

    @Test
    fun dialog_whenDisplayedInScaffold_suppressesStatusBarAndPreservesUnderlyingScreen() {
        var showDialog by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var underlyingPadding: androidx.compose.ui.unit.Dp? = null
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            scrollInfoProvider = mockScrollInfo,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            underlyingPadding = padding.calculateTopPadding()
                            Dialog(
                                visible = showDialog,
                                onDismissRequest = { showDialog = false },
                            ) {
                                Text("DialogContent")
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial enabled status bar, scrollInfoProvider, and positive padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
        val initialUnderlyingPadding = checkNotNull(underlyingPadding)
        Assert.assertTrue(initialUnderlyingPadding > 0.dp)

        // Open dialog and verify suppression while underlying screen state is preserved
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DialogContent").assertIsDisplayed()
        // Status bar is suppressed by dialog, but underlying screen's scrollInfoProvider and
        // contentPadding are preserved and isolated
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
        Assert.assertEquals(initialUnderlyingPadding, underlyingPadding)

        // Dismiss dialog and verify status bar restored with screen state preserved
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
        // Status bar restored, scrollInfoProvider and padding still preserved
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
        Assert.assertEquals(initialUnderlyingPadding, underlyingPadding)
    }

    @Test
    fun multipleSuppressionScreens_whenOverlapping_maintainsSuppressionUntilAllDismissed() {
        var showDialog by mutableStateOf(false)
        var showStepper by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var screenPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            screenPadding = padding.calculateTopPadding()
                            Dialog(
                                visible = showDialog,
                                onDismissRequest = { showDialog = false },
                            ) {
                                Text("DialogContent")
                            }
                            if (showStepper) {
                                Stepper(
                                    value = 1f,
                                    onValueChange = {},
                                    steps = 2,
                                    increaseIcon = { Text("+") },
                                    decreaseIcon = { Text("-") },
                                ) {
                                    Text("StepperContent")
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive screen padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(screenPadding) > 0.dp)

        // Show Dialog -> window status bar suppressed, but screen padding is preserved
        composeTestRule.runOnUiThread { showDialog = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(screenPadding) > 0.dp)

        // Show Stepper while Dialog open -> still suppressed, padding collapses to 0.dp
        composeTestRule.runOnUiThread { showStepper = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, screenPadding)

        // Dismiss Stepper -> still suppressed by Dialog, but screen padding restored
        composeTestRule.runOnUiThread { showStepper = false }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(screenPadding) > 0.dp)

        // Dismiss Dialog -> status bar and padding restored
        composeTestRule.runOnUiThread { showDialog = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(screenPadding) > 0.dp)
    }

    @Test
    fun stepper_withCallerSuppressionModifier_doesNotDuplicateSuppression() {
        var scaffoldState: AppScaffoldState? = null
        var observedPadding: Dp? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current as? AppScaffoldState
                        ScreenScaffold(contentPadding = PaddingValues(0.dp)) { padding ->
                            observedPadding = padding.calculateTopPadding()
                            Stepper(
                                value = 1f,
                                onValueChange = {},
                                steps = 3,
                                increaseIcon = { Text("+") },
                                decreaseIcon = { Text("-") },
                                modifier = Modifier.suppressStatusBar(),
                            ) {
                                Text("StepperWithSuppression")
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, observedPadding)
    }

    @Test
    fun stepper_whenDisplayedInScaffold_preservesUnderlyingScreenScrollInfo() {
        var showStepper by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        if (showStepper) {
                            Stepper(
                                value = 2f,
                                onValueChange = {},
                                steps = 3,
                                increaseIcon = { Text("+") },
                                decreaseIcon = { Text("-") },
                            ) {
                                Text("StepperContent")
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial scrollInfoProvider is registered
        val state = checkNotNull(scaffoldState)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Show Stepper and verify suppression preserves underlying scrollInfoProvider
        composeTestRule.runOnUiThread { showStepper = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Hide Stepper and verify status bar restored with scrollInfoProvider preserved
        composeTestRule.runOnUiThread { showStepper = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun timePicker_whenDisplayedInScaffold_preservesUnderlyingScreenScrollInfo() {
        var showTimePicker by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        if (showTimePicker) {
                            TimePicker(initialTime = LocalTime.of(10, 30), onTimePicked = {})
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial scrollInfoProvider is registered
        val state = checkNotNull(scaffoldState)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Show TimePicker and verify suppression preserves underlying scrollInfoProvider
        composeTestRule.runOnUiThread { showTimePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Hide TimePicker and verify status bar restored with scrollInfoProvider intact
        composeTestRule.runOnUiThread { showTimePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun datePicker_whenDisplayedInScaffold_preservesUnderlyingScreenScrollInfo() {
        var showDatePicker by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        if (showDatePicker) {
                            DatePicker(initialDate = LocalDate.of(2026, 1, 1), onDatePicked = {})
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial scrollInfoProvider is registered
        val state = checkNotNull(scaffoldState)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Show DatePicker and verify suppression preserves underlying scrollInfoProvider
        composeTestRule.runOnUiThread { showDatePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Hide DatePicker and verify status bar restored with scrollInfoProvider intact
        composeTestRule.runOnUiThread { showDatePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun screenNavigation_switchingActiveScreen_updatesStatusBarAndScrollInfo() {
        var activeScreen by mutableStateOf("A")
        var scaffoldState: ScaffoldState? = null
        val scrollInfoA =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        val scrollInfoB =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 20f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    CompositionLocalProvider(LocalScreenIsActive provides (activeScreen == "A")) {
                        ScreenScaffold(scrollInfoProvider = scrollInfoA) {}
                    }
                    CompositionLocalProvider(LocalScreenIsActive provides (activeScreen == "B")) {
                        ScreenScaffold(
                            timeText = { TimeText() },
                            scrollInfoProvider = scrollInfoB,
                        ) {}
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Screen A is initially active with status bar enabled and scrollInfoA
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(scrollInfoA, state.screenContent.currentScrollInfoProvider.value)

        // Switch to Screen B and verify status bar disabled and scrollInfoB active
        composeTestRule.runOnUiThread { activeScreen = "B" }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(scrollInfoB, state.screenContent.currentScrollInfoProvider.value)

        // Switch back to Screen A and verify status bar enabled and scrollInfoA active
        composeTestRule.runOnUiThread { activeScreen = "A" }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(scrollInfoA, state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun screenScaffold_abruptDisposal_removesFromScreenAndStatusBarStacks() {
        var showScreen by mutableStateOf(true)
        var scaffoldState: ScaffoldState? = null
        val mockScrollInfo =
            object : ScrollInfoProvider {
                override val anchorItemOffset: Float = 10f
                override val isScrollAwayValid: Boolean = true
                override val isScrollInProgress: Boolean = false
                override val isScrollable: Boolean = true
                override val lastItemOffset: Float = 0f
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    if (showScreen) {
                        ScreenScaffold(
                            timeText = { TimeText() },
                            scrollInfoProvider = mockScrollInfo,
                        ) {}
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertSame(mockScrollInfo, state.screenContent.currentScrollInfoProvider.value)

        // Abruptly dispose the ScreenScaffold
        composeTestRule.runOnUiThread { showScreen = false }
        composeTestRule.waitForIdle()

        // Reverts to AppScaffold fallback
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertNull(state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun appScaffold_dynamicToggle_updatesInheritedScreens() {
        var doesAppScaffoldWantStatusBar by mutableStateOf(true)
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                val emptyTimeText: @Composable () -> Unit = {}
                AppScaffold(
                    timeText =
                        if (doesAppScaffoldWantStatusBar) AppScaffoldDefaults.timeText
                        else emptyTimeText
                ) {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold {}
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify inherited screen initially enables status bar
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)

        // Toggle AppScaffold timeText to empty and verify status bar is disabled
        composeTestRule.runOnUiThread { doesAppScaffoldWantStatusBar = false }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)

        // Restore AppScaffold default timeText and verify status bar is re-enabled
        composeTestRule.runOnUiThread { doesAppScaffoldWantStatusBar = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
    }

    @Test
    fun appScaffold_withNoScreenScaffolds_drivesStatusBarDirectly() {
        var scaffoldState: ScaffoldState? = null

        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold(timeText = {}) {
                    scaffoldState = LocalScaffoldState.current
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertNull(state.screenContent.currentScrollInfoProvider.value)
    }

    @Test
    fun suppressStatusBar_whenInScaffold_registersSuppressionScreen() {
        var suppress by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Box(
                                modifier =
                                    Modifier.fillMaxSize()
                                        .then(
                                            if (suppress) Modifier.suppressStatusBar() else Modifier
                                        )
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive top padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)

        // Apply Modifier.suppressStatusBar() and verify suppression and 0.dp padding
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)

        // Remove Modifier.suppressStatusBar() and verify status bar and padding restored
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)
    }

    @Test
    fun suppressStatusBar_onScreenScaffold_activelySuppresses() {
        var scaffoldState: ScaffoldState? = null
        var topPadding: Dp? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            modifier = Modifier.suppressStatusBar(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)
    }

    @Test
    fun suppressStatusBar_whenOutOfScaffold_hidesAndRestoresStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var suppress by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                Box(modifier = if (suppress) Modifier.suppressStatusBar() else Modifier)
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Apply Modifier.suppressStatusBar() outside scaffold and verify hide() called
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Remove Modifier.suppressStatusBar() and verify show() restores status bar
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun suppressStatusBar_whenScreenNotActive_doesNotMutateOrRestoreStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var suppress by mutableStateOf(true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
                LocalScreenIsActive provides false,
            ) {
                Box(modifier = if (suppress) Modifier.suppressStatusBar() else Modifier)
            }
        }
        composeTestRule.waitForIdle()

        // Verify inactive screen does not mutate status bar while suppressed
        Assert.assertEquals(0, testView.testController.hideCount)
        Assert.assertEquals(0, testView.testController.showCount)

        // Dispose without ever activating screen and verify no mutation or restore
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, testView.testController.hideCount)
        Assert.assertEquals(0, testView.testController.showCount)
    }

    @Test
    fun statusBarOrchestrator_whenNoMutationsApplied_restoreDoesNotMutateWindow() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        val orchestrator = StatusBarOrchestrator(testView)

        orchestrator.restoreInitialStatusBarState()

        Assert.assertEquals(0, testView.testController.showCount)
        Assert.assertEquals(0, testView.testController.hideCount)
    }

    @Test
    fun suppressStatusBar_onScreenScaffold_suppressesStatusBar() {
        var suppress by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            modifier = if (suppress) Modifier.suppressStatusBar() else Modifier,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive top padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)

        // Apply Modifier.suppressStatusBar() on ScreenScaffold and verify 0.dp padding
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)

        // Remove Modifier.suppressStatusBar() and verify status bar and padding restored
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)
    }

    @Test
    fun suppressStatusBar_onScreenScaffold_collapsesTopPaddingAndProvidesFalse() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null
        var inheritedShow: Boolean? = null
        val observedPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides testView,
                ) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            modifier = Modifier.suppressStatusBar(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { contentPadding ->
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().layout { measurable, constraints ->
                                        observedPaddings.add(contentPadding.calculateTopPadding())
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            placeable.place(0, 0)
                                        }
                                    }
                            )
                            inheritedShow = LocalStatusBarState.current?.showStatusBar?.value
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(false, inheritedShow)
        Assert.assertTrue("Observed at least one measure pass", observedPaddings.isNotEmpty())
        Assert.assertTrue(
            "ScreenScaffold with Modifier.suppressStatusBar() must maintain stable 0.dp status bar padding across all frames, but observed: $observedPaddings",
            observedPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun suppressStatusBar_onAppScaffold_suppressesStatusBarAndInheritedState() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null
        var innerInheritedShow: Boolean? = null
        val observedPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides testView,
                ) {
                    AppScaffold(modifier = Modifier.suppressStatusBar()) {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { contentPadding ->
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().layout { measurable, constraints ->
                                        observedPaddings.add(contentPadding.calculateTopPadding())
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            placeable.place(0, 0)
                                        }
                                    }
                            )
                            innerInheritedShow = LocalStatusBarState.current?.showStatusBar?.value
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(false, innerInheritedShow)
        Assert.assertTrue("Observed at least one measure pass", observedPaddings.isNotEmpty())
        Assert.assertTrue(
            "Inner ScreenScaffold inside AppScaffold(modifier = Modifier.suppressStatusBar()) must maintain stable 0.dp status bar padding across all frames, but observed: $observedPaddings",
            observedPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun suppressStatusBar_onHorizontalPagerScaffold_suppressesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null
        var innerInheritedShow: Boolean? = null
        val observedPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides testView,
                ) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        val pagerState = rememberPagerState(pageCount = { 2 })
                        HorizontalPagerScaffold(
                            pagerState = pagerState,
                            modifier = Modifier.suppressStatusBar(),
                        ) {
                            ScreenScaffold(
                                contentPadding =
                                    androidx.compose.foundation.layout.PaddingValues(0.dp)
                            ) { contentPadding ->
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().layout { measurable, constraints ->
                                            observedPaddings.add(
                                                contentPadding.calculateTopPadding()
                                            )
                                            val placeable = measurable.measure(constraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.place(0, 0)
                                            }
                                        }
                                )
                                innerInheritedShow =
                                    LocalStatusBarState.current?.showStatusBar?.value
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(false, innerInheritedShow)
        Assert.assertTrue("Observed at least one measure pass", observedPaddings.isNotEmpty())
        Assert.assertTrue(
            "Page inside HorizontalPagerScaffold(modifier = Modifier.suppressStatusBar()) must maintain stable 0.dp status bar padding across all frames, but observed: $observedPaddings",
            observedPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun suppressStatusBar_onVerticalPagerScaffold_suppressesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var scaffoldState: ScaffoldState? = null
        var innerInheritedShow: Boolean? = null
        val observedPaddings = mutableListOf<androidx.compose.ui.unit.Dp>()

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(
                    LocalStatusBarEnabledForTest provides true,
                    LocalView provides testView,
                ) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        val pagerState = rememberPagerState(pageCount = { 2 })
                        VerticalPagerScaffold(
                            pagerState = pagerState,
                            modifier = Modifier.suppressStatusBar(),
                        ) {
                            ScreenScaffold(
                                contentPadding =
                                    androidx.compose.foundation.layout.PaddingValues(0.dp)
                            ) { contentPadding ->
                                Box(
                                    modifier =
                                        Modifier.fillMaxSize().layout { measurable, constraints ->
                                            observedPaddings.add(
                                                contentPadding.calculateTopPadding()
                                            )
                                            val placeable = measurable.measure(constraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.place(0, 0)
                                            }
                                        }
                                )
                                innerInheritedShow =
                                    LocalStatusBarState.current?.showStatusBar?.value
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(false, innerInheritedShow)
        Assert.assertTrue("Observed at least one measure pass", observedPaddings.isNotEmpty())
        Assert.assertTrue(
            "Page inside VerticalPagerScaffold(modifier = Modifier.suppressStatusBar()) must maintain stable 0.dp status bar padding across all frames, but observed: $observedPaddings",
            observedPaddings.all { it == 0.dp },
        )
    }

    @Test
    fun timePicker_whenDisplayedInScaffold_suppressesStatusBar() {
        var showTimePicker by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            if (showTimePicker) {
                                TimePicker(initialTime = LocalTime.of(10, 30), onTimePicked = {})
                            } else {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive top padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)

        // Show TimePicker and verify suppression and 0.dp top padding
        composeTestRule.runOnUiThread { showTimePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)

        // Hide TimePicker and verify status bar and top padding are restored
        composeTestRule.runOnUiThread { showTimePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)
    }

    @Test
    fun timePicker_whenDisplayedOutOfScaffold_hardHidesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var showTimePicker by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                if (showTimePicker) {
                    TimePicker(initialTime = LocalTime.of(10, 30), onTimePicked = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Show TimePicker outside scaffold and verify hide() is called
        composeTestRule.runOnUiThread { showTimePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Hide TimePicker and verify show() restores status bar
        composeTestRule.runOnUiThread { showTimePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun datePicker_whenDisplayedInScaffold_suppressesStatusBar() {
        var showDatePicker by mutableStateOf(false)
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            if (showDatePicker) {
                                DatePicker(
                                    initialDate = LocalDate.of(2026, 1, 1),
                                    onDatePicked = {},
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial unsuppressed status bar and positive top padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)

        // Show DatePicker and verify suppression and 0.dp top padding
        composeTestRule.runOnUiThread { showDatePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)

        // Hide DatePicker and verify status bar and top padding are restored
        composeTestRule.runOnUiThread { showDatePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(topPadding) > 0.dp)
    }

    @Test
    fun datePicker_whenDisplayedOutOfScaffold_hardHidesStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var showDatePicker by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                if (showDatePicker) {
                    DatePicker(initialDate = LocalDate.of(2026, 1, 1), onDatePicked = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Show DatePicker outside scaffold and verify hide() is called
        composeTestRule.runOnUiThread { showDatePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Hide DatePicker and verify show() restores status bar
        composeTestRule.runOnUiThread { showDatePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun screenScaffold_standalone_whenSuppressed_hidesWindowStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var suppress by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                ScreenScaffold(
                    modifier = if (suppress) Modifier.suppressStatusBar() else Modifier,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Suppress standalone ScreenScaffold and verify hide() is called
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Unsuppress standalone ScreenScaffold and verify show() restores status bar
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun screenScaffold_standalone_withTimePicker_hidesWindowStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var showTimePicker by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                ScreenScaffold(contentPadding = PaddingValues(0.dp)) {
                    if (showTimePicker) {
                        TimePicker(initialTime = LocalTime.of(10, 30), onTimePicked = {})
                    } else {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unhidden
        Assert.assertEquals(0, testView.testController.hideCount)

        // Show TimePicker inside standalone ScreenScaffold and verify hide() is called
        composeTestRule.runOnUiThread { showTimePicker = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Hide TimePicker and verify show() restores status bar
        composeTestRule.runOnUiThread { showTimePicker = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun screenScaffold_withCustomTimeTextAndSuppression_silencesTimeTextAndCollapsesPadding() {
        var scaffoldState: ScaffoldState? = null
        var topPadding: androidx.compose.ui.unit.Dp? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        ScreenScaffold(
                            modifier = Modifier.suppressStatusBar(),
                            timeText = { Text("CustomScreenTimeText") },
                            contentPadding = PaddingValues(0.dp),
                        ) { padding ->
                            topPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val state = checkNotNull(scaffoldState)
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, topPadding)
        composeTestRule.onNodeWithText("CustomScreenTimeText").assertDoesNotExist()
    }

    @Test
    fun screenScaffold_directSuppressStatusBar_compositionBeforeLayoutObservesInitialInset() {
        var frame0ShowStatusBar: Boolean? = null
        var finalTopPadding: androidx.compose.ui.unit.Dp? = null
        var finalShowStatusBar: Boolean? = null
        var compositionCount = 0

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        ScreenScaffold(
                            modifier = Modifier.suppressStatusBar(),
                            contentPadding = PaddingValues(0.dp),
                        ) { padding ->
                            compositionCount++
                            if (frame0ShowStatusBar == null) {
                                frame0ShowStatusBar =
                                    LocalStatusBarState.current?.showStatusBar?.value
                            }
                            finalTopPadding = padding.calculateTopPadding()
                            finalShowStatusBar = LocalStatusBarState.current?.showStatusBar?.value
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Before layout pass, composition observes initial unsuppressed insets
        // because Modifier.Node attachment occurs during the layout phase.
        Assert.assertEquals(
            "Initial composition before layout pass observes unsuppressed showStatusBar = true",
            true,
            frame0ShowStatusBar,
        )
        // After layout pass attaches the suppression node, it recomposes and settles to suppressed.
        Assert.assertEquals(
            "Expected recomposition once suppression node attaches during layout",
            2,
            compositionCount,
        )
        Assert.assertEquals(
            "Final settled showStatusBar is false",
            false,
            finalShowStatusBar,
        )
        Assert.assertEquals(
            "Final settled top padding collapses to 0.dp",
            0.dp,
            finalTopPadding,
        )
    }

    @Test
    fun screenScaffold_dynamicRebindingOfLocalStatusBarState_updatesDerivedState() {
        val falseState =
            StatusBarState(
                timeText = mutableStateOf(null),
                unsuppressedStatusBarMode = mutableStateOf(StatusBarMode.Disabled),
                isSupported = mutableStateOf(true),
                parentStatusBarState = mutableStateOf(null),
            )
        val trueState =
            StatusBarState(
                timeText = mutableStateOf(null),
                unsuppressedStatusBarMode = mutableStateOf(StatusBarMode.Enabled),
                isSupported = mutableStateOf(true),
                parentStatusBarState = mutableStateOf(null),
            )
        var parentStateInstance by mutableStateOf<StatusBarState?>(falseState)
        var observedShowStatusBar: Boolean? = null
        var observedTopPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    CompositionLocalProvider(LocalStatusBarState provides parentStateInstance) {
                        ScreenScaffold(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) { padding ->
                            observedShowStatusBar =
                                LocalStatusBarState.current?.showStatusBar?.value
                            observedTopPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial binding to falseState disables status bar and collapses padding
        Assert.assertEquals(false, observedShowStatusBar)
        Assert.assertEquals(0.dp, observedTopPadding)

        // Rebind to trueState and verify status bar enabled and top padding expands
        parentStateInstance = trueState
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "ScreenScaffold should reflect the newly provided LocalStatusBarState instance",
            true,
            observedShowStatusBar,
        )
        Assert.assertTrue(
            "ScreenScaffold top padding should expand when status bar is enabled",
            checkNotNull(observedTopPadding) > 0.dp,
        )

        // Rebind back to falseState and verify status bar disabled and 0.dp padding
        parentStateInstance = falseState
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "ScreenScaffold should react when rebound back to falseState",
            false,
            observedShowStatusBar,
        )
        Assert.assertEquals(0.dp, observedTopPadding)
    }

    @Test
    fun screenScaffold_directSuppressStatusBar_toggleFromTrueToFalse_unsuppressesStatusBar() {
        var enabled by mutableStateOf(true)
        var observedTopPadding: androidx.compose.ui.unit.Dp? = null
        var observedShowStatusBar: Boolean? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        ScreenScaffold(
                            modifier = if (enabled) Modifier.suppressStatusBar() else Modifier,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            observedTopPadding = padding.calculateTopPadding()
                            observedShowStatusBar =
                                LocalStatusBarState.current?.showStatusBar?.value
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial suppressed state (enabled = true)
        Assert.assertEquals(false, observedShowStatusBar)
        Assert.assertEquals(0.dp, observedTopPadding)

        // Toggle to false -> unsuppresses and expands top padding
        enabled = false
        composeTestRule.waitForIdle()
        Assert.assertEquals(true, observedShowStatusBar)
        Assert.assertTrue(
            "Top padding must expand when unsuppressed",
            checkNotNull(observedTopPadding) > 0.dp,
        )

        // Toggle back to true -> re-suppresses and collapses top padding
        enabled = true
        composeTestRule.waitForIdle()
        Assert.assertEquals(false, observedShowStatusBar)
        Assert.assertEquals(0.dp, observedTopPadding)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_reattachedToNewWindow_restoresPreviousAndAppliesToNew() {
        val window1 = createAttachedTestView()
        val window2 = createAttachedTestView()
        val childView =
            createAttachedTestView().apply {
                mockRootView = window1
                controllerProvider = { window1.testController }
            }
        val orchestrator = StatusBarOrchestrator(childView, restoreBaselineOnDetach = true)
        orchestrator.hide()

        childView.mockRootView = window2
        childView.controllerProvider = { window2.testController }
        childView.simulateAttach()

        Assert.assertEquals(1, window1.testController.showCount)
        Assert.assertEquals(1, window2.testController.hideCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_restoreAfterReattach_restoresNewWindowAndClearsListener() {
        val window1 = createAttachedTestView()
        val window2 = createAttachedTestView()
        val childView =
            createAttachedTestView().apply {
                mockRootView = window1
                controllerProvider = { window1.testController }
            }
        val orchestrator = StatusBarOrchestrator(childView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        childView.mockRootView = window2
        childView.controllerProvider = { window2.testController }
        childView.simulateAttach()

        orchestrator.restoreInitialStatusBarState()

        Assert.assertEquals(1, window2.testController.showCount)
        Assert.assertEquals(0, childView.attachListenerCount)
    }

    @Test
    fun screenScaffold_contentPadding_implementsStructuralEqualityAndToString() {
        var observedPaddingValues: androidx.compose.foundation.layout.PaddingValues? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    ScreenScaffold(
                        contentPadding =
                            androidx.compose.foundation.layout.PaddingValues(
                                start = 10.dp,
                                top = 5.dp,
                                end = 15.dp,
                                bottom = 20.dp,
                            )
                    ) { padding ->
                        observedPaddingValues = padding
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val padding = checkNotNull(observedPaddingValues)
        // Verifies equality with itself
        Assert.assertEquals(padding, padding)
        Assert.assertEquals(padding.hashCode(), padding.hashCode())
        // Verifies it is not equal to a standard PaddingValues instance
        val standardPadding =
            androidx.compose.foundation.layout.PaddingValues(
                start = 10.dp,
                top = padding.calculateTopPadding(),
                end = 15.dp,
                bottom = 20.dp,
            )
        Assert.assertNotEquals(padding, standardPadding)
        Assert.assertEquals(
            10.dp,
            padding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
        )
        Assert.assertEquals(
            15.dp,
            padding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
        )
        Assert.assertEquals(
            20.dp,
            padding.calculateBottomPadding(),
        )
        val str = padding.toString()
        Assert.assertTrue(
            "toString should start with ScreenScaffoldPaddingValues",
            str.startsWith("ScreenScaffoldPaddingValues("),
        )
        Assert.assertTrue("toString should contain contentPadding", str.contains("contentPadding="))
        Assert.assertTrue("toString should contain safeInsets", str.contains("safeInsets="))
        Assert.assertTrue("toString should contain density", str.contains("density="))
        Assert.assertTrue(
            "toString should contain showStatusBarState",
            str.contains("showStatusBarState="),
        )
    }

    @Test
    fun horizontalPagerScaffold_standalone_whenSuppressed_hidesWindowStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var suppress by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                val pagerState = rememberPagerState(pageCount = { 2 })
                HorizontalPagerScaffold(
                    pagerState = pagerState,
                    modifier = if (suppress) Modifier.suppressStatusBar() else Modifier,
                ) {
                    Box(modifier = Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitForIdle()

        // Prior to suppression, verify physical status bar is unmutated
        Assert.assertEquals(0, testView.testController.hideCount)

        // Suppress standalone HorizontalPagerScaffold; coordinates directly with
        // WindowStatusBarOrchestrator to hide status bar without AppScaffold
        composeTestRule.runOnUiThread { suppress = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Unsuppress and verify initial window status bar visibility is restored
        composeTestRule.runOnUiThread { suppress = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun suppressStatusBar_multipleConcurrentStandaloneNodes_refCountsAndPreservesBaseline() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        var suppressFirst by mutableStateOf(false)
        var suppressSecond by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = if (suppressFirst) Modifier.suppressStatusBar() else Modifier)
                    Box(modifier = if (suppressSecond) Modifier.suppressStatusBar() else Modifier)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify status bar is initially unmutated
        Assert.assertEquals(0, testView.testController.hideCount)
        Assert.assertEquals(0, testView.testController.showCount)

        // First standalone node requests suppression -> hides window status bar
        composeTestRule.runOnUiThread { suppressFirst = true }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.hideCount > 0)

        // Second standalone node requests suppression concurrently; ref-counted on
        // shared View without baseline corruption
        composeTestRule.runOnUiThread { suppressSecond = true }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, testView.testController.showCount)

        // Dismiss first node -> not restored yet while second node holds suppression
        composeTestRule.runOnUiThread { suppressFirst = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, testView.testController.showCount)

        // Dismiss second node -> all callers released, restores initial baseline
        composeTestRule.runOnUiThread { suppressSecond = false }
        composeTestRule.waitForIdle()
        Assert.assertTrue(testView.testController.showCount > 0)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_doesNotLeakViewReference() {
        val weakView = createWeakViewAndRegisterDetachObservingOrchestrator()

        // Trigger garbage collection
        var gcAttempts = 0
        while (weakView.get() != null && gcAttempts < 10) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            android.os.SystemClock.sleep(50)
            gcAttempts++
        }

        Assert.assertNull(
            "View registered with detach-observing StatusBarOrchestrator must be garbage " +
                "collectable when external strong references are cleared (no cyclic " +
                "value-to-key leak)",
            weakView.get(),
        )
    }

    private fun createWeakViewAndRegisterDetachObservingOrchestrator():
        java.lang.ref.WeakReference<View> {
        val testView = createAttachedTestView()
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        Assert.assertEquals(1, testView.attachListenerCount)
        return java.lang.ref.WeakReference(testView)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_viewDetachedFromWindow_restoresAndClearsLifecycleObserver() {
        val testView = createAttachedTestView()
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        testView.setViewTreeLifecycleOwner(lifecycleOwner)
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        check(lifecycleOwner.registry.observerCount == 1)

        testView.simulateDetach()

        Assert.assertEquals(1, testView.attachListenerCount)
        Assert.assertEquals(0, lifecycleOwner.registry.observerCount)
        Assert.assertEquals(1, testView.testController.showCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_detachBeforeReady_clearsLayoutListener() {
        val testView =
            TestView(InstrumentationRegistry.getInstrumentation().targetContext).apply {
                mockIsAttachedToWindow = true
            }
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        check(testView.layoutListenerCount == 1)

        testView.simulateDetach()

        Assert.assertEquals(0, testView.layoutListenerCount)
        Assert.assertEquals(1, testView.attachListenerCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_restoreAfterDetach_clearsAttachListenerWithoutRestoringAgain() {
        val testView = createAttachedTestView()
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        testView.simulateDetach()

        orchestrator.restoreInitialStatusBarState()

        Assert.assertEquals(0, testView.attachListenerCount)
        Assert.assertEquals(1, testView.testController.showCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_reattachAfterDetach_rebindsLifecycleObserver() {
        val testView = createAttachedTestView()
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.update(visible = false, lifecycle = lifecycleOwner.lifecycle)
        testView.simulateDetach()
        check(lifecycleOwner.registry.observerCount == 0)

        testView.simulateAttach()

        Assert.assertEquals(1, lifecycleOwner.registry.observerCount)
        Assert.assertEquals(2, testView.testController.hideCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_reattachAfterViewTreeLifecycleDestroyed_remainsActive() {
        val testView = createAttachedTestView()
        val sibling = StatusBarOrchestrator(testView)
        sibling.show()
        val oldLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        testView.setViewTreeLifecycleOwner(oldLifecycle)
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.hide()
        testView.mockIsAttachedToWindow = false
        testView.mockRootWindowInsets = null
        testView.simulateDetach()
        oldLifecycle.registry.currentState = Lifecycle.State.DESTROYED
        testView.setViewTreeLifecycleOwner(null)
        testView.mockIsAttachedToWindow = true
        testView.testController.hideCount = 0

        testView.simulateAttach()

        Assert.assertEquals(1, testView.testController.hideCount)
    }

    @Test
    fun statusBarOrchestrator_restoreBaselineOnDetach_reattachWithDestroyedExplicitLifecycle_remainsInactive() {
        val testView = createAttachedTestView()
        val sibling = StatusBarOrchestrator(testView)
        sibling.show()
        val explicitLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val orchestrator = StatusBarOrchestrator(testView, restoreBaselineOnDetach = true)
        orchestrator.update(visible = false, lifecycle = explicitLifecycle.lifecycle)
        explicitLifecycle.registry.currentState = Lifecycle.State.DESTROYED
        testView.simulateDetach()
        testView.testController.hideCount = 0

        testView.simulateAttach()

        Assert.assertEquals(0, testView.testController.hideCount)
    }

    @Test
    fun suppressStatusBar_viewDetachedAndReattached_reappliesSuppressionAutomatically() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val testView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides testView,
            ) {
                Box(modifier = Modifier.suppressStatusBar())
            }
        }
        composeTestRule.waitForIdle()

        // Verify initial suppression is active
        Assert.assertTrue(testView.testController.hideCount > 0)
        val initialHideCount = testView.testController.hideCount

        // Simulate view detachment -> window baseline is restored while detached
        composeTestRule.runOnUiThread { testView.simulateDetach() }
        Assert.assertTrue(testView.testController.showCount > 0)

        // Simulate view re-attachment -> suppression is automatically re-applied
        // without requiring artificial Compose state mutations
        composeTestRule.runOnUiThread {
            testView.simulateAttach()
            testView.simulateLayout()
        }
        // Verify suppression was successfully re-applied on the re-attached window
        Assert.assertTrue(testView.testController.hideCount > initialHideCount)
    }

    @Test
    fun screenScaffold_transitionFromDisabledToInherit_doesNotRenderComposeTimeText() {
        var screenTimeText by mutableStateOf<(@Composable () -> Unit)?>({ Text("ScreenDisabled") })
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = screenTimeText) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)
        // On screenTimeText != null, status bar is disabled for the screen, local screen timeText
        // is shown
        Assert.assertFalse(state.screenContent.shouldAppWindowShowStatusBar.value)
        composeTestRule.onNodeWithText("ScreenDisabled").assertIsDisplayed()

        // Transition to Inherit (timeText = null)
        composeTestRule.runOnUiThread { screenTimeText = null }
        composeTestRule.waitForIdle()

        // GSB is re-enabled for this screen
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
        // ScreenDisabled is gone
        composeTestRule.onNodeWithText("ScreenDisabled").assertDoesNotExist()
    }

    @Test
    fun screenScaffold_transitionFromEmptyToInherit_doesNotRenderComposeTimeText() {
        var screenTimeText by mutableStateOf<(@Composable () -> Unit)?>({})
        var scaffoldState: ScaffoldState? = null
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                AppScaffold {
                    scaffoldState = LocalScaffoldState.current
                    ScreenScaffold(timeText = screenTimeText) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val state = checkNotNull(scaffoldState)
        // Empty lambda ({}) disables status bar, but renders no visible content
        Assert.assertFalse(state.screenContent.shouldAppWindowShowStatusBar.value)

        // Transition to Inherit (timeText = null)
        composeTestRule.runOnUiThread { screenTimeText = null }
        composeTestRule.waitForIdle()

        // GSB is re-enabled for this screen
        Assert.assertTrue(state.screenContent.shouldAppWindowShowStatusBar.value)
    }

    @Test
    fun pagerWithSuppression_swipingBetweenPages_maintainsSuppressionOnPage2() {
        var scaffoldState: ScaffoldState? = null
        var currentPage by mutableIntStateOf(0)
        var page1Padding: androidx.compose.ui.unit.Dp? = null
        var page2Padding: androidx.compose.ui.unit.Dp? = null
        var page3Padding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        scaffoldState = LocalScaffoldState.current
                        val pagerState = rememberPagerState(pageCount = { 3 })
                        LaunchedEffect(currentPage) { pagerState.scrollToPage(currentPage) }
                        HorizontalPagerScaffold(pagerState = pagerState) {
                            HorizontalPager(state = pagerState) { page ->
                                AnimatedPage(pageIndex = page, pagerState = pagerState) {
                                    when (page) {
                                        0 ->
                                            ScreenScaffold(
                                                contentPadding =
                                                    androidx.compose.foundation.layout
                                                        .PaddingValues(0.dp)
                                            ) { padding ->
                                                page1Padding = padding.calculateTopPadding()
                                                Box(Modifier.fillMaxSize())
                                            }
                                        1 ->
                                            ScreenScaffold(
                                                contentPadding =
                                                    androidx.compose.foundation.layout
                                                        .PaddingValues(0.dp)
                                            ) { padding ->
                                                page2Padding = padding.calculateTopPadding()
                                                Stepper(
                                                    value = 2f,
                                                    onValueChange = {},
                                                    steps = 3,
                                                    increaseIcon = { Text("+") },
                                                    decreaseIcon = { Text("-") },
                                                ) {
                                                    Box(Modifier.fillMaxSize())
                                                }
                                            }
                                        else ->
                                            ScreenScaffold(
                                                contentPadding =
                                                    androidx.compose.foundation.layout
                                                        .PaddingValues(0.dp)
                                            ) { padding ->
                                                page3Padding = padding.calculateTopPadding()
                                                Box(Modifier.fillMaxSize())
                                            }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Page 1 initially shows status bar with positive padding
        val state = checkNotNull(scaffoldState)
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(page1Padding) > 0.dp)

        // Swipe to Page 2 (Stepper) and verify status bar suppressed and 0.dp padding
        composeTestRule.runOnIdle { currentPage = 1 }
        composeTestRule.waitForIdle()
        Assert.assertFalse(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertEquals(0.dp, page2Padding)

        // Swipe to Page 3 and verify status bar restored with positive padding
        composeTestRule.runOnIdle { currentPage = 2 }
        composeTestRule.waitForIdle()
        Assert.assertTrue(state.screenContent.shouldActiveWindowShowStatusBar.value)
        Assert.assertTrue(checkNotNull(page3Padding) > 0.dp)

        // Swipe back to Page 2 and verify status bar suppression is maintained
        composeTestRule.runOnIdle { currentPage = 1 }
        composeTestRule.waitForIdle()
        Assert.assertFalse(
            "Page 2 should suppress status bar after swiping back from Page 3",
            state.screenContent.shouldActiveWindowShowStatusBar.value,
        )
        Assert.assertEquals(0.dp, page2Padding)
    }

    @Test
    fun appScaffold_withSuppression_silencesInnerScreenScaffoldCustomTimeText() {
        val testTag = "inner_screen_time_text"
        var observedPadding: androidx.compose.ui.unit.Dp? = null
        var isSuppressedObserved: Boolean? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold(modifier = Modifier.suppressStatusBar()) {
                        ScreenScaffold(
                            timeText = { TimeText(modifier = Modifier.testTag(testTag)) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            observedPadding = padding.calculateTopPadding()
                            isSuppressedObserved = LocalStatusBarState.current?.isSuppressed?.value
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Time text composable should be completely silenced
        composeTestRule.onNodeWithTag(testTag).assertDoesNotExist()
        // Inner screen inherits suppression: isSuppressed is true, and top padding collapses to
        // 0.dp
        Assert.assertEquals(true, isSuppressedObserved)
        Assert.assertEquals(0.dp, observedPadding)
    }

    @Test
    fun pagerScaffold_withSuppression_silencesInnerScreenScaffoldCustomTimeText() {
        val testTag = "pager_page_time_text"
        var observedPadding: androidx.compose.ui.unit.Dp? = null
        var isSuppressedObserved: Boolean? = null

        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold {
                        val pagerState = rememberPagerState(pageCount = { 1 })
                        HorizontalPagerScaffold(
                            pagerState = pagerState,
                            modifier = Modifier.suppressStatusBar(),
                        ) {
                            ScreenScaffold(
                                timeText = { TimeText(modifier = Modifier.testTag(testTag)) },
                                contentPadding =
                                    androidx.compose.foundation.layout.PaddingValues(0.dp),
                            ) { padding ->
                                observedPadding = padding.calculateTopPadding()
                                isSuppressedObserved =
                                    LocalStatusBarState.current?.isSuppressed?.value
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Time text composable should be silenced by pager suppression
        composeTestRule.onNodeWithTag(testTag).assertDoesNotExist()
        Assert.assertEquals(true, isSuppressedObserved)
        Assert.assertEquals(0.dp, observedPadding)
    }

    @Test
    fun appScaffold_withSuppressionDynamicToggle_restoresInnerScreenScaffoldCustomTimeText() {
        val testTag = "inner_screen_time_text"
        var isSuppressed by mutableStateOf(true)
        var observedPadding: androidx.compose.ui.unit.Dp? = null
        composeTestRule.setContent {
            WithMockStatusBarInsets {
                CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                    AppScaffold(
                        modifier = if (isSuppressed) Modifier.suppressStatusBar() else Modifier
                    ) {
                        ScreenScaffold(
                            timeText = { TimeText(modifier = Modifier.testTag(testTag)) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { padding ->
                            observedPadding = padding.calculateTopPadding()
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially suppressed -> timeText does not exist and padding collapses to 0.dp
        composeTestRule.onNodeWithTag(testTag).assertDoesNotExist()
        Assert.assertEquals(0.dp, observedPadding)

        // Toggle suppression off -> custom timeText is restored
        isSuppressed = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(testTag).assertIsDisplayed()
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_replacedDuringScrollAway_preservesBaselineAndShowsStatusBar() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        val hiddenInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), false).build()
        val fragmentView1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        val fragmentView2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        val fragmentView3 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        var activeScreen by mutableIntStateOf(1)
        val scrollInProgress = mutableStateOf(false)
        val mockScrollInfo = TestScrollInfoProvider(scrollInProgress)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                when (activeScreen) {
                    1 ->
                        CompositionLocalProvider(LocalView provides fragmentView1) {
                            AppScaffold {
                                ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                                    Box(modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    2 ->
                        CompositionLocalProvider(LocalView provides fragmentView2) {
                            AppScaffold {
                                ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                            }
                        }
                    3 ->
                        CompositionLocalProvider(LocalView provides fragmentView3) {
                            AppScaffold {
                                ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                            }
                        }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Screen 1 initially shows status bar on the shared window
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Screen 1 (e.g. Folder List) scrolls down -> status bar hides on shared window
        composeTestRule.runOnUiThread {
            scrollInProgress.value = true
            fragmentView1.mockRootWindowInsets = hiddenInsets
            fragmentView2.mockRootWindowInsets = hiddenInsets
            fragmentView3.mockRootWindowInsets = hiddenInsets
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Navigate to Screen 2 (e.g. Sent folder) while hidden from scroll; Screen 2
        // must NOT mistake Screen 1's scroll-away hide for the window's initial baseline
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { activeScreen = 2 }
        composeTestRule.waitForIdle()
        Assert.assertTrue(
            "Screen 2 should show the status bar",
            decorView.testController.showCount > 0,
        )
        Assert.assertEquals(
            "Screen 2 must not hide the status bar",
            0,
            decorView.testController.hideCount,
        )

        // Navigate to Screen 3 (e.g. Primary folder); disposing Screen 2 must NOT
        // restore a poisoned false baseline and hide the status bar
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { activeScreen = 3 }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Disposing Screen 2 when navigating to Screen 3 must not hide the status bar",
            0,
            decorView.testController.hideCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_stackedDuringScrollAwayAndPopped_keepsStatusBarVisible() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        val hiddenInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), false).build()
        val primaryFragmentView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        val detailFragmentView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        var showDetailFragment by mutableStateOf(false)
        val scrollInProgress = mutableStateOf(false)
        val mockScrollInfo = TestScrollInfoProvider(scrollInProgress)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                // Underlying Fragment 1 (e.g. Primary inbox) remains in composition
                CompositionLocalProvider(LocalView provides primaryFragmentView) {
                    AppScaffold {
                        ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                            Box(modifier = Modifier.fillMaxSize())
                        }
                    }
                }

                // Stacked Fragment 2 (e.g. Conversation view) added via FragmentTransaction.add()
                if (showDetailFragment) {
                    CompositionLocalProvider(LocalView provides detailFragmentView) {
                        AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify Primary screen initially shows status bar
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Scroll down on Primary screen -> status bar is hidden
        composeTestRule.runOnUiThread {
            scrollInProgress.value = true
            primaryFragmentView.mockRootWindowInsets = hiddenInsets
            detailFragmentView.mockRootWindowInsets = hiddenInsets
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Stop scrolling and stack Detail Fragment while hidden -> shows status bar
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            scrollInProgress.value = false
            showDetailFragment = true
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Detail fragment should show the status bar on the shared window",
            1,
            decorView.testController.showCount,
        )
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Advance clock past IDLE_DELAY (2000ms) so Primary returns to ScreenStage.Idle,
        // then pop Detail Fragment and verify status bar stays visible
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeBy(3000)
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        // Pop Detail Fragment (navigate back to Primary) -> status bar must stay visible!
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { showDetailFragment = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Popping Detail fragment back to Primary must NOT hide the status bar",
            0,
            decorView.testController.hideCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_backgroundIdleDoesNotOverrideForegroundSuppression() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        var showSuppressedOverlayScaffold by mutableStateOf(false)
        val scrollInProgress = mutableStateOf(false)
        val mockScrollInfo = TestScrollInfoProvider(scrollInProgress)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                AppScaffold {
                    ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
                if (showSuppressedOverlayScaffold) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify background scaffold initially shows status bar
        Assert.assertEquals(1, decorView.testController.showCount)

        // Background scaffold starts scrolling -> hides status bar
        composeTestRule.runOnUiThread { scrollInProgress.value = true }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Stop scrolling, open suppressed foreground AppScaffold (timeText = {}), and
        // verify background IDLE_DELAY (2000ms) does not override foreground suppression
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            scrollInProgress.value = false
            showSuppressedOverlayScaffold = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.mainClock.advanceTimeBy(3000)
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Background AppScaffold idle timeout must not override foreground AppScaffold hide",
            0,
            decorView.testController.showCount,
        )

        // Dismiss foreground suppressed AppScaffold -> background show() applied
        composeTestRule.runOnUiThread { showSuppressedOverlayScaffold = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Dismissing foreground suppressed AppScaffold should restore background AppScaffold show state",
            1,
            decorView.testController.showCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_localScreenIsActiveTogglesPrecedence() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        val sharedLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        decorView.setViewTreeLifecycleOwner(sharedLifecycle)
        var activeScaffold by mutableIntStateOf(1)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
                LocalLifecycleOwner provides sharedLifecycle,
            ) {
                CompositionLocalProvider(LocalScreenIsActive provides (activeScaffold == 1)) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(LocalScreenIsActive provides (activeScaffold == 2)) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify active AppScaffold 1 initially shows status bar
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Switch active screen to AppScaffold 2 (disables status bar)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { activeScaffold = 2 }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Switch active screen back to AppScaffold 1 (enables status bar)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { activeScaffold = 1 }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Pause shared Activity lifecycle while AppScaffold 2 has
        // LocalScreenIsActive = false; must NOT fall back to AppScaffold 2 and hide status bar
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.STARTED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Pausing lifecycle must still respect LocalScreenIsActive and keep AppScaffold 1 winning",
            0,
            decorView.testController.hideCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_startedFragmentDoesNotOverrideResumedFragment() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        val fragment1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        // Offscreen ViewPager2 fragment is composed in STARTED state after the RESUMED fragment
        val fragment2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        val fragmentView1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment1Lifecycle)
            }
        val fragmentView2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment2Lifecycle)
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                CompositionLocalProvider(
                    LocalView provides fragmentView1,
                    LocalLifecycleOwner provides fragment1Lifecycle,
                ) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(
                    LocalView provides fragmentView2,
                    LocalLifecycleOwner provides fragment2Lifecycle,
                ) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify RESUMED Fragment 1 stays in control over STARTED Fragment 2
        // Even though Fragment 2 (disabled status bar) was composed last, Fragment 1 is RESUMED
        // while Fragment 2 is only STARTED, so Fragment 1 must stay in control.
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Swipe to Fragment 2 (Fragment 1 -> STARTED, Fragment 2 -> RESUMED)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragment1Lifecycle.registry.currentState = Lifecycle.State.STARTED
            fragment2Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)
        Assert.assertEquals(0, decorView.testController.showCount)

        // Swipe back to Fragment 1 (Fragment 2 -> STARTED, Fragment 1 -> RESUMED)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragment2Lifecycle.registry.currentState = Lifecycle.State.STARTED
            fragment1Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)
    }

    @Test
    fun appScaffold_localScreenIsActiveStartsFalseBeforeAttach_retriesWhenActiveAndInsetsArrive() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        // Start unattached with no insets
        val composeView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = false
                mockRootView = this
                mockRootWindowInsets = null
                controllerProvider = { null }
            }
        var isActive by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides composeView,
                LocalScreenIsActive provides isActive,
            ) {
                AppScaffold(timeText = {}) {
                    ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Screen becomes active before view is attached/laid out with insets
        composeTestRule.runOnUiThread { isActive = true }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Attach and lay out view with insets -> hide() retries and succeeds
        composeTestRule.runOnUiThread {
            composeView.mockIsAttachedToWindow = true
            composeView.mockRootView = decorView
            composeView.mockRootWindowInsets = visibleInsets
            composeView.controllerProvider = { decorView.testController }
            composeView.simulateAttach()
            composeView.simulateLayout()
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)
    }

    @Test
    fun appScaffold_singleScaffoldLocalScreenIsActiveBrieflyFlipsFalse_doesNotFlashInitialState() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        var isActive by mutableStateOf(true)
        var inComposition by mutableStateOf(true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
                LocalScreenIsActive provides isActive,
            ) {
                if (inComposition) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify single AppScaffold initially hides status bar
        Assert.assertEquals(1, decorView.testController.hideCount)
        Assert.assertEquals(0, decorView.testController.showCount)

        // Flip LocalScreenIsActive to false while sole scaffold -> must NOT flash
        // WindowInsetsController back to initial visible state
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread { isActive = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Single AppScaffold briefly becoming inactive must not flash status bar back to initial state",
            0,
            decorView.testController.showCount,
        )

        // Flip LocalScreenIsActive back to true -> no redundant show() or hide()
        composeTestRule.runOnUiThread { isActive = true }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Remove AppScaffold from composition -> restores initial visible state
        composeTestRule.runOnUiThread { inComposition = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_viewDetachedBeforeDispose_stillHandsOffAndRestoresBaseline() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        val fragmentView1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        val fragmentView2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
            }
        var showFragment1 by mutableStateOf(true)
        var showFragment2 by mutableStateOf(true)
        val scrollInProgress = mutableStateOf(false)
        val mockScrollInfo = TestScrollInfoProvider(scrollInProgress)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                if (showFragment1) {
                    CompositionLocalProvider(LocalView provides fragmentView1) {
                        AppScaffold {
                            ScreenScaffold(scrollInfoProvider = mockScrollInfo) {
                                Box(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                if (showFragment2) {
                    CompositionLocalProvider(LocalView provides fragmentView2) {
                        AppScaffold(timeText = {}) {
                            ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify top Fragment 2 initially hides status bar
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Detach Fragment 2's ComposeView from DecorView before DisposableEffect
        // onDispose -> still unregisters and hands off to Fragment 1 (show)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragmentView2.mockIsAttachedToWindow = false
            fragmentView2.mockRootView = fragmentView2
            fragmentView2.mockRootWindowInsets = null
            fragmentView2.controllerProvider = { null }
            fragmentView2.simulateDetach()
            showFragment2 = false
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Detached Fragment 2 must still unregister and hand off to Fragment 1 (show)",
            1,
            decorView.testController.showCount,
        )

        // Fragment 1 hides status bar via scroll-away
        composeTestRule.runOnUiThread { scrollInProgress.value = true }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Detach and remove Fragment 1 -> restores window's initial visible baseline
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragmentView1.mockIsAttachedToWindow = false
            fragmentView1.mockRootView = fragmentView1
            fragmentView1.mockRootWindowInsets = null
            fragmentView1.controllerProvider = { null }
            fragmentView1.simulateDetach()
            showFragment1 = false
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Detached last Fragment must still restore the window's initial visible baseline",
            1,
            decorView.testController.showCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_sharedLifecyclePauseAndResume_doesNotFlicker() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        // Start in STARTED (e.g. Activity during onStart() before onResume())
        val sharedLifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        val view1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(sharedLifecycle)
            }
        val view2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(sharedLifecycle)
            }
        var showOverlay by mutableStateOf(true)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalLifecycleOwner provides sharedLifecycle,
            ) {
                // Background scaffold wants status bar shown
                CompositionLocalProvider(LocalView provides view1) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                // Foreground overlay scaffold wants status bar hidden
                if (showOverlay) {
                    CompositionLocalProvider(LocalView provides view2) {
                        AppScaffold(timeText = {}) {
                            ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Registered while both are STARTED; after view1's initial show(), foreground
        // overlay scaffold (view2) wins by hiding the status bar
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Resume shared lifecycle (STARTED -> RESUMED); background view1 must not flicker
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Resuming shared lifecycle must not flicker show() from background scaffold",
            0,
            decorView.testController.showCount,
        )
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Pause shared lifecycle (RESUMED -> STARTED); background view1 must not flicker
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.STARTED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Pausing shared lifecycle must not flicker show() from background scaffold",
            0,
            decorView.testController.showCount,
        )
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Re-resume shared lifecycle (STARTED -> RESUMED); must not flicker
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Re-resuming shared lifecycle must not flicker show() from background scaffold",
            0,
            decorView.testController.showCount,
        )
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Dismiss overlay while RESUMED -> background scaffold (view1) shows status bar
        composeTestRule.runOnUiThread { showOverlay = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)

        // Pause to STARTED, re-add overlay, and resume -> overlay (view2) retains
        // foreground precedence over background (view1)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.STARTED
            showOverlay = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            sharedLifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Foreground overlay added while shared lifecycle was paused must win once resumed",
            1,
            decorView.testController.hideCount,
        )
        Assert.assertEquals(0, decorView.testController.showCount)
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_handoffToHandleThatDidNotMutate_restoresBaselineWhenLastLeaves() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        var showScaffold1 by mutableStateOf(true)
        var showScaffold2 by mutableStateOf(true)
        var scaffold2Active by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                if (showScaffold1) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
                if (showScaffold2) {
                    CompositionLocalProvider(LocalScreenIsActive provides scaffold2Active) {
                        AppScaffold(timeText = {}) {
                            ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Scaffold 1 mutates window to hidden while Scaffold 2 is registered inactive
        Assert.assertEquals(1, decorView.testController.hideCount)
        Assert.assertEquals(0, decorView.testController.showCount)

        // Scaffold 1 leaves and hands off to Scaffold 2 (also wants hidden, no new call)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            scaffold2Active = true
            showScaffold1 = false
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(0, decorView.testController.showCount)

        // Scaffold 2 leaves as last handle -> restores initial visible baseline even
        // though Scaffold 1 performed the original hide()
        composeTestRule.runOnUiThread { showScaffold2 = false }
        composeTestRule.waitForIdle()
        Assert.assertEquals(
            "Last handle leaving after handoff must restore the window's initial visible baseline",
            1,
            decorView.testController.showCount,
        )
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_offscreenViewPager2PageAndActivityPause_keepsPreviouslyResumedPageWinning() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        val fragment1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        // Pre-composed offscreen ViewPager2 neighbor starts in STARTED
        val fragment2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        val fragmentView1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment1Lifecycle)
            }
        val fragmentView2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment2Lifecycle)
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                CompositionLocalProvider(
                    LocalView provides fragmentView1,
                    LocalLifecycleOwner provides fragment1Lifecycle,
                ) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(
                    LocalView provides fragmentView2,
                    LocalLifecycleOwner provides fragment2Lifecycle,
                ) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Activity pauses (e.g. system overlay) -> Fragment 1 also drops to STARTED.
        // Pre-composed offscreen Fragment 2 (never RESUMED) must NOT take over and hide the bar!
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragment1Lifecycle.registry.currentState = Lifecycle.State.STARTED
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "Pre-composed STARTED ViewPager2 page must not override previously RESUMED page when Activity pauses",
            0,
            decorView.testController.hideCount,
        )
    }

    @Test
    fun standaloneSuppressStatusBarWithoutAppScaffold_offscreenStartedFragment_doesNotOverrideResumedAppScaffold() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        val fragment1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val fragment2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        val fragmentView1 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment1Lifecycle)
            }
        val fragmentView2 =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootView = decorView
                mockRootWindowInsets = visibleInsets
                controllerProvider = { decorView.testController }
                setViewTreeLifecycleOwner(fragment2Lifecycle)
            }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalStatusBarEnabledForTest provides true) {
                // Fragment 1: RESUMED with AppScaffold showing status bar
                CompositionLocalProvider(
                    LocalView provides fragmentView1,
                    LocalLifecycleOwner provides fragment1Lifecycle,
                ) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                // Fragment 2: Offscreen STARTED Fragment with NO AppScaffold (standalone
                // ScreenScaffold with Modifier.suppressStatusBar())
                CompositionLocalProvider(
                    LocalView provides fragmentView2,
                    LocalLifecycleOwner provides fragment2Lifecycle,
                ) {
                    ScreenScaffold(modifier = Modifier.suppressStatusBar()) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify offscreen STARTED standalone ScreenScaffold does not override RESUMED
        // AppScaffold
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(
            "Offscreen STARTED standalone ScreenScaffold without AppScaffold must not override RESUMED AppScaffold",
            0,
            decorView.testController.hideCount,
        )

        // Swipe to Fragment 2 (Fragment 1 -> STARTED, Fragment 2 -> RESUMED); standalone
        // ScreenScaffold suppression takes effect
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            fragment1Lifecycle.registry.currentState = Lifecycle.State.STARTED
            fragment2Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)
    }

    @Test
    fun standaloneScreenScaffold_sameViewDifferentLocalLifecycleOwners_respectsPerDestinationLifecycle() {
        val decorView = createAttachedTestView()
        val activityLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        decorView.setViewTreeLifecycleOwner(activityLifecycle)
        val destination1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val destination2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                CompositionLocalProvider(LocalLifecycleOwner provides destination1Lifecycle) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(LocalLifecycleOwner provides destination2Lifecycle) {
                    ScreenScaffold(modifier = Modifier.suppressStatusBar()) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }

        // STARTED standalone ScreenScaffold on the same View must not override RESUMED AppScaffold
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.showCount)
            Assert.assertEquals(0, decorView.testController.hideCount)
        }

        // Navigate to Destination 2 (Destination 1 -> STARTED, Destination 2 -> RESUMED)
        composeTestRule.runOnUiThread {
            decorView.testController.showCount = 0
            decorView.testController.hideCount = 0
            destination1Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination2Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.hideCount)
            Assert.assertEquals(0, decorView.testController.showCount)
        }

        // Navigate back to Destination 1 (Destination 2 -> STARTED, Destination 1 -> RESUMED)
        composeTestRule.runOnUiThread {
            decorView.testController.showCount = 0
            decorView.testController.hideCount = 0
            destination2Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination1Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.showCount)
            Assert.assertEquals(0, decorView.testController.hideCount)
        }
    }

    @Test
    fun suppressStatusBar_sameViewDifferentLocalLifecycleOwners_respectsPerDestinationLifecycle() {
        val decorView = createAttachedTestView()
        val activityLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        decorView.setViewTreeLifecycleOwner(activityLifecycle)
        val destination1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val destination2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        var showDestination2 by mutableStateOf(false)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                CompositionLocalProvider(LocalLifecycleOwner provides destination1Lifecycle) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                if (showDestination2) {
                    CompositionLocalProvider(LocalLifecycleOwner provides destination2Lifecycle) {
                        Box(modifier = Modifier.suppressStatusBar())
                    }
                }
            }
        }

        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.showCount)
            Assert.assertEquals(0, decorView.testController.hideCount)
        }

        // Pre-compose STARTED standalone leaf on the same View; RESUMED AppScaffold stays in
        // control
        composeTestRule.runOnUiThread { showDestination2 = true }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.showCount)
            Assert.assertEquals(0, decorView.testController.hideCount)
        }

        // Navigate to Destination 2 (Destination 1 -> STARTED, Destination 2 -> RESUMED)
        composeTestRule.runOnUiThread {
            decorView.testController.showCount = 0
            decorView.testController.hideCount = 0
            destination1Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination2Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.hideCount)
            Assert.assertEquals(0, decorView.testController.showCount)
        }

        // Navigate back to Destination 1 (Destination 2 -> STARTED, Destination 1 -> RESUMED)
        composeTestRule.runOnUiThread {
            decorView.testController.showCount = 0
            decorView.testController.hideCount = 0
            destination2Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination1Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.runOnIdle {
            Assert.assertEquals(1, decorView.testController.showCount)
            Assert.assertEquals(0, decorView.testController.hideCount)
        }
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_sameViewDifferentLocalLifecycleOwners_respectsPerDestinationLifecycle() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        // Host Activity ViewTreeLifecycleOwner stays RESUMED throughout (as in Compose Navigation
        // where all NavBackStackEntry destinations share one ComposeView).
        val activityLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        decorView.setViewTreeLifecycleOwner(activityLifecycle)
        val destination1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val destination2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                CompositionLocalProvider(LocalLifecycleOwner provides destination1Lifecycle) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(LocalLifecycleOwner provides destination2Lifecycle) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Verify RESUMED Destination 1 stays in control over STARTED Destination 2
        // Destination 2 is composed last on the exact same View (whose ViewTreeLifecycleOwner is
        // RESUMED), but Destination 2's LocalLifecycleOwner is STARTED while Destination 1 is
        // RESUMED -> Destination 1 must stay in control.
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Navigate to Destination 2 (Destination 1 -> STARTED, Destination 2 -> RESUMED)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            destination1Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination2Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.hideCount)
        Assert.assertEquals(0, decorView.testController.showCount)

        // Navigate back to Destination 1 (Destination 2 -> STARTED, Destination 1 ->
        // RESUMED)
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            destination2Lifecycle.registry.currentState = Lifecycle.State.STARTED
            destination1Lifecycle.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)
    }

    @Test
    fun statusBarOrchestrator_doesNotLeakViewReferenceWithLifecycleObserver() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val weakView = createWeakViewAndRegisterOrchestratorWithLifecycle(targetContext)

        var gcAttempts = 0
        while (weakView.get() != null && gcAttempts < 10) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            android.os.SystemClock.sleep(50)
            gcAttempts++
        }

        Assert.assertNull(
            "View registered with StatusBarOrchestrator and attached LifecycleOwner must be " +
                "garbage collectable when external strong references are cleared (no cyclic " +
                "WeakHashMap value-to-key leak)",
            weakView.get(),
        )
    }

    private fun createWeakViewAndRegisterOrchestratorWithLifecycle(
        context: Context
    ): java.lang.ref.WeakReference<View> {
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        val lifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val testView =
            TestView(context).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets = visibleInsets
                setViewTreeLifecycleOwner(lifecycleOwner)
            }
        // Mirror Compose's WindowRecomposer observer capturing the View strongly inside the
        // LifecycleRegistry.
        lifecycleOwner.registry.addObserver(
            LifecycleEventObserver { _, _ -> testView.isAttachedToWindow }
        )
        // Intentionally do NOT call restoreInitialStatusBarState() or dispose() so both
        // activeHandles and lifecycle refs remain populated when the handle goes unreachable.
        val handle = StatusBarOrchestrator(testView)
        handle.update(visible = false, isScreenActive = true, lifecycle = lifecycleOwner.lifecycle)
        return java.lang.ref.WeakReference(testView)
    }

    @Test
    fun statusBarOrchestrator_untouchedHandleRestoreAfterDispose_doesNotSpuriouslyRestoreBaseline() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        val handle1 = StatusBarOrchestrator(decorView)

        // Hide status bar via handle1
        handle1.hide()
        Assert.assertEquals(1, decorView.testController.hideCount)

        // Dispose handle1 without restoring baseline (leaves hasMutatedStatusBar = true)
        // and verify untouched handle restore does not spuriously restore baseline
        handle1.dispose()
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        // An untouched handle that was never added to activeHandles must not spuriously restore the
        // window baseline when restoreInitialStatusBarState() is called.
        val untouchedHandle = StatusBarOrchestrator(decorView)
        untouchedHandle.restoreInitialStatusBarState()
        Assert.assertEquals(0, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_destroyedOverlayLifecycle_doesNotRevertToActive() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView = TestView(targetContext)
        val visibleInsets =
            WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
        decorView.mockRootWindowInsets = visibleInsets
        val activityLifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        decorView.setViewTreeLifecycleOwner(activityLifecycle)
        val destination1Lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        val destination2Lifecycle = TestLifecycleOwner(Lifecycle.State.STARTED)
        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalStatusBarEnabledForTest provides true,
                LocalView provides decorView,
            ) {
                CompositionLocalProvider(LocalLifecycleOwner provides destination1Lifecycle) {
                    AppScaffold { ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) } }
                }
                CompositionLocalProvider(LocalLifecycleOwner provides destination2Lifecycle) {
                    AppScaffold(timeText = {}) {
                        ScreenScaffold { Box(modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        Assert.assertEquals(1, decorView.testController.showCount)
        Assert.assertEquals(0, decorView.testController.hideCount)

        // Destroy Destination 2's lifecycle while still in composition: its handle must unregister
        // its observer and remain inactive (isResumed == false), neither reverting to `true` nor
        // falling back to the host View's RESUMED ViewTreeLifecycleOwner.
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            destination2Lifecycle.registry.currentState = Lifecycle.State.DESTROYED
            decorView.simulateLayout()
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(0, decorView.testController.hideCount)
        Assert.assertEquals(0, destination2Lifecycle.registry.observerCount)
    }

    @Test
    fun multipleAppScaffoldsInSameWindow_resumingLifecycle_doesNotPromoteInactiveSiblingHandle() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val decorView =
            TestView(targetContext).apply {
                mockIsAttachedToWindow = true
                mockRootWindowInsets =
                    WindowInsets.Builder().setVisible(WindowInsets.Type.statusBars(), true).build()
            }
        val lifecycle1 = TestLifecycleOwner(Lifecycle.State.STARTED)
        val lifecycle2 = TestLifecycleOwner(Lifecycle.State.STARTED)
        val handle1 = StatusBarOrchestrator(decorView)
        val handle2 = StatusBarOrchestrator(decorView)
        val handle3 = StatusBarOrchestrator(decorView)
        // Order: [handle1(L1, screenActive=false, hide), handle2(L2, screenActive=false, show),
        //         handle3(L1, screenActive=true, hide)]
        composeTestRule.runOnUiThread {
            handle1.update(
                visible = false,
                isScreenActive = false,
                lifecycle = lifecycle1.lifecycle,
            )
            handle2.update(visible = true, isScreenActive = false, lifecycle = lifecycle2.lifecycle)
            handle3.update(visible = false, isScreenActive = true, lifecycle = lifecycle1.lifecycle)

            // Resuming lifecycle1 must promote only active handle3, keeping inactive handle1 behind
            // handle2 in fallback order.
            lifecycle1.registry.currentState = Lifecycle.State.RESUMED
        }
        composeTestRule.waitForIdle()

        // Remove handle3 and pause lifecycle1: handle1 and handle2 are both inactive and
        // never-active,
        // so fallback order must still pick handle2 (show) over handle1 (hide).
        decorView.testController.showCount = 0
        decorView.testController.hideCount = 0
        composeTestRule.runOnUiThread {
            lifecycle1.registry.currentState = Lifecycle.State.STARTED
            handle3.restoreInitialStatusBarState()
        }
        composeTestRule.waitForIdle()

        Assert.assertEquals(
            "Inactive sibling handle1 must remain behind handle2 after lifecycle1 resumes",
            1,
            decorView.testController.showCount,
        )
        Assert.assertEquals(0, decorView.testController.hideCount)

        handle1.dispose()
        handle2.dispose()
    }

    private fun awaitMutatedOrchestrator(
        expectedHandleCount: Int,
        viewProvider: () -> View?,
    ): WindowStatusBarOrchestrator {
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.runOnUiThread {
                val orchestrator =
                    viewProvider()?.let { WindowStatusBarOrchestrator.getIfAttached(it) }
                orchestrator != null &&
                    orchestrator.hasMutatedStatusBar &&
                    orchestrator.activeHandleCount == expectedHandleCount
            }
        }
        return composeTestRule.runOnIdle {
            val orchestrator =
                checkNotNull(
                    WindowStatusBarOrchestrator.getIfAttached(checkNotNull(viewProvider()))
                )
            Assert.assertEquals(expectedHandleCount, orchestrator.activeHandleCount)
            Assert.assertTrue(orchestrator.hasMutatedStatusBar)
            orchestrator
        }
    }

    private class TestWindowInsetsController : WindowInsetsController {
        var showCount = 0
        var hideCount = 0

        override fun show(types: Int) {
            if (types == WindowInsets.Type.statusBars()) {
                showCount++
            }
        }

        override fun hide(types: Int) {
            if (types == WindowInsets.Type.statusBars()) {
                hideCount++
            }
        }

        override fun getSystemBarsBehavior(): Int = 0

        override fun setSystemBarsBehavior(behavior: Int) {}

        override fun setSystemBarsAppearance(appearance: Int, mask: Int) {}

        override fun getSystemBarsAppearance(): Int = 0

        override fun addOnControllableInsetsChangedListener(
            listener: WindowInsetsController.OnControllableInsetsChangedListener
        ) {}

        override fun removeOnControllableInsetsChangedListener(
            listener: WindowInsetsController.OnControllableInsetsChangedListener
        ) {}

        override fun controlWindowInsetsAnimation(
            types: Int,
            durationMillis: Long,
            interpolator: android.view.animation.Interpolator?,
            cancellationSignal: android.os.CancellationSignal?,
            listener: android.view.WindowInsetsAnimationControlListener,
        ) {}
    }

    private fun createAttachedTestView(statusBarVisible: Boolean = true): TestView =
        TestView(InstrumentationRegistry.getInstrumentation().targetContext).apply {
            mockIsAttachedToWindow = true
            mockRootWindowInsets =
                WindowInsets.Builder()
                    .setVisible(WindowInsets.Type.statusBars(), statusBarVisible)
                    .build()
        }

    private fun createStatusBarState(
        unsuppressedStatusBarMode: State<StatusBarMode> = mutableStateOf(StatusBarMode.Inherit),
        isSupported: State<Boolean> = mutableStateOf(true),
        parentStatusBarState: State<StatusBarState?> = mutableStateOf(null),
        suppressWhenStandalone: State<Boolean> = mutableStateOf(false),
    ): StatusBarState =
        StatusBarState(
            timeText = mutableStateOf(null),
            unsuppressedStatusBarMode = unsuppressedStatusBarMode,
            isSupported = isSupported,
            parentStatusBarState = parentStatusBarState,
            suppressWhenStandalone = suppressWhenStandalone,
        )

    private class CountingParentState(
        private val backingState: State<StatusBarState?> = mutableStateOf(null)
    ) : State<StatusBarState?> {
        private val invalidationVersion = mutableIntStateOf(0)

        var readCount: Int = 0
            private set

        override val value: StatusBarState?
            get() {
                readCount++
                invalidationVersion.intValue
                return backingState.value
            }

        fun invalidate() {
            invalidationVersion.intValue++
        }

        fun resetReadCount() {
            readCount = 0
        }
    }

    private class TestView(context: Context) : View(context) {
        val testController = TestWindowInsetsController()
        var mockRootWindowInsets: WindowInsets? = null
        var mockRootView: View? = null
        var controllerProvider: (() -> WindowInsetsController?)? = null
        private val attachListeners = mutableListOf<OnAttachStateChangeListener>()
        private val layoutListeners = mutableListOf<OnLayoutChangeListener>()

        var mockIsAttachedToWindow: Boolean = false
        val attachListenerCount: Int
            get() = attachListeners.size

        val layoutListenerCount: Int
            get() = layoutListeners.size

        override fun isAttachedToWindow(): Boolean =
            mockIsAttachedToWindow || super.isAttachedToWindow()

        override fun getRootView(): View = mockRootView ?: this

        override fun getWindowInsetsController(): WindowInsetsController? =
            if (controllerProvider != null) controllerProvider?.invoke() else testController

        override fun getRootWindowInsets(): WindowInsets? =
            mockRootWindowInsets ?: super.getRootWindowInsets()

        override fun addOnAttachStateChangeListener(listener: OnAttachStateChangeListener) {
            attachListeners.add(listener)
            super.addOnAttachStateChangeListener(listener)
        }

        override fun removeOnAttachStateChangeListener(listener: OnAttachStateChangeListener) {
            attachListeners.remove(listener)
            super.removeOnAttachStateChangeListener(listener)
        }

        override fun addOnLayoutChangeListener(listener: OnLayoutChangeListener) {
            layoutListeners.add(listener)
            super.addOnLayoutChangeListener(listener)
        }

        override fun removeOnLayoutChangeListener(listener: OnLayoutChangeListener) {
            layoutListeners.remove(listener)
            super.removeOnLayoutChangeListener(listener)
        }

        fun simulateAttach() {
            for (listener in attachListeners.toList()) {
                listener.onViewAttachedToWindow(this)
            }
        }

        fun simulateDetach() {
            for (listener in attachListeners.toList()) {
                listener.onViewDetachedFromWindow(this)
            }
        }

        fun simulateLayout() {
            for (listener in layoutListeners.toList()) {
                listener.onLayoutChange(this, 0, 0, 100, 100, 0, 0, 0, 0)
            }
        }
    }

    private class TestLifecycleOwner(initialState: Lifecycle.State = Lifecycle.State.RESUMED) :
        LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = initialState }
        override val lifecycle: Lifecycle
            get() = registry
    }

    private class TestScrollInfoProvider(
        private val scrollInProgress: androidx.compose.runtime.State<Boolean>
    ) : ScrollInfoProvider {
        override val anchorItemOffset: Float = 50f
        override val isScrollAwayValid: Boolean = true
        override val isScrollInProgress: Boolean
            get() = scrollInProgress.value

        override val isScrollable: Boolean = true
        override val lastItemOffset: Float = 0f
    }
}

@Suppress("UNCHECKED_CAST")
private val LocalStatusBarEnabledForTest: ProvidableCompositionLocal<Boolean>
    get() = LocalStatusBarEnabled as ProvidableCompositionLocal<Boolean>

private val ScaffoldState.screenContent: ScreenContent
    get() = (this as AppScaffoldState).screenContent
