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

import androidx.appfunctions.evaluation.model.LlmPart
import androidx.appfunctions.evaluation.model.LlmTurn
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentInteractionResultTest {

    private val userTurn = LlmTurn.UserTurn(listOf(LlmPart.TextPart("hi")))
    private val modelTurn = LlmTurn.ModelTurn(listOf(LlmPart.TextPart("hello")))

    // Completed

    @Test
    fun completedConstructor_givenValues_areExposedAsProperties() {
        val result =
            AgentInteractionResult.Completed(
                turns = listOf(userTurn, modelTurn),
                durationMillis = 120L,
                inputTokens = 10,
                outputTokens = 5,
            )

        assertThat(result.turns).containsExactly(userTurn, modelTurn).inOrder()
        assertThat(result.durationMillis).isEqualTo(120L)
        assertThat(result.inputTokens).isEqualTo(10)
        assertThat(result.outputTokens).isEqualTo(5)
    }

    @Test
    fun completedConstructor_turnsOnly_hasUnmeasuredDurationAndUnknownTokenCounts() {
        val result = AgentInteractionResult.Completed(listOf(userTurn))

        assertThat(result.durationMillis).isEqualTo(-1L)
        assertThat(result.inputTokens).isEqualTo(-1)
        assertThat(result.outputTokens).isEqualTo(-1)
    }

    @Test
    fun completedConstructor_zeroDurationAndTokenCounts_areAccepted() {
        val result =
            AgentInteractionResult.Completed(
                listOf(userTurn),
                durationMillis = 0L,
                inputTokens = 0,
                outputTokens = 0,
            )

        assertThat(result.durationMillis).isEqualTo(0L)
        assertThat(result.inputTokens).isEqualTo(0)
        assertThat(result.outputTokens).isEqualTo(0)
    }

    @Test
    fun completedConstructor_durationBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.Completed(listOf(userTurn), -2L, -1, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("durationMillis must be >= -1, got -2")
    }

    @Test
    fun completedConstructor_inputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.Completed(listOf(userTurn), -1L, -2, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("inputTokens must be >= -1, got -2")
    }

    @Test
    fun completedConstructor_outputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.Completed(listOf(userTurn), -1L, -1, -2)
            }

        assertThat(error).hasMessageThat().isEqualTo("outputTokens must be >= -1, got -2")
    }

    @Test
    fun completedEquals_sameValues_isEqualWithSameHashCode() {
        val result = AgentInteractionResult.Completed(listOf(userTurn, modelTurn), 120L, 10, 5)
        val same = AgentInteractionResult.Completed(listOf(userTurn, modelTurn), 120L, 10, 5)

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun completedEquals_differentTurns_isNotEqual() {
        val result = AgentInteractionResult.Completed(listOf(userTurn, modelTurn), 120L, 10, 5)
        val other = AgentInteractionResult.Completed(listOf(userTurn), 120L, 10, 5)

        assertThat(result).isNotEqualTo(other)
    }

    @Test
    fun completedEquals_differentDurationAndTokenCounts_isEqualWithSameHashCode() {
        val result = AgentInteractionResult.Completed(listOf(userTurn, modelTurn), 120L, 10, 5)
        val other = AgentInteractionResult.Completed(listOf(userTurn, modelTurn), -1L, 11, -1)

        assertThat(result).isEqualTo(other)
        assertThat(result.hashCode()).isEqualTo(other.hashCode())
    }

    @Test
    fun completedEquals_failedWithSameTurnsDurationAndTokenCounts_isNotEqual() {
        val result = AgentInteractionResult.Completed(listOf(userTurn), 120L, 10, 5)
        val failed = failedOf("failed", listOf(userTurn), 120L, 10, 5)

        assertThat(result).isNotEqualTo(failed)
    }

    @Test
    fun completedToString_listsThePublicProperties() {
        val result = AgentInteractionResult.Completed(listOf(userTurn), 120L, 10, 5)

        assertThat(result.toString())
            .isEqualTo("Completed(turns=[UserTurn(parts=[TextPart(text='hi')])])")
    }

    // MaxStepsReached

    @Test
    fun maxStepsReachedConstructor_givenValues_areExposedAsProperties() {
        val result =
            AgentInteractionResult.MaxStepsReached(
                turns = listOf(userTurn, modelTurn),
                durationMillis = 120L,
                inputTokens = 10,
                outputTokens = 5,
            )

        assertThat(result.turns).containsExactly(userTurn, modelTurn).inOrder()
        assertThat(result.durationMillis).isEqualTo(120L)
        assertThat(result.inputTokens).isEqualTo(10)
        assertThat(result.outputTokens).isEqualTo(5)
    }

    @Test
    fun maxStepsReachedConstructor_turnsOnly_hasUnmeasuredDurationAndUnknownTokenCounts() {
        val result = AgentInteractionResult.MaxStepsReached(listOf(userTurn))

        assertThat(result.durationMillis).isEqualTo(-1L)
        assertThat(result.inputTokens).isEqualTo(-1)
        assertThat(result.outputTokens).isEqualTo(-1)
    }

    @Test
    fun maxStepsReachedConstructor_durationBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.MaxStepsReached(listOf(userTurn), -2L, -1, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("durationMillis must be >= -1, got -2")
    }

    @Test
    fun maxStepsReachedConstructor_inputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.MaxStepsReached(listOf(userTurn), -1L, -2, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("inputTokens must be >= -1, got -2")
    }

    @Test
    fun maxStepsReachedConstructor_outputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                AgentInteractionResult.MaxStepsReached(listOf(userTurn), -1L, -1, -2)
            }

        assertThat(error).hasMessageThat().isEqualTo("outputTokens must be >= -1, got -2")
    }

    @Test
    fun maxStepsReachedEquals_sameValues_isEqualWithSameHashCode() {
        val result =
            AgentInteractionResult.MaxStepsReached(listOf(userTurn, modelTurn), 120L, 10, 5)
        val same = AgentInteractionResult.MaxStepsReached(listOf(userTurn, modelTurn), 120L, 10, 5)

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun maxStepsReachedEquals_differentTurns_isNotEqual() {
        val result =
            AgentInteractionResult.MaxStepsReached(listOf(userTurn, modelTurn), 120L, 10, 5)
        val other = AgentInteractionResult.MaxStepsReached(listOf(userTurn), 120L, 10, 5)

        assertThat(result).isNotEqualTo(other)
    }

    @Test
    fun maxStepsReachedEquals_differentDurationAndTokenCounts_isEqualWithSameHashCode() {
        val result =
            AgentInteractionResult.MaxStepsReached(listOf(userTurn, modelTurn), 120L, 10, 5)
        val other = AgentInteractionResult.MaxStepsReached(listOf(userTurn, modelTurn), -1L, 11, -1)

        assertThat(result).isEqualTo(other)
        assertThat(result.hashCode()).isEqualTo(other.hashCode())
    }

    @Test
    fun maxStepsReachedEquals_completedWithSameTurnsDurationAndTokenCounts_isNotEqual() {
        val result = AgentInteractionResult.MaxStepsReached(listOf(userTurn), 120L, 10, 5)
        val completed = AgentInteractionResult.Completed(listOf(userTurn), 120L, 10, 5)

        assertThat(result).isNotEqualTo(completed)
        assertThat(completed).isNotEqualTo(result)
    }

    @Test
    fun maxStepsReachedToString_listsThePublicProperties() {
        val result = AgentInteractionResult.MaxStepsReached(listOf(userTurn), 120L, 10, 5)

        assertThat(result.toString())
            .isEqualTo("MaxStepsReached(turns=[UserTurn(parts=[TextPart(text='hi')])])")
    }

    // Failed

    @Test
    fun constructor_turnsChangedAfterwards_keepsTheGivenTurns() {
        val turns = mutableListOf<LlmTurn>(userTurn)

        val result = AgentInteractionResult.Completed(turns)
        turns.add(modelTurn)

        assertThat(result.turns).containsExactly(userTurn)
    }

    @Test
    fun failedConstructor_givenValues_areExposedAsProperties() {
        val result =
            AgentInteractionResult.Failed(
                errorMessage = "HTTP 503",
                turns = listOf(userTurn, modelTurn),
                durationMillis = 50L,
                inputTokens = 10,
                outputTokens = 5,
            )

        assertThat(result.errorMessage).isEqualTo("HTTP 503")
        assertThat(result.turns).containsExactly(userTurn, modelTurn).inOrder()
        assertThat(result.durationMillis).isEqualTo(50L)
        assertThat(result.inputTokens).isEqualTo(10)
        assertThat(result.outputTokens).isEqualTo(5)
    }

    @Test
    fun failedConstructor_messageOnly_hasNoTurnsUnmeasuredDurationAndUnknownTokenCounts() {
        val result = AgentInteractionResult.Failed("HTTP 503")

        assertThat(result.turns).isEmpty()
        assertThat(result.durationMillis).isEqualTo(-1L)
        assertThat(result.inputTokens).isEqualTo(-1)
        assertThat(result.outputTokens).isEqualTo(-1)
    }

    @Test
    fun failedConstructor_durationBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                failedOf("HTTP 503", emptyList(), -5L, -1, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("durationMillis must be >= -1, got -5")
    }

    @Test
    fun failedConstructor_inputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                failedOf("HTTP 503", emptyList(), -1L, -5, -1)
            }

        assertThat(error).hasMessageThat().isEqualTo("inputTokens must be >= -1, got -5")
    }

    @Test
    fun failedConstructor_outputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                failedOf("HTTP 503", emptyList(), -1L, -1, -5)
            }

        assertThat(error).hasMessageThat().isEqualTo("outputTokens must be >= -1, got -5")
    }

    @Test
    fun failedEquals_sameValues_isEqualWithSameHashCode() {
        val result = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)
        val same = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)

        assertThat(result).isEqualTo(same)
        assertThat(result.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun failedEquals_differentErrorMessage_isNotEqual() {
        val result = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)
        val other = failedOf("HTTP 500", listOf(userTurn), 50L, 10, 5)

        assertThat(result).isNotEqualTo(other)
    }

    @Test
    fun failedEquals_differentTurns_isNotEqual() {
        val result = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)
        val other = failedOf("HTTP 503", emptyList(), 50L, 10, 5)

        assertThat(result).isNotEqualTo(other)
    }

    @Test
    fun failedEquals_differentDurationAndTokenCounts_isEqualWithSameHashCode() {
        val result = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)
        val other = failedOf("HTTP 503", listOf(userTurn), 51L, 0, 0)

        assertThat(result).isEqualTo(other)
        assertThat(result.hashCode()).isEqualTo(other.hashCode())
    }

    @Test
    fun failedToString_messageOnly_listsThePublicProperties() {
        val result = AgentInteractionResult.Failed("HTTP 503")

        assertThat(result.toString()).isEqualTo("Failed(errorMessage='HTTP 503', turns=[])")
    }

    @Test
    fun failedToString_listsThePublicProperties() {
        val result = failedOf("HTTP 503", listOf(userTurn), 50L, 10, 5)

        assertThat(result.toString())
            .isEqualTo(
                "Failed(errorMessage='HTTP 503', turns=[UserTurn(parts=[TextPart(text='hi')])])"
            )
    }

    /** An [AgentInteractionResult.Failed] with every value given. */
    private fun failedOf(
        errorMessage: String,
        turns: List<LlmTurn>,
        durationMillis: Long,
        inputTokens: Int,
        outputTokens: Int,
    ): AgentInteractionResult.Failed =
        AgentInteractionResult.Failed(
            errorMessage,
            turns,
            durationMillis,
            inputTokens,
            outputTokens,
        )
}
