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

@file:Suppress("DEPRECATION") // b/552879150

package androidx.compose.foundation.textfield

import androidx.compose.foundation.contextmenu.ContextMenuItemLabels
import androidx.compose.foundation.contextmenu.LookUpItemOverrideRule
import androidx.compose.foundation.contextmenu.ProcessTextItemOverrideRule
import androidx.compose.foundation.internal.toClipEntry
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.FocusedWindowTest
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.PlatformSelectionBehaviorsRule
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.AutofillKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.CopyKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.CutKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.LookUpKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.PasteKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys.SelectAllKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSeparator
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuDropdownProvider
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.test.FakeTextContextMenuProvider
import androidx.compose.foundation.text.contextmenu.test.assertItems
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.internal.selection.FakeClipboard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class TextFieldTextContextMenuBuilderTest : FocusedWindowTest {
    @get:Rule val rule = createComposeRule()

    private val text = "Text Text Text"
    private val textFieldTag = "BTF"

    @get:Rule val processTextRule = ProcessTextItemOverrideRule()

    @get:Rule val platformSelectionBehaviorsRule = PlatformSelectionBehaviorsRule()

    @get:Rule val lookUpRule = LookUpItemOverrideRule()

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf1_contextMenu_emptyClipboard_noSelection_itemsMatch_beforeApi26() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf1_contextMenu_emptyClipboard_noSelection_itemsMatch_afterApi26() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey, AutofillKey),
        )

    @Test
    fun btf1_contextMenu_emptyClipboard_partialSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, SelectAllKey),
        )

    @Test
    fun btf1_contextMenu_emptyClipboard_fullSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CutKey, CopyKey),
        )

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf1_contextMenu_nonEmptyClipboard_noSelection_itemsMatch_beforeApi26() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf1_contextMenu_nonEmptyClipboard_noSelection_itemsMatch_afterApi26() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey, AutofillKey),
        )

    @Test
    fun btf1_contextMenu_nonEmptyClipboard_partialSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isPassword = false,
            isReadOnly = false,
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )

    @Test
    fun btf1_contextMenu_nonEmptyClipboard_fullSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey),
        )

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf1_contextMenu_password_noSelection_itemsMatch_beforeApi26() =
        runBtf1CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf1_contextMenu_password_noSelection_itemsMatch_afterApi26() =
        runBtf1CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey, AutofillKey),
        )

    @Test
    fun btf1_contextMenu_password_partialSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    fun btf1_contextMenu_password_fullSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(PasteKey),
        )

    @Test
    fun btf1_contextMenu_readOnly_noSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey),
        )

    @Test
    fun btf1_contextMenu_readOnly_partialSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CopyKey, SelectAllKey),
        )

    @Test
    fun btf1_contextMenu_readOnly_fullSelection_itemsMatch() =
        runBtf1CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CopyKey),
        )

    @Test
    fun btf1_contextMenu_toggleVisualTransformationToPassword_invalidatesSelectionData() {
        var value by mutableStateOf(TextFieldValue(text = text, selection = TextRange(5, 9)))
        var visualTransformation by mutableStateOf<VisualTransformation>(VisualTransformation.None)
        var dataProvider: TextContextMenuDataProvider? = null
        val fakeProvider = FakeTextContextMenuProvider {
            dataProvider = it
            awaitCancellation()
        }

        rule.setTextFieldTestContent {
            CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides fakeProvider) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    visualTransformation = visualTransformation,
                    modifier = Modifier.testTag(textFieldTag),
                )
            }
        }

        rule.onNodeWithTag(textFieldTag).performTouchInput { longClick(center) }
        rule.waitUntil("waiting for toolbar context menu data provider") { dataProvider != null }

        val initialData = checkNotNull(dataProvider).data()
        assertThat(initialData.textSelectionData).isNotNull()

        visualTransformation = PasswordVisualTransformation()
        rule.waitForIdle()

        val maskedData = checkNotNull(dataProvider).data()
        assertThat(maskedData.textSelectionData).isNull()
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf1_contextMenu_processText_password_omitted() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        runBtf1CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf1_contextMenu_processText_passwordKeyboard_omitted() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        runBtf1CorrectItemsTest(
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.PasswordVisible),
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf1_contextMenu_dynamicToggleToPassword_updatesData() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        var value by mutableStateOf(TextFieldValue(text = text, selection = TextRange(5, 9)))
        var visualTransformation by mutableStateOf<VisualTransformation>(VisualTransformation.None)
        val dataProvider = captureDataProvider {
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                visualTransformation = visualTransformation,
                modifier = Modifier.testTag(textFieldTag),
            )
        }
        val derivedData = derivedStateOf { dataProvider.data() }
        derivedData.value.assertItems(
            listOf(
                CutKey,
                CopyKey,
                PasteKey,
                SelectAllKey,
                TextContextMenuSeparator.key,
                ProcessTextKey(0),
            )
        )

        visualTransformation = PasswordVisualTransformation()
        rule.waitForIdle()

        derivedData.value.assertItems(listOf(PasteKey, SelectAllKey))
    }

    private fun runBtf1CorrectItemsTest(
        isPassword: Boolean = false,
        isReadOnly: Boolean = false,
        isEmptyClipboard: Boolean = false,
        keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
        selectionAmount: SelectionAmount = SelectionAmount.PARTIAL,
        expectedKeys: List<Any>,
    ) {
        check(!(isPassword && isReadOnly)) { "Can't be a password field and read-only." }

        var value by
            mutableStateOf(
                TextFieldValue(
                    text = text,
                    selection =
                        when (selectionAmount) {
                            SelectionAmount.NONE -> TextRange.Zero
                            SelectionAmount.PARTIAL -> TextRange(5, 9)
                            SelectionAmount.ALL -> TextRange(0, 14)
                        },
                )
            )

        val visualTransformation =
            if (isPassword) PasswordVisualTransformation() else VisualTransformation.None

        val isPasswordInput =
            isPassword ||
                keyboardOptions.keyboardType == KeyboardType.Password ||
                keyboardOptions.keyboardType == KeyboardType.PasswordVisible ||
                keyboardOptions.keyboardType == KeyboardType.NumberPassword
        val expectedSelection =
            when (selectionAmount) {
                SelectionAmount.NONE -> null
                SelectionAmount.PARTIAL -> TextRange(5, 9)
                SelectionAmount.ALL -> TextRange(0, 14)
            }.takeUnless { isPasswordInput }

        runCorrectItemsTest(isEmptyClipboard, expectedKeys, expectedSelection) {
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                readOnly = isReadOnly,
                modifier = Modifier.testTag(textFieldTag),
            )
        }
    }

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf2_contextMenu_emptyClipboard_noSelection_itemsMatch_beforeApi26() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf2_contextMenu_emptyClipboard_noSelection_itemsMatch_afterApi26() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey, AutofillKey),
        )

    @Test
    fun btf2_contextMenu_emptyClipboard_partialSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, SelectAllKey),
        )

    @Test
    fun btf2_contextMenu_emptyClipboard_fullSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CutKey, CopyKey),
        )

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf2_contextMenu_nonEmptyClipboard_noSelection_itemsMatch_beforeApi26() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf2_contextMenu_nonEmptyClipboard_noSelection_itemsMatch_afterApi26() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey, AutofillKey),
        )

    @Test
    fun btf2_contextMenu_nonEmptyClipboard_partialSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )

    @Test
    fun btf2_contextMenu_nonEmptyClipboard_fullSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey),
        )

    @Test
    @SdkSuppress(maxSdkVersion = 25)
    fun btf2_contextMenu_password_noSelection_itemsMatch_beforeApi26() =
        runBtf2CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 26)
    fun btf2_contextMenu_password_noSelection_itemsMatch_afterApi26() =
        runBtf2CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey, AutofillKey),
        )

    @Test
    fun btf2_contextMenu_password_partialSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )

    @Test
    fun btf2_contextMenu_password_fullSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(PasteKey),
        )

    @Test
    fun btf2_contextMenu_readOnly_noSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(SelectAllKey),
        )

    @Test
    fun btf2_contextMenu_readOnly_partialSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CopyKey, SelectAllKey),
        )

    @Test
    fun btf2_contextMenu_readOnly_fullSelection_itemsMatch() =
        runBtf2CorrectItemsTest(
            isReadOnly = true,
            isEmptyClipboard = true,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CopyKey),
        )

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun btf2_contextMenu_lookUpAvailable_noSelection_itemsMatch_afterApi37() {
        lookUpRule.isLookUpAvailable = true
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.NONE,
            expectedKeys = listOf(PasteKey, SelectAllKey, AutofillKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun btf2_contextMenu_lookUpAvailable_partialSelection_itemsMatch_afterApi37() {
        lookUpRule.isLookUpAvailable = true
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, LookUpKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun btf2_contextMenu_lookUpAvailable_fullSelection_itemsMatch_afterApi37() {
        lookUpRule.isLookUpAvailable = true
        runBtf2CorrectItemsTest(
            isEmptyClipboard = false,
            selectionAmount = SelectionAmount.ALL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, LookUpKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun btf2_contextMenu_lookUpAvailable_password_partialSelection_itemsMatch_afterApi37() {
        lookUpRule.isLookUpAvailable = true
        runBtf2CorrectItemsTest(
            isPassword = true,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 37)
    fun btf2_contextMenu_lookUpAvailable_passwordKeyboard_itemsMatch_afterApi37() {
        lookUpRule.isLookUpAvailable = true
        runBtf2CorrectItemsTest(
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf2_contextMenu_processText_secureTextField_visible_omitted() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        runBtf2CorrectItemsTest(
            isPassword = true,
            textObfuscationMode = TextObfuscationMode.Visible,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf2_contextMenu_processText_passwordKeyboard_omitted() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        runBtf2CorrectItemsTest(
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.PasswordVisible),
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf2_contextMenu_processText_inputTransformationPasswordKeyboard_omitted() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        val passwordInputTransformation =
            object : InputTransformation {
                override val keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)

                override fun TextFieldBuffer.transformInput() {}
            }
        runBtf2CorrectItemsTest(
            inputTransformation = passwordInputTransformation,
            selectionAmount = SelectionAmount.PARTIAL,
            expectedKeys = listOf(CutKey, CopyKey, PasteKey, SelectAllKey),
        )
    }

    @Test
    @SdkSuppress(minSdkVersion = 23)
    fun btf2_contextMenu_dynamicToggleKeyboardTypeToPassword_updatesData() {
        processTextRule.itemLabels = listOf(ContextMenuItemLabels.PROCESS_TEXT_1)
        val state = TextFieldState(initialText = text, initialSelection = TextRange(5, 9))
        var keyboardType by mutableStateOf(KeyboardType.Text)
        val dataProvider = captureDataProvider {
            BasicTextField(
                state = state,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.testTag(textFieldTag),
            )
        }
        val derivedData = derivedStateOf { dataProvider.data() }
        derivedData.value.assertItems(
            listOf(
                CutKey,
                CopyKey,
                PasteKey,
                SelectAllKey,
                TextContextMenuSeparator.key,
                ProcessTextKey(0),
            )
        )

        keyboardType = KeyboardType.Password
        rule.waitForIdle()

        derivedData.value.assertItems(listOf(CutKey, CopyKey, PasteKey, SelectAllKey))
    }

    private enum class SelectionAmount {
        NONE,
        PARTIAL,
        ALL,
    }

    private fun runBtf2CorrectItemsTest(
        isPassword: Boolean = false,
        textObfuscationMode: TextObfuscationMode = TextObfuscationMode.RevealLastTyped,
        keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
        inputTransformation: InputTransformation? = null,
        isReadOnly: Boolean = false,
        isEmptyClipboard: Boolean = false,
        selectionAmount: SelectionAmount = SelectionAmount.PARTIAL,
        expectedKeys: List<Any>,
    ) {
        check(!(isPassword && isReadOnly)) { "Can't be a password field and read-only." }
        val state =
            TextFieldState(
                initialText = text,
                initialSelection =
                    when (selectionAmount) {
                        SelectionAmount.NONE -> TextRange.Zero
                        SelectionAmount.PARTIAL -> TextRange(5, 9)
                        SelectionAmount.ALL -> TextRange(0, 14)
                    },
            )

        val isPasswordInput =
            isPassword ||
                keyboardOptions.keyboardType == KeyboardType.Password ||
                keyboardOptions.keyboardType == KeyboardType.PasswordVisible ||
                keyboardOptions.keyboardType == KeyboardType.NumberPassword ||
                inputTransformation?.keyboardOptions?.keyboardType == KeyboardType.Password ||
                inputTransformation?.keyboardOptions?.keyboardType ==
                    KeyboardType.PasswordVisible ||
                inputTransformation?.keyboardOptions?.keyboardType == KeyboardType.NumberPassword
        val expectedSelection =
            when (selectionAmount) {
                SelectionAmount.NONE -> null
                SelectionAmount.PARTIAL -> TextRange(5, 9)
                SelectionAmount.ALL -> TextRange(0, 14)
            }.takeUnless { isPasswordInput }

        runCorrectItemsTest(isEmptyClipboard, expectedKeys, expectedSelection) {
            if (isPassword) {
                BasicSecureTextField(
                    state = state,
                    textObfuscationMode = textObfuscationMode,
                    modifier = Modifier.testTag(textFieldTag),
                )
            } else {
                BasicTextField(
                    state = state,
                    keyboardOptions = keyboardOptions,
                    inputTransformation = inputTransformation,
                    readOnly = isReadOnly,
                    modifier = Modifier.testTag(textFieldTag),
                )
            }
        }
    }

    private fun runCorrectItemsTest(
        isEmptyClipboard: Boolean = false,
        expectedKeys: List<Any>,
        expectedSelection: TextRange? = null,
        content: @Composable () -> Unit,
    ) {
        val data = captureDataProvider(isEmptyClipboard, content).data()
        data.assertItems(expectedKeys)
        if (expectedSelection == null) {
            assertThat(data.textSelectionData).isNull()
        } else {
            assertThat(data.textSelectionData).isNotNull()
            assertThat(data.textSelectionData!!.text.toString()).isEqualTo(text)
            assertThat(data.textSelectionData!!.selection).isEqualTo(expectedSelection)
        }
    }

    private fun captureDataProvider(
        isEmptyClipboard: Boolean = false,
        content: @Composable () -> Unit,
    ): TextContextMenuDataProvider {
        val clipboard = FakeClipboard()

        var dataProvider: TextContextMenuDataProvider? = null
        val fakeProvider = FakeTextContextMenuProvider { dataProvider = it }

        lateinit var coroutineScope: CoroutineScope
        rule.setTextFieldTestContent {
            coroutineScope = rememberCoroutineScope()
            CompositionLocalProvider(
                LocalClipboard provides clipboard,
                LocalTextContextMenuDropdownProvider provides fakeProvider,
                content = content,
            )
        }

        val clipEntry =
            AnnotatedString("Clipboard Text").takeUnless { isEmptyClipboard }?.toClipEntry()

        val clipEntryJob =
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                clipboard.setClipEntry(clipEntry)
            }

        rule.waitUntil("waiting for clip entry to be set") { clipEntryJob.isCompleted }

        rule.onNodeWithTag(textFieldTag).performMouseInput { rightClick(center) }
        rule.waitUntil("waiting for context menu data provider") { dataProvider != null }

        return dataProvider!!
    }
}
