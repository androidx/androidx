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

package androidx.compose.ui.test.injectionscope.key

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.testutils.expectError
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.injectionscope.key.Common.assertTyped
import androidx.compose.ui.test.injectionscope.key.Common.performKeyInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMultiModalInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.util.TestTextField
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import androidx.test.filters.MediumTest
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Tests if [KeyInjectionScope.keyDown] works */
@MediumTest
class KeyDownTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun setUpTextField() {
        // Set content to a simple text field.
        rule.setContent { TestTextField() }
        // Bring text field into focus by clicking on it.
        rule.onNodeWithTag(TestTextField.Tag).performClick()
    }

    @Test
    fun doubleDown_throwsIllegalStateException() {
        setUpTextField()
        rule.performKeyInput { keyDown(Key.Enter) }
        expectError<IllegalStateException>(
            expectedMessage =
                "Cannot send key down event, " + "Key\\(${Key.Enter}\\) is already pressed down."
        ) {
            rule.performKeyInput { keyDown(Key.Enter) }
        }
    }

    @Test
    fun downWithoutFocus_throwsAssertionError() {
        setUpTextField()
        focusViewOutsideCompose()
        expectError<AssertionError>(
            expectedMessage =
                "Cannot send key down event for ${Key.A}, because nothing is focused.*"
        ) {
            rule.performKeyInput { keyDown(Key.A) }
        }
    }

    @Test
    fun focusNavigationThenKeyDownInSameBatch_focusesAndTypesLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.performKeyInput {
            pressKey(Key.Tab)
            keyDown(Key.A)
        }
        rule.assertTyped("a")
    }

    @Test
    fun focusNavigationAndModifierDownWithoutFocus_doesNotThrow() {
        setUpTextField()
        focusViewOutsideCompose()
        // These keys can move focus into the content.
        rule.performKeyInput {
            keyDown(Key.ShiftLeft)
            keyDown(Key.Tab)
        }
    }

    @Test
    fun touchClickThenKeyDownInMultiModalInput_focusesAndTypesLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.onNodeWithTag(TestTextField.Tag).performMultiModalInput {
            touch { click() }
            key { keyDown(Key.A) }
        }
        rule.assertTyped("a")
    }

    @Test
    fun mouseClickThenKeyDownInMultiModalInput_focusesAndTypesLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.onNodeWithTag(TestTextField.Tag).performMultiModalInput {
            mouse { click() }
            key { keyDown(Key.A) }
        }
        rule.assertTyped("a")
    }

    @Test
    fun trackpadClickThenKeyDownInMultiModalInput_focusesAndTypesLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.onNodeWithTag(TestTextField.Tag).performMultiModalInput {
            trackpad { click() }
            key { keyDown(Key.A) }
        }
        rule.assertTyped("a")
    }

    @Test
    fun nestedMouseClickInKeyScopeThenKeyDown_focusesAndTypesCapitalLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.onNodeWithTag(TestTextField.Tag).performMultiModalInput {
            key {
                withKeyDown(Key.ShiftLeft) {
                    mouse { click() }
                    keyDown(Key.A)
                }
            }
        }
        rule.assertTyped("A")
    }

    @Test
    fun nestedKeyScopeInTouchClickThenKeyDown_focusesAndTypesLetter() {
        setUpTextField()
        focusViewOutsideCompose()
        rule.onNodeWithTag(TestTextField.Tag).performMultiModalInput {
            touch {
                click()
                key { keyDown(Key.A) }
            }
        }
        rule.assertTyped("a")
    }

    @Test
    fun touchClickWithoutFocusingThenKeyDown_throwsAssertionError() {
        setUpTextField()
        focusViewOutsideCompose()
        expectError<AssertionError>(
            expectedMessage =
                "Cannot send key down event for ${Key.A}, because nothing is focused.*"
        ) {
            // Click the non-focusable Text label (not TestTextField.Tag) so nothing gains focus.
            rule.onNodeWithText(TestTextField.Content, substring = true).performMultiModalInput {
                touch { click() }
                key { keyDown(Key.A) }
            }
        }
    }

    @Test
    fun asyncFocusTransferOnClickThenKeyDownInSameBatch_reachesNewFocusedNode() {
        val targetRequester = FocusRequester()
        var targetReceivedKey: Long? = null
        lateinit var inputModeManager: InputModeManager
        rule.setContent {
            inputModeManager = LocalInputModeManager.current
            val scope = rememberCoroutineScope()
            Column {
                Box(
                    Modifier.size(50.dp).testTag("initial").clickable {
                        scope.launch { targetRequester.requestFocus() }
                    }
                )
                Box(
                    Modifier.size(50.dp)
                        .testTag("target")
                        .focusRequester(targetRequester)
                        .focusable()
                        .onKeyEvent {
                            if (it.type == KeyEventType.KeyDown) targetReceivedKey = it.key.keyCode
                            true
                        }
                )
            }
        }
        rule.runOnIdle { inputModeManager.requestInputMode(InputMode.Keyboard) }
        rule.onNodeWithTag("initial").requestFocus().assertIsFocused()

        rule.onNodeWithTag("initial").performMultiModalInput {
            touch { click() }
            key { pressKey(Key.A) }
        }

        rule.onNodeWithTag("target").assertIsFocused()
        assertEquals(Key.A.keyCode, targetReceivedKey)
    }

    @Test
    fun unDownedKey_isNotDown() {
        setUpTextField()
        rule.performKeyInput { assertFalse(isKeyDown(Key.A)) }
    }

    @Test
    fun downedKey_isDown() {
        setUpTextField()
        rule.performKeyInput {
            keyDown(Key.A)
            assertTrue(isKeyDown(Key.A))
        }
    }

    @Test
    fun enterDown_typesNewLine() {
        setUpTextField()
        rule.performKeyInput { keyDown(Key.Enter) }
        rule.assertTyped("\n")
    }

    @Test
    fun letterDown_typesLetter() {
        setUpTextField()
        rule.performKeyInput { keyDown(Key.A) }
        rule.assertTyped("a")
    }

    @Test
    fun letterDownWithShiftDown_typesCapitalLetter() {
        setUpTextField()
        rule.performKeyInput {
            keyDown(Key.ShiftLeft)
            keyDown(Key.A)
        }
        rule.assertTyped("A")
    }

    @Test
    fun semicolonWithShiftDown_typesColon() {
        setUpTextField()
        rule.performKeyInput {
            keyDown(Key.ShiftLeft)
            keyDown(Key.Semicolon)
        }
        rule.assertTyped(":")
    }

    /** Moves focus to a View outside Compose, so nothing in Compose is focused. */
    private fun focusViewOutsideCompose() {
        val viewTookFocus = rule.runOnUiThread {
            val view = View(rule.activity).apply { isFocusableInTouchMode = true }
            rule.activity.addContentView(view, ViewGroup.LayoutParams(10, 10))
            view.requestFocus()
        }
        assertTrue(viewTookFocus)
        rule.onNodeWithTag(TestTextField.Tag).assertIsNotFocused()
    }
}
