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

package androidx.appfunctions.compiler.core

import androidx.appfunctions.compiler.core.IntrospectionHelper.ExecuteAppFunctionRequestClass
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSValueParameter

/**
 * Returns `true` if the first parameter of this function is `ExecuteAppFunctionRequest`.
 *
 * Such a parameter is injected by the generated service from `onExecuteFunction` rather than
 * exposed in the function's metadata parameters.
 */
internal fun KSFunctionDeclaration.hasExecuteAppFunctionRequestParameter(): Boolean =
    parameters.firstOrNull()?.type?.isOfType(ExecuteAppFunctionRequestClass.CLASS_NAME) == true

/**
 * Returns the parameters of this function that are exposed as AppFunction input parameters
 * (excluding a leading `ExecuteAppFunctionRequest` parameter if present).
 */
internal fun KSFunctionDeclaration.appFunctionParameters(): List<KSValueParameter> =
    if (hasExecuteAppFunctionRequestParameter()) {
        parameters.drop(1)
    } else {
        parameters
    }
