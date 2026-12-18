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
import android.os.Build
import android.os.Looper
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.kruth.assertThrows
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.xr.runtime.interfaces.XrFlags as XrFlagsInterface
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(AndroidJUnit4::class)
class XrDeviceManagerTest {
    private lateinit var application: Application
    private lateinit var testDispatcher: TestDispatcher

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        testDispatcher = StandardTestDispatcher()
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @After
    fun tearDown() {
        DeviceTracker.resetForTesting()
        XrFlags.resetForTesting()
    }

    @OptIn(ExperimentalXrFlagsApi::class)
    @Test
    fun create_syncsAndFreezesXrFlags() {
        XrFlags.isLegacyOpenXrEnabled = false
        XrFlags.isSpatialEntitiesEnabled = true

        XrDeviceManager.create(application, testDispatcher)

        assertThat(XrFlagsInterface.instance.isLegacyOpenXrEnabled)
            .isEqualTo(XrFlags.isLegacyOpenXrEnabled)
        assertThat(XrFlagsInterface.instance.isSpatialEntitiesEnabled)
            .isEqualTo(XrFlags.isSpatialEntitiesEnabled)
    }

    @Test
    fun create_returnsNewInstanceForEachCall() {
        val manager1 = XrDeviceManager.create(application, testDispatcher)
        val manager2 = XrDeviceManager.create(application, testDispatcher)

        assertThat(manager1).isNotSameInstanceAs(manager2)
    }

    @Test
    fun create_eachInstanceRunsItsOwnWork() =
        runTest(testDispatcher) {
            val dispatcher = CountingDispatcher(testDispatcher)
            val manager = XrDeviceManager.create(application, dispatcher)
            val otherDispatcher = CountingDispatcher(testDispatcher)
            XrDeviceManager.create(application, otherDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testScheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
            assertThat(dispatcher.dispatchCount).isGreaterThan(0)
            assertThat(otherDispatcher.dispatchCount).isEqualTo(0)
        }

    @Test
    fun getAvailableDevices_returnsHostDevice() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)

            val device = manager.getAvailableDevices().single()

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
            // Robolectric devices report no XR features, so the host device is handheld.
            assertThat(device.formFactor).isEqualTo(FormFactor.HANDHELD)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDevices_hostDeviceContextIsDefaultDeviceContextOfApplication() =
        runTest(testDispatcher) {
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).get()
            val manager = XrDeviceManager.create(activity, testDispatcher)

            val deviceContext = manager.getAvailableDevices().single().context

