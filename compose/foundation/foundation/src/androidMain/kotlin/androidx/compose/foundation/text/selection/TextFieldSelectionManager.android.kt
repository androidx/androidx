/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.compose.foundation.text.selection

import android.os.Build
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MagnifierNode
import androidx.compose.foundation.PlatformMagnifierFactory
import androidx.compose.foundation.internal.ClipboardUtils
import androidx.compose.foundation.isPlatformMagnifierSupported
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.text.TextContextMenuItems
import androidx.compose.foundation.text.TextContextMenuItems.Autofill
import androidx.compose.foundation.text.TextContextMenuItems.Copy
import androidx.compose.foundation.text.TextContextMenuItems.Cut
import androidx.compose.foundation.text.TextContextMenuItems.Paste
import androidx.compose.foundation.text.TextContextMenuItems.SelectAll
import androidx.compose.foundation.text.contextmenu.builder.TextContextMenuBuilderScope
import androidx.compose.foundation.text.contextmenu.modifier.addTextContextMenuComponentsWithContext
import androidx.compose.foundation.text.textItem
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
internal actual fun Modifier.textFieldMagnifier(manager: TextFieldSelectionManager): Modifier {
    // Avoid tracking animation state on older Android versions that don't support magnifiers.
    if (!isPlatformMagnifierSupported()) {
        return this
    }

    if (ComposeFoundationFlags.isNewTextFieldModifierImplementationEnabled) {
        return animatedSelectionMagnifier(
            magnifierCenter = { magnifierSize ->
                calculateSelectionMagnifierCenterAndroid(manager, magnifierSize)
            },
            platformMagnifier = { center, onSizeChanged ->
                MagnifierNode(
                    sourceCenter = { center() },
                    onSizeChanged = { size ->
                        onSizeChanged(
                            with(requireDensity()) {
                                IntSize(size.width.roundToPx(), size.height.roundToPx())
                            }
                        )
                    },
                    useTextDefault = true,
                    platformMagnifierFactory = PlatformMagnifierFactory.getForCurrentPlatform(),
                )
            },
        )
    } else {
        return composed {
            val density = LocalDensity.current
            var magnifierSize by remember { mutableStateOf(IntSize.Zero) }
            animatedSelectionMagnifierLegacy(
                magnifierCenter = {
                    calculateSelectionMagnifierCenterAndroid(manager, magnifierSize)
                },
                platformMagnifier = { center ->
                    Modifier.magnifier(
                        sourceCenter = { center() },
                        onSizeChanged = { size ->
                            magnifierSize =
                                with(density) {
                                    IntSize(size.width.roundToPx(), size.height.roundToPx())
                                }
                        },
                        useTextDefault = true,
                        platformMagnifierFactory = PlatformMagnifierFactory.getForCurrentPlatform(),
                    )
                },
            )
        }
    }
}

internal actual fun Modifier.addBasicTextFieldTextContextMenuComponents(
    manager: TextFieldSelectionManager,
    coroutineScope: CoroutineScope,
    isPassword: State<Boolean>,
): Modifier = addTextContextMenuComponentsWithContext { context ->
    fun TextContextMenuBuilderScope.textFieldItem(
        item: TextContextMenuItems,
        enabled: Boolean,
        closePredicate: (() -> Boolean)? = null,
        onClick: () -> Unit,
    ) {
        textItem(context.resources, item, enabled) {
            onClick()
            if (closePredicate?.invoke() ?: true) close()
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

    val isPasswordInput = isPassword.value || manager.isPassword
    addPlatformTextContextMenuItems(
        context = context,
        editable = manager.editable,
        text = manager.transformedText?.text?.takeIf { !isPasswordInput },
        selection =
            manager.latestSelection
                ?.takeIf { !isPasswordInput }
                ?.let {
                    val offsetMapping = manager.offsetMapping
                    TextRange(
                        offsetMapping.originalToTransformed(it.start),
                        offsetMapping.originalToTransformed(it.end),
                    )
                },
        platformSelectionBehaviors = manager.platformSelectionBehaviors,
    ) {
        with(manager) {
            separator()
            textFieldSuspendItem(Cut, enabled = canShowCutMenuItem()) { cut() }
            textFieldSuspendItem(Copy, enabled = canShowCopyMenuItem()) {
                copy(cancelSelection = textToolbarShown)
            }
            textFieldSuspendItem(Paste, enabled = canShowPasteMenuItem()) { paste() }
            textFieldItem(
                SelectAll,
                enabled = canShowSelectAllMenuItem(),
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

internal actual suspend fun TextFieldSelectionManager.hasAvailableTextToPaste(): Boolean =
    this.clipboard?.let { ClipboardUtils.hasText(it) } ?: false

internal actual fun TextFieldSelectionManager.isSelectionHandleInVisibleBound(
    isStartHandle: Boolean
): Boolean = isSelectionHandleInVisibleBoundDefault(isStartHandle)
