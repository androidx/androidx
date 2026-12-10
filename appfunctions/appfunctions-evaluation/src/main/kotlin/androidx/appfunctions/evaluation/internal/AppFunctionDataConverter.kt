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

@file:JvmName("AppFunctionDataConverter")

package androidx.appfunctions.evaluation.internal

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.ExecuteAppFunctionResponse.Success.Companion.PROPERTY_RETURN_VALUE
import androidx.appfunctions.metadata.AppFunctionMetadata
import androidx.appfunctions.metadata.AppFunctionUnitTypeMetadata
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Builds the [ExecuteAppFunctionRequest] for a call to [functionId] with JSON [arguments] validated
 * against [metadata].
 *
 * * A value whose JSON type doesn't match its parameter, a fractional or out-of-range number for an
 *   integer parameter, a missing required parameter, or a value that the parameter's constraints
 *   reject (e.g. an unknown enum value) throws instead of being coerced, dropped, or defaulted.
 * * An argument that isn't a parameter of the function, or a property that the type of an object
 *   parameter doesn't have, throws too.
 *
 * @throws IllegalArgumentException if [arguments] don't match [metadata]
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun jsonObjectToExecuteAppFunctionRequest(
    targetPackageName: String,
    functionId: String,
    arguments: JsonObject,
    metadata: AppFunctionMetadata,
): ExecuteAppFunctionRequest {
    val data = jsonObjectToAppFunctionData(arguments, metadata)
    return ExecuteAppFunctionRequest(
        targetPackageName = targetPackageName,
        functionIdentifier = functionId,
        functionParameters = data,
    )
}

/**
 * Converts an [ExecuteAppFunctionResponse] to JSON using [metadata].
 *
 * * A successful response becomes its return value, or an empty object when the function returns
 *   nothing.
 * * A failed response becomes `{"error": "<message>"}`.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun responseToJson(
    response: ExecuteAppFunctionResponse,
    metadata: AppFunctionMetadata,
): JsonElement =
    when (response) {
        is ExecuteAppFunctionResponse.Success -> returnValueToJson(response.returnValue, metadata)
        is ExecuteAppFunctionResponse.Error -> errorToJson(response)
    }

/**
 * Returns the parameters of [function] with their types resolved, in the order [function] declares
 * them.
 *
 * * A parameter whose [ResolvedDataType.isSupported] is false can't be passed in a call.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun resolveParameters(function: AppFunctionMetadata): List<ResolvedProperty> {
    val resolver = DataTypeResolver(function.packageMetadata.components)
    return function.parameters.map { parameter ->
        ResolvedProperty(
            name = parameter.name,
            type = resolver.resolve(parameter.dataType, useSiteDescription = parameter.description),
            isRequired = parameter.isRequired,
        )
    }
}

/** Converts a failed [response] to `{"error": "<message>"}`. */
internal fun errorToJson(response: ExecuteAppFunctionResponse.Error): JsonObject = buildJsonObject {
    put("error", JsonPrimitive(response.error.errorMessage ?: response.error.toString()))
}

/**
 * Converts JSON [arguments] into the parameters of a function described by [metadata], as
 * [jsonObjectToExecuteAppFunctionRequest] does.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun jsonObjectToAppFunctionData(
    arguments: JsonObject,
    metadata: AppFunctionMetadata,
): AppFunctionData {
    val builder = AppFunctionData.Builder(metadata.parameters, metadata.packageMetadata.components)
    writeProperties(builder, arguments, resolveParameters(metadata), pathPrefix = "")
    return builder.build()
}

/**
 * Converts the parameters set on [data] to a [JsonObject] according to [metadata].
 *
 * * Parameters that aren't set are left out.
 * * Non-finite numbers become strings (`"NaN"`, `"Infinity"`, `"-Infinity"`), bytes become an array
 *   of numbers, and a `Parcelable` becomes its `toString()`.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal fun appFunctionDataToJson(
    data: AppFunctionData,
    metadata: AppFunctionMetadata,
): JsonObject = readProperties(data, resolveParameters(metadata))

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
private fun returnValueToJson(
    returnData: AppFunctionData,
    metadata: AppFunctionMetadata,
): JsonElement {
    val valueType = metadata.response.valueType
    if (
        valueType is AppFunctionUnitTypeMetadata || !returnData.containsKey(PROPERTY_RETURN_VALUE)
    ) {
        return JsonObject(emptyMap())
    }
    val resolver = DataTypeResolver(metadata.packageMetadata.components)
    return resolver.resolve(valueType).read(returnData, PROPERTY_RETURN_VALUE) ?: JsonNull
}
