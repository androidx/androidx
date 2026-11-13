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

package androidx.compose.ui.inspection.test.internal

import android.annotation.SuppressLint
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.IntState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.clearCompositionErrors
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentRecomposeScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.disableHotReloadMode
import androidx.compose.runtime.getCurrentCompositionErrors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.invalidateGroupsWithKey
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.runtime.tooling.IdentifiableRecomposeScope
import androidx.compose.ui.inspection.inspector.InlineClassConverter
import androidx.compose.ui.inspection.recompositions.StateReadHandler
import androidx.compose.ui.inspection.test.rules.JvmtiRule
import androidx.compose.ui.inspection.test.testdata.TestActivity
import androidx.compose.ui.inspection.test.util.UnitApplier
import androidx.compose.ui.inspection.util.AnchorMap
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.inspection.DefaultArtTooling
import androidx.test.filters.LargeTest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import layoutinspector.compose.inspection.LayoutInspectorComposeProtocol.StateReadSettings
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

@LargeTest
@OptIn(ComposeToolingApi::class)
class RecompositionHandlerTest {
    private val rule = createAndroidComposeRule<TestActivity>()

    @get:Rule val chain = RuleChain.outerRule(JvmtiRule()).around(rule)!!

    private val anchorMap = AnchorMap()
    private val recorder = CompositionRecorder(anchorMap)
    private lateinit var handler: StateReadHandler
    private val debugInspectorInfoEnabled = isDebugInspectorInfoEnabled

    @SuppressLint("RestrictedApi")
    @Before
    fun before() {
        handler =
            StateReadHandler(DefaultArtTooling(INSPECTOR_ID), anchorMap, InlineClassConverter())
        handler.changeCollectionMode(
            includeRecomposeCounts = true,
            keepRecomposeCounts = false,
            settings = ALL_STATE_READS,
        )
    }

    @After
    fun after() {
        handler.dispose()
        isDebugInspectorInfoEnabled = debugInspectorInfoEnabled
    }

    // Regression test for b/580889181: the compiler calls skipToGroupEnd() to skip the defaults
    // group of a restarted composable, while its body still executes. That must not be counted as
    // a recomposition skip (or drop state reads), while real skips must still be counted.
    @Test
    fun recomposingAndSkippingWithComposableDefaultParameter() {
        val parentState = mutableIntStateOf(0)
        val withDefaultsState = mutableIntStateOf(0)
        val withoutDefaultsState = mutableIntStateOf(0)

        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent {
                Column {
                    Value(parentState.intValue)
                    WithDefaults(withDefaultsState, recorder)
                    WithoutDefaults(withoutDefaultsState, recorder, "x")
                }
            }
        }
        rule.waitForIdle()
        resetCounts()

        // Trigger 3 self-recompositions of each composable:
        for (step in 1..3) {
            Snapshot.withMutableSnapshot {
                withDefaultsState.intValue = step
                withoutDefaultsState.intValue = step
            }
            rule.waitForIdle()
        }
        rule.runOnIdle {
            assertThat(handler.getCounts(recorder.anchorHash("WithoutDefaults"))?.count)
                .isEqualTo(3)
            assertThat(handler.hasNewRecompositions).isFalse()
        }

        // Trigger 2 parent recompositions where both children skip:
        for (step in 1..2) {
            Snapshot.withMutableSnapshot { parentState.intValue = step }
            rule.waitForIdle()
        }

