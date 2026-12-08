/*
 * Copyright 2018 The Android Open Source Project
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
package androidx.room3

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import androidx.room3.Room.LOG_TAG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Handles all the communication from [RoomDatabase] and [InvalidationTracker] to
 * [MultiInstanceInvalidationService].
 *
 * @param context The Context to be used for binding [IMultiInstanceInvalidationService].
 * @param name The name of the database file.
 * @param invalidationTracker The [InvalidationTracker]
 */
internal class MultiInstanceInvalidationClient(
    context: Context,
    val name: String,
    val invalidationTracker: InvalidationTracker,
) {
    private val appContext = context.applicationContext
    private val coroutineScope = invalidationTracker.database.getCoroutineScope()

    private val serviceLock = Any()

    private sealed interface ServiceState {
        object Stopped : ServiceState

        object Connecting : ServiceState

        class Connected(
            val service: IMultiInstanceInvalidationService,
            val clientId: Int,
        ) : ServiceState
    }

    private val serviceState = MutableStateFlow<ServiceState>(ServiceState.Stopped)

    /** The set of tables ids invalidated from another instance. */
    private val invalidatedTables =
        MutableSharedFlow<Set<String>>(
            replay = 0,
            extraBufferCapacity = 0,
            onBufferOverflow = BufferOverflow.SUSPEND,
        )

    /** All tables invalidation flow collecting job to notify service of changes. */
    private var job: Job? = null

    private val invalidationCallback: IMultiInstanceInvalidationCallback =
        object : IMultiInstanceInvalidationCallback.Stub() {
            override fun onInvalidation(tables: Array<out String>) {
                coroutineScope.launch {
                    val invalidatedTablesSet = setOf(*tables)
                    invalidatedTables.emit(invalidatedTablesSet)
                }
            }

            override fun getInterfaceVersion(): Int = VERSION
        }

    private val serviceConnection: ServiceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (serviceState.value == ServiceState.Stopped) {
                    return
                }
                registerCallback(IMultiInstanceInvalidationService.Stub.asInterface(service))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                serviceState.update { state ->
                    if (state is ServiceState.Connected) ServiceState.Connecting else state
                }
            }
        }

    private fun registerCallback(service: IMultiInstanceInvalidationService) {
        try {
            val clientId = service.registerCallback(invalidationCallback, name)
            if (clientId == 0) {
                return
            }
            val connected = ServiceState.Connected(service, clientId)
            if (!serviceState.compareAndSet(ServiceState.Connecting, connected)) {
                // Client was stopped (or already connected) while still registering.
                service.unregisterCallback(invalidationCallback, clientId)
            }
        } catch (e: RemoteException) {
            Log.w(LOG_TAG, "Cannot register multi-instance invalidation callback", e)
        }
    }

    fun start(serviceIntent: Intent) {
        synchronized(serviceLock) {
            if (!serviceState.compareAndSet(ServiceState.Stopped, ServiceState.Connecting)) {
                return
            }
            // Launch with UNDISPATCHED so table observers are setup synchronously before
            // start() returns, preventing missed invalidations when the first database
            // interaction is a write.
            job =
                coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    invalidationTracker.createAllTablesFlow().collect { tables ->
                        if (serviceState.value == ServiceState.Stopped) {
                            throw CancellationException()
                        }
                        val connected =
                            serviceState.filterIsInstance<ServiceState.Connected>().first()
                        if (serviceState.value == ServiceState.Stopped) {
                            throw CancellationException()
                        }
                        try {
                            connected.service.broadcastInvalidation(
                                connected.clientId,
                                tables.toTypedArray(),
                            )
                        } catch (e: RemoteException) {
                            Log.w(LOG_TAG, "Cannot broadcast invalidation", e)
                        }
                    }
                }
            appContext.bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)
        }
    }

    fun stop() {
        synchronized(serviceLock) {
            val previousState = serviceState.getAndUpdate { ServiceState.Stopped }
            if (previousState == ServiceState.Stopped) {
                return
            }
            job?.cancel()
            job = null
            if (previousState is ServiceState.Connected) {
                try {
                    previousState.service.unregisterCallback(
                        invalidationCallback,
                        previousState.clientId,
                    )
                } catch (e: RemoteException) {
                    Log.w(LOG_TAG, "Cannot unregister multi-instance invalidation callback", e)
                }
            }
            appContext.unbindService(serviceConnection)
        }
    }

    fun createFlow(resolvedTableNames: Array<out String>): Flow<Set<String>> =
        invalidatedTables.mapNotNull { invalidatedTableNames ->
            resolvedTableNames.intersect(invalidatedTableNames).ifEmpty { null }
        }
}
