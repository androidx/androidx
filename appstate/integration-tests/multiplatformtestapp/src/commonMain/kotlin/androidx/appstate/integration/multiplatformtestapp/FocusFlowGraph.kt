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

package androidx.appstate.integration.multiplatformtestapp

import androidx.appstate.datastore.StateStorePreferences
import androidx.appstate.datastore.syncToDataStore
import androidx.appstate.statestore.StateStore
import androidx.datastore.core.DataStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The hand-wired object graph of the app: one per process on Android (see
 * `FocusFlowGraph.android.kt`), one per test everywhere else.
 *
 * @param scope application scope; owns the timer, the app-wide `summary` transform and the
 *   DataStore sync
 * @param tickMillis timer resolution, see [FocusSessionManager]
 * @param dataStore where keys implementing [androidx.appstate.datastore.PersistToDataStore] are
 *   saved and restored from, or null to keep everything in memory
 * @param dispatcher dispatcher used by `transform` blocks; tests pass `testDispatcher`
 */
class FocusFlowGraph(
    val scope: CoroutineScope,
    tickMillis: Long = 1_000,
    dataStore: DataStore<StateStorePreferences>? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val stateStore: StateStore =
        StateStore().also { store ->
            if (dataStore != null) scope.launch { store.syncToDataStore(dataStore) }
        }
    val taskRepository = TaskRepository()
    val settingsRepository = SettingsRepository(stateStore)
    val focusManager = FocusSessionManager(stateStore, scope, tickMillis, dispatcher)

    fun focusScreenViewModel() =
        FocusScreenViewModel(focusManager, settingsRepository, taskRepository, dispatcher)

    fun miniTimerViewModel() = MiniTimerViewModel(focusManager, dispatcher)

    fun tasksViewModel() = TasksViewModel(focusManager, settingsRepository, taskRepository)
}
