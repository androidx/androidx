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

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.xr.runtime.Session
import androidx.xr.runtime.SessionCreateResult
import androidx.xr.runtime.SessionCreateSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.rules.Timeout
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Exposes the active [Session] and [ComponentActivity] inside [XrSessionRule.onMainThread] and on
 * [XrSessionRule].
 */
public interface XrSessionScope<out T : ComponentActivity> {
    /** The launched [T] activity instance for the active test. */
    public val activity: T

    /** The initialized [Session] for the active test. */
    public val session: Session
}

/**
 * Creates an [XrSessionRule] that launches a default [ComponentActivity] and nests the provided
 * optional rules in [XrSessionRule]'s canonical order.
 *
 * Modeled after Compose's `createComposeRule()`. Register only the returned [XrSessionRule] with
 * `@get:Rule`, not any wrapped rules. If your test requires a custom [ComponentActivity] subclass
 * or launch rule, use [createAndroidXrSessionRule] or construct [XrSessionRule] directly.
 *
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrSessionRule.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 * @return configured [XrSessionRule] launching a default [ComponentActivity]
 */
public fun createXrSessionRule(
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS),
): XrSessionRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity> =
    createAndroidXrSessionRule(
        fakeHeadTrackingRule = fakeHeadTrackingRule,
        permissionRule = permissionRule,
        screenshotRule = screenshotRule,
        timeoutRule = timeoutRule,
    )

/**
 * Creates an [XrSessionRule] that launches activity class [T], exposes typed [T] via
 * [XrSessionRule.activity], and nests the provided optional rules in [XrSessionRule]'s canonical
 * order.
 *
 * Modeled after Compose's `createAndroidComposeRule<A>()`. Register only the returned
 * [XrSessionRule] with `@get:Rule`, not any wrapped rules. If your test does not require a specific
 * activity subclass, use [createXrSessionRule] instead.
 *
 * @param T type of the [ComponentActivity] subclass to launch
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrSessionRule.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 * @return configured [XrSessionRule] launching [T]
 */
public inline fun <reified T : ComponentActivity> createAndroidXrSessionRule(
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS),
): XrSessionRule<ActivityScenarioRule<T>, T> =
    createAndroidXrSessionRule(
        activityClass = T::class.java,
        fakeHeadTrackingRule = fakeHeadTrackingRule,
        permissionRule = permissionRule,
        screenshotRule = screenshotRule,
        timeoutRule = timeoutRule,
    )

/**
 * Creates an [XrSessionRule] for [activityClass], modeled after Compose's
 * `createAndroidComposeRule(Class<A>)`, nesting the provided optional rules in [XrSessionRule]'s
 * canonical order.
 *
 * @param T type of the [ComponentActivity] subclass to launch
 * @param activityClass [ComponentActivity] subclass to launch for each test
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrSessionRule.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 * @return configured [XrSessionRule] launching [activityClass]
 */
public fun <T : ComponentActivity> createAndroidXrSessionRule(
    activityClass: Class<T>,
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS),
): XrSessionRule<ActivityScenarioRule<T>, T> =
    createAndroidXrSessionRule(
        activityRule = ActivityScenarioRule(activityClass),
        fakeHeadTrackingRule = fakeHeadTrackingRule,
        permissionRule = permissionRule,
        screenshotRule = screenshotRule,
        timeoutRule = timeoutRule,
    )

/**
 * Creates an [XrSessionRule] backed by a caller-configured [activityRule] (for example, an
 * [ActivityScenarioRule] with a custom launch [android.content.Intent]), nesting the provided
 * optional rules in [XrSessionRule]'s canonical order.
 *
 * @param T type of the [ComponentActivity] launched by [activityRule]
 * @param activityRule rule that launches and tears down [T]
 * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @param screenshotRule optional screenshot rule for golden assertions, or `null`
 * @param timeoutRule optional innermost per-test timeout (defaults to
 *   [XrSessionRule.DEFAULT_TIMEOUT_SECONDS] seconds; pass `null` to disable)
 * @return configured [XrSessionRule] backed by [activityRule]
 */
