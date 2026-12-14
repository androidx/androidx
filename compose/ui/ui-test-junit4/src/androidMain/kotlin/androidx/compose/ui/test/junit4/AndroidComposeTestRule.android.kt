/*
 * Copyright 2020 The Android Open Source Project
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

package androidx.compose.ui.test.junit4

import androidx.activity.ComponentActivity
import androidx.annotation.RestrictTo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.AndroidComposeUiTestEnvironment
import androidx.compose.ui.test.ComposeAccessibilityValidator
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.IdlingResource
import androidx.compose.ui.test.MainTestClock
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.onRootWithViewInteraction
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.test.waitUntilNodeCount
import androidx.compose.ui.unit.Density
import androidx.test.espresso.ViewInteraction
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with effectContext",
)
@Suppress("DEPRECATION")
public actual fun createComposeRule(): ComposeContentTestRule =
    createAndroidComposeRule<ComponentActivity>()

// experimental in desktop
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.junit4.v2.createComposeRule` instead. " +
            "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
            "which aligns with standard coroutine behavior by queuing tasks rather than " +
            "executing them immediately. Tests relying on immediate execution may require " +
            "explicit synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("DEPRECATION", "KmpExperimentalMismatch")
public actual fun createComposeRule(effectContext: CoroutineContext): ComposeContentTestRule =
    createAndroidComposeRule<ComponentActivity>(effectContext)

/**
 * Factory method to provide android specific implementation of [createComposeRule], for a given
 * activity class type [A].
 *
 * This method is useful for tests that require a custom Activity. This is usually the case for
 * tests where the compose content is set by that Activity, instead of via the test rule's
 * [setContent][ComposeContentTestRule.setContent]. Make sure that you add the provided activity
 * into your app's manifest file (usually in main/AndroidManifest.xml).
 *
 * This creates a test rule that is using [ActivityScenarioRule] as the activity launcher. If you
 * would like to use a different one you can create [AndroidComposeTestRule] directly and supply it
 * with your own launcher.
 *
 * If your test doesn't require a specific Activity, use [createComposeRule] instead.
 */
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with effectContext",
)
@Suppress("DEPRECATION")
public inline fun <reified A : ComponentActivity> createAndroidComposeRule():
    AndroidComposeTestRule<ActivityScenarioRule<A>, A> {
    // TODO(b/138993381): By launching custom activities we are losing control over what content is
    //  already there. This is issue in case the user already set some compose content and decides
    //  to set it again via our API. In such case we won't be able to dispose the old composition.
    //  Other option would be to provide a smaller interface that does not expose these methods.
    return createAndroidComposeRule(A::class.java)
}

/**
 * Factory method to provide android specific implementation of [createComposeRule], for a given
 * activity class type [A].
 *
 * This method is useful for tests that require a custom Activity. This is usually the case for
 * tests where the compose content is set by that Activity, instead of via the test rule's
 * [setContent][ComposeContentTestRule.setContent]. Make sure that you add the provided activity
 * into your app's manifest file (usually in main/AndroidManifest.xml).
 *
 * This creates a test rule that is using [ActivityScenarioRule] as the activity launcher. If you
 * would like to use a different one you can create [AndroidComposeTestRule] directly and supply it
 * with your own launcher.
 *
 * If your test doesn't require a specific Activity, use [createComposeRule] instead.
 *
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` instead. " +
            "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
            "which aligns with standard coroutine behavior by queuing tasks rather than " +
            "executing them immediately. Tests relying on immediate execution may require " +
            "explicit synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("DEPRECATION")
public inline fun <reified A : ComponentActivity> createAndroidComposeRule(
    effectContext: CoroutineContext = EmptyCoroutineContext
): AndroidComposeTestRule<ActivityScenarioRule<A>, A> {
    // TODO(b/138993381): By launching custom activities we are losing control over what content is
    //  already there. This is issue in case the user already set some compose content and decides
    //  to set it again via our API. In such case we won't be able to dispose the old composition.
    //  Other option would be to provide a smaller interface that does not expose these methods.
    return createAndroidComposeRule(A::class.java, effectContext)
}

/**
 * Factory method to provide android specific implementation of [createComposeRule], for a given
 * [activityClass].
 *
 * This method is useful for tests that require a custom Activity. This is usually the case for
 * tests where the compose content is set by that Activity, instead of via the test rule's
 * [setContent][ComposeContentTestRule.setContent]. Make sure that you add the provided activity
 * into your app's manifest file (usually in main/AndroidManifest.xml).
 *
 * This creates a test rule that is using [ActivityScenarioRule] as the activity launcher. If you
 * would like to use a different one you can create [AndroidComposeTestRule] directly and supply it
 * with your own launcher.
 *
 * If your test doesn't require a specific Activity, use [createComposeRule] instead.
 */
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with effectContext",
)
@Suppress("DEPRECATION")
public fun <A : ComponentActivity> createAndroidComposeRule(
    activityClass: Class<A>
): AndroidComposeTestRule<ActivityScenarioRule<A>, A> =
    AndroidComposeTestRule(
        activityRule = ActivityScenarioRule(activityClass),
        activityProvider = ::getActivityFromTestRule,
    )

