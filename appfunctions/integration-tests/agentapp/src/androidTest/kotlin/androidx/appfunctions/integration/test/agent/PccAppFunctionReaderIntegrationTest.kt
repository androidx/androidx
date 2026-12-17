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

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import androidx.appfunctions.AppFunctionManager
import androidx.appfunctions.AppFunctionName
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.ADD_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.FunctionIds.CREATE_NOTE_FUNCTION_ID
import androidx.appfunctions.integration.test.agent.AppFunctionMetadataHelper.TARGET_APP_PACKAGE
import androidx.appfunctions.integration.test.agent.TestUtil.awaitAppFunctionsIndexed
import androidx.appfunctions.integration.test.agent.TestUtil.doBlocking
import androidx.appfunctions.integration.test.agent.TestUtil.retryAssert
import androidx.appfunctions.integration.test.agent.TestUtil.setAppFunctionStateRemoteAsync
import androidx.test.filters.LargeTest
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Integration tests verifying [androidx.appfunctions.AppFunctionManager] from a PCC process. */
@SdkSuppress(
    minSdkVersion = Build.VERSION_CODES.CINNAMON_BUN,
    maxSdkVersion = Build.VERSION_CODES.CINNAMON_BUN,
)
@LargeTest
class PccAppFunctionReaderIntegrationTest {
    private val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
    private val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation

    private val targetAppApkFile =
        InstrumentationRegistry.getArguments().getString("TARGET_APP_APK")
            ?: throw IllegalStateException("TARGET_APP_APK argument not found")

    private var serviceConnection: ServiceConnection? = null
    private var pccBinder: IBinder? = null

    @Before
    fun setup() = doBlocking {
        uiAutomation.adoptShellPermissionIdentity(
            Manifest.permission.INSTALL_PACKAGES,
            Manifest.permission.EXECUTE_APP_FUNCTIONS,
        )
        InstallHelper.install(targetAppApkFile)
        targetContext.awaitAppFunctionsIndexed(TARGET_APP_PACKAGE)
        uiAutomation.dropShellPermissionIdentity()

        val pkg = targetContext.packageName
        runShellCommand("cmd pcc_sandbox add-allowed-package $pkg")
        runShellCommand("cmd pcc_sandbox enable-trust-instrumented-clients $pkg")

        val binderQueue = LinkedBlockingQueue<IBinder>()
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    binderQueue.offer(service)
                }

