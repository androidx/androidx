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

import androidx.activity.ComponentActivity
import androidx.test.rule.GrantPermissionRule
import androidx.xr.runtime.Session
import org.junit.Assume
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.rules.Timeout
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Nests common XR [TestRule]s in a single ordered [RuleChain].
 *
 * ```kotlin
 * @get:Rule
 * val ruleSet =
 *     XrTestRuleSet(
 *         sessionRule = createXrSessionRule(),
 *         permissionRule = GrantPermissionRule.grant(...),
 *     )
 * ```
 *
 * On devices without the XR spatial feature, skips tests via [Assume.assumeTrue] before running any
 * wrapped rule (if not already filtered by [XrDeviceTest]), regardless of whether [screenshotRule]
 * is provided.
 *
 * Non-null rules are applied outermost-to-innermost in the following order (setup runs top-down and
 * teardown unwinds bottom-up) so preconditions are in place before launch and outer cleanup runs
 * even when a test fails or times out:
 * 1. [screenshotRule]: keeps SystemUI toasts suppressed across the full activity lifecycle.
 * 2. [fakeHeadTrackingRule]: fails fast before launching the activity when fake head tracking is
 *    not enabled, resets head pose to identity before launch, and restores identity pose after
 *    activity teardown.
 * 3. [permissionRule]: grants runtime permissions before the activity launches so startup and XR
 *    [Session] creation see the required permissions.
 * 4. [sessionRule]: launches the activity and manages the XR [Session] inside the prepared
 *    environment, then destroys the activity and clears session state before outer rules restore
 *    device state.
 * 5. [timeoutRule]: wraps test execution (`@Before`, test body, and `@After`) so a timeout
 *    interrupts the test without skipping teardown in [sessionRule], [fakeHeadTrackingRule], or
 *    [screenshotRule].
 *
 * Implements [XrSessionScope] by delegating [activity] and [session] to [sessionRule], so
 * [XrSessionScope] extensions work directly on this rule set while a test is running. Null rules
 * are skipped. Register only this [XrTestRuleSet] with `@get:Rule`, not the wrapped rules, to avoid
 * running them twice.
 *
 * @param R type of the activity rule backing [sessionRule] (for example,
 *   [androidx.test.ext.junit.rules.ActivityScenarioRule])
 * @param T type of the [ComponentActivity] launched by [sessionRule]
 * @property sessionRule launches [T] and manages the XR [Session]
 * @property fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @property permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @property screenshotRule optional screenshot rule for golden assertions, or `null`
 * @property timeoutRule optional innermost per-test timeout (defaults to [DEFAULT_TIMEOUT_SECONDS]
 *   seconds; pass `null` to disable)
 */
public class XrTestRuleSet<R : TestRule, T : ComponentActivity>
@JvmOverloads
public constructor(
    public val sessionRule: XrSessionRule<R, T>,
    public val fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    public val permissionRule: GrantPermissionRule? = null,
    public val screenshotRule: XrScreenshotTestRule? = null,
    public val timeoutRule: Timeout? = Timeout.seconds(DEFAULT_TIMEOUT_SECONDS),
) : TestRule, XrSessionScope<T> by sessionRule {

    override fun apply(base: Statement, description: Description): Statement {
        // Fold the rules into a RuleChain in the order they are listed, skipping null rules.
        val chainStatement =
            listOfNotNull(
                    screenshotRule,
                    fakeHeadTrackingRule,
                    permissionRule,
                    sessionRule,
                    timeoutRule,
                )
                .fold(RuleChain.emptyRuleChain()) { chain, rule -> chain.around(rule) }
                .apply(base, description)
        return object : Statement() {
            override fun evaluate() {
                Assume.assumeTrue("Requires an XR device", isXrDevice())
                chainStatement.evaluate()
            }
        }
    }

    public companion object {
        /** Default per-test timeout duration applied by [timeoutRule], in seconds. */
        public const val DEFAULT_TIMEOUT_SECONDS: Long = 60L
    }
}
