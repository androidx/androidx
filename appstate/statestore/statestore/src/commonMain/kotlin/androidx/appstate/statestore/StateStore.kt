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
package androidx.appstate.statestore

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.serialization.Serializable

/**
 * A key-value store of Compose [State] shared across application components.
 *
 * Values are identified by type-safe [StateStoreKey]s and exposed as Compose [State], so UI and
 * non-UI layers (such as retained instances, services, and data sources) can read and react to
 * changes directly through Compose snapshot observation or `androidx.appstate.transform`:
 * ```
 * ┌────────────┐    ┌──────────┐    ┌──────────────────────┐
 * │  UI /      │    │ Retained │    │ Service / DataStore  │
 * │ Composable │    │ Instance │    │ (listener/transform) │
 * └─────┬──────┘    └────┬─────┘    └──────────┬───────────┘
 *       │ read/write     │ read/write          │ observe/write
 *       └────────────────┼─────────────────────┘
 *                        ▼
 *             ┌─────────────────────┐
 *             │     StateStore      │
 *             │  Key<T> -> State<T> │
 *             └─────────────────────┘
 * ```
 *
 * Scope an instance to match how widely the state is shared (for example, process-wide or via
 * dependency injection). In tests, instantiate [StateStore] directly for isolated state.
 *
 * Unlike a standard [Map], [StateStore] always initializes an absent key on [get] with
 * [StateStoreKey.defaultValue] so callers receive a live [State] that observes future updates.
 * Entries cannot be removed or cleared because existing [State] observers would stop receiving
 * updates if a key were re-added; reset a key to [StateStoreKey.defaultValue] instead. Read and
 * write values only through typed [StateStoreKey] instances.
 */
public class StateStore {

    /**
     * Snapshot-observable backing map from each [StateStoreKey] to its [MutableState].
     *
     * Entries are never removed so existing [State] readers stay subscribed to future writes.
     */
    private val keyToState = mutableStateMapOf<StateStoreKey<*>, MutableState<*>>()

    /**
     * Keys currently stored in this [StateStore].
     *
     * Compose snapshot readers, such as `listener` in `androidx.appstate.transform`, observe
     * additions to this set:
     * ```kotlin
     * val scope = CoroutineScope(context + SupervisorJob())
     * val job = scope.launch {
     *     listener {
     *         val keys = stateStore.keys
     *         // Process active keys
     *     }
     * }
     * ```
     */
    public val keys: Set<StateStoreKey<*>>
        get() = keyToState.keys

    /**
     * Returns `true` if [key] is present in this [StateStore].
     *
     * Unlike [get], this does not initialize an absent [key].
     *
     * @param key key to check for presence
     * @return `true` if [key] is stored in this [StateStore], `false` otherwise
     */
    public operator fun contains(key: StateStoreKey<*>): Boolean = key in keyToState

    /**
     * Returns the [State] for [key].
     *
     * If [key] is absent, this initializes it with [StateStoreKey.defaultValue], adds [key] to
     * [keys], and returns the new [State]. Use [getOrPut] to supply a different initial value.
     *
     * @param key key of the state to retrieve
     * @return [State] associated with [key]
     */
    public operator fun <T> get(key: StateStoreKey<T>): State<T> =
        getOrPut(key) { key.defaultValue }

    /**
     * Returns the [State] for [key], initializing it with [defaultValue] if [key] is absent.
     *
     * If [key] is already present, this ignores [defaultValue] and returns the existing [State].
     *
     * @param key key of the state to retrieve
     * @param defaultValue initial value to use if [key] is absent
     * @return [State] associated with [key]
     */
    @Suppress("UNCHECKED_CAST")
    public fun <T> getOrPut(key: StateStoreKey<T>, defaultValue: () -> T): State<T> =
        keyToState.getOrPut(key) { mutableStateOf(defaultValue()) } as State<T>

    /**
     * Sets [value] for [key] and returns the previous value.
     *
     * Updates the [State] for [key] if present, or adds a new entry with [value] if absent.
     *
     * @param key key to set a value for
     * @param value value to store in this [StateStore]
     * @return previous value for [key], or `null` if [key] was absent
     */
    public fun <T> put(key: StateStoreKey<T>, value: T): T? {
        @Suppress("UNCHECKED_CAST") val existing = keyToState[key] as MutableState<T>?
        if (existing != null) {
            val previous = existing.value
            existing.value = value
            return previous
        }
        keyToState[key] = mutableStateOf(value)
        return null
    }

    /**
     * Sets [value] for [key] in this [StateStore].
     *
     * To reset dependent state when another key changes (for example, clearing form state when a
     * user logs out or completes a flow), observe the trigger key with `listener` and reset each
     * dependent key back to its [StateStoreKey.defaultValue] inside a `LaunchedEffect`:
     * ```kotlin
     * scope.launch {
     *     listener {
     *         val userId by stateStore[UserIdKey]
     *         LaunchedEffect(userId) {
     *             if (userId == null) {
     *                 stateStore[DraftMessageKey] = DraftMessageKey.defaultValue
     *             }
     *         }
     *     }
     * }
     * ```
     *
     * @param key key to set a value for
     * @param value value to store in this [StateStore]
     */
    public operator fun <T> set(key: StateStoreKey<T>, value: T) {
        put(key, value)
    }

    /**
     * Updates the state for [key] using [update].
     *
     * Reads the current value for [key] (or [StateStoreKey.defaultValue] if absent) and stores the
     * result of [update].
     *
     * @param key key to update
     * @param update lambda that computes the new value from the current value
     */
    public fun <T> update(key: StateStoreKey<T>, update: (T) -> T) {
        this[key] = update(this[key].value)
    }
}

/**
 * Type-safe key for a value of type [T] stored in a [StateStore].
 *
 * Extend this class to define state keys. Annotate both the subclass and [T] with [Serializable].
 *
 * @param T type of value associated with this key
 * @param defaultValue default value used when initializing this key in a [StateStore]
 */
@Serializable public open class StateStoreKey<T>(public val defaultValue: T)
