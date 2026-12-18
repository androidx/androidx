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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

sealed interface FocusUiState {
    data object Idle : FocusUiState

    data class Running(
        val phase: FocusPhase,
        val isPaused: Boolean,
        val taskTitle: String,
        val remainingSeconds: Int,
        val totalSeconds: Int,
    ) : FocusUiState
}

/**
 * A `transform` inside a ViewModel: Compose state from [StateStore][androidx.appstate.statestore]
 * is read directly, a `Flow` (the task, as a Room DAO would expose it) is bridged with
 * `collectAsState`, exactly like UI code would.
 */
class FocusScreenViewModel(
    private val focusManager: FocusSessionManager,
    settingsRepository: SettingsRepository,
    taskRepository: TaskRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    val uiState: State<FocusUiState> =
        transform<FocusUiState>(
            initialValue = FocusUiState.Idle,
            scope = viewModelScope,
            dispatcher = dispatcher,
        ) {
            val session by focusManager.session
            if (session.phase == FocusPhase.Idle) return@transform FocusUiState.Idle

            // Only subscribed while a session is running
            val remaining by focusManager.remainingSeconds
            val config by settingsRepository.focusConfig
            val task by
                remember(session.activeTaskId) { taskRepository.observeTask(session.activeTaskId) }
                    .collectAsState(initial = null)

            FocusUiState.Running(
                phase = session.phase,
                isPaused = session.isPaused,
                taskTitle = task?.title ?: "",
                remainingSeconds = remaining,
                totalSeconds = config.secondsFor(session.phase),
            )
        }

    fun pause() = focusManager.pauseFocus()

    fun resume() = focusManager.resumeFocus()

    fun stop() = focusManager.stopFocus()
}
