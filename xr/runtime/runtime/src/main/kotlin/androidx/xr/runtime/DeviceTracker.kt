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

// ConcurrentHashMap's lost-update bug only affects Lollipop, which is below this library's minSdk.
@file:Suppress("BanConcurrentHashMap")

package androidx.xr.runtime

import android.companion.virtual.VirtualDeviceManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.DisplayManager.EVENT_TYPE_DISPLAY_ADDED
import android.hardware.display.DisplayManager.EVENT_TYPE_DISPLAY_REMOVED
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.xr.runtime.interfaces.XrDeviceCapabilityProviderFactory
import androidx.xr.runtime.internal.XrInstanceManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Tracks the [XrDevice]s that are available to an application.
 *
 * It's the common backend of the APIs that report [XrDevice]s, so they all report the same
 * [XrDevice] instance for a device. Use [DeviceTracker.getInstance] to get the tracker of the
 * application.
 *
 * Each [XrDevice] is created in the creation context of the first request that needs it, and its
 * runtime keeps running its own work there. A device is only reported once its [XrDevice] is
 * created. Concurrent requests for a device get the same [XrDevice]. A failed or cancelled creation
 * isn't kept, so the next request tries again.
 *
 * @param applicationContext the application [Context], which is used to create the [Context] of
 *   each device
 */
