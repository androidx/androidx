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

package androidx.credentials.registry.provider.playservices

import android.os.Bundle
import android.os.Parcel
import android.os.RemoteException
import android.util.Log
import com.google.android.gms.identitycredentials.Credential as GmsCredential
import com.google.android.gms.identitycredentials.GetCredentialException as GmsGetCredentialException
import com.google.android.gms.identitycredentials.GetCredentialResponse as GmsGetCredentialResponse
import com.google.android.gms.identitycredentials.provider.IGetCredentialCallbacks
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal data class LargeResponseCapability(
    val sliceSupported: Boolean,
    val maxResponseBytes: Int,
) {
    internal companion object {
        internal fun fromRequestData(data: Bundle?): LargeResponseCapability {
            if (data == null) {
                return LargeResponseCapability(sliceSupported = false, maxResponseBytes = 0)
            }
            val mechanisms = data.getInt(LargeResponseSupport.EXTRA_LARGE_RESPONSE_MECHANISMS, 0)
            val maxResponseBytes =
                data.getInt(LargeResponseSupport.EXTRA_LARGE_RESPONSE_MAX_SIZE, 0)
            val sliceSupported =
                (mechanisms and LargeResponseSupport.MECHANISM_BIT_SLICE_CALLBACK) != 0 &&
                    maxResponseBytes > 0
            return LargeResponseCapability(
                sliceSupported = sliceSupported,
                maxResponseBytes = if (sliceSupported) maxResponseBytes else 0,
            )
        }
    }
}

/**
 * Handles TTLE-safe delivery of delegated credential responses back to Google Play Services.
 *
 * All response sizing, marshalling, and synchronous binder IPC (`onSuccess` and `onFailure`) are
 * dispatched onto [deliveryDispatcher] (`Dispatchers.IO` by default) so the provider's main thread
 * never performs parcel measurement or blocks on outgoing binder transactions. Responses within the
 * Binder IPC budget (or targeting a legacy GMS caller without slice support) are delivered inline;
 * larger responses are served in chunks over [SliceBinder] so they never trigger
 * `TransactionTooLargeException`. The receiver pulls those chunks with oneway calls after
 * `onSuccess` returns, so the [SliceBinder] owns releasing its buffer.
 */
