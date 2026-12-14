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
import androidx.compose.testutils.expectError
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.injectionscope.key.Common.assertTyped
import androidx.compose.ui.test.injectionscope.key.Common.performKeyInput
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.util.TestTextField
import androidx.test.filters.MediumTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Tests if [KeyInjectionScope.keyDown] works */
@MediumTest
class KeyDownTest {

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        // Set content to a simple text field.
        rule.setContent { TestTextField() }
        // Bring text field into focus by clicking on it.
        rule.onNodeWithTag(TestTextField.Tag).performClick()
    }

    @Test
    fun doubleDown_throwsIllegalStateException() {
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
        focusViewOutsideCompose()
        expectError<AssertionError>(
            expectedMessage =
                "Cannot send key down event for ${Key.A}, because nothing is focused.*"
        ) {
            rule.performKeyInput { keyDown(Key.A) }
        }
    }

    @Test
    fun focusNavigationAndModifierDownWithoutFocus_doesNotThrow() {
        focusViewOutsideCompose()
        // These keys can move focus into the content.
        rule.performKeyInput {
            keyDown(Key.ShiftLeft)
            keyDown(Key.Tab)
        }
    }

    @Test
    fun unDownedKey_isNotDown() {
        rule.performKeyInput { assertFalse(isKeyDown(Key.A)) }
    }

    @Test
    fun downedKey_isDown() {
        rule.performKeyInput {
            keyDown(Key.A)
            assertTrue(isKeyDown(Key.A))
        }
    }

    @Test
    fun enterDown_typesNewLine() {
        rule.performKeyInput { keyDown(Key.Enter) }
        rule.assertTyped("\n")
    }

    @Test
    fun letterDown_typesLetter() {
        rule.performKeyInput { keyDown(Key.A) }
        rule.assertTyped("a")
    }

    @Test
    fun letterDownWithShiftDown_typesCapitalLetter() {
        rule.performKeyInput {
            keyDown(Key.ShiftLeft)
            keyDown(Key.A)
        }
        rule.assertTyped("A")
    }

    @Test
    fun semicolonWithShiftDown_typesColon() {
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
