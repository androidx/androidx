/*
 * Copyright 2025 The Android Open Source Project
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
@file:OptIn(ExperimentalAppFunctionsApi::class)

package androidx.appfunctions.integration.testapp

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.PatternMatcher
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import androidx.appfunction.integration.test.sharedschema.AppFunctionNote
import androidx.appfunction.integration.test.sharedschema.ClassWithOptionalValues
import androidx.appfunction.integration.test.sharedschema.CreateNoteAppFunction
import androidx.appfunction.integration.test.sharedschema.CreateNoteDisabledAppFunction
import androidx.appfunction.integration.test.sharedschema.CreateNoteParams
import androidx.appfunction.integration.test.sharedschema.FilesData
import androidx.appfunction.integration.test.sharedschema.IntEnumSerializable
import androidx.appfunction.integration.test.sharedschema.Note
import androidx.appfunction.integration.test.sharedschema.OneOfSealedInterface
import androidx.appfunction.integration.test.sharedschema.OneOfSealedNestedSerializable
import androidx.appfunction.integration.test.sharedschema.OpenableNote
import androidx.appfunction.integration.test.sharedschema.Owner
import androidx.appfunction.integration.test.sharedschema.ProxyTypesWrapper
import androidx.appfunction.integration.test.sharedschema.ResourceFunctionResponse
import androidx.appfunction.integration.test.sharedschema.SchemaFunctionWithRequestAppFunction
import androidx.appfunction.integration.test.sharedschema.UpdateNoteParams
import androidx.appfunctions.AppFunctionAccessLevel
import androidx.appfunctions.AppFunctionBehaviorHints
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionElicitationRequest
import androidx.appfunctions.AppFunctionElicitationResponse
import androidx.appfunctions.AppFunctionInputRequiredException
import androidx.appfunctions.AppFunctionIntValueConstraint
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionPatternMatcher
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import androidx.appfunctions.AppFunctionStringValueConstraint
import androidx.appfunctions.AppFunctionTextResource
import androidx.appfunctions.AppFunctionUriGrant
import androidx.appfunctions.AppFunctionUriValueConstraint
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import java.time.LocalDateTime
import kotlinx.coroutines.delay

@RequiresApi(36)
@AppFunctionServiceEntryPoint(
    serviceName = "TestAppFunctionService",
    appFunctionXmlFileName = "test_app_function_service",
)
abstract class BaseTestAppFunctionService :
    AppFunctionService(),
    CreateNoteAppFunction,
    CreateNoteDisabledAppFunction,
    SchemaFunctionWithRequestAppFunction {
    /**
     * Returns the sum of the given two numbers.
     *
     * @param num1 The first number.
     * @param num2 The second number.
     * @return The sum of the two numbers.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    internal fun add(num1: Long, num2: Long) = num1 + num2

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun echoProxyTypes(value: ProxyTypesWrapper): ProxyTypesWrapper = value

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun doThrow() {
        throw AppFunctionInvalidArgumentException("invalid")
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun requestFormElicitation(request: ExecuteAppFunctionRequest): String {
        val response = request.inputResponses["form"] as? AppFunctionElicitationResponse.FormData
        if (response != null) {
            val selectedNote =
                response.data.getString(
                    AppFunctionElicitationResponse.FormData.PROPERTY_ELICITATION_VALUE
                )
            if (selectedNote != null) {
                return "Deleted: $selectedNote"
            }
        }
        throw AppFunctionInputRequiredException(
            inputRequests =
                mapOf(
                    "form" to
                        AppFunctionElicitationRequest.Form(
                            instruction = "Which note should be deleted?",
                            responseDataTypeMetadata =
                                AppFunctionStringTypeMetadata(
                                    isNullable = false,
                                    enumValues = setOf("Groceries", "Packing List"),
                                ),
                        )
                ),
            errorMessage = "Form input required",
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun requestFormElicitationWithState(
        request: ExecuteAppFunctionRequest,
        query: String,
    ): String {
        val response = request.inputResponses["form"] as? AppFunctionElicitationResponse.FormData
        if (response != null) {
            val selectedNote =
                response.data.getString(
                    AppFunctionElicitationResponse.FormData.PROPERTY_ELICITATION_VALUE
                )
            if (selectedNote != null) {
                val state = request.requestState
                val step = state?.getString("step")
                val attempt = state?.getInt("attempt")
                val originalQuery =
                    state?.getPersistableBundle("nested")?.getString("originalQuery")
                return "Deleted: $selectedNote (step=$step, attempt=$attempt, query=$originalQuery)"
            }
        }
        throw AppFunctionInputRequiredException(
            inputRequests =
                mapOf(
                    "form" to
                        AppFunctionElicitationRequest.Form(
                            instruction = "Which note should be deleted?",
                            responseDataTypeMetadata =
                                AppFunctionStringTypeMetadata(
                                    isNullable = false,
                                    enumValues = setOf("Groceries", "Packing List"),
                                ),
                        )
                ),
            errorMessage = "Form input required",
            requestState =
                PersistableBundle().apply {
                    putString("step", "disambiguate")
                    putInt("attempt", 1)
                    putStringArray("candidates", arrayOf("Groceries", "Packing List"))
                    putPersistableBundle(
                        "nested",
                        PersistableBundle().apply { putString("originalQuery", query) },
                    )
                },
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun requestPendingActionElicitation(request: ExecuteAppFunctionRequest): String {
        if (
            request.inputResponses["pending_action"]
                is AppFunctionElicitationResponse.ActionFinished
        ) {
            return "Action finished"
        }
        throw AppFunctionInputRequiredException(
            inputRequests =
                mapOf(
                    "pending_action" to
                        AppFunctionElicitationRequest.PendingAction(
                            displayMessage = "Open test app to confirm",
                            pendingIntent =
                                PendingIntent.getActivity(
                                    this,
                                    0,
                                    Intent(),
                                    PendingIntent.FLAG_IMMUTABLE,
                                ),
                        )
                ),
            errorMessage = "Pending action required",
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false) internal fun voidFunction() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun createNoteSimple(createNoteParams: CreateNoteParams): Note {
        return Note(
            title = createNoteParams.title,
            content = createNoteParams.content,
            owner = createNoteParams.owner,
            attachments = createNoteParams.attachments,
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    fun updateNote(updateNoteParams: UpdateNoteParams): Note {
        return Note(
            title =
                (updateNoteParams.title?.value ?: "DefaultTitle") +
                    "_" +
                    (updateNoteParams.nullableTitle?.value ?: "DefaultTitle"),
            content =
                (updateNoteParams.content?.value ?: listOf("DefaultContent")) +
                    (updateNoteParams.nullableContent?.value ?: listOf("DefaultContent")),
            owner = Owner("test"),
            attachments = updateNoteParams.attachments?.value ?: emptyList(),
            modifiedTime = updateNoteParams.modifiedTime?.value,
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun getOpenableNote(createNoteParams: CreateNoteParams): OpenableNote {
        return OpenableNote(
            title = createNoteParams.title,
            content = createNoteParams.content,
            owner = createNoteParams.owner,
            attachments = createNoteParams.attachments,
            intentToOpen =
                PendingIntent.getActivity(this, 0, Intent(), PendingIntent.FLAG_IMMUTABLE),
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun echoClassWithOptionalValues(
        classWithOptionalValues: ClassWithOptionalValues
    ): ClassWithOptionalValues {
        return classWithOptionalValues
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun enumValueFunction(
        @AppFunctionIntValueConstraint(enumValues = [0, 1]) intEnum: Int,
        @AppFunctionStringValueConstraint(enumValues = ["A", "B"]) stringEnum: String,
        intEnumSerializable: IntEnumSerializable? = null,
    ) {
        throw UnsupportedOperationException("Not implemented")
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun echoFunctionWithOptionalParameters(
        // Int
        optionalNonNullInt: Int = 1,
        optionalNullableInt: Int? = 1,
        // Long
        optionalNonNullLong: Long = 2L,
        optionalNullableLong: Long? = 2L,
        // Boolean
        optionalNonNullBoolean: Boolean = false,
        optionalNullableBoolean: Boolean? = false,
        // Float
        optionalNonNullFloat: Float = 3.0f,
        optionalNullableFloat: Float? = 3.0f,
        // Double
        optionalNonNullDouble: Double = 4.0,
        optionalNullableDouble: Double? = 4.0,
        // String
        optionalNullableString: String? = "Default String",
        // Serializable
        optionalNullableSerializable: Owner? = Owner("Default Owner"),
        // Proxy (using LocalDateTime as an example)
        optionalNullableProxySerializable: LocalDateTime? = LocalDateTime.now(),
        // IntArray
        optionalNonNullIntArray: IntArray = intArrayOf(1),
        optionalNullableIntArray: IntArray? = intArrayOf(1),
        // LongArray
        optionalNonNullLongArray: LongArray = longArrayOf(2L),
        optionalNullableLongArray: LongArray? = longArrayOf(2L),
        // BooleanArray
        optionalNonNullBooleanArray: BooleanArray = booleanArrayOf(false),
        optionalNullableBooleanArray: BooleanArray? = booleanArrayOf(false),
        // FloatArray
        optionalNonNullFloatArray: FloatArray = floatArrayOf(3.0f),
        optionalNullableFloatArray: FloatArray? = floatArrayOf(3.0f),
        // DoubleArray
        optionalNonNullDoubleArray: DoubleArray = doubleArrayOf(4.0),
        optionalNullableDoubleArray: DoubleArray? = doubleArrayOf(4.0),
        // ByteArray
        optionalNonNullByteArray: ByteArray = byteArrayOf(5),
        optionalNullableByteArray: ByteArray? = byteArrayOf(5),
        // List<String>
        optionalNonNullListString: List<String> = listOf("Default String"),
        optionalNullableListString: List<String>? = listOf("Default String"),
        // List of Serializable
        optionalNonNullSerializableList: List<Owner> = listOf(Owner("Default Owner")),
        optionalNullableSerializableList: List<Owner>? = listOf(Owner("Default Owner")),
        // List of Proxy
        optionalNonNullProxySerializableList: List<LocalDateTime> = listOf(LocalDateTime.now()),
        optionalNullableProxySerializableList: List<LocalDateTime>? = listOf(LocalDateTime.now()),
    ): ClassWithOptionalValues {
        return ClassWithOptionalValues(
            optionalNonNullInt = optionalNonNullInt,
            optionalNullableInt = optionalNullableInt,
            optionalNonNullLong = optionalNonNullLong,
            optionalNullableLong = optionalNullableLong,
            optionalNonNullBoolean = optionalNonNullBoolean,
            optionalNullableBoolean = optionalNullableBoolean,
            optionalNonNullFloat = optionalNonNullFloat,
            optionalNullableFloat = optionalNullableFloat,
            optionalNonNullDouble = optionalNonNullDouble,
            optionalNullableDouble = optionalNullableDouble,
            optionalNullableString = optionalNullableString,
            optionalNullableSerializable = optionalNullableSerializable,
            optionalNullableProxySerializable = optionalNullableProxySerializable,
            optionalNonNullIntArray = optionalNonNullIntArray,
            optionalNullableIntArray = optionalNullableIntArray,
            optionalNonNullLongArray = optionalNonNullLongArray,
            optionalNullableLongArray = optionalNullableLongArray,
            optionalNonNullBooleanArray = optionalNonNullBooleanArray,
            optionalNullableBooleanArray = optionalNullableBooleanArray,
            optionalNonNullFloatArray = optionalNonNullFloatArray,
            optionalNullableFloatArray = optionalNullableFloatArray,
            optionalNonNullDoubleArray = optionalNonNullDoubleArray,
            optionalNullableDoubleArray = optionalNullableDoubleArray,
            optionalNonNullByteArray = optionalNonNullByteArray,
            optionalNullableByteArray = optionalNullableByteArray,
            optionalNonNullListString = optionalNonNullListString,
            optionalNullableListString = optionalNullableListString,
            optionalNonNullSerializableList = optionalNonNullSerializableList,
            optionalNullableSerializableList = optionalNullableSerializableList,
            optionalNonNullProxySerializableList = optionalNonNullProxySerializableList,
            optionalNullableProxySerializableList = optionalNullableProxySerializableList,
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun getFilesData(): FilesData {
        return FilesData(
            readOnlyUri =
                AppFunctionUriGrant(
                    uri =
                        Uri.parse(
                            "content://androidx.appfunctions.integration.testapp.provider/read_only_test_file.txt"
                        ),
                    modeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
                ),
            writeOnlyUri =
                AppFunctionUriGrant(
                    uri =
                        Uri.parse(
                            "content://androidx.appfunctions.integration.testapp.provider/write_only_test_file.txt"
                        ),
                    modeFlags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                ),
            readWriteUri =
                AppFunctionUriGrant(
                    uri =
                        Uri.parse(
                            "content://androidx.appfunctions.integration.testapp.provider/read_write_test_file.txt"
                        ),
                    modeFlags =
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                ),
            persistReadWriteUri =
                AppFunctionUriGrant(
                    uri =
                        Uri.parse(
                            "content://androidx.appfunctions.integration.testapp.provider/persist_read_write_test_file.txt"
                        ),
                    modeFlags =
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
                ),
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal suspend fun longRunningFunction(): String {
        delay(500)
        return "Completed"
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @Deprecated("deprecatedFunction is deprecated")
    internal fun deprecatedFunction() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false, isEnabled = false)
    internal fun functionDisabledByDefault() {}

    @AppFunctionDeclaration(isDescribedByKDoc = false, isEnabled = true)
    internal fun functionEnabledByDefault() {}

    /**
     * Create a note.
     *
     * @param parameters The parameters.
     * @param tag The optional tag.
     * @return [androidx.appfunction.integration.test.sharedschema.CreateNoteAppFunction.Response]
     *   as response.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    override suspend fun createNote(
        parameters: CreateNoteAppFunction.Parameters,
        tag: String?,
    ): CreateNoteAppFunction.Response {
        return CreateNoteAppFunction.Response(
            AppFunctionNote(id = "testId", title = parameters.title),
            tag = tag,
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false, isEnabled = false)
    override suspend fun createNoteDisabled(
        parameters: CreateNoteAppFunction.Parameters,
        tag: String?,
    ): CreateNoteAppFunction.Response {
        return CreateNoteAppFunction.Response(
            AppFunctionNote(id = "testId", title = parameters.title),
            tag = tag,
        )
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    override fun schemaFunctionWithRequest(
        request: ExecuteAppFunctionRequest,
        input: String,
    ): String {
        return "${request.functionIdentifier}:$input"
    }

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun oneOfFunction(oneOfList: List<OneOfSealedInterface>) = oneOfList.map {
        OneOfSealedNestedSerializable(sealedInterface = it)
    }

    // TODO: b/542935459 - Add additional integration tests for multiple allowed URI schemes
    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun echoUriWithConstraint(
        @AppFunctionUriValueConstraint(allowedSchemes = ["content"]) uriParam: Uri
    ): Uri = uriParam

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun echoStringWithConstraint(
        @AppFunctionStringValueConstraint(
            patternMatchers =
                [AppFunctionPatternMatcher("[a-z]+", PatternMatcher.PATTERN_ADVANCED_GLOB)],
            format = "custom",
        )
        stringParam: String
    ): String = stringParam

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    internal fun textResourceFunction(text: String): ResourceFunctionResponse =
        ResourceFunctionResponse(
            stringValue = text,
            resources = listOf(AppFunctionTextResource(mimeType = "text/plain", content = text)),
        )

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionAccessLevel(
        level = AppFunctionMetadata.ACCESS_LEVEL_SELF,
        isCompatEnforcementEnabled = true,
    )
    internal fun selfAccessFunction(): String = "self_success"

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionAccessLevel(
        level = AppFunctionMetadata.ACCESS_LEVEL_SYSTEM,
        isCompatEnforcementEnabled = true,
    )
    internal fun systemAccessFunction(): String = "system_success"

    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionAccessLevel(
        AppFunctionMetadata.ACCESS_LEVEL_SELF,
        isCompatEnforcementEnabled = false,
    )
    internal fun selfAccessDisabledCompatFunction(): String = "self_disabled_compat_success"

    @SuppressLint("RestrictedApiAndroidX")
    @AppFunctionDeclaration(isDescribedByKDoc = false)
    @AppFunctionBehaviorHints(
        isReadOnly = true,
        isDestructive = true,
        isIdempotent = false,
        isOpenWorld = true,
        isSelfConfirming = false,
    )
    internal fun behaviorHintsFunction(): String = "behavior_hints_success"
}
