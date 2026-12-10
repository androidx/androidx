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

package androidx.appfunctions.evaluation.internal

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.ExecuteAppFunctionResponse.Success.Companion.PROPERTY_RETURN_VALUE
import androidx.appfunctions.metadata.AppFunctionArrayTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBooleanTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBytesTypeMetadata
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.AppFunctionDoubleTypeMetadata
import androidx.appfunctions.metadata.AppFunctionFloatTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionLongTypeMetadata
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import androidx.appfunctions.metadata.AppFunctionPackageMetadata
import androidx.appfunctions.metadata.AppFunctionParameterMetadata
import androidx.appfunctions.metadata.AppFunctionReferenceTypeMetadata
import androidx.appfunctions.metadata.AppFunctionResponseMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// Builders shared by the tests of this package. They only assemble values; anything a test
// asserts on is spelled out in the test itself.

/** Package of the AppFunctions built by [appFunction]. */
internal const val TEST_PACKAGE = "com.example.notes"

// ---------------------------------------------------------------------------------------------
// JSON
// ---------------------------------------------------------------------------------------------

/** Parses [text] as a JSON object. */
internal fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

/** Parses [text] as any JSON value. */
internal fun jsonValue(text: String): JsonElement = Json.parseToJsonElement(text)

// ---------------------------------------------------------------------------------------------
// AppFunction metadata
// ---------------------------------------------------------------------------------------------

/**
 * Metadata of the AppFunction [id] in [TEST_PACKAGE].
 *
 * @param returns type of the return value
 * @param components shared data types that [AppFunctionReferenceTypeMetadata] refers to, by name
 */
internal fun appFunction(
    id: String,
    vararg parameters: AppFunctionParameterMetadata,
    returns: AppFunctionDataTypeMetadata = AppFunctionUnitTypeMetadata(),
    components: Map<String, AppFunctionDataTypeMetadata> = emptyMap(),
    description: String = "",
): AppFunctionMetadata =
    AppFunctionMetadata(
        name = AppFunctionName(packageName = TEST_PACKAGE, functionIdentifier = id),
        schema = null,
        parameters = parameters.toList(),
        response = AppFunctionResponseMetadata(valueType = returns),
        packageMetadata =
            AppFunctionPackageMetadata(
                packageName = TEST_PACKAGE,
                components = AppFunctionComponentsMetadata(components),
            ),
        description = description,
    )

/** An optional parameter, unless [isRequired] is set. */
internal fun parameter(
    name: String,
    type: AppFunctionDataTypeMetadata,
    isRequired: Boolean = false,
    description: String = "",
): AppFunctionParameterMetadata =
    AppFunctionParameterMetadata(
        name = name,
        isRequired = isRequired,
        dataType = type,
        description = description,
    )

internal fun stringType(
    isNullable: Boolean = false,
    description: String = "",
): AppFunctionStringTypeMetadata =
    AppFunctionStringTypeMetadata(isNullable = isNullable, description = description)

internal fun intType(isNullable: Boolean = false): AppFunctionIntTypeMetadata =
    AppFunctionIntTypeMetadata(isNullable = isNullable)

internal fun longType(isNullable: Boolean = false): AppFunctionLongTypeMetadata =
    AppFunctionLongTypeMetadata(isNullable = isNullable)

internal fun floatType(isNullable: Boolean = false): AppFunctionFloatTypeMetadata =
    AppFunctionFloatTypeMetadata(isNullable = isNullable)

internal fun doubleType(isNullable: Boolean = false): AppFunctionDoubleTypeMetadata =
    AppFunctionDoubleTypeMetadata(isNullable = isNullable)

internal fun booleanType(isNullable: Boolean = false): AppFunctionBooleanTypeMetadata =
    AppFunctionBooleanTypeMetadata(isNullable = isNullable)

internal fun bytesType(isNullable: Boolean = false): AppFunctionBytesTypeMetadata =
    AppFunctionBytesTypeMetadata(isNullable = isNullable)

internal fun arrayType(
    itemType: AppFunctionDataTypeMetadata,
    isNullable: Boolean = false,
): AppFunctionArrayTypeMetadata =
    AppFunctionArrayTypeMetadata(itemType = itemType, isNullable = isNullable)

/** An object type whose properties are all optional, unless named in [required]. */
internal fun objectType(
    qualifiedName: String,
    properties: Map<String, AppFunctionDataTypeMetadata>,
    required: List<String> = emptyList(),
    isNullable: Boolean = false,
    description: String = "",
): AppFunctionObjectTypeMetadata =
    AppFunctionObjectTypeMetadata(
        properties = properties,
        required = required,
        qualifiedName = qualifiedName,
        isNullable = isNullable,
        description = description,
    )

/** A reference to the shared data type [name] of the function's components. */
internal fun referenceType(
    name: String,
    isNullable: Boolean = false,
    description: String = "",
): AppFunctionReferenceTypeMetadata =
    AppFunctionReferenceTypeMetadata(
        referenceDataType = name,
        isNullable = isNullable,
        description = description,
    )

// ---------------------------------------------------------------------------------------------
// Requests, responses and turns. These hold AppFunctionData, so they need Robolectric.
// ---------------------------------------------------------------------------------------------

/** A successful response of [function], whose return value [setReturnValue] sets. */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun successOf(
    function: AppFunctionMetadata,
    setReturnValue: AppFunctionData.Builder.(key: String) -> Unit,
): ExecuteAppFunctionResponse.Success {
    val builder = AppFunctionData.Builder(function.response, function.packageMetadata.components)
    builder.setReturnValue(PROPERTY_RETURN_VALUE)
    return ExecuteAppFunctionResponse.Success(builder.build())
}
