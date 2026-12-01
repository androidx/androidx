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

package androidx.xr.projected.testing

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.xr.projected.platform.BatteryState as PlatformBatteryState
import androidx.xr.projected.platform.IBatteryStateListener
import androidx.xr.projected.platform.IProjectedDeviceStateListener
import androidx.xr.projected.platform.IProjectedInputEventListener
import androidx.xr.projected.platform.IProjectedPermissionRequestCallback
import androidx.xr.projected.platform.IProjectedService
import androidx.xr.projected.platform.ProjectedDeviceState
import androidx.xr.projected.platform.ProjectedInputEvent
import androidx.xr.projected.platform.ProjectedPermissionRequestData
import androidx.xr.projected.platform.ProjectedPermissionRequestState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Fake [IProjectedService.Stub] implementation for [ProjectedTestRule]. */
internal class FakeProjectedService(private val context: Context) : IProjectedService.Stub() {
    @Volatile var isDisplayCapableValue: Boolean = true
    @Volatile var audioDeviceIdsValue: IntArray = intArrayOf()
    @Volatile var permissionRequestState: Int = ProjectedPermissionRequestState.ALLOWED

    private val layoutParamFlags = AtomicInteger(0)

    val projectedLayoutParamFlags: Int
        get() = layoutParamFlags.get()

    private val launchPermissionRequestCount = AtomicInteger(0)

    val launchProjectedPermissionRequestCount: Int
        get() = launchPermissionRequestCount.get()

    private val finishPermissionRequestCount = AtomicInteger(0)

    val finishProjectedPermissionRequestCount: Int
        get() = finishPermissionRequestCount.get()

    @Volatile
    var registeredInputReceiver: PendingIntent? = null
        private set

    private val inputEventListeners = CopyOnWriteArrayList<IProjectedInputEventListener>()
    private val deviceStateListeners = CopyOnWriteArrayList<IProjectedDeviceStateListener>()
    private val batteryStateListeners = CopyOnWriteArrayList<IBatteryStateListener>()
    @Volatile private var lastDeviceState: Int? = null
    @Volatile private var lastBatteryState: PlatformBatteryState? = null
    private val nextInputEventRegistrationException = AtomicReference<Throwable?>(null)
    private val nextRegistrationInputEvent = AtomicReference<ProjectedInputEvent?>(null)
    private val nextBatteryStateRegistrationException = AtomicReference<Throwable?>(null)

    val registeredInputEventListenerCount: Int
        get() = inputEventListeners.size

    val registeredBatteryStateListenerCount: Int
        get() = batteryStateListeners.size

    override fun registerProjectedInputEventListener(listener: IProjectedInputEventListener?) {
        nextInputEventRegistrationException.getAndSet(null)?.let { throw it }
        if (listener != null) {
            inputEventListeners.add(listener)
            nextRegistrationInputEvent.getAndSet(null)?.let { listener.onProjectedInputEvent(it) }
        }
    }

    override fun unregisterProjectedInputEventListener(listener: IProjectedInputEventListener?) {
        if (listener != null) {
            inputEventListeners.remove(listener)
        }
    }

    override fun addWindowFlags(flags: Int) {
        layoutParamFlags.updateAndGet { it or flags }
    }

    override fun clearWindowFlags(flags: Int) {
        layoutParamFlags.updateAndGet { it and flags.inv() }
    }

    override fun isDisplayCapable(): Boolean = isDisplayCapableValue

    override fun registerProjectedDeviceStateListener(listener: IProjectedDeviceStateListener?) {
        if (listener != null) {
            deviceStateListeners.add(listener)
            if (lastDeviceState == ProjectedDeviceState.ACTIVE) {
                listener.onProjectedDeviceStateChanged(
                    ProjectedDeviceState.ACTIVE,
                    /* data= */ null,
                )
            }
        }
    }

    override fun unregisterProjectedDeviceStateListener(listener: IProjectedDeviceStateListener?) {
        if (listener != null) {
            deviceStateListeners.remove(listener)
        }
    }

    override fun getAudioDeviceIds(): IntArray = audioDeviceIdsValue

    override fun registerBatteryStateListener(listener: IBatteryStateListener?) {
        nextBatteryStateRegistrationException.getAndSet(null)?.let { throw it }
        if (listener != null) {
            batteryStateListeners.add(listener)
            lastBatteryState?.let { listener.onBatteryStateChanged(it) }
        }
    }

    override fun unregisterBatteryStateListener(listener: IBatteryStateListener?) {
        if (listener != null) {
            batteryStateListeners.remove(listener)
        }
    }

    override fun launchProjectedPermissionRequest(
        data: ProjectedPermissionRequestData?,
        callback: IProjectedPermissionRequestCallback?,
    ) {
        launchPermissionRequestCount.incrementAndGet()
        val state = permissionRequestState
        val pendingIntent =
            if (state == ProjectedPermissionRequestState.ALLOWED) {
                PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
            } else {
                null
            }
        callback?.onProjectedPermissionRequestStateChanged(state, pendingIntent)
    }

    override fun finishProjectedPermissionRequest() {
        finishPermissionRequestCount.incrementAndGet()
    }

    override fun setActivityAsInputReceiver(intent: PendingIntent?) {
        registeredInputReceiver = intent
    }

    override fun clearActivityAsInputReceiver() {
        registeredInputReceiver = null
    }

    override fun getInterfaceVersion(): Int = VERSION

    fun notifyProjectedInputEvent(event: ProjectedInputEvent) {
        inputEventListeners.forEach { it.onProjectedInputEvent(event) }
    }

    fun notifyProjectedDeviceStateChanged(state: Int) {
        lastDeviceState = state
        deviceStateListeners.forEach { it.onProjectedDeviceStateChanged(state, /* data= */ null) }
    }

    fun notifyBatteryStateChanged(batteryState: PlatformBatteryState) {
        lastBatteryState = batteryState
        batteryStateListeners.forEach { it.onBatteryStateChanged(batteryState) }
    }

    fun throwOnNextInputEventListenerRegistration(exception: Throwable) {
        nextInputEventRegistrationException.set(exception)
    }

    fun sendProjectedInputEventOnNextRegistration(event: ProjectedInputEvent) {
        nextRegistrationInputEvent.set(event)
    }

    fun throwOnNextBatteryStateListenerRegistration(exception: Throwable) {
        nextBatteryStateRegistrationException.set(exception)
    }
}
