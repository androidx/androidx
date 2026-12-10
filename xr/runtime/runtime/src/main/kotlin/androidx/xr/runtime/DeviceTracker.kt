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

package androidx.xr.runtime

import android.content.Context
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.xr.runtime.interfaces.XrDeviceCapabilityProviderFactory
import androidx.xr.runtime.internal.XrInstanceManager
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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

    private val devices = HashMap<Int, XrDevice>()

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
            // Forget disconnected devices, so a device that reconnects gets a new XrDevice.
            devices.keys.retainAll(deviceIds.toSet())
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
    fun availableDevices(creationContext: CoroutineContext): Flow<List<XrDevice>> = flow {
        // Only the host device is available for now, so this emits once and waits to be cancelled.
        // A follow-up change emits again whenever a projected device connects or disconnects.
        emit(getAvailableDevices(creationContext))
        awaitCancellation()
    }

    /**
     * Returns the cached [XrDevice] of the device with [deviceId], or creates it in
     * [creationContext]. Call it while holding [mutex].
     */
    private suspend fun getOrCreateDevice(
        deviceId: Int,
        creationContext: CoroutineContext,
    ): XrDevice =
        devices.getOrPut(deviceId) {
            // The XrDevice outlives the request, so its runtime doesn't get the request's Job.
            val context = creationContext.minusKey(Job)
            withContext(context) { createDevice(deviceId, context) }
        }

    /**
     * Creates the [XrDevice] of the device with [deviceId], with a device context of the
     * application and a runtime that runs its own work in [coroutineContext].
     */
    // TODO(b/584851387): Use XrDeviceCapabilityProviderFactory.createInitialized once it's
    //  available, so that the runtime of the XrDevice is fully initialized when it's returned.
    private fun createDevice(deviceId: Int, coroutineContext: CoroutineContext): XrDevice {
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
            factory?.create(
                deviceContext,
                coroutineContext,
                XrInstanceManager.getProvider(deviceContext),
            )
        // TODO(b/525421830): Make xrDeviceCapabilityProvider non-nullable.
        return XrDevice(deviceContext, provider, features.toFormFactor())
    }

    /** Returns the IDs of the available devices, from the least to the most preferred. */
    @VisibleForTesting
    fun getAvailableDeviceIds(): List<Int> =
        // Only the host device for now. A follow-up change adds the connected projected devices.
        listOf(Context.DEVICE_ID_DEFAULT)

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
