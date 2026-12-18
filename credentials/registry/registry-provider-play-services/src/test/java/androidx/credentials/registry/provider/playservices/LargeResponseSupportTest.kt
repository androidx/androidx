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

import android.content.Context
import android.content.pm.SigningInfo
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.ResultReceiver
import android.os.TransactionTooLargeException
import androidx.core.os.OutcomeReceiverCompat
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.ProviderGetCredentialRequest
import androidx.credentials.registry.provider.UiDelegationFulfillmentService
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.EXTRA_LARGE_RESPONSE_MAX_SIZE
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.EXTRA_LARGE_RESPONSE_MECHANISM
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.EXTRA_LARGE_RESPONSE_MECHANISMS
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.EXTRA_LARGE_RESPONSE_PAYLOAD
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.EXTRA_LARGE_RESPONSE_SIZE
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.MECHANISM_BIT_SLICE_CALLBACK
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.MECHANISM_SLICE_CALLBACK
import androidx.credentials.registry.provider.playservices.LargeResponseSupport.Companion.TYPE_LARGE_RESPONSE_MARKER
import androidx.credentials.registry.provider.playservices.SliceBinder.Companion.DEFAULT_TTL_MILLIS
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.identitycredentials.CallingAppInfoParcelable as GmsCallingAppInfoParcelable
import com.google.android.gms.identitycredentials.Credential as GmsCredential
import com.google.android.gms.identitycredentials.CredentialOption as GmsCredentialOption
import com.google.android.gms.identitycredentials.GetCredentialException as GmsGetCredentialException
import com.google.android.gms.identitycredentials.GetCredentialRequest as GmsGetCredentialRequest
import com.google.android.gms.identitycredentials.GetCredentialResponse as GmsGetCredentialResponse
import com.google.android.gms.identitycredentials.provider.IGetCredentialCallbacks
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LargeResponseSupportTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val sliceCapability =
        LargeResponseCapability(sliceSupported = true, maxResponseBytes = 8 * 1024 * 1024)

    private val noCapability = LargeResponseCapability(sliceSupported = false, maxResponseBytes = 0)

    private fun createSupport(
        deliveryDispatcher: CoroutineDispatcher = TrackingDispatcher(),
        maxIpcSizeBytesProvider: () -> Int = ::getSuggestedMaxIpcSizeBytes,
        parcelSizeMeasurer: (GmsGetCredentialResponse) -> Int =
            LargeResponseSupport::measureParceledSize,
        credentialsMarshaller: (List<GmsCredential>) -> ByteArray? =
            LargeResponseSupport::marshalCredentials,
        sliceTtlMillis: Long = DEFAULT_TTL_MILLIS,
    ): LargeResponseSupport =
        LargeResponseSupport(
            deliveryDispatcher = deliveryDispatcher,
            maxIpcSizeBytesProvider = maxIpcSizeBytesProvider,
            parcelSizeMeasurer = parcelSizeMeasurer,
            credentialsMarshaller = credentialsMarshaller,
            sliceTtlMillis = sliceTtlMillis,
        )

    private fun failingDispatcher(error: RuntimeException): CoroutineDispatcher =
        object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                throw error
            }
        }

    // --- Inline response shape ---

    @Test
    fun deliverResponse_singleCredential_usesSingleArgCtorInsideDispatch() {
        for (sizeBytes in listOf(0, 1024)) {
            val tracker = TrackingDispatcher()
            val callback = RecordingCallback(tracker)

            createSupport(tracker)
                .deliverResponse(
                    listOf(createCredential("type.single", sizeBytes)),
                    sliceCapability,
                    callback,
                )

            assertThat(callback.failureType).isNull()
            assertThat(callback.deliveredInsideDispatch).isTrue()
            val response = callback.successResponse!!
            assertThat(response.reflectCredentialList()).isNull()
            assertThat(response.credential.type).isEqualTo("type.single")
            assertThat(response.credentials).hasSize(1)
        }
    }

    @Test
    fun deliverResponse_multiSmallCredentials_preservesCredentialList() {
        val callback = RecordingCallback()
        val credentials =
            listOf(
                createCredential("type.one", sizeBytes = 512),
                createCredential("type.two", sizeBytes = 512),
            )

        createSupport().deliverResponse(credentials, sliceCapability, callback)

        assertThat(callback.failureType).isNull()
        val response = callback.successResponse!!
        assertThat(response.reflectCredentialList()).hasSize(2)
        assertThat(response.credentials.map { it.type }).containsExactly("type.one", "type.two")
    }

    @Test
    fun deliverResponse_emptyCredentialsList_failsFastWithoutCrashing() {
        val callback = RecordingCallback()

        createSupport().deliverResponse(emptyList(), sliceCapability, callback)

        assertThat(callback.successResponse).isNull()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).isNotEmpty()
    }

    // --- Capability parsing ---

    @Test
    fun capabilityFromRequestData_parsesSliceBitAndMaxSize() {
        val valid =
            LargeResponseCapability.fromRequestData(
                capabilityBundle(MECHANISM_BIT_SLICE_CALLBACK, maxSize = 33_554_432)
            )
        assertThat(valid.sliceSupported).isTrue()
        assertThat(valid.maxResponseBytes).isEqualTo(33_554_432)
        assertThat(
                LargeResponseCapability.fromRequestData(capabilityBundle(0b111, maxSize = 1024))
                    .sliceSupported
            )
            .isTrue()

        assertThat(LargeResponseCapability.fromRequestData(null).sliceSupported).isFalse()
        assertThat(LargeResponseCapability.fromRequestData(Bundle.EMPTY).sliceSupported).isFalse()
        // Without the slice callback bit: unsupported, and the advertised budget is ignored.
        val noSliceBit =
            LargeResponseCapability.fromRequestData(
                capabilityBundle(MECHANISM_BIT_SLICE_CALLBACK.inv(), maxSize = 33_554_432)
            )
        assertThat(noSliceBit.sliceSupported).isFalse()
        assertThat(noSliceBit.maxResponseBytes).isEqualTo(0)
        assertThat(
                LargeResponseCapability.fromRequestData(
                        capabilityBundle(MECHANISM_BIT_SLICE_CALLBACK, maxSize = 0)
                    )
                    .sliceSupported
            )
            .isFalse()
    }

    // --- Dispatch: callbacks go through the delivery dispatcher ---

    @Test
    fun deliverResponse_remoteCallback_measuresAndDeliversOnNamedDeliveryThread() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, DELIVERY_THREAD_NAME) }
        try {
            val measurerThread = AtomicReference<Thread>()
            val callbackThread = AtomicReference<Thread>()
            val callback =
                RecordingCallback(onSuccessAction = { callbackThread.set(Thread.currentThread()) })
            val support =
                createSupport(
                    deliveryDispatcher = executor.asCoroutineDispatcher(),
                    parcelSizeMeasurer = { response ->
                        measurerThread.set(Thread.currentThread())
                        LargeResponseSupport.measureParceledSize(response)
                    },
                )

            support.deliverResponse(
                listOf(createCredential("type.small", sizeBytes = 16 * 1024)),
                sliceCapability,
                callback,
            )
            // The executor is FIFO, so this returns only after the delivery coroutine has run.
            executor.submit {}.get(5, TimeUnit.SECONDS)

            assertThat(measurerThread.get()!!.name).isEqualTo(DELIVERY_THREAD_NAME)
            assertThat(callbackThread.get()).isSameInstanceAs(measurerThread.get())
            assertThat(callback.successResponse!!.credential.type).isEqualTo("type.small")
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun deliverResponse_noCapability_deliversLargePayloadInlineInsideDispatchWithoutMeasuring() {
        val tracker = TrackingDispatcher()
        var measurerCalled = false
        val support =
            createSupport(
                deliveryDispatcher = tracker,
                parcelSizeMeasurer = {
                    measurerCalled = true
                    LargeResponseSupport.measureParceledSize(it)
                },
            )
        val callback = RecordingCallback(tracker)

        support.deliverResponse(
            listOf(createCredential("type.large", sizeBytes = 128 * 1024)),
            noCapability,
            callback,
        )

        assertThat(measurerCalled).isFalse()
        assertThat(callback.deliveredInsideDispatch).isTrue()
        assertThat(callback.successResponse!!.credential.type).isEqualTo("type.large")
    }

    @Test
    fun deliverFailure_remoteCallback_deliversInsideDispatch() {
        val tracker = TrackingDispatcher()
        val callback = RecordingCallback(tracker)

        createSupport(tracker)
            .deliverFailure(
                GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
                "provider failed",
                callback,
            )

        assertThat(callback.deliveredInsideDispatch).isTrue()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).isEqualTo("provider failed")
    }

    @Test
    fun deliverFailure_dispatcherThrows_fallsBackInline() {
        val support =
            createSupport(
                deliveryDispatcher = failingDispatcher(IllegalStateException("dispatcher failed"))
            )
        val callback = RecordingCallback()

        support.deliverFailure(
            GmsGetCredentialException.ERROR_TYPE_UNKNOWN,
            "original failure",
            callback,
        )

        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).isEqualTo("original failure")
    }

    @Test
    fun deliverResponse_dispatcherThrows_reportsFailureToCallback() {
        val support =
            createSupport(
                deliveryDispatcher = failingDispatcher(IllegalStateException("dispatcher failed"))
            )
        val callback = RecordingCallback()

        support.deliverResponse(
            listOf(createCredential("type.rejected", sizeBytes = 1024)),
            sliceCapability,
            callback,
        )

        assertThat(callback.successResponse).isNull()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("dispatcher failed")
    }

    // --- Slice path: threshold, round-trips, and clear() lifecycle ---

    @Test
    fun deliverResponse_overIpcBudget_transfersViaSliceInsideDispatch() {
        verifySliceRoundTrip(listOf(createCredential("type.slice.150k", sizeBytes = 150 * 1024)))
    }

    @Test
    fun deliverResponse_multiCredentialOverIpcBudget_roundTripsViaSlice() {
        verifySliceRoundTrip(
            listOf(
                createCredential("type.multi.first", sizeBytes = 80 * 1024),
                createCredential("type.multi.second", sizeBytes = 80 * 1024),
            )
        )
    }

    @Test
    fun deliverResponse_parcelSizeAtIpcBudget_deliversInline_andOneByteOver_slices() {
        val credential = createCredential("type.threshold", sizeBytes = 4 * 1024)

        val atBudget = RecordingCallback()
        createSupport(maxIpcSizeBytesProvider = { 1024 }, parcelSizeMeasurer = { 1024 })
            .deliverResponse(listOf(credential), sliceCapability, atBudget)
        assertThat(atBudget.successResponse!!.credential.type).isEqualTo("type.threshold")

        val overBudget = RecordingCallback(pullSlice = true)
        createSupport(maxIpcSizeBytesProvider = { 1024 }, parcelSizeMeasurer = { 1025 })
            .deliverResponse(listOf(credential), sliceCapability, overBudget)
        // Chunks follow the injected IPC budget, not the platform default.
        overBudget.assertSliced(listOf(credential), maxChunkBytes = 1024)
    }

    @Test
    fun deliverResponse_payloadExactlyMaxResponseBytes_isAllowedViaSlice() {
        val credential = createCredential("type.exact", sizeBytes = 100 * 1024)
        val exactBytes = LargeResponseSupport.marshalCredentials(listOf(credential))!!.size
        val callback = RecordingCallback(pullSlice = true)

        createSupport()
            .deliverResponse(
                listOf(credential),
                LargeResponseCapability(sliceSupported = true, maxResponseBytes = exactBytes),
                callback,
            )

        callback.assertSliced(listOf(credential))
    }

    @Test
    fun deliverResponse_markerDelivered_keepsBufferForAsyncPullAfterOnSuccessReturns() {
        val dispatcher = StandardTestDispatcher()
        val credential = createCredential("type.async.pull", sizeBytes = 150 * 1024)
        val callback = RecordingCallback()

        createSupport(dispatcher).deliverResponse(listOf(credential), sliceCapability, callback)
        dispatcher.scheduler.runCurrent()

        val marker = callback.successResponse!!
        val sliceBinder = marker.sliceBinder()!!
        assertThat(sliceBinder.isCleared()).isFalse()
        val raw =
            SliceBinderTest.pullAllChunks(
                sliceBinder,
                marker.credential.data.getInt(EXTRA_LARGE_RESPONSE_SIZE),
                drain = dispatcher.scheduler::runCurrent,
            )
        assertThat(unmarshalCredentials(raw).single().data.getByteArray(BLOB_KEY))
            .isEqualTo(credential.data.getByteArray(BLOB_KEY))
        assertThat(sliceBinder.isCleared()).isTrue()
    }

    @Test
    fun deliverResponse_markerDeliveredButNeverPulled_clearsBufferAfterTtl() {
        val dispatcher = StandardTestDispatcher()
        val callback = RecordingCallback()

        createSupport(dispatcher)
            .deliverResponse(
                listOf(createCredential("type.unpulled", sizeBytes = 100 * 1024)),
                sliceCapability,
                callback,
            )
        dispatcher.scheduler.runCurrent()

        val sliceBinder = callback.successResponse!!.sliceBinder()!!
        dispatcher.scheduler.advanceTimeBy(DEFAULT_TTL_MILLIS - 1)
        assertThat(sliceBinder.isCleared()).isFalse()
        dispatcher.scheduler.advanceTimeBy(1)
        dispatcher.scheduler.runCurrent()
        assertThat(sliceBinder.isCleared()).isTrue()
    }

    @Test
    fun deliverResponse_customSliceTtl_isApplied() {
        val dispatcher = StandardTestDispatcher()
        val callback = RecordingCallback()

        createSupport(dispatcher, sliceTtlMillis = 100)
            .deliverResponse(
                listOf(createCredential("type.short.ttl", sizeBytes = 100 * 1024)),
                sliceCapability,
                callback,
            )
        dispatcher.scheduler.advanceTimeBy(100)
        dispatcher.scheduler.runCurrent()

        assertThat(callback.successResponse!!.sliceBinder()!!.isCleared()).isTrue()
    }

    @Test
    fun deliverResponse_sliceCallbackThrowsRemoteException_clearsBufferAndFailsFast() {
        val callback =
            RecordingCallback(onSuccessAction = { throw RemoteException("Receiver died mid-pull") })

        createSupport()
            .deliverResponse(
                listOf(createCredential("type.remote.fail", sizeBytes = 100 * 1024)),
                sliceCapability,
                callback,
            )

        assertThat(callback.successResponse!!.sliceBinder()!!.isCleared()).isTrue()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("Receiver died mid-pull")
    }

    // --- Opaque Bundles with IBinder or FD fall back to inline ---

    @Test
    fun deliverResponse_bundleWithFileDescriptor_fallsBackToInline() {
        val tempFile = File.createTempFile("credman_fd_test", ".tmp")
        val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val bundle =
                Bundle().apply {
                    putByteArray("padding", ByteArray(100 * 1024) { 3 })
                    putParcelable("fd", pfd)
                }
            val credential = GmsCredential("type.with.fd", bundle)

            // Verify real marshalCredentials detects the FD and returns null.
            assertThat(LargeResponseSupport.marshalCredentials(listOf(credential))).isNull()

            val callback = RecordingCallback()
            createSupport().deliverResponse(listOf(credential), sliceCapability, callback)

            assertThat(callback.failureType).isNull()
            val response = callback.successResponse!!
            assertThat(response.credential.type).isEqualTo("type.with.fd")
            assertThat(response.reflectCredentialList()).isNull()
        } finally {
            pfd.close()
            tempFile.delete()
        }
    }

    @Test
    fun deliverResponse_bundleWithIBinder_fallsBackToInline() {
        val embeddedBinder = Binder()
        val bundle =
            Bundle().apply {
                putByteArray("padding", ByteArray(100 * 1024) { 5 })
                putBinder("token", embeddedBinder)
            }
        val credential = GmsCredential("type.with.binder", bundle)
        val callback = RecordingCallback()
        // Robolectric's Parcel.marshall() does not reject Binders, so simulate the device's
        // RuntimeException and check that marshalCredentials maps it to an inline fallback.
        val support =
            createSupport(
                credentialsMarshaller = { creds ->
                    LargeResponseSupport.marshalCredentials(creds) {
                        throw RuntimeException(
                            "Tried to marshall a Parcel that contained Binder objects."
                        )
                    }
                }
            )

        support.deliverResponse(listOf(credential), sliceCapability, callback)

        assertThat(callback.failureType).isNull()
        val response = callback.successResponse!!
        assertThat(response.credential.type).isEqualTo("type.with.binder")
        assertThat(response.credential.data.getBinder("token")).isSameInstanceAs(embeddedBinder)
    }

    // --- Fail fast on over-budget, TTLE / RemoteException, and delivery exceptions ---

    @Test
    fun deliverResponse_payloadExceedsMaxResponseBytes_failsFastWithoutCreatingSlice() {
        val callback = RecordingCallback()
        val smallBudget =
            LargeResponseCapability(sliceSupported = true, maxResponseBytes = 100 * 1024)
        val credential = createCredential("type.overbudget", sizeBytes = 150 * 1024)

        createSupport().deliverResponse(listOf(credential), smallBudget, callback)

        assertThat(callback.successResponse).isNull()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("exceeds limit")
        assertThat(callback.failureMessage).contains("${100 * 1024} bytes")
    }

    @Test
    fun deliverResponse_inlineThrowsTransactionTooLargeException_failsFastViaOnFailure() {
        val callback =
            RecordingCallback(
                onSuccessAction = {
                    throw TransactionTooLargeException("data parcel size 1500000 bytes")
                }
            )

        createSupport()
            .deliverResponse(listOf(createCredential("type.ttle", 1024)), noCapability, callback)

        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("1500000")
    }

    @Test
    fun deliverResponse_inlineThrowsRuntimeException_failsFastViaOnFailure() {
        val callback =
            RecordingCallback(
                onSuccessAction = { throw IllegalStateException("unexpected runtime failure") }
            )

        createSupport()
            .deliverResponse(listOf(createCredential("type.runtime", 1024)), noCapability, callback)

        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("unexpected runtime failure")
    }

    @Test
    fun deliverResponse_onFailureAlsoThrows_isSwallowedAndNotRetried() {
        for (error in listOf(RemoteException("caller died"), IllegalStateException("broken"))) {
            var failureAttempts = 0
            val callback =
                RecordingCallback(
                    onSuccessAction = { throw TransactionTooLargeException("too large") },
                    onFailureAction = {
                        failureAttempts++
                        throw error
                    },
                )

            // TrackingDispatcher runs inline on the test thread, so a leaked exception fails here.
            createSupport()
                .deliverResponse(
                    listOf(createCredential("type.dead", 1024)),
                    noCapability,
                    callback,
                )

            assertThat(failureAttempts).isEqualTo(1)
        }
    }

    @Test
    fun deliverResponse_uncaughtExceptionOnDeliveryThread_reportsFailureToCallback() {
        val support =
            createSupport(credentialsMarshaller = { throw IllegalStateException("marshal boom") })
        val callback = RecordingCallback()

        support.deliverResponse(
            listOf(createCredential("type.boom", sizeBytes = 100 * 1024)),
            sliceCapability,
            callback,
        )

        assertThat(callback.successResponse).isNull()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("marshal boom")
    }

    // --- End-to-end ServiceWrapper integration ---

    @Test
    fun serviceWrapper_recordsCapabilityBeforeProviderCanMutateRequestData_andDeliversViaSlice() {
        val expected = createCredential("type.e2e.large", sizeBytes = 120 * 1024)
        val service = fakeService { request, callback ->
            // Clearing sourceBundle must not affect the capability captured before dispatch.
            request.sourceBundle?.clear()
            callback.onResult(
                GetCredentialResponse(listOf(CustomCredential(expected.type, expected.data)))
            )
        }
        val callback = RecordingCallback(pullSlice = true)

        runServiceWrapper(
            service,
            createSupport(),
            callback,
            requestData = capabilityBundle(MECHANISM_BIT_SLICE_CALLBACK, maxSize = 4 * 1024 * 1024),
        )

        callback.assertSliced(listOf(expected))
    }

    @Test
    fun serviceWrapper_providerOnErrorWithRemoteCallback_deliversOnFailureInsideDispatch() {
        val tracker = TrackingDispatcher()
        var serviceThread: Thread? = null
        val service = fakeService { _, callback ->
            serviceThread = Thread.currentThread()
            callback.onError(GetCredentialUnknownException("provider error"))
        }
        val callback = RecordingCallback(tracker)

        runServiceWrapper(service, createSupport(tracker), callback)

        assertThat(serviceThread).isSameInstanceAs(Looper.getMainLooper().thread)
        assertThat(callback.deliveredInsideDispatch).isTrue()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).isEqualTo("provider error")
    }

    @Test
    fun serviceWrapper_callingAppInfoNullWithRemoteCallback_deliversOnFailureInsideDispatch() {
        val tracker = TrackingDispatcher()
        val service = fakeService { _, _ ->
            throw AssertionError("Should not invoke service when CallingAppInfo is null")
        }
        val callback = RecordingCallback(tracker)

        runServiceWrapper(
            service,
            createSupport(tracker),
            callback,
            callingPackage = "com.missing.app",
            callingAppInfoBuilder = { _, _ -> null },
        )

        assertThat(callback.deliveredInsideDispatch).isTrue()
        assertThat(callback.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(callback.failureMessage).contains("com.missing.app")
    }

    // --- Helpers ---

    private fun verifySliceRoundTrip(expectedCredentials: List<GmsCredential>) {
        val tracker = TrackingDispatcher()
        val callback = RecordingCallback(tracker, pullSlice = true)

        createSupport(tracker).deliverResponse(expectedCredentials, sliceCapability, callback)

        assertThat(callback.deliveredInsideDispatch).isTrue()
        callback.assertSliced(expectedCredentials)
    }

    private fun RecordingCallback.assertSliced(
        expected: List<GmsCredential>,
        maxChunkBytes: Int = DEFAULT_MAX_IPC_SIZE_BYTES,
    ) {
        assertThat(failureType).isNull()
        val marker = successResponse!!
        assertThat(marker.reflectCredentialList()).isNull()
        assertThat(marker.credential.type).isEqualTo(TYPE_LARGE_RESPONSE_MARKER)
        assertThat(marker.credential.data.getInt(EXTRA_LARGE_RESPONSE_MECHANISM))
            .isEqualTo(MECHANISM_SLICE_CALLBACK)
        // SliceBinder frees the buffer as soon as the last chunk is delivered.
        assertThat(clearedAfterLastChunk).isTrue()
        assertThat(marker.sliceBinder()!!.isCleared()).isTrue()
        assertThat(sliceChunks.size).isGreaterThan(1)
        sliceChunks.forEach { assertThat(it.size).isAtMost(maxChunkBytes) }
        assertThat(sliceCredentials.map { it.type })
            .containsExactlyElementsIn(expected.map { it.type })
            .inOrder()
        sliceCredentials.zip(expected).forEach { (actual, wanted) ->
            assertThat(actual.data.getByteArray(BLOB_KEY))
                .isEqualTo(wanted.data.getByteArray(BLOB_KEY))
        }
    }

    private fun capabilityBundle(mechanisms: Int, maxSize: Int): Bundle =
        Bundle().apply {
            putInt(EXTRA_LARGE_RESPONSE_MECHANISMS, mechanisms)
            putInt(EXTRA_LARGE_RESPONSE_MAX_SIZE, maxSize)
        }

    private fun createCredential(type: String, sizeBytes: Int): GmsCredential {
        val bytes = ByteArray(sizeBytes) { index -> (index * 29 + 3).toByte() }
        return GmsCredential(type, Bundle().apply { putByteArray(BLOB_KEY, bytes) })
    }

    private fun fakeService(
        onRequest:
            (
                ProviderGetCredentialRequest,
                OutcomeReceiverCompat<GetCredentialResponse, GetCredentialException>,
            ) -> Unit
    ): UiDelegationFulfillmentService =
        object : UiDelegationFulfillmentService() {
            init {
                attachBaseContext(context)
            }

            override fun onGetCredentialRequest(
                request: ProviderGetCredentialRequest,
                callback: OutcomeReceiverCompat<GetCredentialResponse, GetCredentialException>,
            ) = onRequest(request, callback)
        }

    private fun runServiceWrapper(
        service: UiDelegationFulfillmentService,
        support: LargeResponseSupport,
        callback: IGetCredentialCallbacks,
        requestData: Bundle = Bundle(),
        callingPackage: String = context.packageName,
        callingAppInfoBuilder: (Context, GmsCallingAppInfoParcelable) -> CallingAppInfo? =
            { _, appInfo ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    CallingAppInfo.create(appInfo.packageName, SigningInfo(), appInfo.origin)
                } else {
                    @Suppress("DEPRECATION")
                    CallingAppInfo.create(appInfo.packageName, emptyList(), appInfo.origin)
                }
            },
    ) {
        val option =
            GmsCredentialOption(
                "androidx.credentials.TYPE_DIGITAL_CREDENTIAL",
                Bundle(),
                Bundle(),
                "",
                "",
                "",
            )
        UiDelegationFulfillmentProviderPlayServices.ServiceWrapper(
                service = service,
                handler = Handler(Looper.getMainLooper()),
                largeResponseSupport = support,
                isCallerPlayServices = { _, _ -> true },
                callingAppInfoBuilder = callingAppInfoBuilder,
            )
            .onGetCredentialRequest(
                GmsGetCredentialRequest(listOf(option), requestData, ORIGIN, ResultReceiver(null)),
                GmsCallingAppInfoParcelable(callingPackage, emptyList(), ORIGIN),
                callback,
            )
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    /**
     * Runs dispatched blocks inline on the caller thread, recording whether code is executing
     * inside a dispatched coroutine (including nested dispatches such as the slice TTL and chunk
     * delivery). Deterministic replacement for `Dispatchers.IO` + latches.
     */
    private class TrackingDispatcher : CoroutineDispatcher() {
        private var depth = 0

        val isDispatching: Boolean
            get() = depth > 0

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            depth++
            try {
                block.run()
            } finally {
                depth--
            }
        }
    }

    /**
     * Records the outcome delivered to the callback. When [pullSlice] is set, drains the
     * [SliceBinder] over the oneway protocol inside `onSuccess`; deliveries run inline on the
     * [TrackingDispatcher].
     */
    private class RecordingCallback(
        private val tracker: TrackingDispatcher? = null,
        private val pullSlice: Boolean = false,
        private val onSuccessAction: (GmsGetCredentialResponse) -> Unit = {},
        private val onFailureAction: () -> Unit = {},
    ) : IGetCredentialCallbacks.Stub() {
        var successResponse: GmsGetCredentialResponse? = null
        var failureType: String? = null
        var failureMessage: String? = null
        var deliveredInsideDispatch: Boolean? = null
        var sliceChunks: List<ByteArray> = emptyList()
        var sliceCredentials: List<GmsCredential> = emptyList()
        var clearedAfterLastChunk = false

        override fun onSuccess(response: GmsGetCredentialResponse) {
            successResponse = response
            deliveredInsideDispatch = tracker?.isDispatching
            if (pullSlice) {
                val binder = response.sliceBinder()!!
                val chunks = mutableListOf<ByteArray>()
                val declaredSize = response.credential.data.getInt(EXTRA_LARGE_RESPONSE_SIZE)
                val raw = SliceBinderTest.pullAllChunks(binder, declaredSize, chunks)
                clearedAfterLastChunk = binder.isCleared()
                sliceChunks = chunks
                sliceCredentials = unmarshalCredentials(raw)
            }
            onSuccessAction(response)
        }

        override fun onFailure(errorType: String, message: String) {
            failureType = errorType
            failureMessage = message
            deliveredInsideDispatch = tracker?.isDispatching
            onFailureAction()
        }
    }

    private companion object {
        const val BLOB_KEY = "blob"
        const val ORIGIN = "https://origin.example.com"
        const val DELIVERY_THREAD_NAME = "large-response-delivery"

        fun GmsGetCredentialResponse.sliceBinder(): SliceBinder? =
            credential.data.getBinder(EXTRA_LARGE_RESPONSE_PAYLOAD) as? SliceBinder

        fun GmsGetCredentialResponse.reflectCredentialList(): List<*>? =
            javaClass.getMethod("getCredentialList").invoke(this) as? List<*>

        fun unmarshalCredentials(rawBytes: ByteArray): List<GmsCredential> {
            val parcel = Parcel.obtain()
            return try {
                parcel.unmarshall(rawBytes, 0, rawBytes.size)
                parcel.setDataPosition(0)
                val credentials =
                    List(parcel.readInt()) {
                        val type = parcel.readString()!!
                        val data =
                            parcel.readBundle(LargeResponseSupportTest::class.java.classLoader)!!
                        GmsCredential(type, data)
                    }
                assertThat(parcel.dataPosition()).isEqualTo(parcel.dataSize())
                credentials
            } finally {
                parcel.recycle()
            }
        }
    }
}
