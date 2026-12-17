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

import android.annotation.SuppressLint
import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.annotation.GuardedBy
import androidx.camera.core.Logger
import androidx.camera.testing.impl.activity.ForegroundTestActivity
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitor
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.AssumptionViolatedException
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * A JUnit [TestRule] that ensures a stable, focused foreground environment for UI-heavy tests.
 *
 * This rule automates the "clean room" setup required for Activity and Fragment tests:
 * 1. **Device Preparation**: Wakes the screen, dismisses the keyguard, enables "stay on," and
 *    dismisses foreign system ANR/crash dialogs.
 * 2. **Orientation Lock**: Freezes the default display in natural orientation
 *    (`Surface.ROTATION_0`) and awaits display-rotation settlement while [ForegroundTestActivity]
 *    holds foreground focus to prevent delayed mid-test Activity recreations.
 * 3. **Foreground Verification**: Verifies that the app can actually obtain window focus before the
 *    test starts, and monitors mid-test activity lifecycle transitions for unsolicited foreign
 *    packages stealing window focus. If a system dialog, notification shade, or third-party/OEM app
 *    blocks or steals the foreground, the rule throws a [ForegroundOccupiedError] in lab
 *    environments (or skips the test via [AssumptionViolatedException] outside the lab).
 *
 * ### Rule Ordering Guidance (`@get:Rule(order = ...)`)
 * When combining [RequireForegroundRule] with Activity/Compose launch rules
 * (`ActivityScenarioRule`, `CameraTestActivityScenarioRule`, `createComposeRule`,
 * `createAndroidComposeRule`), specify explicit `order` values so [RequireForegroundRule] runs
 * **before** (lower `order` than) the Activity/Compose launch rule, while keeping fast skip gates
 * (`LabTestRule`, `Ignore*ProblematicDeviceRule`, screenshot rules) and
 * `PostTestCameraAvailability` (when `cameraProvider.shutdownAsync()` runs in [deferCleanup]) outer
 * to [RequireForegroundRule].
 *
 * Note: Activities launched under test should not declare `android:screenOrientation="sensor"` or
 * `"fullSensor"` unless explicitly testing sensor-driven rotation, because sensor orientation modes
 * ignore the user-rotation lock.
 *
 * ### Why use this instead of @Before/@After?
 * Standard `@After` blocks execute while the test Activity might still be visible or active. If you
 * shut down a singleton dependency (like `ProcessCameraProvider`) in `@After`, the Activity might
 * crash while trying to access that provider during its own destruction.
 *
 * This rule provides [withCleanup] and [deferCleanup] to ensure that teardown happens **only
 * after** the device has returned to the Home screen, target Activities have stopped, and rotation
 * has been unfrozen.
 *
 * ### Call Sequence Diagram
 * 1. **Rule Setup**: [preTestCheck] runs (Kotlin suspend or Java Runnable).
 * 2. **Device Prep**: Screen wakes -> Keyguard dismissed -> Navigates Home -> Foreign ANR/crash
 *    dialogs dismissed.
 * 3. **Focus & Orientation Lock**: Launches [ForegroundTestActivity] to verify foreground focus is
 *    obtainable, locks natural orientation (`Surface.ROTATION_0`), and awaits rotation settlement
 *    before finishing it (avoiding fixed-orientation Home launcher stalls).
 * 4. **Test Body**: Your actual test code (and any `@Before` methods) executes while monitoring for
 *    mid-test foreground loss to foreign packages.
 * 5. **Rule Reset**: Any foreign foreground occupier is force-stopped (in lab environments), the
 *    device returns Home, target/test Activities await `STOPPED`/`DESTROYED`, and rotation is
 *    unfrozen.
 * 6. **Cleanup Tasks**: All tasks registered via [withCleanup] are executed in **LIFO** (Last-In,
 *    First-Out) order.
 *
 * ### Example: Kotlin (Suspend + Chaining)
 *
 * ```kotlin
 * @get:Rule(order = 0)
 * val foregroundRule = RequireForegroundRule {
 *     // Runs before UI prep. Good for initialization/assumptions.
 *     cameraProvider = ProcessCameraProvider.getInstance(context).await()
 * }.withCleanup {
 *     // Runs after the test is done and app is backgrounded.
 *     cameraProvider.shutdownAsync().await()
 * }
 * ```
 *
 * ### Example: Java (Runnable)
 *
 * ```java
 * @Rule(order = 0)
 * public RequireForegroundRule foregroundRule = new RequireForegroundRule(() -> {
 *     // Standard setup logic
 * }).withCleanup(() -> {
 *     // Standard cleanup logic
 * });
 * ```
 *
 * @param preTestCheck A suspending lambda or [Runnable] executed *before* heavy UI operations. If
 *   an assumption fails here, the test is skipped immediately.
 * @warning **JUnit Lifecycle Awareness**: If this rule skips a test (e.g., due to an assumption
 *   failure in [preTestCheck] or a occupied foreground), JUnit may **not** execute the class's
 *   `@Before` or `@After` methods. Always prefer registering cleanup tasks via [withCleanup] inside
 *   the rule to ensure they are handled correctly regardless of the test outcome.
 */
public class RequireForegroundRule(private val preTestCheck: suspend () -> Unit) : TestRule {

    /** Constructor for Java callers or standard non-suspending [Runnable] blocks. */
    public constructor(runnable: Runnable) : this(suspend { runnable.run() })

    /** Default constructor for when no pre-test check is needed. */
    public constructor() : this(suspend {})

    // Registry for delayed cleanup tasks
    private val cleanupTasks = mutableListOf<Runnable>()

