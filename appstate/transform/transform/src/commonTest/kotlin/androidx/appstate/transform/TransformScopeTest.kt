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

package androidx.appstate.transform

import androidx.appstate.transform.testing.transformTest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.kruth.assertThat
import androidx.kruth.assertThrows
import androidx.savedstate.SavedStateRegistry
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

@IgnoreAndroidHostTest
@OptIn(ExperimentalCoroutinesApi::class)
class TransformScopeTest {

    @Test
    fun testRunnableTransformScope() = transformTest {
        val runnableScope = RunnableTransformScope()
        val transformScope: TransformScope = runnableScope
        var sourceState by mutableStateOf(5)
        val state = transformScope.launchTransform(initialState = 0) { sourceState }
        // Before run() is called, the initial state is retained.
        assertThat(state.value).isEqualTo(0)

        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        assertThat(state.value).isEqualTo(5)

        sourceState = 10
        advance()
        assertThat(state.value).isEqualTo(10)
        job.cancel()
    }

    @Test
    fun testRunnableTransformScopeThrowsWhenRunCalledMoreThanOnce() = transformTest {
        val runnableScope = RunnableTransformScope()
        var sourceState by mutableStateOf(1)
        val state = runnableScope.launchTransform(initialState = 0) { sourceState }

        val job1 =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        assertThat(state.value).isEqualTo(1)

        assertThrows<IllegalStateException> { runnableScope.run() }
            .hasMessageThat()
            .contains("RunnableTransformScope is already running")

        // Once the first run() call completes, the scope is closed and cannot be run again.
        job1.cancel()
        advance()

        assertThrows<IllegalStateException> { runnableScope.run() }
            .hasMessageThat()
            .contains("has already finished")

        assertThrows<IllegalStateException> {
                runnableScope.launchTransform(initialState = 0) { sourceState }
            }
            .hasMessageThat()
            .contains("has already finished")
    }

    @Test
    fun testTransformScopeWithCoroutineContext() = transformTest {
        val scope = TransformScope()
        var sourceState by mutableStateOf(0)
        val state = scope.launchTransform(initialState = 0) { sourceState }
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope.run()
            }
        assertThat(state.value).isEqualTo(0)

