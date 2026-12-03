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

package androidx.appfunctions

import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.IntRange
import androidx.annotation.RequiresApi
import androidx.appfunctions.internal.AppFunctionLibraryConfiguration.isLoggingEnabled
import androidx.appfunctions.internal.Constants.APP_FUNCTIONS_TAG
import androidx.appfunctions.internal.RequestStateSealer

/**
 * Thrown by an app function when it requires input from the caller before it can proceed.
 *
 * To proceed, the caller resolves each request in [inputRequests] and calls the same function again
 * with the matching [AppFunctionInputResponse] entries in
 * [ExecuteAppFunctionRequest.inputResponses]. If [sealedRequestState] is non-null, the caller must
 * also pass it back unchanged in [ExecuteAppFunctionRequest.sealedRequestState].
 */
public class AppFunctionInputRequiredException
internal constructor(
    errorMessage: String? = null,
    extras: Bundle,
    internal val unsealedRequestState: PersistableBundle? = null,
    internal val requestStateTtlMillis: Long = DEFAULT_REQUEST_STATE_TTL_MILLIS,
) : AppFunctionAppException(ERROR_INPUT_REQUIRED, errorMessage, extras) {

    init {
        require(requestStateTtlMillis >= 1L) {
            "requestStateTtlMillis must be positive, got $requestStateTtlMillis"
        }
    }

    /**
     * The input requests that the caller must resolve before calling the function again.
     *
     * Each request is keyed by a key that the app function assigns and that is unique within the
     * exception. The caller returns the matching [AppFunctionInputResponse] under the same key in
     * [ExecuteAppFunctionRequest.inputResponses].
     */
    public val inputRequests: Map<String, AppFunctionInputRequest> = readInputRequests(extras)

    /**
     * Opaque sealed state that the caller must pass back unchanged in
     * [ExecuteAppFunctionRequest.sealedRequestState].
     */
    public val sealedRequestState: ByteArray? = readSealedRequestState(extras)

    /**
     * Creates an [AppFunctionInputRequiredException].
     *
     * When [requestState] is provided, the library encrypts and authenticates it before sending the
     * exception to the caller, so the caller cannot read or modify it. On the follow-up call, the
     * library delivers the verified state back in [ExecuteAppFunctionRequest.requestState] only if
     * the call targets the same function with the same parameters before [requestStateTtlMillis]
     * elapses.
     *
     * Note: Sealing does not prevent a caller from replaying the same state while it remains valid;
     * apps that require single-use state must enforce that themselves.
     *
     * @param inputRequests the input requests that the caller must resolve before calling the
     *   function again, keyed by a key that is unique within the exception
     * @param errorMessage optional message explaining why input is required
     * @param requestState optional state to persist across elicitation rounds without storing it
     *   in-process
     * @param requestStateTtlMillis positive time-to-live for [requestState] in milliseconds (must
     *   be at least 1), measured in the [System.currentTimeMillis] time base. Defaults to 10
     *   minutes. Ignored if [requestState] is `null`.
     * @throws IllegalArgumentException if [inputRequests] is empty or [requestStateTtlMillis] is
     *   not positive
     */
    @JvmOverloads
    public constructor(
        inputRequests: Map<String, AppFunctionInputRequest>,
        errorMessage: String? = null,
        requestState: PersistableBundle? = null,
        @IntRange(from = 1) requestStateTtlMillis: Long = DEFAULT_REQUEST_STATE_TTL_MILLIS,
    ) : this(
        errorMessage = errorMessage,
        extras = createExtras(inputRequests),
        unsealedRequestState = requestState,
        requestStateTtlMillis = requestStateTtlMillis,
    )

    /**
     * If this exception carries [unsealedRequestState], seals it using [sealer] into
     * [sealedRequestState] before the exception leaves the app.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    internal fun sealRequestStateIfNeeded(
        sealer: RequestStateSealer,
        functionIdentifier: String,
        functionParameters: AppFunctionData,
    ): AppFunctionException {
        val state = unsealedRequestState ?: return this
        return try {
            val sealedBytes =
                sealer.seal(
                    state = state,
                    functionIdentifier = functionIdentifier,
                    functionParameters = functionParameters,
                    ttlMillis = requestStateTtlMillis,
                )
            withSealedRequestState(sealedBytes)
        } catch (e: Exception) {
            if (isLoggingEnabled) {
                Log.w(APP_FUNCTIONS_TAG, "Failed to seal requestState", e)
            }
            AppFunctionAppUnknownException(e.message)
        }
    }

    internal fun withSealedRequestState(sealedBytes: ByteArray): AppFunctionInputRequiredException {
        val newExtras =
            Bundle(extras).apply { putByteArray(EXTRA_SEALED_REQUEST_STATE, sealedBytes) }
        return AppFunctionInputRequiredException(
            errorMessage = errorMessage,
            extras = newExtras,
            unsealedRequestState = null,
        )
    }

    internal companion object {
        internal const val DEFAULT_REQUEST_STATE_TTL_MILLIS: Long = 10L * 60L * 1000L

        private const val EXTRA_INPUT_REQUESTS = "androidx.appfunctions.extra.INPUT_REQUESTS"
        private const val EXTRA_SEALED_REQUEST_STATE =
            "androidx.appfunctions.extra.SEALED_REQUEST_STATE"

        private fun createExtras(inputRequests: Map<String, AppFunctionInputRequest>): Bundle {
            require(inputRequests.isNotEmpty()) { "inputRequests must not be empty" }
            val requestsBundle = Bundle()
            for ((key, request) in inputRequests) {
                requestsBundle.putBundle(key, request.toBundle())
            }
            return Bundle().apply { putBundle(EXTRA_INPUT_REQUESTS, requestsBundle) }
        }

        private fun readSealedRequestState(extras: Bundle): ByteArray? =
            try {
                extras.getByteArray(EXTRA_SEALED_REQUEST_STATE)
            } catch (e: RuntimeException) {
                if (isLoggingEnabled) {
                    Log.w(APP_FUNCTIONS_TAG, "Malformed sealed request state extras", e)
                }
                null
            }

        /**
         * Reads the input requests from [extras].
         *
         * The extras may come from another process, so requests that are malformed or of an unknown
         * type are skipped instead of failing the whole exception.
         */
        private fun readInputRequests(extras: Bundle): Map<String, AppFunctionInputRequest> {
            val requestsBundle =
                try {
                    extras.getBundle(EXTRA_INPUT_REQUESTS)
                } catch (e: RuntimeException) {
                    if (isLoggingEnabled) {
                        Log.w(APP_FUNCTIONS_TAG, "Malformed input requests extras", e)
                    }
                    return emptyMap()
                } ?: return emptyMap()
            val keys =
                try {
                    requestsBundle.keySet()
                } catch (e: RuntimeException) {
                    if (isLoggingEnabled) {
                        Log.w(APP_FUNCTIONS_TAG, "Malformed input requests bundle", e)
                    }
                    return emptyMap()
                }
            return buildMap {
                for (key in keys) {
                    if (key == null) {
                        if (isLoggingEnabled) {
                            Log.w(APP_FUNCTIONS_TAG, "Skipping input request with null key")
                        }
                        continue
                    }
                    val request =
                        try {
                            val requestBundle = requestsBundle.getBundle(key)
                            if (requestBundle != null) {
                                AppFunctionInputRequest.fromBundle(requestBundle)
                            } else {
                                null
                            }
                        } catch (e: RuntimeException) {
                            if (isLoggingEnabled) {
                                Log.w(APP_FUNCTIONS_TAG, "Malformed input request $key", e)
                            }
                            continue
                        }
                    if (request != null) {
                        put(key, request)
                    } else if (isLoggingEnabled) {
                        Log.w(APP_FUNCTIONS_TAG, "Skipping unsupported input request $key")
                    }
                }
            }
        }
    }
}
