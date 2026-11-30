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

package androidx.compose.remote.creation.compose.layout

import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable

/** Receiver scope used by [RemoteBox] for its content. */
@RemoteLayoutScopeMarker @Immutable public sealed interface RemoteBoxScope

internal object RemoteBoxScopeInstance : RemoteBoxScope

internal class RemoteBoxNode : RemoteLayoutNode() {
    var horizontalAlignment: RemoteAlignment.Horizontal = RemoteAlignment.Start
    var verticalAlignment: RemoteAlignment.Vertical = RemoteAlignment.Top

    override fun render(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val scope = overriddenScope(remoteCanvas)
        val writeModifiers = scope.prepareModifiers(modifier)
        creationState.document.startBox(
            horizontalAlignment.toRemote(layoutDirection),
            verticalAlignment.toRemote(),
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }
        renderChildren(creationState, remoteCanvas)
        creationState.document.endBox()
    }
}

/**
 * A layout composable that positions its children relative to its own edges.
 *
 * `RemoteBox` allows you to wrap multiple children and position them using [contentAlignment]. In
 * Remote Compose, this layout is recorded as a Box command.
 *
 * Example of centering overlapping children inside a `RemoteBox`:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteBoxSample
 * @param modifier modifier to be applied to this box. Defaults to [RemoteModifier].
 * @param contentAlignment The [RemoteAlignment] inside the box.
 * @param content content of the box, which has access to [RemoteBoxScope]
 */
@RemoteComposable
@Composable
public fun RemoteBox(
    modifier: RemoteModifier = RemoteModifier,
    contentAlignment: RemoteAlignment = RemoteAlignment.TopStart,
    content: @RemoteComposable @Composable RemoteBoxScope.() -> Unit,
) {
    RemoteLayoutNode(
        factory = ::RemoteBoxNode,
        update = {
            set(modifier) { nodeModifier -> this.modifier = nodeModifier }
            set(contentAlignment.horizontal) { nodeHorizontalAlignment ->
                this.horizontalAlignment = nodeHorizontalAlignment
            }
            set(contentAlignment.vertical) { nodeVerticalAlignment ->
                this.verticalAlignment = nodeVerticalAlignment
            }
        },
        content = { RemoteBoxScopeInstance.content() },
    )
}

/**
 * A version of `RemoteBox` with no content, often used as a spacer or a background placeholder.
 *
 * @param modifier modifier to be applied to this box. Defaults to [RemoteModifier].
 */
@RemoteComposable
@Composable
public fun RemoteBox(modifier: RemoteModifier = RemoteModifier) {
    RemoteComposeNode(
        factory = ::RemoteBoxNode,
        update = { set(modifier) { nodeModifier -> this.modifier = nodeModifier } },
    )
}
