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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import kotlin.reflect.KClass

/**
 * Represents a declared upstream reducer dependency.
 *
 * A factory for a reducer with a dependency can be created via [reducerFactory] and its data
 * dependencies can be declared using the dependency construction functions [dataOf] and [lookupOf].
 *
 * Example:
 * ```
 * fun AlbumDetailReducer() = reducerFactory<AlbumDetailKey>(
 *   dep1 = dataOf(PlaybackDataKey)
 * ) { key: AlbumDetailKey, playbackData: PlaybackData ->
 *   // ...
 * }
 * ```
 *
 * @see reducerFactory
 * @see [dataOf]
 * @see [lookupOf]
 */
public class ReducerDependency<out V : Any>
internal constructor(internal val resolve: @Composable () -> V)

/**
 * Lookup function for requesting data of type [D] from an upstream reducer keyed by [K].
 *
 * @param K The [DataKey] type accepted by the upstream reducer.
 * @param D The data type produced by the upstream reducer.
 * @see lookupOf
 */
public fun interface DataLookup<in K : DataKey<*>, out D : Any> {
    /**
     * Subscribes to data for [key] from the active [DataflowRegistry], automatically disposing the
     * subscription when this call leaves composition or when [key] changes.
     *
     * @param key the [DataKey] identifying the upstream data to observe
     * @return the latest data of type [D] produced for [key]
     */
    @Composable public operator fun invoke(key: K): D
}

/**
 * Declares an upstream dependency on [key], providing its latest data of type [D] directly to the
 * reducer lambda. This type of [ReducerDependency] is useful for parameterless [DataKey]s.
 *
 * Example:
 * ```
 * fun ArtistDetailReducer() = reducerFactory<ArtistDetailKey>(
 *   dep1 = dataOf(PlaybackDataKey)
 * ) { key: ArtistDetailKey, playbackData: PlaybackData ->
 *   // ...
 * }
 * ```
 *
 * @param key The [DataKey] of the upstream reducer to observe.
 * @return a [ReducerDependency] that resolves the latest data of type [D] for [key]
 * @see reducerFactory
 */
public fun <D : Any> dataOf(key: DataKey<D>): ReducerDependency<D> = ReducerDependency {
    observeData(key, LocalDataflowRegistry.current)
}

/**
 * Declares an upstream dependency on reducers keyed by [keyClass], providing a [DataLookup] to
 * request data with runtime key arguments inside composition. This type of [ReducerDependency] is
 * useful for [DataKey]s with runtime parameters.
 *
 * Example:
 * ```
 * fun AlbumDetailReducer() = reducerFactory<AlbumDetailKey>(
 *   dep1 = lookupOf(ArtistDetailKey::class)
 * ) { key: AlbumDetailKey, artistDataLookup: DataLookup<ArtistDetailKey, ArtistDetailData> ->
 *   val artistData = artistDataLookup(ArtistDetailKey(key.artistId))
 *   // ...
 * }
 * ```
 *
 * @param keyClass The [KClass] of the upstream [DataKey].
 * @return a [ReducerDependency] that provides a [DataLookup] for upstream keys of type [K]
 * @see reducerFactory
 */
public fun <K : DataKey<D>, D : Any> lookupOf(
    @Suppress("UNUSED_PARAMETER") keyClass: KClass<K>
): ReducerDependency<DataLookup<K, D>> = ReducerDependency {
    val registry = LocalDataflowRegistry.current
    remember(registry) { DataLookup { key -> observeData(key, registry) } }
}

@Composable
private fun <D : Any> observeData(key: DataKey<D>, registry: DataflowRegistry): D {
    val disposableState = remember(key, registry) { registry.getState(key) }
    DisposableEffect(disposableState) { onDispose { disposableState.dispose() } }
    return disposableState.value
}
