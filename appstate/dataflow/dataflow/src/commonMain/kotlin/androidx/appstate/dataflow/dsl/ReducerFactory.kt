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
import androidx.appstate.dataflow.Reducer
import androidx.compose.runtime.Composable

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with no upstream reducer dependencies.
 *
 * @param initialValue Initial value emitted before the first composition completes.
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 */
public fun <K : DataKey<S>, S : Any> reducerFactory(
    initialValue: S,
    reduce: @Composable (key: K) -> S,
): Reducer.Factory<K, S> = createReducerFactory(initialValue, reduce)

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 1 upstream [ReducerDependency].
 *
 * @param initialValue Initial value emitted before the first composition completes.
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any> reducerFactory(
    initialValue: S,
    dep1: ReducerDependency<A>,
    reduce: @Composable (key: K, A) -> S,
): Reducer.Factory<K, S> = createReducerFactory(initialValue) { key -> reduce(key, dep1.resolve()) }

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 2 upstream [ReducerDependency]
 * inputs.
 *
 * @param initialValue Initial value emitted before the first composition completes.
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any> reducerFactory(
    initialValue: S,
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    reduce: @Composable (key: K, A, B) -> S,
): Reducer.Factory<K, S> =
    createReducerFactory(initialValue) { key -> reduce(key, dep1.resolve(), dep2.resolve()) }

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 3 upstream [ReducerDependency]
 * inputs.
 *
 * @param initialValue Initial value emitted before the first composition completes.
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep3 Third upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any, C : Any> reducerFactory(
    initialValue: S,
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    reduce: @Composable (key: K, A, B, C) -> S,
): Reducer.Factory<K, S> =
    createReducerFactory(initialValue) { key ->
        reduce(key, dep1.resolve(), dep2.resolve(), dep3.resolve())
    }

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 4 upstream [ReducerDependency]
 * inputs.
 *
 * @param initialValue Initial value emitted before the first composition completes.
 * @param dep1 First upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep2 Second upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep3 Third upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param dep4 Fourth upstream reducer dependency declared via [dataOf] or [lookupOf].
 * @param reduce The reducer Composable function implementation.
 * @return a [Reducer.Factory] creating [Reducer]s for [DataKey]s of type [K]
 * @see ReducerDependency
 */
public fun <K : DataKey<S>, S : Any, A : Any, B : Any, C : Any, D : Any> reducerFactory(
    initialValue: S,
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    dep4: ReducerDependency<D>,
    reduce: @Composable (key: K, A, B, C, D) -> S,
): Reducer.Factory<K, S> =
    createReducerFactory(initialValue) { key ->
        reduce(key, dep1.resolve(), dep2.resolve(), dep3.resolve(), dep4.resolve())
    }

/**
 * Creates a [Reducer.Factory] for a [DataKey] of type [K] with 5 upstream [ReducerDependency]
 * inputs.
 *
 * @param initialValue Initial value emitted before the first composition completes.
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
    initialValue: S,
    dep1: ReducerDependency<A>,
    dep2: ReducerDependency<B>,
    dep3: ReducerDependency<C>,
    dep4: ReducerDependency<D>,
    dep5: ReducerDependency<E>,
    reduce: @Composable (key: K, A, B, C, D, E) -> S,
): Reducer.Factory<K, S> =
    createReducerFactory(initialValue) { key ->
        reduce(key, dep1.resolve(), dep2.resolve(), dep3.resolve(), dep4.resolve(), dep5.resolve())
    }

private inline fun <K : DataKey<S>, S : Any> createReducerFactory(
    initialValue: S,
    crossinline reduceBlock: @Composable (key: K) -> S,
): Reducer.Factory<K, S> = Reducer.Factory {
    object : Reducer<K, S> {
        override val initialValue: S = initialValue

        @Composable override fun reduce(key: K): S = reduceBlock(key)
    }
}