            assertThat(deviceContext.deviceId).isEqualTo(Context.DEVICE_ID_DEFAULT)
            assertThat(deviceContext.applicationContext).isSameInstanceAs(application)
            assertThat(deviceContext).isNotSameInstanceAs(activity)
        }

    @Test
    fun getAvailableDevices_returnsSameDeviceForEachCallAndInstance() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)

            val device = manager1.getAvailableDevices().single()

            assertThat(manager1.getAvailableDevices().single()).isSameInstanceAs(device)
            assertThat(manager2.getAvailableDevices().single()).isSameInstanceAs(device)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDevices_includesConnectedProjectedDevice() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            val projectedDisplayId = projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)

            val devices = manager.getAvailableDevices()

            assertThat(devices.map { it.context.deviceId })
                .containsExactly(Context.DEVICE_ID_DEFAULT, projectedDevice.deviceId)
            assertThat(
                    devices
                        .single { it.context.deviceId == projectedDevice.deviceId }
                        .primaryDisplayId
                )
                .isEqualTo(projectedDisplayId)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getAvailableDevices_disconnectedProjectedDevice_returnsHostDevice() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            check(manager.getAvailableDevices().size == 2)

            projectedDevice.close()

            assertThat(manager.getAvailableDevices().map { it.context.deviceId })
                .containsExactly(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    fun getAvailableDevices_runsOnDispatcherPassedToCreate() =
        runTest(testDispatcher) {
            val creationDispatcher = CountingDispatcher(testDispatcher)
            val manager = XrDeviceManager.create(application, creationDispatcher)

            val devices = manager.getAvailableDevices()

            assertThat(devices).hasSize(1)
            assertThat(creationDispatcher.dispatchCount).isGreaterThan(0)
        }

    @Test
    fun getPreferredDevice_returnsHostDeviceForItsFormFactor() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val hostDevice = manager.getAvailableDevices().single()

            assertThat(manager.getPreferredDevice(FormFactor.HANDHELD)).isSameInstanceAs(hostDevice)
        }

    @Test
    fun getPreferredDevice_noDeviceWithFormFactor_returnsNull() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)

            assertThat(manager.getPreferredDevice(FormFactor.HEAD_MOUNTED)).isNull()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getPreferredDevice_connectedProjectedDevice_isPreferredForHeadMounted() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected device
            // is head-mounted and the host device is handheld.
            ShadowBuild.setFingerprint("a_real_device")
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)

            assertThat(manager.getPreferredDevice(FormFactor.HEAD_MOUNTED)?.context?.deviceId)
                .isEqualTo(projectedDevice.deviceId)
            assertThat(manager.getPreferredDevice(FormFactor.HANDHELD)?.context?.deviceId)
                .isEqualTo(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getPreferredDevice_returnsMostRecentlyConnectedDeviceWithFormFactor() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected
            // devices are head-mounted.
            ShadowBuild.setFingerprint("a_real_device")
            TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}1")
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val projectedDevice2 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}2")
            projectedDevice2.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)

            assertThat(manager.getPreferredDevice(FormFactor.HEAD_MOUNTED)?.context?.deviceId)
                .isEqualTo(projectedDevice2.deviceId)
        }

    @Test
    fun addPreferredDeviceChangedListener_callsListenerWithHostDevice() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            // Robolectric devices report no XR features, so the host device is handheld.
            val device = devices.single()
            assertThat(device?.formFactor).isEqualTo(FormFactor.HANDHELD)
            assertThat(device?.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_hostDeviceContextIsDefaultDeviceContextOfApplication() =
        runTest(testDispatcher) {
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).get()
            val manager = XrDeviceManager.create(activity, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            val deviceContext = devices.single()?.context
            assertThat(deviceContext?.deviceId).isEqualTo(Context.DEVICE_ID_DEFAULT)
            assertThat(deviceContext?.applicationContext).isSameInstanceAs(application)
            assertThat(deviceContext).isNotSameInstanceAs(activity)
        }

    @Test
    fun addPreferredDeviceChangedListener_callsEveryListenerWithSameDevice() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager1.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            manager1.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            manager2.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(3)
            assertThat(devices[0]).isNotNull()
            assertThat(devices[1]).isSameInstanceAs(devices[0])
            assertThat(devices[2]).isSameInstanceAs(devices[0])
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_connectedProjectedDevice_callsListenerWithIt() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            val projectedDisplayId = projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            // Robolectric devices report no XR features, so the Projected device is handheld, and
            // it's preferred over the host device.
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            val device = devices.single()
            assertThat(device?.context?.deviceId).isEqualTo(projectedDevice.deviceId)
            assertThat(device?.primaryDisplayId).isEqualTo(projectedDisplayId)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_connectedProjectedDevice_isPreferredForHeadMounted() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected device
            // is head-mounted and the host device is handheld.
            ShadowBuild.setFingerprint("a_real_device")
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val headMountedDevices = mutableListOf<XrDevice?>()
            val handheldDevices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) {
                headMountedDevices.add(it)
            }
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {
                handheldDevices.add(it)
            }
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(headMountedDevices.map { it?.context?.deviceId })
                .containsExactly(projectedDevice.deviceId)
            assertThat(handheldDevices.map { it?.context?.deviceId })
                .containsExactly(Context.DEVICE_ID_DEFAULT)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_multipleProjectedDevices_prefersMostRecentlyConnected() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected
            // devices are head-mounted.
            ShadowBuild.setFingerprint("a_real_device")
            TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}1")
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val projectedDevice2 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}2")
            projectedDevice2.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices.map { it?.context?.deviceId })
                .containsExactly(projectedDevice2.deviceId)
        }

    @Test
    fun addPreferredDeviceChangedListener_noDeviceWithFormFactor_callsListenerWithNull() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).containsExactly(null)
        }

    @Test
    fun addPreferredDeviceChangedListener_callsListenerOnDispatcher() =
        runTest(testDispatcher) {
            // Has its own scheduler, so the listener only runs when that scheduler is advanced.
            val listenerDispatcher = StandardTestDispatcher()
            val manager = XrDeviceManager.create(application, listenerDispatcher)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            val devicesBeforeListenerDispatcherRuns = devices.toList()
            listenerDispatcher.scheduler.advanceUntilIdle()

            assertThat(devicesBeforeListenerDispatcherRuns).isEmpty()
            assertThat(devices).hasSize(1)
        }

    @Test
    fun addPreferredDeviceChangedListener_withoutDispatcher_callsListenerOffMainThread() {
        val manager = XrDeviceManager.create(application)
        val listenerThread = CompletableFuture<Thread>()

        manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {
            listenerThread.complete(Thread.currentThread())
        }

        // Without a dispatcher, the listener runs on Dispatchers.Default.
        assertThat(listenerThread.get(10, TimeUnit.SECONDS))
            .isNotSameInstanceAs(Looper.getMainLooper().thread)
    }

    @Test
    fun addPreferredDeviceChangedListener_parentJobCancelled_skipsQueuedCalls() =
        runTest(testDispatcher) {
            val job = Job()
            val manager = XrDeviceManager.create(application, testDispatcher + job)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }

            job.cancel()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).isEmpty()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_parentJobCancelled_stopsUpdates() =
        runTest(testDispatcher) {
            val job = Job()
            val manager = XrDeviceManager.create(application, testDispatcher + job)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices.size == 1)

            job.cancel()
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
        }

    @Test
    fun create_withAlreadyCancelledParentJob_isClosed() {
        val job = Job().apply { cancel() }

        val manager = XrDeviceManager.create(application, testDispatcher + job)

        assertThrows<IllegalStateException> {
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {}
        }
    }

    @Test
    fun create_withAlreadyCancelledParentJob_releasesTrackerReference() =
        runTest(testDispatcher) {
            val openManager = XrDeviceManager.create(application, testDispatcher)
            val device = openManager.getAvailableDevices().single()
            val job = Job().apply { cancel() }
            XrDeviceManager.create(application, testDispatcher + job)

            openManager.close()

            assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun addPreferredDeviceChangedListener_listenerThrows_doesNotCancelParentJobOrOtherListeners() =
        runTest(testDispatcher) {
            val job = Job()
            // Handles the listener's exception, which would otherwise fail the test.
            val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
            val manager =
                XrDeviceManager.create(application, testDispatcher + job + exceptionHandler)
            val devices = mutableListOf<XrDevice?>()

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {
                throw IllegalStateException("The listener failed.")
            }
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(job.isActive).isTrue()
            assertThat(devices).hasSize(1)
        }

    @Test
    fun addPreferredDeviceChangedListener_listenerThrows_canBeAddedAgain() =
        runTest(testDispatcher) {
            // Handles the listener's exception, which would otherwise fail the test.
            val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
            val manager = XrDeviceManager.create(application, testDispatcher + exceptionHandler)
            var calls = 0
            val listener: (XrDevice?) -> Unit = {
                calls++
                if (calls == 1) throw IllegalStateException("The listener failed.")
            }
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)
            testDispatcher.scheduler.advanceUntilIdle()
            check(calls == 1)

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(calls).isEqualTo(2)
        }

    @Test
    fun addPreferredDeviceChangedListener_listenerThrows_callsExceptionHandlerInCoroutineContext() =
        runTest(testDispatcher) {
            val exceptions = mutableListOf<Throwable>()
            val exceptionHandler = CoroutineExceptionHandler { _, exception ->
                exceptions.add(exception)
            }
            val manager = XrDeviceManager.create(application, testDispatcher + exceptionHandler)

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {
                throw IllegalStateException("The listener failed.")
            }
            testDispatcher.scheduler.advanceUntilIdle()

            // In debug mode, coroutines can pass on a copy of the exception with a recovered stack
            // trace, so this doesn't check that it's the same instance.
            val exception = exceptions.single()
            assertThat(exception).isInstanceOf(IllegalStateException::class.java)
            assertThat(exception).hasMessageThat().isEqualTo("The listener failed.")
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_preferredDeviceChanges_callsListener() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()

            // Robolectric devices report no XR features, so the Projected device is also handheld.
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()
            projectedDevice.close()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices.map { it?.context?.deviceId })
                .containsExactly(
                    Context.DEVICE_ID_DEFAULT,
                    projectedDevice.deviceId,
                    Context.DEVICE_ID_DEFAULT,
                )
                .inOrder()
            assertThat(devices[2]).isSameInstanceAs(devices[0])
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_preferredDeviceUnchanged_doesNotCallListenerAgain() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices.size == 1)

            // Robolectric devices report no XR features, so the Projected device is handheld.
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).containsExactly(null)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_projectedDeviceConnects_callsListener() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected device
            // is head-mounted.
            ShadowBuild.setFingerprint("a_real_device")
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices == listOf(null))

            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices.map { it?.context?.deviceId })
                .containsExactly(null, projectedDevice.deviceId)
                .inOrder()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addPreferredDeviceChangedListener_projectedDeviceDisconnects_callsListener() =
        runTest(testDispatcher) {
            // With a real fingerprint, XrDevice checks the device features, so the Projected device
            // is head-mounted.
            ShadowBuild.setFingerprint("a_real_device")
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED) { devices.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices.map { it?.context?.deviceId } == listOf(projectedDevice.deviceId))

            projectedDevice.close()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices.map { it?.context?.deviceId })
                .containsExactly(projectedDevice.deviceId, null)
                .inOrder()
        }

    @Test
    fun addPreferredDeviceChangedListener_alreadyAdded_hasNoEffect() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            val listener: (XrDevice?) -> Unit = { devices.add(it) }

            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)
            manager.addPreferredDeviceChangedListener(FormFactor.HEAD_MOUNTED, listener)
            testDispatcher.scheduler.advanceUntilIdle()

            // Robolectric devices report no XR features, so the host device is handheld.
            assertThat(devices.map { it?.formFactor }).containsExactly(FormFactor.HANDHELD)
        }

    @Test
    fun removePreferredDeviceChangedListener_skipsQueuedCalls() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            val listener: (XrDevice?) -> Unit = { devices.add(it) }
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)

            manager.removePreferredDeviceChangedListener(listener)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).isEmpty()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun removePreferredDeviceChangedListener_stopsUpdates() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            val listener: (XrDevice?) -> Unit = { devices.add(it) }
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices.size == 1)

            manager.removePreferredDeviceChangedListener(listener)
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
        }

    @Test
    fun removePreferredDeviceChangedListener_notAdded_hasNoEffect() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }

            manager.removePreferredDeviceChangedListener {}
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
        }

    @Test
    fun addXrDeviceConnectionCallback_reportsAvailableDevicesAsConnected() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()

            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            val event = callback.events.single()
            assertThat(event.device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
            assertThat(event.isConnected).isTrue()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_multipleAvailableDevices_reportsEachAsConnected() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()

            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events.map { it.device.context.deviceId to it.isConnected })
                .containsExactly(
                    Context.DEVICE_ID_DEFAULT to true,
                    projectedDevice.deviceId to true,
                )
                .inOrder()
        }

    @Test
    fun addXrDeviceConnectionCallback_callsCallbackOnDispatcher() =
        runTest(testDispatcher) {
            // Has its own scheduler, so the callback only runs when that scheduler is advanced.
            val callbackDispatcher = StandardTestDispatcher()
            val manager = XrDeviceManager.create(application, callbackDispatcher)
            val callback = RecordingConnectionCallback()

            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            val eventsBeforeCallbackDispatcherRuns = callback.events.toList()
            callbackDispatcher.scheduler.advanceUntilIdle()

            assertThat(eventsBeforeCallbackDispatcherRuns).isEmpty()
            assertThat(callback.events).hasSize(1)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_projectedDeviceConnects_callsCallback() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            val hostDevice = callback.events.single().device
            check(callback.events == listOf(ConnectionEvent(hostDevice, isConnected = true)))

            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(2)
            assertThat(callback.events[0])
                .isEqualTo(ConnectionEvent(hostDevice, isConnected = true))
            assertThat(callback.events[1].device.context.deviceId)
                .isEqualTo(projectedDevice.deviceId)
            assertThat(callback.events[1].isConnected).isTrue()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_projectedDeviceDisconnects_callsCallback() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            check(callback.events.size == 2)
            val hostDevice = callback.events[0].device
            val connectedDevice = callback.events[1].device
            check(connectedDevice.context.deviceId == projectedDevice.deviceId)

            projectedDevice.close()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events)
                .containsExactly(
                    ConnectionEvent(hostDevice, isConnected = true),
                    ConnectionEvent(connectedDevice, isConnected = true),
                    ConnectionEvent(connectedDevice, isConnected = false),
                )
                .inOrder()
            assertThat(callback.events[2].device).isSameInstanceAs(connectedDevice)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_projectedDeviceReconnects_reportsNewDevice() =
        runTest(testDispatcher) {
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            val projectedDisplayId = projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            check(callback.events.size == 2)
            val hostDevice = callback.events[0].device
            val disconnectedDevice = callback.events[1].device
            ShadowDisplayManager.removeDisplay(projectedDisplayId)
            testDispatcher.scheduler.advanceUntilIdle()
            check(
                callback.events ==
                    listOf(
                        ConnectionEvent(hostDevice, isConnected = true),
                        ConnectionEvent(disconnectedDevice, isConnected = true),
                        ConnectionEvent(disconnectedDevice, isConnected = false),
                    )
            )

            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(4)
            val reconnectedDevice = callback.events[3].device
            assertThat(reconnectedDevice.context.deviceId).isEqualTo(projectedDevice.deviceId)
            assertThat(reconnectedDevice).isNotSameInstanceAs(disconnectedDevice)
            assertThat(callback.events)
                .containsExactly(
                    ConnectionEvent(hostDevice, isConnected = true),
                    ConnectionEvent(disconnectedDevice, isConnected = true),
                    ConnectionEvent(disconnectedDevice, isConnected = false),
                    ConnectionEvent(reconnectedDevice, isConnected = true),
                )
                .inOrder()
        }

    @Test
    fun addXrDeviceConnectionCallback_alreadyAdded_hasNoEffect() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()

            manager.addXrDeviceConnectionCallback(callback)
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(1)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_defaultMethods_doNothing() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)

            manager.addXrDeviceConnectionCallback(object : XrDeviceConnectionCallback {})
            val projectedDevice = TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
            projectedDevice.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()
            projectedDevice.close()
            testDispatcher.scheduler.advanceUntilIdle()
        }

    @Test
    fun removeXrDeviceConnectionCallback_skipsQueuedCalls() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)

            manager.removeXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).isEmpty()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun removeXrDeviceConnectionCallback_fromConnectCallback_skipsRemainingConnects() =
        runTest(testDispatcher) {
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val connectedDevices = mutableListOf<XrDevice>()
            val callback =
                object : XrDeviceConnectionCallback {
                    override fun onAvailableDeviceConnected(device: XrDevice) {
                        connectedDevices.add(device)
                        manager.removeXrDeviceConnectionCallback(this)
                    }
                }

            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(connectedDevices).hasSize(1)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun removeXrDeviceConnectionCallback_fromDisconnectCallback_skipsRemainingDisconnects() =
        runTest(testDispatcher) {
            val projectedDevice1 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}1")
            projectedDevice1.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val projectedDevice2 = TestVirtualDevice(application, "${PROJECTED_DEVICE_NAME}2")
            projectedDevice2.addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val disconnectedDevices = mutableListOf<XrDevice>()
            val callback =
                object : XrDeviceConnectionCallback {
                    override fun onAvailableDeviceDisconnected(device: XrDevice) {
                        disconnectedDevices.add(device)
                        manager.removeXrDeviceConnectionCallback(this)
                    }
                }
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            projectedDevice1.close()
            projectedDevice2.close()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(disconnectedDevices).hasSize(1)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun removeXrDeviceConnectionCallback_stopsUpdates() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            check(callback.events.size == 1)

            manager.removeXrDeviceConnectionCallback(callback)
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(1)
        }

    @Test
    fun removeXrDeviceConnectionCallback_notAdded_hasNoEffect() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)

            manager.removeXrDeviceConnectionCallback(RecordingConnectionCallback())
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(1)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun addXrDeviceConnectionCallback_parentJobCancelled_stopsUpdates() =
        runTest(testDispatcher) {
            val job = Job()
            val manager = XrDeviceManager.create(application, testDispatcher + job)
            val callback = RecordingConnectionCallback()
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            check(callback.events.size == 1)

            job.cancel()
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(callback.events).hasSize(1)
        }

    @Test
    fun parentJobCancelled_lastOpenManager_closesManagerAndDevices() =
        runTest(testDispatcher) {
            val job = Job()
            val manager = XrDeviceManager.create(application, testDispatcher + job)
            val device = manager.getAvailableDevices().single()
            check(device.getLifecycle().currentState != Lifecycle.State.DESTROYED)

            job.cancel()

            assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
            assertThrows<IllegalStateException> { manager.getAvailableDevices() }
            assertThrows<IllegalStateException> {
                manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {}
            }
        }

    @Test
    fun close_skipsQueuedListenerAndCallbackCalls() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            val callback = RecordingConnectionCallback()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            manager.addXrDeviceConnectionCallback(callback)

            manager.close()
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).isEmpty()
            assertThat(callback.events).isEmpty()
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun close_stopsListenerAndCallbackUpdates() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            val callback = RecordingConnectionCallback()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }
            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices.size == 1)
            check(callback.events.size == 1)

            manager.close()
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
            assertThat(callback.events).hasSize(1)
        }

    @Test
    fun close_lastOpenManager_closesDevices() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val device = manager.getAvailableDevices().single()
            check(device.getLifecycle().currentState != Lifecycle.State.DESTROYED)

            manager.close()

            assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun close_lastOpenManager_nextManagerCreatesNewDevices() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val device1 = manager1.getAvailableDevices().single()

            manager1.close()
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val device2 = manager2.getAvailableDevices().single()

            assertThat(device2).isNotSameInstanceAs(device1)
            assertThat(device2.getLifecycle().currentState).isNotEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun close_whileOtherManagerOpen_keepsDevicesAlive() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val device = manager1.getAvailableDevices().single()

            manager1.close()

            assertThat(device.getLifecycle().currentState).isNotEqualTo(Lifecycle.State.DESTROYED)
            assertThat(manager2.getAvailableDevices().single()).isSameInstanceAs(device)
        }

    @Test
    fun close_lastOfMultipleManagers_closesDevices() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val device = manager1.getAvailableDevices().single()
            manager1.close()
            check(device.getLifecycle().currentState != Lifecycle.State.DESTROYED)

            manager2.close()

            assertThat(device.getLifecycle().currentState).isEqualTo(Lifecycle.State.DESTROYED)
        }

    @Test
    fun close_doesNotCancelParentJob() {
        val job = Job()
        val manager = XrDeviceManager.create(application, testDispatcher + job)

        manager.close()

        assertThat(job.isActive).isTrue()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun close_doesNotAffectOtherInstances() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val devices1 = mutableListOf<XrDevice?>()
            val devices2 = mutableListOf<XrDevice?>()
            manager1.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices1.add(it) }
            manager2.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices2.add(it) }
            testDispatcher.scheduler.advanceUntilIdle()
            check(devices1.size == 1)
            check(devices2.size == 1)

            manager1.close()
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices1).hasSize(1)
            assertThat(devices2).hasSize(2)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun close_fromConnectionCallback_skipsRemainingCallbacks() =
        runTest(testDispatcher) {
            TestVirtualDevice(application, PROJECTED_DEVICE_NAME)
                .addDisplay(XrDevice.PROJECTED_DISPLAY_NAME)
            val manager = XrDeviceManager.create(application, testDispatcher)
            val connectedDevices = mutableListOf<XrDevice>()
            val callback =
                object : XrDeviceConnectionCallback {
                    override fun onAvailableDeviceConnected(device: XrDevice) {
                        connectedDevices.add(device)
                        manager.close()
                    }
                }

            manager.addXrDeviceConnectionCallback(callback)
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(connectedDevices).hasSize(1)
        }

    @Test
    fun close_calledMultipleTimes_hasNoEffect() =
        runTest(testDispatcher) {
            val manager1 = XrDeviceManager.create(application, testDispatcher)
            val manager2 = XrDeviceManager.create(application, testDispatcher)
            val device = manager1.getAvailableDevices().single()

            manager1.close()
            manager1.close()

            // Double-closing manager1 doesn't decrement manager2's reference.
            assertThat(device.getLifecycle().currentState).isNotEqualTo(Lifecycle.State.DESTROYED)
            assertThat(manager2.getAvailableDevices().single()).isSameInstanceAs(device)
        }

    @Test
    fun close_thenRemoveListenerAndCallback_hasNoEffect() {
        val manager = XrDeviceManager.create(application, testDispatcher)
        val listener: (XrDevice?) -> Unit = {}
        val callback = RecordingConnectionCallback()
        manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD, listener)
        manager.addXrDeviceConnectionCallback(callback)

        manager.close()
        manager.removePreferredDeviceChangedListener(listener)
        manager.removeXrDeviceConnectionCallback(callback)
    }

    @Test
    fun close_thenAddPreferredDeviceChangedListener_throwsIllegalStateException() {
        val manager = XrDeviceManager.create(application, testDispatcher)
        manager.close()

        assertThrows<IllegalStateException> {
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) {}
        }
    }

    @Test
    fun close_thenAddXrDeviceConnectionCallback_throwsIllegalStateException() {
        val manager = XrDeviceManager.create(application, testDispatcher)
        manager.close()

        assertThrows<IllegalStateException> {
            manager.addXrDeviceConnectionCallback(RecordingConnectionCallback())
        }
    }

    @Test
    fun close_thenGetAvailableDevices_throwsIllegalStateException() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            manager.close()

            assertThrows<IllegalStateException> { manager.getAvailableDevices() }
        }

    @Test
    fun close_thenGetPreferredDevice_throwsIllegalStateException() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            manager.close()

            assertThrows<IllegalStateException> { manager.getPreferredDevice(FormFactor.HANDHELD) }
        }

    /** A call to an [XrDeviceConnectionCallback]. */
    private data class ConnectionEvent(val device: XrDevice, val isConnected: Boolean)

    /** Records the calls to it. */
    private class RecordingConnectionCallback : XrDeviceConnectionCallback {
        val events = mutableListOf<ConnectionEvent>()

        override fun onAvailableDeviceConnected(device: XrDevice) {
            events.add(ConnectionEvent(device, isConnected = true))
        }

        override fun onAvailableDeviceDisconnected(device: XrDevice) {
            events.add(ConnectionEvent(device, isConnected = false))
        }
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
}
