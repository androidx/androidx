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

package androidx.appfunctions.testing.internal

import android.app.AppInteractionSession
import android.app.appfunctions.AppFunctionActivityId
import android.app.appfunctions.AppFunctionRegistration
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionActivityState
import androidx.appfunctions.AppFunctionFunctionNotFoundException
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.RegisterAppFunctionRequest
import androidx.appfunctions.internal.AppFunctionManagerApi
import androidx.appfunctions.metadata.AppFunctionMetadata

@OptIn(ExperimentalAppFunctionsApi::class)
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class FakeAppFunctionManagerApi(
    private val context: Context,
    private val appFunctionReader: FakeAppFunctionReader,
    private val metadataProvider: XmlAppFunctionMetadataProvider,
) : AppFunctionManagerApi {
    override suspend fun executeAppFunction(
        request: ExecuteAppFunctionRequest,
        functionMetadata: AppFunctionMetadata,
    ): ExecuteAppFunctionResponse {
        val serviceClassContainingFunction =
            metadataProvider.getServiceClassForFunction(request.functionIdentifier)
                ?: throw AppFunctionFunctionNotFoundException(
                    "No function found with identifier: ${request.functionIdentifier} in package ${request.targetPackageName}"
                )
        return AppFunctionServiceUtils.executeFunction(
            context = context,
            serviceClass = serviceClassContainingFunction,
            request = request,
            functionMetadata = functionMetadata,
        )
    }

    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    override suspend fun executeAppFunction(
        appInteractionSession: AppInteractionSession,
        request: ExecuteAppFunctionRequest,
        functionMetadata: AppFunctionMetadata,
    ): ExecuteAppFunctionResponse {
        return executeAppFunction(request, functionMetadata)
    }

    override suspend fun isAppFunctionEnabled(packageName: String, functionId: String): Boolean =
        appFunctionReader
            .getAppFunctionStates(listOf(AppFunctionName(packageName, functionId)))
            .singleOrNull()
            ?.isEnabled
            ?: throw AppFunctionFunctionNotFoundException(
                "No function found with id: $functionId under package: $packageName"
            )

    override suspend fun setAppFunctionEnabled(functionId: String, newEnabledState: Int) {
        val appFunctionStaticAndRuntimeMetadata =
            appFunctionReader.getAppFunctionStaticAndRuntimeMetadata(
                context.packageName,
                functionId,
            ) ?: throw IllegalArgumentException("Function $functionId does not exist")

        appFunctionReader.setAppFunctionStaticAndRuntimeMetadata(
            context.packageName,
            appFunctionStaticAndRuntimeMetadata.copy(
                runtimeMetadata =
                    appFunctionStaticAndRuntimeMetadata.runtimeMetadata.copy(
                        enabled = newEnabledState
                    )
            ),
        )
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    override suspend fun getAppFunctionActivityStates(
        activityIds: Set<AppFunctionActivityId>
    ): List<AppFunctionActivityState> {
        throw UnsupportedOperationException(
            "Dynamic registration is not supported in testing fake yet"
        )
    }

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    override fun registerAppFunctions(
        requests: List<RegisterAppFunctionRequest>
    ): AppFunctionRegistration {
        throw UnsupportedOperationException(
            "Dynamic registration is not supported in testing fake yet"
        )
    }
}
