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

import android.window.BackEvent
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.MutableContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.kruth.assertThat
import androidx.navigation3.first
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.metadata
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.second
import androidx.navigation3.third
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class NavDisplayPredictiveBackTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun testStateIsRestoredOnBackPressedPredictiveBack() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var numberOnScreen2: MutableState<Int>
        lateinit var backPressedDispatcher: OnBackPressedDispatcher
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            backPressedDispatcher =
                LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen1: ${numberOnScreen1.value}")
                        }
                    second ->
                        NavEntry(second) {
                            numberOnScreen2 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen2: ${numberOnScreen2.value}")
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
            numberOnScreen1.value++
            numberOnScreen1.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 2").that(numberOnScreen1.value).isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen2.value).isEqualTo(0)
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 4").that(numberOnScreen2.value).isEqualTo(4)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen2: 4").isDisplayed()).isTrue()

        composeTestRule.runOnIdle {
            backPressedDispatcher.dispatchOnBackStarted(
                BackEventCompat(0.1F, 0.1F, 0.1F, BackEvent.EDGE_LEFT)
            )
            backPressedDispatcher.dispatchOnBackProgressed(
                BackEventCompat(0.1F, 0.1F, 0.5F, BackEvent.EDGE_LEFT)
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle { backPressedDispatcher.onBackPressed() }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be restored")
                .that(numberOnScreen1.value)
                .isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()
    }

    @Test
    fun testStateIsRestoredOnNavEventPredictiveBack() {
        lateinit var numberOnScreen1: MutableState<Int>
        lateinit var numberOnScreen2: MutableState<Int>
        lateinit var navEventDispatcher: NavigationEventDispatcher
        lateinit var input: DirectNavigationEventInput
        lateinit var backStack: MutableList<Any>
        composeTestRule.setContent {
            navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            input = DirectNavigationEventInput()
            navEventDispatcher.addInput(input)
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) {
                when (it) {
                    first ->
                        NavEntry(first) {
                            numberOnScreen1 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen1: ${numberOnScreen1.value}")
                        }
                    second ->
                        NavEntry(second) {
                            numberOnScreen2 = rememberSaveable { mutableStateOf(0) }
                            Text("numberOnScreen2: ${numberOnScreen2.value}")
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen1.value).isEqualTo(0)
            numberOnScreen1.value++
            numberOnScreen1.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 2").that(numberOnScreen1.value).isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()

        composeTestRule.runOnIdle { backStack.add(second) }

        composeTestRule.runOnIdle {
            assertWithMessage("Initial number should be 0").that(numberOnScreen2.value).isEqualTo(0)
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
            numberOnScreen2.value++
        }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be 4").that(numberOnScreen2.value).isEqualTo(4)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen2: 4").isDisplayed()).isTrue()

        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.1F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
        }

        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle { input.backCompleted() }

        composeTestRule.runOnIdle {
            assertWithMessage("The number should be restored")
                .that(numberOnScreen1.value)
                .isEqualTo(2)
        }

        assertThat(composeTestRule.onNodeWithText("numberOnScreen1: 2").isDisplayed()).isTrue()
    }

    @Test
    fun verifyZIndexAfterInterruptedBackNavigation() {
        var clicksOnA = 0
        var clicksOnB = 0
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) { key ->
                when (key) {
                    first ->
                        NavEntry(first) {
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().background(Color.Red).clickable {
                                        clicksOnA++
                                    }
                            ) {
                                Text(first)
                            }
                        }
                    second ->
                        NavEntry(second) {
                            Box(
                                modifier =
                                    Modifier.fillMaxSize().background(Color.Blue).clickable {
                                        clicksOnB++
                                    }
                            ) {
                                Text(second)
                            }
                        }
                    else -> error("Unknown key")
                }
            }
        }

        // 1. Start at A.
        composeTestRule.onNodeWithText(first).assertExists()

        // 2. Navigate A -> B.
        composeTestRule.runOnIdle { backStack.add(second) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(second).assertExists()

        // 3. Navigate B -> A (Back).
        // We need to interrupt this.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.removeAt(backStack.lastIndex) }

        // Advance slightly to start transition (B exiting, A entering)
        composeTestRule.mainClock.advanceTimeBy(100)

        // 4. Interrupt: Navigate A -> B (Forward) AGAIN.
        // We are effectively cancelling the back nav and going back to B.
        composeTestRule.runOnIdle { backStack.add(second) }

        // Let the transition to B finish.
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        // Now we are at B.
        composeTestRule.onNodeWithText(second).assertExists()

        // 5. Navigate B -> A (Back) again.
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.removeAt(backStack.lastIndex) }

        // Advance slightly to be in the middle of B -> A.
        // B should be exiting (on top), A should be entering (below).
        composeTestRule.mainClock.advanceTimeBy(100)

        // Click on the center of the screen.
        // If B is on top (correct), B gets the click.
        composeTestRule.onNodeWithText(second).performClick()
        Truth.assertThat(clicksOnA).isEqualTo(0)
        Truth.assertThat(clicksOnB).isGreaterThan(0)
        composeTestRule.mainClock.autoAdvance = true
    }

    @Test
    fun testPredictiveBackDuringForwardAnimation() {
        lateinit var navEventDispatcher: NavigationEventDispatcher
        lateinit var input: DirectNavigationEventInput
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            input = DirectNavigationEventInput()
            navEventDispatcher.addInput(input)
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                transitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
                popTransitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
                predictivePopTransitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
            ) { key ->
                NavEntry(key) { Box(modifier = Modifier.fillMaxSize()) { Text(key.toString()) } }
            }
        }

        composeTestRule.onNodeWithText(first).assertExists()

        // 1. Trigger forward navigation with clock paused and advance halfway (500ms / 1000ms)
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.add(second) }
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.waitForIdle()

        val secondSceneLeftPositionAt500ms =
            composeTestRule.onNodeWithText(second).getUnclippedBoundsInRoot().left
        assertThat(secondSceneLeftPositionAt500ms).isGreaterThan(0.dp)

        // 2. Initiate predictive back gesture towards first (progress = 0.9f)
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.1f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.9f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
        }

        // Allow spring catch-up animation to transition the in-flight slide to the gesture's offset
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.waitForIdle()

        val secondSceneLeftPositionAt90Percent =
            composeTestRule.onNodeWithText(second).getUnclippedBoundsInRoot().left
        val firstSceneLeftPositionAt90Percent =
            composeTestRule.onNodeWithText(first).getUnclippedBoundsInRoot().left

        // Because predictivePopTransitionSpec defines slide:
        // - second is being seeked towards its pop exit to the right (> position at 500ms).
        // - first is being seeked in from the left (< 0.dp).
        assertThat(secondSceneLeftPositionAt90Percent).isGreaterThan(secondSceneLeftPositionAt500ms)
        assertThat(firstSceneLeftPositionAt90Percent).isLessThan(0.dp)
        composeTestRule.onNodeWithText(first).assertExists()
        composeTestRule.onNodeWithText(second).assertExists()

        // 3. Cancel back gesture and verify it settles on second
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(second).assertExists()
        composeTestRule.onNodeWithText(first).assertDoesNotExist()
        assertThat(composeTestRule.onNodeWithText(second).getUnclippedBoundsInRoot().left)
            .isEqualTo(0.dp)
    }

    @Test
    fun testPredictiveBackHandoff() {
        lateinit var input: DirectNavigationEventInput
        lateinit var navEventDispatcher: NavigationEventDispatcher
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            input = DirectNavigationEventInput()
            navEventDispatcher.addInput(input)
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                transitionSpec = defaultTransitionSpec(),
                predictivePopTransitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(100, easing = LinearEasing),
                        initialOffsetX = { -it / 2 },
                    ) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(100, easing = LinearEasing),
                            targetOffsetX = { it / 2 },
                        )
                },
                popTransitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(1000, easing = LinearEasing),
                        initialOffsetX = { -it / 2 },
                    ) togetherWith
                        slideOutVertically(
                            animationSpec = tween(1000, easing = LinearEasing),
                            targetOffsetY = { it / 2 },
                        )
                },
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) { key ->
                when (key) {
                    first -> NavEntry(first) { Box(Modifier.fillMaxSize()) { Text(first) } }
                    second -> NavEntry(second) { Box(Modifier.fillMaxSize()) { Text(second) } }
                    else -> error("Invalid key passed")
                }
            }
        }

        composeTestRule.runOnIdle { backStack.add(second) }
        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
        }

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()

        val enterXAt50 = composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot.x
        val exitXAt50 = composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x

        assertWithMessage("exitX should be > 0 at 50%").that(exitXAt50).isGreaterThan(0f)
        assertWithMessage("enterX should be < 0 at 50%").that(enterXAt50).isLessThan(0f)

        composeTestRule.runOnIdle { input.backCompleted() }

        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()

        val enterX = composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot.x
        val exitX = composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x
        val exitY = composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.y

        assertWithMessage("exitX should not jump back to 0 during handoff")
            .that(exitX)
            .isGreaterThan(0f)
        assertWithMessage("enterX should not jump back to full left during handoff")
            .that(enterX)
            .isLessThan(0f)

        // Advance further to allow popTransitionSpec to take over and start animating vertically
        composeTestRule.mainClock.advanceTimeBy(100)

        val exitYLater =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.y
        assertWithMessage("exitY should start animating downwards due to popTransitionSpec")
            .that(exitYLater)
            .isGreaterThan(exitY)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
    }

    @Test
    fun testPredictiveBackSharedElementPreservesIncomingLayout() {
        lateinit var input: DirectNavigationEventInput
        lateinit var navEventDispatcher: NavigationEventDispatcher
        lateinit var backStack: MutableList<Any>
        var leftPaneWidthPx = 0f

        val listDetailStrategy =
            object : SceneStrategy<Any> {
                override fun SceneStrategyScope<Any>.calculateScene(
                    entries: List<NavEntry<Any>>
                ): Scene<Any>? {
                    if (entries.size < 2) return null
                    val listEntry = entries.first()
                    val detailEntry = entries.last()
                    return object : Scene<Any> {
                        override val key: Any = Pair(listEntry.contentKey, detailEntry.contentKey)
                        override val entries: List<NavEntry<Any>> = listOf(listEntry, detailEntry)
                        override val previousEntries: List<NavEntry<Any>> = entries.dropLast(1)
                        override val content: @Composable () -> Unit = {
                            Row(Modifier.fillMaxSize()) {
                                listEntry.Content()
                                Box(Modifier.weight(1f).fillMaxSize()) { detailEntry.Content() }
                            }
                        }
                    }
                }
            }

        composeTestRule.setContent {
            val width100Dp = 100.dp
            leftPaneWidthPx = with(LocalDensity.current) { width100Dp.toPx() }
            navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            input = DirectNavigationEventInput()
            navEventDispatcher.addInput(input)
            backStack = remember { mutableStateListOf(first, second, third) }

            SharedTransitionLayout {
                NavDisplay(
                    backStack = backStack,
                    sceneStrategies = listOf(listDetailStrategy),
                    sharedTransitionScope = this,
                    predictivePopTransformSpec = { MutableContentTransform {} },
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                ) { key ->
                    when (key) {
                        first ->
                            NavEntry(first) {
                                Box(
                                    Modifier.width(width100Dp)
                                        .fillMaxHeight()
                                        .testTag("shared-list")
                                ) {
                                    Text(first)
                                }
                            }
                        second ->
                            NavEntry(second) {
                                Box(Modifier.fillMaxSize().testTag("detail-second")) {
                                    Text(second)
                                }
                            }
                        third ->
                            NavEntry(third) {
                                Box(Modifier.fillMaxSize().testTag("detail-third")) { Text(third) }
                            }
                        else -> error("Invalid key passed")
                    }
                }
            }
        }

        composeTestRule.waitForIdle()

        // Start predictive back gesture from [first, third] back to [first, second]
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.1F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5F,
                    touchX = 0.1F,
                    touchY = 0.1F,
                )
            )
        }

        composeTestRule.waitForIdle()

        // During the predictive back gesture (deferred phase), the shared list pane is rendered in
        // the incoming scene, preserving the layout of the incoming detail pane ('second') so its
        // left edge is at leftPaneWidthPx (100.dp), not 0f.
        val incomingDetailLeftDuringGesture =
            composeTestRule.onNodeWithTag("detail-second").fetchSemanticsNode().positionInRoot.x
        assertWithMessage("Incoming detail pane should be positioned after the 100.dp list pane")
            .that(incomingDetailLeftDuringGesture)
            .isWithin(1f)
            .of(leftPaneWidthPx)

        // Complete the back gesture and verify the incoming detail pane stays at the same x
        // position
        composeTestRule.runOnIdle { input.backCompleted() }
        composeTestRule.waitForIdle()

        val incomingDetailLeftAfterCommit =
            composeTestRule.onNodeWithTag("detail-second").fetchSemanticsNode().positionInRoot.x
        assertWithMessage("Incoming detail pane should remain at the same position after commit")
            .that(incomingDetailLeftAfterCommit)
            .isWithin(1f)
            .of(leftPaneWidthPx)
    }

    @Test
    fun testCancelPredictiveBackAfterPop() {
        val input = DirectNavigationEventInput()
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            val navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            DisposableEffect(navEventDispatcher) {
                navEventDispatcher.addInput(input)
                onDispose { navEventDispatcher.removeInput(input) }
            }
            backStack = remember { mutableStateListOf(first, second, third) }
            NavDisplay(
                backStack = backStack,
                transitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(1000, easing = LinearEasing),
                        initialOffsetX = { it },
                    ) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(1000, easing = LinearEasing),
                            targetOffsetX = { -it },
                        )
                },
                popTransitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(1000, easing = LinearEasing),
                        initialOffsetX = { -it },
                    ) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(1000, easing = LinearEasing),
                            targetOffsetX = { it },
                        )
                },
                predictivePopTransitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(1000, easing = LinearEasing),
                        initialOffsetX = { -it },
                    ) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(1000, easing = LinearEasing),
                            targetOffsetX = { it },
                        )
                },
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) { key ->
                NavEntry(key) { Box(Modifier.fillMaxSize()) { Text(key.toString()) } }
            }
        }

        // Pop to an intermediate screen before starting predictive back
        composeTestRule.runOnIdle { backStack.removeAt(backStack.lastIndex) }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.5f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()

        val firstXBeforeCancel =
            composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot.x

        // Cancel predictive back and verify the peeking screen slides back left off-screen
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(200)

        val firstXDuringCancel =
            composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot.x
        assertThat(firstXDuringCancel).isLessThan(firstXBeforeCancel)

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).isDisplayed()).isTrue()
        composeTestRule.onNodeWithText(first).assertDoesNotExist()
    }

    // Regression tests for b/553963040: a predictive back gesture started during an ongoing forward
    // transition must use predictivePopTransitionSpec instead of the stale forward transitionSpec,
    // both while the gesture is in progress and after it is cancelled or completed.
    @Test
    fun testPredictiveBackDuringForwardAnimationUsesPredictivePopTransitionSpec() {
        val input = startPredictiveBackDuringForwardAnimation().input

        // Cancel the gesture and verify it settles back on second.
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(second).assertExists()
        composeTestRule.onNodeWithText(first).assertDoesNotExist()
    }

    @Test
    fun testPredictiveBackDuringForwardAnimationCompletedUsesPopTransitionSpec() {
        val (input, secondDuringGesture) = startPredictiveBackDuringForwardAnimation()

        // Complete the gesture. second should keep exiting along the pop transition (slide down),
        // rather than snapping back or sliding out toward Start via the stale forward
        // transitionSpec.
        composeTestRule.runOnIdle { input.backCompleted() }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(100)
        composeTestRule.waitForIdle()
        val secondAfterCommit =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot
        assertWithMessage(
                "second should not slide out toward Start via the stale forward transitionSpec " +
                    "after the gesture completes (duringGesture=$secondDuringGesture, " +
                    "afterCommit=$secondAfterCommit)"
            )
            .that(secondAfterCommit.x)
            .isAtLeast(0f)
        assertWithMessage(
                "second should keep sliding down per the pop transition after the gesture " +
                    "completes (duringGesture=$secondDuringGesture, afterCommit=$secondAfterCommit)"
            )
            .that(secondAfterCommit.y)
            .isAtLeast(secondDuringGesture.y)

        // first should settle back into place and second should be removed.
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(second).assertDoesNotExist()
        val firstSettled = composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot
        assertThat(firstSettled.x).isEqualTo(0f)
        assertThat(firstSettled.y).isEqualTo(0f)
    }

    private data class PredictiveBackDuringForwardAnimation(
        val input: DirectNavigationEventInput,
        val secondDuringGesture: Offset,
    )

    /**
     * Starts a forward navigation from first to second that slides horizontally, then starts a
     * predictive back gesture (progress 0.9) halfway through it. The pop and predictive pop
     * transitions slide vertically, so they're distinguishable from a stale forward
     * slideOutOfContainer(Start), which would move content to negative x.
     */
    private fun startPredictiveBackDuringForwardAnimation(): PredictiveBackDuringForwardAnimation {
        lateinit var navEventDispatcher: NavigationEventDispatcher
        lateinit var input: DirectNavigationEventInput
        lateinit var backStack: MutableList<Any>

        composeTestRule.setContent {
            navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            input = DirectNavigationEventInput()
            navEventDispatcher.addInput(input)
            backStack = remember { mutableStateListOf(first) }
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.removeAt(backStack.lastIndex) },
                // Forward navigation slides horizontally.
                transitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
                popTransitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
                // Predictive back slides vertically, so it's distinguishable from a stale forward
                // slideOutOfContainer(Start), which would move content to negative x.
                predictivePopTransitionSpec = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                        animationSpec = tween(1000, easing = LinearEasing),
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            animationSpec = tween(1000, easing = LinearEasing),
                        )
                },
            ) { key ->
                NavEntry(key) { Box(modifier = Modifier.fillMaxSize()) { Text(key.toString()) } }
            }
        }

        composeTestRule.onNodeWithText(first).assertExists()

        // 1. Start forward navigation and advance halfway (500ms / 1000ms).
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { backStack.add(second) }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.waitForIdle()

        val secondMidForward =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot
        assertWithMessage("second should be sliding in from the end during forward navigation")
            .that(secondMidForward.x)
            .isGreaterThan(0f)

        // 2. Start a predictive back gesture during the ongoing forward transition.
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.1f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.9f,
                    touchX = 0.1f,
                    touchY = 0.1f,
                )
            )
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        // Allow the interrupted forward animation to settle.
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.waitForIdle()

        val secondDuringGesture =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot

        // The exiting scene should follow predictivePopTransitionSpec (slide down), not the stale
        // forward transitionSpec (slideOutOfContainer(Start), i.e. negative x).
        assertWithMessage(
                "second should not slide out toward Start via the stale forward transitionSpec " +
                    "(midForward=$secondMidForward, duringGesture=$secondDuringGesture)"
            )
            .that(secondDuringGesture.x)
            .isAtLeast(0f)
        assertWithMessage(
                "second should slide down per predictivePopTransitionSpec " +
                    "(midForward=$secondMidForward, duringGesture=$secondDuringGesture)"
            )
            .that(secondDuringGesture.y)
            .isGreaterThan(0f)

        return PredictiveBackDuringForwardAnimation(input, secondDuringGesture)
    }

    @Test
    fun testPredictivePopTransformSpec() {
        val input = DirectNavigationEventInput()
        lateinit var backStack: MutableList<Any>
        var lastObservedSwipeEdge = NavigationEvent.EDGE_NONE

        composeTestRule.setContent {
            val navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            DisposableEffect(navEventDispatcher) {
                navEventDispatcher.addInput(input)
                onDispose { navEventDispatcher.removeInput(input) }
            }
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(
                backStack = backStack,
                popTransitionSpec = {
                    slideInHorizontally(
                        animationSpec = tween(500, easing = LinearEasing),
                        initialOffsetX = { -it / 2 },
                    ) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(500, easing = LinearEasing),
                            targetOffsetX = { it },
                        )
                },
                predictivePopTransformSpec = { backEvent ->
                    val initialTouchY = backEvent().touchY
                    MutableContentTransform {
                        initialContentTransform {
                            val event = backEvent()
                            lastObservedSwipeEdge = event.swipeEdge
                            offset =
                                IntOffset(
                                    x = (event.progress * 200f).toInt(),
                                    y = ((event.touchY - initialTouchY) * 100f).toInt(),
                                )
                        }
                        targetContentTransform {
                            val event = backEvent()
                            offset = IntOffset(x = ((-1f + event.progress) * 100f).toInt(), y = 0)
                        }
                    }
                },
            ) { key ->
                NavEntry(key) { Box(Modifier.fillMaxSize()) { Text(key.toString()) } }
            }
        }

        composeTestRule.waitForIdle()

        // Start predictive back gesture so initialTouchY (10f) is captured on gesture start,
        // then progress to 0.5f with vertical touch delta (touchY = 11f)
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_RIGHT,
                    progress = 0.1f,
                    touchX = 10f,
                    touchY = 10f,
                )
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnIdle {
            input.backProgressed(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_RIGHT,
                    progress = 0.5f,
                    touchX = 50f,
                    touchY = 11f,
                )
            )
        }
        composeTestRule.waitForIdle()

        assertThat(lastObservedSwipeEdge).isEqualTo(NavigationEvent.EDGE_RIGHT)
        val secondPos = composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot
        val firstPos = composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot
        assertThat(secondPos.x).isEqualTo(100f)
        assertThat(secondPos.y).isEqualTo(100f)
        assertThat(firstPos.x).isEqualTo(-50f)

        // Cancel first and verify second restores to resting position
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x)
            .isEqualTo(0f)
        composeTestRule.onNodeWithText(first).assertDoesNotExist()

        // Start again and commit gesture to verify handoff to popTransitionSpec
        composeTestRule.runOnIdle {
            input.backStarted(
                NavigationEvent(
                    swipeEdge = NavigationEvent.EDGE_LEFT,
                    progress = 0.4f,
                    touchX = 10f,
                    touchY = 20f,
                )
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { input.backCompleted() }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(first).isDisplayed()).isTrue()
        composeTestRule.onNodeWithText(second).assertDoesNotExist()
    }

    @Test
    fun testPredictivePopTransformMetadataPrecedence() {
        val input = DirectNavigationEventInput()
        lateinit var backStack: MutableList<String>
        var transformKeyEnabled by mutableStateOf(true)
        var transitionKeyEnabled by mutableStateOf(true)

        composeTestRule.setContent {
            val navEventDispatcher =
                LocalNavigationEventDispatcherOwner.current!!.navigationEventDispatcher
            DisposableEffect(navEventDispatcher) {
                navEventDispatcher.addInput(input)
                onDispose { navEventDispatcher.removeInput(input) }
            }
            backStack = remember { mutableStateListOf(first, second) }
            NavDisplay(
                backStack = backStack,
                predictivePopTransformSpec = { backEvent ->
                    MutableContentTransform {
                        initialContentTransform {
                            offset = IntOffset(x = (backEvent().progress * 100f).toInt(), y = 0)
                        }
                    }
                },
                onBack = { backStack.removeAt(backStack.lastIndex) },
            ) { key ->
                when (key) {
                    first -> NavEntry(first) { Box(Modifier.fillMaxSize()) { Text(first) } }
                    second ->
                        NavEntry(
                            second,
                            metadata =
                                metadata {
                                    put(NavDisplay.PredictivePopTransitionKey) {
                                        if (transitionKeyEnabled) {
                                            slideInHorizontally { 0 } togetherWith
                                                slideOutHorizontally(
                                                    animationSpec =
                                                        tween(100, easing = LinearEasing)
                                                ) {
                                                    200
                                                }
                                        } else {
                                            null
                                        }
                                    }
                                } +
                                    NavDisplay.predictivePopTransformSpec { backEvent ->
                                        if (transformKeyEnabled) {
                                            MutableContentTransform {
                                                initialContentTransform {
                                                    offset =
                                                        IntOffset(
                                                            x =
                                                                (backEvent().progress * 300f)
                                                                    .toInt(),
                                                            y = 0,
                                                        )
                                                }
                                            }
                                        } else {
                                            null
                                        }
                                    },
                        ) {
                            Box(Modifier.fillMaxSize()) { Text(second) }
                        }
                    else -> error("Invalid key passed")
                }
            }
        }

        // Case 1: Both Scene.metadata[PredictivePopTransformKey] and
        // Scene.metadata[PredictivePopTransitionKey] are active ->
        // uses transform from Scene.metadata[PredictivePopTransformKey] (0.5 * 300 = 150)
        composeTestRule.runOnIdle {
            input.backStarted(NavigationEvent(progress = 0.5f))
            input.backProgressed(NavigationEvent(progress = 0.5f))
        }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x)
            .isEqualTo(150f)
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.waitForIdle()

        // Case 2: Scene.metadata[PredictivePopTransformKey] returns null while
        // Scene.metadata[PredictivePopTransitionKey] is active ->
        // falls back to Scene.metadata[PredictivePopTransitionKey] converted via
        // toMutableTransform (0.5 * 200 = 100)
        composeTestRule.runOnIdle { transformKeyEnabled = false }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            input.backStarted(NavigationEvent(progress = 0.5f))
            input.backProgressed(NavigationEvent(progress = 0.5f))
        }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x)
            .isEqualTo(100f)
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.waitForIdle()

        // Case 3: Both Scene.metadata keys return null ->
        // falls back to NavDisplay default predictivePopTransformSpec (0.5 * 100 = 50)
        composeTestRule.runOnIdle { transitionKeyEnabled = false }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            input.backStarted(NavigationEvent(progress = 0.5f))
            input.backProgressed(NavigationEvent(progress = 0.5f))
        }
        composeTestRule.waitForIdle()
        assertThat(composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot.x)
            .isEqualTo(50f)
        composeTestRule.runOnIdle { input.backCancelled() }
        composeTestRule.waitForIdle()
    }
}
