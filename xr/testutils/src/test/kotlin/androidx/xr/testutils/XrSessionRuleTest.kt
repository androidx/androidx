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
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateSuccess
import androidx.xr.runtime.manifest.FEATURE_XR_API_SPATIAL
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
class XrSessionRuleTest {

    private class CustomTestActivity : ComponentActivity()

    private class TrackingActivityRule(
        private val activity: CustomTestActivity,
        private val onLaunch: () -> Unit = {},
        private val onTeardown: () -> Unit = {},
    ) : TestRule {
        var applied: Boolean = false
            private set

        var launchCount: Int = 0
            private set

        var teardownCount: Int = 0
            private set

        override fun apply(base: Statement, description: Description): Statement {
            applied = true
            return object : Statement() {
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
        }

        fun getActivity(): CustomTestActivity = activity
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
        setXrSystemFeature(false)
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
    private fun createActivityAndSession(): Pair<CustomTestActivity, Session> =
        runBlocking(Dispatchers.Main.immediate) {
            val builtActivity =
                Robolectric.buildActivity(CustomTestActivity::class.java).setup().get()
            val builtSession =
                Session(
                    activity = builtActivity,
                    stateExtenders = emptyList(),
                    sessionConnectors = emptyList(),
                    runtimes = emptyList(),
                )
            builtActivity to builtSession
        }

    private fun createFakeRule(
        onLaunch: () -> Unit = {},
        onTeardown: () -> Unit = {},
        fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
        permissionRule: GrantPermissionRule? = null,
        screenshotRule: XrScreenshotTestRule? = null,
        timeoutRule: Timeout? = Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS),
    ): Triple<
        XrSessionRule<TrackingActivityRule, CustomTestActivity>,
        TrackingActivityRule,
        Session,
    > {
        val (activity, session) = createActivityAndSession()
        val trackingRule = TrackingActivityRule(activity, onLaunch, onTeardown)
        val rule =
            XrSessionRule(
                activityRule = trackingRule,
                sessionFactory = { SessionCreateSuccess(session) },
                activityProvider = { it.getActivity() },
                fakeHeadTrackingRule = fakeHeadTrackingRule,
                permissionRule = permissionRule,
                screenshotRule = screenshotRule,
                timeoutRule = timeoutRule,
            )
        return Triple(rule, trackingRule, session)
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

    private fun XrSessionRule<*, *>.evaluateRule(
        testName: String = "testBody",
        body: () -> Unit,
    ) {
        val description = Description.createTestDescription(XrSessionRuleTest::class.java, testName)
        apply(
                object : Statement() {
                    override fun evaluate() = body()
                },
                description,
            )
            .evaluate()
    }

    @Test
    fun factories_constructConfiguredRule() {
        val deviceState = FakeDeviceState()
        val headTrackingRule = createHeadTrackingRule(deviceState)
        val permissionRule = GrantPermissionRule.grant(TEST_PERMISSION)
        val screenshotRule = createScreenshotRule(deviceState)
        val customTimeout = Timeout.seconds(120)

        val defaultRule: XrSessionRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
            createXrSessionRule()
        assertNull(defaultRule.fakeHeadTrackingRule)
        assertNull(defaultRule.permissionRule)
        assertNull(defaultRule.screenshotRule)
        assertNotNull(defaultRule.timeoutRule)
        assertEquals(60L, XrSessionRule.DEFAULT_TIMEOUT_SECONDS)

        val configuredDefaultRule =
            createXrSessionRule(
                fakeHeadTrackingRule = headTrackingRule,
                permissionRule = permissionRule,
                screenshotRule = screenshotRule,
                timeoutRule = customTimeout,
            )
        assertSame(headTrackingRule, configuredDefaultRule.fakeHeadTrackingRule)
        assertSame(permissionRule, configuredDefaultRule.permissionRule)
        assertSame(screenshotRule, configuredDefaultRule.screenshotRule)
        assertSame(customTimeout, configuredDefaultRule.timeoutRule)

        val defaultReifiedRule:
            XrSessionRule<ActivityScenarioRule<CustomTestActivity>, CustomTestActivity> =
            createAndroidXrSessionRule<CustomTestActivity>()
        assertNull(defaultReifiedRule.fakeHeadTrackingRule)
        assertNull(defaultReifiedRule.permissionRule)
        assertNull(defaultReifiedRule.screenshotRule)
        assertNotNull(defaultReifiedRule.timeoutRule)

        val reifiedRule:
            XrSessionRule<ActivityScenarioRule<CustomTestActivity>, CustomTestActivity> =
            createAndroidXrSessionRule<CustomTestActivity>(
                fakeHeadTrackingRule = headTrackingRule,
                permissionRule = permissionRule,
                screenshotRule = screenshotRule,
                timeoutRule = null,
            )
        assertSame(headTrackingRule, reifiedRule.fakeHeadTrackingRule)
        assertSame(permissionRule, reifiedRule.permissionRule)
        assertSame(screenshotRule, reifiedRule.screenshotRule)
        assertNull(reifiedRule.timeoutRule)

        val defaultClassRule:
            XrSessionRule<ActivityScenarioRule<CustomTestActivity>, CustomTestActivity> =
            createAndroidXrSessionRule(CustomTestActivity::class.java)
        assertNull(defaultClassRule.fakeHeadTrackingRule)
        assertNull(defaultClassRule.permissionRule)
        assertNull(defaultClassRule.screenshotRule)
        assertNotNull(defaultClassRule.timeoutRule)

        val classRule: XrSessionRule<ActivityScenarioRule<CustomTestActivity>, CustomTestActivity> =
            createAndroidXrSessionRule(
                activityClass = CustomTestActivity::class.java,
                timeoutRule = customTimeout,
            )
        assertSame(customTimeout, classRule.timeoutRule)

        val scenarioRule = ActivityScenarioRule(CustomTestActivity::class.java)
        val defaultWrappedRule = createAndroidXrSessionRule(scenarioRule)
        assertSame(scenarioRule, defaultWrappedRule.activityRule)
        assertNull(defaultWrappedRule.fakeHeadTrackingRule)
        assertNull(defaultWrappedRule.permissionRule)
        assertNull(defaultWrappedRule.screenshotRule)
        assertNotNull(defaultWrappedRule.timeoutRule)

        val wrappedRule =
            createAndroidXrSessionRule(
                activityRule = scenarioRule,
                fakeHeadTrackingRule = headTrackingRule,
                permissionRule = permissionRule,
                screenshotRule = screenshotRule,
                timeoutRule = customTimeout,
            )
        assertSame(scenarioRule, wrappedRule.activityRule)
        assertSame(headTrackingRule, wrappedRule.fakeHeadTrackingRule)
        assertSame(permissionRule, wrappedRule.permissionRule)
        assertSame(screenshotRule, wrappedRule.screenshotRule)
        assertSame(customTimeout, wrappedRule.timeoutRule)

        val (activity, _) = createActivityAndSession()
        val trackingRule = TrackingActivityRule(activity)
        val publicConstructorRule = XrSessionRule(trackingRule) { it.getActivity() }
        assertSame(trackingRule, publicConstructorRule.activityRule)
        assertNull(publicConstructorRule.fakeHeadTrackingRule)
        assertNull(publicConstructorRule.permissionRule)
        assertNull(publicConstructorRule.screenshotRule)
        assertNotNull(publicConstructorRule.timeoutRule)
    }

    @Test
    fun apply_skipsWhenXrFeatureMissingBeforeApplyingWrappedRules() {
        setXrSystemFeature(false)
        val deviceState = FakeDeviceState()
        val (rule, trackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )
        val bodyExecuted = AtomicBoolean(false)

        assertFailsWith<AssumptionViolatedException> {
            rule.evaluateRule("skipNonXrTest") { bodyExecuted.set(true) }
        }

        assertEquals(0, deviceState.toastSuppressionCount)
        assertEquals(0, deviceState.headPoseResetCount)
        assertFalse(trackingRule.applied)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
        assertFalse(bodyExecuted.get())
    }

    @Test
    fun apply_onNonXrDeviceWithoutScreenshotRule_skipsBeforeHeadTrackingOrPermissions() {
        setXrSystemFeature(false)
        val deviceState = FakeDeviceState()
        val (rule, trackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = null,
                timeoutRule = null,
            )

        assertFailsWith<AssumptionViolatedException> { rule.evaluateRule {} }

        assertEquals(0, deviceState.headPoseResetCount)
        assertEquals(0, trackingRule.launchCount)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_preparesEnvironmentBeforeActivityLaunchesAndCleansUpAfterTeardown() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        var toastModeAtLaunch: String? = null
        var headPoseResetsAtLaunch: Int? = null
        var permissionAtLaunch: Int? = null
        var toastModeAtTeardown: String? = null
        var headPoseResetsAtTeardown: Int? = null

        val (rule, trackingRule, expectedSession) =
            createFakeRule(
                onLaunch = {
                    toastModeAtLaunch = deviceState.toastWindowMode
                    headPoseResetsAtLaunch = deviceState.headPoseResetCount
                    permissionAtLaunch = checkTestPermission()
                },
                onTeardown = {
                    toastModeAtTeardown = deviceState.toastWindowMode
                    headPoseResetsAtTeardown = deviceState.headPoseResetCount
                },
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())

        rule.evaluateRule { assertSame(expectedSession, rule.session) }

        // Preconditions must already be established before the activity launches.
        assertEquals("ignore", toastModeAtLaunch)
        assertEquals(1, headPoseResetsAtLaunch)
        assertEquals(PackageManager.PERMISSION_GRANTED, permissionAtLaunch)

        // Outer rules must stay active until the activity finishes tearing down.
        assertEquals("ignore", toastModeAtTeardown)
        assertEquals(1, headPoseResetsAtTeardown)

        // All outer cleanup must complete once the rule unwinds.
        assertEquals(1, trackingRule.launchCount)
        assertEquals(1, trackingRule.teardownCount)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { rule.session }
    }

    @Test
    fun apply_whenOptionalRulesNull_skipsOptionalRulesAndRunsOnCallingThread() {
        setXrSystemFeature(true)
        val callingThread = Thread.currentThread()
        var bodyThread: Thread? = null
        val (rule, trackingRule, expectedSession) = createFakeRule(timeoutRule = null)

        rule.evaluateRule {
            bodyThread = Thread.currentThread()
            assertSame(expectedSession, rule.session)
        }

        assertEquals(1, trackingRule.launchCount)
        assertEquals(1, trackingRule.teardownCount)
        assertSame(callingThread, bodyThread)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_withSubsetOfOptionalRules_appliesOnlyConfiguredRules() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        var toastModeAtLaunch: String? = null
        val (rule, trackingRule, _) =
            createFakeRule(
                onLaunch = { toastModeAtLaunch = deviceState.toastWindowMode },
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        rule.evaluateRule {}

        assertEquals("ignore", toastModeAtLaunch)
        assertEquals("allow", deviceState.toastWindowMode)
        assertEquals(1, deviceState.toastSuppressionCount)
        assertEquals(0, deviceState.headPoseResetCount)
        assertEquals(1, trackingRule.launchCount)
        assertEquals(1, trackingRule.teardownCount)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())
    }

    @Test
    fun apply_defaultTimeoutRule_runsBodyOnTimeoutThreadWhileActivityRunsOnCallerThread() {
        setXrSystemFeature(true)
        val callingThread = Thread.currentThread()
        var launchThread: Thread? = null
        var teardownThread: Thread? = null
        var bodyThread: Thread? = null

        val (expectedActivity, expectedSession) = createActivityAndSession()
        val trackingRule =
            TrackingActivityRule(
                activity = expectedActivity,
                onLaunch = { launchThread = Thread.currentThread() },
                onTeardown = { teardownThread = Thread.currentThread() },
            )
        // Omit timeoutRule so this exercises XrSessionRule's own production default.
        val rule =
            XrSessionRule(
                activityRule = trackingRule,
                sessionFactory = { SessionCreateSuccess(expectedSession) },
                activityProvider = { it.getActivity() },
            )

        rule.evaluateRule {
            bodyThread = Thread.currentThread()
            assertSame(expectedActivity, rule.activity)
            assertSame(expectedSession, rule.session)
            val result = rule.onMainThread {
                assertSame(Looper.getMainLooper(), Looper.myLooper())
                assertSame(expectedActivity, activity)
                assertSame(expectedSession, session)
                "ok"
            }
            assertEquals("ok", result)
        }

        assertSame(callingThread, launchThread)
        assertSame(callingThread, teardownThread)
        assertNotSame(callingThread, bodyThread)
        assertFailsWith<IllegalStateException> { rule.activity }
        assertFailsWith<IllegalStateException> { rule.session }
    }

    @Test
    fun apply_whenTestTimesOut_runsOuterCleanupAndClearsSession() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        var toastModeAtTeardown: String? = null
        var headPoseResetsAtTeardown: Int? = null
        val (rule, trackingRule, _) =
            createFakeRule(
                onTeardown = {
                    toastModeAtTeardown = deviceState.toastWindowMode
                    headPoseResetsAtTeardown = deviceState.headPoseResetCount
                },
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = Timeout.millis(100L),
            )
        val blockLatch = CountDownLatch(1)

        assertFailsWith<TestTimedOutException> { rule.evaluateRule { blockLatch.await() } }

        assertEquals(1, trackingRule.launchCount)
        assertEquals(1, trackingRule.teardownCount)
        assertEquals("ignore", toastModeAtTeardown)
        assertEquals(1, headPoseResetsAtTeardown)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { rule.session }
    }

    @Test
    fun apply_whenFakeHeadTrackingDisabled_failsBeforeActivityLaunchAndRestoresToasts() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        val (rule, trackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        assertFailsWith<IllegalStateException> { rule.evaluateRule {} }

        assertEquals(1, deviceState.toastSuppressionCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertEquals(0, trackingRule.launchCount)
    }

    @Test
    fun accessorsOutsideRunningTest_throwIllegalStateException() {
        setXrSystemFeature(true)
        val (rule, trackingRule, expectedSession) = createFakeRule(timeoutRule = null)

        assertEquals(
            "XrSessionRule.activity is only available while a test is running.",
            assertFailsWith<IllegalStateException> { rule.activity }.message,
        )
        assertEquals(
            "XrSessionRule.session is only available while a test is running.",
            assertFailsWith<IllegalStateException> { rule.session }.message,
        )
        assertEquals(
            "XrSessionRule.onMainThread is only available while a test is running.",
            assertFailsWith<IllegalStateException> { rule.onMainThread {} }.message,
        )
        assertFailsWith<IllegalStateException> { rule.captureToBitmap() }

        rule.evaluateRule {
            assertSame(trackingRule.getActivity(), rule.activity)
            assertSame(expectedSession, rule.session)
        }

        // After evaluation finishes, all active-test guards throw again.
        assertFailsWith<IllegalStateException> { rule.activity }
        assertFailsWith<IllegalStateException> { rule.session }
        assertFailsWith<IllegalStateException> { rule.onMainThread {} }
        assertFailsWith<IllegalStateException> { rule.captureToBitmap() }
    }

    @Test
    fun mainThreadCalls_throwIllegalStateException() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        val (guardedRule, guardedTrackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState, enabled = false),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )
        val description =
            Description.createTestDescription(XrSessionRuleTest::class.java, "mainThreadTest")

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            assertFailsWith<IllegalStateException> {
                guardedRule
                    .apply(
                        object : Statement() {
                            override fun evaluate() {}
                        },
                        description,
                    )
                    .evaluate()
            }
        }

