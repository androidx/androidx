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

package androidx.compose.ui.node

import androidx.compose.ui.platform.ComposeUiHost
import androidx.compose.ui.platform.ExperimentalComposeUiHostApi
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsInfo
import androidx.compose.ui.semantics.SemanticsListener

/**
 * Android-specific [Owner] exposing the [ComposeUiHost] that connects the Compose hierarchy to the
 * Android [android.view.View] system, with default implementations forwarding owner and semantics
 * notifications to [composeUiHost].
 */
@OptIn(ExperimentalComposeUiHostApi::class)
internal interface AndroidOwner : Owner, SemanticsListener {
    val composeUiHost: ComposeUiHost

    override fun onSemanticsChanged(
        semanticsInfo: SemanticsInfo,
        previousSemanticsConfiguration: SemanticsConfiguration?,
    ) {
        composeUiHost.onSemanticsChanged(
            node = semanticsInfo,
            previousConfig = previousSemanticsConfiguration,
        )
    }

    override fun onSemanticsChange() {
        // Hosts are notified per node through ComposeUiHost (onSemanticsChanged,
        // onNodeDeactivated, onNodeReused).
    }

    override fun onLayoutChange(layoutNode: LayoutNode) {
        composeUiHost.onLayoutChanged(layoutNode)
    }

    override fun onPostAttach(node: LayoutNode) {
        composeUiHost.onNodeAttached(node)
    }

    override fun onPostLayoutNodeReused(layoutNode: LayoutNode, oldSemanticsId: Int) {
        composeUiHost.onNodeReused(layoutNode, oldSemanticsId)
    }

    override fun invalidateRootLayer() {
        composeUiHost.invalidateDraw()
    }
}