                override fun onServiceDisconnected(name: ComponentName) {}
            }
        val bound =
            targetContext.bindService(
                Intent(targetContext, PccAppFunctionTestService::class.java),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        assertThat(bound).isTrue()
        serviceConnection = connection
        pccBinder =
            checkNotNull(binderQueue.poll(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                "Timed out binding to PccAppFunctionTestService"
            }

        runShellCommand("cmd pcc_sandbox disable-trust-instrumented-clients $pkg")
        assertThat(isRunningInPcc()).isTrue()
    }

    @After
    fun tearDown() {
        val pkg = targetContext.packageName
        serviceConnection?.let { conn ->
            try {
                targetContext.unbindService(conn)
            } catch (_: IllegalArgumentException) {}
        }
        serviceConnection = null
        pccBinder = null
        runShellCommand("cmd pcc_sandbox disable-trust-instrumented-clients $pkg")
        runShellCommand("cmd pcc_sandbox remove-allowed-package $pkg")
        uiAutomation.dropShellPermissionIdentity()
        InstallHelper.uninstall(TARGET_APP_PACKAGE)
    }

    @Test
    fun pccCaller_withReadGlobalAppSearchData_searchesAndGetsStates() {
        uiAutomation.adoptShellPermissionIdentity(READ_GLOBAL_APP_SEARCH_DATA)

        val functionIds = searchFunctionIds(TARGET_APP_PACKAGE)
        assertThat(functionIds).containsAtLeast(ADD_FUNCTION_ID, CREATE_NOTE_FUNCTION_ID)

        val stateCount = getStateCount(TARGET_APP_PACKAGE, listOf(CREATE_NOTE_FUNCTION_ID))
        assertThat(stateCount).isEqualTo(1)
    }

    @Test
    fun pccCaller_withoutReadGlobalAppSearchData_returnsEmptyForOtherPackage() {
        val functionIds = searchFunctionIds(TARGET_APP_PACKAGE)
        assertThat(functionIds).isEmpty()
    }

    @Test
    fun pccCaller_withReadGlobalAppSearchData_observesStateChange() = doBlocking {
        uiAutomation.adoptShellPermissionIdentity(READ_GLOBAL_APP_SEARCH_DATA)
        val targetFunction =
            AppFunctionName(
                packageName = TARGET_APP_PACKAGE,
                functionIdentifier = CREATE_NOTE_FUNCTION_ID,
            )
        val observedIds = mutableSetOf<String>()
        var nextState = AppFunctionManager.APP_FUNCTION_STATE_DISABLED
        var attempt = 0

        startObserving()
        try {
            // Re-toggle every 2s (4 * 500ms retryAssert interval) so a missed toggle during async
            // observer registration is retried without starving the 1s debounce window.
            retryAssert {
                observedIds.addAll(drainObservedStateChanges(TARGET_APP_PACKAGE))
                if (CREATE_NOTE_FUNCTION_ID !in observedIds && attempt % 4 == 0) {
                    setAppFunctionStateRemoteAsync(targetFunction, nextState)
                    nextState =
                        if (nextState == AppFunctionManager.APP_FUNCTION_STATE_DISABLED) {
                            AppFunctionManager.APP_FUNCTION_STATE_ENABLED
                        } else {
                            AppFunctionManager.APP_FUNCTION_STATE_DISABLED
                        }
                }
                attempt++
                assertThat(observedIds).contains(CREATE_NOTE_FUNCTION_ID)
            }
        } finally {
            stopObserving()
            setAppFunctionStateRemoteAsync(
                targetFunction,
                AppFunctionManager.APP_FUNCTION_STATE_DEFAULT,
            )
        }
    }

    private fun startObserving() {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            requireNotNull(pccBinder)
                .transact(PccAppFunctionTestService.TRANSACTION_START_OBSERVING, data, reply, 0)
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun drainObservedStateChanges(packageName: String): List<String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            data.writeString(packageName)
            requireNotNull(pccBinder)
                .transact(
                    PccAppFunctionTestService.TRANSACTION_DRAIN_OBSERVED_STATE_CHANGES,
                    data,
                    reply,
                    0,
                )
            reply.readException()
            mutableListOf<String>().also { reply.readStringList(it) }
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun stopObserving() {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            requireNotNull(pccBinder)
                .transact(PccAppFunctionTestService.TRANSACTION_STOP_OBSERVING, data, reply, 0)
            reply.readException()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun isRunningInPcc(): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            requireNotNull(pccBinder)
                .transact(PccAppFunctionTestService.TRANSACTION_IS_RUNNING_IN_PCC, data, reply, 0)
            reply.readException()
            reply.readBoolean()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun searchFunctionIds(packageName: String): List<String> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            data.writeString(packageName)
            requireNotNull(pccBinder)
                .transact(
                    PccAppFunctionTestService.TRANSACTION_SEARCH_FUNCTION_IDS,
                    data,
                    reply,
                    0,
                )
            reply.readException()
            mutableListOf<String>().also { reply.readStringList(it) }
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun getStateCount(packageName: String, functionIds: List<String>): Int {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PccAppFunctionTestService.DESCRIPTOR)
            data.writeString(packageName)
            data.writeStringList(functionIds)
            requireNotNull(pccBinder)
                .transact(PccAppFunctionTestService.TRANSACTION_GET_STATE_COUNT, data, reply, 0)
            reply.readException()
            reply.readInt()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun runShellCommand(command: String): String {
        val pfd: ParcelFileDescriptor = uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private companion object {
        private const val BIND_TIMEOUT_SECONDS = 15L
        private const val READ_GLOBAL_APP_SEARCH_DATA =
            "android.permission.READ_GLOBAL_APP_SEARCH_DATA"
    }
}
