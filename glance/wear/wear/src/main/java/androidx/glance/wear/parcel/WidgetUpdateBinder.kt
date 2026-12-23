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

package androidx.glance.wear.parcel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build.VERSION
import android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE
import android.os.IBinder
import android.os.IInterface
import android.provider.Settings
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A binder wrapper that handles binding to a SysUi service, sending update requests, and unbinding.
 *
 * @param ServiceType the binder interface type
 * @param UpdateData the data type used in an update request
 * @param action the intent action used to bind to the service
 * @param asInterface a function that converts a binder interface to the service interface
 * @param dispatcher the dispatcher used for background operations
 * @param sendRequest a function that sends the update request using the service interface
 */
internal class WidgetUpdateBinder<ServiceType : IInterface, UpdateData>(
    context: Context,
    private val action: String,
    private val asInterface: (IBinder?) -> ServiceType?,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sendRequest: suspend (serviceType: ServiceType, updateData: UpdateData) -> Unit,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()

    // Guarded by [lock].
    private var activeConnection: BoundConnection? = null
    private var idleUnbindJob: Job? = null

    suspend fun requestUpdate(updateData: UpdateData) {
        withContext(dispatcher) {
            val connection = acquireConnection()
            try {
                val service = connection.serviceDeferred.await()
                connection.disconnectError?.let { throw it }
                coroutineScope {
                    val disconnectWatcher = launch {
                        throw connection.disconnectedDeferred.await()
                    }
                    try {
                        sendRequest.invoke(service, updateData)
                    } finally {
                        disconnectWatcher.cancel()
                    }
                }
            } finally {
                releaseConnection(connection)
            }
        }
    }

    private fun acquireConnection(): BoundConnection =
        synchronized(lock) {
            idleUnbindJob?.cancel()
            idleUnbindJob = null

            val existing = activeConnection
            if (existing != null && !existing.isDisconnected) {
                existing.activeRequests++
                return existing
            }
            if (existing != null) {
                activeConnection = null
                existing.unbindOnce()
            }

            val newConnection = bindNewConnection()
            newConnection.activeRequests = 1
            if (!newConnection.isDisconnected) {
                activeConnection = newConnection
            }
            newConnection
        }

    private fun bindNewConnection(): BoundConnection {
        val intent = buildUpdateBindIntent(appContext, action)
        if (intent == null) {
            Log.e(TAG, "Could not build bind intent for $action. Widget updates disabled.")
            throw IllegalStateException("Could not build bind intent for $action")
        }

        val boundConnection = BoundConnection()
        val bound =
            try {
                appContext.bindService(intent, boundConnection, Context.BIND_AUTO_CREATE)
            } catch (ex: Exception) {
                boundConnection.unbindOnce()
                throw ex
            }
        if (!bound) {
            boundConnection.unbindOnce()
            throw IllegalStateException("Binding failed for ${intent.`package`}")
        }
        return boundConnection
    }

    private fun releaseConnection(connection: BoundConnection) {
        synchronized(lock) {
            connection.activeRequests--
            if (connection.activeRequests > 0) {
                return
            }
            if (activeConnection !== connection) {
                connection.unbindOnce()
                return
            }
            // Unbind immediately if the connection disconnected or never finished connecting
            // (for example, after a caller timed out) so subsequent requests start a fresh bind.
            if (connection.isDisconnected || !connection.serviceDeferred.isCompleted) {
                activeConnection = null
                connection.unbindOnce()
                return
            }
            idleUnbindJob?.cancel()
            idleUnbindJob = scope.launch {
                delay(IDLE_TIMEOUT_MS)
                unbindIfIdle(connection)
            }
        }
    }

    private fun unbindIfIdle(connection: BoundConnection) {
        synchronized(lock) {
            if (activeConnection === connection && connection.activeRequests == 0) {
                activeConnection = null
                idleUnbindJob = null
                connection.unbindOnce()
            }
        }
    }

    private inner class BoundConnection : ServiceConnection {
        val serviceDeferred = CompletableDeferred<ServiceType>()
        val disconnectedDeferred = CompletableDeferred<IllegalStateException>()
        private val unbound = AtomicBoolean(false)

        @Volatile var disconnectError: IllegalStateException? = null

        // Guarded by [lock].
        var activeRequests: Int = 0

        val isDisconnected: Boolean
            get() = disconnectError != null

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            val localService = asInterface(service)
            if (localService != null) {
                serviceDeferred.complete(localService)
            } else {
                Log.e(TAG, "Binder Interface is null for action: $action")
                failConnection(
                    IllegalStateException("Binder interface is null for action: $action")
                )
            }
        }

        override fun onNullBinding(name: ComponentName?) {
            Log.e(TAG, "Null binding for action: $action")
            failConnection(IllegalStateException("Null binding for action: $action"))
        }

        override fun onServiceDisconnected(name: ComponentName) {
            failConnection(IllegalStateException("Service disconnected for action: $action"))
        }

        override fun onBindingDied(name: ComponentName?) {
            failConnection(IllegalStateException("Binding died for action: $action"))
        }

        private fun failConnection(error: IllegalStateException) {
            disconnectError = error
            serviceDeferred.completeExceptionally(error)
            disconnectedDeferred.complete(error)
            scope.launch { unbindOnce() }
        }

        fun unbindOnce() {
            if (unbound.compareAndSet(false, true)) {
                try {
                    appContext.unbindService(this)
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "Service is already unbound.", e)
                } catch (e: Exception) {
                    Log.w(TAG, "Error while unbinding", e)
                }
            }
        }
    }

    internal companion object {
        private const val TAG = "WidgetUpdateBinder"
        const val DEFAULT_TARGET_SYSUI = "com.google.android.wearable.app"
        const val SYSUI_SETTINGS_KEY = "clockwork_sysui_package"
        const val CATEGORY_HOME_MAIN = "${Intent.CATEGORY_HOME}_MAIN"
        internal const val IDLE_TIMEOUT_MS = 1000L

        private fun buildUpdateBindIntent(context: Context, action: String): Intent? {
            val bindIntent = Intent(action).apply { `package` = getSysUiPackageName(context) }

            // Find the concrete ComponentName of the service that implements what we need.
            val services =
                context.packageManager.queryIntentServices(
                    bindIntent,
                    PackageManager.GET_META_DATA or PackageManager.GET_RESOLVED_FILTER,
                )

            if (services.isEmpty()) {
                Log.w(TAG, "Couldn't find any services filtering on $action")
                return null
            }

            services.first().serviceInfo.let { bindIntent.setClassName(it.packageName, it.name) }

            return bindIntent
        }

        private fun getSysUiPackageName(context: Context): String? {
            if (
                VERSION.SDK_INT == UPSIDE_DOWN_CAKE &&
                    (context.applicationInfo.targetSdkVersion > UPSIDE_DOWN_CAKE)
            ) {
                return getSysUiPackageNameOnU(context)
            }

            val sysUiPackageName =
                Settings.Global.getString(context.contentResolver, SYSUI_SETTINGS_KEY)
            return if (sysUiPackageName.isNullOrEmpty()) {
                DEFAULT_TARGET_SYSUI
            } else {
                sysUiPackageName
            }
        }

        private fun getSysUiPackageNameOnU(context: Context): String? {
            val queryIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(CATEGORY_HOME_MAIN) }
            val homeActivity =
                context.packageManager.resolveActivity(
                    queryIntent,
                    PackageManager.MATCH_DEFAULT_ONLY,
                )
            if (homeActivity == null) {
                Log.e(TAG, "Couldn't find SysUi packageName")
                return DEFAULT_TARGET_SYSUI
            }
            return homeActivity.activityInfo.packageName
        }
    }
}
