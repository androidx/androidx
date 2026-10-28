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

import android.graphics.Matrix
import android.graphics.Rect as AndroidRect
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.util.LongSparseArray
import android.util.SparseArray
import android.view.View
import android.view.ViewStructure
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.view.translation.TranslationRequestValue
import android.view.translation.TranslationResponseValue
import android.view.translation.ViewTranslationRequest
import android.view.translation.ViewTranslationRequest.ID_TEXT
import android.view.translation.ViewTranslationResponse
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.ReusableContentHost
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusOwner
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusTargetNode
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.requestFocusForChildInLocalBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.MockOwner
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.Nodes
import androidx.compose.ui.node.Owner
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
import androidx.compose.ui.semantics.clearTextSubstitution
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getAllUncoveredSemanticsNodesToIntObjectMap
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.isShowingTextSubstitution
import androidx.compose.ui.semantics.onAutofillText
import androidx.compose.ui.semantics.onFillData
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.semanticsConfiguration
import androidx.compose.ui.semantics.setTextSubstitution
import androidx.compose.ui.semantics.showTextSubstitution
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.text
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, minSdk = 29)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EnableUserInteractionHostTest {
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
    fun pointerInput_disabledBlocksTouchesToSubtree_andPassesThroughToSiblingsBehind() {
        var backgroundClicked = false
        var foregroundClicked = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.testTag("background").simpleClickable {
                                backgroundClicked = true
                            },
                    )
                    SimpleBox(
                        sizePx = 200,
                        modifier = Modifier.testTag("foreground").enableUserInteraction(false),
                    ) {
                        SimpleBox(
                            sizePx = 100,
                            modifier = Modifier.simpleClickable { foregroundClicked = true },
                        )
                    }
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
    fun pointerInput_disabledOnSameNodeBlocksTouchesRegardlessOfOrder() {
        var clickedBefore = false
        var clickedAfter = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.testTag("clickableBefore")
                                .simpleClickable { clickedBefore = true }
                                .enableUserInteraction(false),
                    )
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.pxOffset(100, 0)
                                .testTag("clickableAfter")
                                .enableUserInteraction(false)
                                .simpleClickable { clickedAfter = true },
                    )
                }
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
    fun pointerInput_dynamicToggleAndNestedTrueInsideFalse() {
        var clickCount = 0
        var enabled by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(enabled)) {
                    SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(true)) {
                        SimpleBox(
                            sizePx = 50,
                            modifier = Modifier.testTag("child").simpleClickable { clickCount++ },
                        )
                    }
                }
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
    fun pointerInput_disabledMidGesture_cancelsActivePointerAndPreventsClick() {
        var clicked = false
        var downObserved = false
        var cancelObserved = false
        var enabled by mutableStateOf(true)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(enabled)) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.testTag("child")
                                .simpleClickable(
                                    onDown = { downObserved = true },
                                    onCancel = { cancelObserved = true },
                                    onClick = { clicked = true },
                                ),
                    )
                }
            }
        }

        rule.onNodeWithTag("child").performTouchInput { down(Offset(50f, 50f)) }
        rule.runOnIdle {
            assertThat(downObserved).isTrue()
            assertThat(cancelObserved).isFalse()
        }

        rule.runOnIdle { enabled = false }
        rule.runOnIdle { assertThat(cancelObserved).isTrue() }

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
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(
                    sizePx = 200,
                    modifier = if (disable) Modifier.enableUserInteraction(false) else Modifier,
                ) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.testTag("child")
                                .simpleClickable(
                                    onDown = { downObserved = true },
                                    onCancel = { cancelObserved = true },
                                    onClick = { clicked = true },
                                ),
                    )
                }
            }
        }

        rule.onNodeWithTag("child").performTouchInput { down(Offset(50f, 50f)) }
        rule.runOnIdle {
            assertThat(downObserved).isTrue()
            assertThat(cancelObserved).isFalse()
        }

        // Conditionally attaches UserInteractionNode(enabled = false) onto an already-attached
        // LayoutNode, exercising UserInteractionNode.onAttach() rather than update().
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

        rule.setHostFocusableContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            SimpleBox(
                sizePx = 100,
                modifier =
                    Modifier.testTag("target")
                        .then(DelegatingSemanticsElement("delegated"))
                        .enableUserInteraction(false)
                        .focusRequester(focusRequester)
                        .onFocusChanged { focused = it.isFocused }
                        .focusTarget()
                        .simpleClickable { clicked = true },
            )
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
    fun focusSearch_disabledSkipsSubtree_andDoesNotBlockSiblingsBehind() {
        val (button1, button2, button3) = FocusRequester.createRefs()
        var button2Focused = false
        var button3Focused = false
        lateinit var focusManager: FocusManager

        rule.setHostFocusableContent {
            focusManager = LocalFocusManager.current
            SimpleBox(sizePx = 200) {
                SimpleBox(sizePx = 10, modifier = Modifier.focusRequester(button1).focusTarget())

                SimpleBox(
                    sizePx = 100,
                    modifier = Modifier.pxOffset(20, 0).enableUserInteraction(false),
                ) {
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(button2)
                                .onFocusChanged { button2Focused = it.isFocused }
                                .focusTarget(),
                    )
                }

                SimpleBox(
                    sizePx = 20,
                    modifier =
                        Modifier.pxOffset(150, 0)
                            .focusRequester(button3)
                            .onFocusChanged { button3Focused = it.isFocused }
                            .focusTarget(),
                )

                // Disabled overlay sibling in front does not occlude button3 behind it.
                SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(false))
            }
        }

        rule.runOnIdle { assertThat(button1.requestFocus()).isTrue() }
        val moved = rule.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }

        rule.runOnIdle {
            assertThat(moved).isTrue()
            assertThat(button2Focused).isFalse()
            assertThat(button3Focused).isTrue()
        }
    }

    @Test
    fun focusAndKeyInput_clearedWhenDisabled_andCannotBeOverriddenByChildTrue() {
        val button = FocusRequester()
        var buttonFocused = false
        var keyReceived = false
        var enabled by mutableStateOf(true)
        lateinit var focusOwner: FocusOwner

        rule.setHostFocusableContent {
            focusOwner = LocalFocusManager.current as FocusOwner
            SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(enabled)) {
                SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(true)) {
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.focusRequester(button)
                                .onFocusChanged { buttonFocused = it.isFocused }
                                .onKeyEvent {
                                    keyReceived = true
                                    true
                                }
                                .focusTarget(),
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
            val downEvent =
                KeyEvent(
                    android.view.KeyEvent(
                        android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_A,
                    )
                )
            assertThat(focusOwner.dispatchKeyEvent(downEvent)).isTrue()
            assertThat(keyReceived).isTrue()
        }

        keyReceived = false
        rule.runOnIdle { enabled = false }

        rule.runOnIdle {
            assertThat(buttonFocused).isFalse()
            assertThat(button.requestFocus()).isFalse()
            val downEvent =
                KeyEvent(
                    android.view.KeyEvent(
                        android.view.KeyEvent.ACTION_DOWN,
                        android.view.KeyEvent.KEYCODE_A,
                    )
                )
            assertThat(focusOwner.dispatchKeyEvent(downEvent)).isFalse()
            assertThat(keyReceived).isFalse()
        }

        // Re-enabling does not auto-restore focus, but explicit requestFocus succeeds again.
        rule.runOnIdle { enabled = true }
        rule.runOnIdle { assertThat(buttonFocused).isFalse() }
        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(buttonFocused).isTrue()
        }
    }

    @Test
    fun clippedAndUnclippedOutOfBoundsScene_disabledSubtreeBlocksAllGatesWithoutGeometryLeak() {
        // Reproduces the SystemUI multi-scene layout where a child's unclipped bounds extend
        // outside a clipped parent container (e.g., fillMaxSize / translated scene).
        var outOfBoundsClicked = false
        val outOfBoundsFocus = FocusRequester()
        var outOfBoundsFocused = false
        lateinit var semanticsOwner: SemanticsOwner

        rule.setHostFocusableContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            SimpleBox(sizePx = 200) {
                SimpleBox(
                    sizePx = 100,
                    modifier =
                        Modifier.semantics {
                            testTag = "activeSibling"
                            contentDescription = "activeSibling"
                        },
                )
                // Clipped/smaller parent (100x100) with a child extending to (0..300)
                SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(false)) {
                    SimpleBox(
                        sizePx = 300,
                        modifier =
                            Modifier.simpleClickable { outOfBoundsClicked = true }
                                .focusRequester(outOfBoundsFocus)
                                .onFocusChanged { outOfBoundsFocused = it.isFocused }
                                .focusTarget()
                                .semantics {
                                    testTag = "overflowingDisabledChild"
                                    contentDescription = "overflowingDisabledChild"
                                },
                    )
                }
            }
        }

        rule.onNodeWithTag("overflowingDisabledChild").performTouchInput {
            click(Offset(150f, 150f))
        }

        rule.runOnIdle {
            assertThat(outOfBoundsClicked).isFalse()
            assertThat(outOfBoundsFocus.requestFocus()).isFalse()
            assertThat(outOfBoundsFocused).isFalse()
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("activeSibling")).isNotNull()
            assertThat(uncovered.findByTag("overflowingDisabledChild")).isNull()
        }
        rule.onNodeWithTag("overflowingDisabledChild").assertExists()
    }

    @Test
    fun disabledUserInteractionCount_tracksMultipleSubtreesUpdatesAndDetach() {
        lateinit var owner: Owner
        var firstEnabled by mutableStateOf(true)
        var secondEnabled by mutableStateOf(true)
        var attachSecond by mutableStateOf(true)
        val firstRequester = FocusRequester()
        val secondRequester = FocusRequester()

        rule.setHostFocusableContent {
            owner = LocalView.current as Owner
            SimpleBox(sizePx = 50, modifier = Modifier.enableUserInteraction(firstEnabled)) {
                SimpleBox(
                    sizePx = 50,
                    modifier = Modifier.focusRequester(firstRequester).focusTarget(),
                )
            }
            SimpleBox(
                sizePx = 50,
                modifier =
                    if (attachSecond) Modifier.enableUserInteraction(secondEnabled) else Modifier,
            ) {
                SimpleBox(
                    sizePx = 50,
                    modifier = Modifier.focusRequester(secondRequester).focusTarget(),
                )
            }
        }

        rule.runOnIdle {
            // Attached with enabled = true must not increment disabled count.
            assertThat(owner.disabledUserInteractionCount).isEqualTo(0)
            assertThat(firstRequester.requestFocus()).isTrue()
        }

        rule.runOnIdle { firstEnabled = false }
        rule.runOnIdle {
            assertThat(owner.disabledUserInteractionCount).isEqualTo(1)
            assertThat(firstRequester.requestFocus()).isFalse()
            assertThat(secondRequester.requestFocus()).isTrue()
        }

        rule.runOnIdle { secondEnabled = false }
        rule.runOnIdle {
            assertThat(owner.disabledUserInteractionCount).isEqualTo(2)
            assertThat(firstRequester.requestFocus()).isFalse()
            assertThat(secondRequester.requestFocus()).isFalse()
        }

        // Re-enabling first subtree keeps count > 0 so second subtree stays blocked.
        rule.runOnIdle { firstEnabled = true }
        rule.runOnIdle {
            assertThat(owner.disabledUserInteractionCount).isEqualTo(1)
            assertThat(firstRequester.requestFocus()).isTrue()
            assertThat(secondRequester.requestFocus()).isFalse()
        }

        // Detaching second modifier while disabled decrements count back to 0.
        rule.runOnIdle { attachSecond = false }
        rule.runOnIdle {
            assertThat(owner.disabledUserInteractionCount).isEqualTo(0)
            assertThat(secondRequester.requestFocus()).isTrue()
        }
    }

    @Test
    fun disabledUserInteractionCount_reusableContentDeactivateAndReuse() {
        lateinit var owner: Owner
        var active by mutableStateOf(true)
        var reuseKey by mutableStateOf(0)
        var enabled by mutableStateOf(false)

        rule.setContent {
            owner = LocalView.current as Owner
            ReusableContentHost(active) {
                ReusableContent(reuseKey) {
                    SimpleBox(sizePx = 50, modifier = Modifier.enableUserInteraction(enabled))
                }
            }
        }

        rule.runOnIdle { assertThat(owner.disabledUserInteractionCount).isEqualTo(1) }

        // Deactivating into the reuse pool detaches nodes so fast path (count == 0) re-engages.
        rule.runOnIdle { active = false }
        rule.runOnIdle { assertThat(owner.disabledUserInteractionCount).isEqualTo(0) }

        // Reactivating re-attaches and restores exact count.
        rule.runOnIdle { active = true }
        rule.runOnIdle { assertThat(owner.disabledUserInteractionCount).isEqualTo(1) }

        // Direct slot reuse with same disabled state preserves count == 1 without double-counting.
        rule.runOnIdle { reuseKey = 1 }
        rule.runOnIdle { assertThat(owner.disabledUserInteractionCount).isEqualTo(1) }

        // Direct slot reuse updating enabled = true decrements count cleanly to 0.
        rule.runOnIdle {
            reuseKey = 2
            enabled = true
        }
        rule.runOnIdle { assertThat(owner.disabledUserInteractionCount).isEqualTo(0) }
    }

    @Test
    fun untrackedOwnerDefault_fallsBackToSubtreeCheckWithoutShortCircuiting() {
        lateinit var realFocusOwner: FocusOwner
        rule.setContent { realFocusOwner = LocalFocusManager.current as FocusOwner }

        rule.runOnIdle {
            val root = LayoutNode()
            val untrackedOwner =
                object : MockOwner(root = root) {
                    override val focusOwner: FocusOwner
                        get() = realFocusOwner
                }
            assertThat(untrackedOwner.disabledUserInteractionCount).isEqualTo(-1)

            val focusTarget = FocusTargetNode()
            val focusElement =
                object : ModifierNodeElement<FocusTargetNode>() {
                    override fun create(): FocusTargetNode = focusTarget

                    override fun update(node: FocusTargetNode) {}

                    override fun hashCode(): Int = focusTarget.hashCode()

                    override fun equals(other: Any?): Boolean = other === this
                }

            val parent = LayoutNode().apply { modifier = Modifier.enableUserInteraction(false) }
            val child = LayoutNode().apply { modifier = focusElement }
            parent.insertAt(0, child)
            root.insertAt(0, parent)
            root.attach(untrackedOwner)

            assertThat(focusTarget.isInUserInteractionDisabledSubtree()).isTrue()

            parent.modifier = Modifier.enableUserInteraction(true)
            assertThat(focusTarget.isInUserInteractionDisabledSubtree()).isFalse()

            root.detach()
        }
    }

    @Test
    fun requestFocus_inDisabledSubtree_doesNotRunCustomExitOrEnterCallbacks() {
        val activeTarget = FocusRequester()
        val redirectTarget = FocusRequester()
        val disabledGroup = FocusRequester()
        val disabledChild = FocusRequester()
        var activeFocused = false
        var redirectFocused = false
        var onExitCalls = 0
        var onEnterCalls = 0

        rule.setHostFocusableContent {
            SimpleBox(sizePx = 200) {
                SimpleBox(
                    sizePx = 40,
                    modifier =
                        Modifier.focusProperties {
                                canFocus = false
                                onExit = {
                                    onExitCalls++
                                    redirectTarget.requestFocus()
                                }
                            }
                            .focusTarget(),
                ) {
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.focusRequester(activeTarget)
                                .onFocusChanged { activeFocused = it.isFocused }
                                .focusTarget(),
                    )
                }

                SimpleBox(
                    sizePx = 40,
                    modifier =
                        Modifier.pxOffset(50, 0)
                            .focusRequester(redirectTarget)
                            .onFocusChanged { redirectFocused = it.isFocused }
                            .focusTarget(),
                )

                SimpleBox(
                    sizePx = 60,
                    modifier =
                        Modifier.pxOffset(100, 0)
                            .enableUserInteraction(false)
                            .focusRequester(disabledGroup)
                            .focusProperties {
                                canFocus = false
                                onEnter = {
                                    onEnterCalls++
                                    redirectTarget.requestFocus()
                                }
                            }
                            .focusTarget(),
                ) {
                    SimpleBox(
                        sizePx = 40,
                        modifier = Modifier.focusRequester(disabledChild).focusTarget(),
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(activeTarget.requestFocus()).isTrue()
            assertThat(activeFocused).isTrue()
        }

        rule.runOnIdle {
            assertThat(disabledChild.requestFocus()).isFalse()
            assertThat(disabledGroup.requestFocus()).isFalse()
            assertThat(onExitCalls).isEqualTo(0)
            assertThat(onEnterCalls).isEqualTo(0)
            assertThat(activeFocused).isTrue()
            assertThat(redirectFocused).isFalse()
        }
    }

    @Test
    fun twoDimensionalFocusSearch_singleChildInDisabledSubtree_returnsFalseAndSkipsEnter() {
        lateinit var hostView: View
        lateinit var focusOwner: FocusOwner
        val groupRequester = FocusRequester()
        var enabled by mutableStateOf(false)
        var onEnterCalls = 0
        var childFocused = false

        rule.setContent {
            hostView = LocalView.current
            focusOwner = LocalFocusManager.current as FocusOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(
                    sizePx = 100,
                    modifier =
                        Modifier.focusRequester(groupRequester)
                            .focusProperties {
                                canFocus = false
                                onEnter = { onEnterCalls++ }
                            }
                            .focusTarget(),
                ) {
                    SimpleBox(sizePx = 50, modifier = Modifier.enableUserInteraction(enabled)) {
                        SimpleBox(
                            sizePx = 50,
                            modifier =
                                Modifier.onFocusChanged { childFocused = it.isFocused }
                                    .focusTarget(),
                        )
                    }
                }
            }
        }

        rule.runOnIdle {
            assertThat(focusOwner.focusSearch(FocusDirection.Down, null) { true }).isFalse()

            val rect = AndroidRect()
            hostView.getFocusedRect(rect)
            assertThat(rect)
                .isEqualTo(AndroidRect(Int.MIN_VALUE, Int.MIN_VALUE, Int.MIN_VALUE, Int.MIN_VALUE))

            assertThat(groupRequester.requestFocus()).isFalse()
            assertThat(onEnterCalls).isEqualTo(0)
            assertThat(childFocused).isFalse()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(focusOwner.focusSearch(FocusDirection.Down, null) { true }).isTrue()
            assertThat(groupRequester.requestFocus()).isTrue()
            assertThat(childFocused).isTrue()
        }
    }

    @Test
    fun hasFocusableContent_allTargetsDisabled_returnsFalseAndExcludesFromAddFocusables() {
        lateinit var hostView: View
        lateinit var focusOwner: FocusOwner
        var enabled by mutableStateOf(false)

        rule.setContent {
            hostView = LocalView.current
            focusOwner = LocalFocusManager.current as FocusOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(enabled)) {
                    SimpleBox(sizePx = 50, modifier = Modifier.focusTarget())
                }
            }
        }

        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isFalse()
            assertThat(focusOwner.hasNonInteropFocusableContent()).isFalse()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).isEmpty()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isTrue()
            assertThat(focusOwner.hasNonInteropFocusableContent()).isTrue()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).contains(hostView)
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
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(enabled)) {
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
            assertThat(focusOwner.hasFocusableContent()).isFalse()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).doesNotContain(editText)
            assertThat(focusables).doesNotContain(hostView)

            assertThat(editText.requestFocus()).isFalse()
            assertThat(editText.isFocused).isFalse()
            assertThat(focusOwner.activeFocusTargetNode).isNull()
        }

        // Re-enable and verify embedded View becomes focusable again.
        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(focusOwner.hasFocusableContent()).isTrue()

            val focusables = ArrayList<View?>()
            hostView.addFocusables(focusables, View.FOCUS_DOWN, View.FOCUSABLES_ALL)
            assertThat(focusables).contains(editText)

            assertThat(editText.requestFocus()).isTrue()
            assertThat(editText.isFocused).isTrue()
            assertThat(focusOwner.activeFocusTargetNode).isNotNull()
        }

        // Disabling while the embedded View holds focus evicts both View and Compose focus.
        rule.runOnIdle { enabled = false }
        rule.runOnIdle {
            assertThat(editText.isFocused).isFalse()
            assertThat(focusOwner.activeFocusTargetNode).isNull()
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
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(sizePx = 50, modifier = Modifier.focusTarget())
                    SimpleBox(
                        sizePx = 100,
                        modifier = Modifier.pxOffset(60, 0).enableUserInteraction(enabled),
                    ) {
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

        rule.setHostFocusableContent {
            SimpleBox(sizePx = 200) {
                if (showGroup) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.focusRequester(groupRequester)
                                .focusProperties { canFocus = false }
                                .focusTarget(),
                    ) {
                        SimpleBox(
                            sizePx = 50,
                            modifier =
                                Modifier.onFocusChanged { childFocused = it.isFocused }
                                    .focusTarget(),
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
        var containerEnabled by mutableStateOf(true)

        rule.setHostFocusableContent {
            SimpleBox(
                sizePx = 200,
                modifier = Modifier.testTag("container").enableUserInteraction(containerEnabled),
            ) {
                // Shallower disabled target overlapping the same bounds.
                SimpleBox(
                    sizePx = 100,
                    modifier =
                        Modifier.enableUserInteraction(false)
                            .onFocusChanged { disabledFocused = it.isFocused }
                            .focusTarget(),
                )
                // Deeper enabled target inside the same bounds.
                SimpleBox(sizePx = 100) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.onFocusChanged { enabledFocused = it.isFocused }.focusTarget(),
                    )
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

        rule.runOnIdle { containerEnabled = false }
        rule.runOnIdle {
            assertThat(enabledFocused).isFalse()
            val granted = containerNode.nodes.head.requestFocusForChildInLocalBounds(0, 0, 50, 50)
            assertThat(granted).isFalse()
            assertThat(disabledFocused).isFalse()
            assertThat(enabledFocused).isFalse()
        }
    }

    @Test
    fun focusSearch_customDestinationInDisabledSubtree_returnsFalseForProbeAndMoveFocus() {
        val (activeRequester, disabledRequester) = FocusRequester.createRefs()
        var enabled by mutableStateOf(false)
        var activeFocused = false
        var destFocused = false
        lateinit var focusOwner: FocusOwner

        rule.setHostFocusableContent {
            focusOwner = LocalFocusManager.current as FocusOwner
            SimpleBox(sizePx = 200) {
                SimpleBox(
                    sizePx = 40,
                    modifier =
                        Modifier.focusRequester(activeRequester)
                            .focusProperties {
                                next = disabledRequester
                                down = disabledRequester
                            }
                            .onFocusChanged { activeFocused = it.isFocused }
                            .focusTarget(),
                )
                SimpleBox(
                    sizePx = 40,
                    modifier = Modifier.pxOffset(0, 60).enableUserInteraction(enabled),
                ) {
                    SimpleBox(
                        sizePx = 40,
                        modifier =
                            Modifier.focusRequester(disabledRequester)
                                .onFocusChanged { destFocused = it.isFocused }
                                .focusTarget(),
                    )
                }
            }
        }

        rule.runOnIdle {
            assertThat(activeRequester.requestFocus()).isTrue()
            assertThat(activeFocused).isTrue()
            assertThat(focusOwner.focusSearch(FocusDirection.Next, null) { true }).isFalse()
            assertThat(focusOwner.focusSearch(FocusDirection.Down, null) { true }).isFalse()
            assertThat(focusOwner.moveFocus(FocusDirection.Down)).isFalse()
            assertThat(destFocused).isFalse()
            assertThat(activeFocused).isTrue()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(focusOwner.focusSearch(FocusDirection.Down, null) { true }).isTrue()
            assertThat(focusOwner.moveFocus(FocusDirection.Down)).isTrue()
            assertThat(destFocused).isTrue()
        }
    }

    @Test
    fun capturedFocus_inDisabledSubtree_isForcefullyCleared() {
        val button = FocusRequester()
        var isFocused = false
        var isCaptured = false
        var enabled by mutableStateOf(true)
        lateinit var focusOwner: FocusOwner

        rule.setHostFocusableContent {
            focusOwner = LocalFocusManager.current as FocusOwner
            SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(enabled)) {
                SimpleBox(
                    sizePx = 50,
                    modifier =
                        Modifier.focusRequester(button)
                            .onFocusChanged {
                                isFocused = it.isFocused
                                isCaptured = it.isCaptured
                            }
                            .focusTarget(),
                )
            }
        }

        rule.runOnIdle {
            assertThat(button.requestFocus()).isTrue()
            assertThat(button.captureFocus()).isTrue()
            assertThat(isFocused).isTrue()
            assertThat(isCaptured).isTrue()
        }

        rule.runOnIdle { enabled = false }
        rule.runOnIdle {
            assertThat(isFocused).isFalse()
            assertThat(isCaptured).isFalse()
            assertThat(focusOwner.activeFocusTargetNode).isNull()
            assertThat(focusOwner.isFocusCaptured).isFalse()
        }
    }

    @Test
    fun enableUserInteraction_setsDedicatedNodeKindBitOnlyWhenPresent() {
        var attachModifier by mutableStateOf(true)
        var enabled by mutableStateOf(false)

        rule.setContent {
            SimpleBox(sizePx = 100) {
                SimpleBox(sizePx = 50, modifier = Modifier.testTag("plainSemantics"))
                SimpleBox(
                    sizePx = 50,
                    modifier =
                        Modifier.testTag("gated")
                            .then(
                                if (attachModifier) Modifier.enableUserInteraction(enabled)
                                else Modifier
                            ),
                )
            }
        }

        val plainNode = rule.onNodeWithTag("plainSemantics").fetchSemanticsNode().layoutNode
        val gatedNode = rule.onNodeWithTag("gated").fetchSemanticsNode().layoutNode

        rule.runOnIdle {
            assertThat(plainNode.nodes.has(Nodes.Semantics)).isTrue()
            assertThat(plainNode.nodes.has(Nodes.UserInteraction)).isFalse()
            assertThat(gatedNode.nodes.has(Nodes.UserInteraction)).isTrue()
            assertThat(gatedNode.nodes.has(Nodes.Semantics)).isTrue()
            assertThat(gatedNode.isUserInteractionDisabled()).isTrue()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            assertThat(gatedNode.nodes.has(Nodes.UserInteraction)).isTrue()
            assertThat(gatedNode.isUserInteractionDisabled()).isFalse()
        }

        rule.runOnIdle { attachModifier = false }
        rule.runOnIdle {
            assertThat(gatedNode.nodes.has(Nodes.UserInteraction)).isFalse()
            assertThat(gatedNode.isUserInteractionDisabled()).isFalse()
        }
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    fun semanticsHitTest_skipsDisabledSubtreeAndHitsSiblingBehind() {
        lateinit var semanticsOwner: SemanticsOwner

        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.semantics {
                                testTag = "sibling"
                                contentDescription = "sibling"
                            },
                    )
                    SimpleBox(sizePx = 100, modifier = Modifier.enableUserInteraction(false)) {
                        SimpleBox(
                            sizePx = 100,
                            modifier =
                                Modifier.semantics {
                                    testTag = "disabledChild"
                                    contentDescription = "disabledChild"
                                },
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

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    fun semanticsBounds_outerEnableUserInteractionBeforePadding_doesNotIncludePadding() {
        var enabled by mutableStateOf(true)
        lateinit var semanticsOwner: SemanticsOwner

        rule.setContent {
            semanticsOwner = (LocalView.current as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 50,
                        modifier = Modifier.pxPadding(16).testTag("control"),
                    )
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.enableUserInteraction(enabled).pxPadding(16).testTag("gated"),
                    )
                }
            }
        }

        val controlSemantics = rule.onNodeWithTag("control").fetchSemanticsNode()
        val gatedSemantics = rule.onNodeWithTag("gated").fetchSemanticsNode()

        rule.runOnIdle {
            assertThat(controlSemantics.boundsInRoot).isEqualTo(Rect(16f, 16f, 66f, 66f))
            assertThat(gatedSemantics.boundsInRoot).isEqualTo(controlSemantics.boundsInRoot)
            assertThat(gatedSemantics.touchBoundsInRoot)
                .isEqualTo(controlSemantics.touchBoundsInRoot)
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("gated")?.adjustedBounds)
                .isEqualTo(IntRect(16, 16, 66, 66))
        }

        rule.runOnIdle { enabled = false }
        rule.runOnIdle {
            val uncovered = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(uncovered.findByTag("gated")).isNull()
        }
    }

    @OptIn(ExperimentalComposeUiHostApi::class)
    @Test
    fun contentCapture_reportsUncoveredDisabledNodes_withoutOccludingSiblingsBehind() {
        lateinit var androidComposeView: AndroidComposeView
        lateinit var semanticsOwner: SemanticsOwner

        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            semanticsOwner = (androidComposeView as RootForTest).semanticsOwner
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    // Active background sibling at (0, 0, 100, 100).
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.semantics {
                                testTag = "activeBehind"
                                contentDescription = "activeBehind"
                            },
                    )
                    // Disabled subtree with one visible node overlapping activeBehind and one node
                    // covered by the active foreground modal below.
                    SimpleBox(sizePx = 200, modifier = Modifier.enableUserInteraction(false)) {
                        SimpleBox(
                            sizePx = 100,
                            modifier =
                                Modifier.semantics {
                                    testTag = "disabledVisible"
                                    contentDescription = "disabledVisible"
                                },
                        )
                        SimpleBox(
                            sizePx = 60,
                            modifier =
                                Modifier.pxOffset(120, 120).semantics {
                                    testTag = "disabledCovered"
                                    contentDescription = "disabledCovered"
                                },
                        )
                    }
                    // Active foreground modal covering (100, 100, 200, 200).
                    SimpleBox(
                        sizePx = 100,
                        modifier =
                            Modifier.pxOffset(100, 100).semantics {
                                testTag = "activeModal"
                                contentDescription = "activeModal"
                            },
                    )
                }
            }
        }

        rule.runOnIdle {
            val a11yNodes = semanticsOwner.getAllUncoveredSemanticsNodesToIntObjectMap(0) { false }
            assertThat(a11yNodes.findByTag("activeBehind")).isNotNull()
            assertThat(a11yNodes.findByTag("activeModal")).isNotNull()
            assertThat(a11yNodes.findByTag("disabledVisible")).isNull()
            assertThat(a11yNodes.findByTag("disabledCovered")).isNull()

            val ccNodes = androidComposeView.contentCaptureManager.currentSemanticsNodes
            assertThat(ccNodes.findByTag("activeModal")).isNotNull()
            assertThat(ccNodes.findByTag("disabledVisible")).isNotNull()
            assertThat(ccNodes.findByTag("activeBehind")).isNotNull()
            assertThat(ccNodes.findByTag("disabledCovered")).isNull()
        }
    }

    @Test
    @Config(minSdk = Build.VERSION_CODES.S)
    fun contentCaptureTranslation_suppressesSemanticsActionsInDisabledSubtree() {
        lateinit var androidComposeView: AndroidComposeView
        var enabled by mutableStateOf(false)

        var activeTranslated: AnnotatedString? = null
        var activeShowing: Boolean by mutableStateOf(false)
        var activeShowCalls = 0
        var activeClearCalls = 0

        var disabledTranslated: AnnotatedString? = null
        var disabledShowing: Boolean by mutableStateOf(false)
        var disabledShowCalls = 0
        var disabledClearCalls = 0

        rule.setContent {
            androidComposeView = LocalView.current as AndroidComposeView
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.semantics {
                                testTag = "activeText"
                                text = AnnotatedString("Hello")
                                isShowingTextSubstitution = activeShowing
                                setTextSubstitution {
                                    activeTranslated = it
                                    true
                                }
                                showTextSubstitution {
                                    activeShowing = it
                                    activeShowCalls++
                                    true
                                }
                                clearTextSubstitution {
                                    activeShowing = false
                                    activeClearCalls++
                                    true
                                }
                            },
                    )
                    SimpleBox(
                        sizePx = 50,
                        modifier = Modifier.pxOffset(0, 60).enableUserInteraction(enabled),
                    ) {
                        SimpleBox(
                            sizePx = 50,
                            modifier =
                                Modifier.semantics {
                                    testTag = "disabledText"
                                    text = AnnotatedString("World")
                                    isShowingTextSubstitution = disabledShowing
                                    setTextSubstitution {
                                        disabledTranslated = it
                                        true
                                    }
                                    showTextSubstitution {
                                        disabledShowing = it
                                        disabledShowCalls++
                                        true
                                    }
                                    clearTextSubstitution {
                                        disabledShowing = false
                                        disabledClearCalls++
                                        true
                                    }
                                },
                        )
                    }
                }
            }
        }

        val activeId = rule.onNodeWithTag("activeText").fetchSemanticsNode().id
        val disabledId = rule.onNodeWithTag("disabledText").fetchSemanticsNode().id

        rule.runOnIdle {
            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(activeId.toLong(), disabledId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull())
                .containsExactly(
                    ViewTranslationRequest.Builder(androidComposeView.autofillId, activeId.toLong())
                        .setValue(
                            ID_TEXT,
                            TranslationRequestValue.forText(AnnotatedString("Hello")),
                        )
                        .build()
                )

            val responses =
                LongSparseArray<ViewTranslationResponse?>().apply {
                    append(
                        activeId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Bonjour").build(),
                            )
                            .build(),
                    )
                    append(
                        disabledId.toLong(),
                        ViewTranslationResponse.Builder(androidComposeView.autofillId)
                            .setValue(
                                ID_TEXT,
                                TranslationResponseValue.Builder(0).setText("Monde").build(),
                            )
                            .build(),
                    )
                }
            androidComposeView.onVirtualViewTranslationResponses(responses)
        }

        rule.runOnIdle {
            assertThat(activeTranslated).isEqualTo(AnnotatedString("Bonjour"))
            assertThat(disabledTranslated).isNull()

            androidComposeView.contentCaptureManager.onShowTranslation()
        }

        rule.runOnIdle {
            assertThat(activeShowCalls).isEqualTo(1)
            assertThat(activeShowing).isTrue()
            assertThat(disabledShowCalls).isEqualTo(0)
            assertThat(disabledShowing).isFalse()

            // Even if the disabled node previously held a translation, hide/clear must skip it.
            disabledShowing = true
        }

        rule.runOnIdle { androidComposeView.contentCaptureManager.onHideTranslation() }
        rule.runOnIdle {
            assertThat(activeShowCalls).isEqualTo(2)
            assertThat(activeShowing).isFalse()
            assertThat(disabledShowCalls).isEqualTo(0)
            assertThat(disabledShowing).isTrue()

            androidComposeView.contentCaptureManager.onClearTranslation()
        }

        rule.runOnIdle {
            assertThat(activeClearCalls).isEqualTo(1)
            assertThat(disabledClearCalls).isEqualTo(0)

            // Re-enable interaction and verify translation requests and actions resume.
            enabled = true
            disabledShowing = false
        }

        rule.runOnIdle {
            val requests = mutableListOf<ViewTranslationRequest?>()
            androidComposeView.onCreateVirtualViewTranslationRequests(
                longArrayOf(disabledId.toLong()),
                intArrayOf(),
                requests::add,
            )
            assertThat(requests.filterNotNull())
                .containsExactly(
                    ViewTranslationRequest.Builder(
                            androidComposeView.autofillId,
                            disabledId.toLong(),
                        )
                        .setValue(
                            ID_TEXT,
                            TranslationRequestValue.forText(AnnotatedString("World")),
                        )
                        .build()
                )

            androidComposeView.contentCaptureManager.onShowTranslation()
            assertThat(disabledShowCalls).isEqualTo(1)
            assertThat(disabledShowing).isTrue()
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun autofill_marksDisabledSubtreeViewStructureDisabled_andSkipsPerformAutofill() {
        lateinit var hostView: View
        var enabled by mutableStateOf(false)
        var activeFilled: String? = null
        var disabledFilled: String? = null
        var disabledLegacyFilled: String? = null

        rule.setContent {
            hostView = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 200) {
                    SimpleBox(
                        sizePx = 50,
                        modifier =
                            Modifier.semantics {
                                testTag = "activeField"
                                contentDataType = ContentDataType.Text
                                onFillData {
                                    activeFilled = it.textValue?.toString()
                                    true
                                }
                            },
                    )
                    SimpleBox(
                        sizePx = 50,
                        modifier = Modifier.pxOffset(0, 60).enableUserInteraction(enabled),
                    ) {
                        SimpleBox(
                            sizePx = 50,
                            modifier =
                                Modifier.semantics {
                                    testTag = "disabledField"
                                    contentDataType = ContentDataType.Text
                                    onFillData {
                                        disabledFilled = it.textValue?.toString()
                                        true
                                    }
                                    onAutofillText {
                                        disabledLegacyFilled = it.text
                                        true
                                    }
                                },
                        )
                    }
                }
            }
        }

        val activeId = rule.onNodeWithTag("activeField").fetchSemanticsNode().id
        val disabledId = rule.onNodeWithTag("disabledField").fetchSemanticsNode().id

        rule.runOnIdle {
            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            val activeStruct = structure.findChildByVirtualId(activeId)
            val disabledStruct = structure.findChildByVirtualId(disabledId)
            assertThat(activeStruct).isNotNull()
            assertThat(disabledStruct).isNotNull()
            assertThat(activeStruct!!.isEnabled).isTrue()
            assertThat(disabledStruct!!.isEnabled).isFalse()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(activeId, AutofillValue.forText("alice"))
                    put(disabledId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)

            assertThat(activeFilled).isEqualTo("alice")
            assertThat(disabledFilled).isNull()
            assertThat(disabledLegacyFilled).isNull()
        }

        rule.runOnIdle { enabled = true }
        rule.runOnIdle {
            val structure = RecordingViewStructure()
            hostView.onProvideAutofillVirtualStructure(structure, 0)
            assertThat(structure.findChildByVirtualId(disabledId)?.isEnabled).isTrue()

            val values =
                SparseArray<AutofillValue>().apply {
                    put(disabledId, AutofillValue.forText("secret"))
                }
            hostView.autofill(values)
            assertThat(disabledFilled).isEqualTo("secret")
            assertThat(disabledLegacyFilled).isEqualTo("secret")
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

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.setHostFocusableContent(
        content: @Composable () -> Unit
    ) {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                SimpleBox(sizePx = 400) {
                    // Initial focus target outside test subtree, matching setFocusableContent.
                    SimpleBox(sizePx = 10, modifier = Modifier.focusTarget())
                    SimpleBox(sizePx = 300, modifier = Modifier.pxOffset(20, 0), content = content)
                }
            }
        }
    }
}

