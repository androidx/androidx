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

package androidx.appstate.dataflow.dsl

import androidx.appstate.dataflow.DataKey
import androidx.appstate.dataflow.DataflowRegistry
import androidx.appstate.dataflow.LocalDataflowRegistry
import androidx.appstate.dataflow.Reducer
import androidx.appstate.dataflow.ReducerScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with no upstream reducer dependencies.
 *
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 */
public fun <K : DataKey<S>, S : Any> reducerFactory(
    reduce: @Composable ReducerScope.(key: K) -> S
): Reducer.Factory<K, S> = createReducerFactory(reduce)

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 1 upstream [ReducerDependency].
 *
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any> reducerFactory(
    dep1: ReducerDependency<A>,
    reduce: @Composable ReducerScope.(key: K, A) -> S,
): Reducer.Factory<K, S> = createReducerFactory { key -> reduce(key, resolveDependency(dep1, 0)) }

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 2 upstream [ReducerDependency]
 * inputs.
 *
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any> reducerFactory(
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    reduce: @Composable ReducerScope.(key: K, A, B) -> S,
): Reducer.Factory<K, S> = createReducerFactory { key ->
    reduce(key, resolveDependency(dep1, 0), resolveDependency(dep2, 1))
}

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 3 upstream [ReducerDependency]
 * inputs.
 *
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep3 Third upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any, C : Any> reducerFactory(
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    reduce: @Composable ReducerScope.(key: K, A, B, C) -> S,
): Reducer.Factory<K, S> = createReducerFactory { key ->
    reduce(
        key,
        resolveDependency(dep1, 0),
        resolveDependency(dep2, 1),
        resolveDependency(dep3, 2),
    )
}

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 4 upstream [ReducerDependency]
 * inputs.
 *
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep3 Third upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep4 Fourth upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any, C : Any, D : Any> reducerFactory(
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    dep4: ReducerDependency<D>,
    reduce: @Composable ReducerScope.(key: K, A, B, C, D) -> S,
): Reducer.Factory<K, S> = createReducerFactory { key ->
    reduce(
        key,
        resolveDependency(dep1, 0),
        resolveDependency(dep2, 1),
        resolveDependency(dep3, 2),
        resolveDependency(dep4, 3),
    )
}

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 5 upstream [ReducerDependency]
 * inputs.
 *
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep3 Third upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep4 Fourth upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep5 Fifth upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any, C : Any, D : Any, E : Any> reducerFactory(
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    dep4: ReducerDependency<D>,
    dep5: ReducerDependency<E>,
    reduce: @Composable ReducerScope.(key: K, A, B, C, D, E) -> S,
): Reducer.Factory<K, S> = createReducerFactory { key ->
    reduce(
        key,
        resolveDependency(dep1, 0),
        resolveDependency(dep2, 1),
        resolveDependency(dep3, 2),
        resolveDependency(dep4, 3),
        resolveDependency(dep5, 4),
    )
}

/**
 * Resolves [dependency] from [LocalDataflowRegistry] and binds event handlers at [slotIndex].
 * - For [dataOf] inputs (non-null [ReducerDependency.key]), calls [observeData] immediately and
 *   returns the latest value.
 * - For [lookupOf] inputs (null [ReducerDependency.key]), remembers a [DataLookup] that calls
 *   [observeData] under this [ReducerScope] and [slotIndex] when invoked with a runtime [DataKey].
 *
 * @param dependency upstream [ReducerDependency] declared via [dataOf] or [lookupOf]
 * @param slotIndex zero-based parameter position in [reducerFactory] used to order event handlers
 * @return resolved upstream value for [dataOf], or a [DataLookup] for [lookupOf]
 */
@Composable
private fun <V : Any> ReducerScope.resolveDependency(
    dependency: ReducerDependency<V>,
    slotIndex: Int,
): V {
    val registry = LocalDataflowRegistry.current
    val directKey = dependency.key
    val resolved: Any =
        if (directKey != null) {
            observeData(directKey, slotIndex, registry)
        } else {
            remember(registry, this, slotIndex) {
                DataLookup<DataKey<*>, Any> { key -> observeData(key, slotIndex, registry) }
            }
        }
    @Suppress("UNCHECKED_CAST")
    return resolved as V
}

/**
 * Observes [key] in [registry] and tracks its [ReducerScope] at [slotIndex].
 *
 * Calls [DataflowRegistry.getState] remembered for [key], [registry], this [ReducerScope], and
 * [slotIndex]. Adds the upstream [ReducerScope] via [ReducerScope.addDependency] while in
 * composition, then calls [ReducerScope.removeDependency] and disposes the state on exit or key
 * change.
 *
 * @param key upstream [DataKey] to observe
 * @param slotIndex zero-based parameter position in [reducerFactory] used to order event forwarding
 * @param registry [DataflowRegistry] providing state for [key]
 * @return latest value produced for [key]
 */
@Composable
private fun <D : Any> ReducerScope.observeData(
    key: DataKey<D>,
    slotIndex: Int,
    registry: DataflowRegistry,
): D {
    val disposableState = remember(key, registry, this, slotIndex) { registry.getState(key) }
    DisposableEffect(disposableState) {
        val dependentScope =
            (disposableState as DataflowRegistry.RegistryDisposableState<D>).reducerScope
        addDependency(slotIndex, dependentScope)
        onDispose {
            removeDependency(slotIndex, dependentScope)
            disposableState.dispose()
        }
    }
    return disposableState.value
}

private inline fun <K : DataKey<S>, S : Any> createReducerFactory(
    crossinline reduceBlock: @Composable ReducerScope.(key: K) -> S
): Reducer.Factory<K, S> = Reducer.Factory {
    object : Reducer<K, S> {
        @Composable override fun ReducerScope.reduce(key: K): S = reduceBlock(key)
    }
}
