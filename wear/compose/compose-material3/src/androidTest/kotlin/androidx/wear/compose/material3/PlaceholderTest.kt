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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.testutils.assertContainsColor
import androidx.compose.testutils.assertDoesNotContainColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import androidx.wear.compose.foundation.LocalReduceMotion
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
class PlaceholderTest {
    @get:Rule val rule = createComposeRule()

    private val animationCoordinator = AnimationCoordinator()

    private fun setContentWithCoordinator(content: @Composable () -> Unit) {
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalAnimationCoordinator provides animationCoordinator) {
                content()
            }
        }
    }

    @Test
    fun placeholder_initially_shows_when_lambda_true() {
        lateinit var visible: MutableState<Boolean>
        lateinit var placeholderState: PlaceholderState
        setContentWithCoordinator {
            visible = remember { mutableStateOf(false) }
            placeholderState = rememberPlaceholderState(isVisible = visible.value)
        }
        // For testing we need to manually manage the frame clock for the placeholder animation
        placeholderState.initializeTestFrameMillis(PlaceholderStage.HidePlaceholder)

        // Advance placeholder clock without changing the content ready and confirm still in
        // HidePlaceholder
        placeholderState.advanceToNextPlaceholderAnimationLoopAndCheckStage(
            PlaceholderStage.HidePlaceholder
        )
    }

    @Test
    fun placeholder_initially_shows_placeholder_transitions_correctly() {
        lateinit var visible: MutableState<Boolean>
        lateinit var placeholderState: PlaceholderState
        setContentWithCoordinator {
            visible = remember { mutableStateOf(true) }
            placeholderState = rememberPlaceholderState(isVisible = visible.value)
            Box(Modifier.placeholderShimmer(placeholderState))
        }
        // For testing we need to manually manage the frame clock for the placeholder animation
        placeholderState.initializeTestFrameMillis()

        // Advance placeholder clock without changing content ready and confirm still in
        // ShowPlaceholder
        placeholderState.advanceFrameMillisAndCheckState(
            PLACEHOLDER_SHIMMER_GAP_BETWEEN_ANIMATION_LOOPS_MS,
            PlaceholderStage.ShowPlaceholder,
        )

        // Change visible to false and confirm state is now WipeOff
        visible.value = false
        placeholderState.advanceFrameMillisAndCheckState(1L, PlaceholderStage.WipeOff)

        // Advance clock by one cycle and confirm transition to HidePlaceholder
        placeholderState.advanceFrameMillisAndCheckState(
            PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS,
            PlaceholderStage.HidePlaceholder,
        )
    }

    @Test
    fun placeholder_resets_content_after_show_content_when_content_ready_false() {
        lateinit var visible: MutableState<Boolean>
        lateinit var placeholderState: PlaceholderState
        setContentWithCoordinator {
            visible = remember { mutableStateOf(false) }
            placeholderState = rememberPlaceholderState(isVisible = visible.value)
            Button(
                modifier = Modifier.fillMaxWidth().placeholderShimmer(placeholderState),
                content = {},
                onClick = {},
                colors = ButtonDefaults.filledTonalButtonColors(),
            )
        }
        // For testing we need to manually manage the frame clock for the placeholder animation
        placeholderState.initializeTestFrameMillis(PlaceholderStage.HidePlaceholder)

        // Advance placeholder clock without changing content ready and confirm still in
        // HidePlaceholder
        placeholderState.advanceToNextPlaceholderAnimationLoopAndCheckStage(
            PlaceholderStage.HidePlaceholder
        )

        // Set visible to true and verify state transitions to ResetContent
        visible.value = true
        placeholderState.advanceFrameMillisAndCheckState(
            (PLACEHOLDER_RESET_ANIMATION_DURATION_MS * 0.5f).toLong(),
            PlaceholderStage.ResetContent,
        )
    }

    @Test
    fun default_placeholder_sets_correct_colors() {
        placeholder_sets_correct_colors(null)
    }

    @Test
    fun custom_placeholder_sets_correct_colors() {
        placeholder_sets_correct_colors(Color.Blue)
    }

    private fun placeholder_sets_correct_colors(placeholderColor: Color?) {
        var expectedPlaceholderColor = Color.Transparent
        var expectedBackgroundColor = Color.Transparent
        val placeholderState = PlaceholderState(isVisible = true)
        setContentWithCoordinator {
            expectedPlaceholderColor = placeholderColor ?: PlaceholderDefaults.color
            expectedBackgroundColor = MaterialTheme.colorScheme.primary
            Button(
                modifier =
                    Modifier.testTag(TEST_TAG)
                        .placeholderShimmer(placeholderState)
                        .then(
                            if (placeholderColor != null)
                                Modifier.placeholder(
                                    placeholderState = placeholderState,
                                    color = placeholderColor,
                                )
                            else Modifier.placeholder(placeholderState = placeholderState)
                        ),
                content = {},
                onClick = {},
                colors = ButtonDefaults.buttonColors(),
            )
        }

        // Initialize frame clock and verify initial placeholder color
        rule.waitForIdle()
        // For testing we need to manually manage the frame clock for the placeholder animation
        placeholderState.initializeTestFrameMillis()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedPlaceholderColor)

        // Change placeholderState.isVisible to false and confirm state is now WipeOff
        placeholderState.isVisible = false
        placeholderState.advanceFrameMillisAndCheckState(1L, PlaceholderStage.WipeOff)

        // Advance clock by one cycle, confirm HidePlaceholder, and verify background color
        placeholderState.advanceFrameMillisAndCheckState(
            PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS,
            PlaceholderStage.HidePlaceholder,
        )
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedBackgroundColor)
    }

    @Test
    fun placeholder_shimmer_visible_during_show_placeholder_only() {
        var expectedBackgroundColor = Color.Transparent
        lateinit var visible: MutableState<Boolean>
        lateinit var placeholderState: PlaceholderState
        setContentWithCoordinator {
            visible = remember { mutableStateOf(true) }
            placeholderState = rememberPlaceholderState(isVisible = visible.value)
            expectedBackgroundColor = MaterialTheme.colorScheme.surfaceContainer
            Button(
                modifier =
                    Modifier.testTag(TEST_TAG)
                        .fillMaxWidth()
                        .placeholderShimmer(placeholderState = placeholderState),
                content = {},
                onClick = {},
                colors = ButtonDefaults.filledTonalButtonColors(),
            )
        }

        // Initialize frame clock and verify initial background color
        placeholderState.initializeTestFrameMillis()
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedBackgroundColor)

        // Advance halfway into the next shimmer animation and verify shimmer is visible
        placeholderState.moveToStartOfNextAnimationLoop(PlaceholderStage.ShowPlaceholder)
        placeholderState.advanceFrameMillisAndCheckState(
            (PLACEHOLDER_SHIMMER_DURATION_MS * 0.5f).toLong(),
            PlaceholderStage.ShowPlaceholder,
        )
        // The placeholder shimmer effect is faint and largely transparent gradient, but it should
        // reduce the amount of the normal color.
        rule
            .onNodeWithTag(TEST_TAG)
            .captureToImage()
            .assertDoesNotContainColor(expectedBackgroundColor)

        // Change visible to false, confirm WipeOff, and verify background color
        visible.value = false
        placeholderState.advanceFrameMillisAndCheckState(1L, PlaceholderStage.WipeOff)
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedBackgroundColor)

        // Advance clock by one cycle, confirm HidePlaceholder, and verify shimmer is gone
        placeholderState.advanceFrameMillisAndCheckState(
            PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS,
            PlaceholderStage.HidePlaceholder,
        )
        rule.onNodeWithTag(TEST_TAG).captureToImage().assertContainsColor(expectedBackgroundColor)
    }

    @Composable
    fun TestPlaceholderButton(contents: String?, currentState: StableRef<PlaceholderState?>) {
        val placeholderState =
            rememberPlaceholderState(isVisible = contents == null).also { currentState.value = it }
        Button(
            modifier = Modifier.testTag(TEST_TAG).placeholderShimmer(placeholderState),
            content = {},
            onClick = {},
        )
    }

    @Test
    fun placeholder_lambda_updates_correctly() {
        val placeholderState = StableRef<PlaceholderState?>(null)
        val contents = mutableStateOf<String?>(null)
        setContentWithCoordinator {
            TestPlaceholderButton(contents = contents.value, placeholderState)
        }

        // Wait for idle, initialize frame clock, and verify initial ShowPlaceholder stage
        rule.waitForIdle()
        placeholderState.value?.initializeTestFrameMillis()
        assertThat(placeholderState.value).isNotNull()
        assertThat(placeholderState.value?.placeholderStage)
            .isEqualTo(PlaceholderStage.ShowPlaceholder)

        // Update contents to trigger WipeOff stage and verify transition
        contents.value = "Test"
        placeholderState.value?.advanceFrameMillisAndCheckState(1, PlaceholderStage.WipeOff)

        // Advance wipe-off duration and verify transition to HidePlaceholder
        placeholderState.value?.advanceFrameMillisAndCheckState(
            PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS,
            PlaceholderStage.HidePlaceholder,
        )
    }

    @Test
    fun placeholder_state_with_no_modifier_does_not_animate() {
        val visible = mutableStateOf(true)
        lateinit var placeholderState: PlaceholderState
        setContentWithCoordinator {
            // Make sure the AnimationCoordinator is running, to ensure it doesn't interfere.
            DisposableEffect(Unit) {
                animationCoordinator.register()
                onDispose { animationCoordinator.unregister() }
            }
            placeholderState = rememberPlaceholderState(isVisible = visible.value)
        }
        placeholderState.initializeTestFrameMillis()

        rule.runOnIdle { visible.value = false }
        rule.waitForIdle()

        // No Modifiers using the state, transition in instant.
        assertThat(placeholderState.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)
    }

    @Test
    fun animationCoordinator_disposedAutoAdvanceFalse_doesNotFreezeNextAppScaffoldReveal() {
        var activeScaffold by mutableStateOf(1)
        var secondVisible by mutableStateOf(true)
        var firstCoordinator: AnimationCoordinator? = null
        var secondCoordinator: AnimationCoordinator? = null
        var secondState: PlaceholderState? = null
        val contentColor = Color.Red
        val placeholderColor = Color.Blue
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            when (activeScaffold) {
                1 -> {
                    AppScaffold {
                        firstCoordinator = LocalAnimationCoordinator.current
                        val firstState = rememberPlaceholderState(isVisible = true)
                        Box(
                            Modifier.size(48.dp)
                                .placeholderShimmer(firstState)
                                .placeholder(firstState, color = placeholderColor)
                                .background(contentColor)
                        )
                    }
                }
                2 -> {
                    AppScaffold {
                        secondCoordinator = LocalAnimationCoordinator.current
                        val state = rememberPlaceholderState(isVisible = secondVisible)
                        secondState = state
                        Box(
                            Modifier.testTag(TEST_TAG)
                                .size(48.dp)
                                .placeholderShimmer(state)
                                .placeholder(state, color = placeholderColor)
                                .background(contentColor)
                        )
                    }
                }
            }
        }

        // Let the first AppScaffold's Looper run infinite animation frames so frameMillis becomes a
        // real virtual timestamp.
        advanceFramesToStartLooper()
        rule.runOnUiThread {
            assertThat(firstCoordinator).isNotNull()
            assertThat(firstCoordinator!!.frameMillis.longValue).isNotEqualTo(Long.MAX_VALUE)
        }

        // Dispose the first AppScaffold completely (mirroring end-of-test composition disposal).
        rule.runOnUiThread { activeScaffold = 0 }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(firstCoordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }

        // Re-enable autoAdvance (mirroring a subsequent test in the same JVM where
        // InfiniteAnimationPolicy cancels withInfiniteAnimationFrameMillis) and compose a fresh
        // AppScaffold.
        rule.mainClock.autoAdvance = true
        rule.runOnUiThread { activeScaffold = 2 }
        rule.runOnIdle {
            assertThat(secondCoordinator).isNotNull()
            assertThat(secondCoordinator).isNotSameInstanceAs(firstCoordinator)
            assertThat(secondCoordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
            assertThat(secondState!!.placeholderStage).isEqualTo(PlaceholderStage.ShowPlaceholder)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(placeholderColor)
            assertDoesNotContainColor(contentColor)
        }

        // Reveal content: wipe-off must not freeze at 0% against a stale timestamp.
        rule.runOnIdle { secondVisible = false }
        rule.runOnIdle {
            assertThat(secondState!!.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(contentColor)
            assertDoesNotContainColor(placeholderColor)
        }
    }

    @Test
    fun animationCoordinator_looperCancelledByAutoAdvance_resetsFrameMillisAndAllowsReveal() {
        var visible by mutableStateOf(true)
        var coordinator: AnimationCoordinator? = null
        var placeholderState: PlaceholderState? = null
        val contentColor = Color.Red
        val placeholderColor = Color.Blue
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                coordinator = LocalAnimationCoordinator.current
                val state = rememberPlaceholderState(isVisible = visible)
                placeholderState = state
                Box(
                    Modifier.testTag(TEST_TAG)
                        .size(48.dp)
                        .placeholderShimmer(state)
                        .placeholder(state, color = placeholderColor)
                        .background(contentColor)
                )
            }
        }

        // Start Looper and verify frameMillis advances to a real timestamp
        advanceFramesToStartLooper()
        rule.runOnUiThread {
            assertThat(coordinator).isNotNull()
            assertThat(coordinator!!.frameMillis.longValue).isNotEqualTo(Long.MAX_VALUE)
        }

        // Re-enabling autoAdvance while AppScaffold stays composed triggers InfiniteAnimationPolicy
        // cancellation in Looper(), whose finally block must reset frameMillis.
        rule.mainClock.autoAdvance = true
        rule.runOnIdle {
            assertThat(coordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
            visible = false
        }

        // Verify placeholder hides and content is revealed
        rule.runOnIdle {
            assertThat(placeholderState!!.placeholderStage)
                .isEqualTo(PlaceholderStage.HidePlaceholder)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(contentColor)
            assertDoesNotContainColor(placeholderColor)
        }
    }

    @Test
    fun animationCoordinator_twoAppScaffolds_areIsolated() {
        var firstCoordinator: AnimationCoordinator? = null
        var secondCoordinator: AnimationCoordinator? = null
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            Box {
                AppScaffold {
                    firstCoordinator = LocalAnimationCoordinator.current
                    val state = rememberPlaceholderState(isVisible = true)
                    Box(Modifier.size(24.dp).placeholderShimmer(state))
                }
                AppScaffold { secondCoordinator = LocalAnimationCoordinator.current }
            }
        }

        advanceFramesToStartLooper()

        rule.runOnUiThread {
            assertThat(firstCoordinator).isNotNull()
            assertThat(secondCoordinator).isNotNull()
            assertThat(firstCoordinator).isNotSameInstanceAs(secondCoordinator)
            assertThat(firstCoordinator!!.frameMillis.longValue).isNotEqualTo(Long.MAX_VALUE)
            assertThat(secondCoordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun placeholderState_createdOutsideAppScaffold_usesAppScaffoldCoordinator() {
        val hoistedState = PlaceholderState(isVisible = true)
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                Box(Modifier.size(48.dp).placeholderShimmer(hoistedState).placeholder(hoistedState))
            }
        }

        // Start Looper, verify initial ShowPlaceholder stage, then hide and verify WipeOff
        advanceFramesToStartLooper()
        rule.runOnUiThread {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.ShowPlaceholder)
            hoistedState.isVisible = false
        }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
        }

        // Advance past wipe-off duration and verify HidePlaceholder stage
        rule.mainClock.advanceTimeBy(PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS + 100L)
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)
        }
    }

    @Test
    fun placeholderState_detachedMidAnimation_doesNotResurrectOnReattach() {
        val hoistedState = PlaceholderState(isVisible = true)
        val coordinator = AnimationCoordinator()
        var attached by mutableStateOf(true)
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalAnimationCoordinator provides coordinator) {
                if (attached) {
                    Box(
                        Modifier.size(48.dp)
                            .placeholderShimmer(hoistedState)
                            .placeholder(hoistedState)
                    )
                }
            }
        }

        // Start wipe-off transition, verify WipeOff stage, then detach
        rule.runOnIdle {
            coordinator.frameMillis.longValue = 1000L
            hoistedState.isVisible = false
            coordinator.frameMillis.longValue = 1001L
        }
        rule.runOnIdle {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
            attached = false
        }

        // Verify the transition does not resume when frameMillis returns to the old window before
        // re-attaching.
        rule.runOnIdle {
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)

            coordinator.frameMillis.longValue = 1050L
            attached = true
        }
        rule.runOnIdle {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)
        }
    }

    @Test
    fun placeholderState_coordinatorChangesToNull_clearsCoordinatorReference() {
        val hoistedState = PlaceholderState(isVisible = true)
        val coordinator = AnimationCoordinator()
        var activeCoordinator by mutableStateOf<AnimationCoordinator?>(coordinator)
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalAnimationCoordinator provides activeCoordinator) {
                Box(Modifier.size(48.dp).placeholderShimmer(hoistedState).placeholder(hoistedState))
            }
        }

        // Tick coordinator, verify state observes it, then switch coordinator to null
        rule.runOnIdle { coordinator.frameMillis.longValue = 1000L }
        rule.runOnIdle {
            assertThat(hoistedState.frameTimeMillis).isEqualTo(1000L)
            activeCoordinator = null
        }

        // Verify old coordinator resets and future ticks are ignored, then hide placeholder
        rule.runOnIdle {
            assertThat(coordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
            // Even if the old coordinator ticks again for another consumer, hoistedState must not
            // observe it.
            coordinator.frameMillis.longValue = 2000L
        }
        rule.runOnIdle {
            assertThat(hoistedState.frameTimeMillis).isEqualTo(Long.MAX_VALUE)
            hoistedState.isVisible = false
        }

        // Verify placeholder transitions immediately to HidePlaceholder
        rule.runOnIdle {
            assertThat(hoistedState.placeholderStage).isEqualTo(PlaceholderStage.HidePlaceholder)
        }
    }

    @Test
    fun placeholderShimmer_updatePlaceholderState_sameCoordinator_preservesFrameMillis() {
        verifyUpdatePlaceholderStateSameCoordinatorPreservesFrameMillis { placeholderShimmer(it) }
    }

    @Test
    fun placeholder_updatePlaceholderState_sameCoordinator_preservesFrameMillis() {
        verifyUpdatePlaceholderStateSameCoordinatorPreservesFrameMillis { placeholder(it) }
    }

    private fun verifyUpdatePlaceholderStateSameCoordinatorPreservesFrameMillis(
        placeholderModifier: @Composable Modifier.(PlaceholderState) -> Modifier
    ) {
        val firstState = PlaceholderState(isVisible = true)
        val secondState = PlaceholderState(isVisible = true)
        var activeState by mutableStateOf(firstState)
        var attached by mutableStateOf(true)
        setContentWithCoordinator {
            if (attached) {
                Box(Modifier.size(48.dp).placeholderModifier(activeState))
            }
        }

        // Set frame time, swap active state, verify transfer, and start wipe-off
        rule.runOnIdle { animationCoordinator.frameMillis.longValue = 1000L }
        rule.runOnIdle { activeState = secondState }
        rule.runOnIdle {
            assertThat(animationCoordinator.frameMillis.longValue).isEqualTo(1000L)
            assertThat(firstState.frameTimeMillis).isEqualTo(Long.MAX_VALUE)
            assertThat(secondState.frameTimeMillis).isEqualTo(1000L)

            secondState.isVisible = false
            animationCoordinator.frameMillis.longValue = 1001L
        }

        // Verify WipeOff stage, detach modifier, and verify coordinator and state reset
        rule.runOnIdle {
            assertThat(secondState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
            attached = false
        }
        rule.runOnIdle {
            assertThat(animationCoordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
            assertThat(secondState.frameTimeMillis).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun placeholderShimmer_updateColorAndShape_sameStateAndCoordinator_preservesActiveAnimation() {
        val placeholderState = PlaceholderState(isVisible = true)
        var shimmerColor by mutableStateOf(Color.Blue)
        var shimmerShape by mutableStateOf<Shape>(RectangleShape)
        setContentWithCoordinator {
            Box(
                Modifier.size(48.dp)
                    .placeholderShimmer(
                        placeholderState = placeholderState,
                        shape = shimmerShape,
                        color = shimmerColor,
                    )
            )
        }

        // Start wipe-off animation, verify WipeOff stage, then update color and shape
        rule.runOnIdle {
            animationCoordinator.frameMillis.longValue = 1000L
            placeholderState.isVisible = false
            animationCoordinator.frameMillis.longValue = 1050L
        }
        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
            shimmerColor = Color.Red
            shimmerShape = CircleShape
        }

        // Verify WipeOff continues, advance to end of wipe-off, and verify HidePlaceholder
        rule.runOnIdle {
            assertThat(animationCoordinator.frameMillis.longValue).isEqualTo(1050L)
            assertThat(placeholderState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)

            animationCoordinator.frameMillis.longValue =
                1000L + PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS
        }
        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage)
                .isEqualTo(PlaceholderStage.HidePlaceholder)
        }
    }

    @Test
    fun placeholder_updateColorAndShape_redrawsAndPreservesActiveAnimation() {
        val placeholderState = PlaceholderState(isVisible = true)
        val backgroundColor = Color.Green
        var placeholderColor by mutableStateOf(Color.Blue)
        var placeholderShape by mutableStateOf<Shape>(RectangleShape)
        setContentWithCoordinator {
            Box(
                Modifier.testTag(TEST_TAG)
                    .size(48.dp)
                    .background(backgroundColor)
                    .placeholder(
                        placeholderState = placeholderState,
                        shape = placeholderShape,
                        color = placeholderColor,
                    )
            )
        }

        // Advance frame and verify initial blue placeholder color
        rule.runOnIdle { animationCoordinator.frameMillis.longValue = 1000L }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(Color.Blue)
            assertDoesNotContainColor(backgroundColor)
        }

        // Update color and shape and verify red circle redraws over green background
        rule.runOnIdle {
            placeholderColor = Color.Red
            placeholderShape = CircleShape
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(Color.Red)
            assertContainsColor(backgroundColor)
            assertDoesNotContainColor(Color.Blue)
        }

        // Start wipe-off, verify WipeOff stage, then update color and shape mid-animation
        rule.runOnIdle {
            placeholderState.isVisible = false
            animationCoordinator.frameMillis.longValue = 1050L
        }
        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
            placeholderColor = Color.Yellow
            placeholderShape = RectangleShape
        }

        // Verify WipeOff continues, advance to end of wipe-off, and verify HidePlaceholder
        rule.runOnIdle {
            assertThat(animationCoordinator.frameMillis.longValue).isEqualTo(1050L)
            assertThat(placeholderState.placeholderStage).isEqualTo(PlaceholderStage.WipeOff)
            animationCoordinator.frameMillis.longValue =
                1000L + PLACEHOLDER_WIPE_OFF_PROGRESSION_DURATION_MS
        }
        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage)
                .isEqualTo(PlaceholderStage.HidePlaceholder)
        }
    }

    @Test
    fun placeholder_toggleReduceMotion_skipsRegistrationAndDrawsStaticPlaceholder() {
        var reduceMotion by mutableStateOf(true)
        var visible by mutableStateOf(true)
        var coordinator: AnimationCoordinator? = null
        lateinit var placeholderState: PlaceholderState
        val contentColor = Color.Green
        val placeholderColor = Color.Blue
        rule.mainClock.autoAdvance = false
        rule.setContentWithTheme {
            AppScaffold {
                coordinator = LocalAnimationCoordinator.current
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    placeholderState = rememberPlaceholderState(isVisible = visible)
                    // Place background before placeholder (without placeholderShimmer) so we test
                    // PlaceholderModifierNode registration in isolation and verify static drawing
                    // when graphicsLayer is omitted under Reduce Motion.
                    Box(
                        Modifier.testTag(TEST_TAG)
                            .size(48.dp)
                            .background(contentColor)
                            .placeholder(
                                placeholderState = placeholderState,
                                shape = RectangleShape,
                                color = placeholderColor,
                            )
                    )
                }
            }
        }

        // Verify coordinator stays idle and static placeholder is drawn under Reduce Motion
        advanceFramesToStartLooper()
        rule.runOnUiThread {
            assertThat(coordinator).isNotNull()
            assertThat(coordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(placeholderColor)
            assertDoesNotContainColor(contentColor)
        }

        // Hide placeholder and verify instant content reveal while coordinator stays idle
        rule.runOnUiThread { visible = false }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(placeholderState.placeholderStage)
                .isEqualTo(PlaceholderStage.HidePlaceholder)
            assertThat(coordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(contentColor)
            assertDoesNotContainColor(placeholderColor)
        }

        // Disable Reduce Motion, verify coordinator starts ticking, then re-enable it
        rule.runOnUiThread {
            visible = true
            reduceMotion = false
        }
        advanceFramesToStartLooper()
        rule.runOnUiThread {
            assertThat(coordinator!!.frameMillis.longValue).isNotEqualTo(Long.MAX_VALUE)
            reduceMotion = true
        }

        // Advance a frame and verify coordinator resets to idle
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            assertThat(coordinator!!.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)
        }
    }

    @Test
    fun rememberPlaceholderState_coordinatorChanges_preservesStateInstance() {
        val firstCoordinator = AnimationCoordinator()
        val secondCoordinator = AnimationCoordinator()
        var activeCoordinator by mutableStateOf(firstCoordinator)
        val recordedStates = mutableListOf<PlaceholderState>()
        rule.setContentWithTheme {
            CompositionLocalProvider(LocalAnimationCoordinator provides activeCoordinator) {
                val state = rememberPlaceholderState(isVisible = true)
                SideEffect { recordedStates.add(state) }
                Box(Modifier.size(48.dp).placeholderShimmer(state).placeholder(state))
            }
        }

        // Tick first coordinator, verify state observes it, then switch to second coordinator
        var initialCount = 0
        rule.runOnIdle {
            firstCoordinator.frameMillis.longValue = 1000L
            initialCount = recordedStates.size
            assertThat(initialCount).isAtLeast(1)
            assertThat(recordedStates.last().frameTimeMillis).isEqualTo(1000L)

            activeCoordinator = secondCoordinator
        }

        // Verify state instance is preserved and first coordinator resets, then tick first again
        rule.runOnIdle {
            assertThat(recordedStates.size).isGreaterThan(initialCount)
            val expectedState = recordedStates.first()
            recordedStates.forEach { assertThat(it).isSameInstanceAs(expectedState) }
            assertThat(firstCoordinator.frameMillis.longValue).isEqualTo(Long.MAX_VALUE)

            // Confirm firstCoordinator is no longer observed even if it ticks again.
            firstCoordinator.frameMillis.longValue = 1200L
        }

        // Verify first coordinator is ignored, tick second coordinator, and verify update
        rule.runOnIdle {
            assertThat(recordedStates.last().frameTimeMillis).isEqualTo(Long.MAX_VALUE)

            secondCoordinator.frameMillis.longValue = 1500L
        }
        rule.runOnIdle { assertThat(recordedStates.last().frameTimeMillis).isEqualTo(1500L) }
    }

    @Test
    fun placeholder_withoutAppScaffold_transitionsWithoutFreezing() {
        var visible by mutableStateOf(true)
        lateinit var placeholderState: PlaceholderState
        val contentColor = Color.Red
        val placeholderColor = Color.Blue
        rule.setContentWithTheme {
            placeholderState = rememberPlaceholderState(isVisible = visible)
            Box(
                Modifier.testTag(TEST_TAG)
                    .size(48.dp)
                    .placeholderShimmer(placeholderState)
                    .placeholder(placeholderState, color = placeholderColor)
                    .background(contentColor)
            )
        }
        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage)
                .isEqualTo(PlaceholderStage.ShowPlaceholder)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(placeholderColor)
            assertDoesNotContainColor(contentColor)
        }

        rule.runOnIdle { visible = false }

        rule.runOnIdle {
            assertThat(placeholderState.placeholderStage)
                .isEqualTo(PlaceholderStage.HidePlaceholder)
        }
        rule.onNodeWithTag(TEST_TAG).captureToImage().run {
            assertContainsColor(contentColor)
            assertDoesNotContainColor(placeholderColor)
        }
    }

    private fun advanceFramesToStartLooper() {
        // Frame 1 attaches modifiers and sets running = true; frame 2 recomposes Looper() and
        // suspends on withInfiniteAnimationFrameMillis; frame 3 delivers the first frame time.
        repeat(3) { rule.mainClock.advanceTimeByFrame() }
    }

    private fun PlaceholderState.advanceFrameMillisAndCheckState(
        timeToAdd: Long,
        expectedStage: PlaceholderStage,
    ) {
        updateFrameMillis(animationCoordinator.frameMillis.longValue + timeToAdd)
        assertThat(placeholderStage).isEqualTo(expectedStage)
    }

    private fun PlaceholderState.advanceToNextPlaceholderAnimationLoopAndCheckStage(
        expectedStage: PlaceholderStage
    ) {
        updateFrameMillis(
            animationCoordinator.frameMillis.longValue + PLACEHOLDER_SHIMMER_DURATION_MS
        )
        assertThat(placeholderStage).isEqualTo(expectedStage)
    }

    private fun PlaceholderState.initializeTestFrameMillis(
        initialPlaceholderStage: PlaceholderStage = PlaceholderStage.ShowPlaceholder
    ): Long {
        val currentTime = rule.mainClock.currentTime
        updateFrameMillis(currentTime)
        assertThat(placeholderStage).isEqualTo(initialPlaceholderStage)
        return currentTime
    }

    private fun PlaceholderState.moveToStartOfNextAnimationLoop(
        expectedPlaceholderStage: PlaceholderStage = PlaceholderStage.ShowPlaceholder
    ) {
        val animationLoopStart =
            (animationCoordinator.frameMillis.longValue.div(
                PLACEHOLDER_SHIMMER_GAP_BETWEEN_ANIMATION_LOOPS_MS
            ) + 1) * PLACEHOLDER_SHIMMER_GAP_BETWEEN_ANIMATION_LOOPS_MS
        updateFrameMillis(animationLoopStart)
        assertThat(placeholderStage).isEqualTo(expectedPlaceholderStage)
    }

    private fun PlaceholderState.updateFrameMillis(time: Long) {
        // We manually update the frame clock for testing, since withInfiniteAnimationFrameMillis
        // doesn't work in tests.
        animationCoordinator.frameMillis.longValue = time
        rule.waitForIdle()
    }

    // These were part of Placeholder, they are not needed anymore but we leave it here to keep the
    // tests and verify we don't break anything.
    private val PlaceholderState.placeholderStage: PlaceholderStage
        get() =
            if (isVisible) {
                if (isAnimationRunning) PlaceholderStage.ResetContent
                else PlaceholderStage.ShowPlaceholder
            } else {
                if (isAnimationRunning) PlaceholderStage.WipeOff
                else PlaceholderStage.HidePlaceholder
            }

    @JvmInline
    /** Enumerate the possible stages (states) that a placeholder can be in. */
    internal value class PlaceholderStage internal constructor(internal val type: Int) {
        companion object {
            /** Show placeholders and placeholder effects. Use when waiting for content to load. */
            val ShowPlaceholder: PlaceholderStage = PlaceholderStage(0)

            /**
             * Wipe off placeholder effects. Used to animate the wiping away of placeholders and
             * revealing the content underneath. Enter this stage from [ShowPlaceholder] when the
             * next animation loop is started and the content is ready.
             */
            val WipeOff: PlaceholderStage = PlaceholderStage(1)

            /**
             * Indicates that placeholders no longer to be shown. Enter this stage from [WipeOff] in
             * the loop after the wipe-off animation.
             */
            val HidePlaceholder: PlaceholderStage = PlaceholderStage(2)

            /**
             * Resets the component to remove the content and reinstate the placeholders so that new
             * content can be loaded. Enter this stage from [HidePlaceholder] and exit to
             * [ShowPlaceholder].
             */
            val ResetContent: PlaceholderStage = PlaceholderStage(3)
        }

        override fun toString(): String {
            return when (this) {
                ShowPlaceholder -> "PlaceholderStage.ShowPlaceholder"
                WipeOff -> "PlaceholderStage.WipeOff"
                ResetContent -> "PlaceholderStage.ResetContent"
                else -> "PlaceholderStage.HidePlaceholder"
            }
        }
    }
}
