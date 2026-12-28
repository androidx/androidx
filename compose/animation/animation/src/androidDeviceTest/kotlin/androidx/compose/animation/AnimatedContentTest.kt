/*
 * Copyright 2021 The Android Open Source Project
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

@file:OptIn(ExperimentalAnimationApi::class)

package androidx.compose.animation

import android.annotation.SuppressLint
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InternalAnimationApi
import androidx.compose.animation.core.InterruptionAwareAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import leakcanary.DetectLeaksAfterTestSuccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class AnimatedContentTest {
    val rule = createComposeRule()

    // Detect leaks BEFORE and AFTER compose rule work
    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(DetectLeaksAfterTestSuccess()).around(rule)

    @Test
    fun testInterruptionAfterExitFinishedRecoversExitState() {
        // This test specifically verifies that when an exit transition finishes and its layout
        // is temporarily removed from the composition, an interruption (reversing back to the
        // exiting state) correctly recovers the exit state and animates back from the interrupted
        // position instead of snapping.
        var target by mutableStateOf(1)
        var offset1: Offset? = null

        rule.mainClock.autoAdvance = false

        rule.setContent {
            AnimatedContent(
                targetState = target,
                transitionSpec = {
                    if (targetState == 2) {
                        // 1 exits fast (100ms) to -100, 2 enters slow (500ms)
                        ContentTransform(
                            targetContentEnter = slideInHorizontally(tween(500)) { it },
                            initialContentExit = slideOutHorizontally(tween(100)) { -it },
                        )
                    } else {
                        // Interrupted to 1: 1 enters slow (500ms), 2 exits fast (100ms)
                        ContentTransform(
                            targetContentEnter = slideInHorizontally(tween(500)) { -it },
                            initialContentExit = slideOutHorizontally(tween(100)) { it },
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { state ->
                Box(
                    Modifier.size(100.dp).onGloballyPositioned {
                        if (state == 1) {
                            offset1 = it.positionInRoot()
                        }
                    }
                )
            }
        }

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        val initialOffset1 = offset1!!
        assertEquals(0f, initialOffset1.x)

        // Change to B
        target = 2

        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        // A exits in 100ms. Advance clock by 150ms. A's exit finishes. A's layout is disposed,
        // but its child transition remains alive because B's enter animation takes 500ms.
        rule.mainClock.advanceTimeBy(150)
        rule.waitForIdle()

        // Interrupt back to A.
        target = 1

        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()

        // Advance slightly. A should be animating back in.
        rule.mainClock.advanceTimeBy(50)
        rule.waitForIdle()

        // Since A was at -100 when its exit finished, and we interrupted,
        // it should resume from -100 and start moving towards 0.
        // It should NOT instantly snap to 0.
        assertTrue(
            "offset1 x (${offset1?.x}) should be less than 0, indicating an ongoing animation from -100",
            offset1!!.x < -10f,
        )
    }

    @Test
    fun AnimatedContentSizeTransformTest() {
        val size1 = 40
        val size2 = 200
        val testModifier by mutableStateOf(TestModifier())
        val transitionState = MutableTransitionState(true)
        var playTimeMillis by mutableStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val transition = rememberTransition(transitionState)
                playTimeMillis = (transition.playTimeNanos / 1_000_000L).toInt()
                transition.AnimatedContent(
                    testModifier,
                    transitionSpec = {
                        if (true isTransitioningTo false) {
                            fadeIn() togetherWith
                                fadeOut() using
                                SizeTransform { initialSize, targetSize ->
                                    keyframes {
                                        durationMillis = 320
                                        IntSize(targetSize.width, initialSize.height) at
                                            160 using
                                            LinearEasing
                                        targetSize at 320 using LinearEasing
                                    }
                                }
                        } else {
                            fadeIn() togetherWith
                                fadeOut() using
                                SizeTransform { _, _ ->
                                    tween(durationMillis = 80, easing = LinearEasing)
                                }
                        }
                    },
                ) {
                    if (it) {
                        Box(modifier = Modifier.size(size = size1.dp))
                    } else {
                        Box(modifier = Modifier.size(size = size2.dp))
                    }
                }
            }
        }
        rule.runOnIdle {
            assertEquals(40, testModifier.height)
            assertEquals(40, testModifier.width)
            assertTrue(transitionState.targetState)
            transitionState.targetState = false
        }

        // Transition from item1 to item2 in 320ms, animating to full width in the first 160ms
        // then full height in the next 160ms
        while (transitionState.currentState != transitionState.targetState) {
            rule.runOnIdle {
                if (playTimeMillis <= 160) {
                    assertEquals(playTimeMillis + 40, testModifier.width)
                    assertEquals(40, testModifier.height)
                } else {
                    assertEquals(200, testModifier.width)
                    assertEquals(playTimeMillis - 120, testModifier.height)
                }
            }
            rule.mainClock.advanceTimeByFrame()
        }

        rule.runOnIdle {
            assertEquals(200, testModifier.width)
            assertEquals(200, testModifier.height)
            transitionState.targetState = true
        }

        // Transition from item2 to item1 in 80ms
        while (transitionState.currentState != transitionState.targetState) {
            rule.runOnIdle {
                if (playTimeMillis <= 80) {
                    assertEquals(200 - playTimeMillis * 2, testModifier.width)
                    assertEquals(200 - playTimeMillis * 2, testModifier.height)
                }
            }
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @OptIn(InternalAnimationApi::class)
    @Test
    fun AnimatedContentSizeTransformEmptyComposableTest() {
        val size1 = 160
        val testModifier by mutableStateOf(TestModifier())
        val transitionState = MutableTransitionState(true)
        var playTimeMillis by mutableStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val transition = rememberTransition(transitionState)
                playTimeMillis = (transition.playTimeNanos / 1_000_000L).toInt()
                transition.AnimatedContent(
                    testModifier,
                    transitionSpec = {
                        EnterTransition.None togetherWith
                            ExitTransition.None using
                            SizeTransform { _, _ ->
                                tween(durationMillis = 160, easing = LinearEasing)
                            }
                    },
                ) {
                    if (it) {
                        Box(modifier = Modifier.size(size = size1.dp))
                    }
                    // Empty composable for it == false
                }
            }
        }
        rule.runOnIdle {
            assertEquals(160, testModifier.height)
            assertEquals(160, testModifier.width)
            assertTrue(transitionState.targetState)
            transitionState.targetState = false
        }

        // Transition from item1 to item2 in 320ms, animating to full width in the first 160ms
        // then full height in the next 160ms
        while (transitionState.currentState != transitionState.targetState) {
            rule.runOnIdle {
                assertEquals(160 - playTimeMillis, testModifier.width)
                assertEquals(160 - playTimeMillis, testModifier.height)
            }
            rule.mainClock.advanceTimeByFrame()
        }

        // Now there's only an empty composable
        rule.runOnIdle {
            assertEquals(0, testModifier.width)
            assertEquals(0, testModifier.height)
            transitionState.targetState = true
        }

        // Transition from item2 to item1 in 80ms
        while (transitionState.currentState != transitionState.targetState) {
            rule.runOnIdle {
                assertEquals(playTimeMillis, testModifier.width)
                assertEquals(playTimeMillis, testModifier.height)
            }
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @OptIn(InternalAnimationApi::class)
    @Test
    fun AnimatedContentContentAlignmentTest() {
        val size1 = IntSize(80, 80)
        val size2 = IntSize(160, 240)
        val testModifier by mutableStateOf(TestModifier())
        var offset1 by mutableStateOf(Offset.Zero)
        var offset2 by mutableStateOf(Offset.Zero)
        var playTimeMillis by mutableStateOf(0)
        val transitionState = MutableTransitionState(true)
        val alignment =
            listOf(
                Alignment.TopStart,
                Alignment.BottomStart,
                Alignment.Center,
                Alignment.BottomEnd,
                Alignment.TopEnd,
            )
        var contentAlignment by mutableStateOf(Alignment.TopStart)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val transition = rememberTransition(transitionState)
                playTimeMillis = (transition.playTimeNanos / 1_000_000L).toInt()
                transition.AnimatedContent(
                    testModifier,
                    contentAlignment = contentAlignment,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(durationMillis = 80)) togetherWith
                            fadeOut(animationSpec = tween(durationMillis = 80)) using
                            SizeTransform { _, _ ->
                                tween(durationMillis = 80, easing = LinearEasing)
                            }
                    },
                ) {
                    if (it) {
                        Box(
                            modifier =
                                Modifier.onGloballyPositioned { offset1 = it.positionInRoot() }
                                    .size(size1.width.dp, size1.height.dp)
                        )
                    } else {
                        Box(
                            modifier =
                                Modifier.onGloballyPositioned { offset2 = it.positionInRoot() }
                                    .size(size2.width.dp, size2.height.dp)
                        )
                    }
                }
            }
        }

        rule.mainClock.autoAdvance = false

        alignment.forEach {
            rule.runOnIdle {
                assertEquals(80, testModifier.height)
                assertEquals(80, testModifier.width)
                assertTrue(transitionState.targetState)
                contentAlignment = it
            }

            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            rule.runOnIdle { transitionState.targetState = false }

            // Transition from item1 to item2 in 320ms, animating to full width in the first 160ms
            // then full height in the next 160ms
            while (transitionState.currentState != transitionState.targetState) {
                rule.runOnIdle {
                    val space = IntSize(testModifier.width, testModifier.height)
                    val position1 = it.align(size1, space, LayoutDirection.Ltr)
                    val position2 = it.align(size2, space, LayoutDirection.Ltr)
                    if (playTimeMillis < 80) {
                        // This gets removed when the animation is finished at 80ms
                        assertEquals(
                            position1,
                            IntOffset(offset1.x.roundToInt(), offset1.y.roundToInt()),
                        )
                    }
                    if (playTimeMillis > 0) {
                        assertEquals(
                            position2,
                            IntOffset(offset2.x.roundToInt(), offset2.y.roundToInt()),
                        )
                    }
                }
                rule.mainClock.advanceTimeByFrame()
            }

            rule.runOnIdle {
                assertEquals(size2.width, testModifier.width)
                assertEquals(size2.height, testModifier.height)
                // After the animation the size should be the same as parent, offset should be 0
                assertEquals(offset2, Offset.Zero)
                transitionState.targetState = true
            }

            // Transition from item2 to item1 in 80ms
            while (transitionState.currentState != transitionState.targetState) {
                rule.runOnIdle {
                    val space = IntSize(testModifier.width, testModifier.height)
                    val position1 = it.align(size1, space, LayoutDirection.Ltr)
                    val position2 = it.align(size2, space, LayoutDirection.Ltr)
                    if (playTimeMillis > 0) {
                        assertEquals(
                            position1,
                            IntOffset(offset1.x.roundToInt(), offset1.y.roundToInt()),
                        )
                    }
                    if (playTimeMillis < 80) {
                        assertEquals(
                            position2,
                            IntOffset(offset2.x.roundToInt(), offset2.y.roundToInt()),
                        )
                    }
                }
                rule.mainClock.advanceTimeByFrame()
            }

            rule.runOnIdle {
                assertEquals(size1.width, testModifier.width)
                assertEquals(size1.height, testModifier.height)
                // After the animation the size should be the same as parent, offset should be 0
                assertEquals(offset1, Offset.Zero)
            }
        }
    }

    @Test
    fun AnimatedContentSlideInAndOutOfContainerTest() {
        val transitionState = MutableTransitionState(true)
        // LinearEasing is required to ensure the animation doesn't reach final values before the
        // duration.
        val animSpec = tween<IntOffset>(200, easing = LinearEasing)
        lateinit var trueTransition: Transition<EnterExitState>
        lateinit var falseTransition: Transition<EnterExitState>
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                @Suppress("UpdateTransitionLabel")
                val rootTransition = rememberTransition(transitionState)
                rootTransition.AnimatedContent(
                    transitionSpec = {
                        if (true isTransitioningTo false) {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.Start,
                                animSpec,
                            ) togetherWith
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Start,
                                    animSpec,
                                )
                        } else {
                            slideIntoContainer(
                                AnimatedContentTransitionScope.SlideDirection.End,
                                animSpec,
                            ) togetherWith
                                slideOutOfContainer(
                                    towards = AnimatedContentTransitionScope.SlideDirection.End,
                                    animSpec,
                                )
                        }
                    }
                ) { target ->
                    if (target) {
                        trueTransition = transition
                    } else {
                        falseTransition = transition
                    }
                    Box(Modifier.requiredSize(200.dp).testTag(target.toString()))
                }
            }
        }

        // Kick off the first animation.
        transitionState.targetState = false
        // The initial composition creates the transition…
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("true").assertExists()
        rule.onNodeWithTag("false").assertExists()
        // …but the animation won't actually start until one frame later.
        rule.mainClock.advanceTimeByFrame()
        assertThat(trueTransition.animations).isNotEmpty()
        assertThat(falseTransition.animations).isNotEmpty()

        // Loop to ensure the content is offset correctly at each frame.
        var trueAnim = trueTransition.animations[0]
        var falseAnim = falseTransition.animations[0]
        assertThat(transitionState.currentState).isTrue()
        while (transitionState.currentState) {
            // True is leaving: it should start at 0 and slide out to -200.
            assertThat(trueAnim.value).isEqualTo(IntOffset(-trueTransition.playTimeMillis, 0))
            // False is entering: it should start at 200 and slide in to 0.
            assertThat(falseAnim.value)
                .isEqualTo(IntOffset(200 - falseTransition.playTimeMillis, 0))
            rule.mainClock.advanceTimeByFrame()
        }
        // The animation should remove the newly-hidden node from the composition.
        rule.onNodeWithTag("true").assertDoesNotExist()

        // Kick off the second transition.
        transitionState.targetState = true
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag("true").assertExists()
        rule.onNodeWithTag("false").assertExists()
        rule.mainClock.advanceTimeByFrame()
        assertThat(trueTransition.animations).isNotEmpty()

        trueAnim = trueTransition.animations[0]
        falseAnim = falseTransition.animations[0]
        assertThat(transitionState.currentState).isFalse()
        while (!transitionState.currentState) {
            // True is entering, it should start at -200 and slide in to 0.
            assertThat(trueAnim.value).isEqualTo(IntOffset(trueTransition.playTimeMillis - 200, 0))
            // False is leaving, it should start at 0 and slide out to 200.
            assertThat(falseAnim.value).isEqualTo(IntOffset(falseTransition.playTimeMillis, 0))
            rule.mainClock.advanceTimeByFrame()
        }
        rule.onNodeWithTag("false").assertDoesNotExist()
    }

    @Test
    fun AnimatedContentWithContentKey() {
        var targetState by mutableStateOf(1)
        var actualIncomingPosition: Offset? = null
        var actualOutgoingPosition: Offset? = null
        var targetPosition: Offset? = null
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                AnimatedContent(
                    targetState,
                    Modifier.onGloballyPositioned { targetPosition = it.positionInRoot() },
                    transitionSpec = {
                        slideInHorizontally { -200 } togetherWith
                            slideOutHorizontally(snap()) { 200 } + fadeOut(tween(200))
                    },
                    contentKey = { it > 3 },
                ) { target ->
                    Box(
                        Modifier.requiredSize(200.dp).onGloballyPositioned {
                            if (target == targetState) {
                                actualIncomingPosition = it.localToRoot(Offset.Zero)
                            } else {
                                actualOutgoingPosition = it.localToRoot(Offset.Zero)
                            }
                        }
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            repeat(3) {
                // Check that no animation happens until the content key changes
                assertEquals(targetPosition, actualIncomingPosition)
                assertNotNull(actualIncomingPosition)
                assertNull(actualOutgoingPosition)
                targetState++
            }
        }

        rule.runOnIdle {
            // Check that animation happened because targetState going from 3 to 4 caused the
            // resulting key to change
            assertEquals(targetPosition, actualIncomingPosition)
            assertNotNull(actualIncomingPosition)
            assertEquals(
                targetPosition!!.copy(x = targetPosition!!.x + 200),
                actualOutgoingPosition,
            )
        }
    }

    // This test uses a Scaffold around a TabRow setup to reproduce a scenario where tabs' lookahead
    // measurements will be invalidated right before placement, to ensure the correctness of the
    // impl that lookahead remeasures children right before layout.
    @Test
    fun AnimatedContentWithSubcomposition() {
        var target by mutableStateOf(true)
        rule.setContent {
            AnimatedContent(target) {
                if (it) {
                    Scaffold(
                        Modifier.fillMaxSize().testTag(""),
                        topBar = {},
                        floatingActionButton = {},
                    ) {
                        SecondaryTabRow(selectedTabIndex = 0) {
                            repeat(15) { Text(it.toString(), Modifier.width(100.dp)) }
                        }
                    }
                    Box(Modifier.fillMaxSize().background(Color.Blue)) { Text(text = "test") }
                } else {
                    Box(Modifier.size(200.dp))
                }
            }
        }

        rule.runOnIdle { target = !target }
        rule.waitForIdle()
        rule.runOnIdle { target = !target }
        rule.waitForIdle()
    }

    @Test
    fun AnimatedContentWithKeysTest() {
        var targetState by mutableStateOf(1)
        val list = mutableListOf<Int>()
        rule.setContent {
            val transition = updateTransition(targetState)
            val holder = rememberSaveableStateHolder()
            transition.AnimatedContent(contentKey = { it > 2 }) {
                if (it <= 2) {
                    holder.SaveableStateProvider(11) {
                        var count by rememberSaveable { mutableStateOf(0) }
                        LaunchedEffect(Unit) { list.add(++count) }
                    }
                }
                Box(Modifier.requiredSize(200.dp))
            }
            LaunchedEffect(Unit) {
                assertFalse(transition.isRunning)
                targetState = 2
                withFrameMillis {
                    assertFalse(transition.isRunning)
                    assertEquals(1, transition.currentState)
                    assertEquals(1, transition.targetState)

                    // This state change should now cause an animation
                    targetState = 3
                }
                withFrameMillis { assertTrue(transition.isRunning) }
            }
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(1, list.size)
            assertEquals(1, list[0])
            targetState = 1
        }

        rule.runOnIdle {
            // Check that save worked
            assertEquals(2, list.size)
            assertEquals(1, list[0])
            assertEquals(2, list[1])
        }
    }

    @Test
    fun AnimatedContentWithInterruption() {
        var flag by mutableStateOf(true)
        var rootCoords: LayoutCoordinates? = null
        rule.setContent {
            AnimatedContent(
                targetState = flag,
                modifier = Modifier.onGloballyPositioned { rootCoords = it },
                transitionSpec = {
                    if (targetState) {
                        fadeIn(tween(2000)) togetherWith
                            slideOut(tween(2000)) { fullSize ->
                                IntOffset(0, fullSize.height / 2)
                            } + fadeOut(tween(2000))
                    } else {
                        fadeIn(tween(2000)) togetherWith fadeOut(tween(2000))
                    }
                },
            ) { state ->
                if (state) {
                    Box(
                        modifier =
                            Modifier.onGloballyPositioned {
                                    assertEquals(
                                        Offset.Zero,
                                        rootCoords!!.localPositionOf(it, Offset.Zero),
                                    )
                                }
                                .fillMaxSize()
                                .background(Color.Green)
                    )
                } else {
                    LaunchedEffect(key1 = Unit) {
                        delay(200)
                        assertFalse(flag)
                        assertTrue(transition.isRunning)
                        // Interrupt
                        flag = true
                    }
                    Box(
                        modifier =
                            Modifier.onGloballyPositioned {
                                    assertEquals(
                                        Offset.Zero,
                                        rootCoords!!.localPositionOf(it, Offset.Zero),
                                    )
                                }
                                .fillMaxSize()
                                .background(Color.Red)
                    )
                }
            }
        }
        rule.runOnIdle { flag = false }
    }

    @Test
    fun testExitHold() {
        var target by mutableStateOf(true)
        var box1Disposed = false
        var box2EnterFinished = false
        rule.setContent {
            AnimatedContent(
                targetState = target,
                transitionSpec = {
                    fadeIn(tween(200)) togetherWith
                        fadeOut(tween(5)) + ExitTransition.KeepUntilTransitionsFinished
                },
            ) {
                if (it) {
                    Box(Modifier.size(200.dp)) {
                        DisposableEffect(key1 = Unit) { onDispose { box1Disposed = true } }
                    }
                } else {
                    Box(Modifier.size(200.dp)) {
                        box2EnterFinished =
                            transition.targetState == transition.currentState &&
                                transition.targetState == EnterExitState.Visible
                    }
                }
            }
        }

        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { target = !target }

        rule.waitForIdle()
        repeat(10) {
            rule.mainClock.advanceTimeByFrame()
            assertFalse(box1Disposed)
            assertFalse(box2EnterFinished)
        }

        repeat(10) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertEquals(box1Disposed, box2EnterFinished)
        }

        assertTrue(box1Disposed)
        assertTrue(box2EnterFinished)
    }

    @Test
    fun testRightEnterExitTransitionIsChosenDuringInterruption() {
        var flag by mutableStateOf(false)
        var fixedPosition: Offset? = null
        var slidePosition: Offset? = null
        rule.setContent {
            AnimatedContent(
                targetState = flag,
                label = "",
                transitionSpec = {
                    if (false isTransitioningTo true) {
                        ContentTransform(
                            targetContentEnter = EnterTransition.None,
                            initialContentExit =
                                slideOutOfContainer(
                                    AnimatedContentTransitionScope.SlideDirection.Start,
                                    animationSpec = tween(durationMillis = 500),
                                ),
                            targetContentZIndex = -1.0f,
                            sizeTransform = SizeTransform(clip = false),
                        )
                    } else {
                        ContentTransform(
                            targetContentEnter =
                                slideIntoContainer(
                                    AnimatedContentTransitionScope.SlideDirection.End
                                ),
                            initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
                            targetContentZIndex = 0.0f,
                            sizeTransform = SizeTransform(clip = false),
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { flag ->
                Spacer(
                    modifier =
                        Modifier.wrapContentSize(Alignment.Center)
                            .size(256.dp)
                            .onGloballyPositioned {
                                if (flag) {
                                    fixedPosition = it.positionInRoot()
                                } else {
                                    slidePosition = it.positionInRoot()
                                }
                            }
                )
            }
        }

        rule.runOnIdle { flag = true }
        rule.waitUntil { fixedPosition != null }
        val initialFixedPosition = fixedPosition
        // Advance 10 frames
        repeat(10) {
            val lastSlidePos = slidePosition
            rule.waitUntil { slidePosition != lastSlidePos }
            assertEquals(initialFixedPosition, fixedPosition)
        }

        // Change the target state amid transition, creating an interruption
        flag = false
        // Advance 10 frames
        repeat(10) {
            val lastSlidePos = slidePosition
            rule.waitUntil { slidePosition != lastSlidePos }
            assertEquals(initialFixedPosition, fixedPosition)
        }
        rule.waitForIdle()
    }

    @Test
    fun testExitHoldDefersUntilAllFinished() {
        var target by mutableStateOf(true)
        var box1Disposed = false
        var box2EnterFinished = false
        var transitionFinished = false
        rule.setContent {
            val outerTransition = updateTransition(targetState = target)
            transitionFinished = !outerTransition.targetState && !outerTransition.currentState
            outerTransition.AnimatedContent(
                transitionSpec = {
                    fadeIn(tween(160)) togetherWith
                        fadeOut(tween(5)) + ExitTransition.KeepUntilTransitionsFinished using
                        SizeTransform { _, _ -> tween(300) }
                }
            ) {
                if (it) {
                    Box(Modifier.size(200.dp)) {
                        DisposableEffect(key1 = Unit) { onDispose { box1Disposed = true } }
                    }
                } else {
                    Box(Modifier.size(400.dp)) {
                        box2EnterFinished =
                            transition.targetState == transition.currentState &&
                                transition.targetState == EnterExitState.Visible
                    }
                }
            }
        }

        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { target = !target }

        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        repeat(10) {
            rule.mainClock.advanceTimeByFrame()
            assertFalse(box1Disposed)
            assertFalse(box2EnterFinished)
        }

        repeat(3) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue(box2EnterFinished)
            // Enter finished, but box1 is only disposed when the transition is completely finished,
            // which includes enter, exit & size change.
            assertFalse(box1Disposed)
            assertFalse(transitionFinished)
        }

        repeat(10) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue(box2EnterFinished)
            // Enter finished, but box1 is only disposed when the transition is completely finished,
            // which includes enter, exit & size change.
            assertEquals(box1Disposed, transitionFinished)
        }

        assertTrue(box1Disposed)
        assertTrue(box2EnterFinished)
    }

    @Test
    fun AnimatedContentLookaheadTest() {
        // Test that AnimatedContent's lookahead size is its target content's lookahead size.
        // Also test that the lookahead placement for content is correct.
        val size1 = 400
        val size2 = 20
        val transitionState = MutableTransitionState(true)
        var playTimeMillis by mutableStateOf(0)
        val testModifier = TestModifier()
        var lookaheadPosition: Offset? = null
        var approachPosition: Offset? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(testModifier) {
                        val transition = rememberTransition(transitionState)
                        playTimeMillis = (transition.playTimeNanos / 1_000_000L).toInt()
                        transition.AnimatedContent(
                            transitionSpec = {
                                if (true isTransitioningTo false) {
                                    fadeIn() togetherWith
                                        fadeOut() using
                                        SizeTransform { _, _ ->
                                            tween(durationMillis = 80, easing = LinearEasing)
                                        }
                                } else {
                                    fadeIn() togetherWith
                                        fadeOut() using
                                        SizeTransform { _, _ ->
                                            tween(durationMillis = 80, easing = LinearEasing)
                                        }
                                }
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (it) {
                                Box(modifier = Modifier.size(size = size1.dp))
                            } else {
                                Box(
                                    modifier =
                                        Modifier.layout { m, c ->
                                                m.measure(c).run {
                                                    layout(width, height) {
                                                        if (isLookingAhead) {
                                                            with(this@LookaheadScope) {
                                                                lookaheadPosition =
                                                                    lookaheadScopeCoordinates
                                                                        .localLookaheadPositionOf(
                                                                            coordinates!!
                                                                        )
                                                            }
                                                        } else {
                                                            approachPosition =
                                                                lookaheadScopeCoordinates
                                                                    .localPositionOf(
                                                                        coordinates!!,
                                                                        Offset.Zero,
                                                                    )
                                                        }
                                                        place(0, 0)
                                                    }
                                                }
                                            }
                                            .size(size = size2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        rule.runOnIdle {
            assertTrue(transitionState.targetState)
            assertEquals(IntSize(size1, size1), testModifier.lookaheadSize)
            transitionState.targetState = false
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        // Transition from item1 to item2 in 320ms, animating to full width in the first 160ms
        // then full height in the next 160ms
        while (transitionState.currentState != transitionState.targetState) {
            rule.runOnIdle {
                assertEquals(IntSize(size2, size2), testModifier.lookaheadSize)
                assertNotNull(approachPosition)
                assertNotNull(lookaheadPosition)
                assertOffsetEquals(Offset(0f, 0f), lookaheadPosition!!)
            }
            rule.mainClock.advanceTimeByFrame()
        }
        rule.waitForIdle()
    }

    @SuppressLint("UnusedContentLambdaTargetStateParameter")
    @Test
    fun testSizeTransformAlwaysContinuous() {
        var large by mutableStateOf(false)
        var currentWidth: Int = 0
        var currentHeight: Int = 0
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                LookaheadScope {
                    Box(Modifier.clickable { large = !large }) {
                        AnimatedContent(
                            label = "Test",
                            modifier =
                                Modifier.animateBounds(
                                        this@LookaheadScope,
                                        if (!large) Modifier.size(200.dp)
                                        else Modifier.size(300.dp),
                                    )
                                    .layout { m, c ->
                                        m.measure(
                                                c.copy(
                                                    maxWidth = Constraints.Infinity,
                                                    maxHeight = Constraints.Infinity,
                                                )
                                            )
                                            .run {
                                                if (!isLookingAhead) {
                                                    currentWidth = width
                                                    currentHeight = height
                                                }
                                                layout(width, height) { place(0, 0) }
                                            }
                                    }
                                    .background(Color.Gray),
                            targetState = large,
                            contentKey = { true },
                            transitionSpec = { fadeIn().togetherWith(fadeOut()) },
                        ) {
                            Box(Modifier.background(Color.Black).size(200.dp, 100.dp))
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        large = true

        assertEquals(200, currentWidth)
        assertEquals(200, currentHeight)
        // Expect size to grow
        var lastWidth: Int = 200
        var lastHeight: Int = 200

        fun doFrame() {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertTrue(currentWidth >= lastWidth)
            assertTrue(currentHeight >= lastHeight)
            lastWidth = currentWidth
            lastHeight = currentHeight
        }

        repeat(5) { doFrame() }

        while (currentWidth != 300 || currentHeight != 300) {
            doFrame()
        }
    }

    @Test
    fun testTargetChangeLookaheadPlacement() {
        var lookaheadPosition1: Offset? = null
        var lookaheadPosition2: Offset? = null
        val transitionState = MutableTransitionState(true)
        var playTimeMillis by mutableStateOf(0)
        rule.setContent {
            LookaheadScope {
                val transition = rememberTransition(transitionState)
                playTimeMillis = (transition.playTimeNanos / 1_000_000L).toInt()
                transition.AnimatedContent(
                    contentAlignment = Alignment.Center,
                    transitionSpec = { fadeIn() togetherWith fadeOut() using null },
                ) {
                    if (it) {
                        Box(
                            Modifier.layout { measurable, constraints ->
                                    measurable.measure(constraints).run {
                                        layout(width, height) {
                                            if (isLookingAhead) {
                                                lookaheadPosition1 =
                                                    lookaheadScopeCoordinates
                                                        .localLookaheadPositionOf(coordinates!!)
                                            }
                                        }
                                    }
                                }
                                .fillMaxSize()
                                .background(Color.Blue)
                        )
                    } else {
                        Box(
                            Modifier.layout { measurable, constraints ->
                                    measurable.measure(constraints).run {
                                        layout(width, height) {
                                            if (isLookingAhead) {
                                                lookaheadPosition2 =
                                                    lookaheadScopeCoordinates
                                                        .localLookaheadPositionOf(coordinates!!)
                                            }
                                        }
                                    }
                                }
                                .size(100.dp)
                                .background(Color.Red)
                        )
                    }
                }
            }
        }
        rule.runOnIdle {
            assertTrue(transitionState.targetState)
            assertTrue(transitionState.currentState)
            transitionState.targetState = false
        }
        rule.mainClock.autoAdvance = false
        rule.runOnIdle {
            assertNotNull(lookaheadPosition1)
            assertOffsetEquals(Offset(0f, 0f), lookaheadPosition1!!)
            transitionState.targetState = false
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()

        // Transition from item1 to item2 in 320ms, animating to full width in the first 160ms
        // then full height in the next 160ms
        repeat(3) {
            assertNotEquals(transitionState.currentState, transitionState.targetState)
            rule.runOnIdle {
                assertNotNull(lookaheadPosition2)
                assertOffsetEquals(Offset(0f, 0f), lookaheadPosition2!!)
            }
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }

        // Check that the lookahead position for the outgoing content changed
        assertNotEquals(0f, lookaheadPosition1!!.x)
        assertNotEquals(0f, lookaheadPosition1!!.y)
        // Interruption during animation
        transitionState.targetState = true
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.runOnIdle {
            assertNotNull(lookaheadPosition1)
            // Check that after the target state change, the new incoming content has
            // a 0, 0 lookahead offset.
            assertOffsetEquals(Offset(0f, 0f), lookaheadPosition1!!)
        }
    }

    @Test
    fun testRecreatingTransitionInAnimatedContent() {
        var toggle by mutableStateOf(true)
        var targetState by mutableStateOf(true)
        var currentSize = IntSize(200, 200)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val transition = key(toggle) { updateTransition(targetState) }
                Column {
                    transition.AnimatedContent(
                        modifier =
                            Modifier.onSizeChanged {
                                currentSize = it
                                assertNotEquals(IntSize.Zero, it)
                            },
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                    ) {
                        if (it) {
                            Box(Modifier.background(Color.Red).size(200.dp))
                        } else {
                            Box(Modifier.background(Color.Green).size(300.dp))
                        }
                    }
                }
            }
        }
        rule.runOnIdle { toggle = !toggle }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        targetState = !targetState
        while (currentSize == IntSize(200, 200)) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        var lastSize = IntSize(200, 200)
        var frameCount = 0
        while (currentSize.width < 290f && currentSize.height < 290f || frameCount < 10) {
            // Assert that the size is monotonically increasing, never jumps to 0
            assert(lastSize.width < currentSize.width)
            assert(lastSize.height < currentSize.height)
            lastSize = currentSize
            rule.mainClock.advanceTimeByFrame()
            frameCount++
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        // Now recreate the transition again
        rule.runOnIdle { toggle = !toggle }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        targetState = !targetState
        while (currentSize == IntSize(300, 300)) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        lastSize = IntSize(300, 300)
        frameCount = 0
        while (currentSize.width > 210f && currentSize.height > 210f || frameCount < 10) {
            // Assert that the size is monotonically increasing, never jumps to 0
            assert(lastSize.width > currentSize.width)
            assert(lastSize.height > currentSize.height)
            lastSize = currentSize
            rule.mainClock.advanceTimeByFrame()
            frameCount++
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun assertOffsetEquals(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.00001f)
        assertEquals(expected.y, actual.y, 0.00001f)
    }

    @Test
    fun testAnimatedContentCleanup() {
        var state by mutableStateOf(0)
        var rootScope: AnimatedContentTransitionScopeImpl<Int>? = null

        rule.mainClock.autoAdvance = false

        rule.setContent {
            AnimatedContent(
                targetState = state,
                contentKey = { 0 }, // Same key
                transitionSpec = {
                    rootScope = this as AnimatedContentTransitionScopeImpl<Int>
                    fadeIn() togetherWith fadeOut()
                },
            ) { targetState ->
                Box(Modifier.size(200.dp))
            }
        }

        rule.mainClock.advanceTimeByFrame()
        assertEquals(1, rootScope!!.targetSizeMap.size)

        for (i in 1..5) {
            state = i
            rule.mainClock.advanceTimeByFrame()
        }

        // Without the fix, targetSizeMap would grow with each update, making targetSizeMap.size =
        // 6.
        // With the fix, old states are promptly disposed as slots are reused, so size should be at
        // most 2.
        val size = rootScope!!.targetSizeMap.size
        assertTrue("Visible items ($size) should be cleaned up and not exceed 2", size <= 2)
    }

    @Test
    fun testPredictiveBackDuringOngoingTransitionUsesUpdatedTransitionSpec() {
        val result = runPredictiveBackDuringForwardTransition()

        // B is exiting during predictive back: it should use the predictive back (interruption)
        // spec sliding out to the right (+200), NOT the stale forward slideOutOfContainer spec
        // sliding out to the left (-200).
        assertEquals(
            "Expected exiting content B to use predictiveBackAnimSpec instead of stale " +
                "forwardAnimSpec. ${result.diagnostics}",
            result.predictiveBackAnimSpec,
            result.bSlideAnim.animationSpec,
        )
        assertEquals(
            "Expected exiting content B to slide out toward End (+200) per predictive back spec, " +
                "not Start (-200) per stale forward spec. ${result.diagnostics}",
            IntOffset(200, 0),
            result.bSlideAnim.animation.targetValue,
        )
        assertTrue(
            "Expected B to slide right (x > ${result.bPositionMidForward.x}) during predictive " +
                "back, not left via stale forward slideOutOfContainer. ${result.diagnostics}",
            result.bPosition.x > result.bPositionMidForward.x,
        )
    }

    @Test
    fun testPredictiveBackDuringOngoingTransitionReenteringContentUsesUpdatedEnterSpec() {
        val result = runPredictiveBackDuringForwardTransition()

        // A was exiting during the forward transition and re-enters during predictive back. It
        // should animate with the predictive back enter spec (slideIntoContainer(End,
        // predictiveBackAnimSpec)), NOT the stale forward enter spec or the default spring
        // fallback.
        assertEquals(
            "Expected re-entering content A to use predictiveBackAnimSpec instead of the stale " +
                "forwardAnimSpec or the default spring. ${result.diagnostics}",
            result.predictiveBackAnimSpec,
            result.aSlideAnim.seekingAnimationSpec,
        )
        assertEquals(
            "Expected re-entering content A to settle at its resting offset. ${result.diagnostics}",
            IntOffset.Zero,
            result.aSlideAnim.animation.targetValue,
        )
        assertTrue(
            "Expected re-entering content A to still be sliding in from the start (x < 0) while " +
                "the predictive back gesture is in progress. ${result.diagnostics}",
            result.aPosition.x < 0f,
        )
    }

    /**
     * Starts a forward A -> B transition driven by [SeekableTransitionState], then triggers a
     * predictive back gesture (seeking back towards A) halfway through it, mirroring how Navigation
     * Compose and Navigation3 1.2.x drive [AnimatedContent]. Regression scenario for b/553963040.
     */
    private fun runPredictiveBackDuringForwardTransition(): PredictiveBackScenarioResult {
        val transitionState = SeekableTransitionState("A")
        var targetState by mutableStateOf("A")
        var inPredictiveBack by mutableStateOf(false)
        var predictiveBackProgress by mutableFloatStateOf(0f)

        val forwardAnimSpec = tween<IntOffset>(durationMillis = 1000, easing = LinearEasing)
        val predictiveBackAnimSpec = tween<IntOffset>(durationMillis = 500, easing = LinearEasing)

        lateinit var aTransition: Transition<EnterExitState>
        lateinit var bTransition: Transition<EnterExitState>
        var aPosition: Offset? = null
        var bPosition: Offset? = null

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                PredictiveBackAnimatedContentHost(
                    transitionState = transitionState,
                    targetState = targetState,
                    inPredictiveBack = inPredictiveBack,
                    predictiveBackProgress = predictiveBackProgress,
                    forwardAnimSpec = forwardAnimSpec,
                    predictiveBackAnimSpec = predictiveBackAnimSpec,
                ) { state ->
                    if (state == "A") {
                        aTransition = transition
                    } else {
                        bTransition = transition
                    }
                    Box(
                        Modifier.requiredSize(200.dp).testTag(state).onGloballyPositioned {
                            if (state == "A") {
                                aPosition = it.positionInRoot()
                            } else {
                                bPosition = it.positionInRoot()
                            }
                        }
                    )
                }
            }
        }

        rule.waitForIdle()
        assertEquals(Offset.Zero, aPosition)
        rule.mainClock.autoAdvance = false

        // 1. Start forward transition A -> B
        rule.runOnIdle { targetState = "B" }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        // Advance halfway through the 1000ms forward transition
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()

        assertEquals("A", transitionState.currentState)
        assertEquals("B", transitionState.targetState)
        val bPositionMidForward = bPosition!!
        assertTrue(
            "Expected B to be sliding in from the right during forward transition, " +
                "but bPosition was $bPositionMidForward",
            bPositionMidForward.x > 0f,
        )
        assertTrue(
            "Expected A to be sliding out to the left during forward transition, " +
                "but aPosition was $aPosition",
            aPosition!!.x < 0f,
        )

        // 2. Trigger predictive back during the active A -> B transition
        rule.runOnIdle {
            inPredictiveBack = true
            predictiveBackProgress = 0.9f
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        // Allow initial value animations from the interrupted forward transition to settle
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()

        assertEquals("B", transitionState.currentState)
        assertEquals("A", transitionState.targetState)

        val bSlideAnim = bTransition.animations.first { it.label.contains("slide") }
        val aSlideAnim = aTransition.animations.first { it.label.contains("slide") }
        return PredictiveBackScenarioResult(
            forwardAnimSpec = forwardAnimSpec,
            predictiveBackAnimSpec = predictiveBackAnimSpec,
            aSlideAnim = aSlideAnim,
            bSlideAnim = bSlideAnim,
            aSegment = "${aTransition.segment.initialState}->${aTransition.segment.targetState}",
            bSegment = "${bTransition.segment.initialState}->${bTransition.segment.targetState}",
            aPosition = aPosition!!,
            bPosition = bPosition!!,
            bPositionMidForward = bPositionMidForward,
        )
    }

    private class PredictiveBackScenarioResult(
        val forwardAnimSpec: FiniteAnimationSpec<IntOffset>,
        val predictiveBackAnimSpec: FiniteAnimationSpec<IntOffset>,
        val aSlideAnim: Transition<EnterExitState>.TransitionAnimationState<*, *>,
        val bSlideAnim: Transition<EnterExitState>.TransitionAnimationState<*, *>,
        val aSegment: String,
        val bSegment: String,
        val aPosition: Offset,
        val bPosition: Offset,
        val bPositionMidForward: Offset,
    ) {
        val diagnostics: String
            get() =
                "B=(segment=$bSegment, ${describe(bSlideAnim)}, pos=$bPosition, " +
                    "midForwardPos=$bPositionMidForward), " +
                    "A=(segment=$aSegment, ${describe(aSlideAnim)}, pos=$aPosition)"

        private fun describe(anim: Transition<EnterExitState>.TransitionAnimationState<*, *>) =
            "matchesForwardSpec=${anim.seekingAnimationSpec == forwardAnimSpec}, " +
                "matchesPredictiveBackSpec=${anim.seekingAnimationSpec == predictiveBackAnimSpec}, " +
                "isSpring=${anim.seekingAnimationSpec is SpringSpec<*>}, " +
                "target=${anim.animation.targetValue}, value=${anim.value}"
    }

    @Composable
    private fun PredictiveBackAnimatedContentHost(
        transitionState: SeekableTransitionState<String>,
        targetState: String,
        inPredictiveBack: Boolean,
        predictiveBackProgress: Float,
        forwardAnimSpec: FiniteAnimationSpec<IntOffset>,
        predictiveBackAnimSpec: FiniteAnimationSpec<IntOffset>,
        content: @Composable AnimatedContentScope.(String) -> Unit,
    ) {
        val transition = rememberTransition(transitionState, label = "test")
        if (inPredictiveBack) {
            LaunchedEffect(predictiveBackProgress) {
                transitionState.seekTo(predictiveBackProgress, targetState = "A")
            }
        } else {
            LaunchedEffect(targetState) {
                if (transitionState.currentState != targetState) {
                    transitionState.animateTo(targetState)
                }
            }
        }

        transition.AnimatedContent(
            transitionSpec = {
                if (inPredictiveBack) {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = predictiveBackAnimSpec,
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.End,
                            animationSpec = predictiveBackAnimSpec,
                        )
                } else {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = forwardAnimSpec,
                    ) togetherWith
                        slideOutOfContainer(
                            AnimatedContentTransitionScope.SlideDirection.Start,
                            animationSpec = forwardAnimSpec,
                        )
                }
            },
            content = content,
        )
    }

    // Regression test for b/573722095: once transitions have finished, AnimatedContent should not
    // keep previous target states, including the initial one, reachable (e.g. a state holding a
    // large payload).
    @Test
    fun testAnimatedContentDoesNotRetainPreviousStates() {
        val retained = retainedPreviousStates { state, content ->
            AnimatedContent(targetState = state) { content(it) }
        }
        assertTrue(
            "AnimatedContent retained previous target states after the transitions finished. " +
                "Retained states: $retained",
            retained.isEmpty(),
        )
    }

    // Control for testAnimatedContentDoesNotRetainPreviousStates: the same test setup without
    // AnimatedContent must not retain previous states.
    @Test
    fun testPreviousStatesAreCollectableWithoutAnimatedContent() {
        val retained = retainedPreviousStates { state, content -> content(state) }
        assertTrue("Test setup retained previous states: $retained", retained.isEmpty())
    }

    private class LeakTestState(val index: Int) {
        @Suppress("unused") val payload = ByteArray(1024)
    }

    /**
     * Switches between [StateCount] distinct target states, letting each transition finish, and
     * returns the indices of previous (no longer displayed) states, including the initial state,
     * that are still reachable after garbage collection.
     */
    private fun retainedPreviousStates(
        host:
            @Composable
            (state: LeakTestState, content: @Composable (LeakTestState) -> Unit) -> Unit
    ): List<Int> {
        val weakStates = mutableListOf<WeakReference<LeakTestState>>()
        val referenceQueue = ReferenceQueue<LeakTestState>()
        fun newState() =
            LeakTestState(weakStates.size).also { weakStates += WeakReference(it, referenceQueue) }
        var state by mutableStateOf(newState())
        rule.setContent {
            host(state) { Box(Modifier.size(100.dp).testTag("state_${it.index}")) }
        }
        rule.waitForIdle()
        repeat(StateCount) {
            rule.runOnIdle { state = newState() }
            // Let the transition finish.
            rule.waitForIdle()
        }
        rule.onNodeWithTag("state_$StateCount").assertExists()

        val previous = (0 until StateCount).associateWith { weakStates[it] }
        repeat(100) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            if (previous.values.all { it.isCleared() }) return emptyList()
            // Wait briefly for reference processing to enqueue cleared references before retrying.
            referenceQueue.remove(10)
        }
        return previous.filterValues { !it.isCleared() }.keys.toList()
    }

    private val Transition<*>.playTimeMillis
        get() = (playTimeNanos / 1_000_000L).toInt()
}

/**
 * The spec that a seeking transition (e.g. predictive back) uses for this animation. Content
 * returning to view wraps its enter spec in an [InterruptionAwareAnimationSpec] (so that
 * non-seeking interruptions keep their default interruption behavior), and seeking transitions use
 * its [InterruptionAwareAnimationSpec.animationSpec].
 */
private val Transition<EnterExitState>.TransitionAnimationState<*, *>.seekingAnimationSpec: Any
    get() = (animationSpec as? InterruptionAwareAnimationSpec<*>)?.animationSpec ?: animationSpec

// Not inlined on purpose: dereferencing the WeakReference in the caller's frame could leave the
// referent in a stale stack slot that keeps it reachable across subsequent GCs.
private fun WeakReference<*>.isCleared(): Boolean = get() == null

private const val StateCount = 5
