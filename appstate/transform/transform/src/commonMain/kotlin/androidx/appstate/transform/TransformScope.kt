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

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.savedstate.SavedStateContainer
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A scope for launching state transformations via [launchTransform].
 *
 * Pass a [TransformScope] to components that only need to launch transformations without managing
 * the underlying [Composition] lifecycle. To create a scope and run its transformations, use
 * [RunnableTransformScope] and call [RunnableTransformScope.run].
 */
public interface TransformScope {

    /**
     * Launches a Composable [onUpdate] transformation in this [TransformScope] and returns its
     * result as a [DisposableState].
     *
     * This function bridges reactive Compose state (or Flows collected as state) into a
     * continuously updated [State] object outside a traditional Compose UI hierarchy. The
     * [transform] block is automatically recomposed whenever any Compose state it reads is updated,
     * and the newly returned value is pushed into the resulting [State].
     *
     * By default, this function uses an unattached [SavedStateContainer]. In order for
     * [androidx.compose.runtime.saveable.rememberSaveable] inside [onUpdate] to work properly
     * (saving and restoring state across configuration changes or process death), developers must
     * provide their own [SavedStateContainer], such as one obtained from
     * `SavedStateHandle.getOrCreateContainer`:
     * ```kotlin
     * class MyViewModel(
     *     transformScope: TransformScope,
     *     savedStateHandle: SavedStateHandle,
     * ) : ViewModel() {
     *     val uiState: DisposableState<Int> = transformScope.launchTransform(
     *         initialState = 0,
     *         container = savedStateHandle.getOrCreateContainer("myTransform"),
     *     ) {
     *         var count by rememberSaveable { mutableStateOf(0) }
     *         count
     *     }
     * }
     * ```
     *
     * The same is also possible with a [androidx.savedstate.SavedStateRegistry] via
     * [androidx.savedstate.SavedStateRegistry.getOrCreateContainer].
     *
     * Calling [DisposableState.dispose] disposes this transformation so that it is no longer
     * recomposed.
     *
     * @param initialState The initial value to populate the returned [DisposableState] before the
     *   first composition completes.
     * @param container The [SavedStateContainer] used to save and restore
     *   [androidx.compose.runtime.saveable.rememberSaveable] state. Developers must provide their
     *   own [SavedStateContainer] for `rememberSaveable` to persist and restore state properly.
     * @param onUpdate The [Composable] block that computes the updated value of type [T].
     * @return A [DisposableState] containing the latest result of the [onUpdate] block.
     */
    public fun <T> launchTransform(
        initialState: T,
        container: SavedStateContainer = SavedStateContainer(),
        onUpdate: @Composable (T) -> T,
    ): DisposableState<T>

    // TODO(b/590543447): Remove the threading warning once Recomposer.composeInitial is safe to
    // call concurrently with runRecomposeAndApplyChanges().
    /**
     * Launches a Composable [onUpdate] transformation in this [TransformScope] without requiring an
     * initial state value and returns its result as a [DisposableState].
     *
     * This function bridges reactive Compose state (or Flows collected as state) into a
     * continuously updated [State] object outside a traditional Compose UI hierarchy. The
     * [onUpdate] block is composed immediately to compute the initial value of the returned
     * [DisposableState], and is automatically recomposed whenever any Compose state it reads is
     * updated.
     *
     * **Threading:** Because [onUpdate] is composed synchronously on the calling thread, do not
     * call this function on a different thread while recomposition is happening.
     *
     * By default, this function uses an unattached [SavedStateContainer]. In order for
     * [androidx.compose.runtime.saveable.rememberSaveable] inside [onUpdate] to work properly
     * (saving and restoring state across configuration changes or process death), developers must
     * provide their own [SavedStateContainer], such as one obtained from
     * `SavedStateHandle.getOrCreateContainer`:
     * ```kotlin
     * class MyViewModel(
     *     transformScope: TransformScope,
     *     savedStateHandle: SavedStateHandle,
     * ) : ViewModel() {
     *     val uiState: DisposableState<Int> = transformScope.launchTransform(
     *         container = savedStateHandle.getOrCreateContainer("myTransform"),
     *     ) {
     *         var count by rememberSaveable { mutableStateOf(0) }
     *         count
     *     }
     * }
     * ```
     *
     * The same is also possible with a [androidx.savedstate.SavedStateRegistry] via
     * [androidx.savedstate.SavedStateRegistry.getOrCreateContainer].
     *
     * Calling [DisposableState.dispose] disposes this transformation so that it is no longer
     * recomposed.
     *
     * @param container The [SavedStateContainer] used to save and restore
     *   [androidx.compose.runtime.saveable.rememberSaveable] state. Developers must provide their
     *   own [SavedStateContainer] for `rememberSaveable` to persist and restore state properly.
     * @param onUpdate The [Composable] block that computes the updated value of type [T].
     * @return A [DisposableState] containing the latest result of the [onUpdate] block.
     * @throws IllegalStateException if this [TransformScope] is not currently running.
     */
    public fun <T> launchTransform(
        container: SavedStateContainer = SavedStateContainer(),
        onUpdate: @Composable () -> T,
    ): DisposableState<T>
}

/**
 * A [TransformScope] that manages a shared headless [Composition] and requires calling [run] to
 * execute state transformations created via [launchTransform].
 *
 * Create a [RunnableTransformScope], launch [run] in a coroutine, and pass it down as a
 * [TransformScope] to components that only need to call [launchTransform]:
 * ```kotlin
 * val transformScope = RunnableTransformScope()
 * scope.launch { transformScope.run() }
 * val viewModel = MyViewModel(transformScope = transformScope)
 * ```
 */
