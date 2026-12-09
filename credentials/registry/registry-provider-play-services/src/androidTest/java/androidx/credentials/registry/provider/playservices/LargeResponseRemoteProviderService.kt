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

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.core.os.OutcomeReceiverCompat
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.ProviderGetCredentialRequest
import androidx.credentials.registry.provider.UiDelegationFulfillmentService
import java.util.zip.CRC32

/**
 * Remote-process (`android:process=":ttle_remote_provider"`) service that hosts the real
 * [UiDelegationFulfillmentProviderPlayServices.ServiceWrapper] + [LargeResponseSupport] + [SliceBinder]
 * stack for cross-process Binder instrumentation verification.
 *
 * Bind with [ACTION_FULFILLMENT] to receive the real [IDelegatedCredentialService] binder (with
 * Play Services UID verification bypassed for the instrumentation test caller), or bind with
 * [ACTION_CONTROL] to query the remote PID and ping the remote process's main Looper while a
 * chunked pull is in progress.
 */
class LargeResponseRemoteProviderService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val fulfillmentService: UiDelegationFulfillmentService by lazy {
        object : UiDelegationFulfillmentService() {
            init {
                attachBaseContext(this@LargeResponseRemoteProviderService)
            }

            override fun onGetCredentialRequest(
                request: ProviderGetCredentialRequest,
                callback: OutcomeReceiverCompat<GetCredentialResponse, GetCredentialException>,
            ) {
                val source = request.sourceBundle ?: Bundle.EMPTY
                val payloadSizeBytes = source.getInt(EXTRA_PAYLOAD_SIZE_BYTES, 0)
                val credentialCount = source.getInt(EXTRA_CREDENTIAL_COUNT, 1).coerceAtLeast(1)
                val seed = source.getInt(EXTRA_PAYLOAD_SEED, 1)

                val credentials =
                    List(credentialCount) { index ->
                        val bytes =
                            generateDeterministicPayload(payloadSizeBytes, seed + index * 97)
                        val checksum = crc32Of(bytes)
                        val data =
                            Bundle().apply {
                                putByteArray(EXTRA_BLOB, bytes)
                                putLong(EXTRA_CRC32, checksum)
                                putInt(EXTRA_REMOTE_PID, Process.myPid())
                                putString(EXTRA_PROVIDER_THREAD, Thread.currentThread().name)
                                putInt(EXTRA_CREDENTIAL_INDEX, index)
                            }
                        CustomCredential("androidx.credentials.test.LARGE_$index", data)
                    }

                // Intentionally call callback.onResult directly on the main thread to prove
                // LargeResponseSupport offloads sizing, marshalling, and Binder IPC off main.
                callback.onResult(GetCredentialResponse(credentials))
            }
        }
    }

    private val delegatedServiceBinder: IBinder by lazy {
        UiDelegationFulfillmentProviderPlayServices.ServiceWrapper(
                service = fulfillmentService,
                handler = mainHandler,
                isCallerPlayServices = { _, _ -> true },
            )
            .asBinder()
    }

    private val controlMessenger: Messenger by lazy {
        Messenger(
            object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) {
                    val replyTo = msg.replyTo ?: return
                    when (msg.what) {
                        MSG_GET_PID -> {
                            val reply =
                                Message.obtain(null, MSG_GET_PID).apply {
                                    data =
                                        Bundle().apply {
                                            putInt(EXTRA_REMOTE_PID, Process.myPid())
                                            putString(
                                                EXTRA_PROVIDER_THREAD,
                                                Thread.currentThread().name,
                                            )
                                        }
                                }
                            replyTo.send(reply)
                        }
                        MSG_PING_MAIN_LOOPER -> {
                            val pingId = msg.arg1
                            val isMain = Looper.myLooper() == Looper.getMainLooper()
                            val reply =
                                Message.obtain(null, MSG_PING_MAIN_LOOPER, pingId, 0).apply {
                                    data =
                                        Bundle().apply {
                                            putInt(EXTRA_REMOTE_PID, Process.myPid())
                                            putBoolean(EXTRA_IS_MAIN_THREAD, isMain)
                                        }
                                }
                            replyTo.send(reply)
                        }
                        else -> super.handleMessage(msg)
                    }
                }
            }
        )
    }

    override fun onBind(intent: Intent?): IBinder? {
        return when (intent?.action) {
            ACTION_CONTROL -> controlMessenger.binder
            else -> delegatedServiceBinder
        }
    }

    companion object {
        const val ACTION_FULFILLMENT =
            "androidx.credentials.registry.provider.playservices.test.ACTION_FULFILLMENT"
        const val ACTION_CONTROL =
            "androidx.credentials.registry.provider.playservices.test.ACTION_CONTROL"

        const val MSG_GET_PID = 1
        const val MSG_PING_MAIN_LOOPER = 2

        const val EXTRA_PAYLOAD_SIZE_BYTES = "test.extra.PAYLOAD_SIZE_BYTES"
        const val EXTRA_CREDENTIAL_COUNT = "test.extra.CREDENTIAL_COUNT"
        const val EXTRA_PAYLOAD_SEED = "test.extra.PAYLOAD_SEED"
        const val EXTRA_BLOB = "test.extra.BLOB"
        const val EXTRA_CRC32 = "test.extra.CRC32"
        const val EXTRA_REMOTE_PID = "test.extra.REMOTE_PID"
        const val EXTRA_PROVIDER_THREAD = "test.extra.PROVIDER_THREAD"
        const val EXTRA_CREDENTIAL_INDEX = "test.extra.CREDENTIAL_INDEX"
        const val EXTRA_IS_MAIN_THREAD = "test.extra.IS_MAIN_THREAD"

        fun generateDeterministicPayload(sizeBytes: Int, seed: Int): ByteArray =
            ByteArray(sizeBytes) { index -> ((index * 31 + seed * 17) and 0xFF).toByte() }

        fun crc32Of(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value
    }
}
