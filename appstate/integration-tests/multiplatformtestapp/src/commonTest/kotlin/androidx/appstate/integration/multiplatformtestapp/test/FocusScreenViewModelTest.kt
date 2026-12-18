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

import androidx.appstate.integration.multiplatformtestapp.FocusPhase
import androidx.appstate.integration.multiplatformtestapp.FocusUiState
import androidx.appstate.transform.testing.transformTest
import androidx.kruth.assertThat
import androidx.lifecycle.ViewModelStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

/**
 * A `transform` inside a ViewModel reading StateStore state directly and a `Flow` through
 * `collectAsState`, with the ViewModel's own lifetime.
 */
class FocusScreenViewModelTest {

    private val store = ViewModelStore()

    @AfterTest
    fun tearDown() {
        store.clear()
    }

    @Test
    fun earlyReturnWhileIdle_thenFlowBridgedTitleWhileRunning() = transformTest {
        val graph = testGraph()
        val viewModel = store.viewModel { graph.focusScreenViewModel() }
        advance()
        assertThat(viewModel.uiState.value).isEqualTo(FocusUiState.Idle)

        graph.focusManager.startFocus(taskId = "2")
        // First advance enters the Running branch and starts Flow collection; second receives it
        advance()
        advance()
        val running = viewModel.uiState.value as FocusUiState.Running
        assertThat(running.taskTitle).isEqualTo("Review incoming changes")
        assertThat(running.phase).isEqualTo(FocusPhase.Focusing)
        assertThat(running.totalSeconds).isEqualTo(25 * 60)

        // Unrelated invalidations (the countdown) must not drop the collected Flow value
        advanceTimeBy(3.seconds)
        advance()
        val ticked = viewModel.uiState.value as FocusUiState.Running
        assertThat(ticked.remainingSeconds).isEqualTo(running.remainingSeconds - 3)
        assertThat(ticked.taskTitle).isEqualTo("Review incoming changes")

        graph.focusManager.pauseFocus()
        advance()
        val paused = viewModel.uiState.value as FocusUiState.Running
        assertThat(paused.isPaused).isTrue()
        assertThat(paused.taskTitle).isEqualTo("Review incoming changes")

        graph.focusManager.stopFocus()
        advance()
        assertThat(viewModel.uiState.value).isEqualTo(FocusUiState.Idle)
    }

    @Test
    fun viewModelActionsWriteThroughToStateStore() = transformTest {
        val graph = testGraph()
        val viewModel = store.viewModel { graph.focusScreenViewModel() }
        graph.focusManager.startFocus(taskId = "1")
        advance()
        advance()
        assertThat(viewModel.uiState.value).isInstanceOf<FocusUiState.Running>()

        viewModel.pause()
        advance()
        assertThat(graph.focusManager.session.value.isPaused).isTrue()
        assertThat((viewModel.uiState.value as FocusUiState.Running).isPaused).isTrue()

        viewModel.resume()
        advance()
        assertThat((viewModel.uiState.value as FocusUiState.Running).isPaused).isFalse()

        viewModel.stop()
        advance()
        assertThat(graph.focusManager.session.value.phase).isEqualTo(FocusPhase.Idle)
        assertThat(viewModel.uiState.value).isEqualTo(FocusUiState.Idle)
    }

    @Test
    fun clearingTheStoreStopsTheViewModelTransform() = transformTest {
        val graph = testGraph()
        val viewModel = store.viewModel { graph.focusScreenViewModel() }
        graph.focusManager.startFocus(taskId = "1")
        graph.focusManager.pauseFocus()
        advance()
        advance()
        val last = viewModel.uiState.value as FocusUiState.Running
        assertThat(last.isPaused).isTrue()
        assertThat(last.taskTitle).isNotEmpty()

        store.clear() // viewModelScope is cancelled -> the transform is disposed

        graph.focusManager.resumeFocus()
        advanceTimeBy(5.seconds)
        advance()
        assertThat((graph.focusManager.summary.value as? Any)).isNotNull()
        assertThat(viewModel.uiState.value).isEqualTo(last)
    }
}
