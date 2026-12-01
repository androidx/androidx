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
import android.os.Build
import android.os.Bundle
import android.os.DeadObjectException
import androidx.test.core.app.ApplicationProvider
import androidx.xr.projected.platform.BatteryState as PlatformBatteryState
import androidx.xr.projected.platform.IBatteryStateListener
import androidx.xr.projected.platform.IProjectedDeviceStateListener
import androidx.xr.projected.platform.IProjectedInputEventListener
import androidx.xr.projected.platform.IProjectedPermissionRequestCallback
import androidx.xr.projected.platform.ProjectedDeviceState
import androidx.xr.projected.platform.ProjectedInputAction
import androidx.xr.projected.platform.ProjectedInputEvent
import androidx.xr.projected.platform.ProjectedPermissionRequestData
import androidx.xr.projected.platform.ProjectedPermissionRequestState
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class FakeProjectedServiceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fakeService = FakeProjectedService(context)

    @Test
    fun addWindowFlags_combinesFlagsInProjectedLayoutParamFlags() {
        fakeService.addWindowFlags(0x1)
        fakeService.addWindowFlags(0x4)

        assertThat(fakeService.projectedLayoutParamFlags).isEqualTo(0x5)
    }

    @Test
    fun clearWindowFlags_removesFlagsFromProjectedLayoutParamFlags() {
        fakeService.addWindowFlags(0x5)
        check(fakeService.projectedLayoutParamFlags == 0x5)

        fakeService.clearWindowFlags(0x1)

        assertThat(fakeService.projectedLayoutParamFlags).isEqualTo(0x4)
    }

    @Test
    fun isDisplayCapable_byDefault_returnsTrue() {
        val result = fakeService.isDisplayCapable()

        assertThat(result).isTrue()
    }

    @Test
    fun isDisplayCapable_returnsConfiguredValue() {
        fakeService.isDisplayCapableValue = false

        val result = fakeService.isDisplayCapable()

        assertThat(result).isFalse()
    }

    @Test
    fun getAudioDeviceIds_byDefault_returnsEmptyArray() {
        val result = fakeService.audioDeviceIds

        assertThat(result).isEmpty()
    }

    @Test
    fun getAudioDeviceIds_returnsConfiguredValue() {
        fakeService.audioDeviceIdsValue = intArrayOf(10, 20)

        val result = fakeService.audioDeviceIds

        assertThat(result).isEqualTo(intArrayOf(10, 20))
    }

    @Test
    fun setActivityAsInputReceiver_updatesRegisteredInputReceiver() {
        val pendingIntent =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)

        fakeService.setActivityAsInputReceiver(pendingIntent)

        assertThat(fakeService.registeredInputReceiver).isEqualTo(pendingIntent)
    }

    @Test
    fun clearActivityAsInputReceiver_clearsRegisteredInputReceiver() {
        val pendingIntent =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        fakeService.setActivityAsInputReceiver(pendingIntent)
        check(fakeService.registeredInputReceiver == pendingIntent)

        fakeService.clearActivityAsInputReceiver()

        assertThat(fakeService.registeredInputReceiver).isNull()
    }

    @Test
    fun registerProjectedInputEventListener_notifiesRegisteredListener() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {
                    received.add(inputEvent.action)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedInputEventListener(listener)

        fakeService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )

        assertThat(received).containsExactly(ProjectedInputAction.TOGGLE_APP_CAMERA)
    }

    @Test
    fun registerProjectedInputEventListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {
                    received.add(inputEvent.action)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedInputEventListener(listener)

        fakeService.registerProjectedInputEventListener(null)
        fakeService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )

        assertThat(received).containsExactly(ProjectedInputAction.TOGGLE_APP_CAMERA)
    }

    @Test
    fun unregisterProjectedInputEventListener_stopsReceivingNotifications() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {
                    received.add(inputEvent.action)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedInputEventListener(listener)
        fakeService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )
        check(received == listOf(ProjectedInputAction.TOGGLE_APP_CAMERA))

        fakeService.unregisterProjectedInputEventListener(listener)
        fakeService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )

        assertThat(received).containsExactly(ProjectedInputAction.TOGGLE_APP_CAMERA)
    }

    @Test
    fun unregisterProjectedInputEventListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {
                    received.add(inputEvent.action)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedInputEventListener(listener)

        fakeService.unregisterProjectedInputEventListener(null)
        fakeService.notifyProjectedInputEvent(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )

        assertThat(received).containsExactly(ProjectedInputAction.TOGGLE_APP_CAMERA)
    }

    @Test
    fun registerProjectedDeviceStateListener_notifiesRegisteredListener() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedDeviceStateListener(listener)

        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)

        assertThat(received).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun registerProjectedDeviceStateListener_afterNotifyActive_deliversActiveState() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)

        fakeService.registerProjectedDeviceStateListener(listener)

        assertThat(received).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun registerProjectedDeviceStateListener_afterNotifyInactive_doesNotDeliverState() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.INACTIVE)

        fakeService.registerProjectedDeviceStateListener(listener)

        assertThat(received).isEmpty()
    }

    @Test
    fun registerProjectedDeviceStateListener_afterNotifyDestroyed_doesNotDeliverState() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.DESTROYED)

        fakeService.registerProjectedDeviceStateListener(listener)

        assertThat(received).isEmpty()
    }

    @Test
    fun registerProjectedDeviceStateListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedDeviceStateListener(listener)

        fakeService.registerProjectedDeviceStateListener(null)
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)

        assertThat(received).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun unregisterProjectedDeviceStateListener_stopsReceivingNotifications() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedDeviceStateListener(listener)
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)
        check(received == listOf(ProjectedDeviceState.ACTIVE))

        fakeService.unregisterProjectedDeviceStateListener(listener)
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.DESTROYED)

        assertThat(received).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun unregisterProjectedDeviceStateListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    received.add(deviceState)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedDeviceStateListener(listener)

        fakeService.unregisterProjectedDeviceStateListener(null)
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)

        assertThat(received).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun registerBatteryStateListener_notifiesRegisteredListener() {
        val received = mutableListOf<Int>()
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {
                    received.add(batteryState.batteryLevel)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerBatteryStateListener(listener)

        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 75 })

        assertThat(received).containsExactly(75)
    }

    @Test
    fun registerBatteryStateListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {
                    received.add(batteryState.batteryLevel)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerBatteryStateListener(listener)

        fakeService.registerBatteryStateListener(null)
        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 75 })

        assertThat(received).containsExactly(75)
    }

    @Test
    fun unregisterBatteryStateListener_stopsReceivingNotifications() {
        val received = mutableListOf<Int>()
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {
                    received.add(batteryState.batteryLevel)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerBatteryStateListener(listener)
        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 75 })
        check(received == listOf(75))

        fakeService.unregisterBatteryStateListener(listener)
        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 50 })

        assertThat(received).containsExactly(75)
    }

    @Test
    fun unregisterBatteryStateListener_withNull_isIgnored() {
        val received = mutableListOf<Int>()
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {
                    received.add(batteryState.batteryLevel)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerBatteryStateListener(listener)

        fakeService.unregisterBatteryStateListener(null)
        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 75 })

        assertThat(received).containsExactly(75)
    }

    @Test
    fun launchProjectedPermissionRequest_notifiesAllowedWithPendingIntent() {
        var receivedState = -1
        var receivedPendingIntent: PendingIntent? = null
        val callback =
            object : IProjectedPermissionRequestCallback.Stub() {
                override fun onProjectedPermissionRequestStateChanged(
                    state: Int,
                    pendingIntent: PendingIntent?,
                ) {
                    receivedState = state
                    receivedPendingIntent = pendingIntent
                }

                override fun getInterfaceVersion(): Int = VERSION
            }

        fakeService.launchProjectedPermissionRequest(ProjectedPermissionRequestData(), callback)

        assertThat(receivedState).isEqualTo(ProjectedPermissionRequestState.ALLOWED)
        assertThat(receivedPendingIntent).isNotNull()
    }

    @Test
    fun launchProjectedPermissionRequest_whenDenied_notifiesDeniedWithNullPendingIntent() {
        var receivedState = -1
        var receivedPendingIntent: PendingIntent? =
            PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val callback =
            object : IProjectedPermissionRequestCallback.Stub() {
                override fun onProjectedPermissionRequestStateChanged(
                    state: Int,
                    pendingIntent: PendingIntent?,
                ) {
                    receivedState = state
                    receivedPendingIntent = pendingIntent
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.permissionRequestState = ProjectedPermissionRequestState.DENIED

        fakeService.launchProjectedPermissionRequest(ProjectedPermissionRequestData(), callback)

        assertThat(receivedState).isEqualTo(ProjectedPermissionRequestState.DENIED)
        assertThat(receivedPendingIntent).isNull()
    }

    @Test
    fun finishProjectedPermissionRequest_incrementsCount() {
        fakeService.finishProjectedPermissionRequest()
        fakeService.finishProjectedPermissionRequest()

        assertThat(fakeService.finishProjectedPermissionRequestCount).isEqualTo(2)
    }

    @Test
    fun notify_allowsListenerToUnregisterItselfDuringCallback() {
        var callCount = 0
        val selfUnregisteringListener =
            object : IProjectedDeviceStateListener.Stub() {
                override fun onProjectedDeviceStateChanged(deviceState: Int, data: Bundle?) {
                    callCount++
                    fakeService.unregisterProjectedDeviceStateListener(this)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.registerProjectedDeviceStateListener(selfUnregisteringListener)

        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.ACTIVE)
        fakeService.notifyProjectedDeviceStateChanged(ProjectedDeviceState.INACTIVE)

        assertThat(callCount).isEqualTo(1)
    }

    @Test
    fun registerBatteryStateListener_afterNotify_deliversLastBatteryState() {
        val received = mutableListOf<Int>()
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {
                    received.add(batteryState.batteryLevel)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.notifyBatteryStateChanged(PlatformBatteryState().apply { batteryLevel = 65 })

        fakeService.registerBatteryStateListener(listener)

        assertThat(received).containsExactly(65)
        assertThat(fakeService.registeredBatteryStateListenerCount).isEqualTo(1)
    }

    @Test
    fun registerProjectedInputEventListener_whenExceptionConfigured_throwsOnce() {
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {}

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.throwOnNextInputEventListenerRegistration(DeadObjectException())

        assertFailsWith<DeadObjectException> {
            fakeService.registerProjectedInputEventListener(listener)
        }
        fakeService.registerProjectedInputEventListener(listener)

        assertThat(fakeService.registeredInputEventListenerCount).isEqualTo(1)
    }

    @Test
    fun registerProjectedInputEventListener_whenEventConfiguredOnRegistration_deliversEvent() {
        val received = mutableListOf<Int>()
        val listener =
            object : IProjectedInputEventListener.Stub() {
                override fun onProjectedInputEvent(inputEvent: ProjectedInputEvent) {
                    received.add(inputEvent.action)
                }

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.sendProjectedInputEventOnNextRegistration(
            ProjectedInputEvent().apply { action = ProjectedInputAction.TOGGLE_APP_CAMERA }
        )

        fakeService.registerProjectedInputEventListener(listener)

        assertThat(received).containsExactly(ProjectedInputAction.TOGGLE_APP_CAMERA)
    }

    @Test
    fun registerBatteryStateListener_whenExceptionConfigured_throwsOnce() {
        val listener =
            object : IBatteryStateListener.Stub() {
                override fun onBatteryStateChanged(batteryState: PlatformBatteryState) {}

                override fun getInterfaceVersion(): Int = VERSION
            }
        fakeService.throwOnNextBatteryStateListenerRegistration(DeadObjectException())

        assertFailsWith<DeadObjectException> { fakeService.registerBatteryStateListener(listener) }
        fakeService.registerBatteryStateListener(listener)

        assertThat(fakeService.registeredBatteryStateListenerCount).isEqualTo(1)
    }

    @Test
    fun launchProjectedPermissionRequest_incrementsCount() {
        fakeService.launchProjectedPermissionRequest(
            ProjectedPermissionRequestData(),
            /* callback= */ null,
        )

        assertThat(fakeService.launchProjectedPermissionRequestCount).isEqualTo(1)
    }
}