        rule.runOnIdle {
            assertThat(handler.hasNewRecompositions).isTrue()
            for (name in listOf("WithDefaults", "WithoutDefaults")) {
                val anchorHash = recorder.anchorHash(name)
                val counts = handler.getCounts(anchorHash)
                assertThat(counts).isNotNull()
                assertWithMessage("$name count").that(counts!!.count).isEqualTo(3)
                assertWithMessage("$name skips").that(counts.skips).isEqualTo(2)

                val reads = handler.getReadsAndRemove(anchorHash, 1, 3, includeExtra = false)
                assertWithMessage("$name recompositions with reads")
                    .that(reads.map { it.recomposition })
                    .containsExactly(1, 2, 3)
                    .inOrder()
                assertWithMessage("$name reads per recomposition")
                    .that(reads.map { it.reads.size })
                    .containsExactly(1, 1, 1)
            }
        }
    }

    // Regression tests for b/584413914: a recomposition in progress must not be reported to the
    // client before all its state reads are recorded.
    @Test
    fun recompositionPausedBeforeStateReads() = recompositionInProgress(pauseBetweenReads = false)

    @Test
    fun recompositionPausedBetweenStateReads() = recompositionInProgress(pauseBetweenReads = true)

    private fun recompositionInProgress(pauseBetweenReads: Boolean) {
        val a = mutableIntStateOf(0)
        val b = mutableIntStateOf(0)
        val gate = PauseGate()
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent { TwoStateReads(a, b, gate, pauseBetweenReads, recorder) }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(TWO_STATE_READS) }
        resetCounts()

        gate.pauseNext = true
        Snapshot.withMutableSnapshot { a.intValue = 1 }
        recomposeWhilePaused(gate) {
            // Recomposition 1 is in progress: it is neither counted nor returned.
            assertThat(handler.getCounts(anchorHash)?.count ?: 0).isEqualTo(0)
            assertThat(handler.hasNewRecompositions).isFalse()
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }

        rule.runOnIdle {
            assertThat(handler.hasNewRecompositions).isTrue()
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            val reads = handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)
            assertThat(reads.map { it.recomposition to it.reads.size }).containsExactly(1 to 2)
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }
    }

    // Regression test for b/584413914: when an invalidation turns out not to be needed (e.g. a
    // dependency of a derived state changed, but the derived state did not), the runtime re-reads
    // the states of the scope without recomposing it. Those reads must not be returned as a second
    // result for the last recomposition.
    @Test
    fun stateReadsOfUnusedInvalidationAreIgnored() {
        val value = mutableIntStateOf(0)
        val evaluations = AtomicInteger(0)
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent { DerivedStateReader(value, evaluations, recorder) }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(DERIVED_STATE_READER) }
        resetCounts()

        // The derived state changes, which recomposes the reader:
        Snapshot.withMutableSnapshot { value.intValue = 1 }
        rule.waitForIdle()
        val evaluationsAfterFirst = rule.runOnIdle {
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            val reads = handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)
            assertThat(reads.map { it.recomposition }).containsExactly(1)
            evaluations.get()
        }

        // The derived state is re-evaluated (rereadTrackedInstances), but does not change, so the
        // reader is not recomposed:
        Snapshot.withMutableSnapshot { value.intValue = 2 }
        rule.waitForIdle()
        rule.runOnIdle {
            assertThat(evaluations.get()).isGreaterThan(evaluationsAfterFirst)
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }
    }

    // Regression tests for b/584413914: a recomposition aborted by an exception never exits its
    // scope, but must still be counted whether or not parameter changes are tracked. Compositions
    // keep running after an exception e.g. while Live Edit recovers from errors.
    @Test
    fun recompositionAbortedByExceptionIsCounted() =
        recompositionAbortedByException(ALL_STATE_READS)

    @Test
    fun recompositionAbortedWithParameterChangesIsCounted() =
        recompositionAbortedByException(ALL_STATE_READS_AND_PARAMETER_CHANGES)

    @SuppressLint("RestrictedApi")
    private fun recompositionAbortedByException(settings: StateReadSettings) {
        val value = mutableIntStateOf(0)
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent { ThrowWhenPositive(value, recorder) }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(THROW_WHEN_POSITIVE) }
        // In hot reload mode, the Recomposer records an exception from a composition as an error
        // instead of rethrowing it. Invalidating a key that is not used only enables the mode.
        try {
            rule.runOnUiThread { invalidateGroupsWithKey(UNUSED_KEY) }
            rule.waitForIdle()
            resetCounts(settings)
            Snapshot.withMutableSnapshot { value.intValue = 1 }
            rule.waitForIdle()
            rule.runOnIdle {
                val errors = getCurrentCompositionErrors()
                assertThat(errors.map { (cause, _) -> cause.message }).contains(ABORT_MESSAGE)
                assertThat(handler.hasNewRecompositions).isTrue()
                assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
                val reads = handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)
                assertThat(reads.map { it.recomposition to it.reads.size }).containsExactly(1 to 1)
                assertThat(reads.single().parameterChanges).isEmpty()
            }
        } finally {
            rule.runOnUiThread {
                clearCompositionErrors()
                disableHotReloadMode()
            }
        }
    }

    // When observation stops or a composable is removed from the BY_ID set while its recomposition
    // is in progress, the recomposition is counted right away and raises hasNewRecompositions.
    @Test
    fun observationStoppedDuringRecompositionCountsIt() = settingsChangedDuringRecomposition { _ ->
        StateReadSettings.getDefaultInstance()
    }

    @Test
    fun removedFromByIdDuringRecompositionCountsIt() =
        settingsChangedDuringRecomposition { otherAnchorHash ->
            byIdSettings(otherAnchorHash)
        }

    private fun settingsChangedDuringRecomposition(
        newSettings: (otherAnchorHash: Int) -> StateReadSettings
    ) {
        val a = mutableIntStateOf(0)
        val b = mutableIntStateOf(0)
        val other = mutableIntStateOf(0)
        val gate = PauseGate()
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent {
                Column {
                    TwoStateReads(a, b, gate, pauseBetweenReads = true, recorder)
                    WithoutDefaults(other, recorder, "x")
                }
            }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(TWO_STATE_READS) }
        val otherAnchorHash = rule.runOnIdle { recorder.anchorHash("WithoutDefaults") }
        resetCounts(ALL_STATE_READS)

        gate.pauseNext = true
        Snapshot.withMutableSnapshot { a.intValue = 1 }
        recomposeWhilePaused(gate) {
            assertThat(handler.getCounts(anchorHash)?.count ?: 0).isEqualTo(0)
            assertThat(handler.hasNewRecompositions).isFalse()
            handler.changeCollectionMode(
                includeRecomposeCounts = true,
                keepRecomposeCounts = true,
                settings = newSettings(otherAnchorHash),
            )
            assertThat(handler.hasNewRecompositions).isTrue()
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
        }

        rule.runOnIdle { assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1) }
    }

    // When a composition pass starts while state reads are not observed (before the observer handle
    // is disposed on the main thread) and observation is turned back on during the pass before an
    // exception aborts the composition, the recomposition must still be counted.
    @SuppressLint("RestrictedApi")
    @Test
    fun observationStartedDuringCompositionPassBeforeAbortIsCounted() {
        val value = mutableIntStateOf(0)
        val executor = Executors.newSingleThreadExecutor()
        val dispatcher = executor.asCoroutineDispatcher()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(dispatcher + clock + Job())
        val recomposer = Recomposer(scope.coroutineContext)
        val composition = Composition(UnitApplier(), recomposer)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        try {
            runBlocking {
                withTimeout(5_000) { recomposer.currentState.first { it == Recomposer.State.Idle } }
            }
            rule.waitForIdle()
            runBlocking {
                withContext(dispatcher) {
                    composition.setContent {
                        if (value.intValue > 0) {
                            // Turn observation back on after onBeginComposition already ran:
                            handler.changeCollectionMode(
                                includeRecomposeCounts = true,
                                keepRecomposeCounts = true,
                                settings = ALL_STATE_READS,
                            )
                        }
                        ThrowWhenPositive(value, recorder)
                    }
                }
            }
            rule.waitForIdle()
            val anchorHash = recorder.anchorHash(THROW_WHEN_POSITIVE)
            rule.runOnUiThread { invalidateGroupsWithKey(UNUSED_KEY) }
            rule.waitForIdle()

            // Run on the main thread so the posted stopObservingOnMainThread() coroutine cannot
            // dispose the observer handle until after the background recomposition pass finishes.
            rule.runOnUiThread {
                handler.changeCollectionMode(
                    includeRecomposeCounts = true,
                    keepRecomposeCounts = false,
                    settings = StateReadSettings.getDefaultInstance(),
                )
                Snapshot.withMutableSnapshot { value.intValue = 1 }
                executor.submit {}.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                clock.sendFrame(System.nanoTime())
                executor.submit {}.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

                val errors = getCurrentCompositionErrors()
                assertThat(errors.map { (cause, _) -> cause.message }).contains(ABORT_MESSAGE)
                assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            }
        } finally {
            rule.runOnUiThread {
                clearCompositionErrors()
                disableHotReloadMode()
            }
            runBlocking {
                withContext(dispatcher) {
                    composition.dispose()
                    recomposer.cancel()
                }
            }
            scope.cancel()
            executor.shutdown()
        }
    }

    // A recomposition of a composable that is not observed is counted right away, also while
    // other composables are observed.
    @Test
    fun recompositionNotObservedIsCountedRightAway() {
        val a = mutableIntStateOf(0)
        val b = mutableIntStateOf(0)
        val other = mutableIntStateOf(0)
        val gate = PauseGate()
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent {
                Column {
                    TwoStateReads(a, b, gate, pauseBetweenReads = true, recorder)
                    WithoutDefaults(other, recorder, "x")
                }
            }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(TWO_STATE_READS) }
        val observedAnchorHash = rule.runOnIdle { recorder.anchorHash("WithoutDefaults") }
        resetCounts(byIdSettings(observedAnchorHash))

        gate.pauseNext = true
        Snapshot.withMutableSnapshot { a.intValue = 1 }
        recomposeWhilePaused(gate) {
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }

        rule.runOnIdle {
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }
    }

    // Regression test for b/584413914: the parameter changes of a recomposition are recorded at the
    // end of the composition pass, so the recomposition is not reported to the client before that.
    @Test
    fun parameterChangesOfRecompositionInProgress() {
        val value = mutableIntStateOf(0)
        val gate = PauseGate()
        rule.runOnUiThread {
            isDebugInspectorInfoEnabled = true
            rule.activity.setContent { ItemThenPause(value, gate, recorder) }
        }
        rule.waitForIdle()
        val anchorHash = rule.runOnIdle { recorder.anchorHash(ITEM) }
        resetCounts(ALL_STATE_READS_AND_PARAMETER_CHANGES)

        gate.pauseNext = true
        Snapshot.withMutableSnapshot { value.intValue = 1 }
        recomposeWhilePaused(gate) {
            // The item was recomposed, but the composition pass is still in progress.
            assertThat(handler.getCounts(anchorHash)?.count ?: 0).isEqualTo(0)
            assertThat(handler.hasNewRecompositions).isFalse()
            assertThat(handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)).isEmpty()
        }

        rule.runOnIdle {
            assertThat(handler.hasNewRecompositions).isTrue()
            assertThat(handler.getCounts(anchorHash)?.count).isEqualTo(1)
            val reads = handler.getReadsAndRemove(anchorHash, 1, 10, includeExtra = true)
            assertThat(reads.map { it.recomposition }).containsExactly(1)
            assertThat(reads.single().parameterChanges.map { it.name to it.value })
                .containsExactly("value" to 1)
        }
    }

    /**
     * Reset the recomposition counts after the initial composition, once the composition observer
     * is installed.
     */
    private fun resetCounts(settings: StateReadSettings = ALL_STATE_READS) {
        rule.runOnIdle {}
        rule.runOnIdle {
            handler.changeCollectionMode(
                includeRecomposeCounts = true,
                keepRecomposeCounts = false,
                settings = settings,
            )
        }
    }

    /**
     * Run a frame on the main thread, call [whilePaused] while the main thread is paused in the
     * composition by [gate], and wait for the frame to complete.
     */
    private fun recomposeWhilePaused(gate: PauseGate, whilePaused: () -> Unit) {
        // The frames are driven by the test clock. The frame blocks while the main thread is
        // paused:
        val frameError = AtomicReference<Throwable?>()
        val frame = thread {
            try {
                rule.mainClock.advanceTimeByFrame()
            } catch (t: Throwable) {
                frameError.set(t)
            }
        }
        var testError: Throwable? = null
        try {
            assertWithMessage("The main thread did not pause in the composition")
                .that(gate.paused.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .isTrue()
            whilePaused()
            assertWithMessage("The paused composition timed out before being released")
                .that(gate.timedOut)
                .isFalse()
        } catch (t: Throwable) {
            testError = t
        } finally {
            gate.release.countDown()
            frame.join(TimeUnit.SECONDS.toMillis(TIMEOUT_SECONDS))
        }
        if (testError != null) {
            frameError.get()?.let { testError.addSuppressed(it) }
            throw testError
        }
        assertWithMessage("The frame did not complete").that(frame.isAlive).isFalse()
        frameError.get()?.let { throw it }
        rule.waitForIdle()
    }
}

