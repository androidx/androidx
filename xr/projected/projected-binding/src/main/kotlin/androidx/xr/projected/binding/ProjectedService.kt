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

// ConcurrentHashMap is safe for our minSdk 24. The lint check guards against a Lollipop bug.
@file:Suppress("BanConcurrentHashMap")

package androidx.xr.projected.binding

import android.os.Bundle
import android.os.RemoteException
import androidx.annotation.RestrictTo
import androidx.xr.projected.platform.IProjectedDeviceStateListener
import androidx.xr.projected.platform.IProjectedService
import java.util.concurrent.ConcurrentHashMap

/**
 * Wraps an [IProjectedService] and calls through to its methods.
 *
 * [IProjectedService] is restricted to the `androidx.xr.projected` library group, but this class is
 * available to every `androidx.xr` library, so that libraries such as runtime-projected can use the
 * Projected service. Get an instance from [ProjectedServiceConnection.connect].
 *
 * Like the [IProjectedService] methods they call, its methods throw [android.os.RemoteException] if
 * a call to the Projected service fails.
 *
 * @property service the wrapped [IProjectedService], for use within `androidx.xr.projected`
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
public class ProjectedService
internal constructor(
    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) public val service: IProjectedService
) {
    private val listeners =
        ConcurrentHashMap<ProjectedDeviceStateListener, IProjectedDeviceStateListener>()

    /**
     * Returns whether the Projected device can display content.
     *
     * @throws RemoteException if the call to the Projected service fails
     */
    public fun isDisplayCapable(): Boolean {
        return service.isDisplayCapable()
    }

    /**
     * Registers [listener] to receive the Projected device's [ProjectedDeviceState] changes.
     *
     * [listener] is called on the thread that delivers each state change, usually a binder thread,
     * until it's unregistered with [unregisterProjectedDeviceStateListener]. It isn't called for
     * states that this version of projected-binding doesn't recognize.
     *
     * Registering a listener that is already registered has no effect. If registration fails,
     * [listener] isn't registered, so it can be registered again.
     *
     * @param listener the listener to register
     * @throws RemoteException if the call to the Projected service fails
     */
    public fun registerProjectedDeviceStateListener(listener: ProjectedDeviceStateListener) {
        val aidlListener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    // Drop states that arrive after the listener was unregistered.
                    if (listeners[listener] !== this) return
                    ProjectedDeviceState.fromCode(deviceState)?.let { state ->
                        listener.onProjectedDeviceStateChanged(state)
                    }
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        // Add the listener before registering it, so that it receives any state that the service
        // delivers during registration. putIfAbsent registers each listener only once, even when
        // called concurrently.
        if (listeners.putIfAbsent(listener, aidlListener) != null) {
            return
        }
        try {
            service.registerProjectedDeviceStateListener(aidlListener)
        } catch (e: Throwable) {
            // Forget the listener if the service didn't register it, so it can be registered again.
            listeners.remove(listener, aidlListener)
            throw e
        }
        // If the listener was unregistered during registration, make sure the service drops it.
        if (listeners[listener] !== aidlListener) {
            try {
                service.unregisterProjectedDeviceStateListener(aidlListener)
            } catch (_: RemoteException) {
                // The Projected service is gone, so it doesn't have the listener anymore.
            }
        }
    }

    /**
     * Unregisters [listener], so that it isn't called for state changes that arrive afterwards.
     * Unregistering a listener that isn't registered has no effect.
     *
     * @param listener the listener to unregister
     * @throws RemoteException if the call to the Projected service fails. [listener] stops
     *   receiving state changes anyway.
     */
    public fun unregisterProjectedDeviceStateListener(listener: ProjectedDeviceStateListener) {
        listeners.remove(listener)?.let { stub ->
            service.unregisterProjectedDeviceStateListener(stub)
        }
    }
}
