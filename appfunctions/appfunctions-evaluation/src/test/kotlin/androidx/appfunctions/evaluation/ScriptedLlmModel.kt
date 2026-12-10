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

package androidx.appfunctions.evaluation

import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.evaluation.model.LlmGenerationConfig
import androidx.appfunctions.evaluation.model.LlmModel
import androidx.appfunctions.evaluation.model.LlmPart
import androidx.appfunctions.evaluation.model.LlmResponse
import androidx.appfunctions.evaluation.model.LlmSession

/**
 * An [LlmModel] that follows a script instead of asking an LLM.
 *
 * * Answers each message with the next of [replies], whichever session the message is sent to.
 * * Records the sessions that are started and the messages they are sent.
 * * Like the model of a real LLM, it doesn't execute AppFunctions. That is up to its caller.
 *
 * @param replies what the model answers, in order
 */
internal class ScriptedLlmModel(vararg replies: LlmResponse) : LlmModel {
    private val remainingReplies = ArrayDeque(replies.asList())
    private val startedSessions = mutableListOf<ScriptedLlmSession>()

    /** The sessions that were started, in order. */
    val sessions: List<ScriptedLlmSession>
        get() = startedSessions.toList()

    /** Runs before every reply, e.g. to let time pass on the clock of a test. */
    var beforeReply: suspend () -> Unit = {}

    override suspend fun generateResponse(
        input: List<LlmPart>,
        config: LlmGenerationConfig,
    ): LlmResponse = startSession(config).sendMessage(input)

    override fun startSession(config: LlmGenerationConfig): LlmSession =
        ScriptedLlmSession(config).also { startedSessions.add(it) }

    /**
     * A session of a [ScriptedLlmModel].
     *
     * @property config the config that the session was started with
     */
    inner class ScriptedLlmSession(val config: LlmGenerationConfig) : LlmSession {
        private val sentMessages = mutableListOf<List<LlmPart>>()

        /** The messages that this session was sent, in order. */
        val messages: List<List<LlmPart>>
            get() = sentMessages.toList()

        override suspend fun sendMessage(input: List<LlmPart>): LlmResponse {
            sentMessages.add(input)
            beforeReply()
            return checkNotNull(remainingReplies.removeFirstOrNull()) {
                "ScriptedLlmModel has no reply left for the message $input"
            }
        }
    }
}

/**
 * A reply of the model that holds [text].
 *
 * @param inputTokens input tokens that the reply reports, or -1 for none
 * @param outputTokens output tokens that the reply reports, or -1 for none
 */
internal fun textReply(
    text: String,
    inputTokens: Int = -1,
    outputTokens: Int = -1,
): LlmResponse.Success =
    LlmResponse.Success(listOf(LlmPart.TextPart(text)), inputTokens, outputTokens)

/**
 * A reply of the model that calls AppFunctions with [requests].
 *
 * @param inputTokens input tokens that the reply reports, or -1 for none
 * @param outputTokens output tokens that the reply reports, or -1 for none
 */
internal fun callsReply(
    vararg requests: ExecuteAppFunctionRequest,
    inputTokens: Int = -1,
    outputTokens: Int = -1,
): LlmResponse.Success =
    LlmResponse.Success(
        requests.map { LlmPart.AppFunctionRequestPart(it) },
        inputTokens,
        outputTokens,
    )