private const val TIMEOUT_SECONDS = 5L
private const val TWO_STATE_READS = "TwoStateReads"
private const val DERIVED_STATE_READER = "DerivedStateReader"
private const val THROW_WHEN_POSITIVE = "ThrowWhenPositive"
private const val ABORT_MESSAGE = "Composition aborted by the test"
// A group key that is not used by any composable:
private const val UNUSED_KEY = -1
private const val ITEM = "item"

private val ALL_STATE_READS: StateReadSettings =
    StateReadSettings.newBuilder().setAll(StateReadSettings.All.getDefaultInstance()).build()

private val ALL_STATE_READS_AND_PARAMETER_CHANGES: StateReadSettings =
    StateReadSettings.newBuilder()
        .setAll(StateReadSettings.All.newBuilder().setIncludeParameterChanges(true))
        .build()

private fun byIdSettings(anchorHash: Int): StateReadSettings =
    StateReadSettings.newBuilder()
        .setById(StateReadSettings.ById.newBuilder().addComposableToObserve(anchorHash))
        .build()

/** Pauses the main thread in the next composition that calls [pauseIfRequested]. */
private class PauseGate {
    @Volatile var pauseNext = false
    @Volatile var timedOut = false
    val paused = CountDownLatch(1)
    val release = CountDownLatch(1)

