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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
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

@RunWith(AndroidJUnit4::class)
class XrDeviceManagerTest {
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
    fun addPreferredDeviceChangedListener_ignoresJobInCoroutineContext() =
        runTest(testDispatcher) {
            val job = Job()
            val manager = XrDeviceManager.create(application, testDispatcher + job)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }

            job.cancel()
            testDispatcher.scheduler.advanceUntilIdle()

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
    fun removePreferredDeviceChangedListener_notAdded_hasNoEffect() =
        runTest(testDispatcher) {
            val manager = XrDeviceManager.create(application, testDispatcher)
            val devices = mutableListOf<XrDevice?>()
            manager.addPreferredDeviceChangedListener(FormFactor.HANDHELD) { devices.add(it) }

            manager.removePreferredDeviceChangedListener {}
            testDispatcher.scheduler.advanceUntilIdle()

            assertThat(devices).hasSize(1)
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
