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

package androidx.compose.animation

import androidx.compose.animation.SharedTransitionScope.DeferredTransitionBehavior
import androidx.compose.animation.SharedTransitionScope.PlaceholderSize
import androidx.compose.animation.SharedTransitionScope.ResizeMode.Companion.RemeasureToBounds
import androidx.compose.animation.SharedTransitionScope.ResizeMode.Companion.scaleToBounds
import androidx.compose.animation.core.DeferredTransitionState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberDeferredTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.holdSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@MediumTest
class SharedElementHoldSizeTest {
    @get:Rule val rule = createComposeRule()

    @Before
    fun setUp() {
        testTimeSource = { rule.mainClock.currentTime }
    }

    @After
    fun tearDown() {
        testTimeSource = null
    }

    @Test
    fun animatedContent_movableContentWithHoldSize_holdsExitingSlotSize() {
        var onSecond by mutableStateOf(false)
        rule.setContent {
            val density = LocalDensity.current
            val px100 = with(density) { 100.toDp() }
            val px80 = with(density) { 80.toDp() }
            val px40 = with(density) { 40.toDp() }
            val movable = remember {
                movableContentOf<Boolean> { compact ->
                    Box(Modifier.size(px100, if (compact) px40 else px80).background(Color.Red))
                }
            }
            SharedTransitionLayout(Modifier.size(with(density) { 300.toDp() })) {
                AnimatedContent(
                    targetState = onSecond,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                ) { isSecond ->
                    val isOwner = transition.targetState == EnterExitState.Visible
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.sharedElement(
                                    sharedContentState = rememberSharedContentState(key = "bar"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                )
                                .holdSize(enabled = !isOwner)
                        ) {
                            if (isOwner) {
                                movable(isSecond)
                            }
                        }
                        Box(
                            Modifier.size(px100)
                                .testTag(if (isSecond) "sibling-second" else "sibling-first")
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { onSecond = true }
        rule.mainClock.advanceTimeBy(100)

        val exitingSiblingTop =
            rule.onNodeWithTag("sibling-first").fetchSemanticsNode().boundsInRoot.top
        val enteringSiblingTop =
            rule.onNodeWithTag("sibling-second").fetchSemanticsNode().boundsInRoot.top
        assertThat(exitingSiblingTop).isWithin(1f).of(80f)
        assertThat(enteringSiblingTop).isWithin(1f).of(40f)
    }

    @Test
    fun animatedContent_animatedPlaceholderSizeWithHoldSize_interpolatesExitingSlot() {
        var onSecond by mutableStateOf(false)
        rule.setContent {
            val density = LocalDensity.current
            val px100 = with(density) { 100.toDp() }
            val px80 = with(density) { 80.toDp() }
            val px40 = with(density) { 40.toDp() }
            val movable = remember {
                movableContentOf<Boolean> { compact ->
                    Box(Modifier.size(px100, if (compact) px40 else px80).background(Color.Red))
                }
            }
            SharedTransitionLayout(Modifier.size(with(density) { 300.toDp() })) {
                AnimatedContent(
                    targetState = onSecond,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                ) { isSecond ->
                    val isOwner = transition.targetState == EnterExitState.Visible
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.sharedElement(
                                    sharedContentState = rememberSharedContentState(key = "bar"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                    boundsTransform = { _, _ ->
                                        tween(durationMillis = 200, easing = LinearEasing)
                                    },
                                    placeholderSize = PlaceholderSize.AnimatedSize,
                                )
                                .holdSize(enabled = !isOwner)
                        ) {
                            if (isOwner) {
                                movable(isSecond)
                            }
                        }
                        Box(
                            Modifier.size(px100)
                                .testTag(if (isSecond) "sibling-second" else "sibling-first")
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { onSecond = true }
        rule.mainClock.advanceTimeBy(100)

        val exitingSiblingTop =
            rule.onNodeWithTag("sibling-first").fetchSemanticsNode().boundsInRoot.top
        assertThat(exitingSiblingTop).isGreaterThan(45f)
        assertThat(exitingSiblingTop).isLessThan(75f)
    }

    @Test
    fun deferredTransition_movableContentWithHoldSize_holdsDuringDeferCommitAndResumesOnCancel() {
        lateinit var deferredState: DeferredTransitionState<String>
        var heightPx by mutableIntStateOf(80)
        rule.setContent {
            val density = LocalDensity.current
            val px100 = with(density) { 100.toDp() }
            val px40 = with(density) { 40.toDp() }
            val movable = remember {
                movableContentOf<String> { screen ->
                    val h = if (screen == "B") with(density) { heightPx.toDp() } else px40
                    Box(Modifier.size(px100, h).background(Color.Red))
                }
            }
            SharedTransitionLayout(Modifier.size(with(density) { 300.toDp() })) {
                val state = remember { DeferredTransitionState("B") }
                deferredState = state
                val transition = rememberDeferredTransition(state)
                transition.DeferredAnimatedContent(
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }
                ) { screen ->
                    val isOwner =
                        (this.transition.pendingTargetState ?: this.transition.targetState) ==
                            EnterExitState.Visible
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.sharedElement(
                                    sharedContentState =
                                        rememberSharedContentState(
                                            key = "bar",
                                            config =
                                                SharedContentConfig(
                                                    DeferredTransitionBehavior.SeekToTarget
                                                ),
                                        ),
                                    animatedVisibilityScope = this@DeferredAnimatedContent,
                                )
                                .holdSize(enabled = !isOwner)
                        ) {
                            if (isOwner) {
                                movable(screen)
                            }
                        }
                        Box(Modifier.size(px100).testTag("sibling-$screen"))
                    }
                }
            }
        }
        rule.runOnIdle { deferredState.defer("A") }
        val siblingTopDuringDefer =
            rule.onNodeWithTag("sibling-B").fetchSemanticsNode().boundsInRoot.top

        // Cancel back to B and verify live sizing resumes.
        rule.runOnIdle { deferredState.animateTo("B") }
        rule.runOnIdle { heightPx = 120 }
        val siblingTopAfterCancelResize =
            rule.onNodeWithTag("sibling-B").fetchSemanticsNode().boundsInRoot.top

        // Defer and commit to A: exiting B holds the updated 120px height.
        rule.runOnIdle { deferredState.defer("A") }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { deferredState.animateTo("A") }
        rule.mainClock.advanceTimeBy(100)
        val siblingTopDuringCommit =
            rule.onNodeWithTag("sibling-B").fetchSemanticsNode().boundsInRoot.top

        assertThat(siblingTopDuringDefer).isWithin(1f).of(80f)
        assertThat(siblingTopAfterCancelResize).isWithin(1f).of(120f)
        assertThat(siblingTopDuringCommit).isWithin(1f).of(120f)
    }

    @Test
    fun sharedBounds_scaleToBoundsWithHoldSize_holdsMatchParentSizeChildWhileEmpty() {
        var onSecond by mutableStateOf(false)
        var chromeLookaheadSize = IntSize.Zero
        rule.setContent {
            val density = LocalDensity.current
            val px120 = with(density) { 120.toDp() }
            val px80 = with(density) { 80.toDp() }
            val px60 = with(density) { 60.toDp() }
            val px40 = with(density) { 40.toDp() }
            val movable = remember {
                movableContentOf<Boolean> { compact ->
                    Box(
                        Modifier.size(if (compact) px60 else px120, if (compact) px40 else px80)
                            .background(Color.Red)
                    )
                }
            }
            SharedTransitionLayout(Modifier.size(with(density) { 300.toDp() })) {
                AnimatedContent(
                    targetState = onSecond,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                ) { isSecond ->
                    val isOwner = transition.targetState == EnterExitState.Visible
                    Box(
                        Modifier.sharedBounds(
                                sharedContentState = rememberSharedContentState(key = "card"),
                                animatedVisibilityScope = this@AnimatedContent,
                                resizeMode = scaleToBounds(),
                            )
                            .holdSize(enabled = !isOwner)
                    ) {
                        if (!isSecond) {
                            Box(
                                Modifier.matchParentSize().layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    if (isLookingAhead) {
                                        chromeLookaheadSize =
                                            IntSize(placeable.width, placeable.height)
                                    }
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                            )
                        }
                        if (isOwner) movable(isSecond)
                    }
                }
            }
        }
        rule.waitForIdle()
        assertThat(chromeLookaheadSize).isEqualTo(IntSize(120, 80))
        chromeLookaheadSize = IntSize.Zero

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { onSecond = true }
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()

        assertThat(chromeLookaheadSize).isEqualTo(IntSize(120, 80))
    }

    @Test
    fun animatedVisibility_shrinkVerticallyWithHoldSize_animatesFromHeldHeight() {
        var visible by mutableStateOf(true)
        rule.setContent {
            val density = LocalDensity.current
            val px100 = with(density) { 100.toDp() }
            val px80 = with(density) { 80.toDp() }
            val movable = remember {
                movableContentOf { Box(Modifier.size(px100, px80).background(Color.Red)) }
            }
            Column(Modifier.size(with(density) { 300.toDp() })) {
                AnimatedVisibility(
                    visible = visible,
                    exit = shrinkVertically(tween(durationMillis = 200, easing = LinearEasing)),
                ) {
                    val isOwner = transition.targetState == EnterExitState.Visible
                    Box(Modifier.holdSize(enabled = !isOwner)) {
                        if (isOwner) {
                            movable()
                        }
                    }
                }
                Box(Modifier.size(px100).testTag("sibling"))
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { visible = false }
        rule.mainClock.advanceTimeBy(100)

        val midExitSiblingTop = rule.onNodeWithTag("sibling").fetchSemanticsNode().boundsInRoot.top
        assertThat(midExitSiblingTop).isGreaterThan(20f)
        assertThat(midExitSiblingTop).isLessThan(60f)
    }

    @Test
    fun callerManagedVisibility_withHoldSize_resizesWhenReturningVisibleAndHoldsUpdatedSize() {
        var visible by mutableStateOf(true)
        var widthPx by mutableIntStateOf(120)
        var heightPx by mutableIntStateOf(80)
        rule.setContent {
            val density = LocalDensity.current
            SharedTransitionLayout(Modifier.size(with(density) { 300.toDp() })) {
                Box(
                    Modifier.testTag("slot")
                        .sharedElementWithCallerManagedVisibility(
                            sharedContentState = rememberSharedContentState(key = "slot"),
                            visible = visible,
                        )
                        .holdSize(enabled = !visible)
                ) {
                    if (visible) {
                        Box(
                            Modifier.size(
                                with(density) { widthPx.toDp() },
                                with(density) { heightPx.toDp() },
                            )
                        )
                    }
                }
            }
        }

        rule.runOnIdle { visible = false }
        val firstHidden = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(firstHidden.width).isWithin(1f).of(120f)
        assertThat(firstHidden.height).isWithin(1f).of(80f)

        rule.runOnIdle {
            widthPx = 180
            heightPx = 50
            visible = true
        }
        val resizedVisible = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(resizedVisible.width).isWithin(1f).of(180f)
        assertThat(resizedVisible.height).isWithin(1f).of(50f)

        rule.runOnIdle { visible = false }
        val secondHidden = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        assertThat(secondHidden.width).isWithin(1f).of(180f)
        assertThat(secondHidden.height).isWithin(1f).of(50f)
    }

    @Test
    fun sharedBounds_remeasureToBoundsReversedMidFlight_holdsTargetSize() {
        var onSecond by mutableStateOf(false)
        var secondApproachHeight = 0
        rule.setContent {
            val density = LocalDensity.current
            val px100 = with(density) { 100.toDp() }
            val px80 = with(density) { 80.toDp() }
            val px200 = with(density) { 200.toDp() }
            val px160 = with(density) { 160.toDp() }
            val movable = remember {
                movableContentOf<Boolean> { expanded ->
                    Box(
                        Modifier.size(
                                if (expanded) px200 else px100,
                                if (expanded) px160 else px80,
                            )
                            .background(Color.Red)
                    )
                }
            }
            SharedTransitionLayout(Modifier.size(with(density) { 400.toDp() })) {
                AnimatedContent(
                    targetState = onSecond,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) },
                ) { isSecond ->
                    val isOwner = transition.targetState == EnterExitState.Visible
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "card"),
                                    animatedVisibilityScope = this@AnimatedContent,
                                    boundsTransform = { _, _ ->
                                        tween(durationMillis = 200, easing = LinearEasing)
                                    },
                                    resizeMode = RemeasureToBounds,
                                    placeholderSize = PlaceholderSize.ContentSize,
                                )
                                .holdSize(enabled = !isOwner)
                                .layout { measurable, constraints ->
                                    val placeable = measurable.measure(constraints)
                                    if (isSecond && !isLookingAhead && isOwner) {
                                        secondApproachHeight = placeable.height
                                    }
                                    layout(placeable.width, placeable.height) {
                                        placeable.place(0, 0)
                                    }
                                }
                        ) {
                            if (isOwner) {
                                movable(isSecond)
                            }
                        }
                        Box(
                            Modifier.size(px100)
                                .testTag(if (isSecond) "sibling-second" else "sibling-first")
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        // Start A (100x80) -> B (200x160) and advance mid-flight so RemeasureToBounds measures
        // B's approach pass at an intermediate height.
        rule.runOnIdle { onSecond = true }
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        assertThat(secondApproachHeight).isGreaterThan(90)
        assertThat(secondApproachHeight).isLessThan(150)

        // Reverse mid-flight back to A: B vacates while mid-flight and must hold its target
        // lookahead height (160px), not the transient approach height (~120px).
        rule.runOnIdle { onSecond = false }
        rule.mainClock.advanceTimeBy(50)

        val exitingSecondSiblingTop =
            rule.onNodeWithTag("sibling-second").fetchSemanticsNode().boundsInRoot.top
        assertThat(exitingSecondSiblingTop).isWithin(1f).of(160f)
    }

    @Test
    fun animateBounds_withHoldSizeAfter_animatesWithoutClampingAndHoldsVacatedSize() {
        var expanded by mutableStateOf(false)
        var hasContent by mutableStateOf(true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val density = LocalDensity.current
            LookaheadScope {
                Column(Modifier.size(with(density) { 300.toDp() })) {
                    Box(
                        Modifier.testTag("slot")
                            .animateBounds(
                                lookaheadScope = this@LookaheadScope,
                                boundsTransform = { _, _ ->
                                    tween(durationMillis = 200, easing = LinearEasing)
                                },
                            )
                            .holdSize(enabled = !hasContent)
                    ) {
                        if (hasContent) {
                            Box(
                                Modifier.size(
                                    with(density) { 100.toDp() },
                                    with(density) { (if (expanded) 160 else 60).toDp() },
                                )
                            )
                        }
                    }
                    Box(
                        Modifier.size(with(density) { 100.toDp() }, with(density) { 40.toDp() })
                            .testTag("sibling")
                    )
                }
            }
        }

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertThat(rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot.height)
            .isWithin(1f)
            .of(60f)

        // Start bounds animation (60 -> 160) and vacate mid-flight at 100ms while holdSize
        // becomes enabled. Because holdSize is placed after animateBounds, the slot must continue
        // animating from the mid-flight height (not snap to 160px) and then hold 160px after the
        // 200ms tween finishes rather than collapsing to 0px.
        rule.runOnIdle { expanded = true }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        val midFlightBeforeVacate =
            rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot.height
        assertThat(midFlightBeforeVacate).isGreaterThan(70f)
        assertThat(midFlightBeforeVacate).isLessThan(150f)

        rule.runOnIdle { hasContent = false }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val midFlightAfterVacate =
            rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot.height
        assertThat(midFlightAfterVacate).isAtLeast(midFlightBeforeVacate - 1f)
        assertThat(midFlightAfterVacate).isLessThan(150f)

        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        val heldBounds = rule.onNodeWithTag("slot").fetchSemanticsNode().boundsInRoot
        val siblingBounds = rule.onNodeWithTag("sibling").fetchSemanticsNode().boundsInRoot
        assertThat(heldBounds.height).isWithin(1f).of(160f)
        assertThat(siblingBounds.top).isWithin(1f).of(160f)
    }
}
