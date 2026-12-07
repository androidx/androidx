/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.material3

import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.internal.HorizontalSemanticsBoundsPadding
import androidx.compose.material3.tokens.SliderTokens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEqualTo
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class SliderTest {
    private val tag = "slider"
    private val SliderTolerance = 0.003f

    @get:Rule val rule = createComposeRule()

    @Test
    fun sliderPosition_valueCoercion() {
        val state = SliderState(0f)
        rule.setContent {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }
        rule.runOnIdle { state.value = 2f }
        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f, 0))
        rule.runOnIdle { state.value = -123145f }
        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun sliderPosition_stepsThrowWhenLessThanZero() {
        rule.setContent { Slider(state = SliderState(value = 0f, steps = -1), onValueChange = {}) }
    }

    @Test
    fun slider_semantics_continuous() {
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule
            .onNodeWithTag(tag)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 0))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

        rule.runOnUiThread { state.value = 0.5f }

        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f, 0))

        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(0.7f)
        }

        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(0.7f, 0f..1f, 0))
    }

    @Test
    fun slider_semantics_stepped() {
        val state = SliderState(0f, steps = 4)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule
            .onNodeWithTag(tag)
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 4))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

        rule.runOnUiThread { state.value = 0.6f }

        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(0.6f, 0f..1f, 4))

        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(0.75f)
        }

        rule.onNodeWithTag(tag).assertRangeInfoEquals(ProgressBarRangeInfo(0.8f, 0f..1f, 4))
    }

    @Test
    fun slider_semantics_focusable() {
        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = SliderState(0f),
                onValueChange = {},
                modifier = Modifier.testTag(tag),
            )
        }

        rule.onNodeWithTag(tag).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Focused))
    }

    @Test
    fun slider_semantics_disabled() {
        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = SliderState(0f),
                onValueChange = {},
                modifier = Modifier.testTag(tag),
                enabled = false,
            )
        }

        rule.onNodeWithTag(tag).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
    }

    @Test
    fun slider_drag() {
        val state = SliderState(0f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + 100 - slop)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun slider_drag_out_of_bounds() {
        val state = SliderState(0f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(width.toFloat() + 100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + 100 - slop)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun slider_tap() {
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX + 50, centerY))
            up()
            expected = calculateFraction(left, right, centerX + 50)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun vertical_slider_tap() {
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            VerticalSlider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX, centerY + 50))
            up()
            expected = calculateFraction(top, bottom, centerY + 50)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    /** Guarantee slider doesn't move as we scroll, tapping still works */
    @Test
    fun slider_scrollableContainer() {
        val state = SliderState(0f)
        val offset = mutableStateOf(0f)

        rule.setContent {
            Column(
                modifier =
                    Modifier.height(2000.dp)
                        .scrollable(
                            orientation = Orientation.Vertical,
                            state =
                                rememberScrollableState { delta ->
                                    offset.value += delta
                                    delta
                                },
                        )
            ) {
                Slider(
                    state = state,
                    onValueChange = { state.value = it },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule.runOnIdle { Truth.assertThat(offset.value).isEqualTo(0f) }

        // Just scroll
        rule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
            down(Offset(centerX, centerY))
            moveBy(Offset(0f, 500f))
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(offset.value).isGreaterThan(0f)
            Truth.assertThat(state.value).isEqualTo(0f)
        }

        // Tap
        var expected = 0f
        rule.onNodeWithTag(tag, useUnmergedTree = true).performTouchInput {
            click(Offset(centerX, centerY))
            expected = calculateFraction(left, right, centerX)
        }

        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun slider_tap_rangeChange() {
        val rangeEnd = mutableStateOf(0.25f)
        lateinit var state: SliderState

        rule.setMaterialContent(lightColorScheme()) {
            state = remember(rangeEnd.value) { SliderState(0f, trackRange = 0f..rangeEnd.value) }
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        // change to 1 since [calculateFraction] coerces between 0..1
        rule.runOnUiThread { rangeEnd.value = 1f }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            click(Offset(centerX + 50, centerY))
            expected = calculateFraction(left, right, centerX + 50)
        }

        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun slider_drag_rtl() {
        val state = SliderState(0f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                slop = LocalViewConfiguration.current.touchSlop
                Slider(
                    state = state,
                    onValueChange = { state.value = it },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            up()
            // subtract here as we're in rtl and going in the opposite direction
            expected = calculateFraction(left, right, centerX - 100 + slop)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun slider_tap_rtl() {
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Slider(
                    state = state,
                    onValueChange = { state.value = it },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX + 50, centerY))
            up()
            expected = calculateFraction(left, right, centerX - 50)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    private fun calculateFraction(left: Float, right: Float, pos: Float) =
        with(rule.density) {
            val offset = (ThumbWidth / 2).toPx()
            val start = left + offset
            val end = right - offset
            ((pos - start) / (end - start)).coerceIn(0f, 1f)
        }

    @Test
    fun slider_sizes() {
        val state = SliderState(0f)
        rule
            .setMaterialContentForSizeAssertions(
                parentMaxWidth = 100.dp,
                parentMaxHeight = 100.dp,
            ) {
                Slider(state = state, onValueChange = {})
            }
            .assertHeightIsEqualTo(48.dp)
            .assertWidthIsEqualTo(100.dp)
    }

    @Test
    fun slider_sizes_within_row() {
        val rowWidth = 100.dp
        val spacerWidth = 10.dp

        rule.setMaterialContent(lightColorScheme()) {
            Row(modifier = Modifier.requiredWidth(rowWidth)) {
                Spacer(Modifier.width(spacerWidth))
                Slider(
                    state = SliderState(0f),
                    onValueChange = {},
                    modifier = Modifier.testTag(tag).weight(1f),
                )
                Spacer(Modifier.width(spacerWidth))
            }
        }

        rule
            .onNodeWithTag(tag)
            .assertWidthIsEqualTo(rowWidth - spacerWidth * 2 + HorizontalSemanticsBoundsPadding * 2)
            .assertHeightIsEqualTo(SliderTokens.HandleHeight)
    }

    @Test
    fun slider_min_size() {
        rule.setMaterialContent(lightColorScheme()) {
            Box(Modifier.requiredSize(0.dp)) {
                Slider(
                    state = SliderState(0f),
                    onValueChange = {},
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule
            .onNodeWithTag(tag)
            .assertWidthIsEqualTo(
                SliderTokens.HandleWidth + HorizontalSemanticsBoundsPadding * 2,
                tolerance = 1.dp,
            )
            .assertHeightIsEqualTo(SliderTokens.InactiveTrackHeight)
    }

    @Test
    fun slider_noUnwantedCallbackCalls() {
        val callCount = mutableStateOf(0f)
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { callCount.value += 1 },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnIdle { Truth.assertThat(callCount.value).isEqualTo(0f) }
    }

    @Test
    fun slider_valueChangeFinished_calledOnce() {
        val callCount = mutableStateOf(0f)
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
                onValueChangeFinished = { callCount.value += 1 },
            )
        }

        rule.runOnIdle { Truth.assertThat(callCount.value).isEqualTo(0) }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(50f, 50f))
            up()
        }

        rule.runOnIdle { Truth.assertThat(callCount.value).isEqualTo(1) }
    }

    @Test
    fun slider_setProgress_callsOnValueChangeFinished() {
        val callCount = mutableStateOf(0)
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
                onValueChangeFinished = { callCount.value += 1 },
            )
        }

        rule.runOnIdle { Truth.assertThat(callCount.value).isEqualTo(0) }

        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetProgress) {
            val _ = it(0.8f)
        }

        rule.runOnIdle { Truth.assertThat(callCount.value).isEqualTo(1) }
    }

    @Test
    fun slider_interactionSource_resetWhenDisposed() {
        val interactionSource = MutableInteractionSource()
        var emitSlider by mutableStateOf(true)

        var scope: CoroutineScope? = null

        rule.setContent {
            scope = rememberCoroutineScope()
            Box {
                if (emitSlider) {
                    Slider(
                        state = SliderState(0.5f),
                        onValueChange = {},
                        modifier = Modifier.testTag(tag),
                        interactionSource = interactionSource,
                    )
                }
            }
        }

        val interactions = mutableListOf<Interaction>()

        scope!!.launch { interactionSource.interactions.collect { interactions.add(it) } }

        rule.runOnIdle { Truth.assertThat(interactions).isEmpty() }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
        }

        rule.runOnIdle {
            Truth.assertThat(interactions).hasSize(3)
            Truth.assertThat(interactions[1]).isInstanceOf(DragInteraction.Start::class.java)
            Truth.assertThat(interactions.first()).isInstanceOf(PressInteraction.Press::class.java)
            Truth.assertThat(interactions[2]).isInstanceOf(PressInteraction.Cancel::class.java)
            Truth.assertThat((interactions[2] as PressInteraction.Cancel).press)
                .isEqualTo(interactions.first())
        }

        // Dispose
        rule.runOnIdle { emitSlider = false }

        rule.runOnIdle {
            Truth.assertThat(interactions).hasSize(4)
            Truth.assertThat(interactions[1]).isInstanceOf(DragInteraction.Start::class.java)
            Truth.assertThat(interactions[3]).isInstanceOf(DragInteraction.Cancel::class.java)
            Truth.assertThat((interactions[3] as DragInteraction.Cancel).start)
                .isEqualTo(interactions[1])
            Truth.assertThat(interactions.first()).isInstanceOf(PressInteraction.Press::class.java)
            Truth.assertThat(interactions[2]).isInstanceOf(PressInteraction.Cancel::class.java)
            Truth.assertThat((interactions[2] as PressInteraction.Cancel).press)
                .isEqualTo(interactions.first())
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun slider_label_staysVisible_whenHoverExitsWhileStillPressedOrDragging() {
        val labelTag = "label"
        val interactionSource = MutableInteractionSource()
        lateinit var scope: CoroutineScope
        rule.setMaterialContent(lightColorScheme()) {
            scope = rememberCoroutineScope()
            Label(
                label = { Text(text = "label", modifier = Modifier.testTag(labelTag)) },
                interactionSource = interactionSource,
            ) {
                Box(Modifier.requiredSize(48.dp).testTag(tag))
            }
        }

        // The label is hidden until the anchor is interacted with.
        rule.onNodeWithTag(labelTag).assertDoesNotExist()

        // Emit the interaction sequence produced when dragging the slider by its thumb: hover the
        // thumb, press, start dragging, then exit the hover while the drag is still ongoing.
        val hoverEnter = HoverInteraction.Enter()
        scope.launch {
            interactionSource.emit(hoverEnter)
            interactionSource.emit(PressInteraction.Press(Offset.Zero))
            interactionSource.emit(DragInteraction.Start())
            interactionSource.emit(HoverInteraction.Exit(hoverEnter))
        }
        rule.waitForIdle()

        // A press and a drag are still active, so the label must remain visible.
        rule.onNodeWithTag(labelTag).assertIsDisplayed()
    }

    @Test
    fun slider_onValueChangedFinish_afterTap() {
        var changedFlag = false
        rule.setContent {
            Slider(
                state = remember { SliderState(0f) },
                onValueChange = {},
                modifier = Modifier.testTag(tag),
                onValueChangeFinished = { changedFlag = true },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput { click(center) }

        rule.runOnIdle { Truth.assertThat(changedFlag).isTrue() }
    }

    @Test
    fun slider_zero_width() {
        rule
            .setMaterialContentForSizeAssertions(parentMaxHeight = 0.dp, parentMaxWidth = 0.dp) {
                Slider(remember { SliderState(1f) }, onValueChange = {})
            }
            .assertHeightIsEqualTo(0.dp)
            .assertWidthIsEqualTo(0.dp)
    }

    @Test
    fun slider_thumb_recomposition() {
        val state = SliderState(0f)
        val recompositionCounter = SliderRecompositionCounter()

        rule.setContent {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
                thumb = { sliderState -> recompositionCounter.OuterContent(sliderState) },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            moveBy(Offset(-100f, 0f))
            moveBy(Offset(100f, 0f))
        }
        rule.runOnIdle {
            Truth.assertThat(recompositionCounter.outerRecomposition).isEqualTo(1)
            Truth.assertThat(recompositionCounter.innerRecomposition).isEqualTo(4)
        }
    }

    @Test
    fun slider_track_recomposition() {
        val state = SliderState(0f)
        val recompositionCounter = SliderRecompositionCounter()

        rule.setContent {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
                track = { sliderState -> recompositionCounter.OuterContent(sliderState) },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            moveBy(Offset(-100f, 0f))
            moveBy(Offset(100f, 0f))
        }
        rule.runOnIdle {
            Truth.assertThat(recompositionCounter.outerRecomposition).isEqualTo(1)
            Truth.assertThat(recompositionCounter.innerRecomposition).isEqualTo(4)
        }
    }

    @Test
    fun slider_parentWithInfiniteWidth_minWidth() {
        val state = SliderState(0f)
        rule
            .setMaterialContentForSizeAssertions {
                Box(modifier = Modifier.requiredWidth(Int.MAX_VALUE.dp)) {
                    Slider(state = state, onValueChange = {})
                }
            }
            .assertWidthIsEqualTo(48.dp)
    }

    @Test
    fun slider_rowWithInfiniteWidth() {
        rule.setContent {
            Row(modifier = Modifier.requiredWidth(Int.MAX_VALUE.dp)) {
                Slider(
                    state = remember { SliderState(0f) },
                    onValueChange = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun slider_onValueChangeFinishedWithSnackbar() {
        lateinit var state: SliderState
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                content = { _ ->
                    state = remember { SliderState(value = 0f) }
                    slop = LocalViewConfiguration.current.touchSlop
                    Slider(
                        state = state,
                        onValueChange = { state.value = it },
                        modifier = Modifier.testTag(tag),
                        onValueChangeFinished = {
                            scope.launch { snackbarHostState.showSnackbar("Snackbar Description") }
                        },
                    )
                },
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(0f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + 100 - slop)
        }
        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun rangeSlider_dragThumb() {
        val state = RangeSliderState(0f, 1f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(100f, 0f))
            expected = calculateFraction(left, right, centerX + slop + 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    // Regression test for b/415838608
    @Test
    fun rangeSlider_insideHorizontalScroll_dragMovesThumbNotScroll() {
        val state = RangeSliderState(0f, 1f)
        lateinit var scrollState: ScrollState
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            scrollState = rememberScrollState()
            // A scrollable parent that competes for horizontal drags.
            Row(Modifier.requiredWidth(200.dp).horizontalScroll(scrollState)) {
                RangeSlider(
                    state = state,
                    onValueChange = {
                        state.startValue = it.start
                        state.endValue = it.endInclusive
                    },
                    modifier = Modifier.testTag(tag).requiredWidth(200.dp),
                )
                Spacer(Modifier.requiredWidth(400.dp))
            }
        }

        rule.onNodeWithTag(tag).performTouchInput {
            // Drag the end thumb to the left, crossing the slop in a single event like a fast
            // swipe does. Without consuming that change, the parent horizontalScroll sees it,
            // crosses its own slop and scrolls by the overshoot before the slider's drag starts.
            down(Offset(right - 1f, centerY))
            moveBy(Offset(-(slop + 100f), 0f))
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(state.endValue).isLessThan(1f)
            Truth.assertThat(scrollState.value).isEqualTo(0)
        }
    }

    @Test
    fun rangeSlider_drag_out_of_bounds() {
        val state = RangeSliderState(0f, 1f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(width.toFloat() + 100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + slop + 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    @Test
    fun rangeSlider_drag_overlap_thumbs() {
        val state = RangeSliderState(0.5f, 1f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
                startThumb = { SliderDefaults.Thumb(remember { MutableInteractionSource() }) },
                endThumb = { SliderDefaults.Thumb(remember { MutableInteractionSource() }) },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(centerRight)
            moveBy(Offset(-slop, 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            up()
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0.5f)
            Truth.assertThat(state.endValue).isEqualTo(0.5f)
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(-slop, 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            up()
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(0.5f)
        }
    }

    @Test
    fun rangeSlider_tap() {
        val state = RangeSliderState(0f, 1f)

        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX + 50, centerY))
            up()
            expected = calculateFraction(left, right, centerX + 50)
        }
        rule.runOnIdle {
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
            Truth.assertThat(state.startValue).isEqualTo(0f)
        }
    }

    @Test
    fun rangeSlider_tap_rangeChange() {
        val rangeEnd = mutableStateOf(0.25f)
        lateinit var state: RangeSliderState

        rule.setMaterialContent(lightColorScheme()) {
            state =
                remember(rangeEnd.value) {
                    RangeSliderState(0f, 25f, trackRange = 0f..rangeEnd.value)
                }
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }
        // change to 1 since [calculateFraction] coerces between 0..1
        rule.runOnUiThread { rangeEnd.value = 1f }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX + 50, centerY))
            up()
            expected = calculateFraction(left, right, centerX + 50)
        }

        rule.runOnIdle { Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected) }
    }

    @Test
    fun rangeSlider_drag_rtl() {
        val state = RangeSliderState(0f, 1f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                slop = LocalViewConfiguration.current.touchSlop
                RangeSlider(
                    state = state,
                    onValueChange = {
                        state.startValue = it.start
                        state.endValue = it.endInclusive
                    },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(100f, 0f))
            up()
            // subtract here as we're in rtl and going in the opposite direction
            expected = calculateFraction(left, right, centerX - slop - 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    @Test
    fun rangeSlider_drag_out_of_bounds_rtl() {
        val state = RangeSliderState(0f, 1f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                slop = LocalViewConfiguration.current.touchSlop
                RangeSlider(
                    state = state,
                    onValueChange = {
                        state.startValue = it.start
                        state.endValue = it.endInclusive
                    },
                    modifier = Modifier.testTag(tag),
                )
            }
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(-width.toFloat(), 0f))
            moveBy(Offset(width.toFloat() + 100f, 0f))
            up()
            // subtract here as we're in rtl and going in the opposite direction
            expected = calculateFraction(left, right, centerX - slop - 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    @Test
    fun rangeSlider_closeThumbs_dragRight() {
        val state = RangeSliderState(0.5f, 0.5f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0.5f)
            Truth.assertThat(state.endValue).isEqualTo(0.5f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(100f, 0f))
            up()
            // subtract here as we're in rtl and going in the opposite direction
            expected = calculateFraction(left, right, centerX + slop + 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0.5f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    @Test
    fun rangeSlider_closeThumbs_dragLeft() {
        val state = RangeSliderState(0.5f, 0.5f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0.5f)
            Truth.assertThat(state.endValue).isEqualTo(0.5f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(center.x - 1f, center.y))
            moveBy(Offset(-slop, 0f))
            moveBy(Offset(-100f, 0f))
            up()
            // subtract here as we're in rtl and going in the opposite direction
            expected = calculateFraction(left, right, centerX - slop - 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isWithin(SliderTolerance).of(expected)
            Truth.assertThat(state.endValue).isEqualTo(0.5f)
        }
    }

    @Test
    fun rangeSlider_overlappingThumbs_tapUpdatesValue() {
        val state = RangeSliderState(0.5f, 0.8f)

        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        // Drag start thumb past end thumb so both thumbs overlap at 0.8f
        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveTo(Offset(right, centerY))
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(state.startValue).isWithin(SliderTolerance).of(0.8f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(0.8f)
        }

        // Tap to the right of the overlapping thumbs to move the end thumb
        var expectedEnd = 0f
        rule.onNodeWithTag(tag).performTouchInput {
            val tapX = left + (right - left) * 0.9f
            down(Offset(tapX, centerY))
            up()
            expectedEnd = calculateFraction(left, right, tapX)
        }

        rule.runOnIdle {
            Truth.assertThat(state.startValue).isWithin(SliderTolerance).of(0.8f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expectedEnd)
        }
    }

    /**
     * Regression test for bug: 210289161 where RangeSlider was ignoring some modifiers like weight.
     */
    @Test
    fun rangeSlider_weightModifier() {
        var sliderBounds = Rect(0f, 0f, 0f, 0f)
        val state = RangeSliderState(0f, 0.5f)
        rule.setMaterialContent(lightColorScheme()) {
            with(LocalDensity.current) {
                Row(Modifier.width(500.toDp())) {
                    Spacer(Modifier.requiredSize(100.toDp()))
                    RangeSlider(
                        state = state,
                        onValueChange = {},
                        modifier =
                            Modifier.testTag(tag).weight(1f).onGloballyPositioned {
                                sliderBounds = it.boundsInParent()
                            },
                    )
                    Spacer(Modifier.requiredSize(100.toDp()))
                }
            }
        }

        rule.runOnIdle {
            Truth.assertThat(sliderBounds.left).isEqualTo(100)
            Truth.assertThat(sliderBounds.right).isEqualTo(400)
        }
    }

    @Test
    fun rangeSlider_semantics_continuous() {
        val state = RangeSliderState(0f, 1f)

        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule
            .onAllNodes(isFocusable(), true)[0]
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f, 0))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

        rule
            .onAllNodes(isFocusable(), true)[1]
            .assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f, 0))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

        rule.runOnUiThread {
            state.startValue = 0.5f
            state.endValue = 0.75f
        }

        rule
            .onAllNodes(isFocusable(), true)[0]
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..0.75f, 0))

        rule
            .onAllNodes(isFocusable(), true)[1]
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.75f, 0.5f..1f, 0))

        rule.onAllNodes(isFocusable(), true)[0].performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            val _ = it(0.6f)
        }

        rule.onAllNodes(isFocusable(), true)[1].performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            val _ = it(0.8f)
        }

        rule
            .onAllNodes(isFocusable(), true)[0]
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.6f, 0f..0.8f, 0))

        rule
            .onAllNodes(isFocusable(), true)[1]
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.8f, 0.6f..1f, 0))
    }

    @Test
    fun rangeSlider_thumbs_areSingleAccessibilityNodes() {
        val state = RangeSliderState(0.25f, 0.75f)
        lateinit var view: View
        rule.setMaterialContent(lightColorScheme()) {
            view = LocalView.current
            RangeSlider(state = state, onValueChange = {}, modifier = Modifier.testTag(tag))
        }

        listOf("Range start", "Range end").forEach { description ->
            val thumb = rule.onNodeWithContentDescription(description, useUnmergedTree = true)
            thumb
                .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            val thumbId = thumb.fetchSemanticsNode().id

            // Check the node that TalkBack sees. The test tree still lists cleared children.
            rule.runOnUiThread {
                val info = view.accessibilityNodeProvider.createAccessibilityNodeInfo(thumbId)!!
                Truth.assertThat(info.contentDescription?.toString()).isEqualTo(description)
                Truth.assertThat(info.childCount).isEqualTo(0)
            }
        }
    }

    @Test
    fun rangeSlider_semantics_stepped() {
        val state = RangeSliderState(0f, 20f, steps = 3, trackRange = 0f..20f)
        // Slider with [0,5,10,15,20] possible values
        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread {
            state.startValue = 5f
            state.endValue = 10f
        }

        rule
            .onAllNodes(isFocusable(), true)[0]
            .assertRangeInfoEquals(ProgressBarRangeInfo(5f, 0f..10f, 1))

        rule
            .onAllNodes(isFocusable(), true)[1]
            .assertRangeInfoEquals(ProgressBarRangeInfo(10f, 5f..20f, 2))

        rule.onAllNodes(isFocusable(), true)[0].performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            val _ = it(10f)
        }

        rule.onAllNodes(isFocusable(), true)[1].performSemanticsAction(
            SemanticsActions.SetProgress
        ) {
            val _ = it(15f)
        }

        rule
            .onAllNodes(isFocusable(), true)[0]
            .assertRangeInfoEquals(ProgressBarRangeInfo(10f, 0f..15f, 2))

        rule
            .onAllNodes(isFocusable(), true)[1]
            .assertRangeInfoEquals(ProgressBarRangeInfo(15f, 10f..20f, 1))
    }

    @Test
    fun rangeSlider_thumbs_semanticsNodeBounds() {
        val startThumbTag = "startThumb"
        val endThumbTag = "endThumb"
        val padding = 10.dp

        val expectedWidth =
            with(rule.density) { SliderTokens.HandleWidth.roundToPx() + padding.roundToPx() }
        val expectedHeight = with(rule.density) { SliderTokens.HandleHeight.roundToPx() }

        val state = RangeSliderState(0f, 1f)
        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {},
                startThumb = {
                    SliderDefaults.Thumb(
                        interactionSource = remember { MutableInteractionSource() },
                        modifier = Modifier.testTag(startThumbTag),
                    )
                },
                endThumb = {
                    SliderDefaults.Thumb(
                        interactionSource = remember { MutableInteractionSource() },
                        modifier = Modifier.testTag(endThumbTag),
                    )
                },
            )
        }

        listOf(startThumbTag, endThumbTag).forEach {
            val thumbNode =
                rule
                    .onNodeWithTag(it, true)
                    .onParent()
                    .fetchSemanticsNode("couldn't find node with tag $it")
            val thumbNodeBounds = thumbNode.boundsInRoot

            // Check that the SemanticsNode bounds include the padding. This means that the
            // SemanticsNode bounds are big enough to trigger TalkBack's green focus indicator.
            Truth.assertThat(thumbNodeBounds.width).isEqualTo(expectedWidth)
            Truth.assertThat(thumbNodeBounds.height).isEqualTo(expectedHeight)
        }
    }

    @Test
    fun rangeSlider_thumbs_visualBounds() {
        val startThumbTag = "startThumb"
        val endThumbTag = "endThumb"

        val state = RangeSliderState(0f, 1f)
        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                onValueChange = {},
                startThumb = {
                    SliderDefaults.Thumb(
                        interactionSource = remember { MutableInteractionSource() },
                        modifier = Modifier.testTag(startThumbTag),
                    )
                },
                endThumb = {
                    SliderDefaults.Thumb(
                        interactionSource = remember { MutableInteractionSource() },
                        modifier = Modifier.testTag(endThumbTag),
                    )
                },
            )
        }

        listOf(startThumbTag, endThumbTag).forEach {
            val thumbNodeBounds = rule.onNodeWithTag(it, true).getBoundsInRoot()

            // Check that the visual bounds are the expected visual size.
            thumbNodeBounds.width.assertIsEqualTo(SliderTokens.HandleWidth, it)
            thumbNodeBounds.height.assertIsEqualTo(SliderTokens.HandleHeight, it)
        }
    }

    @Test
    fun slider_dragOutsideTouchArea_doesntJump() {
        val state = SliderState(.5f)
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            slop = LocalViewConfiguration.current.touchSlop
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier = Modifier.testTag(tag),
            )
        }

        rule.runOnUiThread { Truth.assertThat(state.value).isEqualTo(.5f) }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            // move down outside the slider area
            moveBy(Offset(0f, 500f))
            moveBy(Offset(100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + 100 - slop)
        }

        rule.runOnIdle { Truth.assertThat(state.value).isWithin(SliderTolerance).of(expected) }
    }

    @Ignore("b/447508701")
    @Test
    fun rangeSlider_thumb_recomposition() {
        val state = RangeSliderState(0f, 100f, trackRange = 0f..100f)
        val startRecompositionCounter = RangeSliderRecompositionCounter()
        val endRecompositionCounter = RangeSliderRecompositionCounter()

        rule.setContent {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
                startThumb = { rangeSliderState ->
                    startRecompositionCounter.OuterContent(rangeSliderState)
                },
                endThumb = { rangeSliderState ->
                    endRecompositionCounter.OuterContent(rangeSliderState)
                },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            moveBy(Offset(-100f, 0f))
            moveBy(Offset(100f, 0f))
        }

        rule.runOnIdle {
            Truth.assertThat(startRecompositionCounter.outerRecomposition).isEqualTo(1)
            Truth.assertThat(startRecompositionCounter.innerRecomposition).isEqualTo(2)
            Truth.assertThat(endRecompositionCounter.outerRecomposition).isEqualTo(1)
            Truth.assertThat(endRecompositionCounter.innerRecomposition).isEqualTo(2)
        }
    }

    @Test
    fun rangeSlider_track_recomposition() {
        val state = RangeSliderState(0f, 100f, trackRange = 0f..100f)
        val recompositionCounter = RangeSliderRecompositionCounter()

        rule.setContent {
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
                track = { rangeSliderState -> recompositionCounter.OuterContent(rangeSliderState) },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            moveBy(Offset(-100f, 0f))
            moveBy(Offset(100f, 0f))
        }

        rule.runOnIdle {
            Truth.assertThat(recompositionCounter.outerRecomposition).isEqualTo(1)
            Truth.assertThat(recompositionCounter.innerRecomposition).isEqualTo(3)
        }
    }

    @Test
    fun rangeSlider_parentWithInfiniteWidth_minWidth() {
        val state = RangeSliderState(0f, 1f)
        rule
            .setMaterialContentForSizeAssertions {
                Box(modifier = Modifier.requiredWidth(Int.MAX_VALUE.dp)) {
                    RangeSlider(state = state, onValueChange = {})
                }
            }
            .assertWidthIsEqualTo(48.dp)
    }

    @Test
    fun rangeSlider_rowWithInfiniteWidth() {
        val state = RangeSliderState(0f, 1f)
        rule.setContent {
            Row(modifier = Modifier.requiredWidth(Int.MAX_VALUE.dp)) {
                RangeSlider(
                    state = state,
                    onValueChange = {},
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    @Test
    fun rangeSlider_onValueChangeFinishedWithSnackbar() {
        lateinit var state: RangeSliderState
        var slop = 0f

        rule.setMaterialContent(lightColorScheme()) {
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                content = { _ ->
                    state = remember { RangeSliderState(startValue = 0f, endValue = 1f) }
                    slop = LocalViewConfiguration.current.touchSlop
                    RangeSlider(
                        state = state,
                        onValueChange = {
                            state.startValue = it.start
                            state.endValue = it.endInclusive
                        },
                        modifier = Modifier.testTag(tag),
                        onValueChangeFinished = {
                            scope.launch { snackbarHostState.showSnackbar("Snackbar Description") }
                        },
                    )
                },
            )
        }

        rule.runOnUiThread {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(1f)
        }

        var expected = 0f

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(slop, 0f))
            moveBy(Offset(100f, 0f))
            up()
            expected = calculateFraction(left, right, centerX + slop + 100)
        }
        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isWithin(SliderTolerance).of(expected)
        }
    }

    @Test
    fun rangeSlider_valueUpdatedByLaunchEffectAndInteraction() {
        lateinit var state: RangeSliderState

        rule.setMaterialContent(lightColorScheme()) {
            state = remember {
                RangeSliderState(startValue = 0f, endValue = 100f, steps = 0, trackRange = 0f..100f)
            }
            RangeSlider(
                state = state,
                onValueChange = {
                    state.startValue = it.start
                    state.endValue = it.endInclusive
                },
                modifier = Modifier.testTag(tag),
            )
            LaunchedEffect(Unit) {
                state.startValue = 0f
                state.endValue = 50f
            }
        }

        rule.waitForIdle()

        rule.runOnIdle {
            Truth.assertThat(state.startValue).isEqualTo(0f)
            Truth.assertThat(state.endValue).isEqualTo(50f)
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(Offset(centerX - 50, centerY))
            up()
        }

        rule.waitForIdle()

        rule.runOnIdle {
            Truth.assertThat(state.endValue).isNotEqualTo(50f)
            Truth.assertThat(state.startValue).isEqualTo(0f)
        }
    }

    @Test
    fun rangeslider_initialValueOutsideOfRange_doesNotCrash() {
        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state =
                    remember {
                        RangeSliderState(startValue = -1f, endValue = -1f, trackRange = 0f..1f)
                    },
                onValueChange = {},
                modifier = Modifier.testTag(tag),
            )
        }
    }

    @Test
    fun slider_thumbPosition_staysSameWhenFocused() {
        var thumbPositionX = 0f
        var trackWidth = 0f
        val interactionSource = MutableInteractionSource()
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            Column {
                Box(Modifier.testTag("other").requiredSize(10.dp).focusable())
                Box(Modifier.requiredWidth(200.dp)) {
                    Slider(
                        state = state,
                        onValueChange = { state.value = it },
                        interactionSource = interactionSource,
                        modifier = Modifier.testTag(tag),
                        track = { sliderState ->
                            SliderDefaults.Track(
                                sliderState = sliderState,
                                modifier =
                                    Modifier.onGloballyPositioned {
                                        trackWidth = it.size.width.toFloat()
                                    },
                            )
                        },
                        thumb = { sliderState ->
                            SliderDefaults.Thumb(
                                interactionSource = interactionSource,
                                modifier =
                                    Modifier.onGloballyPositioned {
                                        thumbPositionX = it.positionInParent().x
                                    },
                            )
                        },
                    )
                }
            }
        }

        listOf(0f, 0.3f, 0.5f, 1f).forEach { value ->
            rule.runOnIdle { state.value = value }
            rule.onNodeWithTag("other").requestFocus()
            rule.waitForIdle()

            val initialThumbPositionX = thumbPositionX
            val initialTrackWidth = trackWidth

            // Focus the slider
            rule.onNodeWithTag(tag).requestFocus()
            rule.waitForIdle()

            Truth.assertWithMessage("Thumb position X for value $value")
                .that(thumbPositionX)
                .isEqualTo(initialThumbPositionX)
            Truth.assertWithMessage("Track width for value $value")
                .that(trackWidth)
                .isEqualTo(initialTrackWidth)
        }
    }

    @Test
    fun slider_thumbPosition_staysSameWhenFocused_insetRing() {
        var thumbPositionX = 0f
        var trackWidth = 0f
        val interactionSource = MutableInteractionSource()
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalRippleThemeConfiguration provides
                    RippleDefaults.InsetFocusRingThemeConfiguration
            ) {
                Column {
                    Box(Modifier.testTag("other").requiredSize(10.dp).focusable())
                    Box(Modifier.requiredWidth(200.dp)) {
                        Slider(
                            state = state,
                            onValueChange = { state.value = it },
                            interactionSource = interactionSource,
                            modifier = Modifier.testTag(tag),
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            trackWidth = it.size.width.toFloat()
                                        },
                                )
                            },
                            thumb = { sliderState ->
                                SliderDefaults.Thumb(
                                    interactionSource = interactionSource,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            thumbPositionX = it.positionInParent().x
                                        },
                                )
                            },
                        )
                    }
                }
            }
        }

        listOf(0f, 0.3f, 0.5f, 1f).forEach { value ->
            rule.runOnIdle { state.value = value }
            rule.onNodeWithTag("other").requestFocus()
            rule.waitForIdle()

            val initialThumbPositionX = thumbPositionX
            val initialTrackWidth = trackWidth

            // Focus the slider
            rule.onNodeWithTag(tag).requestFocus()
            rule.waitForIdle()

            Truth.assertWithMessage("Thumb position X for value $value")
                .that(thumbPositionX)
                .isEqualTo(initialThumbPositionX)
            Truth.assertWithMessage("Track width for value $value")
                .that(trackWidth)
                .isEqualTo(initialTrackWidth)
        }
    }

    @Test
    fun verticalSlider_thumbPosition_staysSameWhenFocused_insetRing() {
        var thumbPositionY = 0f
        var trackHeight = 0f
        val interactionSource = MutableInteractionSource()
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalRippleThemeConfiguration provides
                    RippleDefaults.InsetFocusRingThemeConfiguration
            ) {
                Column {
                    Box(Modifier.testTag("other").requiredSize(10.dp).focusable())
                    Box(Modifier.requiredHeight(200.dp)) {
                        VerticalSlider(
                            state = state,
                            onValueChange = { state.value = it },
                            interactionSource = interactionSource,
                            modifier = Modifier.testTag(tag),
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            trackHeight = it.size.height.toFloat()
                                        },
                                )
                            },
                            thumb = { sliderState ->
                                SliderDefaults.Thumb(
                                    interactionSource = interactionSource,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            thumbPositionY = it.positionInParent().y
                                        },
                                )
                            },
                        )
                    }
                }
            }
        }

        listOf(0f, 0.3f, 0.5f, 1f).forEach { value ->
            rule.runOnIdle { state.value = value }
            rule.onNodeWithTag("other").requestFocus()
            rule.waitForIdle()

            val initialThumbPositionY = thumbPositionY
            val initialTrackHeight = trackHeight

            // Focus the slider
            rule.onNodeWithTag(tag).requestFocus()
            rule.waitForIdle()

            Truth.assertWithMessage("Thumb position Y for value $value")
                .that(thumbPositionY)
                .isEqualTo(initialThumbPositionY)
            Truth.assertWithMessage("Track height for value $value")
                .that(trackHeight)
                .isEqualTo(initialTrackHeight)
        }
    }

    @Test
    fun verticalSlider_reversed_thumbPosition_staysSameWhenFocused_insetRing() {
        var thumbPositionY = 0f
        var trackHeight = 0f
        val interactionSource = MutableInteractionSource()
        val state = SliderState(0f)

        rule.setMaterialContent(lightColorScheme()) {
            CompositionLocalProvider(
                LocalRippleThemeConfiguration provides
                    RippleDefaults.InsetFocusRingThemeConfiguration
            ) {
                Column {
                    Box(Modifier.testTag("other").requiredSize(10.dp).focusable())
                    Box(Modifier.requiredHeight(200.dp)) {
                        VerticalSlider(
                            state = state,
                            onValueChange = { state.value = it },
                            interactionSource = interactionSource,
                            modifier = Modifier.testTag(tag),
                            topToBottom = false,
                            track = { sliderState ->
                                SliderDefaults.Track(
                                    sliderState = sliderState,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            trackHeight = it.size.height.toFloat()
                                        },
                                )
                            },
                            thumb = { sliderState ->
                                SliderDefaults.Thumb(
                                    interactionSource = interactionSource,
                                    modifier =
                                        Modifier.onGloballyPositioned {
                                            thumbPositionY = it.positionInParent().y
                                        },
                                )
                            },
                        )
                    }
                }
            }
        }

        listOf(0f, 0.3f, 0.5f, 1f).forEach { value ->
            rule.runOnIdle { state.value = value }
            rule.onNodeWithTag("other").requestFocus()
            rule.waitForIdle()

            val initialThumbPositionY = thumbPositionY
            val initialTrackHeight = trackHeight

            // Focus the slider
            rule.onNodeWithTag(tag).requestFocus()
            rule.waitForIdle()

            Truth.assertWithMessage("Thumb position Y for value $value")
                .that(thumbPositionY)
                .isEqualTo(initialThumbPositionY)
            Truth.assertWithMessage("Track height for value $value")
                .that(trackHeight)
                .isEqualTo(initialTrackHeight)
        }
    }

    @Test
    fun slider_directCallbacks_invokedDuringDrag() {
        val state = SliderState(0f)
        val valueChanges = mutableListOf<Float>()
        var valueChangeFinishedCount = 0

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                modifier = Modifier.testTag(tag),
                onValueChange = { valueChanges.add(it) },
                onValueChangeFinished = { valueChangeFinishedCount += 1 },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(valueChanges.size).isGreaterThan(0)
            Truth.assertThat(valueChangeFinishedCount).isEqualTo(1)
        }
    }

    @Test
    fun rangeSlider_directCallbacks_invokedDuringDrag() {
        val state = RangeSliderState(0f, 1f)
        val valueChanges = mutableListOf<ClosedFloatingPointRange<Float>>()
        var valueChangeFinishedCount = 0

        rule.setMaterialContent(lightColorScheme()) {
            RangeSlider(
                state = state,
                modifier = Modifier.testTag(tag),
                onValueChange = { valueChanges.add(it) },
                onValueChangeFinished = { valueChangeFinishedCount += 1 },
            )
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(100f, 0f))
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(valueChanges.size).isGreaterThan(0)
            Truth.assertThat(valueChangeFinishedCount).isEqualTo(1)
        }
    }

    @Test
    fun slider_valueChange_doesNotRecomposeOrRemeasure() {
        val state = SliderState(0f)
        var sliderMeasureCount = 0
        var thumbRecompositionCount = 0
        var trackRecompositionCount = 0

        rule.setMaterialContent(lightColorScheme()) {
            Slider(
                state = state,
                onValueChange = { state.value = it },
                modifier =
                    Modifier.testTag(tag).layout { measurable, constraints ->
                        sliderMeasureCount++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
                thumb = {
                    SideEffect { thumbRecompositionCount++ }
                    SliderDefaults.Thumb(
                        interactionSource = remember { MutableInteractionSource() }
                    )
                },
                track = { sliderState ->
                    SideEffect { trackRecompositionCount++ }
                    SliderDefaults.Track(sliderState = sliderState)
                },
            )
        }

        var initialMeasureCount = 0
        rule.runOnIdle {
            initialMeasureCount = sliderMeasureCount
            Truth.assertThat(initialMeasureCount).isGreaterThan(0)
            Truth.assertThat(thumbRecompositionCount).isEqualTo(1)
            Truth.assertThat(trackRecompositionCount).isEqualTo(1)
        }

        // Simulate video playback updating slider value across multiple frames (b/472965313)
        rule.runOnIdle { state.value = 0.25f }
        rule.runOnIdle { state.value = 0.50f }
        rule.runOnIdle { state.value = 0.75f }

        rule.runOnIdle {
            Truth.assertThat(sliderMeasureCount).isEqualTo(initialMeasureCount)
            Truth.assertThat(thumbRecompositionCount).isEqualTo(1)
            Truth.assertThat(trackRecompositionCount).isEqualTo(1)
        }
    }

    @Test
    fun slider_semantics_stateDescription_onlySetForCenteredSlider() {
        val standardTag = "standard"
        val customTag = "custom"
        val centeredTag = "centered"

        rule.setMaterialContent(lightColorScheme()) {
            Column {
                Slider(
                    state = remember { SliderState(0.5f) },
                    onValueChange = {},
                    modifier = Modifier.testTag(standardTag),
                )
                Slider(
                    state = remember { SliderState(0.5f) },
                    onValueChange = {},
                    modifier =
                        Modifier.semantics { stateDescription = "0:13 of 0:18" }.testTag(customTag),
                )
                Slider(
                    state = remember { SliderState(0f, trackRange = -50f..50f) },
                    onValueChange = {},
                    modifier = Modifier.testTag(centeredTag),
                )
            }
        }

        // Standard slider should not set StateDescription so ProgressBarRangeInfo provides
        // percentage
        rule
            .onNodeWithTag(standardTag)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f, 0))

        // Custom StateDescription passed via modifier must be preserved
        rule
            .onNodeWithTag(customTag)
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0:13 of 0:18")
            )
            .assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f, 0))

        // Centered slider sets StateDescription to the formatted value
        rule
            .onNodeWithTag(centeredTag)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0.0"))
            .assertRangeInfoEquals(ProgressBarRangeInfo(0f, -50f..50f, 0))
    }

    @Test
    fun slider_discreteIntegerTicks_returnsExactIntegers() {
        val state = SliderState(value = 2f, steps = 13, trackRange = 2f..16f)
        val emittedValues = mutableListOf<Float>()

        rule.setMaterialContent(lightColorScheme()) {
            val widthDp = with(LocalDensity.current) { 1080.toDp() }
            // Lowers the density on windows narrower than 1080px, where the ends of the slider
            // would be outside of the window and the touches there would not be delivered.
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(DpSize(widthDp, 100.dp))
            ) {
                Box {
                    Slider(
                        state = state,
                        onValueChange = {
                            emittedValues.add(it)
                            state.value = it
                        },
                        modifier = Modifier.testTag(tag).fillMaxWidth(),
                    )
                }
            }
        }

        rule.onNodeWithTag(tag).performTouchInput {
            down(centerLeft)
            val stepPx = width / 50f
            for (i in 1..50) {
                moveBy(Offset(stepPx, 0f))
            }
            up()
        }

        rule.runOnIdle {
            Truth.assertThat(emittedValues)
                .containsExactly(
                    3f,
                    4f,
                    5f,
                    6f,
                    7f,
                    8f,
                    9f,
                    10f,
                    11f,
                    12f,
                    13f,
                    14f,
                    15f,
                    16f,
                )
                .inOrder()
        }

        val stateDivisibleBy7 = SliderState(value = 0f, steps = 6, trackRange = 0f..21f)
        for (expected in 0..21 step 3) {
            stateDivisibleBy7.value = expected + 0.1f
            Truth.assertThat(stateDivisibleBy7.value).isEqualTo(expected.toFloat())
        }
    }
}

@Stable
class SliderRecompositionCounter {
    var innerRecomposition = 0
    var outerRecomposition = 0

    @Composable
    fun OuterContent(state: SliderState) {
        SideEffect { ++outerRecomposition }
        Column {
            Text("OuterContent")
            InnerContent(state)
        }
    }

    @Composable
    private fun InnerContent(state: SliderState) {
        SideEffect { ++innerRecomposition }
        Text("InnerContent: ${state.value}")
    }
}

@Stable
class RangeSliderRecompositionCounter {
    var innerRecomposition = 0
    var outerRecomposition = 0

    @Composable
    fun OuterContent(state: RangeSliderState) {
        SideEffect { ++outerRecomposition }
        Column {
            Text("OuterContent")
            InnerContent(state)
        }
    }

    @Composable
    private fun InnerContent(state: RangeSliderState) {
        SideEffect { ++innerRecomposition }
        Text("InnerContent: ${state.startValue..state.endValue}")
    }
}