        assertEquals(0, deviceState.toastSuppressionCount)
        assertEquals(0, deviceState.headPoseResetCount)
        assertFalse(guardedTrackingRule.applied)
        assertEquals(PackageManager.PERMISSION_DENIED, checkTestPermission())

        val (rule, _, _) = createFakeRule(timeoutRule = null)
        rule.evaluateRule {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                assertFailsWith<IllegalStateException> { rule.onMainThread {} }
                assertFailsWith<IllegalStateException> { rule.captureToBitmap() }
                assertFailsWith<IllegalArgumentException> { rule.captureToBitmap(padding = -1) }
            }
        }
    }

    @Test
    fun apply_whenNestedWhileRunning_throwsBeforeApplyingWrappedRules() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        val (rule, trackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                permissionRule = GrantPermissionRule.grant(TEST_PERMISSION),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        rule.evaluateRule("outerTest") {
            assertEquals(1, deviceState.toastSuppressionCount)
            assertEquals(1, deviceState.headPoseResetCount)
            assertEquals(1, trackingRule.launchCount)

            assertFailsWith<IllegalStateException> { rule.evaluateRule("nestedTest") {} }

            assertEquals(1, deviceState.toastSuppressionCount)
            assertEquals(1, deviceState.headPoseResetCount)
            assertEquals(1, trackingRule.launchCount)
        }

        assertEquals(1, trackingRule.teardownCount)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { rule.session }
    }

    @Test
    fun captureToBitmap_rejectsNegativePaddingOffMainThread() {
        val rule = createXrSessionRule()
        assertFailsWith<IllegalArgumentException> { rule.captureToBitmap(padding = -1) }
    }

    @Test
    fun onMainThread_providesScopeReceiverOnMainLooper() {
        setXrSystemFeature(true)
        val (rule, trackingRule, expectedSession) = createFakeRule(timeoutRule = null)

        rule.evaluateRule {
            val returned = rule.onMainThread {
                assertSame(Looper.getMainLooper(), Looper.myLooper())
                assertSame(trackingRule.getActivity(), activity)
                assertSame(expectedSession, session)
                "done"
            }
            assertEquals("done", returned)
        }
    }

    @Test
    fun apply_whenTestBodyThrows_rethrowsAndRunsOuterCleanup() {
        setXrSystemFeature(true)
        val deviceState = FakeDeviceState()
        val (rule, trackingRule, _) =
            createFakeRule(
                fakeHeadTrackingRule = createHeadTrackingRule(deviceState),
                screenshotRule = createScreenshotRule(deviceState),
                timeoutRule = null,
            )

        val thrown =
            assertFailsWith<AssertionError> {
                rule.evaluateRule { throw AssertionError("primary body failure") }
            }

        assertEquals("primary body failure", thrown.message)
        assertEquals(1, trackingRule.teardownCount)
        assertEquals(2, deviceState.headPoseResetCount)
        assertEquals("allow", deviceState.toastWindowMode)
        assertFailsWith<IllegalStateException> { rule.activity }
        assertFailsWith<IllegalStateException> { rule.session }
        assertFailsWith<IllegalStateException> { rule.onMainThread {} }
    }

    private companion object {
        const val TEST_PERMISSION = Manifest.permission.CAMERA
    }
}