public fun <T : ComponentActivity> createAndroidXrSessionRule(
    activityRule: ActivityScenarioRule<T>,
    fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    permissionRule: GrantPermissionRule? = null,
    screenshotRule: XrScreenshotTestRule? = null,
    timeoutRule: Timeout? = Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS),
): XrSessionRule<ActivityScenarioRule<T>, T> =
    XrSessionRule(
        activityRule = activityRule,
        activityProvider = ::getActivityFromTestRule,
        fakeHeadTrackingRule = fakeHeadTrackingRule,
        permissionRule = permissionRule,
        screenshotRule = screenshotRule,
        timeoutRule = timeoutRule,
    )

private fun <T : ComponentActivity> getActivityFromTestRule(rule: ActivityScenarioRule<T>): T {
    var activity: T? = null
    rule.scenario.onActivity { activity = it }
    return checkNotNull(activity) { "Activity was not set in the ActivityScenarioRule!" }
}

/**
 * Coordinates an [activityRule], creates an XR [Session], bundles optional XR [TestRule]s in a
 * single ordered [RuleChain], and runs instrumentation-thread test helpers.
 *
 * ```kotlin
 * @get:Rule
 * val sessionRule =
 *     createXrSessionRule(
 *         permissionRule = GrantPermissionRule.grant(...),
 *     )
 * ```
 *
 * * Modeled after Compose's `AndroidComposeTestRule<R, A>`: swap in a custom [T] via
 *   [createAndroidXrSessionRule], run main-thread XR work via [onMainThread], poll asynchronous
 *   conditions via [waitUntil], and capture stabilized 3D compositor bitmaps via [captureToBitmap].
 * * Domain-specific helpers (such as space mode transitions and `SpatialEnvironment` waits) belong
 *   in extension functions on [XrSessionScope] or [XrSessionRule] in those feature modules so
 *   `:xr:testutils` depends only on `:xr:runtime:runtime`.
 * * On devices without the XR spatial feature, skips tests via [Assume.assumeTrue] before running
 *   any wrapped rule (if not already filtered by [XrDeviceTest]), regardless of whether
 *   [screenshotRule] is provided.
 * * Non-null rules are applied outermost-to-innermost in the following order (setup runs top-down
 *   and teardown unwinds bottom-up) so preconditions are in place before launch and outer cleanup
 *   runs even when a test fails or times out:
 *     1. [screenshotRule]: keeps SystemUI toasts suppressed across the full activity lifecycle.
 *     2. [fakeHeadTrackingRule]: fails fast before launching the activity when fake head tracking
 *        is not enabled, resets head pose to identity before launch, and restores identity pose
 *        after activity teardown.
 *     3. [permissionRule]: grants runtime permissions before the activity launches so startup and
 *        XR [Session] creation see the required permissions.
 *     4. [activityRule] and XR [Session] lifecycle: launches [T] and creates the [Session] inside
 *        the prepared environment, then clears session state and destroys [T] before outer rules
 *        restore device state.
 *     5. [timeoutRule]: wraps test execution (`@Before`, test body, and `@After`) so a timeout
 *        interrupts the test without skipping teardown in [activityRule], [fakeHeadTrackingRule],
 *        or [screenshotRule].
 * * Null optional rules are skipped. Register only this [XrSessionRule] with `@get:Rule`, not the
 *   wrapped rules, to avoid running them twice.
 *
 * @param R type of the activity rule backing this rule (for example, [ActivityScenarioRule])
 * @param T type of the [ComponentActivity] launched by [activityRule]
 * @property activityRule test rule that launches and tears down [T] (typically an
 *   [ActivityScenarioRule])
 * @property fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
 * @property permissionRule optional rule that grants runtime permissions before launch, or `null`
 * @property screenshotRule optional screenshot rule for golden assertions, or `null`
 * @property timeoutRule optional innermost per-test timeout (defaults to [DEFAULT_TIMEOUT_SECONDS]
 *   seconds; pass `null` to disable)
 */