@Composable
private fun SimpleBox(
    sizePx: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Layout(content = content, modifier = modifier) { measurables, _ ->
        val childConstraints = Constraints()
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(sizePx, sizePx) { placeables.forEach { it.place(0, 0) } }
    }
}

private fun Modifier.pxOffset(x: Int, y: Int): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(x, y) }
    }

private fun Modifier.pxPadding(paddingPx: Int): Modifier =
    this.layout { measurable, _ ->
        val placeable = measurable.measure(Constraints())
        layout(placeable.width + paddingPx * 2, placeable.height + paddingPx * 2) {
            placeable.place(paddingPx, paddingPx)
        }
    }

private fun Modifier.simpleClickable(
    onDown: () -> Unit = {},
    onCancel: () -> Unit = {},
    onClick: () -> Unit,
): Modifier = this then SimpleClickableElement(onDown, onCancel, onClick)

private class SimpleClickableElement(
    val onDown: () -> Unit,
    val onCancel: () -> Unit,
    val onClick: () -> Unit,
) : ModifierNodeElement<SimpleClickableNode>() {
    override fun create(): SimpleClickableNode = SimpleClickableNode(onDown, onCancel, onClick)

    override fun update(node: SimpleClickableNode) {
        node.onDown = onDown
        node.onCancel = onCancel
        node.onClick = onClick
    }

    override fun hashCode(): Int =
        31 * (31 * onDown.hashCode() + onCancel.hashCode()) + onClick.hashCode()

    override fun equals(other: Any?): Boolean =
        other is SimpleClickableElement &&
            other.onDown === onDown &&
            other.onCancel === onCancel &&
            other.onClick === onClick
}

