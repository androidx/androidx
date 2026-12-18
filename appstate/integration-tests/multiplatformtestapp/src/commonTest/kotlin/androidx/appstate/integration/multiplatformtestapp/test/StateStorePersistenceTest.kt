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

import androidx.appstate.integration.multiplatformtestapp.FocusConfig
import androidx.appstate.integration.multiplatformtestapp.FocusFlowGraph
import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.kruth.assertThat
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest

/**
 * `statestore-datastore` as the app uses it: a graph created with a DataStore persists the keys
 * implementing `PersistToDataStore` and nothing else, and a second graph on the same DataStore (a
 * new process, as far as StateStore is concerned) starts from the persisted values.
 */
class StateStorePersistenceTest {

    private val dataStore = inMemoryDataStore()
    private val graphs = mutableListOf<FocusFlowGraph>()

    @AfterTest
    fun tearDown() {
        for (graph in graphs) graph.scope.cancel()
    }

    @Test
    fun persistedSettingsSurviveIntoANewGraph() = runTest {
        val first = newGraph()
        first.settingsRepository.updateFocusMinutes(17)
        // Not persisted: FocusSessionKey does not implement PersistToDataStore
        first.focusManager.startFocus(taskId = "1")
        first.focusManager.summary.awaitValue { it is FocusSummary.Active }
        dataStore.awaitContains("\"focusMinutes\":17")
        first.scope.cancel()

        val second = newGraph()
        second.settingsRepository.focusConfig.awaitValue { it.focusMinutes == 17 }
        assertThat(second.settingsRepository.focusConfig.value)
            .isEqualTo(FocusConfig(focusMinutes = 17))
        assertThat(second.focusManager.session.value.phase).isEqualTo(FocusPhase.Idle)
    }

    @Test
    fun restoredSettingsDriveTheNextSession() = runTest {
        val first = newGraph()
        first.settingsRepository.updateFocusMinutes(3)
        dataStore.awaitContains("\"focusMinutes\":3")
        first.scope.coroutineContext.job.cancelAndJoin()

        val restored = newGraph()
        restored.settingsRepository.focusConfig.awaitValue { it.focusMinutes == 3 }
        restored.focusManager.startFocus(taskId = "2")
        restored.focusManager.pauseFocus()
        val summary =
            restored.focusManager.summary.awaitValue { it is FocusSummary.Active && it.isPaused }
                as FocusSummary.Active
        assertThat(summary.label).isEqualTo("3:00")
    }

    private fun newGraph(): FocusFlowGraph =
        FocusFlowGraph(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                dataStore = dataStore,
            )
            .also { graphs.add(it) }
}
