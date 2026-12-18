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

package androidx.appstate.integration.multiplatformtestapp.test

import androidx.appstate.datastore.StateStorePreferences
import androidx.appstate.datastore.StateStoreSerializer
import androidx.appstate.integration.multiplatformtestapp.FocusFlowGraph
import androidx.appstate.transform.testing.TransformTestScope
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.datastore.core.DataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okio.Buffer

/**
 * A fresh graph wired to [TransformTestScope.backgroundScope] and
 * [TransformTestScope.testDispatcher] so transforms and ticks advance deterministically without
 * real-time delays or timeouts.
 */
internal fun TransformTestScope.testGraph(): FocusFlowGraph =
    FocusFlowGraph(scope = backgroundScope, dispatcher = testDispatcher)

/** Suspends until [State.value] satisfies [predicate], driven by snapshot notifications. */
internal suspend fun <T> State<T>.awaitValue(predicate: (T) -> Boolean): T =
    withSnapshotNotifications {
        snapshotFlow { value }.first(predicate)
    }

/** Creates a ViewModel in [this] store the way `viewModel { }` does in Compose. */
internal inline fun <reified VM : ViewModel> ViewModelStore.viewModel(
    crossinline create: () -> VM
): VM = ViewModelProvider.create(this, viewModelFactory { initializer { create() } })[VM::class]

/**
 * Suspends until [predicate] holds for what `syncToDataStore` has persisted: the JSON of every
 * persisted key, by key name, decoded from the bytes [StateStoreSerializer] writes to disk.
 */
internal suspend fun DataStore<StateStorePreferences>.awaitPersisted(
    predicate: (Map<String, String>) -> Boolean
): Map<String, String> = withSnapshotNotifications {
    data.map { it.persistedValues() }.first(predicate)
}

/**
 * Runs [block] while forwarding every global Compose snapshot write to
 * [Snapshot.sendApplyNotifications]. Host targets (desktop, Linux native, Android host tests) do
 * not run Android's `GlobalSnapshotManager`, so background writes from `syncToDataStore` or
 * `transform` would otherwise never wake up `snapshotFlow` or `Recomposer`.
 */
private suspend fun <T> withSnapshotNotifications(block: suspend () -> T): T = coroutineScope {
    val writes = Channel<Unit>(Channel.CONFLATED)
    val observer = Snapshot.registerGlobalWriteObserver { writes.trySend(Unit) }
    val flusher =
        launch(Dispatchers.Default) {
            for (ignored in writes) {
                Snapshot.sendApplyNotifications()
            }
        }
    try {
        Snapshot.sendApplyNotifications()
        block()
    } finally {
        observer.dispose()
        flusher.cancel()
    }
}

/** Suspends until the JSON persisted for some key contains [fragment]. */
internal suspend fun DataStore<StateStorePreferences>.awaitContains(fragment: String) {
    awaitPersisted { values -> values.values.any { it.contains(fragment) } }
}

private suspend fun StateStorePreferences.persistedValues(): Map<String, String> {
    val json = Buffer().also { StateStoreSerializer.writeTo(this, it) }.readUtf8()
    return if (json.isEmpty()) emptyMap() else Json.decodeFromString(json)
}