private class SimpleClickableNode(
    var onDown: () -> Unit,
    var onCancel: () -> Unit,
    var onClick: () -> Unit,
) : Modifier.Node(), PointerInputModifierNode {
    private var pressed = false

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        if (pass != PointerEventPass.Main) return
        val change = pointerEvent.changes.firstOrNull() ?: return
        if (!pressed && change.pressed) {
            pressed = true
            onDown()
            change.consume()
        } else if (pressed && !change.pressed) {
            pressed = false
            change.consume()
            onClick()
        }
    }

    override fun onCancelPointerInput() {
        pressed = false
        onCancel()
    }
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

private class RecordingViewStructure : ViewStructure() {
    @JvmField var virtualId: Int = 0
    @JvmField var isEnabled: Boolean = true
    val children = mutableListOf<RecordingViewStructure>()
    private val extrasBundle = Bundle()
    private var autofillIdValue: AutofillId? = null
    private var textValue: CharSequence = ""
    private var hintValue: CharSequence = ""

    fun findChildByVirtualId(id: Int): RecordingViewStructure? {
        if (virtualId == id) return this
        for (child in children) {
            child.findChildByVirtualId(id)?.let {
                return it
            }
        }
        return null
    }

    override fun setId(id: Int, packageName: String?, typeName: String?, entryName: String?) {
        virtualId = id
    }

