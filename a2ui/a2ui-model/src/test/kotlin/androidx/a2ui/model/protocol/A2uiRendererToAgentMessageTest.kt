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

import com.google.common.testing.EqualsTester
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

class A2uiRendererToAgentMessageTest {

    @Test
    fun a2uiRendererEventMessage_allArgumentsProvided_allPropertiesAreStored() {
        val testDataModel = A2uiRendererDataModel(mapOf(TEST_SURFACE_ID to mapOf("key" to "value")))
        val full =
            A2uiRendererEventMessage(
                TEST_ACTION_TYPE,
                TEST_SURFACE_ID,
                TEST_COMPONENT_ID,
                TEST_TIMESTAMP,
                TEST_CONTEXT,
                testDataModel,
                TEST_USER_MESSAGE,
            )

        assertThat(full.type).isEqualTo(TEST_ACTION_TYPE)
        assertThat(full.surfaceId).isEqualTo(TEST_SURFACE_ID)
        assertThat(full.componentId).isEqualTo(TEST_COMPONENT_ID)
        assertThat(full.timestamp).isEqualTo(TEST_TIMESTAMP)
        assertThat(full.context).isEqualTo(TEST_CONTEXT)
        assertThat(full.rendererDataModel).isEqualTo(testDataModel)
        assertThat(full.userMessage).isEqualTo(TEST_USER_MESSAGE)
    }

    @Test
    fun a2uiRendererEventMessage_onlyRequiredArgumentsProvided_defaultsAreUsed() {
        val minimal =
            A2uiRendererEventMessage(
                TEST_ACTION_TYPE,
                TEST_SURFACE_ID,
                TEST_COMPONENT_ID,
                TEST_TIMESTAMP,
            )

        assertThat(minimal.context).isEmpty()
        assertThat(minimal.rendererDataModel).isNull()
        assertThat(minimal.userMessage).isNull()
    }

    @Test
    fun a2uiRendererEventMessage_instanceCreated_isInstanceOfRendererToAgentMessage() {
        val action =
            A2uiRendererEventMessage(
                TEST_ACTION_TYPE,
                TEST_SURFACE_ID,
                TEST_COMPONENT_ID,
                TEST_TIMESTAMP,
                TEST_CONTEXT,
            )

        assertThat(action).isInstanceOf(A2uiRendererToAgentMessage::class.java)
    }