/**
 * Factory method to provide android specific implementation of [createComposeRule], for a given
 * [activityClass].
 *
 * This method is useful for tests that require a custom Activity. This is usually the case for
 * tests where the compose content is set by that Activity, instead of via the test rule's
 * [setContent][ComposeContentTestRule.setContent]. Make sure that you add the provided activity
 * into your app's manifest file (usually in main/AndroidManifest.xml).
 *
 * This creates a test rule that is using [ActivityScenarioRule] as the activity launcher. If you
 * would like to use a different one you can create [AndroidComposeTestRule] directly and supply it
 * with your own launcher.
 *
 * If your test doesn't require a specific Activity, use [createComposeRule] instead.
 *
 * @param activityClass The activity type to use in the activity scenario
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` instead. " +
            "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
            "which aligns with standard coroutine behavior by queuing tasks rather than " +
            "executing them immediately. Tests relying on immediate execution may require " +
            "explicit synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("DEPRECATION")
public fun <A : ComponentActivity> createAndroidComposeRule(
    activityClass: Class<A>,
    effectContext: CoroutineContext = EmptyCoroutineContext,
): AndroidComposeTestRule<ActivityScenarioRule<A>, A> =
    AndroidComposeTestRule(
        activityRule = ActivityScenarioRule(activityClass),
        activityProvider = ::getActivityFromTestRule,
        effectContext = effectContext,
    )

/**
 * Factory method to provide an implementation of [ComposeTestRule] that doesn't create a compose
 * host for you in which you can set content.
 *
 * This method is useful for tests that need to create their own compose host during the test. The
 * returned test rule will not create a host, and consequently does not provide a `setContent`
 * method. To set content in tests using this rule, use the appropriate `setContent` methods from
 * your compose host.
 *
 * A typical use case on Android is when the test needs to launch an Activity (the compose host)
 * after one or more dependencies have been injected.
 */
@Deprecated(
    level = DeprecationLevel.HIDDEN,
    message = "Replaced with same function, but with effectContext",
)
@Suppress("DEPRECATION")
public fun createEmptyComposeRule(): ComposeTestRule =
    AndroidComposeTestRule<TestRule, ComponentActivity>(
        activityRule = TestRule { base, _ -> base },
        activityProvider = {
            error(
                "createEmptyComposeRule() does not provide an Activity to set Compose content in." +
                    " Launch and use the Activity yourself, or use createAndroidComposeRule()."
            )
        },
    )

