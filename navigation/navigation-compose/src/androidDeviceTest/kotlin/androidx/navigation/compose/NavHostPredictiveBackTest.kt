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

package androidx.navigation.compose

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.testing.TestNavigationEventDispatcherOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class NavHostPredictiveBackTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun testNavHostAnimations() {
        lateinit var navController: NavHostController
        val owner = TestNavigationEventDispatcherOwner()

        composeTestRule.setContent {
            navController = rememberNavController()
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavHost(navController, startDestination = first) {
                    composable(first) { BasicText(first) }
                    composable(second) { BasicText(second) }
                }
            }
        }

        val firstEntry = navController.currentBackStackEntry

        composeTestRule.runOnIdle {
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.RESUMED)
        }

        composeTestRule.runOnIdle { navController.navigate(second) }

        assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.CREATED)
        assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
            .isEqualTo(Lifecycle.State.STARTED)

        composeTestRule.runOnIdle {
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.CREATED)
            assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
                .isEqualTo(Lifecycle.State.RESUMED)
        }

        val secondEntry = navController.currentBackStackEntry

        composeTestRule.runOnIdle {
            owner.navigationEventInput.backStarted(NavigationEvent(progress = 0.1F))
        }

        composeTestRule.waitForIdle()

        assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
            .isEqualTo(Lifecycle.State.STARTED)
        assertThat(navController.previousBackStackEntry?.lifecycle?.currentState)
            .isEqualTo(Lifecycle.State.STARTED)

        composeTestRule.runOnIdle {
            owner.navigationEventInput.backProgressed(NavigationEvent(progress = 0.5F))
        }

        assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
            .isEqualTo(Lifecycle.State.STARTED)
        assertThat(secondEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.STARTED)

        composeTestRule.runOnIdle { owner.navigationEventInput.backCancelled() }

        composeTestRule.runOnIdle {
            assertThat(secondEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.RESUMED)
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.CREATED)
        }
    }

    @Test
    fun testDisabledInSameFramePredictiveBack() {
        lateinit var navController: NavHostController
        val owner = TestNavigationEventDispatcherOwner()

        composeTestRule.setContent {
            navController = rememberNavController()
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavHost(navController, startDestination = first) {
                    composable(first) { BasicText(first) }
                    composable(second) { BasicText(second) }
                }
            }
        }

        val firstEntry = navController.currentBackStackEntry

        composeTestRule.runOnIdle {
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.RESUMED)
        }

        composeTestRule.runOnIdle { navController.navigate(second) }

        assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.CREATED)
        assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
            .isEqualTo(Lifecycle.State.STARTED)

        composeTestRule.runOnIdle {
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.CREATED)
            assertThat(navController.currentBackStackEntry?.lifecycle?.currentState)
                .isEqualTo(Lifecycle.State.RESUMED)
        }

        val secondEntry = navController.currentBackStackEntry

        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.runOnIdle {
            navController.popBackStack()
            owner.navigationEventInput.backStarted(NavigationEvent(progress = 0.1F))
            owner.navigationEventInput.backCompleted()
        }

        composeTestRule.mainClock.autoAdvance = true

        composeTestRule.runOnIdle {
            assertThat(firstEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.RESUMED)
            assertThat(secondEntry?.lifecycle?.currentState).isEqualTo(Lifecycle.State.DESTROYED)
        }
    }

    // Regression tests for b/553963040: a predictive back gesture started during an ongoing forward
    // transition must use the predictive pop transitions instead of the stale forward ones, both
    // while the gesture is in progress and after it is cancelled or completed.
    @Test
    fun testPredictiveBackDuringForwardAnimationUsesPredictivePopExitTransition() {
        val (owner, navController) = startPredictiveBackDuringForwardAnimation()

        // Cancel the gesture and verify it settles back on second.
        composeTestRule.runOnIdle { owner.navigationEventInput.backCancelled() }
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertThat(navController.currentDestination?.route).isEqualTo(second)
    }

    @Test
    fun testPredictiveBackDuringForwardAnimationCompletedUsesPopExitTransition() {
        val (owner, navController, secondDuringGesture) =
            startPredictiveBackDuringForwardAnimation()

        // Complete the gesture. second should keep exiting along the pop transition (slide down),
        // rather than snapping back or sliding out toward Start via the stale forward
        // exitTransition.
        composeTestRule.runOnIdle { owner.navigationEventInput.backCompleted() }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeBy(100)
        composeTestRule.waitForIdle()
        val secondAfterCommit =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot
        assertWithMessage(
                "second should not slide out toward Start via the stale forward exitTransition " +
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
        assertThat(navController.currentDestination?.route).isEqualTo(first)
        composeTestRule.onNodeWithText(second).assertDoesNotExist()
        val firstSettled = composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot
        assertThat(firstSettled.x).isEqualTo(0f)
        assertThat(firstSettled.y).isEqualTo(0f)
    }

    private data class PredictiveBackDuringForwardAnimation(
        val owner: TestNavigationEventDispatcherOwner,
        val navController: NavHostController,
        val secondDuringGesture: Offset,
    )

    /**
     * Starts a forward navigation from first to second that slides horizontally, then starts a
     * predictive back gesture (progress 0.9) halfway through it, and verifies both destinations
     * follow the predictive pop transitions while the gesture is in progress.
     */
    private fun startPredictiveBackDuringForwardAnimation(): PredictiveBackDuringForwardAnimation {
        lateinit var navController: NavHostController
        val owner = TestNavigationEventDispatcherOwner()
        val forwardSpec = tween<IntOffset>(1000, easing = LinearEasing)
        val predictiveSpec = tween<IntOffset>(1000, easing = LinearEasing)

        composeTestRule.setContent {
            navController = rememberNavController()
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavHost(
                    navController,
                    startDestination = first,
                    // Forward navigation slides horizontally.
                    enterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            forwardSpec,
                        )
                    },
                    exitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            forwardSpec,
                        )
                    },
                    // Pop and predictive pop slide vertically, so they're distinguishable from a
                    // stale
                    // forward slideOutOfContainer(Start), which would move content to negative x.
                    popEnterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            predictiveSpec,
                        )
                    },
                    popExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            predictiveSpec,
                        )
                    },
                    predictivePopEnterTransition = {
                        slideIntoContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            predictiveSpec,
                        )
                    },
                    predictivePopExitTransition = {
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Down,
                            predictiveSpec,
                        )
                    },
                ) {
                    composable(first) { Box(Modifier.fillMaxSize()) { BasicText(first) } }
                    composable(second) { Box(Modifier.fillMaxSize()) { BasicText(second) } }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Start forward navigation and advance halfway (500ms / 1000ms).
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.runOnIdle { navController.navigate(second) }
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
            owner.navigationEventInput.backStarted(NavigationEvent(progress = 0.1F))
            owner.navigationEventInput.backProgressed(NavigationEvent(progress = 0.9F))
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.mainClock.advanceTimeByFrame()
        // Allow the interrupted forward animation's initial values to settle.
        composeTestRule.mainClock.advanceTimeBy(600)
        composeTestRule.waitForIdle()

        val secondDuringGesture =
            composeTestRule.onNodeWithText(second).fetchSemanticsNode().positionInRoot

        // The exiting destination should follow predictivePopExitTransition (slide down), not the
        // stale forward exitTransition (slideOutOfContainer(Start), i.e. negative x).
        assertWithMessage(
                "second should not slide out toward Start via the stale forward exitTransition " +
                    "(midForward=$secondMidForward, duringGesture=$secondDuringGesture)"
            )
            .that(secondDuringGesture.x)
            .isAtLeast(0f)
        assertWithMessage(
                "second should slide down per predictivePopExitTransition " +
                    "(midForward=$secondMidForward, duringGesture=$secondDuringGesture)"
            )
            .that(secondDuringGesture.y)
            .isGreaterThan(0f)

        // The destination being returned to was mid-exit (negative x) when the gesture started. It
        // should seek back into view following predictivePopEnterTransition, rather than snapping
        // into place via the default spring.
        val firstDuringGesture =
            composeTestRule.onNodeWithText(first).fetchSemanticsNode().positionInRoot
        assertWithMessage(
                "first should still be returning into view during the gesture instead of " +
                    "snapping into place (duringGesture=$firstDuringGesture)"
            )
            .that(firstDuringGesture.x)
            .isLessThan(0f)

        return PredictiveBackDuringForwardAnimation(owner, navController, secondDuringGesture)
    }

    @Test
    fun testImmediateBackAfterNavigateBeforeRecomposition() {
        lateinit var navController: NavHostController
        val owner = TestNavigationEventDispatcherOwner()

        composeTestRule.setContent {
            navController = rememberNavController()
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                NavHost(navController, startDestination = first) {
                    composable(first) { BasicText(first) }
                    composable(second) { BasicText(second) }
                }
            }
        }

        composeTestRule.runOnIdle {
            assertThat(owner.navigationEventInput.hasEnabledHandlers).isFalse()
            navController.navigate(second)
            // Back handling must be enabled synchronously before the next recomposition.
            assertThat(owner.navigationEventInput.hasEnabledHandlers).isTrue()
            owner.navigationEventInput.backCompleted()
        }

        composeTestRule.waitForIdle()
        assertThat(owner.onBackCompletedFallbackInvocations).isEqualTo(0)
        assertThat(navController.currentDestination?.route).isEqualTo(first)
        assertThat(owner.navigationEventInput.hasEnabledHandlers).isFalse()
    }
}

private const val first = "first"
private const val second = "second"
