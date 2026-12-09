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

package androidx.compose.foundation.text.input.internal.selection

import android.content.Context
import android.os.Build
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.TextContextMenuItems
import androidx.compose.foundation.text.TextContextMenuItems.Autofill
import androidx.compose.foundation.text.TextContextMenuItems.Copy
import androidx.compose.foundation.text.TextContextMenuItems.Cut
import androidx.compose.foundation.text.TextContextMenuItems.LookUp
import androidx.compose.foundation.text.TextContextMenuItems.Paste
import androidx.compose.foundation.text.TextContextMenuItems.SelectAll
import androidx.compose.foundation.text.TextDragObserver
import androidx.compose.foundation.text.canShowLookUp
import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.foundation.text.contextmenu.modifier.addTextContextMenuComponentsWithContext
import androidx.compose.foundation.text.input.getSelectedText
import androidx.compose.foundation.text.selection.MouseSelectionObserver
import androidx.compose.foundation.text.selection.addPlatformTextContextMenuItems
import androidx.compose.foundation.text.startLookUpActivity
import androidx.compose.foundation.text.textItem
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.nativeClipboardManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// TODO(halilibo): Add a new TextToolbar option "paste as plain text".
internal actual fun Modifier.addBasicTextFieldTextContextMenuComponents(
    state: TextFieldSelectionState,
    coroutineScope: CoroutineScope,
    isPassword: State<Boolean>,
): Modifier = addTextContextMenuComponentsWithContext { context ->
    val isPasswordInput = isPassword.value || state.isPassword
    fun TextContextMenuBuilderScope.textFieldItem(
        item: TextContextMenuItems,
        enabled: Boolean,
        desiredState: TextToolbarState = TextToolbarState.None,
        closePredicate: (() -> Boolean)? = null,
        onClick: () -> Unit,
    ) {
        textItem(context.resources, item, enabled) {
            onClick()
            if (closePredicate?.invoke() ?: true) close()
            state.updateTextToolbarState(desiredState)
        }
    }

    fun TextContextMenuBuilderScope.textFieldSuspendItem(
        item: TextContextMenuItems,
        enabled: Boolean,
        onClick: suspend () -> Unit,
    ) {
        textFieldItem(item, enabled) {
            coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { onClick() }
        }
    }

    val visualText = state.textFieldState.visualText.takeIf { !isPasswordInput }
    addPlatformTextContextMenuItems(
        context = context,
        editable = state.editable,
        text = visualText?.text,
        selection = visualText?.selection,
        platformSelectionBehaviors = state.platformSelectionBehaviors,
    ) {
        with(state) {
            separator()
            textFieldSuspendItem(Cut, enabled = canShowCutMenuItem()) { cut() }
            textFieldSuspendItem(Copy, enabled = canShowCopyMenuItem()) {
                copy(cancelSelection = textToolbarShown)
            }
            textFieldSuspendItem(Paste, enabled = canShowPasteMenuItem()) { paste() }
            if (Build.VERSION.SDK_INT >= 37 && !isPasswordInput) {
                textFieldItem(LookUp, enabled = canShowLookUpMenuItem(context)) {
                    lookUp(context)
                }
            }
            textFieldItem(
                item = SelectAll,
                enabled = canShowSelectAllMenuItem(),
                desiredState = TextToolbarState.Selection,
                closePredicate = { !textToolbarShown },
            ) {
                selectAll()
            }
            if (Build.VERSION.SDK_INT >= 26) {
                textFieldItem(Autofill, enabled = canShowAutofillMenuItem()) { autofill() }
            }
            separator()
        }
    }
}

/** Runs platform-specific text tap gestures logic. */
internal actual suspend fun TextFieldSelectionState.detectTextFieldTapGestures(
    pointerInputScope: PointerInputScope,
    interactionSource: MutableInteractionSource?,
    requestFocus: () -> Unit,
    showKeyboard: () -> Unit,
) =
    defaultDetectTextFieldTapGestures(
        pointerInputScope,
        interactionSource,
        requestFocus,
        showKeyboard,
    )

/** Runs platform-specific text selection gestures logic. */
internal actual suspend fun TextFieldSelectionState.textFieldSelectionGestures(
    pointerInputScope: PointerInputScope,
    mouseSelectionObserver: MouseSelectionObserver,
    textDragObserver: TextDragObserver,
) = pointerInputScope.defaultTextFieldSelectionGestures(mouseSelectionObserver, textDragObserver)

internal actual class ClipboardPasteState actual constructor(private val clipboard: Clipboard) {
    private var _hasClip: Boolean = false
    private var _hasText: Boolean = false

    actual val hasText: Boolean
        get() = _hasText

    actual val hasClip: Boolean
        get() = _hasClip

    actual suspend fun update() {
        // On Android, we don't need to read `clipEntry` to evaluate `canPaste`.
        // Reading `clipEntry` directly can trigger a "App pasted from Clipboard" system warning.
        _hasClip = clipboard.nativeClipboardManager.hasPrimaryClip()
        _hasText =
            if (_hasClip) {
                val clipDescription = clipboard.nativeClipboardManager.primaryClipDescription
                clipDescription?.hasMimeType("text/*") == true
            } else {
                false
            }
    }
}

internal fun TextFieldSelectionState.canShowLookUpMenuItem(context: Context): Boolean {
    if (!isCopyAllowed()) return false

    val selectedText = textFieldState.visualText.getSelectedText().toString()
    return canShowLookUp(context, selectedText)
}

internal fun TextFieldSelectionState.lookUp(context: Context) {
    if (!isCopyAllowed()) return

    val selectedText = textFieldState.visualText.getSelectedText().toString()
    startLookUpActivity(context, selectedText)
}
