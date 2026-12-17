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

package androidx.appfunctions.integration.test.agent

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.AppFunctionSearchSpec
import androidx.appfunctions.AppFunctionsChangeEvent
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Bound service running in a Private Compute Core sandbox process (`android:privateComputeCore`) to
 * verify [AppFunctionManager] reader fallback behavior from a PCC UID on API 37.
 */
@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class PccAppFunctionTestService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observeJob = AtomicReference<Job?>()
    private val observedStateChanges = ConcurrentLinkedQueue<AppFunctionName>()
    private val observeError = AtomicReference<Throwable?>()

    private val binder =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                if (reply == null) return false
                when (code) {
                    TRANSACTION_IS_RUNNING_IN_PCC -> {
                        data.enforceInterface(DESCRIPTOR)
                        reply.writeNoException()
                        reply.writeBoolean(Process.isPrivateComputeCoreUid(Process.myUid()))
                        return true
                    }
                    TRANSACTION_SEARCH_FUNCTION_IDS -> {
                        data.enforceInterface(DESCRIPTOR)
                        val packageName = requireNotNull(data.readString())
                        try {
                            val ids = runBlocking {
                                val manager =
                                    checkNotNull(
                                        AppFunctionManager.getInstance(
                                            this@PccAppFunctionTestService
                                        )
                                    )
                                manager
                                    .searchAppFunctions(
                                        AppFunctionSearchSpec(packageNames = setOf(packageName))
                                    )
                                    .map { it.id }
                            }
                            reply.writeNoException()
                            reply.writeStringList(ids)
                        } catch (t: Throwable) {
                            reply.writeException(
                                IllegalStateException(
                                    "searchAppFunctions failed: ${t.stackTraceToString()}"
                                )
                            )
                        }
                        return true
                    }
                    TRANSACTION_GET_STATE_COUNT -> {
                        data.enforceInterface(DESCRIPTOR)
                        val packageName = requireNotNull(data.readString())
                        val functionIds = mutableListOf<String>()
                        data.readStringList(functionIds)
                        try {
                            val count = runBlocking {
                                val manager =
                                    checkNotNull(
                                        AppFunctionManager.getInstance(
                                            this@PccAppFunctionTestService
                                        )
                                    )
                                manager
                                    .getAppFunctionStates(
                                        functionIds.map { AppFunctionName(packageName, it) }
                                    )
                                    .size
                            }
                            reply.writeNoException()
                            reply.writeInt(count)
                        } catch (t: Throwable) {
                            reply.writeException(
                                IllegalStateException(
                                    "getAppFunctionStates failed: ${t.stackTraceToString()}"
                                )
                            )
                        }
                        return true
                    }
                    TRANSACTION_START_OBSERVING -> {
                        data.enforceInterface(DESCRIPTOR)
                        try {
                            observeJob.getAndSet(null)?.cancel()
                            observedStateChanges.clear()
                            observeError.set(null)
                            val manager =
                                checkNotNull(
                                    AppFunctionManager.getInstance(this@PccAppFunctionTestService)
                                )
                            val job = serviceScope.launch {
                                try {
                                    manager.observeAppFunctions().collect { event ->
                                        if (event is AppFunctionsChangeEvent.StatesChanged) {
                                            observedStateChanges.addAll(event.changedFunctionNames)
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    observeError.compareAndSet(null, t)
                                }
                            }
                            observeJob.set(job)
                            reply.writeNoException()
                        } catch (t: Throwable) {
                            reply.writeException(
                                IllegalStateException(
                                    "observeAppFunctions failed: ${t.stackTraceToString()}"
                                )
                            )
                        }
                        return true
                    }
                    TRANSACTION_DRAIN_OBSERVED_STATE_CHANGES -> {
                        data.enforceInterface(DESCRIPTOR)
                        val packageName = requireNotNull(data.readString())
                        val error = observeError.getAndSet(null)
                        if (error != null) {
                            reply.writeException(
                                IllegalStateException(
                                    "observeAppFunctions failed: ${error.stackTraceToString()}"
                                )
                            )
                            return true
                        }
                        val ids = mutableListOf<String>()
                        while (true) {
                            val name = observedStateChanges.poll() ?: break
                            if (name.packageName == packageName) {
                                ids.add(name.functionIdentifier)
                            }
                        }
                        reply.writeNoException()
                        reply.writeStringList(ids)
                        return true
                    }
                    TRANSACTION_STOP_OBSERVING -> {
                        data.enforceInterface(DESCRIPTOR)
                        observeJob.getAndSet(null)?.cancel()
                        reply.writeNoException()
                        return true
                    }
                    else -> return super.onTransact(code, data, reply, flags)
                }
            }
        }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val DESCRIPTOR = "androidx.appfunctions.integration.test.agent.IPccTestService"
        const val TRANSACTION_IS_RUNNING_IN_PCC = IBinder.FIRST_CALL_TRANSACTION
        const val TRANSACTION_SEARCH_FUNCTION_IDS = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_GET_STATE_COUNT = IBinder.FIRST_CALL_TRANSACTION + 2
        const val TRANSACTION_START_OBSERVING = IBinder.FIRST_CALL_TRANSACTION + 3
        const val TRANSACTION_DRAIN_OBSERVED_STATE_CHANGES = IBinder.FIRST_CALL_TRANSACTION + 4
        const val TRANSACTION_STOP_OBSERVING = IBinder.FIRST_CALL_TRANSACTION + 5
    }
}