internal class DeviceTracker
@VisibleForTesting
internal constructor(private val applicationContext: Context) {
    // Creating an XrDevice suspends, and devices can be requested concurrently, so the cache needs
    // mutual exclusion across suspension points.
    private val mutex = Mutex()

    private val devices = ConcurrentHashMap<Int, XrDevice>()

    private val activeManagerCount = AtomicInteger(0)

    /** Registers an open [XrDeviceManager] instance with this tracker. */
    fun registerManager() {
        activeManagerCount.incrementAndGet()
    }

    /**
     * Unregisters a closed [XrDeviceManager] instance. When no open instances remain, closes all
     * cached [XrDevice]s and clears the cache.
     */
    fun unregisterManager() {
        val previousCount = activeManagerCount.getAndUpdate { (it - 1).coerceAtLeast(0) }
        if (previousCount == 1) {
            for (deviceId in devices.keys) {
                devices.remove(deviceId)?.close()
            }
        }
    }

    /**
     * Returns the [XrDevice] of the device with [deviceId], creating it if needed.
     *
     * @param creationContext the [CoroutineContext] that creates the [XrDevice] if needed, and that
     *   its runtime runs its own work in. Any [Job] in it is ignored.
     * @throws IllegalStateException if the creation of the [XrDevice] was cancelled, for example
     *   because it timed out
     * @throws Exception the exception that the creation of the [XrDevice] failed with, for example
     *   [IllegalArgumentException] if there is no such device
     */
    suspend fun getDevice(deviceId: Int, creationContext: CoroutineContext): XrDevice =
        try {
            mutex.withLock { getOrCreateDevice(deviceId, creationContext) }
        } catch (e: CancellationException) {
            // Rethrows if the caller was cancelled. A cancelled creation is a failure, so that the
            // caller doesn't mistake it for its own cancellation.
            currentCoroutineContext().ensureActive()
            throw IllegalStateException("The creation of the XrDevice was cancelled.", e)
        }

    /**
     * Returns the available devices, from the least to the most preferred, once their [XrDevice]s
     * are created. Devices whose [XrDevice] can't be created are left out.
     *
     * @param creationContext the [CoroutineContext] that reads the available devices and creates
     *   their [XrDevice]s if needed. Any [Job] in it is ignored.
     */
    suspend fun getAvailableDevices(creationContext: CoroutineContext): List<XrDevice> =
        mutex.withLock {
            val deviceIds = withContext(creationContext.minusKey(Job)) { getAvailableDeviceIds() }
            val availableIdSet = deviceIds.toSet()
            // Forget and close disconnected devices, so a device that reconnects gets a new
            // XrDevice.
            for (deviceId in devices.keys) {
                if (deviceId !in availableIdSet) {
                    devices.remove(deviceId)?.close()
                }
            }
            deviceIds.mapNotNull { deviceId ->
                try {
                    getOrCreateDevice(deviceId, creationContext)
                } catch (_: Exception) {
                    // Rethrows if this coroutine was cancelled, rather than the creation.
                    currentCoroutineContext().ensureActive()
                    null
                }
            }
        }

    /**
     * Returns a flow of the available devices, from the least to the most preferred, which emits
     * them once their [XrDevice]s are created, and again whenever they change. It reads the devices
     * and creates their [XrDevice]s in [creationContext].
     */
    fun observeAvailableDevices(creationContext: CoroutineContext): Flow<List<XrDevice>> =
        observeDeviceChanges()
            .conflate()
            .map { getAvailableDevices(creationContext) }
            .distinctUntilChanged()

    /**
     * Returns the cached [XrDevice] of the device with [deviceId], or creates it in
     * [creationContext]. Call it while holding [mutex].
     */
    private suspend fun getOrCreateDevice(
        deviceId: Int,
        creationContext: CoroutineContext,
    ): XrDevice {
        devices[deviceId]?.let {
            return it
        }
        // The XrDevice outlives the request, so its runtime doesn't get the request's Job.
        val context = creationContext.minusKey(Job)
        return withContext(context) {
            val createdDevice = createDevice(deviceId, context)
            // Cache or close immediately inside withContext so a pending cancellation doesn't
            // throw before createdDevice is handled.
            if (activeManagerCount.get() == 0) {
                createdDevice.close()
            } else {
                devices[deviceId] = createdDevice
            }
            createdDevice
        }
    }

    /**
     * Returns a flow that emits when the available devices might have changed: once it starts
     * listening for changes, and then whenever a virtual device or display is added or removed,
     * which is when a Projected device can connect or disconnect.
     */
    private fun observeDeviceChanges(): Flow<Unit> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val virtualDeviceManager =
                applicationContext.getSystemService(VirtualDeviceManager::class.java)
            val displayManager = applicationContext.getSystemService(DisplayManager::class.java)
            if (virtualDeviceManager != null && displayManager != null) {
                return observeDeviceChanges36Impl(virtualDeviceManager, displayManager)
            }
        }
        return flow {
            emit(Unit)
            awaitCancellation()
        }
    }

    /**
     * Creates the [XrDevice] of the device with [deviceId], with a device context of the
     * application and a runtime that runs its own work in [coroutineContext].
     */
    private suspend fun createDevice(deviceId: Int, coroutineContext: CoroutineContext): XrDevice {
        val deviceContext =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                applicationContext.createDeviceContext(deviceId)
            } else {
                require(deviceId == Context.DEVICE_ID_DEFAULT) { "No device with ID $deviceId." }
                applicationContext
            }
        val features = getDeviceContextFeatures(deviceContext)
        val factory =
            selectProvider(
                loadProviders(
                    XrDeviceCapabilityProviderFactory::class.java,
                    XrDevice.CAPABILITY_FACTORY_PROVIDERS,
                ),
                features,
            )
        val provider =
            factory?.createProvider(
                deviceContext,
                coroutineContext,
                XrInstanceManager.getProvider(deviceContext),
            )
        // TODO(b/525421830): Make xrDeviceCapabilityProvider non-nullable.
        return XrDevice(deviceContext, provider, features.toFormFactor())
    }

    /**
     * Returns a flow that registers virtual device and display listeners on the collector's
     * dispatcher, emits an initial signal, and emits again whenever a virtual device or display is
     * added or removed.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun observeDeviceChanges36Impl(
        virtualDeviceManager: VirtualDeviceManager,
        displayManager: DisplayManager,
    ): Flow<Unit> = callbackFlow {
        val executor = coroutineContext.toExecutor()
        val virtualDeviceListener =
            object : VirtualDeviceManager.VirtualDeviceListener {
                override fun onVirtualDeviceCreated(deviceId: Int) {
                    trySend(Unit)
                }

                override fun onVirtualDeviceClosed(deviceId: Int) {
                    trySend(Unit)
                }
            }
        val displayListener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {
                    trySend(Unit)
                }

                override fun onDisplayChanged(displayId: Int) {}

                override fun onDisplayRemoved(displayId: Int) {
                    trySend(Unit)
                }
            }
        var displayListenerRegistered = false
        virtualDeviceManager.registerVirtualDeviceListener(executor, virtualDeviceListener)
        try {
            displayManager.registerDisplayListener(
                executor,
                EVENT_TYPE_DISPLAY_ADDED or EVENT_TYPE_DISPLAY_REMOVED,
                displayListener,
            )
            displayListenerRegistered = true
            // Emits after listening starts, so that no change is missed in between.
            trySend(Unit)
            awaitClose()
        } finally {
            virtualDeviceManager.unregisterVirtualDeviceListener(virtualDeviceListener)
            if (displayListenerRegistered) {
                displayManager.unregisterDisplayListener(displayListener)
            }
        }
    }

    /**
     * Returns the IDs of the available devices, from the least to the most preferred: the host
     * device, and then the connected Projected devices on SDK 36 and later.
     */
    @VisibleForTesting
    fun getAvailableDeviceIds(): List<Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            listOf(Context.DEVICE_ID_DEFAULT) + getProjectedDeviceIds()
        } else {
            listOf(Context.DEVICE_ID_DEFAULT)
        }

    /**
     * Returns the IDs of the connected Projected devices, which are the Projected virtual devices
     * that have a Projected display. They're ordered by device ID, which [VirtualDeviceManager]
     * assigns in increasing order, so the most recently connected one is the most preferred.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun getProjectedDeviceIds(): List<Int> {
        val displayManager =
            applicationContext.getSystemService(DisplayManager::class.java) ?: return emptyList()
        return applicationContext
            .getSystemService(VirtualDeviceManager::class.java)
            ?.virtualDevices
            .orEmpty()
            .filter {
                it.isProjectedDevice() && it.findProjectedDisplayId(displayManager) != null
            }
            .map { it.deviceId }
            .sorted()
    }

    companion object {
        private val instance = AtomicReference<DeviceTracker>()

        /** Returns the tracker of the application that [context] belongs to. */
        fun getInstance(context: Context): DeviceTracker =
            // The function can run more than once under contention, which is fine because creating
            // a tracker has no side effects.
            instance.updateAndGet { it ?: DeviceTracker(context.applicationContext ?: context) }

        /** Forgets the tracker, since Robolectric creates a new application for each test. */
        @VisibleForTesting
        fun resetForTesting() {
            instance.set(null)
        }
    }
}

private fun CoroutineContext.toExecutor(): Executor =
    (this[ContinuationInterceptor] as? CoroutineDispatcher)?.asExecutor() ?: Executor(Runnable::run)
