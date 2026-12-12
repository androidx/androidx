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

package androidx.camera.testing.impl

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.Display
import android.view.Surface
import androidx.camera.testing.impl.RequireForegroundRule.Companion.ForegroundOccupiedError
import androidx.camera.testing.impl.activity.ForegroundTestActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor
import androidx.test.runner.lifecycle.Stage
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertThrows
import org.junit.AssumptionViolatedException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowDisplayManager

/** Unit tests for [RequireForegroundRule]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class RequireForegroundRuleTest {

    @Test
    fun isOplusDevice_recognizesOppoOnePlusAndRealme() {
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "OPPO", brand = "OPPO"))
            .isTrue()
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "OnePlus", brand = "OnePlus"))
            .isTrue()
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "realme", brand = "realme"))
            .isTrue()
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "OPPO", brand = "OnePlus"))
            .isTrue()
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "Google", brand = "google"))
            .isFalse()
        assertThat(RequireForegroundRule.isOplusDevice(manufacturer = "samsung", brand = "samsung"))
            .isFalse()
    }

    @Test
    fun isForeignForegroundPackage_allowsTestLauncherAndSystemPackages() {
        val testPkg = "androidx.camera.integration.view.test"
        val targetPkg = "androidx.camera.integration.view"
        val launcherPkg = "com.android.launcher3"

        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = null,
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = testPkg,
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = targetPkg,
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = launcherPkg,
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.oppo.launcher",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = null,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.miui.home",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = null,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.android.systemui",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.google.android.permissioncontroller",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.android.packageinstaller",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.google.android.packageinstaller",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isFalse()
    }

    @Test
    fun isForeignForegroundPackage_detectsThirdPartyAndOemStorePackages() {
        val testPkg = "androidx.camera.integration.view.test"
        val targetPkg = "androidx.camera.integration.view"
        val launcherPkg = "com.oppo.launcher"

        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.heytap.market",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.transsnet.store",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.android.vending",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.miui.global.packageinstaller",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.google.android.apps.internal.betterbug",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isForeignForegroundPackage(
                    currentPackage = "com.google.android.gms",
                    testPackage = testPkg,
                    targetPackage = targetPkg,
                    launcherPackage = launcherPkg,
                )
            )
            .isTrue()
    }

    @Test
    fun isInstrumentationInvokerActivity_matchesOnlyAndroidxTestInvokerActivities() {
        assertThat(
                RequireForegroundRule.isInstrumentationInvokerActivity(
                    "androidx.test.core.app.InstrumentationActivityInvoker\$EmptyActivity"
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isInstrumentationInvokerActivity(
                    "androidx.test.core.app.InstrumentationActivityInvoker\$EmptyFloatingActivity"
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isInstrumentationInvokerActivity(
                    "androidx.test.core.app.InstrumentationActivityInvoker\$BootstrapActivity"
                )
            )
            .isTrue()
        assertThat(
                RequireForegroundRule.isInstrumentationInvokerActivity(
                    "androidx.camera.testing.impl.activity.EmptyActivity"
                )
            )
            .isFalse()
        assertThat(
                RequireForegroundRule.isInstrumentationInvokerActivity(
                    "androidx.camera.integration.core.CameraXActivity"
                )
            )
            .isFalse()
    }

    @Test
    fun mapFailureOnForegroundLoss_inLabEnvironment_forceStopsAndReturnsForegroundOccupiedError() {
        val originalError = AssertionError("PreviewView failed to reach STREAMING")
        val forceStoppedPackages = mutableListOf<String>()

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "com.heytap.market",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = true,
                onForceStopPackage = { forceStoppedPackages.add(it) },
            )

        assertThat(forceStoppedPackages).containsExactly("com.heytap.market")
        assertThat(mapped).isInstanceOf(ForegroundOccupiedError::class.java)
        assertThat(mapped)
            .hasMessageThat()
            .contains("CameraX_fail_to_start_foreground (occupied by com.heytap.market)")
        assertThat(mapped).hasCauseThat().isSameInstanceAs(originalError)
    }

    @Test
    fun mapFailureOnForegroundLoss_outsideLabEnvironment_returnsAssumptionViolatedException() {
        val originalError = AssertionError("PreviewView failed to reach STREAMING")
        val forceStoppedPackages = mutableListOf<String>()

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "com.heytap.market",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = false,
                onForceStopPackage = { forceStoppedPackages.add(it) },
            )

        assertThat(forceStoppedPackages).isEmpty()
        assertThat(mapped).isInstanceOf(AssumptionViolatedException::class.java)
        assertThat(mapped)
            .hasMessageThat()
            .contains("CameraX_fail_to_start_foreground (occupied by com.heytap.market)")
        assertThat(mapped).hasCauseThat().isSameInstanceAs(originalError)
    }

    @Test
    fun mapFailureOnForegroundLoss_whenTargetInForeground_preservesOriginalFailure() {
        val originalError = AssertionError("Real CameraX failure")
        val forceStoppedPackages = mutableListOf<String>()

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "androidx.camera.integration.view",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = true,
                onForceStopPackage = { forceStoppedPackages.add(it) },
            )

        assertThat(forceStoppedPackages).isEmpty()
        assertThat(mapped).isSameInstanceAs(originalError)
    }

    @Test
    fun mapFailureOnForegroundLoss_rejectsUnsafePackageNameForForceStop() {
        val originalError = AssertionError("PreviewView failed to reach STREAMING")
        val forceStoppedPackages = mutableListOf<String>()

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "com.evil; rm -rf /",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = true,
                onForceStopPackage = { forceStoppedPackages.add(it) },
            )

        assertThat(forceStoppedPackages).isEmpty()
        assertThat(mapped).isInstanceOf(ForegroundOccupiedError::class.java)
    }

    @Test
    fun mapFailureOnForegroundLoss_doesNotForceStopGooglePlayServicesOrVending() {
        val originalError = AssertionError("PreviewView failed to reach STREAMING")
        val forceStoppedPackages = mutableListOf<String>()

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "com.android.vending",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = true,
                onForceStopPackage = { forceStoppedPackages.add(it) },
            )

        assertThat(forceStoppedPackages).isEmpty()
        assertThat(mapped).isInstanceOf(ForegroundOccupiedError::class.java)
        assertThat(mapped)
            .hasMessageThat()
            .contains("CameraX_fail_to_start_foreground (occupied by com.android.vending)")
        assertThat(mapped).hasCauseThat().isSameInstanceAs(originalError)
    }

    @Test
    fun mapFailureOnForegroundLoss_whenForceStopThrowsException_preservesForegroundOccupiedError() {
        val originalError = AssertionError("PreviewView failed to reach STREAMING")

        val mapped =
            RequireForegroundRule.mapFailureOnForegroundLoss(
                testError = originalError,
                currentPackage = "com.heytap.market",
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
                isLabEnvironment = true,
                onForceStopPackage = { throw IllegalStateException("UiAutomation disconnected") },
            )

        assertThat(mapped).isInstanceOf(ForegroundOccupiedError::class.java)
        assertThat(mapped).hasCauseThat().isSameInstanceAs(originalError)
    }

    @Test
    @Suppress("DEPRECATION")
    fun mapFailureOnForegroundLoss_preservesAssumptionViolatedAndForegroundOccupiedErrors() {
        val junit4Skip = AssumptionViolatedException("Skipped by assumeTrue")
        val internalSkip = org.junit.internal.AssumptionViolatedException("Legacy skip")
        val existingForegroundError = ForegroundOccupiedError("Already mapped")

        for (nonRemappable in listOf(junit4Skip, internalSkip, existingForegroundError)) {
            val mapped =
                RequireForegroundRule.mapFailureOnForegroundLoss(
                    testError = nonRemappable,
                    currentPackage = "com.heytap.market",
                    testPackage = "androidx.camera.integration.view.test",
                    targetPackage = "androidx.camera.integration.view",
                    launcherPackage = "com.oppo.launcher",
                    isLabEnvironment = true,
                    onForceStopPackage = {},
                )
            assertThat(mapped).isSameInstanceAs(nonRemappable)
        }
    }

    @Test
    fun midTestForegroundMonitor_whenActivityResumesAfterBriefTheft_clearsOccupier() {
        val scheduledRunnables = mutableListOf<Runnable>()
        var activePkg: String? = "com.heytap.market"
        val monitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { _, runnable -> scheduledRunnables.add(runnable) },
                activePackageProvider = { activePkg },
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
            )

        // 1. Activity is paused by a foreign popup -> background check is scheduled and records it.
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(scheduledRunnables).hasSize(1)
        scheduledRunnables.last().run()
        assertThat(monitor.recordedOccupierPackage()).isEqualTo("com.heytap.market")

        // 2. Test Activity regains RESUMED -> recorded occupier is cleared so a subsequent real
        // test failure is not misclassified as ForegroundOccupiedError.
        activePkg = "androidx.camera.integration.view"
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.RESUMED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(monitor.recordedOccupierPackage()).isNull()

        // 3. If a second PAUSED schedules a check, but RESUMED arrives before the delayed check
        // executes, the epoch guard prevents the stale runnable from querying or recording a
        // foreign occupier and from scheduling follow-up probes.
        var providerCalls = 0
        val staleCheckMonitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { _, runnable -> scheduledRunnables.add(runnable) },
                activePackageProvider = {
                    providerCalls++
                    "com.heytap.market"
                },
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
            )
        val countBefore = scheduledRunnables.size
        staleCheckMonitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        val staleRunnable = scheduledRunnables.last()
        staleCheckMonitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.RESUMED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        staleRunnable.run()
        assertThat(providerCalls).isEqualTo(0)
        assertThat(staleCheckMonitor.recordedOccupierPackage()).isNull()
        assertThat(scheduledRunnables).hasSize(countBefore + 1)
    }

    @Test
    fun midTestForegroundMonitor_ignoresInstrumentationInvokerActivityDuringFailureTeardown() {
        val scheduledRunnables = mutableListOf<Runnable>()
        var activePkg: String? = "com.google.android.apps.internal.betterbug"
        val monitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { _, runnable -> scheduledRunnables.add(runnable) },
                activePackageProvider = { activePkg },
                testPackage = "androidx.camera.integration.core.test",
                targetPackage = "androidx.camera.integration.core",
                launcherPackage = "com.google.android.apps.nexuslauncher",
            )

        // Foreign popup steals foreground and is recorded while CameraXActivity is paused.
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.core.CameraXActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(scheduledRunnables).hasSize(1)
        scheduledRunnables.last().run()
        assertThat(monitor.recordedOccupierPackage())
            .isEqualTo("com.google.android.apps.internal.betterbug")

        // ActivityScenario.close() launches InstrumentationActivityInvoker$EmptyActivity during
        // failure teardown before RequireForegroundRule catches the exception; its RESUMED and
        // PAUSED/STOPPED transitions must NOT wipe the recorded occupier or schedule new probes.
        activePkg = "androidx.camera.integration.core"
        monitor.onActivityLifecycleChanged(
            activityClassName =
                "androidx.test.core.app.InstrumentationActivityInvoker\$EmptyActivity",
            stage = Stage.RESUMED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        monitor.onActivityLifecycleChanged(
            activityClassName =
                "androidx.test.core.app.InstrumentationActivityInvoker\$EmptyActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(monitor.recordedOccupierPackage())
            .isEqualTo("com.google.android.apps.internal.betterbug")
        assertThat(scheduledRunnables).hasSize(1)
    }

    @Test
    fun midTestForegroundMonitor_probesColdStartingForeignPopupAcrossBoundedDelays() {
        val scheduledDelays = mutableListOf<Long>()
        val scheduledRunnables = mutableListOf<Runnable>()
        val activePackages =
            ArrayDeque(
                listOf(
                    "androidx.camera.integration.core",
                    "androidx.camera.integration.core",
                    "com.google.android.gms",
                )
            )
        val monitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { delayMs, runnable ->
                    scheduledDelays.add(delayMs)
                    scheduledRunnables.add(runnable)
                },
                activePackageProvider = { activePackages.removeFirstOrNull() },
                testPackage = "androidx.camera.integration.core.test",
                targetPackage = "androidx.camera.integration.core",
                launcherPackage = "com.miui.home",
            )

        // Simulate a slow cold-starting dialog (e.g. GMS NetworkConsentActivity taking ~3s):
        // probes 0 (+200ms) and 1 (+800ms) still see the target app; a subsequent STOPPED does not
        // restart the active probe chain; probe 2 (+2000ms) catches GMS and stops without
        // scheduling probe 3.
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.core.CameraXActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(scheduledDelays).containsExactly(200L)

        scheduledRunnables[0].run()
        assertThat(monitor.recordedOccupierPackage()).isNull()
        assertThat(scheduledDelays).containsExactly(200L, 800L).inOrder()

        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.core.CameraXActivity",
            stage = Stage.STOPPED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(scheduledDelays).containsExactly(200L, 800L).inOrder()

        scheduledRunnables[1].run()
        assertThat(monitor.recordedOccupierPackage()).isNull()
        assertThat(scheduledDelays).containsExactly(200L, 800L, 2000L).inOrder()

        scheduledRunnables[2].run()
        assertThat(monitor.recordedOccupierPackage()).isEqualTo("com.google.android.gms")
        assertThat(scheduledDelays).hasSize(3)
    }

    @Test
    fun midTestForegroundMonitor_closeInvalidatesPendingProbeAndStopsFurtherScheduling() {
        val scheduledRunnables = mutableListOf<Runnable>()
        var providerCalls = 0
        val monitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { _, runnable -> scheduledRunnables.add(runnable) },
                activePackageProvider = {
                    providerCalls++
                    "com.miui.global.packageinstaller"
                },
                testPackage = "androidx.camera.integration.core.test",
                targetPackage = "androidx.camera.integration.core",
                launcherPackage = "com.gogo.launcher",
            )

        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.core.CameraXActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(scheduledRunnables).hasSize(1)
        val pendingRunnable = scheduledRunnables.single()

        monitor.close()

        // Running an already in-flight probe or emitting further lifecycle events after close must
        // neither query/record a new occupier nor schedule further probes.
        pendingRunnable.run()
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.core.CameraXActivity",
            stage = Stage.STOPPED,
            isFinishing = false,
            isChangingConfigurations = false,
        )
        assertThat(providerCalls).isEqualTo(0)
        assertThat(monitor.recordedOccupierPackage()).isNull()
        assertThat(scheduledRunnables).hasSize(1)
    }

    @Test
    fun midTestForegroundMonitor_ignoresFinishingAndConfigurationChangeTransitions() {
        var scheduledCount = 0
        val monitor =
            RequireForegroundRule.MidTestForegroundMonitor(
                scheduleDelayedCheck = { _, _ -> scheduledCount++ },
                activePackageProvider = { "com.heytap.market" },
                testPackage = "androidx.camera.integration.view.test",
                targetPackage = "androidx.camera.integration.view",
                launcherPackage = "com.oppo.launcher",
            )

        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.STOPPED,
            isFinishing = true,
            isChangingConfigurations = false,
        )
        monitor.onActivityLifecycleChanged(
            activityClassName = "androidx.camera.integration.view.MainActivity",
            stage = Stage.PAUSED,
            isFinishing = false,
            isChangingConfigurations = true,
        )

        assertThat(scheduledCount).isEqualTo(0)
        assertThat(monitor.recordedOccupierPackage()).isNull()
    }

    @Test
    fun foregroundTestActivity_awaitDestroyed_timesOutUntilOnDestroyRuns() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).setup()
        val activity = controller.get()

        // Pausing and stopping alone must not release awaitDestroyed().
        controller.pause().stop()
        assertThat(activity.awaitDestroyed(20L)).isFalse()

        // Destroying signals mDestroyedLatch immediately.
        controller.destroy()
        assertThat(activity.awaitDestroyed(0L)).isTrue()
    }

    @Test
    fun foregroundTestActivity_awaitDestroyed_unblocksAsyncWaiterOnDestroy() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).setup()
        val activity = controller.get()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val awaitFuture = executor.submit<Boolean> { activity.awaitDestroyed(5000L) }
            controller.pause().stop().destroy()
            assertThat(awaitFuture.get()).isTrue()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun foregroundTestActivity_awaitDestroyed_throwsInterruptedExceptionWhenInterrupted() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).setup()
        val activity = controller.get()

        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedException::class.java) { activity.awaitDestroyed(5000L) }
        } finally {
            Thread.interrupted()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun foregroundTestActivity_awaitWindowFocus_timesOutUntilFocusAndIgnoresDestroy() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()

        // Losing focus or remaining unfocused must not signal the focus latch.
        activity.onWindowFocusChanged(false)
        assertThat(activity.awaitWindowFocus(20L)).isFalse()

        // Destroying without ever gaining focus must not falsely signal focus.
        controller.destroy()
        assertThat(activity.awaitWindowFocus(20L)).isFalse()

        // Gaining window focus signals both awaitWindowFocus() and viewReadyIdlingResource.
        val focusedController =
            Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val focusedActivity = focusedController.get()
        try {
            assertThat(focusedActivity.viewReadyIdlingResource.isIdleNow).isFalse()
            focusedActivity.onWindowFocusChanged(true)
            assertThat(focusedActivity.awaitWindowFocus(0L)).isTrue()
            assertThat(focusedActivity.viewReadyIdlingResource.isIdleNow).isTrue()
        } finally {
            focusedController.destroy()
        }
    }

    @Test
    fun foregroundTestActivity_awaitWindowFocus_unblocksAsyncWaiterOnFocus() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val awaitFuture = executor.submit<Boolean> { activity.awaitWindowFocus(5000L) }
            activity.onWindowFocusChanged(true)
            assertThat(awaitFuture.get(2, TimeUnit.SECONDS)).isTrue()
        } finally {
            executor.shutdownNow()
            controller.destroy()
        }
    }

    @Test
    fun foregroundTestActivity_awaitWindowFocus_throwsInterruptedExceptionWhenInterrupted() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()

        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedException::class.java) { activity.awaitWindowFocus(5000L) }
        } finally {
            Thread.interrupted()
            controller.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_succeedsOnFirstAttemptWithoutClearingUi() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()
        val events = mutableListOf<String>()
        val observedTimeouts = mutableListOf<Long>()

        try {
            val acquired =
                RequireForegroundRule.acquireForegroundWindowFocus(
                    launchActivity = {
                        events.add("launch")
                        activity
                    },
                    awaitWindowFocus = { _, timeoutMs ->
                        observedTimeouts.add(timeoutMs)
                        events.add("await")
                        true
                    },
                    onForegroundReady = { events.add("ready") },
                    finishAndAwaitDestroyed = { events.add("finish") },
                    clearUiBeforeRetry = { events.add("clearUi") },
                    initialFocusTimeoutMs = 5000L,
                    retryFocusTimeoutMs = 20000L,
                )

            assertThat(acquired).isTrue()
            assertThat(observedTimeouts).containsExactly(5000L)
            assertThat(events).containsExactly("launch", "await", "ready", "finish").inOrder()
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_recoversOnSecondAttemptAfterTransientFocusTimeout() {
        val controller1 = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val controller2 = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activities = listOf(controller1.get(), controller2.get())
        val events = mutableListOf<String>()
        val observedTimeouts = mutableListOf<Long>()
        var launchIndex = 0

        try {
            val acquired =
                RequireForegroundRule.acquireForegroundWindowFocus(
                    launchActivity = {
                        val idx = launchIndex++
                        events.add("launch:${idx + 1}")
                        activities[idx]
                    },
                    awaitWindowFocus = { activity, timeoutMs ->
                        observedTimeouts.add(timeoutMs)
                        val attempt = if (activity === activities[0]) 1 else 2
                        events.add("await:$attempt")
                        attempt == 2
                    },
                    onForegroundReady = { events.add("ready") },
                    finishAndAwaitDestroyed = { activity ->
                        val attempt = if (activity === activities[0]) 1 else 2
                        events.add("finish:$attempt")
                    },
                    clearUiBeforeRetry = { events.add("clearUi") },
                    activePackageProvider = { "com.sec.android.app.launcher" },
                    initialFocusTimeoutMs = 5000L,
                    retryFocusTimeoutMs = 20000L,
                )

            assertThat(acquired).isTrue()
            assertThat(observedTimeouts).containsExactly(5000L, 20000L).inOrder()
            assertThat(events)
                .containsExactly(
                    "launch:1",
                    "await:1",
                    "finish:1",
                    "clearUi",
                    "launch:2",
                    "await:2",
                    "ready",
                    "finish:2",
                )
                .inOrder()
        } finally {
            controller1.destroy()
            controller2.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_failsWithoutMaskingWhenPersistentOverlayBlocksBothAttempts() {
        val controller1 = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val controller2 = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activities = listOf(controller1.get(), controller2.get())
        val events = mutableListOf<String>()
        var launchIndex = 0

        try {
            val acquired =
                RequireForegroundRule.acquireForegroundWindowFocus(
                    launchActivity = {
                        val idx = launchIndex++
                        events.add("launch:${idx + 1}")
                        activities[idx]
                    },
                    awaitWindowFocus = { activity, _ ->
                        val attempt = if (activity === activities[0]) 1 else 2
                        events.add("await:$attempt")
                        false
                    },
                    onForegroundReady = { events.add("ready") },
                    finishAndAwaitDestroyed = { activity ->
                        val attempt = if (activity === activities[0]) 1 else 2
                        events.add("finish:$attempt")
                    },
                    clearUiBeforeRetry = { events.add("clearUi") },
                    activePackageProvider = { "com.example.blocker" },
                    initialFocusTimeoutMs = 5000L,
                    retryFocusTimeoutMs = 20000L,
                )

            assertThat(acquired).isFalse()
            assertThat(events)
                .containsExactly(
                    "launch:1",
                    "await:1",
                    "finish:1",
                    "clearUi",
                    "launch:2",
                    "await:2",
                    "finish:2",
                )
                .inOrder()
        } finally {
            controller1.destroy()
            controller2.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_doesNotRetryAfterLaunchFailure() {
        var launchCount = 0
        var clearUiCount = 0
        var finishCount = 0

        val acquired =
            RequireForegroundRule.acquireForegroundWindowFocus(
                launchActivity = {
                    launchCount++
                    throw RuntimeException("startActivitySync timed out")
                },
                awaitWindowFocus = { _, _ -> true },
                onForegroundReady = {},
                finishAndAwaitDestroyed = { finishCount++ },
                clearUiBeforeRetry = { clearUiCount++ },
            )

        assertThat(acquired).isFalse()
        assertThat(launchCount).isEqualTo(1)
        assertThat(clearUiCount).isEqualTo(0)
        assertThat(finishCount).isEqualTo(0)
    }

    @Test
    fun acquireForegroundWindowFocus_doesNotRetryWhenInterruptedDuringFocusWait() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()
        var launchCount = 0
        var clearUiCount = 0
        var finishCount = 0
        var activePackageQueries = 0
        var interrupted = false

        try {
            val acquired =
                RequireForegroundRule.acquireForegroundWindowFocus(
                    launchActivity = {
                        launchCount++
                        activity
                    },
                    awaitWindowFocus = { _, _ ->
                        interrupted = true
                        false
                    },
                    onForegroundReady = {},
                    finishAndAwaitDestroyed = { finishCount++ },
                    clearUiBeforeRetry = { clearUiCount++ },
                    activePackageProvider = {
                        activePackageQueries++
                        "com.example.blocker"
                    },
                    isInterrupted = { interrupted },
                )

            assertThat(acquired).isFalse()
            assertThat(launchCount).isEqualTo(1)
            assertThat(finishCount).isEqualTo(1)
            assertThat(clearUiCount).isEqualTo(0)
            assertThat(activePackageQueries).isEqualTo(0)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_stopsWhenClearUiBeforeRetryThrowsOrInterrupts() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()

        try {
            // Exception in clearUiBeforeRetry aborts retry cleanly without leaking.
            var launchCount = 0
            var finishCount = 0
            val acquiredOnError =
                RequireForegroundRule.acquireForegroundWindowFocus(
                    launchActivity = {
                        launchCount++
                        activity
                    },
                    awaitWindowFocus = { _, _ -> false },
                    onForegroundReady = {},
                    finishAndAwaitDestroyed = { finishCount++ },
                    clearUiBeforeRetry = { throw IllegalStateException("UiDevice disconnected") },
                )
            assertThat(acquiredOnError).isFalse()
            assertThat(launchCount).isEqualTo(1)
            assertThat(finishCount).isEqualTo(1)

            // InterruptedException in clearUiBeforeRetry restores the interrupt flag and aborts.
            launchCount = 0
            finishCount = 0
            try {
                val acquiredOnInterrupt =
                    RequireForegroundRule.acquireForegroundWindowFocus(
                        launchActivity = {
                            launchCount++
                            activity
                        },
                        awaitWindowFocus = { _, _ -> false },
                        onForegroundReady = {},
                        finishAndAwaitDestroyed = { finishCount++ },
                        clearUiBeforeRetry = { throw InterruptedException("cancelled") },
                    )
                assertThat(acquiredOnInterrupt).isFalse()
                assertThat(launchCount).isEqualTo(1)
                assertThat(finishCount).isEqualTo(1)
                assertThat(Thread.currentThread().isInterrupted).isTrue()
            } finally {
                Thread.interrupted()
            }
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun acquireForegroundWindowFocus_propagatesOnForegroundReadyErrorAfterFinishingActivity() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).create()
        val activity = controller.get()
        var finishCount = 0
        var clearUiCount = 0

        try {
            val thrown =
                assertThrows(IllegalStateException::class.java) {
                    RequireForegroundRule.acquireForegroundWindowFocus(
                        launchActivity = { activity },
                        awaitWindowFocus = { _, _ -> true },
                        onForegroundReady = { throw IllegalStateException("rotation lock failed") },
                        finishAndAwaitDestroyed = { finishCount++ },
                        clearUiBeforeRetry = { clearUiCount++ },
                    )
                }

            assertThat(thrown).hasMessageThat().contains("rotation lock failed")
            assertThat(finishCount).isEqualTo(1)
            assertThat(clearUiCount).isEqualTo(0)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun lockAndSettleNaturalOrientation_fallsBackToUiAutomationOnApi30FailureOrTimeout() {
        // API 30+ happy path: display-scoped lock settles without calling UiAutomation fallback.
        var displayCalls = 0
        var uiAutomationCalls = 0
        var awaitCalls = 0
        assertThat(
                RequireForegroundRule.lockAndSettleNaturalOrientation(
                    lockDisplayScoped = { displayCalls++ },
                    lockUiAutomation = { uiAutomationCalls++ },
                    awaitSettled = {
                        awaitCalls++
                        true
                    },
                )
            )
            .isTrue()
        assertThat(displayCalls).isEqualTo(1)
        assertThat(uiAutomationCalls).isEqualTo(0)
        assertThat(awaitCalls).isEqualTo(1)

        // API 30+ exception path: falls back once and does not re-invoke UiAutomation on timeout.
        uiAutomationCalls = 0
        awaitCalls = 0
        assertThat(
                RequireForegroundRule.lockAndSettleNaturalOrientation(
                    lockDisplayScoped = { throw RuntimeException("shell failed") },
                    lockUiAutomation = { uiAutomationCalls++ },
                    awaitSettled = {
                        awaitCalls++
                        false
                    },
                    isInterrupted = { false },
                )
            )
            .isFalse()
        assertThat(uiAutomationCalls).isEqualTo(1)
        assertThat(awaitCalls).isEqualTo(1)

        // API 30+ silent-ignore path: falls back lazily when display-scoped lock fails to settle.
        displayCalls = 0
        uiAutomationCalls = 0
        awaitCalls = 0
        assertThat(
                RequireForegroundRule.lockAndSettleNaturalOrientation(
                    lockDisplayScoped = { displayCalls++ },
                    lockUiAutomation = { uiAutomationCalls++ },
                    awaitSettled = { ++awaitCalls >= 2 },
                    isInterrupted = { false },
                )
            )
            .isTrue()
        assertThat(displayCalls).isEqualTo(1)
        assertThat(uiAutomationCalls).isEqualTo(1)
        assertThat(awaitCalls).isEqualTo(2)

        // Interrupted caller skips fallback so interruption returns promptly.
        uiAutomationCalls = 0
        awaitCalls = 0
        assertThat(
                RequireForegroundRule.lockAndSettleNaturalOrientation(
                    lockDisplayScoped = {},
                    lockUiAutomation = { uiAutomationCalls++ },
                    awaitSettled = {
                        awaitCalls++
                        false
                    },
                    isInterrupted = { true },
                )
            )
            .isFalse()
        assertThat(uiAutomationCalls).isEqualTo(0)
        assertThat(awaitCalls).isEqualTo(1)

        // Pre-API 30 path: invokes UiAutomation directly without double fallback.
        uiAutomationCalls = 0
        awaitCalls = 0
        assertThat(
                RequireForegroundRule.lockAndSettleNaturalOrientation(
                    lockDisplayScoped = null,
                    lockUiAutomation = { uiAutomationCalls++ },
                    awaitSettled = {
                        awaitCalls++
                        false
                    },
                    isInterrupted = { false },
                )
            )
            .isFalse()
        assertThat(uiAutomationCalls).isEqualTo(1)
        assertThat(awaitCalls).isEqualTo(1)
    }

    @Test
    @Suppress("DEPRECATION")
    fun awaitDefaultDisplayRotation_handlesFastPathTransitionTimeoutAndInterrupt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val defaultDisplay = requireNotNull(displayManager.getDisplay(Display.DEFAULT_DISPLAY))

        // Fast-path: already at ROTATION_0, returns true immediately even on the main thread.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
        assertThat(
                RequireForegroundRule.awaitDefaultDisplayRotation(
                    displayManager = displayManager,
                    expectedRotation = Surface.ROTATION_0,
                    timeoutMs = 50L,
                )
            )
            .isTrue()

        // Guard: when rotation has not settled, blocking the main thread is rejected.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)
        assertThrows(IllegalStateException::class.java) {
            RequireForegroundRule.awaitDefaultDisplayRotation(
                displayManager = displayManager,
                expectedRotation = Surface.ROTATION_0,
                timeoutMs = 50L,
            )
        }

        val executor = Executors.newSingleThreadExecutor()
        try {
            // Timeout path: stays at ROTATION_90 -> returns false cleanly.
            val timeoutFuture =
                executor.submit<Boolean> {
                    RequireForegroundRule.awaitDefaultDisplayRotation(
                        displayManager = displayManager,
                        expectedRotation = Surface.ROTATION_0,
                        timeoutMs = 25L,
                    )
                }
            pumpMainLooperUntilDone(timeoutFuture)
            assertThat(timeoutFuture.get(2, TimeUnit.SECONDS)).isFalse()

            // Pre-interrupted caller thread: returns false and preserves interrupt flag.
            val interruptedPreservedFuture =
                executor.submit<Boolean> {
                    Thread.currentThread().interrupt()
                    try {
                        val settled =
                            RequireForegroundRule.awaitDefaultDisplayRotation(
                                displayManager = displayManager,
                                expectedRotation = Surface.ROTATION_0,
                                timeoutMs = 5000L,
                            )
                        assertThat(settled).isFalse()
                        Thread.currentThread().isInterrupted
                    } finally {
                        Thread.interrupted()
                    }
                }
            pumpMainLooperUntilDone(interruptedPreservedFuture)
            assertThat(interruptedPreservedFuture.get(2, TimeUnit.SECONDS)).isTrue()

            // Event-driven transition path: wait until the worker is blocked in settledLatch.await
            // (after registering DisplayListener) before triggering ROTATION_0. Use a 60s timeout
            // well above the 5s looper-pump window so removing DisplayListener fails by timeout.
            val workerThreadRef = AtomicReference<Thread?>(null)
            val settleFuture =
                executor.submit<Boolean> {
                    workerThreadRef.set(Thread.currentThread())
                    RequireForegroundRule.awaitDefaultDisplayRotation(
                        displayManager = displayManager,
                        expectedRotation = Surface.ROTATION_0,
                        timeoutMs = 60_000L,
                    )
                }
            val awaitBlockedDeadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (
                workerThreadRef.get()?.state != Thread.State.TIMED_WAITING &&
                    System.nanoTime() < awaitBlockedDeadlineNs
            ) {
                Thread.yield()
            }
            assertThat(workerThreadRef.get()?.state).isEqualTo(Thread.State.TIMED_WAITING)
            assertThat(settleFuture.isDone).isFalse()

            shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
            ShadowDisplayManager.changeDisplay(Display.DEFAULT_DISPLAY, "")
            pumpMainLooperUntilDone(settleFuture)
            assertThat(settleFuture.get(2, TimeUnit.SECONDS)).isTrue()
        } finally {
            shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
            executor.shutdownNow()
        }
    }

    @Test
    fun hasVisibleActivity_treatsPausedAsVisibleAndStoppedAsNotVisible() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).setup()
        val activity = controller.get()
        val monitor = FakeActivityLifecycleMonitor()
        try {
            for (visibleStage in
                listOf(Stage.STARTED, Stage.RESUMED, Stage.PAUSED, Stage.RESTARTED)) {
                monitor.setActivityStage(activity, visibleStage)
                assertThat(RequireForegroundRule.hasVisibleActivity(monitor)).isTrue()
            }

            for (nonVisibleStage in
                listOf(Stage.PRE_ON_CREATE, Stage.CREATED, Stage.STOPPED, Stage.DESTROYED)) {
                monitor.setActivityStage(activity, nonVisibleStage)
                assertThat(RequireForegroundRule.hasVisibleActivity(monitor)).isFalse()
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun awaitTargetActivitiesStopped_waitsUntilPausedActivityReachesStopped() {
        val controller = Robolectric.buildActivity(ForegroundTestActivity::class.java).setup()
        val activity = controller.get()
        val monitor = FakeActivityLifecycleMonitor()

        val executor = Executors.newSingleThreadExecutor()
        try {
            // Guard: blocking the main thread is rejected.
            monitor.setActivityStage(activity, Stage.PAUSED)
            assertThrows(IllegalStateException::class.java) {
                RequireForegroundRule.awaitTargetActivitiesStopped(
                    timeoutMs = 50L,
                    monitor = monitor,
                )
            }
            monitor.setActivityStage(activity, Stage.STOPPED)

            // Fast-path when already STOPPED on background thread.
            val fastFuture =
                executor.submit<Boolean> {
                    RequireForegroundRule.awaitTargetActivitiesStopped(
                        timeoutMs = 500L,
                        monitor = monitor,
                    )
                }
            pumpMainLooperUntilDone(fastFuture)
            assertThat(fastFuture.get(2, TimeUnit.SECONDS)).isTrue()
            assertThat(monitor.callbacks).isEmpty()

            // Slow-path when PAUSED during Home transition: blocks until STOPPED arrives.
            val slowCallbackLatch = monitor.resetCallbackAddedLatch()
            monitor.setActivityStage(activity, Stage.PAUSED)
            val awaitFuture =
                executor.submit<Boolean> {
                    RequireForegroundRule.awaitTargetActivitiesStopped(
                        timeoutMs = 5000L,
                        monitor = monitor,
                    )
                }
            assertThat(slowCallbackLatch.await(2, TimeUnit.SECONDS)).isTrue()
            shadowOf(Looper.getMainLooper()).idle()
            assertThat(awaitFuture.isDone).isFalse()

            monitor.dispatchStage(activity, Stage.STOPPED)
            pumpMainLooperUntilDone(awaitFuture)
            assertThat(awaitFuture.get(2, TimeUnit.SECONDS)).isTrue()
            assertThat(monitor.callbacks).isEmpty()

            // Pre-interrupted caller thread: returns false, preserves interrupt, removes callback.
            monitor.setActivityStage(activity, Stage.PAUSED)
            val interruptPreservedFuture =
                executor.submit<Boolean> {
                    Thread.currentThread().interrupt()
                    try {
                        val stopped =
                            RequireForegroundRule.awaitTargetActivitiesStopped(
                                timeoutMs = 5000L,
                                monitor = monitor,
                            )
                        assertThat(stopped).isFalse()
                        Thread.currentThread().isInterrupted
                    } finally {
                        Thread.interrupted()
                    }
                }
            pumpMainLooperUntilDone(interruptPreservedFuture)
            assertThat(interruptPreservedFuture.get(2, TimeUnit.SECONDS)).isTrue()
            assertThat(monitor.callbacks).isEmpty()
        } finally {
            executor.shutdownNow()
            controller.pause().stop().destroy()
        }
    }

    private fun pumpMainLooperUntilDone(future: Future<*>) {
        val deadlineNs = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!future.isDone && System.nanoTime() < deadlineNs) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
    }

    private class FakeActivityLifecycleMonitor : ActivityLifecycleMonitor {
        val callbacks = CopyOnWriteArrayList<ActivityLifecycleCallback>()
        private val callbackAddedLatchRef = AtomicReference(CountDownLatch(1))
        private val stages = mutableMapOf<Activity, Stage>()

        fun resetCallbackAddedLatch(): CountDownLatch =
            CountDownLatch(1).also { callbackAddedLatchRef.set(it) }

        fun setActivityStage(activity: Activity, stage: Stage) {
            stages[activity] = stage
        }

        fun dispatchStage(activity: Activity, stage: Stage) {
            stages[activity] = stage
            for (callback in callbacks) {
                callback.onActivityLifecycleChanged(activity, stage)
            }
        }

        override fun addLifecycleCallback(callback: ActivityLifecycleCallback) {
            callbacks.add(callback)
            callbackAddedLatchRef.get().countDown()
        }

        override fun removeLifecycleCallback(callback: ActivityLifecycleCallback) {
            callbacks.remove(callback)
        }

        override fun getLifecycleStageOf(activity: Activity): Stage =
            stages[activity] ?: Stage.PRE_ON_CREATE

        override fun getActivitiesInStage(stage: Stage): Collection<Activity> =
            stages.filterValues { it == stage }.keys
    }
}