/**
 * Factory method to provide an implementation of [ComposeTestRule] that doesn't create a compose
 * host for you in which you can set content.
 *
 * This method is useful for tests that need to create their own compose host during the test. The
 * returned test rule will not create a host, and consequently does not provide a `setContent`
 * method. To set content in tests using this rule, use the appropriate `setContent` methods from
 * your compose host.
 *
 * A typical use case on Android is when the test needs to launch an Activity (the compose host)
 * after one or more dependencies have been injected.
 *
 * @param effectContext The [CoroutineContext] used to run the composition. The context for
 *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
 *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
 *   used for composition and the [MainTestClock].
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.junit4.v2.createEmptyComposeRule` instead. " +
            "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
            "which aligns with standard coroutine behavior by queuing tasks rather than " +
            "executing them immediately. Tests relying on immediate execution may require " +
            "explicit synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@Suppress("DEPRECATION")
public fun createEmptyComposeRule(
    effectContext: CoroutineContext = EmptyCoroutineContext
): ComposeTestRule =
    AndroidComposeTestRule<TestRule, ComponentActivity>(
        activityRule = TestRule { base, _ -> base },
        effectContext = effectContext,
        activityProvider = {
            error(
                "createEmptyComposeRule() does not provide an Activity to set Compose content in." +
                    " Launch and use the Activity yourself, or use createAndroidComposeRule()."
            )
        },
    )

public class AndroidComposeTestRule<R : TestRule, A : ComponentActivity>
private constructor(
    /** Test rule to use to launch the Activity. */
    public val activityRule: R,
    private val environmentFactory: () -> AndroidComposeUiTestEnvironment<A>,
) : ComposeContentTestRule {
    private var environment: AndroidComposeUiTestEnvironment<A> = environmentFactory()
    private val composeTest: AndroidComposeUiTest<A>
        get() = environment.test

    // Handles of the runOnEachSnapshotApply blocks that the test hasn't disposed
    private val snapshotApplyHandles = mutableListOf<ObserverHandle>()

    /**
     * Android specific implementation of [ComposeContentTestRule], where compose content is hosted
     * by an Activity.
     *
     * The Activity is normally launched by the given [activityRule] before the test starts, but it
     * is possible to pass a test rule that chooses to launch an Activity on a later time. The
     * Activity is retrieved from the [activityRule] by means of the [activityProvider], which can
     * be thought of as a getter for the Activity on the [activityRule]. If you use an
     * [activityRule] that launches an Activity on a later time, you should make sure that the
     * Activity is launched by the time or while the [activityProvider] is called.
     *
     * The [AndroidComposeTestRule] wraps around the given [activityRule] to make sure the Activity
     * is launched _after_ the [AndroidComposeTestRule] has completed all necessary steps to control
     * and monitor the compose content.
     *
     * @param activityRule Test rule to use to launch the Activity.
     * @param activityProvider Function to retrieve the Activity from the given [activityRule].
     */
    @Deprecated(
        message =
            "Use `androidx.compose.ui.test.junit4.v2.AndroidComposeTestRule` instead. " +
                "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
                "which aligns with standard coroutine behavior by queuing tasks rather than " +
                "executing them immediately. Tests relying on immediate execution may require " +
                "explicit synchronization. Please refer to the migration guide for more details.",
        level = DeprecationLevel.WARNING,
    )
    @Suppress("DEPRECATION")
    public constructor(
        activityRule: R,
        activityProvider: (R) -> A,
    ) : this(
        activityRule = activityRule,
        effectContext = EmptyCoroutineContext,
        activityProvider = activityProvider,
    )

    /**
     * Android specific implementation of [ComposeContentTestRule], where compose content is hosted
     * by an Activity.
     *
     * The Activity is normally launched by the given [activityRule] before the test starts, but it
     * is possible to pass a test rule that chooses to launch an Activity on a later time. The
     * Activity is retrieved from the [activityRule] by means of the [activityProvider], which can
     * be thought of as a getter for the Activity on the [activityRule]. If you use an
     * [activityRule] that launches an Activity on a later time, you should make sure that the
     * Activity is launched by the time or while the [activityProvider] is called.
     *
     * The [AndroidComposeTestRule] wraps around the given [activityRule] to make sure the Activity
     * is launched _after_ the [AndroidComposeTestRule] has completed all necessary steps to control
     * and monitor the compose content.
     *
     * @param activityRule Test rule to use to launch the Activity.
     * @param effectContext The [CoroutineContext] used to run the composition. The context for
     *   `LaunchedEffect`s and `rememberCoroutineScope` will be derived from this context. If this
     *   context contains a [TestDispatcher] or [TestCoroutineScheduler] (in that order), it will be
     *   used for composition and the [MainTestClock].
     * @param activityProvider Function to retrieve the Activity from the given [activityRule].
     */
    @Deprecated(
        message =
            "Use `androidx.compose.ui.test.junit4.v2.AndroidComposeTestRule` instead. " +
                "The v2 APIs use StandardTestDispatcher instead of UnconfinedTestDispatcher, " +
                "which aligns with standard coroutine behavior by queuing tasks rather than " +
                "executing them immediately. Tests relying on immediate execution may require " +
                "explicit synchronization. Please refer to the migration guide for more details.",
        level = DeprecationLevel.WARNING,
    )
    public constructor(
        activityRule: R,
        effectContext: CoroutineContext = EmptyCoroutineContext,
        activityProvider: (R) -> A,
    ) : this(
        activityRule = activityRule,
        config = ComposeUiTestConfig(effectContext = effectContext),
        useStandardTestDispatcher = false,
        enforceInputModeFromConfig = false,
        activityProvider = activityProvider,
    )

    /**
     * Android specific implementation of [ComposeContentTestRule], where compose content is hosted
     * by an Activity.
     *
     * The Activity is normally launched by the given [activityRule] before the test starts, but it
     * is possible to pass a test rule that chooses to launch an Activity on a later time. The
     * Activity is retrieved from the [activityRule] by means of the [activityProvider], which can
     * be thought of as a getter for the Activity on the [activityRule]. If you use an
     * [activityRule] that launches an Activity on a later time, you should make sure that the
     * Activity is launched by the time or while the [activityProvider] is called.
     *
     * The [AndroidComposeTestRule] wraps around the given [activityRule] to make sure the Activity
     * is launched _after_ the [AndroidComposeTestRule] has completed all necessary steps to control
     * and monitor the compose content.
     *
     * @param activityRule Test rule to use to launch the Activity.
     * @param config The [ComposeUiTestConfig] used to set up the test environment, providing
     *   control over the [CoroutineContext] used for composition, the test timeout, and other
     *   environment-specific settings.
     * @param useStandardTestDispatcher Controls the default dispatcher used for composition. If
     *   `true`, a [StandardTestDispatcher] is used, causing composition coroutines to be queued. If
     *   `false`, an [kotlinx.coroutines.test.UnconfinedTestDispatcher] is used, causing them to run
     *   eagerly.
     * @param enforceInputModeFromConfig Whether to enforce the input mode (touch or keyboard)
     *   specified in the [config].
     * @param activityProvider Function to retrieve the Activity from the given [activityRule].
     */
    internal constructor(
        activityRule: R,
        config: ComposeUiTestConfig,
        useStandardTestDispatcher: Boolean = true,
        enforceInputModeFromConfig: Boolean = true,
        activityProvider: (R) -> A,
    ) : this(
        activityRule = activityRule,
        environmentFactory = {
            createTestEnvironment(
                config = config,
                useStandardTestDispatcher = useStandardTestDispatcher,
                enforceInputModeFromConfig = enforceInputModeFromConfig,
                content = { activityProvider(activityRule) },
            )
        },
    )

    /**
     * Provides the current activity.
     *
     * Avoid calling often as it can involve synchronization and can be slow.
     */
    public val activity: A
        get() = checkNotNull(composeTest.activity) { "Host activity not found" }

    public override fun apply(base: Statement, description: Description): Statement {
        val testWithDisposal =
            object : Statement() {
                override fun evaluate() {
                    var blockException: Throwable? = null
                    try {
                        try {
                            // Run the test
                            base.evaluate()
                        } finally {
                            // Stop runOnEachSnapshotApply blocks before ActivityScenario closes,
                            // also if the test failed, as closing it changes state
                            stopSnapshotApplyBlocks()
                        }
                        // Surface any coroutine, recomposer or runOnEachSnapshotApply errors
                        // before ActivityScenario closes
                        environment.checkPendingExceptions()
                    } catch (t: Throwable) {
                        blockException = t
                    }

                    // Handle failure before closing Activity, skipping idle sync to avoid hangs
                    blockException?.let { environment.handleTestFailureAndRethrow(it) }

                    try {
                        // Allow the message queue to finish processing so any coroutines that
                        // are currently waiting can be run before the test ends.
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                    } catch (_: Throwable) {
                        // We don't care about errors while waiting for idle.
                    }
                }
            }

        return object : Statement() {
            override fun evaluate() {
                try {
                    return environment.runTest {
                        activityRule.apply(testWithDisposal, description).evaluate()
                    }
                } finally {
                    environment = environmentFactory()
                }
            }
        }
    }

    @Deprecated(
        message = "Do not instantiate this Statement, use AndroidComposeTestRule instead",
        level = DeprecationLevel.ERROR,
    )
    public inner class AndroidComposeStatement(private val base: Statement) : Statement() {
        override fun evaluate() {
            base.evaluate()
        }
    }

    /*
     * WHEN THE NAME AND SHAPE OF THE NEW COMMON INTERFACES HAS BEEN DECIDED,
     * REPLACE ALL OVERRIDES BELOW WITH DELEGATION: ComposeTest by composeTest
     */

    public override val density: Density
        get() = composeTest.density

    public override val mainClock: MainTestClock
        get() = composeTest.mainClock

    /**
     * Sets the [ComposeAccessibilityValidator] to perform the accessibility checks with. Providing
     * `null` means disabling the accessibility checks
     */
    @Suppress("BanRestrictTo")
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public fun setComposeAccessibilityValidator(validator: ComposeAccessibilityValidator?): Unit {
        composeTest.setComposeAccessibilityValidator(validator)
    }

    public override fun <T> runOnUiThread(action: () -> T): T = composeTest.runOnUiThread(action)

    public override fun <T> runOnIdle(action: () -> T): T = composeTest.runOnIdle(action)

    public override fun <T> runWithoutImplicitWait(block: () -> T): T {
        return composeTest.runWithoutImplicitWait(block)
    }

    public override fun waitForIdle(): Unit = composeTest.waitForIdle()

    public override suspend fun awaitIdle(): Unit = composeTest.awaitIdle()

    public override fun waitUntil(timeoutMillis: Long, condition: () -> Boolean): Unit =
        composeTest.waitUntil(conditionDescription = null, timeoutMillis, condition)

    public override fun waitUntil(
        conditionDescription: String,
        timeoutMillis: Long,
        condition: () -> Boolean,
    ): Unit {
        composeTest.waitUntil(conditionDescription, timeoutMillis, condition)
    }

    @Deprecated(
        message = "Replaced with same function, but with useUnmergedTree",
        level = DeprecationLevel.HIDDEN,
    )
    @ExperimentalTestApi
    public override fun waitUntilNodeCount(
        matcher: SemanticsMatcher,
        count: Int,
        timeoutMillis: Long,
    ): Unit = composeTest.waitUntilNodeCount(matcher, count, timeoutMillis, false)

    @Deprecated(
        message = "Replaced with same function, but with useUnmergedTree",
        level = DeprecationLevel.HIDDEN,
    )
    @ExperimentalTestApi
    public override fun waitUntilAtLeastOneExists(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
    ): Unit = composeTest.waitUntilAtLeastOneExists(matcher, timeoutMillis, false)

    @Deprecated(
        message = "Replaced with same function, but with useUnmergedTree",
        level = DeprecationLevel.HIDDEN,
    )
    @ExperimentalTestApi
    public override fun waitUntilExactlyOneExists(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
    ): Unit = composeTest.waitUntilExactlyOneExists(matcher, timeoutMillis, false)

    @Deprecated(
        message = "Replaced with same function, but with useUnmergedTree",
        level = DeprecationLevel.HIDDEN,
    )
    @ExperimentalTestApi
    public override fun waitUntilDoesNotExist(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
    ): Unit = composeTest.waitUntilDoesNotExist(matcher, timeoutMillis, false)

    public override fun waitUntilNodeCount(
        matcher: SemanticsMatcher,
        count: Int,
        timeoutMillis: Long,
        useUnmergedTree: Boolean,
    ): Unit = composeTest.waitUntilNodeCount(matcher, count, timeoutMillis, useUnmergedTree)

    public override fun waitUntilAtLeastOneExists(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
        useUnmergedTree: Boolean,
    ): Unit = composeTest.waitUntilAtLeastOneExists(matcher, timeoutMillis, useUnmergedTree)

    public override fun waitUntilExactlyOneExists(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
        useUnmergedTree: Boolean,
    ): Unit = composeTest.waitUntilExactlyOneExists(matcher, timeoutMillis, useUnmergedTree)

    public override fun waitUntilDoesNotExist(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
        useUnmergedTree: Boolean,
    ): Unit = composeTest.waitUntilDoesNotExist(matcher, timeoutMillis, useUnmergedTree)

    public override fun registerIdlingResource(idlingResource: IdlingResource): Unit =
        composeTest.registerIdlingResource(idlingResource)

    public override fun unregisterIdlingResource(idlingResource: IdlingResource): Unit =
        composeTest.unregisterIdlingResource(idlingResource)

    public override fun onNode(
        matcher: SemanticsMatcher,
        useUnmergedTree: Boolean,
    ): SemanticsNodeInteraction = composeTest.onNode(matcher, useUnmergedTree)

    public override fun onAllNodes(
        matcher: SemanticsMatcher,
        useUnmergedTree: Boolean,
    ): SemanticsNodeInteractionCollection = composeTest.onAllNodes(matcher, useUnmergedTree)

    public override fun setContent(composable: @Composable () -> Unit): Unit =
        composeTest.setContent(composable)

    /**
     * Cancels [AndroidComposeUiTestEnvironment]'s current Recomposer and creates a new one.
     *
     * Recreates the [CoroutineContext] associated with Compose being cancelled. This happens when
     * an app moves from a regular ("Full screen") view of the app to a "Pop up" view AND certain
     * properties in the manifest's `android:configChanges` are set to prevent a full tear down of
     * the app. This is a somewhat rare case (see [AndroidComposeUiTestEnvironment] for more
     * details).
     */
    public fun cancelAndRecreateRecomposer(): Unit {
        environment.cancelAndRecreateRecomposer()
    }

    /**
     * Scopes the Compose interaction to the View hierarchy matched by the provided Espresso
     * [ViewInteraction].
     *
     * It resolves the View from the Espresso [interaction], locates all Compose roots within that
     * view hierarchy, and creates a new, scoped [SemanticsNodeInteractionsProvider].
     */
    public fun onRootWithViewInteraction(
        interaction: ViewInteraction
    ): SemanticsNodeInteractionsProvider {
        return composeTest.onRootWithViewInteraction(interaction)
    }

    public override fun hasPendingWork(): Boolean {
        return composeTest.hasPendingWork()
    }

    /**
     * Runs [block] every time a [Snapshot][androidx.compose.runtime.snapshots.Snapshot] is applied
     * to global state, from now until the test finishes or the returned [ObserverHandle] is
     * disposed.
     *
     * Use this to check invariants that must hold after every state change, not only where the test
     * asserts. [block] runs in a read-only snapshot, on the thread that applied the snapshot, and
     * can't write to snapshot state, look up nodes or synchronize. Errors that it throws are
     * rethrown on the test thread at the next synchronization, such as [waitForIdle], or when the
     * test finishes. See [ComposeTestRule.runOnEachSnapshotApply] for details.
     *
     * After the test, whether it passed or failed, this rule checks pending writes to global state,
     * then stops the blocks that the test hasn't disposed. It does so before [activityRule] closes
     * the Activity, so state changes made while the Activity closes, e.g. in `onDispose` callbacks,
     * aren't checked.
     *
     * @param block the assertions to run every time a snapshot is applied to global state
     * @return a handle that stops observing when disposed
     * @sample androidx.compose.ui.test.junit4.samples.runOnEachSnapshotApplySample
     * @sample androidx.compose.ui.test.junit4.samples.runOnEachSnapshotApplyScopedSample
     */
    public override fun runOnEachSnapshotApply(block: () -> Unit): ObserverHandle {
        val handle = composeTest.runOnEachSnapshotApply(block)
        synchronized(snapshotApplyHandles) { snapshotApplyHandles += handle }
        return ObserverHandle {
            synchronized(snapshotApplyHandles) { snapshotApplyHandles -= handle }
            handle.dispose()
        }
    }

    /**
     * Runs the [runOnEachSnapshotApply] blocks for pending writes to global state, then stops them.
     * The errors that they threw are thrown by
     * [AndroidComposeUiTestEnvironment.checkPendingExceptions], or when the test finishes.
     */
    private fun stopSnapshotApplyBlocks() {
        val handles =
            synchronized(snapshotApplyHandles) {
                snapshotApplyHandles.toTypedArray().also { snapshotApplyHandles.clear() }
            }
        handles.forEach { it.dispose() }
    }
}

