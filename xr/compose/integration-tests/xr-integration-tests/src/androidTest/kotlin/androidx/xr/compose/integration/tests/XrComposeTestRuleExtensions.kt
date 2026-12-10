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

package androidx.xr.compose.integration.tests

import android.graphics.Rect
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.AndroidComposeTestRule as createV2AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.rule.GrantPermissionRule
import androidx.xr.compose.platform.SpaceRequestResult
import androidx.xr.compose.platform.requestFullSpace as requestActivityFullSpace
import androidx.xr.compose.platform.requestHomeSpace as requestActivityHomeSpace
import androidx.xr.testutils.FakeHeadTrackingRule
import androidx.xr.testutils.SnapshotXrSpace
import androidx.xr.testutils.XrScreenshotTestRule
import androidx.xr.testutils.XrSessionRule
import androidx.xr.testutils.XrTestRuleSet
import androidx.xr.testutils.createAndroidXrSessionRule
import androidx.xr.testutils.performSpatialInteraction
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.rules.Timeout

/** Timeout applied when waiting for a space mode transition to complete. */
internal val SPACE_MODE_TIMEOUT = 5.seconds

/**
 * [AndroidComposeTestRule] backed by an [XrTestRuleSet] for Compose XR integration tests.
 *
 * Created via [createXrComposeRule] or [createAndroidXrComposeRule]. Passing [XrTestRuleSet] as
 * `activityRule` keeps this type a `typealias` for [AndroidComposeTestRule] so existing Compose
 * test extensions work without wrapper boilerplate, with the tradeoff that
 * `AndroidComposeUiTestEnvironment.runTest` runs outside [XrTestRuleSet] and `timeoutRule` also
 * wraps Compose's disposal statement.
 *
 * @param T type of the [ComponentActivity] launched for each test
 */
internal typealias XrComposeTestRule<T> =
    AndroidComposeTestRule<XrTestRuleSet<ActivityScenarioRule<T>, T>, T>

/**
 * Creates an [XrComposeTestRule] launching a default [ComponentActivity] inside an [XrTestRuleSet].
 *
 * Nests the provided rules in [XrTestRuleSet]'s canonical order so Compose UI and the XR
 * [androidx.xr.runtime.Session] share one activity lifecycle. Register only the returned rule with
 * `@get:Rule`, and reach wrapped rules via [sessionRule], [fakeHeadTrackingRule], and
 * [screenshotRule]. Use [createAndroidXrComposeRule] to launch a custom [ComponentActivity]
 * subclass.
 *
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrTestRuleSet.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 */
internal fun createXrComposeRule(
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrTestRuleSet.DEFAULT_TIMEOUT_SECONDS),
): XrComposeTestRule<ComponentActivity> =
    createAndroidXrComposeRule(
        fakeHeadTrackingRule,
        permissionRule,
        screenshotRule,
        timeoutRule,
    )

/**
 * Creates an [XrComposeTestRule] launching activity [T] inside an [XrTestRuleSet].
 *
 * Nests the provided rules in [XrTestRuleSet]'s canonical order so Compose UI and the XR
 * [androidx.xr.runtime.Session] share one activity lifecycle. Register only the returned rule with
 * `@get:Rule`, and reach wrapped rules via [sessionRule], [fakeHeadTrackingRule], and
 * [screenshotRule]. Use [createXrComposeRule] when a default [ComponentActivity] is sufficient.
 *
 * @param T type of the [ComponentActivity] subclass to launch
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrTestRuleSet.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 */
internal inline fun <reified T : ComponentActivity> createAndroidXrComposeRule(
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrTestRuleSet.DEFAULT_TIMEOUT_SECONDS),
): XrComposeTestRule<T> =
    createV2AndroidComposeTestRule(
        activityRule =
            XrTestRuleSet(
                sessionRule = createAndroidXrSessionRule<T>(),
                fakeHeadTrackingRule = fakeHeadTrackingRule,
                permissionRule = permissionRule,
                screenshotRule = screenshotRule,
                timeoutRule = timeoutRule,
            ),
        activityProvider = { it.activity },
    )

/**
 * Returns the [FakeHeadTrackingRule] configured on this rule for
 * [FakeHeadTrackingRule.performHeadMovement].
 *
 * @throws IllegalStateException if no [FakeHeadTrackingRule] was provided
 */
internal val <T : ComponentActivity> XrComposeTestRule<T>.fakeHeadTrackingRule: FakeHeadTrackingRule
    get() = checkNotNull(activityRule.fakeHeadTrackingRule) { "FakeHeadTrackingRule not provided" }

