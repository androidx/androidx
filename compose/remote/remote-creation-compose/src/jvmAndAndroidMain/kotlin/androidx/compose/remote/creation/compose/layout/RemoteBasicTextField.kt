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

import androidx.annotation.IntRange
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.state.MutableRemoteString
import androidx.compose.remote.creation.compose.state.RemoteString
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.document.RemoteStringId
import androidx.compose.runtime.Composable

/**
 * A text field that edits a [MutableRemoteString]: the remote equivalent of
 * [androidx.compose.foundation.text.BasicTextField].
 *
 * The field is a [RemoteTextInputLayout] whose content is a [RemoteText] displaying [value]. On a
 * player with text input support, tapping the field opens the platform editor over it; edits are
 * written back into [value], so every binding on that string (other texts, expressions, actions)
 * updates. On a player without text input support the field simply renders its text.
 *
 * Styling (background, border, padding, size) is done with [modifier], like any other component;
 * the text itself is styled with [textStyle]. To decorate the field (label, icon, error text) pass
 * a [decorator], which receives the inner text field to place inside its decoration, as with
 * Compose's `BasicTextField`; [RemoteTextInputLayout] is the lower level building block.
 *
 * [enabled] and [readOnly] are resolved when the document is created: a disabled or read-only field
 * is emitted as plain text (no editor opens on tap). They are not yet remote state, so they cannot
 * change on the player.
 *
 * A numeric field with a digits-only filter and a length limit:
 *
 * A field decorated with a label and an outline:
 *
 * @param value the edited string. It must be a plain mutable string (for instance from
 *   [androidx.compose.remote.creation.compose.state.rememberNamedRemoteString]), not a derived one.
 * @param modifier [RemoteModifier] applied to the field
 * @param textStyle style of the text, shared by the displayed text and the editor
 * @param enabled when false the field is not editable (emitted as plain text)
 * @param readOnly when true the text is shown but cannot be edited (emitted as plain text)
 * @param keyboardOptions keyboard type, IME action, capitalization and auto-correction of the
 *   editor; same semantics as Compose's `KeyboardOptions`
 * @param singleLine when true the field is a single line and the IME action key replaces the
 *   newline key
 * @param maxLines maximum number of lines displayed; 1 when [singleLine] is true
 * @param maxLength maximum number of characters accepted by the editor, [Int.MAX_VALUE] for
 *   unlimited
 * @param inputFilter characters accepted by the editor; others are dropped while typing
 * @param commitOnEveryKeystroke when true (default) [value] is updated on every keystroke, so the
 *   rest of the document reacts live; when false it is only updated on the IME action or when the
 *   editor loses focus
 * @param hint placeholder shown by the editor while the text is empty
 * @param contentType what the string holds (name, email, password...), for autofill and keyboard
 *   suggestions; the remote equivalent of [androidx.compose.ui.autofill.ContentType]
 * @param decorator decoration composed around the text (label, icon, border...); it must call the
 *   `innerTextField` it receives exactly once. `null` places the text directly in the field.
 */
@Composable
@RemoteComposable
internal fun RemoteBasicTextField(
    value: MutableRemoteString,
    modifier: RemoteModifier = RemoteModifier,
    textStyle: RemoteTextStyle = RemoteTextStyle.Default,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    keyboardOptions: RemoteKeyboardOptions = RemoteKeyboardOptions.Default,
    singleLine: Boolean = false,
    @IntRange(from = 1) maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    @IntRange(from = 1) maxLength: Int = Int.MAX_VALUE,
    inputFilter: RemoteInputFilter = RemoteInputFilter.None,
    commitOnEveryKeystroke: Boolean = true,
    hint: RemoteString? = null,
    contentType: RemoteContentType = RemoteContentType.None,
    decorator: RemoteTextFieldDecorator? = null,
) {
    val innerTextField: @RemoteComposable @Composable () -> Unit = {
        RemoteText(
            text = value,
            modifier = RemoteModifier.fillMaxWidth(),
            maxLines = if (singleLine) 1 else maxLines,
            style = textStyle,
        )
    }
    val decorated: @RemoteComposable @Composable () -> Unit =
        if (decorator == null) innerTextField else ({ decorator.Decoration(innerTextField) })
    if (!enabled || readOnly) {
        // Not editable: the same content, without the input layout, so no editor opens on tap.
        RemoteBox(modifier = modifier) { decorated() }
        return
    }
    RemoteTextInputLayout(
        value = value,
        modifier = modifier,
        keyboardOptions = keyboardOptions,
        singleLine = singleLine,
        maxLength = maxLength,
        inputFilter = inputFilter,
        commitOnEveryKeystroke = commitOnEveryKeystroke,
        hint = hint,
        contentType = contentType,
        content = decorated,
    )
}

