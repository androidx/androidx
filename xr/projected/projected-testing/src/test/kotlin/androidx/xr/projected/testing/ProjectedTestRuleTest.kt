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

import android.app.Application
import android.companion.virtual.VirtualDeviceManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.TestCouldNotBeSkippedException
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.MultipleFailureException
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [Build.VERSION_CODES.BAKLAVA])
@RunWith(RobolectricTestRunner::class)
// Robolectric runs these tests on API 36 via @Config; Lint checks against library minSdk.
@Suppress("NewApi")
@OptIn(ExperimentalProjectedApi::class)
class ProjectedTestRuleTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val virtualDeviceManager =
        context.getSystemService(Context.VIRTUAL_DEVICE_SERVICE) as VirtualDeviceManager
    private val displayListeners = mutableListOf<DisplayManager.DisplayListener>()
    private val virtualDeviceListeners = mutableListOf<VirtualDeviceManager.VirtualDeviceListener>()

    @After
    fun tearDown() {
        displayListeners.forEach(displayManager::unregisterDisplayListener)
        virtualDeviceListeners.forEach(virtualDeviceManager::unregisterVirtualDeviceListener)
    }

    @Test
    fun connectsDeviceDuringTestAndDisconnectsAfter() {
        val rule = ProjectedTestRule()
        check(!rule.isDeviceConnected)
        var connectedDuringTest = false
        var deviceCountDuringTest = 0

        rule.runTest {
            connectedDuringTest = rule.isDeviceConnected
            deviceCountDuringTest = virtualDeviceManager.virtualDevices.size
        }

        assertThat(connectedDuringTest).isTrue()
        assertThat(deviceCountDuringTest).isEqualTo(1)
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun isDeviceConnected_setTrueWhenAlreadyConnected_keepsSameDevice() {
        val rule = ProjectedTestRule()
        var initialDeviceId = -1
        var deviceIdsAfterRedundantSet = emptyList<Int>()

        rule.runTest {
            initialDeviceId = virtualDeviceManager.virtualDevices.single().deviceId
            rule.isDeviceConnected = true
            deviceIdsAfterRedundantSet = virtualDeviceManager.virtualDevices.map { it.deviceId }
        }

        assertThat(deviceIdsAfterRedundantSet).containsExactly(initialDeviceId)
    }

    @Test
    fun isDeviceConnected_setFalseThenTrue_connectsNewDevice() {
        val rule = ProjectedTestRule()
        var initialDeviceId = -1
        var deviceIdAfterReconnect = -1

        rule.runTest {
            initialDeviceId = virtualDeviceManager.virtualDevices.single().deviceId
            rule.isDeviceConnected = false
            rule.isDeviceConnected = true
            deviceIdAfterReconnect = virtualDeviceManager.virtualDevices.single().deviceId
        }

        assertThat(deviceIdAfterReconnect).isNotEqualTo(initialDeviceId)
    }

    @Test
    fun whenTestThrows_rethrowsTestFailureAndDisconnectsDevice() {
        val rule = ProjectedTestRule()
        val testFailure = AssertionError("primary test failure")

        val thrown = assertThrows(AssertionError::class.java) { rule.runTest { throw testFailure } }

        assertThat(thrown).isSameInstanceAs(testFailure)
        assertThat(thrown.suppressed).isEmpty()
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun whenTestAndTeardownBothThrow_reportsBothFailures() {
        val rule = ProjectedTestRule()
        val testFailure = AssertionError("primary test failure")
        val teardownFailure = RejectedExecutionException("display release failed")
        failOnDisplayRelease(teardownFailure)

        val thrown =
            assertThrows(MultipleFailureException::class.java) {
                rule.runTest { throw testFailure }
            }

        assertThat(thrown.failures).containsExactly(testFailure, teardownFailure).inOrder()
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun whenTestAndTeardownThrowSameException_rethrowsSingleException() {
        val rule = ProjectedTestRule()
        val failure = RejectedExecutionException("executor shut down")
        failOnDisplayRelease(failure)

        val thrown =
            assertThrows(RejectedExecutionException::class.java) { rule.runTest { throw failure } }

        assertThat(thrown).isSameInstanceAs(failure)
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun whenAssumptionFailsAndTeardownThrows_reportsTestCouldNotBeSkippedAndTeardownFailure() {
        val rule = ProjectedTestRule()
        val teardownFailure = RejectedExecutionException("display release failed")
        failOnDisplayRelease(teardownFailure)

        val thrown =
            assertThrows(MultipleFailureException::class.java) {
                rule.runTest { assumeTrue(false) }
            }

        assertThat(thrown.failures).hasSize(2)
        assertThat(thrown.failures[0]).isInstanceOf(TestCouldNotBeSkippedException::class.java)
        assertThat(thrown.failures[1]).isSameInstanceAs(teardownFailure)
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun whenDisplayReleaseAndDeviceCloseThrow_reportsBothFailures() {
        val rule = ProjectedTestRule()
        val displayReleaseFailure = RejectedExecutionException("display release failed")
        val deviceCloseFailure = RejectedExecutionException("device close failed")
        failOnDisplayRelease(displayReleaseFailure)
        failOnDeviceClose(deviceCloseFailure)

        // Test body succeeds; both teardown steps throw (e.g. a shared shut-down executor for
        // display and virtual-device listeners).
        val thrown = assertThrows(MultipleFailureException::class.java) { rule.runTest() }

        assertThat(thrown.failures)
            .containsExactly(displayReleaseFailure, deviceCloseFailure)
            .inOrder()
        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    @Test
    fun whenTestAndDisplayReleaseAndDeviceCloseThrow_reportsAllFailures() {
        val rule = ProjectedTestRule()
        val testFailure = AssertionError("primary test failure")
        val displayReleaseFailure = RejectedExecutionException("display release failed")
        val deviceCloseFailure = RejectedExecutionException("device close failed")
        failOnDisplayRelease(displayReleaseFailure)
        failOnDeviceClose(deviceCloseFailure)

        // Test body throws, both teardown steps throw.
        val thrown =
            assertThrows(MultipleFailureException::class.java) {
                rule.runTest { throw testFailure }
            }

        assertThat(thrown.failures).hasSize(2)
        assertThat(thrown.failures[0]).isSameInstanceAs(testFailure)
        assertThat(thrown.failures[1]).isInstanceOf(MultipleFailureException::class.java)

        val internalThrown = thrown.failures[1] as MultipleFailureException
        assertThat(internalThrown.failures)
            .containsExactly(displayReleaseFailure, deviceCloseFailure)
            .inOrder()

        assertThat(rule.isDeviceConnected).isFalse()
        assertThat(virtualDeviceManager.virtualDevices).isEmpty()
    }

    /** Evaluates [body] wrapped in [ProjectedTestRule.apply], simulating a JUnit test run. */
    private fun ProjectedTestRule.runTest(body: () -> Unit = {}) {
        apply(
                object : Statement() {
                    override fun evaluate() {
                        body()
                    }
                },
                Description.EMPTY,
            )
            .evaluate()
    }

    /** Forces releasing the virtual display during disconnect to throw [failure]. */
    private fun failOnDisplayRelease(failure: Throwable) {
        val listener =
            object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}

                override fun onDisplayRemoved(displayId: Int) {
                    throw failure
                }

                override fun onDisplayChanged(displayId: Int) {}
            }
        displayListeners.add(listener)
        displayManager.registerDisplayListener(
            Executor(Runnable::run),
            DisplayManager.EVENT_TYPE_DISPLAY_REMOVED,
            listener,
        )
    }

    /** Forces closing the virtual device during disconnect to throw [failure]. */
    private fun failOnDeviceClose(failure: Throwable) {
        val listener =
            object : VirtualDeviceManager.VirtualDeviceListener {
                override fun onVirtualDeviceCreated(deviceId: Int) {}

                override fun onVirtualDeviceClosed(deviceId: Int) {
                    throw failure
                }
            }
        virtualDeviceListeners.add(listener)
        virtualDeviceManager.registerVirtualDeviceListener(Executor(Runnable::run), listener)
    }
}
