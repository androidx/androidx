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

import android.app.AppInteractionSession
import android.app.appfunctions.AppFunctionActivityId
import android.app.appfunctions.AppFunctionManager as PlatformAppFunctionManager
import android.app.appfunctions.AppFunctionRegistration
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserManager
import androidx.annotation.DoNotInline
import androidx.annotation.IntDef
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import androidx.annotation.RestrictTo
import androidx.annotation.VisibleForTesting
import androidx.appfunctions.internal.AppFunctionManagerApi
import androidx.appfunctions.internal.AppFunctionReader
import androidx.appfunctions.internal.AppSearchAppFunctionReader
import androidx.appfunctions.internal.Dependencies
import androidx.appfunctions.internal.ExtensionAppFunctionManagerApi
import androidx.appfunctions.internal.PlatformAppFunctionManagerApi
import androidx.appfunctions.internal.PlatformAppFunctionReader
import androidx.appfunctions.internal.findImpl
import androidx.appfunctions.metadata.AppFunctionMetadata
import java.util.concurrent.Executor
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Provides access to interact with App Functions. This is a backward-compatible wrapper for the
 * platform class [android.app.appfunctions.AppFunctionManager].
 */
public class AppFunctionManager
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public constructor(
    private val context: Context,
    @get:VisibleForTesting internal val appFunctionReader: AppFunctionReader,
    private val appFunctionManagerApi: AppFunctionManagerApi,
) {

    /**
     * Checks if [functionId] in the caller's package is enabled.
     *
     * This method matches the platform behavior defined in
     * [android.app.appfunctions.AppFunctionManager.isAppFunctionEnabled].
     *
     * @param functionId The identifier of the app function.
     * @throws IllegalArgumentException If the [functionId] is not available in caller's package.
     */
    // TODO(b/539865222): Remove this API completely after migrating usages.
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public suspend fun isAppFunctionEnabled(functionId: String): Boolean {
        return isAppFunctionEnabled(packageName = context.packageName, functionId = functionId)
    }

    /**
     * Checks if [functionId] in [packageName] is enabled.
     *
     * This method matches the platform behavior defined in
     * [android.app.appfunctions.AppFunctionManager.isAppFunctionEnabled].
     *
     * @param packageName The package name of the owner of [functionId].
     * @param functionId The identifier of the app function.
     * @throws IllegalArgumentException If the [functionId] is not available under [packageName].
     */
    // TODO(b/539865222): Remove this API completely after migrating usages.
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    @RequiresPermission(value = "android.permission.EXECUTE_APP_FUNCTIONS", conditional = true)
    public suspend fun isAppFunctionEnabled(packageName: String, functionId: String): Boolean {
        return appFunctionManagerApi.isAppFunctionEnabled(
            packageName = packageName,
            functionId = functionId,
        )
    }

    /**
     * Sets [newEnabledState] to an app function [functionId] owned by the calling package.
     *
     * This method matches the platform behavior defined in
     * [android.app.appfunctions.AppFunctionManager.setAppFunctionEnabled].
     *
     * @param functionId The identifier of the app function.
     * @param newEnabledState The new state of the app function.
     * @throws IllegalArgumentException If the [functionId] is not available.
     */
    public suspend fun setAppFunctionEnabled(
        functionId: String,
        @EnabledState newEnabledState: Int,
    ) {
        return appFunctionManagerApi.setAppFunctionEnabled(functionId, newEnabledState)
    }

    /**
     * Execute the app function.
     *
     * This method matches the platform behavior defined in
     * [android.app.appfunctions.AppFunctionManager.executeAppFunction].
     *
     * @param request the app function details and the arguments.
     * @return the result of the attempt to execute the function.
     */
    @RequiresPermission(value = "android.permission.EXECUTE_APP_FUNCTIONS", conditional = true)
    public suspend fun executeAppFunction(
        request: ExecuteAppFunctionRequest
    ): ExecuteAppFunctionResponse {
        return executeAppFunctionInternal(request) { functionMetadata ->
            appFunctionManagerApi.executeAppFunction(request, functionMetadata)
        }
    }

    /**
     * Executes the app function with an [AppInteractionSession].
     *
     * This method matches the platform behavior defined in
     * [android.app.appfunctions.AppFunctionManager.executeAppFunction].
     *
     * @param appInteractionSession the app interaction session to associate with the function
     *   execution.
     * @param request the app function details and the arguments.
     * @return the result of the attempt to execute the function.
     * @see android.app.AppInteractionManager.createSession
     */
    @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
    @RequiresPermission(
        anyOf =
            [
                "android.permission.EXECUTE_APP_FUNCTIONS",
                "android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM",
            ],
        conditional = true,
    )
    public suspend fun executeAppFunction(
        appInteractionSession: AppInteractionSession,
        request: ExecuteAppFunctionRequest,
    ): ExecuteAppFunctionResponse {
        return executeAppFunctionInternal(request) { functionMetadata ->
            appFunctionManagerApi.executeAppFunction(
                appInteractionSession,
                request,
                functionMetadata,
            )
        }
    }

    private suspend inline fun executeAppFunctionInternal(
        request: ExecuteAppFunctionRequest,
        executeAppFunctionCall: (AppFunctionMetadata) -> ExecuteAppFunctionResponse,
    ): ExecuteAppFunctionResponse {
        val functionMetadata: AppFunctionMetadata =
            try {
                appFunctionReader.getAppFunctionMetadata(
                    functionId = request.functionIdentifier,
                    packageName = request.targetPackageName,
                )
                    ?: throw AppFunctionFunctionNotFoundException(
                        "App function not found with identifier: ${request.functionIdentifier} under package: ${request.targetPackageName}"
                    )
            } catch (ex: AppFunctionFunctionNotFoundException) {
                return ExecuteAppFunctionResponse.Error(ex)
            } catch (ex: Exception) {
                return ExecuteAppFunctionResponse.Error(
                    AppFunctionSystemUnknownException(
                        "Something went wrong when querying the app function from AppSearch: ${ex.message}"
                    )
                )
            }

        val executeAppFunctionResponse = executeAppFunctionCall(functionMetadata)

        return processResponse(functionMetadata, executeAppFunctionResponse)
    }

    @Suppress("NewApi") // AppFunctionManager is only available when SDK >= 33
    private fun processResponse(
        functionMetadata: AppFunctionMetadata?,
        response: ExecuteAppFunctionResponse,
    ): ExecuteAppFunctionResponse {
        if (response !is ExecuteAppFunctionResponse.Success) {
            return response
        }

        return if (functionMetadata == null) {
            response
        } else {
            ExecuteAppFunctionResponse.Success(
                response.returnValue.replaceSpecWith(
                    functionMetadata.response,
                    functionMetadata.packageMetadata.components,
                )
            )
        }
    }

    /**
     * Observes changes to app functions within packages the caller can query.
     *
     * The returned flow only emits changes that occur after collection starts. Any changes before
     * collection are not reported.
     *
     * An example usage flow is:
     * 1. Start collecting from the [Flow] to monitor app function changes.
     * 2. Call [searchAppFunctions] and [getAppFunctionStates] to get the initial list of app
     *    functions and their states.
     * 3. When receiving [AppFunctionsChangeEvent.MetadataChanged], call [searchAppFunctions] with a
     *    [AppFunctionSearchSpec] that matches the changed packages to get the updated metadata.
     * 4. When receiving [AppFunctionsChangeEvent.StatesChanged], call [getAppFunctionStates] with
     *    the list of [AppFunctionName]s matching the changed functions to get the updated states.
     *    Note that this is guaranteed to trigger after [AppFunctionsChangeEvent.MetadataChanged]
     *    for new functions or functions that also changed states. There is no need to call
     *    [getAppFunctionStates] when receiving [AppFunctionsChangeEvent.MetadataChanged].
     *
     * @return a [Flow] emitting [AppFunctionsChangeEvent]s representing metadata or state changes
     */
    @RequiresPermission(
        anyOf =
            [
                "android.permission.EXECUTE_APP_FUNCTIONS",
                "android.permission.DISCOVER_APP_FUNCTIONS",
                "android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM",
            ],
        conditional = true,
    )
    public fun observeAppFunctions(): Flow<AppFunctionsChangeEvent> {
        return appFunctionReader.observeAppFunctions()
    }

    /**
     * Searches app function [AppFunctionMetadata]s.
     *
     * Note that the state is not guaranteed to be the latest, as metadata can change between
     * request and execute times when apps are updated.
     *
     * The calling app can search for:
     * - Functions in its own package (no permission required).
     * - Functions in other packages that it is allowed to query via
     *   [android.content.pm.PackageManager.canPackageQuery] when holding the
     *   [android.Manifest.permission.EXECUTE_APP_FUNCTIONS] permission.
     * - Functions in other packages that it is allowed to query via
     *   [android.content.pm.PackageManager.canPackageQuery] when holding either the
     *   `android.Manifest.permission.EXECUTE_APP_FUNCTIONS_SYSTEM` or
     *   `android.Manifest.permission.DISCOVER_APP_FUNCTIONS` permission on
     *   [Build.VERSION_CODES.CINNAMON_BUN] and above.
     *
     * @param searchSpec The spec of app functions to search for.
     */
    @RequiresPermission(
        anyOf =
            [
                "android.permission.EXECUTE_APP_FUNCTIONS",
                "android.permission.DISCOVER_APP_FUNCTIONS",
                "android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM",
            ],
        conditional = true,
    )
    public suspend fun searchAppFunctions(
        searchSpec: AppFunctionSearchSpec
    ): List<AppFunctionMetadata> {
        return appFunctionReader.searchAppFunctionsMetadata(searchSpec)
    }

    /**
     * Retrieves the runtime state of the specified app functions.
     *
     * This includes runtime-changing properties such as whether the functions are currently enabled
     * or disabled. Functions that do not exist or are not visible to the calling application will
     * be silently omitted from the result list.
     *
     * This method follows the same permission rules as [searchAppFunctions].
     *
     * See [android.app.appfunctions.AppFunctionManager.getAppFunctionActivityStates] for retrieving
     * the states of app functions associated with a specific activity.
     *
     * See [searchAppFunctions] on how to retrieve the [AppFunctionMetadata] of app functions.
     *
     * See [observeAppFunctions] for observing changes to app functions' [AppFunctionMetadata] and
     * [AppFunctionState]s.
     *
     * @param appFunctionNames The names of the app functions to request the state for.
     * @return the [AppFunctionState]s of the specified app functions.
     */
    @RequiresPermission(
        anyOf =
            [
                "android.permission.EXECUTE_APP_FUNCTIONS",
                "android.permission.DISCOVER_APP_FUNCTIONS",
                "android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM",
            ],
        conditional = true,
    )
    public suspend fun getAppFunctionStates(
        appFunctionNames: List<AppFunctionName>
    ): List<AppFunctionState> {
        return appFunctionReader.getAppFunctionStates(appFunctionNames)
    }

    /**
     * Retrieves the registered app functions for the specified activities.
     *
     * Each [AppFunctionActivityState] contains the set of registered [AppFunctionName]s associated
     * with a requested [android.app.appfunctions.AppFunctionActivityId].
     *
     * Functions that do not exist or are not visible to the calling application will be silently
     * omitted from the result. Requested activities that have no registered functions will be
     * omitted from the result.
     *
     * See [android.app.appfunctions.AppFunctionActivityId] for potential usages, including
     * conversion from [android.service.voice.VoiceInteractionSession.ActivityId].
     *
     * This method follows the same permission rules as [searchAppFunctions].
     *
     * See [getAppFunctionStates] for retrieving the runtime state of app functions based on their
     * names.
     *
     * See [searchAppFunctions] on how to retrieve the [AppFunctionMetadata] of app functions.
     *
     * See [observeAppFunctions] for observing changes to app functions' [AppFunctionMetadata] and
     * [AppFunctionState]s.
     *
     * @param activityIds The set of activity IDs to retrieve function states for.
     * @return the [AppFunctionActivityState]s of the given
     *   [android.app.appfunctions.AppFunctionActivityId]s.
     * @see android.service.voice.VoiceInteractionSession.getAppFunctionActivityId
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @RequiresPermission(
        anyOf =
            [
                "android.permission.EXECUTE_APP_FUNCTIONS",
                "android.permission.DISCOVER_APP_FUNCTIONS",
                "android.permission.EXECUTE_APP_FUNCTIONS_SYSTEM",
            ],
        conditional = true,
    )
    public suspend fun getAppFunctionActivityStates(
        activityIds: Set<AppFunctionActivityId>
    ): List<AppFunctionActivityState> {
        return appFunctionManagerApi.getAppFunctionActivityStates(activityIds)
    }

    /**
     * Registers a runtime implementation for an app function, that can be executed using
     * [executeAppFunction].
     *
     * [executeAppFunction] targeting an app function provided by this method will trigger the
     * [AppFunction.onExecuteAppFunction] method of the provided implementation, as long as the
     * process registering it is not frozen, and the [android.content.Context] registering it is not
     * destroyed (at which point the registration will be removed).
     *
     * You must declare the app function in your `AndroidManifest.xml` using an application-level
     * `<property>` named `android.app.appfunctions`. See
     * [androidx.appfunctions.metadata.AppFunctionMetadata] for details on the XML schema
     * (`your_app_functions.xml` in the example below).
     *
     * **Example manifest declaration:**
     *
     * ```xml
     * <application ...>
     *   <property
     *       android:name="android.app.appfunctions"
     *       android:value="your_app_functions.xml" />
     *   ...
     * </application>
     * ```
     *
     * Function implementations can only be registered from [android.app.Activity] or
     * [android.app.Service] contexts. If registering from an [android.app.Activity], strongly
     * consider [androidx.appfunctions.metadata.AppFunctionMetadata.SCOPE_ACTIVITY] for your
     * function definition.
     *
     * The `functionIdentifier` must correspond to an app function declared in your app's
     * application-level XML assets. If the identifier is not found, this method will throw an
     * [IllegalArgumentException]. Attempting to register a duplicate function based on the rules of
     * [androidx.appfunctions.metadata.AppFunctionMetadata.scope] will throw an
     * [IllegalStateException].
     *
     * To register multiple functions at once, consider using [registerAppFunctions] as a more
     * efficient alternative.
     *
     * The system holds a strong reference to the provided [AppFunction] implementation as long as
     * it is registered. To prevent memory leaks and ensure the system is aware that the function is
     * no longer available, you must explicitly call [AppFunctionRegistration.unregister] when the
     * function is no longer relevant (e.g., in [android.app.Activity.onStop] or before
     * [android.app.Service.stopForeground]).
     *
     * @param functionIdentifier The unique identifier for the function, which must match an entry
     *   in the app's XML resource declarations.
     * @param executor The [Executor] on which the function will be invoked and the incoming
     *   [ExecuteAppFunctionRequest] will be validated (verifying that the incoming platform request
     *   aligns with the declared [androidx.appfunctions.metadata.AppFunctionMetadata]).
     * @param appFunction The [AppFunction] implementation to be executed when the function is
     *   triggered.
     * @return A [AppFunctionRegistration] object that can be used to unregister the function.
     * @throws IllegalStateException if a duplicate function is already registered (see
     *   [androidx.appfunctions.metadata.AppFunctionMetadata.scope]) for the same scope, or if not
     *   called from [android.app.Activity] or [android.app.Service] contexts.
     * @throws IllegalArgumentException if the provided [functionIdentifier] is not declared in the
     *   app's application-level XML resources or if an activity-scoped function is registered from
     *   a non-Activity context.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public fun registerAppFunction(
        functionIdentifier: String,
        executor: Executor,
        appFunction: AppFunction,
    ): AppFunctionRegistration {
        return registerAppFunctions(
            listOf(RegisterAppFunctionRequest(functionIdentifier, executor, appFunction))
        )
    }

    /**
     * Registers several [AppFunction] implementations at once, sharing a single lifecycle.
     *
     * This is a more efficient alternative to calling [registerAppFunction] multiple times.
     *
     * ### Behavior and Lifecycle
     *
     * Each function registered through this method follows the same execution and lifecycle rules
     * as those registered with [registerAppFunction].
     *
     * ### Batch Operation and Atomicity
     *
     * The registration is atomic: either all functions in the provided list are registered
     * successfully, or none are. If any function in the list fails validation (e.g., it is already
     * registered or not declared in the manifest), this method will throw an exception, and no
     * functions from the batch will be registered. Each function in the request follows the scoping
     * rules declared in the app's XML resources.
     *
     * A single [AppFunctionRegistration] object is returned, which can be used to unregister the
     * entire batch of functions with one call.
     *
     * @param requests A list of [RegisterAppFunctionRequest] objects, each specifying a function to
     *   be registered.
     * @return A single [AppFunctionRegistration] object that can be used to unregister all the
     *   functions in the batch with one call.
     * @throws IllegalStateException if any function in the `requests` list is already registered by
     *   this app.
     * @throws IllegalArgumentException if any [RegisterAppFunctionRequest.functionIdentifier] is
     *   not declared in the app's application-level XML assets or the `requests` list is empty.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public fun registerAppFunctions(
        requests: List<RegisterAppFunctionRequest>
    ): AppFunctionRegistration {
        return appFunctionManagerApi.registerAppFunctions(requests)
    }

    /**
     * Registers a runtime implementation of an app function bound to the calling coroutine's
     * lifecycle.
     *
     * This method suspends and keeps the function registered until the calling coroutine scope is
     * cancelled. Under the hood, it delegates the registration to [registerAppFunction] and ensures
     * it is unregistered when the coroutine is cancelled.
     *
     * For a callback-based API that does not require a coroutine scope, see [registerAppFunction].
     *
     * @param functionIdentifier The unique identifier of the app function.
     * @param appFunction The implementation of the app function to handle execution requests.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public suspend fun handleAppFunction(
        functionIdentifier: String,
        appFunction: SuspendingAppFunction,
    ): Nothing = handleAppFunction(HandleAppFunctionRequest(functionIdentifier, appFunction))

    /**
     * Registers a runtime implementation of an app function bound to the calling coroutine's
     * lifecycle.
     *
     * This method suspends and keeps the function registered until the calling coroutine scope is
     * cancelled. Under the hood, it delegates the registration to [registerAppFunction] and ensures
     * it is unregistered when the coroutine is cancelled.
     *
     * For a callback-based API that does not require a coroutine scope, see [registerAppFunction].
     *
     * @param request The request containing the function identifier and implementation.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public suspend fun handleAppFunction(request: HandleAppFunctionRequest): Nothing =
        handleAppFunctions(listOf(request))

    /**
     * Registers multiple runtime implementations of app functions bound to the calling coroutine's
     * lifecycle.
     *
     * This method suspends and keeps the functions registered until the calling coroutine scope is
     * cancelled. Under the hood, it delegates the registration to [registerAppFunctions] and
     * ensures they are unregistered when the coroutine is cancelled.
     *
     * For a callback-based API that does not require a coroutine scope, see [registerAppFunctions].
     *
     * @param requests The list of requests containing the function identifiers and implementations.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public suspend fun handleAppFunctions(requests: List<HandleAppFunctionRequest>): Nothing =
        coroutineScope {
            val dispatcher =
                currentCoroutineContext()[ContinuationInterceptor] as? CoroutineDispatcher
            val executor = dispatcher?.asExecutor() ?: Executor { it.run() }

            suspendCancellableCoroutine<Nothing> { cont ->
                val registerRequests = requests.map { request ->
                    val appFunction = request.appFunction.toAppFunction(this@coroutineScope)
                    RegisterAppFunctionRequest(
                        request.functionIdentifier,
                        executor,
                        appFunction,
                    )
                }

                val registration = registerAppFunctions(registerRequests)

                cont.invokeOnCancellation { registration.unregister() }
            }
        }

    /**
     * Returns a [HandleAppFunctionRequestAdapter] for an interface annotated with
     * [AppFunctionSignature].
     *
     * Retrieves a generated [HandleAppFunctionRequestAdapter] that bridges
     * [ExecuteAppFunctionRequest] and [ExecuteAppFunctionResponse] with the strongly-typed
     * signature of the passed interface. Because the method uses reflection under the hood to
     * instantiate the adapter, we recommend loading it in advance to avoid runtime latency.
     *
     * This adapter allows wrapping a concrete implementation of the passed interface into a
     * [HandleAppFunctionRequest]. The resulting request can then be registered using
     * [handleAppFunction] or [handleAppFunctions].
     *
     * @param interfaceClass The interface class annotated with [AppFunctionSignature].
     * @return The [HandleAppFunctionRequestAdapter] for the [interfaceClass].
     * @throws IllegalArgumentException if the adapter class for [interfaceClass] cannot be found or
     *   instantiated.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public fun <T : Any> getHandleAppFunctionRequestAdapter(
        interfaceClass: Class<T>
    ): HandleAppFunctionRequestAdapter<T> {
        try {
            @Suppress("UNCHECKED_CAST")
            return interfaceClass.findImpl(
                prefix = "",
                suffix = "_HandleAppFunctionRequestAdapter",
            ) as HandleAppFunctionRequestAdapter<T>
        } catch (e: Exception) {
            throw IllegalArgumentException(
                "Failed to find or instantiate adapter class for ${interfaceClass.name}. " +
                    "Make sure the interface is annotated with @AppFunctionSignature annotation " +
                    "and the generated xml is referenced by the property within the <application> " +
                    "tag of your AndroidManifest.xml.",
                e,
            )
        }
    }

    /**
     * Returns a [HandleAppFunctionRequestAdapter] for an interface annotated with
     * [AppFunctionSignature].
     *
     * Retrieves a generated [HandleAppFunctionRequestAdapter] that bridges
     * [ExecuteAppFunctionRequest] and [ExecuteAppFunctionResponse] with the strongly-typed
     * signature of the interface [T]. Because the method uses reflection under the hood to
     * instantiate the adapter, we recommend loading it in advance to avoid runtime latency.
     *
     * This adapter allows wrapping a concrete implementation of the interface into a
     * [HandleAppFunctionRequest]. The resulting request can then be registered using
     * [handleAppFunction] or [handleAppFunctions].
     *
     * @param T The interface annotated with [AppFunctionSignature].
     * @return The [HandleAppFunctionRequestAdapter] for the interface [T].
     * @throws IllegalArgumentException if the adapter class for [T] cannot be found or
     *   instantiated.
     * @see getHandleAppFunctionRequestAdapter(Class)
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @ExperimentalAppFunctionsApi
    public inline fun <reified T : Any> getHandleAppFunctionRequestAdapter():
        HandleAppFunctionRequestAdapter<T> = getHandleAppFunctionRequestAdapter(T::class.java)

    @IntDef(
        value =
            [APP_FUNCTION_STATE_DEFAULT, APP_FUNCTION_STATE_ENABLED, APP_FUNCTION_STATE_DISABLED]
    )
    @Retention(AnnotationRetention.SOURCE)
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public annotation class EnabledState

    public companion object {
        /**
         * The default state of the app function. Call [setAppFunctionEnabled] with this to reset
         * enabled state to the default value.
         */
        public const val APP_FUNCTION_STATE_DEFAULT: Int =
            PlatformAppFunctionManager.APP_FUNCTION_STATE_DEFAULT
        /**
         * The app function is enabled. To enable an app function, call [setAppFunctionEnabled] with
         * this value.
         */
        public const val APP_FUNCTION_STATE_ENABLED: Int =
            PlatformAppFunctionManager.APP_FUNCTION_STATE_ENABLED
        /**
         * The app function is disabled. To disable an app function, call [setAppFunctionEnabled]
         * with this value.
         */
        public const val APP_FUNCTION_STATE_DISABLED: Int =
            PlatformAppFunctionManager.APP_FUNCTION_STATE_DISABLED

        private const val PERMISSION_DISCOVER_APP_FUNCTIONS =
            "android.permission.DISCOVER_APP_FUNCTIONS"
        private const val PERMISSION_READ_GLOBAL_APP_SEARCH_DATA =
            "android.permission.READ_GLOBAL_APP_SEARCH_DATA"

        private fun shouldUseAppSearchReaderForPcc(context: Context): Boolean {
            if (
                Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
                    !Api37Impl.isPrivateComputeCoreUid(Process.myUid())
            ) {
                return false
            }
            val hasDiscoverPermission =
                context.checkSelfPermission(PERMISSION_DISCOVER_APP_FUNCTIONS) ==
                    PackageManager.PERMISSION_GRANTED
            // Match AppSearch's VisibilityCheckerImpl.doesCallerHaveSystemAccess, which checks
            // READ_GLOBAL_APP_SEARCH_DATA via PackageManager.checkPermission(perm, packageName).
            // Keep checkSelfPermission above so allowedInPrivateComputeCore is enforced per-UID.
            return !hasDiscoverPermission &&
                context.packageManager.checkPermission(
                    PERMISSION_READ_GLOBAL_APP_SEARCH_DATA,
                    context.packageName,
                ) == PackageManager.PERMISSION_GRANTED
        }

        /**
         * Checks whether the AppFunction extension library is available.
         *
         * @return `true` if the AppFunctions extension library is available on this device, `false`
         *   otherwise.
         */
        private fun isExtensionLibraryAvailable(): Boolean =
            try {
                Class.forName("com.android.extensions.appfunctions.AppFunctionManager")
                true
            } catch (_: ClassNotFoundException) {
                false
            }

        /**
         * Gets an instance of [AppFunctionManager] if the AppFunction feature is supported.
         *
         * The AppFunction feature is supported if the calling user is not a profile and either of
         * the following conditions is met:
         * * SDK version is 36 or higher.
         * * SDK version is 34 or higher, and the device implements the App Function extension
         *   ibrary.
         *
         * @return an instance of [AppFunctionManager] if the AppFunction feature is supported or
         *   `null`.
         */
        @JvmStatic
        public fun getInstance(context: Context): AppFunctionManager? {
            // Required AppSearch is only available on U+.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return null
            }

            val userManager = context.getSystemService(UserManager::class.java)
            if (userManager?.isProfile == true) {
                return null
            }

            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN -> {
                    // Fall back to AppSearch for PCC callers on API 37 builds before
                    // DISCOVER_APP_FUNCTIONS carries allowedInPrivateComputeCore (b/598075882).
                    val reader =
                        if (shouldUseAppSearchReaderForPcc(context)) {
                            AppSearchAppFunctionReader(
                                context,
                                Dependencies.schemaAppFunctionInventory,
                            )
                        } else {
                            PlatformAppFunctionReader(
                                context,
                                Dependencies.schemaAppFunctionInventory,
                            )
                        }
                    AppFunctionManager(
                        context,
                        reader,
                        PlatformAppFunctionManagerApi(context, reader),
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA -> {
                    val reader =
                        AppSearchAppFunctionReader(context, Dependencies.schemaAppFunctionInventory)
                    AppFunctionManager(
                        context,
                        reader,
                        PlatformAppFunctionManagerApi(context, reader),
                    )
                }
                isExtensionLibraryAvailable() -> {
                    AppFunctionManager(
                        context,
                        AppSearchAppFunctionReader(
                            context,
                            Dependencies.schemaAppFunctionInventory,
                        ),
                        ExtensionAppFunctionManagerApi(context),
                    )
                }
                else -> {
                    null
                }
            }
        }

        /**
         * Internal exception used to differentiate cancellation triggered explicitly by a platform
         * [android.os.CancellationSignal] from other forms of coroutine cancellation (such as
         * parent scope cancellation).
         */
        private class CancellationSignalTriggeredException(message: String? = null) :
            CancellationException(message)

        @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
        private object Api37Impl {
            @DoNotInline
            fun isPrivateComputeCoreUid(uid: Int): Boolean = Process.isPrivateComputeCoreUid(uid)
        }
    }

    /**
     * Wraps this [SuspendingAppFunction] into an [AppFunction].
     *
     * This bridges the suspending execution model into the callback-based execution model required
     * by the platform API. It handles launching the coroutine, mapping exceptions to the
     * corresponding [ExecuteAppFunctionResponse.Error], and bridging the
     * [android.os.CancellationSignal] into coroutine cancellation.
     *
     * Any unhandled exceptions that are not an [AppFunctionException] will be sent back as an
     * [AppFunctionAppUnknownException] and then re-thrown.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    @OptIn(DelicateCoroutinesApi::class, ExperimentalAppFunctionsApi::class)
    private fun SuspendingAppFunction.toAppFunction(coroutineScope: CoroutineScope): AppFunction {
        return AppFunction { executeRequest, cancellationSignal, callback ->
            // ATOMIC guarantees the block executes even if cancelled before dispatch, preventing a
            // hanging callback. Inside, ensureActive() acts as the first suspension point,
            // immediately throwing if cancelled to safely route the error to the catch block.
            val job =
                coroutineScope.launch(start = CoroutineStart.ATOMIC) {
                    try {
                        ensureActive()
                        val response = this@toAppFunction.executeAppFunction(executeRequest)
                        callback.accept(response)
                    } catch (t: CancellationSignalTriggeredException) {
                        callback.accept(
                            ExecuteAppFunctionResponse.Error(
                                AppFunctionCancelledException(t.message)
                            )
                        )
                    } catch (t: AppFunctionException) {
                        callback.accept(ExecuteAppFunctionResponse.Error(t))
                    } catch (t: Throwable) {
                        callback.accept(
                            ExecuteAppFunctionResponse.Error(
                                AppFunctionAppUnknownException(t.message)
                            )
                        )
                        throw t
                    }
                }
            cancellationSignal.setOnCancelListener {
                job.cancel(CancellationSignalTriggeredException())
            }
        }
    }
}
