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

package androidx.compose.remote.creation.compose.layout

import android.content.Context
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteBasicTextFieldTest {

    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    // LAYOUT_TEXT_INPUT is in the AndroidX experimental profile.
    private val profile =
        Profile(
            CoreDocument.DOCUMENT_API_LEVEL,
            RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
            AndroidxRcPlatformServices(),
        ) { creationDisplayInfo, profile, callback ->
            RemoteComposeWriterAndroid(creationDisplayInfo, null, profile, callback)
        }

    @Test
    fun defaults_emitATextInputLayoutWrappingTheText() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = profile) {
                val name = remember { MutableRemoteString("initial") }
                RemoteBasicTextField(value = name, modifier = RemoteModifier.fillMaxWidth())
            }

        val op = doc.findTextInputLayout()
        val text = checkNotNull(op.textComponent) { "No text bound to the edited string" }
        assertThat(text.textId).isEqualTo(op.textId)
        assertThat(text.maxLines).isEqualTo(Int.MAX_VALUE)
        assertThat(op.keyboardType).isEqualTo(TextInputLayout.KEYBOARD_UNSPECIFIED)
        assertThat(op.imeAction).isEqualTo(TextInputLayout.IME_ACTION_DEFAULT)
        assertThat(op.inputFlags).isEqualTo(0)
        assertThat(op.maxLength).isEqualTo(0)
        assertThat(op.filter).isEqualTo(TextInputLayout.FILTER_NONE)
        assertThat(op.hintId).isEqualTo(0)
        assertThat(op.contentType).isEqualTo(TextInputLayout.CONTENT_TYPE_NONE)
    }

    @Test
    fun options_areMappedToTheOperation() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = profile) {
                val age = remember { MutableRemoteString("") }
                RemoteBasicTextField(
                    value = age,
                    keyboardOptions =
                        RemoteKeyboardOptions(
                            capitalization = RemoteKeyboardCapitalization.Words,
                            isAutoCorrectEnabled = true,
                            keyboardType = RemoteKeyboardType.Number,
                            imeAction = RemoteImeAction.Next,
                        ),
                    singleLine = true,
                    maxLength = 3,
                    inputFilter = RemoteInputFilter.Digits,
                    commitOnEveryKeystroke = false,
                    hint = "Age".rs,
                    contentType = RemoteContentType.PhoneNumber,
                )
            }

        val op = doc.findTextInputLayout()
        assertThat(checkNotNull(op.textComponent).maxLines).isEqualTo(1)
        assertThat(op.keyboardType).isEqualTo(TextInputLayout.KEYBOARD_NUMBER)
        assertThat(op.imeAction).isEqualTo(TextInputLayout.IME_ACTION_NEXT)
        assertThat(op.hasInputFlag(TextInputLayout.FLAG_SINGLE_LINE)).isTrue()
        assertThat(op.hasInputFlag(TextInputLayout.FLAG_COMMIT_ON_DONE)).isTrue()
        assertThat(op.hasInputFlag(TextInputLayout.FLAG_AUTO_CORRECT)).isTrue()
        assertThat(op.hasInputFlag(TextInputLayout.FLAG_CAPITALIZE_WORDS)).isTrue()
        assertThat(op.hasInputFlag(TextInputLayout.FLAG_CAPITALIZE_CHARACTERS)).isFalse()
        assertThat(op.maxLength).isEqualTo(3)
        assertThat(op.filter).isEqualTo(TextInputLayout.FILTER_DIGITS)
        assertThat(op.hintId).isNotEqualTo(0)
        assertThat(op.contentType).isEqualTo(TextInputLayout.CONTENT_TYPE_PHONE_NUMBER)
    }

    @Test
    fun decorator_wrapsTheTextInsideTheInputLayout() = runTest {
        val doc =
            captureRule.captureDocument(context, profile = profile) {
                val name = remember { MutableRemoteString("") }
                RemoteBasicTextField(
                    value = name,
                    decorator = { innerTextField ->
                        RemoteColumn {
                            RemoteText("Name".rs)
                            innerTextField()
                        }
                    },
                )
            }

        val op = doc.findTextInputLayout()
        // The bound text is nested in the decoration, and still found by the layout.
        val text = checkNotNull(op.textComponent) { "No text bound to the edited string" }
        assertThat(text.textId).isEqualTo(op.textId)
        assertThat(text.parent).isNotSameInstanceAs(op)
    }

    @Test
    fun disabledOrReadOnly_emitPlainTextWithoutAnInputLayout() = runTest {
        for (editable in listOf(false to false, true to true)) {
            val (enabled, readOnly) = editable
            val doc =
                captureRule.captureDocument(context, profile = profile) {
                    val name = remember { MutableRemoteString("fixed") }
                    RemoteBasicTextField(value = name, enabled = enabled, readOnly = readOnly)
                }
            assertThat(doc.findTextInputLayoutOrNull()).isNull()
            assertThat(doc.countTextComponents()).isEqualTo(1)
        }
    }

    /** Returns the text input layout of the document, inflated so its content is reachable. */
    private fun CoreDocument.findTextInputLayout(): TextInputLayout =
        checkNotNull(findTextInputLayoutOrNull()) { "No text input layout found" }

    private fun CoreDocument.findTextInputLayoutOrNull(): TextInputLayout? {
        var found: TextInputLayout? = null
        fun visit(ops: List<Operation>) {
            for (op in ops) {
                if (op is TextInputLayout) found = op
                if (op is Container) visit(op.list)
            }
        }
        visit(operations)
        return found
    }

    private fun CoreDocument.countTextComponents(): Int {
        var n = 0
        fun visit(ops: List<Operation>) {
            for (op in ops) {
                if (op is CoreText) n++
                if (op is Container) visit(op.list)
            }
        }
        visit(operations)
        return n
    }
}
