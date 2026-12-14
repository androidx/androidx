/*
 * Copyright 2023 The Android Open Source Project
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

@file:Suppress("DEPRECATION")

package androidx.compose.ui.test

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.node.RootForTest.UncaughtExceptionHandler
import androidx.compose.ui.platform.InfiniteAnimationPolicy
import androidx.compose.ui.platform.TestMode
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeRootRegistry.OnRegistrationChangedListener
import androidx.compose.ui.test.failure.FailurePipelineRunner
import androidx.compose.ui.test.snapshots.StateIntegrityRegistry
import androidx.compose.ui.unit.Density
import androidx.compose.ui.util.fastAny
import androidx.core.os.HandlerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.PrintStream
import java.io.PrintWriter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@ExperimentalTestApi
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with suspend block, runTextContext, testTimeout",
)
@JvmName("runComposeUiTest")
public fun runComposeUiTestNonSuspendingLambda(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    block: ComposeUiTest.() -> Unit,
) {
    runAndroidComposeUiTest(
        activityClass = ComponentActivity::class.java,
        effectContext = effectContext,
        runTestContext = EmptyCoroutineContext,
        testTimeout = Duration.INFINITE,
    ) {
        block()
    }
}

@ExperimentalTestApi
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with suspend block, runTextContext, testTimeout",
)
@JvmName("runAndroidComposeUiTest")
public fun <A : ComponentActivity> runAndroidComposeUiTestNonSuspendingLambda(
    activityClass: Class<A>,
    effectContext: CoroutineContext = EmptyCoroutineContext,
    block: AndroidComposeUiTest<A>.() -> Unit,
) {
    runAndroidComposeUiTest(
        activityClass = activityClass,
        effectContext = effectContext,
        runTestContext = EmptyCoroutineContext,
        testTimeout = Duration.INFINITE,
    ) {
        block()
    }
}

@ExperimentalTestApi
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with suspend block, runTextContext, testTimeout",
)
@JvmName("runAndroidComposeUiTest")
public inline fun <reified A : ComponentActivity> runAndroidComposeUiTestNonSuspendingLambda(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    noinline block: AndroidComposeUiTest<A>.() -> Unit,
) {
    runAndroidComposeUiTest(
        activityClass = A::class.java,
        effectContext = effectContext,
        runTestContext = EmptyCoroutineContext,
        testTimeout = Duration.INFINITE,
    ) {
        block()
    }
}

@ExperimentalTestApi
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with runTextContext and testTimeout",
)
@JvmName("AndroidComposeUiTestEnvironment")
public fun <A : ComponentActivity> AndroidComposeUiTestEnvironmentNoSuspendingLambda(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    activityProvider: () -> A?,
): AndroidComposeUiTestEnvironment<A> {
    return AndroidComposeUiTestEnvironment(
        effectContext,
        EmptyCoroutineContext,
        Duration.INFINITE,
        activityProvider,
    )
}

/**
 * Sets up the test environment, runs the given [test][block] and then tears down the test
 * environment. Use the methods on [ComposeUiTest] in the test to find Compose content and make
 * assertions on it. If you need access to platform specific elements (such as the Activity on
 * Android), use one of the platform specific variants of this method, e.g.
 * [runAndroidComposeUiTest] on Android.
 *
 * Implementations of this method will launch a Compose host (such as an Activity on Android) for
 * you. If your test needs to launch its own host, use a platform specific variant that doesn't
 * launch anything for you (if available), e.g. [runEmptyComposeUiTest] on Android. Always make sure
 * that the Compose content is set during execution of the [test lambda][block] so the test
 * framework is aware of the content. Whether you need to launch the host from within the test
 * lambda as well depends on the platform.
 *
 * Keeping a reference to the [ComposeUiTest] outside of this function is an error. Also avoid using
 * [androidx.compose.ui.test.junit4.ComposeTestRule] (e.g., createComposeRule) inside
 * [runComposeUiTest][block] or any of their respective variants. Since these APIs independently
 * manage the test environment, mixing them may lead to unexpected behavior.
 *
 * @sample androidx.compose.ui.test.samples.RunComposeUiTestSample
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 * @param runTestContext The [CoroutineContext] used to create the context to run the test [block].
 *   By default [block] will run using [kotlinx.coroutines.test.StandardTestDispatcher].
 *   [runTestContext] and [effectContext] must not share [TestCoroutineScheduler].
 * @param testTimeout The [Duration] within which the test is expected to complete, otherwise a
 *   platform specific timeout exception will be thrown.
 * @param block The suspendable test body.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.runComposeUiTest` instead. The v2 APIs align with " +
            "standard coroutine behavior by queuing tasks rather than executing them " +
            "immediately. Tests relying on immediate execution may require explicit " +
            "synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("RedundantUnitReturnType")
@ExperimentalTestApi
public actual fun runComposeUiTest(
    effectContext: CoroutineContext,
    runTestContext: CoroutineContext,
    testTimeout: Duration,
    block: suspend ComposeUiTest.() -> Unit,
): TestResult {
    return runAndroidComposeUiTest(
        ComponentActivity::class.java,
        effectContext,
        runTestContext,
        testTimeout,
        block,
    )
}

/**
 * Variant of [runComposeUiTest] that allows you to specify which Activity should be launched. Be
 * aware that if the Activity [sets content][androidx.activity.compose.setContent] during its
 * launch, you cannot use [setContent][ComposeUiTest.setContent] on the ComposeUiTest anymore as
 * this would override the content and can lead to subtle bugs.
 *
 * Avoid using [androidx.compose.ui.test.junit4.ComposeTestRule] (e.g., createComposeRule) inside
 * [runAndroidComposeUiTest][block] or any of their respective variants. Since these APIs
 * independently manage the test environment, mixing them may lead to unexpected behavior.
 *
 * @param A The Activity type to be launched, which typically (but not necessarily) hosts the
 *   Compose content
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 * @param runTestContext The [CoroutineContext] used to create the context to run the test [block].
 *   By default [block] will run using [kotlinx.coroutines.test.StandardTestDispatcher].
 *   [runTestContext] and [effectContext] must not share [TestCoroutineScheduler].
 * @param testTimeout The [Duration] within which the test is expected to complete, otherwise a
 *   platform specific timeout exception will be thrown.
 * @param block The test function.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.runAndroidComposeUiTest` instead. The v2 APIs align with " +
            "standard coroutine behavior by queuing tasks rather than executing them " +
            "immediately. Tests relying on immediate execution may require explicit " +
            "synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("RedundantUnitReturnType")
@ExperimentalTestApi
public inline fun <reified A : ComponentActivity> runAndroidComposeUiTest(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    runTestContext: CoroutineContext = EmptyCoroutineContext,
    testTimeout: Duration = 60.seconds,
    noinline block: suspend AndroidComposeUiTest<A>.() -> Unit,
): TestResult {
    return runAndroidComposeUiTest(A::class.java, effectContext, runTestContext, testTimeout, block)
}

/**
 * Variant of [runComposeUiTest] that allows you to specify which Activity should be launched. Be
 * aware that if the Activity [sets content][androidx.activity.compose.setContent] during its
 * launch, you cannot use [setContent][ComposeUiTest.setContent] on the ComposeUiTest anymore as
 * this would override the content and can lead to subtle bugs.
 *
 * Avoid using [androidx.compose.ui.test.junit4.ComposeTestRule] (e.g., createComposeRule) inside
 * [runAndroidComposeUiTest][block] or any of their respective variants. Since these APIs
 * independently manage the test environment, mixing them may lead to unexpected behavior.
 *
 * @param A The Activity type to be launched, which typically (but not necessarily) hosts the
 *   Compose content
 * @param activityClass The [Class] of the Activity type to be launched, corresponding to [A].
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 * @param runTestContext The [CoroutineContext] used to create the context to run the test [block].
 *   By default [block] will run using [kotlinx.coroutines.test.StandardTestDispatcher].
 *   [runTestContext] and [effectContext] must not share [TestCoroutineScheduler].
 * @param testTimeout The [Duration] within which the test is expected to complete, otherwise a
 *   platform specific timeout exception will be thrown.
 * @param block The test function.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.runAndroidComposeUiTest` instead. " +
            "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
            "which aligns with standard coroutine behavior by queuing tasks rather than " +
            "executing them immediately. Tests relying on immediate execution may require " +
            "explicit synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("RedundantUnitReturnType")
@ExperimentalTestApi
public fun <A : ComponentActivity> runAndroidComposeUiTest(
    activityClass: Class<A>,
    effectContext: CoroutineContext = EmptyCoroutineContext,
    runTestContext: CoroutineContext = EmptyCoroutineContext,
    testTimeout: Duration = 60.seconds,
    block: suspend AndroidComposeUiTest<A>.() -> Unit,
): TestResult {
    // Don't start the scenario now, wait until we're inside runTest { },
    // in case the Activity's onCreate/Start/Resume calls setContent
    var scenario: ActivityScenario<A>? = null
    val environment =
        AndroidComposeUiTestEnvironment(
            effectContext = effectContext,
            runTestContext = runTestContext,
            testTimeout = testTimeout,
        ) {
            requireNotNull(scenario) {
                    "ActivityScenario has not yet been launched, or has already finished. Make sure that " +
                        "any call to ComposeUiTest.setContent() and AndroidComposeUiTest.getActivity() " +
                        "is made within the lambda passed to AndroidComposeUiTestEnvironment.runTest()"
                }
                .getActivity()
        }
    try {
        return environment.runTest {
            scenario = ActivityScenario.launch(activityClass)
            var blockException: Throwable? = null
            try {
                // Run the test
                block()
                // Surface any coroutine / recomposer errors before ActivityScenario closes
                environment.checkPendingExceptions()
            } catch (t: Throwable) {
                blockException = t
            }

            // Handle test failure before ActivityScenario closes
            blockException?.let { environment.handleTestFailureAndRethrow(it) }
        }
    } finally {
        // Close the scenario outside runTest to avoid getting stuck.
        //
        // ActivityScenario.close() calls Instrumentation.waitForIdleSync(), which would time out
        // if there is an infinite self-invalidating measure, layout, or draw loop. If the
        // Compose content was set through the test's setContent method, it will remove the
        // AndroidComposeView from the view hierarchy which breaks this loop, which is why we
        // call close() outside the runTest lambda. This will not help if the content is not set
        // through the test's setContent method though, in which case we'll still time out here.
        scenario?.close()
    }
}

/**
 * Variant of [runComposeUiTest] that does not launch an Activity to host Compose content in and
 * thus acts as an "empty shell". Use this if you need to have control over the timing and method of
 * launching the Activity, for example when you want to launch it with a custom Intent, or if you
 * have a complex test setup.
 *
 * When using this method, calling [ComposeUiTest.setContent] will throw an IllegalStateException.
 * Instead, you'll have to set the content in the Activity that you have launched yourself, either
 * directly on the Activity or on an [androidx.compose.ui.platform.AbstractComposeView]. You will
 * need to do this from within the [test lambda][block], or the test framework will not be able to
 * find the content.
 *
 * Avoid using [androidx.compose.ui.test.junit4.ComposeTestRule] (e.g., createComposeRule) inside
 * [runEmptyComposeUiTest][block] or any of their respective variants. Since these APIs
 * independently manage the test environment, mixing them may lead to unexpected behavior.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.runEmptyComposeUiTest` instead. The v2 APIs align with " +
            "standard coroutine behavior by queuing tasks rather than executing them " +
            "immediately. Tests relying on immediate execution may require explicit " +
            "synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("RedundantUnitReturnType")
@ExperimentalTestApi
public fun runEmptyComposeUiTest(block: ComposeUiTest.() -> Unit): TestResult {
    return AndroidComposeUiTestEnvironment {
            error(
                "runEmptyComposeUiTest {} does not provide an Activity to set Compose content in. " +
                    "Launch and use the Activity yourself within the lambda passed to " +
                    "runEmptyComposeUiTest {}, or use runAndroidComposeUiTest {}"
            )
        }
        .runTest(block)
}

/**
 * Variant of [ComposeUiTest] for when you want to have access the current [activity] of type [A].
 * The activity might not always be available, for example if the test navigates to another
 * activity. In such cases, [activity] will return `null`.
 *
 * An instance of [AndroidComposeUiTest] can be obtained by calling [runAndroidComposeUiTest], the
 * argument to which will have it as the receiver scope.
 *
 * Note that any Compose content can be found and tested, regardless if it is hosted by [activity]
 * or not. What is important, is that the content is set _during_ the lambda passed to
 * [runAndroidComposeUiTest] (not before, and not after), and that the activity that is actually
 * hosting the Compose content is in resumed state.
 *
 * @param A The Activity type to be interacted with, which typically (but not necessarily) is the
 *   activity that was launched and hosts the Compose content
 */