/**
 * Returns the [XrScreenshotTestRule] configured on this rule for golden assertions.
 *
 * Pass this rule to [androidx.xr.testutils.assertAgainstGolden] or call
 * [XrScreenshotTestRule.assertBitmapAgainstGolden].
 *
 * @throws IllegalStateException if no [XrScreenshotTestRule] was provided
 */
internal val <T : ComponentActivity> XrComposeTestRule<T>.screenshotRule: XrScreenshotTestRule
    get() = checkNotNull(activityRule.screenshotRule) { "XrScreenshotTestRule not provided" }

/**
 * Returns the [XrSessionRule] backing this rule for [XrSessionRule.session] and
 * [XrSessionRule.onMainThread].
 */
internal val <T : ComponentActivity> XrComposeTestRule<T>.sessionRule:
    XrSessionRule<ActivityScenarioRule<T>, T>
    get() = activityRule.sessionRule

/**
 * Requests Full Space Mode from the instrumentation thread, asserts [SpaceRequestResult.Success]
 * within [timeout], and calls [AndroidComposeTestRule.waitForIdle].
 *
 * @param timeout maximum duration to wait for the space mode transition
 * @throws AssertionError if the request does not succeed within [timeout]
 */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.requestFullSpace(
    timeout: Duration = SPACE_MODE_TIMEOUT
) {
    requestSpaceMode(modeName = "Full Space Mode", timeout = timeout) { requestActivityFullSpace() }
}

/**
 * Requests Home Space Mode from the instrumentation thread, asserts [SpaceRequestResult.Success]
 * within [timeout], and calls [AndroidComposeTestRule.waitForIdle].
 *
 * @param timeout maximum duration to wait for the space mode transition
 * @throws AssertionError if the request does not succeed within [timeout]
 */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.requestHomeSpace(
    timeout: Duration = SPACE_MODE_TIMEOUT
) {
    requestSpaceMode(modeName = "Home Space Mode", timeout = timeout) { requestActivityHomeSpace() }
}

private fun AndroidComposeTestRule<*, out ComponentActivity>.requestSpaceMode(
    modeName: String,
    timeout: Duration,
    request: suspend ComponentActivity.() -> SpaceRequestResult,
) {
    check(Looper.myLooper() != Looper.getMainLooper()) {
        "$modeName request must be called from the instrumentation thread, not the main thread."
    }
    // @XrDeviceTest already filters out devices without spatial support, so any result other than
    // Success indicates a regression and fails the test instead of skipping it.
    val spaceResult =
        runBlocking(Dispatchers.Main.immediate) {
            withTimeoutOrNull(timeout) { activity.request() }
        } ?: throw AssertionError("Timed out after $timeout requesting $modeName")
    when (spaceResult) {
        SpaceRequestResult.Success -> Unit
        SpaceRequestResult.Unsupported ->
            throw AssertionError("$modeName is not supported on this device")
        is SpaceRequestResult.Error ->
            throw AssertionError("Failed to enter $modeName", spaceResult.cause)
        else -> throw AssertionError("Unexpected result requesting $modeName: $spaceResult")
    }
    waitForIdle()
}

/**
 * Aims a 3D spatial pointer at the window bounds of 2D [node] inside [panelNode], performs a
 * spatial click (`select()`), and calls [AndroidComposeTestRule.waitForIdle].
 *
 * Unlike 2D `SemanticsNodeInteraction.performClick()`, this routes through the XR compositor input
 * pipeline so window focus transfers to [panelNode]. Call
 * [androidx.xr.testutils.resetSpatialInteraction] in `@After`.
 *
 * @param node 2D Compose semantics node to click
 * @param panelNode spatial panel node hosting [node]
 * @throws IllegalStateException if called on the main thread
 */
internal fun AndroidComposeTestRule<*, out ComponentActivity>.performSpatialClickOn2dNode(
    node: SemanticsNodeInteraction,
    panelNode: SnapshotXrSpace,
) {
    check(Looper.myLooper() != Looper.getMainLooper()) {
        "performSpatialClickOn2dNode must be called from the instrumentation thread, not the main thread."
    }
    val bounds = node.fetchSemanticsNode().boundsInWindow
    val rect =
        Rect(
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.right.roundToInt(),
            bounds.bottom.roundToInt(),
        )
    panelNode.performSpatialInteraction {
        pointAt(boundsInWindow = rect, targetNode = panelNode)
        select()
    }
    waitForIdle()
}