internal fun <A : ComponentActivity> getActivityFromTestRule(rule: ActivityScenarioRule<A>): A {
    var activity: A? = null
    rule.scenario.onActivity { activity = it }
    if (activity == null) {
        throw IllegalStateException("Activity was not set in the ActivityScenarioRule!")
    }
    return activity!!
}

@OptIn(ExperimentalTestApi::class)
@Suppress("DEPRECATION")
private fun <A : ComponentActivity> createTestEnvironment(
    config: ComposeUiTestConfig,
    useStandardTestDispatcher: Boolean,
    enforceInputModeFromConfig: Boolean,
    content: () -> A,
): AndroidComposeUiTestEnvironment<A> {
    return if (enforceInputModeFromConfig) {
        androidx.compose.ui.test.v2.AndroidComposeUiTestEnvironment(
            config = config,
            activityProvider = content,
        )
    } else {
        // Since now it calls kotlinx.coroutines.test.runTest under the hood,
        // to preserve the behaviour compatibility we set an Infinite timeout
        val timeout = Duration.INFINITE

        if (useStandardTestDispatcher) {
            androidx.compose.ui.test.v2.AndroidComposeUiTestEnvironment(
                effectContext = config.effectContext,
                testTimeout = timeout,
                activityProvider = content,
            )
        } else {
            AndroidComposeUiTestEnvironment(
                effectContext = config.effectContext,
                testTimeout = timeout,
                activityProvider = content,
            )
        }
    }
}