public class XrSessionRule<R : TestRule, T : ComponentActivity>
internal constructor(
    public val activityRule: R,
    private val sessionFactory: suspend (T) -> SessionCreateResult,
    private val activityProvider: (R) -> T,
    public val fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
    public val permissionRule: GrantPermissionRule? = null,
    public val screenshotRule: XrScreenshotTestRule? = null,
    public val timeoutRule: Timeout? = Timeout.seconds(DEFAULT_TIMEOUT_SECONDS),
) : TestRule, XrSessionScope<T> {

    /**
     * Constructs an [XrSessionRule] wrapping [activityRule] and optional XR rules.
     *
     * @param activityRule test rule that launches and tears down [T] (typically an
     *   [ActivityScenarioRule])
     * @param fakeHeadTrackingRule optional rule for simulated 6DoF head pose control, or `null`
     * @param permissionRule optional rule that grants runtime permissions before launch, or `null`
     * @param screenshotRule optional screenshot rule for golden assertions, or `null`
     * @param timeoutRule optional innermost per-test timeout (defaults to [DEFAULT_TIMEOUT_SECONDS]
     *   seconds; pass `null` to disable)
     * @param activityProvider retrieves the launched [T] instance from [activityRule]
     */
    public constructor(
        activityRule: R,
        fakeHeadTrackingRule: FakeHeadTrackingRule? = null,
        permissionRule: GrantPermissionRule? = null,
        screenshotRule: XrScreenshotTestRule? = null,
        timeoutRule: Timeout? = Timeout.seconds(DEFAULT_TIMEOUT_SECONDS),
        activityProvider: (R) -> T,
    ) : this(
        activityRule = activityRule,
        sessionFactory = { launchedActivity -> Session.create(context = launchedActivity) },
        activityProvider = activityProvider,
        fakeHeadTrackingRule = fakeHeadTrackingRule,
        permissionRule = permissionRule,
        screenshotRule = screenshotRule,
        timeoutRule = timeoutRule,
    )

    private val lock = Any()
    private var isTestRunning: Boolean = false
    private var activityOrNull: T? = null
    private var sessionOrNull: Session? = null

    /** The launched [T] activity instance for the active test. */
    override val activity: T
        get() =
            synchronized(lock) {
                checkNotNull(activityOrNull) {
                    "XrSessionRule.activity is only available while a test is running."
                }
            }

    /** The initialized [Session] for the active test. */
    override val session: Session
        get() =
            synchronized(lock) {
                checkNotNull(sessionOrNull) {
                    "XrSessionRule.session is only available while a test is running."
                }
            }

    override fun apply(base: Statement, description: Description): Statement {
        val sessionLaunchRule = TestRule { innerBase, innerDescription ->
            val sessionStatement =
                object : Statement() {
                    override fun evaluate() {
                        val launchedActivity = activityProvider(activityRule)
                        val sessionResult =
                            runBlocking(Dispatchers.Main.immediate) {
                                sessionFactory(launchedActivity)
                            }
                        if (sessionResult !is SessionCreateSuccess) {
                            throw AssertionError(
                                "Expected SessionCreateSuccess from Session.create, " +
                                    "but got $sessionResult"
                            )
                        }
                        val createdSession = sessionResult.session

                        synchronized(lock) {
                            activityOrNull = launchedActivity
                            sessionOrNull = createdSession
                            isTestRunning = true
                        }

                        try {
                            innerBase.evaluate()
                        } finally {
                            synchronized(lock) {
                                isTestRunning = false
                                activityOrNull = null
                                sessionOrNull = null
                            }
                        }
                    }
                }
            activityRule.apply(sessionStatement, innerDescription)
        }

        val chain =
            listOfNotNull(
                    screenshotRule,
                    fakeHeadTrackingRule,
                    permissionRule,
                    sessionLaunchRule,
                    timeoutRule,
                )
                .fold(RuleChain.emptyRuleChain()) { currentChain, rule ->
                    currentChain.around(rule)
                }

        return object : Statement() {
            override fun evaluate() {
                check(Looper.myLooper() != Looper.getMainLooper()) {
                    "XrSessionRule must run on the instrumentation thread, not the main thread."
                }
                Assume.assumeTrue("Requires an XR device", isXrDevice())
                synchronized(lock) {
                    check(!isTestRunning) {
                        "XrSessionRule cannot evaluate concurrent or nested tests."
                    }
                }
                chain.apply(base, description).evaluate()
            }
        }
    }

    /**
     * Runs [block] on the Android main thread with this [XrSessionScope] as receiver and blocks the
     * instrumentation thread until it completes.
     *
     * * Dispatches via `Dispatchers.Main.immediate` rather than blocking the main [Looper]
     *   synchronously, supporting both regular main-thread calls and `@MainThread suspend` XR APIs
     *   without deadlocking main-Looper callbacks.
     * * Exposes [activity] and [session] directly on the receiver scope.
     * * Must be called from the instrumentation thread while a test is running.
     *
     * @param block suspending main-thread lambda invoked on this [XrSessionScope]
     * @return result computed by [block]
     * @throws IllegalStateException if called on the main thread or when no test is running
     */
    public fun <V> onMainThread(block: suspend XrSessionScope<T>.() -> V): V {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "onMainThread must be called from the instrumentation thread, not the main thread."
        }
        synchronized(lock) {
            check(isTestRunning) {
                "XrSessionRule.onMainThread is only available while a test is running."
            }
        }
        return runBlocking(Dispatchers.Main.immediate) { this@XrSessionRule.block() }
    }

    /**
     * Captures the settled 3D compositor viewport as a software [Bitmap.Config.ARGB_8888] [Bitmap].
     *
     * * Waits for active window transitions on [activity] to settle and captures a stabilized
     *   compositor frame.
     * * Call [waitUntil] (or scene-inspection helpers such as [waitForSpatialScene]) beforehand to
     *   await asynchronous scene or environment state.
     * * Must be called from the instrumentation thread while a test is running.
     *
     * @param cropBounds explicit pixel rectangle to crop from the compositor viewport, or `null`
     * @param padding extra padding in pixels preserved around cropped foreground bounds when
     *   [cropBounds] is `null` and [autoCrop] is `true`
     * @param autoCrop whether to crop out non-content background when [cropBounds] is `null`
     * @return software-backed [Bitmap.Config.ARGB_8888] [Bitmap] owned by the caller (call
     *   [Bitmap.recycle] if releasing eagerly)
     * @throws IllegalArgumentException if [padding] is negative
     * @throws IllegalStateException if called from the main thread or when no test is running
     * @throws AssertionError if the scene or compositor frame fails to settle within timeout
     */
    @JvmOverloads
    public fun captureToBitmap(
        cropBounds: Rect? = null,
        padding: Int = 0,
        autoCrop: Boolean = false,
    ): Bitmap {
        require(padding >= 0) { "padding must be non-negative, was $padding" }
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "captureToBitmap must be called from the instrumentation thread, not the main thread."
        }
        val activeActivity = activity
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        waitForSettledSpatialTask(
            activity = activeActivity,
            requireFullSpace = false,
            timeout = DEFAULT_WAIT_TIMEOUT,
        )
        return captureSceneToBitmap(
            cropBounds = cropBounds,
            padding = padding,
            autoCrop = autoCrop,
        )
    }

    public companion object {
        /** Default per-test timeout duration applied by [timeoutRule], in seconds. */
        public const val DEFAULT_TIMEOUT_SECONDS: Long = 60L
    }
}
