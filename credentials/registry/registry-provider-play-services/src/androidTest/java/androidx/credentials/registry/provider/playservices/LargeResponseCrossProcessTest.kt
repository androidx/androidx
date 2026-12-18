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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.os.Process
import android.os.ResultReceiver
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.android.gms.identitycredentials.CallingAppInfoParcelable as GmsCallingAppInfoParcelable
import com.google.android.gms.identitycredentials.Credential as GmsCredential
import com.google.android.gms.identitycredentials.CredentialOption as GmsCredentialOption
import com.google.android.gms.identitycredentials.GetCredentialException as GmsGetCredentialException
import com.google.android.gms.identitycredentials.GetCredentialRequest as GmsGetCredentialRequest
import com.google.android.gms.identitycredentials.GetCredentialResponse as GmsGetCredentialResponse
import com.google.android.gms.identitycredentials.provider.IDelegatedCredentialService
import com.google.android.gms.identitycredentials.provider.IGetCredentialCallbacks
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real cross-process Binder instrumentation tests exercising
 * [UiDelegationFulfillmentProviderPlayServices.ServiceWrapper], [LargeResponseSupport], and
 * [SliceBinder] across two Linux processes (test process <-> `:ttle_remote_provider`).
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class LargeResponseCrossProcessTest {

    private lateinit var context: Context
    private lateinit var fulfillmentService: IDelegatedCredentialService
    private lateinit var fulfillmentConnection: ServiceConnection
    private lateinit var controlMessenger: Messenger
    private lateinit var controlConnection: ServiceConnection
    private lateinit var controlReplyThread: HandlerThread
    private var remotePid: Int = -1

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        controlReplyThread = HandlerThread("ControlReplyThread").apply { start() }

        val fulfillmentLatch = CountDownLatch(1)
        val fulfillmentBinderRef = AtomicReference<IBinder>()
        fulfillmentConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    fulfillmentBinderRef.set(service)
                    fulfillmentLatch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {}
            }
        val fulfillmentIntent =
            Intent(context, LargeResponseRemoteProviderService::class.java).apply {
                action = LargeResponseRemoteProviderService.ACTION_FULFILLMENT
            }
        assertThat(
                context.bindService(
                    fulfillmentIntent,
                    fulfillmentConnection,
                    Context.BIND_AUTO_CREATE,
                )
            )
            .isTrue()
        assertThat(fulfillmentLatch.await(10, TimeUnit.SECONDS)).isTrue()
        fulfillmentService =
            IDelegatedCredentialService.Stub.asInterface(fulfillmentBinderRef.get()!!)

        val controlLatch = CountDownLatch(1)
        val controlBinderRef = AtomicReference<IBinder>()
        controlConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    controlBinderRef.set(service)
                    controlLatch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {}
            }
        val controlIntent =
            Intent(context, LargeResponseRemoteProviderService::class.java).apply {
                action = LargeResponseRemoteProviderService.ACTION_CONTROL
            }
        assertThat(context.bindService(controlIntent, controlConnection, Context.BIND_AUTO_CREATE))
            .isTrue()
        assertThat(controlLatch.await(10, TimeUnit.SECONDS)).isTrue()
        controlMessenger = Messenger(controlBinderRef.get()!!)

        remotePid = queryRemotePid()
    }

    @After
    fun tearDown() {
        runCatching { context.unbindService(fulfillmentConnection) }
        runCatching { context.unbindService(controlConnection) }
        controlReplyThread.quitSafely()
    }

    @Test
    fun remoteProvider_runsInDistinctLinuxProcess() {
        val clientPid = Process.myPid()
        assertThat(remotePid).isGreaterThan(0)
        assertThat(remotePid).isNotEqualTo(clientPid)
    }

    @Test
    fun capabilityOff_oneAndThreeMegabytes_triggerRealTtleAndFailFast() {
        for (sizeMb in listOf(1, 3)) {
            val payloadBytes = sizeMb * 1024 * 1024
            val startMs = SystemClock.elapsedRealtime()
            val outcome =
                executeCrossProcessRequest(
                    payloadSizeBytes = payloadBytes,
                    credentialCount = 1,
                    advertiseSlice = false,
                    maxResponseBytes = 0,
                )
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            assertThat(outcome.credentials).isNull()
            assertThat(outcome.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
            assertThat(outcome.failureMessage).isNotNull()
            assertThat(elapsedMs).isLessThan(4_500L)
        }
    }

    @Test
    fun capabilityOn_oneMegabyteAndThreeMegabyteMultiCredential_transferIntactWithoutBlockingRemoteMainThread() {
        // 1) Single-credential 1 MB: pingRemoteMainLooper() runs mid-pull, so if chunk delivery
        // ever blocked the remote main thread the ping would time out after 5s.
        val oneMbBytes = 1 * 1024 * 1024
        val mainLooperPingSucceeded = AtomicBoolean(false)
        val pingTriggered = AtomicBoolean(false)

        val outcome1Mb =
            executeCrossProcessRequest(
                payloadSizeBytes = oneMbBytes,
                credentialCount = 1,
                advertiseSlice = true,
                maxResponseBytes = BUDGET_32_MIB,
                onMidPull = { chunkIndex ->
                    if (chunkIndex == 2 && pingTriggered.compareAndSet(false, true)) {
                        val pingBundle = pingRemoteMainLooper(pingId = 101)
                        mainLooperPingSucceeded.set(
                            pingBundle.getBoolean(
                                LargeResponseRemoteProviderService.EXTRA_IS_MAIN_THREAD
                            )
                        )
                    }
                },
            )
        assertThat(outcome1Mb.failureType).isNull()
        assertThat(outcome1Mb.wasSliced).isTrue()
        assertThat(outcome1Mb.chunkCount).isGreaterThan(1)
        assertThat(pingTriggered.get()).isTrue()
        assertThat(mainLooperPingSucceeded.get()).isTrue()
        verifyPayloadIntegrity(outcome1Mb.credentials!!, expectedCount = 1, oneMbBytes, seed = 1)

        // 2) Multi-credential 3 MB total (2 x 1.5 MB) transferred intact across processes.
        val perCredBytes = 1_536 * 1024 // 1.5 MiB x 2 = 3 MiB
        val outcome3Mb =
            executeCrossProcessRequest(
                payloadSizeBytes = perCredBytes,
                credentialCount = 2,
                advertiseSlice = true,
                maxResponseBytes = BUDGET_32_MIB,
                seed = 7,
            )
        assertThat(outcome3Mb.failureType).isNull()
        assertThat(outcome3Mb.wasSliced).isTrue()
        assertThat(outcome3Mb.chunkCount).isGreaterThan(40)
        verifyPayloadIntegrity(outcome3Mb.credentials!!, expectedCount = 2, perCredBytes, seed = 7)
    }

    @Test
    fun overBudget_onePointFiveMegabytesWithOneMibLimit_failsFastWithSizeLimitMessage() {
        val payloadBytes = 1_536 * 1024 // 1.5 MiB
        val oneMibLimit = 1 * 1024 * 1024 // 1 MiB
        val startMs = SystemClock.elapsedRealtime()
        val outcome =
            executeCrossProcessRequest(
                payloadSizeBytes = payloadBytes,
                credentialCount = 1,
                advertiseSlice = true,
                maxResponseBytes = oneMibLimit,
            )
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        assertThat(outcome.credentials).isNull()
        assertThat(outcome.failureType).isEqualTo(GmsGetCredentialException.ERROR_TYPE_UNKNOWN)
        assertThat(outcome.failureMessage).contains("exceeds limit")
        assertThat(outcome.failureMessage).contains("$oneMibLimit bytes")
        assertThat(elapsedMs).isLessThan(4_500L)
    }

    @Test
    fun stabilityLoop_consecutiveOneMegabyteTransfers_allSucceedWithoutLeaks() {
        val iterations = 20
        val payloadBytes = 1 * 1024 * 1024
        for (i in 1..iterations) {
            val outcome =
                executeCrossProcessRequest(
                    payloadSizeBytes = payloadBytes,
                    credentialCount = 1,
                    advertiseSlice = true,
                    maxResponseBytes = BUDGET_32_MIB,
                    seed = i,
                )
            assertThat(outcome.failureType).isNull()
            assertThat(outcome.wasSliced).isTrue()
            verifyPayloadIntegrity(outcome.credentials!!, expectedCount = 1, payloadBytes, seed = i)
        }
    }

    @Test
    fun cancel_midTransfer_releasesSliceSoLaterPullReportsError() {
        val sliceBinder = requestUnpulledSlice()
        val receiver = QueueingChunkReceiver()

        sendPull(sliceBinder, offset = 0, receiver)
        val first = receiver.next<ChunkEvent.Chunk>()
        sendCancel(sliceBinder)
        sendPull(sliceBinder, offset = first.bytes.size, receiver)

        val error = receiver.next<ChunkEvent.Error>()
        assertThat(error.offset).isEqualTo(first.bytes.size)
        assertThat(error.message).contains("released")
    }

    @Test
    fun hungChunkCallback_doesNotBlockRemoteProviderAndCancelStillReleases() {
        val sliceBinder = requestUnpulledSlice()
        val enteredCallback = CountDownLatch(1)
        val releaseCallback = CountDownLatch(1)
        val hungReceiver =
            QueueingChunkReceiver(
                onChunk = {
                    enteredCallback.countDown()
                    releaseCallback.await(10, TimeUnit.SECONDS)
                }
            )
        try {
            sendPull(sliceBinder, offset = 0, hungReceiver)
            assertThat(enteredCallback.await(5, TimeUnit.SECONDS)).isTrue()

            // The remote delivery thread is stuck inside our ON_CHUNK, yet the remote main thread
            // and Binder threads keep serving calls, including the oneway CANCEL.
            assertThat(
                    pingRemoteMainLooper(pingId = 202)
                        .getBoolean(LargeResponseRemoteProviderService.EXTRA_IS_MAIN_THREAD)
                )
                .isTrue()
            assertThat(sliceBinder.pingBinder()).isTrue()
            sendCancel(sliceBinder)
        } finally {
            releaseCallback.countDown()
        }

        val first = hungReceiver.next<ChunkEvent.Chunk>()
        val receiver = QueueingChunkReceiver()
        sendPull(sliceBinder, offset = first.bytes.size, receiver)
        val error = receiver.next<ChunkEvent.Error>()
        assertThat(error.message).contains("released")
    }

    @Test
    fun pullWithWrongInterfaceToken_isIgnoredAndSliceStillServesValidPull() {
        val sliceBinder = requestUnpulledSlice()
        val receiver = QueueingChunkReceiver()
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken("com.example.NotSliceBinder")
            data.writeInt(0)
            data.writeStrongBinder(receiver)
            assertThat(
                    sliceBinder.transact(SliceBinder.PULL_SLICE, data, null, IBinder.FLAG_ONEWAY)
                )
                .isTrue()
        } finally {
            data.recycle()
        }
        assertThat(receiver.events.poll(500, TimeUnit.MILLISECONDS)).isNull()

        sendPull(sliceBinder, offset = 0, receiver)
        assertThat(receiver.events.poll(5, TimeUnit.SECONDS))
            .isInstanceOf(ChunkEvent.Chunk::class.java)
        sendCancel(sliceBinder)
    }

    private fun requestUnpulledSlice(): IBinder {
        val outcome =
            executeCrossProcessRequest(
                payloadSizeBytes = 1 * 1024 * 1024,
                credentialCount = 1,
                advertiseSlice = true,
                maxResponseBytes = BUDGET_32_MIB,
                pullSlice = false,
            )
        assertThat(outcome.wasSliced).isTrue()
        return outcome.sliceBinder!!
    }

    private data class RequestOutcome(
        val credentials: List<GmsCredential>?,
        val wasSliced: Boolean,
        val declaredSliceSize: Int,
        val chunkCount: Int,
        val failureType: String?,
        val failureMessage: String?,
        val sliceBinder: IBinder? = null,
    )

    private fun executeCrossProcessRequest(
        payloadSizeBytes: Int,
        credentialCount: Int,
        advertiseSlice: Boolean,
        maxResponseBytes: Int,
        seed: Int = 1,
        onMidPull: ((Int) -> Unit)? = null,
        pullSlice: Boolean = true,
    ): RequestOutcome {
        val requestData =
            Bundle().apply {
                putInt(
                    LargeResponseRemoteProviderService.EXTRA_PAYLOAD_SIZE_BYTES,
                    payloadSizeBytes,
                )
                putInt(LargeResponseRemoteProviderService.EXTRA_CREDENTIAL_COUNT, credentialCount)
                putInt(LargeResponseRemoteProviderService.EXTRA_PAYLOAD_SEED, seed)
                if (advertiseSlice) {
                    putInt(
                        LargeResponseSupport.EXTRA_LARGE_RESPONSE_MECHANISMS,
                        LargeResponseSupport.MECHANISM_BIT_SLICE_CALLBACK,
                    )
                    putInt(LargeResponseSupport.EXTRA_LARGE_RESPONSE_MAX_SIZE, maxResponseBytes)
                }
            }

        val gmsRequest =
            GmsGetCredentialRequest(
                listOf(
                    GmsCredentialOption(
                        "androidx.credentials.TYPE_DIGITAL_CREDENTIAL",
                        Bundle(),
                        Bundle(),
                        "",
                        "",
                        "",
                    )
                ),
                requestData,
                "https://origin.example.com",
                ResultReceiver(null),
            )
        val callingAppInfo =
            GmsCallingAppInfoParcelable(
                context.packageName,
                emptyList(),
                "https://origin.example.com",
            )

        val latch = CountDownLatch(1)
        val responseRef = AtomicReference<GmsGetCredentialResponse>()
        val failureTypeRef = AtomicReference<String>()
        val failureMsgRef = AtomicReference<String>()

        // Like GMS, onSuccess only records the marker; chunks are pulled after it returns.
        val callback =
            object : IGetCredentialCallbacks.Stub() {
                override fun onSuccess(response: GmsGetCredentialResponse) {
                    responseRef.set(response)
                    latch.countDown()
                }

                override fun onFailure(errorType: String, message: String) {
                    failureTypeRef.set(errorType)
                    failureMsgRef.set(message)
                    latch.countDown()
                }
            }

        fulfillmentService.onGetCredentialRequest(gmsRequest, callingAppInfo, callback)
        assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue()

        val response: GmsGetCredentialResponse? = responseRef.get()
        if (
            response == null ||
                response.credential.type != LargeResponseSupport.TYPE_LARGE_RESPONSE_MARKER
        ) {
            return RequestOutcome(
                credentials = response?.credentials,
                wasSliced = false,
                declaredSliceSize = 0,
                chunkCount = 0,
                failureType = failureTypeRef.get(),
                failureMessage = failureMsgRef.get(),
            )
        }
        val marker = response.credential
        assertThat(response.javaClass.getMethod("getCredentialList").invoke(response)).isNull()
        assertThat(marker.data.getInt(LargeResponseSupport.EXTRA_LARGE_RESPONSE_MECHANISM))
            .isEqualTo(LargeResponseSupport.MECHANISM_SLICE_CALLBACK)
        val declaredSize = marker.data.getInt(LargeResponseSupport.EXTRA_LARGE_RESPONSE_SIZE)
        val sliceBinder = marker.data.getBinder(LargeResponseSupport.EXTRA_LARGE_RESPONSE_PAYLOAD)!!
        if (!pullSlice) {
            return RequestOutcome(
                credentials = null,
                wasSliced = true,
                declaredSliceSize = declaredSize,
                chunkCount = 0,
                failureType = null,
                failureMessage = null,
                sliceBinder = sliceBinder,
            )
        }
        val (rawBytes, chunkCount) = pullAllChunks(sliceBinder, declaredSize, onMidPull)
        return RequestOutcome(
            credentials = unmarshalCredentials(rawBytes),
            wasSliced = true,
            declaredSliceSize = declaredSize,
            chunkCount = chunkCount,
            failureType = null,
            failureMessage = null,
        )
    }

    /** Pulls every chunk over the oneway `PULL_SLICE` + synchronous chunk callback protocol. */
    private fun pullAllChunks(
        binder: IBinder,
        declaredSize: Int,
        onMidPull: ((Int) -> Unit)?,
    ): Pair<ByteArray, Int> {
        val result = ByteArray(declaredSize)
        val receiver = QueueingChunkReceiver()
        var offset = 0
        var chunkCount = 0
        while (offset < declaredSize) {
            sendPull(binder, offset, receiver)
            val chunk = receiver.next<ChunkEvent.Chunk>()
            assertThat(chunk.offset).isEqualTo(offset)
            assertThat(chunk.bytes.size).isGreaterThan(0)
            assertThat(chunk.bytes.size).isAtMost(declaredSize - offset)
            chunk.bytes.copyInto(result, offset)
            offset += chunk.bytes.size
            chunkCount++

            onMidPull?.invoke(chunkCount)
        }
        return result to chunkCount
    }

    private sealed interface ChunkEvent {
        class Chunk(val offset: Int, val bytes: ByteArray) : ChunkEvent

        class Error(val offset: Int, val message: String?) : ChunkEvent
    }

    /** Polls the next event, failing with a Truth message on timeout or an unexpected type. */
    private inline fun <reified T : ChunkEvent> QueueingChunkReceiver.next(): T {
        val event = events.poll(5, TimeUnit.SECONDS)
        assertThat(event).isInstanceOf(T::class.java)
        return event as T
    }

    /** GMS-side chunk callback: queues each chunk or error and accepts it. */
    private class QueueingChunkReceiver(private val onChunk: () -> Unit = {}) : Binder() {
        val events = LinkedBlockingQueue<ChunkEvent>()

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                SliceBinder.ON_CHUNK -> {
                    data.enforceInterface(SliceBinder.CALLBACK_DESCRIPTOR)
                    events.add(ChunkEvent.Chunk(data.readInt(), data.createByteArray()!!))
                    onChunk()
                }
                SliceBinder.ON_ERROR -> {
                    data.enforceInterface(SliceBinder.CALLBACK_DESCRIPTOR)
                    events.add(ChunkEvent.Error(data.readInt(), data.readString()))
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            reply?.writeNoException()
            return true
        }
    }

    private fun sendPull(binder: IBinder, offset: Int, callback: IBinder) =
        transactOneway(binder, SliceBinder.PULL_SLICE) {
            writeInt(offset)
            writeStrongBinder(callback)
        }

    private fun sendCancel(binder: IBinder) = transactOneway(binder, SliceBinder.CANCEL) {}

    private fun transactOneway(binder: IBinder, code: Int, writeArgs: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(SliceBinder.DESCRIPTOR)
            data.writeArgs()
            assertThat(binder.transact(code, data, null, IBinder.FLAG_ONEWAY)).isTrue()
        } finally {
            data.recycle()
        }
    }

    private fun unmarshalCredentials(rawBytes: ByteArray): List<GmsCredential> {
        val parcel = Parcel.obtain()
        return try {
            parcel.unmarshall(rawBytes, 0, rawBytes.size)
            parcel.setDataPosition(0)
            val count = parcel.readInt()
            assertThat(count).isGreaterThan(0)
            val list = mutableListOf<GmsCredential>()
            for (i in 0 until count) {
                val type = parcel.readString()!!
                val data = parcel.readBundle(null)!!
                assertThat(data.hasFileDescriptors()).isFalse()
                list.add(GmsCredential(type, data))
            }
            assertThat(parcel.dataPosition()).isEqualTo(rawBytes.size)
            list
        } finally {
            parcel.recycle()
        }
    }

    private fun verifyPayloadIntegrity(
        credentials: List<GmsCredential>,
        expectedCount: Int,
        expectedSizeBytes: Int,
        seed: Int,
    ) {
        assertThat(credentials).hasSize(expectedCount)
        for (index in 0 until expectedCount) {
            val cred = credentials[index]
            assertThat(cred.type).isEqualTo("androidx.credentials.test.LARGE_$index")
            val blob = cred.data.getByteArray(LargeResponseRemoteProviderService.EXTRA_BLOB)!!
            val expectedBytes =
                LargeResponseRemoteProviderService.generateDeterministicPayload(
                    expectedSizeBytes,
                    seed + index * 97,
                )
            assertThat(blob.size).isEqualTo(expectedSizeBytes)
            val actualCrc = LargeResponseRemoteProviderService.crc32Of(blob)
            val declaredCrc = cred.data.getLong(LargeResponseRemoteProviderService.EXTRA_CRC32)
            val expectedCrc = LargeResponseRemoteProviderService.crc32Of(expectedBytes)
            assertThat(actualCrc).isEqualTo(declaredCrc)
            assertThat(actualCrc).isEqualTo(expectedCrc)
            assertThat(blob).isEqualTo(expectedBytes)
            assertThat(cred.data.getInt(LargeResponseRemoteProviderService.EXTRA_REMOTE_PID))
                .isEqualTo(remotePid)
        }
    }

    private fun queryRemotePid(): Int {
        val replyBundle =
            sendControlMessage(LargeResponseRemoteProviderService.MSG_GET_PID, arg1 = 0)
        return replyBundle.getInt(LargeResponseRemoteProviderService.EXTRA_REMOTE_PID, -1)
    }

    private fun pingRemoteMainLooper(pingId: Int): Bundle =
        sendControlMessage(LargeResponseRemoteProviderService.MSG_PING_MAIN_LOOPER, arg1 = pingId)

    private fun sendControlMessage(what: Int, arg1: Int): Bundle {
        val latch = CountDownLatch(1)
        val bundleRef = AtomicReference<Bundle>()
        val replyMessenger =
            Messenger(
                object : Handler(controlReplyThread.looper) {
                    override fun handleMessage(msg: Message) {
                        bundleRef.set(Bundle(msg.data))
                        latch.countDown()
                    }
                }
            )
        val msg = Message.obtain(null, what, arg1, 0).apply { replyTo = replyMessenger }
        controlMessenger.send(msg)
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue()
        return bundleRef.get()!!
    }

    private companion object {
        private const val BUDGET_32_MIB = 32 * 1024 * 1024
    }
}
