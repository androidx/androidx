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

package androidx.appfunctions.evaluation.agent

import androidx.appfunctions.evaluation.model.LlmResponse
import androidx.appfunctions.evaluation.model.LlmTurn

/** Holds the conversation of an agent interaction with an LLM. */
public abstract class AgentInteractionResult
private constructor(
    turns: List<LlmTurn>,
    /** Elapsed time of the interaction in milliseconds, or -1 if unmeasured. */
    internal val durationMillis: Long,
    /**
     * Sum of the [LlmResponse.Success.inputTokens] of the model's replies, or -1 if a reply didn't
     * report them.
     */
    internal val inputTokens: Int,
    /**
     * Sum of the [LlmResponse.Success.outputTokens] of the model's replies, or -1 if a reply didn't
     * report them.
     */
    internal val outputTokens: Int,
) {
    /**
     * Conversation [LlmTurn]s in chronological order (oldest first), typically starting with an
     * [LlmTurn.UserTurn] that holds the prompt.
     */
    public val turns: List<LlmTurn> = turns.toList()

    init {
        require(durationMillis >= -1) { "durationMillis must be >= -1, got $durationMillis" }
        require(inputTokens >= -1) { "inputTokens must be >= -1, got $inputTokens" }
        require(outputTokens >= -1) { "outputTokens must be >= -1, got $outputTokens" }
    }

    /**
     * Holds an interaction that ended with a reply of the model that requested no further
     * AppFunction calls.
     */
    public class Completed
    internal constructor(
        turns: List<LlmTurn>,
        durationMillis: Long,
        inputTokens: Int,
        outputTokens: Int,
    ) : AgentInteractionResult(turns, durationMillis, inputTokens, outputTokens) {

        /**
         * Creates a [Completed] with [turns].
         *
         * @param turns conversation [LlmTurn]s in chronological order (oldest first)
         */
        public constructor(turns: List<LlmTurn>) : this(turns, -1, -1, -1)

        override fun equals(other: Any?): Boolean = other is Completed && turns == other.turns

        override fun hashCode(): Int = turns.hashCode()

        override fun toString(): String = "Completed(turns=$turns)"
    }

    /**
     * Holds an interaction that reached the agent's maximum number of steps while the model was
     * still requesting AppFunction calls.
     *
     * [turns] contains the conversation turns completed within the maximum number of steps.
     *
     * @see AppFunctionAgent.maxSteps
     */
    public class MaxStepsReached
    internal constructor(
        turns: List<LlmTurn>,
        durationMillis: Long,
        inputTokens: Int,
        outputTokens: Int,
    ) : AgentInteractionResult(turns, durationMillis, inputTokens, outputTokens) {

        /**
         * Creates a [MaxStepsReached] with [turns].
         *
         * @param turns conversation [LlmTurn]s in chronological order (oldest first)
         */
        public constructor(turns: List<LlmTurn>) : this(turns, -1, -1, -1)

        override fun equals(other: Any?): Boolean = other is MaxStepsReached && turns == other.turns

        override fun hashCode(): Int = turns.hashCode()

        override fun toString(): String = "MaxStepsReached(turns=$turns)"
    }

    /**
     * Holds an interaction that ended because the model made an invalid app function request, for
     * example to an AppFunction that wasn't offered, or with arguments that don't match its
     * parameters.
     *
     * [turns] contains the conversation turns completed before the invalid request.
     *
     * @property errorMessage description of the invalid request
     */
    public class Failed
    internal constructor(
        public val errorMessage: String,
        turns: List<LlmTurn>,
        durationMillis: Long,
        inputTokens: Int,
        outputTokens: Int,
    ) : AgentInteractionResult(turns, durationMillis, inputTokens, outputTokens) {

        /**
         * Creates a [Failed] with [errorMessage] and optional [turns].
         *
         * @param errorMessage description of the invalid request
         * @param turns conversation [LlmTurn]s completed before the invalid request, in
         *   chronological order (oldest first); empty by default
         */
        @JvmOverloads
        public constructor(
            errorMessage: String,
            turns: List<LlmTurn> = emptyList(),
        ) : this(errorMessage, turns, -1, -1, -1)

        override fun equals(other: Any?): Boolean =
            other is Failed && errorMessage == other.errorMessage && turns == other.turns

        override fun hashCode(): Int = 31 * errorMessage.hashCode() + turns.hashCode()

        override fun toString(): String = "Failed(errorMessage='$errorMessage', turns=$turns)"
    }
}
