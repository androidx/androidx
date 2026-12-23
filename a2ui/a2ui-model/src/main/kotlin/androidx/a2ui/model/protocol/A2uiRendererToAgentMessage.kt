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

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The unified interface for all messages sent from the A2UI renderer to the agent. */
public sealed interface A2uiRendererToAgentMessage

/**
 * Represents a renderer event message to be sent to the agent.
 *
 * @property type The type of the action performed (e.g., "click", "swipe").
 * @property surfaceId The unique identifier of the surface where the action occurred.
 * @property componentId The unique identifier of the component that was interacted with.
 * @property timestamp The timestamp of when the action occurred, represented as milliseconds since
 *   the epoch.
 * @property context A map containing custom properties and metadata associated with this action.
 * @property rendererDataModel An optional snapshot of active renderer data models to be
 *   synchronized with the agent alongside this event.
 * @property userMessage An optional human-readable string describing the user's action, resolved
 *   from [A2uiEventAction.userMessage].
 */
public class A2uiRendererEventMessage
@JvmOverloads
public constructor(
    public val type: String,
    public val surfaceId: String,
    public val componentId: String,
    public val timestamp: Long,
    public val context: Map<String, Any?> = emptyMap(),
    public val rendererDataModel: A2uiRendererDataModel? = null,
    public val userMessage: String? = null,
) : A2uiRendererToAgentMessage {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiRendererEventMessage) return false
        return (type == other.type) &&
            (surfaceId == other.surfaceId) &&
            (componentId == other.componentId) &&
            (timestamp == other.timestamp) &&
            (context == other.context) &&
            (rendererDataModel == other.rendererDataModel) &&
            (userMessage == other.userMessage)
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = (31 * result) + surfaceId.hashCode()
        result = (31 * result) + componentId.hashCode()
        result = (31 * result) + timestamp.hashCode()
        result = (31 * result) + context.hashCode()
        result = (31 * result) + (rendererDataModel?.hashCode() ?: 0)
        result = (31 * result) + (userMessage?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String {
        val timestampStr = dateFormat.format(Date(timestamp))
        return "A2uiRendererEventMessage(type=$type, surfaceId=$surfaceId, " +
            "componentId=$componentId, timestamp=$timestampStr, context=$context, " +
            "rendererDataModel=$rendererDataModel, userMessage=$userMessage)"
    }

    private companion object {
        private val dateFormat =
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
    }
}

/**
 * Reports a standalone renderer error to the agent.
 *
 * For errors within a function response, see [A2uiFunctionResponseError].
 *
 * @property code An error category identifier (such as "`VALIDATION_FAILED`" or "`RUNTIME_ERROR`").
 * @property surfaceId The unique ID of the surface where the error occurred.
 * @property message A human-readable description of the error.
 * @property context A map containing custom properties and error context (such as the target path).
 *   For validation errors ("`VALIDATION_FAILED`"), this map must contain exactly the "path" key
 *   (whose value must be a non-null String) and absolutely nothing else. For other errors, it is
 *   open-ended.
 */
public class A2uiRendererErrorMessage(
    public val code: String,
    public val surfaceId: String,
    public val message: String,
    public val context: Map<String, Any?> = emptyMap(),
) : A2uiRendererToAgentMessage {
    init {
        if (code == "VALIDATION_FAILED") {
            require(context.keys == setOf("path")) {
                "Validation errors must contain exactly the 'path' key in their context, and nothing else."
            }
            require(context["path"] is String) {
                "The 'path' key in validation error context must be a non-null String."
            }
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiRendererErrorMessage) return false
        return (code == other.code) &&
            (surfaceId == other.surfaceId) &&
            (message == other.message) &&
            (context == other.context)
    }

    override fun hashCode(): Int {
        var result = code.hashCode()
        result = (31 * result) + surfaceId.hashCode()
        result = (31 * result) + message.hashCode()
        result = (31 * result) + context.hashCode()
        return result
    }

    override fun toString(): String {
        return "A2uiRendererErrorMessage(code=$code, surfaceId=$surfaceId, message=$message, context=$context)"
    }
}

/**
 * Reports the renderer's return value or error in response to an [A2uiCallRendererFunctionMessage].
 *
 * On success, the JSON response must include [value], even for a void function (`"value": null`).
 * On failure, it must include [error] and omit [value].
 *
 * @property functionCallId Unique identifier copied from the initiating
 *   [A2uiCallRendererFunctionMessage].
 * @property value The return value produced by the renderer function, or `null` for void functions
 *   or when [error] is set.
 * @property error Error details if the function call was rejected or failed, or `null` on success.
 * @throws IllegalArgumentException if both [value] and [error] are non-null, or if [value] is an
 *   [A2uiFunctionResponseError].
 */
public class A2uiRendererFunctionResponseMessage
@JvmOverloads
public constructor(
    public val functionCallId: String,
    public val value: Any? = null,
    public val error: A2uiFunctionResponseError? = null,
) : A2uiRendererToAgentMessage {
    init {
        require(error == null || value == null) {
            "A2uiRendererFunctionResponseMessage cannot specify both value and error."
        }
        require(value !is A2uiFunctionResponseError) {
            "A2uiRendererFunctionResponseMessage value cannot be an A2uiFunctionResponseError; " +
                "pass it via the error parameter instead."
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiRendererFunctionResponseMessage) return false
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
        return "A2uiRendererFunctionResponseMessage(functionCallId=$functionCallId, value=$value, " +
            "error=$error)"
    }
}
