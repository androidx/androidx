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

/**
 * Identifies the cause of an [LlmResponse.Error], such as [RequestFailed] or
 * [InvalidAppFunctionRequest].
 */
@JvmInline
public value class LlmErrorType private constructor(private val value: Int) {

    override fun toString(): String =
        when (this) {
            Unknown -> "Unknown"
            RequestFailed -> "RequestFailed"
            InvalidAppFunctionRequest -> "InvalidAppFunctionRequest"
            else -> "Unknown"
        }

    public companion object {
        /**
         * The cause is unknown. This is the default, for an `LlmModel` that doesn't specify the
         * cause.
         */
        public val Unknown: LlmErrorType = LlmErrorType(0)

        /**
         * The provider failed to produce a usable response, for example due to a network failure,
         * timeout, HTTP error, blocked prompt, or incomplete generation.
         */
        public val RequestFailed: LlmErrorType = LlmErrorType(1)

        /**
         * The model's tool call couldn't be converted into an
         * [androidx.appfunctions.ExecuteAppFunctionRequest], for example because its arguments
         * don't match the parameters of the AppFunction.
         */
        public val InvalidAppFunctionRequest: LlmErrorType = LlmErrorType(2)
    }
}
