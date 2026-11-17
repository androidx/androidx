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
 * Sends user messages to an LLM and returns its replies.
 *
 * * Use [generateResponse] for a single message.
 * * Use [startSession] for a conversation of several messages, such as a prompt followed by the
 *   results of the model's AppFunction calls.
 */
public interface LlmModel {
    /**
     * Sends [input] to this model as a single user message and returns its [LlmResponse].
     *
     * When the network, the provider or the model fails, implementations should return an
     * [LlmResponse.Error] with the [LlmErrorType] that identifies the cause, instead of throwing.
     *
     * @param input [LlmPart]s of the user message
     * @param config [LlmGenerationConfig] with the AppFunctions that the model can call and its
     *   system instruction
     * @return [LlmResponse.Success] with the [LlmPart]s of the model's reply, or an
     *   [LlmResponse.Error] that describes the failure
     * @throws IllegalArgumentException if [input] is empty
     */
    public suspend fun generateResponse(
        input: List<LlmPart>,
        config: LlmGenerationConfig,
    ): LlmResponse

    /**
     * Creates a new [LlmSession] configured with [config] for a multi-turn conversation.
     *
     * Implementations should return a session that starts with no prior conversation history and
     * doesn't share conversation state with other sessions.
     *
     * @param config [LlmGenerationConfig] with the AppFunctions that the model can call in the
     *   session and its system instruction
     * @return new [LlmSession]
     */
    public fun startSession(config: LlmGenerationConfig): LlmSession
}
