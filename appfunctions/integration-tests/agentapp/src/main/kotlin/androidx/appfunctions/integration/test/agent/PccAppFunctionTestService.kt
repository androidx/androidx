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
import kotlinx.coroutines.runBlocking

/**
 * Bound service running in a Private Compute Core sandbox process (`android:privateComputeCore`) to
 * verify [AppFunctionManager] reader fallback behavior from a PCC UID on API 37.
 */
@RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
class PccAppFunctionTestService : Service() {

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
                    else -> return super.onTransact(code, data, reply, flags)
                }
            }
        }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        const val DESCRIPTOR = "androidx.appfunctions.integration.test.agent.IPccTestService"
        const val TRANSACTION_IS_RUNNING_IN_PCC = IBinder.FIRST_CALL_TRANSACTION
        const val TRANSACTION_SEARCH_FUNCTION_IDS = IBinder.FIRST_CALL_TRANSACTION + 1
        const val TRANSACTION_GET_STATE_COUNT = IBinder.FIRST_CALL_TRANSACTION + 2
    }
}
