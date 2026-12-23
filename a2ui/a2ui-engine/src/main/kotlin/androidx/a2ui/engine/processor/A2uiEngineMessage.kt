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

package androidx.a2ui.engine.processor

import androidx.a2ui.model.protocol.A2uiAgentFunctionResponseMessage
import androidx.a2ui.model.protocol.A2uiAgentToRendererMessage
import androidx.a2ui.model.protocol.A2uiCallRendererFunctionMessage
import androidx.a2ui.model.protocol.A2uiCreateSurfaceMessage
import androidx.a2ui.model.protocol.A2uiDeleteSurfaceMessage
import androidx.a2ui.model.protocol.A2uiRendererErrorMessage
import androidx.a2ui.model.protocol.A2uiUpdateComponentsMessage
import androidx.a2ui.model.protocol.A2uiUpdateDataModelMessage
import androidx.a2ui.model.protocol.A2uiUserAction

/**
 * The unified message type used internally by the [A2uiCoreSurfaceActor]'s sequential queue. This
 * encapsulates both external messages received from the agent and internal events generated
 * locally.
 */
internal sealed interface A2uiEngineMessage {
    val surfaceId: String
}

/** Routes [message] to the surface the processor selected, even if the message omits its ID. */
internal data class A2uiEngineExternalMessage(
    val message: A2uiAgentToRendererMessage,
    override val surfaceId: String,
) : A2uiEngineMessage {
    init {
        val explicitId = message.explicitSurfaceId()
        require(explicitId == null || explicitId == surfaceId) {
            "Message targets surface '$explicitId' but the processor routed it to '$surfaceId'."
        }
    }
}

/** Returns the ID in the message itself, without resolving a pending function call. */
internal fun A2uiAgentToRendererMessage.explicitSurfaceId(): String? =
    when (this) {
        is A2uiCreateSurfaceMessage -> surfaceId
        is A2uiUpdateComponentsMessage -> surfaceId
        is A2uiUpdateDataModelMessage -> surfaceId
        is A2uiDeleteSurfaceMessage -> surfaceId
        is A2uiCallRendererFunctionMessage -> surfaceId
        is A2uiAgentFunctionResponseMessage -> null
    }

/**
 * An internal message used to route user actions sequentially through the [A2uiCoreSurfaceActor]
 * queue.
 */
internal data class A2uiEngineActionMessage(
    override val surfaceId: String,
    val action: A2uiUserAction,
) : A2uiEngineMessage

/**
 * An internal message used to route renderer errors sequentially through the [A2uiCoreSurfaceActor]
 * queue so they can be emitted to the agent via a suspending call from within the actor coroutine.
 */
internal data class A2uiEngineErrorMessage(
    override val surfaceId: String,
    val error: A2uiRendererErrorMessage,
) : A2uiEngineMessage
