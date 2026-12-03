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

package androidx.appfunctions

import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.util.Log
import androidx.annotation.CallSuper
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.appfunctions.internal.AppFunctionInventoryProvider
import androidx.appfunctions.internal.AppFunctionLibraryConfiguration.isLoggingEnabled
import androidx.appfunctions.internal.AppFunctionMetadataUtils.getAppFunctionMetadata
import androidx.appfunctions.internal.CallerAccessVerifier
import androidx.appfunctions.internal.Constants.APP_FUNCTIONS_TAG
import androidx.appfunctions.internal.Dependencies
import androidx.appfunctions.internal.RequestStateSealer
import androidx.appfunctions.metadata.AppFunctionMetadata
import com.android.extensions.appfunctions.AppFunctionException as ExtensionAppFunctionException
import com.android.extensions.appfunctions.AppFunctionService
import com.android.extensions.appfunctions.ExecuteAppFunctionRequest as ExtensionExecuteAppFunctionRequest
import com.android.extensions.appfunctions.ExecuteAppFunctionResponse as ExtensionExecuteAppFunctionResponse
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Abstract base class to provide app functions to the system for
 * [Build.VERSION_CODES.UPSIDE_DOWN_CAKE] through [Build.VERSION_CODES.BAKLAVA] (inclusive), if the
 * AppFunctions extensions library is available on the device.
 *
 * This class wraps [com.android.extensions.appfunctions.AppFunctionService] functionalities and
 * provides an API that uses `androidx.appfunctions` classes.
 *
 * Include the following in the manifest:
 * ```
 * <service
 *     android:name=".YourService"
 *     android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
 *      <intent-filter>
 *          <action android:name="android.app.appfunctions.AppFunctionService" />
 *      </intent-filter>
 * </service>
 * ```
 *
 * ### Support multiple Android versions
 *
 * Prior to [Build.VERSION_CODES.CINNAMON_BUN], an app can declare only a single service that
 * handles the `"android.app.appfunctions.AppFunctionService"` intent action. Consequently, if your
 * app needs to provide both an extension service and a platform service (for example, to support
 * both [Build.VERSION_CODES.VANILLA_ICE_CREAM] and [Build.VERSION_CODES.BAKLAVA]), you **must**
 * conditionally enable the appropriate service based on the device's SDK version.
 *
 * For example:
 * ```xml
 * <!-- Expose the extension service when the SDK level is below 36 -->
 * <service android:name=".ExtensionService"
 *     android:enabled="@bool/enableExtensionAppFunctionService"
 *     android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
 *     <intent-filter>
 *         <action android:name="android.app.appfunctions.AppFunctionService" />
 *     </intent-filter>
 * </service>
 *
 * <!-- Expose the platform service when the SDK level is 36 or higher -->
 * <service android:name=".PlatformService"
 *     android:enabled="@bool/enablePlatformAppFunctionService"
 *     android:permission="android.permission.BIND_APP_FUNCTION_SERVICE">
 *     <intent-filter>
 *         <action android:name="android.app.appfunctions.AppFunctionService" />
 *     </intent-filter>
 * </service>
 * ```
 *
 * @see [com.android.extensions.appfunctions.AppFunctionService]
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
// com.android.extensions.appfunctions.AppFunctionService is not a public API,
// ExtensionsAppFunctionService exposes its interface as a Jetpack API.
@Suppress("HiddenSuperclass")
public abstract class ExtensionsAppFunctionService :
    AppFunctionService(), AppFunctionInventoryProvider {
    private lateinit var workerExecutor: ExecutorService
    private lateinit var workerCoroutineScope: CoroutineScope
    internal var requestStateSealer: RequestStateSealer = Dependencies.requestStateSealer

    /**
     * Implements [AppFunctionService.onExecuteFunction] and delegates the execution to
     * [onExecuteFunction] when called by the system.
     *
     * @param request The function execution request.
     * @param callingPackage The package name of the app that is requesting the execution. It is
     *   strongly recommended that you do not alter your function’s behavior based on this value.
     *   Your function should behave consistently for all callers to ensure a predictable
     *   experience.
     * @param cancellationSignal A signal to cancel the execution.
     * @param callback A callback to report back the result or error.
     */
    @OptIn(DelicateCoroutinesApi::class)
    final override fun onExecuteFunction(
        request: ExtensionExecuteAppFunctionRequest,
        callingPackage: String,
        cancellationSignal: CancellationSignal,
        callback:
            OutcomeReceiver<ExtensionExecuteAppFunctionResponse, ExtensionAppFunctionException>,
    ) {
        // Create a delegator cancellation signal to ensure that it would propagate to
        // [executeFunction] for subclass to receive too.
        val delegateCancellationSignal = CancellationSignal()
        // Just delegate to the suspend version
        val functionExecutionJob = workerCoroutineScope.launch {
            val appFunctionMetadata =
                getAppFunctionMetadata(
                    this@ExtensionsAppFunctionService,
                    resolveInventory(),
                    request.functionIdentifier,
                )
            if (appFunctionMetadata == null) {
                callback.onError(
                    AppFunctionFunctionNotFoundException(
                            "No function found with identifier: " +
                                "${request.functionIdentifier} in package: " +
                                this@ExtensionsAppFunctionService.packageName
                        )
                        .toPlatformExtensionsClass()
                )
                return@launch
            }
            try {
                CallerAccessVerifier.verifyCallerAccess(
                    context = this@ExtensionsAppFunctionService,
                    metadata = appFunctionMetadata,
                    extras = request.extras,
                )
            } catch (e: AppFunctionDeniedException) {
                callback.onError(e.toPlatformExtensionsClass())
                return@launch
            }
            val compatRequest =
                try {
                    ExecuteAppFunctionRequest.fromPlatformExtensionClass(
                            request,
                            appFunctionMetadata,
                        )
                        .unsealRequestStateIfNeeded(requestStateSealer)
                } catch (e: AppFunctionInvalidArgumentException) {
                    callback.onError(e.toPlatformExtensionsClass())
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (isLoggingEnabled) {
                        Log.w(APP_FUNCTIONS_TAG, "Failed to prepare execute request", e)
                    }
                    callback.onError(
                        AppFunctionAppUnknownException(e.message).toPlatformExtensionsClass()
                    )
                    return@launch
                }
            this@ExtensionsAppFunctionService.mainExecutor.execute {
                onExecuteFunction(
                    compatRequest,
                    appFunctionMetadata,
                    delegateCancellationSignal,
                ) { response ->
                    when (response) {
                        is ExecuteAppFunctionResponse.Success -> {
                            response.grantUriAccess(
                                context = this@ExtensionsAppFunctionService,
                                callingPackageName = callingPackage,
                            )
                            callback.onResult(response.toPlatformExtensionClass())
                        }
                        is ExecuteAppFunctionResponse.Error -> {
                            val inputRequired = response.error as? AppFunctionInputRequiredException
                            if (inputRequired?.unsealedRequestState != null) {
                                // Switch to worker thread as sealing is expensive. Use ATOMIC so
                                // callback.onError is still invoked even if workerCoroutineScope
                                // is cancelled before the coroutine starts.
                                workerCoroutineScope.launch(start = CoroutineStart.ATOMIC) {
                                    val error =
                                        if (isActive) {
                                            inputRequired.sealRequestStateIfNeeded(
                                                sealer = requestStateSealer,
                                                functionIdentifier =
                                                    compatRequest.functionIdentifier,
                                                functionParameters =
                                                    compatRequest.functionParameters,
                                            )
                                        } else {
                                            AppFunctionCancelledException(
                                                "ExtensionsAppFunctionService destroyed before " +
                                                    "sealing request state"
                                            )
                                        }
                                    callback.onError(error.toPlatformExtensionsClass())
                                }
                            } else {
                                callback.onError(response.error.toPlatformExtensionsClass())
                            }
                        }
                    }
                }
            }
        }
        // Handle cancellation
        cancellationSignal.setOnCancelListener {
            delegateCancellationSignal.cancel()
            functionExecutionJob.cancel()
        }
    }

    /**
     * Called by the system following an [AppFunctionManager.executeAppFunction] call that targets
     * an app function identifier referenced by the XML asset associated with this service.
     *
     * You can determine which function to execute using
     * [ExecuteAppFunctionRequest.functionIdentifier]. This allows your service to route the
     * incoming request to the appropriate logic for handling the specific function. See
     * [ExecuteAppFunctionRequest] for how to retrieve the function's arguments.
     *
     * This method is always triggered in the main thread. You should run heavy tasks on a worker
     * thread and dispatch the result with the given callback. You should always report back the
     * result using the callback, no matter if the execution was successful or not.
     *
     * The implementation should try to respect the provided [CancellationSignal], if possible.
     *
     * @param request The function execution request.
     * @param metadata The target function's [AppFunctionMetadata].
     * @param cancellationSignal A signal to cancel the execution.
     * @param callback A callback to report back the result or error.
     */
    @MainThread
    public abstract fun onExecuteFunction(
        request: ExecuteAppFunctionRequest,
        metadata: AppFunctionMetadata,
        cancellationSignal: CancellationSignal,
        callback: Consumer<ExecuteAppFunctionResponse>,
    )

    /**
     * Implementing class can override this method to perform setup but should always call the
     * superclass implementation.
     */
    @CallSuper
    override fun onCreate() {
        super.onCreate()
        workerExecutor = Executors.newSingleThreadExecutor()
        workerCoroutineScope =
            CoroutineScope(SupervisorJob() + workerExecutor.asCoroutineDispatcher())
    }

    /**
     * Implementing class can override this method to perform cleanup but should always call the
     * superclass implementation.
     */
    @CallSuper
    override fun onDestroy() {
        workerCoroutineScope.cancel()
        workerExecutor.shutdown()
        super.onDestroy()
    }

    internal companion object {
        // Hack to suppress InterfaceConstant lint in the base class.
        @SuppressWarnings("InterfaceConstant")
        const val SERVICE_INTERFACE: String = "android.app.appfunctions.AppFunctionService"
    }
}
