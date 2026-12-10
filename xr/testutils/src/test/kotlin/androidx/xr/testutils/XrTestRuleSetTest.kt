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

package androidx.xr.testutils

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.manifest.FEATURE_XR_API_SPATIAL
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.rules.Timeout
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.junit.runners.model.TestTimedOutException
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowBuild

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@LooperMode(LooperMode.Mode.INSTRUMENTATION_TEST)
class XrTestRuleSetTest {

    private class TestActivity : ComponentActivity()

    private class FakeActivityRule(
        private val activity: TestActivity,
        private val onLaunch: () -> Unit = {},
        private val onTeardown: () -> Unit = {},
    ) : TestRule {
        var launchCount: Int = 0
            private set

        var teardownCount: Int = 0
            private set

        override fun apply(base: Statement, description: Description): Statement =
            object : Statement() {
                override fun evaluate() {
                    launchCount++
                    onLaunch()
                    try {
                        base.evaluate()
                    } finally {
                        teardownCount++
                        onTeardown()
                    }
                }
            }

        fun getActivity(): TestActivity = activity
    }

    private class FakeDeviceState {
        var toastWindowMode: String = "allow"
        var toastSuppressionCount: Int = 0
        var headPoseResetCount: Int = 0
    }

    private val createdOutputDirs = mutableListOf<File>()

    @Before
    fun setUp() {
        ShadowBuild.setModel("Moohan")
        setXrSystemFeature(true)
    }

    @After
    fun tearDown() {
        setXrSystemFeature(false)
        createdOutputDirs.forEach { it.deleteRecursively() }
        createdOutputDirs.clear()
    }

