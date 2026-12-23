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

package androidx.a2ui.model.protocol

/** The unified interface for all messages sent from the agent to the A2UI renderer. */
public sealed interface A2uiAgentToRendererMessage

// TODO(b/600077075): Support inline dataModel and components in createSurface
// and remove the temporary limitation documented below.
/**
 * Creates a new surface instance on the renderer.
 *
 * The renderer does not yet apply inline [components] or [dataModel] entries. Send separate
 * [A2uiUpdateDataModelMessage] and [A2uiUpdateComponentsMessage] updates after creation.
 *
 * @property surfaceId The unique ID to assign to the new surface.
 * @property catalogId The ID of the component catalog to use for this surface.
 * @property theme An optional map of theme-specific property overrides (e.g., colors, spacing).
 * @property shouldSendDataModel If true, the renderer will append its active UI data model state
 *   tree as metadata to subsequent outgoing messages. Defaults to false.
 * @property components Optional initial components to populate the surface on creation.
 * @property dataModel Optional initial root data model entries to populate the surface on creation.
 */
public class A2uiCreateSurfaceMessage
@JvmOverloads
public constructor(
    public val surfaceId: String,
    public val catalogId: String,
    public val theme: Map<String, Any?> = emptyMap(),
    @get:JvmName("shouldSendDataModel") public val shouldSendDataModel: Boolean = false,
    public val components: List<A2uiComponentPayload> = emptyList(),
    public val dataModel: Map<String, Any?> = emptyMap(),
) : A2uiAgentToRendererMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiCreateSurfaceMessage) return false
        return (surfaceId == other.surfaceId) &&
            (catalogId == other.catalogId) &&
            (theme == other.theme) &&
            (shouldSendDataModel == other.shouldSendDataModel) &&
            (components == other.components) &&
            (dataModel == other.dataModel)
    }

    override fun hashCode(): Int {
        var result = surfaceId.hashCode()
        result = (31 * result) + catalogId.hashCode()
        result = (31 * result) + theme.hashCode()
        result = (31 * result) + shouldSendDataModel.hashCode()
        result = (31 * result) + components.hashCode()
        result = (31 * result) + dataModel.hashCode()
        return result
    }

    override fun toString(): String {
        return "A2uiCreateSurfaceMessage(surfaceId=$surfaceId, catalogId=$catalogId, theme=$theme, " +
            "shouldSendDataModel=$shouldSendDataModel, components=$components, " +
            "dataModel=$dataModel)"
    }
}

/**
 * Updates or replaces components in the surface's registry, which can include modifying static
 * component properties (e.g., text, colors) or changing structural layout templates.
 *
 * @property surfaceId The ID of the surface to update.
 * @property components A list of component payloads to insert or replace in the registry.
 */
public class A2uiUpdateComponentsMessage(
    public val surfaceId: String,
    public val components: List<A2uiComponentPayload>,
) : A2uiAgentToRendererMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiUpdateComponentsMessage) return false
        return (surfaceId == other.surfaceId) && (components == other.components)
    }

    override fun hashCode(): Int {
        var result = surfaceId.hashCode()
        result = (31 * result) + components.hashCode()
        return result
    }

    override fun toString(): String {
        return "A2uiUpdateComponentsMessage(surfaceId=$surfaceId, components=$components)"
    }
}

/**
 * Updates the data model of a surface.
 *
 * @property surfaceId The ID of the surface to update.
 * @property path The absolute JSON pointer path to the data point to update. Defaults to root ("/")
 *   representing the root of the data model.
 * @property value The new value to store. If null (or omitted in JSON), the key/path is deleted
 *   from the data model.
 */
public class A2uiUpdateDataModelMessage(
    public val surfaceId: String,
    public val path: String = "/",
    public val value: Any? = null,
) : A2uiAgentToRendererMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiUpdateDataModelMessage) return false
        return (surfaceId == other.surfaceId) && (path == other.path) && (value == other.value)
    }

    override fun hashCode(): Int {
        var result = surfaceId.hashCode()
        result = (31 * result) + path.hashCode()
        result = (31 * result) + (value?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "A2uiUpdateDataModelMessage(surfaceId=$surfaceId, path=$path, value=$value)"
    }
}

