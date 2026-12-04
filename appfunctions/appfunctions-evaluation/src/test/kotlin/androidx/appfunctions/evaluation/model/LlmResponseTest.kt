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

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class LlmResponseTest {

    private val parts = listOf(LlmPart.TextPart("Created the note."), LlmPart.TextPart("Done."))
    private val otherParts = listOf(LlmPart.TextPart("Created the note."))

    // Success

    @Test
    fun successConstructor_givenValues_areExposedAsProperties() {
        val response = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 5)

        assertThat(response.parts)
            .containsExactly(LlmPart.TextPart("Created the note."), LlmPart.TextPart("Done."))
            .inOrder()
        assertThat(response.inputTokens).isEqualTo(10)
        assertThat(response.outputTokens).isEqualTo(5)
    }

    @Test
    fun successConstructor_partsOnly_hasUnknownTokenCounts() {
        val response = LlmResponse.Success(parts)

        assertThat(response.inputTokens).isEqualTo(-1)
        assertThat(response.outputTokens).isEqualTo(-1)
    }

    @Test
    fun successConstructor_zeroTokenCounts_areAccepted() {
        val response = LlmResponse.Success(parts, inputTokens = 0, outputTokens = 0)

        assertThat(response.inputTokens).isEqualTo(0)
        assertThat(response.outputTokens).isEqualTo(0)
    }

    @Test
    fun successConstructor_inputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                LlmResponse.Success(parts, inputTokens = -2)
            }

        assertThat(error).hasMessageThat().isEqualTo("inputTokens must be >= -1, got -2")
    }

    @Test
    fun successConstructor_outputTokensBelowMinusOne_throws() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                LlmResponse.Success(parts, outputTokens = -2)
            }

        assertThat(error).hasMessageThat().isEqualTo("outputTokens must be >= -1, got -2")
    }

    @Test
    fun successEquals_sameValues_isEqualWithSameHashCode() {
        val response = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 5)
        val same = LlmResponse.Success(parts.toList(), inputTokens = 10, outputTokens = 5)

        assertThat(response).isEqualTo(same)
        assertThat(response.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun successEquals_differentParts_isNotEqual() {
        val response = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 5)
        val other = LlmResponse.Success(otherParts, inputTokens = 10, outputTokens = 5)

        assertThat(response).isNotEqualTo(other)
    }

    @Test
    fun successEquals_differentInputTokens_isNotEqual() {
        val response = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 5)
        val other = LlmResponse.Success(parts, inputTokens = -1, outputTokens = 5)

        assertThat(response).isNotEqualTo(other)
    }

    @Test
    fun successEquals_differentOutputTokens_isNotEqual() {
        val response = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 5)
        val other = LlmResponse.Success(parts, inputTokens = 10, outputTokens = 6)

        assertThat(response).isNotEqualTo(other)
    }

    @Test
    fun successEquals_error_isNotEqual() {
        val response = LlmResponse.Success(emptyList())
        val error = LlmResponse.Error("")

        assertThat(response).isNotEqualTo(error)
    }

    @Test
    fun successToString_partsOnly_showsUnknownTokenCounts() {
        val response = LlmResponse.Success(otherParts)

        assertThat(response.toString())
            .isEqualTo(
                "Success(parts=[TextPart(text='Created the note.')], inputTokens=-1, " +
                    "outputTokens=-1)"
            )
    }

    @Test
    fun successToString_allValues_listsEveryProperty() {
        val response = LlmResponse.Success(otherParts, inputTokens = 10, outputTokens = 5)

        assertThat(response.toString())
            .isEqualTo(
                "Success(parts=[TextPart(text='Created the note.')], inputTokens=10, " +
                    "outputTokens=5)"
            )
    }

    // Error

    @Test
    fun errorConstructor_givenValues_areExposedAsProperties() {
        val response = LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed)

        assertThat(response.errorMessage).isEqualTo("HTTP 503")
        assertThat(response.errorType).isEqualTo(LlmErrorType.RequestFailed)
    }

    @Test
    fun errorConstructor_messageOnly_hasUnknownErrorType() {
        val response = LlmResponse.Error("HTTP 503")

        assertThat(response.errorType).isEqualTo(LlmErrorType.Unknown)
    }

    @Test
    fun errorEquals_sameValues_isEqualWithSameHashCode() {
        val response = LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed)
        val same = LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed)

        assertThat(response).isEqualTo(same)
        assertThat(response.hashCode()).isEqualTo(same.hashCode())
    }

    @Test
    fun errorEquals_differentMessage_isNotEqual() {
        val response = LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed)
        val other = LlmResponse.Error("HTTP 500", LlmErrorType.RequestFailed)

        assertThat(response).isNotEqualTo(other)
    }

    @Test
    fun errorEquals_differentErrorType_isNotEqual() {
        val response = LlmResponse.Error("No reply", LlmErrorType.RequestFailed)
        val other = LlmResponse.Error("No reply", LlmErrorType.Unknown)

        assertThat(response).isNotEqualTo(other)
    }

    @Test
    fun errorToString_messageOnly_showsTheUnknownErrorType() {
        val response = LlmResponse.Error("HTTP 503")

        assertThat(response.toString())
            .isEqualTo("Error(errorMessage='HTTP 503', errorType=Unknown)")
    }

    @Test
    fun errorToString_allValues_listsEveryProperty() {
        val response = LlmResponse.Error("HTTP 503", LlmErrorType.RequestFailed)

        assertThat(response.toString())
            .isEqualTo("Error(errorMessage='HTTP 503', errorType=RequestFailed)")
    }
}