/**
 * Decoration composed around the text of a [RemoteBasicTextField]: the remote equivalent of
 * Compose's `TextFieldDecorator`. [Decoration] receives the inner text field and must call it
 * exactly once, wherever the decoration wants the text (and the editor) to appear.
 */
internal fun interface RemoteTextFieldDecorator {
    /** Composes the decoration around [innerTextField]. */
    @Suppress("ComposableLambdaParameterNaming")
    @RemoteComposable
    @Composable
    fun Decoration(innerTextField: @RemoteComposable @Composable () -> Unit)
}

/**
 * A layout whose [content] displays [value], which the user can edit: the remote equivalent of
 * [androidx.compose.foundation.text.BasicTextField]'s outer node, with the content playing the role
 * of its decorator. On a player with text input support, tapping the layout opens the platform
 * editor over the [RemoteText] bound to [value] found in the content (or over the whole layout when
 * there is none), styled like that text; edits are written back into [value], so every binding on
 * that string updates. See [RemoteBasicTextField] for the common, undecorated case.
 *
 * @param value the edited string. It must be a plain mutable string, not a derived one.
 * @param modifier [RemoteModifier] applied to the layout
 * @param keyboardOptions keyboard type, IME action, capitalization and auto-correction of the
 *   editor; same semantics as Compose's `KeyboardOptions`
 * @param singleLine when true the editor is a single line and the IME action key replaces the
 *   newline key
 * @param maxLength maximum number of characters accepted by the editor, [Int.MAX_VALUE] for
 *   unlimited
 * @param inputFilter characters accepted by the editor; others are dropped while typing
 * @param commitOnEveryKeystroke when true (default) [value] is updated on every keystroke; when
 *   false it is only updated on the IME action or when the editor loses focus
 * @param hint placeholder shown while the text is empty
 * @param contentType what the string holds, for autofill and keyboard suggestions
 * @param content the content of the layout, typically including a [RemoteText] bound to [value]
 */
@Composable
@RemoteComposable
internal fun RemoteTextInputLayout(
    value: MutableRemoteString,
    modifier: RemoteModifier = RemoteModifier,
    keyboardOptions: RemoteKeyboardOptions = RemoteKeyboardOptions.Default,
    singleLine: Boolean = false,
    @IntRange(from = 1) maxLength: Int = Int.MAX_VALUE,
    inputFilter: RemoteInputFilter = RemoteInputFilter.None,
    commitOnEveryKeystroke: Boolean = true,
    hint: RemoteString? = null,
    contentType: RemoteContentType = RemoteContentType.None,
    content: @RemoteComposable @Composable () -> Unit,
) {
    var inputFlags = keyboardOptions.capitalization.flag
    if (singleLine) inputFlags = inputFlags or TextInputLayout.FLAG_SINGLE_LINE
    if (!commitOnEveryKeystroke) inputFlags = inputFlags or TextInputLayout.FLAG_COMMIT_ON_DONE
    if (keyboardOptions.isAutoCorrectEnabled) {
        inputFlags = inputFlags or TextInputLayout.FLAG_AUTO_CORRECT
    }
    val resolvedFlags = inputFlags
    RemoteLayoutNode(
        factory = ::RemoteTextInputLayoutNode,
        update = {
            set(modifier) { this.modifier = it }
            set(value) { this.value = it }
            set(keyboardOptions.keyboardType.value) { this.keyboardType = it }
            set(keyboardOptions.imeAction.value) { this.imeAction = it }
            set(resolvedFlags) { this.inputFlags = it }
            set(if (maxLength == Int.MAX_VALUE) 0 else maxLength) { this.maxLength = it }
            set(inputFilter.value) { this.filter = it }
            set(hint) { this.hint = it }
            set(contentType.value) { this.contentType = it }
        },
        content = content,
    )
}

internal class RemoteTextInputLayoutNode : RemoteLayoutNode() {
    lateinit var value: MutableRemoteString
    var keyboardType: Int = TextInputLayout.KEYBOARD_UNSPECIFIED
    var imeAction: Int = TextInputLayout.IME_ACTION_NONE
    var inputFlags: Int = 0
    var maxLength: Int = 0
    var filter: Int = TextInputLayout.FILTER_NONE
    var hint: RemoteString? = null
    var contentType: Int = TextInputLayout.CONTENT_TYPE_NONE

    override fun record(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val scope = overriddenScope(remoteCanvas)
        val writeModifiers = scope.prepareModifiers(modifier)
        creationState.document.startTextInputLayout(
            RemoteStringId(creationState.getId(value)),
            keyboardType,
            imeAction,
            inputFlags,
            maxLength,
            filter,
            hint?.let { RemoteStringId(creationState.getId(it)) },
            contentType,
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }
        recordChildren(creationState, remoteCanvas)
        creationState.document.endTextInputLayout()
    }
}
