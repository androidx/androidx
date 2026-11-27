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

package androidx.appfunctions.evaluation

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.ADD_NUMBERS_ID
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.CREATE_NOTE_ID
import androidx.appfunctions.evaluation.BaseEvaluationTestAppFunctionService.Companion.DELETE_ALL_NOTES_ID
import androidx.appfunctions.metadata.AppFunctionMetadata

/**
 * Builds [ExecuteAppFunctionRequest]s to the AppFunctions of
 * [BaseEvaluationTestAppFunctionService].
 *
 * @param appFunctionManager [AppFunctionManager] of the app under test, which describes the
 *   parameters of the functions
 * @param packageName package of the app under test
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class TestAppFunctionRequests(
    private val appFunctionManager: AppFunctionManager,
    private val packageName: String,
) {
    /** A request to add [a] and [b]. */
    suspend fun addNumbers(a: Int, b: Int): ExecuteAppFunctionRequest =
        request(ADD_NUMBERS_ID) { setInt("a", a).setInt("b", b) }

    /** A request to create a note with [title]. */
    suspend fun createNote(title: String): ExecuteAppFunctionRequest =
        request(CREATE_NOTE_ID) { setString("title", title) }

    /** A request to delete every note. */
    fun deleteAllNotes(): ExecuteAppFunctionRequest =
        ExecuteAppFunctionRequest(
            targetPackageName = packageName,
            functionIdentifier = DELETE_ALL_NOTES_ID,
            functionParameters = AppFunctionData.EMPTY,
        )

    /** A request to [functionId] with the arguments that [setArguments] sets. */
    private suspend fun request(
        functionId: String,
        setArguments: AppFunctionData.Builder.() -> AppFunctionData.Builder,
    ): ExecuteAppFunctionRequest {
        val function = findFunction(functionId)
        return ExecuteAppFunctionRequest(
            targetPackageName = packageName,
            functionIdentifier = functionId,
            functionParameters =
                AppFunctionData.Builder(function.parameters, function.packageMetadata.components)
                    .setArguments()
                    .build(),
        )
    }

    private suspend fun findFunction(functionId: String): AppFunctionMetadata =
        appFunctionManager.searchAppFunctions(AppFunctionSearchSpec()).single {
            it.id == functionId
        }
}
