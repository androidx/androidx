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

package androidx.compose.ui

import android.os.Build
import android.util.SparseArray
import android.view.View
import android.view.autofill.AutofillValue
import android.widget.EditText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.FakeViewStructure
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusOwner
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.requestFocusForChildInLocalBounds
import androidx.compose.ui.focus.setFocusableContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.platform.AndroidComposeView
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ValueElement
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.AdjustedSemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getAllUncoveredSemanticsNodesToIntObjectMap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.onFillData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.semanticsConfiguration
import androidx.compose.ui.semantics.semanticsId
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class EnableUserInteractionModifierTest {
    @get:Rule val rule = createComposeRule()

    @Before
    fun before() {
        isDebugInspectorInfoEnabled = true
    }

    @After
    fun after() {
        isDebugInspectorInfoEnabled = false
    }

    @Test
    fun modifierEqualsAndInspectableValue() {
        val enabledModifier = Modifier.enableUserInteraction(true)
        val disabledModifier = Modifier.enableUserInteraction(false)

        assertThat(enabledModifier).isEqualTo(Modifier.enableUserInteraction(true))
        assertThat(disabledModifier).isEqualTo(Modifier.enableUserInteraction(false))
        assertThat(enabledModifier).isNotEqualTo(disabledModifier)

        val inspectable = disabledModifier as InspectableValue
        assertThat(inspectable.nameFallback).isEqualTo("enableUserInteraction")
        assertThat(inspectable.valueOverride).isNull()
        assertThat(inspectable.inspectableElements.asIterable())
            .containsExactly(ValueElement("enabled", false))
    }

    @Test
    fun pointerInput_disabledBlocksTouchesToSubtree() {
        var childClicked = false
        rule.setContent {
            Box(Modifier.size(200.dp)) {
                Box(Modifier.size(200.dp).enableUserInteraction(false)) {
                    Box(Modifier.testTag("child").size(50.dp).clickable { childClicked = true })
                }
            }
        }

        rule.onNodeWithTag("child").performTouchInput { click(Offset(25f, 25f)) }

        rule.runOnIdle { assertThat(childClicked).isFalse() }
    }

    @Test
    fun pointerInput_disabledOnSameNodeBlocksTouchesRegardlessOfOrder() {
        var clickedBefore = false
        var clickedAfter = false
        rule.setContent {
            Box(Modifier.size(200.dp)) {
                Box(
                    Modifier.testTag("clickableBefore")
                        .size(50.dp)
                        .clickable { clickedBefore = true }
                        .enableUserInteraction(false)
                )
                Box(
                    Modifier.offset(100.dp, 0.dp)
                        .testTag("clickableAfter")
                        .size(50.dp)
                        .enableUserInteraction(false)
                        .clickable { clickedAfter = true }
                )
            }
        }

        rule.onNodeWithTag("clickableBefore").performTouchInput { click(Offset(25f, 25f)) }
        rule.onNodeWithTag("clickableAfter").performTouchInput { click(Offset(25f, 25f)) }

        rule.runOnIdle {
            assertThat(clickedBefore).isFalse()
            assertThat(clickedAfter).isFalse()
        }
    }

    @Test
    fun pointerInput_disabledPassesThroughToSiblingsBehind() {
        var backgroundClicked = false
        var foregroundClicked = false
        rule.setContent {
            Box(Modifier.size(200.dp)) {
                Box(
                    Modifier.testTag("background").size(100.dp).clickable {
                        backgroundClicked = true
                    }
                )
                Box(Modifier.testTag("foreground").size(200.dp).enableUserInteraction(false)) {
                    Box(Modifier.size(100.dp).clickable { foregroundClicked = true })
                }
            }
        }

        rule.onNodeWithTag("foreground").performTouchInput { click(Offset(50f, 50f)) }

        rule.runOnIdle {
            assertThat(foregroundClicked).isFalse()
            assertThat(backgroundClicked).isTrue()
        }
    }

    @Test
    fun pointerInput_dynamicToggle_enablesAndDisablesTouches() {
        var clickCount = 0
        var enabled by mutableStateOf(true)
        rule.setContent {
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                Box(Modifier.testTag("child").size(50.dp).clickable { clickCount++ })
            }
        }

        rule.onNodeWithTag("child").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle { assertThat(clickCount).isEqualTo(1) }

        rule.runOnIdle { enabled = false }
        rule.onNodeWithTag("child").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle { assertThat(clickCount).isEqualTo(1) }

        rule.runOnIdle { enabled = true }
        rule.onNodeWithTag("child").performTouchInput { click(Offset(25f, 25f)) }
        rule.runOnIdle { assertThat(clickCount).isEqualTo(2) }
    }

    @Test
    fun pointerInput_childEnabledTrue_cannotOverrideAncestorDisabled() {
        var childClicked = false
        rule.setContent {
            Box(Modifier.size(200.dp).enableUserInteraction(false)) {
                Box(Modifier.size(100.dp).enableUserInteraction(true)) {
                    Box(Modifier.testTag("child").size(50.dp).clickable { childClicked = true })
                }
            }
        }

        rule.onNodeWithTag("child").performTouchInput { click(Offset(25f, 25f)) }

        rule.runOnIdle { assertThat(childClicked).isFalse() }
    }

    @Test
    fun pointerInput_disabledMidGesture_cancelsActivePointerAndPreventsClick() {
        var clicked = false
        var downObserved = false
        var cancelObserved = false
        var enabled by mutableStateOf(true)

        rule.setContent {
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                Box(
                    Modifier.testTag("child")
                        .size(100.dp)
                        .then(
                            CancelTrackingPointerElement(
                                onDown = { downObserved = true },
                                onCancel = { cancelObserved = true },
                            )
                        )
                        .clickable { clicked = true }
                )
            }
        }

        rule.onNodeWithTag("child").performTouchInput { down(Offset(50f, 50f)) }
        rule.runOnIdle {
            assertThat(downObserved).isTrue()
            assertThat(cancelObserved).isFalse()
        }

        // Disable user interaction while pointer is held down.
        rule.runOnIdle { enabled = false }
        rule.runOnIdle { assertThat(cancelObserved).isTrue() }

        // Release finger; click must not fire.
        rule.onNodeWithTag("child").performTouchInput { up() }
        rule.runOnIdle { assertThat(clicked).isFalse() }
    }

    @Test
    fun pointerInput_conditionallyAttachedMidGesture_cancelsActivePointerAndPreventsClick() {
        var clicked = false
        var downObserved = false
        var cancelObserved = false
        var disable by mutableStateOf(false)

        rule.setContent {
            Box(
                Modifier.size(200.dp)
                    .then(if (disable) Modifier.enableUserInteraction(false) else Modifier)
            ) {
                Box(
                    Modifier.testTag("child")
                        .size(100.dp)
                        .then(
                            CancelTrackingPointerElement(
                                onDown = { downObserved = true },
                                onCancel = { cancelObserved = true },
                            )
                        )
                        .clickable { clicked = true }
                )
            }
        }

        rule.onNodeWithTag("child").performTouchInput { down(Offset(50f, 50f)) }
        rule.runOnIdle {
            assertThat(downObserved).isTrue()
            assertThat(cancelObserved).isFalse()
        }

        // Conditionally attach enableUserInteraction(false) mid-gesture (runs onAttach, not
        // update).
        rule.runOnIdle { disable = true }
        rule.runOnIdle { assertThat(cancelObserved).isTrue() }

        rule.onNodeWithTag("child").performTouchInput { up() }
        rule.runOnIdle { assertThat(clicked).isFalse() }
    }

    @Test
    fun delegatingSemanticsNode_beforeDisabledModifier_stillBlocksInteraction() {
        var clicked = false
        val focusRequester = FocusRequester()
        var focused = false
        lateinit var semanticsOwner: SemanticsOwner

        rule.setFocusableContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(
                    Modifier.testTag("target")
                        .size(100.dp)
                        .then(DelegatingSemanticsElement("delegated"))
                        .enableUserInteraction(false)
                        .focusRequester(focusRequester)
                        .onFocusChanged { focused = it.isFocused }
                        .focusTarget()
                        .clickable { clicked = true }
                )
            }
        }

        rule.onNodeWithTag("target").performTouchInput { click(Offset(50f, 50f)) }
        val focusGranted = rule.runOnIdle { focusRequester.requestFocus() }

        rule.runOnIdle {
            assertThat(clicked).isFalse()
            assertThat(focusGranted).isFalse()
            assertThat(focused).isFalse()
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("target")).isNull()
        }
    }

    @Test
    fun focusSearch_disabledSkipsSubtree() {
        val (button1, button2, button3) = FocusRequester.createRefs()
        var button2Focused = false
        var button3Focused = false
        lateinit var focusManager: FocusManager

        rule.setFocusableContent {
            focusManager = LocalFocusManager.current
            Box(Modifier.size(200.dp)) {
                Box(Modifier.size(10.dp).focusRequester(button1).focusTarget())

                Box(Modifier.offset(20.dp, 0.dp).size(100.dp).enableUserInteraction(false)) {
                    Box(
                        Modifier.size(100.dp)
                            .focusRequester(button2)
                            .onFocusChanged { button2Focused = it.isFocused }
                            .focusTarget()
                    )
                }

                Box(
                    Modifier.offset(150.dp, 0.dp)
                        .size(10.dp)
                        .focusRequester(button3)
                        .onFocusChanged { button3Focused = it.isFocused }
                        .focusTarget()
                )
            }
        }

        rule.runOnIdle { button1.requestFocus() }
        val moved = rule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }

        rule.runOnIdle {
            assertThat(moved).isTrue()
            assertThat(button2Focused).isFalse()
            assertThat(button3Focused).isTrue()
        }
    }

    @Test
    fun focusSearch_disabledDoesNotBlockSiblingsBehind() {
        val (button1, button2) = FocusRequester.createRefs()
        var button2Focused = false
        lateinit var focusManager: FocusManager

        rule.setFocusableContent {
            focusManager = LocalFocusManager.current
            Box(Modifier.size(200.dp)) {
                Box(Modifier.size(10.dp).focusRequester(button1).focusTarget())

                Box(
                    Modifier.offset(20.dp, 0.dp)
                        .size(100.dp)
                        .focusRequester(button2)
                        .onFocusChanged { button2Focused = it.isFocused }
                        .focusTarget()
                )

                Box(Modifier.size(200.dp).enableUserInteraction(false))
            }
        }

        rule.runOnIdle { button1.requestFocus() }
        val moved = rule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }

        rule.runOnIdle {
            assertThat(moved).isTrue()
            assertThat(button2Focused).isTrue()
        }
    }

    @Test
    fun requestFocus_rejectedWhenInDisabledSubtree() {
        val button = FocusRequester()
        var buttonFocused = false

        rule.setFocusableContent {
            Box(Modifier.size(200.dp).enableUserInteraction(false)) {
                Box(
                    Modifier.size(100.dp)
                        .focusRequester(button)
                        .onFocusChanged { buttonFocused = it.isFocused }
                        .focusTarget()
                )
            }
        }

        val granted = rule.runOnIdle { button.requestFocus() }
        rule.runOnIdle {
            assertThat(granted).isFalse()
            assertThat(buttonFocused).isFalse()
        }
    }

    @Test
    fun activeFocusTarget_clearsFocusWhenToggledToFalse_andCanRefocusWhenReEnabled() {
        val button = FocusRequester()
        var buttonFocused = false
        var enabled by mutableStateOf(true)

        rule.setFocusableContent {
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                Box(
                    Modifier.size(100.dp)
                        .focusRequester(button)
                        .onFocusChanged { buttonFocused = it.isFocused }
                        .focusTarget()
                )
            }
        }

        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
        }

        // Disable user interaction: active focus is immediately cleared.
        rule.runOnIdle { enabled = false }
        rule.runOnIdle { assertThat(buttonFocused).isFalse() }

        // Re-enable user interaction: focus does not auto-restore, but explicit request succeeds.
        rule.runOnIdle { enabled = true }
        rule.runOnIdle { assertThat(buttonFocused).isFalse() }
        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
        }
    }

    @Test
    fun activeFocusTarget_clearsFocusWhenDisabledModifierConditionallyAttached() {
        val button = FocusRequester()
        var buttonFocused = false
        var disable by mutableStateOf(false)

        rule.setFocusableContent {
            Box(
                Modifier.size(200.dp)
                    .then(if (disable) Modifier.enableUserInteraction(false) else Modifier)
            ) {
                Box(
                    Modifier.size(100.dp)
                        .focusRequester(button)
                        .onFocusChanged { buttonFocused = it.isFocused }
                        .focusTarget()
                )
            }
        }

        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
        }

        rule.runOnIdle { disable = true }
        rule.runOnIdle { assertThat(buttonFocused).isFalse() }
    }

    @Test
    fun activeFocusTarget_siblingRetainsFocusWhenDisabledAppliedElsewhere() {
        val button = FocusRequester()
        var buttonFocused = false
        var showDisabledOverlay by mutableStateOf(false)

        rule.setFocusableContent {
            Box(Modifier.size(300.dp)) {
                Box(
                    Modifier.size(100.dp)
                        .focusRequester(button)
                        .onFocusChanged { buttonFocused = it.isFocused }
                        .focusTarget()
                )

                if (showDisabledOverlay) {
                    Box(Modifier.size(200.dp).enableUserInteraction(false))
                }
            }
        }

        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
        }

        rule.runOnIdle { showDisabledOverlay = true }
        rule.runOnIdle { assertThat(buttonFocused).isTrue() }
    }

    @Test
    fun focus_childEnabledTrue_cannotOverrideAncestorDisabled() {
        val (button1, childButton) = FocusRequester.createRefs()
        var childFocused = false
        lateinit var focusManager: FocusManager

        rule.setFocusableContent {
            focusManager = LocalFocusManager.current
            Box(Modifier.size(300.dp)) {
                Box(Modifier.size(10.dp).focusRequester(button1).focusTarget())

                Box(Modifier.offset(100.dp, 0.dp).size(100.dp).enableUserInteraction(false)) {
                    Box(Modifier.size(100.dp).enableUserInteraction(true)) {
                        Box(
                            Modifier.size(50.dp)
                                .focusRequester(childButton)
                                .onFocusChanged { childFocused = it.isFocused }
                                .focusTarget()
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(childButton.requestFocus()).isFalse()
            assertThat(childFocused).isFalse()
            assertThat(button1.requestFocus()).isTrue()
        }

        rule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }
        rule.runOnIdle { assertThat(childFocused).isFalse() }
    }

    @Test
    fun dispatchKeyEvent_blockedAfterSubtreeDisabled() {
        val button = FocusRequester()
        var keyEventReceived = false
        var enabled by mutableStateOf(true)
        lateinit var focusOwner: FocusOwner

        rule.setFocusableContent {
            focusOwner = LocalFocusManager.current as FocusOwner
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                Box(
                    Modifier.size(100.dp)
                        .focusRequester(button)
                        .onKeyEvent {
                            keyEventReceived = true
                            true
                        }
                        .focusTarget()
                )
            }
        }

        rule.runOnIdle { button.requestFocus() }

        rule.runOnIdle {
            val event =
                KeyEvent(
                    android.view.KeyEvent(
                        android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_A,
                    )
                )
            assertThat(focusOwner.dispatchKeyEvent(event)).isTrue()
            assertThat(keyEventReceived).isTrue()
        }

        keyEventReceived = false
        rule.runOnIdle { enabled = false }

        rule.runOnIdle {
            val event =
                KeyEvent(
                    android.view.KeyEvent(
                        android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_A,
                    )
                )
            assertThat(focusOwner.dispatchKeyEvent(event)).isFalse()
            assertThat(keyEventReceived).isFalse()
        }
    }

    @Test
    fun requestFocus_inDisabledSubtree_doesNotRunCustomExitOrEnterCallbacks() {
        val activeTarget = FocusRequester()
        val redirectTarget = FocusRequester()
        val disabledChild = FocusRequester()
        var activeFocused = false
        var redirectFocused = false
        var onExitCalls = 0
        var onEnterCalls = 0

        rule.setFocusableContent {
            Box(Modifier.size(200.dp)) {
                Box(
                    Modifier.size(40.dp)
                        .focusProperties {
                            canFocus = false
                            onExit = {
                                onExitCalls++
                                redirectTarget.requestFocus()
                            }
                        }
                        .focusTarget()
                ) {
                    Box(
                        Modifier.size(40.dp)
                            .focusRequester(activeTarget)
                            .onFocusChanged { activeFocused = it.isFocused }
                            .focusTarget()
                    )
                }

                Box(
                    Modifier.offset(50.dp, 0.dp)
                        .size(40.dp)
                        .focusRequester(redirectTarget)
                        .onFocusChanged { redirectFocused = it.isFocused }
                        .focusTarget()
                )

                Box(
                    Modifier.offset(100.dp, 0.dp)
                        .size(60.dp)
                        .enableUserInteraction(false)
                        .focusProperties {
                            canFocus = false
                            onEnter = {
                                onEnterCalls++
                                redirectTarget.requestFocus()
                            }
                        }
                        .focusTarget()
                ) {
                    Box(Modifier.size(40.dp).focusRequester(disabledChild).focusTarget())
                }
            }
        }

        rule.runOnIdle {
            assertThat(activeTarget.requestFocus()).isTrue()
            assertThat(activeFocused).isTrue()
        }

        rule.runOnIdle {
            assertThat(disabledChild.requestFocus()).isFalse()
            assertThat(onExitCalls).isEqualTo(0)
            assertThat(onEnterCalls).isEqualTo(0)
            assertThat(activeFocused).isTrue()
            assertThat(redirectFocused).isFalse()
        }
    }

    @Test
    fun embeddedAndroidView_inDisabledSubtree_blocksFocusAndEvictsActiveFocus() {
        lateinit var hostView: View
        lateinit var focusOwner: FocusOwner
        lateinit var editText: EditText
        var enabled by mutableStateOf(false)

        rule.setContent {
            hostView = LocalView.current
            focusOwner = LocalFocusManager.current as FocusOwner
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                AndroidView(
                    factory = { context ->
                        EditText(context).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                            editText = this
                        }
                    }
                )
            }
        }

        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isFalse()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).doesNotContain(editText)
            assertThat(focusables).doesNotContain(hostView)

            assertThat(editText.requestFocus()).isFalse()
            assertThat(editText.isFocused).isFalse()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isTrue()
            assertThat(editText.requestFocus()).isTrue()
            assertThat(editText.isFocused).isTrue()
        }

        rule.runOnIdle { enabled = false }
        rule.runOnIdle {
            assertThat(editText.isFocused).isFalse()
            assertThat(editText.requestFocus()).isFalse()
        }
    }

    @Test
    fun embeddedAndroidView_withEnabledComposeSibling_excludedFromAddFocusables() {
        lateinit var hostView: View
        lateinit var focusOwner: FocusOwner
        lateinit var editText: EditText
        var enabled by mutableStateOf(false)

        rule.setContent {
            hostView = LocalView.current
            focusOwner = LocalFocusManager.current as FocusOwner
            Box(Modifier.size(200.dp)) {
                Box(Modifier.size(50.dp).focusTarget())
                Box(Modifier.offset(60.dp, 0.dp).size(100.dp).enableUserInteraction(enabled)) {
                    AndroidView(
                        factory = { context ->
                            EditText(context).apply {
                                isFocusable = true
                                isFocusableInTouchMode = true
                                editText = this
                            }
                        }
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isTrue()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).contains(hostView)
            assertThat(focusables).doesNotContain(editText)
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).contains(hostView)
            assertThat(focusables).contains(editText)
        }
    }

    @Test
    fun requestFocus_singleChildFocusGroup_fromSideEffectBeforeFirstLayout_succeeds() {
        val groupRequester = FocusRequester()
        var showGroup by mutableStateOf(false)
        var requestResult: Boolean? = null
        var childFocused = false

        rule.setFocusableContent {
            Box(Modifier.size(200.dp)) {
                if (showGroup) {
                    Box(
                        Modifier.size(100.dp)
                            .focusRequester(groupRequester)
                            .focusProperties { canFocus = false }
                            .focusTarget()
                    ) {
                        Box(
                            Modifier.size(50.dp)
                                .onFocusChanged { childFocused = it.isFocused }
                                .focusTarget()
                        )
                    }
                    SideEffect { requestResult = groupRequester.requestFocus() }
                }
            }
        }

        rule.runOnIdle { showGroup = true }
        rule.runOnIdle {
            assertThat(requestResult).isTrue()
            assertThat(childFocused).isTrue()
        }
    }

    @Test
    fun requestFocusForChildInBounds_skipsDisabledSubtreeAndFocusesDeeperEnabledChild() {
        var disabledFocused = false
        var enabledFocused = false

        rule.setFocusableContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(200.dp).testTag("container")) {
                    Box(
                        Modifier.size(100.dp)
                            .enableUserInteraction(false)
                            .onFocusChanged { disabledFocused = it.isFocused }
                            .focusTarget()
                    )
                    Box(Modifier.size(100.dp)) {
                        Box(
                            Modifier.size(100.dp)
                                .onFocusChanged { enabledFocused = it.isFocused }
                                .focusTarget()
                        )
                    }
                }
            }
        }

        val containerNode = rule.onNodeWithTag("container").fetchSemanticsNode().layoutNode
        rule.runOnIdle {
            val granted = containerNode.nodes.head.requestFocusForChildInLocalBounds(0, 0, 50, 50)
            assertThat(granted).isTrue()
            assertThat(disabledFocused).isFalse()
            assertThat(enabledFocused).isTrue()
        }
    }

    @Test
    fun uncoveredSemanticsNodes_disabledSubtreePruned_andRestoredWhenReEnabled() {
        lateinit var semanticsOwner: SemanticsOwner
        var enabled by mutableStateOf(false)

        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(200.dp)) {
                    // Sibling behind at non-overlapping or overlapping bounds
                    Box(
                        Modifier.size(100.dp).semantics {
                            testTag = "sibling"
                            contentDescription = "sibling"
                        }
                    )

                    // Container covers 200x200, child covers 50x50 at (120, 0)
                    Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                        Box(
                            Modifier.offset(120.dp, 0.dp).size(50.dp).semantics {
                                testTag = "child"
                                contentDescription = "child"
                            }
                        )
                    }
                }
            }
        }

        // While disabled: child is pruned from uncovered semantics, sibling is present,
        // and testTag lookup in the unpruned semantics hierarchy still finds child.
        rule.runOnIdle {
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("sibling")).isNotNull()
            assertThat(uncovered.findByTag("child")).isNull()
        }
        rule.onNodeWithTag("child").assertExists()

        // Re-enable: child returns to uncovered semantics, and the enabled 200x200 wrapper
        // itself does not occlude the 100x100 sibling behind it.
        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("sibling")).isNotNull()
            assertThat(uncovered.findByTag("child")).isNotNull()
        }
    }

    @Test
    fun uncoveredSemanticsNodes_childEnabledTrue_cannotOverrideAncestorDisabled() {
        lateinit var semanticsOwner: SemanticsOwner

        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(200.dp).enableUserInteraction(false)) {
                    Box(Modifier.size(200.dp).enableUserInteraction(true)) {
                        Box(
                            Modifier.size(50.dp).semantics {
                                testTag = "nestedChild"
                                contentDescription = "nestedChild"
                            }
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("nestedChild")).isNull()
        }
        rule.onNodeWithTag("nestedChild").assertExists()
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    fun semanticsHitTest_skipsDisabledSubtreeAndHitsSiblingBehind() {
        lateinit var semanticsOwner: SemanticsOwner

        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                Box(Modifier.size(200.dp)) {
                    Box(
                        Modifier.size(100.dp).semantics {
                            testTag = "sibling"
                            contentDescription = "sibling"
                        }
                    )
                    Box(Modifier.size(100.dp).enableUserInteraction(false)) {
                        Box(
                            Modifier.size(100.dp).semantics {
                                testTag = "disabledChild"
                                contentDescription = "disabledChild"
                            }
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            val hitTags = mutableListOf<String>()
            semanticsOwner.hitTest(Offset(25f, 25f)) { layoutInfo ->
                layoutInfo.semanticsConfiguration
                    ?.getOrNull(SemanticsProperties.TestTag)
                    ?.let(hitTags::add)
                false
            }
            assertThat(hitTags).contains("sibling")
            assertThat(hitTags).doesNotContain("disabledChild")
        }
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.O)
    @Test
    fun contentCaptureAndAutofill_reportDisabledSubtreeWhileSuppressingAutofillWrite() {
        lateinit var hostView: View
        lateinit var androidComposeView: AndroidComposeView
        var enabled by mutableStateOf(false)
        var filledValue: String? = null

        rule.setContent {
            hostView = LocalView.current
            androidComposeView = hostView as AndroidComposeView
            Box(Modifier.size(200.dp).enableUserInteraction(enabled)) {
                Box(
                    Modifier.size(50.dp).semantics {
                        testTag = "disabledField"
                        contentDescription = "disabledField"
                        contentDataType = ContentDataType.Text
                        onFillData {
                            filledValue = it.textValue?.toString()
                            true
                        }
                    }
                )
            }
        }

        val fieldId = rule.onNodeWithTag("disabledField").semanticsId()

        rule.runOnIdle {
            // Content capture still reports visible uncovered nodes in disabled subtrees.
            assertThat(
                    androidComposeView.contentCaptureManager.currentSemanticsNodes.findByTag(
                        "disabledField"
                    )
                )
                .isNotNull()

            // Autofill ViewStructure marks the node as disabled and performAutofill skips it.
            val structure = FakeViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            val childStructure = structure.children.firstOrNull { it.virtualId == fieldId }
            assertThat(childStructure).isNotNull()
            assertThat(childStructure!!.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(fieldId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isNull()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            val structure = FakeViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            val childStructure = structure.children.firstOrNull { it.virtualId == fieldId }
            assertThat(childStructure?.isEnabled).isTrue()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(fieldId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)
            assertThat(filledValue).isEqualTo("secret")
        }
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    private fun androidx.collection.IntObjectMap<AdjustedSemanticsNode>.findByTag(
        tag: String
    ): AdjustedSemanticsNode? {
        var found: AdjustedSemanticsNode? = null
        forEachValue { node ->
            if (node.semanticsNode.unmergedConfig.getOrNull(SemanticsProperties.TestTag) == tag) {
                found = node
            }
        }
        return found
    }

    private data class DelegatingSemanticsElement(val description: String) :
        ModifierNodeElement<DelegatingSemanticsWrapperNode>() {
        override fun create(): DelegatingSemanticsWrapperNode =
            DelegatingSemanticsWrapperNode(description)

        override fun update(node: DelegatingSemanticsWrapperNode) {
            node.description = description
        }
    }

    private class DelegatingSemanticsWrapperNode(var description: String) : DelegatingNode() {
        init {
            delegate(
                object : Modifier.Node(), SemanticsModifierNode {
                    override fun SemanticsPropertyReceiver.applySemantics() {
                        stateDescription = description
                    }
                }
            )
        }
    }

    private class CancelTrackingPointerElement(
        val onDown: () -> Unit,
        val onCancel: () -> Unit,
    ) : ModifierNodeElement<CancelTrackingPointerNode>() {
        override fun create(): CancelTrackingPointerNode =
            CancelTrackingPointerNode(onDown, onCancel)

        override fun update(node: CancelTrackingPointerNode) {
            node.onDown = onDown
            node.onCancel = onCancel
        }

        override fun hashCode(): Int = 31 * onDown.hashCode() + onCancel.hashCode()

        override fun equals(other: Any?): Boolean =
            other is CancelTrackingPointerElement &&
                other.onDown === onDown &&
                other.onCancel === onCancel
    }

    private class CancelTrackingPointerNode(
        var onDown: () -> Unit,
        var onCancel: () -> Unit,
    ) : Modifier.Node(), PointerInputModifierNode {
        override fun onPointerEvent(
            pointerEvent: PointerEvent,
            pass: PointerEventPass,
            bounds: IntSize,
        ) {
            if (pass == PointerEventPass.Main && pointerEvent.changes.any { it.pressed }) {
                onDown()
            }
        }

        override fun onCancelPointerInput() {
            onCancel()
        }
    }
}
