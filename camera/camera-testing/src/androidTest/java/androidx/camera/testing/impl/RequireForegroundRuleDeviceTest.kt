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

import android.app.AlertDialog
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import androidx.camera.testing.impl.activity.EmptyActivity
import androidx.camera.testing.impl.activity.ForegroundTestActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assume.assumeTrue
import org.junit.AssumptionViolatedException
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/** Instrumented tests for [RequireForegroundRule]. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class RequireForegroundRuleDeviceTest {

    @Test
    fun deferCleanup_executedOnSuccess() {
        val rule = RequireForegroundRule()
        val description =
            Description.createTestDescription(
                RequireForegroundRuleDeviceTest::class.java,
                "deferCleanup_executedOnSuccess",
            )
        var cleanedUp = false

        val successStatement =
            object : Statement() {
                override fun evaluate() {
                    rule.deferCleanup { cleanedUp = true }
                }
            }

        rule.apply(successStatement, description).evaluate()
        assertThat(cleanedUp).isTrue()
    }

    @Test
    fun deferCleanup_executedOnFailure() {
        val rule = RequireForegroundRule()
        val description =
            Description.createTestDescription(
                RequireForegroundRuleDeviceTest::class.java,
                "deferCleanup_executedOnFailure",
            )
        var cleanedUp = false

        val failingStatement =
            object : Statement() {
                override fun evaluate() {
                    rule.deferCleanup { cleanedUp = true }
                    throw AssertionError("Simulated test failure")
                }
            }

        var caught: Throwable? = null
        try {
            rule.apply(failingStatement, description).evaluate()
        } catch (t: Throwable) {
            caught = t
        }

        assertThat(caught).isInstanceOf(AssertionError::class.java)
        assertThat(caught).hasMessageThat().contains("Simulated test failure")
        assertThat(cleanedUp).isTrue()
    }

    @Test
    fun deferCleanup_executedInLifoOrder() {
        val rule = RequireForegroundRule()
        val description =
            Description.createTestDescription(
                RequireForegroundRuleDeviceTest::class.java,
                "deferCleanup_executedInLifoOrder",
            )
        val executionOrder = mutableListOf<Int>()

        val statement =
            object : Statement() {
                override fun evaluate() {
                    rule.deferCleanup { executionOrder.add(1) }
                    rule.deferCleanup { executionOrder.add(2) }
                    rule.deferCleanup { executionOrder.add(3) }
                }
            }

        rule.apply(statement, description).evaluate()
        assertThat(executionOrder).containsExactly(3, 2, 1).inOrder()
    }

    @Test
    fun apply_restoresAndLocksNaturalOrientationBeforeEvaluatingStatement() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val displayManager =
            instrumentation.targetContext.getSystemService(Context.DISPLAY_SERVICE)
                as DisplayManager
        val rule = RequireForegroundRule()
        val description =
            Description.createTestDescription(
                RequireForegroundRuleDeviceTest::class.java,
                "apply_restoresAndLocksNaturalOrientationBeforeEvaluatingStatement",
            )
        var preTestRotation: Int? = null
        var rotationDuringTest: Int? = null

        try {
            RequireForegroundRule.clearDeviceUI(instrumentation)
            ActivityScenario.launch(EmptyActivity::class.java).use {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    device.setOrientationLeft(Display.DEFAULT_DISPLAY)
                } else {
                    device.setOrientationLeft()
                }
                RequireForegroundRule.awaitDefaultDisplayRotation(
                    displayManager = displayManager,
                    expectedRotation = Surface.ROTATION_90,
                    timeoutMs = 5000L,
                )
                preTestRotation = RequireForegroundRule.getDefaultDisplayRotation(displayManager)
            }
            assumeTrue(
                "Device display does not rotate away from ROTATION_0 under setOrientationLeft",
                preTestRotation != null && preTestRotation != Surface.ROTATION_0,
            )

            val statement =
                object : Statement() {
                    override fun evaluate() {
                        // Launch an unspecified-orientation Activity so portrait-locked Home
                        // launchers cannot mask an unlocked or non-natural user_rotation state.
                        ActivityScenario.launch(EmptyActivity::class.java).use {
                            instrumentation.waitForIdleSync()
                            rotationDuringTest =
                                RequireForegroundRule.getDefaultDisplayRotation(displayManager)
                        }
                    }
                }
            rule.apply(statement, description).evaluate()
        } finally {
            RequireForegroundRule.unfreezeRotation(device)
        }

        assertThat(rotationDuringTest).isEqualTo(Surface.ROTATION_0)
    }

    @Test
    fun apply_recoversWhenFirstForegroundLaunchBlockedByTransientOverlay() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val lifecycleMonitor = ActivityLifecycleMonitorRegistry.getInstance()
        val foregroundLaunchCount = AtomicInteger(0)
        val blockingDialogRef = AtomicReference<AlertDialog?>(null)
        val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
            if (activity !is ForegroundTestActivity) {
                return@ActivityLifecycleCallback
            }
            if (stage == Stage.CREATED && foregroundLaunchCount.incrementAndGet() == 1) {
                // Show a focusable dialog before the activity window attaches to simulate a
                // transient first-launch overlay stealing focus from ForegroundTestActivity.
                val dialog =
                    AlertDialog.Builder(activity)
                        .setMessage("Simulated transient focus-stealing overlay")
                        .create()
                dialog.show()
                blockingDialogRef.set(dialog)
            } else if (stage == Stage.DESTROYED) {
                blockingDialogRef.getAndSet(null)?.let { dialog ->
                    if (dialog.isShowing) {
                        dialog.dismiss()
                    }
                }
            }
        }

        val rule = RequireForegroundRule()
        val description =
            Description.createTestDescription(
                RequireForegroundRuleDeviceTest::class.java,
                "apply_recoversWhenFirstForegroundLaunchBlockedByTransientOverlay",
            )
        var statementExecuted = false
        val statement =
            object : Statement() {
                override fun evaluate() {
                    statementExecuted = true
                }
            }

        lifecycleMonitor.addLifecycleCallback(lifecycleCallback)
        try {
            rule.apply(statement, description).evaluate()
        } catch (e: AssumptionViolatedException) {
            throw AssertionError(
                "Expected RequireForegroundRule to recover from transient overlay on retry",
                e,
            )
        } finally {
            lifecycleMonitor.removeLifecycleCallback(lifecycleCallback)
            blockingDialogRef.getAndSet(null)?.let { dialog ->
                instrumentation.runOnMainSync {
                    if (dialog.isShowing) {
                        dialog.dismiss()
                    }
                }
            }
        }

        assertThat(statementExecuted).isTrue()
        assertThat(foregroundLaunchCount.get()).isEqualTo(2)
    }
}