public sealed interface AndroidComposeUiTest<A : ComponentActivity> :
    ComposeUiTest, IdlingResourceOwner {
    /**
     * Returns the current activity of type [A] used in this [ComposeUiTest]. If no such activity is
     * available, for example if you've navigated to a different activity and the original host has
     * now been destroyed, this will return `null`.
     *
     * Note that you should never hold on to a reference to the Activity, always use [activity] to
     * interact with the Activity.
     */
    public val activity: A?

    /**
     * Sets the [ComposeAccessibilityValidator] to perform the accessibility checks with. Providing
     * `null` means disabling the accessibility checks
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setComposeAccessibilityValidator(validator: ComposeAccessibilityValidator?)
}

/**
 * Creates an [AndroidComposeUiTestEnvironment] that retrieves the
 * [host Activity][AndroidComposeUiTest.activity] by delegating to the given [activityProvider]. Use
 * this if you need to launch an Activity in a way that is not compatible with any of the existing
 * [runComposeUiTest], [runAndroidComposeUiTest], or [runEmptyComposeUiTest] methods.
 *
 * Valid use cases include, but are not limited to, creating your own JUnit test rule that
 * implements [AndroidComposeUiTest] by delegating to [AndroidComposeUiTestEnvironment.test]. See
 * [AndroidComposeTestRule][androidx.compose.ui.test.junit4.AndroidComposeTestRule] for a reference
 * implementation.
 *
 * The [activityProvider] is called every time [activity][AndroidComposeUiTest.activity] is called,
 * which in turn is called when [setContent][ComposeUiTest.setContent] is called.
 *
 * The most common implementation of an [activityProvider] retrieves the activity from a backing
 * [ActivityScenario] (that the caller launches _within_ the lambda passed to [runTest]), but one is
 * not limited to this pattern.
 *
 * @param activityProvider A lambda that should return the current Activity instance of type [A], if
 *   it is available. If it is not available, it should return `null`.
 * @param A The Activity type to be interacted with, which typically (but not necessarily) is the
 *   activity that was launched and hosts the Compose content.
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 * @param runTestContext The [CoroutineContext] used to create the context to run the test. By
 *   default it will run using [kotlinx.coroutines.test.StandardTestDispatcher]. [runTestContext]
 *   and [effectContext] must not share [TestCoroutineScheduler].
 * @param testTimeout The [Duration] within which the test is expected to complete, otherwise a
 *   platform specific timeout exception will be thrown.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.AndroidComposeUiTestEnvironment` instead. The v2 APIs align with " +
            "standard coroutine behavior by queuing tasks rather than executing them " +
            "immediately. Tests relying on immediate execution may require explicit " +
            "synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@ExperimentalTestApi
public fun <A : ComponentActivity> AndroidComposeUiTestEnvironment(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    runTestContext: CoroutineContext = EmptyCoroutineContext,
    testTimeout: Duration = 60.seconds,
    activityProvider: () -> A?,
): AndroidComposeUiTestEnvironment<A> {
    return object :
        AndroidComposeUiTestEnvironment<A>(
            config =
                ComposeUiTestConfig(
                    effectContext = effectContext,
                    runTestContext = runTestContext,
                    testTimeout = testTimeout,
                ),
            useStandardTestDispatcherForComposition = false,
            enforceInputModeFromConfig = false,
        ) {
        override val activity: A?
            get() = activityProvider.invoke()
    }
}

/**
 * A test environment that can [run tests][runTest] using the [test receiver scope][test]. Note that
 * some of the properties and methods on [test] will only work during the call to [runTest], as they
 * require that the environment has been set up.
 *
 * If the [ComposeUiTestConfig.effectContext] contains a [TestDispatcher], that dispatcher will be
 * used to run composition, and its [TestCoroutineScheduler] will be used to construct the
 * [MainTestClock]. If the `effectContext` does not contain a `TestDispatcher`, a
 * [StandardTestDispatcher] will be created for `androidx.compose.ui.test.v2.*` APIs; otherwise, an
 * [UnconfinedTestDispatcher] will be created. In both cases, the `TestCoroutineScheduler` from the
 * `effectContext` will be used if present.
 *
 * @param A The Activity type to be interacted with, which typically (but not necessarily) is the
 *   activity that was launched and hosts the Compose content.
 * @param config The [ComposeUiTestConfig] used to set up the test environment, providing control
 *   over the [CoroutineContext] used for composition, the test timeout, and other
 *   environment-specific settings.
 */
// Added OptIn(ExperimentalTestApi::class) for TestMonotonicFrameClock.
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
public abstract class AndroidComposeUiTestEnvironment<A : ComponentActivity>
internal constructor(
    private val config: ComposeUiTestConfig,
    private val enforceInputModeFromConfig: Boolean = false,
    private val useStandardTestDispatcherForComposition: Boolean,
) {

    @Suppress("unused") public constructor() : this(EmptyCoroutineContext)

    /**
     * A test environment that can [run tests][runTest] using the [test receiver scope][test]. Note
     * that some of the properties and methods on [test] will only work during the call to
     * [runTest], as they require that the environment has been set up.
     *
     * If the [ComposeUiTestConfig.effectContext] contains a [TestDispatcher], that dispatcher will
     * be used to run composition, and its [TestCoroutineScheduler] will be used to construct the
     * [MainTestClock]. If the `effectContext` does not contain a `TestDispatcher`, a
     * [StandardTestDispatcher] will be created for `androidx.compose.ui.test.v2.*` APIs; otherwise,
     * an [UnconfinedTestDispatcher] will be created. In both cases, the `TestCoroutineScheduler`
     * from the `effectContext` will be used if present.
     *
     * @param effectContext The [CoroutineContext] used to run the composition. The context for
     *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
     *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
     *   used for composition and the [MainTestClock].
     */
    @Suppress("unused")
    public constructor(
        effectContext: CoroutineContext = EmptyCoroutineContext
    ) : this(effectContext, EmptyCoroutineContext, 60.seconds)

    /**
     * A test environment that can [run tests][runTest] using the [test receiver scope][test]. Note
     * that some of the properties and methods on [test] will only work during the call to
     * [runTest], as they require that the environment has been set up.
     *
     * If the [effectContext] contains a [TestDispatcher], that dispatcher will be used to run
     * composition, and its [TestCoroutineScheduler] will be used to construct the [MainTestClock].
     * If the `effectContext` does not contain a `TestDispatcher`, a [StandardTestDispatcher] will
     * be created for `androidx.compose.ui.test.v2.*` APIs; otherwise, an [UnconfinedTestDispatcher]
     * will be created. In both cases, the `TestCoroutineScheduler` from the `effectContext` will be
     * used if present.
     *
     * @param effectContext The [CoroutineContext] used to run the composition. The context for
     *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
     *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
     *   used for composition and the [MainTestClock].
     * @param runTestContext The [CoroutineContext] used to create the context to run the test. By
     *   default, it will run using [kotlinx.coroutines.test.StandardTestDispatcher].
     *   [runTestContext] and [effectContext] must not share [TestCoroutineScheduler].
     * @param testTimeout The [Duration] within which the test is expected to complete, otherwise a
     *   platform specific timeout exception will be thrown.
     */
    public constructor(
        effectContext: CoroutineContext = EmptyCoroutineContext,
        runTestContext: CoroutineContext = EmptyCoroutineContext,
        testTimeout: Duration = 60.seconds,
    ) : this(
        ComposeUiTestConfig(effectContext, runTestContext, testTimeout),
        enforceInputModeFromConfig = false,
        useStandardTestDispatcherForComposition = true,
    )

    public constructor(
        config: ComposeUiTestConfig
    ) : this(
        config = config,
        enforceInputModeFromConfig = true,
        useStandardTestDispatcherForComposition = true,
    )

    /**
     * Returns the current host activity of type [A]. If no such activity is available, for example
     * if you've navigated to a different activity and the original host has now been destroyed,
     * this will return `null`.
     */
    protected abstract val activity: A?

    @OptIn(InternalTestApi::class)
    private val idlingResourceRegistry =
        IdlingResourceRegistry(
            pollDispatcher =
                HandlerCompat.createAsync(Looper.getMainLooper()).asCoroutineDispatcher().immediate
        )

    internal val composeRootRegistry = ComposeRootRegistry()

    private val failurePipelineRunner = FailurePipelineRunner(config)

    private val stateIntegrityRegistry =
        StateIntegrityRegistry(::withSnapshotApplyGuard, ::sendApplyNotificationsOnUiThread)
    // Whether runOnEachSnapshotApply blocks are running on the current thread
    private val isInSnapshotApplyBlock = ThreadLocal<Boolean>()
    private val mainClockImpl: MainTestClockImpl
    private lateinit var composeIdlingResource: ComposeIdlingResource
    private var idlingStrategy: IdlingStrategy = EspressoLink(idlingResourceRegistry)

    private val mainChoreographer by lazy { runOnUiThread { Choreographer.getInstance() } }

    private lateinit var recomposer: Recomposer

    private val customTestDispatcher: TestDispatcher? =
        config.effectContext[ContinuationInterceptor] as? TestDispatcher

    /**
     * We can only accept a TestDispatcher here because we need to access its scheduler. Use the
     * TestDispatcher if it is provided in the effectContext Otherwise, use the
     * TestCoroutineScheduler if it is provided
     */
    private val compositionCoroutineDispatcher: TestDispatcher =
        customTestDispatcher
            ?: config.createDefaultTestDispatcher(useStandardTestDispatcherForComposition)

    private val frameClockCoroutineScope = TestScope(compositionCoroutineDispatcher)
    private lateinit var recomposerCoroutineScope: CoroutineScope
    private val coroutineExceptionHandler =
        UncaughtExceptionHandler(config.effectContext[CoroutineExceptionHandler])

    private val frameClock: TestMonotonicFrameClock
    private val recomposerContinuationInterceptor: ApplyingContinuationInterceptor
    private val infiniteAnimationPolicy: InfiniteAnimationPolicy
    private val combinedRunTestCoroutineContext: CoroutineContext

    private var pendingThrowable: Throwable? = null

    init {
        frameClock =
            TestMonotonicFrameClock(
                frameClockCoroutineScope,
                // This callback will get run at the same time, relative to frame callbacks and
                // coroutine resumptions, as the Choreographer's perform traversal frame, where it
                // runs
                // layout and draw passes. We use it to run layout passes manually when executing
                // frames
                // during a waitForIdle, during which the Choreographer isn't in control.
                onPerformTraversals = {
                    composeRootRegistry.getRegisteredComposeRoots().forEach {
                        it.measureAndLayoutForTest()
                    }
                },
            )
        // The applying interceptor needs to be the outermost wrapper since TestMonotonicFrameClock
        // will not delegate if the dispatcher dispatch is not needed at the time of intercept.
        recomposerContinuationInterceptor =
            ApplyingContinuationInterceptor(frameClock.continuationInterceptor)

        mainClockImpl =
            MainTestClockImpl(
                scheduler = compositionCoroutineDispatcher.scheduler,
                frameClock = frameClock,
                isStandardTestDispatcherSupportEnabled = useStandardTestDispatcherForComposition,
            )

        infiniteAnimationPolicy =
            object : InfiniteAnimationPolicy {
                override suspend fun <R> onInfiniteOperation(block: suspend () -> R): R {
                    if (mainClockImpl.autoAdvance) {
                        throw CancellationException("Infinite animations are disabled on tests")
                    }
                    return block()
                }
            }

        createRecomposer()

        @OptIn(kotlin.ExperimentalStdlibApi::class)
        val testDispatcher =
            config.runTestContext[CoroutineDispatcher] as? TestDispatcher
                ?: StandardTestDispatcher()

        combinedRunTestCoroutineContext =
            recomposer.effectCoroutineContext
                .minusKey(CoroutineExceptionHandler.Key)
                .minusKey(Job.Key)
                .minusKey(TestCoroutineScheduler.Key)
                .plus(config.runTestContext)
                .plus(testDispatcher)
    }

    private fun createRecomposer() {
        recomposerCoroutineScope =
            CoroutineScope(
                // A TestMode in config.effectContext replaces this one.
                TestMode.Default +
                    config.effectContext +
                    recomposerContinuationInterceptor +
                    frameClock +
                    infiniteAnimationPolicy +
                    coroutineExceptionHandler +
                    Job()
            )
        recomposer = Recomposer(recomposerCoroutineScope.coroutineContext)

        composeIdlingResource =
            ComposeIdlingResource(
                composeRootRegistry,
                mainClockImpl,
                recomposer,
                useStandardTestDispatcherForComposition,
            )
    }

    /**
     * Recreates the [CoroutineContext] associated with Compose being cancelled. This happens when
     * an app moves from a regular ("Full screen") view of the app to a "Pop up" view AND certain
     * properties in the manifest's `android:configChanges` are set to prevent a full tear down of
     * the app. This is a somewhat rare case (see issuetracker.google.com/issues/309326720 for more
     * details).
     *
     * It does this by canceling the existing Recomposer and creates a new Recomposer (including a
     * new recomposer coroutine scope for that new Recomposer) and a new [ComposeIdlingResource].
     *
     * To see full test:
     * `click_viewAddedAndRemovedWithRecomposerCancelledAndRecreated_clickStillWorks`
     */
    public fun cancelAndRecreateRecomposer() {
        recomposer.cancel()
        createRecomposer()
    }

    internal val testReceiverScope = AndroidComposeUiTestImpl()
    private val testOwner = AndroidTestOwner()
    private val testContext = TestContext(testOwner, config.boundsAssertionTolerance)

    /**
     * The receiver scope of the test passed to [runTest]. Note that some of the properties and
     * methods will only work during the call to [runTest], as they require that the environment has
     * been set up.
     */
    public val test: AndroidComposeUiTest<A> = testReceiverScope

    @Deprecated(
        level = DeprecationLevel.HIDDEN,
        message = "Replace with the same function, but with suspend block",
    )
    @JvmName("runTest") // for binary compatibility
    public fun <R> runTestNonSuspendingLambda(block: AndroidComposeUiTest<A>.() -> R?): R? {
        var result: R? = null
        runTest { result = block() }
        return result
    }

    /**
     * Checks if there are any pending uncaught coroutine, recomposition or
     * [runOnEachSnapshotApply][ComposeUiTest.runOnEachSnapshotApply] exceptions.
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun checkPendingExceptions() {
        throwPendingException()
        coroutineExceptionHandler.throwUncaught()
        stateIntegrityRegistry.throwIfFailed()
    }

    /**
     * Runs the test failure pipeline and rethrows the given [throwable].
     *
     * @param throwable error that caused the test failure
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun handleTestFailureAndRethrow(throwable: Throwable): Nothing {
        failurePipelineRunner.runPipeline(
            throwable = throwable,
            composeRoots = composeRootRegistry.getCurrentOrPreTearDownRoots(),
        )
    }

    /**
     * Runs the given [block], setting up all test hooks before running the test and tearing them
     * down after running the test.
     */
    @Suppress("RedundantUnitReturnType")
    public fun <R> runTest(block: suspend AndroidComposeUiTest<A>.() -> R): TestResult {
        try {
            return kotlinx.coroutines.test.runTest(
                context = combinedRunTestCoroutineContext,
                timeout = config.testTimeout,
            ) {
                if (HasRobolectricFingerprint) {
                    idlingStrategy =
                        RobolectricIdlingStrategy(
                            composeRootRegistry,
                            composeIdlingResource,
                            idlingResourceRegistry,
                        )
                }
                // Need to await quiescence before registering our ComposeIdlingResource because
                // the host activity might still be launching. If it is going to set compose
                // content, we want that to happen before we install our hooks to avoid a race.
                idlingStrategy.runUntilIdle()

                composeRootRegistry.withRegistry {
                    idlingResourceRegistry.withRegistry {
                        idlingStrategy.withStrategy {
                            withTestCoroutines {
                                withWindowRecomposer {
                                    withComposeIdlingResource {
                                        withConfiguredInputMode {
                                            stateIntegrityRegistry.withRegistry {
                                                val _ = testReceiverScope.block()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (throwable: Throwable) {
            handleTestFailureAndRethrow(throwable)
        } finally {
            composeRootRegistry.clearRegisteredComposeRootsBeforeTearDown()
        }
    }

    private inline fun <R> withConfiguredInputMode(block: () -> R): R {
        if (!enforceInputModeFromConfig) {
            return block()
        }

        try {
            setInputMode(config.inputMode)
            return block()
        } finally {
            resetInputMode()
        }
    }

    /**
     * Applies the [InputMode] specified in the [ComposeUiTestConfig] to the
     * [android.app.Instrumentation].
     */
    private fun setInputMode(inputMode: InputMode) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (inputMode == InputMode.Touch) {
            instrumentation.setInTouchMode(true)
        } else {
            instrumentation.setInTouchMode(false)
        }
    }

    /**
     * Resets the [android.app.Instrumentation] input mode to the system default, effectively
     * reverting the input mode specified in the test configuration [ComposeUiTestConfig].
     */
    private fun resetInputMode() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (Build.VERSION.SDK_INT < 33) {
            instrumentation.setInTouchMode(true)
        } else {
            instrumentation.resetInTouchMode()
        }
    }

    private fun waitForIdle(atLeastOneRootExpected: Boolean) {
        checkNotInSnapshotApplyBlock()
        // First wait until we have a compose root (in case an Activity is being started)
        composeRootRegistry.waitForComposeRoots(atLeastOneRootExpected)
        // Then await composition(s)
        idlingStrategy.runUntilIdle()
        throwPendingException()
        // Then wait for the next frame to ensure any scheduled drawing has completed
        waitForNextChoreographerFrame()
        // Check if a coroutine threw an uncaught exception
        coroutineExceptionHandler.throwUncaught()
        // Check if a runOnEachSnapshotApply block failed
        stateIntegrityRegistry.throwIfFailed()
    }

    private fun waitForNextChoreographerFrame() {
        val anyRootAttached =
            composeRootRegistry.getRegisteredComposeRoots().any {
                it.view.rootView.isAttachedToWindow
            }
        if (anyRootAttached) {
            val frameHit = AtomicBoolean(false)
            val handler = Handler(Looper.getMainLooper())
            // The animation callback is called before draw, so post a message from the callback
            // that will be executed after draw happened. Neither callback may depend on the
            // selected view remaining attached.
            mainChoreographer.postFrameCallback { handler.post { frameHit.set(true) } }
            while (!frameHit.get()) {
                idlingStrategy.runUntilIdle()
                throwPendingException()
            }
        }
    }

    private inline fun <R> withWindowRecomposer(block: () -> R): R {
        val rootRegistrationListener =
            object : OnRegistrationChangedListener {
                val uncaughtExceptionHandler =
                    object : UncaughtExceptionHandler {
                        override fun onUncaughtException(t: Throwable) {
                            pendingThrowable =
                                pendingThrowable?.apply {
                                    addCascadingErrorHeaderIfAbsent()
                                    addSuppressed(t)
                                } ?: t
                        }
                    }

                override fun onRegistrationChanged(
                    composeRoot: ViewRootForTest,
                    registered: Boolean,
                ) {
                    composeRoot.setUncaughtExceptionHandler(
                        if (registered) {
                            uncaughtExceptionHandler
                        } else {
                            null
                        }
                    )
                }
            }

        @OptIn(InternalComposeUiApi::class)
        return WindowRecomposerPolicy.withFactory({ recomposer }) {
            try {
                // Install an uncaught exception handler into every Composition in the test
                composeRootRegistry.addOnRegistrationChangedListener(rootRegistrationListener)

                // Start the recomposer undispatched. If this would be dispatched, setContent could
                // be called before the dispatch, leading to an unexpected recomposition when
                // runRecomposeAndApplyChanges() is called.
                val coroutineStart =
                    if (useStandardTestDispatcherForComposition) {
                        CoroutineStart.UNDISPATCHED
                    } else {
                        CoroutineStart.DEFAULT
                    }
                recomposerCoroutineScope.launch(start = coroutineStart) {
                    recomposer.runRecomposeAndApplyChanges()
                }
                block()
            } finally {
                runOnUiThread {
                    // Stop the recomposer:
                    recomposer.cancel()
                    // Cancel our scope to ensure there are no active coroutines when
                    // cleanupTestCoroutines is called in the CleanupCoroutinesStatement
                    recomposerCoroutineScope.cancel()
                }
                // Remove the exception handler installer
                composeRootRegistry.removeOnRegistrationChangedListener(rootRegistrationListener)

                throwPendingException()
            }
        }
    }

    private inline fun <R> withTestCoroutines(block: () -> R): R {
        try {
            return block()
        } finally {
            // runTest {} as the last step -
            // to replace deprecated TestCoroutineScope.cleanupTestCoroutines
            runOnUiThread {
                frameClockCoroutineScope.runTest {}
                frameClockCoroutineScope.cancel()
            }
            coroutineExceptionHandler.throwUncaught()
        }
    }

    private inline fun <R> withComposeIdlingResource(block: () -> R): R {
        try {
            test.registerIdlingResource(composeIdlingResource)
            return block()
        } finally {
            test.unregisterIdlingResource(composeIdlingResource)
        }
    }

    internal inner class AndroidComposeUiTestImpl : AndroidComposeUiTest<A>, TestOwnerProvider {

        override val activity: A?
            get() = this@AndroidComposeUiTestEnvironment.activity

        override val density: Density by lazy {
            Density(ApplicationProvider.getApplicationContext())
        }

        override val mainClock: MainTestClock
            get() = mainClockImpl

        override val testOwner: TestOwner
            get() = this@AndroidComposeUiTestEnvironment.testOwner

        override fun setComposeAccessibilityValidator(validator: ComposeAccessibilityValidator?) {
            testContext.platform.composeAccessibilityValidator = validator
        }

        override fun <T> runOnUiThread(action: () -> T): T {
            return androidx.compose.ui.test.runOnUiThread(action)
        }

        override fun <T> runOnIdle(action: () -> T): T {
            // Method below make sure that compose is idle.
            waitForIdle()
            // Execute the action on ui thread in a blocking way.
            return runOnUiThread(action)
        }

        override fun <T> runWithoutImplicitWait(block: () -> T): T {
            return testOwner.withImplicitWaitSuppression(isSuppressed = true, block = block)
        }

        override fun waitForIdle() {
            waitForIdle(atLeastOneRootExpected = true)
            throwPendingException()
        }

        override suspend fun awaitIdle() {
            checkNotInSnapshotApplyBlock()
            // First wait until we have a compose root (in case an Activity is being started)
            composeRootRegistry.awaitComposeRoots()
            // Switch to a thread where we're allowed to call synchronization methods
            withContext(idlingStrategy.synchronizationContext) {
                // Then await composition(s)
                idlingStrategy.runUntilIdle()
                throwPendingException()
                // Then wait for the next frame to ensure any scheduled drawing has completed
                waitForNextChoreographerFrame()
                throwPendingException()
            }
            // Check if a coroutine threw an uncaught exception
            coroutineExceptionHandler.throwUncaught()
            // Check if a runOnEachSnapshotApply block failed
            stateIntegrityRegistry.throwIfFailed()
        }

        @Suppress("BanThreadSleep")
        override fun waitUntil(
            conditionDescription: String?,
            timeoutMillis: Long,
            condition: () -> Boolean,
        ) {
            checkNotInSnapshotApplyBlock()
            val startTime = System.nanoTime()

            // With a StandardTestDispatcher, it could be that tasks are due which can satisfy the
            // condition, so run all pending tasks before checking the condition.
            if (useStandardTestDispatcherForComposition) {
                mainClockImpl.runCurrent()
            }

            while (!condition()) {
                if (mainClock.autoAdvance) {
                    mainClock.advanceTimeByFrame()
                }
                // Let Android run measure, draw and in general any other async operations.
                Thread.sleep(10)
                if (HasRobolectricFingerprint) {
                    drainRobolectricMainLooperOnce()
                }
                throwPendingException()
                // Check if a runOnEachSnapshotApply block failed, before it can cause a timeout
                stateIntegrityRegistry.throwIfFailed()
                if (System.nanoTime() - startTime > timeoutMillis * NanoSecondsPerMilliSecond) {
                    throw ComposeTimeoutException(
                        buildWaitUntilTimeoutMessage(timeoutMillis, conditionDescription)
                    )
                }
            }
            // Check if a runOnEachSnapshotApply block failed, also when the condition was met
            stateIntegrityRegistry.throwIfFailed()
        }

        override fun registerIdlingResource(idlingResource: IdlingResource) {
            idlingResourceRegistry.registerIdlingResource(idlingResource)
        }

        override fun unregisterIdlingResource(idlingResource: IdlingResource) {
            idlingResourceRegistry.unregisterIdlingResource(idlingResource)
        }

        override fun runOnEachSnapshotApply(block: () -> Unit): ObserverHandle {
            return stateIntegrityRegistry.runOnEachSnapshotApply(block)
        }

        override fun onNode(
            matcher: SemanticsMatcher,
            useUnmergedTree: Boolean,
        ): SemanticsNodeInteraction {
            return SemanticsNodeInteraction(testContext, useUnmergedTree, matcher)
        }

        override fun onAllNodes(
            matcher: SemanticsMatcher,
            useUnmergedTree: Boolean,
        ): SemanticsNodeInteractionCollection {
            return SemanticsNodeInteractionCollection(testContext, useUnmergedTree, matcher)
        }

        override fun setContent(composable: @Composable () -> Unit) {
            // We always make sure we have the latest activity when setting a content
            val currentActivity =
                checkNotNull(activity) { "Cannot set content, host activity not found" }
            // Check if the current activity hasn't already called setContent itself
            val root = currentActivity.findViewById<ViewGroup>(android.R.id.content)
            check(root == null || root.childCount == 0) {
                "$currentActivity has already set content. If you have populated the Activity " +
                    "with a ComposeView, make sure to call setContent on that ComposeView " +
                    "instead of on the test rule; and make sure that that call to " +
                    "`setContent {}` is done after the ComposeTestRule has run"
            }

            runOnUiThread { currentActivity.setContent(recomposer, composable) }

            waitForIdle()
            // Gaining focus can change the input mode and isWindowFocused, so settle again.
            if (waitForInitialWindowFocus()) waitForIdle()
        }

        /**
         * Before API 33, ViewRootImpl re-applies the system touch mode when a window gains focus.
         * If that happens after setContent returns, a test already in keyboard mode loses key
         * focus. Waits (best effort) for a focusable compose root to gain window focus, and returns
         * whether it had to wait and focus arrived.
         */
        private fun waitForInitialWindowFocus(): Boolean =
            Build.VERSION.SDK_INT < 33 &&
                !focusableRootHasWindowFocus() &&
                pollOnUiThread { focusableRootHasWindowFocus() }

        private fun focusableRootHasWindowFocus(): Boolean = runOnUiThread {
            val roots =
                composeRootRegistry.getRegisteredComposeRoots().filter {
                    val flags =
                        (it.view.rootView.layoutParams as? WindowManager.LayoutParams)?.flags ?: 0
                    (flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0
                }
            roots.isEmpty() || roots.fastAny { it.view.hasWindowFocus() }
        }

        override fun hasPendingWork(): Boolean {
            return !composeIdlingResource.isIdle
        }
    }

    /** Executes the given [block] while temporarily setting the implicit wait suppression state. */
    private inline fun <T> TestOwner.withImplicitWaitSuppression(
        isSuppressed: Boolean,
        block: () -> T,
    ): T {
        val previousState = this.isImplicitWaitSuppressed
        this.isImplicitWaitSuppressed = isSuppressed
        return try {
            block()
        } finally {
            // Always restore the original synchronization state
            this.isImplicitWaitSuppressed = previousState
        }
    }

    private fun throwPendingException() {
        pendingThrowable?.let {
            pendingThrowable = null
            throw it
        }
    }

    /**
     * Runs [block] with the current thread marked as running runOnEachSnapshotApply blocks, so that
     * [checkNotInSnapshotApplyBlock] catches the blocks that synchronize or look up nodes.
     */
    private fun withSnapshotApplyGuard(block: () -> Unit) {
        val wasInBlock = isInSnapshotApplyBlock.get()
        isInSnapshotApplyBlock.set(true)
        try {
            block()
        } finally {
            isInSnapshotApplyBlock.set(wasInBlock)
        }
    }

    /**
     * Sends the apply notifications of pending writes to global state on the main thread, where
     * Compose sends them, so that it also waits until the main thread finishes sending the ones
     * that it already started to send.
     */
    private fun sendApplyNotificationsOnUiThread() {
        runOnUiThread { Snapshot.sendApplyNotifications() }
    }

    private fun checkNotInSnapshotApplyBlock() {
        check(isInSnapshotApplyBlock.get() != true) {
            "A runOnEachSnapshotApply block can't synchronize or look up nodes, e.g. with " +
                "waitForIdle(), waitUntil(), assertExists() or performClick(). It runs while a " +
                "snapshot is being applied, before the UI updates. Assert on the state that " +
                "drives the UI instead, and move these calls out of the block."
        }
    }

    private inner class AndroidTestOwner : TestOwner {
        /**
         * Inside [ComposeUiTest.runWithoutImplicitWait] the UI is expected to be stable, so node
         * queries reuse the collected semantics nodes instead of walking the semantics trees for
         * every query. The cache is cleared when the suppression state changes or due tasks are
         * run, as both can change the semantics trees.
         */
        private val semanticsNodesCache = SemanticsNodesCache(mainClockImpl)

        override var isImplicitWaitSuppressed: Boolean = false
            set(value) {
                field = value
                semanticsNodesCache.clear()
            }

        override val mainClock: MainTestClock
            get() = mainClockImpl

        override fun <T> runOnUiThread(action: () -> T): T = testReceiverScope.runOnUiThread(action)

        override fun getRoots(atLeastOneRootExpected: Boolean): Set<RootForTest> {
            checkNotInSnapshotApplyBlock()
            if (!isImplicitWaitSuppressed) {
                waitForIdle(atLeastOneRootExpected)
            }
            return composeRootRegistry.getRegisteredComposeRoots()
        }

        override fun getSemanticsNodes(
            roots: Set<RootForTest>,
            useUnmergedTree: Boolean,
            skipDeactivatedNodes: Boolean,
        ): List<SemanticsNode> =
            if (isImplicitWaitSuppressed) {
                semanticsNodesCache.getOrCollect(roots, useUnmergedTree, skipDeactivatedNodes)
            } else {
                collectSemanticsNodes(roots, useUnmergedTree, skipDeactivatedNodes)
            }

        override fun runCurrent() {
            mainClockImpl.runCurrent()
            semanticsNodesCache.clear()
        }
    }

    private companion object {
        val TAG = "ComposeUiTest"
    }
}

internal fun <A : ComponentActivity> ActivityScenario<A>.getActivity(): A? {
    var activity: A? = null
    onActivity { activity = it }
    return activity
}

private fun Throwable.addCascadingErrorHeaderIfAbsent() {
    if (suppressed.none { it is BeginningOfCascadingComposeErrors }) {
        addSuppressed(BeginningOfCascadingComposeErrors())
    }
}

internal class BeginningOfCascadingComposeErrors() : RuntimeException(MESSAGE) {
    override fun getStackTrace() = emptyArray<StackTraceElement>()

    override fun fillInStackTrace() = this

    override fun printStackTrace() {}

    override fun printStackTrace(s: PrintStream) {}

    override fun printStackTrace(s: PrintWriter) {}

    companion object {
        private const val MESSAGE =
            """Beginning of cascading composition errors.

               The following suppressed exceptions occurred when the test continued composition
               or teardown after the first exception was thrown. Exceptions that follow this
               message are likely not actionable or relevant for troubleshooting purposes.
               They have been included for information purposes.
               """
    }
}

/**
 * A validator that is used to run accessibility checks before every action through
 * [tryPerformAccessibilityChecks]
 */
@Suppress("BanRestrictTo")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface ComposeAccessibilityValidator {
    public fun check(view: View)
}

internal class AndroidComposeUiTestTimeoutException(message: String, cause: Throwable?) :
    Exception(message, cause)

@OptIn(ExperimentalCoroutinesApi::class)
private fun ComposeUiTestConfig.createDefaultTestDispatcher(
    useStandardTestDispatcher: Boolean
): TestDispatcher {
    if (useStandardTestDispatcher) {
        return StandardTestDispatcher(effectContext[TestCoroutineScheduler])
    }
    return UnconfinedTestDispatcher(effectContext[TestCoroutineScheduler])
}

/**
 * Internal interface to expose the TestOwner safely to extension functions within the same
 * module/library group.
 */
internal interface TestOwnerProvider {
    val testOwner: TestOwner
}

/**
 * Internal setter for [ComposeAccessibilityValidator].
 *
 * Use [androidx.compose.ui.test.accessibility.enableAccessibilityChecks] or
 * [androidx.compose.ui.test.accessibility.disableAccessibilityChecks] to manage accessibility
 * checks in your tests. Passing `null` here disables the checks.
 */
@Suppress("BanRestrictTo")
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun ComposeUiTest.setComposeAccessibilityValidator(
    validator: ComposeAccessibilityValidator?
) {
    val owner =
        this as? AndroidComposeUiTest<*>
            ?: error(
                "This implementation of ComposeUiTest does not support AccessibilityValidators"
            )
    owner.setComposeAccessibilityValidator(validator)
}