    override fun setDimens(
        left: Int,
        top: Int,
        scrollX: Int,
        scrollY: Int,
        width: Int,
        height: Int,
    ) {}

    override fun setTransformation(matrix: Matrix?) {}

    override fun setElevation(elevation: Float) {}

    override fun setAlpha(alpha: Float) {}

    override fun setVisibility(visibility: Int) {}

    override fun setEnabled(state: Boolean) {
        isEnabled = state
    }

    override fun setClickable(state: Boolean) {}

    override fun setLongClickable(state: Boolean) {}

    override fun setContextClickable(state: Boolean) {}

    override fun setFocusable(state: Boolean) {}

    override fun setFocused(state: Boolean) {}

    override fun setAccessibilityFocused(state: Boolean) {}

    override fun setCheckable(state: Boolean) {}

    override fun setChecked(state: Boolean) {}

    override fun setSelected(state: Boolean) {}

    override fun setActivated(state: Boolean) {}

    override fun setOpaque(opaque: Boolean) {}

    override fun setClassName(className: String?) {}

    override fun setContentDescription(contentDescription: CharSequence?) {}

    override fun setText(text: CharSequence?) {
        textValue = text ?: ""
    }

    override fun setText(text: CharSequence?, selectionStart: Int, selectionEnd: Int) {
        textValue = text ?: ""
    }

