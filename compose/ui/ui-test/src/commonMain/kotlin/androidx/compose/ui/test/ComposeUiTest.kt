/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.compose.ui.test

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.ui.unit.Density
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestResult

/**
 * Sets up the test environment, runs the given [test][block] and then tears down the test
 * environment. Use the methods on [ComposeUiTest] in the test to find Compose content and make
 * assertions on it. If you need access to platform specific elements (such as the Activity on
 * Android), use one of the platform specific variants of this method, e.g.
 * `runAndroidComposeUiTest` on Android.
 *
 * Implementations of this method will launch a Compose host (such as an Activity on Android) for
 * you. If your test needs to launch its own host, use a platform specific variant that doesn't
 * launch anything for you (if available), e.g. `runEmptyComposeUiTest` on Android. Always make sure
 * that the Compose content is set during execution of the [test lambda][block] so the test
 * framework is aware of the content. Whether you need to launch the host from within the test
 * lambda as well depends on the platform.
 *
 * This function follows the semantics of [kotlinx.coroutines.test.runTest]. On JVM and Native it
 * behaves similarly to `runBlocking`. On web targets it returns a [TestResult] backed by a
 * `Promise`.
 *
 * For multiplatform tests, make the test return [TestResult] and immediately return the result of
 * [runComposeUiTest]. Keep assertions inside the [block], and do not execute code after this call.
 *
 * Example:
 * ```kotlin
 * @Test
 * fun myTest(): TestResult = runComposeUiTest {
 *     setContent { /* content under test */ }
 * }
 * ```
 *
 * Keeping a reference to the [ComposeUiTest] outside of this function is an error.
 *
 * See also:
 * * [kotlinx.coroutines.test.runTest](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-test/kotlinx.coroutines.test/run-test.html)
 * * [TestResult](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-test/kotlinx.coroutines.test/-test-result/)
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
 * @param block The test function.
 */
@Deprecated(
    message =
        "Use `androidx.compose.ui.test.v2.runComposeUiTest` instead. The v2 APIs align with " +
            "standard coroutine behavior by queuing tasks rather than executing them " +
            "immediately. Tests relying on immediate execution may require explicit " +
            "synchronization. Please refer to the migration guide for more details.",
    level = DeprecationLevel.WARNING,
)
@ExperimentalTestApi
public expect fun runComposeUiTest(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    runTestContext: CoroutineContext = EmptyCoroutineContext,
    testTimeout: Duration = 60.seconds,
    block: suspend ComposeUiTest.() -> Unit,
): TestResult

/**
 * A test environment that allows you to test and control composables, either in isolation or in
 * applications. Most of the functionality in this interface provides some form of test
 * synchronization: the test will block until the app or composable is idle, to ensure the tests are
 * deterministic.
 *
 * For example, if you would perform a click on the center of the screen while a button is animating
 * from left to right over the screen, without synchronization the test would sometimes click when
 * the button is in the middle of the screen (button is clicked), and sometimes when the button is
 * past the middle of the screen (button is not clicked). With synchronization, the app would not be
 * idle until the animation is over, so the test will always click when the button is past the
 * middle of the screen (and not click it). If you actually do want to click the button when it's in
 * the middle of the animation, you can do so by controlling the [clock][mainClock]. You'll have to
 * disable [automatic advancing][MainTestClock.autoAdvance], and manually advance the clock by the
 * time necessary to position the button in the middle of the screen.
 *
 * To test a composable in isolation, use [setContent] to set the composable in a host. On Android,
 * the host is an Activity. When using [runComposeUiTest] or any of its platform specific variants,
 * the host will be started for you automatically, unless otherwise specified. To test an
 * application, use the platform specific variant of [runComposeUiTest] that launches the app.
 *
 * An instance of [ComposeUiTest] can be obtained through [runComposeUiTest] or any of its platform
 * specific variants, the argument to which will have it as the receiver scope.
 */
public interface ComposeUiTest : SemanticsNodeInteractionsProvider {
    /**
     * Current device screen's density. Note that it is technically possible for a Compose hierarchy
     * to define a different density for a certain subtree. Try to use
     * [LayoutInfo.density][androidx.compose.ui.layout.LayoutInfo.density] where possible, which can
     * be obtained from
     * [SemanticsNode.layoutInfo][androidx.compose.ui.semantics.SemanticsNode.layoutInfo].
     */
    public val density: Density

    /** Clock that drives frames and recompositions in compose tests. */
    public val mainClock: MainTestClock

    /**
     * Runs the given [action] on the UI thread.
     *
     * This method blocks until the action is complete.
     *
     * @param action action to execute on the UI thread
     * @return result of [action]
     */
    public fun <T> runOnUiThread(action: () -> T): T

    /**
     * Executes the given [action] in the same way as [runOnUiThread] but [waits][waitForIdle] until
     * the app is idle before executing the action. This is the recommended way of doing your
     * assertions on shared variables.
     *
     * This method blocks until the action is complete.
     *
     * @param action action to execute after the UI is idle
     * @return result of [action]
     */
    public fun <T> runOnIdle(action: () -> T): T

    /**
     * Executes the given [block] with implicit synchronization suppressed. [block] should contain
     * read-only assertions, and any actions that mutate state should be performed outside of this
     * block.
     *
     * To ensure stability of the UI tree while running assertions in this block, make sure to call
     * this on the UI thread, such as with [runOnUiThread]. If you run this block off the UI thread,
     * state might change in the background and be reflected in the UI while the block is executing.
     * This exposes your test to race conditions, flakiness, and may cause you to read stale or
     * inconsistent state.
     *
     * Standard node queries (like `onNodeWithTag` or `fetchSemanticsNode`) normally trigger a
     * `waitForIdle()` under the hood. In animation tests that manually step through frames in a
     * loop, these implicit waits impose a severe performance penalty.
     *
     * This API acts as a performance optimization for motion tests that assert UI state across
     * multiple frames. It is primarily designed for use when `mainClock.autoAdvance` is set to
     * false and the UI is known to be in a stable state at the specific frame being tested (for
     * example, by calling [waitForIdle] before this block).
     *
     * @param block test body for assertions to run with implicit synchronization suppressed
     * @return result of [block]
     * @sample androidx.compose.ui.test.samples.runWithoutImplicitWaitSample
     * @see runOnUiThread
     * @see hasPendingWork
     */
    public fun <T> runWithoutImplicitWait(block: () -> T): T

    /**
     * Waits for the UI to become idle. Quiescence is reached when there are no more pending changes
     * (e.g. pending recompositions or a pending draw call) and all [IdlingResource]s are idle.
     *
     * If [auto advancement][MainTestClock.autoAdvance] is enabled on the [mainClock], this method
     * will advance the clock to process any pending composition, invalidation and animation. If
     * auto advancement is not enabled, the clock will not be advanced which means that the Compose
     * UI appears to be frozen. This is ideal for testing animations in a deterministic way. This
     * method will always wait for all [IdlingResource]s to become idle.
     *
     * Note that some processes are driven by the host operating system and will therefore still
     * execute when auto advancement is disabled. For example, Android's measure, layout and draw
     * passes can still happen if required by the View system.
     */
    public fun waitForIdle()

    /**
     * Suspends until the UI is idle. Quiescence is reached when there are no more pending changes
     * (e.g. pending recompositions or a pending draw call) and all [IdlingResource]s are idle.
     *
     * If [auto advancement][MainTestClock.autoAdvance] is enabled on the [mainClock], this method
     * will advance the clock to process any pending composition, invalidation and animation. If
     * auto advancement is not enabled, the clock will not be advanced which means that the Compose
     * UI appears to be frozen. This is ideal for testing animations in a deterministic way. This
     * method will always wait for all [IdlingResource]s to become idle.
     *
     * Note that some processes are driven by the host operating system and will therefore still
     * execute when auto advancement is disabled. For example, Android's measure, layout and draw
     * passes can still happen if required by the View system.
     */
    public suspend fun awaitIdle()

    /**
     * Blocks until the given [condition] is satisfied.
     *
     * If [auto advancement][MainTestClock.autoAdvance] is enabled on the [mainClock], this method
     * will actively advance the clock to process any pending composition, invalidation and
     * animation. If auto advancement is not enabled, the clock will not be advanced actively which
     * means that the Compose UI appears to be frozen. It is still valid to use this method in this
     * way, if the condition will be satisfied by something not driven by our clock.
     *
     * Compared to [MainTestClock.advanceTimeUntil], [waitUntil] sleeps after every iteration to
     * yield to other processes. This gives [waitUntil] a better integration with the host, but it
     * is less preferred from a performance viewpoint. Therefore, we recommend that you try using
     * [MainTestClock.advanceTimeUntil] before resorting to [waitUntil].
     *
     * @param conditionDescription An optional human-readable description of [condition] that will
     *   be included in the timeout exception if thrown.
     * @param timeoutMillis The time after which this method throws an exception if the given
     *   condition is not satisfied. This observes wall clock time, not
     *   [test clock time][mainClock].
     * @param condition Condition that must be satisfied in order for this method to successfully
     *   finish.
     * @throws androidx.compose.ui.test.ComposeTimeoutException If the condition is not satisfied
     *   after [timeoutMillis] (in wall clock time).
     */
    public fun waitUntil(
        conditionDescription: String? = null,
        timeoutMillis: Long = 1_000,
        condition: () -> Boolean,
    )

    /**
     * Sets the given [composable] as the content to be tested. This should be called exactly once
     * per test.
     *
     * @param composable [Composable] content under test
     * @throws IllegalStateException if called more than once per test, or if the implementation
     *   doesn't have access to a host to set content in.
     */
    public fun setContent(composable: @Composable () -> Unit)

    /**
     * Returns whether the Compose UI has any pending work.
     *
     * This performs a passive check of the [mainClock], snapshot state, and recomposer to determine
     * if there is any pending work. Unlike [waitForIdle], calling this method does not advance the
     * clock or drain the main message queue.
     *
     * This is particularly useful when `autoAdvance` is disabled, allowing you to inspect the state
     * of the UI while an animation or other work is still active. If `autoAdvance` is `true`, the
     * testing framework continuously processes pending work. In that scenario, calling this method
     * acts as a momentary snapshot and will generally return `false`. It may briefly return `true`
     * if work is queued but the framework hasn't auto-advanced yet, making the result fleeting and
     * unreliable for driving test logic.
     *
     * @return true if there is pending work, false otherwise
     * @sample androidx.compose.ui.test.samples.hasPendingWorkSample
     */
    public fun hasPendingWork(): Boolean

    /**
     * Runs [block] every time a [Snapshot][androidx.compose.runtime.snapshots.Snapshot] is applied
     * to global state, from now until the test finishes or the returned [ObserverHandle] is
     * disposed.
     *
     * Use this to check invariants that must hold after every state change, not only where the test
     * asserts, e.g. that a screen is never loading and showing an error at the same time. Register
     * [block] before the actions that it should check: snapshots applied before this call aren't
     * checked, and [block] doesn't run until the next one is applied.
     *
     * [block] runs in a read-only snapshot, so all reads see one consistent state. Node lookups and
     * synchronization, such as [onNodeWithTag] or [waitForIdle], aren't supported inside [block]:
     * to check what the UI shows, assert on the state that drives it, and use node assertions at
     * checkpoints for layout and rendering. If [block] writes to snapshot state, looks up nodes or
     * synchronizes, it throws an [IllegalStateException].
     *
     * @sample androidx.compose.ui.test.samples.runOnEachSnapshotApplySample
     *
     * [block] runs on the thread that applied the snapshot, often the main thread. If it throws,
     * the error is rethrown on the test thread at the next synchronization, such as [waitForIdle]
     * or a node action or assertion, or when the test finishes. If more errors occur before the
     * first one is rethrown, they're dropped.
     *
     * Disposing the returned handle checks pending writes to global state, then stops observing. It
     * doesn't throw: errors found until then are still rethrown as described above.
     *
     * @param block the assertions to run every time a snapshot is applied to global state
     * @return a handle that stops observing when disposed
     * @sample androidx.compose.ui.test.samples.runOnEachSnapshotApplyScopedSample
     */
    public fun runOnEachSnapshotApply(block: () -> Unit): ObserverHandle {
        throw NotImplementedError("runOnEachSnapshotApply is not implemented")
    }
}

/**
 * Blocks until the number of nodes matching the given [matcher] is equal to the given [count].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param count The number of nodes that are expected to be matched.
 * @param timeoutMillis The time after which this method throws an exception if the number of nodes
 *   that match the [matcher] is not [count]. This observes wall clock time, not frame time.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If the number of nodes that match the
 *   [matcher] is not [count] after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
@Deprecated(
    message = "Replaced with same function, but with useUnmergedTree",
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalTestApi
public fun ComposeUiTest.waitUntilNodeCount(
    matcher: SemanticsMatcher,
    count: Int,
    timeoutMillis: Long = 1_000L,
) {
    waitUntilNodeCount(matcher, count, timeoutMillis, false)
}

/**
 * Blocks until the number of nodes matching the given [matcher] is equal to the given [count].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param count The number of nodes that are expected to be matched.
 * @param timeoutMillis The time after which this method throws an exception if the number of nodes
 *   that match the [matcher] is not [count]. This observes wall clock time, not frame time.
 * @param useUnmergedTree If true, searches the unmerged semantics tree instead of the merged
 *   semantics tree.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If the number of nodes that match the
 *   [matcher] is not [count] after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
public fun ComposeUiTest.waitUntilNodeCount(
    matcher: SemanticsMatcher,
    count: Int,
    timeoutMillis: Long = 1_000L,
    useUnmergedTree: Boolean = false,
) {
    waitUntil("exactly $count nodes match (${matcher.description})", timeoutMillis) {
        // Never require the existence of compose roots. Either the current UI or the anticipated UI
        // might not have any compose at all (i.e. View only).
        onAllNodes(matcher, useUnmergedTree)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
            .size == count
    }
}

/**
 * Blocks until at least one node matches the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if no nodes match the
 *   given [matcher]. This observes wall clock time, not frame time.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If no nodes match the given [matcher]
 *   after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
@Deprecated(
    message = "Replaced with same function, but with useUnmergedTree",
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalTestApi
public fun ComposeUiTest.waitUntilAtLeastOneExists(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
) {
    waitUntilAtLeastOneExists(matcher, timeoutMillis, false)
}

/**
 * Blocks until at least one node matches the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if no nodes match the
 *   given [matcher]. This observes wall clock time, not frame time.
 * @param useUnmergedTree If true, searches the unmerged semantics tree instead of the merged
 *   semantics tree.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If no nodes match the given [matcher]
 *   after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
public fun ComposeUiTest.waitUntilAtLeastOneExists(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
    useUnmergedTree: Boolean = false,
) {
    waitUntil("at least one node matches (${matcher.description})", timeoutMillis) {
        onAllNodes(matcher, useUnmergedTree).fetchSemanticsNodes().isNotEmpty()
    }
}

/**
 * Blocks until exactly one node matches the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if exactly one node
 *   does not match the given [matcher]. This observes wall clock time, not frame time.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If exactly one node does not match the
 *   given [matcher] after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
@Deprecated(
    message = "Replaced with same function, but with useUnmergedTree",
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalTestApi
public fun ComposeUiTest.waitUntilExactlyOneExists(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
): Unit = waitUntilExactlyOneExists(matcher, timeoutMillis, false)

/**
 * Blocks until exactly one node matches the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if exactly one node
 *   does not match the given [matcher]. This observes wall clock time, not frame time.
 * @param useUnmergedTree If true, searches the unmerged semantics tree instead of the merged
 *   semantics tree.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If exactly one node does not match the
 *   given [matcher] after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
public fun ComposeUiTest.waitUntilExactlyOneExists(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
    useUnmergedTree: Boolean = false,
): Unit = waitUntilNodeCount(matcher, 1, timeoutMillis, useUnmergedTree)

/**
 * Blocks until no nodes match the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if any nodes match the
 *   given [matcher]. This observes wall clock time, not frame time.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If any nodes match the given [matcher]
 *   after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
@Deprecated(
    message = "Replaced with same function, but with useUnmergedTree",
    level = DeprecationLevel.HIDDEN,
)
@ExperimentalTestApi
public fun ComposeUiTest.waitUntilDoesNotExist(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
): Unit = waitUntilDoesNotExist(matcher, timeoutMillis, false)

/**
 * Blocks until no nodes match the given [matcher].
 *
 * @param matcher The matcher that will be used to filter nodes.
 * @param timeoutMillis The time after which this method throws an exception if any nodes match the
 *   given [matcher]. This observes wall clock time, not frame time.
 * @param useUnmergedTree If true, searches the unmerged semantics tree instead of the merged
 *   semantics tree.
 * @throws androidx.compose.ui.test.ComposeTimeoutException If any nodes match the given [matcher]
 *   after [timeoutMillis] (in wall clock time).
 * @see ComposeUiTest.waitUntil
 */
public fun ComposeUiTest.waitUntilDoesNotExist(
    matcher: SemanticsMatcher,
    timeoutMillis: Long = 1_000L,
    useUnmergedTree: Boolean = false,
): Unit = waitUntilNodeCount(matcher, 0, timeoutMillis, useUnmergedTree)

/**
 * Capability query to determine if the current [ComposeUiTest] implementation supports registering
 * an [IdlingResource].
 *
 * While [IdlingResource] is supported on Android and Desktop, currently it is not available on all
 * targets (such as Web).
 *
 * @return true if the implementation supports [IdlingResource] registration, false otherwise.
 * @see IdlingResourceOwner
 */
public fun ComposeUiTest.isIdlingResourceSupported(): Boolean {
    return this is IdlingResourceOwner
}

/**
 * Attempts to register an [IdlingResource] in this test.
 *
 * This implementation checks [isIdlingResourceSupported] before attempting to register the
 * resource.
 *
 * @param idlingResource [IdlingResource] to register in the test
 * @return true if the idling resource was successfully registered, or false if the implementation
 *   does not support idling resources.
 */
public fun ComposeUiTest.registerIdlingResource(idlingResource: IdlingResource): Boolean {
    if (!isIdlingResourceSupported()) {
        return false
    }
    (this as IdlingResourceOwner).registerIdlingResource(idlingResource)
    return true
}

/**
 * Attempts to unregister an [IdlingResource] in this test.
 *
 * This implementation checks [isIdlingResourceSupported] before attempting to unregister the
 * resource.
 *
 * @param idlingResource [IdlingResource] to unregister from the test
 * @return true if the idling resource was successfully unregistered, or false if the implementation
 *   does not support idling resources.
 */
public fun ComposeUiTest.unregisterIdlingResource(idlingResource: IdlingResource): Boolean {
    if (!isIdlingResourceSupported()) {
        return false
    }
    (this as IdlingResourceOwner).unregisterIdlingResource(idlingResource)
    return true
}

internal const val NanoSecondsPerMilliSecond = 1_000_000L

internal fun buildWaitUntilTimeoutMessage(
    timeoutMillis: Long,
    conditionDescription: String?,
): String = buildString {
    append("Condition ")
    if (conditionDescription != null) {
        append('(')
        append(conditionDescription)
        append(") ")
    }
    append("still not satisfied after $timeoutMillis ms")
}