    private fun setXrSystemFeature(enabled: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context.packageManager).setSystemFeature(FEATURE_XR_API_SPATIAL, enabled)
    }

    private fun checkTestPermission(): Int =
        ApplicationProvider.getApplicationContext<Context>().checkSelfPermission(TEST_PERMISSION)

    @Suppress("DEPRECATION")
    private fun createFakeSessionRule(
        onLaunch: () -> Unit = {},
        onTeardown: () -> Unit = {},
    ): Triple<XrSessionRule<FakeActivityRule, TestActivity>, FakeActivityRule, Session> {
        val (activity, session) =
            runBlocking(Dispatchers.Main.immediate) {
                val builtActivity =
                    Robolectric.buildActivity(TestActivity::class.java).setup().get()
                val builtSession =
                    Session(
                        activity = builtActivity,
                        stateExtenders = emptyList(),
                        sessionConnectors = emptyList(),
                        runtimes = emptyList(),
                    )
                builtActivity to builtSession
            }
        val activityRule = FakeActivityRule(activity, onLaunch, onTeardown)
        val sessionRule =
            XrSessionRule(
                activityRule = activityRule,
                sessionFactory = { SessionCreateSuccess(session) },
                activityProvider = { it.getActivity() },
            )
        return Triple(sessionRule, activityRule, session)
    }

    private fun createScreenshotRule(deviceState: FakeDeviceState): XrScreenshotTestRule =
        XrScreenshotTestRule(
                moduleDirectory = "xr/testutils",
                updateGoldens = false,
                shellCommandExecutor = { command ->
                    when {
                        command.startsWith("cmd appops get ") ->
                            "TOAST_WINDOW: ${deviceState.toastWindowMode}"
                        command.endsWith(" ignore") -> {
                            deviceState.toastWindowMode = "ignore"
                            deviceState.toastSuppressionCount++
                            ""
                        }
                        command.endsWith(" allow") -> {
                            deviceState.toastWindowMode = "allow"
                            ""
                        }
                        else -> ""
                    }
                },
            )
            .also { createdOutputDirs.add(it.deviceOutputDirectory) }

    private fun createHeadTrackingRule(
        deviceState: FakeDeviceState,
        enabled: Boolean = true,
    ): FakeHeadTrackingRule =
        FakeHeadTrackingRule(
            settleDelayMs = 0L,
            shellExecutor = { command ->
                when {
                    command == "getprop $PROP_FAKE_HEAD_TRACKING" ->
                        if (enabled) "true" else "false"
                    command.startsWith("setprop $PROP_FAKE_HET_POSITION ") -> {
                        deviceState.headPoseResetCount++
                        ""
                    }
                    else -> ""
                }
            },
            sleeper = {},
        )

    private fun XrTestRuleSet<*, *>.evaluateRule(
        testName: String = "sampleTest",
        body: () -> Unit,
    ) {
        val description = Description.createTestDescription(XrTestRuleSetTest::class.java, testName)
        apply(
                object : Statement() {
                    override fun evaluate() = body()
                },
                description,
            )
            .evaluate()
    }

    @Test
    fun defaults_exposeConfiguredRulesAndDelegateSessionScope() {
        val (sessionRule, activityRule, expectedSession) = createFakeSessionRule()
        val ruleSet = XrTestRuleSet(sessionRule = sessionRule)

        assertSame(sessionRule, ruleSet.sessionRule)
        assertNull(ruleSet.fakeHeadTrackingRule)
        assertNull(ruleSet.permissionRule)
        assertNull(ruleSet.screenshotRule)
        assertNotNull(ruleSet.timeoutRule)
        assertEquals(60L, XrTestRuleSet.DEFAULT_TIMEOUT_SECONDS)
        assertFailsWith<IllegalStateException> { ruleSet.activity }
        assertFailsWith<IllegalStateException> { ruleSet.session }

        ruleSet.evaluateRule {
            assertSame(activityRule.getActivity(), ruleSet.activity)
            assertSame(expectedSession, ruleSet.session)
        }

        assertFailsWith<IllegalStateException> { ruleSet.activity }
        assertFailsWith<IllegalStateException> { ruleSet.session }
    }

    @Test
    fun apply_preparesEnvironmentBeforeActivityLaunchesAndCleansUpAfterTeardown() {
        val deviceState = FakeDeviceState()
        var toastModeAtLaunch: String? = null
        var headPoseResetsAtLaunch: Int? = null
        var permissionAtLaunch: Int? = null
        var toastModeAtTeardown: String? = null
        var headPoseResetsAtTeardown: Int? = null

        val (sessionRule, activityRule, expectedSession) =
            createFakeSessionRule(
                onLaunch = {
                    toastModeAtLaunch = deviceState.toastWindowMode
                    headPoseResetsAtLaunch = deviceState.headPoseResetCount
                    permissionAtLaunch = checkTestPermission()
                },
                onTeardown = {
                    toastModeAtTeardown = deviceState.toastWindowMode
                    headPoseResetsAtTeardown = deviceState.headPoseResetCount
                },
            )
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())

        ruleSet.evaluateRule { assertSame(expectedSession, ruleSet.session) }

        // Preconditions must already be established before the activity launches.
        assertEquals("ignore", toastModeAtLaunch)
        assertEquals(1, headPoseResetsAtLaunch)
        assertEquals(PackageManager.PERMISSION_GRANTED, permissionAtLaunch)

        // Outer rules must stay active until the activity finishes tearing down.
        assertEquals("ignore", toastModeAtTeardown)
        assertEquals(1, headPoseResetsAtTeardown)

        // All outer cleanup must complete once the rule set unwinds.
        assertEquals(1, activityRule.launchCount)
        assertEquals(1, activityRule.teardownCount)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { ruleSet.session }
    }

    @Test
    fun apply_whenOptionalRulesNull_skipsOptionalRulesAndRunsOnCallingThread() {
        val callingThread = Thread.currentThread()
        var bodyThread: Thread? = null
        val (sessionRule, activityRule, expectedSession) = createFakeSessionRule()
        val ruleSet = XrTestRuleSet(sessionRule = sessionRule, timeoutRule = null)

        ruleSet.evaluateRule {
            bodyThread = Thread.currentThread()
            assertSame(expectedSession, ruleSet.session)
        }

        assertEquals(1, activityRule.launchCount)
        assertEquals(1, activityRule.teardownCount)
        assertSame(callingThread, bodyThread)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_withSubsetOfOptionalRules_appliesOnlyConfiguredRules() {
        val deviceState = FakeDeviceState()
        var toastModeAtLaunch: String? = null
        val (sessionRule, activityRule, _) =
            createFakeSessionRule(onLaunch = { toastModeAtLaunch = deviceState.toastWindowMode })
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        ruleSet.evaluateRule {}

        assertEquals("ignore", toastModeAtLaunch)
        assertEquals("allow", deviceState.toastWindowMode)
        assertEquals(1, deviceState.toastSuppressionCount)
        assertEquals(0, deviceState.headPoseResetCount)
        assertEquals(1, activityRule.launchCount)
        assertEquals(1, activityRule.teardownCount)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_defaultTimeoutRule_runsBodyOnTimeoutThreadWhileSessionRunsOnCallerThread() {
        val callingThread = Thread.currentThread()
        var launchThread: Thread? = null
        var teardownThread: Thread? = null
        var bodyThread: Thread? = null

        val (sessionRule, _, _) =
            createFakeSessionRule(
                onLaunch = { launchThread = Thread.currentThread() },
                onTeardown = { teardownThread = Thread.currentThread() },
            )
        val ruleSet = XrTestRuleSet(sessionRule = sessionRule)

        ruleSet.evaluateRule { bodyThread = Thread.currentThread() }

        assertSame(callingThread, launchThread)
        assertSame(callingThread, teardownThread)
        assertNotSame(callingThread, bodyThread)
    }

    @Test
    fun apply_whenTestTimesOut_runsOuterCleanupAndClearsSession() {
        val deviceState = FakeDeviceState()
        var toastModeAtTeardown: String? = null
        var headPoseResetsAtTeardown: Int? = null
        val (sessionRule, activityRule, _) =
            createFakeSessionRule(
                onTeardown = {
                    toastModeAtTeardown = deviceState.toastWindowMode
                    headPoseResetsAtTeardown = deviceState.headPoseResetCount
                }
            )
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = Timeout.millis(100L),
            )
        val blockLatch = CountDownLatch(1)

        assertFailsWith<TestTimedOutException> { ruleSet.evaluateRule { blockLatch.await() } }

        assertEquals(1, activityRule.launchCount)
        assertEquals(1, activityRule.teardownCount)
        assertEquals("ignore", toastModeAtTeardown)
        assertEquals(1, headPoseResetsAtTeardown)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { ruleSet.session }
    }

    @Test
    fun apply_whenTestBodyThrows_rethrowsFailureAndRunsOuterCleanup() {
        val deviceState = FakeDeviceState()
        val (sessionRule, activityRule, _) = createFakeSessionRule()
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        val thrown =
            assertFailsWith<AssertionError> {
                ruleSet.evaluateRule { throw AssertionError("test failure") }
            }

        assertEquals("test failure", thrown.message)
        assertEquals(1, activityRule.teardownCount)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { ruleSet.session }
    }

    @Test
    fun apply_onNonXrDevice_skipsBeforeRunningWrappedRules() {
        setXrSystemFeature(false)
        val deviceState = FakeDeviceState()
        val (sessionRule, activityRule, _) = createFakeSessionRule()
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        assertFailsWith<AssumptionViolatedException> { ruleSet.evaluateRule {} }

        assertEquals(0, deviceState.toastSuppressionCount)
        assertEquals(0, deviceState.headPoseResetCount)
        assertEquals(0, activityRule.launchCount)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_onNonXrDeviceWithoutScreenshotRule_skipsBeforeHeadTrackingOrPermissions() {
        setXrSystemFeature(false)
        val deviceState = FakeDeviceState()
        val (sessionRule, activityRule, _) = createFakeSessionRule()
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = null,
                timeoutRule = null,
            )

        assertFailsWith<AssumptionViolatedException> { ruleSet.evaluateRule {} }

        assertEquals(0, deviceState.headPoseResetCount)
        assertEquals(0, activityRule.launchCount)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_whenFakeHeadTrackingDisabled_failsBeforeActivityLaunchAndRestoresToasts() {
        val deviceState = FakeDeviceState()
        val (sessionRule, activityRule, _) = createFakeSessionRule()
        val ruleSet =
            XrTestRuleSet(
                sessionRule = sessionRule,
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        assertFailsWith<IllegalStateException> { ruleSet.evaluateRule {} }

        assertEquals(1, deviceState.toastSuppressionCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertEquals(0, activityRule.launchCount)
    }

    private companion object {
        const val TEST_PERMISSION = Manifest.permission.CAMERA
    }
}
