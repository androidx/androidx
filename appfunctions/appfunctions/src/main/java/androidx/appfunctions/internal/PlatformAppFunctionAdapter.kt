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

package androidx.appfunctions.internal

import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunction
import androidx.appfunctions.AppFunctionAppUnknownException
import androidx.appfunctions.AppFunctionCancelledException
import androidx.appfunctions.AppFunctionException
import androidx.appfunctions.AppFunctionFunctionNotFoundException
import androidx.appfunctions.AppFunctionInputRequiredException
import androidx.appfunctions.ExecuteAppFunctionRequest.Companion.toCompatExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.ExperimentalAppFunctionsApi
import androidx.appfunctions.RegisterAppFunctionRequest
import java.util.concurrent.Executor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Extension functions to adapt platform AppFunction types. */
@OptIn(DelicateCoroutinesApi::class, ExperimentalAppFunctionsApi::class)
@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
internal fun AppFunction.toPlatformAppFunction(
    appFunctionReader: AppFunctionReader,
    executor: Executor,
    context: Context,
    requestStateSealer: RequestStateSealer = Dependencies.requestStateSealer,
): android.app.appfunctions.AppFunction {
    return object : android.app.appfunctions.AppFunction {
        override fun onExecuteAppFunction(
            request: android.app.appfunctions.ExecuteAppFunctionRequest,
            cancellationSignal: CancellationSignal,
            callback:
                OutcomeReceiver<
                    android.app.appfunctions.ExecuteAppFunctionResponse,
                    android.app.appfunctions.AppFunctionException,
                >,
        ) {
            val delegateSignal = CancellationSignal()
            // We use GlobalScope here because AppFunction is a callback-based API with no
            // parent coroutine context or lifecycle scope to bind to. This is safe because the
            // metadata fetch is a short-lived operation.
            //
            // We use CoroutineStart.ATOMIC to guarantee the coroutine actually starts executing
            // its block even if it gets cancelled while queued. This ensures the OutcomeReceiver
            // is never dropped silently, preventing OS-level memory leaks. ensureActive()
            // triggers the CancellationException immediately if it was already cancelled.
            //
            // Consider using a separate executor in case there are performance issues with querying
            // metadata on the provided executor.
            val executionJob =
                GlobalScope.launch(
                    executor.asCoroutineDispatcher(),
                    start = CoroutineStart.ATOMIC,
                ) {
                    try {
                        ensureActive()
                        val functionMetadata =
                            appFunctionReader.getAppFunctionMetadata(
                                request.functionIdentifier,
                                request.targetPackageName,
                            )
                                ?: throw AppFunctionFunctionNotFoundException(
                                    "Function ${request.functionIdentifier} not found in " +
                                        "package ${request.targetPackageName}"
                                )
                        CallerAccessVerifier.verifyCallerAccess(
                            context = context,
                            metadata = functionMetadata,
                            extras = request.extras,
                        )
                        val compatRequest =
                            request
                                .toCompatExecuteAppFunctionRequest(functionMetadata)
                                .unsealRequestStateIfNeeded(requestStateSealer)
                        onExecuteAppFunction(compatRequest, delegateSignal) { response ->
                            when (response) {
                                is ExecuteAppFunctionResponse.Success -> {
                                    callback.onResult(
                                        response.toPlatformExecuteAppFunctionResponse()
                                    )
                                }
                                is ExecuteAppFunctionResponse.Error -> {
                                    val inputRequired =
                                        response.error as? AppFunctionInputRequiredException
                                    if (inputRequired?.unsealedRequestState != null) {
                                        // Dispatch back onto executor because the dynamic function
                                        // may invoke this callback on the main thread, and sealing
                                        // performs Keystore IPC. Use ATOMIC so callback.onError is
                                        // still invoked even if executor rejects the task.
                                        GlobalScope.launch(
                                            executor.asCoroutineDispatcher(),
                                            start = CoroutineStart.ATOMIC,
                                        ) {
                                            val error =
                                                inputRequired.sealRequestStateIfNeeded(
                                                    sealer = requestStateSealer,
                                                    functionIdentifier =
                                                        compatRequest.functionIdentifier,
                                                    functionParameters =
                                                        compatRequest.functionParameters,
                                                )
                                            callback.onError(error.toPlatformClass())
                                        }
                                    } else {
                                        callback.onError(response.error.toPlatformClass())
                                    }
                                }
                            }
                        }
                    } catch (throwable: Throwable) {
                        val compatException =
                            when (throwable) {
                                is CancellationException ->
                                    AppFunctionCancelledException(throwable.message)
                                is AppFunctionException -> throwable
                                else -> AppFunctionAppUnknownException(throwable.message)
                            }
                        callback.onError(compatException.toPlatformClass())
                    }
                }

            cancellationSignal.setOnCancelListener {
                delegateSignal.cancel()
                executionJob.cancel()
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
@OptIn(ExperimentalAppFunctionsApi::class)
internal fun RegisterAppFunctionRequest.toPlatformRegisterAppFunctionRequest(
    appFunctionReader: AppFunctionReader,
    context: Context,
): android.app.appfunctions.RegisterAppFunctionRequest {
    return android.app.appfunctions.RegisterAppFunctionRequest(
        functionIdentifier,
        executor,
        appFunction.toPlatformAppFunction(appFunctionReader, executor, context),
    )
}
