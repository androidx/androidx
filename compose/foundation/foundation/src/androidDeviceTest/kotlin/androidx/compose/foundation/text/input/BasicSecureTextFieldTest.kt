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

package androidx.compose.foundation.text.input

import android.os.Looper
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.contextmenu.ContextMenuItemLabels
import androidx.compose.foundation.contextmenu.ProcessTextItemOverrideRule
import androidx.compose.foundation.focusable
import androidx.compose.foundation.internal.toClipEntry
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.LocalTextFieldContentObserverRegistrationExecutor
import androidx.compose.foundation.text.PasswordVisibilitySetting
import androidx.compose.foundation.text.contextmenu.internal.ProvidePlatformTextContextMenuToolbar
import androidx.compose.foundation.text.contextmenu.test.SpyTextActionModeCallback
import androidx.compose.foundation.text.contextmenu.test.assertNotNull
import androidx.compose.foundation.text.contextmenu.test.items
import androidx.compose.foundation.text.contextmenu.test.withNewContextMenuDisabled
import androidx.compose.foundation.text.passwordVisibilitySettingFactory
import androidx.compose.foundation.text.resetPasswordVisibilitySettingFactory
import androidx.compose.foundation.text.selection.FakeTextToolbar
import androidx.compose.foundation.text.selection.fetchTextLayoutResult
import androidx.compose.foundation.text.test.withEmojiCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.isEditable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@MediumTest
@RunWith(AndroidJUnit4::class)
internal class BasicSecureTextFieldTest {

    // Keyboard shortcut tests for BasicSecureTextField are in TextFieldKeyEventTest

    @get:Rule val rule = createComposeRule().apply { mainClock.autoAdvance = false }

    @get:Rule val immRule = ComposeInputMethodManagerTestRule()

    @get:Rule
    val processTextRule = ProcessTextItemOverrideRule(ContextMenuItemLabels.PROCESS_TEXT_1)

    private val inputMethodInterceptor = InputMethodInterceptor(rule)

    private val Tag = "BasicSecureTextField"
    private val imm = FakeInputMethodManager()

    @Before
    fun setUp() {
        immRule.setFactory { imm }
    }

