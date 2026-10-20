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

import androidx.appstate.transform.transform
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

data class MiniTimerUiState(
    val summary: FocusSummary = FocusSummary.Idle,
    val showControls: Boolean = false,
)

/**
 * A transform of a transform: reads the app-scoped [FocusSessionManager.summary] and adds
 * screen-local state, with its own ([viewModelScope]) lifetime.
 */
class MiniTimerViewModel(
    private val focusManager: FocusSessionManager,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    /** Screen-local state the app-wide summary knows nothing about. */
    var isExpanded by mutableStateOf(false)
        private set

    val uiState: State<MiniTimerUiState> =
        transform(
            initialValue = MiniTimerUiState(),
            scope = viewModelScope,
            dispatcher = dispatcher,
        ) {
            val summary by focusManager.summary // the output of another transform
            MiniTimerUiState(
                summary = summary,
                showControls = isExpanded && summary is FocusSummary.Active,
            )
        }

    fun toggleExpanded() {
        isExpanded = !isExpanded
    }

    fun pause() = focusManager.pauseFocus()

    fun resume() = focusManager.resumeFocus()
}
