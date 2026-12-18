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

import androidx.appstate.integration.multiplatformtestapp.FocusSummary
import androidx.appstate.integration.multiplatformtestapp.MiniTimerUiState
import androidx.appstate.transform.testing.transformTest
import androidx.kruth.assertThat
import androidx.lifecycle.ViewModelStore
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds

/**
 * An app-scoped `transform` ([FocusSessionManager.summary]) consumed by a second `transform` in a
 * ViewModel ([MiniTimerViewModel.uiState]), each with its own lifetime.
 */
class TransformOfTransformTest {

    private val store = ViewModelStore()

    @AfterTest
    fun tearDown() {
        store.clear()
    }

    @Test
    fun downstreamTransformReadsUpstreamAndAddsLocalState() = transformTest {
        val graph = testGraph()
        val viewModel = store.viewModel { graph.miniTimerViewModel() }
        advance()
        assertThat(viewModel.uiState.value).isEqualTo(MiniTimerUiState())

        graph.focusManager.startFocus(taskId = "1")
        // First advance updates upstream summary; second propagates to downstream MiniTimerUiState
        advance()
        advance()
        assertThat(viewModel.uiState.value.summary).isInstanceOf<FocusSummary.Active>()
        assertThat(viewModel.uiState.value.showControls).isFalse()

        // Screen-local state is a plain mutableStateOf read inside the downstream transform
        viewModel.toggleExpanded()
        advance()
        assertThat(viewModel.uiState.value.showControls).isTrue()

        // An upstream change flows through both transforms
        graph.focusManager.pauseFocus()
        advance()
        advance()
        assertThat(viewModel.uiState.value.summary.isPaused).isTrue()
        assertThat(viewModel.uiState.value.showControls).isTrue()

        // Expanded but idle must not show controls: downstream logic on upstream data
        graph.focusManager.stopFocus()
        advance()
        advance()
        assertThat(viewModel.uiState.value.summary).isEqualTo(FocusSummary.Idle)
        assertThat(viewModel.uiState.value.showControls).isFalse()
        assertThat(viewModel.isExpanded).isTrue()
    }

    @Test
    fun clearingTheViewModelDisposesOnlyTheDownstreamTransform() = transformTest {
        val graph = testGraph()
        val viewModel = store.viewModel { graph.miniTimerViewModel() }
        graph.focusManager.startFocus(taskId = "3")
        graph.focusManager.pauseFocus()
        advance()
        advance()
        val last = viewModel.uiState.value
        assertThat(last.summary.isPaused).isTrue()

        store.clear() // viewModelScope is cancelled -> the downstream transform is disposed

        // The upstream transform is untouched...
        graph.focusManager.resumeFocus()
        advanceTimeBy(1.seconds)
        advance()
        val upstream = graph.focusManager.summary.value as FocusSummary.Active
        assertThat(upstream.isPaused).isFalse()
        assertThat(upstream.label).isEqualTo("24:59")

        // ...while the disposed downstream keeps its last value
        advanceTimeBy(5.seconds)
        advance()
        assertThat(viewModel.uiState.value).isEqualTo(last)
    }

    private val FocusSummary.isPaused: Boolean
        get() = (this as? FocusSummary.Active)?.isPaused == true
}
