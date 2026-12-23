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

/**
 * Describes a failed function call in an agent or renderer response.
 *
 * Unlike [A2uiRendererErrorMessage], this is not a standalone message. The enclosing response
 * identifies the call through [A2uiAgentFunctionResponseMessage.functionCallId] or
 * [A2uiRendererFunctionResponseMessage.functionCallId].
 *
 * @property code Machine-readable error code (for example, `"INVALID_FUNCTION_CALL"` or
 *   `"EXECUTION_ERROR"`).
 * @property message Human-readable description of the error.
 */
public class A2uiFunctionResponseError(public val code: String, public val message: String) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is A2uiFunctionResponseError) return false
        return (code == other.code) && (message == other.message)
    }

    override fun hashCode(): Int {
        var result = code.hashCode()
        result = (31 * result) + message.hashCode()
        return result
    }

    override fun toString(): String {
        return "A2uiFunctionResponseError(code=$code, message=$message)"
    }
}
