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

import androidx.a2ui.model.protocol.A2uiProtocolConstants.NO_ITERATION_INDEX
import androidx.annotation.IntRange

/** Defines an A2UI component user interaction. */
public sealed interface A2uiUserAction {
    /** unique identifier of the surface where the action occurred */
    public val surfaceId: String
    /** unique identifier of the component that was interacted with */
    public val componentId: String
    /** timestamp of when the action occurred, represented as milliseconds since the epoch */
    public val timestamp: Long
    /**
     * Specifies the absolute [A2uiDataPath] the renderer uses to resolve relative bindings in this
     * action. [A2uiEventAction] and [A2uiFunctionCallAction] default to [A2uiDataPath.ROOT].
     */
    public val baseDataPath: A2uiDataPath
    /**
     * 0-based iteration index of the invoking component inside a list template. Uses
     * [NO_ITERATION_INDEX] outside a list template.
     */
    @get:IntRange(from = NO_ITERATION_INDEX.toLong()) public val iterationIndex: Int

    public companion object
}

/**
 * Defines an event action triggered by a user interaction to be sent to the agent.
 *
 * @property surfaceId unique identifier of the surface where the action occurred
 * @property componentId unique identifier of the component that was interacted with
 * @property timestamp timestamp of when the action occurred, represented as milliseconds since the
 *   epoch
 * @property eventName name of the event
 * @property context map containing custom properties and metadata associated with this action
 * @property userMessage optional dynamic string payload (literal, data binding, or function call)
 *   describing the user's action; the renderer resolves this payload into
 *   [A2uiRendererEventMessage.userMessage]
 * @property baseDataPath The absolute [A2uiDataPath] the renderer uses to resolve relative bindings
 *   in this action (must satisfy [A2uiDataPath.isAbsolute]). Defaults to [A2uiDataPath.ROOT].
 * @property iterationIndex 0-based iteration index of the invoking component inside a list
 *   template, or [NO_ITERATION_INDEX] outside one (must be at least [NO_ITERATION_INDEX])
 */
public class A2uiEventAction
@JvmOverloads
public constructor(
    override val surfaceId: String,
    override val componentId: String,
    override val timestamp: Long,
    public val eventName: String,
    public val context: Map<String, Any?>,
    public val userMessage: Any? = null,
    override val baseDataPath: A2uiDataPath = A2uiDataPath.ROOT,
    @param:IntRange(from = NO_ITERATION_INDEX.toLong())
    @get:IntRange(from = NO_ITERATION_INDEX.toLong())
    override val iterationIndex: Int = NO_ITERATION_INDEX,
) : A2uiUserAction {
    init {
        require(baseDataPath.isAbsolute) {
            "baseDataPath must be absolute, but was '${baseDataPath.path}'"
        }
        require(iterationIndex >= NO_ITERATION_INDEX) {
            "iterationIndex must be >= $NO_ITERATION_INDEX, but was $iterationIndex"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiEventAction) return false
        return (surfaceId == other.surfaceId) &&
            (componentId == other.componentId) &&
            (timestamp == other.timestamp) &&
            (eventName == other.eventName) &&
            (context == other.context) &&
            (userMessage == other.userMessage) &&
            (baseDataPath == other.baseDataPath) &&
            (iterationIndex == other.iterationIndex)
    }

    override fun hashCode(): Int {
        var result = surfaceId.hashCode()
        result = (31 * result) + componentId.hashCode()
        result = (31 * result) + timestamp.hashCode()
        result = (31 * result) + eventName.hashCode()
        result = (31 * result) + context.hashCode()
        result = (31 * result) + (userMessage?.hashCode() ?: 0)
        result = (31 * result) + baseDataPath.hashCode()
        result = (31 * result) + iterationIndex
        return result
    }

    override fun toString(): String {
        return "A2uiEventAction(surfaceId=$surfaceId, componentId=$componentId, " +
            "timestamp=$timestamp, eventName=$eventName, context=$context, " +
            "userMessage=$userMessage, baseDataPath=$baseDataPath, " +
            "iterationIndex=$iterationIndex)"
    }
}

/**
 * Defines a local component function execution action triggered by a user interaction.
 *
 * @property surfaceId unique identifier of the surface where the action occurred
 * @property componentId unique identifier of the component that was interacted with
 * @property timestamp timestamp of when the action occurred, represented as milliseconds since the
 *   epoch
 * @property functionName name of the function to execute
 * @property args map containing arguments to pass to the function
 * @property baseDataPath The absolute [A2uiDataPath] the renderer uses to resolve relative bindings
 *   in this action (must satisfy [A2uiDataPath.isAbsolute]). Defaults to [A2uiDataPath.ROOT].
 * @property iterationIndex 0-based iteration index of the invoking component inside a list
 *   template, or [NO_ITERATION_INDEX] outside one (must be at least [NO_ITERATION_INDEX])
 */
public class A2uiFunctionCallAction
@JvmOverloads
public constructor(
    override val surfaceId: String,
    override val componentId: String,
    override val timestamp: Long,
    public val functionName: String,
    public val args: Map<String, Any?>,
    override val baseDataPath: A2uiDataPath = A2uiDataPath.ROOT,
    @param:IntRange(from = NO_ITERATION_INDEX.toLong())
    @get:IntRange(from = NO_ITERATION_INDEX.toLong())
    override val iterationIndex: Int = NO_ITERATION_INDEX,
) : A2uiUserAction {
    init {
        require(baseDataPath.isAbsolute) {
            "baseDataPath must be absolute, but was '${baseDataPath.path}'"
        }
        require(iterationIndex >= NO_ITERATION_INDEX) {
            "iterationIndex must be >= $NO_ITERATION_INDEX, but was $iterationIndex"
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiFunctionCallAction) return false
        return (surfaceId == other.surfaceId) &&
            (componentId == other.componentId) &&
            (timestamp == other.timestamp) &&
            (functionName == other.functionName) &&
            (args == other.args) &&
            (baseDataPath == other.baseDataPath) &&
            (iterationIndex == other.iterationIndex)
    }

    override fun hashCode(): Int {
        var result = surfaceId.hashCode()
        result = (31 * result) + componentId.hashCode()
        result = (31 * result) + timestamp.hashCode()
        result = (31 * result) + functionName.hashCode()
        result = (31 * result) + args.hashCode()
        result = (31 * result) + baseDataPath.hashCode()
        result = (31 * result) + iterationIndex
        return result
    }

    override fun toString(): String {
        return "A2uiFunctionCallAction(surfaceId=$surfaceId, componentId=$componentId, " +
            "timestamp=$timestamp, functionName=$functionName, args=$args, " +
            "baseDataPath=$baseDataPath, iterationIndex=$iterationIndex)"
    }
}
