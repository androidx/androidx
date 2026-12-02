/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.foundation.text.contextmenu.test

import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.contextmenu.modifier.ToolbarRequester

internal class FakeToolbarRequester : ToolbarRequester() {
    var shown = false
    var showCount = 0
    var hideCount = 0

    override fun show() {
        showCount++
        shown = true
    }

    override fun hide() {
        hideCount++
        shown = false
    }
}

/**
 * Runs [block] with [ComposeFoundationFlags.isNewContextMenuEnabled] set to `false` and restores
 * its previous value afterwards.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun withNewContextMenuDisabled(block: () -> Unit) {
    val previous = ComposeFoundationFlags.isNewContextMenuEnabled
    ComposeFoundationFlags.isNewContextMenuEnabled = false
    try {
        block()
    } finally {
        ComposeFoundationFlags.isNewContextMenuEnabled = previous
    }
}