/**
 * Destroys an existing surface and frees its associated resources.
 *
 * @property surfaceId The ID of the surface to delete.
 */
public class A2uiDeleteSurfaceMessage(public val surfaceId: String) : A2uiAgentToRendererMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiDeleteSurfaceMessage) return false
        return (surfaceId == other.surfaceId)
    }

    override fun hashCode(): Int {
        return surfaceId.hashCode()
    }

    override fun toString(): String {
        return "A2uiDeleteSurfaceMessage(surfaceId=$surfaceId)"
    }
}

/**
 * Asks the renderer to run a local function on behalf of the agent.
 *
 * @property functionCallId Unique identifier for this function call, copied into the corresponding
 *   [A2uiRendererFunctionResponseMessage].
 * @property catalogId Identifier of the catalog that defines the target function.
 * @property functionName Name of the function to invoke.
 * @property args Map of argument values (which may contain dynamic bindings or calls) to pass to
 *   the function.
 * @property surfaceId Optional ID of the surface whose data model provides the evaluation context
 *   for this call, or `null` for a surface-independent invocation.
 */
public class A2uiCallRendererFunctionMessage
@JvmOverloads
public constructor(
    public val functionCallId: String,
    public val catalogId: String,
    public val functionName: String,
    public val args: Map<String, Any?> = emptyMap(),
    public val surfaceId: String? = null,
) : A2uiAgentToRendererMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiCallRendererFunctionMessage) return false
        return (functionCallId == other.functionCallId) &&
            (catalogId == other.catalogId) &&
            (functionName == other.functionName) &&
            (args == other.args) &&
            (surfaceId == other.surfaceId)
    }

    override fun hashCode(): Int {
        var result = functionCallId.hashCode()
        result = (31 * result) + catalogId.hashCode()
        result = (31 * result) + functionName.hashCode()
        result = (31 * result) + args.hashCode()
        result = (31 * result) + (surfaceId?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "A2uiCallRendererFunctionMessage(functionCallId=$functionCallId, " +
            "catalogId=$catalogId, functionName=$functionName, args=$args, surfaceId=$surfaceId)"
    }
}

/**
 * Delivers the agent's return value or error for a previously initiated agent function call.
 *
 * On success, the JSON response must include [value], even for a void function (`"value": null`).
 * On failure, it must include [error] and omit [value].
 *
 * @property functionCallId Unique identifier matching the initiating agent function call.
 * @property value The return value produced by the agent function, or `null` for void functions or
 *   when [error] is set.
 * @property error Error details if the agent function failed, or `null` on success.
 * @throws IllegalArgumentException if both [value] and [error] are non-null, or if [value] is an
 *   [A2uiFunctionResponseError].
 */
public class A2uiAgentFunctionResponseMessage
@JvmOverloads
public constructor(
    public val functionCallId: String,
    public val value: Any? = null,
    public val error: A2uiFunctionResponseError? = null,
) : A2uiAgentToRendererMessage {
    init {
        require(error == null || value == null) {
            "A2uiAgentFunctionResponseMessage cannot specify both value and error."
        }
        require(value !is A2uiFunctionResponseError) {
            "A2uiAgentFunctionResponseMessage value cannot be an A2uiFunctionResponseError; " +
                "pass it via the error parameter instead."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiAgentFunctionResponseMessage) return false
        return (functionCallId == other.functionCallId) &&
            (value == other.value) &&
            (error == other.error)
    }

    override fun hashCode(): Int {
        var result = functionCallId.hashCode()
        result = (31 * result) + (value?.hashCode() ?: 0)
        result = (31 * result) + (error?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        return "A2uiAgentFunctionResponseMessage(functionCallId=$functionCallId, value=$value, " +
            "error=$error)"
    }
}
