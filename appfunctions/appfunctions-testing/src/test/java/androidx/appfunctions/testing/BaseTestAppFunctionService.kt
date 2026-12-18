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

package androidx.appfunctions.testing

import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionAccessLevel
import androidx.appfunctions.AppFunctionBehaviorHints
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionElicitationRequest
import androidx.appfunctions.AppFunctionElicitationResponse
import androidx.appfunctions.AppFunctionInputRequiredException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import java.time.LocalDateTime

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@AppFunctionServiceEntryPoint(
    serviceName = "TestAppFunctionService",
    appFunctionXmlFileName = "test_app_function_service",
)
abstract class BaseTestAppFunctionService :
    AppFunctionService(), CreateNoteAppFunction<CreateNoteParameters, CreateNoteResponse> {
    /**
     * Adds two numbers together.
     *
     * @param num1 The first number.
     * @param num2 The second number.
     * @return The sum of the two numbers.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true) fun add(num1: Long, num2: Long) = num1 + num2

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    fun logLocalDateTime(dateTime: DateTime) {
        Log.d("TestFunctions", "LocalDateTime: ${dateTime.localDateTime}")
    }

    @RequiresApi(Build.VERSION_CODES.O)
    @AppFunctionDeclaration(isDescribedByKDoc = false)
    fun getLocalDate(): DateTime {
        return DateTime(localDateTime = LocalDateTime.now())
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    fun doThrow() {
        throw AppFunctionInvalidArgumentException("invalid")
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false) fun voidFunction() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false) fun enabledByDefault() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false, isEnabled = false) fun disabledByDefault() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    override suspend fun createNote(parameters: CreateNoteParameters): CreateNoteResponse {
        return CreateNoteResponse(MyNote(id = "testId", title = parameters.title))
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionBehaviorHints(
        isReadOnly = false,
        isDestructive = true,
        isIdempotent = true,
        isOpenWorld = false,
        isSelfConfirming = true,
    )
    fun destructiveAndIdempotentFunction() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    fun elicitWithState(request: ExecuteAppFunctionRequest, query: String): String {
        val response = request.inputResponses["form"] as? AppFunctionElicitationResponse.FormData
        if (response != null) {
            val selection =
                response.data.getString(
                    AppFunctionElicitationResponse.FormData.PROPERTY_ELICITATION_VALUE
                )
            if (selection != null) {
                val state = request.requestState
                val step = state?.getString("step")
                val attempt = state?.getInt("attempt")
                return "$selection:$step:$attempt:$query"
            }
        }
        throw AppFunctionInputRequiredException(
            inputRequests =
                mapOf(
                    "form" to
                        AppFunctionElicitationRequest.Form(
                            instruction = "Pick one",
                            responseDataTypeMetadata =
                                AppFunctionStringTypeMetadata(isNullable = false),
                        )
                ),
            errorMessage = "Input required",
            requestState =
                PersistableBundle().apply {
                    putString("step", "disambiguate")
                    putInt("attempt", 1)
                },
        )
    }

    @OptIn(ExperimentalAppFunctionsApi::class)
    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionAccessLevel(
        level = AppFunctionMetadata.ACCESS_LEVEL_SELF,
        isCompatEnforcementEnabled = true,
    )
    fun selfAccessFunction(): String = "self_success"
}

@AppFunctionSerializable(isDescribedByKDoc = false)
data class DateTime(val localDateTime: LocalDateTime)

@AppFunctionSerializable(isDescribedByKDoc = false)
class MyNote(override val id: String, override val title: String) : AppFunctionNote

@AppFunctionSerializable(isDescribedByKDoc = false)
class CreateNoteParameters(override val title: String) : CreateNoteAppFunction.Parameters

@AppFunctionSerializable(isDescribedByKDoc = false)
class CreateNoteResponse(override val createdNote: MyNote) : CreateNoteAppFunction.Response
