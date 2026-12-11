/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.navigation3.ui

import android.os.Build
import android.window.BackEvent
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.RequiresApi
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.testutils.assertAgainstGolden
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.kruth.assertThat
import androidx.navigation3.BlueBox
import androidx.navigation3.GreenBox
import androidx.navigation3.RedBox
import androidx.navigation3.first
import androidx.navigation3.fourth
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.usecases.ListDetailScene
import androidx.navigation3.scene.usecases.rememberListDetailSceneStrategy
import androidx.navigation3.second
import androidx.navigation3.third
import androidx.navigation3.ui.CardStackSceneStrategy.Companion.CARD_KEY
import androidx.navigationevent.NavigationEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.screenshot.AndroidXScreenshotTestRule
import kotlin.test.Test
import org.junit.Rule
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35, maxSdkVersion = 35)
class NavDisplayScreenshotTest {
    @get:Rule val composeTestRule = createComposeRule()

    @get:Rule val screenshotRule = AndroidXScreenshotTestRule("navigation3/navigation3-ui")

    private val navHostTag = "NavHostTag"

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun testNavDisplayPredictiveBackAnimations() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                transitionSpec = {
                    slideInHorizontally { it / 2 } togetherWith slideOutHorizontally { -it / 2 }
                },
                predictivePopTransitionSpec = {
                    slideInHorizontally { -it / 2 } togetherWith slideOutHorizontally { it / 2 }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { RedBox(first) }
                    second -> NavEntry(second) { BlueBox(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavDisplayPredictiveBackAnimations")
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun testNavDisplayPredictiveBackAnimationsRightSwipeEdge() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                transitionSpec = {
                    slideInHorizontally { it / 2 } togetherWith slideOutHorizontally { -it / 2 }
                },
                predictivePopTransitionSpec = { swipeEdge ->
                    if (swipeEdge == NavigationEvent.EDGE_LEFT) {
                        EnterTransition.None togetherWith slideOutHorizontally { it / 2 }
                    } else {
                        EnterTransition.None togetherWith slideOutHorizontally { -it / 2 }
                    }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { RedBox(first) }
                    second -> NavEntry(second) { BlueBox(second) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_RIGHT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_RIGHT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_RIGHT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(
                screenshotRule,
                "testNavDisplayPredictiveBackAnimationsRightSwipeEdge",
            )
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Test
    fun testNavDisplayPredictiveBackAnimationsLeftSwipeEdge() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                transitionSpec = {
                    slideInHorizontally { it / 2 } togetherWith slideOutHorizontally { -it / 2 }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { RedBox(first) }
                    second ->
                        NavEntry(
                            second,
                            metadata =
                                metadata {
                                    put(NavDisplay.PredictivePopTransitionKey) { swipeEdge: Int ->
                                        if (swipeEdge == NavigationEvent.EDGE_LEFT) {
                                            EnterTransition.None togetherWith
                                                slideOutHorizontally { it / 2 }
                                        } else {
                                            EnterTransition.None togetherWith
                                                slideOutHorizontally { -it / 2 }
                                        }
                                    }
                                },
                        ) {
                            BlueBox(second)
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(
                screenshotRule,
                "testNavDisplayPredictiveBackAnimationsLeftSwipeEdge",
            )
    }

    @Test
    fun testNestedPredictiveBackDuringGestureBack() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(CardStackSceneStrategy()),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first, metadata = mapOf(CARD_KEY to first)) { RedBox(first) }
                    second ->
                        NavEntry(second, metadata = mapOf(CARD_KEY to second)) { BlueBox(second) }
                    third ->
                        NavEntry(third, metadata = mapOf(CARD_KEY to third)) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNestedPredictiveBackDuringGestureBack")
    }

    @Test
    fun testNestedPredictiveBackAnimationPostBackPressed() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(CardStackSceneStrategy(duration)),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first, metadata = mapOf(CARD_KEY to first)) { RedBox(first) }
                    second ->
                        NavEntry(second, metadata = mapOf(CARD_KEY to second)) { BlueBox(second) }
                    third ->
                        NavEntry(third, metadata = mapOf(CARD_KEY to third)) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        backPressedDispatcher.onBackPressed()

        composeTestRule.mainClock.advanceTimeBy((duration / 20).toLong())
        // make sure popped entry is not blank screen
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNestedPredictiveBackAnimationPostBackPressed")
    }

    @Test
    fun testNestedPredictiveBackAnimationCompleted() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(CardStackSceneStrategy()),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first, metadata = mapOf(CARD_KEY to first)) { RedBox(first) }
                    second ->
                        NavEntry(second, metadata = mapOf(CARD_KEY to second)) { BlueBox(second) }
                    third ->
                        NavEntry(third, metadata = mapOf(CARD_KEY to third)) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        backPressedDispatcher.onBackPressed()

        composeTestRule.waitForIdle()

        // make sure popped entry is not blank screen
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNestedPredictiveBackAnimationCompleted")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testNavigateZIndex() {
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack,
                // both screens slide left to right, entering screens should be on top
                transitionSpec = {
                    slideInHorizontally { -it / 2 } togetherWith slideOutHorizontally { it }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Blue),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(first, Modifier.size(50.dp))
                            }
                        }
                    second ->
                        NavEntry(second) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Red),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(second, Modifier.size(50.dp))
                            }
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()

        // second screen should be on top with "second" text visible
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateZIndex")
    }

    @Test
    fun testNavigateInterruptedZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack,
                modifier = Modifier.testTag(navHostTag),
                transitionSpec = {
                    slideInHorizontally { it / 2 } togetherWith slideOutHorizontally { -it / 2 }
                },
            ) {
                when (it) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third -> NavEntry(third) { GreenBox(third) }

                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { backStack.add(second) }

        // advance a third between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 3)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateInterruptedZIndex1")

        // interrupt current navigation by navigating to third
        composeTestRule.runOnIdle { backStack.add(third) }

        // advance a third between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 3)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateInterruptedZIndex2")

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateInterruptedZIndex3")
    }

    @Test
    fun testPopInterruptedZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            NavDisplay(
                backStack,
                modifier = Modifier.testTag(navHostTag),
                popTransitionSpec = {
                    slideInHorizontally { it / 2 } togetherWith slideOutHorizontally { -it / 2 }
                },
            ) {
                when (it) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third -> NavEntry(third) { GreenBox(third) }

                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { backStack.removeLastOrNull() }

        // advance a third between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 3)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopInterruptedZIndex1")

        // interrupt current pop by popping again
        composeTestRule.runOnIdle { backStack.removeLastOrNull() }

        // advance a third between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 3)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopInterruptedZIndex2")

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopInterruptedZIndex3")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testPopZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(backStack, modifier = Modifier.testTag(navHostTag)) { key ->
                when (key) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second ->
                        NavEntry(
                            second,
                            // both screens slide right to left, exiting screen should be on top
                            metadata =
                                metadata {
                                    put(NavDisplay.PopTransitionKey) {
                                        slideInHorizontally(tween(duration)) { it / 2 } togetherWith
                                            slideOutHorizontally(tween(duration)) { -it / 2 }
                                    }
                                },
                        ) {
                            RedBox(second)
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.removeAt(1) }

        composeTestRule.mainClock.advanceTimeBy((duration / 2).toLong())

        // second screen should be on top with "second" text visible
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopZIndex")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testTwoPanePopZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            NavDisplay(
                backStack,
                popTransitionSpec = {
                    // both slides down
                    slideInVertically(tween(duration)) { -it / 2 } togetherWith
                        slideOutVertically(tween(duration)) { it / 2 }
                },
                sceneStrategies = listOf(TestTwoPaneSceneStrategy()),
                modifier = Modifier.testTag(navHostTag),
            ) { key ->
                when (key) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third -> NavEntry(third) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()
        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.removeLastOrNull() }

        composeTestRule.mainClock.advanceTimeBy((duration / 2).toLong())

        composeTestRule.waitForIdle()

        // outgoing scene should be on top of incoming scene
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testTwoPanePopZIndex1")

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testTwoPanePopZIndex2")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testPopNavigateDuplicateZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 500
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            NavDisplay(
                backStack,
                transitionSpec = {
                    slideInHorizontally(tween(duration)) { it / 2 } togetherWith
                        slideOutHorizontally(tween(duration)) { -it / 2 }
                },
                popTransitionSpec = {
                    slideInHorizontally(tween(duration)) { it / 2 } togetherWith
                        slideOutHorizontally(tween(duration)) { -it / 2 }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) {}
                    second -> NavEntry(second) {}
                    third -> NavEntry(third) { RedBox(third) }
                    fourth -> NavEntry(fourth) { BlueBox(fourth) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(fourth) }
        assertThat(composeTestRule.onNodeWithText(fourth).isDisplayed()).isTrue()
        assertThat(backStack).containsExactly(first, second, third, fourth).inOrder()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle {
            backStack.removeAt(3)
            backStack.removeAt(2)
            backStack.removeAt(1)
            backStack.add(third)
            // resulting in (first, third)
        }

        composeTestRule.mainClock.advanceTimeBy((duration / 2).toLong())

        // should be a navigate to third screen, with "third" text visible and on top
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopNavigateDuplicateZIndex")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testPopNavigateZIndex() {
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            NavDisplay(
                backStack,
                // both screens slide left to right, entering screen should be on top
                transitionSpec = {
                    slideInHorizontally { -it / 2 } togetherWith slideOutHorizontally { it }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Blue),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(first, Modifier.size(50.dp))
                            }
                        }
                    second -> NavEntry(second) {}
                    third ->
                        NavEntry(third) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Red),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(third, Modifier.size(50.dp))
                            }
                        }
                    fourth ->
                        NavEntry(fourth) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Green),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(fourth, Modifier.size(50.dp))
                            }
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle {
            backStack.removeAt(2)
            backStack.removeAt(1)
            backStack.add(fourth)
        }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        assertThat(composeTestRule.onNodeWithText(fourth).isDisplayed()).isTrue()

        // fourth screen should be on top with "fourth" text visible
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopNavigateZIndex")
    }

    @Test
    fun testNestedPopAnimationsDuringPop() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        val duration = 300
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(CardStackSceneStrategy(duration)),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first, metadata = mapOf(CARD_KEY to first)) { RedBox(first) }
                    second ->
                        NavEntry(second, metadata = mapOf(CARD_KEY to second)) { BlueBox(second) }
                    third ->
                        NavEntry(third, metadata = mapOf(CARD_KEY to third)) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
        backPressedDispatcher.onBackPressed()

        composeTestRule.mainClock.advanceTimeBy((duration / 2).toLong())

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNestedPopAnimationsDuringPop")
        composeTestRule.waitForIdle()
    }

    @Test
    fun testNestedPopAnimationCompleted() {
        lateinit var backStack: MutableList<Any>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second, third) }
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(CardStackSceneStrategy()),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first, metadata = mapOf(CARD_KEY to first)) { RedBox(first) }
                    second ->
                        NavEntry(second, metadata = mapOf(CARD_KEY to second)) { BlueBox(second) }
                    third ->
                        NavEntry(third, metadata = mapOf(CARD_KEY to third)) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        backPressedDispatcher.onBackPressed()

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNestedPopAnimationCompleted")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testNavigateDuplicateZIndex() {
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack,
                // both screens slide left to right, entering screens should be on top
                transitionSpec = {
                    slideInHorizontally { -it / 2 } togetherWith slideOutHorizontally { it }
                },
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Blue),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(first, Modifier.size(50.dp))
                            }
                        }
                    second ->
                        NavEntry(second) {
                            Box(
                                Modifier.fillMaxSize().background(Color.Red),
                                contentAlignment = Alignment.TopEnd,
                            ) {
                                BasicText(second, Modifier.size(50.dp))
                            }
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.add(first) }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()

        // first screen should be on top with "first" text visible
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateDuplicateZIndex")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @Test
    fun testPopDuplicateZIndex() {
        lateinit var backStack: MutableList<Any>
        val duration = 200
        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack,
                // both screens slide left to right, entering screens should be on top
                transitionSpec = {
                    slideInHorizontally { -it / 2 } togetherWith slideOutHorizontally { it }
                },
                modifier = Modifier.testTag(navHostTag),
            ) { key ->
                when (key) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second ->
                        NavEntry(
                            second,
                            // both screens slide right to left, exiting screen should be on top
                            metadata =
                                metadata {
                                    put(NavDisplay.PopTransitionKey) {
                                        slideInHorizontally(tween(duration)) { it / 2 } togetherWith
                                            slideOutHorizontally(tween(duration)) { -it / 2 }
                                    }
                                },
                        ) {
                            RedBox(second)
                        }
                    third -> NavEntry(third) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        // navigate one by one to register every screen's initial zIndex
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(third) }
        assertThat(composeTestRule.onNodeWithText(third).isDisplayed()).isTrue()

        // duplicate destination
        composeTestRule.runOnIdle { backStack.add(second) }
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle {
            // pop the duplicate destination
            backStack.removeAt(backStack.lastIndex)
        }

        composeTestRule.mainClock.advanceTimeBy((duration / 2).toLong())
        // when navigating to "second" for a second time, its zIndex should have been updated
        // so that popping this duplicate would still go from a higher zIndex to lower zIndex,
        // meaning we should see the exiting screen on top with "second" text visible
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testPopDuplicateZIndex")
    }

    @Test
    fun testSceneAnimations() {
        lateinit var backStack: MutableList<Any>
        // use custom duration that is much shorter than default duration
        val duration = 200
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(
                backStack,
                sceneStrategies = listOf(TestAnimatedTwoPaneSceneStrategy(duration)),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third -> NavEntry(third) { GreenBox(third) }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(first).assertIsDisplayed()
        composeTestRule.onNodeWithText(second).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { backStack.add(third) }

        // advance half way between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 2)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateSceneAnimations1")

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testNavigateSceneAnimations2")
    }

    @Test
    fun testSceneOverridesEntryAnimations() {
        lateinit var backStack: MutableList<Any>
        // use custom duration that is much shorter than default duration
        val duration = 200
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(
                backStack,
                sceneStrategies =
                    listOf(
                        TestAnimatedTwoPaneSceneStrategy(duration, overrideEntryAnimations = true)
                    ),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third ->
                        NavEntry(
                            third,
                            metadata =
                                metadata {
                                    put(NavDisplay.TransitionKey) {
                                        slideInVertically(
                                            animationSpec = tween(duration)
                                        ) togetherWith ExitTransition.KeepUntilTransitionsFinished
                                    }
                                },
                        ) {
                            GreenBox(third)
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(first).assertIsDisplayed()
        composeTestRule.onNodeWithText(second).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { backStack.add(third) }

        // advance half way between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 2)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testSceneOverridesEntryAnimations")
    }

    @Test
    fun testSceneDoesNotOverridesEntryAnimations() {
        lateinit var backStack: MutableList<Any>
        // use custom duration that is much shorter than default duration
        val duration = 200
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(
                backStack,
                sceneStrategies =
                    listOf(
                        TestAnimatedTwoPaneSceneStrategy(duration, overrideEntryAnimations = false)
                    ),
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { BlueBox(first) }
                    second -> NavEntry(second) { RedBox(second) }
                    third ->
                        NavEntry(
                            third,
                            metadata =
                                metadata {
                                    put(NavDisplay.TransitionKey) {
                                        slideInVertically(
                                            animationSpec = tween(duration)
                                        ) togetherWith ExitTransition.KeepUntilTransitionsFinished
                                    }
                                },
                        ) {
                            GreenBox(third)
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(first).assertIsDisplayed()
        composeTestRule.onNodeWithText(second).assertIsDisplayed()

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle { backStack.add(third) }

        // advance half way between animations
        composeTestRule.mainClock.advanceTimeBy(duration.toLong() / 2)

        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testSceneDoesNotOverridesEntryAnimations")
    }

    @Test
    fun testSwapStack() {
        val testDuration = 300
        val backStack1 = mutableStateListOf(first)
        val backStack2 = mutableStateListOf(second)

        val backStackState = mutableStateOf(1)

        composeTestRule.setContent {
            NavDisplay(
                backStack = if (backStackState.value == 1) backStack1 else backStack2,
                modifier = Modifier.testTag(navHostTag),
            ) {
                when (it) {
                    first -> NavEntry(first) { RedBox(first) }
                    second ->
                        NavEntry(
                            key = second,
                            metadata =
                                metadata {
                                    put(NavDisplay.TransitionKey) {
                                        slideInHorizontally(tween(testDuration)) {
                                            it / 2
                                        } togetherWith
                                            slideOutHorizontally(tween(testDuration)) { -it / 2 }
                                    }
                                },
                        ) {
                            BlueBox(second)
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStackState.value = 2 }

        composeTestRule.mainClock.advanceTimeBy((testDuration / 2).toLong())
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(screenshotRule, "testSwapStack")
    }

    @Test
    fun testSharedElementCorrectlyDisplayedOnPredictiveBack() {
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(1280.dp, 800.dp))
            ) {
                backPressedDispatcher =
                    LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                backStack = remember { mutableStateListOf(first, second) }
                SharedTransitionLayout {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { backStack.removeAt(backStack.lastIndex) },
                        sharedTransitionScope = this,
                        sceneStrategies = listOf(rememberListDetailSceneStrategy()),
                        predictivePopTransitionSpec = {
                            ContentTransform(
                                fadeIn(spring(dampingRatio = 1.0f, stiffness = 1600.0f)),
                                scaleOut(targetScale = 0.7f),
                            )
                        },
                        entryProvider =
                            entryProvider {
                                entry(first, metadata = ListDetailScene.listPane()) {
                                    RedBox("first")
                                }
                                entry(second, metadata = ListDetailScene.detailPane()) {
                                    BlueBox("second")
                                }
                            },
                        modifier = Modifier.testTag(navHostTag),
                    )
                }
            }
        }

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.2F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(
                screenshotRule,
                "testNavDisplayPredictiveBackSharedElementListDetail",
            )
    }

    @Test
    fun testSharedElementInterruptedPopByPush() {
        lateinit var backStack: MutableList<Any>
        val testDuration = 700
        composeTestRule.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(1280.dp, 800.dp))
            ) {
                backStack = remember { mutableStateListOf(first, second) }
                SharedTransitionLayout {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { backStack.removeAt(backStack.lastIndex) },
                        sharedTransitionScope = this,
                        sceneStrategies = listOf(rememberListDetailSceneStrategy()),
                        transitionSpec = {
                            fadeIn(tween(testDuration)) togetherWith fadeOut(tween(testDuration))
                        },
                        popTransitionSpec = {
                            fadeIn(tween(testDuration)) togetherWith fadeOut(tween(testDuration))
                        },
                        entryProvider =
                            entryProvider {
                                entry(first, metadata = ListDetailScene.listPane()) {
                                    RedBox("first")
                                }
                                entry(second, metadata = ListDetailScene.detailPane()) {
                                    BlueBox("second")
                                }
                            },
                        modifier = Modifier.testTag(navHostTag),
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false

        // Pop to single-pane [first], then interrupt halfway by re-pushing [second]
        composeTestRule.runOnIdle { backStack.removeLastOrNull() }
        composeTestRule.mainClock.advanceTimeBy(testDuration.toLong() / 2)
        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.mainClock.advanceTimeBy(testDuration.toLong() / 2)
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(navHostTag)
            .captureToImage()
            .assertAgainstGolden(
                screenshotRule,
                "testSharedElementInterruptedPopByPush",
            )
    }
}