@OptIn(ExperimentalAtomicApi::class)
public class RunnableTransformScope : TransformScope {

    private val dispatcher: CoroutineDispatcher?

    /**
     * Creates a [RunnableTransformScope] that uses the caller's coroutine context when [run] is
     * invoked.
     */
    public constructor() {
        this.dispatcher = null
    }

    /**
     * Creates a [RunnableTransformScope] whose recomposition and effects run on [dispatcher].
     *
     * @param dispatcher The [CoroutineDispatcher] that this scope's recomposition and effects will
     *   run on.
     */
    public constructor(dispatcher: CoroutineDispatcher) {
        this.dispatcher = dispatcher
    }

    private val transformations = mutableStateListOf<InitialValueTransformation<*>>()
    // Tracks isolated compositions created by no-initialState launchTransform calls.
    private val isolatedTransformations = mutableListOf<IsolatedTransformation<*>>()
    // Single-use lifecycle: STATE_NOT_STARTED -> STATE_STARTING -> STATE_RUNNING -> STATE_CLOSED.
    private val state = AtomicInt(STATE_NOT_STARTED)
    @Volatile private var recomposer: Recomposer? = null

    override fun <T> launchTransform(
        initialState: T,
        container: SavedStateContainer,
        onUpdate: @Composable (T) -> T,
    ): DisposableState<T> {
        val currentState = state.load()
        check(
            currentState != STATE_CLOSED &&
                (currentState != STATE_RUNNING ||
                    recomposer?.effectCoroutineContext?.isActive == true)
        ) {
            "RunnableTransformScope has already finished"
        }
        val transformation = InitialValueTransformation(initialState, container, onUpdate)
        transformation.installIn(this)
        transformations.add(transformation)
        return transformation.state
    }

    override fun <T> launchTransform(
        container: SavedStateContainer,
        onUpdate: @Composable () -> T,
    ): DisposableState<T> {
        val currentState = state.load()
        val currentRecomposer =
            recomposer?.takeIf {
                currentState == STATE_RUNNING && it.effectCoroutineContext.isActive
            }
                ?: error(
                    if (currentState == STATE_CLOSED || currentState == STATE_RUNNING) {
                        "RunnableTransformScope has already finished"
                    } else {
                        "RunnableTransformScope must be running before calling launchTransform " +
                            "without an initialState"
                    }
                )
        val transformation =
            IsolatedTransformation(
                recomposer = currentRecomposer,
                container = container,
                onUpdate = onUpdate,
                onDisposed = isolatedTransformations::remove,
            )
        isolatedTransformations.add(transformation)
        return transformation.state
    }

    internal fun <T> remove(transformation: InitialValueTransformation<T>) {
        transformations.remove(transformation)
    }

    /**
     * Starts the [TransformScope] and begins the process of updating the present state
     * transformations.
     *
     * A [RunnableTransformScope] can only be run once; once [run] completes or is cancelled, the
     * scope is permanently closed.
     *
     * @throws IllegalStateException if [run] has already been called on this
     *   [RunnableTransformScope].
     */
    public suspend fun run() {
        if (!state.compareAndSet(STATE_NOT_STARTED, STATE_STARTING)) {
            if (state.load() == STATE_CLOSED) {
                error("RunnableTransformScope has already finished and cannot be run again")
            } else {
                error("RunnableTransformScope is already running")
            }
        }
        val baseContext = currentCoroutineContext()
        val context = if (dispatcher != null) baseContext + dispatcher else baseContext
        val clock = context[MonotonicFrameClock] ?: HeadlessTransformClock()
        GlobalSnapshotManager.ensureStarted(context.minusKey(Job))
        val currentRecomposer = Recomposer(context)
        val composition = Composition(UnitApplier, currentRecomposer)
        try {
            withContext(context + clock) {
                if (clock is HeadlessTransformClock) {
                    launch(start = CoroutineStart.UNDISPATCHED) { clock.runClock() }
                }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        currentRecomposer.runRecomposeAndApplyChanges()
                    } finally {
                        // Stop the sibling clock so withContext does not hang if recomposition
                        // ends.
                        if (clock is HeadlessTransformClock) {
                            clock.cancel()
                        }
                    }
                }
                composition.setContent {
                    // order matters here so doing a loop that preserves it
                    for (i in transformations.indices) {
                        val transform = transformations[i]
                        key(transform.key) { transform() }
                    }
                }
                recomposer = currentRecomposer
                state.compareAndSet(STATE_STARTING, STATE_RUNNING)
            }
        } finally {
            state.store(STATE_CLOSED)
            recomposer = null
            while (isolatedTransformations.isNotEmpty()) {
                isolatedTransformations.removeAt(isolatedTransformations.lastIndex).dispose()
            }
            transformations.clear()
            composition.dispose()
            if (clock is HeadlessTransformClock) {
                clock.cancel()
            }
            currentRecomposer.cancel()
            currentRecomposer.close()
        }
    }
}

private const val STATE_NOT_STARTED = 0
private const val STATE_STARTING = 1
private const val STATE_RUNNING = 2
private const val STATE_CLOSED = 3

internal object UnitApplier : AbstractApplier<Unit>(Unit) {
    override fun insertBottomUp(index: Int, instance: Unit) {}

    override fun insertTopDown(index: Int, instance: Unit) {}

    override fun move(from: Int, to: Int, count: Int) {}

    override fun remove(index: Int, count: Int) {}

    override fun onClear() {}
}