    override fun setTextStyle(size: Float, fgColor: Int, bgColor: Int, style: Int) {}

    override fun setTextLines(charOffsets: IntArray?, baselines: IntArray?) {}

    override fun setHint(hint: CharSequence?) {
        hintValue = hint ?: ""
    }

    override fun getText(): CharSequence = textValue

    override fun getTextSelectionStart(): Int = 0

    override fun getTextSelectionEnd(): Int = 0

    override fun getHint(): CharSequence = hintValue

    override fun getExtras(): Bundle = extrasBundle

    override fun hasExtras(): Boolean = !extrasBundle.isEmpty

    override fun setChildCount(num: Int) {
        children.clear()
        repeat(num) { children.add(RecordingViewStructure()) }
    }

    override fun addChildCount(num: Int): Int {
        val start = children.size
        repeat(num) { children.add(RecordingViewStructure()) }
        return start
    }

    override fun getChildCount(): Int = children.size

    override fun newChild(index: Int): ViewStructure = children[index]

    override fun asyncNewChild(index: Int): ViewStructure = children[index]

    override fun getAutofillId(): AutofillId? = autofillIdValue

    override fun setAutofillId(id: AutofillId) {
        autofillIdValue = id
    }

    override fun setAutofillId(rootId: AutofillId, virtualId: Int) {
        autofillIdValue = rootId
        this.virtualId = virtualId
    }

    override fun setAutofillType(type: Int) {}

    override fun setAutofillHints(hint: Array<out String>?) {}

    override fun setAutofillValue(value: AutofillValue?) {}

    override fun setAutofillOptions(options: Array<out CharSequence>?) {}

    override fun setDataIsSensitive(sensitive: Boolean) {}

    override fun asyncCommit() {}

    override fun setWebDomain(domain: String?) {}

    override fun setLocaleList(localeList: LocaleList?) {}

    override fun newHtmlInfoBuilder(tagName: String): HtmlInfo.Builder {
        throw UnsupportedOperationException()
    }

    override fun setHtmlInfo(htmlInfo: HtmlInfo) {}

    override fun setInputType(inputType: Int) {}
}
