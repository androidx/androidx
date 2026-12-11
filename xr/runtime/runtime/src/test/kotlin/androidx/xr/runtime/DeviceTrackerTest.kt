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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
    fun getAvailableDevices_returnsHostDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)

            val device = tracker.getAvailableDevices(testDispatcher).single()

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
            // Robolectric devices report no XR features, so the host device is handheld.
            assertThat(device.formFactor).isEqualTo(FormFactor.HANDHELD)
        }

    @Test
    fun availableDevices_emitsDevicesOnceCreated() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)

            // The first emission already has the XrDevices, rather than an empty list.
            val device = tracker.availableDevices(testDispatcher).first().single()

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.BAKLAVA])
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.BAKLAVA)
    fun getDevice_hostDeviceContextIsDefaultDeviceContextOfApplication() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)

            val deviceContext = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher).context

            assertThat(deviceContext.deviceId).isEqualTo(Context.DEVICE_ID_DEFAULT)
            assertThat(deviceContext.applicationContext).isSameInstanceAs(application)
            assertThat(deviceContext).isNotSameInstanceAs(application)
        }

    @Test
    fun getDevice_returnsAvailableDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            val availableDevice = tracker.getAvailableDevices(testDispatcher).single()

            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)

            assertThat(device).isSameInstanceAs(availableDevice)
        }

    @Test
    fun getDevice_concurrentCalls_returnSameDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            // Creates the device on another dispatcher, so that both calls wait for its creation.
            val creationContext = StandardTestDispatcher(testScheduler)

            val device1 = async { tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext) }
            val device2 = async { tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext) }

            assertThat(device1.await()).isSameInstanceAs(device2.await())
        }

    @Test
    fun getDevice_callerCancelled_otherCallerStillGetsDevice() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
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
            val tracker = DeviceTracker(application)

            assertThrows<IllegalArgumentException> {
                tracker.getDevice(INVALID_DEVICE_ID, testDispatcher)
            }
        }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    @SdkSuppress(maxSdkVersion = Build.VERSION_CODES.TIRAMISU)
    fun getDevice_invalidDeviceIdBeforeSdk34_throwsCreationFailure() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)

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
            val tracker = DeviceTracker(context)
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
            val tracker = DeviceTracker(context)

            assertThrows<IllegalStateException> {
                    tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher)
                }
                .isNotInstanceOf<CancellationException>()
        }

    @Test
    fun getDevice_createsDeviceInCreationContext() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            val creationContext = CountingDispatcher(testDispatcher)

            tracker.getDevice(Context.DEVICE_ID_DEFAULT, creationContext)

            assertThat(creationContext.dispatchCount).isGreaterThan(0)
        }

    @Test
    fun getDevice_ignoresJobInCreationContext() =
        runTest(testDispatcher) {
            val tracker = DeviceTracker(application)
            val cancelledJob = Job().apply { cancel() }

            val device = tracker.getDevice(Context.DEVICE_ID_DEFAULT, testDispatcher + cancelledJob)

            assertThat(device.primaryDisplayId).isEqualTo(Display.DEFAULT_DISPLAY)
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

    private companion object {
        const val INVALID_DEVICE_ID = 12345
    }
}
