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

/** Holds one conversation with an [LlmModel]. */
public interface LlmSession {
    /**
     * Sends [input] to the model as the next user message of this session and returns its reply.
     *
     * * Implementations should match the [LlmPart.AppFunctionResponsePart]s in [input] to the
     *   [LlmPart.AppFunctionRequestPart]s of the previous reply by their order.
     * * When the network, the provider or the model fails, implementations should return an
     *   [LlmResponse.Error] with the [LlmErrorType] that identifies the cause, instead of throwing.
     *
     * @param input [LlmPart]s of the next user message
     * @return [LlmResponse.Success] with the [LlmPart]s of the model's reply, or an
     *   [LlmResponse.Error] that describes the failure
     * @throws IllegalArgumentException if [input] is empty
     */
    public suspend fun sendMessage(input: List<LlmPart>): LlmResponse
}
