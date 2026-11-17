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

package androidx.appfunctions.evaluation.model

import androidx.annotation.IntRange

/** Holds the reply of an LLM to one message. */
public abstract class LlmResponse private constructor() {
    /**
     * Holds a successful reply.
     *
     * @property parts [LlmPart]s of the model's reply, in the order in which the model returned
     *   them
     * @property inputTokens tokens of the whole prompt that produced this reply, e.g. the system
     *   instruction, the tool declarations and all earlier turns, including tokens that the
     *   provider read from a cache; -1 if unknown
     * @property outputTokens tokens that the model generated in this reply, including any reasoning
     *   or thinking tokens the provider bills as output; -1 if unknown
     * @constructor creates a successful reply with [parts] and optional token counts
     * @throws IllegalArgumentException if [inputTokens] or [outputTokens] is less than -1
     */
    public class Success
    @JvmOverloads
    constructor(
        public val parts: List<LlmPart>,
        @IntRange(from = -1) @get:IntRange(from = -1) public val inputTokens: Int = -1,
        @IntRange(from = -1) @get:IntRange(from = -1) public val outputTokens: Int = -1,
    ) : LlmResponse() {
        init {
            require(inputTokens >= -1) { "inputTokens must be >= -1, got $inputTokens" }
            require(outputTokens >= -1) { "outputTokens must be >= -1, got $outputTokens" }
        }

        override fun equals(other: Any?): Boolean =
            other is Success &&
                parts == other.parts &&
                inputTokens == other.inputTokens &&
                outputTokens == other.outputTokens

        override fun hashCode(): Int {
            var result = parts.hashCode()
            result = 31 * result + inputTokens
            result = 31 * result + outputTokens
            return result
        }

        override fun toString(): String =
            "Success(parts=$parts, inputTokens=$inputTokens, outputTokens=$outputTokens)"
    }

    /**
     * Holds a failed reply.
     *
     * @property errorMessage description of the failure
     * @property errorType [LlmErrorType] that identifies the cause of the failure;
     *   [LlmErrorType.Unknown] by default
     * @constructor creates an error reply with [errorMessage] and [errorType]
     */
    public class Error
    @JvmOverloads
    constructor(
        public val errorMessage: String,
        public val errorType: LlmErrorType = LlmErrorType.Unknown,
    ) : LlmResponse() {
        override fun equals(other: Any?): Boolean =
            other is Error && errorMessage == other.errorMessage && errorType == other.errorType

        override fun hashCode(): Int = 31 * errorMessage.hashCode() + errorType.hashCode()

        override fun toString(): String =
            "Error(errorMessage='$errorMessage', errorType=$errorType)"
    }
}
