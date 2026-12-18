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

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Display
import androidx.kruth.assertThrows
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(AndroidJUnit4::class)
class DeviceTrackerTest {
    private lateinit var application: Application
    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        testDispatcher = StandardTestDispatcher()
    }

    @After
    fun tearDown() {
        DeviceTracker.resetForTesting()
    }

    @Test
    fun getInstance_sameContext_returnsSameTracker() {
        val tracker = DeviceTracker.getInstance(application)

        assertThat(DeviceTracker.getInstance(application)).isSameInstanceAs(tracker)
    }

    @Test
    fun getInstance_otherContextOfSameApplication_returnsSameTracker() {
        val tracker = DeviceTracker.getInstance(application)

        assertThat(DeviceTracker.getInstance(ContextWrapper(application))).isSameInstanceAs(tracker)
    }

    @Test
    fun getAvailableDeviceIds_returnsHostDevice() {
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds()).containsExactly(Context.DEVICE_ID_DEFAULT)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDeviceIds_includesConnectedProjectedDevice() {
        val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
        projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds())
            .containsExactly(Context.DEVICE_ID_DEFAULT, projectedDevice.deviceId)
            .inOrder()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDeviceIds_projectedDeviceWithoutProjectedDisplay_returnsHostDevice() {
        TestVirtualDevice(application, PROJECTED_DEVICE_NAME).addDisplay("OtherDisplay")
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds()).containsExactly(Context.DEVICE_ID_DEFAULT)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDeviceIds_otherVirtualDevice_returnsHostDevice() {
        TestVirtualDevice(application, "OtherDevice").addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds()).containsExactly(Context.DEVICE_ID_DEFAULT)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDeviceIds_disconnectedProjectedDevice_returnsHostDevice() {
        val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
        projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val tracker = DeviceTracker(application)
        check(tracker.getAvailableDeviceIds().size == 2)

        projectedDevice.close()

        assertThat(tracker.getAvailableDeviceIds()).containsExactly(Context.DEVICE_ID_DEFAULT)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDeviceIds_multipleProjectedDevices_ordersThemByDeviceId() {
        val projectedDevice1 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}1")
        projectedDevice1.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val projectedDevice2 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}2")
        projectedDevice2.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds())
            .containsExactly(
                Context.DEVICE_ID_DEFAULT,
                projectedDevice1.deviceId,
                projectedDevice2.deviceId,
            )
            .inOrder()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE, Build.VERSION_CODES.VANILLA_ICE_CREAM])
    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM,
    )
    fun getAvailableDeviceIds_beforeSdk36_ignoresProjectedDevices() {
        TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
        val tracker = DeviceTracker(application)

        assertThat(tracker.getAvailableDeviceIds()).containsExactly(Context.DEVICE_ID_DEFAULT)
    }

    @Test
    fun getAvailableDevices_returnsHostDevice() =
        runTest(testDispatcher) {
            val tracker = createTracker()

            val device = tracker.getAvailableDevices(testDispatcher).single()

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
            // Robolectric devices report no XR features, so the host device is handheld.
            assertThat(device.formFactor).isEqualTo(FormFactor.HANDHELD)
        }

    @Test
    fun observeAvailableDevices_emitsDevicesOnceCreated() =
        runTest(testDispatcher) {
            val tracker = createTracker()

            // The first emission already has the XrDevices, rather than an empty list.
            val device = tracker.observeAvailableDevices(testDispatcher).first().single()

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_hostDeviceContextIsDefaultDeviceContextOfApplication() =
        runTest(testDispatcher) {
            val tracker = createTracker()

            val deviceContext = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher).context

            assertThat(deviceContext.deviceId).isEqualTo(Context.DEVICE_ID_DEFAULT)
            assertThat(deviceContext.applicationContext).isSameInstanceAs(application)
            assertThat(deviceContext).isNotSameInstanceAs(application)
        }

    @Test
    fun getDevice_returnsAvailableDevice() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val availableDevice = tracker.getAvailableDevices(testDispatcher).single()

            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(device).isSameInstanceAs(availableDevice)
        }

    @Test
    fun getDevice_concurrentCalls_returnSameDevice() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            // Creates the device on another dispatcher, so that both calls wait for its creation.
            val creationContext = StandardTestDispatcher(testScheduler)

            val device1 = async { tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext) }
            val device2 = async { tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext) }

            assertThat(device1.await()).isSameInstanceAs(device2.await())
        }

    @Test
    fun getDevice_callerCancelled_otherCallerStillGetsDevice() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            // Creates the device on another dispatcher, so that both calls wait for its creation.
            val creationContext = StandardTestDispatcher(testScheduler)
            val cancelledCall =
                async(start = CoroutineStart.UNDISPATCHED) {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext)
                }
            val otherCall =
                async(start = CoroutineStart.UNDISPATCHED) {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext)
                }

            cancelledCall.cancel()

            assertThat(otherCall.await().primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_invalidDeviceId_throwsCreationFailure() =
        runTest(testDispatcher) {
            val tracker = createTracker()

            assertThrows<IllegalArgumentException> {
                tracker.getDevice(INVALID_DEVICE_ID, testDispatcher)
            }
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    @SdkSuppress(maxSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun getDevice_invalidDeviceIdBeforeSdk34_throwsCreationFailure() =
        runTest(testDispatcher) {
            val tracker = createTracker()

            assertThrows<IllegalArgumentException> {
                tracker.getDevice(INVALID_DEVICE_ID, testDispatcher)
            }
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_afterFailedCreation_createsDeviceAgain() =
        runTest(testDispatcher) {
            var failCreation = true
            val context =
                object : ContextWrapper(application) {
                    override fun createDeviceContext(deviceId: Int): Context {
                        if (failCreation) {
                            failCreation = false
                            throw IllegalStateException("The creation failed.")
                        }
                        return super.createDeviceContext(deviceId)
                    }
                }
            val tracker = createTracker(context)
            assertThrows<IllegalStateException> {
                tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)
            }

            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(device.context.deviceId).isEqualTo(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_creationCancelled_throwsIllegalStateException() =
        runTest(testDispatcher) {
            val context =
                object : ContextWrapper(application) {
                    override fun createDeviceContext(deviceId: Int): Context =
                        throw CancellationException("The creation timed out.")
                }
            val tracker = createTracker(context)

            assertThrows<IllegalStateException> {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)
                }
                .isNotInstanceOf<CancellationException>()
        }

    @Test
    fun getDevice_createsDeviceInCreationContext() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val creationContext = CountingDispatcher(testDispatcher)

            tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext)

            assertThat(creationContext.dispatchCount).isGreaterThan(0)
        }

    @Test
    fun getDevice_ignoresJobInCreationContext() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val cancelledJob = Job().apply { cancel() }

            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher + cancelledJob)

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_projectedDeviceConnects_emitsIt() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val emissions = mutableListOf<List<XrDevice>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                tracker.observeAvailableDevices(testDispatcher).toList(emissions)
            }
            runPendingWork()

            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            runPendingWork()

            assertThat(emissions.map { devices -> devices.map { it.context.deviceId } })
                .containsExactly(
                    listOf(Context.DEVICE_ID_DEFAULT),
                    listOf(Context.DEVICE_ID_DEFAULT, projectedDevice.deviceId),
                )
                .inOrder()
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_projectedDeviceDisconnects_emitsDevicesWithoutIt() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val emissions = mutableListOf<List<XrDevice>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                tracker.observeAvailableDevices(testDispatcher).toList(emissions)
            }
            runPendingWork()
            check(emissions.last().size == 2)

            projectedDevice.close()
            runPendingWork()

            assertThat(emissions.last().map { it.context.deviceId })
                .containsExactly(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_projectedDisplayAddedAfterDeviceCreated_emitsIt() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val emissions = mutableListOf<List<XrDevice>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                tracker.observeAvailableDevices(testDispatcher).toList(emissions)
            }
            runPendingWork()
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            runPendingWork()
            check(emissions.size == 1)

            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            runPendingWork()

            assertThat(emissions.map { devices -> devices.map { it.context.deviceId } })
                .containsExactly(
                    listOf(Context.DEVICE_ID_DEFAULT),
                    listOf(Context.DEVICE_ID_DEFAULT, projectedDevice.deviceId),
                )
                .inOrder()
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_otherVirtualDeviceConnects_doesNotEmitAgain() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val emissions = mutableListOf<List<XrDevice>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                tracker.observeAvailableDevices(testDispatcher).toList(emissions)
            }
            runPendingWork()
            check(emissions.size == 1)

            TestVirtualDevice(application, "OtherDevice")
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            runPendingWork()

            assertThat(emissions).hasSize(1)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_projectedDisplayRemoved_emitsDevicesWithoutIt() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            val projectedDisplayId = projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val emissions = mutableListOf<List<XrDevice>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                tracker.observeAvailableDevices(testDispatcher).toList(emissions)
            }
            runPendingWork()
            check(emissions.last().size == 2)

            ShadowDisplayManager.removeDisplay(projectedDisplayId)
            runPendingWork()

            assertThat(emissions.last().map { it.context.deviceId })
                .containsExactly(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun observeAvailableDevices_cancelled_unregistersPlatformListeners() =
        runTest(testDispatcher) {
            val tracker = createTracker()
            val listenerDispatcher = CountingDispatcher(StandardTestDispatcher(testScheduler))
            val job =
                launch(listenerDispatcher) {
                    tracker.observeAvailableDevices(testDispatcher).collect {}
                }
            runPendingWork()
            job.cancel()
            runPendingWork()
            val dispatchesAfterCancel = listenerDispatcher.dispatchCount

            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            val projectedDisplayId = projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            ShadowDisplayManager.removeDisplay(projectedDisplayId)
            projectedDevice.close()
            runPendingWork()

            assertThat(listenerDispatcher.dispatchCount).isEqualTo(dispatchesAfterCancel)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDevices_disconnectedProjectedDevice_isForgotten() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val tracker = createTracker()
            check(tracker.getAvailableDevices(testDispatcher).size == 2)
            projectedDevice.close()

            tracker.getAvailableDevices(testDispatcher)

            assertThrows<IllegalArgumentException> {
                tracker.getDevice(projectedDevice.deviceId, testDispatcher)
            }
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_whileAvailableDevicesAreRead_isNotForgotten() =
        runTest(testDispatcher) {
            val otherDevice = TestVirtualDevice(application, "OtherDevice")
            var onGetSystemService: (() -> Unit)? = null
            val context =
                object : ContextWrapper(application) {
                    override fun getSystemService(name: String): Any? {
                        onGetSystemService?.invoke()
                        onGetSystemService = null
                        return super.getSystemService(name)
                    }
                }
            val tracker = createTracker(context)
            var requestedDevice: Deferred<XrDevice>? = null
            // Reading the available devices starts by getting a system service.
            onGetSystemService = {
                requestedDevice =
                    async(start = CoroutineStart.UNDISPATCHED) {
                        tracker.getDevice(otherDevice.deviceId, testDispatcher)
                    }
            }

            tracker.getAvailableDevices(testDispatcher)
            val firstDevice = checkNotNull(requestedDevice).await()
            val cachedDevice = tracker.getDevice(otherDevice.deviceId, testDispatcher)

            assertThat(cachedDevice).isSameInstanceAs(firstDevice)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDevices_disconnectedProjectedDevice_closesEvictedDevice() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val tracker = createTracker()
            val devices = tracker.getAvailableDevices(testDispatcher)
            val projectedXrDevice = devices.last()
            check(projectedXrDevice.context.deviceId == projectedDevice.deviceId)
            projectedDevice.close()

            tracker.getAvailableDevices(testDispatcher)

            assertThat(projectedXrDevice.getLifecycle().currentState)
                .isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun unregisterManager_lastManagerClosed_closesCachedDevices() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            tracker.registerManager()
            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)
            check(device.getLifecycle().currentState != Lifecycle.State.DESTROYED)

            tracker.unregisterManager()

            assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun unregisterManager_lastManagerClosed_clearsCache() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            tracker.registerManager()
            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            tracker.unregisterManager()
            tracker.registerManager()
            val newDevice = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(newDevice).isNotSameInstanceAs(device)
            assertThat(newDevice.getLifecycle().currentState)
                .isNotEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun unregisterManager_otherManagerStillOpen_keepsCachedDevicesAlive() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            tracker.registerManager()
            tracker.registerManager()
            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            tracker.unregisterManager()

            assertThat(device.getLifecycle().currentState).isNotEqualTo(Lifecycle.State.DESTROYED)
            assertThat(tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher))
                .isSameInstanceAs(device)
        }

    @Test
    fun unregisterManager_whileDeviceBeingCreated_closesCreatedDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            tracker.registerManager()
            // Creates the device on another dispatcher so creation suspends before finishing.
            val creationDispatcher = StandardTestDispatcher(testScheduler)
            val pendingDevice =
                async(start = CoroutineStart.UNDISPATCHED) {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationDispatcher)
                }

            tracker.unregisterManager()
            val createdDevice = pendingDevice.await()

            assertThat(createdDevice.getLifecycle().currentState)
                .isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun unregisterManager_whileDeviceBeingCreated_doesNotCacheCreatedDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            tracker.registerManager()
            // Creates the device on another dispatcher so creation suspends before finishing.
            val creationDispatcher = StandardTestDispatcher(testScheduler)
            val pendingDevice =
                async(start = CoroutineStart.UNDISPATCHED) {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationDispatcher)
                }

            tracker.unregisterManager()
            val createdDevice = pendingDevice.await()
            tracker.registerManager()
            val nextDevice = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(nextDevice).isNotSameInstanceAs(createdDevice)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_callerCancelledDuringCreation_cachesCreatedDevice() =
        runTest(testDispatcher) {
            var creationCount = 0
            lateinit var pendingCall: Job
            val context =
                object : ContextWrapper(application) {
                    override fun createDeviceContext(deviceId: Int): Context {
                        creationCount++
                        if (creationCount == 1) {
                            pendingCall.cancel()
                        }
                        return super.createDeviceContext(deviceId)
                    }
                }
            val tracker = createTracker(context)
            val creationDispatcher = StandardTestDispatcher(testScheduler)

            pendingCall =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationDispatcher)
                }
            testScheduler.advanceUntilIdle()
            tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(creationCount).isEqualTo(1)
        }

    /** A dispatcher that counts the work that it dispatches to [delegate]. */
    private class CountingDispatcher(private val delegate: CoroutineDispatcher) :
        CoroutineDispatcher() {
        var dispatchCount = 0
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatchCount++
            delegate.dispatch(context, block)
        }
    }

    private fun createTracker(context: Context = application): DeviceTracker =
        DeviceTracker(context).apply { registerManager() }

    private fun runPendingWork() {
        // Unlike advanceUntilIdle, runCurrent also runs the work of the backgroundScope collectors.
        testDispatcher.scheduler.runCurrent()
    }

    private companion object {
        const val INVALID_DEVICE_ID = 12345
    }
}
