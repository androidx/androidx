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
package androidx.compose.ui.test

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.util.fastAny

/** Checks that a view has both focus (at the topmost layer) and window focus. */
internal actual val SemanticsNode.hasFocusAndWindowFocus: Boolean
    get() {
        val windowFocused = view.hasWindowFocus()
        val topLevelOfComposeHasFocus = view.hasFocus()
        return windowFocused && topLevelOfComposeHasFocus
    }

internal actual fun TestContext.waitForWindowFocus(roots: List<SemanticsNode>): Boolean =
    testOwner.runOnUiThread {
        roots.fastAny { it.view.isAttachedToWindow && it.view.hasFocus() }
    } && pollOnUiThread { roots.fastAny { it.hasFocusAndWindowFocus } }

internal actual val SemanticsNode.rootHasFocus: Boolean
    get() = view.hasFocus()

@OptIn(ExperimentalTestApi::class)
internal actual val isKeyEventBatchingEnabled: Boolean
    get() = AndroidComposeUiTestFlags.isKeyEventBatchingEnabled