        sourceState = 5
        advance()
        assertThat(state.value).isEqualTo(5)
        job.cancel()
    }

    @Test
    fun testJobCompletionStopsTransformScope() = transformTest {
        val scope = TransformScope()
        var sourceState by mutableStateOf(0)
        val state = scope.launchTransform(initialState = 0) { sourceState }
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope.run()
            }
        assertThat(state.value).isEqualTo(0)

        sourceState = 1
        advance()
        assertThat(state.value).isEqualTo(1)

        job.cancel()
        advance()

        sourceState = 2
        advance()
        assertThat(state.value).isEqualTo(1)
    }

    @Test
    fun testSharedTransformScopeIndividualDisposal() = transformTest {
        val transformScope = TransformScope()
        var sourceState1 by mutableStateOf(0)
        var sourceState2 by mutableStateOf(10)

        var state1Invocations = 0
        var state2Invocations = 0
        var state1Disposed = false

        val state1 =
            transformScope.launchTransform(initialState = -1) {
                state1Invocations++
                DisposableEffect(Unit) { onDispose { state1Disposed = true } }
                sourceState1
            }
        val state2 =
            transformScope.launchTransform(initialState = -1) {
                state2Invocations++
                val rememberedBase = remember { 100 }
                rememberedBase + sourceState2
            }
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                transformScope.run()
            }

        assertThat(state1.value).isEqualTo(0)
        assertThat(state2.value).isEqualTo(110)
        assertThat(state1Invocations).isEqualTo(1)
        assertThat(state2Invocations).isEqualTo(1)

        // Updating only sourceState1 recomposes only state1, skipping state2.
        sourceState1 = 1
        advance()
        assertThat(state1.value).isEqualTo(1)
        assertThat(state2.value).isEqualTo(110)
        assertThat(state1Invocations).isEqualTo(2)
        assertThat(state2Invocations).isEqualTo(1)

        // Disposing state1 removes it from the shared Composition without re-running state2.
        state1.dispose()
        advance()
        assertThat(state1Disposed).isTrue()
        assertThat(state2Invocations).isEqualTo(1)

        sourceState1 = 2
        sourceState2 = 30
        advance()
        assertThat(state1.value).isEqualTo(1)
        assertThat(state2.value).isEqualTo(130)
        assertThat(state1Invocations).isEqualTo(2)
        assertThat(state2Invocations).isEqualTo(2)

        // Cancelling the run() job disposes the shared Composition and stops recomposition.
        job.cancel()
        advance()

        sourceState2 = 40
        advance()
        assertThat(state2.value).isEqualTo(130)
    }

    // As long as we give the Transform the proper container, everything works.
    @Test
    fun testLaunchTransformWithSavedStateContainer() = transformTest {
        val registry1 = SavedStateRegistry().asContainer()
        var triggerUpdate by mutableStateOf(false)

        val contentA: @Composable (Int) -> Int = {
            var savedCount by rememberSaveable { mutableStateOf(10) }
            if (triggerUpdate) {
                savedCount = 25
            }
            savedCount
        }
        val contentB: @Composable (String) -> String = {
            var savedText by rememberSaveable { mutableStateOf("initial") }
            if (triggerUpdate) {
                savedText = "updated"
            }
            savedText
        }

        val scope1 = TransformScope()
        val state1a =
            scope1.launchTransform(
                initialState = 0,
                container = registry1.getOrCreateContainer("first"),
                onUpdate = contentA,
            )
        val state1b =
            scope1.launchTransform(
                initialState = "",
                container = registry1.getOrCreateContainer("second"),
                onUpdate = contentB,
            )

        val job1 =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope1.run()
            }

        assertThat(state1a.value).isEqualTo(10)
        assertThat(state1b.value).isEqualTo("initial")

        triggerUpdate = true
        advance()
        assertThat(state1a.value).isEqualTo(25)
        assertThat(state1b.value).isEqualTo("updated")

        val savedMap = registry1.saveState()
        job1.cancel()
        triggerUpdate = false

        val registry2 = SavedStateRegistry(savedMap)
        val scope2 = TransformScope()
        val state2a =
            scope2.launchTransform(
                initialState = 0,
                container = registry2.getOrCreateContainer("first"),
                onUpdate = contentA,
            )
        val state2b =
            scope2.launchTransform(
                initialState = "",
                container = registry2.getOrCreateContainer("second"),
                onUpdate = contentB,
            )

        val job2 =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope2.run()
            }

        assertThat(state2a.value).isEqualTo(25)
        assertThat(state2b.value).isEqualTo("updated")
        job2.cancel()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_throwsWhenNotRunning() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        assertThrows<IllegalStateException> { runnableScope.launchTransform { 1 } }
            .hasMessageThat()
            .contains("must be running")

        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        val state = runnableScope.launchTransform { 1 }
        assertThat(state.value).isEqualTo(1)

        job.cancel()

        // Immediately rejected even before run()'s finally block is dispatched.
        assertThrows<IllegalStateException> { runnableScope.launchTransform { 2 } }
            .hasMessageThat()
            .contains("has already finished")

        advance()

        assertThrows<IllegalStateException> { runnableScope.launchTransform { 3 } }
            .hasMessageThat()
            .contains("has already finished")
    }

    @Test
    fun testLaunchTransformWithoutInitialState_withSavedStateContainer() = transformTest {
        val registry1 = SavedStateRegistry().asContainer()
        var triggerUpdate by mutableStateOf(false)

        val content: @Composable () -> Int = {
            var savedCount by rememberSaveable { mutableStateOf(10) }
            if (triggerUpdate) {
                savedCount = 25
            }
            savedCount
        }

        val scope1 = TransformScope()
        val job1 =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope1.run()
            }
        val state1 =
            scope1.launchTransform(
                container = registry1.getOrCreateContainer("first"),
                onUpdate = content,
            )
        assertThat(state1.value).isEqualTo(10)

        triggerUpdate = true
        advance()
        assertThat(state1.value).isEqualTo(25)

        val savedMap = registry1.saveState()
        job1.cancel()
        triggerUpdate = false

        val registry2 = SavedStateRegistry(savedMap)
        val scope2 = TransformScope()
        val job2 =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                scope2.run()
            }
        val state2 =
            scope2.launchTransform(
                container = registry2.getOrCreateContainer("first"),
                onUpdate = content,
            )
        assertThat(state2.value).isEqualTo(25)
        advance()
        assertThat(state2.value).isEqualTo(25)
        job2.cancel()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_recomposeIndependently() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        var sourceState1 by mutableStateOf(5)
        var sourceState2 by mutableStateOf(10)

        var state1Invocations = 0
        var state2Invocations = 0
        var rememberedCreatedCount = 0
        var state2RememberedCreatedCount = 0
        var disposableEffectStarts = 0
        var disposableEffectDisposes = 0

        val state1 = runnableScope.launchTransform {
            state1Invocations++
            val remembered = remember {
                rememberedCreatedCount++
                100
            }
            DisposableEffect(Unit) {
                disposableEffectStarts++
                onDispose { disposableEffectDisposes++ }
            }
            remembered + sourceState1
        }

        val state2 = runnableScope.launchTransform {
            state2Invocations++
            val factor = remember {
                state2RememberedCreatedCount++
                2
            }
            sourceState2 * factor
        }

        // Initial composition runs synchronously on launchTransform().
        assertThat(state1.value).isEqualTo(105)
        assertThat(state2.value).isEqualTo(20)
        assertThat(state1Invocations).isEqualTo(1)
        assertThat(state2Invocations).isEqualTo(1)
        assertThat(rememberedCreatedCount).isEqualTo(1)
        assertThat(state2RememberedCreatedCount).isEqualTo(1)
        assertThat(disposableEffectStarts).isEqualTo(1)
        assertThat(disposableEffectDisposes).isEqualTo(0)

        // Updating sourceState2 recomposes only state2 without re-invoking state1.
        sourceState2 = 20
        advance()

        assertThat(state1.value).isEqualTo(105)
        assertThat(state2.value).isEqualTo(40)
        assertThat(state1Invocations).isEqualTo(1)
        assertThat(state2Invocations).isEqualTo(2)
        assertThat(rememberedCreatedCount).isEqualTo(1)
        assertThat(state2RememberedCreatedCount).isEqualTo(1)
        assertThat(disposableEffectStarts).isEqualTo(1)
        assertThat(disposableEffectDisposes).isEqualTo(0)

        // Updating sourceState1 recomposes only state1.
        sourceState1 = 15
        advance()
        assertThat(state1.value).isEqualTo(115)
        assertThat(state2.value).isEqualTo(40)
        assertThat(state1Invocations).isEqualTo(2)
        assertThat(state2Invocations).isEqualTo(2)
        assertThat(rememberedCreatedCount).isEqualTo(1)
        assertThat(disposableEffectDisposes).isEqualTo(0)

        // Launching a third transform computes its initial value immediately without extra
        // recompositions.
        var sourceState3 by mutableStateOf(7)
        var state3Invocations = 0
        var state3RememberedCreatedCount = 0
        val state3 = runnableScope.launchTransform {
            state3Invocations++
            val base = remember {
                state3RememberedCreatedCount++
                10
            }
            base + sourceState3 * 10
        }
        assertThat(state3.value).isEqualTo(80)
        assertThat(state3Invocations).isEqualTo(1)
        assertThat(state3RememberedCreatedCount).isEqualTo(1)
        advance()
        assertThat(state3Invocations).isEqualTo(1)
        assertThat(state3RememberedCreatedCount).isEqualTo(1)

        sourceState3 = 8
        advance()
        assertThat(state3.value).isEqualTo(90)
        assertThat(state3Invocations).isEqualTo(2)
        assertThat(state1Invocations).isEqualTo(2)
        assertThat(state2Invocations).isEqualTo(2)

        // Disposing state1 disposes its DisposableEffect and stops future updates without
        // affecting state2 or state3.
        state1.dispose()
        sourceState1 = 99
        advance()
        assertThat(disposableEffectDisposes).isEqualTo(1)
        assertThat(state1.value).isEqualTo(115)
        assertThat(state1Invocations).isEqualTo(2)

        sourceState2 = 30
        advance()
        assertThat(state2.value).isEqualTo(60)

        job.cancel()
    }

    @Test
    fun testMixedInitialStateAndNoInitialStateTransformsInSameScope() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        var sourceA by mutableStateOf(5)
        var sourceB by mutableStateOf(10)

        val withInitial = runnableScope.launchTransform(initialState = 0) { prev -> prev + sourceA }
        assertThat(withInitial.value).isEqualTo(0)

        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        assertThat(withInitial.value).isEqualTo(5)

        val withoutInitial = runnableScope.launchTransform { sourceB * 2 }
        assertThat(withoutInitial.value).isEqualTo(20)

        sourceA = 3
        sourceB = 15
        advance()
        assertThat(withInitial.value).isEqualTo(8)
        assertThat(withoutInitial.value).isEqualTo(30)

        job.cancel()
    }

    @Test
    fun testLaunchTransformWithNullableReturnValue() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        var sourceState by mutableStateOf<Int?>(null)
        val state = runnableScope.launchTransform { sourceState }
        assertThat(state.value).isNull()
        advance()
        assertThat(state.value).isNull()

        sourceState = 42
        advance()
        assertThat(state.value).isEqualTo(42)

        sourceState = null
        advance()
        assertThat(state.value).isNull()

        job.cancel()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_collectAsStatePreservedAcrossMove() = transformTest {
        val runnableScope = RunnableTransformScope()
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }
        val flow = MutableStateFlow("initial")

        val state = runnableScope.launchTransform { flow.collectAsState().value }
        assertThat(state.value).isEqualTo("initial")

        flow.value = "updated"
        advance()
        assertThat(state.value).isEqualTo("updated")

        job.cancel()
    }

    @Test
    fun testDisposeImmediatelyAfterLaunchTransformDisposesEffects() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }

        var disposed = false
        val state = runnableScope.launchTransform {
            DisposableEffect(Unit) { onDispose { disposed = true } }
            42
        }
        assertThat(state.value).isEqualTo(42)
        assertThat(disposed).isFalse()

        // Dispose immediately before the move frame runs.
        state.dispose()
        advance()
        assertThat(disposed).isTrue()

        job.cancel()
    }

    @Test
    fun testDisposeImmediatelyBeforeRunCancelledDisposesEffects() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }

        var disposed = false
        val state = runnableScope.launchTransform {
            DisposableEffect(Unit) { onDispose { disposed = true } }
            42
        }
        assertThat(state.value).isEqualTo(42)
        assertThat(disposed).isFalse()

        // Dispose and cancel run() before the move/frame-end callback runs.
        state.dispose()
        job.cancel()
        advance()
        assertThat(disposed).isTrue()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_nestedComposableRecompositionAfterMove() =
        transformTest {
            val runnableScope = RunnableTransformScope(testDispatcher)
            val job =
                backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                    runnableScope.run()
                }
            val nestedState = mutableStateOf(3)
            val state = runnableScope.launchTransform { doubleState(nestedState) }
            assertThat(state.value).isEqualTo(6)

            // Complete the move frame (which also disposes initialComposition).
            advance()
            assertThat(state.value).isEqualTo(6)

            // Updating state read only inside a nested skippable composable still recomposes.
            nestedState.value = 11
            advance()
            assertThat(state.value).isEqualTo(22)

            job.cancel()
        }

    @Test
    fun testLaunchedEffectFailurePropagatesAndEndsRun() = transformTest {
        var caught: Throwable? = null
        val handler = CoroutineExceptionHandler { _, t -> caught = t }
        val scope = CoroutineScope(SupervisorJob() + handler)
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            scope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }

        runnableScope.launchTransform {
            LaunchedEffect(Unit) { error("boom") }
            0
        }
        advance()

        assertThat(caught?.message).isEqualTo("boom")
        assertThat(job.isCompleted).isTrue()
        assertThat(scope.coroutineContext.job.children.toList()).isEmpty()
        scope.cancel()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_initialThrowClosesScope() = transformTest {
        val runnableScope = RunnableTransformScope(testDispatcher)
        val job =
            backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                runnableScope.run()
            }

        var healthyDisposed = false
        val healthy = runnableScope.launchTransform {
            DisposableEffect(Unit) { onDispose { healthyDisposed = true } }
            1
        }
        assertThat(healthy.value).isEqualTo(1)
        advance()

        assertThrows<IllegalStateException> { runnableScope.launchTransform { error("boom") } }
            .hasMessageThat()
            .isEqualTo("boom")

        assertThrows<IllegalStateException> { runnableScope.launchTransform { 2 } }
            .hasMessageThat()
            .contains("has already finished")

        advance()
        assertThat(job.isCompleted).isTrue()
        assertThat(healthyDisposed).isTrue()
    }

    @Test
    fun testLaunchTransformWithoutInitialState_disposeThrowDoesNotMaskInitialThrow() =
        transformTest {
            val runnableScope = RunnableTransformScope(testDispatcher)
            val job =
                backgroundScope.launch(testDispatcher, start = CoroutineStart.UNDISPATCHED) {
                    runnableScope.run()
                }

            val thrown =
                assertFailsWith<IllegalStateException> {
                    runnableScope.launchTransform {
                        DisposableEffect(Unit) { onDispose { error("dispose boom") } }
                        DisposableEffect(Unit) { error("apply boom") }
                        1
                    }
                }
            assertThat(thrown).hasMessageThat().isEqualTo("apply boom")
            assertThat(thrown.suppressedExceptions.map { it.message }).contains("dispose boom")

            advance()
            assertThat(job.isCompleted).isTrue()
        }
}

@Composable private fun doubleState(state: State<Int>): Int = state.value * 2