    fun pauseIfRequested() {
        if (pauseNext) {
            pauseNext = false
            paused.countDown()
            // Never block forever, even if the test fails before releasing the main thread:
            timedOut = !release.await(4 * TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }
}

/** Reads [a] and [b], and pauses before the reads or between the reads. */
@OptIn(ComposeToolingApi::class)
@Composable
private fun TwoStateReads(
    a: IntState,
    b: IntState,
    gate: PauseGate,
    pauseBetweenReads: Boolean,
    recorder: CompositionRecorder,
) {
    if (!pauseBetweenReads) gate.pauseIfRequested()
    val valueA = a.intValue
    if (pauseBetweenReads) gate.pauseIfRequested()
    val valueB = b.intValue
    val data = currentComposer.compositionData
    val scope = currentRecomposeScope
    SideEffect {
        recorder.record(
            TWO_STATE_READS,
            valueA,
            data,
            (scope as IdentifiableRecomposeScope).identity,
        )
    }
    Value(valueA + valueB)
}

/**
 * Composes [Item] with the value of [state], and pauses afterwards in the same composition pass.
 */
@Composable
private fun ItemThenPause(state: IntState, gate: PauseGate, recorder: CompositionRecorder) {
    val value = state.intValue
    Item(ITEM, value, recorder)
    PauseIfRequested(value, gate)
}

/** Reads a derived state, which only changes when [state] changes between 0 and positive. */
@OptIn(ComposeToolingApi::class)
@Composable
private fun DerivedStateReader(
    state: IntState,
    evaluations: AtomicInteger,
    recorder: CompositionRecorder,
) {
    val positive by remember {
        derivedStateOf {
            evaluations.incrementAndGet()
            state.intValue > 0
        }
    }
    val value = if (positive) 1 else 0
    val data = currentComposer.compositionData
    val scope = currentRecomposeScope
    SideEffect {
        recorder.record(
            DERIVED_STATE_READER,
            value,
            data,
            (scope as IdentifiableRecomposeScope).identity,
        )
    }
    Value(value)
}

@Composable
private fun PauseIfRequested(value: Int, gate: PauseGate) {
    // Note: Parameters that are not used do not cause a recomposition.
    if (value > 0) {
        gate.pauseIfRequested()
    }
}

@Composable private fun rememberLabel(): String = remember { "x" }

@Composable private fun rememberSuffix(): String = remember { "y" }

// A composable with multiple default parameters, which are calculated in a single defaults group.
@OptIn(ComposeToolingApi::class)
@Composable
private fun WithDefaults(
    state: IntState,
    recorder: CompositionRecorder,
    label: String = rememberLabel(),
    suffix: String = rememberSuffix(),
) {
    val c = state.intValue
    val data = currentComposer.compositionData
    val scope = currentRecomposeScope
    SideEffect {
        recorder.record("WithDefaults", c, data, (scope as IdentifiableRecomposeScope).identity)
    }
    Value(c + label.length + suffix.length)
}

@OptIn(ComposeToolingApi::class)
@Composable
private fun WithoutDefaults(state: IntState, recorder: CompositionRecorder, label: String) {
    val c = state.intValue
    val data = currentComposer.compositionData
    val scope = currentRecomposeScope
    SideEffect {
        recorder.record("WithoutDefaults", c, data, (scope as IdentifiableRecomposeScope).identity)
    }
    Value(c + label.length)
}

/** Reads [state], and aborts the composition by throwing when its value is positive. */
@OptIn(ComposeToolingApi::class)
@Composable
private fun ThrowWhenPositive(state: IntState, recorder: CompositionRecorder) {
    val value = state.intValue
    val data = currentComposer.compositionData
    val scope = currentRecomposeScope
    SideEffect {
        recorder.record(
            THROW_WHEN_POSITIVE,
            value,
            data,
            (scope as IdentifiableRecomposeScope).identity,
        )
    }
    check(value <= 0) { ABORT_MESSAGE }
    Value(value)
}
