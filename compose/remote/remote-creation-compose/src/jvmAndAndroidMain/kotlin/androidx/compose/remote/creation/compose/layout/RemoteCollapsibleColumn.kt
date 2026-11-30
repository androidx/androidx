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

import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.modifier.CollapsiblePriorityModifier
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.document.mvf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable

/** Scope for the children of [RemoteCollapsibleColumn]. */
@RemoteLayoutScopeMarker
@Immutable
public sealed interface RemoteCollapsibleColumnScope : RemoteColumnScope {
    /**
     * Sets the collapsible priority of the child.
     *
     * Priority determines the order in which children are hidden when space is limited. Higher
     * priority items remain visible longer. Items with the same priority are hidden sequentially in
     * reverse layout order (last child with same priority is hidden first).
     *
     * Example of assigning collapsible priorities to children in a [RemoteCollapsibleColumn]:
     *
     * @sample androidx.compose.remote.creation.compose.samples.RemoteCollapsibleColumnSample
     * @param priority priority of the child; higher values are prioritized to remain visible longer
     * @return a [RemoteModifier] that assigns vertical collapsible `priority` to the child
     */
    @Stable
    public fun RemoteModifier.collapsiblePriority(priority: Float): RemoteModifier =
        then(CollapsiblePriorityModifier(CollapsiblePriority.VERTICAL, RemoteFloat(priority)))
}

internal object RemoteCollapsibleColumnScopeInstance : RemoteCollapsibleColumnScope

internal class RemoteCollapsibleColumnNode : RemoteLayoutNode() {
    var verticalArrangement: RemoteArrangement.Vertical = RemoteArrangement.Top
    var horizontalAlignment: RemoteAlignment.Horizontal = RemoteAlignment.Start

    override fun render(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val scope = overriddenScope(remoteCanvas)
        val writeModifiers = scope.prepareModifiers(modifier)
        val spacedBy = (verticalArrangement as? RemoteSpaced)?.getSpacing(scope) ?: 0f.mvf
        creationState.document.startCollapsibleColumn(
            horizontalAlignment.toRemote(layoutDirection),
            verticalArrangement.toRemote(),
            spacedBy,
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }
        renderChildren(creationState, remoteCanvas)
        creationState.document.endCollapsibleColumn()
    }
}

/**
 * A collapsible column layout that organizes its children vertically.
 *
 * When available vertical space is insufficient, children are hidden (collapsed) rather than shrunk
 * or wrapped. Children are hidden based on their
 * [RemoteCollapsibleColumnScope.collapsiblePriority], with lower priority items being hidden first.
 * Children without priority set have the highest priority.
 *
 * Children can be configured with [RemoteCollapsibleColumnScope.weight] and
 * [RemoteCollapsibleColumnScope.collapsiblePriority] to control how they behave when the column is
 * collapsed.
 *
 * Example of hiding lower-priority children when vertical space is constrained:
 *
 * @sample androidx.compose.remote.creation.compose.samples.RemoteCollapsibleColumnSample
 * @param modifier modifier to apply to this layout. Defaults to [RemoteModifier].
 * @param verticalArrangement The [RemoteArrangement.Vertical] of the children. Defaults to
 *   [RemoteArrangement.Top].
 * @param horizontalAlignment The [RemoteAlignment.Horizontal] of the children. Defaults to
 *   [RemoteAlignment.Start].
 * @param content children of the column
 */
@RemoteComposable
@Composable
public fun RemoteCollapsibleColumn(
    modifier: RemoteModifier = RemoteModifier,
    verticalArrangement: RemoteArrangement.Vertical = RemoteArrangement.Top,
    horizontalAlignment: RemoteAlignment.Horizontal = RemoteAlignment.Start,
    content: @RemoteComposable @Composable RemoteCollapsibleColumnScope.() -> Unit,
) {
    RemoteLayoutNode(
        factory = ::RemoteCollapsibleColumnNode,
        update = {
            set(modifier) { nodeModifier -> this.modifier = nodeModifier }
            set(horizontalAlignment) { nodeHorizontalAlignment ->
                this.horizontalAlignment = nodeHorizontalAlignment
            }
            set(verticalArrangement) { nodeVerticalArrangement ->
                this.verticalArrangement = nodeVerticalArrangement
            }
        },
        content = { RemoteCollapsibleColumnScopeInstance.content() },
    )
}