    /**
     * Registers a synchronous cleanup task to be executed after the test finishes, the app is
     * safely backgrounded, and the UI rotation is unfrozen.
     *
     * This allows tests to keep their initialization and teardown logic logically grouped together
     * in the [@Before] block, avoiding lifecycle crashes caused by tearing down dependencies while
     * an Activity is still active or being recreated.
     *
     * Multiple tasks can be registered. They will be executed in reverse order (Last-In, First-Out)
     * during the Rule's final teardown phase.
     *
     * @param task The synchronous cleanup task to run.
     */
    public fun deferCleanup(task: Runnable) {
        cleanupTasks.add(task)
    }

    public fun withCleanup(task: Runnable): RequireForegroundRule =
        withCleanup(suspend { task.run() })

    /**
     * Registers a suspending cleanup task to be executed after the test finishes, the app is safely
     * backgrounded, and the UI rotation is unfrozen.
     *
     * This is a Kotlin-friendly convenience method that automatically executes the suspending task
     * within a `runBlocking` block during the Rule's teardown phase.
     *
     * @param task The suspending cleanup task to run.
     */
    public fun deferCleanup(task: suspend () -> Unit) {
        cleanupTasks.add(Runnable { kotlinx.coroutines.runBlocking { task() } })
    }

    /** Registers a task and returns 'this' for a builder-style flow. */
    public fun withCleanup(task: suspend () -> Unit): RequireForegroundRule {
        deferCleanup(task)
        return this
    }

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                var testError: Throwable? = null
                var lockedDevice: UiDevice? = null

                try {
                    // Run early assumptions BEFORE heavy UI operations.
                    kotlinx.coroutines.runBlocking { preTestCheck() }

                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val device = runBlocking { getUiDevice(instrumentation) }

                    clearDeviceUI(instrumentation)
                    prepareForegroundActivity(instrumentation, device) {
                        // Lock and settle while ForegroundTestActivity holds focus so
                        // fixed-orientation / NOSENSOR Home launchers do not stall rotation.
                        lockedDevice = device
                        val displayManager =
                            instrumentation.targetContext.getSystemService(Context.DISPLAY_SERVICE)
                                as? DisplayManager
                        val settled =
                            lockAndSettleNaturalOrientation(
                                lockDisplayScoped =
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                        { device.setOrientationNatural(Display.DEFAULT_DISPLAY) }
                                    } else {
                                        null
                                    },
                                lockUiAutomation = { device.setOrientationNatural() },
                                awaitSettled = {
                                    displayManager == null ||
                                        awaitDefaultDisplayRotation(displayManager)
                                },
                            )
                        if (displayManager != null) {
                            if (settled) {
                                instrumentation.waitForIdleSync()
                            } else {
                                Logger.w(
                                    TAG,
                                    "Display rotation did not settle to ROTATION_0 within " +
                                        "${ROTATION_SETTLE_TIMEOUT_MS}ms (current=" +
                                        "${getDefaultDisplayRotation(displayManager)}, " +
                                        "interrupted=${Thread.currentThread().isInterrupted})",
                                )
                            }
                        }
                    }

                    val testPackage = instrumentation.context.packageName
                    val targetPackage = instrumentation.targetContext.packageName
                    val launcherPackage =
                        try {
                            device.launcherPackageName
                        } catch (_: Throwable) {
                            null
                        }
                    val foregroundCheckExecutor =
                        Executors.newSingleThreadScheduledExecutor { runnable ->
                            Thread(runnable, "RequireForegroundRule-Monitor").apply {
                                isDaemon = true
                            }
                        }
                    val foregroundMonitor =
                        MidTestForegroundMonitor(
                            scheduleDelayedCheck = { delayMs, task ->
                                try {
                                    // Query rootInActiveWindow off the main thread after bounded
                                    // settle delays so:
                                    // 1. UiAutomation accessibility IPC never blocks or
                                    //    self-deadlocks the Main Looper during activity pause/stop
                                    //    transitions, and
                                    // 2. ActivityTaskManagerService has transferred window focus to
                                    //    the incoming window (including slow cold-starting
                                    //    dialogs).
                                    foregroundCheckExecutor.schedule(
                                        task,
                                        delayMs,
                                        TimeUnit.MILLISECONDS,
                                    )
                                } catch (_: RejectedExecutionException) {}
                            },
                            activePackageProvider = {
                                try {
                                    instrumentation.uiAutomation.rootInActiveWindow
                                        ?.packageName
                                        ?.toString()
                                } catch (_: Throwable) {
                                    null
                                }
                            },
                            testPackage = testPackage,
                            targetPackage = targetPackage,
                            launcherPackage = launcherPackage,
                        )
                    val lifecycleMonitor = ActivityLifecycleMonitorRegistry.getInstance()
                    val lifecycleCallback = ActivityLifecycleCallback { activity, stage ->
                        foregroundMonitor.onActivityLifecycleChanged(
                            activityClassName = activity.javaClass.name,
                            stage = stage,
                            isFinishing = activity.isFinishing,
                            isChangingConfigurations = activity.isChangingConfigurations,
                        )
                    }
                    lifecycleMonitor.addLifecycleCallback(lifecycleCallback)

