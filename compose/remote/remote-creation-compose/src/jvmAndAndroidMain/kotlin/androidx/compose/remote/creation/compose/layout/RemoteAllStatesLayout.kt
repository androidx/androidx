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

import androidx.annotation.IntRange
import androidx.annotation.RestrictTo
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.state.RemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteEnum
import androidx.compose.remote.creation.compose.state.RemoteInt
import androidx.compose.remote.creation.compose.state.intValue
import androidx.compose.remote.creation.compose.util.fastForEach
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember

internal class RemoteStateMachine<T>
internal constructor(val currentState: RemoteInt, val states: List<T>) {

    fun size(): Int {
        return states.size
    }
}

internal class RemoteAllStatesLayoutNode : RemoteComposeNode() {
    lateinit var currentState: RemoteInt

    override fun render(creationState: RemoteComposeCreationState, remoteCanvas: RemoteCanvas) {
        val scope = overriddenScope(remoteCanvas)
        val writeModifiers = scope.prepareModifiers(modifier)
        val currentStateId = creationState.getId(currentState)

        creationState.document.startStateLayout(
            currentStateId,
            componentId = writeModifiers.componentId,
        ) {
            writeModifiers(creationState.document)
        }

        renderChildren(creationState, remoteCanvas)
        creationState.document.endStateLayout()
    }
}

@Suppress("PrimitiveInCollection")
@Composable
@RemoteComposable
internal fun <T> StateLayout(
    stateMachine: RemoteStateMachine<T>,
    modifier: RemoteModifier = RemoteModifier,
    content: @Composable @RemoteComposable (T) -> Unit,
) {
    RemoteComposeNode(
        factory = ::RemoteAllStatesLayoutNode,
        update = {
            set(modifier) { nodeModifier -> this.modifier = nodeModifier }
            set(stateMachine.currentState) { state -> this.currentState = state }
        },
        content = {
            val states = stateMachine.states
            states.fastForEach { state -> key(state) { content(state) } }
        },
    )
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun <T : Enum<T>> RemoteAllStatesLayout(
    currentState: RemoteEnum<T>,
    modifier: RemoteModifier = RemoteModifier,
    content: @RemoteComposable @Composable (T) -> Unit,
) {
    val stateMachine =
        remember(currentState) {
            RemoteStateMachine(currentState.ordinal, currentState.enumEntries)
        }
    StateLayout(stateMachine, modifier, content)
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun RemoteAllStatesLayout(
    currentState: RemoteBoolean,
    modifier: RemoteModifier = RemoteModifier,
    content: @RemoteComposable @Composable (Boolean) -> Unit,
) {
    val stateMachine =
        remember(currentState) { RemoteStateMachine(currentState.intValue, listOf(false, true)) }
    StateLayout(stateMachine, modifier, content)
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@RemoteComposable
@Composable
public fun RemoteAllStatesLayout(
    currentState: RemoteInt,
    @IntRange(from = 1) stateCount: Int,
    modifier: RemoteModifier = RemoteModifier,
    content: @RemoteComposable @Composable (Int) -> Unit,
) {
    require(stateCount > 0) { "stateCount must be positive, was $stateCount" }
    val stateMachine =
        remember(currentState, stateCount) {
            RemoteStateMachine(currentState, List(stateCount) { it })
        }
    StateLayout(stateMachine, modifier, content)
}
