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

import androidx.compose.runtime.CancellationHandle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ControlledComposition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import androidx.savedstate.SavedStateContainer
import kotlinx.coroutines.CancellationException

@Stable
internal sealed class Transformation<T>(container: SavedStateContainer) {
    protected val saveableStateRegistry = SaveableStateRegistry(container) { true }

    internal abstract val state: TransformState<T>

    @Composable
    protected fun ProvideCompositionLocals(content: @Composable () -> Unit) {
        CompositionLocalProvider(
            LocalSaveableStateRegistry provides saveableStateRegistry,
            content = content,
        )
    }
}

@Stable
internal class InitialValueTransformation<T>(
    initialValue: T,
    container: SavedStateContainer,
    private val onUpdate: @Composable (T) -> T,
) : Transformation<T>(container) {
    private var scope: RunnableTransformScope? = null

    internal val key: Any =
        (saveableStateRegistry.consumeRestored(TRANSFORM_KEY) as? Int) ?: hashCode()

    private val keyEntry = saveableStateRegistry.registerProvider(TRANSFORM_KEY) { key }

    override val state: TransformState<T> =
        TransformState(initialValue) {
            keyEntry.unregister()
            scope?.remove(this)
            scope = null
        }

    internal fun installIn(transformScope: RunnableTransformScope) {
        check(scope == null) { "Attempted to install transformation twice" }
        scope = transformScope
    }

    @Composable
    operator fun invoke() {
        ProvideCompositionLocals {
            state.value = onUpdate(Snapshot.withoutReadObservation { state.value })
        }
    }
}

@Stable
internal class IsolatedTransformation<T>(
    private val recomposer: Recomposer,
    container: SavedStateContainer,
    private val onUpdate: @Composable () -> T,
    private val onDisposed: (IsolatedTransformation<*>) -> Unit,
) : Transformation<T>(container) {
    private var composition: ControlledComposition? = null
    private var frameEndDisposalHandle: CancellationHandle? = null
    private var isDisposed = false

    private var _state: TransformState<T>? = null
    override val state: TransformState<T>
        get() = checkNotNull(_state) { "Transformation state was not initialized" }

    init {
        val newComposition = ControlledComposition(UnitApplier, recomposer)
        composition = newComposition
        try {
            newComposition.setContent {
                ProvideCompositionLocals { updateState(onUpdate()) }
            }
        } catch (t: Throwable) {
            composition = null
            // TODO(b/593509507): Recomposer errorState is poisoned; cancel so run() exits.
            recomposer.cancel()
            try {
                newComposition.dispose()
            } catch (disposeError: Throwable) {
                t.addSuppressed(disposeError)
            }
            throw t
        }
    }

    // Disposes immediately when safe, or defers to frame end if called while composing.
    private fun requestDisposal() {
        isDisposed = true
        val currentComposition = composition ?: return
        if (currentComposition.isComposing) {
            if (frameEndDisposalHandle != null) return
            try {
                frameEndDisposalHandle = recomposer.scheduleFrameEndCallback { dispose() }
            } catch (_: CancellationException) {
                // Recomposer is shutting down; run()'s finally block disposes composition.
            }
        } else {
            dispose()
        }
    }

    internal fun dispose() {
        isDisposed = true
        frameEndDisposalHandle?.cancel()
        frameEndDisposalHandle = null
        val currentComposition = composition ?: return
        composition = null
        onDisposed(this)
        currentComposition.dispose()
    }

    private fun updateState(next: T) {
        if (isDisposed) return
        val currentState = _state
        if (currentState != null) {
            currentState.value = next
        } else {
            _state = TransformState(next) { requestDisposal() }
        }
    }
}

private const val TRANSFORM_KEY = "androidx.appstate.transform_TRANSFORMATION_KEY"