                    try {
                        base.evaluate()
                    } catch (t: Throwable) {
                        // Capture the test failure so it isn't swallowed, mapping mid-test
                        // foreground theft by a foreign package to ForegroundOccupiedError / skip.
                        testError =
                            try {
                                handlePotentialForegroundTheft(
                                    testError = t,
                                    instrumentation = instrumentation,
                                    device = device,
                                    launcherPackage = launcherPackage,
                                    recordedOccupierPackage =
                                        foregroundMonitor.recordedOccupierPackage(),
                                )
                            } catch (mappingError: Throwable) {
                                t.also { it.addSuppressed(mappingError) }
                            }
                    } finally {
                        lifecycleMonitor.removeLifecycleCallback(lifecycleCallback)
                        foregroundMonitor.close()
                        foregroundCheckExecutor.shutdownNow()
                        try {
                            backToHome(instrumentation)
                            awaitTargetActivitiesStopped(monitor = lifecycleMonitor)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Failed to gracefully clean up device state", t)
                        }
                    }
                } catch (t: Throwable) {
                    // Capture failures from preTestCheck or prepareDeviceUI if test hasn't run
                    if (testError == null) testError = t
                } finally {
                    lockedDevice?.let {
                        try {
                            unfreezeRotation(it)
                            it.waitForIdle(UI_STABILIZATION_TIMEOUT_MS)
                        } catch (t: Throwable) {
                            Logger.w(TAG, "Failed to unfreeze rotation", t)
                        }
                    }

                    // Deferred Cleanup Tasks
                    val cleanupErrors = mutableListOf<Throwable>()
                    cleanupTasks.reversed().forEach { task ->
                        try {
                            task.run()
                        } catch (t: Throwable) {
                            cleanupErrors.add(t)
                        }
                    }
                    cleanupTasks.clear()

                    // Final Exception Arbitration
                    if (testError != null) {
                        // If the test failed, it is the primary exception.
                        // Attach all cleanup errors to it.
                        cleanupErrors.forEach { testError.addSuppressed(it) }
                        throw testError
                    } else if (cleanupErrors.isNotEmpty()) {
                        // If test passed but cleanup failed, throw the first cleanup error.
                        val firstCleanupError = cleanupErrors.first()
                        cleanupErrors.drop(1).forEach { firstCleanupError.addSuppressed(it) }
                        throw firstCleanupError
                    }
                }
            }
        }

    /**
     * Tracks mid-test foreground theft across test Activity lifecycle transitions while ignoring
     * internal AndroidX Test [androidx.test.core.app.InstrumentationActivityInvoker] helper
     * Activities (such as `EmptyActivity` launched by `ActivityScenario.close()` during failure
     * teardown) and probing with bounded follow-up delays so slow cold-starting foreign
     * Activities/dialogs are still detected.
     */
    internal class MidTestForegroundMonitor(
        private val scheduleDelayedCheck: (Long, Runnable) -> Unit,
        private val activePackageProvider: () -> String?,
        private val testPackage: String,
        private val targetPackage: String,
        private val launcherPackage: String?,
    ) {
        private val lock = Any()
        @GuardedBy("lock") private var epoch: Long = 0
        @GuardedBy("lock") private var probeActive: Boolean = false
        @GuardedBy("lock") private var midTestOccupier: String? = null
        @GuardedBy("lock") private var closed: Boolean = false

        fun recordedOccupierPackage(): String? = synchronized(lock) { midTestOccupier }

        fun close() {
            synchronized(lock) {
                closed = true
                epoch++
                probeActive = false
            }
        }

        fun onActivityLifecycleChanged(
            activityClassName: String,
            stage: Stage,
            isFinishing: Boolean,
            isChangingConfigurations: Boolean,
        ) {
            if (isInstrumentationInvokerActivity(activityClassName)) {
                return
            }
            if (stage == Stage.RESUMED) {
                synchronized(lock) {
                    if (closed) return
                    epoch++
                    probeActive = false
                    midTestOccupier = null
                }
                return
            }
            if (
                (stage == Stage.PAUSED || stage == Stage.STOPPED) &&
                    !isFinishing &&
                    !isChangingConfigurations
            ) {
                val generationAtPause =
                    synchronized(lock) {
                        if (closed || midTestOccupier != null || probeActive) return
                        probeActive = true
                        epoch
                    }
                scheduleProbeStep(stepIndex = 0, generationAtPause = generationAtPause)
            }
        }

        private fun scheduleProbeStep(stepIndex: Int, generationAtPause: Long) {
            if (stepIndex >= FOREGROUND_CHECK_STEP_DELAYS_MS.size) {
                synchronized(lock) {
                    if (epoch == generationAtPause) {
                        probeActive = false
                    }
                }
                return
            }
            val shouldSchedule =
                synchronized(lock) {
                    !closed && epoch == generationAtPause && midTestOccupier == null
                }
            if (!shouldSchedule) {
                return
            }
            val checkTask = Runnable {
                val stillValid =
                    synchronized(lock) {
                        !closed && epoch == generationAtPause && midTestOccupier == null
                    }
                if (!stillValid) {
                    return@Runnable
                }
                val activePkg = activePackageProvider()
                if (
                    isForeignForegroundPackage(
                        currentPackage = activePkg,
                        testPackage = testPackage,
                        targetPackage = targetPackage,
                        launcherPackage = launcherPackage,
                    )
                ) {
                    synchronized(lock) {
                        if (!closed && epoch == generationAtPause && midTestOccupier == null) {
                            midTestOccupier = activePkg
                            probeActive = false
                        }
                    }
                    return@Runnable
                }
                scheduleProbeStep(
                    stepIndex = stepIndex + 1,
                    generationAtPause = generationAtPause,
                )
            }
            scheduleDelayedCheck(FOREGROUND_CHECK_STEP_DELAYS_MS[stepIndex], checkTask)
        }
    }

    public companion object {
        private const val TAG = "RequireForegroundRule"
        private const val UI_STABILIZATION_TIMEOUT_MS: Long = 3000
        private const val INITIAL_WINDOW_FOCUS_TIMEOUT_MS: Long = 5000
        private const val RETRY_WINDOW_FOCUS_TIMEOUT_MS: Long = 20000
        private const val FOREGROUND_ACTIVITY_DESTROY_TIMEOUT_MS: Long = 5000
        private const val ROTATION_SETTLE_TIMEOUT_MS: Long = 10000
        private const val TEARDOWN_STOP_TIMEOUT_MS: Long = 3000
        // Incremental delays between bounded mid-test foreground probes after PAUSED/STOPPED
        // (200ms, 1000ms, 3000ms, 5000ms cumulative) so both fast overlays and slow cold-starting
        // foreign Activities/dialogs (e.g. GMS consent or bugreport flows taking 1-4s) are caught.
        private val FOREGROUND_CHECK_STEP_DELAYS_MS: List<Long> = listOf(200L, 800L, 2000L, 2000L)
        private const val DISMISS_LOCK_SCREEN_CODE = 82
        private val VISIBLE_ACTIVITY_STAGES: Set<Stage> =
            setOf(Stage.STARTED, Stage.RESUMED, Stage.PAUSED, Stage.RESTARTED)
        private const val ADB_SHELL_DISMISS_KEYGUARD_API23_AND_ABOVE = "wm dismiss-keyguard"
        private const val ADB_SHELL_SCREEN_ALWAYS_ON = "svc power stayon true"
        private const val ADB_SHELL_DISABLE_CAMERA_SENSOR_PRIVACY_API31_AND_ABOVE =
            "cmd sensor_privacy disable 0 camera"
        private const val ADB_SHELL_DISABLE_MICROPHONE_SENSOR_PRIVACY_API31_AND_ABOVE =
            "cmd sensor_privacy disable 0 microphone"
        private const val ADB_SHELL_FORCE_STOP_HEYTAP_MARKET = "am force-stop com.heytap.market"
        private const val ADB_SHELL_FORCE_STOP_MIUI_GLOBAL_PACKAGE_INSTALLER =
            "am force-stop com.miui.global.packageinstaller"
        private const val XIAOMI_OP_BACKGROUND_START_ACTIVITY = 10021
        private const val INSTRUMENTATION_ACTIVITY_INVOKER_PREFIX =
            "androidx.test.core.app.InstrumentationActivityInvoker$"

        /** The display foreground of the device is occupied that cannot execute UI related test. */
        public class ForegroundOccupiedError
        @JvmOverloads
        public constructor(message: String, cause: Throwable? = null) : Exception(message, cause)

        /**
         * Navigates to the home screen using an Intent.
         *
         * This is preferred over UiDevice.pressHome() because it is less likely to trigger system
         * selection dialogs on certain devices. Please see b/489937303#comment2
         */
        @JvmStatic
        public fun backToHome(instrumentation: Instrumentation) {
            try {
                val intent =
                    Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                instrumentation.context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                Log.e(TAG, "Home screen not found, falling back to keyevent: ${e.message}")
                try {
                    runBlocking { getUiDevice(instrumentation) }
                        .executeShellCommand("input keyevent 3")
                } catch (ioException: IOException) {
                    Log.e(TAG, "Failed to execute home keyevent", ioException)
                }
            } catch (_: SecurityException) {
                Log.e(TAG, "Permission denied to start home activity")
            }
        }

        /**
         * Try to clear the UI and check if there is any dialog or lock screen on the top of the
         * window that might cause the activity related test fail.
         */
        @JvmStatic
        @Throws(ForegroundOccupiedError::class)
        public fun prepareDeviceUI(instrumentation: Instrumentation) {
            clearDeviceUI(instrumentation)
            prepareForegroundActivity(instrumentation)
        }

        /**
         * Locks the default display in its natural orientation (`Surface.ROTATION_0`) and awaits
         * settlement.
         *
         * On API 30+, attempts the `Display.DEFAULT_DISPLAY` overload (`cmd window user-rotation`,
         * per b/559546730) and falls back to `UiAutomation` rotation freeze if the display-scoped
         * call throws or silently fails to settle; on older APIs, uses `UiAutomation` directly.
         */
        internal fun lockAndSettleNaturalOrientation(
            lockDisplayScoped: (() -> Unit)?,
            lockUiAutomation: () -> Unit,
            awaitSettled: () -> Boolean,
            isInterrupted: () -> Boolean = { Thread.currentThread().isInterrupted },
        ): Boolean {
            var usedDisplayScoped = false
            if (lockDisplayScoped != null) {
                try {
                    lockDisplayScoped()
                    usedDisplayScoped = true
                } catch (e: RuntimeException) {
                    Logger.w(
                        TAG,
                        "Display-scoped setOrientationNatural failed; falling back to UiAutomation",
                        e,
                    )
                    lockUiAutomation()
                }
            } else {
                lockUiAutomation()
            }
            var settled = awaitSettled()
            if (!settled && usedDisplayScoped && !isInterrupted()) {
                Logger.w(
                    TAG,
                    "Display-scoped rotation lock did not settle to ROTATION_0; " +
                        "falling back to UiAutomation",
                )
                lockUiAutomation()
                settled = awaitSettled()
            }
            return settled
        }

        /**
         * Unfreezes display rotation on the default display, clearing both the API 30+ per-display
         * `user-rotation` lock (b/559546730) and the `UiAutomation` rotation freeze.
         */
        @Throws(RemoteException::class)
        internal fun unfreezeRotation(device: UiDevice) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    device.unfreezeRotation(Display.DEFAULT_DISPLAY)
                } catch (e: RuntimeException) {
                    Logger.w(
                        TAG,
                        "Display-scoped unfreezeRotation failed; continuing with default unfreeze",
                        e,
                    )
                }
            }
            device.unfreezeRotation()
        }

        private enum class ForegroundFocusAttemptResult {
            FOCUSED,
            RETRYABLE_TIMEOUT,
            FAILED,
        }

        /**
         * Launches [ForegroundTestActivity] and awaits window focus, retrying once after clearing
         * the device UI if a transient post-launch overlay (for example, a first-run OEM taskbar
         * tip shown only when leaving Home) steals focus on the initial attempt.
         *
         * The initial wait uses a shorter timeout ([initialFocusTimeoutMs]) so transient overlays
         * are recovered quickly without stalling for the full timeout, while the retry uses
         * [retryFocusTimeoutMs] so slow devices can still settle and persistent occupiers fail
         * cleanly within a bounded worst-case budget.
         */
        internal fun acquireForegroundWindowFocus(
            launchActivity: () -> ForegroundTestActivity,
            awaitWindowFocus: (ForegroundTestActivity, Long) -> Boolean,
            onForegroundReady: (() -> Unit)?,
            finishAndAwaitDestroyed: (ForegroundTestActivity) -> Unit,
            clearUiBeforeRetry: () -> Unit,
            activePackageProvider: () -> String? = { null },
            initialFocusTimeoutMs: Long = INITIAL_WINDOW_FOCUS_TIMEOUT_MS,
            retryFocusTimeoutMs: Long = RETRY_WINDOW_FOCUS_TIMEOUT_MS,
            isInterrupted: () -> Boolean = { Thread.currentThread().isInterrupted },
        ): Boolean {
            val focusTimeoutsMs = longArrayOf(initialFocusTimeoutMs, retryFocusTimeoutMs)
            for ((attemptIndex, focusTimeoutMs) in focusTimeoutsMs.withIndex()) {
                val result =
                    attemptAcquireForegroundWindowFocus(
                        attemptIndex = attemptIndex,
                        totalAttempts = focusTimeoutsMs.size,
                        focusTimeoutMs = focusTimeoutMs,
                        launchActivity = launchActivity,
                        awaitWindowFocus = awaitWindowFocus,
                        onForegroundReady = onForegroundReady,
                        finishAndAwaitDestroyed = finishAndAwaitDestroyed,
                        activePackageProvider = activePackageProvider,
                        isInterrupted = isInterrupted,
                    )
                when (result) {
                    ForegroundFocusAttemptResult.FOCUSED -> return true
                    ForegroundFocusAttemptResult.FAILED -> return false
                    ForegroundFocusAttemptResult.RETRYABLE_TIMEOUT -> {
                        if (isInterrupted()) {
                            return false
                        }
                        try {
                            clearUiBeforeRetry()
                        } catch (e: InterruptedException) {
                            Thread.currentThread().interrupt()
                            Logger.w(
                                TAG,
                                "Interrupted while clearing UI before foreground retry",
                                e,
                            )
                            return false
                        } catch (e: Exception) {
                            Logger.w(TAG, "Failed to clear device UI before foreground retry", e)
                            return false
                        }
                        if (isInterrupted()) {
                            return false
                        }
                    }
                }
            }
            return false
        }

        private fun attemptAcquireForegroundWindowFocus(
            attemptIndex: Int,
            totalAttempts: Int,
            focusTimeoutMs: Long,
            launchActivity: () -> ForegroundTestActivity,
            awaitWindowFocus: (ForegroundTestActivity, Long) -> Boolean,
            onForegroundReady: (() -> Unit)?,
            finishAndAwaitDestroyed: (ForegroundTestActivity) -> Unit,
            activePackageProvider: () -> String?,
            isInterrupted: () -> Boolean,
        ): ForegroundFocusAttemptResult {
            var activityRef: ForegroundTestActivity? = null
            try {
                val focused =
                    try {
                        activityRef = launchActivity()
                        awaitWindowFocus(activityRef, focusTimeoutMs)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        Logger.w(TAG, "Interrupted while acquiring foreground", e)
                        return ForegroundFocusAttemptResult.FAILED
                    } catch (e: Exception) {
                        Logger.w(TAG, "Fail to get foreground", e)
                        return ForegroundFocusAttemptResult.FAILED
                    }

                if (focused) {
                    onForegroundReady?.invoke()
                    return ForegroundFocusAttemptResult.FOCUSED
                }

                val activePackage =
                    if (isInterrupted()) {
                        null
                    } else {
                        try {
                            activePackageProvider()
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            null
                        } catch (e: Throwable) {
                            if (e is VirtualMachineError) throw e
                            null
                        }
                    }
                if (attemptIndex < totalAttempts - 1 && !isInterrupted()) {
                    Logger.w(
                        TAG,
                        "ForegroundTestActivity did not gain window focus within " +
                            "${focusTimeoutMs}ms on attempt ${attemptIndex + 1}/$totalAttempts " +
                            "(activePackage=$activePackage); clearing UI and retrying",
                    )
                    return ForegroundFocusAttemptResult.RETRYABLE_TIMEOUT
                }
                Logger.w(
                    TAG,
                    "Fail to get foreground: window focus timed out after " +
                        "${focusTimeoutMs}ms on attempt ${attemptIndex + 1}/$totalAttempts " +
                        "(activePackage=$activePackage, interrupted=${isInterrupted()})",
                )
                return ForegroundFocusAttemptResult.FAILED
            } finally {
                activityRef?.let { activity -> finishAndAwaitDestroyed(activity) }
            }
        }

        @Throws(ForegroundOccupiedError::class)
        private fun prepareForegroundActivity(
            instrumentation: Instrumentation,
            device: UiDevice? = null,
            onForegroundReady: (() -> Unit)? = null,
        ) {
            val context = instrumentation.targetContext
            val startIntent =
                Intent(Intent.ACTION_MAIN).apply {
                    setClassName(context.packageName, ForegroundTestActivity::class.java.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

            val foregroundVerified =
                acquireForegroundWindowFocus(
                    launchActivity = {
                        var retryCount = 0
                        var launched: ForegroundTestActivity? = null
                        while (retryCount < 3) {
                            try {
                                launched =
                                    instrumentation.startActivitySync(startIntent)
                                        as ForegroundTestActivity
                                break
                            } catch (e: RuntimeException) {
                                Logger.w(
                                    TAG,
                                    "Failed to launch ForegroundTestActivity on attempt " +
                                        "$retryCount",
                                    e,
                                )
                                retryCount++
                                if (retryCount >= 3) throw e
                                if (Thread.currentThread().isInterrupted) {
                                    throw InterruptedException(
                                        "Interrupted while retrying ForegroundTestActivity launch"
                                    )
                                }
                                clearDeviceUI(instrumentation)
                            }
                        }
                        instrumentation.waitForIdleSync()
                        checkNotNull(launched)
                    },
                    awaitWindowFocus = { activity, timeoutMs ->
                        val focused =
                            try {
                                activity.awaitWindowFocus(timeoutMs)
                            } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                                false
                            }
                        if (focused) {
                            instrumentation.waitForIdleSync()
                        }
                        focused
                    },
                    onForegroundReady = onForegroundReady,
                    finishAndAwaitDestroyed = { activity ->
                        val wasInterrupted = Thread.currentThread().isInterrupted
                        instrumentation.runOnMainSync {
                            if (!activity.isFinishing && !activity.isDestroyed) {
                                activity.finish()
                            }
                        }
                        if (wasInterrupted) {
                            Thread.currentThread().interrupt()
                        }
                        try {
                            if (!activity.awaitDestroyed(FOREGROUND_ACTIVITY_DESTROY_TIMEOUT_MS)) {
                                Logger.w(
                                    TAG,
                                    "Timed out waiting " +
                                        "${FOREGROUND_ACTIVITY_DESTROY_TIMEOUT_MS}ms for " +
                                        "$activity to be destroyed",
                                )
                            }
                            instrumentation.waitForIdleSync()
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            Logger.w(
                                TAG,
                                "Interrupted while waiting for $activity to be destroyed",
                            )
                        }
                    },
                    clearUiBeforeRetry = { clearDeviceUI(instrumentation) },
                    activePackageProvider = {
                        (device ?: runBlocking { getUiDevice(instrumentation) }).currentPackageName
                    },
                )

            if (foregroundVerified) {
                return
            }

            // Throw AssumptionViolatedException to skip the test if not in the CameraX lab
            // environment. The loggable tag will be set when running the CameraX daily testing.
            assumeTrue(ForegroundPackagePolicy.isLabEnvironment())
            throw ForegroundOccupiedError("CameraX_fail_to_start_foreground, model: ${Build.MODEL}")
        }

        internal fun getDefaultDisplayRotation(displayManager: DisplayManager): Int? =
            displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation

        internal fun awaitDefaultDisplayRotation(
            displayManager: DisplayManager,
            expectedRotation: Int = Surface.ROTATION_0,
            timeoutMs: Long = ROTATION_SETTLE_TIMEOUT_MS,
        ): Boolean {
            val initialRotation = getDefaultDisplayRotation(displayManager) ?: return false
            if (initialRotation == expectedRotation) {
                return true
            }
            check(Looper.myLooper() != Looper.getMainLooper()) {
                "awaitDefaultDisplayRotation must not block the main thread"
            }
            val settledLatch = CountDownLatch(1)
            val listener =
                object : DisplayManager.DisplayListener {
                    override fun onDisplayAdded(displayId: Int) {}

                    override fun onDisplayRemoved(displayId: Int) {}

                    override fun onDisplayChanged(displayId: Int) {
                        if (
                            displayId == Display.DEFAULT_DISPLAY &&
                                getDefaultDisplayRotation(displayManager) == expectedRotation
                        ) {
                            settledLatch.countDown()
                        }
                    }
                }
            displayManager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
            try {
                if (getDefaultDisplayRotation(displayManager) == expectedRotation) {
                    return true
                }
                val awaited =
                    try {
                        settledLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return false
                    }
                return awaited || getDefaultDisplayRotation(displayManager) == expectedRotation
            } finally {
                displayManager.unregisterDisplayListener(listener)
            }
        }

        internal fun hasVisibleActivity(monitor: ActivityLifecycleMonitor): Boolean =
            VISIBLE_ACTIVITY_STAGES.any { stage ->
                monitor.getActivitiesInStage(stage).isNotEmpty()
            }

        internal fun awaitTargetActivitiesStopped(
            timeoutMs: Long = TEARDOWN_STOP_TIMEOUT_MS,
            monitor: ActivityLifecycleMonitor = ActivityLifecycleMonitorRegistry.getInstance(),
        ): Boolean {
            check(Looper.myLooper() != Looper.getMainLooper()) {
                "awaitTargetActivitiesStopped must not block the main thread"
            }
            val stoppedLatch = CountDownLatch(1)
            val callback = ActivityLifecycleCallback { _, _ ->
                if (!hasVisibleActivity(monitor)) {
                    stoppedLatch.countDown()
                }
            }
            monitor.addLifecycleCallback(callback)
            try {
                if (
                    !Handler(Looper.getMainLooper()).post {
                        if (!hasVisibleActivity(monitor)) {
                            stoppedLatch.countDown()
                        }
                    }
                ) {
                    return false
                }
                val stopped =
                    try {
                        stoppedLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        false
                    }
                if (!stopped) {
                    Logger.w(
                        TAG,
                        "Target/test Activities did not stop within ${timeoutMs}ms before " +
                            "unfreezing rotation " +
                            "(interrupted=${Thread.currentThread().isInterrupted})",
                    )
                }
                return stopped
            } finally {
                monitor.removeLifecycleCallback(callback)
            }
        }

        @JvmStatic
        @SuppressLint("MissingPermission", "ObsoleteSdkInt")
        @Suppress("DEPRECATION")
        public fun clearDeviceUI(instrumentation: Instrumentation) {
            val device = runBlocking { getUiDevice(instrumentation) }

            try {
                device.wakeUp()
            } catch (_: RemoteException) {}

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                device.pressKeyCode(DISMISS_LOCK_SCREEN_CODE)
            } else {
                try {
                    device.executeShellCommand(ADB_SHELL_DISMISS_KEYGUARD_API23_AND_ABOVE)
                } catch (_: IOException) {}
            }

            try {
                device.executeShellCommand(ADB_SHELL_SCREEN_ALWAYS_ON)
            } catch (_: IOException) {}

            // MIUI/HyperOS custom op OP_BACKGROUND_START_ACTIVITY (10021): allow background
            // activity starts. Also force-stop MIUI's global post-install scanner in lab runs so
            // unsolicited GlobalPackageInstallerActivity popups do not steal foreground focus.
            if (isXiaomiDevice()) {
                for (pkg in
                    setOf(
                        instrumentation.context.packageName,
                        instrumentation.targetContext.packageName,
                    )) {
                    try {
                        device.executeShellCommand(
                            "appops set $pkg $XIAOMI_OP_BACKGROUND_START_ACTIVITY allow"
                        )
                    } catch (_: IOException) {}
                }
                if (ForegroundPackagePolicy.isLabEnvironment()) {
                    try {
                        device.executeShellCommand(
                            ADB_SHELL_FORCE_STOP_MIUI_GLOBAL_PACKAGE_INSTALLER
                        )
                    } catch (_: IOException) {}
                }
            }

            // ColorOS/OxygenOS/Realme UI pre-installed HeyTap App Market can launch unsolicited
            // exported activities (e.g. com.heytap.market/.activity.TranslateActivity) mid-test
            // and steal window focus from the test Activity. Force-stop it in lab environments.
            if (isOplusDevice() && ForegroundPackagePolicy.isLabEnvironment()) {
                try {
                    device.executeShellCommand(ADB_SHELL_FORCE_STOP_HEYTAP_MARKET)
                } catch (_: IOException) {}
            }

            // Some focused system sheets, such as the "Use USB for" sheet on ColorOS and Realme UI,
            // survive returning Home and ACTION_CLOSE_SYSTEM_DIALOGS but are dismissed by Back.
            // This runs before the test Activity is launched and is followed by returning Home, so
            // Back can only close a system window or leave a screen that Home leaves anyway.
            device.pressBack()
            backToHome(instrumentation)

            try {
                device.waitForIdle(UI_STABILIZATION_TIMEOUT_MS)
            } catch (e: IllegalStateException) {
                Logger.d(TAG, "Fail to waitForIdle", e)
            }

            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
                instrumentation.targetContext.sendBroadcast(
                    Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
                )
            } else {
                try {
                    device.executeShellCommand(
                        ADB_SHELL_DISABLE_CAMERA_SENSOR_PRIVACY_API31_AND_ABOVE
                    )
                } catch (_: IOException) {}
                try {
                    device.executeShellCommand(
                        ADB_SHELL_DISABLE_MICROPHONE_SENSOR_PRIVACY_API31_AND_ABOVE
                    )
                } catch (_: IOException) {}
                try {
                    val currentUser = device.executeShellCommand("am get-current-user").trim()
                    if (currentUser.isNotEmpty() && currentUser != "0") {
                        device.executeShellCommand("cmd sensor_privacy disable $currentUser camera")
                        device.executeShellCommand(
                            "cmd sensor_privacy disable $currentUser microphone"
                        )
                    }
                } catch (_: IOException) {}
            }

            dismissForeignSystemErrorDialogs(
                device = device,
                protectedPackages =
                    setOf(
                        instrumentation.context.packageName,
                        instrumentation.targetContext.packageName,
                    ),
            )
        }

        /**
         * Dismisses pre-existing non-cancelable system ANR/crash dialogs belonging to unrelated
         * background apps so they do not hold window focus above test or benchmark Activities.
         *
         * In MobileHarness lab environments (`Log.isLoggable("MH", Log.DEBUG)`), clicks
         * `android:id/aerr_close` when safe and falls back to `am force-stop <pkg>` when dialog
         * buttons are unavailable, clicking fails or does not clear window focus, a protected error
         * dialog coexists in the window dump, or window state cannot be confirmed. Outside the lab,
         * clicks `android:id/aerr_wait` for ANR dialogs (to avoid killing a user's live app) and
         * `android:id/aerr_close` for crash dialogs, and never runs `am force-stop`. Unidentified
         * dialogs and dialogs from core system, GMS, test-runner, `androidx.camera.*`, and
         * caller-specified [protectedPackages] are left intact; protected dialogs are logged as a
         * warning.
         *
         * @param device The [UiDevice] used to inspect window focus and dismiss dialogs.
         * @param protectedPackages Additional package names (exact or dot-separated subpackages)
         *   whose error dialogs must not be dismissed, such as the target package under test or
         *   benchmark.
         */
        @JvmStatic
        @JvmOverloads
        public fun dismissForeignSystemErrorDialogs(
            device: UiDevice,
            protectedPackages: Set<String> = emptySet(),
        ) {
            SystemErrorDialogDismisser.dismiss(device, protectedPackages)
        }

        internal suspend fun getUiDevice(instrumentation: Instrumentation): UiDevice {
            var lastException: Exception? = null
            for (i in 0 until 3) {
                try {
                    // Try to trigger connection by accessing uiAutomation
                    instrumentation.uiAutomation
                    return UiDevice.getInstance(instrumentation)
                } catch (e: IllegalStateException) {
                    lastException = e
                    Logger.w(TAG, "Failed to get UiDevice instance, attempt ${i + 1}", e)
                    if (i < 2) {
                        delay(500)
                    }
                }
            }
            throw IllegalStateException("Failed to get UiDevice after retries", lastException)
        }

        internal fun isInstrumentationInvokerActivity(activityClassName: String): Boolean =
            activityClassName.startsWith(INSTRUMENTATION_ACTIVITY_INVOKER_PREFIX)

        private fun handlePotentialForegroundTheft(
            testError: Throwable,
            instrumentation: Instrumentation,
            device: UiDevice,
            launcherPackage: String?,
            recordedOccupierPackage: String?,
        ): Throwable {
            if (isNonRemappable(testError)) {
                return testError
            }
            val currentPackage =
                recordedOccupierPackage
                    ?: try {
                        device.currentPackageName
                    } catch (t: Throwable) {
                        Logger.d(TAG, "Failed to query currentPackageName after test failure", t)
                        null
                    }
            return mapFailureOnForegroundLoss(
                testError = testError,
                currentPackage = currentPackage,
                testPackage = instrumentation.context.packageName,
                targetPackage = instrumentation.targetContext.packageName,
                launcherPackage = launcherPackage,
                isLabEnvironment = ForegroundPackagePolicy.isLabEnvironment(),
                onForceStopPackage = { pkg -> device.executeShellCommand("am force-stop $pkg") },
            )
        }

        internal fun mapFailureOnForegroundLoss(
            testError: Throwable,
            currentPackage: String?,
            testPackage: String,
            targetPackage: String,
            launcherPackage: String?,
            isLabEnvironment: Boolean,
            onForceStopPackage: (String) -> Unit,
        ): Throwable {
            if (isNonRemappable(testError)) {
                return testError
            }
            if (
                !isForeignForegroundPackage(
                    currentPackage = currentPackage,
                    testPackage = testPackage,
                    targetPackage = targetPackage,
                    launcherPackage = launcherPackage,
                )
            ) {
                return testError
            }
            val occupierPkg = currentPackage!!
            Logger.w(
                TAG,
                "Test failed while foreign package '$occupierPkg' occupied the foreground",
                testError,
            )
            if (
                isLabEnvironment &&
                    ForegroundPackagePolicy.isSafePackageName(occupierPkg) &&
                    occupierPkg !in ForegroundPackagePolicy.NEVER_FORCE_STOP_PACKAGES
            ) {
                try {
                    onForceStopPackage(occupierPkg)
                } catch (e: Exception) {
                    Logger.w(TAG, "Failed to force-stop foreground occupier $occupierPkg", e)
                }
            }
            val message =
                "CameraX_fail_to_start_foreground (occupied by $occupierPkg), model: ${Build.MODEL}"
            return if (isLabEnvironment) {
                ForegroundOccupiedError(message, testError)
            } else {
                AssumptionViolatedException(message, testError)
            }
        }

        @Suppress("DEPRECATION")
        internal fun isNonRemappable(testError: Throwable): Boolean =
            testError is ForegroundOccupiedError ||
                testError is AssumptionViolatedException ||
                testError is org.junit.internal.AssumptionViolatedException ||
                testError is VirtualMachineError

        internal fun isForeignForegroundPackage(
            currentPackage: String?,
            testPackage: String,
            targetPackage: String,
            launcherPackage: String?,
        ): Boolean {
            if (currentPackage.isNullOrBlank()) {
                return false
            }
            if (
                currentPackage == testPackage ||
                    currentPackage == targetPackage ||
                    currentPackage == launcherPackage ||
                    currentPackage in ForegroundPackagePolicy.SYSTEM_ALLOWED_FOREGROUND_PACKAGES
            ) {
                return false
            }
            if (
                currentPackage.startsWith("androidx.camera.") ||
                    currentPackage.startsWith("androidx.test.")
            ) {
                return false
            }
            if (
                currentPackage.contains("launcher", ignoreCase = true) ||
                    currentPackage.endsWith(".home", ignoreCase = true) ||
                    currentPackage.contains(".home.", ignoreCase = true) ||
                    currentPackage.contains("permissioncontroller", ignoreCase = true)
            ) {
                return false
            }
            return true
        }

        internal fun isOplusDevice(
            manufacturer: String = Build.MANUFACTURER,
            brand: String = Build.BRAND,
        ): Boolean =
            manufacturer.equals("OPPO", ignoreCase = true) ||
                manufacturer.equals("OnePlus", ignoreCase = true) ||
                manufacturer.equals("Realme", ignoreCase = true) ||
                brand.equals("OPPO", ignoreCase = true) ||
                brand.equals("OnePlus", ignoreCase = true) ||
                brand.equals("Realme", ignoreCase = true)

        private fun isXiaomiDevice(): Boolean =
            Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
                Build.BRAND.equals("Xiaomi", ignoreCase = true) ||
                Build.BRAND.equals("Redmi", ignoreCase = true) ||
                Build.BRAND.equals("Poco", ignoreCase = true)
    }
}