    @Test
    fun passwordSemanticsAreSet() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = remember { TextFieldState("Hello", initialSelection = TextRange(0, 1)) },
                modifier = Modifier.testTag(Tag),
            )
        }

        rule.onNodeWithTag(Tag).requestFocus()
        rule.waitForIdle()
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, true))
        rule
            .onNodeWithTag(Tag)
            .assert(expectValue(SemanticsProperties.ContentType, ContentType.Password))
        rule
            .onNodeWithTag(Tag)
            .assert(expectValue(SemanticsProperties.ContentDataType, ContentDataType.Text))
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.PasteText))

        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CopyText))
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CutText))
    }

    @Test
    fun passwordSemanticsAndIsPasswordObfuscated_whenVisible() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = remember { TextFieldState("Hello", initialSelection = TextRange(0, 1)) },
                modifier = Modifier.testTag(Tag),
                textObfuscationMode = TextObfuscationMode.Visible,
            )
        }

        rule.onNodeWithTag(Tag).requestFocus()
        rule.waitForIdle()
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, false))
        rule
            .onNodeWithTag(Tag)
            .assert(expectValue(SemanticsProperties.ContentType, ContentType.Password))
        rule
            .onNodeWithTag(Tag)
            .assert(expectValue(SemanticsProperties.ContentDataType, ContentDataType.Text))
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.PasteText))

        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CopyText))
        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CutText))
    }

    @Test
    fun passwordSemanticsIsPasswordObfuscated_updatesDynamically() {
        var obfuscationMode by mutableStateOf(TextObfuscationMode.Hidden)
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = remember { TextFieldState("Hello") },
                modifier = Modifier.testTag(Tag),
                textObfuscationMode = obfuscationMode,
            )
        }

        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, true))

        obfuscationMode = TextObfuscationMode.Visible
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, false))

        obfuscationMode = TextObfuscationMode.Hidden
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, true))
    }

    @Test
    fun passwordSemanticsIsPasswordObfuscated_whenHidden() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                modifier = Modifier.testTag(Tag),
                textObfuscationMode = TextObfuscationMode.Hidden,
            )
        }
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, true))
    }

    @Test
    fun passwordSemanticsIsPasswordObfuscated_whenRevealLastTyped() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                modifier = Modifier.testTag(Tag),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
            )
        }
        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsPasswordObfuscated, true))
    }

    @Test
    fun lastTypedCharacterIsRevealedTemporarily() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = rememberTextFieldState(), modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("\u2022")
        }
    }

    @Test
    fun lastTypedCharacterIsRevealed_hidesAfterAnotherCharacterIsTyped() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = rememberTextFieldState(), modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
            performTextInput("b")
            rule.mainClock.advanceTimeBy(50)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("\u2022b")
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun lastTypedCharacterIsRevealed_whenInsertedInMiddle() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = rememberTextFieldState(), modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
            performTextInputSelection(TextRange(1))
            performTextInput("d")
            rule.mainClock.advanceTimeBy(50)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022d\u2022\u2022")
        }
    }

    @Test
    fun lastTypedCharacterIsRevealed_whenReplacingSelection() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = rememberTextFieldState(), modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
            performTextInputSelection(TextRange(1, 2))
            performTextInput("#")
            rule.mainClock.advanceTimeBy(50)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("\u2022#\u2022")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
        }
    }

    @Test
    fun lastTypedCharacterIsRevealed_hidesAfterFocusIsLost() {
        inputMethodInterceptor.setContent {
            Column {
                BasicSecureTextField(
                    state = rememberTextFieldState(),
                    modifier = Modifier.testTag(Tag),
                )
                Box(modifier = Modifier.size(1.dp).testTag("otherFocusable").focusable())
            }
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
            rule.onNodeWithTag("otherFocusable").requestFocus()
            rule.mainClock.advanceTimeBy(50)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("\u2022")
        }
    }

    @Test
    fun lastTypedCharacterIsRevealed_hidesAfterAnotherCharacterRemoved() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = rememberTextFieldState(), modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeBy(200)
            performTextInput("d")
            rule.mainClock.advanceTimeBy(50)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022d")
            performTextReplacement("bcd")
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
        }
    }

    @Test
    fun obfuscationMethodVisible_doesNotHideAnything() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.Visible,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("abc")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("abc")
        }
    }

    @Test
    fun obfuscationMethodVisible_revealsEverythingWhenSwitchedTo() {
        var obfuscationMode by mutableStateOf(TextObfuscationMode.Hidden)
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = obfuscationMode,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
            obfuscationMode = TextObfuscationMode.Visible
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("abc")
        }
    }

    @Test
    fun obfuscationMethodHidden_hidesEverything() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.Hidden,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
            performTextInput("d")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022\u2022")
        }
    }

    @Test
    fun obfuscationMethodHidden_hidesEverythingWhenSwitchedTo() {
        var obfuscationMode by mutableStateOf(TextObfuscationMode.Visible)
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = obfuscationMode,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("abc")
            obfuscationMode = TextObfuscationMode.Hidden
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("\u2022\u2022\u2022")
        }
    }

    @Test
    fun obfuscationMethodHidden_usesCustomObfuscationCharacter() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.Hidden,
                textObfuscationCharacter = '&',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&&&")
            performTextInput("d")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&&&&")
        }
    }

    @Test
    fun obfuscationMethodRevealLastTyped_usesCustomObfuscationCharacter() {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                textObfuscationCharacter = '&',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&")
        }
    }

    @Test
    fun obfuscationMethodHidden_toggleObfuscationCharacter() {
        var character by mutableStateOf('*')
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.Hidden,
                textObfuscationCharacter = character,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("abc")
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("***")
            character = '&'
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&&&")
        }
    }

    @Test
    fun obfuscationMethodRevealLastTyped_toggleObfuscationCharacter() {
        var character by mutableStateOf('*')
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                textObfuscationCharacter = character,
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*")

            character = '&'

            performTextInput("b")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&b")
            rule.mainClock.advanceTimeBy(1500)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("&&")
        }
    }

    @Test
    fun emojisAreObfuscatedAsSingleCharacter() = withEmojiCompat {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState("${COMPLEX_EMOJI}hello${REGULAR_EMOJI}"),
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*******")
        }
    }

    @Test
    fun emojisAreRevealedSeparately() = withEmojiCompat {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput(COMPLEX_EMOJI)
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo(COMPLEX_EMOJI)

            performTextInput(COMPLEX_EMOJI)
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*${COMPLEX_EMOJI}")

            performTextInput(REGULAR_EMOJI)
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text)
                .isEqualTo("**${REGULAR_EMOJI}")
        }
    }

    @Test
    fun semantics_copy() {
        val state = TextFieldState("Hello World!")
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = state, modifier = Modifier.testTag(Tag))
        }

        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CopyText))
    }

    @Test
    fun semantics_cut() {
        val state = TextFieldState("Hello World!")
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = state, modifier = Modifier.testTag(Tag))
        }

        rule.onNodeWithTag(Tag).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CutText))
    }

    @Test
    fun toolbarDoesNotShowCopyOrCut() = withNewContextMenuDisabled {
        var copyOptionAvailable = false
        var cutOptionAvailable = false
        var showMenuRequested = false
        val textToolbar =
            FakeTextToolbar(
                onShowMenu = { _, onCopyRequested, _, onCutRequested, _, _ ->
                    showMenuRequested = true
                    copyOptionAvailable = onCopyRequested != null
                    cutOptionAvailable = onCutRequested != null
                },
                onHideMenu = {},
            )
        val state = TextFieldState("Hello")
        inputMethodInterceptor.setContent {
            CompositionLocalProvider(LocalTextToolbar provides textToolbar) {
                BasicSecureTextField(state = state, modifier = Modifier.testTag(Tag))
            }
        }

        rule.onNodeWithTag(Tag).requestFocus()
        // We need to disable the traversalMode to show the toolbar.
        rule.onNodeWithTag(Tag).performSemanticsAction(SemanticsActions.SetSelection) {
            val _ = it(0, 5, false)
        }

        rule.runOnIdle {
            assertThat(showMenuRequested).isTrue()
            assertThat(copyOptionAvailable).isFalse()
            assertThat(cutOptionAvailable).isFalse()
        }
    }

    @Test
    fun toolbarDoesNotShowCopyOrCut_newContextMenu() {
        rule.mainClock.autoAdvance = true // No time-sensitive work is performed in this test case.
        val spyTextActionModeCallback = SpyTextActionModeCallback()
        val state = TextFieldState("Hello")
        inputMethodInterceptor.setContent {
            ProvidePlatformTextContextMenuToolbar(
                callbackInjector = { spyTextActionModeCallback.apply { delegate = it } }
            ) {
                BasicSecureTextField(state = state, modifier = Modifier.testTag(Tag))
            }
        }

        rule.onNodeWithTag(Tag).requestFocus()
        // We need to disable the traversalMode to show the toolbar.
        rule.onNodeWithTag(Tag).performSemanticsAction(SemanticsActions.SetSelection) {
            // Select "Hel" (indices 0 to 3) instead of full "Hello" (0 to 5).
            // - 0, 3: A partial selection is required so that the "Select All" option remains
            // enabled.
            //   Since Copy/Cut are disabled for secure fields, and Paste is disabled on an empty
            // clipboard,
            //   "Select All" must be enabled to prevent an empty menu (which would fail to start
            // Action Mode).
            // - false: Selection is relative to the transformed (obfuscated) text.
            val _ = it(0, 3, false)
        }

        rule.waitForIdle()
        // The appearance of the context menu is an asynchronous platform-level operation.
        // waitForIdle() only waits for Compose's internal state. This explicit wait is required
        // because registering the visibility settings observers alters main thread timing,
        // preventing the test from relying on implicit execution order.
        rule.waitUntil(2000) { spyTextActionModeCallback.menu != null }
        val menu = assertNotNull(spyTextActionModeCallback.menu)
        val actualLabels = menu.items().map { it.title }

        assertThat(actualLabels).isNotEmpty()
        assertThat(actualLabels).doesNotContain("Cut")
        assertThat(actualLabels).doesNotContain("Copy")
        assertThat(actualLabels).doesNotContain(ContextMenuItemLabels.PROCESS_TEXT_1)

        rule.mainClock.autoAdvance = false
    }

    @Test
    fun inputMethod_doesNotRestart_inResponseToKeyEvents() {
        val state = TextFieldState("hello", initialSelection = TextRange(5))
        inputMethodInterceptor.setContent {
            BasicSecureTextField(state = state, modifier = Modifier.testTag(Tag))
        }

        with(rule.onNodeWithTag(Tag)) {
            requestFocus()
            imm.resetCalls()

            performKeyInput { pressKey(Key.Backspace) }
            performTextInputSelection(TextRange.Zero)
            performKeyInput { pressKey(Key.Delete) }
        }

        rule.runOnIdle {
            imm.expectCall("updateSelection(4, 4, -1, -1)")
            imm.expectCall("updateSelection(0, 0, -1, -1)")
            imm.expectNoMoreCalls()
        }
    }

    @Test
    fun textField_focus_doesNotShowSoftwareKeyboard_ifReadOnly() {
        val state = TextFieldState()
        inputMethodInterceptor.setTextFieldTestContent {
            BasicSecureTextField(
                state = state,
                readOnly = true,
                modifier = Modifier.fillMaxSize().testTag(Tag),
            )
        }

        rule.onNodeWithTag(Tag).performClick()
        rule.onNodeWithTag(Tag).assertIsFocused()

        inputMethodInterceptor.assertNoSessionActive()
    }

    @Test
    fun isNotEditable_whenDisabledOrReadOnly() {
        val state = TextFieldState()
        var enabled by mutableStateOf(true)
        var readOnly by mutableStateOf(false)
        rule.setContent {
            BasicSecureTextField(
                state = state,
                modifier = Modifier.testTag(Tag),
                enabled = enabled,
                readOnly = readOnly,
            )
        }
        rule.onNodeWithTag(Tag).assert(isEditable())

        enabled = true
        readOnly = true
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsEditable, false))

        enabled = false
        readOnly = false
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsEditable, false))

        enabled = false
        readOnly = true
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag(Tag).assert(expectValue(SemanticsProperties.IsEditable, false))

        // Make editable again.
        enabled = true
        readOnly = false
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag(Tag).assert(isEditable())
    }

    @Test
    fun minConstraints_arePassedDown() {
        var width = 0
        rule.setContent {
            BoxWithConstraints(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
                width = constraints.maxWidth
                BasicSecureTextField(
                    state = rememberTextFieldState(),
                    modifier = Modifier.testTag(Tag),
                )
            }
        }

        rule.onNodeWithTag(Tag).assertWidthIsEqualTo(with(rule.density) { width.toDp() })
    }

    @Test
    fun hoistedScrollState_passedToBasicTextField() {
        val scrollState = ScrollState(0)
        rule.setContent {
            BasicSecureTextField(
                rememberTextFieldState("abcd ".repeat(100)),
                Modifier.testTag(Tag),
                scrollState = scrollState,
            )
        }

        rule.runOnIdle {
            assertThat(scrollState.maxValue).isNotEqualTo(0)
            assertThat(scrollState.value).isEqualTo(0)
        }
    }

    @Test
    fun hoistedScrollState_passedToBasicTextField_afterScroll() {
        val scrollState = ScrollState(0)
        rule.setContent {
            BasicSecureTextField(
                rememberTextFieldState("abcd ".repeat(100)),
                Modifier.testTag(Tag),
                scrollState = scrollState,
            )
        }

        rule.onNodeWithTag(Tag).performTouchInput { swipeLeft() }

        rule.runOnIdle {
            assertThat(scrollState.maxValue).isNotEqualTo(0)
            assertThat(scrollState.value).isNotEqualTo(0)
        }
    }

    @Test
    fun systemTextObfuscationMode_isRevealLastTypedEnabled() {
        assertThat(TextObfuscationMode.System).isNotEqualTo(TextObfuscationMode.RevealLastTyped)
    }

    @Test
    fun revealLastTypedEnabled_initializesWithPlatformSettings() = testSystemShowPassword {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            // Acts as hidden
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*")
        }
    }

    @Test
    fun secureTextFields_registerContentObserver_individually() = testSystemShowPassword {
        val shouldCompose = mutableStateOf(listOf(true, true, true))
        rule.setContent {
            Column {
                shouldCompose.value
                    .filter { it }
                    .forEach { _ -> BasicSecureTextField(rememberTextFieldState()) }
            }
        }

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertRegistrationCount(3)
        assertUnregistrationCount(0)

        shouldCompose.value = listOf(true, true, false)

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertUnregistrationCount(1)

        shouldCompose.value = listOf(true, false, false)

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertUnregistrationCount(2)

        shouldCompose.value = listOf(false, false, false)

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        assertUnregistrationCount(3)

        shouldCompose.value = listOf(true, false, false)

        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        // re-register when one appears again
        assertRegistrationCount(4)
    }

    @Test
    fun revealLastTypedEnabled_observesPlatformSettings() = testSystemShowPassword {
        rule.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            // Acts as hidden
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*")
        }

        setShowPassword(true)
        rule.mainClock.advanceTimeByFrame()

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            // Acts as RevealLastTyped
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*a")
        }
    }

    @Test
    fun paste_viaCtrlV_revealLastTyped_immediatelyHidesPassword() = testSystemShowPassword {
        lateinit var clipboard: Clipboard
        inputMethodInterceptor.setContent {
            clipboard = LocalClipboard.current
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        // TODO(b/502914003): Ideally, paste should be immediately hidden even for single
        // characters in RevealLastTyped mode. However, without more detailled source tracking,
        // a single-character paste is indistinguishable from typing. We use a 2-character
        // string below to verify that paste hides immediately for multi-character pastes.
        rule.runOnUiThread {
            runTest { clipboard.setClipEntry(AnnotatedString("ab").toClipEntry()) }
        }

        with(rule.onNodeWithTag(Tag)) {
            requestFocus()
            performKeyInput {
                keyDown(Key.CtrlLeft)
                pressKey(Key.V)
                keyUp(Key.CtrlLeft)
            }
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("**")
        }
    }

    @Test
    fun paste_viaCtrlV_systemMode_immediatelyHidesPassword() = testSystemShowPassword {
        setTouchShowPassword(true)
        setPhysicalShowPassword(false)
        lateinit var clipboard: Clipboard
        inputMethodInterceptor.setContent {
            clipboard = LocalClipboard.current
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        rule.runOnUiThread {
            runTest { clipboard.setClipEntry(AnnotatedString("ab").toClipEntry()) }
        }

        with(rule.onNodeWithTag(Tag)) {
            requestFocus()
            performKeyInput {
                keyDown(Key.CtrlLeft)
                pressKey(Key.V)
                keyUp(Key.CtrlLeft)
            }
            rule.mainClock.advanceTimeByFrame()
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("**")
        }
    }

    @Test
    fun systemMode_softwareKeyboard_respectsSplitSettings_doesNotReveal() = testSystemShowPassword {
        setTouchShowPassword(false)
        setPhysicalShowPassword(true)
        val state = TextFieldState()
        rule.setContent {
            BasicSecureTextField(
                state = state,
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performClick()
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*")
        }
    }

    @Test
    fun systemMode_softwareKeyboard_respectsSplitSettings_doesReveal() = testSystemShowPassword {
        setTouchShowPassword(true)
        setPhysicalShowPassword(false)
        val state = TextFieldState()
        rule.setContent {
            BasicSecureTextField(
                state = state,
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        with(rule.onNodeWithTag(Tag)) {
            performClick()
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
        }
    }

    @Test
    fun revealLastTyped_alwaysReveals_evenWhenSystemSettingDisabled() = testSystemShowPassword {
        inputMethodInterceptor.setContent {
            BasicSecureTextField(
                state = rememberTextFieldState(),
                textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                modifier = Modifier.testTag(Tag),
            )
        }

        setShowPassword(false)
        rule.mainClock.advanceTimeByFrame()

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
        }
    }

    @Test
    fun systemMode_softwareKeyboard_showsAndAutoHides() = testSystemShowPassword {
        setTouchShowPassword(false)
        setPhysicalShowPassword(false)
        val state = TextFieldState()
        rule.setContent {
            BasicSecureTextField(
                state = state,
                textObfuscationMode = TextObfuscationMode.System,
                textObfuscationCharacter = '*',
                modifier = Modifier.testTag(Tag),
            )
        }

        // Initially touch is false (hidden)
        with(rule.onNodeWithTag(Tag)) {
            performTextInput("a")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*")
        }

        // Toggle Touch setting only
        setTouchShowPassword(true)
        rule.mainClock.advanceTimeByFrame()

        with(rule.onNodeWithTag(Tag)) {
            performTextInput("b")
            rule.mainClock.advanceTimeBy(200)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*b")

            rule.mainClock.advanceTimeBy(1400)
            assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("**")
        }
    }

    @Test
    fun contentObserver_registersAndUnregistersOnBackgroundThread() = testSystemShowPassword {
        val shouldCompose = mutableStateOf(true)
        val backgroundExecutor = Executors.newSingleThreadExecutor()
        onDestroy { backgroundExecutor.shutdown() }
        rule.setContent {
            CompositionLocalProvider(
                LocalTextFieldContentObserverRegistrationExecutor provides backgroundExecutor
            ) {
                if (shouldCompose.value) {
                    BasicSecureTextField(rememberTextFieldState())
                }
            }
        }

        rule.waitUntil(5000) { registerCount == 1 }
        assertThat(registerThread).isNotEqualTo(Looper.getMainLooper().thread)

        shouldCompose.value = false
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()

        rule.waitUntil(5000) { unregisterCount == 1 }
        assertThat(unregisterThread).isNotEqualTo(Looper.getMainLooper().thread)
    }

    @Test
    fun contentObserver_registersOnMainThreadByDefault() = testSystemShowPassword {
        rule.setContent { BasicSecureTextField(rememberTextFieldState()) }

        rule.waitForIdle()
        assertRegistrationCount(1)
        assertThat(registerThread).isEqualTo(Looper.getMainLooper().thread)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun lastTypedCharacterIsRevealed_whenOutputTransformationOnlyDisabled() {
        ComposeFoundationFlags.isBasicTextFieldOutputTransformationOnlyEnabled = false
        try {
            val state = TextFieldState()
            inputMethodInterceptor.setContent {
                BasicSecureTextField(
                    state = state,
                    textObfuscationMode = TextObfuscationMode.RevealLastTyped,
                    textObfuscationCharacter = '*',
                    modifier = Modifier.testTag(Tag),
                )
            }
            with(rule.onNodeWithTag(Tag)) {
                requestFocus()
                performTextInput("a")
                rule.mainClock.advanceTimeBy(200)
                assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("a")
                performTextInput("b")
                rule.mainClock.advanceTimeBy(200)
                assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("*b")
                rule.mainClock.advanceTimeBy(1500)
                assertThat(fetchTextLayoutResult().layoutInput.text.text).isEqualTo("**")
            }
        } finally {
            ComposeFoundationFlags.isBasicTextFieldOutputTransformationOnlyEnabled = true
        }
    }

    private inline fun testSystemShowPassword(block: SystemPasswordControl.() -> Unit) {
        val control = SystemPasswordControl()
        passwordVisibilitySettingFactory = { _ -> control }

        try {
            block(control)
        } finally {
            resetPasswordVisibilitySettingFactory()
            control.destroyAction?.invoke()
        }
    }

    private class SystemPasswordControl : PasswordVisibilitySetting {
        var currentTouchShowPassword = mutableStateOf(false)
        var currentPhysicalShowPassword = mutableStateOf(false)
        val observers = CopyOnWriteArrayList<() -> Unit>()
        @Volatile var registerCount = 0
        @Volatile var unregisterCount = 0
        @Volatile var registerThread: Thread? = null
        @Volatile var unregisterThread: Thread? = null

        var destroyAction: (() -> Unit)? = null

        override fun shouldShowTouchInput(): Boolean = currentTouchShowPassword.value

        override fun shouldShowPhysicalInput(): Boolean = currentPhysicalShowPassword.value

        override fun registerObserver(onChange: () -> Unit): Runnable {
            registerThread = Thread.currentThread()
            observers.add(onChange)
            registerCount++
            return Runnable {
                unregisterThread = Thread.currentThread()
                observers.remove(onChange)
                unregisterCount++
            }
        }

        fun setTouchShowPassword(enabled: Boolean) {
            if (currentTouchShowPassword.value != enabled) {
                currentTouchShowPassword.value = enabled
                observers.forEach { it() }
            }
        }

        fun setPhysicalShowPassword(enabled: Boolean) {
            if (currentPhysicalShowPassword.value != enabled) {
                currentPhysicalShowPassword.value = enabled
                observers.forEach { it() }
            }
        }

        fun setShowPassword(enabled: Boolean) {
            setTouchShowPassword(enabled)
            setPhysicalShowPassword(enabled)
        }

        fun assertRegistrationCount(count: Int) {
            assertThat(registerCount).isEqualTo(count)
        }

        fun assertUnregistrationCount(count: Int) {
            assertThat(unregisterCount).isEqualTo(count)
        }

        fun onDestroy(block: () -> Unit) {
            this.destroyAction = block
        }
    }

    companion object {
        // Rainbow flag (🏳️‍🌈): white flag (U+1F3F3), variation selector-16 (U+FE0F),
        // zero-width joiner (U+200D), rainbow (U+1F308). Multiple codepoints.
        private const val COMPLEX_EMOJI = "\ud83c\udff3\ufe0f\u200d\ud83c\udf08"
        // Grinning face (😀, U+1F600). Single codepoint (surrogate pair in UTF-16).
        private const val REGULAR_EMOJI = "\uD83D\uDE00"
    }
}