    @Test
    fun a2uiRendererEventMessage_equalsAndHashCode_contracts() {
        EqualsTester()
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                ),
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                ),
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE_2,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID_2,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID_2,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP_2,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT_2,
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    emptyMap(),
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                    A2uiRendererDataModel(mapOf(TEST_SURFACE_ID to mapOf("key" to "value"))),
                )
            )
            .addEqualityGroup(
                A2uiRendererEventMessage(
                    TEST_ACTION_TYPE,
                    TEST_SURFACE_ID,
                    TEST_COMPONENT_ID,
                    TEST_TIMESTAMP,
                    TEST_CONTEXT,
                    userMessage = TEST_USER_MESSAGE,
                )
            )
            .testEquals()
    }

    @Test
    fun a2uiRendererEventMessage_toString_returnsExpectedFormat() {
        val action =
            A2uiRendererEventMessage(
                TEST_ACTION_TYPE,
                TEST_SURFACE_ID,
                TEST_COMPONENT_ID,
                TEST_TIMESTAMP,
                TEST_CONTEXT,
            )

        assertThat(action.toString())
            .isEqualTo(
                "A2uiRendererEventMessage(type=$TEST_ACTION_TYPE, surfaceId=$TEST_SURFACE_ID, " +
                    "componentId=$TEST_COMPONENT_ID, timestamp=$TEST_TIMESTAMP_STR, context=$TEST_CONTEXT, " +
                    "rendererDataModel=null, userMessage=null)"
            )
    }

    @Test
    fun a2uiRendererErrorMessage_allArgumentsProvided_allPropertiesAreStored() {
        val full =
            A2uiRendererErrorMessage(TEST_ERROR_CODE, TEST_SURFACE_ID, TEST_MESSAGE, TEST_CONTEXT)

        assertThat(full.code).isEqualTo(TEST_ERROR_CODE)
        assertThat(full.surfaceId).isEqualTo(TEST_SURFACE_ID)
        assertThat(full.message).isEqualTo(TEST_MESSAGE)
        assertThat(full.context).isEqualTo(TEST_CONTEXT)
    }

    @Test
    fun a2uiRendererErrorMessage_onlyRequiredArgumentsProvided_contextIsEmpty() {
        val minimal = A2uiRendererErrorMessage(TEST_ERROR_CODE, TEST_SURFACE_ID, TEST_MESSAGE)

        assertThat(minimal.context).isEmpty()
    }

    @Test
    fun a2uiRendererErrorMessage_validationError_withExactlyPath_instantiatesCorrectly() {
        val validErr =
            A2uiRendererErrorMessage(
                "VALIDATION_FAILED",
                TEST_SURFACE_ID,
                TEST_MESSAGE,
                mapOf("path" to TEST_PATH),
            )

        assertThat(validErr.context).isEqualTo(mapOf("path" to TEST_PATH))
    }

    @Test
    fun a2uiRendererErrorMessage_validationError_withoutPath_throwsException() {
        assertFailsWith<IllegalArgumentException> {
            A2uiRendererErrorMessage("VALIDATION_FAILED", TEST_SURFACE_ID, TEST_MESSAGE)
        }
    }

    @Test
    fun a2uiRendererErrorMessage_validationError_withExtraContext_throwsException() {
        assertFailsWith<IllegalArgumentException> {
            A2uiRendererErrorMessage(
                "VALIDATION_FAILED",
                TEST_SURFACE_ID,
                TEST_MESSAGE,
                mapOf("path" to TEST_PATH, "extra" to "value"),
            )
        }
    }

    @Test
    fun a2uiRendererErrorMessage_validationError_withNonStringPath_throwsException() {
        assertFailsWith<IllegalArgumentException> {
            A2uiRendererErrorMessage(
                "VALIDATION_FAILED",
                TEST_SURFACE_ID,
                TEST_MESSAGE,
                mapOf("path" to 123),
            )
        }
    }

    @Test
    fun a2uiRendererErrorMessage_instanceCreated_isInstanceOfRendererToAgentMessage() {
        val error =
            A2uiRendererErrorMessage(TEST_ERROR_CODE, TEST_SURFACE_ID, TEST_MESSAGE, TEST_CONTEXT)

        assertThat(error).isInstanceOf(A2uiRendererToAgentMessage::class.java)
    }

    @Test
    fun a2uiRendererErrorMessage_equalsAndHashCode_contracts() {
        EqualsTester()
            .addEqualityGroup(
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE,
                    TEST_SURFACE_ID,
                    TEST_MESSAGE,
                    TEST_CONTEXT,
                ),
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE,
                    TEST_SURFACE_ID,
                    TEST_MESSAGE,
                    TEST_CONTEXT,
                ),
            )
            .addEqualityGroup(
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE_2,
                    TEST_SURFACE_ID,
                    TEST_MESSAGE,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE,
                    TEST_SURFACE_ID_2,
                    TEST_MESSAGE,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE,
                    TEST_SURFACE_ID,
                    TEST_MESSAGE_2,
                    TEST_CONTEXT,
                )
            )
            .addEqualityGroup(
                A2uiRendererErrorMessage(
                    TEST_ERROR_CODE,
                    TEST_SURFACE_ID,
                    TEST_MESSAGE,
                    TEST_CONTEXT_2,
                )
            )
            .addEqualityGroup(
                A2uiRendererErrorMessage(TEST_ERROR_CODE, TEST_SURFACE_ID, TEST_MESSAGE, emptyMap())
            )
            .testEquals()
    }

    @Test
    fun a2uiRendererErrorMessage_toString_returnsExpectedFormat() {
        val error =
            A2uiRendererErrorMessage(TEST_ERROR_CODE, TEST_SURFACE_ID, TEST_MESSAGE, TEST_CONTEXT)

        assertThat(error.toString())
            .isEqualTo(
                "A2uiRendererErrorMessage(code=$TEST_ERROR_CODE, surfaceId=$TEST_SURFACE_ID, " +
                    "message=$TEST_MESSAGE, context=$TEST_CONTEXT)"
            )
    }

    @Test
    fun a2uiFunctionResponseError_equalsHashCodeAndToString() {
        EqualsTester()
            .addEqualityGroup(
                A2uiFunctionResponseError(TEST_ERROR_CODE, TEST_MESSAGE),
                A2uiFunctionResponseError(TEST_ERROR_CODE, TEST_MESSAGE),
            )
            .addEqualityGroup(A2uiFunctionResponseError(TEST_ERROR_CODE_2, TEST_MESSAGE))
            .addEqualityGroup(A2uiFunctionResponseError(TEST_ERROR_CODE, TEST_MESSAGE_2))
            .testEquals()

        val err = A2uiFunctionResponseError(TEST_ERROR_CODE, TEST_MESSAGE)
        assertThat(err.toString())
            .isEqualTo("A2uiFunctionResponseError(code=$TEST_ERROR_CODE, message=$TEST_MESSAGE)")
    }

    @Test
    fun a2uiRendererFunctionResponseMessage_valueOrError_storedCorrectly() {
        val success = A2uiRendererFunctionResponseMessage(TEST_CALL_ID, value = "ok")
        assertThat(success.functionCallId).isEqualTo(TEST_CALL_ID)
        assertThat(success.value).isEqualTo("ok")
        assertThat(success.error).isNull()
        assertThat(success).isInstanceOf(A2uiRendererToAgentMessage::class.java)

        val voidSuccess = A2uiRendererFunctionResponseMessage(TEST_CALL_ID)
        assertThat(voidSuccess.value).isNull()
        assertThat(voidSuccess.error).isNull()

        val err = A2uiFunctionResponseError("INVALID_FUNCTION_CALL", "Not allowed")
        val failure = A2uiRendererFunctionResponseMessage(TEST_CALL_ID, error = err)
        assertThat(failure.value).isNull()
        assertThat(failure.error).isEqualTo(err)
    }

    @Test
    fun a2uiRendererFunctionResponseMessage_bothValueAndError_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiRendererFunctionResponseMessage(
                functionCallId = TEST_CALL_ID,
                value = "ok",
                error = A2uiFunctionResponseError("INVALID_FUNCTION_CALL", "Not allowed"),
            )
        }
    }

    @Test
    fun a2uiRendererFunctionResponseMessage_errorPassedAsValue_throws() {
        assertFailsWith<IllegalArgumentException> {
            A2uiRendererFunctionResponseMessage(
                TEST_CALL_ID,
                A2uiFunctionResponseError("INVALID_FUNCTION_CALL", "Not allowed"),
            )
        }
    }

    @Test
    fun a2uiRendererFunctionResponseMessage_equalsAndHashCode_contracts() {
        val err1 = A2uiFunctionResponseError("INVALID_FUNCTION_CALL", "Not allowed")
        val err2 = A2uiFunctionResponseError("EXECUTION_ERROR", "Failed")
        EqualsTester()
            .addEqualityGroup(
                A2uiRendererFunctionResponseMessage(TEST_CALL_ID, value = "ok"),
                A2uiRendererFunctionResponseMessage(TEST_CALL_ID, value = "ok"),
            )
            .addEqualityGroup(A2uiRendererFunctionResponseMessage(TEST_CALL_ID_2, value = "ok"))
            .addEqualityGroup(A2uiRendererFunctionResponseMessage(TEST_CALL_ID, value = "other"))
            .addEqualityGroup(A2uiRendererFunctionResponseMessage(TEST_CALL_ID))
            .addEqualityGroup(A2uiRendererFunctionResponseMessage(TEST_CALL_ID, error = err1))
            .addEqualityGroup(A2uiRendererFunctionResponseMessage(TEST_CALL_ID, error = err2))
            .testEquals()
    }

    @Test
    fun a2uiRendererFunctionResponseMessage_toString_returnsExpectedFormat() {
        val err = A2uiFunctionResponseError("INVALID_FUNCTION_CALL", "Not allowed")
        val msg = A2uiRendererFunctionResponseMessage(TEST_CALL_ID, error = err)
        assertThat(msg.toString())
            .isEqualTo(
                "A2uiRendererFunctionResponseMessage(functionCallId=$TEST_CALL_ID, value=null, " +
                    "error=A2uiFunctionResponseError(code=INVALID_FUNCTION_CALL, message=Not allowed))"
            )
    }

    companion object {
        private const val TEST_SURFACE_ID = "test-surface"
        private const val TEST_SURFACE_ID_2 = "test-surface-2"
        private const val TEST_COMPONENT_ID = "test-component"
        private const val TEST_COMPONENT_ID_2 = "test-component-2"
        private const val TEST_ACTION_TYPE = "test-action"
        private const val TEST_ACTION_TYPE_2 = "test-action-2"
        private const val TEST_TIMESTAMP = 1778595420000L
        private const val TEST_TIMESTAMP_STR = "2026-05-12T14:17:00.000Z"
        private const val TEST_TIMESTAMP_2 = 1778599020000L
        private const val TEST_PATH = "/test/path"
        private const val TEST_MESSAGE = "test-message"
        private const val TEST_MESSAGE_2 = "test-message-2"
        private const val TEST_ERROR_CODE = "TEST_ERROR"
        private const val TEST_ERROR_CODE_2 = "TEST_ERROR_ALT"
        private const val TEST_USER_MESSAGE = "Submitted form"
        private const val TEST_CALL_ID = "call-1"
        private const val TEST_CALL_ID_2 = "call-2"

        private val TEST_CONTEXT = mapOf("context-prop" to "context-value")
        private val TEST_CONTEXT_2 = mapOf("context-prop-2" to "context-value-2")
    }
}
