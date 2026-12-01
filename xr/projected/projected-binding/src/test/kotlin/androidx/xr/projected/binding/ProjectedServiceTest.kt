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

package androidx.xr.projected.binding

import android.os.DeadObjectException
import android.os.RemoteException
import androidx.xr.projected.platform.IProjectedDeviceStateListener
import androidx.xr.projected.platform.IProjectedService
import androidx.xr.projected.platform.ProjectedDeviceState as AidlProjectedDeviceState
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class ProjectedServiceTest {

    private val binderService = mock<IProjectedService>()
    private val projectedService = ProjectedService(binderService)
    private val receivedStates = mutableListOf<ProjectedDeviceState>()
    private val listener = ProjectedDeviceStateListener { receivedStates.add(it) }

    @Test
    fun service_returnsWrappedService() {
        assertThat(projectedService.service).isSameInstanceAs(binderService)
    }

    @Test
    fun isDisplayCapable_serviceIsDisplayCapable_returnsTrue() {
        binderService.stub { on { isDisplayCapable() } doReturn true }

        val isDisplayCapable = projectedService.isDisplayCapable()

        assertThat(isDisplayCapable).isTrue()
    }

    @Test
    fun isDisplayCapable_serviceIsNotDisplayCapable_returnsFalse() {
        binderService.stub { on { isDisplayCapable() } doReturn false }

        val isDisplayCapable = projectedService.isDisplayCapable()

        assertThat(isDisplayCapable).isFalse()
    }

    @Test
    fun isDisplayCapable_serviceThrowsRemoteException_throwsRemoteException() {
        binderService.stub { on { isDisplayCapable() } doThrow RemoteException() }

        assertFailsWith<RemoteException> { projectedService.isDisplayCapable() }
    }

    @Test
    fun registerProjectedDeviceStateListener_registersBinderListenerWithService() {
        projectedService.registerProjectedDeviceStateListener(listener)

        verify(binderService).registerProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_binderListenerReportsInterfaceVersion() {
        projectedService.registerProjectedDeviceStateListener(listener)

        assertThat(registeredBinderListener().interfaceVersion)
            .isEqualTo(IProjectedDeviceStateListener.VERSION)
    }

    @Test
    fun registerProjectedDeviceStateListener_forwardsDeviceStatesToListener() {
        projectedService.registerProjectedDeviceStateListener(listener)
        val binderListener = registeredBinderListener()

        binderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.ACTIVE,
            /* data= */ null,
        )
        binderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.INACTIVE,
            /* data= */ null,
        )
        binderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.DESTROYED,
            /* data= */ null,
        )

        assertThat(receivedStates)
            .containsExactly(
                ProjectedDeviceState.ACTIVE,
                ProjectedDeviceState.INACTIVE,
                ProjectedDeviceState.DESTROYED,
            )
            .inOrder()
    }

    @Test
    fun registerProjectedDeviceStateListener_stateDeliveredDuringRegistration_reachesListener() {
        binderService.stub {
            on { registerProjectedDeviceStateListener(any()) } doAnswer
                { invocation ->
                    invocation
                        .getArgument<IProjectedDeviceStateListener>(0)
                        .onProjectedDeviceStateChanged(
                            AidlProjectedDeviceState.ACTIVE,
                            /* data= */ null,
                        )
                    null
                }
        }

        projectedService.registerProjectedDeviceStateListener(listener)

        assertThat(receivedStates).containsExactly(ProjectedDeviceState.ACTIVE)
    }

    @Test
    fun registerProjectedDeviceStateListener_unknownDeviceState_isIgnored() {
        projectedService.registerProjectedDeviceStateListener(listener)
        val binderListener = registeredBinderListener()

        binderListener.onProjectedDeviceStateChanged(UNKNOWN_DEVICE_STATE, /* data= */ null)

        assertThat(receivedStates).isEmpty()
    }

    @Test
    fun registerProjectedDeviceStateListener_sameListenerTwice_registersWithServiceOnce() {
        projectedService.registerProjectedDeviceStateListener(listener)

        projectedService.registerProjectedDeviceStateListener(listener)

        verify(binderService, times(1)).registerProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_differentListeners_registersEachWithService() {
        projectedService.registerProjectedDeviceStateListener(listener)

        projectedService.registerProjectedDeviceStateListener {}

        verify(binderService, times(2)).registerProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_afterUnregister_registersWithServiceAgain() {
        projectedService.registerProjectedDeviceStateListener(listener)
        projectedService.unregisterProjectedDeviceStateListener(listener)

        projectedService.registerProjectedDeviceStateListener(listener)

        verify(binderService, times(2)).registerProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_serviceThrowsRemoteException_throwsRemoteException() {
        binderService.stub {
            on { registerProjectedDeviceStateListener(any()) } doThrow RemoteException()
        }

        assertFailsWith<RemoteException> {
            projectedService.registerProjectedDeviceStateListener(listener)
        }
    }

    @Test
    fun registerProjectedDeviceStateListener_afterServiceThrows_registersWithServiceAgain() {
        binderService.stub {
            on { registerProjectedDeviceStateListener(any()) } doThrow RemoteException() doAnswer {}
        }
        runCatching { projectedService.registerProjectedDeviceStateListener(listener) }

        projectedService.registerProjectedDeviceStateListener(listener)

        verify(binderService, times(2)).registerProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_unregisteredDuringRegistration_staysUnregistered() {
        val serviceBinderListeners = mutableSetOf<IProjectedDeviceStateListener>()
        binderService.stub {
            on { registerProjectedDeviceStateListener(any()) } doAnswer
                { invocation ->
                    // Unregister before the service has added the binder listener.
                    projectedService.unregisterProjectedDeviceStateListener(listener)
                    serviceBinderListeners.add(invocation.getArgument(0))
                    null
                }
            on { unregisterProjectedDeviceStateListener(any()) } doAnswer
                { invocation ->
                    serviceBinderListeners.remove(invocation.getArgument(0))
                    null
                }
        }

        projectedService.registerProjectedDeviceStateListener(listener)

        assertThat(serviceBinderListeners).isEmpty()
    }

    @Test
    fun registerProjectedDeviceStateListener_cleanupAfterUnregisterThrows_doesNotThrow() {
        binderService.stub {
            on { registerProjectedDeviceStateListener(any()) } doAnswer
                {
                    projectedService.unregisterProjectedDeviceStateListener(listener)
                    null
                }
            // The unregistration during registration succeeds, but the cleanup after it fails.
            on { unregisterProjectedDeviceStateListener(any()) }
                .doAnswer {}
                .doThrow(DeadObjectException())
        }

        projectedService.registerProjectedDeviceStateListener(listener)

        verify(binderService, times(2)).unregisterProjectedDeviceStateListener(any())
    }

    @Test
    fun registerProjectedDeviceStateListener_stateFromPreviousRegistration_isIgnored() {
        projectedService.registerProjectedDeviceStateListener(listener)
        val previousBinderListener = registeredBinderListener()
        projectedService.unregisterProjectedDeviceStateListener(listener)
        projectedService.registerProjectedDeviceStateListener(listener)

        previousBinderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.ACTIVE,
            /* data= */ null,
        )

        assertThat(receivedStates).isEmpty()
    }

    @Test
    fun unregisterProjectedDeviceStateListener_unregistersRegisteredBinderListener() {
        projectedService.registerProjectedDeviceStateListener(listener)
        val binderListener = registeredBinderListener()

        projectedService.unregisterProjectedDeviceStateListener(listener)

        verify(binderService).unregisterProjectedDeviceStateListener(binderListener)
    }

    @Test
    fun unregisterProjectedDeviceStateListener_stateArrivesAfterwards_isIgnored() {
        projectedService.registerProjectedDeviceStateListener(listener)
        val binderListener = registeredBinderListener()
        projectedService.unregisterProjectedDeviceStateListener(listener)

        binderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.ACTIVE,
            /* data= */ null,
        )

        assertThat(receivedStates).isEmpty()
    }

    @Test
    fun unregisterProjectedDeviceStateListener_serviceThrows_stateArrivingAfterwardsIsIgnored() {
        binderService.stub {
            on { unregisterProjectedDeviceStateListener(any()) } doThrow DeadObjectException()
        }
        projectedService.registerProjectedDeviceStateListener(listener)
        val binderListener = registeredBinderListener()
        runCatching { projectedService.unregisterProjectedDeviceStateListener(listener) }

        binderListener.onProjectedDeviceStateChanged(
            AidlProjectedDeviceState.ACTIVE,
            /* data= */ null,
        )

        assertThat(receivedStates).isEmpty()
    }

    @Test
    fun unregisterProjectedDeviceStateListener_notRegistered_doesNotCallService() {
        projectedService.unregisterProjectedDeviceStateListener(listener)

        verifyNoInteractions(binderService)
    }

    @Test
    fun unregisterProjectedDeviceStateListener_calledTwice_unregistersFromServiceOnce() {
        projectedService.registerProjectedDeviceStateListener(listener)
        projectedService.unregisterProjectedDeviceStateListener(listener)

        projectedService.unregisterProjectedDeviceStateListener(listener)

        verify(binderService, times(1)).unregisterProjectedDeviceStateListener(any())
    }

    /** Returns the binder listener that [projectedService] registered with the service. */
    private fun registeredBinderListener(): IProjectedDeviceStateListener {
        val captor = argumentCaptor<IProjectedDeviceStateListener>()
        verify(binderService).registerProjectedDeviceStateListener(captor.capture())
        return captor.firstValue
    }

    private companion object {
        const val UNKNOWN_DEVICE_STATE = 100
    }
}
