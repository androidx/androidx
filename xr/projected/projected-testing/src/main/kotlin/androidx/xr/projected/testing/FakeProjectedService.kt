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
import androidx.xr.projected.platform.ProjectedInputEvent
import androidx.xr.projected.platform.ProjectedPermissionRequestData
import androidx.xr.projected.platform.ProjectedPermissionRequestState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Fake [IProjectedService.Stub] implementation for [ProjectedTestRule]. */
internal class FakeProjectedService(private val context: Context) : IProjectedService.Stub() {
    @Volatile var isDisplayCapableValue: Boolean = true
    @Volatile var audioDeviceIdsValue: IntArray = intArrayOf()
    @Volatile var permissionRequestState: Int = ProjectedPermissionRequestState.ALLOWED

    private val layoutParamFlags = AtomicInteger(0)

    val projectedLayoutParamFlags: Int
        get() = layoutParamFlags.get()

    private val finishPermissionRequestCount = AtomicInteger(0)

    val finishProjectedPermissionRequestCount: Int
        get() = finishPermissionRequestCount.get()

    @Volatile
    var registeredInputReceiver: PendingIntent? = null
        private set

    private val inputEventListeners = CopyOnWriteArrayList<IProjectedInputEventListener>()
    private val deviceStateListeners = CopyOnWriteArrayList<IProjectedDeviceStateListener>()
    private val batteryStateListeners = CopyOnWriteArrayList<IBatteryStateListener>()

    override fun registerProjectedInputEventListener(listener: IProjectedInputEventListener?) {
        if (listener != null) {
            inputEventListeners.add(listener)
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
        }
    }

    override fun unregisterProjectedDeviceStateListener(listener: IProjectedDeviceStateListener?) {
        if (listener != null) {
            deviceStateListeners.remove(listener)
        }
    }

    override fun getAudioDeviceIds(): IntArray = audioDeviceIdsValue

    override fun registerBatteryStateListener(listener: IBatteryStateListener?) {
        if (listener != null) {
            batteryStateListeners.add(listener)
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
        deviceStateListeners.forEach { it.onProjectedDeviceStateChanged(state, /* data= */ null) }
    }

    fun notifyBatteryStateChanged(batteryState: PlatformBatteryState) {
        batteryStateListeners.forEach { it.onBatteryStateChanged(batteryState) }
    }
}