internal class LargeResponseSupport(
    private val deliveryDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxIpcSizeBytesProvider: () -> Int = ::getSuggestedMaxIpcSizeBytes,
    private val parcelSizeMeasurer: (GmsGetCredentialResponse) -> Int = ::measureParceledSize,
    private val credentialsMarshaller: (List<GmsCredential>) -> ByteArray? = ::marshalCredentials,
    private val sliceTtlMillis: Long = SliceBinder.DEFAULT_TTL_MILLIS,
) {
    private val deliveryScope = CoroutineScope(SupervisorJob() + deliveryDispatcher)

    internal fun deliverResponse(
        gmsCredentials: List<GmsCredential>,
        capability: LargeResponseCapability,
        callback: IGetCredentialCallbacks,
    ) {
        try {
            deliveryScope.launch { deliverResponseNow(gmsCredentials, capability, callback) }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to dispatch credential response delivery", e)
            callback.safeOnFailure(
                GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
                e.message ?: "Failed to dispatch credential response delivery",
                TAG,
            )
        }
    }

    internal fun deliverFailure(
        type: String,
        message: String,
        callback: IGetCredentialCallbacks,
        tag: String = TAG,
    ) {
        try {
            deliveryScope.launch { callback.safeOnFailure(type, message, tag) }
        } catch (e: Exception) {
            Log.w(tag, "Failed to dispatch failure callback delivery; falling back inline", e)
            callback.safeOnFailure(type, message, tag)
        }
    }

    private fun deliverResponseNow(
        gmsCredentials: List<GmsCredential>,
        capability: LargeResponseCapability,
        callback: IGetCredentialCallbacks,
    ) {
        try {
            if (gmsCredentials.isEmpty()) {
                callback.safeOnFailure(
                    GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
                    "Credential response must not be empty",
                    TAG,
                )
                return
            }

            // Single-arg constructor leaves credentialList == null to avoid duplicating the payload
            // on the wire for the common single-credential case.
            val inlineResponse =
                if (gmsCredentials.size == 1) {
                    GmsGetCredentialResponse(gmsCredentials[0])
                } else {
                    GmsGetCredentialResponse(gmsCredentials)
                }

            val maxIpcSize = maxIpcSizeBytesProvider().coerceAtLeast(1)
            if (!capability.sliceSupported || parcelSizeMeasurer(inlineResponse) <= maxIpcSize) {
                callback.safeOnSuccessOrFailFast(inlineResponse, TAG)
                return
            }

            deliverViaSlice(gmsCredentials, inlineResponse, capability, callback)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deliver credential response", e)
            callback.safeOnFailure(
                GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
                e.message ?: "Failed to deliver credential response",
                TAG,
            )
        }
    }

    private fun deliverViaSlice(
        gmsCredentials: List<GmsCredential>,
        inlineResponse: GmsGetCredentialResponse,
        capability: LargeResponseCapability,
        callback: IGetCredentialCallbacks,
    ) {
        val payloadBytes = credentialsMarshaller(gmsCredentials)
        if (payloadBytes == null) {
            // Opaque Bundle contains file descriptors or IBinders that cannot be marshalled;
            // fall back to inline delivery (which fails fast on TTLE/RemoteException).
            callback.safeOnSuccessOrFailFast(inlineResponse, TAG)
            return
        }

        if (payloadBytes.size > capability.maxResponseBytes) {
            callback.safeOnFailure(
                GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
                "Response size (${payloadBytes.size} bytes) exceeds limit " +
                    "(${capability.maxResponseBytes} bytes)",
                TAG,
            )
            return
        }

        val sliceBinder =
            SliceBinder(payloadBytes, deliveryDispatcher, maxIpcSizeBytesProvider, sliceTtlMillis)
        var delivered = false
        try {
            val markerData =
                Bundle().apply {
                    putInt(EXTRA_LARGE_RESPONSE_MECHANISM, MECHANISM_SLICE_CALLBACK)
                    putInt(EXTRA_LARGE_RESPONSE_SIZE, payloadBytes.size)
                    putBinder(EXTRA_LARGE_RESPONSE_PAYLOAD, sliceBinder)
                }
            val markerCredential = GmsCredential(TYPE_LARGE_RESPONSE_MARKER, markerData)
            val markerResponse = GmsGetCredentialResponse(markerCredential)
            delivered = callback.safeOnSuccessOrFailFast(markerResponse, TAG)
        } finally {
            // Once the marker is delivered, the receiver pulls asynchronously and SliceBinder
            // releases the buffer itself (last chunk, failure, CANCEL, or TTL).
            if (!delivered) sliceBinder.clear()
        }
    }

    internal companion object {
        private const val TAG = "LargeResponseSupport"

        internal const val EXTRA_LARGE_RESPONSE_MECHANISMS =
            "androidx.credentials.registry.provider.extra.LARGE_RESPONSE_MECHANISMS"
        internal const val EXTRA_LARGE_RESPONSE_MAX_SIZE =
            "androidx.credentials.registry.provider.extra.LARGE_RESPONSE_MAX_SIZE"
        internal const val MECHANISM_BIT_SLICE_CALLBACK = 1 shl 2

        internal const val TYPE_LARGE_RESPONSE_MARKER =
            "androidx.credentials.registry.provider.type.LARGE_RESPONSE_MARKER"
        internal const val EXTRA_LARGE_RESPONSE_MECHANISM =
            "androidx.credentials.registry.provider.extra.LARGE_RESPONSE_MECHANISM"
        internal const val MECHANISM_SLICE_CALLBACK = 2
        internal const val EXTRA_LARGE_RESPONSE_SIZE =
            "androidx.credentials.registry.provider.extra.LARGE_RESPONSE_SIZE"
        internal const val EXTRA_LARGE_RESPONSE_PAYLOAD =
            "androidx.credentials.registry.provider.extra.LARGE_RESPONSE_PAYLOAD"

        internal val Default: LargeResponseSupport by lazy { LargeResponseSupport() }

        internal fun measureParceledSize(response: GmsGetCredentialResponse): Int {
            val parcel = Parcel.obtain()
            return try {
                response.writeToParcel(parcel, 0)
                parcel.dataSize()
            } finally {
                parcel.recycle()
            }
        }

        /**
         * Marshals [credentials] using the wire layout `[count: Int]` followed by `count` entries
         * of `[type: String][data: Bundle]`. Returns `null` if any Bundle contains file descriptors
         * or non-marshallable objects (such as `IBinder`s).
         */
        internal fun marshalCredentials(
            credentials: List<GmsCredential>,
            marshaller: (Parcel) -> ByteArray = Parcel::marshall,
        ): ByteArray? {
            val parcel = Parcel.obtain()
            return try {
                parcel.writeInt(credentials.size)
                for (credential in credentials) {
                    if (credential.data.hasFileDescriptors()) {
                        return null
                    }
                    parcel.writeString(credential.type)
                    parcel.writeBundle(credential.data)
                }
                try {
                    marshaller(parcel)
                } catch (_: RuntimeException) {
                    null
                }
            } finally {
                parcel.recycle()
            }
        }
    }
}

/** Returns `true` if [response] was delivered; otherwise reports the failure via `onFailure`. */
internal fun IGetCredentialCallbacks.safeOnSuccessOrFailFast(
    response: GmsGetCredentialResponse,
    tag: String,
): Boolean {
    try {
        onSuccess(response)
        return true
    } catch (e: RemoteException) {
        Log.w(tag, "Failed to deliver onSuccess callback to remote caller", e)
        safeOnFailure(
            GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
            e.message ?: "Failed to deliver credential response",
            tag,
        )
    } catch (e: RuntimeException) {
        Log.w(tag, "Failed to deliver onSuccess callback to remote caller", e)
        safeOnFailure(
            GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
            e.message ?: "Failed to deliver credential response",
            tag,
        )
    }
    return false
}

internal fun IGetCredentialCallbacks.safeOnFailure(
    type: String,
    message: String,
    tag: String,
) {
    try {
        onFailure(type, message)
    } catch (e: RemoteException) {
        Log.w(tag, "Failed to deliver onFailure callback to remote caller", e)
    } catch (e: RuntimeException) {
        Log.w(tag, "Failed to deliver onFailure callback to remote caller", e)
    }
}
